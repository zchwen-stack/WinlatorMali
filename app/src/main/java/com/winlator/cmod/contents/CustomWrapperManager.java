package com.winlator.cmod.contents;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.TarCompressorUtils;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * User-installed Vulkan wrapper packages (libvulkan_wrapper.so shipped as a .tzst).
 *
 * <p>Each package is stored under {@code filesDir/graphics_driver/custom_wrappers}
 * together with a small JSON sidecar holding the display name and the optional
 * version/notes from the package's {@code version.txt}. Entries appear in the
 * container "graphics driver" spinner as {@code Wrapper (name)}; selecting one
 * overlays its wrapper library on top of the bundled wrapper at container boot,
 * so the normal adrenotools pipeline keeps working unchanged.
 */
public class CustomWrapperManager {

    public static final String DIR_NAME = "graphics_driver/custom_wrappers";
    private static final String TAG = "CustomWrapper";
    private static final String WRAPPER_LIB = "libvulkan_wrapper.so";

    public static class Entry {
        public final String id;
        public final String name;
        public final String version;
        public final String notes;

        public Entry(String id, String name, String version, String notes) {
            this.id = id;
            this.name = name;
            this.version = version != null ? version : "";
            this.notes = notes != null ? notes : "";
        }

        /** Label used by the graphics driver spinner. */
        public String spinnerLabel() {
            return "Wrapper (" + name + ")";
        }
    }

