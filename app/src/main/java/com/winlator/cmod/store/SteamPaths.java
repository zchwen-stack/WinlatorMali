package com.winlator.cmod.store;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.container.Container;
import com.winlator.cmod.core.SteamInstaller;
import com.winlator.cmod.core.StringUtils;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Ludashi's path adaptation for Steam games, ported to this build.
 *
 * <p>Ludashi never passes a game's real location to Wine or Steam. It links the game directory
 * once into a short, ASCII-only place and launches through that link:</p>
 * <ul>
 *   <li><b>Direct launch</b> (store shortcut): {@code C:\LudashiGames\<appid>} is a symlink in the
 *       prefix to the game directory, the Exec line is {@code C:\LudashiGames\<appid>\<exe>}.
 *       Always on C:, always ASCII, one link per app id — no staging copies, no renamed
 *       executables (Unity's {@code <exe>_Data} rule stays intact).</li>
 *   <li><b>Real Steam launch</b> (SteamLite agent): {@code Z:\steam\steamapps\common\<installdir>}
 *       is a symlink to the game directory and an {@code appmanifest_<appid>.acf} is written next
 *       to it, so the exe path handed to the agent is under {@code steamapps\common} — the marker
 *       its manifest staging keys on. The same link makes the Valve client see the game as
 *       installed.</li>
 * </ul>
 * Both links are idempotent: an existing link to the same directory is reused, a different
 * directory at that name (a real install) makes the helper pick {@code <name>_<appid>} instead.
 */
final class SteamPaths {
    private static final String TAG = "SteamPaths";
    static final String DIRECT_ROOT_WIN = "C:\\LudashiGames";
    static final String DIRECT_ROOT_DIR = "LudashiGames";

    private SteamPaths() {}

    /** Ludashi's install-folder name: ASCII letters, digits, dot, underscore and dash only. */
    static String installName(String raw, int appId) {
        StringBuilder sb = new StringBuilder();
        if (raw != null) {
            for (char c : raw.trim().toCharArray()) {
                if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                        || c == '.' || c == '_' || c == '-') sb.append(c);
                else if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '_') sb.append('_');
                if (sb.length() >= 64) break;
            }
        }
        String name = sb.toString();
        while (name.startsWith("_") || name.startsWith(".")) name = name.substring(1);
        while (name.endsWith("_")) name = name.substring(0, name.length() - 1);
        return name.isEmpty() ? "Game" + appId : name;
    }

    /** Creates {@code link} as a symlink to {@code target}; true when the link is usable. */
    private static boolean link(File target, File link) {
        try {
            Path lp = link.toPath();
            if (Files.isSymbolicLink(lp)) {
                Path now = Files.readSymbolicLink(lp);
                if (now.toFile().getAbsoluteFile().equals(target.getAbsoluteFile())
                        && link.isDirectory()) return true;
                Files.deleteIfExists(lp);
            } else if (Files.exists(lp)) {
                // A real file/directory of another install occupies the name: never touch it.
                return false;
            }
            File parent = link.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return false;
            Files.createSymbolicLink(lp, target.getAbsoluteFile().toPath());
            return link.isDirectory();
        } catch (IOException | UnsupportedOperationException e) {
            Log.w(TAG, "symlink failed: " + link + " -> " + target + ": " + e.getMessage());
            return false;
        }
    }

    /**
     * Real-Steam path: {@code Z:\steam\steamapps\common\<installdir>\<exe>} with the library
     * entry linked to {@code gameDir}. Returns null when the link cannot be made (the caller
     * then falls back to the plain imagefs path).
     */
    static String libraryLaunchPath(Context context, int appId, String installDirName, File gameDir, File exe) {
        try {
            File dir = gameDir.getCanonicalFile();
            File file = exe.getCanonicalFile();
            if (!file.getPath().startsWith(dir.getPath() + File.separator)) return null;
            File library = new File(SteamInstaller.getSteamDir(context), "steamapps/common");
            if (!library.isDirectory() && !library.mkdirs()) return null;
            String base = installName(installDirName, appId);
            File entry = new File(library, base);
            if (entry.exists() && !Files.isSymbolicLink(entry.toPath())
                    && !entry.getCanonicalFile().equals(dir)) {
                entry = new File(library, base + "_" + appId);
            }
            if (entry.getCanonicalFile().equals(dir)) {
                // Already inside the library: the plain path is already under the marker.
            } else if (!link(dir, entry)) {
                return null;
            }
            String rel = file.getPath().substring(dir.getPath().length() + 1).replace(File.separatorChar, '\\');
            return "Z:\\steam\\steamapps\\common\\" + entry.getName() + "\\" + rel;
        } catch (IOException e) {
            Log.w(TAG, "libraryLaunchPath failed: " + e.getMessage());
            return null;
        }
    }

    /**
     * Direct-launch path: {@code C:\LudashiGames\<appid>\<exe>} with the prefix link pointing at
     * {@code gameDir}. Returns null when the link cannot be made.
     */
    static String directLaunchPath(Container container, int appId, File gameDir, File exe) {
        try {
            File dir = gameDir.getCanonicalFile();
            File file = exe.getCanonicalFile();
            if (!file.getPath().startsWith(dir.getPath() + File.separator)) return null;
            File driveC = new File(container.getRootDir(), ".wine/drive_c");
            File root = new File(driveC, DIRECT_ROOT_DIR);
            if (!root.isDirectory() && !root.mkdirs()) return null;
            File entry = new File(root, appId > 0 ? Integer.toString(appId)
                    : "local" + Math.abs(dir.getPath().hashCode()));
            if (!link(dir, entry)) return null;
            String rel = file.getPath().substring(dir.getPath().length() + 1).replace(File.separatorChar, '\\');
            return DIRECT_ROOT_WIN + "\\" + entry.getName() + "\\" + rel;
        } catch (IOException e) {
            Log.w(TAG, "directLaunchPath failed: " + e.getMessage());
            return null;
        }
    }

    /** The unix path of {@code C:\LudashiGames\<appid>\<exe dir>} inside the given prefix (for Path=). */
    static String directWorkingDirectory(Context context, Container container, int appId, File gameDir, File exe) {
        try {
            File dir = gameDir.getCanonicalFile();
            File file = exe.getCanonicalFile();
            File driveC = new File(container.getRootDir(), ".wine/drive_c");
            File entry = new File(new File(driveC, DIRECT_ROOT_DIR),
                    appId > 0 ? Integer.toString(appId) : "local" + Math.abs(dir.getPath().hashCode()));
            String parent = file.getParentFile().getPath().substring(dir.getPath().length());
            String imageFsPath = com.winlator.cmod.xenvironment.ImageFs.find(context).getRootDir().getPath();
            String containerPath = container.getRootDir().getCanonicalPath();
            String containerHome = containerPath.startsWith(imageFsPath)
                    ? containerPath.substring(imageFsPath.length()) : "/home/" + com.winlator.cmod.xenvironment.ImageFs.USER;
            return containerHome + "/.wine/drive_c/" + DIRECT_ROOT_DIR + "/" + entry.getName()
                    + (parent.isEmpty() ? "" : parent.replace(File.separatorChar, '/'));
        } catch (IOException e) {
            return null;
        }
    }
}
