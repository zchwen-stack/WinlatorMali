package com.winlator.cmod.xenvironment.components;

import android.app.Service;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.net.ConnectivityManager;
import android.os.Process;
import android.util.Log;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.box64.Box64Preset;
import com.winlator.cmod.box64.Box64PresetManager;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.ProcessHelper;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.fexcore.FEXCoreManager;
import com.winlator.cmod.fexcore.FEXCorePreset;
import com.winlator.cmod.fexcore.FEXCorePresetManager;
import com.winlator.cmod.xconnector.UnixSocketConfig;
import com.winlator.cmod.xenvironment.EnvironmentComponent;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;

public class GuestProgramLauncherComponent extends EnvironmentComponent {
    private String guestExecutable;
    /**
     * Non-null only for a Wayland session: WAYLAND_DISPLAY/XDG_RUNTIME_DIR point at the
     * compositor's socket and DISPLAY stays unset, so Wine picks winewayland.drv instead of
     * winex11.drv.
     */
    private java.io.File waylandRuntimeDir;

    public void setWaylandRuntimeDir(java.io.File dir) { this.waylandRuntimeDir = dir; }
    private static int pid = -1;
    private String[] bindingPaths;
    private EnvVars envVars;
    private WineInfo wineInfo;
    private String box64Preset = Box64Preset.COMPATIBILITY;
    private String fexcorePreset = FEXCorePreset.INTERMEDIATE;
    private Callback<Integer> terminationCallback;
    private static final Object lock = new Object();
    private final ContentsManager contentsManager;
    private final ContentProfile wineProfile;
    private Container container;
    private final Shortcut shortcut;

    public void setWineInfo(WineInfo wineInfo) {
        this.wineInfo = wineInfo;
    }
    public WineInfo getWineInfo() {
        return this.wineInfo;
    }

    public Container getContainer() { return this.container; }
    public void setContainer(Container container) { this.container = container; }

    private void extractBox64Files() {
        ImageFs imageFs = environment.getImageFs();
        Context context = environment.getContext();

        // Fallback to default if the shared preference is not set or is empty
        String box64Version = container.getBox64Version();

        if (shortcut != null)
            box64Version = shortcut.getExtra("box64Version", shortcut.container.getBox64Version());

        Log.d("GuestProgramLauncherComponent", "box64Version: " + box64Version);

        File rootDir = imageFs.getRootDir();

        if (!box64Version.equals(container.getExtra("box64Version"))) {
            ContentProfile profile = contentsManager.getProfileByEntryName("Box64-" + box64Version);
            if (profile == null) profile = contentsManager.getProfileByEntryName("box64-" + box64Version);
            if (profile != null)
                contentsManager.applyContent(profile);
            else
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context, "box64/box64-" + box64Version + ".tzst", rootDir);
            container.putExtra("box64Version", box64Version);
            container.saveData();
        }

