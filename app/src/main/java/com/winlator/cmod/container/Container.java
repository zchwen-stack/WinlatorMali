package com.winlator.cmod.container;

import android.os.Environment;

import com.winlator.cmod.box64.Box64Preset;
import com.winlator.cmod.contentdialog.DXVKConfigDialog;
import com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog;
import com.winlator.cmod.contentdialog.WineD3DConfigDialog;
import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.inputcontrols.UnifiedInputState;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineThemeManager;
import com.winlator.cmod.fexcore.FEXCorePreset;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xenvironment.ImageFs;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.Iterator;

public class Container {
    /** Host (screen) renderer ids: the Vulkan host renderer or the native EGL/OpenGL one. */
    public static final String RENDERER_OPENGL = "opengl";
    public static final String RENDERER_VULKAN = "vulkan";
    // Same numbering as ViewTransformation (Java) and view_transformation.cpp (native):
    // Fit, Stretch, Fill, Integer. Stretch is the renderer's fullscreen flag.
    public static final int FULLSCREEN_OFF = 0;
    public static final int FULLSCREEN_FIT = 0;
    public static final int FULLSCREEN_STRETCH = 1;
    public static final int FULLSCREEN_FILL = 2;
    public static final int FULLSCREEN_INTEGER = 3;
    public static final int ALIGN_CENTER = 0;
    public static final int ALIGN_TOP = 1;
    public static final int ALIGN_BOTTOM = 2;

    public static int nextFullscreenMode(int mode) {
        return (mode + 1) % (FULLSCREEN_INTEGER + 1);
    }

    public static final String DEFAULT_ENV_VARS = "WRAPPER_MAX_IMAGE_COUNT=0 WINEESYNC=1 DXVK_HUD=devinfo,fps,memory,gpuload,version,api PULSE_LATENCY_MSEC=40 WRAPPER_NO_PATCH_OPCONSTCOMP=1 GLADIO_NO_ERROR=1";
    public static final String DEFAULT_SCREEN_SIZE = "1280x720";
    public static final String DEFAULT_GRAPHICS_DRIVER = "wrapper";
    // Vulkan wrapper builds, each in assets/graphics_driver/<id>.tzst: the current unified build plus the ones the
    // 1.1 release offered. All install as the same ICD (libvulkan_wrapper.so), so one is chosen per container/shortcut.
    public static final String[] WRAPPER_DRIVERS = {"wrapper", "wrapper-1.1", "wrapper-v2", "wrapper-leegao", "wrapper-gamenative", "panvk+wrapper"};

    // Standalone Mesa PanVK (assets/graphics_driver/panvk-26.3.1.tzst), loaded as the only Vulkan ICD:
    // no wrapper, no adrenotools, no BCn layer. Ported from zenithblue-oss/WinlatorMali.
    public static final String PANVK_DRIVER = "panvk-26.3.1";
    // PanVK through FristOneRR's wrapper + adrenotools: a different ICD and driver package,
    // never the standalone panvk_icd path.
    public static final String PANVK_WRAPPER_DRIVER = "panvk+wrapper";

    public static boolean isPanVK(String graphicsDriver) {
        // "panvk" is the legacy id of the removed rc3 package; it now runs the 26.3.1 driver.
        return PANVK_DRIVER.equals(graphicsDriver) || "panvk".equals(graphicsDriver);
    }

    public static boolean isPanVKWrapped(String graphicsDriver) {
        return PANVK_WRAPPER_DRIVER.equalsIgnoreCase(graphicsDriver);
    }

    /**
     * OpenGL backend switch, independent of the display renderer (EGL/Vulkan/DisplayX):
     * {@code gladio} runs the native Gladio GL stack, {@code zink} runs Mesa Zink. An old config
     * without the key keeps its historical default: wrapper drivers used Gladio, PanVK drivers
     * used Zink (unless the legacy Zink switch was on).
     */
    public static final String OPENGL_GLADIO = "gladio";
    public static final String OPENGL_ZINK = "zink";

    public static String getOpenglBackend(String graphicsDriver, String graphicsDriverConfig) {
        return getOpenglBackend(graphicsDriver, GraphicsDriverConfigDialog
                .parseGraphicsDriverConfig(graphicsDriverConfig != null ? graphicsDriverConfig : ""));
    }

    public static boolean isGladioEnabled(String graphicsDriver, String graphicsDriverConfig) {
        return OPENGL_GLADIO.equals(getOpenglBackend(graphicsDriver, graphicsDriverConfig));
    }

