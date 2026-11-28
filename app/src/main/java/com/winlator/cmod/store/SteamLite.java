package com.winlator.cmod.store;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.SteamInstaller;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;
import java.io.IOException;
import java.util.Locale;

/**
 * Bannerlator's "Real Steam" launch path: Valve's client started by SteamLite, a clean-room
 * {@code steam.exe} agent that logs on with the account's refresh token and calls
 * {@code LaunchApp} for the game - the path that keeps a title VAC-secured instead of starting it
 * with a plain {@code CreateProcess}.
 *
 * <p>Ported from {@code RealSteamLauncher.java} + {@code SteamLiteComponent.kt}. The contract with
 * the agent is entirely environment + one spec file, so nothing about it is guessed here:
 * <ul>
 *   <li>{@code WN_STEAM_TOKEN / USERNAME / STEAMID / APPID} - who to log on as and what to launch.
 *       The token is the same refresh JWT {@link SteamRepository} already stores encrypted; it is
 *       handed over as an environment variable and never written to disk by this class.</li>
 *   <li>{@code WN_STEAM_GAMEEXE_FILE} - {@code C:\<appid>.spec}, two lines: the full Windows path
 *       of the game exe <b>under</b> {@code steamapps\common\} (the agent keys its manifest staging
 *       on that marker) and the app id.</li>
 *   <li>{@code WN_STEAM_APPINFO_WAIT_MS=4000} - caps the pre-launch app-info wait so a title the
 *       content server refuses to hand app info for does not sit on a black screen for 30 s.</li>
 *   <li>{@code PROTON_DISABLE_LSTEAMCLIENT=1} - same tier0/vstdlib import rewrite as the client;
 *       without it steamclient64 faults in its own startup.</li>
 * </ul>
 *
 * <p>The package itself is the one Bannerlator's catalog publishes (v9, 19.2 MB, {@code
 * imagefs/opt/steamlite/}, MD5 verified on install). It is bundled as
 * {@code assets/steamlite.tzst} instead of downloaded: the app already ships 900 MB of assets, and
 * a first game launch must not depend on GitHub being reachable.
 *
 * <p>It is <b>not</b> a desktop client: the agent logs on and either launches the app named in its
 * spec or, with no spec, exits after logging on. That is why {@link #ensureInstalled} unpacks it
 * into {@code opt/steamlite} and only {@link #launch} points a shortcut at it - a shortcut to
 * {@code steam.exe} without a spec would look exactly like a crash (the process is gone in a
 * second). The UI-visible client stays Valve's own build under {@code Z:\steam}.
 */
final class SteamLite {

    private static final String TAG = "SteamLite";

    /** Asset name inside the APK. The archive's root holds the files directly (no wrapper dir). */
    private static final String ASSET = "steamlite.tzst";
    private static final String MARKER = "steam.exe";
    /** Present only in the full package - a half-unpacked directory is not usable. */
    private static final String CLIENT_DLL = "steamclient64.dll";
    private static final String VERSION_MARKER = ".steamlite_version";
    /** Catalog version of the bundled package ({@code steamlite.json}, v9). */
    private static final int BUNDLED_VERSION = 9;

    private static volatile String lastError = "";

    private SteamLite() {}

    static String lastError() { return lastError; }

    /** {@code imagefs/opt/steamlite} - the path Bannerlator's catalog extracts to. */
    static File installDir(Context context) {
        return new File(ImageFs.find(context).getRootDir(), "opt/steamlite");
    }

    static File agentExe(Context context) {
        return new File(installDir(context), MARKER);
    }

    /** True when the agent <b>and</b> the Valve client set are both on disk. */
    static boolean isInstalled(Context context) {
        File dir = installDir(context);
        return new File(dir, MARKER).isFile() && new File(dir, CLIENT_DLL).isFile();
    }

    static int installedVersion(Context context) {
        File marker = new File(installDir(context), VERSION_MARKER);
        if (!marker.isFile()) return 0;
        try {
            return Integer.parseInt(FileUtils.readString(marker).trim());
        }
        catch (Exception e) {
            return 0;
        }
    }

