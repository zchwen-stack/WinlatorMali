package com.winlator.cmod.contents;

import android.content.res.AssetManager;
import android.net.Uri;

import android.content.Context;
import android.util.Log;

import com.winlator.cmod.SettingsFragment;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.xenvironment.ImageFs;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.json.JSONException;
import org.json.JSONObject;

public class AdrenotoolsManager {
    // Guards for driver archives downloaded from the network (ZIP bomb / path traversal).
    private static final long MAX_DRIVER_ARCHIVE_SIZE = 512L * 1024 * 1024;
    /** Reason of the last failed installPackage call ("" when it succeeded). */
    private String lastInstallError = "";

    public String getLastInstallError() {
        return lastInstallError;
    }
    private static final int MAX_DRIVER_ARCHIVE_ENTRIES = 10000;

    private File adrenotoolsContentDir;
    private Context mContext;

    /** Stamp written into an extracted bundled driver; bumped when the APK's asset changes. */
    private static final String BUNDLED_STAMP = ".bundled_version";
    private static final HashMap<String, String> BUNDLED_DRIVER_VERSIONS = new HashMap<>();
    static {
        // FristOneRR PanVK v3.7.0 (Mesa 27.0.0-devel).
        BUNDLED_DRIVER_VERSIONS.put("panvk_g57", "3.7.0");
        // JimVulkan mali-panvk v1.6.0 (Mesa 27.0.0-devel r10), renamed from panvk27.
        BUNDLED_DRIVER_VERSIONS.put("panvk-jimvulkan", "27.0.0-r10");
        BUNDLED_DRIVER_VERSIONS.put("panvk27", "27.0.0-r10");
    }
    
    public AdrenotoolsManager(Context context) {
        this.mContext = context;
        this.adrenotoolsContentDir = new File(mContext.getFilesDir(), "contents/adrenotools");
        if (!adrenotoolsContentDir.exists())
            adrenotoolsContentDir.mkdirs();
        // The old PanVK rc3 package (adrenotools-panvk.tzst) is gone; drop the copy an earlier
        // install extracted and the internal archive Manage Graphics Drivers may have saved.
        for (String legacy : new String[]{"panvk", "panvk-rc3"}) {
            File legacyDir = new File(adrenotoolsContentDir, legacy);
            if (legacyDir.isDirectory()) {
                Log.i("AdrenotoolsManager", "Removed legacy PanVK rc3 driver " + legacyDir);
                FileUtils.delete(legacyDir);
            }
            File legacyAsset = new File(mContext.getFilesDir(), "graphics_driver/adrenotools-" + legacy + ".tzst");
            if (legacyAsset.isFile()) {
                legacyAsset.delete();
                Log.i("AdrenotoolsManager", "Removed legacy PanVK rc3 asset " + legacyAsset);
            }
        }
    }
        
    public String getLibraryName(String adrenoToolsDriverId) {
        String libraryName = "";
        File driverPath = new File(adrenotoolsContentDir, adrenoToolsDriverId);
        try {
            File metaProfile = new File(driverPath, "meta.json");
            JSONObject jsonObject = new JSONObject(FileUtils.readString(metaProfile));
            libraryName = jsonObject.getString("libraryName");
        }
        catch (JSONException e) {
        }
        return libraryName;
    }
    
    public String getDriverName(String adrenoToolsDriverId) {
        String driverName = "";
        File driverPath = new File(adrenotoolsContentDir, adrenoToolsDriverId);
        try {
            File metaProfile = new File(driverPath, "meta.json");
            JSONObject jsonObject = new JSONObject(FileUtils.readString(metaProfile));
            driverName = jsonObject.getString("name");
        }
        catch (JSONException e) {
        }
        return driverName;
    }

    public String getDriverVersion(String adrenoToolsDriverId) {
        String driverVersion = "";
        File driverPath = new File(adrenotoolsContentDir, adrenoToolsDriverId);
        try {
            File metaProfile = new File(driverPath, "meta.json");
            JSONObject jsonObject = new JSONObject(FileUtils.readString(metaProfile));
            driverVersion = jsonObject.getString("driverVersion");
        }
        catch (JSONException e) {
        }
        return driverVersion;
    }

    public String getDriverPath(String adrenotoolsDriverId) {
        return adrenotoolsContentDir.getAbsolutePath() + "/" + adrenotoolsDriverId + "/";
    }

