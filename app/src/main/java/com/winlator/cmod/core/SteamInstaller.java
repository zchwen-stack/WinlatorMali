package com.winlator.cmod.core;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;
import java.util.Locale;

/**
 * Steam inside a container, the way Steamlator (slaker222/Steamlator) ships it.
 *
 * Steamlator bakes an installed Steam client into its imagefs, at the imagefs root, so the guest reaches it through
 * the Z: drive - the Z: link points at the imagefs root (container.getRootDir() + "/../.."), which is exactly the
 * layout used here. This class therefore reads the client from that same place instead of installing anything:
 * there is no download, no bootstrapper and no per-container copy. Every container sees the same Z:\steam.
 *
 * What still has to be done at runtime is what a Steam installation writes to the registry: the client looks up its
 * own install path there, and without those keys it treats itself as not installed and starts the bootstrapper again.
 * The keys written below are the ones Valve's own installer creates, pointing at the client inside the imagefs.
 */
public abstract class SteamInstaller {
    private static final String TAG = "SteamInstaller";

    /** The Steam client, at the imagefs root - the same path Steamlator uses, reached by the guest as Z:\steam. */
    private static final String STEAM_DIR = "steam";
    private static final String STEAM_EXE = "steam.exe";

    /** The path the guest sees. Z: is the imagefs root, so this is how the client is addressed from inside Wine. */
    private static final String STEAM_GUEST_DIR = "Z:\\steam";
    private static final String STEAM_GUEST_EXE = "Z:\\steam\\steam.exe";

    /**
     * How the Steam client draws its Chromium UI. Every switch below is parsed by steamclient.dll itself
     * ({@code strings steamclient.dll | grep '^-cef-'}) and translated 1:1 into a Chromium switch for
     * steamwebhelper.exe, so none of them is a guessed incantation:
     *
     * <pre>
     *   -cef-force-gpu               -> --ignore-gpu-blocklist
     *   -cef-disable-gpu             -> --disable-gpu
     *   -cef-disable-gpu-compositing -> --disable-gpu-compositing
     *   -cef-single-process          -> --single-process
     *   -cef-in-process-gpu          -> --in-process-gpu
     *   -cef-disable-js-logging      -> --log-severity=disable
     *   -cef-disable-hang-timeouts   -> --disable-hang-monitor
     * </pre>
     */
    public enum LaunchProfile {
        /**
         * GPU rasterisation <b>and</b> GPU compositing. This is the fast path: tiles are rasterised by Skia on the
         * GPU and the frame is composited there too, instead of every tile being read back and blended on the CPU.
         *
         * <p>The one Wine-specific adaptation lives in the batch file: {@code dcomp} is disabled via
         * WINEDLLOVERRIDES. Chromium presents through DirectComposition whenever the DLL is present, and Wine's
         * dcomp accepts the calls but does not composite - which is exactly the "Steam opens to a black or
         * permanently white window" failure. With the DLL unavailable Chromium falls back to its other GPU
         * presenter (a plain DXGI flip-model swap chain), which DXVK implements properly.
         */
        GPU("steam.bat", "C:\\windows\\steam.bat", false, false, false),

        /**
         * Same renderer as {@link #GPU}, but the client boots straight into Big Picture ({@code -gamepadui}).
         * The desktop client is a second full CEF page with its own heap, its own V8 isolate and its own paint
         * loop; on a translated CPU that is the difference between one heavy UI and two, which is why booting
         * straight into Big Picture is the console profile. Compositing stays on the GPU as well - the Gamepad UI
         * is one full-screen page, and its start-up logo is a video texture that is far cheaper to blend on the
         * GPU than to read back and composite on the CPU.
         */
        BIGPICTURE("steam-bigpicture.bat", "C:\\windows\\steam-bigpicture.bat", true, false, false),

