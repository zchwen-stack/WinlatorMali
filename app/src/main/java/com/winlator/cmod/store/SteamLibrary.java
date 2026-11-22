package com.winlator.cmod.store;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.core.SteamInstaller;
import com.winlator.cmod.core.VdfParser;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The Steam libraries that actually exist on this device - Bannerlator's
 * {@code SteamLibraryLocations} + {@code SteamAppManifest}, reduced to what the store screen shows.
 *
 * <p>Two files decide what is installed, and both belong to the client, not to this app:
 * <ul>
 *   <li>{@code config/libraryfolders.vdf} lists every library folder the client knows (the client's
 *       own folder plus each extra drive the user added). Its {@code path} values are Windows
 *       paths - {@code Z:\steam} for the client in the imagefs, {@code D:\SteamLibrary} for a card.</li>
 *   <li>{@code steamapps/appmanifest_<appid>.acf} is written per installed app:
 *       {@code name}, {@code installdir}, {@code SizeOnDisk}, {@code StateFlags}.</li>
 * </ul>
 *
 * <p>Reading those instead of a private database is the whole point of the port: the list is what
 * the Steam client itself would show, including games installed by the client, by a card moved
 * from another device, or by a previous container. A game whose manifest says
 * {@code StateFlags & 4} (fully installed) but whose folder is gone is reported as not installed -
 * a half-copied library is common and a wrong "installed" badge is worse than no badge.
 *
 * <p>A {@code path} is translated back to an Android path through the same mapping the launcher
 * uses: {@code Z:} is the imagefs root, and any other letter is looked up in the client's own
 * {@code dosdevices} through the container that owns it. Only {@code Z:} is scanned here - the
 * client always lives in the imagefs (see {@link SteamInstaller}), so every library the client can
 * reach through it is either under the imagefs or on a drive this app cannot see without a
 * container. Those are reported by path only, never guessed at.
 */
final class SteamLibrary {

    private static final String TAG = "SteamLibrary";

    /** One installed app, as the client's own manifest describes it. */
    static final class App {
        final int appId;
        final String name;
        final String installDirName;
        /** Android path of {@code steamapps/common/<installdir>}, or null when it is not a real folder. */
        final File installDir;
        final long sizeOnDisk;
        final long lastUpdated;
        final boolean installed;
        final String libraryPath;

        App(int appId, String name, String installDirName, File installDir, long sizeOnDisk,
            long lastUpdated, boolean installed, String libraryPath) {
            this.appId = appId;
            this.name = name;
            this.installDirName = installDirName;
            this.installDir = installDir;
            this.sizeOnDisk = sizeOnDisk;
            this.lastUpdated = lastUpdated;
            this.installed = installed;
            this.libraryPath = libraryPath;
        }

        /** The exe the client would start, when the folder holds exactly one obvious candidate. */
        File guessExecutable() {
            return SteamLibrary.guessExecutable(installDir);
        }
    }

    private SteamLibrary() {}

    /** The client's folder in the imagefs ({@code Z:\steam}). */
    static File clientRoot(Context context) {
        return SteamInstaller.getSteamDir(context);
    }

    /** Every library folder the client has registered, the client's own folder first. */
    static List<File> libraries(Context context) {
        return libraries(clientRoot(context));
    }

    static List<File> libraries(File clientRoot) {
        Set<File> libraries = new LinkedHashSet<>();
        if (clientRoot != null) libraries.add(clientRoot);
        if (clientRoot == null) return new ArrayList<>(libraries);

        File config = new File(clientRoot, "config/libraryfolders.vdf");
        if (!config.isFile()) return new ArrayList<>(libraries);

        try {
            VdfParser.Node root = VdfParser.parse(com.winlator.cmod.core.FileUtils.readString(config));
            VdfParser.Node folders = root.node("libraryfolders");
            if (folders == null) folders = root.node("LibraryFolders");
            if (folders == null) return new ArrayList<>(libraries);
            for (String key : folders.children().keySet()) {
                VdfParser.Node entry = folders.node(key);
                if (entry == null) continue;
                File resolved = resolveGuestPath(clientRoot, entry.string("path"));
                if (resolved != null) libraries.add(resolved);
            }
        }
        catch (Exception e) {
            Log.w(TAG, "libraryfolders.vdf unreadable: " + e.getMessage());
        }
        return new ArrayList<>(libraries);
    }

