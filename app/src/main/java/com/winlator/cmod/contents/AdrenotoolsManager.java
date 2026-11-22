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
        File tmpDir = new File(adrenotoolsContentDir, "tmp");
        try (InputStream input = mContext.getContentResolver().openInputStream(driverUri)) {
            return installDriver(input);
        } catch (IOException e) {
            Log.e("AdrenotoolsManager", "无法读取驱动压缩包", e);
            FileUtils.delete(tmpDir);
            return "";
        }
    }

    /**
     * Installs a driver straight from a stream. Used by the PanVK release downloader, which writes
     * the ZIP to a temp file instead of going through the document picker. Network archives are
     * untrusted, so entry count, extracted size, canonical paths and meta.json metadata are all
     * validated before the directory is moved into place (ported from WinlatorMaliPlus).
     */
    public String installDriver(InputStream input) {
        if (input == null) return "";
        File tmpDir = new File(adrenotoolsContentDir, "tmp");
        FileUtils.delete(tmpDir);
        if (!tmpDir.mkdirs()) {
            Log.e("AdrenotoolsManager", "无法创建驱动临时目录");
            return "";
        }
        String name = "";
        try (ZipInputStream zis = new ZipInputStream(input)) {
            File canonicalRoot = tmpDir.getCanonicalFile();
            String rootPath = canonicalRoot.getPath() + File.separator;
            long extractedBytes = 0;
            int entryCount = 0;
            ZipEntry entry;
            byte[] buffer = new byte[32768];
            while ((entry = zis.getNextEntry()) != null) {
                if (++entryCount > MAX_DRIVER_ARCHIVE_ENTRIES) {
                    throw new IOException("驱动压缩包文件数过多");
                }
                String entryName = entry.getName().replace('\\', '/');
                if (entryName.isEmpty() || entryName.startsWith("/") || entryName.matches("^[A-Za-z]:.*")) {
                    throw new IOException("驱动压缩包包含不安全路径");
                }
                File dstFile = new File(tmpDir, entryName).getCanonicalFile();
                if (dstFile.equals(canonicalRoot) && entry.isDirectory()) continue;
                if (!dstFile.getPath().startsWith(rootPath)) {
                    throw new IOException("驱动压缩包路径越出根目录");
                }
                if (entry.isDirectory()) {
                    if (!dstFile.isDirectory() && !dstFile.mkdirs()) {
                        throw new IOException("无法创建驱动目录");
                    }
                    continue;
                }
                File parent = dstFile.getParentFile();
                if (parent == null || (!parent.isDirectory() && !parent.mkdirs())) {
                    throw new IOException("无法创建驱动目录");
                }
                try (OutputStream output = new FileOutputStream(dstFile)) {
                    int count;
                    while ((count = zis.read(buffer)) != -1) {
                        extractedBytes += count;
                        if (extractedBytes > MAX_DRIVER_ARCHIVE_SIZE) {
                            throw new IOException("驱动压缩包超过解压上限");
                        }
                        output.write(buffer, 0, count);
                    }
                }
                zis.closeEntry();
            }

            File metaFile = new File(tmpDir, "meta.json");
            if (!metaFile.isFile()) throw new IOException("驱动 ZIP 根目录缺少 meta.json");
            JSONObject metadata = new JSONObject(FileUtils.readString(metaFile));
            name = metadata.optString("name", "").trim();
            String libraryName = metadata.optString("libraryName", "").trim();
            String driverVersion = metadata.optString("driverVersion", "").trim();
            if (!name.matches("[A-Za-z0-9][A-Za-z0-9._ -]{0,99}")
                    || libraryName.isEmpty() || driverVersion.isEmpty()
                    || libraryName.contains("/") || libraryName.contains("\\")
                    || !new File(tmpDir, libraryName).isFile()) {
                throw new IOException("驱动 ZIP 缺少有效的 Adrenotools 元数据或库文件");
            }

            File destination = new File(adrenotoolsContentDir, name);
            if (destination.exists()) {
                throw new IOException("已安装同名驱动 " + name);
            }
            if (!tmpDir.renameTo(destination)) {
                throw new IOException("无法将导入的驱动移动到目标位置");
            }
            return name;
        } catch (IOException | JSONException e) {
            Log.e("AdrenotoolsManager", "驱动压缩包安装失败", e);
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