        /**
         * GPU rasterisation with software compositing ({@code -cef-disable-gpu-compositing}). This is the profile
         * the previous build used as its default: slower, but it comes up even when the GPU presenter cannot
         * create a swap chain for a Wine window.
         */
        COMPAT("steam-safe.bat", "C:\\windows\\steam-safe.bat", false, true, false),

        /** No GPU in CEF at all ({@code -cef-disable-gpu}) - last resort for drivers where the GPU process dies. */
        SOFT("steam-soft.bat", "C:\\windows\\steam-soft.bat", false, true, true),

        /**
         * Kept as an explicit menu entry for "single process" - it predates vc51, when this was the only profile
         * that ran CEF in one process. Since vc51 <b>every</b> profile adds {@code -cef-single-process} and
         * {@code -cef-in-process-gpu} through {@link #ARGS_COMMON}; this one now differs from {@link #SOFT} only
         * in that it keeps GPU compositing flags off while disabling the GPU entirely, which is the combination
         * Steamlator's own launcher uses.
         */
        SINGLE("steam-single.bat", "C:\\windows\\steam-single.bat", false, false, true);

        private final String batchFileName;
        private final String batchGuestPath;
        private final boolean bigPicture;
        private final boolean softwareCompositing;
        private final boolean softwareGpu;

        LaunchProfile(String batchFileName, String batchGuestPath, boolean bigPicture,
                      boolean softwareCompositing, boolean softwareGpu) {
            this.batchFileName = batchFileName;
            this.batchGuestPath = batchGuestPath;
            this.bigPicture = bigPicture;
            this.softwareCompositing = softwareCompositing;
            this.softwareGpu = softwareGpu;
        }

        public String getBatchFileName() {
            return batchFileName;
        }

        public String getBatchGuestPath() {
            return batchGuestPath;
        }

        public boolean isBigPicture() {
            return bigPicture;
        }

        /** True when the frame is composited on the CPU, i.e. when dcomp must not be touched. */
        public boolean isSoftwareCompositing() {
            return softwareCompositing;
        }

        public boolean isSoftwareGpu() {
            return softwareGpu;
        }
    }

