package com.winlator.cmod.store;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.xenvironment.ImageFs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Local (non-Steam) games the user imported into the library.
 *
 * <p>Stored as a small JSON registry in the app's files dir — deliberately NOT as fake
 * appmanifest_*.acf files: a forged manifest would lie to the real Steam client about ownership
 * and state. The registry only remembers what the user pointed at; the game files themselves live
 * inside the imagefs (so the guest can reach them through Z:) and are launched through ordinary
 * container shortcuts, or through Real Steam when the user supplies the title's Steam AppID.
 */
final class LocalGames {
    private static final String TAG = "LocalGames";

    static final class Entry {
        final int id;
        String name;
        /** Absolute Android path of the game folder (inside the imagefs). */
        String dir;
        /** Executable relative to {@link #dir}, "" when not chosen yet. */
        String exe;
        /** The title's Steam AppID for Real Steam launches; 0 = unknown / plain shortcut only. */
        int steamAppId;

        Entry(int id, String name, String dir, String exe, int steamAppId) {
            this.id = id;
            this.name = name;
            this.dir = dir;
            this.exe = exe;
            this.steamAppId = steamAppId;
        }
    }

    private LocalGames() {}

    private static File file(Context context) {
        return new File(context.getFilesDir(), "local_games.json");
    }

    static synchronized List<Entry> load(Context context) {
        List<Entry> entries = new ArrayList<>();
        try {
            File f = file(context);
            if (!f.isFile()) return entries;
            JSONArray array = new JSONArray(FileUtils.readString(f));
            boolean migrated = false;
            for (int i = 0; i < array.length(); i++) {
                JSONObject o = array.optJSONObject(i);
                if (o == null) continue;
                Entry entry = new Entry(o.optInt("id", i + 1), o.optString("name", "Local game"),
                        o.optString("dir", ""), o.optString("exe", ""), o.optInt("steamAppId", 0));
                // Imports made before the global localgames folder lived under home/xuser (a
                // symlink that follows the active container), so they vanished on a container
                // switch and their shortcuts said "file not found". Move such a folder into the
                // global root once and update the registry.
                File dir = entry.dir == null || entry.dir.isEmpty() ? null : new File(entry.dir);
                if (dir == null || !dir.isDirectory()) {
                    File migratedDir = migrateLegacyDir(context, entry.name);
                    if (migratedDir != null) {
                        entry.dir = migratedDir.getAbsolutePath();
                        migrated = true;
                    }
                } else {
                    // winhandler / ShellExecuteExA are ANSI: a game under a Chinese (or any
                    // non-ASCII / spaced) folder name is reported as "file not found" even
                    // though the file is there. Rename such a folder once, and repoint the
                    // shortcuts that were written for the old name.
                    File safe = ensureAnsiDir(context, dir);
                    if (safe != null && !safe.getAbsolutePath().equals(dir.getAbsolutePath())) {
                        entry.dir = safe.getAbsolutePath();
                        migrated = true;
                    }
                }
                entries.add(entry);
            }
            if (migrated) save(context, entries);
        } catch (Exception e) {
            Log.w(TAG, "registry unreadable: " + e.getMessage());
        }
        return entries;
    }

    /** True when every segment is plain ASCII without spaces (the guest shell is an ANSI exe). */
    static boolean isAnsiSafePath(String path) {
        if (path == null) return false;
        for (int i = 0; i < path.length(); i++) {
            char c = path.charAt(i);
            if (c >= 128 || c == ' ') return false;
        }
        return true;
    }