    public static String getOpenglBackend(String graphicsDriver, java.util.HashMap<String, String> graphicsDriverConfig) {
        if (graphicsDriverConfig != null) {
            String value = graphicsDriverConfig.get("openglDriver");
            if (value != null && !value.isEmpty()) {
                if (OPENGL_ZINK.equalsIgnoreCase(value)) return OPENGL_ZINK;
                if (OPENGL_GLADIO.equalsIgnoreCase(value)) return OPENGL_GLADIO;
            }
            String gladio = graphicsDriverConfig.get("gladio");
            if (gladio != null) return "1".equals(gladio) ? OPENGL_GLADIO : OPENGL_ZINK;
            if (isPanVK(graphicsDriver) || isPanVKWrapped(graphicsDriver)) return OPENGL_ZINK;
            return !"1".equals(graphicsDriverConfig.getOrDefault("useZink", "0")) ? OPENGL_GLADIO : OPENGL_ZINK;
        }
        return isPanVK(graphicsDriver) || isPanVKWrapped(graphicsDriver) ? OPENGL_ZINK : OPENGL_GLADIO;
    }

    public static boolean isGladioEnabled(String graphicsDriver, java.util.HashMap<String, String> graphicsDriverConfig) {
        return OPENGL_GLADIO.equals(getOpenglBackend(graphicsDriver, graphicsDriverConfig));
    }

    public enum XrControllerMapping {
        BUTTON_A, BUTTON_B, BUTTON_X, BUTTON_Y, BUTTON_GRIP, BUTTON_TRIGGER,
        THUMBSTICK_UP, THUMBSTICK_DOWN, THUMBSTICK_LEFT, THUMBSTICK_RIGHT
    }
    public static final String DEFAULT_DISPLAY_DRIVER = "opengl";
    /**
     * Display backend that runs the session through the embedded Wayland compositor
     * (bannerwayland) instead of the Java X server: Wine's winewayland.drv connects to the
     * compositor's socket and its dmabufs are presented on the SurfaceView. Needs a Wine layer
     * that ships winewayland.so (Proton 11 Wayland builds); the launcher checks that and falls
     * back to X11 with a message when it is missing.
     */
    public static final String DISPLAY_BACKEND_WAYLAND = "wayland";

    public static boolean isSupportedGraphicsDriver(String graphicsDriver) {
        return graphicsDriver != null && (java.util.Arrays.asList(WRAPPER_DRIVERS).contains(graphicsDriver) || isPanVK(graphicsDriver));
    }
    public static final String DEFAULT_AUDIO_DRIVER = "pulseaudio-gn";
    public static final String DEFAULT_EMULATOR = "FEXCore";
    public static final String DEFAULT_DXWRAPPER = "dxvk+vkd3d";
    public static final String DEFAULT_DXWRAPPERCONFIG = "version=" + DefaultVersion.DXVK + ",framerate=0,async=0,asyncCache=0" + ",vkd3dVersion=" + DefaultVersion.VKD3D + ",vkd3dLevel=12_1" + ",ddrawrapper=" + Container.DEFAULT_DDRAWRAPPER + ",csmt=3" + ",gpuName=NVIDIA GeForce GTX 480" + ",videoMemorySize=2048" + ",strict_shader_math=1" + ",OffscreenRenderingMode=fbo" + ",renderer=gl,dxvkConfig=1";
    public static final String DEFAULT_GRAPHICSDRIVERCONFIG =
            "vulkanVersion=1.3" + ";version=" + ";blacklistedExtensions=" + ";maxDeviceMemory=0" + ";presentMode=mailbox" + ";syncFrame=0" + ";disablePresentWait=0" + ";resourceType=auto" + ";bcnEnabled=1" + ";bcnEmulation=auto" + ";bcnEmulationCache=1" + ";bcnKeepRaw=0" + ";bcnVersion=current" + ";bcnNativeDirect=1" + ";bcnTranscode=astc" + ";bcnQuality=auto" + ";gpuName=Device" + ";useZink=0";
    public static final String DEFAULT_DDRAWRAPPER = "none";
    public static final String DEFAULT_WINCOMPONENTS = "direct3d=1,directsound=0,directmusic=0,directshow=0,directplay=0,xaudio=0,vcrun2010=1,directinput=0";
    public static final String FALLBACK_WINCOMPONENTS = "direct3d=1,directsound=1,directmusic=1,directshow=1,directplay=1,xaudio=1,vcrun2010=1,directinput=1";
    public static final String DEFAULT_DRIVES = "F:"+Environment.getExternalStorageDirectory().getAbsolutePath()+"D:"+Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
    public static final byte STARTUP_SELECTION_NORMAL = 0;
    public static final byte STARTUP_SELECTION_ESSENTIAL = 1;
    public static final byte STARTUP_SELECTION_AGGRESSIVE = 2;
    public static final byte MAX_DRIVE_LETTERS = 26;
    public final int id;
    private String name;
    private String screenSize = DEFAULT_SCREEN_SIZE;
    private String envVars = DEFAULT_ENV_VARS;
    private String graphicsDriver = DEFAULT_GRAPHICS_DRIVER;
    private String graphicsDriverConfig = DEFAULT_GRAPHICSDRIVERCONFIG;
    private String displayDriver = DEFAULT_DISPLAY_DRIVER;
    private String displayxConfig = com.winlator.cmod.contentdialog.DisplayXConfigDialog.DEFAULT_CONFIG;
    private String dxwrapper = DEFAULT_DXWRAPPER;
    private String dxwrapperConfig = "";
    private String wincomponents = DEFAULT_WINCOMPONENTS;
    private String audioDriver = DEFAULT_AUDIO_DRIVER;
    private String drives = DEFAULT_DRIVES;
    private String wineVersion = WineInfo.MAIN_WINE_VERSION.identifier();
    private boolean showFPS;
    private boolean fullscreenStretched;
    private byte startupSelection = STARTUP_SELECTION_ESSENTIAL;
    private String cpuList;
    private String cpuListWoW64;
    private String desktopTheme = WineThemeManager.DEFAULT_DESKTOP_THEME;
    private String fexcoreVersion;
    private String fexcorePreset = FEXCorePreset.INTERMEDIATE;
    private String box64Preset = Box64Preset.COMPATIBILITY;
    private boolean ramBoosterEnabled = false;
    private boolean ramBoosterToastEnabled = true;
    private String ramBoosterProfile = "smart";
    private int ramBoosterCrisisThreshold = 90;
    private int ramBoosterPreCrisisThreshold = 83;
    private int ramBoosterCrisisIntensity = 45;
    private int ramBoosterPreCrisisIntensity = 20;
    private File rootDir;
    private JSONObject extraData;
    private String midiSoundFont = "";
    private int inputType = WinHandler.DEFAULT_INPUT_TYPE;
    private String lc_all = "";
    private int primaryController = 1;
    private String controllerMapping = new String(new char[XrControllerMapping.values().length]);
    private String box64Version;
    private String emulator;
    private boolean exclusiveXInput = true;
    private UnifiedInputState.EmulationMode emulationMode = UnifiedInputState.EmulationMode.GAME_CONTROLLER;