    private void reloadContainers(String adrenoToolsDriverId) {
        String removedName = getDriverName(adrenoToolsDriverId);
        ContainerManager containerManager = new ContainerManager(mContext);
        for (Container container : containerManager.getContainers()) {
            HashMap<String, String> config = GraphicsDriverConfigDialog.parseGraphicsDriverConfig(container.getGraphicsDriverConfig());
            String version = config.get("version");
            Log.d("AdrenotoolsManager", "Checking if container driver version " + version + " matches " + removedName);
            if (version != null && !removedName.isEmpty() && version.contains(removedName)) {
                Log.d("AdrenotoolsManager", "Found a match for container " + container.getName());
                config.put("version", GPUInformation.isDriverSupported(DefaultVersion.WRAPPER_ADRENO, mContext) ? DefaultVersion.WRAPPER_ADRENO : DefaultVersion.WRAPPER);
                container.setGraphicsDriverConfig(GraphicsDriverConfigDialog.toGraphicsDriverConfig(config));
                container.saveData();
            }     
        }
        for (Shortcut shortcut : containerManager.loadShortcuts()) {
            HashMap<String, String> config = GraphicsDriverConfigDialog.parseGraphicsDriverConfig(shortcut.getExtra("graphicsDriverConfig", shortcut.container.getGraphicsDriverConfig()));
            String version = config.get("version");
            Log.d("AdrenotoolsManager", "Checking if shortcut driver version " + version + " matches " + removedName);
            if (version != null && !removedName.isEmpty() && version.contains(removedName)) {
                Log.d("AdrenotoolsManager", "Found a match for shortcut " + shortcut.name);
                config.put("version", GPUInformation.isDriverSupported(DefaultVersion.WRAPPER_ADRENO, mContext) ? DefaultVersion.WRAPPER_ADRENO : DefaultVersion.WRAPPER);
                shortcut.putExtra("graphicsDriverConfig", GraphicsDriverConfigDialog.toGraphicsDriverConfig(config));
                shortcut.saveData();
            }
        }
    }
    
    public void removeDriver(String adrenoToolsDriverId) {
        Log.d("AdrenotoolsManager", "Removing driver " + adrenoToolsDriverId);
        File driverPath = new File(adrenotoolsContentDir, adrenoToolsDriverId);
        reloadContainers(adrenoToolsDriverId);
        FileUtils.delete(driverPath);
    }

    public ArrayList<String> enumarateInstalledDrivers() {
        ArrayList<String> driversList = new ArrayList<>();
        
        for (File f : adrenotoolsContentDir.listFiles()) {
            // The removed PanVK rc3 id must never resurface in the version spinner.
            if ("panvk".equals(f.getName()) || "panvk-rc3".equals(f.getName())) continue;
            boolean fromResources = isFromResources(f.getName());
            if (!fromResources && new File(f, "meta.json").exists())
                driversList.add(f.getName());
        }
        return driversList;
    }
    
    public boolean isFromResources(String adrenotoolsDriverId) {
        String driver = "graphics_driver/adrenotools-" + adrenotoolsDriverId + ".tzst";
        AssetManager am = mContext.getResources().getAssets();
        InputStream is = null;
        boolean isFromResources = true;
        
        try {
            is = am.open(driver);
            is.close();
        }
        catch (IOException e) {
            isFromResources = false;
        }
        
        return isFromResources;
    }
        
    public boolean extractDriverFromResources(String adrenotoolsDriverId) {
        String src = "graphics_driver/adrenotools-" + adrenotoolsDriverId + ".tzst";
        boolean hasExtracted;

        File dst = new File(adrenotoolsContentDir, adrenotoolsDriverId);
        // Bundled drivers are replaced over app updates (panvk_g57 3.7.0, panvk-jimvulkan Mesa 27 r10, ...).
        // An already-extracted directory must not keep the previous build: compare the stamp written
        // at extraction with the version this APK ships and re-extract when it moved.
        String bundledVersion = BUNDLED_DRIVER_VERSIONS.get(adrenotoolsDriverId);
        if (dst.exists()) {
            if (bundledVersion == null) return true;
            File stamp = new File(dst, BUNDLED_STAMP);
            String have = stamp.isFile() ? FileUtils.readString(stamp).trim() : "";
            if (bundledVersion.equals(have)) return true;
            Log.i("AdrenotoolsManager", "Bundled driver " + adrenotoolsDriverId + " updated: '"
                    + have + "' -> '" + bundledVersion + "', re-extracting");
            FileUtils.delete(dst);
        }

        dst.mkdirs();
        Log.d("AdrenotoolsManager", "Extracting " + src + " to " + dst.getAbsolutePath());
        hasExtracted = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, mContext, src, dst);