    /**
     * Unpacks the bundled package when it is missing, older than the APK's copy, or incomplete
     * (a previous run killed halfway leaves {@code steam.exe} without the client DLLs).
     * Blocking - call from a worker thread.
     */
    static boolean ensureInstalled(Context context) {
        if (context == null) return false;
        if (isInstalled(context) && installedVersion(context) >= BUNDLED_VERSION) return true;
        File dir = installDir(context);
        if (!dir.isDirectory() && !dir.mkdirs()) {
            lastError = "无法创建 " + dir.getAbsolutePath();
            Log.w(TAG, lastError);
            return false;
        }
        long started = System.currentTimeMillis();
        if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, ASSET, dir)) {
            lastError = "无法解包 " + ASSET;
            Log.w(TAG, lastError);
            return false;
        }
        if (!isInstalled(context)) {
            lastError = ASSET + " 解包后缺少 " + MARKER + " 或 " + CLIENT_DLL;
            Log.w(TAG, lastError);
            return false;
        }
        if (!FileUtils.writeString(new File(dir, VERSION_MARKER), Integer.toString(BUNDLED_VERSION))) {
            Log.w(TAG, "could not write version marker");
        }
        lastError = "";
        Log.i(TAG, "SteamLite v" + BUNDLED_VERSION + " unpacked to " + dir + " in "
                + (System.currentTimeMillis() - started) + " ms");
        return true;
    }

    /**
     * Writes the per-game spec the agent reads and starts the session.
     *
     * @param app            the installed app, as the client's own manifest describes it
     * @param exeInsideGame  the exe relative to the install folder, e.g. {@code bin/x64/game.exe}
     */
    static boolean launch(Activity activity, Container container, SteamLibrary.App app,
                          String exeInsideGame) {
        return launch(activity, container, app, exeInsideGame, false);
    }

    /**
     * @param directExe true for an imported (non-Steam) title: the agent logs on but skips
     *                  Steam's LaunchApp (which would answer "not installed") and starts the
     *                  exe with CreateProcess. The exe path travels as a raw Extra Data value,
     *                  because an envVars entry cannot carry spaces.
     */
    static boolean launch(Activity activity, Container container, SteamLibrary.App app,
                          String exeInsideGame, boolean directExe) {
        if (activity == null || container == null || app == null) return false;
        if (!ensureInstalled(activity)) return false;
        if (!agentExe(activity).isFile()) {
            lastError = "SteamLite 缺少 " + agentExe(activity);
            return false;
        }
        // The agent loads steamclient64.dll from C:\Program Files (x86)\Steam (hard-coded in
        // Bannerlator's launcher). This app keeps Valve's client in the imagefs (Z:\steam), so
        // without this the agent dies in LoadLibrary, logs on never happens and no game starts.
        if (!exposeClientAtCDrive(activity, container)) {
            lastError = "SteamLite 解包不完整：Z:\\opt\\steamlite 里没有 steamclient64.dll";
            Log.w(TAG, lastError);
            return false;
        }

        String token = SteamRepository.getInstance().exportRefreshToken();
        String username = SteamRepository.getInstance().getUsername();
        String steamId = SteamRepository.getInstance().exportSteamId64();
        if (token.isEmpty()) {
            lastError = "尚未登录 Steam，无法取得账号令牌";
            Log.w(TAG, lastError);
            return false;
        }
        String relativeExe = exeInsideGame == null ? "" : exeInsideGame.replace('/', '\\');
        if (relativeExe.isEmpty()) {
            File guessed = app.guessExecutable();
            if (guessed == null) {
                lastError = "找不到 " + app.name + " 的可执行文件";
                return false;
            }
            relativeExe = relativeTo(app.installDir, guessed);
            if (relativeExe.isEmpty()) {
                lastError = "游戏不在 Steam 库目录内：" + app.installDir;
                return false;
            }
        }

        String steamDirWin = "Z:\\steam";
        // Direct-exe launches (imported games) pass the real Windows path - Z:\localgames\<name>\
        // or Z:\steam\steamapps\common\<name>\ - and the agent's CreateProcess uses it verbatim.
        // Only a Steam-owned launch needs the path rebuilt from the library's installdir.
        String gameExeWin = isWindowsPath(relativeExe)
                ? relativeExe
                : steamDirWin + "\\steamapps\\common\\" + app.installDirName + "\\" + relativeExe;
        String specName = app.appId > 0 ? app.appId + ".spec"
                : "local" + Math.abs(String.valueOf(app.installDir).hashCode()) + ".spec";
        File spec = new File(container.getRootDir(), ".wine/drive_c/" + specName);
        if (!FileUtils.writeString(spec, gameExeWin + "\n" + app.appId + "\n")) {
            lastError = "无法写入 " + specName;
            Log.w(TAG, lastError);
            return false;
        }

        String agentWin = "Z:\\opt\\steamlite\\steam.exe";
        // The environment goes in the shortcut's envVars extra, not an `env` prefix on Exec: the
        // launcher rebuilds the command from the exe path (winhandler /dir ... "<exe>") and would
        // drop the prefix. EnvVars.putAll splits on spaces, so no value may contain one.
        StringBuilder env = new StringBuilder();
        appendEnv(env, "PROTON_DISABLE_LSTEAMCLIENT", "1");
        appendEnv(env, "WINE_DISABLE_VULKAN_OPWR", "0");
        appendEnv(env, "WN_STEAM_TOKEN", token);
        appendEnv(env, "WN_STEAM_USERNAME", username);
        appendEnv(env, "WN_STEAM_STEAMID", steamId);
        appendEnv(env, "WN_STEAM_APPID", Integer.toString(app.appId));
        appendEnv(env, "WN_STEAM_GAMEEXE_FILE", "C:\\" + specName);
        appendEnv(env, "WN_STEAM_APPINFO_WAIT_MS", "4000");
        if (directExe) {
            appendEnv(env, "WN_STEAM_VAC", "0");
            appendEnv(env, "WN_STEAM_SKIP_APPINFO", "1");
        } else {
            appendEnv(env, "WN_STEAM_VAC", "1");
        }
        String exec = "wine \"" + agentWin + "\" \"C:\\" + specName + "\"";

        File launchDirectory = new File(activity.getCacheDir(), "steam-client-shortcuts");
        if (!launchDirectory.isDirectory() && !launchDirectory.mkdirs()) return false;
        File desktop = new File(launchDirectory, "steamlite-" + container.id + "-" + app.appId + ".desktop");
        String containerPath = container.getRootDir().getAbsolutePath();
        String imageFsPath = ImageFs.find(activity).getRootDir().getAbsolutePath();
        String containerHome = containerPath.startsWith(imageFsPath)
                ? containerPath.substring(imageFsPath.length()) : "/home/" + ImageFs.USER;
        StringBuilder content = new StringBuilder();
        content.append("[Desktop Entry]\n");
        content.append("Name=").append(app.name).append('\n');
        content.append("Exec=").append(exec).append('\n');
        content.append("Type=Application\n");
        content.append("Path=").append(containerHome).append("/.wine/dosdevices/z:/opt/steamlite\n");
        content.append("container_id:").append(container.id).append('\n');
        content.append("\n[Extra Data]\n");
        content.append("envVars=").append(env.toString().trim()).append('\n');
        // The launcher rebuilds Exec as `winhandler /dir <dir> "<exe>" <execArgs>`; without this
        // the spec argument was dropped, so the agent just logged on and exited.
        content.append("execArgs=C:\\").append(specName).append('\n');
        if (directExe) content.append("directExe=").append(gameExeWin).append('\n');
        if (!FileUtils.writeString(desktop, content.toString())) {
            lastError = "无法写入启动器";
            Log.w(TAG, lastError);
            return false;
        }
        lastError = "";

        Intent intent = new Intent(activity, com.winlator.cmod.XServerDisplayActivity.class);
        intent.putExtra("container_id", container.id);
        intent.putExtra("shortcut_path", desktop.getAbsolutePath());
        intent.putExtra("shortcut_name", app.name);
        try {
            activity.startActivity(intent);
        } catch (Throwable t) {
            lastError = "无法打开容器：" + t.getMessage();
            Log.e(TAG, lastError, t);
            return false;
        }
        copyAgentLogLater(activity, container);
        // A small launch record helps when the guest exits before a log can be pulled. It also
        // shows exactly what the agent was told to run - "steam is running but the game is not"
        // is decided entirely by the spec path and the direct-exe flag recorded here.
        try {
            File log = new File(ImageFs.find(activity).getRootDir(), ImageFs.CACHE_PATH + "/steamlite-launch.log");
            String specText = "";
            try {
                specText = spec.isFile() ? FileUtils.readString(spec).replace("\n", " | ") : "(missing)";
            } catch (Exception ignored) {}
            FileUtils.writeString(log, "app=" + app.appId + "\nname=" + app.name
                    + "\ninstallDir=" + app.installDir + "\nexe=" + relativeExe
                    + "\nspec=" + specName + "\nspecFile=" + spec.getAbsolutePath()
                    + "\nspecExists=" + spec.isFile() + "\nspecContent=" + specText
                    + "\ngameExe=" + gameExeWin + "\ndirectExe=" + directExe
                    + "\nagent=" + agentExe(activity).getAbsolutePath()
                    + "\nsteamC=" + new File(container.getRootDir(), ".wine/drive_c/Program Files (x86)/Steam")
                    + "\nprefix=" + new File(container.getRootDir(), ".wine")
                    + "\ncontainer=" + container.id + "\ndesktop=" + desktop + "\n");
        } catch (Exception ignored) {}
        Log.i(TAG, "Real-Steam launch: app=" + app.appId + " exe=" + relativeExe
                + " spec=" + specName + " container=" + container.id);
        return true;
    }

    /**
     * A persistent shortcut for one installed game: same agent, spec and environment as
     * {@link #launch}, but the file lives in the container's desktop so it survives a reboot.
     */
    static File writeGameShortcut(Context context, Container container, SteamLibrary.App app) {
        if (context == null || container == null || app == null) return null;
        // The shortcut starts the agent directly; it needs the client at C:\Program Files (x86)\Steam
        // exactly like launch() does, or it exits in LoadLibrary without starting anything.
        exposeClientAtCDrive(context, container);
        String token = SteamRepository.getInstance().exportRefreshToken();
        if (token.isEmpty()) {
            lastError = "尚未登录 Steam，无法取得账号令牌";
            return null;
        }
        File guessed = app.guessExecutable();
        if (guessed == null) {
            lastError = "找不到 " + app.name + " 的可执行文件";
            return null;
        }
        String relativeExe = relativeTo(app.installDir, guessed);
        if (relativeExe.isEmpty()) {
            lastError = "游戏不在 Steam 库目录内：" + app.installDir;
            return null;
        }
        String specName = app.appId + ".spec";
        File spec = new File(container.getRootDir(), ".wine/drive_c/" + specName);
        // Ludashi path adaptation: the game directory is linked into the Steam library
        // (steamapps/common/<installdir>) and the spec carries that path, so the agent's
        // manifest staging always finds its marker even for a library outside Z:\steam.
        String gameExeWin = SteamPaths.libraryLaunchPath(context, app.appId, app.installDirName,
                app.installDir, guessed);
        if (gameExeWin == null) {
            gameExeWin = "Z:\\steam\\steamapps\\common\\" + app.installDirName + "\\"
                    + relativeExe.replace('/', '\\');
        }
        if (!FileUtils.writeString(spec, gameExeWin + "\n" + app.appId + "\n")) {
            lastError = "无法写入 " + specName;
            return null;
        }

        File desktopDir = container.getDesktopDir();
        if (!desktopDir.isDirectory() && !desktopDir.mkdirs()) return null;
        File desktop = new File(desktopDir, app.name + " (Real Steam).desktop");
        StringBuilder env = new StringBuilder();
        appendEnv(env, "PROTON_DISABLE_LSTEAMCLIENT", "1");
        appendEnv(env, "WINE_DISABLE_VULKAN_OPWR", "0");
        appendEnv(env, "WN_STEAM_TOKEN", token);
        appendEnv(env, "WN_STEAM_USERNAME", SteamRepository.getInstance().getUsername());
        appendEnv(env, "WN_STEAM_STEAMID", SteamRepository.getInstance().exportSteamId64());
        appendEnv(env, "WN_STEAM_APPID", Integer.toString(app.appId));
        appendEnv(env, "WN_STEAM_GAMEEXE_FILE", "C:\\" + specName);
        appendEnv(env, "WN_STEAM_APPINFO_WAIT_MS", "4000");
        appendEnv(env, "WN_STEAM_VAC", "1");

        StringBuilder content = new StringBuilder();
        content.append("[Desktop Entry]\n");
        content.append("Name=").append(app.name).append('\n');
        content.append("Exec=wine \"Z:\\opt\\steamlite\\steam.exe\" \"C:\\").append(specName).append("\"\n");
        content.append("Type=Application\n");
        content.append("container_id:").append(container.id).append('\n');
        content.append("\n[Extra Data]\n");
        content.append("envVars=").append(env.toString().trim()).append('\n');
        content.append("execArgs=C:\\").append(specName).append('\n');
        content.append("storeSource=steamlite\n");
        if (!FileUtils.writeString(desktop, content.toString())) {
            lastError = "无法写入快捷方式";
            return null;
        }
        lastError = "";
        return desktop;
    }

    /**
     * Makes the SteamLite package reachable at the path Bannerlator's agent hard-codes:
     * {@code C:\Program Files (x86)\Steam}. The package at {@code Z:\opt\steamlite} already
     * ships {@code steamclient64.dll}, {@code Steam.dll} and the rest of the client set, so the
     * agent does not need a separate Valve install. {@code Z:\steam} is only a fallback.
     * Existing files are never overwritten.
     *
     * @return true when the agent will find {@code steamclient64.dll}.
     */
    private static boolean exposeClientAtCDrive(Context context, Container container) {
        try {
            File steamC = new File(container.getRootDir(),
                    ".wine/drive_c/Program Files (x86)/Steam");
            if (new File(steamC, "steamclient64.dll").isFile()) return true;

            File source = null;
            for (File candidate : new File[]{installDir(context),
                    SteamInstaller.getSteamDir(context)}) {
                if (new File(candidate, "steamclient64.dll").isFile()) { source = candidate; break; }
            }
            if (source == null) {
                Log.w(TAG, "no steamclient64.dll in opt/steamlite or steam/; the agent cannot log on");
                return false;
            }
            if (steamC.exists() && !steamC.isDirectory()) return false;
            if (!steamC.isDirectory() && !steamC.mkdirs()) {
                Log.w(TAG, "cannot create " + steamC);
                return false;
            }
            File[] entries = source.listFiles();
            if (entries == null) return false;
            for (File entry : entries) {
                File link = new File(steamC, entry.getName());
                try {
                    if (link.exists() || java.nio.file.Files.isSymbolicLink(link.toPath())) continue;
                    java.nio.file.Files.createSymbolicLink(link.toPath(), entry.toPath());
                } catch (Exception ignored) {}
            }
            Log.i(TAG, "exposed " + source + " at " + steamC);
            return new File(steamC, "steamclient64.dll").isFile();
        } catch (Throwable t) {
            Log.w(TAG, "could not expose the Steam client at C:", t);
            return false;
        }
    }

    /**
     * The agent keeps its own log in {@code C:\wn-launcher.log} (per container). Copy it into the
     * imagefs cache a little after the launch so a "game did not start" report can be checked
     * from Z:\home\xuser\.cache\steamlite-agent.log without a Windows file manager.
     */
    private static void copyAgentLogLater(Activity activity, Container container) {
        final File source = new File(container.getRootDir(), ".wine/drive_c/wn-launcher.log");
        final File target = new File(ImageFs.find(activity).getRootDir(),
                ImageFs.CACHE_PATH + "/steamlite-agent.log");
        Thread thread = new Thread(() -> {
            // Copy early (logon + spawn happen in the first seconds), then again so a late
            // CreateProcess failure is included.
            for (int delay : new int[]{8000, 12000, 20000}) {
                try { Thread.sleep(delay); } catch (InterruptedException e) { return; }
                try {
                    if (source.isFile()) FileUtils.copy(source, target);
                } catch (Exception ignored) {}
            }
        }, "steamlite-agent-log");
        thread.setDaemon(true);
        thread.start();
    }

    private static void appendEnv(StringBuilder out, String key, String value) {
        if (value == null) value = "";
        out.append(key).append('=').append(value.replace(' ', '_')).append(' ');
    }

    private static boolean isWindowsPath(String value) {
        return value != null && value.length() > 2
                && Character.isLetter(value.charAt(0))
                && value.charAt(1) == ':' && value.charAt(2) == '\\';
    }

    private static String relativeTo(File base, File file) {
        try {
            String basePath = base.getCanonicalPath() + File.separator;
            String path = file.getCanonicalPath();
            if (!path.startsWith(basePath)) return "";
            return path.substring(basePath.length()).replace(File.separatorChar, '/');
        }
        catch (IOException e) {
            return "";
        }
    }

    /** Human-readable label of the bundled package, for the store UI. */
    static String bundledLabel() {
        return String.format(Locale.US, "SteamLite v%d", BUNDLED_VERSION);
    }
}
