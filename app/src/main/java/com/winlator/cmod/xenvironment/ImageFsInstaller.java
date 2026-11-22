package com.winlator.cmod.xenvironment;

import android.content.Context;
import android.util.Log;

import androidx.appcompat.app.AppCompatActivity;

import com.winlator.cmod.MainActivity;
import com.winlator.cmod.R;
import com.winlator.cmod.SettingsFragment;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.DownloadProgressDialog;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.PreloaderDialog;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

public abstract class ImageFsInstaller {

    /**
     * Wayland client runtime for winewayland.so (unixlib). The imagefs ships libxkbcommon but not
     * libwayland-client/libwayland-egl; without them dlopen(winewayland.so) fails on its NEEDED
     * entries and Wine never connects to the embedded compositor (black screen, no client).
     * Versioned by file presence: no imagefs reinstall needed.
     */
    public static void installWaylandLibsIfNeeded(Context context) {
        try {
            ImageFs imageFs = ImageFs.find(context);
            File libDir = imageFs.getLibDir();
            File client = new File(libDir, "libwayland-client.so");
            File egl = new File(libDir, "libwayland-egl.so");
            if (client.isFile() && egl.isFile()) return;
            if (!libDir.exists()) libDir.mkdirs();
            boolean ok = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, context,
                    "wayland-libs.tzst", libDir);
            Log.i("ImageFsInstaller", "Wayland client libs " + (ok ? "installed" : "FAILED to install")
                    + " into " + libDir);
        } catch (Exception e) {
            Log.e("ImageFsInstaller", "installWaylandLibsIfNeeded failed: " + e.getMessage());
        }
    }

    public static final byte LATEST_VERSION = 21;
    private static final AtomicBoolean isInstalling = new AtomicBoolean(false);

    /**
     * Wine/Proton layers shipped inside the APK (assets/wine_entries). They are unpacked as part of
     * the imagefs install; this list is only used to backfill an imagefs that was created by an
     * older build which did not ship them.
     */
    private static final String[] BUNDLED_WINES = {
            WineInfo.BUNDLED_ARM64EC,
            WineInfo.BUNDLED_X86_64
    };

    private static final AtomicBoolean isInstallingBundledWine = new AtomicBoolean(false);


    private static void resetContainerImgVersions(Context context) {
        ContainerManager manager = new ContainerManager(context);
        for (Container container : manager.getContainers()) {
            String imgVersion = container.getExtra("imgVersion");
            String wineVersion = container.getWineVersion();
            if (!imgVersion.isEmpty() && WineInfo.isMainWineVersion(wineVersion) && Short.parseShort(imgVersion) <= 5) {
                container.putExtra("wineprefixNeedsUpdate", "t");
            }

            container.putExtra("imgVersion", null);
            container.saveData();
        }
    }

    private static boolean bundledWineInstalled(File rootDir, String identifier) {
        return new File(rootDir, "opt/" + identifier + "/bin/wine").isFile();
    }

    /**
     * Unpacks the bundled Proton 9 layers when an already installed imagefs does not have them.
     * Versioned separately from the imagefs (like the Steam client), so an app update that only
     * ships the runtimes does not cost the user a full system reinstall.
     */
    public static void installBundledWinesIfNeeded(final MainActivity activity) {
        ImageFs imageFs = ImageFs.find(activity);
        File rootDir = imageFs.getRootDir();
        boolean missing = false;
        for (String identifier : BUNDLED_WINES)
            if (!bundledWineInstalled(rootDir, identifier)) missing = true;
        if (!missing) return;
        if (!isInstallingBundledWine.compareAndSet(false, true)) return;

        final DownloadProgressDialog dialog = new DownloadProgressDialog(activity);
        dialog.show(R.string.installing_system_files);

        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                for (String identifier : BUNDLED_WINES) {
                    if (bundledWineInstalled(rootDir, identifier)) continue;
                    File outDir = new File(rootDir, "opt/" + identifier);
                    FileUtils.delete(outDir);
                    outDir.mkdirs();
                    boolean ok = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, activity,
                            identifier + ".tzst", outDir);
                    if (!ok) {
                        Log.e("ImageFsInstaller", "Unable to unpack bundled " + identifier + ".tzst");
                        FileUtils.delete(outDir);
                    }
                    else Log.i("ImageFsInstaller", "Bundled runtime installed: " + identifier);
                }
            }
            finally {
                isInstallingBundledWine.set(false);
                dialog.closeOnUiThread();
            }
        });
    }


    public static void installWineFromAssets(final MainActivity activity) {        String[] versions = activity.getResources().getStringArray(R.array.wine_entries);
        File rootDir = ImageFs.find(activity).getRootDir();
        for (String version : versions) {
            String assetName = version + ".tzst";
            try {
                java.io.InputStream is = activity.getAssets().open(assetName);
                is.close();
                File outFile = new File(rootDir, "/opt/" + version);
                outFile.mkdirs();
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, activity, assetName, outFile);
            } catch (Exception ignored) {}
        }
    }

    public static void installDriversFromAssets(final MainActivity activity) {
        AdrenotoolsManager adrenotoolsManager = new AdrenotoolsManager(activity);
        String[] adrenotoolsAssetDrivers = activity.getResources().getStringArray(R.array.wrapper_graphics_driver_version_entries);

        for (String driver : adrenotoolsAssetDrivers) {
            // Labels like "PanVK_G57" are not asset names: the archive is
            // adrenotools-panvk_g57.tzst, so always go through the identifier.
            adrenotoolsManager.extractDriverFromResources(
                    com.winlator.cmod.core.StringUtils.parseIdentifier(driver));
        }
    }

    public static void installFromAssets(final MainActivity activity) {
        if (!isInstalling.compareAndSet(false, true)) return;
        AppUtils.keepScreenOn(activity);
        ImageFs imageFs = ImageFs.find(activity);
        File rootDir = imageFs.getRootDir();

        SettingsFragment.resetEmulatorsVersion(activity);

        final DownloadProgressDialog dialog = new DownloadProgressDialog(activity);
        dialog.show(R.string.installing_system_files);
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                clearRootDir(rootDir);
                final byte compressionRatio = 30;
                final long contentLength = (long)(FileUtils.getSize(activity, "imagefs.tzst") * (100.0f / compressionRatio));
                AtomicLong totalSizeRef = new AtomicLong();

                boolean success = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, activity, "imagefs.tzst", rootDir, (file, size) -> {
                    if (size > 0) {
                        long totalSize = totalSizeRef.addAndGet(size);
                        final int progress = (int)(((float)totalSize / contentLength) * 100);
                        activity.runOnUiThread(() -> dialog.setProgress(progress));
                    }
                    return file;
                });

                if (success) {
                    installWineFromAssets(activity);
                    installDriversFromAssets(activity);
                    imageFs.createImgVersionFile(LATEST_VERSION);
                    FileUtils.symlink("libSDL2-2.0.so", new File(imageFs.getLibDir(), "libSDL2-2.0.so.0").getAbsolutePath());
                    resetContainerImgVersions(activity);
                }
                else AppUtils.showToast(activity, R.string.unable_to_install_system_files);
            } finally {
                isInstalling.set(false);
                dialog.closeOnUiThread();
                activity.runOnUiThread(() -> {
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        com.winlator.cmod.contents.WineDownloader.checkFirstLaunchWineSetup(activity);
                    }
                });
            }
        });
    }

    public static boolean installIfNeeded(final MainActivity activity) {
        if (isInstalling.get()) return true;
        ImageFs imageFs = ImageFs.find(activity);
        if (!imageFs.isValid() || imageFs.getVersion() < LATEST_VERSION) {
            installFromAssets(activity);
            return true;
        }
        // The imagefs itself is fine. There is deliberately no Steam step here any more: the
        // Windows client is downloaded from Valve's update service on first use (see
        // com.winlator.cmod.store.WindowsSteamClient), and the bundled SteamLite agent is unpacked
        // lazily by the first Real-Steam launch, so an app update no longer unpacks 275 MB into
        // the imagefs before the user has asked for Steam at all.
        // Same idea for the Wine/Proton layers: an old install may predate the bundled Proton 9,
        // which is what makes a container boot instead of sitting on a black screen.
        installBundledWinesIfNeeded(activity);
        return false;
    }

    private static void clearOptDir(File optDir) {
        File[] files = optDir.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.getName().equals("installed-wine")) continue;
                FileUtils.delete(file);
            }
        }
    }

    private static void clearRootDir(File rootDir) {
        if (rootDir.isDirectory()) {
            File[] files = rootDir.listFiles();
            if (files != null) {
                for (File file : files) {
                    if (file.isDirectory()) {
                        String name = file.getName();
                        if (name.equals("home")) {
                            continue;
                        }
                    }
                    FileUtils.delete(file);
                }
            }
        }
        else rootDir.mkdirs();
    }
}
