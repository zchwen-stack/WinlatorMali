package com.winlator.cmod.core;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Repairs the Gamepad UI ("大屏模式") error
 * {@code Cannot read property 'GetLocalAvatarBase64' of undefined}.
 *
 * <p>Where it comes from: the Gamepad UI bundle calls
 * {@code SteamClient.WebChat.GetLocalAvatarBase64()} in three places to paint the signed-in user's avatar.
 * {@code SteamClient.WebChat} is the JS namespace of the web-chat service, and it only exists once that
 * service has announced itself into the shared JS context. When the UI paints before that happens - which is
 * the normal case on a first launch, before login, and whenever the legacy friends UI owns the chat service -
 * the property read throws, React's error boundary catches it, and Steam shows the red
 * {@code Shared SteamUI_<build>_<hash>} banner in the top-right corner. It is a Valve bug with many reports on
 * Windows and Steam Deck; the UI keeps working underneath, which is exactly the symptom seen here.
 *
 * <p>Why patch instead of toggling a flag: there is no launch switch, registry key or setting that gates this
 * call path - the call is unconditional in the bundle. The only deterministic fix that does not depend on a
 * Valve release is to make the three call sites tolerate a missing WebChat namespace: when the API is there the
 * behaviour is byte-for-byte the same, when it is not the promise resolves to {@code undefined} and the avatar
 * simply stays empty instead of taking the error boundary down.
 *
 * <p>The rewrite is done on bytes, not on a decoded String: the bundle is a 7.6 MB single-line minified file
 * and decoding/re-encoding it risks changing escapes or line endings. Only the matched ASCII span is replaced,
 * everything else is copied verbatim. The operation is idempotent (the inserted marker is detected first), so it
 * can run on every container start and survives Steam updating the bundle behind our back.
 */
public final class SteamUiPatcher {
    private static final String TAG = "SteamUiPatcher";

    /** The Gamepad UI ships its bundles in {@code <steam>/steamui}, next to index.html. */
    private static final String UI_DIR = "steamui";
    private static final String CHUNK_PREFIX = "chunk~";
    private static final String CHUNK_SUFFIX = ".js";

    /** Inserted into the replacement so a second pass (or a post-update pass) can tell it is already done. */
    private static final String MARKER = "WLBG_AVATAR_GUARD";

    private static final String NEEDLE = "SteamClient.WebChat.GetLocalAvatarBase64()";

    /**
     * Same semantics as the original expression, but tolerant of the namespace being absent. The IIFE keeps the
     * patch free of new globals - the bundle runs in strict mode, where an undeclared assignment would throw.
     * {@code Promise.resolve(void 0)} keeps the callers' {@code .then()} chain working and leaves their state
     * exactly at its initial value, so no broken <img> is rendered either.
     */
    private static final String REPLACEMENT =
            "(/*" + MARKER + "*/function(){var s=typeof SteamClient!==\"undefined\"?SteamClient:null,"
            + "w=s&&s.WebChat;return w&&w.GetLocalAvatarBase64?w.GetLocalAvatarBase64():Promise.resolve(void 0)})()";

    private SteamUiPatcher() {
    }

    /** Patches every UI chunk that carries the call. Best effort: a failure never blocks the launch. */
    public static void apply(Context context) {
        if (context == null) return;
        try {
            File uiDir = new File(SteamInstaller.getSteamDir(context), UI_DIR);
            File[] chunks = uiDir.listFiles((dir, name) ->
                    name.startsWith(CHUNK_PREFIX) && name.endsWith(CHUNK_SUFFIX));
            if (chunks == null || chunks.length == 0) return;

            int patchedFiles = 0;
            int patchedCalls = 0;
            for (File chunk : chunks) {
                int calls = patchFile(chunk);
                if (calls > 0) {
                    patchedFiles++;
                    patchedCalls += calls;
                }
            }
            if (patchedFiles > 0) {
                Log.i(TAG, "Gamepad UI avatar guard applied: " + patchedCalls + " call site(s) in "
                        + patchedFiles + " bundle(s)");
            }
        } catch (Exception e) {
            Log.w(TAG, "Gamepad UI avatar guard skipped: " + e);
        }
    }

    /** @return how many call sites were rewritten, 0 when the file needs no (or no further) work. */
    private static int patchFile(File file) throws IOException {
        byte[] data = readAll(file);
        if (indexOf(data, MARKER.getBytes(StandardCharsets.US_ASCII), 0) >= 0) return 0;

        byte[] needle = NEEDLE.getBytes(StandardCharsets.US_ASCII);
        byte[] replacement = REPLACEMENT.getBytes(StandardCharsets.US_ASCII);

        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length + replacement.length * 4);
        int from = 0;
        int count = 0;
        int hit;
        while ((hit = indexOf(data, needle, from)) >= 0) {
            out.write(data, from, hit - from);
            out.write(replacement);
            from = hit + needle.length;
            count++;
        }
        if (count == 0) return 0;
        out.write(data, from, data.length - from);

        byte[] patched = out.toByteArray();
        // rename() replaces the target atomically on the imagefs (ext4/f2fs), so Steam never sees a half file.
        File staging = new File(file.getParentFile(), file.getName() + ".wlnew");
        try (FileOutputStream fos = new FileOutputStream(staging)) {
            fos.write(patched);
            fos.getFD().sync();
        }
        if (!staging.renameTo(file)) {
            try (FileOutputStream fos = new FileOutputStream(file)) {
                fos.write(patched);
            }
            //noinspection ResultOfMethodCallIgnored
            staging.delete();
        }
        Log.i(TAG, "patched " + file.getName() + " (" + count + " call site(s))");
        return count;
    }

    private static byte[] readAll(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            if (length <= 0 || length > 64L * 1024 * 1024) {
                throw new IOException("unexpected bundle size: " + length);
            }
            byte[] data = new byte[(int) length];
            raf.readFully(data);
            return data;
        }
    }

    /** Plain byte search; the haystack is 7.6 MB and the needle 47 bytes, so the first-byte skip is enough. */
    private static int indexOf(byte[] haystack, byte[] needle, int from) {
        if (needle.length == 0 || haystack.length < needle.length) return -1;
        int last = haystack.length - needle.length;
        outer:
        for (int i = Math.max(0, from); i <= last; i++) {
            if (haystack[i] != needle[0]) continue;
            for (int j = 1; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }
}