    /**
     * The shared part of every profile, checked against <b>this</b> client with
     * {@code strings steamclient.dll | grep '^-cef-'}. That matters more than it sounds: this build (the one
     * Steamlator ships) carries the 2025 whitelist of 28 switches, and a {@code -cef-} switch that is not on it
     * is dropped before steamwebhelper ever sees it. The 2026 client carries a different list - it has
     * {@code -cef-disable-site-isolation} but has lost {@code -cef-single-process}. Passing a switch from the
     * other list is not an error, it just does nothing, so only the ones below are sent.
     *
     * <ul>
     *   <li>{@code -cef-disable-sandbox} + {@code -no-cef-sandbox}: both map to {@code --no-sandbox}. The renderer
     *       sandbox needs kernel objects Wine does not implement, so a sandboxed child fails at start-up and is
     *       retried - which is a process leak. Steamlator ships both spellings; they are cheap and idempotent.</li>
     *   <li>{@code -cef-disable-renderer-restart}: the browser relaunches a dead renderer immediately, and on a
     *       translated CPU the relaunch is slow enough to miss the client's own deadline, so the supervisor adds
     *       a restart of its own ({@code PushCommand: Restarting webhelper process due to IPC timeout}, then
     *       {@code Restart webhelper process, counter N}). A white page can be recovered by reopening the window;
     *       a restart loop cannot. This is the switch that stops the loop.</li>
     *   <li>{@code -cef-disable-occlusion}: Wine reports window visibility unreliably, and CEF stops painting when
     *       it believes the window is occluded - the "Steam opens but the page never appears" case.</li>
     *   <li>{@code -cef-disable-hang-timeouts}: CEF's own watchdog kills a renderer that has not answered in time.
     *       Under translation a cold page load routinely exceeds that deadline, and every kill is a restart the
     *       supervisor has to clean up.</li>
     *   <li>{@code -cef-disable-js-logging}: maps to {@code --log-severity=disable}. The UI logs on every route
     *       change and each line is formatted, written to stderr and pushed through Wine's debug channel - real
     *       work when every instruction is translated.</li>
     *   <li>{@code -cef-disable-breakpad}: no {@code crashpad_handler.exe} sits beside libcef, so the in-process
     *       handler writes its minidump through a Wine path that usually fails - on the crash path, holding the UI
     *       thread. Turning it off costs nothing: the client's own restart counter still records the crash.</li>
     *   <li>{@code -no-dwrite}: Wine's DirectWrite is slow and its font fallback differs from Windows; the native
     *       shell (login, friends, dialogs) renders text through GDI instead.</li>
     *   <li>{@code -noshaders} / {@code -no-shared-textures}: keeps the overlay off the shared-texture path, which
     *       is the one that flickers under Wine, and stops shader pre-caching from competing for the disk.</li>
     *   <li>{@code -noipv6}: the client recorded {@code ipv6check_http_state = bad} and
     *       {@code ipv6check_udp_state = bad} on the machine it was captured from. Steam probes IPv6 on every
     *       start and waits out the timeout before falling back to IPv4 - dead time in front of the login screen
     *       and on every store page.</li>
     * </ul>
     *
     * <p><b>Not sent, because this client does not parse them:</b> {@code -cef-disable-site-isolation} (the 2025
     * list has no site-isolation string at all - the 2026 build does), {@code -cef-disable-logging},
     * {@code -cef-disable-gpu-sandbox}. They were in previous builds and did nothing; leaving them in only made
     * the launcher look like it was doing more than it was. The consequence is worth stating plainly: without
     * site isolation off, the store, library and community frames each get their own renderer, which is why this
     * client's helper count sits higher than the 2026 one.
     *
 * <p><b>Dropped on purpose:</b> {@code -nocrashmonitor} (not a switch this client knows) and
 * {@code -cef-disable-safe-shutdown-workaround} (drops the shutdown handshake, so every killed helper leaves
 * its children behind in a list Wine never reaps).
 *
 * <p><b>Single process for every profile (vc51):</b> {@code -cef-single-process} and
 * {@code -cef-in-process-gpu} are now in {@link #ARGS_COMMON}, so GPU, Big Picture, Compat, Soft and Single
 * all run the whole CEF UI in one process with the GPU thread inside it. The helper count cannot climb any
 * more, which is what the guard script was written for. The trade-off is real and was the root cause of the
 * original store/library failure: Chromium's out-of-process network service refuses to start in
 * single-process mode ({@code Cannot use V8 Proxy resolver in single process mode}), so the client's
 * loopback transport can answer 403 and the store/library panes can spin. If that regresses on a device,
 * move those two switches back into a single profile.
 */
    private static final String ARGS_COMMON =
            "-no-dwrite -noshaders -no-shared-textures "
            + "-cef-disable-sandbox -no-cef-sandbox "
            + "-cef-disable-renderer-restart "
            + "-cef-disable-occlusion -cef-disable-hang-timeouts -cef-disable-js-logging "
            + "-cef-disable-breakpad "
            + "-disable-winh264 -vrdisable -noipv6 "
            + "-cef-single-process -cef-in-process-gpu";

    /** The imagefs root - the directory that is exposed to the guest as Z:. */
    public static File getImageFsRoot(Context context) {
        return ImageFs.find(context).getRootDir();
    }

    /** Where the client lives on disk: <imagefs>/steam, next to the other imagefs content. */
    public static File getSteamDir(Context context) {
        return new File(getImageFsRoot(context), STEAM_DIR);
    }

    public static File getSteamExe(Context context) {
        return new File(getSteamDir(context), STEAM_EXE);
    }

    /** True once the client has been unpacked into the imagefs. */
    public static boolean isInstalled(Context context) {
        return context != null && getSteamExe(context).isFile();
    }

