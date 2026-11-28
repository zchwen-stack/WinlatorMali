package com.winlator.cmod.contents;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.StreamUtils;
import com.winlator.cmod.core.TarCompressorUtils;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Installs a graphics-driver package picked by the user into the internal
 * {@code files/graphics_driver/<slot>} storage, whatever its file name or layout.
 *
 * <p>Manage Graphics Drivers used to require the picked file to carry exactly the list entry's
 * name and to use the bundled layout, so most PanVK builds published by other people (different
 * file names, {@code libvulkan_panfrost.so} at the archive root or under {@code lib64/}, an ICD
 * manifest under another name, a zip wrapper around the {@code .tzst}) were rejected or deployed
 * broken. This class accepts all of that and writes a canonical package:</p>
 * <ul>
 *   <li>PanVK/Vulkan payloads: {@code usr/lib/<driver .so>} plus
 *       {@code usr/share/vulkan/icd.d/panvk_icd.aarch64.json} whose {@code library_path} points at
 *       that library (this is the only ICD the launcher loads through {@code VK_ICD_FILENAMES}).</li>
 *   <li>Flat archives (only {@code libGL.so.1.7.0}, {@code libvulkan_wrapper.so}, ...) land in
 *       {@code usr/lib/}; archives that already contain {@code usr/} keep their tree.</li>
 *   <li>macOS packing junk ({@code ._*}, {@code .DS_Store}) is dropped.</li>
 * </ul>
 */
public final class GraphicsDriverPackageInstaller {
    private static final String TAG = "DriverPackageInstaller";
    private static final String PANVK_ICD = "panvk_icd.aarch64.json";

    public static final class Result {
        public final boolean ok;
        public final String message;
        public final String version;
        public final String library;

        Result(boolean ok, String message, String version, String library) {
            this.ok = ok;
            this.message = message;
            this.version = version;
            this.library = library;
        }
    }

    private GraphicsDriverPackageInstaller() {}

