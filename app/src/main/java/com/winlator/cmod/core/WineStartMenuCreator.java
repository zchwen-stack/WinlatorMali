package com.winlator.cmod.core;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.container.Container;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.Locale;

public abstract class WineStartMenuCreator {
    private static int parseShowCommand(String value) {
        if (value.equals("SW_SHOWMAXIMIZED")) {
            return MSLink.SW_SHOWMAXIMIZED;
        }
        else if (value.equals("SW_SHOWMINNOACTIVE")) {
            return MSLink.SW_SHOWMINNOACTIVE;
        }
        else return MSLink.SW_SHOWNORMAL;
    }

    /**
     * The Steam entry points at the client Valve's bootstrapper installs into the container. Its launch options are
     * not stored in the JSON: they belong to the installed build (CEF/GPU workarounds, UI language, connection
     * mode), so they come from {@link SteamInstaller} and follow the device's region instead of being frozen here.
     */
    private static boolean isSteamEntry(JSONObject item) throws JSONException {
        if (!item.has("path")) return false;
        String path = item.getString("path").replace('\\', '/').toLowerCase(Locale.ROOT);
        return path.endsWith("/steam.exe");
    }

    /**
     * The Steam entries are .bat launchers in the prefix: the compatibility arguments and the DXVK environment live
     * in the batch file (a Start Menu .lnk is resolved by Wine's shell, which runs the .bat), so the client always
     * starts as "cd Z:\steam && steam.exe <args>" - the way it expects its working directory, with the rendering
     * profile applied regardless of how the shortcut was opened.
     *
     * <p>One batch per rendering profile is written - GPU compositing, Big Picture boot, compatibility and pure
     * software - because which one comes up depends on the driver, and a wrong pick shows as a black window rather
     * than an error. All of them are regenerated on every launch, so an app update reaches containers that already
     * exist without recreating them.
     */
    private static void writeSteamBatches(Context context, Container container) {
        File windowsDir = new File(container.getRootDir(), ".wine/drive_c/windows");
        for (SteamInstaller.LaunchProfile profile : SteamInstaller.LaunchProfile.values()) {
            File bat = new File(windowsDir, profile.getBatchFileName());
            FileUtils.writeString(bat, SteamInstaller.buildBatchScript(context, container, profile));
        }
        // The helper supervisor every profile starts before the client. Written once, not per profile, because all
        // launchers share it.
        FileUtils.writeString(new File(windowsDir, SteamInstaller.GUARD_BAT_NAME), SteamInstaller.buildGuardScript());
        Log.d("WineStartMenuCreator", "Steam batches -> " + windowsDir + " [GPU + BIGPICTURE + COMPAT + SOFT + SINGLE + guard]");
    }

    /**
     * The menu carries several Steam entries on purpose: the rendering path that works depends on the driver, and
     * a wrong pick shows as a black window rather than an error. "gpu" (the default), "bigpicture" (boots straight
     * into the console UI), "safe" (GPU raster with software compositing) and "soft" (no GPU in CEF at all).
     */
    private static SteamInstaller.LaunchProfile getLaunchProfile(JSONObject item) {
        String mode = item.optString("launchMode", "gpu").toLowerCase(Locale.ROOT);
        switch (mode) {
            case "bigpicture":
                return SteamInstaller.LaunchProfile.BIGPICTURE;
            case "safe":
                return SteamInstaller.LaunchProfile.COMPAT;
            case "soft":
                return SteamInstaller.LaunchProfile.SOFT;
            case "single":
                return SteamInstaller.LaunchProfile.SINGLE;
            default:
                return SteamInstaller.LaunchProfile.GPU;
        }
    }