    /** {@code 中文 游戏} -> {@code game}; {@code My Game} -> {@code My_Game}. */
    static String asciiName(String base) {
        StringBuilder sb = new StringBuilder();
        if (base != null) {
            for (int i = 0; i < base.length() && sb.length() < 40; i++) {
                char c = base.charAt(i);
                if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                        || c == '.' || c == '_' || c == '-') sb.append(c);
                else if (c == ' ') sb.append('_');
            }
        }
        String name = sb.toString().replaceAll("_+", "_").replaceAll("^[_.\\-]+", "").replaceAll("[_.\\-]+$", "");
        return name.isEmpty() ? "game" : name;
    }

    /** First free child of {@code parent} for {@code base} (base, base_2, base_3...). */
    static File uniqueChild(File parent, String base) {
        File candidate = new File(parent, base);
        for (int suffix = 2; candidate.exists() || java.nio.file.Files.isSymbolicLink(candidate.toPath()); suffix++)
            candidate = new File(parent, base + "_" + suffix);
        return candidate;
    }

    /**
     * Moves/renames a game folder whose path cannot travel through the ANSI guest shell, and
     * rewrites the container shortcuts that pointed at the old path. Returns the new folder, or
     * the original when nothing had to change / the move failed.
     */
    static File ensureAnsiDir(Context context, File dir) {
        if (dir == null || !dir.isDirectory()) return dir;
        try {
            ImageFs imageFs = ImageFs.find(context);
            File root = imageFs.getRootDir().getCanonicalFile();
            File canonical = dir.getCanonicalFile();
            String rootPath = root.getPath();
            if (!canonical.getPath().startsWith(rootPath + File.separator)) return dir;
            String relative = canonical.getPath().substring(rootPath.length() + 1)
                    .replace(File.separatorChar, '/');
            if (isAnsiSafePath(relative)) return dir;

            File home = new File(root, "home").getCanonicalFile();
            boolean underContainerHome = canonical.getPath().startsWith(home.getPath() + File.separator);
            File destRoot = underContainerHome ? new File(root, "localgames")
                    : canonical.getParentFile();
            if (destRoot == null) return dir;
            if (!destRoot.isDirectory() && !destRoot.mkdirs()) return dir;
            File dest = uniqueChild(destRoot, asciiName(canonical.getName()));
            // Same filesystem (both under imagefs): a rename is instant. If it ever fails, leave
            // the folder alone - the shortcut/Real-Steam staging still provides an ASCII alias.
            try {
                java.nio.file.Files.move(canonical.toPath(), dest.toPath());
            } catch (Exception moveError) {
                Log.w(TAG, "cannot rename " + canonical + " -> " + dest + ": " + moveError.getMessage());
                return dir;
            }
            if (!dest.isDirectory()) return dir;

            String oldParent = relative.contains("/")
                    ? relative.substring(0, relative.lastIndexOf('/')) : "";
            // A shortcut may hold the pre-symlink path (home/xuser/...), while getCanonicalFile
            // resolved it to the real container home (home/xuser-N/...). Repair both spellings.
            String rawParent = "";
            String rawPath = dir.getAbsolutePath();
            if (rawPath.startsWith(rootPath + File.separator)) {
                String rawRelative = rawPath.substring(rootPath.length() + 1).replace(File.separatorChar, '/');
                rawParent = rawRelative.contains("/") ? rawRelative.substring(0, rawRelative.lastIndexOf('/')) : "";
            }
            File destCanonical = dest.getCanonicalFile();
            String newRelative = destCanonical.getPath().substring(rootPath.length() + 1)
                    .replace(File.separatorChar, '/');
            String newParent = newRelative.contains("/")
                    ? newRelative.substring(0, newRelative.lastIndexOf('/')) : "";
            if (!oldParent.equals(newParent)) repairShortcuts(root, oldParent, newParent);
            if (!rawParent.isEmpty() && !rawParent.equals(oldParent)) repairShortcuts(root, rawParent, newParent);
            Log.i(TAG, "renamed non-ANSI game folder " + canonical + " -> " + dest);
            return dest;
        } catch (Throwable t) {
            Log.w(TAG, "ensureAnsiDir failed for " + dir + ": " + t.getMessage());
            return dir;
        }
    }

    /** Replaces the Z: path of every container shortcut that still names the old folder. */
    private static void repairShortcuts(File imageFsRoot, String oldParent, String newParent) {
        if (oldParent.isEmpty() || oldParent.equals(newParent)) return;
        // A game sitting directly in a container home (home/xuser) would make this replacement
        // touch every other shortcut; leave that (rare) case to the launch-time ASCII staging.
        if (oldParent.matches("home/[^/]+")) return;
        File home = new File(imageFsRoot, "home");
        File[] homes = home.listFiles();
        if (homes == null) return;
        String oldBackslash = "\\" + oldParent.replace('/', '\\');
        String newBackslash = "\\" + newParent.replace('/', '\\');
        String oldSlash = "/" + oldParent;
        String newSlash = "/" + newParent;
        // Only replace path segments, never a prefix of a longer, different folder name, and
        // also handle the Path= line where the folder ends the line.
        String[] oldNeedles = {oldBackslash + "\\", oldBackslash + "\n", oldSlash + "/", oldSlash + "\n"};
        String[] newValues = {newBackslash + "\\", newBackslash + "\n", newSlash + "/", newSlash + "\n"};
        for (File containerHome : homes) {
            File desktop = new File(containerHome, "Desktop");
            File[] shortcuts = desktop.listFiles((d, n) -> n.endsWith(".desktop"));
            if (shortcuts == null) continue;
            for (File shortcut : shortcuts) {
                try {
                    String text = FileUtils.readString(shortcut);
                    if (text == null || (!text.contains(oldBackslash) && !text.contains(oldSlash))) continue;
                    String repaired = text;
                    for (int i = 0; i < oldNeedles.length; i++)
                        repaired = repaired.replace(oldNeedles[i], newValues[i]);
                    if (repaired.equals(text)) continue;
                    FileUtils.writeString(shortcut, repaired);
                    Log.i(TAG, "repaired shortcut " + shortcut);
                } catch (Exception e) {
                    Log.w(TAG, "could not repair " + shortcut + ": " + e.getMessage());
                }
            }
        }
    }

    private static synchronized void save(Context context, List<Entry> entries) {
        try {
            JSONArray array = new JSONArray();
            for (Entry e : entries) {
                JSONObject o = new JSONObject();
                o.put("id", e.id);
                o.put("name", e.name);
                o.put("dir", e.dir);
                o.put("exe", e.exe);
                o.put("steamAppId", e.steamAppId);
                array.put(o);
            }
            FileUtils.writeString(file(context), array.toString(2));
        } catch (Exception e) {
            Log.e(TAG, "registry write failed: " + e.getMessage());
        }
    }

    /**
     * Finds a pre-localgames import of {@code name} (home/xuser/LocalGames in the active or any
     * container home) and moves it to {@code imagefs/localgames}. Returns the new folder or null.
     */
    private static File migrateLegacyDir(Context context, String name) {
        if (name == null || name.isEmpty()) return null;
        try {
            ImageFs imageFs = ImageFs.find(context);
            File root = imageFs.getRootDir();
            File globalRoot = new File(root, "localgames");
            File dest = new File(globalRoot, name);
            if (dest.isDirectory()) return dest;
            java.util.List<File> candidates = new java.util.ArrayList<>();
            File active = new File(root, "home/" + ImageFs.USER + "/LocalGames/" + name);
            if (active.isDirectory()) candidates.add(active);
            File home = new File(root, "home");
            File[] containers = home.listFiles();
            if (containers != null) {
                for (File container : containers) {
                    if (!container.isDirectory()) continue;
                    File legacy = new File(container, "LocalGames/" + name);
                    if (legacy.isDirectory()) candidates.add(legacy);
                }
            }
            if (candidates.isEmpty()) return null;
            if (!globalRoot.isDirectory() && !globalRoot.mkdirs()) return null;
            File source = candidates.get(0);
            try {
                java.nio.file.Files.move(source.toPath(), dest.toPath());
            } catch (Exception moveError) {
                if (!FileUtils.copy(source, dest)) return null;
                FileUtils.delete(source);
            }
            Log.i(TAG, "migrated legacy local game " + source + " -> " + dest);
            return dest;
        } catch (Throwable t) {
            Log.w(TAG, "legacy local game migration failed: " + t.getMessage());
            return null;
        }
    }

    static synchronized Entry add(Context context, String name, String dir, String exe) {
        List<Entry> entries = load(context);
        int maxId = 0;
        for (Entry e : entries) maxId = Math.max(maxId, e.id);
        Entry entry = new Entry(maxId + 1, name, dir, exe, 0);
        entries.add(entry);
        save(context, entries);
        return entry;
    }

    static synchronized void update(Context context, Entry entry) {
        List<Entry> entries = load(context);
        for (int i = 0; i < entries.size(); i++) {
            if (entries.get(i).id == entry.id) {
                entries.set(i, entry);
                break;
            }
        }
        save(context, entries);
    }

    static synchronized void remove(Context context, int id) {
        List<Entry> entries = load(context);
        entries.removeIf(e -> e.id == id);
        save(context, entries);
    }

    static Entry byNegativeAppId(Context context, int appId) {
        if (appId >= 0) return null;
        for (Entry e : load(context)) {
            if (-e.id == appId) return e;
        }
        return null;
    }
}