    /**
     * The path the start-menu entry points at. It is the guest-visible Z: path, because the client is addressed
     * through the imagefs there - the same way Steamlator launches it.
     */
    public static String getGuestPath() {
        return STEAM_GUEST_EXE;
    }

    /**
     * The default launcher is always the full-GPU profile: GPU rasterisation <em>and</em> GPU compositing,
     * with Wine's non-compositing dcomp disabled in the batch. Drivers that cannot create a DXGI swap chain
     * for a Wine window have their own explicit Start Menu entries ("兼容渲染" / "软件渲染" / "单进程"),
     * so a container's DX wrapper never silently downgrades the default into software CEF.
     */
    public static LaunchProfile getProfile(Container container) {
        return LaunchProfile.GPU;
    }

    /** The Steam switches for one profile, including the per-region adaptations. */
    public static String buildLaunchArgs(Context context, LaunchProfile profile) {
        StringBuilder args = new StringBuilder(ARGS_COMMON);
        if (profile.isSoftwareGpu()) args.append(" -cef-disable-gpu");
        else args.append(" -cef-force-gpu");
        if (profile.isSoftwareCompositing()) args.append(" -cef-disable-gpu-compositing");
        // -cef-single-process / -cef-in-process-gpu live in ARGS_COMMON: every profile is single-process now.
        if (profile.isBigPicture()) args.append(" -gamepadui");

        Locale locale = Locale.getDefault();
        if ("zh".equals(locale.getLanguage())) args.append(" -language schinese");
        if (isChinaRegion(locale)) args.append(" -websocket");
        return args.toString();
    }

    private static boolean isChinaRegion(Locale locale) {
        return "CN".equalsIgnoreCase(locale.getCountry()) || "zh".equals(locale.getLanguage());
    }

