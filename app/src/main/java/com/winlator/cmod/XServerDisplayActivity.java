package com.winlator.cmod;

import static com.winlator.cmod.core.AppUtils.showToast;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.ServiceConnection;
import android.content.ComponentName;
import android.os.IBinder;
import android.os.PowerManager;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Display;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.util.Locale;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.preference.PreferenceManager;

import com.google.android.material.navigation.NavigationView;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.container.Shortcut;
import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.contentdialog.DXVKConfigDialog;
import com.winlator.cmod.contentdialog.GraphicsDriverConfigDialog;
import com.winlator.cmod.contentdialog.GraphicsEnhancementsDialog;
import com.winlator.cmod.contentdialog.WineD3DConfigDialog;
import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.DefaultVersion;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.GPUInformation;
import com.winlator.cmod.core.KeyValueSet;
import com.winlator.cmod.core.OnExtractFileListener;
import com.winlator.cmod.core.PreloaderDialog;
import com.winlator.cmod.core.ProcessHelper;
import com.winlator.cmod.core.StringUtils;
import com.winlator.cmod.core.TarCompressorUtils;
import com.winlator.cmod.core.WineInfo;
import com.winlator.cmod.core.WineRegistryEditor;
import com.winlator.cmod.core.WineRequestHandler;
import com.winlator.cmod.core.WineStartMenuCreator;
import com.winlator.cmod.core.WineThemeManager;
import com.winlator.cmod.core.WineUtils;
import com.winlator.cmod.inputcontrols.ControlsProfile;
import com.winlator.cmod.inputcontrols.RadialWheelConfig;
import java.util.List;
import com.winlator.cmod.PlayerSlotsDialog;
import com.winlator.cmod.RadialWheelManager;
import com.winlator.cmod.RadialWheelsDialog;
import com.winlator.cmod.inputcontrols.Binding;
import com.winlator.cmod.inputcontrols.ExternalController;
import com.winlator.cmod.inputcontrols.GamepadState;
import com.winlator.cmod.inputcontrols.InputControlsManager;
import com.winlator.cmod.inputcontrols.UnifiedInputState;
import com.winlator.cmod.math.Mathf;
import com.winlator.cmod.math.XForm;
import com.winlator.cmod.midi.MidiHandler;
import com.winlator.cmod.midi.MidiManager;
import com.winlator.cmod.renderer.PostProcessing;
import com.winlator.cmod.widget.HudDataSource;
import com.winlator.cmod.widget.WinlatorHUD;
import com.winlator.cmod.widget.InputControlsView;
import com.winlator.cmod.widget.MagnifierView;
import com.winlator.cmod.widget.TouchpadView;
import com.winlator.cmod.widget.XServerView;
import com.winlator.cmod.winhandler.MouseEventFlags;
import com.winlator.cmod.winhandler.TaskManagerDialog;
import com.winlator.cmod.winhandler.WinHandler;
import com.winlator.cmod.xconnector.UnixSocketConfig;
import com.winlator.cmod.xenvironment.ImageFs;
import com.winlator.cmod.xenvironment.XEnvironment;
import com.winlator.cmod.xenvironment.components.ALSAServerComponent;
import com.winlator.cmod.xenvironment.components.GuestProgramLauncherComponent;
import com.winlator.cmod.xenvironment.components.RamBoosterComponent;
import com.winlator.cmod.xenvironment.components.PulseAudioComponent;
import com.winlator.cmod.xenvironment.components.SysVSharedMemoryComponent;
import com.winlator.cmod.contentdialog.DisplayXConfigDialog;
import com.winlator.cmod.widget.DisplayXView;
import com.winlator.cmod.xserver.Drawable;
import com.winlator.cmod.xenvironment.components.XServerComponent;
import com.winlator.cmod.xenvironment.components.NetworkInfoUpdateComponent;
import com.winlator.cmod.xserver.Pointer;
import com.winlator.cmod.xserver.Property;
import com.winlator.cmod.xserver.ScreenInfo;
import com.winlator.cmod.xserver.Window;
import com.winlator.cmod.xserver.WindowManager;
import com.winlator.cmod.xserver.XServer;
import com.winlator.cmod.xserver.extensions.RandrExtension;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import cn.sherlock.com.sun.media.sound.SF2Soundbank;

public class XServerDisplayActivity extends AppCompatActivity implements NavigationView.OnNavigationItemSelectedListener, SensorEventListener {
    public static String NOTIFICATION_CHANNEL_ID = "Winlator";
    public static int NOTIFICATION_ID = -1;
    private XServerView xServerView;
    private DisplayXView displayXView;
    // X++ (native X display server): the surface is NativeX11View, not the Java X server.
    private com.winlator.cmod.widget.NativeX11View nativeX11View;
    private com.winlator.cmod.xserver.NativeGifCursor nativeGifCursor;
    private boolean nativeX11Mode = false;
    private String displayServer = Container.DISPLAY_SERVER_X11;
    private String rendererMethod = "egl";

    private InputControlsView inputControlsView;
    private TouchpadView touchpadView;
    private XEnvironment environment;
    private DrawerLayout drawerLayout;
    private ContainerManager containerManager;
    protected Container container;
    private XServer xServer;
    private InputControlsManager inputControlsManager;
    private ImageFs imageFs;
    private WinlatorHUD frameRating = null;
    private HudDataSource hudDataSource = null;
    private Runnable editInputControlsCallback;
    private Shortcut shortcut;
    private String displayDriver = Container.DEFAULT_DISPLAY_DRIVER;
    private KeyValueSet displayxConfig;
    public boolean performanceMode = true;
    public boolean presentRR = true;
    private String graphicsDriver = Container.DEFAULT_GRAPHICS_DRIVER;
    private HashMap<String, String> graphicsDriverConfig;
    private String audioDriver = Container.DEFAULT_AUDIO_DRIVER;
    private String emulator = Container.DEFAULT_EMULATOR;
    // OpenGL backend chosen in the graphics settings for this launch (Gladio vs Zink). Kept as a
    // field because the guest GL stack deployed for the launch depends on it.
    private boolean gladioOpenGL = true;
    private String dxwrapper = Container.DEFAULT_DXWRAPPER;
    private KeyValueSet dxwrapperConfig;
    private String startupSelection;
    private WineInfo wineInfo;
    private final EnvVars envVars = new EnvVars();
    private boolean firstTimeBoot = false;
    private SharedPreferences preferences;
    private OnExtractFileListener onExtractFileListener;
    private WinHandler winHandler;
    private com.winlator.cmod.xserver.GifCursorEngine gifCursorEngine;
    private WineRequestHandler wineRequestHandler;
    private float globalCursorSpeed = 1.0f;
    private MagnifierView magnifierView;
    private short taskAffinityMask = 0;
    private short taskAffinityMaskWoW64 = 0;
    private int frameRatingWindowId = -1;
    private long lastDirectContentTimeNs = 0;
    private boolean cursorLock; // Flag to track if pointer capture was requested
    // Session lock applied while native (Vulkan) frame generation is armed: a 2x chain outputs twice the
    // game's rate, so the game is paced to half the panel (Bannerlator's native-fg lock).
    private boolean nativeFgFpsCapHeld = false;
    private int nativeFgSavedFpsLimit = 0;
    private int nativeFgAppliedFpsLimit = 0;
    // X++ has no Java XServerView to hold the live graphics enhancements (see getRuntimePostProcessing).
    private String nativePostProcessing = null;
    private final float[] xform = XForm.getInstance();
    private ContentsManager contentsManager;
    private boolean navigationFocused = false;
    private MidiHandler midiHandler;
    private String midiSoundFont = "";
    private String lc_all = "";
    PreloaderDialog preloaderDialog = null;
    private Runnable configChangedCallback = null;
    private boolean isPaused = false;
    private boolean isRelativeMouseMovement = false;
    private boolean isMouseDisabled = false;

    private boolean isGyroEnabled = false;
    private float gyroSensitivityX = 1.0f;
    private float gyroSensitivityY = 1.0f;
    private boolean gyroInvertX = false;
    private boolean gyroInvertY = false;
    private int gyroCurve = 0; // 0 = Linear, 1 = Enhanced (Exponential), 2 = Sigmoid (S-Curve)
    private int gyroActivationMode = 0;
    private int gyroTarget = 0; // 0 = Mouse, 1 = Right Stick, 2 = Left Stick, 3 = Arrows
    private float gyroSmoothing = 0.5f;
    private float gyroDeadzone = 0.05f;
    private float gyroBiasX = 0;
    private float gyroBiasY = 0;
    private float filteredGyroX = 0;
    private float filteredGyroY = 0;

    // Inside the XServerDisplayActivity class
    private SensorManager sensorManager;

    // Playtime stats tracking
    private long startTime;
    private SharedPreferences playtimePrefs;
    private String shortcutName;
    private Handler handler;
    private Runnable savePlaytimeRunnable;
    private static final long SAVE_INTERVAL_MS = 1000;

    private Handler  timeoutHandler = new Handler(Looper.getMainLooper());
    private Runnable hideControlsRunnable;

    private boolean isDarkMode;

    private InGameControlsEditor inGameControlsEditor;
    private final ActivityResultLauncher<String> inGameIconPickerLauncher = registerForActivityResult(
            new ActivityResultContracts.GetContent(),
            uri -> {
                if (uri != null && inGameControlsEditor != null) {
                    inGameControlsEditor.addCustomIcon(uri);
                }
            }
    );
    private RadialWheelManager radialWheelManager;
    private GuestProgramLauncherComponent guestProgramLauncherComponent;
    private EnvVars overrideEnvVars;