    /**
     * {@code "Z:\steam"} → the imagefs {@code steam} folder. Any other drive is left alone: without
     * the container there is no way to know what it points at, and inventing one would scan the
     * wrong folder.
     */
    private static File resolveGuestPath(File clientRoot, String guestPath) {
        if (guestPath == null) return null;
        String path = guestPath.trim();
        if (path.isEmpty()) return null;
        String lower = path.toLowerCase(Locale.US);
        if (lower.startsWith("z:")) {
            String rest = path.substring(2).replace('\\', '/');
            while (rest.startsWith("/")) rest = rest.substring(1);
            if (rest.isEmpty()) return null;
            // The client's root is the imagefs root plus "steam"; walk up once for Z:\ itself.
            File imageFsRoot = clientRoot.getParentFile();
            return imageFsRoot == null ? null : new File(imageFsRoot, rest);
        }
        return null;
    }

    /** Installed apps across every readable library, newest change first. */
    static List<App> scan(Context context) {
        return scan(clientRoot(context));
    }

    static List<App> scan(File clientRoot) {
        List<App> apps = new ArrayList<>();
        if (clientRoot == null) return apps;
        for (File library : libraries(clientRoot)) {
            File steamApps = new File(library, "steamapps");
            if (!steamApps.isDirectory()) continue;
            File[] manifests = steamApps.listFiles((dir, name) -> {
                String lower = name.toLowerCase(Locale.US);
                return lower.startsWith("appmanifest_") && lower.endsWith(".acf");
            });
            if (manifests == null) continue;
            for (File manifest : manifests) {
                App app = readManifest(manifest, steamApps);
                if (app != null) apps.add(app);
            }
        }
        Collections.sort(apps, Comparator.comparingLong((App app) -> app.lastUpdated).reversed());
        return apps;
    }

    private static App readManifest(File manifest, File steamApps) {
        try {
            VdfParser.Node root = VdfParser.parse(com.winlator.cmod.core.FileUtils.readString(manifest));
            VdfParser.Node state = root.node("AppState");
            if (state == null) return null;
            int appId = (int) state.number("appid", 0);
            if (appId <= 0) return null;
            String name = state.string("name");
            String installDirName = state.string("installdir");
            long sizeOnDisk = state.number("SizeOnDisk", 0);
            long lastUpdated = state.number("LastUpdated", 0);
            int stateFlags = (int) state.number("StateFlags", 0);
            // Bit 2 (value 4) is "fully installed"; without it the client is still downloading or
            // the manifest belongs to an uninstalled app that kept its file behind.
            boolean installed = (stateFlags & 4) != 0;

            File installDir = null;
            if (!installDirName.isEmpty()) {
                File common = new File(steamApps, "common");
                File candidate = new File(common, installDirName);
                if (candidate.isDirectory()) installDir = candidate;
                else installed = false;
            }
            else {
                installed = false;
            }
            return new App(appId, name.isEmpty() ? "App " + appId : name, installDirName, installDir,
                    sizeOnDisk, lastUpdated, installed, steamApps.getParentFile().getAbsolutePath());
        }
        catch (RuntimeException e) {
            Log.w(TAG, "manifest unreadable: " + manifest.getName() + " (" + e.getMessage() + ")");
            return null;
        }
    }

    /**
     * The game exe inside an install folder: the first {@code .exe} whose name matches the folder,
     * else the shallowest {@code .exe} that is not a redistributable or the Steam wrapper. Both
     * heuristics are the ones the client's own "Browse local files" users apply; a wrong guess only
     * prefills the shortcut dialog, which the user confirms.
     */
    static File guessExecutable(File installDir) {
        if (installDir == null || !installDir.isDirectory()) return null;
        String folder = installDir.getName().toLowerCase(Locale.US).replaceAll("[^a-z0-9]", "");
        List<File> candidates = new ArrayList<>();
        collectExecutables(installDir, candidates, 0);
        if (candidates.isEmpty()) return null;
        for (File candidate : candidates) {
            String base = candidate.getName().toLowerCase(Locale.US);
            String normalized = base.replace(".exe", "").replaceAll("[^a-z0-9]", "");
            if (!folder.isEmpty() && (normalized.contains(folder) || folder.contains(normalized))) {
                return candidate;
            }
        }
        for (File candidate : candidates) {
            String base = candidate.getName().toLowerCase(Locale.US);
            if (base.contains("unins") || base.contains("vcredist") || base.contains("dxsetup")
                    || base.contains("crashreport") || base.contains("launcher_") ) {
                continue;
            }
            return candidate;
        }
        return candidates.get(0);
    }

    private static void collectExecutables(File dir, List<File> out, int depth) {
        if (depth > 3 || out.size() >= 64) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File file : files) {
            if (file.isDirectory()) {
                String name = file.getName().toLowerCase(Locale.US);
                if (name.equals("redist") || name.equals("_commonredist") || name.equals("support")) continue;
                collectExecutables(file, out, depth + 1);
            }
            else if (file.getName().toLowerCase(Locale.US).endsWith(".exe")) {
                out.add(file);
            }
        }
    }
}