    /**
     * The batch file is the launcher: a Start Menu .lnk is resolved by Wine's shell, which runs the .bat, so the
     * environment below is applied to steam.exe and everything it spawns no matter how the shortcut was opened.
     *
     * <p>The environment is part of the performance fix, not decoration:
     * <ul>
     *   <li>{@code WINEDEBUG=fixme-all}: Steam produces thousands of {@code fixme:} lines per session. Each one is
     *       formatted and written through the translator; silencing them keeps err/warn (what the container log
     *       needs) and drops the noise that was costing frames.</li>
     *   <li>{@code DXVK_HUD=}: the app's default env puts devinfo/fps/memory on screen. That overlay is drawn over
     *       Steam's own window and costs work per frame - wrong place for it.</li>
     *   <li>{@code DXVK_ASYNC=1}: CEF compiles a new pipeline for every new blur/shadow/animation it meets. Async
     *       pipeline compilation skips the draw for a frame instead of stalling the UI thread until the driver is
     *       done - the difference between a hitch and a frozen window while scrolling the library. DXVK builds
     *       without the async patch simply ignore the variable.</li>
     *   <li>{@code DXVK_STATE_CACHE_PATH}: persists the compiled pipeline set under the Steam library, so the
     *       second launch does not recompile from scratch.</li>
     *   <li>{@code WINEDLLOVERRIDES=...;dcomp=d}: only for the GPU-compositing profiles - Wine's dcomp accepts
     *       Chromium's DirectComposition calls but never composites, which is the black/white window. Marking the
     *       DLL disabled makes the load fail cleanly and Chromium takes its DXGI swap-chain presenter instead.</li>
     *   <li>{@code STEAM_FORCE_DESKTOPUI_SCALING=1}: on a 720p container Steam otherwise picks a HiDPI scale and
     *       rasterizes a buffer several times the panel size.</li>
     * </ul>
     */
    public static String buildBatchScript(Context context, Container container, LaunchProfile profile) {
        StringBuilder script = new StringBuilder();
        script.append("@echo off\r\n");
        script.append("setlocal\r\n");
        script.append("set WINEDEBUG=fixme-all\r\n");
        script.append("set DXVK_HUD=\r\n");
        script.append("set DXVK_LOG_LEVEL=none\r\n");
        script.append("set DXVK_STATE_CACHE=1\r\n");
        script.append("set DXVK_ASYNC=1\r\n");
        script.append("set DXVK_STATE_CACHE_PATH=Z:\\steam\\steamapps\\shadercache\\dxvk\r\n");
        script.append("if not exist \"Z:\\steam\\steamapps\\shadercache\\dxvk\" mkdir \"Z:\\steam\\steamapps\\shadercache\\dxvk\"\r\n");
        if (!profile.isSoftwareCompositing() && !profile.isSoftwareGpu()) {
            // Append instead of overwrite: the container may already override DLLs (mscoree, d3d11, ...).
            script.append("if defined WINEDLLOVERRIDES (set WINEDLLOVERRIDES=%WINEDLLOVERRIDES%;dcomp=d) "
                    + "else (set WINEDLLOVERRIDES=dcomp=d)\r\n");
        }
        script.append("set STEAM_FORCE_DESKTOPUI_SCALING=1\r\n");
        script.append("if not exist \"Z:\\steam\\logs\" mkdir \"Z:\\steam\\logs\"\r\n");

        // A previous session that ended while the helper was restarting leaves its children behind; Wine does not
        // reap them when the parent dies, so they stay in the process list and the next launch adds to them. One
        // taskkill is not enough: Wine's taskkill returns before the process is gone, so a second helper spawns
        // while the first is still being torn down and the kill misses it. Loop until the list is actually empty.
        //
        // All of it is skipped when steam.exe is already running: a second launch is a single-instance hand-off
        // that exits immediately, and cleaning up around it would tear down the helper of the session in use.
        script.append("tasklist /FI \"IMAGENAME eq steam.exe\" 2>nul | find /I \"steam.exe\" >nul\r\n");
        script.append("if not errorlevel 1 goto wlstart\r\n");
        script.append("set WL_TRIES=0\r\n");
        script.append(":wlpurge\r\n");
        script.append("taskkill /F /T /IM steamwebhelper.exe >nul 2>&1\r\n");
        script.append("tasklist /FI \"IMAGENAME eq steamwebhelper.exe\" 2>nul | find /I \"steamwebhelper.exe\" >nul\r\n");
        script.append("if errorlevel 1 goto wlsuper\r\n");
        script.append("set /a WL_TRIES+=1\r\n");
        script.append("if %WL_TRIES% GEQ 6 goto wlsuper\r\n");
        script.append("ping -n 2 127.0.0.1 >nul 2>&1\r\n");
        script.append("goto wlpurge\r\n");

        // The supervisor runs beside the client for the whole session. It is the only thing that can act once
        // Steam is up, because the launcher itself is blocked waiting on steam.exe.
        script.append(":wlsuper\r\n");
        script.append("start \"WL helper guard\" /min \"%WINDIR%\\").append(GUARD_BAT_NAME).append("\"\r\n");

        script.append(":wlstart\r\n");
        script.append("cd /d \"Z:\\steam\"\r\n");
        script.append("\"Z:\\steam\\steam.exe\" ").append(buildLaunchArgs(context, profile)).append("\r\n");

        // steam.exe has returned. If another steam.exe is still alive this was the single-instance hand-off, not
        // the session ending, and the helpers belong to the window on screen. Only a real exit clears them.
        script.append("tasklist /FI \"IMAGENAME eq steam.exe\" 2>nul | find /I \"steam.exe\" >nul\r\n");
        script.append("if not errorlevel 1 exit /b\r\n");
        script.append("taskkill /F /T /IM steamwebhelper.exe >nul 2>&1\r\n");
        script.append("exit /b\r\n");
        Log.d(TAG, "Steam batch [" + profile + "] -> " + buildLaunchArgs(context, profile));
        return script.toString();
    }

