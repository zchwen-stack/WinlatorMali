package com.winlator.cmod.core;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Keeps the performance stylesheet that is baked into the shipped Steam client.
 *
 * <p>The client itself now carries the overrides: {@code <style id="wlperf">} inlined in
 * {@code steamui/index.html}, a standalone {@code steamui/perf.css}, and the same override layer appended to
 * every stylesheet under {@code steamui/css} (desktop, login, gamepad and the minified chunk). On top of that,
 * the shipped CSS has its {@code backdrop-filter:blur(...)} and {@code filter:blur(...)} declarations rewritten
 * to {@code none} at source, so Chromium never allocates the offscreen passes in the first place.
 *
 * <p>What remains here is only the repair path: a Steam client self-update can replace {@code index.html} and
 * the CSS files behind our back. The marker makes this idempotent - on the shipped build it is a no-op.
 */
public final class SteamPerfPatch {
    private static final String TAG = "SteamPerfPatch";

    private static final String UI_DIR = "steamui";
    private static final String CSS_NAME = "perf.css";
    private static final String INDEX_NAME = "index.html";

    /** Bump together with the baked CSS in the asset. */
    private static final String MARKER = "WLBG_STEAM_PERF v5";

    private static final String CSS =
            "/* " + MARKER + " - baked into the shipped client. */"
            + "*,*::before,*::after{-webkit-backdrop-filter:none!important;backdrop-filter:none!important;"
            + "will-change:auto!important;box-shadow:none!important;text-shadow:none!important}"
            + "[class*=\"Blur\"],[class*=\"blur\"],[class*=\"Glassy\"],[class*=\"Glass_\"],"
            + "[class*=\"BackdropGlass\"]{-webkit-filter:none!important;filter:none!important}"
            + "[class*=\"AnimatedBackground\"],[class*=\"Animated_Background\"]"
            + "{animation:none!important;background-position:0 0!important}"
            + "html,body{scroll-behavior:auto!important}"
            + "video{object-fit:contain}";

    private SteamPerfPatch() {
    }

    public static void apply(Context context) {
        if (context == null) return;
        try {
            File uiDir = new File(SteamInstaller.getSteamDir(context), UI_DIR);
            if (!uiDir.isDirectory()) return;

            writeIfChanged(new File(uiDir, CSS_NAME), CSS);
            patchIndex(new File(uiDir, INDEX_NAME));
        } catch (Exception e) {
            Log.w(TAG, "Steam UI tuning skipped: " + e);
        }
    }

    /** Inlines the stylesheet only when the client replaced index.html with one that lacks it. */
    private static void patchIndex(File index) throws IOException {
        if (!index.isFile() || index.length() > 256 * 1024) return;
        String html = readText(index);
        if (html.contains(MARKER)) return;

        html = html.replaceAll("(?s)<style id=\"wlperf\"[^>]*>.*?</style>", "");
        html = html.replaceAll("<link[^>]*href=\"/perf\\.css\"[^>]*>(<!--WLBG_STEAM_PERF[^>]*-->)?", "");

        int head = html.indexOf("<head>");
        if (head < 0) return;

        String tag = "<style id=\"wlperf\" data-v=\"5\">" + CSS + "</style>";
        int at = head + "<head>".length();
        writeAtomically(index, (html.substring(0, at) + tag + html.substring(at))
                .getBytes(StandardCharsets.UTF_8));
        Log.i(TAG, "perf style re-inlined into " + INDEX_NAME);
    }

    private static void writeIfChanged(File file, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        if (file.isFile() && file.length() == bytes.length && readText(file).equals(content)) return;
        writeAtomically(file, bytes);
    }

    /** Steam may be reading the file while the menu is rebuilt, so the swap is a rename. */
    private static void writeAtomically(File file, byte[] data) throws IOException {
        File staging = new File(file.getParentFile(), file.getName() + ".wlnew");
        try (FileOutputStream fos = new FileOutputStream(staging)) {
            fos.write(data);
            fos.getFD().sync();
        }
        if (!staging.renameTo(file)) {
            try (FileOutputStream fos = new FileOutputStream(file)) {
                fos.write(data);
            }
            //noinspection ResultOfMethodCallIgnored
            staging.delete();
        }
    }

    private static String readText(File file) throws IOException {
        return new String(readAll(file), StandardCharsets.UTF_8);
    }

    private static byte[] readAll(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            byte[] data = new byte[(int) raf.length()];
            raf.readFully(data);
            return data;
        }
    }
}