    public static File getDir(Context context) {
        File dir = new File(context.getFilesDir(), DIR_NAME);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public static File getWrapperFile(Context context, String id) {
        if (id == null || id.isEmpty()) return null;
        for (String ext : new String[]{".tzst", ".zip", ".so"}) {
            File f = new File(getDir(context), id + ext);
            if (f.exists()) return f;
        }
        return null;
    }

    public static List<Entry> list(Context context) {
        List<Entry> out = new ArrayList<>();
        File[] sidecars = getDir(context).listFiles((d, n) -> n.endsWith(".json"));
        if (sidecars == null) return out;
        for (File f : sidecars) {
            try {
                JSONObject o = new JSONObject(FileUtils.readString(f));
                String id = o.optString("id", f.getName().replace(".json", ""));
                String name = o.optString("name", id);
                if (getWrapperFile(context, id) == null) continue; // stale sidecar
                out.add(new Entry(id, name, o.optString("version", ""), o.optString("notes", "")));
            } catch (Exception ignored) {}
        }
        Collections.sort(out, (a, b) -> a.name.compareToIgnoreCase(b.name));
        return out;
    }

    public static Entry findById(Context context, String id) {
        if (id == null || id.isEmpty()) return null;
        for (Entry e : list(context)) if (e.id.equals(id)) return e;
        return null;
    }

    public static Entry findByName(Context context, String name) {
        if (name == null || name.isEmpty()) return null;
        for (Entry e : list(context)) if (e.name.equalsIgnoreCase(name)) return e;
        return null;
    }

    /** Extracts "Name" from a "Wrapper (Name)" spinner label, or null. */
    public static String parseCustomName(String spinnerItem) {
        if (spinnerItem == null) return null;
        int open = spinnerItem.lastIndexOf('(');
        int close = spinnerItem.lastIndexOf(')');
        if (open < 0 || close <= open) return null;
        return spinnerItem.substring(open + 1, close).trim();
    }

    /**
     * Installs a wrapper package from a content Uri.
     *
     * @return the installed entry, or null when the package is not a valid wrapper
     */
    public static Entry install(Context context, Uri uri, String displayName) {
        if (uri == null || displayName == null || displayName.trim().isEmpty()) return null;
        File tmp = new File(getDir(context), ".import.tmp");
        try (InputStream in = context.getContentResolver().openInputStream(uri);
             OutputStream out = new FileOutputStream(tmp)) {
            if (in == null) return null;
            byte[] buf = new byte[256 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (Exception e) {
            FileUtils.delete(tmp);
            return null;
        }
        return installFile(context, tmp, displayName, true);
    }

    /** Installs from an already-local file; {@code deleteSource} removes it on success. */
    public static Entry installFile(Context context, File source, String displayName, boolean deleteSource) {
        if (source == null || !source.exists()) return null;
        String name = displayName != null ? displayName.trim() : "";
        if (name.isEmpty()) name = source.getName().replace(".tzst", "");
        if (name.length() > 40) name = name.substring(0, 40);

        // Validate by extracting into a scratch dir: a wrapper package must carry
        // libvulkan_wrapper.so (path is irrelevant, the boot overlay extracts usr/lib).
        // Both .tzst (zstd+tar) and .zip are accepted; zip bundles may nest the
        // actual payload as one or more .tzst files, which are unpacked too.
        File probe = new File(context.getCacheDir(), "wrapper_probe_" + System.nanoTime());
        boolean valid = false;
        final boolean bareLibrary = isElf(source);
        try {
            valid = bareLibrary || (extractPackage(source, probe) && findFile(probe, WRAPPER_LIB) != null);
        } catch (Exception ignored) {
        }
        if (!valid) {
            FileUtils.delete(probe);
            FileUtils.delete(source);
            return null;
        }

        String version = "";
        String notes = "";
        try {
            String vt = readVersionText(probe);
            if (vt != null) {
                for (String line : vt.split("\n")) {
                    String t = line.trim();
                    if (t.toLowerCase(Locale.US).startsWith("version:")) version = t.substring(8).trim();
                    else if (t.toLowerCase(Locale.US).startsWith("notes:")) notes = t.substring(6).trim();
                }
            }
        } catch (Exception ignored) {}

        String id = "cw" + System.currentTimeMillis();
        String ext = bareLibrary ? ".so" : (isZip(source) ? ".zip" : ".tzst");
        File dest = new File(getDir(context), id + ext);
        if (!FileUtils.copy(source, dest) || !dest.exists()) {
            FileUtils.delete(dest);
            FileUtils.delete(probe);
            if (deleteSource) FileUtils.delete(source);
            return null;
        }
        try {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("name", name);
            o.put("version", version);
            o.put("notes", notes);
            try (OutputStream js = new FileOutputStream(new File(getDir(context), id + ".json"))) {
                js.write(o.toString().getBytes("UTF-8"));
            }
        } catch (Exception ignored) {}
        FileUtils.delete(probe);
        if (deleteSource) FileUtils.delete(source);
        return new Entry(id, name, version, notes);
    }

    public static boolean remove(Context context, String id) {
        if (id == null) return false;
        boolean removed = FileUtils.delete(getWrapperFile(context, id));
        FileUtils.delete(new File(getDir(context), id + ".tzst"));
        FileUtils.delete(new File(getDir(context), id + ".zip"));
        FileUtils.delete(new File(getDir(context), id + ".so"));
        FileUtils.delete(new File(getDir(context), id + ".json"));
        return removed;
    }

    /**
     * Re-writes a graphicsDriverConfig string so it carries (or drops) the
     * customWrapper key matching the spinner selection.
     */
    public static String applyToConfig(Context context, String spinnerItem, String graphicsDriverConfig) {
        java.util.HashMap<String, String> map =
                com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog
                        .parseGraphicsDriverConfig(graphicsDriverConfig);
        String customName = parseCustomName(spinnerItem);
        Entry e = customName != null ? findByName(context, customName) : null;
        if (e != null) map.put("customWrapper", e.id);
        else map.remove("customWrapper");
        return com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog.toGraphicsDriverConfig(map);
    }

    /** True when the file starts with a ZIP local-file header ("PK\u0003\u0004"). */
    public static boolean isZip(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            return in.read() == 'P' && in.read() == 'K';
        } catch (Exception e) {
            return false;
        }
    }

    /** True for a bare shared library (ELF magic). */
    public static boolean isElf(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            int b0 = in.read(), b1 = in.read(), b2 = in.read(), b3 = in.read();
            return b0 == 0x7F && b1 == 'E' && b2 == 'L' && b3 == 'F';
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Deploys the wrapper library of the given package into the container rootfs.
     *
     * <p>This is the step that was missing: packages whose payload lives at the
     * archive root (e.g. {@code libvulkan_wrapper.so} without the {@code usr/lib/}
     * prefix) or that ship a bare .so were extracted next to the rootfs instead of
     * into {@code usr/lib}, so the bundled wrapper stayed in effect. The payload is
     * always copied to {@code <root>/usr/lib/libvulkan_wrapper.so}, overwriting the
     * existing file, exactly like the reference implementations do.
     */
    public static boolean deployToRoot(Context context, String id, File rootDir) {
        File src = getWrapperFile(context, id);
        if (src == null || rootDir == null) return false;
        File libDir = new File(rootDir, "usr/lib");
        if (!libDir.exists() && !libDir.mkdirs()) return false;
        File dest = new File(libDir, WRAPPER_LIB);

        File tmp = null;
        File payload = null;
        try {
            if (isElf(src)) {
                payload = src;
            } else {
                tmp = new File(context.getCacheDir(), "cw_deploy_" + System.nanoTime());
                if (!extractPackage(src, tmp)) {
                    Log.e(TAG, "deploy: cannot extract " + src.getName());
                    return false;
                }
                payload = findFile(tmp, WRAPPER_LIB);
                if (payload == null) {
                    Log.e(TAG, "deploy: " + WRAPPER_LIB + " not found inside " + src.getName());
                    return false;
                }
                // Also unpack the package as-is so companion files (extra hook
                // libraries, ICD manifests) land where the author intended.
                extractPackage(src, rootDir);
            }

            if (!FileUtils.copy(payload, dest)) {
                Log.e(TAG, "deploy: copy failed -> " + dest.getAbsolutePath());
                return false;
            }
            FileUtils.chmod(dest, 0755);
            boolean ok = dest.exists() && dest.length() > 0 && dest.length() == payload.length();
            Log.i(TAG, "deploy " + id + " -> " + dest.getAbsolutePath()
                    + " (" + dest.length() + " bytes) ok=" + ok);
            return ok;
        } finally {
            if (tmp != null) FileUtils.delete(tmp);
        }
    }

    /**
     * Extracts a wrapper package to {@code dest}, handling both container formats:
     * .tzst (zstd + tar) and .zip. Zip bundles that only carry nested .tzst payloads
     * are unpacked one level deeper so validation and boot deployment stay identical.
     */
    public static boolean extractPackage(File source, File dest) {
        if (source == null || !source.isFile()) return false;
        if (!dest.exists() && !dest.mkdirs()) return false;
        if (isZip(source)) {
            if (!TarCompressorUtils.extractZip(source, dest)) return false;
            if (findFile(dest, WRAPPER_LIB) == null) extractNestedTzst(dest);
            return true;
        }
        return TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, source, dest);
    }

    private static void extractNestedTzst(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) extractNestedTzst(f);
            else if (f.getName().endsWith(".tzst")) {
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, f, dir);
            }
        }
    }

    private static String readVersionText(File root) {
        File vf = findFile(root, "version.txt");
        if (vf == null) return null;
        return FileUtils.readString(vf);
    }

    private static File findFile(File dir, String name) {
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (f.isDirectory()) {
                File r = findFile(f, name);
                if (r != null) return r;
            } else if (f.getName().equals(name)) {
                return f;
            }
        }
        return null;
    }
}