    private PowerManager.WakeLock wakeLock;
    private EmulationService emulationService;
    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder service) {
            EmulationService.EmulationBinder binder = (EmulationService.EmulationBinder) service;
            emulationService = binder.getService();
            if (environment != null) emulationService.setEnvironment(environment);
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            emulationService = null;
        }
    };

    private void createNotifcationChannel() {
        String name = "Winlator";
        String description = "Winlator XServer Messages";
        int importance = NotificationManager.IMPORTANCE_HIGH;
        NotificationChannel channel = new NotificationChannel(NOTIFICATION_CHANNEL_ID, name, importance);
        channel.setDescription(description);
        NotificationManager notificationManager = getSystemService(NotificationManager.class);
        notificationManager.createNotificationChannel(channel);
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (configChangedCallback != null) {
            configChangedCallback.run();
            configChangedCallback = null;
        }
    }


    private float pickHighestRefreshRate() {
        android.view.Display display = getWindowManager().getDefaultDisplay();
        android.view.Display.Mode[] modes = display.getSupportedModes();
        
        float maxRefresh = 0f;
        
        for (android.view.Display.Mode mode : modes) {
                        if (mode.getRefreshRate() > maxRefresh)
                maxRefresh = mode.getRefreshRate();
        }

        Log.d("XServerDisplayActivity", "Picking refresh rate " + maxRefresh);

        return maxRefresh;
    }


    private void requestHighRefreshRate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.view.Display display = getDisplay();
            if (display != null) {
                android.view.Display.Mode[] modes = display.getSupportedModes();
                android.view.Display.Mode bestMode = display.getMode();
                float maxRate = 0;
                for (android.view.Display.Mode mode : modes) {
                    if (mode.getRefreshRate() > maxRate) {
                        maxRate = mode.getRefreshRate();
                        bestMode = mode;
                    }
                }
                android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
                params.preferredDisplayModeId = bestMode.getModeId();
                getWindow().setAttributes(params);
            }
        } else {
            android.view.WindowManager.LayoutParams params = getWindow().getAttributes();
            params.preferredRefreshRate = pickHighestRefreshRate();
            getWindow().setAttributes(params);
        }
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        isDarkMode = true;
        setTheme(R.style.AppThemeFullscreen_Dark);
        ThemeManager.applyTheme(this);

        super.onCreate(savedInstanceState);
        com.winlator.cmod.core.ProcessHelper.killAllWineProcesses();
        AppUtils.hideSystemUI(this);
        AppUtils.keepScreenOn(this);

        Intent serviceIntent = new Intent(this, EmulationService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);

        PowerManager powerManager = (PowerManager)getSystemService(Context.POWER_SERVICE);
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Winlator:WakeLock");
        wakeLock.acquire(1000 * 60 * 60 * 24);

        preferences = PreferenceManager.getDefaultSharedPreferences(this);
        if (preferences.getBoolean("high_refresh_rate_mode", false)) {
            requestHighRefreshRate();
        }
        
        setContentView(R.layout.xserver_display_activity);

        preloaderDialog = new PreloaderDialog(this);

        cursorLock = preferences.getBoolean("cursor_lock", true);

        // Check for Dark Mode
        isDarkMode = preferences.getBoolean("dark_mode", true);

        boolean isOpenWithAndroidBrowser = preferences.getBoolean("open_with_android_browser", false);
        boolean isShareAndroidClipboard = preferences.getBoolean("share_android_clipboard", false);



        // Check if xinputDisabled extra is passed
        boolean xinputDisabledFromShortcut = false;




        // Initialize SensorManager
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        isGyroEnabled = preferences.getBoolean("gyro_enabled", false);
        float legacySens = preferences.getFloat("gyro_sensitivity", 1.0f);
        gyroSensitivityX = preferences.getFloat("gyro_sensitivity_x", legacySens);
        gyroSensitivityY = preferences.getFloat("gyro_sensitivity_y", legacySens);
        gyroInvertX = preferences.getBoolean("gyro_invert_x", false);
        gyroInvertY = preferences.getBoolean("gyro_invert_y", false);
        gyroCurve = preferences.getInt("gyro_curve", 0);
        gyroActivationMode = preferences.getInt("gyro_activation_mode", 0);
        gyroTarget = preferences.getInt("gyro_target", 0);
        gyroSmoothing = preferences.getFloat("gyro_smoothing", 0.5f);
        gyroDeadzone = preferences.getFloat("gyro_deadzone", 0.05f);
        gyroBiasX = preferences.getFloat("gyro_bias_x", 0);
        gyroBiasY = preferences.getFloat("gyro_bias_y", 0);
        if (isGyroEnabled) registerGyroscope();



        // Record the start time
        startTime = System.currentTimeMillis();

        // Initialize handler for periodic saving
        handler = new Handler(Looper.getMainLooper());
        savePlaytimeRunnable = new Runnable() {
            @Override
            public void run() {
                savePlaytimeData();
                handler.postDelayed(this, SAVE_INTERVAL_MS);
            }
        };
        handler.postDelayed(savePlaytimeRunnable, SAVE_INTERVAL_MS);


        // Handler and Runnable to manage timeout for hiding controls

        hideControlsRunnable = () -> {
            // Only hide when the user actually enabled the timeout. The runnable was created with a
            // default of true while the setting defaults to false, so every touch used to hide the
            // whole control overlay after five seconds - including while a button was still held,
            // which left that element with a stuck pointer and made it ignore later presses.
            if (!preferences.getBoolean("touchscreen_timeout_enabled", false)) return;
            if (inputControlsView == null) return;
            if (inputControlsView.hasActiveTouches()) {
                timeoutHandler.postDelayed(hideControlsRunnable, 1000);
                return;
            }
            // Release everything before going away so no element keeps a pointer id.
            inputControlsView.releaseActiveTouches();
            inputControlsView.setVisibility(View.GONE);
            Log.d("XServerDisplayActivity", "Touchscreen controls hidden after timeout.");
        };


        contentsManager = new ContentsManager(this);
        contentsManager.syncContents();

        drawerLayout = findViewById(R.id.DrawerLayout);
        drawerLayout.setOnApplyWindowInsetsListener((view, windowInsets) -> windowInsets.replaceSystemWindowInsets(0, 0, 0, 0));
        drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);

        NavigationView navigationView = findViewById(R.id.NavigationView);
        if (navigationView != null) {
            int accent = ThemeManager.getAccentColor(this);
            navigationView.setItemIconTintList(android.content.res.ColorStateList.valueOf(accent));
            navigationView.setItemTextColor(ContextCompat.getColorStateList(this, R.color.white));
            navigationView.setBackgroundResource(R.drawable.content_dialog_background_dark);
        }

        navigationView.setNavigationItemSelectedListener(this);
        navigationView.setPointerIcon(PointerIcon.getSystemIcon(this, PointerIcon.TYPE_ARROW));
        navigationView.setOnFocusChangeListener((v, hasFocus) -> navigationFocused = hasFocus);
        drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerOpened(View drawerView) {
                super.onDrawerOpened(drawerView);
                navigationView.requestFocus();
            }
        });

        imageFs = ImageFs.find(this);

        // Prepare dev/input directory - actual event files created after shortcut is loaded
        File devInputDir = new File(imageFs.getRootDir(), "dev/input");
        if (devInputDir.exists() || devInputDir.mkdirs()) {
            for (int i = 0; i < 4; i++) {
                File eventFile = new File(devInputDir, "event" + i);
                if (eventFile.exists()) eventFile.delete();
            }
        }

        // Initialize the WinHandler
        winHandler = new WinHandler(this);
        winHandler.setFakeInputPath(devInputDir.getAbsolutePath());

        String screenSize = Container.DEFAULT_SCREEN_SIZE;
        containerManager = new ContainerManager(this);
        container = containerManager.getContainerById(getIntent().getIntExtra("container_id", 0));

        // Log shortcut_path
        String shortcutPath = getIntent().getStringExtra("shortcut_path");
        Log.d("XServerDisplayActivity", "Shortcut Path: " + shortcutPath);


        // Determine container ID
        int containerId = getIntent().getIntExtra("container_id", 0);
        Log.d("XServerDisplayActivity", "Container ID from Intent: " + containerId);
        if (containerId == 0) {
            Log.d("XServerDisplayActivity", "Container ID is 0, attempting to parse from .desktop file");
            // Proceed with .desktop file parsing
        }


        // If container_id is 0, read from the .desktop file
        if (containerId == 0 && shortcutPath != null && !shortcutPath.isEmpty()) {
            File shortcutFile = new File(shortcutPath);
            containerId = parseContainerIdFromDesktopFile(shortcutFile);
            Log.d("XServerDisplayActivity", "Parsed Container ID from .desktop file: " + containerId);
        }

        // Initialize playtime tracking
        playtimePrefs = getSharedPreferences("playtime_stats", MODE_PRIVATE);
        shortcutName = getIntent().getStringExtra("shortcut_name");

        // Ensure shortcutPath is not null before proceeding
        if (shortcutPath != null && !shortcutPath.isEmpty()) {
            if (shortcutName == null || shortcutName.isEmpty()) {
                if (shortcutPath.toLowerCase().endsWith(".exe")) {
                    shortcutName = FileUtils.getBasename(shortcutPath);
                } else {
                    shortcutName = parseShortcutNameFromDesktopFile(new File(shortcutPath));
                }
                Log.d("XServerDisplayActivity", "Shortcut Name: " + shortcutName);
            }
        } else {
            Log.d("XServerDisplayActivity", "No shortcut path provided, skipping shortcut parsing.");
        }

        // Increment play count at the start of a session
        incrementPlayCount();

        // Log the final container_id
        Log.d("XServerDisplayActivity", "Final Container ID: " + containerId);

        // Retrieve the container and check if it's null
        container = containerManager.getContainerById(containerId);

        if (container == null) {
            Log.e("XServerDisplayActivity", "Failed to retrieve container with ID: " + containerId);
            finish();  // Gracefully exit the activity to avoid crashing
            return;
        }

        containerManager.activateContainer(container);

        if (shortcutPath != null && !shortcutPath.isEmpty()) {
            shortcut = new Shortcut(container, new File(shortcutPath));
        }


        taskAffinityMask = (short) ProcessHelper.getAffinityMask(container.getCPUList(true));
        taskAffinityMaskWoW64 = (short) ProcessHelper.getAffinityMask(container.getCPUListWoW64(true));

        if (shortcut != null) {
            taskAffinityMask = (short) ProcessHelper.getAffinityMask(shortcut.getExtra("cpuList", container.getCPUList(true)));
            taskAffinityMaskWoW64 = taskAffinityMask;
        }

        // Determine the class name for the startup workarounds
        String wmClass = shortcut != null ? shortcut.getExtra("wmClass", "") : "";
        Log.d("XServerDisplayActivity", "Startup wmClass: " + wmClass);

        firstTimeBoot = container.getExtra("appVersion").isEmpty();

        String wineVersion = container.getWineVersion();
        wineInfo = WineInfo.fromIdentifier(this, contentsManager, wineVersion);

        imageFs.setWinePath(wineInfo.path);
        // Proton tarballs keep the Wine tree under files/; expose it before the first path use.
        if (wineInfo.path != null && !wineInfo.path.isEmpty())
            com.winlator.cmod.core.WineInfo.ensureWineLayout(new java.io.File(wineInfo.path));
        logWineLayerDiagnostics();

        ProcessHelper.removeAllDebugCallbacks();
        ProcessHelper.clearGuestOutput();

        graphicsDriver = container.getGraphicsDriver();
        if (!Container.isSupportedGraphicsDriver(graphicsDriver)) {
            graphicsDriver = Container.DEFAULT_GRAPHICS_DRIVER;
        }
        String graphicsDriverConfig = container.getGraphicsDriverConfig();
        displayDriver = container.getDisplayDriver();
        String displayxConfig = container.getDisplayxConfig();

        audioDriver =Container.normalizeAudioDriver(container.getAudioDriver());
        emulator = container.getEmulator();
        midiSoundFont = container.getMIDISoundFont();
        dxwrapper = container.getDXWrapper();
        String dxwrapperConfig = container.getDXWrapperConfig();
        screenSize = container.getScreenSize();
        winHandler.setEmulationMode(container.getEmulationMode());
        winHandler.setInputType((byte) container.getInputType());
        lc_all = container.getLC_ALL();

        // Log the entire intent to verify the extras
        Intent intent = getIntent();
        Log.d("XServerDisplayActivity", "Intent Extras: " + intent.getExtras());

        if (shortcut != null) {
            graphicsDriver = shortcut.getExtra("graphicsDriver", container.getGraphicsDriver());
            if (!Container.isSupportedGraphicsDriver(graphicsDriver)) {
                graphicsDriver = Container.DEFAULT_GRAPHICS_DRIVER;
            }
            graphicsDriverConfig = shortcut.getExtra("graphicsDriverConfig", container.getGraphicsDriverConfig());
            displayDriver = shortcut.getExtra("displayDriver", container.getDisplayDriver());
            displayxConfig = shortcut.getExtra("displayxConfig", container.getDisplayxConfig());
            audioDriver = Container.normalizeAudioDriver(shortcut.getExtra("audioDriver", container.getAudioDriver()));
            emulator = shortcut.getExtra("emulator", container.getEmulator());
            dxwrapper = shortcut.getExtra("dxwrapper", container.getDXWrapper());
            dxwrapperConfig = shortcut.getExtra("dxwrapperConfig", container.getDXWrapperConfig());
            screenSize = shortcut.getExtra("screenSize", container.getScreenSize());
            lc_all = shortcut.getExtra("lc_all", container.getLC_ALL());
            String inputType = shortcut.getExtra("inputType");
            if (!inputType.isEmpty()) winHandler.setInputType(Byte.parseByte(inputType));
            String emulationMode = shortcut.getExtra("emulationMode");
            if (!emulationMode.isEmpty()) {
                try {
                    winHandler.setEmulationMode(UnifiedInputState.EmulationMode.valueOf(emulationMode));
                } catch (IllegalArgumentException e) {
                    winHandler.setEmulationMode(UnifiedInputState.EmulationMode.GAME_CONTROLLER);
                }
            }
            String xinputDisabledString = shortcut.getExtra("disableXinput", "false");
            xinputDisabledFromShortcut = parseBoolean(xinputDisabledString);
            // Pass the value to WinHandler
            winHandler.setXInputDisabled(xinputDisabledFromShortcut);
            Log.d("XServerDisplayActivity", "XInput Disabled from Shortcut: " + xinputDisabledFromShortcut);
        }

        // Split display server + renderer method. Only an explicitly stored X++ server uses the
        // native display server; legacy "displayx" containers keep the old DisplayXView path.
        String storedServer = container.getDisplayServer();
        String storedMethod = container.getRendererMethod();
        displayServer = shortcut != null ? shortcut.getExtra("displayServer", storedServer) : storedServer;
        rendererMethod = shortcut != null ? shortcut.getExtra("rendererMethod", storedMethod) : storedMethod;
        boolean shortcutServer = shortcut != null && !shortcut.getExtra("displayServer", "").isEmpty();
        nativeX11Mode = Container.DISPLAY_SERVER_XPP.equals(displayServer)
                && (container.hasExplicitDisplayServer() || shortcutServer);
        if (!"vulkan".equalsIgnoreCase(rendererMethod) && !"displayx".equalsIgnoreCase(rendererMethod))
            rendererMethod = "egl";

        this.displayxConfig = DisplayXConfigDialog.parseConfig(displayxConfig);
        this.performanceMode = "1".equals(this.displayxConfig.get("performanceMode"));
        this.presentRR = "1".equals(this.displayxConfig.get("presentRR"));
        this.graphicsDriverConfig = GraphicsDriverConfigDialog.parseGraphicsDriverConfig(graphicsDriverConfig);
        this.dxwrapperConfig = DXVKConfigDialog.parseConfig(dxwrapperConfig);
        // Gladio is an indirect GLX client: its GL commands are executed by the server-side
        // gladiorenderer of the Java X server. The X++ native server is direct-rendering only
        // (ludashix11/src/native_glx.cpp implements no server-side GL and rejects indirect
        // contexts), so under X++ a Gladio context never starts - "Gladio enabled but not
        // working". A session that selects Gladio therefore runs on the Java X server.
        if (nativeX11Mode && Container.OPENGL_GLADIO.equals(Container.getOpenglBackend(graphicsDriver, graphicsDriverConfig))) {
            // The X++ container carries displayDriver "displayx" (legacy id) and its renderer choice in
            // rendererMethod. Left as is, the Java X server would pick the software DisplayXView
            // (black screen, HUD "DisplayX"). Gladio's proven combination in upstream WinlatorMali
            // is the EGL renderer, so the fallback session runs on that.
            Log.w("XServerDisplayActivity", "Gladio selected: X++ has no server-side GLX, this session runs on the Java X server"
                    + " (renderer " + rendererMethod + " -> egl; displayDriver " + displayDriver + " -> opengl)");
            nativeX11Mode = false;
            displayDriver = "opengl";
            rendererMethod = "egl";
        }
        Log.i("XServerDisplayActivity", "Display server: " + (nativeX11Mode
                ? "X++ native (backend " + rendererMethod + ", HUD shows +" + rendererMethod.toUpperCase() + ")"
                : "Java X server (displayDriver=" + displayDriver + ", renderer=" + rendererMethod + ", HUD shows "
                + (displayDriver.equalsIgnoreCase("vulkan") ? "Vulkan" : displayDriver.equalsIgnoreCase("displayx") ? "DisplayX" : "EGL") + ")"));

        if (!wineInfo.isWin64()) {
            onExtractFileListener = (file, size) -> {
                String path = file.getPath();
                if (path.contains("system32/")) return null;
                return new File(path.replace("syswow64/", "system32/"));
            };
        }

        if (shortcut != null) {
            // The fullscreen launch screen: the shortcut's hero art (always at least the generated fallback) behind
            // the title. Art loads on a background thread and is often not ready yet at this exact point, so show
            // with whatever's there now and refresh once (a beat later) if it wasn't.
            preloaderDialog.showFullscreen(shortcut.name, shortcut.icon, shortcut.getHeroArt(), getString(R.string.starting_up));
            new android.os.Handler(getMainLooper()).postDelayed(() -> {
                if (preloaderDialog.isShowing()) preloaderDialog.updateHero(shortcut.getHeroArt(), shortcut.icon);
            }, 200);
        } else {
            // A direct container launch has no shortcut (so no icon/hero art of its own) -- still show the
            // fullscreen screen, falling back to a flat field with the app's own logo (PreloaderDialog's
            // createFullscreen handles the null-heroArt case), the same treatment Bannerlator's preloader
            // uses when it has neither cover art nor an icon to show.
            preloaderDialog.showFullscreen(container.getName(), null, null, getString(R.string.starting_up));
        }

        inputControlsManager = new InputControlsManager(this);
        xServer = nativeX11Mode
                ? new com.winlator.cmod.widget.NativeX11InputProxy(new ScreenInfo(screenSize), this.displayxConfig)
                : new XServer(new ScreenInfo(screenSize), displayDriver, this.displayxConfig);
        xServer.setWinHandler(winHandler);
        // Animated GIF cursor (Nahida pack, assets/cursors): repaints live X
        // cursors at ~16fps. Started once the X server exists; stopped on destroy.
        // X++ owns cursors in C++, so the Java animator is not started there.
        if (!nativeX11Mode) {
            gifCursorEngine = new com.winlator.cmod.xserver.GifCursorEngine(xServer, this);
            // Wine needs tens of seconds to set up a prefix (first boot): keep the busy
            // animation running on the pointer until the first window really paints.
            com.winlator.cmod.xserver.GifCursorEngine.setForceBusy(true);
            gifCursorEngine.start();
        }
        advertisePanelRefreshRates();

        boolean[] winStarted = {false};
        android.os.Handler startupHandler = new android.os.Handler(getMainLooper());

        // Add the OnWindowModificationListener for dynamic workarounds
        xServer.windowManager.addOnWindowModificationListener(new WindowManager.OnWindowModificationListener() {
            @Override
            public void onUpdateWindowContentDirect(Window window, Drawable drawable) {
                // A game drawing through the GPU (its window may be a child, not an application window).
                if (!winStarted[0] && window != null && window.id != xServer.windowManager.rootWindow.id && window.getWidth() > 10 && window.getHeight() > 10) {
                    Log.d("XServerDisplayActivity", "startup content (direct): " + window.id + " '" + window.getClassName() + "' " + window.getWidth() + "x" + window.getHeight() + " app=" + window.isApplicationWindow());
                    onStartupContent();
                }
                if (xServerView == null) updateFrameRating(window);
            }

            @Override
            public void onUpdateWindowContent(Window window) {
                if (!winStarted[0] && window != null && window.isApplicationWindow()) {
                    Log.d("XServerDisplayActivity", "startup content: " + window.id + " '" + window.getClassName() + "' " + window.getWidth() + "x" + window.getHeight());
                    onStartupContent();
                }
                if (xServerView == null) updateFrameRating(window);
            }

            // The Wine desktop paints in steps (background, wallpaper, icons), so the startup screen waits until its
            // drawing has been still for a moment, at most a few seconds after the first content.
            private long firstContentAt = 0;

            private void onStartupContent() {
                long now = android.os.SystemClock.uptimeMillis();
                if (firstContentAt == 0) firstContentAt = now;
                long closeAt = Math.min(now + 600, firstContentAt + 5000);
                startupHandler.removeCallbacksAndMessages(null);
                startupHandler.postAtTime(() -> {
                    if (winStarted[0]) return;
                    winStarted[0] = true;
                    Log.d("XServerDisplayActivity", "startup screen closed");
                    com.winlator.cmod.xserver.GifCursorEngine.setForceBusy(false);
                    if (xServerView != null) xServerView.setCursorVisible(true);
                    else if (displayXView != null) displayXView.setCursorVisible(true);
                    else if (nativeX11View != null) nativeX11View.setCursorVisible(true);
                    preloaderDialog.closeOnUiThread();
                    // The desktop has painted: start the GIF wallpaper helper now, with the
                    // guest's real environment, instead of guessing a delay after exec.
                    if (guestProgramLauncherComponent != null)
                        guestProgramLauncherComponent.startWallpaperAnimator();
                }, closeAt);
            }
           
            @Override
            public void onMapWindow(Window window) {
                // Log the class name of the mapped window
                Log.d("XServerDisplayActivity", "onMapWindow: Mapping window: " + window.getClassName());
                // A mapped window has nothing drawn yet (the Wine desktop takes seconds to paint): the startup screen
                // stays until a window gets content (or the startup watchdog gives up).
                if (!winStarted[0]) preloaderDialog.setStatus(getString(shortcut != null ? R.string.waiting_for_render : R.string.waiting_for_container_render));
                assignTaskAffinity(window);
            }

            @Override
            public void onModifyWindowProperty(Window window, Property property) {
                String name = (property != null) ? property.nameAsString() : "";
                Log.d("XServerDisplayActivity", "onModifyWindowProperty: Changed property " + name + " for window " + window.id);
                changeFrameRatingVisibility(window, property);
            }    

            @Override
            public void onDestroyWindow(Window window) {
                Log.d("XServerDisplayActivity", "onDestroyWindow: Destroying window " + window.getClassName());
                changeFrameRatingVisibility(window, null);
            }
        });

        if (!midiSoundFont.equals("")) {
            InputStream in = null;
            InputStream finalIn = in;
            MidiManager.OnMidiLoadedCallback callback = new MidiManager.OnMidiLoadedCallback() {
                @Override
                public void onSuccess(SF2Soundbank soundbank) {
                    midiHandler = new MidiHandler();
                    midiHandler.setSoundBank(soundbank);
                    midiHandler.start();
                }

                @Override
                public void onFailed(Exception e) {
                    try {
                        finalIn.close();
                    } catch (Exception e2) {}
                }
            };
            try {
                if (midiSoundFont.equals(MidiManager.DEFAULT_SF2_FILE)) {
                    in = getAssets().open(MidiManager.SF2_ASSETS_DIR + "/" + midiSoundFont);
                    MidiManager.load(in, callback);
                } else
                    MidiManager.load(new File(MidiManager.getSoundFontDir(this), midiSoundFont), callback);
            } catch (Exception e) {}
        }

        // Check if a profile is defined by the shortcut
        String controlsProfile = shortcut != null ? shortcut.getExtra("controlsProfile", "") : "";

        // Notification is handled in foreground service (EmulationService)

        Runnable runnable = () -> {
            setupUI();
            if (controlsProfile.isEmpty()) {
                // No profile defined, run the simulated dialog confirmation for input controls
                simulateConfirmInputControlsDialog();
            }
            Executors.newSingleThreadExecutor().execute(() -> {
                // As in Bannerlator: a previous session killed without onDestroy (recents swipe,
                // background kill, force-stop) leaves an orphan wineserver that still holds the
                // prefix; the next launch then sits on a dead session/black screen. Every wine
                // process found here is stale by construction (this is a fresh launch).
                sweepStaleWineProcesses();
                // The display driver belongs in the prefix BEFORE setupWineSystemFiles starts the
                // first wineserver, exactly as Bannerlator does it: a prefix left on "wayland" by
                // another build/container import must be healed to x11 or the guest never maps a
                // window on our X server.
                setWineDisplayDriver();
                setupWineSystemFiles();
                extractGraphicsDriverFiles();
                changeWineAudioDriver();
                // The X11 driver's modelist emulation is meaningless (and unwritable) on Wayland.
                applyWineModeEmulation();
                try {
                    setupXEnvironment();
                } catch (PackageManager.NameNotFoundException e) {
                    throw new RuntimeException(e);
                }
            });
        };

        if (xServer.screenInfo.height > xServer.screenInfo.width) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            configChangedCallback = runnable;
        } else
              runnable.run();
    }

    // Method to parse container_id from .desktop file
    private int parseContainerIdFromDesktopFile(File desktopFile) {
        int containerId = 0;
        if (desktopFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(desktopFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("container_id:")) {
                        containerId = Integer.parseInt(line.split(":")[1].trim());
                        break;
                    }
                }
            } catch (IOException | NumberFormatException e) {
                Log.e("XServerDisplayActivity", "错误 parsing container_id from .desktop file", e);
            }
        }
        return containerId;
    }

    private boolean parseBoolean(String value) {
        // Return true for "true", "1", "yes" (case-insensitive)
        if ("true".equalsIgnoreCase(value) || "1".equals(value) || "yes".equalsIgnoreCase(value)) {
            return true;
        }
        // Return false for any other value, including "false", "0", "no"
        return false;
    }

    // Inside XServerDisplayActivity class
    private void handleCapturedPointer(MotionEvent event) {
        boolean handled = false;

        int actionButton = event.getActionButton();
        switch (event.getAction()) {
            case MotionEvent.ACTION_BUTTON_PRESS:
                if (actionButton == MotionEvent.BUTTON_PRIMARY) {
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.LEFTDOWN, 0, 0, 0);
                    else
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_LEFT);
                } else if (actionButton == MotionEvent.BUTTON_SECONDARY) {
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.RIGHTDOWN, 0, 0, 0);
                    else
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_RIGHT);
                } else if (actionButton == MotionEvent.BUTTON_TERTIARY) {
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.MIDDLEDOWN, 0, 0, 0);
                    else
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_MIDDLE); // Add this line for middle mouse button press
                }
                handled = true;
                break;
            case MotionEvent.ACTION_BUTTON_RELEASE:
                if (actionButton == MotionEvent.BUTTON_PRIMARY) {
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.LEFTUP, 0, 0, 0);
                    else
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_LEFT);
                } else if (actionButton == MotionEvent.BUTTON_SECONDARY) {
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.RIGHTUP, 0, 0, 0);
                    else
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_RIGHT);
                } else if (actionButton == MotionEvent.BUTTON_TERTIARY) {
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.MIDDLEUP, 0, 0, 0);
                    else
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_MIDDLE); // Add this line for middle mouse button release
                }
                handled = true;
                break;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_HOVER_MOVE:
                float[] transformedPoint = XForm.transformPoint(xform, event.getX(), event.getY());
                if (xServer.isRelativeMouseMovement())
                    xServer.getWinHandler().mouseEventMove((int)transformedPoint[0], (int)transformedPoint[1]);
                else
                    xServer.injectPointerMoveDelta((int)transformedPoint[0], (int)transformedPoint[1]);
                handled = true;
                break;
            case MotionEvent.ACTION_SCROLL:
                float scrollY = event.getAxisValue(MotionEvent.AXIS_VSCROLL);
                if (scrollY <= -1.0f) {
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.WHEEL, 0, 0, (int)scrollY * 270);
                    else {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_DOWN);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_DOWN);
                    }
                } else if (scrollY >= 1.0f) {
                    if (xServer.isRelativeMouseMovement())
                        xServer.getWinHandler().mouseEvent(MouseEventFlags.WHEEL, 0, 0,(int)scrollY * 270);
                    else {
                        xServer.injectPointerButtonPress(Pointer.Button.BUTTON_SCROLL_UP);
                        xServer.injectPointerButtonRelease(Pointer.Button.BUTTON_SCROLL_UP);
                    }
                }
                handled = true;
                break;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == MainActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            if (editInputControlsCallback != null) {
                editInputControlsCallback.run();
                editInputControlsCallback = null;
            }
        }
    }


    @Override
    public void onResume() {
        super.onResume();
        com.winlator.cmod.core.RefreshRateUtils.onActivityResumed(this);
        if (displayXView != null) displayXView.onResume();
        if (xServerView != null) xServerView.onResume();
        if (nativeX11View != null) nativeX11View.onResume();

        if (wakeLock != null && !wakeLock.isHeld()) wakeLock.acquire(1000 * 60 * 60 * 24);

        if (isGyroEnabled) registerGyroscope();

        startTime = System.currentTimeMillis();
        handler.postDelayed(savePlaytimeRunnable, SAVE_INTERVAL_MS);

        com.winlator.cmod.perf.PerformanceManager.onGameResume(this, com.winlator.cmod.xenvironment.components.GuestProgramLauncherComponent.getPid());
        com.winlator.cmod.inputcontrols.DirectGamepHidRumbleEngine usbRumble = com.winlator.cmod.inputcontrols.DirectGamepHidRumbleEngine.getInstance(this);
        if (!usbRumbleClaimed) {
            usbRumble.acquire();
            usbRumbleClaimed = true;
        } else {
            usbRumble.scanAndConnectGamepads();
        }
    }

    private boolean usbRumbleClaimed = false;

    @Override
    public void onPause() {
        super.onPause();
        if (displayXView != null) displayXView.onPause();
        if (xServerView != null) xServerView.onPause();
        if (nativeX11View != null) nativeX11View.onPause();

        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();

        unregisterGyroscope();

        savePlaytimeData();
        handler.removeCallbacks(savePlaytimeRunnable);

        com.winlator.cmod.perf.PerformanceManager.onGamePause(this);
    }


    private void savePlaytimeData() {
        long endTime = System.currentTimeMillis();
        long playtime = endTime - startTime;

        // Ensure that playtime is not negative
        if (playtime < 0) {
            playtime = 0;
        }

        SharedPreferences.Editor editor = playtimePrefs.edit();
        String playtimeKey = shortcutName + "_playtime";

        // Accumulate the playtime into totalPlaytime
        long totalPlaytime = playtimePrefs.getLong(playtimeKey, 0) + playtime;
        editor.putLong(playtimeKey, totalPlaytime);
        editor.apply();

        // Reset startTime to the current time for the next interval
        startTime = System.currentTimeMillis();
    }


    private void incrementPlayCount() {
        SharedPreferences.Editor editor = playtimePrefs.edit();
        String playCountKey = shortcutName + "_play_count";
        int playCount = playtimePrefs.getInt(playCountKey, 0) + 1;
        editor.putInt(playCountKey, playCount);
        editor.apply();
    }

    private void exit() {
        preloaderDialog.showOnUiThread(R.string.shutdown);
        com.winlator.cmod.core.ContainerLogger.detach();
        com.winlator.cmod.core.ContainerLogger.endSession("container exit");
        com.winlator.cmod.perf.PerformanceManager.onGameStop(this);
        Executors.newSingleThreadExecutor().execute(() -> {
            savePlaytimeData();
            handler.removeCallbacks(savePlaytimeRunnable);
            if (midiHandler != null) midiHandler.stop();
            if (environment != null) environment.stopEnvironmentComponents();
            if (winHandler != null) winHandler.stop();
            if (wineRequestHandler != null) wineRequestHandler.stop();

            /* Gracefully terminate all running wine processes */
            ProcessHelper.terminateAllWineProcesses();

            /* Wait until all processes have gracefully terminated, forcefully killing them only after a certain amount of time */
            long start = System.currentTimeMillis();
            while (!ProcessHelper.listRunningWineProcesses().isEmpty()) {
                long elapsed = System.currentTimeMillis() - start;
                if (elapsed >= 2000) {
                    ProcessHelper.killAllWineProcesses();
                    break;
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {}
            }

            runOnUiThread(() -> {
                // Hand the controller back to Android before the process restart, which may skip onDestroy.
                if (usbRumbleClaimed) {
                    usbRumbleClaimed = false;
                    com.winlator.cmod.inputcontrols.DirectGamepHidRumbleEngine.getInstance(this).releaseClaim();
                }
                preloaderDialog.closeOnUiThread();
                AppUtils.restartApplication(getApplicationContext());
            });
        });
    }

    @Override
    protected void onDestroy() {
        if (nativeGifCursor != null) {
            nativeGifCursor.stop();
            nativeGifCursor = null;
        }
        com.winlator.cmod.core.GifWallpaperEngine.stop();
        com.winlator.cmod.core.ContainerLogger.setForceEnabled(false);
        if (gifCursorEngine != null) gifCursorEngine.stop();
        // The busy flag is static: leaving it set would keep the next session's
        // pointer spinning until its own startup screen closes.
        com.winlator.cmod.xserver.GifCursorEngine.setForceBusy(false);

        com.winlator.cmod.core.ContainerLogger.detach();
        com.winlator.cmod.core.ContainerLogger.endSession("activity destroyed");

        if (usbRumbleClaimed) {
            usbRumbleClaimed = false;
            com.winlator.cmod.inputcontrols.DirectGamepHidRumbleEngine.getInstance(this).releaseClaim();
        }
        com.winlator.cmod.core.RefreshRateUtils.onActivityDestroyed(this);
        com.winlator.cmod.perf.PerformanceManager.onGameStop(this);
        if (displayXView != null) displayXView.onDestroy();
        if (xServerView != null) xServerView.onDestroy();
        if (nativeX11View != null) {
            nativeX11View.onDestroy();
            nativeX11View = null;
        }
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        if (hudDataSource != null) {
            hudDataSource.stop();
            hudDataSource = null;
        }
        try {
            unbindService(serviceConnection);
        } catch (Exception e) {}
        if (isFinishing()) {
            stopService(new Intent(this, EmulationService.class));
        }
        super.onDestroy();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (displayXView != null) displayXView.onPause();
        // Leaving the game screen without exiting the game (Home, recents, back to the menus) used to keep the
        // controller claimed, so neither WinMali's menus nor other apps could see it. onResume takes it back.
        if (usbRumbleClaimed) {
            usbRumbleClaimed = false;
            com.winlator.cmod.inputcontrols.DirectGamepHidRumbleEngine.getInstance(this).releaseClaim();
        }
        savePlaytimeData();
        handler.removeCallbacks(savePlaytimeRunnable);
        com.winlator.cmod.perf.PerformanceManager.onGamePause(this);
    }

    @Override
    public void onBackPressed() {
        if (inGameControlsEditor != null && inGameControlsEditor.isOpen()) {
            inGameControlsEditor.handleBack();
            return;
        }
        if (environment != null) {
            if (!drawerLayout.isDrawerOpen(GravityCompat.START)) {
                drawerLayout.openDrawer(GravityCompat.START);
            }
            else drawerLayout.closeDrawers();
        }
    }

    public float getRefreshRate() {
        return pickHighestRefreshRate();
    }

    /**
     * The panel's HIGHEST mode, not the rate the platform currently grants this window: the frame-gen
     * engine uses it as a headroom ceiling, and a 60 Hz answer on a 120 Hz panel would cap 2x to nothing.
     */
    private float currentDisplayRefreshHz() {
        float best = pickHighestRefreshRate();
        try {
            android.view.Display display = getWindowManager().getDefaultDisplay();
            if (display != null) best = Math.max(best, display.getRefreshRate());
        } catch (Throwable ignored) {}
        return best > 1f ? best : 60f;
    }

    public void updateFrameRating(Window window) {
        if (xServerView != null) return;
        if (frameRating != null && window != null && window.id != xServer.windowManager.rootWindow.id && window.getWidth() > 200 && window.getHeight() > 200) {
            lastDirectContentTimeNs = System.nanoTime();
            frameRating.onFrame();
        }
    }

    public DisplayXView getDisplayXView() {
        return displayXView;
    }

    @SuppressLint("SourceLockedOrientationActivity")
    @Override
    public boolean onNavigationItemSelected(@NonNull MenuItem item) {
        switch (item.getItemId()) {
            case R.id.main_menu_keyboard:
                AppUtils.showKeyboard(this);
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_input_controls:
                showInputControlsDialog();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_toggle_controls_mode:
                toggleControlsMode();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_mouse_settings:
                showMouseSettingsDialog();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_task_manager:
                new TaskManagerDialog(this).show();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_display_session:
                showDisplaySessionDialog();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_hud:
                showHUDConfigDialog();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_graphics_enhancements:
                if (xServer.isDisplayX()) {
                    AppUtils.showToast(this, "DisplayX 模式下画面特效与 APEX 插帧已禁用");
                } else {
                    new GraphicsEnhancementsDialog(this).show();
                }
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_performance:
                showPerformanceDialog();
                drawerLayout.closeDrawers();
                break;
            case R.id.main_menu_exit:
                drawerLayout.closeDrawers();
                exit();
                break;
        }
        return true;
    }

    private void showPerformanceDialog() {
        final ContentDialog dialog = new ContentDialog(this, R.layout.performance_dialog);
        dialog.setTitle(R.string.performance);
        dialog.setIcon(R.drawable.icon_cpu);

        final CheckBox cbGameModeSignal = dialog.findViewById(R.id.CBDialogGameModeSignal);
        final CheckBox cbThreadPriority = dialog.findViewById(R.id.CBDialogThreadPriority);
        final CheckBox cbBigCores = dialog.findViewById(R.id.CBDialogBigCores);
        final CheckBox cbSustainedPerf = dialog.findViewById(R.id.CBDialogSustainedPerf);
        final CheckBox cbSamsungBoost = dialog.findViewById(R.id.CBDialogSamsungBoost);
        final View llSamsungBoost = dialog.findViewById(R.id.LLDialogSamsungBoost);

        if (cbGameModeSignal != null) cbGameModeSignal.setChecked(preferences.getBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_GAME_MODE_SIGNAL, true));
        if (cbThreadPriority != null) cbThreadPriority.setChecked(preferences.getBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_THREAD_PRIORITY_BOOST, true));
        if (cbBigCores != null) cbBigCores.setChecked(preferences.getBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_PREFER_BIG_CORES, false));
        if (cbSustainedPerf != null) cbSustainedPerf.setChecked(preferences.getBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_SUSTAINED_PERFORMANCE, false));
        if (cbSamsungBoost != null) cbSamsungBoost.setChecked(preferences.getBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_SAMSUNG_PERF_BOOST, true));
        if (llSamsungBoost != null) {
            llSamsungBoost.setVisibility(com.winlator.cmod.perf.SamsungSPerfDriver.isSamsungDevice() ? View.VISIBLE : View.GONE);
        }

        dialog.setOnConfirmCallback(() -> {
            SharedPreferences.Editor editor = preferences.edit();
            if (cbGameModeSignal != null) editor.putBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_GAME_MODE_SIGNAL, cbGameModeSignal.isChecked());
            if (cbThreadPriority != null) editor.putBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_THREAD_PRIORITY_BOOST, cbThreadPriority.isChecked());
            if (cbBigCores != null) editor.putBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_PREFER_BIG_CORES, cbBigCores.isChecked());
            if (cbSustainedPerf != null) editor.putBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_SUSTAINED_PERFORMANCE, cbSustainedPerf.isChecked());
            if (cbSamsungBoost != null) editor.putBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_SAMSUNG_PERF_BOOST, cbSamsungBoost.isChecked());
            editor.apply();

            com.winlator.cmod.perf.PerformanceManager.applySettingsLive(this, preferences);
            AppUtils.showToast(this, "性能设置已应用");
        });

        dialog.show();
    }

    private void showHUDConfigDialog() {
        if (container == null || !container.isShowFPS()) {
            AppUtils.showToast(this, "请在容器设置中打开'显示 FPS'");
            return;
        }

        if (frameRating == null) {
            FrameLayout rootView = findViewById(R.id.FLXServerDisplay);
            hudDataSource = new HudDataSource(this);
            frameRating = new WinlatorHUD(this);
            frameRating.setDataSource(hudDataSource);
            frameRating.setWrapperName(graphicsDriver);
            frameRating.setDisplayDriver(hudDisplayDriverLabel(), nativeX11View != null);
            xServer.setWinlatorHUD(frameRating);
            rootView.addView(frameRating);
            if (nativeX11View != null) nativeX11View.setFrameRating(frameRating);

            if (environment != null) {
                RamBoosterComponent ramBoosterComponent = environment.getComponent(RamBoosterComponent.class);
                if (ramBoosterComponent != null) ramBoosterComponent.setHUD(frameRating);
            }
        }
        frameRating.enableByUser();

        final ContentDialog dialog = new ContentDialog(this, R.layout.hud_config_dialog);
        dialog.setTitle("HUD 设置");
        dialog.setIcon(R.drawable.ic_hud);

        CheckBox cbEnable = dialog.findViewById(R.id.CBHudEnable);
        CheckBox cbFps = dialog.findViewById(R.id.CBHudFPS);
        CheckBox cbGpu = dialog.findViewById(R.id.CBHudGPU);
        CheckBox cbCpu = dialog.findViewById(R.id.CBHudCPU);
        CheckBox cbRam = dialog.findViewById(R.id.CBHudRAM);
        CheckBox cbBatt = dialog.findViewById(R.id.CBHudBattery);
        CheckBox cbBattPct = dialog.findViewById(R.id.CBHudBatteryPct);
        CheckBox cbRend = dialog.findViewById(R.id.CBHudRenderer);
        CheckBox cbGraph = dialog.findViewById(R.id.CBHudGraph);
        CheckBox cbVert = dialog.findViewById(R.id.CBHudVertical);
        CheckBox cbBorder = dialog.findViewById(R.id.CBHudBorder);
        CheckBox cbCompact = dialog.findViewById(R.id.CBHudCompact);
        CheckBox cbWrapper = dialog.findViewById(R.id.CBHudWrapper);
        CheckBox cbLocked = dialog.findViewById(R.id.CBHudLocked);
        CheckBox cbCpuTemp = dialog.findViewById(R.id.CBHudCPUTemp);
        CheckBox cbLows = dialog.findViewById(R.id.CBHudLows);
        SeekBar sbAlpha = dialog.findViewById(R.id.SBHudAlpha);
        SeekBar sbScale = dialog.findViewById(R.id.SBHudScale);
        TextView tvAlpha = dialog.findViewById(R.id.TVHudAlpha);
        TextView tvScale = dialog.findViewById(R.id.TVHudScale);
        Spinner spPreset = dialog.findViewById(R.id.SPHudPreset);

        frameRating.syncCheckboxes(cbFps, cbGpu, cbCpu, cbBatt, cbGraph, cbRend, cbRam, cbBattPct, cbBorder, cbCompact, cbWrapper, cbLocked, cbCpuTemp, cbLows);
        cbEnable.setChecked(frameRating.isUserEnabled());
        cbVert.setChecked(frameRating.isVertical());

        int initialAlpha = (int)(frameRating.getHudAlpha() * 100);
        sbAlpha.setProgress(initialAlpha);
        tvAlpha.setText(initialAlpha + "%");

        float initialScaleValue = frameRating.getHudScale();
        sbScale.setProgress((int)((initialScaleValue - 0.5f) / 1.5f * 100));
        tvScale.setText(String.format(Locale.US, "%.1fx", initialScaleValue));

        String[] presets = {"Custom", "Top Left", "Top Center", "Top Right", "Middle Left", "Center", "Middle Right", "Bottom Left", "Bottom Center", "Bottom Right"};
        int popupBgRes = isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background;
        spPreset.setPopupBackgroundResource(popupBgRes);
        spPreset.setAdapter(createThemedSpinnerAdapter(this, presets, isDarkMode));
        int initialPreset = frameRating.getPositionPreset();
        spPreset.setSelection(initialPreset >= 0 ? initialPreset + 1 : 0);

        Spinner spStyle = dialog.findViewById(R.id.SPHudStyle);
        if (spStyle != null) {
            String[] styles = {"Classic (Multi-Color)", "Classic Monochrome", "Modular Glass Tiles", "Adaptive (Theme Dynamic)", "Glass (WinMali Default)"};
            spStyle.setPopupBackgroundResource(popupBgRes);
            spStyle.setAdapter(createThemedSpinnerAdapter(this, styles, isDarkMode));
            spStyle.setSelection(Math.min(WinlatorHUD.STYLE_GLASS, frameRating.getHudStyle()));
            spStyle.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                    frameRating.setHudStyle(position);
                }
                @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
            });
        }

        cbEnable.setOnCheckedChangeListener((v, isChecked) -> {
            if (isChecked) frameRating.enableByUser();
            else frameRating.disableByUser();
            if (container != null && container.isShowFPS() != isChecked) {
                container.setShowFPS(isChecked);
                container.saveData();
            }
        });

        cbFps.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(0, isChecked));
        cbGpu.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(2, isChecked));
        cbCpu.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(3, isChecked));
        cbBatt.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(4, isChecked));
        cbGraph.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(5, isChecked));
        cbRend.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(6, isChecked));
        cbRam.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(7, isChecked));
        cbBattPct.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(8, isChecked));
        cbBorder.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(10, isChecked));
        cbCompact.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(11, isChecked));
        cbWrapper.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(12, isChecked));
        cbLocked.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(13, isChecked));
        cbCpuTemp.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(14, isChecked));
        cbLows.setOnCheckedChangeListener((v, isChecked) -> frameRating.toggleElement(15, isChecked));
        cbVert.setOnCheckedChangeListener((v, isChecked) -> frameRating.setVertical(isChecked));

        sbAlpha.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) frameRating.setHudAlpha(progress / 100f);
                tvAlpha.setText(progress + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        sbScale.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float scale = 0.5f + (progress / 100f) * 1.5f;
                if (fromUser) frameRating.setHudScale(scale);
                tvScale.setText(String.format(Locale.US, "%.1fx", scale));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        spPreset.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (position > 0) frameRating.setPositionPreset(position - 1);
                else frameRating.clearPositionPreset();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });

        dialog.findViewById(R.id.BTHudReset).setOnClickListener(v -> {
            frameRating.forceReset();
            
            // Re-sync UI after a short delay to ensure forceReset's posted runnable has executed
            v.postDelayed(() -> {
                frameRating.syncCheckboxes(cbFps, cbGpu, cbCpu, cbBatt, cbGraph, cbRend, cbRam, cbBattPct, cbBorder, cbCompact, cbWrapper, cbLocked, cbCpuTemp, cbLows);
                cbEnable.setChecked(true);
                cbVert.setChecked(false);
                if (spStyle != null) spStyle.setSelection(WinlatorHUD.STYLE_GLASS);
                
                int alphaVal = (int)(frameRating.getHudAlpha() * 100);
                sbAlpha.setProgress(alphaVal);
                tvAlpha.setText(alphaVal + "%");

                float scaleValue = frameRating.getHudScale();
                sbScale.setProgress((int)((scaleValue - 0.5f) / 1.5f * 100));
                tvScale.setText(String.format(Locale.US, "%.1fx", scaleValue));
                
                spPreset.setSelection(WinlatorHUD.PRESET_TOP_RIGHT + 1);
            }, 50);
        });

        dialog.setOnConfirmCallback(null);
        dialog.show();
    }

    private void showVibrationDialog() {
        if (winHandler == null) return;

        Context context = this;
        int maxControllers = winHandler.getMaxControllers();
        boolean[] checkedItems = new boolean[maxControllers];
        String[] items = new String[maxControllers];

        for (int i = 0; i < maxControllers; i++) {
            items[i] = getString(R.string.vibration_slot, i + 1);
            checkedItems[i] = winHandler.isVibrationEnabledForSlot(i);
        }

        new androidx.appcompat.app.AlertDialog.Builder(context)
                .setTitle(R.string.vibration)
                .setMultiChoiceItems(items, checkedItems, (dialog, which, isChecked) -> {
                    winHandler.setVibrationEnabledForSlot(which, isChecked);
                })
                .setPositiveButton(R.string.ok, null)
                .show();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        if (hasFocus && cursorLock)
            touchpadView.requestPointerCapture();
        else if (!hasFocus)
            touchpadView.releasePointerCapture();
    }

    /**
     * From Bannerlator: write this session's display driver into the prefix registry BEFORE the
     * first wineserver starts, and undo a foreign desktop seeding. This build only has the X
     * server (Wayland was removed in REMAKE-RC9), so "wayland" in Software\Wine\Drivers (left
     * by another build, an imported container or a community config) is a session that never
     * maps a window on our X server: self-heal it to x11 on every launch.
     */
    private void setWineDisplayDriver() {
        File userRegFile = new File(imageFs.getRootDir(), ImageFs.WINEPREFIX + "/user.reg");
        try (WineRegistryEditor reg = new WineRegistryEditor(userRegFile)) {
            String cur = reg.getStringValue("Software\\Wine\\Drivers", "Graphics", "");
            if (!"x11".equals(cur)) {
                reg.setStringValue("Software\\Wine\\Drivers", "Graphics", "x11");
                Log.i("XServerDisplayActivity", "display driver: "
                        + (cur.isEmpty() ? "(unset)" : cur) + " -> x11");
            }
            if ("shell".equals(reg.getStringValue("Software\\Wine\\Explorer", "Desktop", ""))) {
                reg.removeValue("Software\\Wine\\Explorer", "Desktop");
                reg.removeValue("Software\\Wine\\Explorer\\Desktops", "shell");
                Log.i("XServerDisplayActivity", "display driver: dropped Wayland's Explorer desktop seeding");
            }
        } catch (Exception e) {
            Log.w("XServerDisplayActivity", "setWineDisplayDriver failed", e);
        }
    }

    private void sweepStaleWineProcesses() {
        Log.d("XServerDisplayActivity", "Sweeping stale wine processes from previous session");
        ProcessHelper.terminateAllWineProcessesAndWait(1500, true);
    }

    // private void extractInputDLLs() {
    //     String inputAsset = "input_dlls.tzst";
    //     File wineFolder = new File(imageFs.getWinePath() + "/lib/wine/");
    //     boolean success = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, inputAsset, wineFolder);
    //     if (!success)
    //         Log.d("XServerDisplayActivity", "Failed to extract input dlls");
    // }

    private void setupWineSystemFiles() {
        // The container's system32/syswow64 are a COPY of the layer's builtin PEs taken at creation.
        // Pointing the container at another layer (newly installed Proton 10/11, an updated layer, or a
        // community config import) leaves those copies behind: Wine's loader/shell from one build and the
        // layer's unixlibs from another is exactly a black screen with no error. Refresh them once per
        // layer, before anything else touches the prefix.
        refreshWineLayerIfChanged();
        Log.i("XServerDisplayActivity", "wine layer: " + container.getWineVersion()
                + " path=" + (wineInfo != null ? wineInfo.path : "?")
                + " arm64ec=" + (wineInfo != null && wineInfo.isArm64EC())
                + " emulator=" + container.getEmulator()
                + " fexcore=" + container.getFEXCoreVersion()
                + " dxwrapper=" + dxwrapper);
        try {
            File loader = wineInfo != null && wineInfo.path != null
                    ? WineInfo.wineLoader(new File(wineInfo.path)) : null;
            Log.i("XServerDisplayActivity", "wine loader: " + (loader == null ? "MISSING (bin/wine)"
                    : loader + " -> " + loader.getCanonicalPath() + " exists=" + loader.isFile()));
        } catch (Throwable t) {
            Log.w("XServerDisplayActivity", "wine loader unresolved", t);
        }

        String appVersion = String.valueOf(AppUtils.getVersionCode(this));
        String imgVersion = String.valueOf(imageFs.getVersion());
        boolean containerDataChanged = false;

        if (!container.getExtra("appVersion").equals(appVersion) || !container.getExtra("imgVersion").equals(imgVersion)) {
            applyGeneralPatches(container);
            container.putExtra("appVersion", appVersion);
            container.putExtra("imgVersion", imgVersion);
            containerDataChanged = true;
        }

        String dxwrapper = this.dxwrapper;

        if (dxwrapper.contains("dxvk")) {
            String dxvkWrapper = "dxvk-" + dxwrapperConfig.get("version");
            String vkd3dWrapper = "vkd3d-" + dxwrapperConfig.get("vkd3dVersion");
            String ddrawrapper = dxwrapperConfig.get("ddrawrapper");
            // The trailing field marks how it was applied: containers that saved a downloaded VKD3D/DXVK before
            // installed ones were found (it was silently skipped) apply it again once.
            dxwrapper = dxvkWrapper + ";" + vkd3dWrapper + ";" + ddrawrapper + ";2";
        }

        if (!dxwrapper.equals(container.getExtra("dxwrapper"))) {
            extractDXWrapperFiles(dxwrapper);
            container.putExtra("dxwrapper", dxwrapper);
            containerDataChanged = true;
        }

        String wincomponents = shortcut != null ? shortcut.getExtra("wincomponents", container.getWinComponents()) : container.getWinComponents();
        if (!wincomponents.equals(container.getExtra("wincomponents"))) {
            extractWinComponentFiles();
            container.putExtra("wincomponents", wincomponents);
            containerDataChanged = true;
        }

        // Switching the container to another Wine/Proton layer (9 -> Proton 11) leaves the
        // previous build's builtins in drive_c\windows; the new layer then runs old PEs against
        // its own unixlibs and the desktop never paints. refreshWineLayerIfChanged() refreshes
        // them and drops the prefix stamp, and the launcher then runs a real "wineboot -u".
        String desktopTheme = container.getDesktopTheme();
        // Rewrite wallpaper.bmp / the registry on EVERY launch, not only when the theme string
        // changes: a replaced GIF/PNG would otherwise keep whatever bitmap was converted last time
        // (which is exactly "the GIF is not rendered correctly").
        try {
            WineThemeManager.apply(this, new WineThemeManager.ThemeInfo(desktopTheme), xServer.screenInfo);
        } catch (Throwable t) {
            Log.w("XServerDisplayActivity", "desktop theme apply failed", t);
        }
        if (!(desktopTheme+","+xServer.screenInfo).equals(container.getExtra("desktopTheme"))) {
            container.putExtra("desktopTheme", desktopTheme+","+xServer.screenInfo);
            containerDataChanged = true;
        }

        // Decode the GIF wallpaper into alternating BMP frames; the Wine helper picks them up.
        com.winlator.cmod.core.GifWallpaperEngine.start(this, xServer.screenInfo);

        WineStartMenuCreator.create(this, container);
        WineUtils.createDosdevicesSymlinks(container);

        // Ship the current in-container file manager (wfm.exe) and winhandler.exe from the APK into this
        // container's drive_c\windows on every launch, so an app update delivers them to EVERY existing
        // container without an imagefs reinstall or a new container. Version-gated + best-effort.
        // A Proton 11 prefixPack carries neither file, and the shell line starts "winhandler.exe wfm.exe":
        // without them the desktop process has no shell and the session shows a black screen with no error.
        stageBundledFileManager();
        stageBundledWinHandler();
        // Animated GIF wallpaper helper (x86_64 PE, no console). Harmless when the wallpaper
        // is static: it only waits for a manifest that GifWallpaperEngine never writes.
        stageBundledWindowsExe("wallpaper_anim.exe", ".wallpaper_anim_version", "2");
        // Official 1.2.1: winebus without hidraw. With hidraw on, the virtual pad also gets a HID device
        // object, and wfm.exe enumerating devices spins on it forever on x86_64 Wine.
        WineUtils.setWinebusOptions(container);
        // Configure Wine joystick registry keys based on Automated Emulation Mode
        UnifiedInputState.EmulationMode mode = container.getEmulationMode();
        if (shortcut != null) {
            String extra = shortcut.getExtra("emulationMode");
            if (!extra.isEmpty()) {
                try {
                    mode = UnifiedInputState.EmulationMode.valueOf(extra);
                } catch (IllegalArgumentException e) {
                    mode = UnifiedInputState.EmulationMode.GAME_CONTROLLER;
                }
            }
        }

        // Automated Logic: Single "Game Controller" mode handles everything.
        // We enable DInput support but REMOVE registry overrides (Exclusive OFF).
        // Software Exclusivity in WinHandler now handles "Double Input" prevention.
        // This makes AC 1, 2, and 3 work while keeping modern games conflict-free.
        boolean isControllerMode = (mode == UnifiedInputState.EmulationMode.GAME_CONTROLLER);
        
        WineUtils.setJoystickRegistryKeys(container, isControllerMode, false);

        if (shortcut != null)
            startupSelection = shortcut.getExtra("startupSelection", String.valueOf(container.getStartupSelection()));
        else
            startupSelection = String.valueOf(container.getStartupSelection());

        // Applied on EVERY launch, not only when the value changed: a wineboot -u (layer change,
        // Proton prefix update, a re-imported prefix) rebuilds the service keys with Wine's
        // defaults, and the old "applied once" extra then kept the launcher from ever writing
        // the selected set again — which is how "essential/aggressive" silently stopped working
        // for Wine and Proton prefixes. The registry edit is idempotent and runs before
        // wineserver starts, so this is safe to repeat.
        // A wineserver left behind by a killed session (crash, swipe-away) keeps the registry in
        // memory and ignores this file edit - and overwrites it on exit. End it first.
        try {
            if (!ProcessHelper.listRunningWineProcesses().isEmpty()) {
                Log.w(TAG, "stray wine processes from a previous session (" +
                        ProcessHelper.describeRunningWineProcesses() + ") - ending them before the registry edit");
                ProcessHelper.terminateAllWineProcessesAndWait(5000, true);
            }
        } catch (Throwable t) { Log.w(TAG, "could not end stray wine processes", t); }
        WineUtils.changeServicesStatus(container, startupSelection);
        if (!startupSelection.equals(container.getExtra("startupSelection"))) {
            container.putExtra("startupSelection", startupSelection);
            containerDataChanged = true;
        }
        if (containerDataChanged) container.saveData();
    }

    /**
     * Bring a container's copied builtin PEs in line with the layer it now runs, once per layer.
     * Only files still carrying winebuild's builtin marker are replaced, so DXVK/VKD3D, FEXCore,
     * winhandler and game files survive untouched.
     */
    private void refreshWineLayerIfChanged() {
        if (container == null || wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return;
        File layerDir = new File(wineInfo.path);
        File wineInf = new File(layerDir, "share/wine/wine.inf");
        if (!wineInf.isFile()) return;
        String wanted = container.getWineVersion() + "|" + wineInf.lastModified();
        if (wanted.equals(container.getExtra("wineLayerStamp"))) return;

        int refreshed = ContainerManager.refreshCommonDlls(layerDir, wineInfo.isArm64EC(), container.getRootDir());
        if (refreshed <= 0) {
            // Nothing to copy: not this kind of layer (bundled imagefs wine, or an incomplete install).
            // Leave the stamp unset so a later launch retries once the layer is complete.
            Log.w("XServerDisplayActivity", "wine layer refresh produced no files for " + wineInfo.path);
            return;
        }
        // The prefix belongs to a different wine.inf now; Wine's own update must run before the session
        // (updatePrefixBeforeSession does that, and a "disable" stamp from an old pattern would skip it).
        File stamp = new File(container.getRootDir(), ".wine/.update-timestamp");
        if (stamp.isFile()) stamp.delete();
        container.putExtra("wineLayerStamp", wanted);
        container.saveData();
        Log.i("XServerDisplayActivity", "wine layer changed -> " + wanted
                + " (arm64ec=" + wineInfo.isArm64EC() + "), builtin PEs refreshed: " + refreshed);
    }

    // Gladio OpenGL stack files (container rootDir/usr/lib). Removing these guarantees
    // that no Gladio libGL/libGLX remains when the Zink driver takes over.
    private static final String[] GLADIO_GL_FILES = {
            "libGL.so.1.7.0", "libGL.so.1", "libGL.so", "libGLX.so.0", "libGLX.so"
    };

    // Legacy Mesa Zink stack files (container rootDir/usr/lib), the "three-piece" set:
    // libGL.so.1.5.0 + libglapi.so.0.0.0 + the libGLX alias of the same Mesa build, with their
    // link names. Deleting these restores a clean Gladio-only OpenGL environment.
    private static final String[] ZINK_GL_FILES = {
            "libGL.so.1.5.0", "libGL.so.1", "libGL.so",
            "libGLX.so.0.0.0", "libGLX.so.0", "libGLX.so",
            "libglapi.so.0.0.0", "libglapi.so.0", "libglapi.so"
    };

    private void removeGladioOpenGL(File libDir) {
        for (String name : GLADIO_GL_FILES) {
            File f = new File(libDir, name);
            if (f.exists() || isSymlink(f)) {
                if (!f.delete()) {
                    try { java.nio.file.Files.deleteIfExists(f.toPath()); } catch (Exception ignored) {}
                }
            }
        }
    }

    private void removeZinkOpenGL(File rootDir) {
        File libDir = new File(rootDir, "usr/lib");
        for (String name : ZINK_GL_FILES) {
            File f = new File(libDir, name);
            if (f.exists() || isSymlink(f)) {
                if (!f.delete()) {
                    try { java.nio.file.Files.deleteIfExists(f.toPath()); } catch (Exception ignored) {}
                }
            }
        }
    }

    /**
     * Deploys the native Gladio GL stack and points the imagefs GL/GLX names at it. The OpenGL
     * backend is chosen in the graphics settings, independently of the graphics driver and of the
     * display renderer (EGL, Vulkan, DisplayX).
     */
    /**
     * Gladio deployment, verbatim from upstream WinlatorMali (GunaCharanTeja / zenithblue-oss,
     * extractGraphicsDriverFiles): the user's copy from Manage Graphics Drivers is unpacked on
     * every launch; otherwise the bundled archive on a container's first boot or when the library
     * is missing; the GL/GLX names always point at libGL.so.1.7.0 (FileUtils.symlink replaces
     * whatever Zink left under those names).
     */
    /**
     * Gladio, upstream WinlatorMali logic (GunaCharanTeja / zenithblue-oss): the package is
     * unpacked into the rootfs on every launch - the user's copy from Manage Graphics Drivers
     * when present, else the bundled archive - and the GL/GLX names point at libGL.so.1.7.0
     * (FileUtils.symlink replaces whatever another stack left under those names). Nothing else.
     */
    private void deployGladioOpenGL(File rootDir) {
        File libDir = new File(rootDir, "usr/lib");
        File gladioLib = new File(libDir, "libGL.so.1.7.0");
        String gladioAsset = "graphics_driver/gladio-" + DefaultVersion.GLADIO + ".tzst";
        File internalGladio = new File(getFilesDir(), gladioAsset);
        boolean ok;
        String source;
        if (internalGladio.exists()) {
            source = "internal(user) " + internalGladio.length() + "B";
            ok = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, internalGladio, rootDir);
        } else {
            source = "asset " + gladioAsset;
            ok = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, gladioAsset, rootDir);
        }
        FileUtils.symlink("libGL.so.1.7.0", new File(libDir, "libGL.so.1").getAbsolutePath());
        FileUtils.symlink("libGL.so.1.7.0", new File(libDir, "libGL.so").getAbsolutePath());
        FileUtils.symlink("libGL.so.1.7.0", new File(libDir, "libGLX.so.0").getAbsolutePath());
        FileUtils.symlink("libGL.so.1.7.0", new File(libDir, "libGLX.so").getAbsolutePath());
        StringBuilder links = new StringBuilder();
        for (String n : new String[]{"libGL.so.1", "libGL.so", "libGLX.so.0", "libGLX.so"}) {
            File f = new File(libDir, n);
            String t;
            try { t = java.nio.file.Files.readSymbolicLink(f.toPath()).toString(); } catch (Exception e) { t = f.isFile() ? "file(" + f.length() + ")" : "MISSING"; }
            links.append(n).append("->").append(t).append(' ');
        }
        Log.i("OpenGLBackend", "gladio source=" + source + " unpacked=" + ok + " lib=" + gladioLib.isFile() + " size=" + gladioLib.length()
                + " links=" + links + " nativeX11=" + nativeX11Mode);
        if (!gladioLib.isFile()) Log.e("OpenGLBackend", "GLADIO NOT DEPLOYED: " + gladioLib + " missing (source " + source + ")");
    }

    private static void deleteQuietly(File f) {
        if (f == null) return;
        try {
            if (java.nio.file.Files.isSymbolicLink(f.toPath())) java.nio.file.Files.deleteIfExists(f.toPath());
            else if (f.exists() && !f.delete()) java.nio.file.Files.deleteIfExists(f.toPath());
        } catch (Exception ignored) {}
    }

    private static long glVersion(String name) {
        // "libGL.so.1.7.0" -> 1_07_00 so that 1.7.0 > 1.2.0 and 1.10.0 > 1.9.0
        String[] parts = name.replace("libGL.so.", "").split("\\.");
        long v = 0;
        for (String p : parts) { try { v = v * 1000 + Integer.parseInt(p); } catch (Exception ignored) { break; } }
        return v;
    }

    /**
     * Extract an archive into the container root only when its identity changed since the last
     * launch: an app update (the version code), an updated internal copy (size/time), or a
     * different archive for the same slot. Re-unpacking the driver/zink/BCN payloads on every start
     * was most of the wait before the X screen appeared. A missing required file forces the
     * extraction again, so a partial install cannot hide behind the stamp.
     */
    /**
     * Driver archives come from different hands: some carry usr/lib + usr/share/vulkan/icd.d,
     * some are flat (libvulkan_*.so and the ICD json at the archive root) or use lib/, lib64/,
     * panvk/. The guest loader only looks in usr/lib (LD_LIBRARY_PATH) and the one ICD file we
     * point VK_ICD_FILENAMES at, so anything else is moved there and the manifest is rewritten
     * to the library that actually exists. Returns false when no Vulkan library is present.
     */
    private boolean normalizeVulkanDriverLayout(File rootDir, String icdName) {
        File libDir = new File(rootDir, "usr/lib");
        File icdDir = new File(rootDir, "usr/share/vulkan/icd.d");
        if (!libDir.isDirectory() && !libDir.mkdirs()) return false;
        if (!icdDir.isDirectory() && !icdDir.mkdirs()) return false;
        File mainLib = null;
        // Bounded walk: a misplaced payload sits at the archive root or one or two levels down;
        // never descend into the Wine prefix / system trees.
        final java.util.Set<String> skip = new java.util.HashSet<>(java.util.Arrays.asList(
                "home", "tmp", "proc", "sys", "dev", "etc", "var", "boot", "root", "opt", "bin", "sbin", "libexec", "run"));
        java.util.Deque<File> stack = new java.util.ArrayDeque<>();
        java.util.Deque<Integer> depths = new java.util.ArrayDeque<>();
        stack.push(rootDir); depths.push(0);
        int visited = 0;
        while (!stack.isEmpty() && visited < 20000) {
            File dir = stack.pop(); int depth = depths.pop();
            File[] children = dir.listFiles();
            if (children == null) continue;
            for (File f : children) {
                if (++visited > 20000) break;
                String n = f.getName();
                if (f.isDirectory()) {
                    if (depth < 3 && !f.equals(libDir) && !skip.contains(n) && !n.startsWith(".") && !isPathInside(f, libDir)) {
                        stack.push(f); depths.push(depth + 1);
                    }
                } else if (n.startsWith("libvulkan") && n.endsWith(".so") && !isPathInside(dir, libDir)) {
                    File target = new File(libDir, n);
                    if (moveFile(f, target)) {
                        Log.i("GraphicsDriverExtraction", "driver layout: moved " + f.getAbsolutePath() + " -> " + target.getAbsolutePath());
                    }
                } else if ((n.contains("icd") || n.startsWith("panvk_") || n.startsWith("wrapper_")) && n.endsWith(".json") && !isPathInside(dir, icdDir)) {
                    File target = new File(icdDir, n);
                    if (moveFile(f, target)) {
                        Log.i("GraphicsDriverExtraction", "driver layout: moved manifest " + f.getAbsolutePath() + " -> " + target.getAbsolutePath());
                    }
                }
            }
        }
        File[] libs = libDir.listFiles((d, n) -> n.startsWith("libvulkan") && n.endsWith(".so") && n.contains("panfrost"));
        File[] anyLibs = libDir.listFiles((d, n) -> n.startsWith("libvulkan") && n.endsWith(".so"));
        mainLib = (libs != null && libs.length > 0) ? libs[0] : (anyLibs != null && anyLibs.length > 0 ? anyLibs[0] : null);
        if (mainLib == null) return false;
        File icdFile = new File(icdDir, icdName);
        if (!icdFile.isFile()) {
            File[] jsons = icdDir.listFiles((d, n) -> n.endsWith(".json"));
            if (jsons != null && jsons.length > 0) {
                if (jsons[0].renameTo(icdFile))
                    Log.i("GraphicsDriverExtraction", "driver layout: manifest " + jsons[0].getName() + " renamed to " + icdName);
            }
        }
        if (icdFile.isFile()) {
            try {
                String content = com.winlator.cmod.core.FileUtils.readString(icdFile);
                org.json.JSONObject obj = new org.json.JSONObject(content == null ? "{}" : content);
                org.json.JSONObject icd = obj.optJSONObject("ICD");
                String libraryPath = icd == null ? null : icd.optString("library_path", null);
                File referenced = null;
                if (libraryPath != null && !libraryPath.isEmpty()) {
                    File byName = new File(libDir, new File(libraryPath).getName());
                    referenced = libraryPath.startsWith("/") ? new File(rootDir, libraryPath) : byName;
                    if (!referenced.isFile()) referenced = byName.isFile() ? byName : null;
                }
                if (referenced == null && icd != null) {
                    icd.put("library_path", mainLib.getName());
                    com.winlator.cmod.core.FileUtils.writeString(icdFile, obj.toString(4));
                    Log.i("GraphicsDriverExtraction", "driver layout: manifest library_path -> " + mainLib.getName()
                            + " (was " + libraryPath + ")");
                }
            } catch (Exception e) {
                Log.w("GraphicsDriverExtraction", "driver layout: manifest check failed: " + e.getMessage());
            }
        }
        return true;
    }

    private static boolean moveFile(File from, File to) {
        if (from.renameTo(to)) return true;
        if (com.winlator.cmod.core.FileUtils.copy(from, to)) { from.delete(); return true; }
        return false;
    }

    private static boolean isPathInside(File child, File parent) {
        String c;
        try { c = child.getCanonicalPath() + "/"; } catch (Exception e) { return false; }
        String p;
        try { p = parent.getCanonicalPath() + "/"; } catch (Exception e) { return false; }
        return c.startsWith(p);
    }

    /**
     * Unpacks the selected driver package into the rootfs on every container start and reports
     * exactly what came out: source (user copy or bundled asset), number of files, the Vulkan
     * libraries / manifests, and whether the driver's main library is in place afterwards.
     */
    private boolean deployDriverPackage(String assetName, File internal, File rootDir, String icdName, String requiredLib) {
        File stampsDir = new File(rootDir, ".install_stamps");
        File oldStamp = new File(stampsDir, "driver_" + assetName.replace('/', '_'));
        if (oldStamp.isFile()) oldStamp.delete();
        final int[] counter = {0};
        final java.util.List<String> libs = new java.util.ArrayList<>();
        final com.winlator.cmod.core.OnExtractFileListener listener = (file, size) -> {
            if (file.getName().startsWith("._") || file.getName().equals(".DS_Store")) return null;
            counter[0]++;
            String n = file.getName();
            if (n.startsWith("libvulkan") || n.endsWith(".json") || n.endsWith(".so")) libs.add(n + "(" + size + ")");
            return file;
        };
        boolean ok = false;
        String source;
        if (internal != null && internal.isFile()) {
            source = "internal(user) " + internal.getName() + " " + internal.length() + "B";
            ok = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, internal, rootDir, listener);
            if (!ok) {
                Log.e("GraphicsDriverExtraction", "user copy " + internal + " is not a tar.zst archive (or is damaged): " + describeArchive(internal));
                counter[0] = 0; libs.clear();
            }
        } else source = null;
        if (!ok) {
            source = "asset " + assetName;
            ok = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, assetName, rootDir, listener);
            if (!ok) Log.e("GraphicsDriverExtraction", "bundled asset " + assetName + " failed to unpack");
        }
        File lib = new File(rootDir, requiredLib);
        Log.i("GraphicsDriverExtraction", "driver package " + assetName + " source=" + source + " unpacked=" + ok
                + " files=" + counter[0] + " libs=" + libs + " -> " + requiredLib + " present=" + lib.isFile()
                + " size=" + lib.length() + " icd=" + new File(rootDir, "usr/share/vulkan/icd.d/" + icdName).isFile());
        if (!lib.isFile())
            Log.e("GraphicsDriverExtraction", "DRIVER NOT DEPLOYED: " + requiredLib + " missing under " + rootDir);
        return ok && lib.isFile();
    }

    private static String describeArchive(File f) {
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
            byte[] head = new byte[8];
            int n = in.read(head);
            StringBuilder sb = new StringBuilder("head=");
            for (int i = 0; i < n; i++) sb.append(String.format("%02x ", head[i]));
            sb.append("size=").append(f.length());
            return sb.toString();
        } catch (Exception e) {
            return "unreadable: " + e.getMessage();
        }
    }

    private static String streamDigest(java.io.InputStream in) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[1 << 16];
            for (int r; (r = in.read(buf)) > 0; ) md.update(buf, 0, r);
            StringBuilder sb = new StringBuilder(16);
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.substring(0, 16);
        } catch (Exception e) {
            return "0";
        } finally {
            try { in.close(); } catch (Exception ignored) {}
        }
    }

    private static String streamDigest(File file) {
        try { return streamDigest(new java.io.FileInputStream(file)); }
        catch (Exception e) { return "0"; }
    }

    private String assetDigest(String assetName) {
        try { return streamDigest(getAssets().open(assetName)); }
        catch (Exception e) { return "0"; }
    }

    /** Uncompressed length of an asset (0 when unknown); part of the install stamp identity. */
    private long assetLength(String assetName) {
        try (android.content.res.AssetFileDescriptor afd = getAssets().openFd(assetName)) {
            return afd.getLength();
        } catch (Exception compressed) {
            long n = 0;
            try (java.io.InputStream in = getAssets().open(assetName)) {
                byte[] buf = new byte[1 << 16];
                for (int r; (r = in.read(buf)) > 0; ) n += r;
            } catch (Exception ignored) { return 0; }
            return n;
        }
    }

    private boolean extractArchiveOnce(String tag, String assetName, File internal, boolean assetFirst,
                                       File rootDir, String requiredPath, OnExtractFileListener listener) {
        File stampsDir = new File(rootDir, ".install_stamps");
        if (!stampsDir.isDirectory() && !stampsDir.mkdirs()) return false;
        File stampFile = new File(stampsDir, tag);
        boolean useAsset = assetFirst || internal == null || !internal.exists();
        // Identity = content digest, so ANY replaced archive (bundled one in a newer APK, or the
        // copy the user installed through Manage Graphics Drivers) is unpacked again.
        String identity = useAsset
                ? "asset:" + AppUtils.getVersionCode(this) + ":" + assetName + ":" + assetDigest(assetName)
                : "file:" + internal.getAbsolutePath() + ":" + streamDigest(internal);
        boolean required = requiredPath == null || new File(rootDir, requiredPath).exists();
        if (required && stampFile.isFile()) {
            String previous = FileUtils.readString(stampFile);
            if (previous != null && identity.equals(previous.trim())) return true;
        }
        boolean ok = useAsset
                ? TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, assetName, rootDir, listener)
                : TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, internal, rootDir, listener);
        if (!ok && useAsset && internal != null && internal.exists()) {
            // An asset-only archive that fails to unpack: the internal copy is the fallback (the
            // wrapper-panvk overlay has always preferred the APK build and fallen back to it).
            ok = TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, internal, rootDir, listener);
            identity = "file:" + internal.getAbsolutePath() + ":" + internal.length() + ":" + internal.lastModified();
        }
        if (ok) FileUtils.writeString(stampFile, identity);
        return ok;
    }

    /**
     * Deploys the legacy Mesa Zink "three-piece" stack for every graphics driver: the monolithic
     * libGL.so.1.5.0 (zink built in), libglapi.so.0.0.0 and a libGLX alias of the same build, plus
     * the usual link names. Used whenever the graphics settings select Zink (Gladio off).
     */
    private void deployLegacyZink(File rootDir) {
        File libDir = new File(rootDir, "usr/lib");
        removeGladioOpenGL(libDir);
        // Drop the Mesa-EGL package an earlier build may have left behind (it is no longer used).
        File legacyMesaZink = new File(libDir, "mesa-zink");
        if (legacyMesaZink.isDirectory()) FileUtils.delete(legacyMesaZink);
        // A copy updated from Manage Graphics Drivers wins; otherwise the APK build is redeployed
        // when its stamp is missing (app update or partial install), not on every launch.
        File internal = new File(getFilesDir(), "graphics_driver/zink.tzst");
        extractArchiveOnce("zink", "graphics_driver/zink.tzst", internal, false, rootDir,
                "usr/lib/libGL.so.1.5.0", null);
        FileUtils.symlink("libGL.so.1.5.0", new File(libDir, "libGL.so.1").getAbsolutePath());
        FileUtils.symlink("libGL.so.1.5.0", new File(libDir, "libGL.so").getAbsolutePath());
        // The third piece: Mesa's GLX entry library, the same monolithic build.
        FileUtils.symlink("libGL.so.1.5.0", new File(libDir, "libGLX.so.0.0.0").getAbsolutePath());
        FileUtils.symlink("libGLX.so.0.0.0", new File(libDir, "libGLX.so.0").getAbsolutePath());
        FileUtils.symlink("libGLX.so.0.0.0", new File(libDir, "libGLX.so").getAbsolutePath());
        FileUtils.symlink("libglapi.so.0.0.0", new File(libDir, "libglapi.so.0").getAbsolutePath());
        FileUtils.symlink("libglapi.so.0.0.0", new File(libDir, "libglapi.so").getAbsolutePath());
    }

    /** Zink environment shared by wrapper/PanVK drivers (GLX path, no Mesa EGL). */
    private void applyZinkEnv(File rootDir) {
        // Mesa gets a real absolute path: "/home/xuser/.cache/mesa" is the path INSIDE the imagefs,
        // not one the Android process can create, so Mesa failed with
        // "Failed to create /home for shader cache (Read-only file system)---disabling"
        // and every launch recompiled its shaders.
        File mesaCacheDir = new File(rootDir, ImageFs.CACHE_PATH + "/mesa");
        if (!mesaCacheDir.exists()) mesaCacheDir.mkdirs();
        String mesaCache = mesaCacheDir.getAbsolutePath();
        envVars.put("GALLIUM_DRIVER", "zink");
        envVars.put("MESA_LOADER_DRIVER_OVERRIDE", "zink");
        envVars.put("ZINK_DESCRIPTORS", "lazy");
        envVars.put("MESA_NO_ERROR", "1");
        envVars.put("MESA_GLSL_CACHE_DIR", mesaCache);
        envVars.put("MESA_SHADER_CACHE_DIR", mesaCache);
        envVars.put("MESA_GLSL_CACHE_MAX_SIZE", "1G");
        envVars.put("MESA_SHADER_CACHE_MAX_SIZE", "1G");
        envVars.put("MESA_GLSL_CACHE_DISABLE", "false");
    }

    private static boolean isSymlink(File f) {
        try {
            return java.nio.file.Files.isSymbolicLink(f.toPath());
        } catch (Exception e) {
            return false;
        }
    }

    private void setupXEnvironment() throws PackageManager.NameNotFoundException {

        // Wine's Schannel verifies TLS through GnuTLS, whose trust-store path is baked into the shipped
        // libgnutls.so at build time. In this imagefs that path still names the upstream package
        // (/data/data/com.winlator/...), which does not exist for this applicationId, so GnuTLS loaded zero
        // anchors and every HTTPS request made by the Windows side failed verification. Steam fetches app
        // details/store data over Schannel, which is why the Big Picture game page spun forever. Repointing the
        // string at a path under our own files dir is a same-length, in-place patch of the library.
        com.winlator.cmod.core.WineTlsTrustFix.apply(this);

        // Set environment variables
        envVars.put("LC_ALL", lc_all);
        envVars.put("WINEPREFIX", imageFs.wineprefix);

        // WinlatorMali (and its Proton 11 sessions) force GLX: winex11's EGL window surfaces are
        // rejected by this Gladio X server (BadWindow right after MapWindow) and explorer drops
        // the desktop window, which is the "running process, black screen, no window" failure.
        com.winlator.cmod.core.ContainerLogger.note("display=" + displayDriver
                + " GL=" + (isSelectedWineEglSurfaceCapable() ? "Gladio-GLX (Wine 10+ EGL surfaces off)" : "Gladio"));

        // The Wine debug switch and the full-log capture were removed; an old preference
        // value must not keep piping a debug log on every launch.
        boolean enableWineDebug = false;
        String wineDebugChannels = preferences.getString("wine_debug_channels", SettingsFragment.DEFAULT_WINE_DEBUG_CHANNELS);
        boolean containerLog = com.winlator.cmod.core.ContainerLogger.isEnabled(this);
        if (containerLog) {
            // Container graphics log on: keep every channel's error class plus
            // the full dxgi/d3d11/d3d12/vkd3d stacks so key failure points of
            // the graphics pipeline land in the log.
            envVars.put("WINEDEBUG", com.winlator.cmod.core.ContainerLogger.wineDebugChannelsForLog(
                    enableWineDebug && !wineDebugChannels.isEmpty() ? wineDebugChannels : null));
            if (com.winlator.cmod.core.ContainerLogger.isPanVKDriver(graphicsDriver)) {
                envVars.put("MESA_DEBUG", "1");
                envVars.put("BIFROST_MESA_DEBUG", "dbg");
            }
        }
        else {
            String channels = enableWineDebug && !wineDebugChannels.isEmpty()
                    ? "+" + wineDebugChannels.replace(",", ",+")
                    : null;
            envVars.put("WINEDEBUG", channels != null ? channels : "-all");
        }

        // Mesa verbosity hint. NOTE: this is a Mesa-side variable, so it is only
        // injected when a Mesa component is actually in play (zink GL stack or the
        // panvk+wrapper driver). The native Gladio engine is not Mesa and reads no
        // such variable: under Gladio the environment stays completely free of
        // Mesa/zink variables.
        boolean mesaStackInUse = "1".equals(graphicsDriverConfig.get("useZink"))
                || graphicsDriver.equalsIgnoreCase("panvk+wrapper");
        if (mesaStackInUse) {
            envVars.put("MESA_LOG_LEVEL", containerLog ? "warning" : "error");
        }

        // Clear any temporary directory
        String rootPath = imageFs.getRootDir().getPath();
        FileUtils.clear(imageFs.getTmpDir());

        // wine logs "Failed to open /etc/machine-id" on every boot when the image
        // lacks one. Generate a stable random machine-id (32 hex, no dashes) once
        // per container so the message disappears and UUID-based APIs behave.
        File machineIdFile = new File(imageFs.getRootDir(), "/etc/machine-id");
        if (!machineIdFile.exists()) {
            try {
                File etcDir = machineIdFile.getParentFile();
                if (etcDir != null && !etcDir.isDirectory()) etcDir.mkdirs();
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(machineIdFile)) {
                    out.write((java.util.UUID.randomUUID().toString().replace("-", "") + "\n").getBytes());
                }
            } catch (Exception ignored) {}
        }


        guestProgramLauncherComponent = new GuestProgramLauncherComponent(
                contentsManager,
                contentsManager.getProfileByEntryName(container.getWineVersion()),
                shortcut
        );

        // Additional container checks and environment configuration
        if (container != null) {
            if (Byte.parseByte(startupSelection) == Container.STARTUP_SELECTION_AGGRESSIVE) {
                // winHandler.killProcess("services.exe"); 
            }
            guestProgramLauncherComponent.setContainer(this.container);
            guestProgramLauncherComponent.setWineInfo(this.wineInfo);

            // explorer's virtual desktop hosts the shell (desktop + taskbar). The Wayland path
            // keeps /desktop= on purpose: the compositor draws the desktop surface plus the real
            // Windows windows on top of it.
            String guestExecutable = "wine explorer /desktop=shell," + xServer.screenInfo + " " + getWineStartCommand();

            guestProgramLauncherComponent.setGuestExecutable(guestExecutable);

            envVars.putAll(container.getEnvVars());

            if (shortcut != null) {
                envVars.putAll(shortcut.getExtra("envVars"));
                // Real-Steam direct-exe mode (imported non-Steam titles): a raw value, so a
                // path with spaces survives; envVars= itself is space-separated.
                String directExe = shortcut.getExtra("directExe");
                if (!directExe.isEmpty()) envVars.put("WN_STEAM_DIRECT_EXE", directExe);
            }

            // Container/shortcut env may override WINEDEBUG; the graphics log
            // needs its channels, so re-apply after the merge.
            if (containerLog) {
                String channels = com.winlator.cmod.core.ContainerLogger.wineDebugChannelsForLog(
                        enableWineDebug && !wineDebugChannels.isEmpty() ? wineDebugChannels : null);
                // Proton 10/11 either maps a window or dies silently before one exists. winex11
                // is the class that says which of the two happened (driver load, visual, X errors).
                if (wineInfo != null && wineInfo.version != null
                        && (wineInfo.version.startsWith("10") || wineInfo.version.startsWith("11")
                            || wineInfo.version.startsWith("12"))
                        && !channels.contains("winex11")) {
                    channels = channels + ",+winex11";
                }
                envVars.put("WINEDEBUG", channels);
            }

            if (!envVars.has("WINEESYNC")) {
                envVars.put("WINEESYNC", "1");
            }

            ArrayList<String> bindingPaths = new ArrayList<>();
            for (String[] drive : container.drivesIterator()) {
                bindingPaths.add(drive[1]);
            }

            guestProgramLauncherComponent.setBindingPaths(bindingPaths.toArray(new String[0]));

            guestProgramLauncherComponent.setBox64Preset(
                    shortcut != null
                            ? shortcut.getExtra("box64Preset", container.getBox64Preset())
                            : container.getBox64Preset()
            );

            guestProgramLauncherComponent.setFEXCorePreset(
                    shortcut != null
                            ? shortcut.getExtra("fexcorePreset", container.getFEXCorePreset())
                            : container.getFEXCorePreset()
            );
        }

        // Merge overrideEnvVars if present
        if (overrideEnvVars != null) {
            envVars.putAll(overrideEnvVars);
            overrideEnvVars.clear(); // Clear overrideEnvVars as per smali logic
        }

        // Create our overall XEnvironment with various components
        environment = new XEnvironment(this, imageFs);
        if (emulationService != null) emulationService.setEnvironment(environment);
        environment.addComponent(
                new SysVSharedMemoryComponent(
                        xServer,
                        UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.SYSVSHM_SERVER_PATH)
                )
        );
        if (nativeX11Mode) {
            // One display :0 owner: the native X++ session owns the socket directory.
            envVars.put("WINLATOR_NATIVE_X11", "1");
            environment.addComponent(
                    new com.winlator.cmod.xenvironment.components.NativeX11Component(nativeX11View)
            );
        }
        else {
            environment.addComponent(
                    new XServerComponent(
                            xServer,
                            UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.XSERVER_PATH)
                    )
            );
        }

        // Audio driver logic
        boolean isPulseAudio = audioDriver.contains("pulse");
        boolean isPulseAudioGN = audioDriver.contains("gn") || audioDriver.contains("gamenative");
        if (audioDriver.equals("alsa")) {
            envVars.put("ANDROID_ALSA_SERVER", rootPath + UnixSocketConfig.ALSA_SERVER_PATH);
            envVars.put("ANDROID_ASERVER_USE_SHM", "true");
            environment.addComponent(
                    new ALSAServerComponent(
                            UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.ALSA_SERVER_PATH)
                    )
            );
        } else if (isPulseAudio) {
            envVars.put("PULSE_SERVER", rootPath + UnixSocketConfig.PULSE_SERVER_PATH);
            environment.addComponent(
                    new PulseAudioComponent(
                            UnixSocketConfig.createSocket(rootPath, UnixSocketConfig.PULSE_SERVER_PATH),
                            isPulseAudioGN
                    )
            );
        }

        // Pass final envVars to the launcher
        guestProgramLauncherComponent.setEnvVars(envVars);
        guestProgramLauncherComponent.setTerminationCallback((status) -> exit());

        // Add the launcher to our environment
        environment.addComponent(guestProgramLauncherComponent);
        RamBoosterComponent ramBoosterComponent = new RamBoosterComponent(container, shortcut);
        environment.addComponent(ramBoosterComponent);
        environment.addComponent(new NetworkInfoUpdateComponent(container));

        if (frameRating != null) {
            ramBoosterComponent.setHUD(frameRating);
        }

        // Initialize fake input for controller emulation - MUST be before Wine starts! Deleting old ones should also be done here ofc.
        // Initialize fake input for controller emulation - MUST be before Wine starts!
        File devInputDir = new File(imageFs.getRootDir(), "dev/input");
        if (devInputDir.exists() || devInputDir.mkdirs()) {
             // Cleanup moved to onCreate
        }

        // Start all environment components (XServer, Audio, Wine, etc.)
        // Per-container graphics log: truncate the previous session log and
        // capture the guest stderr (dxgi/d3d11/vulkan/mesa/panvk key points).
        com.winlator.cmod.core.ContainerLogger.startSession(this,
                container != null ? container.getName() : null, graphicsDriver, dxwrapper,
                envVars.get("WINEDEBUG"));
        com.winlator.cmod.core.ContainerLogger.note("layer=" + (container != null ? container.getWineVersion() : "?")
                + " path=" + (wineInfo != null ? wineInfo.path : "?")
                + " arm64ec=" + (wineInfo != null && wineInfo.isArm64EC())
                + " emulator=" + (container != null ? container.getEmulator() : "?")
                + " fexcore=" + (container != null ? container.getFEXCoreVersion() : "?")
                + " graphics=" + graphicsDriver + " dxwrapper=" + dxwrapper
                + " debug=" + envVars.get("WINEDEBUG"));
        com.winlator.cmod.core.ContainerLogger.attach();

        environment.startEnvironmentComponents();

        com.winlator.cmod.perf.PerformanceManager.onGameStart(this, com.winlator.cmod.xenvironment.components.GuestProgramLauncherComponent.getPid(), preferences);

        // Start the WinHandler (writes events to the file)
        winHandler.start();

        if (wineRequestHandler != null) wineRequestHandler.start();

        // Startup watchdog: the startup screen closes when a window draws; this only uncovers a session that never
        // draws. A first boot sets up the Wine prefix for half a minute or more, so the delay follows that case
        // instead of firing at a fixed 60 s.
        handler.postDelayed(() -> {
            if (!isFinishing() && !isDestroyed() && preloaderDialog.isShowing()) {
                Log.d("XServerDisplayActivity", "startup screen closed by watchdog");
                if (xServerView != null) xServerView.setCursorVisible(true);
                else if (nativeX11View != null) nativeX11View.setCursorVisible(true);
                preloaderDialog.closeOnUiThread();
                // No wine process at all means the session never drew and never will: show the
                // reason instead of a silent black screen (Proton 10/11 layer failures used to
                // look exactly like this — empty process list, no error anywhere).
                if (com.winlator.cmod.core.ProcessHelper.listRunningWineProcesses().isEmpty()) {
                    showStartupFailureDiagnostics();
                }
            }
        }, 60000);

        // Reset dxwrapper config
        dxwrapperConfig = null;
        
    }

    // Version markers for the Windows-side helpers shipped under app/src/main/assets and staged into
    // every container's drive_c\windows on launch. Bump a value whenever its asset is replaced, so a
    // fresh APK restages the file into containers that already exist.
    //
    // 1.2.1: the container pattern's wfm.exe hangs on x86_64 Wine (it loops in NtQueryDirectoryObject,
    // wfm + wineserver at 100%, File Manager never opens). Bannerlator's newer wfm.exe replaces it and
    // imports libcdio.dll for ISO/CD support - without that DLL Wine refuses to load the exe
    // ("status c0000135") and the desktop dies the moment the File Manager starts.
    // winhandler.exe is Bannerlator's build with its two ShowWindow(hwnd, SW_RESTORE) calls in
    // bringToFront changed to SW_SHOW: a maximized window is no longer un-maximized when the app
    // brings it to the front (that restore shrank a 0x0 window back to 0x0, leaving the session
    // waiting on an invisible window: black screen).
    private static final String BUNDLED_LIBC_DIO_VERSION = "banner-1";
    // Both from Waim908/wfm 1.5-3.0 (the latest release): the aarch64 build for arm64ec
    // containers, the regular x86_64 build otherwise. Distinct markers mean switching a
    // container between architectures always restages.
    private static final String BUNDLED_WFM_VERSION = "waim908-1.5-3.0";
    private static final String BUNDLED_WFM_ARM64EC_VERSION = "waim908-1.5-3.0-aarch64";
    private static final String BUNDLED_WINHANDLER_VERSION = "banner-1-no-unmaximize";

    private void stageBundledFileManager() {
        // Version-gated and byte-compared on every launch: existing containers are upgraded from the
        // old pattern's wfm.exe, and re-extracting the pattern cannot silently put the hanging build
        // back under an up-to-date marker.
        boolean arm64ec = wineInfo != null && wineInfo.isArm64EC();
        // libcdio.dll is an x86_64 PE: only the x86_64 container can load it.
        if (!arm64ec) stageBundledWindowsExe("libcdio.dll", ".libcdio_version", BUNDLED_LIBC_DIO_VERSION);
        // Both builds install as C:\windows\wfm.exe (that is what the Wine shell runs); the marker
        // and the asset differ so switching architectures restages the right one.
        if (arm64ec) {
            stageBundledWindowsExe("wfm-aarch64.exe", "wfm.exe", ".wfm_version", BUNDLED_WFM_ARM64EC_VERSION);
        } else {
            stageBundledWindowsExe("wfm.exe", ".wfm_version", BUNDLED_WFM_VERSION);
        }
    }

    private void stageBundledWinHandler() {
        stageBundledWindowsExe("winhandler.exe", ".winhandler_version", BUNDLED_WINHANDLER_VERSION);
    }

    // Copy assets/<exeName> into this container's drive_c\windows. A tiny marker file beside the exe
    // records the staged version; we only rewrite when it's missing or doesn't match, so the
    // steady-state launch does no work. Best-effort: any failure is logged and the launch continues on
    // whatever copy the container already had. Runs on the background launch worker
    // (setupWineSystemFiles), so the copy is off the UI thread.
    private void stageBundledWindowsExe(String exeName, String markerName, String version) {
        stageBundledWindowsExe(exeName, exeName, markerName, version);
    }

    private void stageBundledWindowsExe(String assetName, String exeName, String markerName, String version) {
        try {
            // The launching container's own drive_c\windows - /home/xuser resolves here through the
            // xuser symlink at launch, so this is exactly the C:\windows the guest reads the exe from.
            File windowsDir = new File(container.getRootDir(), ".wine/drive_c/windows");
            if (!windowsDir.isDirectory() && !windowsDir.mkdirs()) {
                Log.w("XServerDisplayActivity", "stageBundledWindowsExe: windows dir unavailable: " + windowsDir);
                return;
            }
            File exeFile = new File(windowsDir, exeName);
            File marker = new File(windowsDir, markerName);

            java.io.ByteArrayOutputStream bundledBytes = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = getAssets().open(assetName)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) bundledBytes.write(buf, 0, n);
            }
            byte[] bundled = bundledBytes.toByteArray();

            // The marker alone is not enough: re-extracting the container pattern over drive_c\windows
            // can put an older copy back under an up-to-date marker. So the exe's bytes are compared
            // with the bundled ones too (61 KB and 300 KB, on the launch worker).
            boolean upToDate = exeFile.isFile() && marker.isFile()
                    && version.equals(FileUtils.readString(marker).trim())
                    && exeFile.length() == bundled.length
                    && java.util.Arrays.equals(java.nio.file.Files.readAllBytes(exeFile.toPath()), bundled);
            if (upToDate) return;

            // Copy to a temp sibling then rename, so a crash mid-copy can't leave a truncated exe
            // that the guest would then try to run.
            File tmp = new File(windowsDir, exeName + ".tmp");
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) {
                out.write(bundled);
            }
            if (!tmp.isFile() || tmp.length() == 0) {
                Log.w("XServerDisplayActivity", "stageBundledWindowsExe: staged " + exeName + " empty, skipping");
                tmp.delete();
                return;
            }
            // renameTo won't overwrite on some Android fs layers - clear the old exe first.
            if (exeFile.exists()) exeFile.delete();
            if (!tmp.renameTo(exeFile)) {
                Log.w("XServerDisplayActivity", "stageBundledWindowsExe: rename into place failed for " + exeName);
                tmp.delete();
                return;
            }
            exeFile.setReadable(true, false);
            exeFile.setExecutable(true, false);
            FileUtils.writeString(marker, version);
            Log.i("XServerDisplayActivity", "Staged bundled " + exeName + " " + version + " -> " + exeFile);
        } catch (Exception e) {
            Log.w("XServerDisplayActivity", "stageBundledWindowsExe(" + exeName + ") failed (continuing launch)", e);
        }
    }

    /**
     * One line per fact that decides whether a Wine/Proton layer can boot at all. This is what
     * turns "black screen with an empty process list" into a readable cause in the container log:
     * the layer's loader, its unixlibs (FEX arm64ec layers need libwow64fex.so next to ntdll.so)
     * and the prefix's install state.
     */
    private void logWineLayerDiagnostics() {
        try {
            StringBuilder sb = new StringBuilder("wine layer: ");
            sb.append(wineInfo.identifier()).append(" path=").append(wineInfo.path)
              .append(" arm64ec=").append(wineInfo.isArm64EC());
            if (wineInfo.path != null && !wineInfo.path.isEmpty()) {
                File layer = new File(wineInfo.path);
                File loader = com.winlator.cmod.core.WineInfo.wineLoader(layer);
                sb.append(" loader=").append(loader != null ? loader.getName() : "MISSING");
                File ntdll = new File(layer, "lib/wine/aarch64-unix/ntdll.so");
                File wow64fex = new File(layer, "lib/wine/aarch64-unix/libwow64fex.so");
                sb.append(" ntdll.so=").append(ntdll.isFile()).append(" layerFex=").append(wow64fex.isFile());
                File imageFex = new File(imageFs.getLibDir(), "wine/aarch64-unix/libwow64fex.so");
                sb.append(" imageFex=").append(imageFex.isFile());
                File wineInf = new File(layer, "share/wine/wine.inf");
                sb.append(" wine.inf=").append(wineInf.isFile());
            }
            File stamp = new File(container.getRootDir(), ".wine/.update-timestamp");
            sb.append(" prefixStamp=").append(stamp.isFile() ? FileUtils.readString(stamp).trim() : "none");
            Log.i("XServerDisplayActivity", sb.toString());
            com.winlator.cmod.core.ContainerLogger.note(sb.toString());
        } catch (Throwable t) {
            Log.w("XServerDisplayActivity", "layer diagnostics failed", t);
        }
    }

    /**
     * The startup watchdog found no wine process and no picture: tell the user what layer was
     * tried and what wine itself said, instead of leaving a black screen with an empty process
     * list and no error (the Proton 10/11 failure mode).
     */
    private void showStartupFailureDiagnostics() {
        try {
            String tail = com.winlator.cmod.core.ProcessHelper.recentGuestOutput(40);
            String layer = wineInfo != null
                    ? wineInfo.identifier() + "\n" + wineInfo.path : "（未知）";
            String msg = "Wine 进程未运行，本次启动没有产生任何画面。\n\n当前层：" + layer
                    + "\n\n常见原因：\n"
                    + "· Proton 10/11 arm64ec 层需要 FEX unixlib（本版本会自动补全；若仍失败，请在容器设置把 FEXCore 改为 2609-unix-unixlib）\n"
                    + "· 层的 bin/wine 符号链接损坏或文件缺失（重新安装该组件）\n"
                    + "· 容器 prefix 损坏（可尝试新建容器）\n\n"
                    + (tail.isEmpty() ? "（wine 没有输出任何日志）" : "Wine 输出（末 40 行）：\n" + tail);
            new android.app.AlertDialog.Builder(this)
                    .setTitle("启动失败诊断")
                    .setMessage(msg)
                    .setPositiveButton("确定", null)
                    .show();
        } catch (Throwable t) {
            Log.w("XServerDisplayActivity", "startup diagnostics failed", t);
        }
    }

    /**
     * Fullscreen mode + screen alignment from the container/shortcut extras (1.2.1 feature).
     * Older containers only have the boolean fullscreenStretched: that maps to STRETCH.
     */
    private void applySavedScreenMode() {
        if (xServerView == null) return;
        int mode = Container.FULLSCREEN_FIT;
        String modeExtra = shortcut != null ? shortcut.getExtra("fullscreenMode") : "";
        if (modeExtra.isEmpty() && container != null) modeExtra = container.getExtra("fullscreenMode");
        if (!modeExtra.isEmpty()) {
            try { mode = Integer.parseInt(modeExtra); } catch (NumberFormatException ignored) {}
        }
        else {
            boolean stretch = shortcut != null
                    ? "1".equals(shortcut.getExtra("fullscreenStretched"))
                    : (container != null && container.isFullscreenStretched());
            mode = stretch ? Container.FULLSCREEN_STRETCH : Container.FULLSCREEN_FIT;
        }
        int alignment = Container.ALIGN_CENTER;
        String alignExtra = shortcut != null ? shortcut.getExtra("screenAlignment") : "";
        if (alignExtra.isEmpty() && container != null) alignExtra = container.getExtra("screenAlignment");
        if (!alignExtra.isEmpty()) {
            try { alignment = Integer.parseInt(alignExtra); } catch (NumberFormatException ignored) {}
        }
        if (xServerView != null) {
            xServerView.setFullscreenMode(mode);
            xServerView.setScreenAlignment(alignment);
        }
        else if (nativeX11View != null) {
            boolean stretch = mode == Container.FULLSCREEN_STRETCH;
            if (nativeX11View.isFullscreen() != stretch) nativeX11View.toggleFullscreen();
        }
    }

    private void createWrapperScript(String path, String content) {
        File scriptFile = new File(path);
        FileUtils.writeString(scriptFile, content);
        scriptFile.setExecutable(true);
    }

    /** X++ surface: one native X server owns composition for EGL, Vulkan and DisplayX. */
    private void setupNativeX11(FrameLayout rootView) {
        EnvVars nativeStartupVars = new EnvVars();
        if (container != null) nativeStartupVars.putAll(container.getEnvVars());
        if (shortcut != null) nativeStartupVars.putAll(shortcut.getExtra("envVars"));
        String nativeValidation = nativeStartupVars.get("WINLATOR_VULKAN_VALIDATION");
        boolean validationEnabled = "1".equals(nativeValidation)
                || "true".equalsIgnoreCase(nativeValidation)
                || "yes".equalsIgnoreCase(nativeValidation);

        boolean useDisplayX = "displayx".equalsIgnoreCase(rendererMethod);
        boolean useEGL = "egl".equalsIgnoreCase(rendererMethod);
        int backend = useDisplayX ? 2 : useEGL ? 1 : 0;
        // Ludashi's WFG engine runs inside the Vulkan renderer context. With the frame
        // generation switch on, every X++ renderer choice therefore presents through that
        // backend, which is what makes WFG behave the same for EGL / Vulkan / DisplayX.
        com.winlator.cmod.renderer.PostProcessing xppPost =
                new com.winlator.cmod.renderer.PostProcessing(getSavedPostProcessing());
        // EGL renderer choice: the session stays on EGL and WFG is hidden (it lives in the Vulkan
        // context and cannot be presented through the EGL path). Vulkan / DisplayX keep the
        // "every renderer presents the same WFG result" rule below.
        if (xppPost.frameGen && !useEGL) backend = 0;

        String driverId = getRendererSetting("rendererDriverId", container.getRendererDriverId());
        String driverPath = "", libraryName = "";
        if (!useEGL && !useDisplayX && driverId != null && !driverId.isEmpty()
                && !"system".equalsIgnoreCase(driverId)) {
            com.winlator.cmod.contents.AdrenotoolsManager manager =
                    new com.winlator.cmod.contents.AdrenotoolsManager(this);
            driverPath = getFilesDir().getAbsolutePath() + "/contents/adrenotools/" + driverId + "/";
            if (manager.isFromResources(driverId) && !new File(driverPath).isDirectory())
                manager.extractDriverFromResources(driverId);
            libraryName = manager.getLibraryName(driverId);
            if (libraryName.isEmpty()) {
                Log.w("LudashiX11", "Selected renderer driver is unavailable: " + driverId);
                driverPath = "";
            }
        }

        String presentMode = useDisplayX
                ? getRendererSetting("displayXPresentMode", container.getDisplayXPresentMode())
                : getRendererSetting("rendererPresentMode", container.getRendererPresentMode());
        int present = useDisplayX && "auto".equals(presentMode) ? 1 : toVkPresentMode(presentMode);
        boolean swapRB = "1".equals(getRendererSetting("rendererSwapRB",
                container.getRendererSwapRB() ? "1" : "0"));
        int displayXFlags = ("1".equals(getRendererSetting("trueDisplayX", container.getTrueDisplayX() ? "1" : "0")) ? 1 : 0)
                | ("1".equals(getRendererSetting("displayXPerformanceMode", container.getDisplayXPerformanceMode() ? "1" : "0")) ? 2 : 0)
                | ("1".equals(getRendererSetting("displayXPresentAtRefreshRate", container.getDisplayXPresentAtRefreshRate() ? "1" : "0")) ? 4 : 0);

        nativeX11View = new com.winlator.cmod.widget.NativeX11View(this, xServer, validationEnabled,
                driverPath, libraryName, AppUtils.getNativeLibDir(this),
                present, swapRB, backend, displayXFlags);
        nativeX11View.setCursorVisible(true);
        // X++ owns the cursor in C++: drive the same GIF pack through the native cursor
        // override (readback for shape classification + per-frame ARGB push).
        nativeGifCursor = new com.winlator.cmod.xserver.NativeGifCursor(nativeX11View, this);
        nativeGifCursor.start();
        nativeX11View.setFilterMode(parseIntSafe(getRendererSetting("rendererFilterMode",
                String.valueOf(container.getRendererFilterMode())), 0));
        // The saved limiter must exist before frame generation arms: applyNativeFgFpsCap honours a
        // user limit instead of overriding it, exactly like the Java renderer path does.
        if (xppPost.fpsLimit > 0) {
            xServer.setFpsLimit(xppPost.fpsLimit);
            nativeX11View.setFpsLimit(xppPost.fpsLimit);
        }
        if (xppPost.frameGen) applyNativeFrameGeneration(true, "wfg", getFrameGenMultiplier());
        if (shortcut != null) nativeX11View.setUnviewableWMClasses("explorer.exe");
        final com.winlator.cmod.widget.NativeX11View view = nativeX11View;
        view.setReadyCallback(() -> {
            if (preloaderDialog != null) preloaderDialog.closeOnUiThread();
            // X++ never runs the Java X server's "desktop has painted" listener, so the animated
            // GIF wallpaper helper (wallpaper_anim.exe, driven by GifWallpaperEngine's manifest)
            // was never started on this path. The first presented frame is the desktop: start it
            // here, exactly like the X11 path does once explorer has painted.
            if (guestProgramLauncherComponent != null) guestProgramLauncherComponent.startWallpaperAnimator();
            com.winlator.cmod.xserver.GifCursorEngine.setForceBusy(false);
        });
        xServer.setXServerView(nativeX11View);
        rootView.addView(nativeX11View);
    }

    /** True when this session runs the native X++ display server. */
    public boolean isNativeX11Session() { return nativeX11Mode; }
    /** True for an X++ session on the EGL renderer, where WFG is hidden. */
    public boolean isXppEglSession() {
        return nativeX11Mode && nativeX11View != null && nativeX11View.isEGLBackend();
    }

    private static int parseIntSafe(String value, int fallback) {
        try {
            return Integer.parseInt(value);
        }
        catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void setupUI() {
        FrameLayout rootView = findViewById(R.id.FLXServerDisplay);
        if (nativeX11Mode) {
            setupNativeX11(rootView);
        } else if (xServer.isDisplayX()) {
            displayXView = new DisplayXView(this, xServer);
            displayXView.setCursorVisible(false);
            if (shortcut != null) {
                displayXView.setUnviewableWMClass("explorer.exe");
            }
            xServer.setDisplayXView(displayXView);
            rootView.addView(displayXView);
        } else if (xServer.isVulkanCompositor()) {
            // Vulkan host renderer (Winlator Mali+ integration): the scene is composited on the
            // GPU by renderer/vulkan/VulkanRenderer + cpp/winlator/VulkanRendererContext, with the
            // upscaler / post-FX chain and LSFG / Win-FG frame generation inside the render pass.
            // Replaces the old offscreen VulkanCompositor -> EGL presenter path.
            xServerView = new XServerView(this, xServer, true);
            xServerView.setCursorVisible(false);
            if (shortcut != null) {
                xServerView.setUnviewableWMClass("explorer.exe");
            }
            xServerView.initVulkanRenderer(preferences.getBoolean("vulkan_native_rendering", false));
            configureVulkanRenderer();
            xServerView.setPostProcessing(getSavedPostProcessing());
            com.winlator.cmod.renderer.PostProcessing vkSavedSettings =
                    new com.winlator.cmod.renderer.PostProcessing(getSavedPostProcessing());
            if (vkSavedSettings.fpsLimit > 0)
                xServer.setFpsLimit(vkSavedSettings.fpsLimit);
            if (xServerView.getVulkanRenderer() != null)
                xServerView.getVulkanRenderer().setFpsLimit(vkSavedSettings.fpsLimit);
            com.winlator.cmod.core.RefreshRateUtils.setFrameCadence(this, vkSavedSettings.displayCadence());
            xServer.setRenderer(xServerView);
            rootView.addView(xServerView);
        } else {
            xServerView = new XServerView(this, xServer);
            xServerView.setCursorVisible(false);
            if (shortcut != null) {
                xServerView.setUnviewableWMClass("explorer.exe");
            }
            xServerView.setPostProcessing(getSavedPostProcessing());
            // The FPS limit saved with the graphics enhancements.
            com.winlator.cmod.renderer.PostProcessing savedSettings = new com.winlator.cmod.renderer.PostProcessing(getSavedPostProcessing());
            if (savedSettings.fpsLimit > 0)
                xServer.setFpsLimit(savedSettings.fpsLimit);
            com.winlator.cmod.core.RefreshRateUtils.setFrameCadence(this, savedSettings.displayCadence());
            xServer.setRenderer(xServerView);
            rootView.addView(xServerView);
        }

        applySavedScreenMode();

        globalCursorSpeed = preferences.getFloat("cursor_speed", 1.0f);
        touchpadView = new TouchpadView(this, xServer, timeoutHandler, hideControlsRunnable);
        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setMouseEnabled(!isMouseDisabled);
        touchpadView.setFourFingersTapCallback(() -> {
            if (!drawerLayout.isDrawerOpen(GravityCompat.START)) drawerLayout.openDrawer(GravityCompat.START);
        });
        View.OnCapturedPointerListener capturedPointerListener = new View.OnCapturedPointerListener() {
                @Override
            public boolean onCapturedPointer(View view, MotionEvent event) {
                handleCapturedPointer(event);
                return true;
            }
        };
        touchpadView.setOnCapturedPointerListener(cursorLock ? capturedPointerListener : null);
        touchpadView.setFocusable(true);
        touchpadView.setFocusableInTouchMode(true);
        rootView.addView(touchpadView);

        inputControlsView = new InputControlsView(this, timeoutHandler, hideControlsRunnable);
        inputControlsView.setOverlayOpacity(preferences.getFloat("overlay_opacity", InputControlsView.DEFAULT_OVERLAY_OPACITY));
        inputControlsView.setTouchpadView(touchpadView);
        inputControlsView.setXServer(xServer);
        inputControlsView.setVisibility(View.VISIBLE);
        radialWheelManager = new RadialWheelManager(inputControlsView, RadialWheelConfig.loadGlobal(this));
        inputControlsView.setRadialWheelManager(radialWheelManager);
        rootView.addView(inputControlsView);

        startTouchscreenTimeout();

        // Inside onCreate(), after initializing controls
        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);
        if (isTimeoutEnabled) {
            startTouchscreenTimeout();
        }

        if (container != null && container.isShowFPS()) {
            hudDataSource = new HudDataSource(this);
            frameRating = new WinlatorHUD(this);
            frameRating.setDataSource(hudDataSource);
            frameRating.setWrapperName(graphicsDriver);
            // Tell the HUD which backend really ran. Without this it keeps its
            // "EGL" default and the Vulkan renderer looks like it never started.
            frameRating.setDisplayDriver(hudDisplayDriverLabel(), nativeX11View != null);

            xServer.setWinlatorHUD(frameRating);
            frameRating.enableByUser();
            rootView.addView(frameRating);
            // X++ presents inside the native display server: it counts the game's frames and feeds
            // them to the HUD. Without this the HUD's EGL source stays 0 and FPS reads 0 forever.
            if (nativeX11View != null) nativeX11View.setFrameRating(frameRating);
        }

        // Get the fullscreen stretched extra from the shortcut if available
        String shortcutFullscreenStretched = shortcut != null ? shortcut.getExtra("fullscreenStretched") : null;

        // Proceed based on container and shortcut settings
        boolean shouldStretch = false;

        if (shortcut != null && shortcutFullscreenStretched != null) {
            // Shortcut exists and has a valid setting
            shouldStretch = shortcutFullscreenStretched.equals("1");
        } else if (container != null && container.isFullscreenStretched()) {
            // No shortcut or shortcut doesn't override, use the container's setting
            shouldStretch = true;
        }

        if (shouldStretch) {
            // Toggle fullscreen mode based on the final decision
            if (displayXView != null) displayXView.toggleFullscreen();
            else if (xServerView != null) xServerView.toggleFullscreen();
            touchpadView.toggleFullscreen();
        }

        if (shortcut != null) {
            String controlsProfile = shortcut.getExtra("controlsProfile");
            if (!controlsProfile.isEmpty()) {
                ControlsProfile profile = inputControlsManager.getProfile(Integer.parseInt(controlsProfile));
                if (profile != null) showInputControls(profile);
            }

            String simTouchScreen = shortcut.getExtra("simTouchScreen");
            touchpadView.setSimTouchScreen(simTouchScreen.equals("1"));
        }

        AppUtils.observeSoftKeyboardVisibility(drawerLayout, (cond) -> {
            if (displayXView != null) displayXView.setScreenOffsetYRelativeToCursor(cond);
            else if (xServerView != null) xServerView.setScreenOffsetYRelativeToCursor(cond);
            else if (nativeX11View != null) nativeX11View.setScreenOffsetYRelativeToCursor(cond);
        });
    }

    /** What the HUD should call the active display backend. */
    private String hudDisplayDriverLabel() {
        if (nativeX11View != null) return nativeX11View.getBackendName();
        if (xServerView != null && xServerView.isVulkanRendererActive()) return "vulkan";
        return xServer != null ? xServer.getDisplayDriver() : "opengl";
    }

    /** Renderer label used by the HUD when the native renderer reports an empty name. */
    public String getHudGraphicsFallback() {
        if (nativeX11View != null) return nativeX11View.getBackendName();
        String backend = hudDisplayDriverLabel();
        return "freedreno".equalsIgnoreCase(graphicsDriver) ? "freedreno" : backend;
    }

    /** Graphics enhancements for this launch: the game's own settings, else the container default. */
    public String getSavedPostProcessing() {
        String config = shortcut != null ? shortcut.getExtra(PostProcessing.EXTRA_KEY) : "";
        if (config.isEmpty() && container != null) config = container.getExtra(PostProcessing.EXTRA_KEY);
        return config;
    }

    /**
     * The enhancements currently active in this session. In X++ there is no Java XServerView to
     * hold them, so they are kept here; without this the dialog reopened on the saved (older)
     * config and its switch showed frame generation off, cancelling it on the next apply.
     */
    public String getRuntimePostProcessing() {
        if (xServerView != null) return xServerView.getPostProcessing();
        if (nativePostProcessing != null) return nativePostProcessing;
        return getSavedPostProcessing();
    }

    public void setRuntimePostProcessing(String config) {
        if (xServerView != null) xServerView.setPostProcessing(config);
        else nativePostProcessing = config;
    }

    /** Per-game (shortcut) setting first, then the container extra, then the supplied default. */
    public String getRendererSetting(String key, String defaultValue) {
        if (shortcut != null) {
            String value = shortcut.getExtra(key);
            if (value != null && !value.isEmpty()) return value;
        }
        return container != null ? container.getExtra(key, defaultValue) : defaultValue;
    }

    public void putRendererSetting(String key, String value) {
        if (container != null) container.putExtra(key, value);
    }

    /** Options for the Vulkan host renderer: presentation, driver and frame generation. */
    private void configureVulkanRenderer() {
        com.winlator.cmod.renderer.vulkan.VulkanRenderer renderer = xServerView.getVulkanRenderer();
        if (renderer == null) {
            Log.e("XServerDisplayActivity", "Vulkan renderer unavailable; the surface will stay black");
            return;
        }
        boolean swapRedBlue = "rgba".equalsIgnoreCase(getRendererSetting("rendererColorOrder", "bgra"));
        renderer.setSwapRB(swapRedBlue);
        renderer.setVerboseLog(preferences.getBoolean("enable_debug_logs", false));

        String driverId = getRendererSetting("rendererDriverId", "system");
        if (!driverId.isEmpty() && !"system".equalsIgnoreCase(driverId)) {
            com.winlator.cmod.contents.AdrenotoolsManager driverManager =
                    new com.winlator.cmod.contents.AdrenotoolsManager(this);
            boolean installed = driverManager.enumarateInstalledDrivers().contains(driverId)
                    || driverManager.isFromResources(driverId);
            if (installed) {
                if (driverManager.isFromResources(driverId)) {
                    driverManager.extractDriverFromResources(driverId);
                }
                String libraryName = driverManager.getLibraryName(driverId);
                if (!libraryName.isEmpty()) {
                    renderer.setDriverInfo(driverManager.getDriverPath(driverId), libraryName,
                            getApplicationInfo().nativeLibraryDir);
                } else {
                    Log.w("XServerDisplayActivity", "Vulkan driver '" + driverId
                            + "' has no library name; using the system driver");
                }
            } else {
                Log.w("XServerDisplayActivity", "Vulkan driver '" + driverId
                        + "' is not installed; using the system driver");
            }
        }

        // Frame generation for the Vulkan path: Win-FG is self-contained, LSFG needs the
        // Lossless.dll cache imported in Settings. Both are armed from the same switch the
        // EGL path uses for ZeroFG, so a single setting works whichever renderer is active.
        // applyNativeFrameGeneration also applies what Bannerlator's native path needs around
        // arming: FIFO while multiplying, the panel's real refresh headroom and the game's pace.
        com.winlator.cmod.renderer.PostProcessing pp =
                new com.winlator.cmod.renderer.PostProcessing(getSavedPostProcessing());
        // The saved limiter has to be in place BEFORE frame generation arms: a 2x chain paces the game
        // only when nobody else already set a limit (see applyNativeFgFpsCap).
        if (pp.fpsLimit > 0) xServer.setFpsLimit(pp.fpsLimit);
        applyNativeFrameGeneration(pp.frameGen, getRendererSetting("frameGenEngine", "winfg"), getFrameGenMultiplier());
    }

    /** Arms / disarms Vulkan-native frame generation at runtime (graphics enhancements dialog). */
    public boolean applyNativeFrameGeneration(boolean enabled, String engineName, int multiplier) {
        // X++: the Ludashi WFG engine lives in the Vulkan renderer context. The view is created
        // with the Vulkan backend when frame generation is armed, so all three renderer choices
        // present the same WFG result.
        if (nativeX11Mode && nativeX11View != null) {
            if (nativeX11View.isEGLBackend()) {
                // WFG is hidden under the X++ EGL renderer: no Vulkan context, nothing to present.
                if (enabled) Log.i("XServerDisplayActivity", "xpp-egl: frame generation (WFG) hidden on the EGL renderer");
                return false;
            }
            int flow = Math.max(10, Math.min(200, Math.round(getWinFgFlowScale() * 100f)));
            // The rate the window really runs at, not the panel's highest mode: targeting a rate
            // the surface does not get makes the pacer spread frames unevenly (visible flicker).
            float refresh = nativeX11View.getDisplayRefreshRate();
            // The DIS engine needs >= 24 real fps; a multiplier the panel cannot carry (4x on
            // 60 Hz = 240 presents, or a 15 fps game) overfills the queue or switches generation
            // off mid-play - both read as jumping frames. Cap the multiplier to what the panel
            // can scan out: 60 Hz -> 2x, 90 Hz -> 3x, 120 Hz -> 4x.
            int effMult = Math.max(2, Math.min(multiplier, (int) Math.floor(refresh / 24f)));
            nativeX11View.setFrameGenerationEngine("wfg");
            nativeX11View.setFrameGenerationConfig(enabled, null, effMult, -1, flow, refresh);
            nativeX11View.setFrameGenerationEnabled(enabled);
            applyNativeFgFpsCap(enabled, effMult);
            // Arming changes the Surface refresh vote (frame generation needs headroom), so apply
            // the display options now instead of waiting for the next surface change.
            if (enabled) nativeX11View.refreshDisplayOptions();
            Log.i("XServerDisplayActivity", "xpp-wfg: enabled=" + enabled + " multiplier=" + effMult
                    + " (requested " + multiplier + ") flow=" + flow + " refresh=" + refresh);
            return true;
        }
        if (xServerView == null || !xServerView.isVulkanRendererActive()) {
            return false;
        }
        com.winlator.cmod.renderer.vulkan.VulkanRenderer renderer = xServerView.getVulkanRenderer();
        if (renderer == null) return false;
        int engine = "lsfg".equalsIgnoreCase(engineName)
                ? com.winlator.cmod.renderer.vulkan.VulkanRenderer.FG_ENGINE_LSFG
                : com.winlator.cmod.renderer.vulkan.VulkanRenderer.FG_ENGINE_WINFG;
        if (enabled && engine == com.winlator.cmod.renderer.vulkan.VulkanRenderer.FG_ENGINE_LSFG) {
            if (com.winlator.cmod.core.LsfgNative.isCacheValid(this)) {
                renderer.setLsfgCachePath(com.winlator.cmod.core.LsfgNative.cacheFile(this).getAbsolutePath());
            } else {
                engine = com.winlator.cmod.renderer.vulkan.VulkanRenderer.FG_ENGINE_WINFG;
            }
        }
        renderer.setFrameGenEngine(engine);
        float refresh = currentDisplayRefreshHz();
        float flow = engine == com.winlator.cmod.renderer.vulkan.VulkanRenderer.FG_ENGINE_WINFG
                ? getWinFgFlowScale()
                : parseFrameGenFlowScale(getRendererSetting("frameGenFlowScale", "0.8"));
        if (engine == com.winlator.cmod.renderer.vulkan.VulkanRenderer.FG_ENGINE_WINFG) {
            // Bannerlator's native win-fg settings: model (3 optical flow / 4 bidirectional),
            // flow scale. Performance preset is pinned (2), the value the engine is proven at.
            renderer.setWinFgTuning(getWinFgModel(), 2);
        }
        renderer.setFrameGenTuning(flow, refresh);
        // Bannerlator's present-mode rule: the native chain submits the real frame and its generated
        // frames together and relies on FIFO to scan them out on consecutive vblanks. Under mailbox the
        // presentation engine keeps only the newest queued image, dropping every generated frame - the
        // motion looks no smoother and the GPU time is wasted. FIFO only while multiplying.
        renderer.setVkPresentMode(enabled
                ? 2   // VK_PRESENT_MODE_FIFO_KHR
                : toVkPresentMode(getRendererSetting("rendererPresentMode", "fifo")));
        int effMult = Math.max(2, Math.min(multiplier, (int) Math.floor(refresh / 24f)));
        renderer.setFrameGenArmed(enabled, effMult);
        // Same follow-through as Bannerlator's applyWinFgNative: pace the game while the chain runs.
        // Native scanout bypasses the compositor entirely (no generated frame can be inserted), so the
        // pace must not be applied there - it would halve the rate and add no frames.
        applyNativeFgFpsCap(enabled && !renderer.isNativeMode(), effMult);
        Log.i("XServerDisplayActivity", "native-fg: enabled=" + enabled
                + " engine=" + (engine == com.winlator.cmod.renderer.vulkan.VulkanRenderer.FG_ENGINE_WINFG ? "win-fg" : "lsfg")
                + " model=" + getWinFgModel() + " flow=" + flow
                + " refresh=" + refresh + " present=" + (enabled ? "fifo" : "user"));
        return true;
    }

    /**
     * Bannerlator's native-fg lock: a 2x chain shows twice the game's rate, so the game is paced to
     * half the panel while frame generation runs. Without it a 60 fps game asks for 120 presents on a
     * 60 Hz panel; the extra images are dropped unevenly, which reads as stutter, and the GPU spends
     * time generating frames that never reach the screen. A limit the user already set is left alone.
     */
    private void applyNativeFgFpsCap(boolean armed, int multiplier) {
        int panel = (int) Math.round(nativeFgOutputRateHz());
        // The game may present at most panel / multiplier: that many presents fit between two
        // vblanks. A fixed panel/2 was wrong for 3x/4x, and honouring a 60 fps user limit on a
        // 60 Hz panel at 2x left the chain saturated - the pacer flipped between generating and
        // passing through, which is exactly the X++ "jumping frames" report.
        int budget = Math.max(24, panel / Math.max(2, Math.min(4, multiplier)));
        if (armed && !nativeFgFpsCapHeld) {
            nativeFgFpsCapHeld = true;
            nativeFgSavedFpsLimit = (xServer != null) ? xServer.getFpsLimit() : 0;
            if (nativeFgSavedFpsLimit > 0 && nativeFgSavedFpsLimit <= budget) {
                // The user (or a saved profile) already paces the game slower than the chain needs.
                nativeFgAppliedFpsLimit = 0;
                return;
            }
            nativeFgAppliedFpsLimit = budget;
            setFpsLimitEverywhere(budget);
            Log.i("XServerDisplayActivity", "native-fg: game paced at " + budget + " fps for a "
                    + panel + " Hz panel (" + multiplier + "x output)");
        } else if (armed && nativeFgFpsCapHeld && nativeFgAppliedFpsLimit > 0 && nativeFgAppliedFpsLimit != budget) {
            // The multiplier changed while armed: re-pace for the new one.
            nativeFgAppliedFpsLimit = budget;
            setFpsLimitEverywhere(budget);
            Log.i("XServerDisplayActivity", "native-fg: re-paced at " + budget + " fps (" + multiplier + "x output)");
        } else if (!armed && nativeFgFpsCapHeld) {
            nativeFgFpsCapHeld = false;
            int current = (xServer != null) ? xServer.getFpsLimit() : 0;
            // Only undo the cap we set ourselves; a value chosen meanwhile in the dialog stays.
            if (nativeFgAppliedFpsLimit > 0 && current == nativeFgAppliedFpsLimit)
                setFpsLimitEverywhere(nativeFgSavedFpsLimit);
            nativeFgAppliedFpsLimit = 0;
        }
    }

    /** Present budget of the armed chain: panel rate divided by the multiplier (0 when not armed). */
    public int getNativeFgPresentBudget() {
        if (!nativeFgFpsCapHeld) return 0;
        int multiplier = nativeX11View != null ? nativeX11View.getFrameGenerationMultiplier() : 2;
        if (xServerView != null && xServerView.isVulkanRendererActive()) {
            com.winlator.cmod.renderer.vulkan.VulkanRenderer r = xServerView.getVulkanRenderer();
            if (r != null && r.isFrameGenArmed()) multiplier = Math.max(2, r.getFrameGenStats() != null && r.getFrameGenStats().length > 0 ? Math.round(r.getFrameGenStats()[0]) : multiplier);
        }
        return Math.max(24, (int) Math.round(nativeFgOutputRateHz()) / Math.max(2, Math.min(4, multiplier)));
    }

    /**
     * The rate the generated frames are really scanned out at: in X++ the window's own refresh
     * vote (getDisplayRefreshRate), elsewhere the display's best mode. The panel's highest mode
     * (120) is wrong when the surface runs at 60 - it halves the cap and the chain overfills.
     */
    private float nativeFgOutputRateHz() {
        if (nativeX11Mode && nativeX11View != null) {
            float r = nativeX11View.getDisplayRefreshRate();
            if (r > 1f) return r;
        }
        return currentDisplayRefreshHz();
    }

    private void setFpsLimitEverywhere(int fpsLimit) {
        if (xServer != null) xServer.setFpsLimit(fpsLimit);
        // X++: the native display server paces the game's presents itself (producer limiter).
        if (nativeX11View != null) nativeX11View.setFpsLimit(fpsLimit);
        if (xServerView != null && xServerView.isVulkanRendererActive()) {
            com.winlator.cmod.renderer.vulkan.VulkanRenderer renderer = xServerView.getVulkanRenderer();
            if (renderer != null) renderer.setFpsLimit(fpsLimit);
        }
    }

    /**
     * The FPS limit the USER chose, not the temporary pace applied while frame generation is armed:
     * the graphics dialog shows and persists this, so the auto cap is never written into a profile.
     */
    public int getUserFpsLimit() {
        if (nativeFgFpsCapHeld && nativeFgAppliedFpsLimit > 0) return nativeFgSavedFpsLimit;
        return (xServer != null) ? xServer.getFpsLimit() : 0;
    }

    /** Applies the user's FPS choice; the frame-gen pace stays in place when the choice is "no limit". */
    public void setUserFpsLimit(int limit) {
        int value = Math.max(0, limit);
        if (nativeFgFpsCapHeld && nativeFgAppliedFpsLimit > 0) {
            nativeFgSavedFpsLimit = value;
            // A limit above the chain's present budget would saturate the panel again: keep the
            // budget, the user's value comes back when frame generation is switched off.
            if (value > 0) setFpsLimitEverywhere(Math.min(value, getNativeFgPresentBudget()));
            // value == 0 while a chain is armed: keep the automatic pace, it is what makes 2x smooth.
        } else {
            setFpsLimitEverywhere(value);
        }
    }

    /**
     * The EGL path's game-window content-frame counter, or -1 when another presenter is active
     * (Vulkan, DisplayX). The HUD uses it for its FPS in EGL mode, where no GLX/Present swap hook
     * fires (winex11 UseEGL presents outside the GLX extension).
     */
    public long getEglFrameCount() {
        if (xServerView == null) return -1;
        if (xServerView.isVulkanRendererActive()) return -1;
        if (xServer != null && xServer.isDisplayX()) return -1;
        try {
            return XServerView.nativeGetEglFrameCount();
        } catch (UnsatisfiedLinkError e) {
            return -1;
        }
    }

    /**
     * Frame-generation telemetry for the HUD, read from the renderer that is actually presenting:
     * {multiplier, game fps, shown fps, ms per generated frame}. The EGL/ZeroFG counters live in
     * process-global native state, so reading them while the Vulkan compositor presents can show a
     * previous session's stale value (a "插帧失败" left behind by a frame that has long been fixed).
     */
    /**
     * The panel was voted to its highest mode so refresh / multiplier has room. When the game
     * cannot hold that pace (RC20 log: paced 45 for 90 Hz x2, game delivered 15-25), every source
     * frame yields multiplier outputs on a panel that wants refresh/multiplier - the vblanks left
     * over are a hitch per source frame ("stuck, then fast-forward"). After 5 s of the game
     * staying under 80% of the pace, vote the lowest mode that still fits game x multiplier and
     * let the refresh change re-pace (refresh / multiplier is then reachable and divides evenly).
     */
    private int nativeFgLowRatePolls = 0;
    private void fitNativeFgRefreshToGame(float[] stats) {
        if (stats == null || !nativeFgFpsCapHeld || nativeFgAppliedFpsLimit <= 0 || nativeX11View == null) return;
        float realFps = stats[1];
        int multiplier = Math.max(1, nativeX11View.getFrameGenerationMultiplier());
        Display display = nativeX11View.getDisplay();
        if (realFps <= 1f || display == null) return;
        if (realFps >= nativeFgAppliedFpsLimit * 0.8f) { nativeFgLowRatePolls = 0; return; }
        if (++nativeFgLowRatePolls < 6) return;    // ~3 s of HUD polls
        nativeFgLowRatePolls = 0;
        Display.Mode current = display.getMode();
        float needed = realFps * multiplier;
        float best = 0f;
        for (Display.Mode mode : display.getSupportedModes()) {
            if (mode.getPhysicalWidth() != current.getPhysicalWidth() ||
                    mode.getPhysicalHeight() != current.getPhysicalHeight()) continue;
            float rate = mode.getRefreshRate();
            if (rate >= needed - 1f && (best == 0f || rate < best)) best = rate;
        }
        float active = display.getRefreshRate();
        if (best > 1f && best + 1f < active) {
            Log.i("XServerDisplayActivity", "native-fg: game holds " + realFps + " fps (< 80% of "
                    + nativeFgAppliedFpsLimit + "); refresh vote " + active + " -> " + best
                    + " Hz so " + multiplier + "x output fills the panel");
            nativeX11View.setFrameGenRefreshCap(best);
        }
    }

    public float[] getFrameGenStats() {
        // X++: the native display server reports its own source/presented counters. The Java X
        // server never presents there, so both the EGL counters and the Java frame hook are 0.
        if (nativeX11Mode) {
            if (nativeX11View == null) return new float[]{0f, 0f, 0f, 0f};
            // The HUD polls this: when the refresh vote moved the panel (60 -> 120 when WFG armed)
            // the game's present budget changes with it - re-pace without waiting for a toggle.
            if (nativeFgFpsCapHeld && nativeFgAppliedFpsLimit > 0) {
                int budget = getNativeFgPresentBudget();
                if (budget != nativeFgAppliedFpsLimit)
                    applyNativeFgFpsCap(true, nativeX11View.getFrameGenerationMultiplier());
            }
            float[] nativeStats = nativeX11View.getFrameGenStats();
            fitNativeFgRefreshToGame(nativeStats);
            return nativeStats != null ? nativeStats : new float[]{0f, 0f, 0f, 0f};
        }
        // DisplayX has no frame generation, and its XServerView is not the presenter: never show the
        // process-global EGL counters (left over from an earlier session) in that mode.
        if (xServerView == null && displayXView != null) return new float[]{0f, 0f, 0f, 0f};
        if (xServerView != null && xServerView.isVulkanRendererActive()) {
            com.winlator.cmod.renderer.vulkan.VulkanRenderer renderer = xServerView.getVulkanRenderer();
            if (renderer != null) {
                float[] s = renderer.getFrameGenStats();
                if (s != null && s.length >= 6) {
                    boolean armed = renderer.isFrameGenArmed();
                    int problem = renderer.getFrameGenProblem();
                    // -1 while the swapchain is still coming up, 1 = driver cannot run the engine,
                    // 2 = the engine failed to start. Only 1/2 are real failures.
                    boolean unavailable = armed && problem > 0;
                    float generations = s[1];   // generated frames planned per real frame
                    float multiplier = generations > 0 ? generations + 1f : 0f;
                    if (unavailable) multiplier = Math.max(2f, multiplier);
                    float cost = s[5];
                    if (unavailable) cost = -1f;   // the only hard failure the HUD should announce
                    else if (cost < 0) cost = 0f;  // not measured yet, not a failure
                    // The presented rate is measured over the renderer's first window; before that a 0
                    // would read as "nothing is being shown", so stay quiet for that moment.
                    if (!unavailable && s[3] <= 0f) return new float[]{0f, 0f, 0f, 0f};
                    return new float[]{multiplier, s[2], s[3], cost};
                }
            }
            // Vulkan is presenting but its stats are not readable yet: report nothing rather than the
            // other renderer's process-global (possibly stale) numbers.
            return new float[]{0f, 0f, 0f, 0f};
        }
        return XServerView.nativeGetFrameGenStats();
    }

    /** The real reason frame generation cannot run right now (driver gate or engine start failure), "" when fine. */
    public String getFrameGenReason() {
        if (xServerView != null && xServerView.isVulkanRendererActive()) {
            com.winlator.cmod.renderer.vulkan.VulkanRenderer renderer = xServerView.getVulkanRenderer();
            if (renderer != null) {
                try {
                    return renderer.getFrameGenReason();
                } catch (UnsatisfiedLinkError e) {
                    return "";
                }
            }
        }
        return "";
    }

    /** True when the Vulkan renderer runs native direct scanout: no generated frame can be inserted there. */
    public boolean isVulkanNativeScanoutActive() {
        if (xServerView == null || !xServerView.isVulkanRendererActive()) return false;
        com.winlator.cmod.renderer.vulkan.VulkanRenderer renderer = xServerView.getVulkanRenderer();
        return renderer != null && renderer.isNativeMode();
    }

    /**
     * win-fg interpolation model: 3 = optical flow, 4 = bidirectional. Bannerlator's device-proven
     * default is 3 (about 2 ms per generated frame, the best base-frame-rate retention); 4 costs more
     * and only stabilises occlusion edges.
     */
    public int getWinFgModel() {
        try {
            int model = Integer.parseInt(getRendererSetting("frameGenModel", "3"));
            return model == 3 ? 3 : 4;
        } catch (NumberFormatException e) {
            return 3;
        }
    }

    /**
     * win-fg flow scale (0.2..1.0) as saved by the dedicated settings panel. Bannerlator's win-fg
     * default is 0.6; a higher scale costs GPU time, and on a Mali GPU that time comes straight out of
     * the game's frame rate.
     */
    public float getWinFgFlowScale() {
        String value = getRendererSetting("frameGenFlowScale", "0.6");
        try {
            float flow = Float.parseFloat(value);
            if (!Float.isNaN(flow) && !Float.isInfinite(flow))
                return Math.max(0.2f, Math.min(1.0f, flow));
        } catch (NumberFormatException ignored) {}
        return 0.6f;
    }

    /** Saves and, when the Vulkan renderer is live, applies the win-fg model + flow scale. */
    public void saveWinFgTuning(int model, float flowScale) {
        int clampedModel = model == 3 ? 3 : 4;
        float clampedFlow = Math.max(0.2f, Math.min(1.0f, flowScale));
        String modelValue = String.valueOf(clampedModel);
        String flowValue = String.format(java.util.Locale.US, "%.2f", clampedFlow);
        if (shortcut != null) {
            shortcut.putExtra("frameGenModel", modelValue);
            shortcut.putExtra("frameGenFlowScale", flowValue);
            shortcut.saveData();
        }
        if (container != null) {
            container.putExtra("frameGenModel", modelValue);
            container.putExtra("frameGenFlowScale", flowValue);
            container.saveData();
        }
        if (xServerView != null && xServerView.isVulkanRendererActive()) {
            com.winlator.cmod.renderer.vulkan.VulkanRenderer renderer = xServerView.getVulkanRenderer();
            if (renderer != null) {
                renderer.setWinFgTuning(clampedModel, 2);
                renderer.setFrameGenTuning(clampedFlow, currentDisplayRefreshHz());
            }
        }
    }

    /** Persists the Vulkan frame-generation engine ("winfg" / "lsfg") for this game and container. */
    public void saveFrameGenEngine(String engineName) {
        if (shortcut != null) {
            shortcut.putExtra("frameGenEngine", engineName);
            shortcut.saveData();
        }
        if (container != null) {
            container.putExtra("frameGenEngine", engineName);
            container.saveData();
        }
    }

    public void saveFrameGenerationSettings(boolean enabled, String engineName, int multiplier,
                                            boolean forGame) {
        if (forGame && shortcut != null) {
            shortcut.putExtra("frameGenEnabled", enabled ? "1" : "0");
            shortcut.putExtra("frameGenEngine", engineName);
            shortcut.putExtra("frameGenMultiplier", String.valueOf(multiplier));
            shortcut.saveData();
        } else if (container != null) {
            container.putExtra("frameGenEnabled", enabled ? "1" : "0");
            container.putExtra("frameGenEngine", engineName);
            container.putExtra("frameGenMultiplier", String.valueOf(multiplier));
            container.saveData();
        }
    }

    /** win-fg / LSFG multiplier (2..4), persisted per game and container; default 2x. */
    public int getFrameGenMultiplier() {
        try {
            int value = Integer.parseInt(getRendererSetting("frameGenMultiplier", "2"));
            return Math.max(2, Math.min(4, value));
        } catch (NumberFormatException e) {
            return 2;
        }
    }

    public void saveFrameGenMultiplier(int multiplier) {
        int value = Math.max(2, Math.min(4, multiplier));
        if (shortcut != null) {
            shortcut.putExtra("frameGenMultiplier", String.valueOf(value));
            shortcut.saveData();
        }
        if (container != null) {
            container.putExtra("frameGenMultiplier", String.valueOf(value));
            container.saveData();
        }
    }

    private static float parseFrameGenFlowScale(String value) {
        float flowScale = 1.0f;
        try {
            flowScale = Float.parseFloat(value);
        } catch (NumberFormatException e) {
            Log.w("XServerDisplayActivity", "Invalid saved frame-generation flow scale; using 1.0", e);
        }
        if (Float.isNaN(flowScale) || Float.isInfinite(flowScale)) flowScale = 1.0f;
        return Math.max(0.25f, Math.min(1.0f, flowScale));
    }

    private static int toVkPresentMode(String mode) {
        if (mode == null) return 2;
        switch (mode.toLowerCase(java.util.Locale.ROOT)) {
            case "immediate": return 0;
            case "mailbox": return 1;
            case "relaxed":
            case "fifo_relaxed": return 3;
            default: return 2;
        }
    }

    public boolean hasShortcut() {
        return shortcut != null;
    }

    /** Persists graphics enhancements for the current game (shortcut) or as the container default. */
    public void savePostProcessing(String config, boolean forGame) {
        if (forGame && shortcut != null) {
            shortcut.putExtra(PostProcessing.EXTRA_KEY, config);
            shortcut.saveData();
        }
        else if (container != null) {
            container.putExtra(PostProcessing.EXTRA_KEY, config);
            container.saveData();
        }
    }



    private ActivityResultLauncher<Intent> controlsEditorActivityResultLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (editInputControlsCallback != null) {
                    editInputControlsCallback.run();
                    editInputControlsCallback = null;
                }
            }
    );

    private String parseShortcutNameFromDesktopFile(File desktopFile) {
        String shortcutName = "";
        if (desktopFile.exists()) {
            try (BufferedReader reader = new BufferedReader(new FileReader(desktopFile))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.startsWith("Name=")) {
                        shortcutName = line.split("=")[1].trim();
                        break;
                    }
                }
            } catch (IOException e) {
                Log.e("XServerDisplayActivity", "错误 reading shortcut name from .desktop file", e);
            }
        }
        return shortcutName;
    }

    private void setTextColorForDialog(ViewGroup viewGroup, int color) {
        for (int i = 0; i < viewGroup.getChildCount(); i++) {
            View child = viewGroup.getChildAt(i);
            if (child instanceof ViewGroup) {
                // If the child is a ViewGroup, recursively apply the color
                setTextColorForDialog((ViewGroup) child, color);
            } else if (child instanceof TextView) {
                // If the child is a TextView, set its text color
                ((TextView) child).setTextColor(color);
            }
        }
    }

    private void showDisplaySessionDialog() {
        final ContentDialog dialog = new ContentDialog(this, R.layout.display_session_dialog);
        dialog.setTitle(R.string.display_and_session);
        dialog.setIcon(R.drawable.ic_display_session);

        dialog.findViewById(R.id.BTToggleFullscreen).setOnClickListener(v -> {
            if (displayXView != null) displayXView.toggleFullscreen();
            else if (xServerView != null) xServerView.toggleFullscreen();
            else if (nativeX11View != null) nativeX11View.toggleFullscreen();
            touchpadView.toggleFullscreen();
            dialog.dismiss();
        });

        dialog.findViewById(R.id.BTPipMode).setOnClickListener(v -> {
            enterPictureInPictureMode();
            dialog.dismiss();
        });

        final ImageView ivPauseResume = dialog.findViewById(R.id.IVPauseResume);
        final TextView tvPauseResume = dialog.findViewById(R.id.TVPauseResume);
        tvPauseResume.setText(isPaused ? R.string.resume : R.string.pause);
        ivPauseResume.setImageResource(isPaused ? R.drawable.icon_play : R.drawable.icon_pause);
        dialog.findViewById(R.id.BTPauseResume).setOnClickListener(v -> {
            if (isPaused) ProcessHelper.resumeAllWineProcesses();
            else ProcessHelper.pauseAllWineProcesses();
            isPaused = !isPaused;
            dialog.dismiss();
        });

        dialog.findViewById(R.id.BTMagnifier).setOnClickListener(v -> {
            if (magnifierView == null && xServerView != null) {
                FrameLayout container = findViewById(R.id.FLXServerDisplay);
                magnifierView = new MagnifierView(this);
                magnifierView.setZoomButtonCallback(value -> {
                    xServerView.setMagnifierZoom(Mathf.clamp(xServerView.getMagnifierZoom() + value, 1.0f, 3.0f));
                    magnifierView.setZoomValue(xServerView.getMagnifierZoom());
                });
                magnifierView.setZoomValue(xServerView.getMagnifierZoom());
                magnifierView.setHideButtonCallback(() -> {
                    container.removeView(magnifierView);
                    magnifierView = null;
                });
                container.addView(magnifierView);
            }
            dialog.dismiss();
        });

        dialog.findViewById(R.id.BTConfirm).setVisibility(View.GONE);
        dialog.show();
    }

    private void showMouseSettingsDialog() {
        final ContentDialog dialog = new ContentDialog(this, R.layout.mouse_settings_dialog);
        dialog.setTitle(R.string.mouse_settings);
        dialog.setIcon(R.drawable.ic_mouse);

        int textColor = ContextCompat.getColor(this, isDarkMode ? R.color.white : R.color.black);
        ViewGroup dialogViewGroup = (ViewGroup) dialog.getWindow().getDecorView().findViewById(android.R.id.content);
        setTextColorForDialog(dialogViewGroup, textColor);

        final CheckBox cbRelativeMouseMovement = dialog.findViewById(R.id.CBRelativeMouseMovement);
        cbRelativeMouseMovement.setChecked(isRelativeMouseMovement);

        final CheckBox cbMouseEnabled = dialog.findViewById(R.id.CBMouseEnabled);
        cbMouseEnabled.setChecked(!isMouseDisabled);

        dialog.setOnConfirmCallback(() -> {
            isRelativeMouseMovement = cbRelativeMouseMovement.isChecked();
            xServer.setRelativeMouseMovement(isRelativeMouseMovement);

            isMouseDisabled = !cbMouseEnabled.isChecked();
            touchpadView.setMouseEnabled(!isMouseDisabled);
        });

        dialog.show();
    }

    private void showInputControlsDialog() {
        final ContentDialog dialog = new ContentDialog(this, R.layout.input_controls_dialog);
        dialog.setTitle(R.string.input_controls);
        dialog.setIcon(R.drawable.icon_input_controls);

        View contentView = dialog.getContentView();
        contentView.getLayoutParams().width = AppUtils.getPreferredDialogWidth(this, 0.7f, 0.5f);

        final Spinner sProfile = dialog.findViewById(R.id.SProfile);

        dialog.getWindow().setBackgroundDrawableResource(isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);
        sProfile.setPopupBackgroundResource(isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);

        // Set text color for all TextViews in the dialog to white or black based on dark mode
        int textColor = ContextCompat.getColor(this, isDarkMode ? R.color.white : R.color.black);
        ViewGroup dialogViewGroup = (ViewGroup) dialog.getWindow().getDecorView().findViewById(android.R.id.content);
        setTextColorForDialog(dialogViewGroup, textColor);

        Runnable loadProfileSpinner = () -> {
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            ArrayList<String> profileItems = new ArrayList<>();
            int selectedPosition = 0;
            profileItems.add("-- "+getString(R.string.disabled)+" --");
            for (int i = 0; i < profiles.size(); i++) {
                ControlsProfile profile = profiles.get(i);
                if (inputControlsView.getProfile() != null && profile.id == inputControlsView.getProfile().id)
                    selectedPosition = i + 1;
                profileItems.add(profile.getName());
            }

            sProfile.setAdapter(createThemedSpinnerAdapter(this, profileItems, isDarkMode));
            sProfile.setSelection(selectedPosition);
        };
        loadProfileSpinner.run();

        final CheckBox cbShowTouchscreenControls = dialog.findViewById(R.id.CBShowTouchscreenControls);
        cbShowTouchscreenControls.setChecked(inputControlsView.isShowTouchscreenControls());

        final CheckBox cbEnableTimeout = dialog.findViewById(R.id.CBEnableTimeout);
        cbEnableTimeout.setChecked(preferences.getBoolean("touchscreen_timeout_enabled", false));

        final CheckBox cbEnableHaptics = dialog.findViewById(R.id.CBEnableHaptics);
        cbEnableHaptics.setChecked(preferences.getBoolean("touchscreen_haptics_enabled", true));

        final CheckBox cbGyroView = dialog.findViewById(R.id.CBGyroView);
        cbGyroView.setChecked(isGyroEnabled);

        final CheckBox cbInvertGyroX = dialog.findViewById(R.id.CBInvertGyroX);
        cbInvertGyroX.setChecked(gyroInvertX);

        final CheckBox cbInvertGyroY = dialog.findViewById(R.id.CBInvertGyroY);
        cbInvertGyroY.setChecked(gyroInvertY);

        int popupBgRes = isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background;

        final Spinner sGyroActivationMode = dialog.findViewById(R.id.SGyroActivationMode);
        String[] activationModes = {"Always", "Touch Screen / Touchpad", "Left Trigger (LT / ADS)", "Right Trigger (RT)", "Right Stick (RS)"};
        sGyroActivationMode.setPopupBackgroundResource(popupBgRes);
        sGyroActivationMode.setAdapter(createThemedSpinnerAdapter(this, activationModes, isDarkMode));
        sGyroActivationMode.setSelection(Math.min(gyroActivationMode, activationModes.length - 1));

        final Spinner sGyroTarget = dialog.findViewById(R.id.SGyroTarget);
        String[] gyroTargets = {"Mouse Look", "Right Stick (Camera)", "Left Stick (Steering)", "Arrow Keys"};
        sGyroTarget.setPopupBackgroundResource(popupBgRes);
        sGyroTarget.setAdapter(createThemedSpinnerAdapter(this, gyroTargets, isDarkMode));
        sGyroTarget.setSelection(Math.min(gyroTarget, gyroTargets.length - 1));

        final Spinner sGyroCurve = dialog.findViewById(R.id.SGyroCurve);
        String[] gyroCurves = {"Linear (1:1)", "Enhanced (Exponential)", "Sigmoid (S-Curve)"};
        sGyroCurve.setPopupBackgroundResource(popupBgRes);
        sGyroCurve.setAdapter(createThemedSpinnerAdapter(this, gyroCurves, isDarkMode));
        sGyroCurve.setSelection(Math.min(gyroCurve, gyroCurves.length - 1));

        final TextView tvGyroSensitivityX = dialog.findViewById(R.id.TVGyroSensitivityX);
        final SeekBar sbGyroSensitivityX = dialog.findViewById(R.id.SBGyroSensitivityX);
        sbGyroSensitivityX.setProgress((int)(gyroSensitivityX * 50));
        tvGyroSensitivityX.setText(String.format(Locale.US, "Sensitivity X (Yaw): %.1fx", gyroSensitivityX));

        final TextView tvGyroSensitivityY = dialog.findViewById(R.id.TVGyroSensitivityY);
        final SeekBar sbGyroSensitivityY = dialog.findViewById(R.id.SBGyroSensitivityY);
        sbGyroSensitivityY.setProgress((int)(gyroSensitivityY * 50));
        tvGyroSensitivityY.setText(String.format(Locale.US, "Sensitivity Y (Pitch): %.1fx", gyroSensitivityY));

        final TextView tvGyroSmoothing = dialog.findViewById(R.id.TVGyroSmoothing);
        final SeekBar sbGyroSmoothing = dialog.findViewById(R.id.SBGyroSmoothing);
        sbGyroSmoothing.setProgress((int)(gyroSmoothing * 100));
        tvGyroSmoothing.setText(String.format(Locale.US, "Gyro Smoothing: %d%%", (int)(gyroSmoothing * 100)));

        final TextView tvGyroDeadzone = dialog.findViewById(R.id.TVGyroDeadzone);
        final SeekBar sbGyroDeadzone = dialog.findViewById(R.id.SBGyroDeadzone);
        sbGyroDeadzone.setProgress((int)(gyroDeadzone * 200));
        tvGyroDeadzone.setText(String.format(Locale.US, "Gyro Deadzone: %d%%", (int)(gyroDeadzone * 100)));

        sbGyroSensitivityX.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float val = Math.max(0.1f, progress / 50.0f);
                tvGyroSensitivityX.setText(String.format(Locale.US, "Sensitivity X (Yaw): %.1fx", val));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        sbGyroSensitivityY.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                float val = Math.max(0.1f, progress / 50.0f);
                tvGyroSensitivityY.setText(String.format(Locale.US, "Sensitivity Y (Pitch): %.1fx", val));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        sbGyroSmoothing.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                tvGyroSmoothing.setText(String.format(Locale.US, "Gyro Smoothing: %d%%", progress));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        sbGyroDeadzone.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                tvGyroDeadzone.setText(String.format(Locale.US, "Gyro Deadzone: %d%%", progress / 2));
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        dialog.findViewById(R.id.BTPlayerSlots).setOnClickListener(v ->
            PlayerSlotsDialog.show(this, winHandler));

        dialog.findViewById(R.id.BTRadialWheel).setOnClickListener(v -> {
            int position = sProfile.getSelectedItemPosition();
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            ControlsProfile selectedProfile = (position > 0 && position <= profiles.size()) ? profiles.get(position - 1) : null;
            if (selectedProfile == null && ExternalController.getControllers().isEmpty()) {
                AppUtils.showToast(this, "请选择配置或连接手柄");
                return;
            }
            RadialWheelsDialog.show(this, selectedProfile, () -> {
                if (radialWheelManager != null) {
                    List<RadialWheelConfig> configs = (selectedProfile != null)
                            ? selectedProfile.getWheels()
                            : RadialWheelConfig.loadGlobal(this);
                    radialWheelManager.updateConfigs(configs);
                }
            });
        });

        dialog.findViewById(R.id.BTGyroCalibrate).setOnClickListener(v -> {
            gyroBiasX += filteredGyroX;
            gyroBiasY += filteredGyroY;
            preferences.edit()
                .putFloat("gyro_bias_x", gyroBiasX)
                .putFloat("gyro_bias_y", gyroBiasY)
                .apply();
            AppUtils.showToast(this, "陀螺仪已校准");
        });

        dialog.findViewById(R.id.BTGyroReset).setOnClickListener(v -> {
            cbGyroView.setChecked(false);
            cbInvertGyroX.setChecked(false);
            cbInvertGyroY.setChecked(false);
            sGyroActivationMode.setSelection(0);
            sGyroTarget.setSelection(0);
            sGyroCurve.setSelection(0);
            sbGyroSensitivityX.setProgress(50);
            sbGyroSensitivityY.setProgress(50);
            sbGyroSmoothing.setProgress(50);
            sbGyroDeadzone.setProgress(10);
            gyroBiasX = 0;
            gyroBiasY = 0;
            preferences.edit()
                .putFloat("gyro_bias_x", 0)
                .putFloat("gyro_bias_y", 0)
                .apply();
            AppUtils.showToast(this, "陀螺仪设置已重置");
        });

        final Runnable updateProfile = () -> {
            int position = sProfile.getSelectedItemPosition();
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            if (position > 0 && position <= profiles.size()) {
                showInputControls(profiles.get(position - 1));
            }
            else hideInputControls();
        };

        dialog.findViewById(R.id.BTSettings).setOnClickListener((v) -> {
            int position = sProfile.getSelectedItemPosition();
            ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);
            if (position <= 0 || position > profiles.size()) {
                AppUtils.showToast(this, R.string.no_profile_selected);
                return;
            }
            ControlsProfile profileToEdit = profiles.get(position - 1);
            dialog.dismiss();
            startInGameControlsEditor(profileToEdit);
        });

        dialog.setOnConfirmCallback(() -> {
            inputControlsView.setShowTouchscreenControls(cbShowTouchscreenControls.isChecked());
            boolean isTimeoutEnabled = cbEnableTimeout.isChecked();
            boolean isHapticsEnabled = cbEnableHaptics.isChecked();

            isGyroEnabled = cbGyroView.isChecked();
            gyroInvertX = cbInvertGyroX.isChecked();
            gyroInvertY = cbInvertGyroY.isChecked();
            gyroActivationMode = sGyroActivationMode.getSelectedItemPosition();
            gyroTarget = sGyroTarget.getSelectedItemPosition();
            gyroCurve = sGyroCurve.getSelectedItemPosition();
            gyroSensitivityX = Math.max(0.1f, sbGyroSensitivityX.getProgress() / 50.0f);
            gyroSensitivityY = Math.max(0.1f, sbGyroSensitivityY.getProgress() / 50.0f);
            gyroSmoothing = sbGyroSmoothing.getProgress() / 100.0f;
            gyroDeadzone = sbGyroDeadzone.getProgress() / 200.0f;

            SharedPreferences.Editor editor = preferences.edit();
            editor.putBoolean("show_touchscreen_controls_enabled", cbShowTouchscreenControls.isChecked());
            editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
            editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
            editor.putBoolean("gyro_enabled", isGyroEnabled);
            editor.putBoolean("gyro_invert_x", gyroInvertX);
            editor.putBoolean("gyro_invert_y", gyroInvertY);
            editor.putInt("gyro_activation_mode", gyroActivationMode);
            editor.putInt("gyro_target", gyroTarget);
            editor.putInt("gyro_curve", gyroCurve);
            editor.putFloat("gyro_sensitivity_x", gyroSensitivityX);
            editor.putFloat("gyro_sensitivity_y", gyroSensitivityY);
            editor.putFloat("gyro_smoothing", gyroSmoothing);
            editor.putFloat("gyro_deadzone", gyroDeadzone);
            editor.apply();

            if (isGyroEnabled) registerGyroscope();
            else unregisterGyroscope();

            if (isTimeoutEnabled) {
                startTouchscreenTimeout(); // Start the timeout functionality if enabled
            } else {
                touchpadView.setOnTouchListener(null); // Disable the listener if timeout is disabled
            }
            int position = sProfile.getSelectedItemPosition();
            if (position > 0) {
                showInputControls(inputControlsManager.getProfiles().get(position - 1));
            }
            else hideInputControls();
            updateProfile.run();
        });

        dialog.setOnCancelCallback(updateProfile::run);

        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
    }

    private void simulateConfirmInputControlsDialog() {
        // Simulate setting the relative mouse movement and touchscreen controls from preferences

        boolean isShowTouchscreenControls = preferences.getBoolean("show_touchscreen_controls_enabled", true);
        inputControlsView.setShowTouchscreenControls(isShowTouchscreenControls);

        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);
        boolean isHapticsEnabled = preferences.getBoolean("touchscreen_haptics_enabled", true);

        // Apply these settings as if the user confirmed the dialog
        SharedPreferences.Editor editor = preferences.edit();
        editor.putBoolean("touchscreen_timeout_enabled", isTimeoutEnabled);
        editor.putBoolean("touchscreen_haptics_enabled", isHapticsEnabled);
        editor.apply();

        // If no profile is selected, hide the controls
        int selectedProfileIndex = preferences.getInt("selected_profile_index", -1); // Default to -1 for no profile
        ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles(true);

        if (selectedProfileIndex >= 0 && selectedProfileIndex < profiles.size()) {
            // A profile is selected, show the controls
            ControlsProfile profile = profiles.get(selectedProfileIndex);
            showInputControls(profile);
        } else {
            // No profile selected, ensure the controls are hidden
            hideInputControls();
        }

        // Timeout logic should only apply if the controls are visible
        if (isTimeoutEnabled && inputControlsView.getVisibility() == View.VISIBLE) {
            startTouchscreenTimeout(); // Start timeout if enabled and controls are visible
        } else {
            touchpadView.setOnTouchListener(null); // Disable the timeout listener if not needed
        }

        Log.d("XServerDisplayActivity", "Input controls simulated confirmation executed.");
    }

    private void startTouchscreenTimeout() {
        boolean isTimeoutEnabled = preferences.getBoolean("touchscreen_timeout_enabled", false);

        if (isTimeoutEnabled) {
            // Show controls initially and set up touch event listeners
            inputControlsView.setVisibility(View.VISIBLE);
            Log.d("XServerDisplayActivity", "Timeout is enabled, setting up timeout logic.");

            // Attach the OnTouchListener to reset the timeout on touch events
            touchpadView.setOnTouchListener((v, event) -> {
                int action = event.getAction();
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                    // Reset the timeout on any touch event
                    //Log.d("XServerDisplayActivity", "Touch detected, resetting timeout.");

                    // Keep the controls visible
                    inputControlsView.setVisibility(View.VISIBLE);

                    // Remove any pending hide callbacks and reset the timeout
                    timeoutHandler.removeCallbacks(hideControlsRunnable);
                    timeoutHandler.postDelayed(hideControlsRunnable, 5000); // Reset timeout
                }

                return false; // Allow the touch event to propagate
            });

            // Reset the timeout when the controls are initially displayed
            timeoutHandler.removeCallbacks(hideControlsRunnable);
            timeoutHandler.postDelayed(hideControlsRunnable, 5000); // Hide after 5 seconds of inactivity
        } else {
            // If timeout is disabled, keep the controls always visible
            Log.d("XServerDisplayActivity", "Timeout is disabled, controls will stay visible.");

            inputControlsView.setVisibility(View.VISIBLE); // Ensure controls are visible
            timeoutHandler.removeCallbacks(hideControlsRunnable); // Remove any existing hide callbacks
            touchpadView.setOnTouchListener(null); // Remove the touch listener
        }
    }

    /**
     * One-tap switch between the keyboard+mouse overlay and the gamepad overlay while the game
     * keeps running. Profiles are classified by name: anything mentioning 手柄/gamepad/controller/
     * xbox/ps/switch/joystick counts as the gamepad set, every other profile as keyboard+mouse.
     * The toggle jumps to the first profile of the other set (cycling inside a set when the
     * current one is already of that kind), without the full input-controls dialog.
     */
    private void toggleControlsMode() {
        java.util.ArrayList<ControlsProfile> profiles = inputControlsManager.getProfiles();
        if (profiles == null || profiles.isEmpty()) {
            AppUtils.showToast(this, "没有可用的控制方案");
            return;
        }
        ControlsProfile current = inputControlsView != null ? inputControlsView.getProfile() : null;
        boolean currentIsGamepad = current != null && isGamepadProfile(current);
        ControlsProfile next = null;
        int currentIndex = current == null ? -1 : profiles.indexOf(current);
        // Prefer the other mode; when the game runs with no overlay, start with the keyboard set.
        for (int step = 1; step <= profiles.size(); step++) {
            ControlsProfile candidate = profiles.get((Math.max(currentIndex, 0) + step) % profiles.size());
            if (candidate == null) continue;
            boolean gamepad = isGamepadProfile(candidate);
            if (current == null ? !gamepad : (gamepad != currentIsGamepad)) { next = candidate; break; }
        }
        if (next == null) {
            // Only one mode exists: cycle inside it so the tap still does something useful.
            next = profiles.get((currentIndex + 1) % profiles.size());
        }
        showInputControls(next);
        AppUtils.showToast(this, "已切换到：" + next.getName());
    }

    private static boolean isGamepadProfile(ControlsProfile profile) {
        String name = profile.getName() == null ? "" : profile.getName().toLowerCase(java.util.Locale.ROOT);
        return name.contains("手柄") || name.contains("gamepad") || name.contains("controller")
                || name.contains("joystick") || name.contains("xbox") || name.contains("switch")
                || name.contains("ps4") || name.contains("ps5") || name.contains("dualshock") || name.contains("dualsense");
    }

    private void showInputControls(ControlsProfile profile) {
        inputControlsView.setVisibility(View.VISIBLE);
        inputControlsView.setShowTouchscreenControls(true);
        preferences.edit().putBoolean("show_touchscreen_controls_enabled", true).apply();
        inputControlsView.requestFocus();
        inputControlsView.setProfile(profile);

        List<RadialWheelConfig> wheels = (profile != null && !profile.getWheels().isEmpty())
                ? profile.getWheels()
                : RadialWheelConfig.loadGlobal(this);

        if (radialWheelManager == null) {
            radialWheelManager = new RadialWheelManager(inputControlsView, wheels);
            inputControlsView.setRadialWheelManager(radialWheelManager);
        } else {
            radialWheelManager.updateConfigs(wheels);
        }

        touchpadView.setSensitivity(profile.getCursorSpeed() * globalCursorSpeed);
        touchpadView.setPointerButtonRightEnabled(false);

        inputControlsView.invalidate();
        winHandler.sendGamepadState();
    }

    private void hideInputControls() {
        List<RadialWheelConfig> globalWheels = RadialWheelConfig.loadGlobal(this);
        if (radialWheelManager != null) {
            radialWheelManager.dismissAll();
            radialWheelManager.updateConfigs(globalWheels);
        } else {
            radialWheelManager = new RadialWheelManager(inputControlsView, globalWheels);
            inputControlsView.setRadialWheelManager(radialWheelManager);
        }
        inputControlsView.setShowTouchscreenControls(false);
        inputControlsView.setVisibility(View.VISIBLE);
        inputControlsView.setProfile(null);

        touchpadView.setSensitivity(globalCursorSpeed);
        touchpadView.setPointerButtonLeftEnabled(true);
        touchpadView.setPointerButtonRightEnabled(true);

        inputControlsView.invalidate();
        winHandler.sendGamepadState();
    }

    public void startInGameControlsEditor(ControlsProfile profile) {
        if (inGameControlsEditor != null && inGameControlsEditor.isOpen()) return;
        if (profile == null) profile = inputControlsView.getProfile();
        if (profile == null) {
            AppUtils.showToast(this, R.string.no_profile_selected);
            return;
        }

        drawerLayout.closeDrawers();
        showInputControls(profile);
        FrameLayout container = findViewById(R.id.FLXServerDisplay);
        final ControlsProfile finalProfile = profile;
        inGameControlsEditor = new InGameControlsEditor(this, container, inputControlsView, finalProfile, () -> {
            inGameControlsEditor = null;
            showInputControls(finalProfile);
        });
    }

    public void launchInGameIconPicker() {
        if (inGameIconPickerLauncher != null) {
            inGameIconPickerLauncher.launch("image/*");
        }
    }

    private void extractGraphicsDriverFiles() {
        String adrenoToolsDriverId = graphicsDriverConfig.get("version");
        // The JimVulkan package was renamed; an old container keeps working by migrating the id.
        if ("panvk27".equals(adrenoToolsDriverId)) {
            adrenoToolsDriverId = "panvk-jimvulkan";
            graphicsDriverConfig.put("version", adrenoToolsDriverId);
            Log.i("GraphicsDriverExtraction", "driver id panvk27 -> panvk-jimvulkan");
        }
        // The old PanVK rc3 adrenotools package was removed; its id now means the bundled
        // FristOneRR panvk_g57 build, so an existing container keeps a working Vulkan driver.
        if ("panvk".equals(adrenoToolsDriverId) || "panvk-rc3".equals(adrenoToolsDriverId)) {
            adrenoToolsDriverId = "panvk_g57";
            graphicsDriverConfig.put("version", adrenoToolsDriverId);
            Log.i("GraphicsDriverExtraction", "driver id " + adrenoToolsDriverId + " (legacy rc3) -> panvk_g57");
        }

        Log.d("GraphicsDriverExtraction", "Adrenotools DriverID: " + adrenoToolsDriverId);

        File rootDir = imageFs.getRootDir();

        // Two of the 1.1-era archives were packed on macOS and carry ._* / .DS_Store metadata; keep it out of imagefs.
        com.winlator.cmod.core.OnExtractFileListener skipMacMetadata = (file, size) ->
            file.getName().startsWith("._") || file.getName().equals(".DS_Store") ? null : file;

        if (dxwrapper.contains("dxvk")) {
            DXVKConfigDialog.setEnvVars(this, dxwrapperConfig, envVars);
            String version = dxwrapperConfig.get("version");
            if (version.equals("1.11.1-sarek")) {
                Log.d("GraphicsDriverExtraction", "Disabling Wrapper PATCH_OPCONSTCOMP SPIR-V pass");
                envVars.put("WRAPPER_NO_PATCH_OPCONSTCOMP", "1");
            }
        }
        else {
            WineD3DConfigDialog.setEnvVars(this, dxwrapperConfig, envVars);
        }

        boolean useDRI3 = preferences.getBoolean("use_dri3", true);
        if (!useDRI3) {
            envVars.put("MESA_VK_WSI_DEBUG", "sw");
        }

        boolean panvkWrapperMode = Container.isPanVKWrapped(graphicsDriver);
        // Guard: the standalone PanVK path and the wrapper path are mutually exclusive. If both
        // matched, the early return below would skip the wrapper deployment (or vice versa).
        boolean panVK = Container.isPanVK(graphicsDriver) && !panvkWrapperMode;
        // OpenGL backend chosen in the graphics settings: Gladio or Zink. The X11 GLX server always
        // runs the native Gladio stack; Zink only changes the guest-side Mesa environment.
        String openglBackend = Container.getOpenglBackend(graphicsDriver, graphicsDriverConfig);
        boolean gladioOpenGL = !Container.OPENGL_ZINK.equals(openglBackend);
        this.gladioOpenGL = gladioOpenGL;
        // The X11 GL client is always Gladio (see the deployment below): its GLX extension
        // must stay advertised, otherwise winex11 falls back to Mesa EGL and loses the
        // desktop window.
        if (xServer != null) xServer.setGlxExtensionEnabled(true);
        Log.i("GraphicsDriverExtraction", "X11 GLX extension advertised: true");
        com.winlator.cmod.core.ContainerLogger.note("x11 glx advertised=true"
                + " (GLX server=Gladio; requested backend=" + openglBackend + ")");
        if (panVK || panvkWrapperMode) {
            Log.i("GraphicsDriverExtraction", "graphics mode: " + (panvkWrapperMode ? "PanVK+wrapper" : "PanVK 26.3.1 standalone"));
        }
        Log.i("GraphicsDriverExtraction", "OpenGL backend: " + openglBackend + " (graphicsDriver=" + graphicsDriver
                + ", openglDriver=" + graphicsDriverConfig.get("openglDriver") + ", gladio=" + graphicsDriverConfig.get("gladio")
                + ", useZink=" + graphicsDriverConfig.get("useZink") + ")");
        // Only this ICD is loaded (the loader skips its icd.d scan), so a wrapper json left by an
        // earlier launch is ignored. Standalone PanVK has no wrapper/adrenotools/BCn in the path.
        envVars.put("VK_ICD_FILENAMES", imageFs.getShareDir() + "/vulkan/icd.d/" + (panVK ? "panvk_icd.aarch64.json" : "wrapper_icd.aarch64.json"));
        envVars.put("GLADIO_NO_ERROR", "1");

        if (panvkWrapperMode) {
            // PanVK + FristOneRR wrapper: the adrenotools pipeline stays fully intact
            // (wrapper ICD, ADRENOTOOLS_* env, BCN hooks, DXVK). The bundled default is the
            // PanVK build the wrapper 3.1.0 is released with (panvk_g57 = FristOneRR 3.7.0).
            if (adrenoToolsDriverId == null || adrenoToolsDriverId.isEmpty()
                    || adrenoToolsDriverId.equals("System") || adrenoToolsDriverId.equals(DefaultVersion.WRAPPER)) {
                AdrenotoolsManager atm = new AdrenotoolsManager(this);
                if (!atm.extractDriverFromResources("panvk_g57")) {
                    Log.e("GraphicsDriverExtraction", "bundled panvk_g57 adrenotools driver missing");
                }
                graphicsDriverConfig.put("version", "panvk_g57");
                adrenoToolsDriverId = "panvk_g57";
            } else {
                // Explicitly selected bundled driver (panvk27 / panvk-gs27): make sure
                // its assets payload is extracted (covers installs that never ran
                // installDriversFromAssets, e.g. app upgrade keeping old data).
                AdrenotoolsManager atm = new AdrenotoolsManager(this);
                if (atm.isFromResources(adrenoToolsDriverId)
                        && !atm.extractDriverFromResources(adrenoToolsDriverId)) {
                    Log.e("GraphicsDriverExtraction", "bundled " + adrenoToolsDriverId + " driver missing");
                }
            }
            // Persistent Mesa shader cache: PanPlay defaults, big win on second launches.
            envVars.put("MESA_SHADER_CACHE_DIR", getFilesDir().getAbsolutePath());
            envVars.put("MESA_SHADER_CACHE_DISABLE", "false");
            envVars.put("MESA_SHADER_CACHE_MAX_SIZE", "1G");
            // OpenGL backend: Gladio native stack, or the legacy Mesa Zink three-piece set deployed
            // by the shared branch below. Both use GLX; there is no Mesa-EGL path any more.
            Log.i("GraphicsDriverExtraction", "panvk+wrapper OpenGL: "
                    + (gladioOpenGL ? "Gladio" : "legacy zink"));
        }

        Log.d("XServerDisplayActivity", "Extracting graphics driver files");
        // The selected wrapper build; all of them install as the same ICD, so the chosen one is written each launch.
        // panvk+wrapper is not a standalone archive: the base wrapper.tzst deployment is
        // overlaid with wrapper-panvk.tzst below.
        String driverAssetId = panVK ? Container.PANVK_DRIVER : graphicsDriver;
        String driverFile = "graphics_driver/" + (Container.isSupportedGraphicsDriver(graphicsDriver) && !panvkWrapperMode ? driverAssetId : Container.DEFAULT_GRAPHICS_DRIVER) + ".tzst";

        File internalDriverFile = new File(getFilesDir(), driverFile);
        // The driver's main library is the proof the package was really unpacked; without this
        // check a deleted/half-extracted payload kept its "installed" stamp forever.
        String driverRequired = panVK ? "usr/lib/libvulkan_panfrost.so" : "usr/lib/libvulkan_wrapper.so";
        // The selected package is unpacked into the rootfs on EVERY container start - no stamp,
        // no cache. The copy in files/graphics_driver (Manage Graphics Drivers > update) wins over
        // the bundled one; nothing ever overwrites the user's copy.
        deployDriverPackage(driverFile, internalDriverFile, rootDir,
                panVK ? "panvk_icd.aarch64.json" : "wrapper_icd.aarch64.json", driverRequired);

        // Standalone PanVK (ported from zenithblue-oss/WinlatorMali): no BCn layer, no
        // adrenotools, no wrapper and no WRAPPER_* settings; only the Mesa WSI options apply.
        // A BCn manifest left by an earlier launch stays in implicit_layer.d; DISABLE_BCN_COMPUTE
        // keeps it unloaded and VK_LOADER_LAYERS_DISABLE skips every implicit layer. Container/
        // shortcut env vars are merged later and may override.
        if (panVK) {
            // The removed rc3 package kept its own copy under files/panvk; the 26.3.1 driver
            // comes from the graphics_driver asset alone, so drop that leftover once.
            File legacyPanVKDir = new File(getFilesDir(), "panvk");
            if (legacyPanVKDir.isDirectory()) {
                FileUtils.delete(legacyPanVKDir);
                Log.i("XServerDisplayActivity", "Removed legacy PanVK rc3 directory " + legacyPanVKDir);
            }
            if (firstTimeBoot) {
                // The Wine runtime layers/extra libs are normally extracted further down, but
                // this path returns first: a fresh PanVK container still needs them.
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "layers.tzst", rootDir);
                File internalExtraLibs = new File(getFilesDir(), "graphics_driver/extra_libs.tzst");
                if (internalExtraLibs.exists()) TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, internalExtraLibs, rootDir);
                else TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/extra_libs.tzst", rootDir);
            }
            envVars.put("MESA_VK_WSI_PRESENT_MODE", graphicsDriverConfig.getOrDefault("presentMode", "mailbox"));
            if ("1".equals(graphicsDriverConfig.get("syncFrame"))) envVars.put("MESA_VK_WSI_DEBUG", "forcesync");
            envVars.put("DISABLE_BCN_COMPUTE", "1");
            envVars.put("VK_LOADER_LAYERS_DISABLE", "~implicit~");
            // As PanPlay: keep 32-bit DXVK pipeline libraries (else 1-1.6 s recompiles on dxvk-cs
            // at first draw), keep shaders across sessions, and cap what DXGI reports for Unity /
            // Fallout 4 (the device heap is far smaller than the shared VRAM).
            File exe = shortcut != null ? shortcut.resolveExeFile() : null;
            boolean fo4 = exe != null && (exe.getName().equalsIgnoreCase("Fallout4.exe") || exe.getName().equalsIgnoreCase("Fallout4Launcher.exe"));
            boolean unity = exe != null && new File(exe.getParentFile(), "UnityPlayer.dll").exists();
            envVars.put("DXVK_CONFIG", "dxvk.trackPipelineLifetime = False" + (unity || fo4 ? "; dxgi.maxDeviceMemory = 2048; dxgi.maxSharedMemory = 1024" : "") + (fo4 ? "; dxvk.numCompilerThreads = 2" : ""));
            envVars.put("MESA_SHADER_CACHE_DIR", rootDir + "/" + ImageFs.CACHE_PATH);
            envVars.put("MESA_SHADER_CACHE_DISABLE", "false");
            envVars.put("MESA_SHADER_CACHE_MAX_SIZE", "1G");
            // OpenGL backend is a standalone choice (graphics settings), not tied to this driver
            // and not tied to the Wine version: EGL window surfaces are presented by this build.
            if (gladioOpenGL) {
                // Same hygiene as the wrapper path: a container that ran Zink before (the old
                // PanVK default) still carries Mesa's libGL.so.1.5.0 / libglapi / libGLX.so.0.0.0.
                // Left in place they shadow the Gladio names for every client that links them
                // directly, which is how "Gladio enabled but not deployed" looked on panvk-26.3.1.
                deployGladioOpenGL(rootDir);
            } else {
                deployLegacyZink(rootDir);
                applyZinkEnv(rootDir);
            }
            Log.d("XServerDisplayActivity", "PanVK standalone: Gladio-EGL, backend="
                    + (gladioOpenGL ? "Gladio" : "Zink"));
            return;
        }

        // User-installed wrapper package selected in the graphics driver spinner:
        // overlay it on top of the base deployment so its libvulkan_wrapper.so wins.
        // The adrenotools pipeline (ICD manifest, hooks, env) is untouched.
        String customWrapperId = graphicsDriverConfig.get("customWrapper");
        if (customWrapperId != null && !customWrapperId.isEmpty()) {
            File customWrapper = com.winlator.cmod.contents.CustomWrapperManager
                    .getWrapperFile(this, customWrapperId);
            if (customWrapper != null) {
                // Normalised deployment: the payload always lands in usr/lib and
                // overwrites the bundled libvulkan_wrapper.so, regardless of the
                // archive layout (flat .so, usr/lib/..., nested .tzst inside .zip).
                boolean ok = com.winlator.cmod.contents.CustomWrapperManager
                        .deployToRoot(this, customWrapperId, rootDir);
                com.winlator.cmod.contents.CustomWrapperManager.Entry e =
                        com.winlator.cmod.contents.CustomWrapperManager.findById(this, customWrapperId);
                Log.i("GraphicsDriverExtraction", "Custom wrapper overlay: "
                        + (e != null ? e.name : customWrapperId) + " ok=" + ok);
            } else {
                Log.w("GraphicsDriverExtraction", "Custom wrapper " + customWrapperId
                        + " missing, falling back to bundled wrapper");
            }
        }

        if (panvkWrapperMode) {
            // Overlay FristOneRR's panvk wrapper 3.1.0 on top of the base deployment (which
            // supplied the ICD manifest, libadrenotools.so and the hook libraries). The APK asset
            // is authoritative: an internal copy left by an older app version must not silently
            // keep the previous wrapper. Extraction order above guarantees this runs LAST.
            File internalPanvkWrapper = new File(getFilesDir(), "graphics_driver/wrapper-panvk.tzst");
            extractArchiveOnce("wrapper-panvk", "graphics_driver/wrapper-panvk.tzst",
                    internalPanvkWrapper, true, rootDir, null, null);
            // Belt and braces for the adrenotools env: the join is a plain string
            // concatenation, the driver dir must end with a slash. Point it at the driver that
            // is actually selected (panvk_g57 by default), not a hard-coded old package.
            File panvkDriverDir = new File(getFilesDir(), "contents/adrenotools/" + adrenoToolsDriverId);
            if (panvkDriverDir.isDirectory()) {
                envVars.put("ADRENOTOOLS_DRIVER_PATH", panvkDriverDir.getAbsolutePath() + "/");
                envVars.put("ADRENOTOOLS_DRIVER_NAME", "libvulkan_panfrost.so");
                envVars.put("ADRENOTOOLS_HOOKS_PATH", imageFs.getLibDir().getAbsolutePath());
            }
            Log.d("XServerDisplayActivity", "PanVK wrapper mode: FristOneRR wrapper 3.1.0 overlaid, driver dir=" + panvkDriverDir.getAbsolutePath());
        }

        // The graphics settings choose the OpenGL backend, for every driver and every Wine version:
        // winex11's EGL window surfaces go through the presenter this build ships, so the Wine
        // version no longer forces Gladio behind the user's back.
        if (gladioOpenGL) {
            deployGladioOpenGL(rootDir);
        } else {
            deployLegacyZink(rootDir);
            applyZinkEnv(rootDir);
        }
        Log.d("XServerDisplayActivity", "OpenGL backend=" + (gladioOpenGL ? "Gladio" : "Zink")
                + ", winex11 EGL surfaces=" + isSelectedWineEglSurfaceCapable());

        if (firstTimeBoot) {
            Log.d("XServerDisplayActivity", "First time container boot, re-extracting layers and extra libs");
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "layers.tzst", rootDir);

            File internalExtraLibs = new File(getFilesDir(), "graphics_driver/extra_libs.tzst");
            if (internalExtraLibs.exists()) TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, internalExtraLibs, rootDir);
            else TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "graphics_driver/extra_libs.tzst", rootDir);
        }

        // The leegao BCn layer, extracted on every launch: both builds install as the same layer (same .so and
        // manifest), so the one this container/shortcut selects is written each time, and an app update's new build
        // reaches existing containers (extracting only on a container's first boot never updated them). Whether it
        // loads is the ENABLE_BCN_COMPUTE / DISABLE_BCN_COMPUTE env vars set below. Its version.txt is skipped so
        // it doesn't overwrite the graphics driver's.
        boolean bcnLegacy = "legacy".equals(graphicsDriverConfig.getOrDefault("bcnVersion", "current"));
        com.winlator.cmod.core.OnExtractFileListener skipBcnVersionFile = (file, size) ->
            file.getName().equals("version.txt") && rootDir.equals(file.getParentFile()) ? null : file;
        // A copy updated from Manage Graphics Drivers (files/graphics_driver/<name>) replaces the built-in one.
        String bcnFile = bcnLegacy ? "graphics_driver/leegao_bcn_legacy.tzst" : "graphics_driver/leegao_bcn.tzst";
        File internalLeegaoBcn = new File(getFilesDir(), bcnFile);
        // Both builds share one slot: the stamp identity carries the archive, so switching
        // legacy/current (or an app update) re-extracts, while a repeated launch does not.
        extractArchiveOnce("bcn", bcnFile, internalLeegaoBcn, false, rootDir, null, skipBcnVersionFile);

        if (adrenoToolsDriverId != "System") {
            AdrenotoolsManager adrenotoolsManager = new AdrenotoolsManager(this);
            adrenotoolsManager.setDriverById(envVars, imageFs, adrenoToolsDriverId);
        }

        String vulkanVersion = graphicsDriverConfig.get("vulkanVersion");
        if (vulkanVersion == null || vulkanVersion.isEmpty()) vulkanVersion = "1.3";
        // The caller picks 1.1..1.4; the wrapper takes "major.minor.patch", so append the driver's
        // patch level. A driver that reports only two components must not crash this string index.
        String driverVersion = GPUInformation.getVulkanVersion(adrenoToolsDriverId, this);
        String[] parts = driverVersion != null ? driverVersion.split("\\.") : new String[0];
        String vulkanVersionPatch = parts.length > 2 ? parts[2] : "0";
        vulkanVersion = vulkanVersion + "." + vulkanVersionPatch;
        envVars.put("WRAPPER_VK_VERSION", vulkanVersion);

        String blacklistedExtensions = graphicsDriverConfig.get("blacklistedExtensions");
        envVars.put("WRAPPER_EXTENSION_BLACKLIST", blacklistedExtensions);

        String gpuName = graphicsDriverConfig.get("gpuName");
        String dxvkVersion = dxwrapperConfig.get("version");
        if (!gpuName.equals("Device") && !dxvkVersion.equals("1.11.1-sarek")) {
            envVars.put("WRAPPER_DEVICE_NAME", gpuName);
            envVars.put("WRAPPER_DEVICE_ID", WineD3DConfigDialog.getDeviceIdFromGPUName(this, gpuName));
            envVars.put("WRAPPER_VENDOR_ID", WineD3DConfigDialog.getVendorIdFromGPUName(this, gpuName));
        }

        String maxDeviceMemory = graphicsDriverConfig.get("maxDeviceMemory");
        if (maxDeviceMemory != null && Integer.parseInt(maxDeviceMemory) > 0)
            envVars.put("WRAPPER_VMEM_MAX_SIZE", maxDeviceMemory);
        
        String presentMode = graphicsDriverConfig.get("presentMode");
        if (presentMode.contains("immediate")) {
            envVars.put("WRAPPER_MAX_IMAGE_COUNT", "1");
        }
        envVars.put("MESA_VK_WSI_PRESENT_MODE", presentMode);

        String resourceType = graphicsDriverConfig.get("resourceType");
        envVars.put("WRAPPER_RESOURCE_TYPE", resourceType);
        // VKD3D-Proton draws its own HUD (DX12 games never see DXVK_HUD). On unless the container
        // sets it; the keys mirror DXVK's: device/driver, fps, memory, GPU load, version, API.
        if (!envVars.has("VKD3D_HUD") || envVars.get("VKD3D_HUD").isEmpty())
            envVars.put("VKD3D_HUD", "developer,fps,memory,gpuload,version,api");

        String syncFrame = graphicsDriverConfig.get("syncFrame");
        if (syncFrame.equals("1"))
            envVars.put("MESA_VK_WSI_DEBUG", "forcesync");

        String disablePresentWait = graphicsDriverConfig.get("disablePresentWait");
        envVars.put("WRAPPER_DISABLE_PRESENT_WAIT", disablePresentWait);
        String bcnEmulation = graphicsDriverConfig.getOrDefault("bcnEmulation", "auto");
        switch (bcnEmulation) {
            case "auto" -> envVars.put("WRAPPER_EMULATE_BCN", "3");
            case "full" -> envVars.put("WRAPPER_EMULATE_BCN", "2");
            case "none" -> envVars.put("WRAPPER_EMULATE_BCN", "0");
            default -> envVars.put("WRAPPER_EMULATE_BCN", "1");
        }

        String bcnEmulationCache = graphicsDriverConfig.getOrDefault("bcnEmulationCache", "1");
        envVars.put("WRAPPER_USE_BCN_CACHE", bcnEmulationCache);

        // ENABLE_BCN_COMPUTE loads the layer, DISABLE_BCN_COMPUTE force-stops it (both builds). Qualcomm devices
        // already handle BC natively (Adreno/Turnip), so the layer is skipped there even when enabled.
        boolean bcnEnabled = !"0".equals(graphicsDriverConfig.getOrDefault("bcnEnabled", "1"))
                && GPUInformation.getVendorID(null, null) != 0x5143;
        envVars.put(bcnEnabled ? "ENABLE_BCN_COMPUTE" : "DISABLE_BCN_COMPUTE", "1");
        if (!bcnEnabled) return;
        if (bcnLegacy) {
            // The September build: BC textures are transcoded to one chosen format at a quality preset. Same env
            // vars the old BCn settings set (auto compute mode, preset only when not auto).
            envVars.put("BCN_COMPUTE_AUTO", "1");
            String transcode = graphicsDriverConfig.getOrDefault("bcnTranscode", "astc");
            envVars.put(transcode.equals("etc2") ? "BCN_TRANSCODE_TO_ETC2" : transcode.equals("etc1") ? "BCN_TRANSCODE_TO_ETC1" : "BCN_TRANSCODE_TO_ASTC", "1");
            String quality = graphicsDriverConfig.getOrDefault("bcnQuality", "auto");
            if (!quality.equals("auto")) envVars.put("BCN_QUALITY_PRESET", quality);
        } else {
            // The current build (bcn_layer_env.txt): BCN_NATIVE stays at its default (on; off is debug-only and
            // breaks BC textures on stock Mali). BCN_NATIVE_DIRECT=0 is the slower staging-buffer upload, a
            // compatibility fallback for drivers that mishandle the direct one.
            // BCN_COMPUTE_AUTO lets the layer pick per texture; "full" emulation forces compute.
            envVars.put("BCN_COMPUTE_AUTO", "full".equals(bcnEmulation) ? "0" : "1");
            if ("1".equals(graphicsDriverConfig.getOrDefault("bcnKeepRaw", "0"))) envVars.put("BCN_KEEP_RAW", "1");
            if ("0".equals(graphicsDriverConfig.getOrDefault("bcnNativeDirect", "1"))) envVars.put("BCN_NATIVE_DIRECT", "0");
        }
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (inputControlsView != null) {
            boolean handled = inputControlsView.onGenericMotionEvent(event);
            if (handled) return true;
        }

        boolean handledByWinHandler = false;
        if (winHandler != null) {
            handledByWinHandler = winHandler.onGenericMotionEvent(event);
            if (handledByWinHandler) return true;
        }

        boolean handledByTouchpadView = false;
        if (touchpadView != null) {
            handledByTouchpadView = touchpadView.onExternalMouseEvent(event);
            if (handledByTouchpadView) return true;
        }

        return super.dispatchGenericMotionEvent(event);
    }


    private static final int RECAPTURE_DELAY_MS = 10000; // 10 seconds

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (inputControlsView != null && inputControlsView.onKeyEvent(event)) {
            return true;
        }

        // Handle the PlayStation or Xbox Home button to open the drawer
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            if (event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_MODE || event.getKeyCode() == KeyEvent.KEYCODE_HOME || event.getKeyCode() == KeyEvent.KEYCODE_BUTTON_SELECT) {
                boolean handled = (winHandler != null && winHandler.onKeyEvent(event)) && (xServer != null && xServer.keyboard.onKeyEvent(event));
                return true;
            }
        }

        // Fallback to existing input handling
        return (!winHandler.onKeyEvent(event) && xServer.keyboard.onKeyEvent(event)) ||
                (!ExternalController.isGameController(event.getDevice()) && super.dispatchKeyEvent(event));
    }

    public InputControlsView getInputControlsView() {
        return inputControlsView;
    }

    private static final String TAG = "DXWrapperExtraction";

    private void extractDXWrapperFiles(String dxwrapper) {
        final String[] dlls = {"d3d10.dll", "d3d10_1.dll", "d3d10core.dll", "d3d11.dll", "d3d12.dll", "d3d12core.dll", "d3d8.dll", "d3d9.dll", "dxgi.dll", "ddraw.dll", "d3dimm.dll"};

        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX + "/drive_c/windows");

        if (dxwrapper.contains("dxvk")) {
            Log.d(TAG, "Extracting DXVK wrapper files, version: " + dxwrapper);

            String dxvkWrapper = dxwrapper.split(";")[0];
            String vkd3dWrapper = dxwrapper.split(";")[1];
            String ddrawrapper = dxwrapper.split(";")[2];
            
            ContentProfile dxvkProfile = contentsManager.getProfileByEntryName(dxvkWrapper);
            if (dxvkProfile != null) {
                Log.d(TAG, "Applying user-defined DXVK content profile: " + dxvkWrapper);
                contentsManager.applyContent(dxvkProfile);
            } else {
                Log.d(TAG, "Extracting fallback DXVK .tzst archive: " + dxvkWrapper);
                if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "dxwrapper/" + dxvkWrapper + ".tzst", windowsDir, onExtractFileListener))
                    Log.e(TAG, "DXVK not found, neither installed nor built in: " + dxvkWrapper);

                if (compareVersion(dxvkWrapper, "2.4") < 0) {
                    Log.d(TAG, "Extracting d8vk as part of DXVK version " + dxvkWrapper);
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "dxwrapper/d8vk-" + DefaultVersion.D8VK + ".tzst", windowsDir, onExtractFileListener);
                }
            }

            if (vkd3dWrapper.contains("None")) {
                Log.d(TAG, "No VKD3D has been selected, restoring original d3d12");
                restoreOriginalDllFiles(new String[]{"d3d12.dll", "d3d12core.dll"});
            }
            else {
                ContentProfile vkd3dProfile = contentsManager.getProfileByEntryName(vkd3dWrapper);
                if (vkd3dProfile != null) {
                    Log.d(TAG, "Applying user-defined VKD3D content profile: " + vkd3dWrapper);
                    contentsManager.applyContent(vkd3dProfile);
                } else {
                    Log.d(TAG, "Extracting fallback VKD3D .tzst archive: " + vkd3dWrapper);
                    if (!TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "dxwrapper/" + vkd3dWrapper + ".tzst", windowsDir, onExtractFileListener))
                        Log.e(TAG, "VKD3D not found, neither installed nor built in: " + vkd3dWrapper);
                }
            }

            Log.d(TAG, "Extracting nglide wrapper");
            TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "ddrawrapper/nglide.tzst", windowsDir, onExtractFileListener);

            if (ddrawrapper.contains("None")) {
                Log.d(TAG, "No DDRaw wrapper has been selected, restoring original ddraw files");
                restoreOriginalDllFiles(new String[]{ "ddraw.dll", "d3dimm.dll" });
            }
            else {
                if (ddrawrapper.equals("cnc-ddraw"))
                    envVars.put("CNC_DDRAW_CONFIG_FILE", "C:\\windows\\syswow64\\ddraw.ini");

                Log.d(TAG, "Extracting ddrawrapper " + ddrawrapper);
                TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "ddrawrapper/" + ddrawrapper + ".tzst", windowsDir, onExtractFileListener);
            }

            Log.d(TAG, "Finished extraction of DXVK wrapper files, version: " + dxwrapper);
        } else if (dxwrapper.contains("wined3d")) {
            Log.d(TAG, "Restoring original DLL files for wined3d.");
            restoreOriginalDllFiles(dlls);
        }
    }

    private static int compareVersion(String varA, String varB) {
        int[] a = parseSemverLoose(varA);
        int[] b = parseSemverLoose(varB);

        if (a[0] != b[0]) return a[0] - b[0];
        if (a[1] != b[1]) return a[1] - b[1];
        return a[2] - b[2];
    }

    private static final Pattern SEMVER_LOOSE =
            Pattern.compile("(\\d+)\\.(\\d+)(?:\\.(\\d+))?");

    private static int[] parseSemverLoose(String s) {
        if (s == null) return new int[]{0, 0, 0};

        Matcher m = SEMVER_LOOSE.matcher(s);

        String g1 = null, g2 = null, g3 = null;
        while (m.find()) {
            g1 = m.group(1);
            g2 = m.group(2);
            g3 = m.group(3);
        }

        if (g1 == null || g2 == null) {
            return new int[]{0, 0, 0};
        }

        int major = safeParseInt(g1);
        int minor = safeParseInt(g2);
        int patch = safeParseInt(g3);
        return new int[]{major, minor, patch};
    }

    private static int safeParseInt(String s) {
        if (s == null || s.isEmpty()) return 0;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }
    
    private void extractWinComponentFiles() {
        Log.d("XServerDisplayActivity", "Extracting WinComponents");
        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX+"/drive_c/windows");
        File systemRegFile = new File(rootDir, ImageFs.WINEPREFIX+"/system.reg");

        try {
            JSONObject wincomponentsJSONObject = new JSONObject(FileUtils.readString(this, "wincomponents/wincomponents.json"));
            ArrayList<String> dlls = new ArrayList<>();
            String wincomponents = shortcut != null ? shortcut.getExtra("wincomponents", container.getWinComponents()) : container.getWinComponents();

            Iterator<String[]> oldWinComponentsIter = new KeyValueSet(container.getExtra("wincomponents", Container.FALLBACK_WINCOMPONENTS)).iterator();

            for (String[] wincomponent : new KeyValueSet(wincomponents)) {
                if (wincomponent[1].equals(oldWinComponentsIter.next()[1]) && !firstTimeBoot) continue;
                String identifier = wincomponent[0];
                boolean useNative = wincomponent[1].equals("1");

                if (useNative) {
                    TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "wincomponents/"+identifier+".tzst", windowsDir, onExtractFileListener);
                }
                else {
                    JSONArray dlnames = wincomponentsJSONObject.getJSONArray(identifier);
                    for (int i = 0; i < dlnames.length(); i++) {
                        String dlname = dlnames.getString(i);
                        dlls.add(!dlname.endsWith(".exe") ? dlname+".dll" : dlname);
                    }
                }
                Log.d("XServerDisplayActivity", "Setting wincomponent " + identifier + " to " + String.valueOf(useNative));
                WineUtils.overrideWinComponentDlls(this, container, identifier, useNative);
                WineUtils.setWinComponentRegistryKeys(systemRegFile, identifier, useNative, this);
            }

            if (!dlls.isEmpty()) restoreOriginalDllFiles(dlls.toArray(new String[0]));
        }
        catch (JSONException e) {}
    }

    private void restoreOriginalDllFiles(final String... dlls) {
        File rootDir = imageFs.getRootDir();
        File windowsDir = new File(rootDir, ImageFs.WINEPREFIX+"/drive_c/windows");
        File system32dlls = null;
        File syswow64dlls = null;

        if (wineInfo.isArm64EC())
            system32dlls = new File(imageFs.getWinePath() + "/lib/wine/aarch64-windows");
        else
            system32dlls = new File(imageFs.getWinePath() + "/lib/wine/x86_64-windows");

        syswow64dlls = new File(imageFs.getWinePath() + "/lib/wine/i386-windows");


        for (String dll : dlls) {
            File srcFile = new File(system32dlls, dll);
            File dstFile = new File(windowsDir, "system32/" + dll);
            FileUtils.copy(srcFile, dstFile);
            srcFile = new File(syswow64dlls, dll);
            dstFile = new File(windowsDir, "syswow64/" + dll);
            FileUtils.copy(srcFile, dstFile);
        }
   }

    /**
     * A shortcut target written by any of the app's flows, as one real Windows path:
     * escapeFileDOSPath quadruples separators and escapes spaces ({@code \\\\}, {@code \ }),
     * quotes added by other writers are dropped, and directories staged under an ASCII alias
     * are still resolved by healStagedExePath afterwards.
     */
    private static String normalizeShortcutPath(String path) {
        if (path == null || path.isEmpty()) return "";
        String value = path.trim();
        while (value.length() >= 2 && value.charAt(0) == '"' && value.charAt(value.length() - 1) == '"')
            value = value.substring(1, value.length() - 1);
        String fourSlashes = new String(new char[]{'\\', '\\', '\\', '\\'});
        while (value.contains(fourSlashes)) value = value.replace(fourSlashes, "\\");
        // A doubled separator is what escapeDOSPath leaves; Windows paths never need it.
        while (value.contains("\\\\")) value = value.replace("\\\\", "\\");
        return value.replace("\\ ", " ");
    }

    /** One argv word for ProcessHelper.splitCommand: spaces only, escaped as `\ `. */
    private static String escapeCommandPath(String path) {
        return path.replace(" ", "\\ ");
    }

    /**
     * Shortcuts written for a non-ASCII game folder point at an ASCII alias
     * ({@code localgames/stage/game_<hash>/game.exe}). Running the alias makes Unity look for
     * {@code game_Data} instead of the real {@code <name>_Data}, which is the "data folder
     * missing" error. Resolve the symlink when the real path is still ANSI-safe, so old
     * shortcuts launch the exe under its own name again.
     */
    private String healStagedExePath(String windowsPath) {
        try {
            if (windowsPath == null) return "";
            if (!windowsPath.toLowerCase(java.util.Locale.ROOT).startsWith("z:")) return windowsPath;
            String relative = windowsPath.substring(2).replace('\\', '/');
            while (relative.startsWith("/")) relative = relative.substring(1);
            if (relative.isEmpty()) return windowsPath;
            File file = new File(imageFs.getRootDir(), relative);
            if (!file.exists()) return windowsPath;
            File root = imageFs.getRootDir().getCanonicalFile();
            File canonical = file.getCanonicalFile();
            if (!canonical.getPath().startsWith(root.getPath() + File.separator)) return windowsPath;
            String canonicalRelative = canonical.getPath().substring(root.getPath().length() + 1)
                    .replace(File.separatorChar, '/');
            for (int i = 0; i < canonicalRelative.length(); i++) {
                char c = canonicalRelative.charAt(i);
                if (c >= 128 || c == ' ') return windowsPath;
            }
            return "Z:\\" + canonicalRelative.replace('/', '\\');
        } catch (Throwable t) {
            return windowsPath;
        }
    }

    private String getWineStartCommand() {
        // Initialize overrideEnvVars if not already done
        EnvVars envVars = getOverrideEnvVars();

        // Define default arguments
        String args = "";

        if (shortcut != null) {
            String execArgs = shortcut.getExtra("execArgs");
            boolean gtaOpt = shortcut.getExtra("gtaOptimization", "0").equals("1") || (container != null && container.getExtra("gtaOptimization", "0").equals("1"));
            String gtaArgs = " -fullscreen -DX10 -novsync -forcehighpriority -noprecache -noShaderCache -nopostfx -nomemrestrict -norestrictions -anisotropicQualityLevel 0 -shaderQuality 0 -postFX 0 -reflectionQuality 0 -grassQuality 0 -particleQuality 0 -noInGameDOF -cityDensity 0.2 -lodScale 0.0 -pedLodBias 0.0 -vehicleLodBias 0.0";
            if (gtaOpt && !execArgs.contains("-nomemrestrict")) {
                execArgs = execArgs + gtaArgs;
            }
            execArgs = !execArgs.isEmpty() ? " " + execArgs : "";

            if (shortcut.path.endsWith(".lnk")) {
                args += "\"" + shortcut.path + "\"" + execArgs;
            } else {
                // Old store shortcuts were written with escapeFileDOSPath, which quadruples every
                // separator and turns a space into a literal `\ `; other flows write a raw path.
                // Normalize both to one real Windows path first.
                String exePath = normalizeShortcutPath(shortcut.path);
                exePath = healStagedExePath(exePath);
                String exeDir = FileUtils.getDirname(exePath);
                String filename = FileUtils.getName(exePath);

                // Winlator-Ludashi's proven argument form: /dir carries the directory with its
                // spaces backslash-escaped (ProcessHelper.splitCommand turns `\ ` into one literal
                // space inside a single argv element), and the quoted argument is the bare file
                // name. Passing the FULL path quoted instead makes wine re-quote the argv element,
                // so winhandler/ShellExecuteExA receives lpFile with quote characters still in it
                // and every shortcut whose path contains a space fails with "file not found".
                args += (exeDir.isEmpty() ? "" : "/dir " + escapeCommandPath(exeDir) + " ")
                        + "\"" + filename + "\"" + execArgs;
            }
        } else {
            // Append EXTRA_EXEC_ARGS from overrideEnvVars if it exists
            if (envVars.has("EXTRA_EXEC_ARGS")) {
                args += " " + envVars.get("EXTRA_EXEC_ARGS");
                envVars.remove("EXTRA_EXEC_ARGS"); // Remove the key after use
            } else {
                args += "\"wfm.exe\"";
            }
        }
        // Construct the final command
        String command = "winhandler.exe " + args;

        return command;
    }

    private String getExecutable() {
        String filename = "";
        if (shortcut != null) {
            filename = FileUtils.getName(shortcut.path);
        }
        else
            filename = "wfm.exe";
        return filename;
    }


    public XServer getXServer() {
        return xServer;
    }

    public WinHandler getWinHandler() {
        return winHandler;
    }

    public XServerView getXServerView() {
        return xServerView;
    }

    public Container getContainer() {
        return container;
    }

    public void setDXWrapper(String dxwrapper) {
        this.dxwrapper = dxwrapper;
    }

    public EnvVars getOverrideEnvVars() {
        if (overrideEnvVars == null) {
            overrideEnvVars = new EnvVars();
        }
        return overrideEnvVars;
    }

    private void changeWineAudioDriver() {
        if (!audioDriver.equals(container.getExtra("audioDriver"))) {
            File rootDir = imageFs.getRootDir();
            File userRegFile = new File(rootDir, ImageFs.WINEPREFIX+"/user.reg");
            try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
                if (audioDriver.equals("alsa")) {
                    registryEditor.setStringValue("Software\\Wine\\Drivers", "Audio", "alsa");
                }
                else if (audioDriver.contains("pulse")) {
                    registryEditor.setStringValue("Software\\Wine\\Drivers", "Audio", "pulse");
                }
            }
            container.putExtra("audioDriver", audioDriver);
            container.saveData();
        }
    }

    /**
     * With the RandR extension present, Wine's emulated mode list and mode set let games switch resolution
     * in-game (no real mode change happens; Wine resizes the fullscreen window). Only for Wine builds with XRandR.
     */
    private void applyWineModeEmulation() {
        final String x11DriverKey = "Software\\Wine\\X11 Driver";
        final boolean xrandrCapable = isSelectedWineXrandrCapable();
        // Wine 10/11's winex11 opens an EGL window surface by default (x11drv_main.c:
        // use_egl = TRUE). This Gladio X server rejects that surface (BadWindow right after
        // MapWindow), so explorer drops the desktop window - the session runs and never shows
        // anything. WinlatorMali does not hit this because its Wine 9 has no EGL surface path;
        // for Wine 10+ put the driver back on GLX (with WINE_X11FORCEGLX=1 in the environment).
        final boolean forceGlxWindowSurfaces = isSelectedWineEglSurfaceCapable();
        File userRegFile = new File(imageFs.getRootDir(), ImageFs.WINEPREFIX + "/user.reg");

        try (WineRegistryEditor registryEditor = new WineRegistryEditor(userRegFile)) {
            if (xrandrCapable) {
                registryEditor.setStringValue(x11DriverKey, "EmulateModelist", "Y");
                registryEditor.setStringValue(x11DriverKey, "EmulateModeset", "Y");
            } else {
                registryEditor.removeValue(x11DriverKey, "EmulateModelist");
                registryEditor.removeValue(x11DriverKey, "EmulateModeset");
            }
            if (forceGlxWindowSurfaces) {
                registryEditor.setStringValue(x11DriverKey, "UseEGL", "N");
            } else {
                registryEditor.removeValue(x11DriverKey, "UseEGL");
            }
        }
        Log.d("XServerDisplayActivity", "Wine mode emulation " + (xrandrCapable ? "enabled" : "skipped (Wine has no XRandR)")
                + ", winex11 window surfaces = " + (forceGlxWindowSurfaces ? "GLX (Wine 10+)" : "layer default"));
    }

    /**
     * True for Wine 10/11's winex11, which creates EGL window surfaces
     * (x11drv_egl_surface_create). That Mesa EGL/GLX surface is rejected by this
     * custom Gladio X server (BadWindow right after MapWindow), so explorer drops
     * the desktop window. Proton/Wine 9 has no such path, which is why it boots
     * with Mesa Zink. For such layers the bundled Gladio GLX client is deployed
     * instead, whatever the OpenGL setting says.
     */
    private boolean isSelectedWineEglSurfaceCapable() {
        if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return false;
        File winex11 = findWineX11Unix(wineInfo.path);
        if (winex11 != null && fileContainsAny(winex11, "x11drv_egl_surface_create", "UseEGL")) return true;
        // A stripped build may carry neither string, yet winex11 has defaulted to EGL window
        // surfaces since Wine 10. Treat a 10+ layer as EGL-capable so it still gets the Gladio GLX
        // client and UseEGL=N instead of silently taking a surface this server cannot present.
        return wineMajorVersion() >= 10;
    }

    /** The layer's winex11 unix library, whichever ABI directory this build uses. */
    private static File findWineX11Unix(String path) {
        for (String abi : new String[]{"aarch64-unix", "x86_64-unix", "i386-unix"}) {
            File winex11 = new File(path, "lib/wine/" + abi + "/winex11.so");
            if (winex11.isFile()) return winex11;
        }
        return null;
    }

    /** Major version of the selected layer ("10.0" -> 10, "11" -> 11); -1 when unknown. */
    private int wineMajorVersion() {
        if (wineInfo == null || wineInfo.version == null) return -1;
        String version = wineInfo.version.trim();
        int i = 0;
        while (i < version.length() && Character.isDigit(version.charAt(i))) i++;
        if (i == 0) return -1;
        try {
            return Integer.parseInt(version.substring(0, i));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private boolean isSelectedWineXrandrCapable() {
        if (wineInfo == null || wineInfo.path == null || wineInfo.path.isEmpty()) return false;

        File winex11 = findWineX11Unix(wineInfo.path);
        return winex11 != null
                && fileContainsAny(winex11, "libXrandr.so", "RRQueryVersion")
                && !fileContainsAny(winex11, "XRandR support not compiled in.");
    }

    private static boolean fileContainsAny(File file, String... markers) {
        byte[][] needles = new byte[markers.length][];
        int maxNeedle = 0;
        for (int i = 0; i < markers.length; i++) {
            needles[i] = markers[i].getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            maxNeedle = Math.max(maxNeedle, needles[i].length);
        }

        final int chunkSize = 64 * 1024;
        byte[] buffer = new byte[chunkSize + maxNeedle];
        int carry = 0;
        try (java.io.FileInputStream input = new java.io.FileInputStream(file)) {
            int read;
            while ((read = input.read(buffer, carry, chunkSize)) > 0) {
                int length = carry + read;
                for (byte[] needle : needles) {
                    if (indexOf(buffer, length, needle) >= 0) return true;
                }
                // Keep the tail so a marker split across chunks is still found.
                carry = Math.min(maxNeedle - 1, length);
                System.arraycopy(buffer, length - carry, buffer, 0, carry);
            }
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    private static int indexOf(byte[] data, int length, byte[] needle) {
        outer:
        for (int i = 0; i <= length - needle.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    /** Lets RandR report the panel's real refresh rates instead of a fixed 60 Hz. */
    private void advertisePanelRefreshRates() {
        RandrExtension randr = xServer.getExtension(RandrExtension.MAJOR_OPCODE);
        if (randr == null) return;

        android.view.Display display = getWindowManager().getDefaultDisplay();
        java.util.TreeSet<Short> distinct = new java.util.TreeSet<>(java.util.Collections.reverseOrder());
        for (android.view.Display.Mode mode : display.getSupportedModes()) {
            distinct.add((short)Math.round(mode.getRefreshRate()));
        }
        if (distinct.isEmpty()) return;

        short[] rates = new short[distinct.size()];
        int index = 0;
        for (short hz : distinct) rates[index++] = hz;
        randr.setRefreshRates(rates, (short)Math.round(display.getRefreshRate()));
    }

    private void applyGeneralPatches(Container container) {
        File rootDir = imageFs.getRootDir();
        TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "container_pattern_common.tzst", rootDir);
        TarCompressorUtils.extract(TarCompressorUtils.Type.ZSTD, this, "pulseaudio.tzst", new File(getFilesDir(), "pulseaudio"));
        WineUtils.applySystemTweaks(this, wineInfo);
        container.putExtra("graphicsDriver", null);
        container.putExtra("desktopTheme", null);
    }

    private void assignTaskAffinity(Window window) {
        if (taskAffinityMask == 0 || taskAffinityMaskWoW64 == 0) return;
        int processId = window.getProcessId();
        String className = window.getClassName();
        int processAffinity = window.isWoW64() ? taskAffinityMaskWoW64 : taskAffinityMask;

        if (processId > 0) {
            winHandler.setProcessAffinity(processId, processAffinity);
        }
        else if (!className.isEmpty()) {
            winHandler.setProcessAffinity(window.getClassName(), processAffinity);
        }
    }

    /** X++ maps windows inside C++: the native listener forwards pid / class here. */
    public void assignNativeTaskAffinity(int processId, String className, boolean wow64) {
        if (taskAffinityMask == 0 || taskAffinityMaskWoW64 == 0) return;
        int processAffinity = wow64 ? taskAffinityMaskWoW64 : taskAffinityMask;
        if (processId > 0) {
            winHandler.setProcessAffinity(processId, processAffinity);
        }
        else if (className != null && !className.isEmpty()) {
            winHandler.setProcessAffinity(className, processAffinity);
        }
    }

    private void changeFrameRatingVisibility(Window window, Property property) {
        if (frameRating == null) return;

        if (property != null) {
            String propName = property.nameAsString();
            if (propName.contains("_MESA_DRV")) {
                if (frameRatingWindowId == -1 || window.isApplicationWindow()) {
                    if (frameRatingWindowId != window.id) {
                        frameRatingWindowId = window.id;
                        Log.d("XServerDisplayActivity", "HUD owner is now " + window.getName());
                    }
                }
            }
            if (propName.contains("_MESA_DRV_ENGINE_NAME")) {
                runOnUiThread(() -> frameRating.onRendererDetected(property.toString()));
            }
        }
        else if (frameRatingWindowId != -1 && frameRatingWindowId == window.id) {
            frameRatingWindowId = -1;
            runOnUiThread(() -> frameRating.onRendererGone());
        }
    }

    private void registerGyroscope() {
        if (sensorManager != null) {
            Sensor gyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            if (gyroscope != null) {
                sensorManager.registerListener(this, gyroscope, SensorManager.SENSOR_DELAY_GAME);
            }
        }
    }

    private void unregisterGyroscope() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
            if (winHandler != null) {
                winHandler.setGyroRightStick(0, 0);
                winHandler.setGyroLeftStick(0, 0);
                xServer.keyboard.setKeyRelease(Binding.KEY_UP.keycode.id);
                xServer.keyboard.setKeyRelease(Binding.KEY_DOWN.keycode.id);
                xServer.keyboard.setKeyRelease(Binding.KEY_LEFT.keycode.id);
                xServer.keyboard.setKeyRelease(Binding.KEY_RIGHT.keycode.id);
            }
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_GYROSCOPE && isGyroEnabled) {
            if (winHandler == null) return;

            // Activation Mode Checking
            // 0: Always
            // 1: Touch Screen / Touchpad
            // 2: Left Trigger (LT / ADS)
            // 3: Right Trigger (RT)
            // 4: Right Stick (RS)
            boolean active = true;
            if (gyroActivationMode == 1) { // Touch Screen / Touchpad
                active = touchpadView != null && touchpadView.isFingerDown();
            } else if (gyroActivationMode == 2) { // Left Trigger (LT / ADS)
                boolean ltPressed = false;
                if (inputControlsView != null && inputControlsView.getProfile() != null) {
                    GamepadState vState = inputControlsView.getProfile().getGamepadState();
                    if (vState.triggerL >= 0.5f || vState.isPressed((int)ExternalController.IDX_BUTTON_L2)) ltPressed = true;
                }
                if (!ltPressed) {
                    for (ExternalController controller : winHandler.getControllers().values()) {
                        if (controller.state.triggerL >= 0.5f || controller.state.isPressed((int)ExternalController.IDX_BUTTON_L2) ||
                            controller.remappedState.triggerL >= 0.5f || controller.remappedState.isPressed((int)ExternalController.IDX_BUTTON_L2)) {
                            ltPressed = true;
                            break;
                        }
                    }
                }
                active = ltPressed;
            } else if (gyroActivationMode == 3) { // Right Trigger (RT)
                boolean rtPressed = false;
                if (inputControlsView != null && inputControlsView.getProfile() != null) {
                    GamepadState vState = inputControlsView.getProfile().getGamepadState();
                    if (vState.triggerR >= 0.5f || vState.isPressed((int)ExternalController.IDX_BUTTON_R2)) rtPressed = true;
                }
                if (!rtPressed) {
                    for (ExternalController controller : winHandler.getControllers().values()) {
                        if (controller.state.triggerR >= 0.5f || controller.state.isPressed((int)ExternalController.IDX_BUTTON_R2) ||
                            controller.remappedState.triggerR >= 0.5f || controller.remappedState.isPressed((int)ExternalController.IDX_BUTTON_R2)) {
                            rtPressed = true;
                            break;
                        }
                    }
                }
                active = rtPressed;
            } else if (gyroActivationMode == 4) { // Right Stick / RS
                boolean rsActive = false;
                for (ExternalController controller : winHandler.getControllers().values()) {
                    if (Math.abs(controller.state.thumbRX) > 0.2f || Math.abs(controller.state.thumbRY) > 0.2f ||
                        controller.state.isPressed((int)ExternalController.IDX_BUTTON_R3)) {
                        rsActive = true;
                        break;
                    }
                }
                active = rsActive;
            }

            if (!active) {
                if (gyroTarget == 1) winHandler.setGyroRightStick(0, 0);
                else if (gyroTarget == 2) winHandler.setGyroLeftStick(0, 0);
                return;
            }

            float axisX = event.values[0] - gyroBiasX;
            float axisY = event.values[1] - gyroBiasY;

            // Accidental protection: ignore extreme spikes
            if (Math.abs(axisX) > 10.0f || Math.abs(axisY) > 10.0f) return;

            // Apply Deadzone
            if (Math.abs(axisX) < gyroDeadzone) axisX = 0;
            if (Math.abs(axisY) < gyroDeadzone) axisY = 0;

            // Apply Smoothing (Low-pass filter)
            float alpha = 1.0f - gyroSmoothing;
            filteredGyroX = filteredGyroX * (1.0f - alpha) + axisX * alpha;
            filteredGyroY = filteredGyroY * (1.0f - alpha) + axisY * alpha;

            // Apply Inversion
            float procX = gyroInvertX ? -filteredGyroX : filteredGyroX;
            float procY = gyroInvertY ? -filteredGyroY : filteredGyroY;

            // Apply Dynamic Acceleration Curves
            float rawSpeed = (float) Math.sqrt(procX * procX + procY * procY);
            float accelFactor = 1.0f;
            if (gyroCurve == 1) { // Enhanced (Exponential)
                accelFactor = 0.6f + 1.8f * (rawSpeed / (rawSpeed + 1.2f));
            } else if (gyroCurve == 2) { // Sigmoid S-Curve
                float sig = 1.0f / (1.0f + (float) Math.exp(-2.5f * (rawSpeed - 0.8f)));
                accelFactor = Math.max(0.4f, sig * 1.8f);
            }

            float finalX = procX * gyroSensitivityX * accelFactor;
            float finalY = procY * gyroSensitivityY * accelFactor;

            // Target Dispatch:
            // 0: Mouse Look
            // 1: Right Stick (Camera)
            // 2: Left Stick (Steering)
            // 3: Arrow Keys
            if (gyroTarget == 0) { // Mouse Look
                int dx = (int) (-finalX * 30);
                int dy = (int) (finalY * 30);

                if (dx != 0 || dy != 0) {
                    if (xServer.isRelativeMouseMovement()) {
                        if (winHandler != null) winHandler.mouseEvent(MouseEventFlags.MOVE, dx, dy, 0);
                    } else {
                        xServer.injectPointerMoveDelta(dx, dy);
                    }
                }
            } else if (gyroTarget == 1) { // Right Stick (Camera)
                float rx = -finalX * 1.5f;
                float ry = finalY * 1.5f;
                if (winHandler != null) winHandler.setGyroRightStick(rx, ry);
            } else if (gyroTarget == 2) { // Left Stick (Steering)
                float lx = -finalX * 1.5f;
                float ly = finalY * 1.5f;
                if (winHandler != null) winHandler.setGyroLeftStick(lx, ly);
            } else if (gyroTarget == 3) { // Arrow Keys
                float threshold = 0.3f / Math.max(gyroSensitivityX, 0.1f);
                if (-finalX > threshold) xServer.keyboard.setKeyPress(Binding.KEY_RIGHT.keycode.id, 0);
                else if (-finalX < -threshold) xServer.keyboard.setKeyPress(Binding.KEY_LEFT.keycode.id, 0);
                else {
                    xServer.keyboard.setKeyRelease(Binding.KEY_LEFT.keycode.id);
                    xServer.keyboard.setKeyRelease(Binding.KEY_RIGHT.keycode.id);
                }

                if (finalY > threshold) xServer.keyboard.setKeyPress(Binding.KEY_DOWN.keycode.id, 0);
                else if (finalY < -threshold) xServer.keyboard.setKeyPress(Binding.KEY_UP.keycode.id, 0);
                else {
                    xServer.keyboard.setKeyRelease(Binding.KEY_UP.keycode.id);
                    xServer.keyboard.setKeyRelease(Binding.KEY_DOWN.keycode.id);
                }
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    private static ArrayAdapter<String> createThemedSpinnerAdapter(android.content.Context context, java.util.List<String> items, boolean isDarkMode) {
        int itemTextColor = isDarkMode ? android.graphics.Color.WHITE : android.graphics.Color.BLACK;
        return new ArrayAdapter<String>(context, android.R.layout.simple_spinner_dropdown_item, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                if (v instanceof TextView) {
                    ((TextView) v).setTextColor(itemTextColor);
                    ((TextView) v).setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                }
                return v;
            }

            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parent) {
                View v = super.getDropDownView(position, convertView, parent);
                if (v instanceof TextView) {
                    ((TextView) v).setTextColor(itemTextColor);
                }
                return v;
            }
        };
    }

    private static ArrayAdapter<String> createThemedSpinnerAdapter(android.content.Context context, String[] items, boolean isDarkMode) {
        return createThemedSpinnerAdapter(context, java.util.Arrays.asList(items), isDarkMode);
    }
}