    private static void createMenuEntry(Context context, Container container, JSONObject item, File currentDir) throws JSONException {
        if (item.has("children")) {
            currentDir = new File(currentDir, item.getString("name"));
            currentDir.mkdirs();

            JSONArray children = item.getJSONArray("children");
            for (int i = 0; i < children.length(); i++) createMenuEntry(context, container, children.getJSONObject(i), currentDir);
        }
        else {
            boolean steam = isSteamEntry(item);
            // Steam ships inside the APK and is unpacked into the imagefs. A menu entry that points at a client that
            // is not there yet would be a dead link, so it is written once the client is actually present.
            if (steam && !SteamInstaller.isInstalled(context)) return;

            File outputFile = new File(currentDir, item.getString("name")+".lnk");
            MSLink.Options options = new MSLink.Options();
            options.targetPath = item.getString("path");
            options.cmdArgs = item.optString("cmdArgs");
            options.iconLocation = item.optString("iconLocation", options.targetPath);
            options.iconIndex = item.optInt("iconIndex", 0);
            if (item.has("showCommand")) options.showCommand = parseShowCommand(item.getString("showCommand"));
            if (steam) {
                SteamInstaller.LaunchProfile profile = getLaunchProfile(item);
                options.targetPath = profile.getBatchGuestPath();
                options.cmdArgs = "";
                options.iconLocation = SteamInstaller.getGuestPath();
                // The .bat runs under cmd.exe, whose console would otherwise sit in front of the client. Minimizing
                // it keeps the batch alive (the batch is the guest process Winlator tracks) while Steam's window
                // gets the foreground.
                options.showCommand = MSLink.SW_SHOWMINNOACTIVE;
                Log.d("WineStartMenuCreator", "Steam entry -> " + outputFile + " (" + profile.getBatchGuestPath() + ")");
            }
            MSLink.createFile(options, outputFile);
        }
    }

    private static void removeMenuEntry(JSONObject item, File currentDir) throws JSONException {
        if (item.has("children")) {
            currentDir = new File(currentDir, item.getString("name"));

            JSONArray children = item.getJSONArray("children");
            for (int i = 0; i < children.length(); i++) removeMenuEntry(children.getJSONObject(i), currentDir);

            if (FileUtils.isEmpty(currentDir)) currentDir.delete();
        }
        else (new File(currentDir, item.getString("name")+".lnk")).delete();
    }

    private static void removeOldMenu(File containerStartMenuFile, File startMenuDir) throws JSONException {
        if (!containerStartMenuFile.isFile()) return;
        JSONArray data = new JSONArray(FileUtils.readString(containerStartMenuFile));
        for (int i = 0; i < data.length(); i++) removeMenuEntry(data.getJSONObject(i), startMenuDir);
    }

    public static void create(Context context, Container container) {
        try {
            File startMenuDir = container.getStartMenuDir();
            File containerStartMenuFile = new File(container.getRootDir(), ".startmenu");
            removeOldMenu(containerStartMenuFile, startMenuDir);

            JSONArray data = new JSONArray(FileUtils.readString(context, "wine_startmenu.json"));
            FileUtils.writeString(containerStartMenuFile, data.toString());
            for (int i = 0; i < data.length(); i++) createMenuEntry(context, container, data.getJSONObject(i), startMenuDir);

            if (SteamInstaller.isInstalled(context)) {
                // Always (re)write both launchers: even if the .lnk is already there, the batch is what carries the
                // arguments and the DXVK environment, and what the shortcut executes.
                writeSteamBatches(context, container);
                // All of the tuning is baked into the shipped client (inline <style>, neutralised CSS, VP8
                // startup videos, guarded WebChat call). These three are idempotent repair paths: a Steam client
                // self-update can replace those files behind our back, and the marker/byte checks make each of
                // them a no-op on the build that came out of the asset.
                SteamUiPatcher.apply(context);
                SteamPerfPatch.apply(context);
                // The client looks up its install path under HKCU\Software\Valve\Steam; without the keys it falls
                // back to the bootstrapper. This was never wired up before, which is why a fresh container could sit
                // on "正在更新 Steam" instead of opening the UI.
                SteamInstaller.applyRegistryIfNeeded(container);
                Log.d("WineStartMenuCreator", "Steam GPU compositing = "
                        + SteamInstaller.usesGpuCompositing(new File(container.getRootDir(),
                        ".wine/drive_c/windows/" + SteamInstaller.LaunchProfile.GPU.getBatchFileName())));
            }
        }
        catch (JSONException e) {}
    }
}
