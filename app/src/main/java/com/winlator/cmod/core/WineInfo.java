package com.winlator.cmod.core;

import android.content.Context;
import android.os.Parcel;
import android.os.Parcelable;
import android.util.Log;

import androidx.annotation.NonNull;

import com.winlator.cmod.R;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class WineInfo implements Parcelable {
    // The runtime this APK ships, taken from StevenMXZ/Winlator-Ludashi 4.1: its proton-9.0-arm64ec
    // layer is the build that actually boots on this imagefs (no black desktop). x86_64 containers
    // use the matching proton-9.0-x86_64 layer from the same release.
    public static final WineInfo MAIN_WINE_VERSION = new WineInfo("proton", "9.0", "arm64ec");
    public static final String BUNDLED_ARM64EC = "proton-9.0-arm64ec";
    public static final String BUNDLED_X86_64 = "proton-9.0-x86_64";
    private static final Pattern pattern = Pattern.compile("^(wine|proton)\\-([0-9\\.]+)\\-?([0-9\\.]+)?\\-(x86|x86_64|arm64ec)$");
    public final String version;
    public final String type;
    public String subversion;
    public final String path;
    private String arch;

    public WineInfo(String type, String version, String arch) {
        this.type = type;
        this.version = version;
        this.subversion = null;
        this.arch = arch;
        this.path = null;
    }

    public WineInfo(String type, String version, String subversion, String arch, String path) {
        this.type = type;
        this.version = version;
        this.subversion = subversion != null && !subversion.isEmpty() ? subversion : null;
        this.arch = arch;
        this.path = path;
    }

    public WineInfo(String type, String version, String arch, String path) {
        this.type = type;
        this.version = version;
        this.arch = arch;
        this.path = path;
    }

    private WineInfo(Parcel in) {
        type = in.readString();
        version = in.readString();
        subversion = in.readString();
        arch = in.readString();
        path = in.readString();
    }

    public String getArch() {
        return arch;
    }

    public void setArch(String arch) {
        this.arch = arch;
    }

    public boolean isWin64() {
        return arch.equals("x86_64") || arch.equals("arm64ec");
    }

    public boolean isArm64EC() { return arch.equals("arm64ec"); }

    public String identifier() {
        if (type.equals("proton"))
            return "proton-" + fullVersion() + "-"+ arch;
        else
            return "wine-" + fullVersion() + "-" + arch;
    }

    public String fullVersion() {
        return version+(subversion != null ? "-"+subversion : "");
    }

    @NonNull
    @Override
    public String toString() {
        if (type.equals("proton"))
            return "Proton "+fullVersion()+(this == MAIN_WINE_VERSION ? " (Custom)" : "");
        else
            return "Wine "+fullVersion()+(this == MAIN_WINE_VERSION ? " (Custom)" : "");
    }

    @Override
    public int describeContents() {
        return 0;
    }

    public static final Parcelable.Creator<WineInfo> CREATOR = new Parcelable.Creator<WineInfo>() {
        public WineInfo createFromParcel(Parcel in) {
            return new WineInfo(in);
        }

        public WineInfo[] newArray(int size) {
            return new WineInfo[size];
        }
    };

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeString(type);
        dest.writeString(version);
        dest.writeString(subversion);
        dest.writeString(arch);
        dest.writeString(path);
    }

    @NonNull
    public static WineInfo fromIdentifier(Context context, ContentsManager contentsManager, String identifier) {
        ImageFs imageFs = ImageFs.find(context);
        Log.d("WineInfo", "Creating WineInfo from identifier: " + identifier);

        if (identifier == null || identifier.isEmpty()) {
            File bundled = bundledRuntime(imageFs, MAIN_WINE_VERSION.arch);
            if (bundled != null)
                return new WineInfo(MAIN_WINE_VERSION.type, MAIN_WINE_VERSION.version, MAIN_WINE_VERSION.arch, bundled.getAbsolutePath());
            File usable = findUsableLayer(context, contentsManager, MAIN_WINE_VERSION.arch);
            String path = usable != null ? usable.getAbsolutePath()
                    : imageFs.getRootDir().getPath() + "/opt/" + MAIN_WINE_VERSION.identifier();
            return new WineInfo(MAIN_WINE_VERSION.type, MAIN_WINE_VERSION.version, MAIN_WINE_VERSION.arch, path);
        }

        // As in Bannerlator: an installed Wine/Proton layer is identified by its contents entry
        // ("Proton-11.0-2-arm64ec-16") or, as older containers of this fork stored it, by its
        // install-directory name ("11.0-2-arm64ec-16"). Resolve the profile first so type, version
        // and the EXACT install directory all come from the same record - the old heuristics could
        // pick a different build of the same version line, which is a black screen (layer A's
        // prefix and DLLs under layer B's unixlibs).
        ContentProfile wineProfile = contentsManager != null ? contentsManager.getProfileByEntryName(identifier) : null;
        if (wineProfile != null && (wineProfile.type == ContentProfile.ContentType.CONTENT_TYPE_WINE
                || wineProfile.type == ContentProfile.ContentType.CONTENT_TYPE_PROTON)
                && wineProfile.verName != null && !wineProfile.verName.isEmpty()) {
            // A catalog row (not installed) resolves too; only accept a profile whose files exist
            // AND whose Wine loader can actually be executed (bin/wine). This fork ships no bundled
            // Wine in imagefs/opt, so a path without a loader is a black screen, not a fallback.
            File installDir = ContentsManager.getInstallDir(context, wineProfile);
            if (installDir.isDirectory() && ensureWineLayout(installDir) && hasWineLoader(installDir)) {
                String layerName = wineProfile.verName;
                String type = layerName.toLowerCase().contains("proton") ? "proton" : "wine";
                String arch = layerName.toLowerCase().contains("arm64ec") ? "arm64ec"
                        : (layerName.toLowerCase().contains("x86_64") ? "x86_64" : "x86");
                String version = "9.0";
                Matcher vm = Pattern.compile("(\\d+(?:\\.\\d+)*)").matcher(layerName);
                if (vm.find()) version = vm.group(1);
                String path = installDir.getAbsolutePath();
                Log.d("WineInfo", "Resolved from profile: type=" + type + ", ver=" + version
                        + ", arch=" + arch + ", path=" + path);
                return new WineInfo(type, version, arch, path);
            }
        }

        String cleanId = identifier;
        if (cleanId.matches(".*\\-\\d+$")) cleanId = cleanId.replaceAll("\\-\\d+$", "");

        String lower = cleanId.toLowerCase();
        String type = lower.contains("proton") ? "proton" : "wine";
        String arch = lower.contains("arm64ec") ? "arm64ec" : (lower.contains("x86_64") ? "x86_64" : "x86");
        String version = "9.0";
        Matcher m = Pattern.compile("(\\d+(?:\\.\\d+)*)").matcher(cleanId);
        if (m.find()) version = m.group(1);

        // A layer that was unpacked straight into imagefs/opt (not through the contents manager).
        String path = "";
        for (String candidate : new String[]{identifier, cleanId}) {
            File optDir = new File(imageFs.getRootDir(), "opt/" + candidate);
            if (optDir.isDirectory() && (new File(optDir, "bin").exists() || new File(optDir, "lib").exists())) {
                path = optDir.getAbsolutePath();
                break;
            }
        }

        if (path.isEmpty()) {
            for (File parentDir : new File[]{ContentsManager.getContentTypeDir(context, ContentProfile.ContentType.CONTENT_TYPE_PROTON),
                    ContentsManager.getContentTypeDir(context, ContentProfile.ContentType.CONTENT_TYPE_WINE)}) {
                if (parentDir == null || !parentDir.exists()) continue;
                for (String candidate : new String[]{identifier, cleanId}) {
                    File direct = new File(parentDir, candidate);
                    if (direct.isDirectory() && (new File(direct, "bin").exists() || new File(direct, "lib").exists())) {
                        path = direct.getAbsolutePath();
                        break;
                    }
                }
                if (!path.isEmpty()) break;
                File[] children = parentDir.listFiles();
                if (children != null) {
                    java.util.Arrays.sort(children, java.util.Comparator.comparing(File::getName));
                    for (File child : children) {
                        if (child.isDirectory() && child.getName().equalsIgnoreCase(cleanId)
                                && (new File(child, "bin").exists() || new File(child, "lib").exists())) {
                            path = child.getAbsolutePath();
                            break;
                        }
                    }
                }
                if (!path.isEmpty()) break;
            }
        }

        if (path.isEmpty() || !hasWineLoader(new File(path))) {
            // The container asked for a runtime that is not on disk (e.g. the old default
            // "proton-10-arm64ec", which this APK never shipped). Use the layer this release
            // bundles for that architecture first: Ludashi's Proton 9 is the known-good build
            // for this imagefs, while the newest contents layer may be a different Wine that
            // leaves the desktop black. Only then fall back to any installed layer.
            File bundled = bundledRuntime(imageFs, arch);
            if (bundled != null) {
                Log.w("WineInfo", "No runnable Wine at \"" + path + "\" for " + identifier
                        + "; using bundled " + bundled.getAbsolutePath());
                path = bundled.getAbsolutePath();
            } else {
                File usable = findUsableLayer(context, contentsManager, arch);
                if (usable != null) {
                    Log.w("WineInfo", "No runnable Wine at \"" + path + "\" for " + identifier
                            + "; using installed layer " + usable.getAbsolutePath());
                    path = usable.getAbsolutePath();
                } else {
                    Log.e("WineInfo", "No runnable Wine layer for " + identifier
                            + " (looked at \"" + path + "\" and every installed Wine/Proton layer)");
                    if (path.isEmpty()) path = imageFs.getRootDir().getPath() + "/opt/" + cleanId;
                }
            }
        }

        Log.d("WineInfo", "Resolved by identifier: type=" + type + ", ver=" + version
                + ", arch=" + arch + ", path=" + path);
        return new WineInfo(type, version, arch, path);
    }

    private static boolean hasWineLoader(File dir) {
        return loaderRelative(dir) != null;
    }

    /** The executable that runs wine inside a layer, relative to the layer, or null. */
    public static String loaderRelative(File dir) {
        for (String rel : new String[]{"bin/wine", "bin/wine64",
                "files/bin/wine", "files/bin/wine64"}) {
            File f = new File(dir, rel);
            // A broken symlink is not a loader: fix.sh exists because GNU tar turns bin/lib
            // symlinks into real directories, which leaves bin/wine dangling.
            if (f.isFile()) return rel;
        }
        return null;
    }

    /** Absolute path of the layer's wine executable, or null. */
    public static File wineLoader(File dir) {
        String rel = loaderRelative(dir);
        return rel == null ? null : new File(dir, rel);
    }

    /**
     * Proton's own tarballs put the Wine tree under {@code files/} (files/bin/wine,
     * files/lib/wine, files/share/wine). Winlator layers expect that tree at the layer root.
     * Linking bin/lib/lib64/share into files/ makes every existing path (bin/wine,
     * share/wine/wine.inf, lib/wine/*) work without a second copy. Returns true when the
     * layer now has something runnable.
     */
    public static boolean ensureWineLayout(File dir) {
        if (dir == null) return false;
        if (new File(dir, "bin/wine").isFile() || new File(dir, "bin/wine64").isFile()) {
            repairBinLinks(dir);
            return true;
        }
        File files = new File(dir, "files");
        if (!new File(files, "bin").isDirectory()) {
            repairBinLinks(dir);
            return new File(dir, "bin/wine").isFile() || new File(dir, "bin/wine64").isFile();
        }
        for (String name : new String[]{"bin", "lib", "lib64", "share"}) {
            File src = new File(files, name);
            File dst = new File(dir, name);
            if (!src.isDirectory()) continue;
            try {
                // A dangling link from an earlier failed run blocks createSymbolicLink.
                if (java.nio.file.Files.isSymbolicLink(dst.toPath()) && !dst.exists()) dst.delete();
            } catch (Exception ignored) {}
            if (dst.exists()) continue;
            try {
                java.nio.file.Files.createSymbolicLink(dst.toPath(), src.toPath());
                Log.i("WineInfo", "Proton layout: linked " + dst + " -> " + src);
            } catch (Exception e) {
                // Never copy lib/share (hundreds of MB): without symlinks this layout cannot be
                // exposed, and the caller falls back to another runnable layer instead.
                Log.w("WineInfo", "Proton layout: cannot link " + src + " -> " + dst, e);
            }
        }
        return new File(dir, "bin/wine").isFile() || new File(dir, "bin/wine64").isFile();
    }

    /**
     * Proton 10/11 layers ship the real loader in {@code lib/wine/<arch>-unix/wine} and expect
     * {@code bin/wine} (plus {@code bin/wineserver}, {@code bin/wine-preloader}) to be symlinks
     * into it. A layer unpacked by an extractor that does not create symlinks, or one interrupted
     * halfway, is then "installed" but cannot boot - a live process with a black screen. Recreate
     * the missing links from the unix directory.
     */
    private static void repairBinLinks(File dir) {
        File bin = new File(dir, "bin");
        for (String arch : new String[]{"aarch64-unix", "x86_64-unix", "i386-unix"}) {
            File unix = new File(dir, "lib/wine/" + arch);
            if (!unix.isDirectory()) continue;
            for (String name : new String[]{"wine", "wineserver", "wine-preloader"}) {
                File target = new File(unix, name);
                if (!target.isFile()) continue;
                File link = new File(bin, name);
                boolean dangling = false;
                try {
                    dangling = java.nio.file.Files.isSymbolicLink(link.toPath()) && !link.exists();
                } catch (Exception ignored) {}
                if (dangling) link.delete();
                if (link.exists()) continue;
                try {
                    if (!bin.isDirectory() && !bin.mkdirs()) continue;
                    java.nio.file.Files.createSymbolicLink(link.toPath(),
                            java.nio.file.Paths.get("../lib/wine/" + arch + "/" + name));
                    Log.i("WineInfo", "repaired layer link " + link + " -> ../lib/wine/" + arch + "/" + name);
                } catch (Exception e) {
                    Log.w("WineInfo", "could not link " + link, e);
                }
            }
        }
    }

    /**
     * The Proton 9 layer this APK ships in imagefs/opt (Ludashi 4.1's bundled arm64ec build and
     * the matching x86_64 layer). Returns null when it has not been unpacked yet.
     */
    public static File bundledRuntime(ImageFs imageFs, String arch) {
        String identifier = "x86_64".equals(arch) ? BUNDLED_X86_64 : BUNDLED_ARM64EC;
        File dir = new File(imageFs.getRootDir(), "opt/" + identifier);
        return hasWineLoader(dir) ? dir : null;
    }

    /**
     * The newest installed Wine/Proton layer whose loader really exists, preferring the requested
     * architecture. The contents manager's profiles cover both the contents install dirs and the
     * imagefs/opt runtimes.
     */
    private static File findUsableLayer(Context context, ContentsManager contentsManager, String arch) {
        List<ContentProfile> profiles = new ArrayList<>();
        if (contentsManager != null) {
            profiles.addAll(contentsManager.getProfiles(ContentProfile.ContentType.CONTENT_TYPE_PROTON));
            profiles.addAll(contentsManager.getProfiles(ContentProfile.ContentType.CONTENT_TYPE_WINE));
        }
        if (profiles.isEmpty()) return null;
        File best = null, bestAny = null;
        long bestScore = -1, bestAnyScore = -1;
        String wanted = arch != null ? arch.toLowerCase() : "";
        for (ContentProfile p : profiles) {
            if (p == null || p.verName == null) continue;
            File dir = ContentsManager.getInstallDir(context, p);
            if (!hasWineLoader(dir) && dir.isDirectory()) ensureWineLayout(dir);
            if (!hasWineLoader(dir) && p.wineBinPath != null && p.wineBinPath.startsWith("/")) {
                // An opt/ runtime discovered by syncContents: its bin path is absolute.
                File bin = new File(p.wineBinPath);
                if (bin.isDirectory()) dir = bin.getParentFile();
            }
            if (!hasWineLoader(dir)) continue;
            long score = ((long) p.verCode << 32) + dir.lastModified();
            if (!wanted.isEmpty() && p.verName.toLowerCase().contains(wanted)) {
                if (score > bestScore) { bestScore = score; best = dir; }
            }
            if (score > bestAnyScore) { bestAnyScore = score; bestAny = dir; }
        }
        return best != null ? best : bestAny;
    }

    public static boolean isMainWineVersion(String wineVersion) {
        return wineVersion == null ||wineVersion.equals(MAIN_WINE_VERSION.identifier());
    }
}