        if (!hasExtracted)
            dst.delete();
        else if (bundledVersion != null)
            FileUtils.writeString(new File(dst, BUNDLED_STAMP), bundledVersion);

        return hasExtracted;
    }
    
    public String installDriver(Uri driverUri) {
        String hint = FileUtils.getUriFileName(mContext, driverUri);
        File archive = new File(adrenotoolsContentDir, "tmp-import.bin");
        try (InputStream input = mContext.getContentResolver().openInputStream(driverUri);
             OutputStream output = new FileOutputStream(archive)) {
            if (input == null) return "";
            byte[] buffer = new byte[32768];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        } catch (IOException e) {
            Log.e("AdrenotoolsManager", "无法读取驱动压缩包", e);
            archive.delete();
            return "";
        }
        try {
            return installPackage(archive, hint);
        } finally {
            archive.delete();
        }
    }

    /**
     * Installs a driver straight from a stream. Used by the PanVK release downloader, which writes
     * the package to a temp file instead of going through the document picker.
     */
    public String installDriver(InputStream input) {
        if (input == null) return "";
        File archive = new File(adrenotoolsContentDir, "tmp-import.bin");
        try (OutputStream output = new FileOutputStream(archive)) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
        } catch (IOException e) {
            Log.e("AdrenotoolsManager", "无法读取驱动包", e);
            archive.delete();
            return "";
        }
        try {
            return installPackage(archive, null);
        } finally {
            archive.delete();
        }
    }

    private static boolean isJunk(String name) {
        return name == null || name.startsWith("._") || name.equals(".DS_Store") || name.equals("__MACOSX");
    }

    private static boolean isDriverLibrary(String name) {
        String n = name.toLowerCase(java.util.Locale.ROOT);
        return n.startsWith("libvulkan_") && n.endsWith(".so") && !n.equals("libvulkan.so");
    }

    private static String sanitizeName(String raw, String fallback) {
        StringBuilder sb = new StringBuilder();
        if (raw != null) {
            for (char c : raw.toCharArray()) {
                if (sb.length() == 0 ? Character.isLetterOrDigit(c)
                        : Character.isLetterOrDigit(c) || c == '.' || c == '_' || c == '-' || c == ' ')
                    sb.append(c);
                if (sb.length() >= 60) break;
            }
        }
        String name = sb.toString().trim();
        while (name.endsWith(".")) name = name.substring(0, name.length() - 1);
        return name.isEmpty() ? fallback : name;
    }

    private static File findPackageRoot(File dir, int depth) {
        if (dir == null || !dir.isDirectory() || depth > 3) return null;
        if (new File(dir, "meta.json").isFile()) return dir;
        File[] files = dir.listFiles();
        if (files == null) return null;
        for (File f : files) if (!f.isDirectory() && isDriverLibrary(f.getName())) return dir;
        for (File f : files) if (f.isDirectory() && !isJunk(f.getName())) {
            File r = findPackageRoot(f, depth + 1);
            if (r != null) return r;
        }
        return null;
    }

    private static String findLibrary(File root) {
        File[] files = root.listFiles();
        String best = null;
        if (files == null) return null;
        for (File f : files) {
            if (f.isDirectory()) continue;
            if (!isDriverLibrary(f.getName())) continue;
            if (best == null || f.getName().toLowerCase(java.util.Locale.ROOT).contains("panfrost")) best = f.getName();
        }
        return best;
    }

    private static String findNestedLibrary(File dir, int depth, StringBuilder found) {
        File[] files = dir == null ? null : dir.listFiles();
        if (files == null) return null;
        for (File f : files) {
            if (f.isDirectory()) {
                if (depth < 4 && !isJunk(f.getName())) {
                    String r = findNestedLibrary(f, depth + 1, found);
                    if (r != null) return r;
                }
            } else if (isDriverLibrary(f.getName())) {
                found.setLength(0);
                found.append(f.getAbsolutePath());
                return f.getName();
            }
        }
        return null;
    }

    /**
     * Accepts the Adrenotools layout (meta.json + library in the archive root) and the layouts most
     * community PanVK packages ship instead: a tar.zst, a zip with the package inside a sub-folder,
     * or an archive with only libvulkan_panfrost.so (+ icd json / version file) and no meta.json.
     * Those used to fail with "根目录缺少 meta.json", which is how a driver was "installed" but
     * never appeared in the list. The package is normalised to the flat Adrenotools layout and
     * meta.json is synthesised from the archive name, the library and an optional version file.
     */
    private String installPackage(File archive, String hintName) {
        lastInstallError = "";
        File tmpDir = new File(adrenotoolsContentDir, "tmp");
        FileUtils.delete(tmpDir);
        if (!tmpDir.mkdirs()) {
            lastInstallError = "无法创建驱动临时目录";
            Log.e("AdrenotoolsManager", lastInstallError);
            return "";
        }
        try {
            int[] magic = new int[4];
            try (InputStream in = new java.io.FileInputStream(archive)) {
                for (int i = 0; i < 4; i++) magic[i] = in.read();
            }
            boolean isZip = magic[0] == 'P' && magic[1] == 'K';
            boolean isZstd = magic[0] == 0x28 && magic[1] == 0xB5 && magic[2] == 0x2F && magic[3] == 0xFD;
            boolean isElf = magic[0] == 0x7F && magic[1] == 'E' && magic[2] == 'L' && magic[3] == 'F';
            if (isZip) {
                try (ZipInputStream zis = new ZipInputStream(new java.io.FileInputStream(archive))) {
                    File canonicalRoot = tmpDir.getCanonicalFile();
                    String rootPath = canonicalRoot.getPath() + File.separator;
                    long extractedBytes = 0;
                    int entryCount = 0;
                    ZipEntry entry;
                    byte[] buffer = new byte[32768];
                    while ((entry = zis.getNextEntry()) != null) {
                        if (++entryCount > MAX_DRIVER_ARCHIVE_ENTRIES) throw new IOException("驱动压缩包文件数过多");
                        String entryName = entry.getName().replace('\\', '/');
                        if (entryName.isEmpty() || entryName.startsWith("/") || entryName.matches("^[A-Za-z]:.*"))
                            throw new IOException("驱动压缩包包含不安全路径");
                        String last = entryName.substring(entryName.lastIndexOf('/') + 1);
                        if (isJunk(last)) { zis.closeEntry(); continue; }
                        File dstFile = new File(tmpDir, entryName).getCanonicalFile();
                        if (dstFile.equals(canonicalRoot) && entry.isDirectory()) continue;
                        if (!dstFile.getPath().startsWith(rootPath)) throw new IOException("驱动压缩包路径越出根目录");
                        if (entry.isDirectory()) {
                            if (!dstFile.isDirectory() && !dstFile.mkdirs()) throw new IOException("无法创建驱动目录");
                            continue;
                        }
                        File parent = dstFile.getParentFile();
                        if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) throw new IOException("无法创建驱动目录");
                        try (OutputStream output = new FileOutputStream(dstFile)) {
                            int count;
                            while ((count = zis.read(buffer)) != -1) {
                                extractedBytes += count;
                                if (extractedBytes > MAX_DRIVER_ARCHIVE_SIZE) throw new IOException("驱动压缩包超过解压上限");
                                output.write(buffer, 0, count);
                            }
                        }
                        zis.closeEntry();
                    }
                }
            } else if (isZstd) {
                boolean ok = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, archive, tmpDir,
                        (file, size) -> isJunk(file.getName()) ? null : file);
                if (!ok) throw new IOException("tar.zst 解压失败（文件损坏？）");
            } else if (isElf) {
                String soName = hintName != null && hintName.toLowerCase(java.util.Locale.ROOT).endsWith(".so")
                        ? new File(hintName).getName() : "libvulkan_panfrost.so";
                FileUtils.copy(archive, new File(tmpDir, soName));
            } else {
                throw new IOException("不支持的驱动包格式：请选择 zip / tar.zst / libvulkan_*.so");
            }

            File root = findPackageRoot(tmpDir, 0);
            if (root == null) throw new IOException("驱动包里没有 libvulkan_*.so");
            String libraryName = findLibrary(root);
            if (libraryName == null) {
                StringBuilder nestedPath = new StringBuilder();
                libraryName = findNestedLibrary(root, 0, nestedPath);
                if (libraryName == null) throw new IOException("驱动包里没有 libvulkan_*.so");
                FileUtils.copy(new File(nestedPath.toString()), new File(root, libraryName));
            }
            File libFile = new File(root, libraryName);
            if (!libFile.isFile()) throw new IOException("驱动库不存在：" + libraryName);

            File metaFile = new File(root, "meta.json");
            JSONObject meta;
            boolean synthesised = false;
            try {
                meta = metaFile.isFile() ? new JSONObject(FileUtils.readString(metaFile)) : new JSONObject();
            } catch (JSONException e) {
                meta = new JSONObject();
            }
            String name = meta.optString("name", "").trim();
            String driverVersion = meta.optString("driverVersion", "").trim();
            String metaLibrary = meta.optString("libraryName", "").trim();
            if (metaLibrary.isEmpty() || !new File(root, metaLibrary).isFile()) metaLibrary = libraryName;
            if (name.isEmpty() || driverVersion.isEmpty() || !metaFile.isFile()) {
                synthesised = true;
                String base = hintName != null ? hintName.replaceAll("(?i)\\.(zip|tzst|tar|zst|7z|so)$", "") : "";
                if (name.isEmpty()) name = sanitizeName(base, "panvk_" + libraryName.replaceAll("(?i)^libvulkan_|\\.so$", ""));
                if (driverVersion.isEmpty()) {
                    driverVersion = "imported";
                    File[] files = root.listFiles();
                    if (files != null) for (File f : files) {
                        String n = f.getName().toLowerCase(java.util.Locale.ROOT);
                        if (f.isFile() && (n.equals("version.txt") || n.equals("version"))) {
                            String t = FileUtils.readString(f);
                            if (t != null) {
                                t = t.trim().replace('\n', ' ').replace('\r', ' ');
                                if (t.length() > 120) t = t.substring(0, 120);
                                if (!t.isEmpty()) driverVersion = t;
                            }
                        }
                    }
                }
            }
            if (!name.matches("[A-Za-z0-9][A-Za-z0-9._ -]{0,99}")) name = sanitizeName(name, "panvk_imported");
            meta.put("name", name);
            meta.put("libraryName", metaLibrary);
            meta.put("driverVersion", driverVersion);
            if (!meta.has("schemaVersion")) meta.put("schemaVersion", 1);
            if (!meta.has("description")) meta.put("description", "Imported PanVK package (" + (hintName == null ? libraryName : hintName) + ")");
            if (!meta.has("author")) meta.put("author", "community");
            if (!meta.has("minApi")) meta.put("minApi", 28);
            if (synthesised || !metaLibrary.equals(meta.optString("libraryName"))) FileUtils.writeString(metaFile, meta.toString(2));

            File destination = new File(adrenotoolsContentDir, name);
            if (destination.exists()) {
                // Re-import of the same driver (updated build): replace instead of refusing.
                FileUtils.delete(destination);
            }
            if (!root.renameTo(destination)) throw new IOException("无法将导入的驱动移动到目标位置");
            Log.i("AdrenotoolsManager", "imported driver '" + name + "' library=" + metaLibrary
                    + " version=" + driverVersion + (synthesised ? " (meta synthesised)" : ""));
            return name;
        } catch (IOException | JSONException e) {
            lastInstallError = e.getMessage() == null ? e.toString() : e.getMessage();
            Log.e("AdrenotoolsManager", "驱动包安装失败: " + lastInstallError, e);
            return "";
        } finally {
            if (tmpDir.exists()) FileUtils.delete(tmpDir);
        }
    }

    public void setDriverById(EnvVars envVars, ImageFs imagefs, String adrenotoolsDriverId) {
        boolean isFromResources = isFromResources(adrenotoolsDriverId);

        // A bundled driver selected on an install that predates it (the startup installer only runs
        // when imagefs is (re)deployed) has no directory yet: extract it now, or ADRENOTOOLS_DRIVER_PATH
        // would point at a missing folder and the guest would fail to load the ICD.
        if (isFromResources && !new File(adrenotoolsContentDir, adrenotoolsDriverId + "/meta.json").exists()) {
            if (!extractDriverFromResources(adrenotoolsDriverId))
                Log.e("AdrenotoolsManager", "Failed to extract bundled driver " + adrenotoolsDriverId);
        }

        if (isFromResources || enumarateInstalledDrivers().contains(adrenotoolsDriverId)) {
            String driverPath = getDriverPath(adrenotoolsDriverId);

            if (!getLibraryName(adrenotoolsDriverId).equals("")) {
                // adrenotools joins the driver dir and library name with a plain
                // concatenation - the directory must end with a slash or the stat()
                // check in adrenotools_open_libvulkan fails and wine crashes at startup.
                envVars.put("ADRENOTOOLS_DRIVER_PATH", driverPath.endsWith("/") ? driverPath : driverPath + "/");
                envVars.put("ADRENOTOOLS_HOOKS_PATH", imagefs.getLibDir());
                envVars.put("ADRENOTOOLS_DRIVER_NAME", getLibraryName(adrenotoolsDriverId));

                File winlatorDir = new File(SettingsFragment.DEFAULT_WINLATOR_PATH);
                File qglConfig = new File(winlatorDir, "qgl_config.txt");
                if (qglConfig.exists())
                    envVars.put("ADRENOTOOLS_REDIRECT_DIR", winlatorDir.getAbsolutePath() + "/");
            }
        }
    }
 }