    public static Result install(Context context, Uri uri, String slotFile) {
        File cache = context.getCacheDir();
        File work = new File(cache, "driver-import-" + System.currentTimeMillis());
        if (!work.isDirectory() && !work.mkdirs()) return new Result(false, "无法创建临时目录", null, null);
        try {
            File raw = new File(work, "raw.bin");
            String sourceName = FileUtils.getUriFileName(context, uri);
            try (InputStream in = context.getContentResolver().openInputStream(uri);
                 BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(raw), StreamUtils.BUFFER_SIZE)) {
                if (in == null) return new Result(false, "无法读取所选文件", null, null);
                byte[] buffer = new byte[StreamUtils.BUFFER_SIZE];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            }
            if (raw.length() < 8) return new Result(false, "文件为空或过小", null, null);

            File tree = new File(work, "tree");
            if (!tree.isDirectory() && !tree.mkdirs()) return new Result(false, "无法创建临时目录", null, null);
            int[] magic = readMagic(raw);
            boolean isZstd = magic[0] == 0x28 && magic[1] == 0xB5 && magic[2] == 0x2F && magic[3] == 0xFD;
            boolean isZip = magic[0] == 'P' && magic[1] == 'K';
            if (isZstd) {
                if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, raw, tree, (file, size) ->
                        isJunk(file.getName()) ? null : file)) {
                    return new Result(false, "zstd 归档解压失败（文件损坏？）", null, null);
                }
            } else if (isZip) {
                if (!TarCompressorUtils.extractZip(raw, tree)) {
                    return new Result(false, "zip 解压失败（文件损坏？）", null, null);
                }
                // A zip bundle may carry the real payload as one or more nested .tzst archives.
                List<File> nested = new ArrayList<>();
                collect(tree, ".tzst", nested);
                for (File tz : nested) {
                    Log.i(TAG, "unpacking nested " + tz.getName());
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, tz, tree, (file, size) ->
                            isJunk(file.getName()) ? null : file);
                    if (!tz.delete()) tz.deleteOnExit();
                }
            } else {
                return new Result(false, "不支持的格式：请选择 .tzst（或内含 .tzst 的 .zip）", null, null);
            }
            if (!tree.isDirectory() || tree.list() == null || tree.list().length == 0) {
                return new Result(false, "归档内容为空", null, null);
            }

            File canon = new File(work, "canon");
            if (!canon.isDirectory() && !canon.mkdirs()) return new Result(false, "无法创建临时目录", null, null);
            String library = canonicalize(tree, canon, sourceName);
            String version = readVersion(canon);

            File driversDir = new File(context.getFilesDir(), "graphics_driver");
            if (!driversDir.isDirectory() && !driversDir.mkdirs()) return new Result(false, "无法写入驱动目录", null, null);
            File dest = new File(driversDir, slotFile);
            File tmp = new File(driversDir, slotFile + ".tmp");
            if (tmp.exists() && !tmp.delete()) tmp.deleteOnExit();
            List<File> entries = new ArrayList<>();
            File usr = new File(canon, "usr");
            if (usr.isDirectory()) entries.add(usr);
            File[] top = canon.listFiles();
            if (top != null) {
                for (File f : top) {
                    if (!f.getName().equals("usr")) entries.add(f);
                }
            }
            TarCompressorUtils.compress(TarCompressorUtils.Type.ZSTD, entries.toArray(new File[0]), tmp, 19, null);
            if (!tmp.isFile() || tmp.length() == 0) return new Result(false, "打包失败", null, null);
            if (dest.exists() && !dest.delete()) dest.deleteOnExit();
            if (!tmp.renameTo(dest)) {
                // Rename across the same directory should work; fall back to a copy.
                FileUtils.copy(tmp, dest);
                if (!tmp.delete()) tmp.deleteOnExit();
            }
            String what = library != null ? library : "包内容";
            return new Result(true, "已安装 " + slotFile + "（来源：" + (sourceName == null ? "?" : sourceName)
                    + "，" + what + "）", version, library);
        } catch (Exception e) {
            Log.e(TAG, "install failed", e);
            return new Result(false, "安装失败：" + e.getMessage(), null, null);
        } finally {
            FileUtils.delete(work);
        }
    }

    /** True for macOS packing metadata that must never reach the imagefs. */
    private static boolean isJunk(String name) {
        return name == null || name.startsWith("._") || name.equals(".DS_Store") || name.equals("__MACOSX");
    }

    private static int[] readMagic(File f) throws IOException {
        try (InputStream in = new BufferedInputStream(new FileInputStream(f))) {
            int[] m = new int[4];
            for (int i = 0; i < 4; i++) m[i] = in.read();
            return m;
        }
    }

    private static void collect(File dir, String suffix, List<File> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                if (!isJunk(f.getName())) collect(f, suffix, out);
            } else if (f.getName().toLowerCase(Locale.ROOT).endsWith(suffix)) {
                out.add(f);
            }
        }
    }

    private static boolean isDriverLibrary(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.startsWith("libvulkan_") && n.endsWith(".so") && !n.equals("libvulkan.so");
    }

    /**
     * Rewrites the extracted tree into the canonical layout under {@code canon}.
     * Returns the Vulkan driver library name when the package carries one, else null.
     */
    private static String canonicalize(File tree, File canon, String sourceName) throws IOException {
        // Find the real root: archives packed with a single wrapping folder are unwrapped.
        File root = tree;
        while (true) {
            File[] files = root.listFiles();
            if (files == null || files.length != 1 || !files[0].isDirectory()) break;
            String only = files[0].getName();
            if (only.equals("usr") || only.equals("lib") || only.equals("lib64") || only.equals("bin")
                    || only.equals("share") || only.equals("etc")) break;
            root = files[0];
        }

        List<File> all = new ArrayList<>();
        collectAll(root, all);
        File driverLib = null;
        File icd = null;
        File versionFile = null;
        for (File f : all) {
            String n = f.getName();
            if (driverLib == null && isDriverLibrary(n)) driverLib = f;
            else if (driverLib != null && isDriverLibrary(n) && n.toLowerCase(Locale.ROOT).contains("panfrost")
                    && !driverLib.getName().toLowerCase(Locale.ROOT).contains("panfrost")) driverLib = f;
            if (icd == null && n.endsWith(".json") && looksLikeIcd(f)) icd = f;
            if (versionFile == null && (n.equals("version.txt") || n.equals("VERSION"))) versionFile = f;
        }

        if (driverLib != null) {
            // Vulkan driver package: the whole tree is kept, then the ICD is normalised.
            copyTree(root, canon);
            File libDir = new File(canon, "usr/lib");
            if (!libDir.isDirectory() && !libDir.mkdirs()) throw new IOException("cannot create usr/lib");
            File existing = new File(libDir, driverLib.getName());
            if (!driverLib.getAbsolutePath().equals(existing.getAbsolutePath())) {
                File placed = new File(canon, relativePath(tree, driverLib));
                if (placed.isFile()) {
                    if (existing.exists() && !existing.delete()) existing.deleteOnExit();
                    if (!placed.renameTo(existing)) {
                        FileUtils.copy(placed, existing);
                        if (!placed.delete()) placed.deleteOnExit();
                    }
                } else {
                    FileUtils.copy(driverLib, existing);
                }
            }
            File icdDir = new File(canon, "usr/share/vulkan/icd.d");
            if (!icdDir.isDirectory() && !icdDir.mkdirs()) throw new IOException("cannot create icd.d");
            String json = icd != null ? FileUtils.readString(icd) : null;
            JSONObject obj;
            try {
                obj = json != null ? new JSONObject(json) : new JSONObject();
                // The manifest may carry the ICD object under "ICD" (standard) or at the root.
                JSONObject icdObj = obj.optJSONObject("ICD");
                if (icdObj == null) {
                    icdObj = obj;
                }
                icdObj.put("library_path", "../../../lib/" + driverLib.getName());
                if (!icdObj.has("api_version")) icdObj.put("api_version", "1.3");
                obj.put("ICD", icdObj);
            } catch (JSONException e) {
                obj = new JSONObject();
                try {
                    JSONObject icdObj = new JSONObject();
                    icdObj.put("library_path", "../../../lib/" + driverLib.getName());
                    icdObj.put("api_version", "1.3");
                    obj.put("ICD", icdObj);
                } catch (JSONException ignored) {}
            }
            String manifestText;
            try {
                manifestText = obj.toString(2);
            } catch (JSONException e) {
                manifestText = obj.toString();
            }
            FileUtils.writeString(new File(icdDir, PANVK_ICD), manifestText + "\n");
            // A foreign manifest under another name would never be loaded; drop it to avoid confusion.
            File[] manifests = icdDir.listFiles();
            if (manifests != null) {
                for (File m : manifests) {
                    if (!m.getName().equals(PANVK_ICD) && m.getName().endsWith(".json") && !m.delete()) m.deleteOnExit();
                }
            }
            if (versionFile == null || !new File(canon, "version.txt").isFile()) {
                File v = versionFile != null ? versionFile : null;
                String text = v != null ? FileUtils.readString(v) : null;
                FileUtils.writeString(new File(canon, "version.txt"),
                        (text != null && !text.trim().isEmpty() ? text.trim() : "Version: imported (" + sourceName + ")") + "\n");
            }
            return driverLib.getName();
        }

        // No Vulkan library: keep a usr/ tree as-is, map a flat archive into usr/lib.
        if (new File(root, "usr").isDirectory()) {
            copyTree(root, canon);
            return null;
        }
        File libDir = new File(canon, "usr/lib");
        if (!libDir.isDirectory() && !libDir.mkdirs()) throw new IOException("cannot create usr/lib");
        File[] top = root.listFiles();
        if (top != null) {
            for (File f : top) {
                if (f.isDirectory()) {
                    File dst = new File(canon, f.getName());
                    copyTree(f, dst);
                } else if (f.getName().toLowerCase(Locale.ROOT).endsWith(".so") || f.getName().contains(".so.")) {
                    FileUtils.copy(f, new File(libDir, f.getName()));
                } else {
                    FileUtils.copy(f, new File(canon, f.getName()));
                }
            }
        }
        return null;
    }

    private static boolean looksLikeIcd(File f) {
        try {
            String s = FileUtils.readString(f);
            return s != null && s.contains("library_path");
        } catch (Exception e) {
            return false;
        }
    }

    private static void collectAll(File dir, List<File> out) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (isJunk(f.getName())) continue;
            if (f.isDirectory()) collectAll(f, out);
            else out.add(f);
        }
    }

    private static String relativePath(File base, File f) throws IOException {
        String b = base.getCanonicalPath() + File.separator;
        String p = f.getCanonicalPath();
        if (!p.startsWith(b)) throw new IOException("path outside tree: " + p);
        return p.substring(b.length());
    }

    private static void copyTree(File src, File dst) throws IOException {
        if (FileUtils.isSymlink(src)) {
            // Re-create relative symlinks (libGL.so.1 -> libGL.so.1.7.0) instead of following them.
            String target = java.nio.file.Files.readSymbolicLink(src.toPath()).toString();
            if (!dst.getParentFile().isDirectory() && !dst.getParentFile().mkdirs()) throw new IOException("mkdir failed");
            if (dst.exists() || FileUtils.isSymlink(dst)) {
                if (!dst.delete()) java.nio.file.Files.deleteIfExists(dst.toPath());
            }
            java.nio.file.Files.createSymbolicLink(dst.toPath(), new File(target).toPath());
            return;
        }
        if (src.isDirectory()) {
            if (!dst.isDirectory() && !dst.mkdirs()) throw new IOException("mkdir failed: " + dst);
            File[] files = src.listFiles();
            if (files == null) return;
            for (File f : files) {
                if (isJunk(f.getName())) continue;
                copyTree(f, new File(dst, f.getName()));
            }
        } else {
            if (!dst.getParentFile().isDirectory() && !dst.getParentFile().mkdirs()) throw new IOException("mkdir failed");
            FileUtils.copy(src, dst);
        }
    }

    private static String readVersion(File canon) {
        File v = new File(canon, "version.txt");
        if (!v.isFile()) return null;
        String s = FileUtils.readString(v);
        if (s == null) return null;
        for (String line : s.split("\n")) {
            String t = line.trim();
            if (t.toLowerCase(Locale.ROOT).startsWith("version:")) return t.substring(8).trim();
        }
        return s.trim();
    }
}