    /** Name of the helper supervisor written next to the launchers, in the same {@code C:\windows}. */
    public static final String GUARD_BAT_NAME = "wlguard.bat";

    /**
     * The process supervisor for {@code steamwebhelper.exe}.
     *
     * <p>Why a separate batch: the launcher blocks on {@code steam.exe}, so nothing in it can run while Steam is
     * up. This file is started minimised by every profile before the client, polls once every 20 seconds and exits
     * on its own when {@code steam.exe} is gone.
     *
     * <p>What it guards against: Steam restarts the web helper whenever it misses its IPC deadline
     * ({@code PushCommand: Restarting webhelper process due to IPC timeout}, {@code Restart webhelper process,
     * counter N}). Under Wine the killed helper is not always reaped and its children are not adopted, so each
     * restart can leave the previous set behind. A healthy multi-process session holds 4-6 helpers (browser, one
     * renderer because site isolation is off, GPU, utility); a leak is a count that climbs past the limit and
     * stays there. Since vc51 every profile runs CEF with {@code -cef-single-process}, so there is normally only
     * one helper and the threshold is never reached - the guard stays as a cheap safety net if the client ever
     * ignores that switch.
     *
     * <p>Three strikes 20 seconds apart are required before it acts, so a short burst during a page load or a
     * shader compile never triggers it. When it does act it kills the whole helper set and lets Steam rebuild one -
     * a white flash for a few seconds, which is what reopening the window does anyway, instead of a process storm
     * that ends in the low-memory killer. Every action is appended to {@code Z:\steam\logs\webhelper-guard.log}.
     */
    public static String buildGuardScript() {
        StringBuilder g = new StringBuilder();
        g.append("@echo off\r\n");
        g.append("setlocal\r\n");
        g.append("set WL_LIMIT=12\r\n");
        g.append("set WL_STRIKES=0\r\n");
        g.append("set WL_GONE=0\r\n");
        g.append("set WL_TICK=0\r\n");
        g.append("if not exist \"Z:\\steam\\logs\" mkdir \"Z:\\steam\\logs\"\r\n");
        g.append(">> \"Z:\\steam\\logs\\webhelper-guard.log\" echo %DATE% %TIME% guard started - limit %WL_LIMIT%, poll 20s\r\n");
        g.append(":wlwait\r\n");
        // ping is the only sleep every Wine prefix has: timeout.exe is missing from most builds, and pause waits
        // for a key press. 21 pings of a closed loopback port is 20 seconds.
        g.append("ping -n 21 127.0.0.1 >nul 2>&1\r\n");
        g.append("tasklist /FI \"IMAGENAME eq steam.exe\" 2>nul | find /I \"steam.exe\" >nul\r\n");
        g.append("if errorlevel 1 goto wlgone\r\n");
        g.append("set WL_GONE=0\r\n");
        g.append("set WL_N=0\r\n");
        // Count only lines that name the helper: the "no tasks" notice tasklist prints when nothing matches does
        // not contain it, so an idle prefix counts zero rather than one. If the for loop cannot run at all the
        // count stays zero, which means the guard does nothing - a silent failure is better than a wrong kill.
        g.append("for /f \"usebackq tokens=*\" %%L in (`tasklist /FI \"IMAGENAME eq steamwebhelper.exe\" /NH 2^>nul ^| find /I \"steamwebhelper.exe\"`) do set /a WL_N+=1\r\n");
        g.append("if not defined WL_N set WL_N=0\r\n");
        g.append("if %WL_N% LEQ %WL_LIMIT% goto wlcalm\r\n");
        g.append("set /a WL_STRIKES+=1\r\n");
        g.append("if %WL_STRIKES% LSS 3 goto wlwait\r\n");
        g.append(">> \"Z:\\steam\\logs\\webhelper-guard.log\" echo %DATE% %TIME% helper count %WL_N% - recycling the helper set\r\n");
        g.append("taskkill /F /IM steamwebhelper.exe >nul 2>&1\r\n");
        g.append("set WL_STRIKES=0\r\n");
        // Give the client time to bring its helper back before the next poll, otherwise the count would read zero
        // for a moment and a fresh leak would be counted as calm.
        g.append("ping -n 91 127.0.0.1 >nul 2>&1\r\n");
        g.append("goto wlwait\r\n");
        g.append(":wlcalm\r\n");
        g.append("set WL_STRIKES=0\r\n");
        // A heartbeat every ten minutes, so the log proves the guard is alive and shows the steady-state count.
        g.append("set /a WL_TICK+=1\r\n");
        g.append("if %WL_TICK% LSS 30 goto wlwait\r\n");
        g.append("set WL_TICK=0\r\n");
        g.append(">> \"Z:\\steam\\logs\\webhelper-guard.log\" echo %DATE% %TIME% heartbeat - helper count %WL_N%\r\n");
        g.append("goto wlwait\r\n");
        g.append(":wlgone\r\n");
        // Two polls, so a client that restarts itself (UI mode change, update hand-off) is not mistaken for exit.
        g.append("set /a WL_GONE+=1\r\n");
        g.append("if %WL_GONE% LSS 2 goto wlwait\r\n");
        g.append(">> \"Z:\\steam\\logs\\webhelper-guard.log\" echo %DATE% %TIME% steam exited - guard stops\r\n");
        g.append("exit /b\r\n");
        return g.toString();
    }

