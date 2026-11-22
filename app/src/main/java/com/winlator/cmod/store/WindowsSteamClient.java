package com.winlator.cmod.store;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.SteamInstaller;
import com.winlator.cmod.core.VdfParser;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Valve's Windows Steam client, installed the way Bannerlator installs it
 * ({@code WindowsSteamClient.kt}): the 64-bit starter is fetched from Valve's own update service
 * and the client updates itself into a full installation on its first start.
 *
 * <p>This replaces the 275 MB client that used to be shipped inside the APK as
 * {@code assets/steam.tzst}. The reasons are the same ones Bannerlator documents:
 * <ul>
 *   <li>Valve's starter is 2.6 MB and always the current build - a bundled client is stale the day
 *       it is packaged and Valve refuses to log in on old builds ("Steam needs to be online to
 *       update").</li>
 *   <li>The bundle had to be extracted into the imagefs on install, so every user paid 275 MB of
 *       APK and a multi-minute unpack before the first launch, whether or not they used Steam.</li>
 *   <li>The starter carries Valve's {@code kvsign2} signature, so it can be verified before it is
 *       written: size and SHA-256 come from the same signed manifest.</li>
 * </ul>
 *
 * <p>The client still lands in the same place - {@code <imagefs>/steam}, reached as
 * {@code Z:\steam} - so the registry keys ({@link SteamInstaller#applyRegistry}), the start-menu
 * batches and the library scan ({@link SteamLibrary}) keep working unchanged.
 *
 * <p>The manifest is {@code https://client-update.steamstatic.com/steam_client_win64}: a VDF
 * document whose {@code win64 → steam_win64} node holds {@code file}, {@code size} and
 * {@code sha2} of the starter zip. The zip itself starts 20 bytes in (Valve prefixes it with their
 * own header), which is why extraction seeks the first local file header instead of trusting
 * offset zero.
 */
public final class WindowsSteamClient {

    private static final String TAG = "WindowsSteamClient";

    public static final String CLIENT_HOST = "https://client-update.steamstatic.com/";
    private static final String CLIENT_MANIFEST = "steam_client_win64";

    /** The shortcut Bannerlator writes; kept identical so the two builds describe the same entry. */
    public static final String SHORTCUT_NAME = "Windows Steam Client x64";
    public static final String STORE_SOURCE = "windows_steam";

    /**
     * Start options of Bannerlator's 64-bit client shortcut. Every switch is parsed by
     * steamclient.dll and passed to steamwebhelper; the sandbox and hang-timeout switches exist
     * because their kernel objects are missing or too slow under Wine, and {@code -cef-disable-gpu}
     * is dropped when the container renders on the GPU (see {@link #withoutCefDisableGpu}).
     */
    public static final String EXEC_ARGS =
            "-nocrashmonitor -noshaders -no-shared-textures -cef-single-process -cef-in-process-gpu "
            + "-cef-disable-sandbox -disable-winh264 -no-cef-sandbox -vrdisable -cef-disable-breakpad "
            + "-cef-disable-gpu";

    public static final String ENV_DISABLE_LSTEAMCLIENT = "PROTON_DISABLE_LSTEAMCLIENT";
    /** {@code 0} turns Proton's other-process window rendering back on for the client. */
    public static final String ENV_OTHER_PROCESS_RENDERING = "WINE_DISABLE_VULKAN_OPWR";

    private static final String VERSION_FILE = ".windows_steam_version";

    public interface Progress {
        void onProgress(int percent);
    }

    public enum Result { INSTALLED, ALREADY_INSTALLED, FAILED }

    private WindowsSteamClient() {}

    /** True once a steam.exe sits in the imagefs folder. */
    public static boolean isInstalled(Context context) {
        return context != null && SteamInstaller.getSteamExe(context).isFile();
    }

    /** The Valve manifest version that produced the installed starter, or 0 when unknown. */
    public static long installedVersion(Context context) {
        File marker = new File(SteamInstaller.getSteamDir(context), VERSION_FILE);
        if (!marker.isFile()) return 0;
        try {
            return Long.parseLong(FileUtils.readString(marker).trim());
        }
        catch (Exception e) {
            return 0;
        }
    }

    /**
     * Downloads Valve's 64-bit starter into the imagefs when it is missing. Blocking: call from a
     * worker thread. Returns {@link Result#ALREADY_INSTALLED} without touching the network when a
     * 64-bit {@code steam.exe} is already there.
     */
    public static Result ensureClient(Context context, Progress progress) {
        File dir = SteamInstaller.getSteamDir(context);
        File exe = new File(dir, "steam.exe");
        if (exe.isFile() && peMachine(exe) == 0x8664) return Result.ALREADY_INSTALLED;

        String error = downloadStarter(context, dir, progress);
        if (error != null) {
            Log.w(TAG, "starter download failed: " + error);
            return Result.FAILED;
        }
        if (peMachine(exe) != 0x8664) {
            Log.w(TAG, "downloaded steam.exe is not the 64-bit client");
            return Result.FAILED;
        }
        return Result.INSTALLED;
    }

    /** Last failure message, for the UI that calls {@link #ensureClient}. */
    private static volatile String lastError = "";
    public static String lastError() { return lastError; }

    /** Valve's manifest → the {@code steam_win64} package → {@code steam.exe} in {@code dir}. */
    private static String downloadStarter(Context context, File dir, Progress progress) {
        String manifestText;
        try {
            manifestText = httpText(CLIENT_HOST + CLIENT_MANIFEST);
        }
        catch (IOException e) {
            return lastError = "无法连接 Steam 更新服务器（" + e.getMessage() + "）";
        }

        VdfParser.Node root = VdfParser.parse(manifestText);
        VdfParser.Node win64 = root.node("win64");
        VdfParser.Node pkg = win64 == null ? null : win64.node("steam_win64");
        String name = pkg == null ? "" : pkg.string("file");
        String sha2 = pkg == null ? "" : pkg.string("sha2").toLowerCase(Locale.US);
        long size = pkg == null ? -1 : pkg.number("size", -1);
        long version = win64 == null ? 0 : win64.number("version", 0);
        if (name.isEmpty() || sha2.isEmpty() || name.contains("/") || name.contains("..")) {
            return lastError = "Steam 更新清单中没有 64 位客户端";
        }

        File zip = new File(context.getCacheDir(), "steam_win64.zip.part");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            HttpURLConnection connection = open(CLIENT_HOST + name);
            try {
                if (connection.getResponseCode() != 200) {
                    return lastError = "Steam 更新服务器返回 " + connection.getResponseCode();
                }
                long total = size > 0 ? size : connection.getContentLengthLong();
                long done = 0;
                int shown = -1;
                try (InputStream in = connection.getInputStream();
                     OutputStream out = new FileOutputStream(zip)) {
                    byte[] buffer = new byte[64 * 1024];
                    while (true) {
                        int read = in.read(buffer);
                        if (read < 0) break;
                        out.write(buffer, 0, read);
                        digest.update(buffer, 0, read);
                        done += read;
                        if (total > 0 && progress != null) {
                            int percent = (int) Math.min(100, done * 100 / total);
                            if (percent != shown) {
                                shown = percent;
                                progress.onProgress(percent);
                            }
                        }
                    }
                }
                if (size > 0 && done != size) {
                    return lastError = "下载被中断（" + done + " / " + size + " 字节）";
                }
            } finally {
                connection.disconnect();
            }

            String actual = hex(digest.digest());
            if (!actual.equals(sha2)) {
                return lastError = "下载文件与 Valve 清单校验不符";
            }
            Log.i(TAG, name + ": " + size + " bytes, sha256 " + actual + " (= Valve manifest)");

            if (!dir.isDirectory() && !dir.mkdirs()) {
                return lastError = "无法创建 " + dir.getAbsolutePath();
            }
            long offset = firstEntryOffset(zip);
            if (offset < 0) return lastError = "下载内容不是 zip 包";
            String error = extractZipFrom(zip, offset, dir);
            if (error != null) return lastError = error;
            writeVersion(dir, version);
            return null;
        }
        catch (Exception e) {
            Log.w(TAG, "download failed", e);
            return lastError = "下载失败（" + e.getMessage() + "）";
        }
        finally {
            if (zip.exists() && !zip.delete()) Log.w(TAG, "could not delete " + zip);
        }
    }

    private static void writeVersion(File dir, long version) {
        if (!FileUtils.writeString(new File(dir, VERSION_FILE), Long.toString(version))) {
            Log.w(TAG, "could not write version marker");
        }
    }

    /** Offset of the zip's first local file header, or -1. Valve's packages have 20 bytes in front. */
    private static long firstEntryOffset(File zip) throws IOException {
        byte[] head = new byte[64 * 1024];
        int read = 0;
        try (InputStream in = new java.io.FileInputStream(zip)) {
            while (read < head.length) {
                int n = in.read(head, read, head.length - read);
                if (n <= 0) break;
                read += n;
            }
        }
        for (int i = 0; i + 3 < read; i++) {
            if (head[i] == 0x50 && head[i + 1] == 0x4B && head[i + 2] == 0x03 && head[i + 3] == 0x04) {
                return i;
            }
        }
        return -1;
    }

    private static String extractZipFrom(File zip, long offset, File dir) {
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(zip, "r")) {
            raf.seek(offset);
            String root = dir.getCanonicalPath() + File.separator;
            try (ZipInputStream zin = new ZipInputStream(new java.io.BufferedInputStream(
                    new java.io.FileInputStream(raf.getFD())))) {
                ZipEntry entry;
                while ((entry = zin.getNextEntry()) != null) {
                    File target = new File(dir, entry.getName());
                    if (!target.getCanonicalPath().startsWith(root)) continue;
                    if (entry.isDirectory()) {
                        target.mkdirs();
                        continue;
                    }
                    File parent = target.getParentFile();
                    if (parent != null) parent.mkdirs();
                    File temporary = new File(parent, target.getName() + ".bl-tmp");
                    try (OutputStream out = new FileOutputStream(temporary)) {
                        byte[] buffer = new byte[64 * 1024];
                        int n;
                        while ((n = zin.read(buffer)) > 0) out.write(buffer, 0, n);
                    }
                    if (target.exists() && !target.delete()) {
                        temporary.delete();
                        return "无法覆盖 " + target.getName();
                    }
                    if (!temporary.renameTo(target)) {
                        temporary.delete();
                        return "无法写入 " + target.getName();
                    }
                }
            }
        }
        catch (IOException e) {
            return "解包失败（" + e.getMessage() + "）";
        }
        return null;
    }

    /**
     * Writes the container's shortcut for the client, with Bannerlator's start options and the two
     * environment variables its launch needs:
     * <ul>
     *   <li>{@code PROTON_DISABLE_LSTEAMCLIENT=1} - otherwise the layer rewrites steamclient64's
     *       tier0/vstdlib imports to ntdll, which has no {@code g_pMemAllocSteam}, and the client
     *       dies with "There was a problem with your Steam installation".</li>
     *   <li>{@code WINE_DISABLE_VULKAN_OPWR=0} - the client's Chromium pages are drawn by one
     *       process into a window owned by another; our layers disable that path by default.</li>
     * </ul>
     * Returns the shortcut file, or null when the client is not installed yet.
     */
    public static File writeShortcut(Context context, Container container, boolean gpuRendering) {
        if (context == null || container == null) return null;
        if (!SteamInstaller.getSteamExe(context).isFile()) return null;

        String guestPath = "Z:\\steam\\steam.exe";
        String execArgs = gpuRendering ? withoutCefDisableGpu(EXEC_ARGS) : EXEC_ARGS;
        File desktopDir = container.getDesktopDir();
        if (!desktopDir.isDirectory() && !desktopDir.mkdirs()) return null;
        File file = new File(desktopDir, SHORTCUT_NAME + ".desktop");
        StringBuilder content = new StringBuilder();
        content.append("[Desktop Entry]\n");
        content.append("Name=").append(SHORTCUT_NAME).append('\n');
        content.append("Exec=wine \"").append(guestPath).append("\"\n");
        content.append("Icon=").append(SHORTCUT_NAME).append('\n');
        content.append("Type=Application\n");
        content.append("StartupWMClass=explorer\n");
        content.append("\n");
        content.append("[Extra Data]\n");
        content.append("storeSource=").append(STORE_SOURCE).append('\n');
        content.append("launchMode=Raw\n");
        // The launcher rebuilds the command from the exe path and ignores an `env` prefix on Exec,
        // so the environment has to travel in the shortcut's own envVars extra (space-separated
        // KEY=VALUE pairs, read by EnvVars.putAll).
        content.append("envVars=").append(ENV_DISABLE_LSTEAMCLIENT).append("=1 ")
                .append(ENV_OTHER_PROCESS_RENDERING).append("=0\n");
        content.append("execArgs=").append(execArgs).append('\n');
        if (!FileUtils.writeString(file, content.toString())) {
            Log.w(TAG, "could not write shortcut");
            return null;
        }
        return file;
    }

    /** {@link #EXEC_ARGS} without {@code -cef-disable-gpu}, for sessions that render on the GPU. */
    public static String withoutCefDisableGpu(String args) {
        if (args == null) return "";
        StringBuilder out = new StringBuilder();
        for (String part : args.trim().split("\\s+")) {
            if (part.isEmpty() || part.equalsIgnoreCase("-cef-disable-gpu")) continue;
            if (out.length() > 0) out.append(' ');
            out.append(part);
        }
        return out.toString();
    }

    /** True for the shortcut this class writes. */
    public static boolean isWindowsSteamShortcut(Shortcut shortcut) {
        return shortcut != null && STORE_SOURCE.equals(shortcut.getExtra("storeSource"));
    }

    /** {@code 0x8664} for a 64-bit PE, {@code 0x014c} for 32-bit, {@code 0} when it cannot be read. */
    static int peMachine(File file) {
        if (file == null || !file.isFile()) return 0;
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "r")) {
            if (raf.length() < 0x40) return 0;
            raf.seek(0x3C);
            int peOffset = Integer.reverseBytes(raf.readInt());
            if (peOffset <= 0 || peOffset + 6 > raf.length()) return 0;
            raf.seek(peOffset);
            if (raf.readByte() != 'P' || raf.readByte() != 'E') return 0;
            raf.skipBytes(2);
            return raf.readUnsignedShort() & 0xFFFF;
        }
        catch (IOException e) {
            return 0;
        }
    }

    private static String httpText(String url) throws IOException {
        HttpURLConnection connection = open(url);
        try {
            int code = connection.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream in = connection.getInputStream()) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[16 * 1024];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
                return new String(out.toByteArray(), "UTF-8");
            }
        }
        finally {
            connection.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(30_000);
        connection.setInstanceFollowRedirects(true);
        connection.setRequestProperty("User-Agent", "Valve/Steam HTTP Client 1.0");
        return connection;
    }

    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(String.format(Locale.US, "%02x", b));
        return out.toString();
    }
}