    private ContainerManager containerManager;



    public Container(int id) {
        this.id = id;
        this.name = "Container-"+id;
    }

    public Container(int id, ContainerManager containerManager) {
        this.id = id;
        this.name = "Container-"+id;
        this.containerManager = containerManager;
    }

    public ContainerManager getManager() {
        return containerManager;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getScreenSize() {
        return screenSize;
    }

    public void setScreenSize(String screenSize) {
        this.screenSize = screenSize;
    }

    public String getEnvVars() {
        return envVars;
    }

    public void setEnvVars(String envVars) {
        this.envVars = envVars != null ? envVars : "";
    }

    public String getGraphicsDriver() {
        return graphicsDriver;
    }

    public void setGraphicsDriver(String graphicsDriver) {
        this.graphicsDriver = graphicsDriver;
    }

    public String getGraphicsDriverConfig() { return this.graphicsDriverConfig; }

    public void setGraphicsDriverConfig(String graphicsDriverConfig) { this.graphicsDriverConfig = graphicsDriverConfig; }

    public String getDXWrapper() {
        return dxwrapper;
    }

    public void setDXWrapper(String dxwrapper) {
        this.dxwrapper = dxwrapper;
    }

    public String getDXWrapperConfig() {
        return dxwrapperConfig;
    }

    public void setDXWrapperConfig(String dxwrapperConfig) {
        this.dxwrapperConfig = dxwrapperConfig != null ? dxwrapperConfig : "";
    }

    public String getAudioDriver() {
        return normalizeAudioDriver(audioDriver);
    }

    public static String normalizeAudioDriver(String audioDriver) {
        if (audioDriver == null || audioDriver.isEmpty()) return DEFAULT_AUDIO_DRIVER;
        if (audioDriver.equals("oboe") || audioDriver.equals("pulse-audio-gn") || audioDriver.equals("pulseaudio_gn")) return "pulseaudio-gn";
        return audioDriver;
    }

    public void setAudioDriver(String audioDriver) {
        this.audioDriver = normalizeAudioDriver(audioDriver);
    }

    public String getWinComponents() {
        return wincomponents;
    }

    public void setWinComponents(String wincomponents) {
        this.wincomponents = wincomponents;
    }

    public String getDrives() {
        return drives;
    }

    public void setDrives(String drives) {
        this.drives = drives;
    }

    public String getLC_ALL() {
        return lc_all;
    }

    public void setLC_ALL(String lc_all) {
        this.lc_all = lc_all;
    }

    public int getPrimaryController() {
        return primaryController;
    }

    public void setPrimaryController(int primaryController) {
        this.primaryController = primaryController;
    }

    public byte getControllerMapping(XrControllerMapping input) {
        return (byte) controllerMapping.charAt(input.ordinal());
    }

    public void setControllerMapping(String controllerMapping) {
        this.controllerMapping = controllerMapping;
    }

    public boolean isFullscreenStretched() { return fullscreenStretched; }

    public boolean isShowFPS() {
        return showFPS;
    }

    public void setFullscreenStretched(boolean fullscreenStretched) { this.fullscreenStretched = fullscreenStretched; }

    public void setShowFPS(boolean showFPS) {
        this.showFPS = showFPS;
    }

    public byte getStartupSelection() {
        return startupSelection;
    }

    public void setStartupSelection(byte startupSelection) {
        this.startupSelection = startupSelection;
    }

    public String getCPUList() {
        return getCPUList(false);
    }

    public String getCPUList(boolean allowFallback) {
        return cpuList != null ? cpuList : (allowFallback ? getFallbackCPUList() : null);
    }

    public void setCPUList(String cpuList) {
        this.cpuList = cpuList != null && !cpuList.isEmpty() ? cpuList : null;
    }

    public String getCPUListWoW64() {
        return getCPUListWoW64(false);
    }

    public String getCPUListWoW64(boolean allowFallback) {
        return cpuListWoW64 != null ? cpuListWoW64 : (allowFallback ? getFallbackCPUListWoW64() : null);
    }

    public void setCPUListWoW64(String cpuListWoW64) {
        this.cpuListWoW64 = cpuListWoW64 != null && !cpuListWoW64.isEmpty() ? cpuListWoW64 : null;
    }

    public void setFEXCoreVersion(String version) {
        this.fexcoreVersion = version;
    }

    public String getDisplayDriver() {
        // Containers that store the split display server + renderer method derive the legacy
        // driver value from them. Old containers keep their historical driver untouched.
        if (extraData != null && (extraData.has("displayServer") || extraData.has("rendererMethod"))) {
            if (DISPLAY_SERVER_XPP.equals(getDisplayServer())) return "displayx";
            return "vulkan".equals(getRendererMethod()) ? "vulkan" : "opengl";
        }
        return normalizeDisplayDriver(displayDriver);
    }

    public static final String DISPLAY_SERVER_X11 = "x11";
    public static final String DISPLAY_SERVER_XPP = "xpp";

    /** True when this container was saved by the split display-server settings. */
    public boolean hasExplicitDisplayServer() {
        return extraData != null && extraData.has("displayServer");
    }

    public String getDisplayServer() {
        String value = getExtra("displayServer", null);
        if (value != null) return "xpp".equalsIgnoreCase(value) ? DISPLAY_SERVER_XPP : DISPLAY_SERVER_X11;
        return "displayx".equalsIgnoreCase(normalizeDisplayDriver(displayDriver))
                ? DISPLAY_SERVER_XPP : DISPLAY_SERVER_X11;
    }

    public void setDisplayServer(String server) {
        putExtra("displayServer", DISPLAY_SERVER_XPP.equalsIgnoreCase(server)
                ? DISPLAY_SERVER_XPP : DISPLAY_SERVER_X11);
    }

    /** Renderer behind the display server: "egl" | "vulkan" | "displayx". */
    public String getRendererMethod() {
        String value = getExtra("rendererMethod", null);
        if (value != null) {
            if ("vulkan".equalsIgnoreCase(value)) return "vulkan";
            if ("displayx".equalsIgnoreCase(value)) return "displayx";
            return "egl";
        }
        String driver = normalizeDisplayDriver(displayDriver);
        if ("vulkan".equals(driver)) return "vulkan";
        if ("displayx".equals(driver)) return "displayx";
        return "egl";
    }

    public void setRendererMethod(String method) {
        putExtra("rendererMethod", "vulkan".equalsIgnoreCase(method) ? "vulkan"
                : "displayx".equalsIgnoreCase(method) ? "displayx" : "egl");
    }

    public String getRendererPresentMode() {
        return getExtra("rendererPresentMode", "fifo");
    }

    public void setRendererPresentMode(String value) {
        putExtra("rendererPresentMode", value != null ? value : "fifo");
    }

    public String getRendererDriverId() {
        return getExtra("rendererDriverId", "system");
    }

    public void setRendererDriverId(String value) {
        putExtra("rendererDriverId", value != null ? value : "system");
    }

    public int getRendererFilterMode() {
        try {
            return Integer.parseInt(getExtra("rendererFilterMode", "0"));
        }
        catch (NumberFormatException e) {
            return 0;
        }
    }

    public void setRendererFilterMode(int value) {
        putExtra("rendererFilterMode", String.valueOf(value));
    }

    public boolean getRendererSwapRB() {
        return "1".equals(getExtra("rendererSwapRB", "0"));
    }

    public void setRendererSwapRB(boolean value) {
        putExtra("rendererSwapRB", value ? "1" : "0");
    }

    public boolean getRendererNative() {
        return isRendererNative();
    }

    public String getDisplayXPresentMode() {
        return getExtra("displayXPresentMode", "auto");
    }

    public void setDisplayXPresentMode(String value) {
        putExtra("displayXPresentMode", value != null ? value : "auto");
    }

    public boolean getTrueDisplayX() {
        return "1".equals(getExtra("trueDisplayX", "0"));
    }

    public boolean getDisplayXPerformanceMode() {
        return "1".equals(getExtra("displayXPerformanceMode", "1"));
    }

    public boolean getDisplayXPresentAtRefreshRate() {
        return "1".equals(getExtra("displayXPresentAtRefreshRate", "0"));
    }

    /**
     * Maps the spinner's display label ("X11 (Native)", "X++", "Vulkan") and the historical
     * identifiers ("opengl", "displayx") onto the two storage values the session understands.
     * Native X11/EGL is the Java X server path; X++ is the native DisplayX presenter.
     */
    public static String normalizeDisplayDriver(String driver) {
        if (driver == null || driver.isEmpty()) return DEFAULT_DISPLAY_DRIVER;
        String identifier = com.winlator.cmod.core.StringUtils.parseIdentifier(driver);
        switch (identifier) {
            case "x11":
            case "native-x11":
            case "native":
            case "opengl":
                return "opengl";
            case "x++":
            case "displayx":
                return "displayx";
            case "vulkan":
                return "vulkan";
            case DISPLAY_BACKEND_WAYLAND:
                // The Wayland entry is no longer offered in the container settings; a container
                // saved with it heals to the native X11 path.
                return DEFAULT_DISPLAY_DRIVER;
            default:
                return driver;
        }
    }

    public void setDisplayDriver(String displayDriver) {
        this.displayDriver = displayDriver;
    }

    /**
     * Host renderer for this container: the "vulkan" display driver selects the Vulkan host
     * renderer (VulkanRenderer + VulkanRendererContext), anything else the native EGL renderer.
     */
    public String getRenderer() {
        return "vulkan".equalsIgnoreCase(getDisplayDriver()) ? RENDERER_VULKAN : RENDERER_OPENGL;
    }

    public void setRenderer(String renderer) {
        setDisplayDriver(RENDERER_VULKAN.equalsIgnoreCase(renderer) ? "vulkan" : "opengl");
    }

    /** Vulkan direct scanout (SurfaceControl) instead of compositing into the swapchain. */
    public boolean isRendererNative() {
        return "1".equals(getExtra("rendererNative", "0"));
    }

    public void setRendererNative(boolean nativeRendering) {
        putExtra("rendererNative", nativeRendering ? "1" : "0");
    }

    public String getDisplayxConfig() {
        return displayxConfig != null ? displayxConfig : com.winlator.cmod.contentdialog.DisplayXConfigDialog.DEFAULT_CONFIG;
    }

    public void setDisplayxConfig(String displayxConfig) {
        this.displayxConfig = displayxConfig;
    }

    public String getFEXCoreVersion() {
        return this.fexcoreVersion;
    }

    public void setFEXCorePreset(String preset) {
        this.fexcorePreset = preset;
    }

    public String getFEXCorePreset() {
        return fexcorePreset;
    }

    public String getBox64Preset() {
        return box64Preset;
    }

    public void setBox64Preset(String box64Preset) {
        this.box64Preset = box64Preset;
    }

    public boolean isRamBoosterEnabled() {
        return ramBoosterEnabled;
    }

    public void setRamBoosterEnabled(boolean ramBoosterEnabled) {
        this.ramBoosterEnabled = ramBoosterEnabled;
    }

    public boolean isRamBoosterToastEnabled() {
        return ramBoosterToastEnabled;
    }

    public void setRamBoosterToastEnabled(boolean ramBoosterToastEnabled) {
        this.ramBoosterToastEnabled = ramBoosterToastEnabled;
    }

    public String getRamBoosterProfile() {
        return ramBoosterProfile;
    }

    public void setRamBoosterProfile(String profile) {
        this.ramBoosterProfile = profile;
    }

    public boolean isRamBoosterSmartMode() {
        return ramBoosterProfile.equals("smart");
    }

    public int getRamBoosterCrisisThreshold() {
        return ramBoosterCrisisThreshold;
    }

    public void setRamBoosterCrisisThreshold(int threshold) {
        this.ramBoosterCrisisThreshold = threshold;
    }

    public int getRamBoosterPreCrisisThreshold() {
        return ramBoosterPreCrisisThreshold;
    }

    public void setRamBoosterPreCrisisThreshold(int threshold) {
        this.ramBoosterPreCrisisThreshold = threshold;
    }

    public int getRamBoosterCrisisIntensity() {
        return ramBoosterCrisisIntensity;
    }

    public void setRamBoosterCrisisIntensity(int intensity) {
        this.ramBoosterCrisisIntensity = intensity;
    }

    public int getRamBoosterPreCrisisIntensity() {
        return ramBoosterPreCrisisIntensity;
    }

    public void setRamBoosterPreCrisisIntensity(int intensity) {
        this.ramBoosterPreCrisisIntensity = intensity;
    }

    public String getBox64Version() { return box64Version; }

    public void setBox64Version(String version) { this.box64Version = version; }

    public void setEmulator(String emulator) {
        this.emulator = emulator;
    }

    public String getEmulator() {
        return this.emulator;
    }

    public File getRootDir() {
        return rootDir;
    }

    public void setRootDir(File rootDir) {
        this.rootDir = rootDir;
    }

    public void setExtraData(JSONObject extraData) {
        this.extraData = extraData;
    }

    public String getExtra(String name) {
        return getExtra(name, "");
    }

    public String getExtra(String name, String fallback) {
        try {
            return extraData != null && extraData.has(name) ? extraData.getString(name) : fallback;
        }
        catch (JSONException e) {
            return fallback;
        }
    }

    public void putExtra(String name, Object value) {
        if (extraData == null) extraData = new JSONObject();
        try {
            if (value != null) {
                extraData.put(name, value);
            }
            else extraData.remove(name);
        }
        catch (JSONException e) {}
    }

    public String getWineVersion() {
        return wineVersion;
    }

    public void setWineVersion(String wineVersion) {
        this.wineVersion = wineVersion;
    }

    public File getConfigFile() {
        return new File(rootDir, ".container");
    }

    public File getDesktopDir() {
        return new File(rootDir, ".wine/drive_c/users/"+ImageFs.USER+"/Desktop/");
    }

    public File getStartMenuDir() {
        return new File(rootDir, ".wine/drive_c/ProgramData/Microsoft/Windows/Start Menu/");
    }

    public File getIconsDir(int size) {
        return new File(rootDir, ".local/share/icons/hicolor/"+size+"x"+size+"/apps/");
    }

    public String getDesktopTheme() {
        return desktopTheme;
    }

    public void setDesktopTheme(String desktopTheme) {
        this.desktopTheme = desktopTheme;
    }

    public String getMIDISoundFont() {
        return midiSoundFont;
    }

    public void setMidiSoundFont(String fileName) {
        midiSoundFont = fileName;
    }

    public int getInputType() {
        return inputType;
    }

    public void setInputType(int inputType) {
        this.inputType = inputType;
    }

    public UnifiedInputState.EmulationMode getEmulationMode() {
        return emulationMode;
    }

    public void setEmulationMode(UnifiedInputState.EmulationMode emulationMode) {
        this.emulationMode = emulationMode;
    }

    public boolean isExclusiveXInput() {
        return exclusiveXInput;
    }

    public void setExclusiveXInput(boolean exclusiveXInput) {
        this.exclusiveXInput = exclusiveXInput;
    }

    public Iterable<String[]> drivesIterator() {
        return drivesIterator(drives);
    }

    public static Iterable<String[]> drivesIterator(final String drives) {
        final int[] index = {drives.indexOf(":")};
        final String[] item = new String[2];
        return () -> new Iterator<String[]>() {
            @Override
            public boolean hasNext() {
                return index[0] != -1;
            }

            @Override
            public String[] next() {
                item[0] = String.valueOf(drives.charAt(index[0]-1));
                int nextIndex = drives.indexOf(":", index[0]+1);
                item[1] = drives.substring(index[0]+1, nextIndex != -1 ? nextIndex-1 : drives.length());
                index[0] = nextIndex;
                return item;
            }
        };
    }

    public void saveData() {
        try {
            JSONObject data = new JSONObject();
            data.put("id", id);
            data.put("name", name);
            data.put("screenSize", screenSize);
            data.put("envVars", envVars);
            data.put("cpuList", cpuList);
            data.put("cpuListWoW64", cpuListWoW64);
            data.put("graphicsDriver", graphicsDriver);
            data.put("graphicsDriverConfig", graphicsDriverConfig);
            data.put("displayDriver", displayDriver);
            data.put("displayxConfig", displayxConfig);
            data.put("emulator", emulator);
            data.put("dxwrapper", dxwrapper);
            if (!dxwrapperConfig.isEmpty()) data.put("dxwrapperConfig", dxwrapperConfig);
            data.put("audioDriver", audioDriver);
            data.put("wincomponents", wincomponents);
            data.put("drives", drives);
            data.put("showFPS", showFPS);
            data.put("fullscreenStretched", fullscreenStretched);
            data.put("inputType", inputType);
            data.put("startupSelection", startupSelection);
            data.put("box64Version", box64Version);
            data.put("fexcorePreset", fexcorePreset);
            data.put("fexcoreVersion", fexcoreVersion);
            data.put("box64Preset", box64Preset);
            data.put("ramBoosterEnabled", ramBoosterEnabled);
            data.put("ramBoosterToastEnabled", ramBoosterToastEnabled);
            data.put("ramBoosterProfile", ramBoosterProfile);
            data.put("ramBoosterCrisisThreshold", ramBoosterCrisisThreshold);
            data.put("ramBoosterPreCrisisThreshold", ramBoosterPreCrisisThreshold);
            data.put("ramBoosterCrisisIntensity", ramBoosterCrisisIntensity);
            data.put("ramBoosterPreCrisisIntensity", ramBoosterPreCrisisIntensity);
            data.put("desktopTheme", desktopTheme);
            data.put("extraData", extraData);
            data.put("midiSoundFont", midiSoundFont);
            data.put("lc_all", lc_all);
            data.put("primaryController", primaryController);
            data.put("controllerMapping", controllerMapping);
            data.put("exclusiveXInput", exclusiveXInput);
        data.put("emulationMode", emulationMode.name());
        if (!WineInfo.isMainWineVersion(wineVersion)) data.put("wineVersion", wineVersion);
            FileUtils.writeString(getConfigFile(), data.toString());
        }
        catch (JSONException e) {}
    }


    public void loadData(JSONObject data) throws JSONException {
        wineVersion = WineInfo.MAIN_WINE_VERSION.identifier();
        dxwrapperConfig = "";
        checkObsoleteOrMissingProperties(data);

        for (Iterator<String> it = data.keys(); it.hasNext(); ) {
            String key = it.next();
            switch (key) {
                case "name" :
                    setName(data.getString(key));
                    break;
                case "screenSize" :
                    setScreenSize(data.getString(key));
                    break;
                case "envVars" :
                    setEnvVars(data.getString(key));
                    break;
                case "cpuList" :
                    setCPUList(data.getString(key));
                    break;
                case "cpuListWoW64" :
                    setCPUListWoW64(data.getString(key));
                    break;
                case "graphicsDriver" :
                    setGraphicsDriver(data.getString(key));
                    break;
                case "graphicsDriverConfig" :
                    setGraphicsDriverConfig(data.getString(key));
                    break;
                case "displayDriver" :
                    setDisplayDriver(data.getString(key));
                    break;
                case "displayxConfig" :
                    setDisplayxConfig(data.getString(key));
                    break;
                case "emulator":
                    setEmulator(data.getString(key));
                    break;
                case "wincomponents" :
                    setWinComponents(data.getString(key));
                    break;
                case "dxwrapper" :
                    setDXWrapper(data.getString(key));
                    break;
                case "dxwrapperConfig" :
                    setDXWrapperConfig(data.getString(key));
                    break;
                case "drives" :
                    setDrives(data.getString(key));
                    break;
                case "showFPS" :
                    setShowFPS(data.getBoolean(key));
                    break;
                case "fullscreenStretched" :
                    setFullscreenStretched(data.getBoolean(key));
                    break;
                case "inputType" :
                    setInputType(data.getInt(key));
                    break;
                case "startupSelection" :
                    setStartupSelection((byte)data.getInt(key));
                    break;
                case "extraData" : {
                    JSONObject extraData = data.getJSONObject(key);
                    checkObsoleteOrMissingProperties(extraData);
                    setExtraData(extraData);
                    break;
                }
                case "wineVersion" :
                    setWineVersion(data.getString(key));
                    break;
                case "box64Version":
                    setBox64Version(data.getString(key));
                    break;
                case "fexcoreVersion":
                    setFEXCoreVersion(data.getString(key));
                    break;
                case "fexcorePreset":
                    setFEXCorePreset(data.getString(key));
                    break;
                case "box64Preset" :
                    setBox64Preset(data.getString(key));
                    break;
                case "ramBoosterEnabled":
                    setRamBoosterEnabled(data.optBoolean(key, false));
                    break;
                case "ramBoosterToastEnabled":
                    setRamBoosterToastEnabled(data.optBoolean(key, true));
                    break;
                case "ramBoosterProfile":
                    setRamBoosterProfile(data.optString(key, "smart"));
                    break;
                case "ramBoosterCrisisThreshold":
                    setRamBoosterCrisisThreshold(data.optInt(key, 90));
                    break;
                case "ramBoosterPreCrisisThreshold":
                    setRamBoosterPreCrisisThreshold(data.optInt(key, 83));
                    break;
                case "ramBoosterCrisisIntensity":
                    setRamBoosterCrisisIntensity(data.optInt(key, 45));
                    break;
                case "ramBoosterPreCrisisIntensity":
                    setRamBoosterPreCrisisIntensity(data.optInt(key, 20));
                    break;
                case "audioDriver" :
                    setAudioDriver(data.getString(key));
                    break;
                case "desktopTheme" :
                    setDesktopTheme(data.getString(key));
                    break;
                case "midiSoundFont" :
                    setMidiSoundFont(data.getString(key));
                    break;
                case "lc_all" :
                    setLC_ALL(data.getString(key));
                    break;
                case "primaryController" :
                    setPrimaryController(data.getInt(key));
                    break;
                case "controllerMapping" :
                    controllerMapping = data.getString(key);
                    break;
                case "exclusiveXInput" :
                    setExclusiveXInput(data.getBoolean(key));
                    break;
            case "emulationMode" :
                String modeName = data.getString(key);
                try {
                    setEmulationMode(UnifiedInputState.EmulationMode.valueOf(modeName));
                } catch (IllegalArgumentException e) {
                    setEmulationMode(UnifiedInputState.EmulationMode.GAME_CONTROLLER);
                }
                break;
            }
        }
    }

    public static void checkObsoleteOrMissingProperties(JSONObject data) {
        try {
            if (data.has("dxcomponents")) {
                data.put("wincomponents", data.getString("dxcomponents"));
                data.remove("dxcomponents");
            }

            if (data.has("dxwrapper")) {
                String dxwrapper = data.getString("dxwrapper");
                if (dxwrapper.equals("original-wined3d")) {
                    data.put("dxwrapper", DEFAULT_DXWRAPPER);
                }
                else if (dxwrapper.startsWith("d8vk-") || dxwrapper.startsWith("dxvk-")) {
                    data.put("dxwrapper", dxwrapper);
                }
            }

            if (data.has("graphicsDriver")) {
                String graphicsDriver = data.getString("graphicsDriver");
                // The old rc3 PanVK package was removed; its id now means the ported 26.3.1 build.
                if ("panvk".equals(graphicsDriver)) {
                    data.put("graphicsDriver", PANVK_DRIVER);
                    graphicsDriver = PANVK_DRIVER;
                }
                if (!isSupportedGraphicsDriver(graphicsDriver)) {
                    // Legacy driver names from older builds are migrated to the unified wrapper.
                    if (graphicsDriver.equals("turnip-zink") || graphicsDriver.equals("turnip") ||
                        graphicsDriver.equals("llvmpipe") || graphicsDriver.startsWith("wrapper-")) {
                        data.put("graphicsDriver", "wrapper");
                    }
                    else {
                        data.put("graphicsDriver", DEFAULT_GRAPHICS_DRIVER);
                    }
                }
            }

            JSONObject extraData = data.optJSONObject("extraData");
            int envMigrationVersion = extraData != null ? extraData.optInt("maliEnvMigration", 0) : 0;
            if (envMigrationVersion < 3) {
                if (data.has("envVars")) {
                    EnvVars envVars = new EnvVars(data.getString("envVars"));
                    boolean modified = false;
                    if (!envVars.has("GLADIO_NO_ERROR")) {
                        envVars.put("GLADIO_NO_ERROR", "1");
                        modified = true;
                    }
                    if (envVars.has("MALI_NO_DEFERRED_CTX")) {
                        envVars.remove("MALI_NO_DEFERRED_CTX");
                        modified = true;
                    }
                    if (envVars.has("GALLIUM_THREAD")) {
                        envVars.remove("GALLIUM_THREAD");
                        modified = true;
                    }
                    if (envVars.has("mesa_glthread")) {
                        envVars.remove("mesa_glthread");
                        modified = true;
                    }
                    if (envVars.has("MESA_SHADER_CACHE_DISABLE")) {
                        envVars.remove("MESA_SHADER_CACHE_DISABLE");
                        modified = true;
                    }
                    if (envVars.has("MESA_SHADER_CACHE_MAX_SIZE")) {
                        envVars.remove("MESA_SHADER_CACHE_MAX_SIZE");
                        modified = true;
                    }
                    if (envVars.has("TU_DEBUG")) {
                        envVars.remove("TU_DEBUG");
                        modified = true;
                    }
                    if (modified) {
                        data.put("envVars", envVars.toString());
                    }
                }
                if (extraData == null) {
                    extraData = new JSONObject();
                    data.put("extraData", extraData);
                }
                extraData.put("maliEnvMigration", 3);
            }

            KeyValueSet wincomponents1 = new KeyValueSet(DEFAULT_WINCOMPONENTS);
            KeyValueSet wincomponents2 = new KeyValueSet(data.getString("wincomponents"));
            String result = "";

            for (String[] wincomponent1 : wincomponents1) {
                String value = wincomponent1[1];

                for (String[] wincomponent2 : wincomponents2) {
                    if (wincomponent1[0].equals(wincomponent2[0])) {
                        value = wincomponent2[1];
                        break;
                    }
                }

                result += (!result.isEmpty() ? "," : "")+wincomponent1[0]+"="+value;
            }

            data.put("wincomponents", result);
        }
        catch (JSONException e) {}
    }

    public static String getFallbackCPUList() {
        String cpuList = "";
        int numProcessors = Runtime.getRuntime().availableProcessors();
        for (int i = 0; i < numProcessors; i++) cpuList += (!cpuList.isEmpty() ? "," : "")+i;
        return cpuList;
    }

    public static String getFallbackCPUListWoW64() {
        String cpuList = "";
        int numProcessors = Runtime.getRuntime().availableProcessors();
        for (int i = numProcessors / 2; i < numProcessors; i++) cpuList += (!cpuList.isEmpty() ? "," : "")+i;
        return cpuList;
    }

    // Check if a specific environment variable exists
    public boolean hasEnvVar(String keyValue) {
        if (envVars == null || envVars.isEmpty()) return false;
        String[] vars = envVars.split(",");
        for (String var : vars) {
            if (var.trim().equalsIgnoreCase(keyValue.trim())) {
                return true; // Found the variable
            }
        }
        return false;
    }

}