    /**
     * Writes the registry keys a Steam installation leaves behind, pointing at the client inside the imagefs.
     *
     * Without them the client does not find its own install path and goes back to the bootstrapper, which is the
     * behaviour this integration exists to avoid. The keys are the ones Valve's own installer creates, with the
     * guest-visible Z: paths - the client is read from there, so those are the paths it has to be told about.
     */
    public static void applyRegistry(Container container) {
        if (container == null) return;

        File userRegFile = new File(container.getRootDir(), ".wine/user.reg");
        try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
            registryEditor.setCreateKeyIfNotExist(true);
            registryEditor.setStringValue("Software\\Valve\\Steam", "SteamPath", STEAM_GUEST_DIR);
            registryEditor.setStringValue("Software\\Valve\\Steam", "SteamExe", STEAM_GUEST_EXE);
            registryEditor.setStringValue("Software\\Valve\\Steam", "InstallPath", STEAM_GUEST_DIR);
            registryEditor.setStringValue("Software\\Valve\\Steam", "AutoUpdateSupport", "0");
            registryEditor.setDwordValue("Software\\Valve\\Steam", "RunningAppID", 0);
            Log.i(TAG, "Steam registry keys written for " + container.getRootDir());
        }
        catch (Exception e) {
            Log.w(TAG, "Steam registry keys could not be written: " + e.getMessage());
        }
    }

    /**
     * Applies the keys once per container installation. Reading user.reg is far cheaper than rewriting it on every
     * launch, and the client only needs the keys to exist - it never updates them itself inside this setup.
     */
    public static void applyRegistryIfNeeded(Container container) {
        if (container == null) return;
        File userRegFile = new File(container.getRootDir(), ".wine/user.reg");
        try {
            if (userRegFile.isFile() && userRegFile.length() > 0) {
                String content = FileUtils.readString(userRegFile);
                if (content.contains("\"SteamPath\"")) return;
            }
        }
        catch (Exception ignored) {
        }
        applyRegistry(container);
    }

    /**
     * The rendering path the current batch will use, read back from the generated file, so the log states what
     * actually runs instead of what the code intended.
     */
    public static boolean usesGpuCompositing(File batchFile) {
        try {
            if (!batchFile.isFile()) return false;
            String script = FileUtils.readString(batchFile);
            return script.contains("-cef-force-gpu") && !script.contains("-cef-disable-gpu-compositing");
        }
        catch (Exception e) {
            return false;
        }
    }
}