        // Set execute permissions for box64 just in case
        File box64File = new File(rootDir, "/usr/bin/box64");
        if (box64File.exists()) {
            FileUtils.chmod(box64File, 0755);
        }
    }

    private void extractEmulatorsDlls() {;
        Context context = environment.getContext();
        File rootDir = environment.getImageFs().getRootDir();
        File system32dir = new File(rootDir + "/home/xuser/.wine/drive_c/windows/system32");
        boolean containerDataChanged = false;

        String wowbox64Version = container.getBox64Version();
        String fexcoreVersion = container.getFEXCoreVersion();

        if (shortcut != null) {
            wowbox64Version = shortcut.getExtra("box64Version", shortcut.container.getBox64Version());
            fexcoreVersion = shortcut.getExtra("fexcoreVersion", shortcut.container.getFEXCoreVersion());
        }

        Log.d("GuestProgramLauncherComponent", "box64Version in use: " + wowbox64Version);
        Log.d("GuestProgramLauncherComponent", "fexcoreVersion in use: " + fexcoreVersion);

        if (!wowbox64Version.equals(container.getExtra("box64Version"))) {
            ContentProfile profile = contentsManager.getProfileByEntryName("WOWBox64-" + wowbox64Version);
            if (profile == null) profile = contentsManager.getProfileByEntryName("wowbox64-" + wowbox64Version);
            if (profile != null)
                contentsManager.applyContent(profile);
            else
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, environment.getContext(), "wowbox64/wowbox64-" + wowbox64Version + ".tzst", system32dir);
            container.putExtra("box64Version", wowbox64Version);
            containerDataChanged = true;
        }

        if (!fexcoreVersion.equals(container.getExtra("fexcoreVersion"))) {
            ContentProfile profile = contentsManager.getProfileByEntryName("FEXCore-" + fexcoreVersion);
            if (profile == null) profile = contentsManager.getProfileByEntryName("fexcore-" + fexcoreVersion);
            if (profile != null)
                contentsManager.applyContent(profile);
            else
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, environment.getContext(), "fexcore/fexcore-" + fexcoreVersion + ".tzst", system32dir);
            container.putExtra("fexcoreVersion", fexcoreVersion);
            containerDataChanged = true;
        }

        // A Proton tarball keeps its Wine tree under files/: expose it at the layer root
        // (bin/wine, share/wine/wine.inf, lib/wine) before anything looks for those paths.
        if (wineInfo != null && wineInfo.path != null && !wineInfo.path.isEmpty())
            WineInfo.ensureWineLayout(new File(wineInfo.path));

        // Re-stamp the shared FEX unixlib .so slot to match the effective FEXCore version
        reconcileFexUnixlib(fexcoreVersion);

        if (containerDataChanged) container.saveData();
    }

    private static final String[] FEX_UNIXLIB_SO_NAMES = {
            "libarm64ecfex.so", "libwow64fex.so", "libarm64ecfe.so", "libwow64fe.so"
    };

    /**
     * Materialize the effective FEXCore version's native unixlib: the shared
     * <imagefs>/usr/lib/wine/aarch64-unix/ slot must match that version's .so,
     * or be empty when the version is DLL-only. Wine's ntdll loader auto-searches that dir.
     *
     * <p>Proton 10/11 arm64ec layers ("FEX-unixlib loader") cannot start the x86_64 guest without
     * libwow64fex.so in that slot: wine exits immediately, the process list stays empty and the
     * screen is black. The bundled FEX versions live in assets (no contents profile), and the
     * default "2609-unix" is DLL-only — so when the layer needs the unixlib and the selected
     * version has none, the bundled "2609-unix-unixlib" archive is used automatically.
     */
    private void reconcileFexUnixlib(String fexcoreVersion) {
        Context context = environment.getContext();
        File soDir = new File(environment.getImageFs().getLibDir(), "wine/aarch64-unix");
        try {
            if (!soDir.exists()) soDir.mkdirs();

            boolean needed = layerRequiresFexUnixlib() || layerIsProton10OrNewer();

            // 1) Strip stale fex unixlibs first (never touch real wine unixlibs like ntdll.so, bcrypt.so, etc.).
            for (String name : FEX_UNIXLIB_SO_NAMES) {
                File stale = new File(soDir, name);
                if (stale.exists()) stale.delete();
            }

            // 2) If the effective version is a unixlib component, copy its retained .so in.
            boolean copied = false;
            ContentProfile profile = contentsManager.getProfileByEntryName("fexcore-" + fexcoreVersion);
            if (profile != null && profile.fileList != null) {
                File installDir = ContentsManager.getInstallDir(context, profile);
                for (ContentProfile.ContentFile cf : profile.fileList) {
                    String base = new File(cf.target).getName();
                    if (base.equals("libarm64ecfex.so") || base.equals("libwow64fex.so")) {
                        File src = new File(installDir, cf.source);
                        if (src.exists()) {
                            File dst = new File(soDir, base);
                            FileUtils.copy(src, dst);
                            FileUtils.chmod(dst, 0755);
                            copied = true;
                        }
                    }
                }
            }

            // 3) Bundled asset versions have no contents profile: pull the .so straight out of
            //    assets/fexcore/fexcore-<version>.tzst (only the unixlib entries, never the DLLs).
            if (!copied) {
                copied = extractFexUnixlibFromAsset("fexcore/fexcore-" + fexcoreVersion + ".tzst", soDir);
            }

            // 4) The layer cannot boot without the unixlib and the selected version is DLL-only:
            //    fall back to the bundled unixlib build instead of leaving a black screen.
            if (!copied && needed) {
                copied = extractFexUnixlibFromAsset("fexcore/fexcore-2609-unix-unixlib.tzst", soDir);
                if (copied) {
                    Log.w("GuestProgramLauncherComponent", "FEX unixlib: layer needs the unixlib but FEX "
                            + fexcoreVersion + " is DLL-only; using bundled 2609-unix-unixlib");
                }
            }

            // Wine's ntdll loads libwow64fex.so from the directory that holds its own
            // aarch64-unix/ntdll.so, i.e. the selected layer (not only the imagefs slot). Keeping
            // both in sync is what lets a Proton 10/11 layer boot instead of exiting silently
            // (empty process list, black screen).
            if (wineInfo != null && wineInfo.path != null) {
                File layerUnix = new File(wineInfo.path, "lib/wine/aarch64-unix");
                if (layerUnix.isDirectory()) {
                    for (String name : FEX_UNIXLIB_SO_NAMES) {
                        File src = new File(soDir, name);
                        if (src.isFile()) {
                            File dst = new File(layerUnix, name);
                            try {
                                FileUtils.copy(src, dst);
                                FileUtils.chmod(dst, 0755);
                            } catch (Exception ignored) {}
                        }
                    }
                }
            }

            Log.d("GuestProgramLauncherComponent", "FEX unixlib reconcile: " + fexcoreVersion
                    + " -> " + (copied ? "copied .so" : "DLL-only, cleared")
                    + (needed ? " (layer requires unixlib)" : ""));
            if (needed && !copied) {
                com.winlator.cmod.core.ContainerLogger.note(
                        "FEX unixlib 缺失：当前 Proton 层需要 libwow64fex.so，但未能从任何 FEXCore 版本取得，"
                                + "x86_64 程序将无法启动（黑屏/进程为空）。请在容器设置中选择 2609-unix-unixlib。");
            }
        } catch (Exception e) {
            Log.e("GuestProgramLauncherComponent", "FEX unixlib reconcile failed: " + e.getMessage());
        }
    }

    /**
     * True when the selected layer's ntdll references the FEX unixlib by name — the Proton 10/11
     * "FEX-unixlib loader" builds do, the Proton 9 HODLL/DLL builds do not. Reading the loader's
     * own binary is the only reliable tell; version strings in the layer name are not.
     */
    private boolean layerRequiresFexUnixlib() {
        try {
            if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return false;
            File ntdll = new File(wineInfo.path, "lib/wine/aarch64-unix/ntdll.so");
            if (!ntdll.isFile()) return false;
            byte[] data = java.nio.file.Files.readAllBytes(ntdll.toPath());
            byte[] needle = "libwow64fex.so".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            outer:
            for (int i = 0; i <= data.length - needle.length; i++) {
                for (int j = 0; j < needle.length; j++) {
                    if (data[i + j] != needle[j]) continue outer;
                }
                return true;
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Proton 10/11 arm64ec layers are the "FEX-unixlib loader" family even when the .so name is
     * not a literal string in ntdll.so (it is built at run time). Their x86_64 PEs - including
     * the bundled winhandler.exe that is the session's shell - cannot start without
     * libwow64fex.so, which is exactly a black screen with an empty process list.
     */
    private boolean layerIsProton10OrNewer() {
        if (wineInfo == null || !wineInfo.isArm64EC() || wineInfo.version == null) return false;
        return wineInfo.version.startsWith("10") || wineInfo.version.startsWith("11")
                || wineInfo.version.startsWith("12");
    }

    /** Extract only libarm64ecfex.so / libwow64fex.so from a bundled FEXCore asset into the slot. */
    private boolean extractFexUnixlibFromAsset(String assetName, File soDir) {
        Context context = environment.getContext();
        try (java.io.InputStream is = context.getAssets().open(assetName);
             com.github.luben.zstd.ZstdInputStream zis = new com.github.luben.zstd.ZstdInputStream(is);
             org.apache.commons.compress.archivers.tar.TarArchiveInputStream tis =
                     new org.apache.commons.compress.archivers.tar.TarArchiveInputStream(zis)) {
            org.apache.commons.compress.archivers.tar.TarArchiveEntry entry;
            boolean any = false;
            while ((entry = tis.getNextTarEntry()) != null) {
                String base = new File(entry.getName()).getName();
                if (entry.isFile() && (base.equals("libarm64ecfex.so") || base.equals("libwow64fex.so"))) {
                    File dst = new File(soDir, base);
                    try (java.io.OutputStream os = new java.io.FileOutputStream(dst)) {
                        byte[] buf = new byte[65536];
                        int n;
                        while ((n = tis.read(buf)) > 0) os.write(buf, 0, n);
                    }
                    FileUtils.chmod(dst, 0755);
                    any = true;
                }
            }
            return any;
        } catch (Exception e) {
            return false;
        }
    }

    public GuestProgramLauncherComponent(ContentsManager contentsManager, ContentProfile wineProfile, Shortcut shortcut) {
        this.contentsManager = contentsManager;
        this.wineProfile = wineProfile;
        this.shortcut = shortcut;
    }

    public static int getPid() {
        synchronized (lock) {
            return pid;
        }
    }

    @Override
    public void start() {
        synchronized (lock) {
            if (wineInfo.isArm64EC())
                extractEmulatorsDlls();
            else
                extractBox64Files();
            checkDependencies();
            pid = execGuestProgram();
            if (pid > 0) {
                com.winlator.cmod.perf.PerformanceManager.updateGuestPid(null, pid);
            }
            else {
                // exec failed (missing loader, ENOENT/EACCES): without this the session is a
                // silent black screen with an empty process list. Name the layer and the command.
                String msg = "Wine 启动失败：无法执行启动命令（层：" + wineInfo.identifier()
                        + "，路径：" + wineInfo.path + "）。请检查该层是否完整安装（bin/wine 及其符号链接目标）。";
                Log.e("GuestProgramLauncherComponent", msg);
                com.winlator.cmod.core.ContainerLogger.note(msg);
            }
        }
    }


    private String checkDependencies() {
        String curlPath = environment.getImageFs().getRootDir().getPath() + "/usr/lib/libXau.so";
        String lddCommand = "ldd " + curlPath;

        StringBuilder output = new StringBuilder("Checking Curl dependencies...\n");

        try {
            java.lang.Process process = Runtime.getRuntime().exec(lddCommand);
            BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
            BufferedReader errorReader = new BufferedReader(new InputStreamReader(process.getErrorStream()));

            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append("\n");
            }
            while ((line = errorReader.readLine()) != null) {
                output.append(line).append("\n");
            }

            process.waitFor();
        } catch (Exception e) {
            output.append("Error running ldd: ").append(e.getMessage());
        }

        Log.d("CurlDeps", output.toString()); // Log the full dependency output
        return output.toString();
    }


    @Override
    public void stop() {
        synchronized (lock) {
            if (pid != -1) {
                Process.killProcess(pid);
                pid = -1;
            }
        }
    }

    private static String mergePreloadValue(String baseValue, String overrideValue) {
        if (overrideValue == null || overrideValue.isEmpty()) {
            return baseValue == null ? "" : baseValue;
        }
        if (baseValue == null || baseValue.isEmpty()) {
            return overrideValue;
        }
        if (overrideValue.equals(baseValue)) {
            return baseValue;
        }
        return baseValue + ":" + overrideValue;
    }

    private static String appendFirstExistingPreload(String ldPreload, File[] candidates) {
        for (File candidate : candidates) {
            if (candidate.exists()) {
                return mergePreloadValue(ldPreload, candidate.getAbsolutePath());
            }
        }
        return ldPreload;
    }

    public Callback<Integer> getTerminationCallback() {
        return terminationCallback;
    }

    public void setTerminationCallback(Callback<Integer> terminationCallback) {
        this.terminationCallback = terminationCallback;
    }

    public String getGuestExecutable() {
        return guestExecutable;
    }

    public void setGuestExecutable(String guestExecutable) {
        this.guestExecutable = guestExecutable;
    }

    public String[] getBindingPaths() {
        return bindingPaths;
    }

    public void setBindingPaths(String[] bindingPaths) {
        this.bindingPaths = bindingPaths;
    }

    public EnvVars getEnvVars() {
        return envVars;
    }

    public void setEnvVars(EnvVars envVars) {
        this.envVars = envVars;
    }

    public String getBox64Preset() {
        return box64Preset;
    }

    public void setBox64Preset(String box64Preset) {
        this.box64Preset = box64Preset;
    }

    public void setFEXCorePreset (String fexcorePreset) { this.fexcorePreset = fexcorePreset; }

    private int execGuestProgram() {
        Context context = environment.getContext();
        ImageFs imageFs = environment.getImageFs();
        File rootDir = imageFs.getRootDir();

        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        boolean enableBox64Logs = com.winlator.cmod.logs.LogFiles.isOn(environment.getContext(), "enable_box64_logs");
        boolean openWithAndroidBrowser = preferences.getBoolean("open_with_android_browser", false);
        boolean shareAndroidClipboard = preferences.getBoolean("share_android_clipboard", false);

        if (openWithAndroidBrowser)
            this.envVars.put("WINE_OPEN_WITH_ANDROID_BROWSER", "1");
        if (shareAndroidClipboard) {
            this.envVars.put("WINE_FROM_ANDROID_CLIPBOARD", "1");
            this.envVars.put("WINE_TO_ANDROID_CLIPBOARD", "1");
        }

        EnvVars execEnvVars = new EnvVars();

        addBox64EnvVars(execEnvVars, enableBox64Logs);
        execEnvVars.putAll(FEXCorePresetManager.getEnvVars(context, fexcorePreset));

        String renderer = GPUInformation.getRenderer(null, null);

        if (renderer.contains("Mali"))
            execEnvVars.put("BOX64_MMAP32", "0");

        if (execEnvVars.get("BOX64_MMAP32").equals("1") && !wineInfo.isArm64EC()) {
            Log.d("GuestProgramLauncherComponent", "Disabling map memory placed");
            execEnvVars.put("WRAPPER_DISABLE_PLACED", "1");
        }

        // Setting up essential environment variables for Wine
        execEnvVars.put("HOME", imageFs.home_path);
        execEnvVars.put("USER", ImageFs.USER);
        execEnvVars.put("TMPDIR", rootDir.getPath() + "/usr/tmp");
        execEnvVars.put("XDG_DATA_DIRS", rootDir.getPath() + "/usr/share");
        // Same as upstream WinlatorMali: no layer lib dir here. The imagefs libs are the ones the
        // EGL presenter was built against; prepending a layer's own lib/ can shadow them.
        execEnvVars.put("LD_LIBRARY_PATH", rootDir.getPath() + "/usr/lib" + ":" + "/system/lib64");
        execEnvVars.put("XDG_CONFIG_DIRS", rootDir.getPath() + "/usr/etc/xdg");
        execEnvVars.put("GST_PLUGIN_PATH", rootDir.getPath() + "/usr/lib/gstreamer-1.0");
        execEnvVars.put("FONTCONFIG_PATH", rootDir.getPath() + "/usr/etc/fonts");
        execEnvVars.put("VK_LAYER_PATH", rootDir.getPath() + "/usr/share/vulkan/implicit_layer.d" + ":" + rootDir.getPath() + "/usr/share/vulkan/explicit_layer.d");
        execEnvVars.put("WRAPPER_LAYER_PATH", rootDir.getPath() + "/usr/lib");
        execEnvVars.put("WRAPPER_CACHE_PATH", rootDir.getPath() + "/usr/var/cache");
        execEnvVars.put("WINE_NO_DUPLICATE_EXPLORER", "1");
        execEnvVars.put("PREFIX", rootDir.getPath() + "/usr");
        final boolean waylandSession = waylandRuntimeDir != null;
        if (waylandSession) {
            // The compositor's socket lives in XDG_RUNTIME_DIR. No DISPLAY is set, so winex11.drv
            // is not selected and winewayland.drv connects to wayland-0 instead.
            execEnvVars.put("WAYLAND_DISPLAY", "wayland-0");
            execEnvVars.put("XDG_RUNTIME_DIR", waylandRuntimeDir.getPath());
            // Proton keeps winewayland.drv behind this gate even when the layer ships it: without
            // the variable the driver is never tried and win32u falls through to the null driver,
            // which creates no window at all (black screen, no Wayland client).
            execEnvVars.put("PROTON_ENABLE_WAYLAND", "1");
        } else {
            execEnvVars.put("DISPLAY", ":0");
        }
        execEnvVars.put("WINE_DISABLE_FULLSCREEN_HACK", "1");
        execEnvVars.put("GST_PLUGIN_FEATURE_RANK", "ximagesink:3000");
        execEnvVars.put("ALSA_CONFIG_PATH", rootDir.getPath() + "/usr/share/alsa/alsa.conf" + ":" + rootDir.getPath() + "/usr/etc/alsa/conf.d/android_aserver.conf");
        execEnvVars.put("ALSA_PLUGIN_DIR", rootDir.getPath() + "/usr/lib/alsa-lib");
        execEnvVars.put("OPENSSL_CONF", rootDir.getPath() + "/usr/etc/tls/openssl.cnf");
        execEnvVars.put("SSL_CERT_FILE", rootDir.getPath() + "/usr/etc/tls/cert.pem");
        execEnvVars.put("SSL_CERT_DIR", rootDir.getPath() + "/usr/etc/tls/certs");
        // Upstream WinlatorMali forces GLX here, and its Proton 11 sessions do create a window
        // on this X server. Removing this was the fork's mistake: with Wine 11's default EGL
        // path the session boots, enumerates display devices and never maps a window.
        if (!waylandSession) execEnvVars.put("WINE_X11FORCEGLX", "1");
        execEnvVars.put("WINE_GST_NO_GL", "1");
        execEnvVars.put("SteamGameId", "0");
        execEnvVars.put("PROTON_AUDIO_CONVERT", "0");
        execEnvVars.put("PROTON_VIDEO_CONVERT", "0");
        execEnvVars.put("PROTON_DEMUX", "0");

        String winePath = imageFs.getWinePath() + "/bin";

        Log.d("GuestProgramLauncherComponent", "WinePath is " + winePath);

        execEnvVars.put("PATH", winePath + ":" +
                rootDir.getPath() + "/usr/bin");

        execEnvVars.put("ANDROID_SYSVSHM_SERVER", rootDir.getPath() + UnixSocketConfig.SYSVSHM_SERVER_PATH);

        String primaryDNS = "8.8.4.4";
        try {
            ConnectivityManager connectivityManager = (ConnectivityManager) context.getSystemService(Service.CONNECTIVITY_SERVICE);
            if (connectivityManager != null && connectivityManager.getActiveNetwork() != null) {
                android.net.LinkProperties linkProps = connectivityManager.getLinkProperties(connectivityManager.getActiveNetwork());
                if (linkProps != null) {
                    for (InetAddress dns : linkProps.getDnsServers()) {
                        if (dns instanceof java.net.Inet4Address && !dns.isLoopbackAddress()) {
                            primaryDNS = dns.getHostAddress();
                            break;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        execEnvVars.put("ANDROID_RESOLV_DNS", primaryDNS);
        execEnvVars.put("WINE_NEW_NDIS", "1");

        String ld_preload = "";

        // Check for specific shared memory libraries
        if ((new File(imageFs.getLibDir(), "libandroid-sysvshm.so")).exists()){
            ld_preload = imageFs.getLibDir() + "/libandroid-sysvshm.so";
        }

        // Copy libfakeinput.so
        File fakeinputDest = new File(imageFs.getLibDir(), "libfakeinput.so");
        String nativeLibDir = environment.getContext().getApplicationInfo().nativeLibraryDir;
        File fakeinputSrc = new File(nativeLibDir, "libfakeinput.so");

        Log.d("GuestLauncher", "nativeLibDir: " + nativeLibDir);
        Log.d("GuestLauncher", "fakeinputSrc exists: " + fakeinputSrc.exists());
        Log.d("GuestLauncher", "fakeinputDest: " + fakeinputDest.getAbsolutePath());

        try {
            if (fakeinputSrc.exists()) {
                FileUtils.copy(fakeinputSrc, fakeinputDest);
                Log.d("GuestLauncher", "Copied libfakeinput.so to imagefs");
            } else {
                Log.e("GuestLauncher", "libfakeinput.so NOT FOUND in APK: " + fakeinputSrc.getAbsolutePath());
            }
        } catch (Exception e) {
            Log.e("GuestLauncher", "Failed to copy libfakeinput.so: " + e.getMessage());
            e.printStackTrace();
        }

        Log.d("GuestLauncher", "fakeinputDest exists after copy: " + fakeinputDest.exists());
        if (fakeinputDest.exists()) {
            if (!ld_preload.isEmpty()) ld_preload += ":";
            ld_preload += fakeinputDest.getAbsolutePath();
        }

        File[] jpegCandidates = new File[] {
                new File("/system/lib64/libjpeg.so"),
                new File("/system_ext/lib64/libjpeg.so"),
        };

        ld_preload = appendFirstExistingPreload(ld_preload, jpegCandidates);

        File[] cryptoCandidates = new File[] {
                new File("/system/lib64/libcrypto.so"),
                new File("/system_ext/lib64/libcrypto.so"),
                new File(imageFs.getLibDir(), "libcrypto.so.3"),
        };

        ld_preload = appendFirstExistingPreload(ld_preload, cryptoCandidates);

        // As in Bannerlator: no discovery node here. event<N> exists only while a controller holds slot N (WinHandler's
        // slot writers create it). An always-present event0 was a pad with nothing behind it; on x86_64 Wine the bundled
        // wfm.exe spun forever on its HID device entry (wfm + wineserver at 100%, File Manager never opened).
        File devInputDir = new File(imageFs.getRootDir(), "dev/input");
        devInputDir.mkdirs();

        execEnvVars.put("FAKE_EVDEV_DIR", devInputDir.getAbsolutePath());
        execEnvVars.put("FAKE_EVDEV_VIBRATION", "1");

        Log.d("GuestLauncher", "Final LD_PRELOAD: " + ld_preload);
        execEnvVars.put("LD_PRELOAD", ld_preload);

        if (this.envVars.has("MANGOHUD")) {
            this.envVars.remove("MANGOHUD");
        }

        if (this.envVars.has("MANGOHUD_CONFIG")) {
            this.envVars.remove("MANGOHUD_CONFIG");
        }

        // Merge any additional environment variables from external sources
        if (this.envVars != null) {
            execEnvVars.putAll(this.envVars);
        }

        String emulator = container.getEmulator();
        if (shortcut != null)
            emulator = shortcut.getExtra("emulator", container.getEmulator());

        if (wineInfo.isArm64EC()) {
            emulator = "fexcore";
        }

        // Construct the command without Box64 to the Wine executable
        String command = "";
        String overriddenCommand = execEnvVars.get("GUEST_PROGRAM_LAUNCHER_COMMAND");
        if (!overriddenCommand.isEmpty()) {
            String[] parts = overriddenCommand.split(";");
            for (String part : parts)
                command += part + " ";
            command = command.trim();
        }
        else {
            if (wineInfo.isArm64EC()) {
                command = winePath + "/" + guestExecutable;
                // Exactly as upstream WinlatorMali.
                if (emulator.toLowerCase().equals("fexcore"))
                    execEnvVars.put("HODLL", "libwow64fex.dll");
                else
                    execEnvVars.put("HODLL", "wowbox64.dll");
            } else
                command = imageFs.getBinDir() + "/box64 " + guestExecutable;
        }

        // Set execute permissions for Wine and emulator binaries
        File wineBinDir = new File(winePath);
        if (wineBinDir.exists() && wineBinDir.isDirectory()) {
            File[] binFiles = wineBinDir.listFiles();
            if (binFiles != null) {
                for (File f : binFiles) {
                    FileUtils.chmod(f, 0755);
                }
            }
        }

        File box64File = new File(rootDir, "/usr/bin/box64");
        if (box64File.exists()) {
            FileUtils.chmod(box64File, 0755);
        }

        // As in Bannerlator: bring a stale prefix up to date before the session, with Wine Mono's download prompt off.
        String wineLauncher = wineInfo.isArm64EC() ? winePath + "/wine" : imageFs.getBinDir() + "/box64 wine";
        updatePrefixBeforeSession(execEnvVars, wineLauncher, rootDir, imageFs);

        wallpaperAnimatorEnv = new EnvVars();
        wallpaperAnimatorEnv.putAll(execEnvVars);
        wallpaperAnimatorRunner = wineLauncher;
        wallpaperAnimatorRoot = rootDir;
        if (com.winlator.cmod.core.GifWallpaperEngine.isActive()) {
            // Fallback only: the normal trigger is the first painted frame (XServerDisplayActivity
            // calls startWallpaperAnimator when it closes the startup screen). This one covers a
            // desktop that never reports content.
            Thread fallback = new Thread(() -> {
                try { Thread.sleep(15000); } catch (InterruptedException e) { return; }
                startWallpaperAnimator();
            }, "gif-wallpaper-fallback");
            fallback.setDaemon(true);
            fallback.start();
        }

        Log.d("GuestLauncher", "Executing command: " + command);
        return ProcessHelper.exec(command, execEnvVars.toStringArray(), rootDir, (status) -> {
            synchronized (lock) {
                pid = -1;
            }

            if (terminationCallback != null)
                terminationCallback.call(status);
        });
    }

    /**
     * From Bannerlator: run Wine's prefix update (the wine.inf install ntdll otherwise starts inside the session) in a
     * session of its own before the real launch, whenever the prefix's .update-timestamp doesn't match the layer's
     * wine.inf. mscoree=d for this step only keeps the Wine Mono download dialog away; the game keeps its own overrides.
     */
    private void updatePrefixBeforeSession(EnvVars guestEnv, String wineLauncher, File rootDir, ImageFs imageFs) {
        final String tag = "GuestProgramLauncherComponent";
        try {
            File wineInf = new File(imageFs.getWinePath(), "share/wine/wine.inf");
            File stamp = new File(rootDir, ImageFs.WINEPREFIX + "/.update-timestamp");
            if (!wineInf.isFile()) return;
            long infMtime = wineInf.lastModified() / 1000L;
            String current = stamp.isFile() ? FileUtils.readString(stamp) : "";
            if (current == null) current = "";
            current = current.trim();
            if (current.startsWith("disable")) return;
            long stamped = -1;
            int i = 0;
            while (i < current.length() && Character.isDigit(current.charAt(i))) i++;
            if (i > 0) {
                try { stamped = Long.parseLong(current.substring(0, i)); } catch (NumberFormatException ignored) {}
            }
            // The stamp alone is not proof that the prefix works. wineboot writes
            // .update-timestamp BEFORE it runs the wine.inf install (programs/wineboot/wineboot.c:
            // update_timestamp() then start_rundll32(PreInstall/DefaultInstall)), so a boot killed
            // halfway - the old 180 s timeout did exactly that on a slow arm64ec first boot - leaves
            // a prefix that looks up to date and is never repaired. Every later session then starts
            // against a half-built registry: wineboot is skipped, explorer/winhandler find no Wine
            // keys, and the screen stays on the loading image with no error in the log. Verify the
            // registry itself, not just the stamp.
            boolean usable = prefixLooksInstalled(rootDir);
            if (stamped == infMtime && usable) return;

            // -u is the only wineboot option that performs the wine.inf install
            // (update_wineprefix with force=TRUE). "-h" only prints the help text and exits 0, so
            // it can never repair a prefix whose stamp was dropped by a layer change
            // (refreshWineLayerIfChanged deletes it): the session then starts against the old
            // build's registry and services - a black screen with a live wineserver.
            String winebootArgs = " wineboot -u";
            // A layer without a stamp has never had wine.inf installed under this prefix: its first
            // boot runs PreInstall + DefaultInstall for every supported machine and is the slowest
            // step of the whole session on arm64ec. Giving it the same 600 s as a repair instead of
            // the old 180 s is what stops the boot being killed halfway through.
            boolean firstBoot = !stamp.isFile();
            long timeoutMs = (usable && !firstBoot) ? 180_000 : 600_000;

            EnvVars env = new EnvVars();
            env.putAll(guestEnv);
            String overrides = env.get("WINEDLLOVERRIDES").trim();
            while (overrides.endsWith(";")) overrides = overrides.substring(0, overrides.length() - 1).trim();
            env.put("WINEDLLOVERRIDES", overrides.isEmpty() ? "mscoree=d" : overrides + ";mscoree=d");
            Log.i(tag, "prefix update: stamp \"" + current + "\" vs wine.inf " + infMtime
                    + ", prefixUsable=" + usable + "; running wineboot before the session");
            long t0 = System.currentTimeMillis();
            int status = ProcessHelper.execAndWait(wineLauncher + winebootArgs, env.toStringArray(), rootDir, timeoutMs);
            // Let the wineserver wind down on its own (it flushes the registry on exit).
            long deadline = System.currentTimeMillis() + 30_000;
            while (!ProcessHelper.listRunningWineProcesses().isEmpty() && System.currentTimeMillis() < deadline) {
                try { Thread.sleep(200); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
            if (!ProcessHelper.listRunningWineProcesses().isEmpty()) ProcessHelper.terminateAllWineProcessesAndWait(3000, true);

            boolean installedNow = prefixLooksInstalled(rootDir);
            if (status != 0 || !installedNow) {
                // Drop the stamp so the next launch retries instead of trusting a prefix that
                // wineboot never finished. Without this the failure is permanent and silent.
                if (stamp.isFile() && !stamp.delete())
                    Log.w(tag, "prefix update: could not drop " + stamp + " after an incomplete boot");
                Log.w(tag, "prefix update: wineboot exit " + status + ", prefixUsable=" + installedNow
                        + "; dropped .update-timestamp so the next launch rebuilds it");
            }
            Log.i(tag, "prefix update: finished in " + (System.currentTimeMillis() - t0) + " ms (wineboot exit "
                    + status + ", prefixUsable=" + installedNow + ")");
        } catch (Throwable t) {
            Log.w(tag, "prefix update: the step before the session failed; launching anyway", t);
        }
    }

    /**
     * True when wine.inf actually ran on this prefix. wineboot creates [Software\\Wine] in
     * system.reg as part of the install; an empty skeleton, a prefixPack that was only half
     * unpacked or a boot killed before PreInstall all leave it out. Wine then starts without its
     * own keys - the desktop never paints and nothing is logged.
     */
    private boolean prefixLooksInstalled(File rootDir) {
        File systemReg = new File(rootDir, ImageFs.WINEPREFIX + "/system.reg");
        if (!systemReg.isFile() || systemReg.length() == 0) return false;
        try {
            String registry = FileUtils.readString(systemReg);
            return registry != null && registry.contains("[Software\\\\Wine");
        } catch (Exception e) {
            return false;
        }
    }

    private volatile EnvVars wallpaperAnimatorEnv;
    private volatile String wallpaperAnimatorRunner;
    private volatile File wallpaperAnimatorRoot;
    private final java.util.concurrent.atomic.AtomicBoolean wallpaperAnimatorStarted =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * Starts {@code wallpaper_anim.exe} in the guest once the session is really up. Safe to call
     * from any thread and more than once; the first successful call wins.
     */
    public void startWallpaperAnimator() {
        if (!com.winlator.cmod.core.GifWallpaperEngine.isActive()) return;
        final EnvVars env = wallpaperAnimatorEnv;
        final String runner = wallpaperAnimatorRunner;
        final File root = wallpaperAnimatorRoot;
        if (env == null || runner == null || root == null) return;
        if (!wallpaperAnimatorStarted.compareAndSet(false, true)) return;
        Thread starter = new Thread(() -> {
            try { Thread.sleep(1200); } catch (InterruptedException e) { return; }
            File guestLog = new File(environment.getImageFs().getRootDir(),
                    com.winlator.cmod.xenvironment.ImageFs.CACHE_PATH + "/wallpaper_anim.log");
            String cmd = runner + " C:\\windows\\wallpaper_anim.exe "
                    + "Z:\\home\\xuser\\.cache\\wallpaper_anim.txt";
            StringBuilder record = new StringBuilder();
            for (int attempt = 1; attempt <= 3; attempt++) {
                if (ProcessHelper.listRunningWineProcesses().isEmpty()) {
                    record.append("attempt ").append(attempt).append(": no wine process\n");
                    break;
                }
                long before = guestLog.isFile() ? guestLog.lastModified() : 0;
                int pid = ProcessHelper.exec(cmd, env.toStringArray(), root, null);
                record.append("attempt ").append(attempt).append(": pid=").append(pid)
                        .append(" logBefore=").append(before).append('\n');
                Log.d("GuestLauncher", "Starting GIF wallpaper animator: " + cmd + " pid=" + pid);
                try {
                    // The helper writes its log the moment it starts. No new line means the
                    // process never reached main (wrong layer, missing C:\windows copy...).
                    long deadline = System.currentTimeMillis() + 6000;
                    while (System.currentTimeMillis() < deadline) {
                        Thread.sleep(400);
                        long after = guestLog.isFile() ? guestLog.lastModified() : 0;
                        if (after > before) {
                            record.append("helper alive, log=").append(guestLog).append('\n');
                            writeWallpaperAnimatorRecord(record, cmd, root);
                            return;
                        }
                    }
                    record.append("attempt ").append(attempt).append(": no helper log yet\n");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            writeWallpaperAnimatorRecord(record, cmd, root);
        }, "gif-wallpaper-helper");
        starter.setDaemon(true);
        starter.start();
    }

    private void writeWallpaperAnimatorRecord(StringBuilder record, String cmd, File root) {
        try {
            File log = new File(environment.getImageFs().getRootDir(),
                    com.winlator.cmod.xenvironment.ImageFs.CACHE_PATH + "/animator_launch.log");
            com.winlator.cmod.core.FileUtils.writeString(log,
                    "cmd=" + cmd + "\nroot=" + root + "\n" + record);
        } catch (Exception ignored) {}
    }

    private void addBox64EnvVars(EnvVars envVars, boolean enableLogs) {
        envVars.put("BOX64_NOBANNER", ProcessHelper.PRINT_DEBUG && enableLogs ? "0" : "1");
        envVars.put("BOX64_DYNAREC", "1");

        if (enableLogs) {
            envVars.put("BOX64_LOG", "1");
            envVars.put("BOX64_DYNAREC_MISSING", "1");
        }

        envVars.putAll(Box64PresetManager.getEnvVars("box64", environment.getContext(), box64Preset));
        envVars.put("BOX64_X11GLX", "1");
        envVars.put("BOX64_NORCFILES", "1");
    }

    public void suspendProcess() {
        synchronized (lock) {
            if (pid != -1) ProcessHelper.suspendProcess(pid);
        }
    }

    public void resumeProcess() {
        synchronized (lock) {
            if (pid != -1) ProcessHelper.resumeProcess(pid);
        }
    }
}
