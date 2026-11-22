package com.winlator.cmod.core;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.xenvironment.ImageFs;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * Restores the CA trust store that Wine's Schannel needs for HTTPS.
 *
 * <p>Why this is needed: Wine implements TLS through GnuTLS ({@code aarch64-unix/secur32.so} dlopens
 * {@code libgnutls.so} and calls {@code gnutls_certificate_set_x509_system_trust}). GnuTLS does not read
 * {@code SSL_CERT_FILE} - the launcher exports that for OpenSSL consumers only. Its trust anchors come from the
 * path baked in at build time with {@code --with-default-trust-store-file}.
 *
 * <p>In this imagefs that path is
 * {@code /data/data/com.winlator/files/imagefs/usr/etc/tls/cert.pem}. The app's applicationId is
 * {@code com.winlator.mali} (flavor {@code standard}), so the directory {@code /data/data/com.winlator} does not
 * exist: GnuTLS loads zero anchors and every Schannel handshake fails verification. Steam's client talks HTTPS
 * through Schannel (steamclient.dll imports Secur32/Crypt32), so app details, the store API and workshop calls
 * fail while the library - which is local data - keeps working. The Gamepad UI renders its app page only once
 * {@code GetAppDetails(appid)} delivers data, which is why the "游戏介绍" page spins forever.
 *
 * <p>The bundle itself is present and complete: {@code <imagefs>/usr/etc/tls/cert.pem}, 233 KB, 150 certificates.
 * So the fix is only to point GnuTLS at a path that exists for this package. The stale string is 58 bytes and the
 * replacement is shorter, which allows a **same-length, in-place** patch: the new path plus NUL padding. Nothing
 * moves, no ELF offset changes, and the file size stays identical.
 *
 * <p>The patch is idempotent (a marker file records the target) and reversible (the original library is kept next
 * to it as {@code libgnutls.so.wlbak}). If the pattern is missing - a different imagefs build - nothing is touched.
 */
public final class WineTlsTrustFix {
    private static final String TAG = "WineTlsTrustFix";

    private static final String GNUTLS_RELATIVE = "usr/lib/libgnutls.so";
    private static final String BUNDLE_RELATIVE = "usr/etc/tls/cert.pem";
    /** The generic path OpenSSL/libcurl style consumers look for, kept in sync as a fallback. */
    private static final String OPENSSL_BUNDLE_RELATIVE = "usr/etc/ssl/certs/ca-certificates.crt";
    private static final String MARKER_RELATIVE = "usr/lib/.wltls-target";

    /** Compiled-in trust store of the shipped libgnutls.so (58 bytes). */
    private static final String STALE_PATH = "/data/data/com.winlator/files/imagefs/usr/etc/tls/cert.pem";

    private WineTlsTrustFix() {
    }

    public static void apply(Context context) {
        if (context == null) return;
        try {
            File root = ImageFs.find(context).getRootDir();
            File lib = new File(root, GNUTLS_RELATIVE);
            File bundle = new File(root, BUNDLE_RELATIVE);
            if (!lib.isFile() || !bundle.isFile()) return;

            // A package-relative path that is guaranteed to exist and fits in the stale slot.
            String targetPath = new File(context.getFilesDir(), "tls/ca.pem").getAbsolutePath();
            byte[] stale = STALE_PATH.getBytes(StandardCharsets.US_ASCII);
            byte[] target = targetPath.getBytes(StandardCharsets.US_ASCII);
            if (target.length > stale.length) {
                Log.w(TAG, "trust path too long for in-place patch: " + targetPath);
                return;
            }

            publishBundle(bundle, new File(targetPath), root);

            File marker = new File(root, MARKER_RELATIVE);
            if (marker.isFile() && targetPath.equals(readText(marker))) return;

            byte[] data = readAll(lib);
            int at = indexOf(data, stale, 0);
            if (at < 0) {
                Log.i(TAG, "trust path already rewritten or pattern absent - nothing to do");
                writeText(marker, targetPath);
                return;
            }

            byte[] patch = new byte[stale.length];
            System.arraycopy(target, 0, patch, 0, target.length);
            // Remaining bytes stay 0: the C string ends at the first NUL, the slot keeps its original width.
            System.arraycopy(patch, 0, data, at, patch.length);

            File backup = new File(lib.getParentFile(), lib.getName() + ".wlbak");
            if (!backup.isFile()) copyFile(lib, backup);

            writeAll(lib, data);
            writeText(marker, targetPath);
            Log.i(TAG, "GnuTLS trust store -> " + targetPath + " (" + (data.length) + " bytes, same size)");
        }
        catch (Exception e) {
            Log.w(TAG, "trust store fix skipped: " + e);
        }
    }

    /** The guest needs the bundle at {@code <files>/tls/ca.pem}; OpenSSL consumers also get the usual path. */
    private static void publishBundle(File bundle, File target, File root) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory()) parent.mkdirs();
        if (!target.isFile() || target.length() != bundle.length()) copyFile(bundle, target);

        File openssl = new File(root, OPENSSL_BUNDLE_RELATIVE);
        File opensslDir = openssl.getParentFile();
        if (opensslDir != null && !opensslDir.isDirectory()) opensslDir.mkdirs();
        if (!openssl.isFile() || openssl.length() != bundle.length()) copyFile(bundle, openssl);
    }

    private static void copyFile(File from, File to) throws IOException {
        try (FileInputStream in = new FileInputStream(from);
             FileOutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            out.getFD().sync();
        }
    }

    private static byte[] readAll(File file) throws IOException {
        try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
            long length = raf.length();
            if (length <= 0 || length > 64L * 1024 * 1024) throw new IOException("unexpected size " + length);
            byte[] data = new byte[(int) length];
            raf.readFully(data);
            return data;
        }
    }

    private static void writeAll(File file, byte[] data) throws IOException {
        File staging = new File(file.getParentFile(), file.getName() + ".wlnew");
        try (FileOutputStream out = new FileOutputStream(staging)) {
            out.write(data);
            out.getFD().sync();
        }
        if (!staging.renameTo(file)) {
            try (FileOutputStream out = new FileOutputStream(file)) {
                out.write(data);
            }
            //noinspection ResultOfMethodCallIgnored
            staging.delete();
        }
    }

    private static String readText(File file) {
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[512];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            return out.toString("UTF-8").trim();
        }
        catch (Exception e) {
            return "";
        }
    }

    private static void writeText(File file, String text) {
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        catch (Exception ignored) {
        }
    }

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
