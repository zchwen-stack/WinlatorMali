package com.winlator.cmod.store;

import android.app.AlertDialog;
import android.Manifest;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.MotionEvent;
import android.system.ErrnoException;
import android.system.Os;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.PagerSnapHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.winlator.cmod.R;
import com.winlator.cmod.ThemeManager;
import com.winlator.cmod.ThemePreset;
import com.winlator.cmod.container.Container;
import com.winlator.cmod.container.ContainerManager;
import com.winlator.cmod.core.ExeIconExtractor;
import com.winlator.cmod.core.StringUtils;
import com.winlator.cmod.widget.GlassWindowEffects;
import com.winlator.cmod.widget.PlayStationWaveBackgroundView;
import com.winlator.cmod.xenvironment.ImageFs;

import java.io.File;
import java.io.BufferedReader;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;

public final class SteamStoreActivity extends AppCompatActivity
        implements SteamRepository.Listener, SteamAuthManager.Listener,
    SteamQrAuthManager.Listener, SteamStorefront.Listener, SteamBadgeService.Listener,
        SteamNewsService.Listener {
    private static final String PREFERENCE_SELECTED_TAB = "steam_selected_tab";
    private static final String PREFERENCE_LOGIN_PROMPT_DISMISSED =
            "steam_login_prompt_dismissed";
    private static final int REQUEST_CHAT_NOTIFICATION_PERMISSION = 2401;
    private static final String STEAM_CLIENT_CONTAINER_PREFIX = "steam_client_container_";
    private static final String STEAM_PENDING_OFFICIAL_INSTALL_PREFIX =
            "steam_pending_official_install_";
    private static final String STEAM_SETUP_URL =
            "https://cdn.akamai.steamstatic.com/client/installer/SteamSetup.exe";
    private static final long MAX_STEAM_SETUP_BYTES = 32L * 1024L * 1024L;

    private final SteamRepository repository = SteamRepository.getInstance();
    private final ExecutorService steamClientInstallerExecutor =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "SteamClientSetup");
                thread.setDaemon(true);
                return thread;
            });
    /**
     * Library scans walk the client's own folders; they get their own worker so a scan can never
     * queue in front of an install (or the other way round) on the installer thread.
     */
    private final ExecutorService steamLibraryExecutor =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "SteamLibraryScan");
                thread.setDaemon(true);
                return thread;
            });
    private static final long OFFICIAL_SCAN_INTERVAL_MS = 15_000L;
    private long lastOfficialScanAt;
    private final android.os.Handler storeTimeoutHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable storeTimeout;
    /** Sections that already answered for the current store request; keeps the counter honest. */
    private final java.util.Set<String> storeAnsweredSections = new java.util.HashSet<>();
    private final SteamAuthManager authManager = new SteamAuthManager();
    private final SteamQrAuthManager qrAuthManager = new SteamQrAuthManager();
    private SteamStorefront storefront;
    private final List<SteamGame> games = new ArrayList<>();
    /**
     * Apps the Steam client has installed that this store's database does not own (installed by the
     * client itself, or carried over from another device). Shown in the library tab as-is; never
     * written to the database, because a row there would claim an ownership the account may lack.
     */
    private final List<SteamGame> libraryExtras = new ArrayList<>();
    private final List<SteamGame> filteredGames = new ArrayList<>();
    private final java.util.LinkedHashMap<String, List<SteamStorefront.StoreItem>> storeSections =
            new java.util.LinkedHashMap<>();
    private final java.util.Set<Integer> freeGameRequests = new java.util.HashSet<>();
    private TextView statusView;
    private TextView accountView;
    private LinearLayout loginPanel;
    private LinearLayout accountPanel;
    private EditText usernameInput;
    private EditText passwordInput;
    private Button loginButton;
    private Button qrLoginButton;
    private ProgressBar progressBar;
    private RecyclerView gameList;
    private GameAdapter adapter;
    private RecyclerView friendList;
    private FriendAdapter friendAdapter;
    private TextView friendNotificationStatus;
    private final List<SteamFriend> friends = new ArrayList<>();
    private RecyclerView downloadList;
    private DownloadAdapter downloadAdapter;
    private final List<SteamDownload> downloads = new ArrayList<>();
    private String libraryFilter = "All";
    private TextView storeMessage;
    private ProgressBar storeProgress;
    private EditText storeSearchInput;
    private Button storeHomeButton;
    private LinearLayout storeSectionsContainer;
    private ScrollView storePage;
    private String currentSearchQuery;
    private int storeRequestsRemaining;
    private int storeRequestGeneration;
    private boolean storeLoaded;
    private boolean steamInitializationFailed;
    private boolean officialInstallScanRunning;
    private int initialSelectedTab;
    private LinearLayout steamNavBar;
    private final List<LinearLayout> steamNavItems = new ArrayList<>();
    private int selectedSteamTab;
    private FrameLayout pageContainer;
    private View libraryPage;
    private View friendsPage;
    private View profilePage;
    private View downloadsPage;
    private View newsPage;
    private View achievementsPage;
    private LinearLayout achievementGameChoices;
    private TextView achievementsSummary;
    private RecyclerView achievementList;
    private AchievementAdapter achievementAdapter;
    private final List<SteamAchievement> achievementItems = new ArrayList<>();
    private final List<SteamBadge> badges = new ArrayList<>();
    private final SteamBadgeService badgeService = new SteamBadgeService();
    private final SteamNewsService newsService = new SteamNewsService();
    private boolean badgesLoaded;
    private boolean badgesLoading;
    private String accountLevel = "";
    private String accountXp = "";
    private RecyclerView badgeList;
    private BadgeAdapter badgeAdapter;
    private TextView badgesSummary;
    private RecyclerView newsList;
    private NewsAdapter newsAdapter;
    private TextView newsStatus;
    private LinearLayout newsArticlePage;
    private ImageView newsArticleImage;
    private TextView newsArticleTitle;
    private TextView newsArticleDate;
    private TextView newsArticleContent;
    private final List<SteamNewsItem> newsItems = new ArrayList<>();
    private boolean newsLoaded;
    private int selectedAchievementAppId;
    private TextView profileName;
    private TextView profileId;
    private TextView profileStatus;
    private TextView profileAvatarFallback;
    private ImageView profileAvatar;
    private TextView profileLevel;
    private LinearLayout profileBadgeContainer;
    private LinearLayout profileStatsRow;
    private long activeChatSteamId;
    private TextView activeChatTranscript;
    private final java.util.Map<Long, StringBuilder> chatHistory = new java.util.HashMap<>();
    private AlertDialog qrDialog;
    private ImageView qrImage;
    private TextView qrStatus;
    private FrameLayout activityRoot;
    private LinearLayout headerPanel;
    private PlayStationWaveBackgroundView playstationBackdrop;
    private String profileAvatarRequestUrl;
    private AlertDialog loginDialog;
    private AlertDialog reconnectDialog;
    private boolean loginPromptDismissed;
    private boolean activityResumed;
    private final android.os.Handler promotionHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final android.os.Handler reconnectHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable reconnectVerification;
    private RecyclerView promotionCarousel;
    private Runnable promotionAutoSlide;
    private RecyclerView.OnScrollListener promotionScrollListener;

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        // Comfortable click on every tappable control of the main UI (REMAKE-RC9 TV-style UI).
        com.winlator.cmod.core.UiSounds.onTouch(this, event);
        return super.dispatchTouchEvent(event);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyActivityTheme(this, false);
        super.onCreate(savedInstanceState);
        int restoredTab = savedInstanceState == null
                ? PreferenceManager.getDefaultSharedPreferences(this)
                .getInt(PREFERENCE_SELECTED_TAB, 0)
                : savedInstanceState.getInt(PREFERENCE_SELECTED_TAB, 0);
        initialSelectedTab = restoredTab >= 3 && restoredTab <= 4
                ? restoredTab - 1 : restoredTab >= 6 ? 0 : restoredTab;
        loginPromptDismissed = PreferenceManager.getDefaultSharedPreferences(this)
                .getBoolean(PREFERENCE_LOGIN_PROMPT_DISMISSED, false);
        String setupError = null;
        try {
            storefront = new SteamStorefront(this);
            SteamConnectionService.start(this);
            repository.initialize(this);
        } catch (RuntimeException e) {
            Log.e("SteamStoreActivity", "无法初始化 Steam", e);
            steamInitializationFailed = true;
            setupError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }

        repository.addListener(this);
        buildLayout();
        statusView.setOnClickListener(view -> {
            if (!repository.isLoggedIn() && repository.isConnected()) {
                loginPromptDismissed = false;
                PreferenceManager.getDefaultSharedPreferences(this).edit()
                        .remove(PREFERENCE_LOGIN_PROMPT_DISMISSED).apply();
                showLoginDialog();
            }
        });
        refreshState();
        prepareSteamLite();
        if (setupError != null) {
            setBusy(false, "Steam 安装失败：" + setupError);
        } else if (!repository.isConnected()) {
            showReconnectDialog();
        } else if (!repository.isLoggedIn()) {
            showLoginDialog();
        }
    }

    /**
     * Unpacks the bundled SteamLite package once, off the UI thread. Nothing about it needs the
     * network, and doing it here (instead of lazily on the first Real-Steam launch) means the
     * 19 MB asset is actually used by the build that ships it, and the user sees its state in the
     * Windows Steam dialog.
     */
    private void prepareSteamLite() {
        if (SteamLite.isInstalled(this)) return;
        steamClientInstallerExecutor.execute(() -> {
            boolean ok = SteamLite.ensureInstalled(this);
            Log.i("SteamStoreActivity", "SteamLite " + SteamLite.bundledLabel()
                    + (ok ? " 已解包" : " 解包失败：" + SteamLite.lastError()));
        });
    }

    private void startRequestedSteamClientInstall() {
        int containerId = getIntent().getIntExtra("install_official_steam_container_id", 0);
        if (containerId <= 0) return;
        getIntent().removeExtra("install_official_steam_container_id");
        Container container = new ContainerManager(this).getContainerById(containerId);
        if (container == null) {
            setBusy(false, "找不到所选容器，无法安装 Steam。");
            return;
        }
        int appId = getIntent().getIntExtra("install_official_steam_app_id", 0);
        boolean bridgeOnly = getIntent().getBooleanExtra("install_official_steam_bridge", false);
        getIntent().removeExtra("install_official_steam_bridge");
        if (appId > 0 && !bridgeOnly) {
            PreferenceManager.getDefaultSharedPreferences(this).edit()
                    .putInt(STEAM_CLIENT_CONTAINER_PREFIX + appId, containerId)
                    .putBoolean(STEAM_PENDING_OFFICIAL_INSTALL_PREFIX + appId, true)
                    .apply();
        }
        setBusy(false, bridgeOnly
                ? "正在为该容器下载 Steam。完成设置后请重新启动快捷方式。"
                : "正在下载官方 Steam 安装程序，你需要完成 "
                + "安装并登录一次 Steam。");
        downloadAndLaunchSteamSetup(container);
    }

    @Override
    protected void onDestroy() {
        repository.removeListener(this);
        authManager.cancel();
        qrAuthManager.cancel();
        badgeService.cancel();
        newsService.cancel();
        steamClientInstallerExecutor.shutdownNow();
        steamLibraryExecutor.shutdownNow();
        storeTimeoutHandler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        ThemeManager.applyGlassBackdropEffect(this);
        if (playstationBackdrop != null) playstationBackdrop.setAnimationEnabled(true);
        if (!steamInitializationFailed) {
            showReconnectDialog();
            SteamConnectionService.start(this);
            if (repository.isConnected()) {
                if (reconnectVerification != null) {
                    reconnectHandler.removeCallbacks(reconnectVerification);
                }
                reconnectVerification = () -> {
                    reconnectVerification = null;
                    if (!activityResumed || !repository.isConnected()) return;
                    dismissReconnectDialog();
                    if (!repository.isLoggedIn()) showLoginDialog();
                };
                reconnectHandler.postDelayed(reconnectVerification, 650L);
            }
        } else if (!repository.isConnected()) {
            showReconnectDialog();
        } else if (!repository.isLoggedIn()) {
            showLoginDialog();
        }
        schedulePromotionAutoSlide();
    }

    private void showLoginDialog() {
        if (isFinishing() || loginPromptDismissed || repository.isLoggedIn()
                || !repository.isConnected()) return;
        if (reconnectDialog != null && reconnectDialog.isShowing()) reconnectDialog.dismiss();
        if (loginDialog != null) {
            if (loginDialog.isShowing()) return;
            loginDialog = null;
        }
        android.view.ViewParent loginPanelParent = loginPanel.getParent();
        if (loginPanelParent instanceof ViewGroup) {
            ((ViewGroup) loginPanelParent).removeView(loginPanel);
        }
        AlertDialog loginAlertDialog = new AlertDialog.Builder(this)
                .setTitle("登录 Steam")
                .setView(loginPanel)
                .setNegativeButton("关闭", (dialog, which) -> {
                    loginPromptDismissed = true;
                    PreferenceManager.getDefaultSharedPreferences(this).edit()
                            .putBoolean(PREFERENCE_LOGIN_PROMPT_DISMISSED, true).apply();
                    statusView.setText("点此登录 Steam");
                })
                .create();
        loginDialog = loginAlertDialog;
        loginAlertDialog.setOnDismissListener(ignored -> {
            android.view.ViewParent parent = loginPanel.getParent();
            if (parent instanceof ViewGroup) ((ViewGroup) parent).removeView(loginPanel);
            if (loginDialog == loginAlertDialog) loginDialog = null;
        });
        loginAlertDialog.setOnShowListener(ignored -> {
            styleFullBlurDialog(loginAlertDialog);
            if (loginAlertDialog.getWindow() != null) {
                loginAlertDialog.getWindow().setSoftInputMode(
                        android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
                loginAlertDialog.getWindow().setLayout(
                        getResources().getDisplayMetrics().widthPixels - dp(36),
                        ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        });
        loginAlertDialog.show();
    }

    private void showReconnectDialog() {
        if (isFinishing()) return;
        if (reconnectDialog != null && reconnectDialog.isShowing()) return;
        if (loginDialog != null && loginDialog.isShowing()) loginDialog.dismiss();

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(8), dp(4), dp(8), dp(8));
        LinearLayout connectionRow = new LinearLayout(this);
        connectionRow.setGravity(Gravity.CENTER_VERTICAL);
        ProgressBar spinner = new ProgressBar(this);
        spinner.setIndeterminate(true);
        connectionRow.addView(spinner, new LinearLayout.LayoutParams(dp(36), dp(36)));
        TextView message = new TextView(this);
        message.setText(repository.isConnected()
                ? "正在验证 Steam 连接…" : "正在连接 Steam…");
        message.setTextSize(15);
        LinearLayout.LayoutParams messageParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
        messageParams.leftMargin = dp(14);
        connectionRow.addView(message, messageParams);
        content.addView(connectionRow);
        TextView networkHint = new TextView(this);
        networkHint.setText("若卡住，请先关闭再打开 Wi-Fi 或移动数据，"
                + "然后点「重试连接」。");
        networkHint.setTextSize(12);
        networkHint.setTextColor(0xFFCCD5E2);
        networkHint.setPadding(dp(4), dp(10), dp(4), dp(2));
        content.addView(networkHint);
        reconnectDialog = new AlertDialog.Builder(this)
                .setTitle("正在重新连接 Steam")
                .setView(content)
                .setPositiveButton("重试连接", null)
                .setCancelable(false)
                .create();
        reconnectDialog.setOnShowListener(dialog -> {
            styleFullBlurDialog(reconnectDialog);
            reconnectDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
                message.setText("正在重试连接 Steam…");
                SteamConnectionService.start(this);
            });
            if (reconnectDialog.getWindow() != null) {
                reconnectDialog.getWindow().setLayout(
                        getResources().getDisplayMetrics().widthPixels - dp(36),
                        ViewGroup.LayoutParams.WRAP_CONTENT);
            }
        });
        reconnectDialog.show();
    }

    private void dismissReconnectDialog() {
        if (reconnectVerification != null) {
            reconnectHandler.removeCallbacks(reconnectVerification);
            reconnectVerification = null;
        }
        if (reconnectDialog != null && reconnectDialog.isShowing()) reconnectDialog.dismiss();
    }

    private void dismissLoginDialog() {
        if (loginDialog != null && loginDialog.isShowing()) loginDialog.dismiss();
    }

    private void continuePendingOfficialSteamInstall() {
        android.content.SharedPreferences preferences =
                PreferenceManager.getDefaultSharedPreferences(this);
        Map<String, ?> savedPreferences = preferences.getAll();
        for (String key : savedPreferences.keySet()) {
            if (!key.startsWith(STEAM_PENDING_OFFICIAL_INSTALL_PREFIX)) continue;
            int appId;
            try {
                appId = Integer.parseInt(key.substring(
                        STEAM_PENDING_OFFICIAL_INSTALL_PREFIX.length()));
            } catch (NumberFormatException e) {
                Log.w("SteamStoreActivity", "忽略无效的待处理 Steam 安装键：" + key, e);
                preferences.edit().remove(key).apply();
                continue;
            }
            int containerId = preferences.getInt(STEAM_CLIENT_CONTAINER_PREFIX + appId, -1);
            Container container = new ContainerManager(this).getContainerById(containerId);
            if (container == null) {
                Log.w("SteamStoreActivity", "待处理的 Steam 安装没有有效容器：" + appId);
                preferences.edit().remove(key).apply();
                continue;
            }
            try {
                File steamExe = findOfficialSteamClient(container);
                if (steamExe == null) continue;
                preferences.edit().remove(key).apply();
                launchSteamCommand(container, steamExe, "steam://install/" + appId,
                        "安装 Steam 游戏 " + appId);
                setBusy(false, "已打开 Steam 继续安装游戏，如需登录请登录。");
            } catch (IOException e) {
                Log.e("SteamStoreActivity", "无法继续待处理的官方 Steam 安装", e);
                setBusy(false, "无法继续 Steam 安装：" + e.getMessage());
            }
        }
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        if (promotionAutoSlide != null) {
            promotionHandler.removeCallbacks(promotionAutoSlide);
        }
        if (playstationBackdrop != null) playstationBackdrop.setAnimationEnabled(false);
        super.onPause();
    }

    private void buildLayout() {
        boolean landscape = isLandscapeLayout();
        activityRoot = new FrameLayout(this);
        playstationBackdrop = new PlayStationWaveBackgroundView(this);
        playstationBackdrop.setId(R.id.GlassBackdrop);
        activityRoot.addView(playstationBackdrop, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(landscape ? 6 : 12);
        root.setPadding(padding, padding, padding, dp(landscape ? 3 : 6));

        headerPanel = new LinearLayout(this);
        headerPanel.setOrientation(LinearLayout.VERTICAL);
        headerPanel.setPadding(dp(landscape ? 10 : 16), dp(landscape ? 5 : 12),
                dp(landscape ? 10 : 16), dp(landscape ? 3 : 8));
        TextView heading = new TextView(this);
        heading.setText("Steam");
        heading.setTextSize(landscape ? 18 : 24);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        headerPanel.addView(heading, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        statusView = new TextView(this);
        statusView.setText("正在连接 Steam…");
        statusView.setPadding(0, dp(5), 0, dp(5));
        headerPanel.addView(statusView);

        progressBar = new ProgressBar(this);
        progressBar.setIndeterminate(true);
        progressBar.setVisibility(View.GONE);
        headerPanel.addView(progressBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(3)));
        root.addView(headerPanel, glassPanelParams(0));

        loginPanel = new LinearLayout(this);
        loginPanel.setOrientation(LinearLayout.VERTICAL);
        loginPanel.setPadding(dp(4), dp(2), dp(4), dp(2));
        TextView loginHint = new TextView(this);
        loginHint.setText("登录 Steam 以加载游戏库");
        loginHint.setTextSize(14);
        loginHint.setPadding(dp(2), 0, dp(2), dp(10));
        loginPanel.addView(loginHint);
        usernameInput = new EditText(this);
        usernameInput.setSingleLine(true);
        usernameInput.setHint("Steam 账号名");
        usernameInput.setTextColor(ThemeManager.getOnSurfaceTextColor(this));
        usernameInput.setHintTextColor(ThemeManager.getSelectedPreset(this).onSurfaceVariant);
        usernameInput.setTextSize(16);
        usernameInput.setMinHeight(dp(50));
        usernameInput.setMinimumHeight(dp(50));
        usernameInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        loginPanel.addView(usernameInput);

        passwordInput = new EditText(this);
        passwordInput.setSingleLine(true);
        passwordInput.setHint("密码");
        passwordInput.setTextColor(ThemeManager.getOnSurfaceTextColor(this));
        passwordInput.setHintTextColor(ThemeManager.getSelectedPreset(this).onSurfaceVariant);
        passwordInput.setTextSize(16);
        passwordInput.setMinHeight(dp(50));
        passwordInput.setMinimumHeight(dp(50));
        passwordInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        passwordInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams passwordParams = glassPanelParams(dp(8));
        loginPanel.addView(passwordInput, passwordParams);

        loginButton = new Button(this);
        loginButton.setText("登录 Steam");
        loginButton.setAllCaps(false);
        loginButton.setMinHeight(dp(48));
        loginButton.setMinimumHeight(dp(48));
        loginButton.setBackground(glassSurface(12));
        loginButton.setOnClickListener(view -> submitLogin());
        LinearLayout.LayoutParams loginButtonParams = glassPanelParams(dp(10));
        loginPanel.addView(loginButton, loginButtonParams);
        qrLoginButton = new Button(this);
        qrLoginButton.setText("使用二维码登录");
        qrLoginButton.setAllCaps(false);
        qrLoginButton.setMinHeight(dp(48));
        qrLoginButton.setMinimumHeight(dp(48));
        qrLoginButton.setBackground(glassSurface(12));
        qrLoginButton.setOnClickListener(view -> startQrLogin());
        loginPanel.addView(qrLoginButton, glassPanelParams(dp(6)));

        accountPanel = new LinearLayout(this);
        accountPanel.setOrientation(LinearLayout.VERTICAL);
        accountPanel.setPadding(dp(14), dp(10), dp(14), dp(8));
        accountView = new TextView(this);
        accountPanel.addView(accountView);
        LinearLayout controls = new LinearLayout(this);
        controls.setGravity(Gravity.END);
        Button logoutButton = new Button(this);
        logoutButton.setText("退出登录");
        logoutButton.setAllCaps(false);
        logoutButton.setTextSize(12);
        logoutButton.setMinHeight(dp(42));
        logoutButton.setMinimumHeight(dp(42));
        logoutButton.setBackground(rectangularButton(0x332D394D, 0x553D4C64));
        logoutButton.setOnClickListener(view -> confirmLogout());
        LinearLayout.LayoutParams logoutButtonParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        controls.addView(logoutButton, logoutButtonParams);
        accountPanel.addView(controls);
        pageContainer = new FrameLayout(this);
        LinearLayout.LayoutParams pageParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1);
        pageParams.topMargin = dp(landscape ? 2 : 5);
        root.addView(pageContainer, pageParams);

        libraryPage = new LinearLayout(this);
        ((LinearLayout) libraryPage).setOrientation(LinearLayout.VERTICAL);
        TextView disclaimer = new TextView(this);
        disclaimer.setText("下载的游戏会直接在所选 Winlator " +
                "容器中启动。仍须满足 Steam 账号所有权与游戏 DRM 要求。");
        disclaimer.setTextSize(12);
        disclaimer.setPadding(dp(12), dp(8), dp(12), dp(8));
        ((LinearLayout) libraryPage).addView(disclaimer, glassPanelParams(0));
        disclaimer.setBackground(glassSurface(16));
        if (landscape) disclaimer.setVisibility(View.GONE);

        LinearLayout libraryTools = new LinearLayout(this);
        libraryTools.setOrientation(LinearLayout.VERTICAL);
        HorizontalScrollView filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setGravity(Gravity.CENTER_VERTICAL);
        String[] filters = {"All games", "Installed", "Not installed"};
        for (String filter : filters) {
            Button filterButton = new Button(this);
            filterButton.setAllCaps(false);
            filterButton.setText(trFilter(filter));
            filterButton.setTextSize(11);
            filterButton.setMinHeight(dp(42));
            filterButton.setMinimumHeight(dp(42));
            filterButton.setPadding(dp(4), 0, dp(4), 0);
            filterButton.setOnClickListener(view -> {
                libraryFilter = filter;
                updateLibraryFilterButtons(filterRow, filters);
                applyLibraryFilters();
            });
            LinearLayout.LayoutParams filterParams = new LinearLayout.LayoutParams(dp(112), dp(42));
            filterParams.setMargins(dp(3), dp(4), dp(3), dp(4));
            filterRow.addView(filterButton, filterParams);
        }
        filterScroll.addView(filterRow);
        libraryTools.addView(filterScroll);

        // The client itself: Bannerlator's model has no bundled Steam, so the one action that used
        // to be implicit (the client was inside the APK) needs an explicit entry now.
        LinearLayout clientRow = new LinearLayout(this);
        clientRow.setOrientation(LinearLayout.HORIZONTAL);
        clientRow.setGravity(Gravity.CENTER_VERTICAL);
        Button clientButton = new Button(this);
        clientButton.setAllCaps(false);
        clientButton.setText("Steam 客户端");
        clientButton.setTextSize(11);
        clientButton.setMinHeight(dp(40));
        clientButton.setMinimumHeight(dp(40));
        clientButton.setPadding(dp(10), 0, dp(10), 0);
        clientButton.setOnClickListener(view -> showSteamClientDialog());
        LinearLayout.LayoutParams clientParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        clientParams.setMargins(dp(3), dp(2), dp(3), dp(4));
        clientRow.addView(clientButton, clientParams);

        // Local games: pick a folder (copy it into the imagefs) or name an in-imagefs path; the
        // entries then show up in this library with shortcut / Real Steam actions.
        Button importLocalButton = new Button(this);
        importLocalButton.setAllCaps(false);
        importLocalButton.setText("导入本地游戏");
        importLocalButton.setTextSize(11);
        importLocalButton.setMinHeight(dp(40));
        importLocalButton.setMinimumHeight(dp(40));
        importLocalButton.setPadding(dp(10), 0, dp(10), 0);
        importLocalButton.setOnClickListener(view -> importLocalGame());
        LinearLayout.LayoutParams importParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        importParams.setMargins(dp(3), dp(2), dp(3), dp(4));
        clientRow.addView(importLocalButton, importParams);

        // Depot download region (Steam CellID, default China) plus optional proxy / extra hosts.
        // Applied by SteamCdnHelper on logon and on every depot download.
        Button cdnButton = new Button(this);
        cdnButton.setAllCaps(false);
        cdnButton.setText("下载节点");
        cdnButton.setTextSize(11);
        cdnButton.setMinHeight(dp(40));
        cdnButton.setMinimumHeight(dp(40));
        cdnButton.setPadding(dp(10), 0, dp(10), 0);
        cdnButton.setOnClickListener(view -> SteamCdnHelper.showSettingsDialog(this));
        LinearLayout.LayoutParams cdnParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        cdnParams.setMargins(dp(3), dp(2), dp(3), dp(4));
        clientRow.addView(cdnButton, cdnParams);

        HorizontalScrollView clientScroll = new HorizontalScrollView(this);
        clientScroll.setHorizontalScrollBarEnabled(false);
        clientScroll.addView(clientRow);
        libraryTools.addView(clientScroll);
        ((LinearLayout) libraryPage).addView(libraryTools, glassPanelParams(dp(3)));

        gameList = new RecyclerView(this);
        gameList.setClipToPadding(false);
        gameList.setPadding(dp(3), dp(2), dp(3), dp(8));
        gameList.setLayoutManager(new GridLayoutManager(this, gameColumnCount()));
        gameList.addItemDecoration(new GameCardSpacing(dp(7)));
        adapter = new GameAdapter();
        gameList.setAdapter(adapter);
        updateLibraryFilterButtons(filterRow, filters);
        ((LinearLayout) libraryPage).addView(gameList, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        storePage = createStorePage();
        profilePage = createProfilePage();
        downloadsPage = createDownloadsPage();
        pageContainer.addView(storePage, matchParentParams());
        pageContainer.addView(libraryPage, matchParentParams());
        pageContainer.addView(profilePage, matchParentParams());
        pageContainer.addView(downloadsPage, matchParentParams());
        friendsPage = createFriendsPage();
        pageContainer.addView(friendsPage, matchParentParams());
        newsPage = createNewsPage();
        pageContainer.addView(newsPage, matchParentParams());
        root.addView(createSteamBottomNavigation(), glassPanelParams(dp(landscape ? 2 : 5)));

        activityRoot.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        activityRoot.setBackgroundColor(ThemeManager.getBackgroundColor(this));
        setContentView(activityRoot);
        ThemeManager.applyThemeToView(activityRoot, this);
        applySteamShadowPolicy(activityRoot);
        headerPanel.setBackground(glassSurface(18));
        loginPanel.setBackground(null);
        accountPanel.setBackground(glassSurface(18));
        int editTextBackground = ThemeManager.isDarkMode(this)
                ? R.drawable.edit_text_dark : R.drawable.edit_text;
        usernameInput.setBackgroundResource(editTextBackground);
        passwordInput.setBackgroundResource(editTextBackground);
        int selectedTab = initialSelectedTab;
        if (selectedTab < 0 || selectedTab >= steamNavItems.size()) selectedTab = 0;
        if (!repository.isLoggedIn() && selectedTab > 1 && selectedTab != 5) selectedTab = 0;
        updateSteamNavigation(selectedTab);
        showSteamTab(selectedTab);
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        if (steamNavBar != null) {
            outState.putInt(PREFERENCE_SELECTED_TAB, selectedSteamTab);
        }
        super.onSaveInstanceState(outState);
    }

    @Override
    public void onBackPressed() {
        if (newsArticlePage != null && newsArticlePage.getVisibility() == View.VISIBLE) {
            showNewsList();
            return;
        }
        super.onBackPressed();
    }

    private View createSteamBottomNavigation() {
        boolean landscape = isLandscapeLayout();
        steamNavBar = new LinearLayout(this);
        steamNavBar.setGravity(Gravity.CENTER);
        steamNavBar.setPadding(dp(4), dp(landscape ? 2 : 5), dp(4), dp(landscape ? 2 : 5));
        steamNavBar.setBackground(glassSurface(18));
        int[] icons = {
                android.R.drawable.ic_menu_view,
                android.R.drawable.ic_menu_agenda,
                android.R.drawable.ic_menu_myplaces,
                android.R.drawable.ic_menu_save,
                android.R.drawable.ic_menu_send,
                android.R.drawable.ic_menu_info_details
        };
        String[] labels = {"商店", "游戏库", "个人资料", "下载", "好友", "资讯"};
        for (int i = 0; i < labels.length; i++) {
            final int position = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(dp(1), dp(2), dp(1), dp(2));
            ImageView icon = new ImageView(this);
            icon.setImageResource(icons[i]);
            item.addView(icon, new LinearLayout.LayoutParams(dp(20), dp(20)));
            TextView label = new TextView(this);
            label.setText(labels[i]);
            label.setTextSize(9);
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            labelParams.topMargin = dp(2);
            item.addView(label, labelParams);
            item.setOnClickListener(view -> selectSteamTab(position));
            steamNavBar.addView(item, new LinearLayout.LayoutParams(0, dp(landscape ? 40 : 48), 1));
            steamNavItems.add(item);
        }
        return steamNavBar;
    }

    private void selectSteamTab(int position) {
        if (position < 0 || position >= steamNavItems.size()) return;
        selectedSteamTab = position;
        PreferenceManager.getDefaultSharedPreferences(this).edit()
                .putInt(PREFERENCE_SELECTED_TAB, position).apply();
        updateSteamNavigation(position);
        showSteamTab(position);
    }

    private void updateSteamNavigation(int position) {
        selectedSteamTab = position;
        int accent = ThemeManager.getAccentColor(this);
        for (int i = 0; i < steamNavItems.size(); i++) {
            LinearLayout item = steamNavItems.get(i);
            int color = i == position ? accent : ThemeManager.getSelectedPreset(this).onSurfaceVariant;
            item.setAlpha(i == position ? 1f : 0.78f);
            ImageView icon = (ImageView) item.getChildAt(0);
            TextView label = (TextView) item.getChildAt(1);
            icon.setColorFilter(color);
            label.setTextColor(color);
        }
    }

    private ScrollView createStorePage() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(2), dp(2), dp(2), dp(12));

        LinearLayout searchControls = new LinearLayout(this);
        searchControls.setOrientation(LinearLayout.VERTICAL);
        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(0, 0, 0, 0);
        storeSearchInput = new EditText(this);
        storeSearchInput.setSingleLine(true);
        storeSearchInput.setHint("搜索 Steam 商店");
        storeSearchInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        storeSearchInput.setBackgroundResource(ThemeManager.isDarkMode(this)
                ? R.drawable.edit_text_dark : R.drawable.edit_text);
        searchRow.addView(storeSearchInput, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button searchButton = new Button(this);
        searchButton.setAllCaps(false);
        searchButton.setText("搜索");
        searchButton.setMinWidth(dp(86));
        searchButton.setMinimumWidth(dp(86));
        searchButton.setOnClickListener(view -> searchStore());
        LinearLayout.LayoutParams searchButtonParams = new LinearLayout.LayoutParams(
                dp(92), dp(48));
        searchButtonParams.leftMargin = dp(6);
        searchRow.addView(searchButton, searchButtonParams);
        searchControls.addView(searchRow);
        storeHomeButton = new Button(this);
        storeHomeButton.setText("返回商店首页");
        storeHomeButton.setAllCaps(false);
        storeHomeButton.setVisibility(View.GONE);
        storeHomeButton.setBackground(rectangularButton(0x332D394D, 0x553D4C64));
        storeHomeButton.setOnClickListener(view -> loadStoreHome());
        LinearLayout.LayoutParams homeButtonParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        homeButtonParams.topMargin = dp(6);
        searchControls.addView(storeHomeButton, homeButtonParams);
        content.addView(searchControls, glassPanelParams(0));
        storeSearchInput.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchStore();
                return true;
            }
            return false;
        });

        storeProgress = new ProgressBar(this);
        storeProgress.setIndeterminate(true);
        storeProgress.setVisibility(View.GONE);
        content.addView(storeProgress, glassPanelParams(dp(6)));
        storeMessage = new TextView(this);
        storeMessage.setTextSize(12);
        storeMessage.setPadding(dp(10), dp(6), dp(10), dp(6));
        storeMessage.setVisibility(View.GONE);
        content.addView(storeMessage, glassPanelParams(dp(4)));
        storeSectionsContainer = new LinearLayout(this);
        storeSectionsContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sectionsParams = glassPanelParams(0);
        content.addView(storeSectionsContainer, sectionsParams);

        scrollView.addView(content);
        return scrollView;
    }

    private View createFriendsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        LinearLayout notificationPanel = new LinearLayout(this);
        notificationPanel.setOrientation(LinearLayout.VERTICAL);
        notificationPanel.setPadding(dp(12), dp(8), dp(12), dp(8));
        notificationPanel.setBackground(glassSurface(16));
        friendNotificationStatus = new TextView(this);
        friendNotificationStatus.setTextSize(12);
        notificationPanel.addView(friendNotificationStatus);
        Button notificationSettings = new Button(this);
        notificationSettings.setText("启用 / 配置安卓聊天提醒");
        notificationSettings.setAllCaps(false);
        notificationSettings.setOnClickListener(view -> openChatNotificationSettings());
        notificationPanel.addView(notificationSettings, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));
        page.addView(notificationPanel);
        friendList = new RecyclerView(this);
        friendList.setLayoutManager(new LinearLayoutManager(this));
        friendList.setClipToPadding(false);
        friendList.setPadding(0, dp(4), 0, dp(8));
        friendAdapter = new FriendAdapter();
        friendList.setAdapter(friendAdapter);
        page.addView(friendList, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        updateFriendNotificationStatus();
        return page;
    }

    private void updateFriendNotificationStatus() {
        if (friendNotificationStatus == null) return;
        boolean enabled = NotificationManagerCompat.from(this).areNotificationsEnabled();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.NotificationManager manager =
                    getSystemService(android.app.NotificationManager.class);
            android.app.NotificationChannel channel = manager == null ? null
                    : manager.getNotificationChannel(SteamConnectionService.CHAT_CHANNEL_ID);
            enabled &= channel == null
                    || channel.getImportance() != android.app.NotificationManager.IMPORTANCE_NONE;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            enabled &= ActivityCompat.checkSelfPermission(this,
                    Manifest.permission.POST_NOTIFICATIONS)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }
        friendNotificationStatus.setText(enabled
                ? "聊天已就绪：点好友旁的「聊天」即可。安卓通知与游戏内提醒已启用。"
                : "点好友旁的「聊天」发消息。安卓提醒当前被禁止，请在下方开启。");
    }

    private void openChatNotificationSettings() {
        if (Build.VERSION.SDK_INT >= 33 && ActivityCompat.checkSelfPermission(this,
                Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    REQUEST_CHAT_NOTIFICATION_PERMISSION);
            return;
        }

        Intent settingsIntent;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settingsIntent = new Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName())
                    .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,
                            SteamConnectionService.CHAT_CHANNEL_ID);
        } else {
            settingsIntent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(Uri.parse("package:" + getPackageName()));
        }
        startActivity(settingsIntent);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CHAT_NOTIFICATION_PERMISSION) {
            updateFriendNotificationStatus();
            if (grantResults.length > 0
                    && grantResults[0] != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "请在安卓应用设置中允许通知，以接收聊天提醒。",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private View createProfilePage() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(2), dp(2), dp(2), dp(14));

        FrameLayout profileCard = new FrameLayout(this);
        profileCard.setBackground(glassSurface(22));
        profileCard.setClipToOutline(true);

        LinearLayout identity = new LinearLayout(this);
        identity.setOrientation(LinearLayout.VERTICAL);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        identity.setPadding(dp(112), dp(4), dp(14), dp(4));
        FrameLayout.LayoutParams identityParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(106), Gravity.TOP);
        identityParams.topMargin = dp(10);
        profileCard.addView(identity, identityParams);
        profileName = new TextView(this);
        profileName.setTextSize(22);
        profileName.setTextColor(ThemeManager.getOnSurfaceTextColor(this));
        profileName.setTypeface(null, android.graphics.Typeface.BOLD);
        profileName.setMaxLines(1);
        profileName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        identity.addView(profileName);
        profileStatus = new TextView(this);
        profileStatus.setTextColor(ThemeManager.getSelectedPreset(this).onSurfaceVariant);
        profileStatus.setTextSize(13);
        identity.addView(profileStatus);

        LinearLayout idPill = new LinearLayout(this);
        idPill.setGravity(Gravity.CENTER_VERTICAL);
        idPill.setPadding(dp(9), dp(3), dp(5), dp(3));
        idPill.setBackground(glassSurface(10));
        profileId = new TextView(this);
        profileId.setTextSize(11);
        profileId.setTextColor(ThemeManager.getOnSurfaceTextColor(this));
        profileId.setSingleLine(true);
        profileId.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        idPill.addView(profileId, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView copyId = new TextView(this);
        copyId.setText("复制");
        copyId.setTextColor(ThemeManager.getAccentColor(this));
        copyId.setTypeface(null, android.graphics.Typeface.BOLD);
        copyId.setPadding(dp(8), dp(5), dp(4), dp(5));
        copyId.setOnClickListener(view -> copySteamId());
        idPill.addView(copyId);
        LinearLayout.LayoutParams idParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        idParams.topMargin = dp(5);
        identity.addView(idPill, idParams);

        FrameLayout avatarWrap = new FrameLayout(this);
        GradientDrawable avatarFrame = new GradientDrawable();
        avatarFrame.setShape(GradientDrawable.OVAL);
        avatarFrame.setColor(ThemeManager.getPrimaryColor(this));
        avatarFrame.setStroke(dp(3), ThemeManager.getDividerColor(this));
        avatarWrap.setBackground(avatarFrame);
        profileAvatar = new ImageView(this);
        profileAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        profileAvatar.setClipToOutline(true);
        avatarWrap.addView(profileAvatar, new FrameLayout.LayoutParams(dp(88), dp(88)));
        profileAvatarFallback = new TextView(this);
        profileAvatarFallback.setGravity(Gravity.CENTER);
        profileAvatarFallback.setTextColor(ThemeManager.getOnSurfaceTextColor(this));
        profileAvatarFallback.setTextSize(28);
        profileAvatarFallback.setTypeface(null, android.graphics.Typeface.BOLD);
        avatarWrap.addView(profileAvatarFallback, new FrameLayout.LayoutParams(dp(88), dp(88)));
        FrameLayout.LayoutParams avatarParams = new FrameLayout.LayoutParams(
                dp(94), dp(94), Gravity.TOP | Gravity.START);
        avatarParams.setMargins(dp(12), dp(16), 0, 0);
        profileCard.addView(avatarWrap, avatarParams);

        Button changeAccount = new Button(this);
        changeAccount.setAllCaps(false);
        changeAccount.setText("切换账号");
        changeAccount.setTextColor(ThemeManager.getAccentColor(this));
        changeAccount.setBackground(rectangularButton(0x331A66FF, 0x553F86FF));
        changeAccount.setOnClickListener(view -> confirmLogout());
        FrameLayout.LayoutParams changeAccountParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(48), Gravity.BOTTOM);
        changeAccountParams.setMargins(dp(12), 0, dp(12), dp(10));
        profileCard.addView(changeAccount, changeAccountParams);
        content.addView(profileCard, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(176)));

        profileStatsRow = new LinearLayout(this);
        profileStatsRow.setGravity(Gravity.CENTER);
        String[] statLabels = {"游戏"};
        for (String label : statLabels) {
            LinearLayout stat = new LinearLayout(this);
            stat.setOrientation(LinearLayout.VERTICAL);
            stat.setGravity(Gravity.CENTER);
            stat.setPadding(dp(3), dp(9), dp(3), dp(9));
            stat.setBackground(glassSurface(15));
            TextView value = new TextView(this);
            value.setText("—");
            value.setTextSize(17);
            value.setTypeface(null, android.graphics.Typeface.BOLD);
            value.setGravity(Gravity.CENTER);
            stat.addView(value);
            TextView caption = new TextView(this);
            caption.setText(label);
            caption.setTextSize(9);
            caption.setTextColor(ThemeManager.getSelectedPreset(this).onSurfaceVariant);
            caption.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams captionParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            captionParams.topMargin = dp(5);
            stat.addView(caption, captionParams);
            LinearLayout.LayoutParams statParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(62));
            statParams.setMargins(dp(3), 0, dp(3), 0);
            profileStatsRow.addView(stat, statParams);
        }
        content.addView(profileStatsRow, glassPanelParams(dp(5)));

        LinearLayout accountBadges = new LinearLayout(this);
        accountBadges.setOrientation(LinearLayout.VERTICAL);
        accountBadges.setPadding(dp(12), dp(10), dp(12), dp(10));
        accountBadges.setBackground(glassSurface(16));
        TextView accountBadgesTitle = new TextView(this);
        accountBadgesTitle.setText("Steam 账号等级");
        accountBadgesTitle.setTextSize(14);
        accountBadgesTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        accountBadges.addView(accountBadgesTitle);
        profileLevel = new TextView(this);
        profileLevel.setText("等级 — · — XP");
        profileLevel.setTextSize(12);
        profileLevel.setTextColor(ThemeManager.getSelectedPreset(this).onSurfaceVariant);
        profileLevel.setPadding(0, dp(4), 0, dp(8));
        accountBadges.addView(profileLevel);
        profileBadgeContainer = new LinearLayout(this);
        profileBadgeContainer.setOrientation(LinearLayout.VERTICAL);
        accountBadges.addView(profileBadgeContainer);
        content.addView(accountBadges, glassPanelParams(dp(5)));
        scrollView.addView(content);
        return scrollView;
    }

    private View createAchievementsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(sectionHeading("Steam 成就与徽章"));

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(dp(10), dp(8), dp(10), dp(8));
        controls.setBackground(glassSurface(18));
        HorizontalScrollView gameChoicesScroll = new HorizontalScrollView(this);
        gameChoicesScroll.setHorizontalScrollBarEnabled(false);
        achievementGameChoices = new LinearLayout(this);
        achievementGameChoices.setGravity(Gravity.CENTER_VERTICAL);
        gameChoicesScroll.addView(achievementGameChoices, new HorizontalScrollView.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
        controls.addView(gameChoicesScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
        achievementsSummary = new TextView(this);
        achievementsSummary.setText("选择一款游戏以加载其成就。");
        achievementsSummary.setTextSize(12);
        achievementsSummary.setPadding(dp(4), dp(8), dp(4), dp(4));
        controls.addView(achievementsSummary);
        LinearLayout modeRow = new LinearLayout(this);
        modeRow.setGravity(Gravity.CENTER);
        Button achievementsButton = new Button(this);
        achievementsButton.setText("成就");
        achievementsButton.setAllCaps(false);
        achievementsButton.setOnClickListener(view -> showAchievementMode(false));
        Button badgesButton = new Button(this);
        badgesButton.setText("徽章");
        badgesButton.setAllCaps(false);
        badgesButton.setOnClickListener(view -> showAchievementMode(true));
        LinearLayout.LayoutParams modeParams = new LinearLayout.LayoutParams(0, dp(44), 1);
        modeParams.setMargins(0, 0, dp(4), 0);
        modeRow.addView(achievementsButton, modeParams);
        LinearLayout.LayoutParams badgeModeParams = new LinearLayout.LayoutParams(0, dp(44), 1);
        badgeModeParams.setMargins(dp(4), 0, 0, 0);
        modeRow.addView(badgesButton, badgeModeParams);
        controls.addView(modeRow);
        page.addView(controls, glassPanelParams(dp(6)));

        badgesSummary = new TextView(this);
        badgesSummary.setText("你的公开 Steam 徽章会显示在这里。");
        badgesSummary.setTextSize(12);
        badgesSummary.setPadding(dp(10), dp(6), dp(10), dp(6));
        badgesSummary.setVisibility(View.GONE);
        page.addView(badgesSummary);

        achievementList = new RecyclerView(this);
        achievementList.setLayoutManager(new LinearLayoutManager(this));
        achievementList.setClipToPadding(false);
        achievementList.setPadding(dp(2), dp(2), dp(2), dp(8));
        achievementAdapter = new AchievementAdapter();
        achievementList.setAdapter(achievementAdapter);
        badgeList = new RecyclerView(this);
        badgeList.setLayoutManager(new LinearLayoutManager(this));
        badgeList.setClipToPadding(false);
        badgeList.setPadding(dp(2), dp(2), dp(2), dp(8));
        badgeAdapter = new BadgeAdapter();
        badgeList.setAdapter(badgeAdapter);
        badgeList.setVisibility(View.GONE);
        page.addView(achievementList, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        page.addView(badgeList, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        return page;
    }

    private View createDownloadsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(sectionHeading("游戏下载"));
        downloadList = new RecyclerView(this);
        downloadList.setLayoutManager(new LinearLayoutManager(this));
        downloadList.setClipToPadding(false);
        downloadList.setPadding(0, dp(4), 0, dp(8));
        downloadAdapter = new DownloadAdapter();
        downloadList.setAdapter(downloadAdapter);
        page.addView(downloadList, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        return page;
    }

    private View createNewsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.addView(sectionHeading("Steam 资讯"));
        newsStatus = new TextView(this);
        newsStatus.setText("来自 Steam 的资讯，原生展示。");
        newsStatus.setTextSize(12);
        newsStatus.setPadding(dp(10), dp(7), dp(10), dp(7));
        page.addView(newsStatus);
        newsList = new RecyclerView(this);
        newsList.setLayoutManager(new LinearLayoutManager(this));
        newsList.setClipToPadding(false);
        newsList.setPadding(dp(2), dp(2), dp(2), dp(8));
        newsAdapter = new NewsAdapter();
        newsList.setAdapter(newsAdapter);
        FrameLayout content = new FrameLayout(this);
        content.addView(newsList, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        newsArticlePage = new LinearLayout(this);
        newsArticlePage.setOrientation(LinearLayout.VERTICAL);
        newsArticlePage.setVisibility(View.GONE);
        Button backToNews = new Button(this);
        backToNews.setText("‹  全部资讯");
        backToNews.setAllCaps(false);
        backToNews.setOnClickListener(view -> showNewsList());
        newsArticlePage.addView(backToNews, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
        ScrollView articleScroll = new ScrollView(this);
        articleScroll.setFillViewport(false);
        LinearLayout articleContent = new LinearLayout(this);
        articleContent.setOrientation(LinearLayout.VERTICAL);
        articleContent.setPadding(dp(12), dp(8), dp(12), dp(18));
        newsArticleImage = new ImageView(this);
        newsArticleImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        newsArticleImage.setVisibility(View.GONE);
        articleContent.addView(newsArticleImage, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(190)));
        newsArticleTitle = new TextView(this);
        newsArticleTitle.setTextSize(20);
        newsArticleTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        newsArticleTitle.setPadding(0, dp(10), 0, dp(5));
        articleContent.addView(newsArticleTitle);
        newsArticleDate = new TextView(this);
        newsArticleDate.setTextSize(12);
        newsArticleDate.setTextColor(ThemeManager.getSelectedPreset(this).onSurfaceVariant);
        articleContent.addView(newsArticleDate);
        newsArticleContent = new TextView(this);
        newsArticleContent.setTextSize(14);
        newsArticleContent.setTextIsSelectable(true);
        newsArticleContent.setLineSpacing(dp(2), 1f);
        newsArticleContent.setPadding(0, dp(12), 0, 0);
        articleContent.addView(newsArticleContent);
        articleScroll.addView(articleContent);
        newsArticlePage.addView(articleScroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        content.addView(newsArticlePage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        page.addView(content, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        return page;
    }

    private void showNewsArticle(SteamNewsItem item) {
        newsList.setVisibility(View.GONE);
        newsArticlePage.setVisibility(View.VISIBLE);
        newsArticleTitle.setText(item.title);
        newsArticleDate.setText(item.articles.size() == 1
                ? item.published : item.articles.size() + " 条更新 · 最新 " + item.published);
        if (item.articles.size() == 1) {
            newsArticleContent.setText(item.content.isEmpty() ? item.summary : item.content);
        } else {
            StringBuilder details = new StringBuilder();
            for (SteamNewsItem.Article article : item.articles) {
                if (details.length() > 0) details.append("\n\n");
                details.append(article.published).append("\n\n")
                        .append(article.content.isEmpty() ? item.summary : article.content);
            }
            newsArticleContent.setText(details);
        }
        if (item.imageUrl.isEmpty()) {
            Glide.with(this).clear(newsArticleImage);
            newsArticleImage.setVisibility(View.GONE);
        } else {
            newsArticleImage.setVisibility(View.VISIBLE);
            Glide.with(this).load(item.imageUrl)
                    .placeholder(R.drawable.cover_art_placeholder)
                    .error(R.drawable.cover_art_placeholder)
                    .into(newsArticleImage);
        }
    }

    private void showNewsList() {
        newsArticlePage.setVisibility(View.GONE);
        newsList.setVisibility(View.VISIBLE);
    }

    private TextView sectionHeading(String text) {
        TextView heading = new TextView(this);
        heading.setText(text);
        heading.setTextSize(16);
        heading.setTypeface(null, android.graphics.Typeface.BOLD);
        heading.setPadding(dp(10), dp(8), dp(10), dp(8));
        heading.setBackground(glassSurface(16));
        return heading;
    }

    private FrameLayout.LayoutParams matchParentParams() {
        return new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
    }

    private void showSteamTab(int position) {
        if (!repository.isLoggedIn() && position > 1 && position != 5) {
            Toast.makeText(this, "登录 Steam 后可使用「" + steamTabName(position) + "」。",
                    Toast.LENGTH_SHORT).show();
            updateSteamNavigation(0);
            return;
        }
        View[] pages = {storePage, libraryPage, profilePage, downloadsPage, friendsPage, newsPage};
        for (int i = 0; i < pages.length; i++) {
            if (pages[i] != null) pages[i].setVisibility(i == position ? View.VISIBLE : View.GONE);
        }
        applySteamShadowPolicy(activityRoot);
        schedulePromotionAutoSlide();
        if (position == 0 && !storeLoaded) {
            loadStoreHome();
        } else if (position == 2) {
            refreshProfile();
        } else if (position == 3) {
            refreshDownloads();
        } else if (position == 4) {
            refreshFriends();
            updateFriendNotificationStatus();
        } else if (position == 5 && !newsLoaded) {
            newsStatus.setText("正在加载 Steam 资讯…");
            newsService.load(this);
        }
    }

    private String steamTabName(int position) {
        String[] names = {"商店", "游戏库", "个人资料", "下载", "好友", "资讯"};
        return position >= 0 && position < names.length ? names[position] : "专题";
    }

    /**
     * Library filter buttons display Chinese, but the filter values themselves stay English because
     * {@link #applyLibraryFilters()} switches on the exact string. Translating the stored value would
     * silently break the filter, so only the label is mapped here.
     */
    private static String trFilter(String value) {
        switch (value) {
            case "All games": return "全部游戏";
            case "Installed": return "已安装";
            case "Not installed": return "未安装";
            default: return value;
        }
    }

    /**
     * Download status strings come from SteamConnectionService at runtime and are used verbatim in
     * comparisons such as {@code "Complete".equals(status)} and {@code status.startsWith("Failed")}.
     * Only the text shown to the user is localised, never the value used for logic.
     */
    private static String trStatus(String status) {
        if (status == null) return "";
        if (status.equals("Complete")) return "已完成";
        if (status.startsWith("Failed")) return "失败：" + status.substring("Failed".length()).trim();
        if (status.equals("Paused")) return "已暂停";
        if (status.equals("Queued")) return "排队中";
        if (status.equals("Cancelled")) return "已取消";
        return status;
    }

    private void updateLibraryFilterButtons(LinearLayout row, String[] filters) {
        for (int i = 0; i < row.getChildCount() && i < filters.length; i++) {
            Button button = (Button) row.getChildAt(i);
            boolean selected = filters[i].equals(libraryFilter);
            int accent = ThemeManager.getAccentColor(this);
            button.setBackground(rectangularButton(
                    selected ? accent : 0x332D394D,
                    selected ? accent : 0x553D4C64));
            button.setTextColor(selected ? ThemePreset.onAccentFor(accent)
                    : ThemeManager.getOnSurfaceTextColor(this));
            button.setAlpha(selected ? 1f : 0.9f);
        }
    }

    private void applyLibraryFilters() {
        filteredGames.clear();
        for (SteamGame game : games) {
            boolean include;
            boolean isGame = "game".equalsIgnoreCase(game.type);
            switch (libraryFilter) {
                case "Installed":
                    include = isGame && game.installed;
                    break;
                case "Not installed":
                    include = isGame && !game.installed;
                    break;
                default:
                    include = isGame;
                    break;
            }
            if (include) filteredGames.add(game);
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void loadStoreHome() {
        if (storefront == null || storeSectionsContainer == null) return;
        storeLoaded = true;
        currentSearchQuery = null;
        if (storeHomeButton != null) storeHomeButton.setVisibility(View.GONE);
        if (storeSearchInput != null) storeSearchInput.setText("");
        storeRequestGeneration++;
        storeAnsweredSections.clear();
        storeRequestsRemaining = 2;
        storeSections.clear();
        storeSectionsContainer.removeAllViews();
        storeMessage.setText("正在加载最新 Steam 发行与促销…");
        storeMessage.setVisibility(View.VISIBLE);
        storeProgress.setVisibility(View.VISIBLE);
        if (storePage != null) storePage.post(() -> storePage.fullScroll(View.FOCUS_UP));
        armStoreTimeout();
        storefront.loadLandingPage(storeRequestGeneration);
    }

    private void searchStore() {
        String query = storeSearchInput.getText().toString().trim();
        if (query.isEmpty()) {
            Toast.makeText(this, "输入游戏名称以搜索 Steam 商店。",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        currentSearchQuery = query;
        storeHomeButton.setVisibility(View.VISIBLE);
        storeRequestGeneration++;
        storeAnsweredSections.clear();
        storeRequestsRemaining = 1;
        storeSections.clear();
        storeSectionsContainer.removeAllViews();
        storeMessage.setText("正在搜索 Steam 商店…");
        storeMessage.setVisibility(View.VISIBLE);
        storeProgress.setVisibility(View.VISIBLE);
        if (storePage != null) storePage.post(() -> storePage.fullScroll(View.FOCUS_UP));
        armStoreTimeout();
        storefront.search(query, storeRequestGeneration);
    }

    /**
     * Store requests are two batches on a phone network: featured (two sections) and free games.
     * A slow one used to spin the progress bar until OkHttp's 20 s read timeout, with nothing on
     * screen saying why. The timer keeps the page honest: whatever arrived is shown, and a tap on
     * the message retries.
     */
    private void armStoreTimeout() {
        cancelStoreTimeout();
        storeTimeout = () -> {
            if (isFinishing() || storeProgress == null
                    || storeProgress.getVisibility() != View.VISIBLE) return;
            storeProgress.setVisibility(View.GONE);
            storeMessage.setVisibility(View.VISIBLE);
            storeMessage.setText(storeSections.isEmpty()
                    ? "Steam 商店响应超时，点此重试。"
                    : "部分内容加载超时，点此重新加载。");
            storeMessage.setOnClickListener(view -> {
                storeMessage.setOnClickListener(null);
                if (currentSearchQuery == null) loadStoreHome();
                else searchStore();
            });
        };
        storeTimeoutHandler.postDelayed(storeTimeout, 15_000L);
    }

    private void cancelStoreTimeout() {
        if (storeTimeout != null) {
            storeTimeoutHandler.removeCallbacks(storeTimeout);
            storeTimeout = null;
        }
    }

    private void finishStoreLoading() {
        cancelStoreTimeout();
        storeProgress.setVisibility(View.GONE);
        storeMessage.setVisibility(View.GONE);
    }

    @Override
    public void onSectionLoaded(int requestId, String section,
                                List<SteamStorefront.StoreItem> items) {
        if (requestId != storeRequestGeneration) return;
        // A featured answer carries two sections; count the request, not the callbacks.
        String requestKey = "免费游戏".equals(section) ? "free" : "featured";
        if (storeAnsweredSections.add(requestKey)) {
            storeRequestsRemaining = Math.max(0, storeRequestsRemaining - 1);
        }
        storeSections.put(section, items);
        for (SteamStorefront.StoreItem item : items) {
            item.owned = isStoreItemOwned(item.appId);
        }
        renderStoreSections();
        if (storeRequestsRemaining == 0) finishStoreLoading();
    }

    @Override
    public void onSearchLoaded(int requestId, String query,
                               List<SteamStorefront.StoreItem> items) {
        if (requestId != storeRequestGeneration || !query.equals(currentSearchQuery)) return;
        storeAnsweredSections.add("search");
        storeRequestsRemaining = 0;
        cancelStoreTimeout();
        storeSections.put("搜索结果", items);
        for (SteamStorefront.StoreItem item : items) {
            item.owned = isStoreItemOwned(item.appId);
        }
        storeProgress.setVisibility(View.GONE);
        storeMessage.setText(items.isEmpty() ? "没有找到游戏。" :
                "搜索结果：“" + query + "”");
        storeMessage.setVisibility(View.VISIBLE);
        renderStoreSections();
    }

    @Override
    public void onSearchItemUpdated(int requestId, String query, SteamStorefront.StoreItem item) {
        if (requestId != storeRequestGeneration || !query.equals(currentSearchQuery)) return;
        item.owned = isStoreItemOwned(item.appId);
        renderStoreSections();
    }

    @Override
    public void onStoreError(int requestId, String section, String message) {
        if (requestId != storeRequestGeneration) return;
        String requestKey = "free".equals(section) ? "free"
                : "store".equals(section) ? "featured" : section;
        boolean counted = "featured".equals(requestKey) || "free".equals(requestKey)
                || "search".equals(requestKey);
        if (counted && storeAnsweredSections.add("error:" + requestKey)) {
            storeRequestsRemaining = Math.max(0, storeRequestsRemaining - 1);
        }
        storeMessage.setVisibility(View.VISIBLE);
        if ("search".equals(section)) {
            storeRequestsRemaining = 0;
            List<SteamStorefront.StoreItem> results = storeSections.get("搜索结果");
            if (results != null) {
                for (SteamStorefront.StoreItem item : results) {
                    if ("正在加载价格…".equals(item.price)) item.price = "价格暂不可用";
                }
                renderStoreSections();
            }
            storeMessage.setText("部分 Steam 商店详情无法加载：" + message);
        }
        else if ("store".equals(section) || "free".equals(section)) {
            storeMessage.setText(storeSections.isEmpty()
                    ? "Steam 商店暂时不可用：" + message
                    : "部分内容加载失败：" + message);
        }
        else {
            storeMessage.setText("Steam 商店请求失败：" + message);
        }
        if (storeRequestsRemaining == 0) {
            cancelStoreTimeout();
            storeProgress.setVisibility(View.GONE);
        }
    }

    private boolean isStoreItemOwned(int appId) {
        return repository.isInitialized() && repository.getDatabase().isOwned(appId);
    }

    private void renderStoreSections() {
        if (storeSectionsContainer == null) return;
        stopPromotionAutoSlide();
        storeSectionsContainer.removeAllViews();
        List<SteamStorefront.StoreItem> promotions = storeSections.get("热门促销");
        if (promotions != null && !promotions.isEmpty()) addPromotionsCarousel(promotions);
        for (java.util.Map.Entry<String, List<SteamStorefront.StoreItem>> section
                : storeSections.entrySet()) {
            if ("热门促销".equals(section.getKey())) continue;
            TextView heading = sectionHeading(section.getKey());
            LinearLayout.LayoutParams headingParams = glassPanelParams(dp(3));
            storeSectionsContainer.addView(heading, headingParams);
            List<SteamStorefront.StoreItem> items = section.getValue();
            if (items.isEmpty()) {
                TextView empty = new TextView(this);
                empty.setText("当前分区暂无可用游戏。");
                empty.setTextSize(12);
                empty.setPadding(dp(12), dp(10), dp(12), dp(10));
                storeSectionsContainer.addView(empty);
                continue;
            }
            HorizontalScrollView horizontalScroll = new HorizontalScrollView(this);
            horizontalScroll.setHorizontalScrollBarEnabled(false);
            LinearLayout cards = new LinearLayout(this);
            cards.setOrientation(LinearLayout.HORIZONTAL);
            for (SteamStorefront.StoreItem item : items) {
                LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                        dp(160), dp(244));
                cardParams.setMargins(dp(5), 0, dp(5), 0);
                cards.addView(createStoreCard(item), cardParams);
            }
            horizontalScroll.addView(cards);
            LinearLayout.LayoutParams scrollParams = glassPanelParams(dp(5));
            storeSectionsContainer.addView(horizontalScroll, scrollParams);
        }
    }

    private void addPromotionsCarousel(List<SteamStorefront.StoreItem> items) {
        List<SteamStorefront.StoreItem> slides = new ArrayList<>(
                items.subList(0, Math.min(3, items.size())));
        storeSectionsContainer.addView(sectionHeading("热门促销"),
                glassPanelParams(dp(2)));

        RecyclerView carousel = new RecyclerView(this);
        carousel.setClipToPadding(false);
        carousel.setPadding(0, dp(2), 0, dp(2));
        carousel.setOverScrollMode(View.OVER_SCROLL_NEVER);
        carousel.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        PagerSnapHelper snapHelper = new PagerSnapHelper();
        snapHelper.attachToRecyclerView(carousel);
        carousel.setAdapter(new PromotionAdapter(slides));
        promotionCarousel = carousel;
        promotionScrollListener = new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
                    promotionHandler.removeCallbacks(promotionAutoSlide);
                } else if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    schedulePromotionAutoSlide();
                }
            }
        };
        carousel.addOnScrollListener(promotionScrollListener);
        carousel.setOnTouchListener((view, event) -> {
            if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                if (promotionAutoSlide != null) {
                    promotionHandler.removeCallbacks(promotionAutoSlide);
                }
            } else if (event.getActionMasked() == android.view.MotionEvent.ACTION_UP
                    || event.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL) {
                schedulePromotionAutoSlide();
            }
            return false;
        });
        promotionAutoSlide = () -> {
            if (!activityResumed || selectedSteamTab != 0 || promotionCarousel != carousel
                    || carousel.getVisibility() != View.VISIBLE || slides.size() < 2) return;
            RecyclerView.LayoutManager layoutManager = carousel.getLayoutManager();
            if (!(layoutManager instanceof LinearLayoutManager)) return;
            int current = ((LinearLayoutManager) layoutManager).findFirstVisibleItemPosition();
            int next = (Math.max(0, current) + 1) % slides.size();
            carousel.smoothScrollToPosition(next);
        };
        schedulePromotionAutoSlide();
        LinearLayout.LayoutParams carouselParams = glassPanelParams(0);
        carouselParams.height = dp(172);
        storeSectionsContainer.addView(carousel, carouselParams);

        LinearLayout indicatorRow = new LinearLayout(this);
        indicatorRow.setGravity(Gravity.CENTER);
        indicatorRow.setPadding(0, dp(3), 0, 0);
        LinearLayout dots = new LinearLayout(this);
        dots.setGravity(Gravity.CENTER);
        List<View> dotViews = new ArrayList<>();
        for (int i = 0; i < slides.size(); i++) {
            View dot = new View(this);
            LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(7), dp(7));
            dotParams.setMargins(dp(3), 0, dp(3), 0);
            dots.addView(dot, dotParams);
            dotViews.add(dot);
        }
        indicatorRow.addView(dots, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(14)));
        storeSectionsContainer.addView(indicatorRow, glassPanelParams(0));

        Runnable updateIndicator = () -> {
            View snapped = snapHelper.findSnapView(carousel.getLayoutManager());
            int position = snapped == null ? 0
                    : carousel.getLayoutManager().getPosition(snapped);
            position = Math.max(0, Math.min(position, slides.size() - 1));
            for (int i = 0; i < dotViews.size(); i++) {
                GradientDrawable dot = new GradientDrawable();
                dot.setShape(GradientDrawable.OVAL);
                dot.setColor(i == position
                        ? ThemeManager.getAccentColor(this) : 0x887B8797);
                dotViews.get(i).setBackground(dot);
                dotViews.get(i).setScaleX(i == position ? 1.2f : 1f);
            }
        };
        carousel.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
                if (newState == RecyclerView.SCROLL_STATE_IDLE) updateIndicator.run();
            }
        });
        carousel.post(updateIndicator);
    }

    private int promotionCardWidth() {
        return Math.max(dp(280),
                getResources().getDisplayMetrics().widthPixels - dp(36));
    }

    private void schedulePromotionAutoSlide() {
        if (promotionAutoSlide != null) {
            promotionHandler.removeCallbacks(promotionAutoSlide);
        }
        if (promotionAutoSlide == null || promotionCarousel == null || !activityResumed
                || selectedSteamTab != 0 || promotionCarousel.getVisibility() != View.VISIBLE
                || promotionCarousel.getAdapter() == null
                || promotionCarousel.getAdapter().getItemCount() < 2) {
            return;
        }
        promotionHandler.postDelayed(promotionAutoSlide, 5_000L);
    }

    private void stopPromotionAutoSlide() {
        if (promotionAutoSlide != null) {
            promotionHandler.removeCallbacks(promotionAutoSlide);
        }
        if (promotionCarousel != null && promotionScrollListener != null) {
            promotionCarousel.removeOnScrollListener(promotionScrollListener);
        }
        promotionCarousel = null;
        promotionScrollListener = null;
        promotionAutoSlide = null;
    }

    private final class PromotionAdapter extends RecyclerView.Adapter<PromotionAdapter.Holder> {
        private final List<SteamStorefront.StoreItem> items;

        PromotionAdapter(List<SteamStorefront.StoreItem> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout banner = new FrameLayout(SteamStoreActivity.this);
            banner.setBackground(glassSurface(18));
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(
                    promotionCardWidth(), RecyclerView.LayoutParams.MATCH_PARENT);
            params.setMargins(dp(4), dp(2), dp(4), dp(2));
            banner.setLayoutParams(params);

            ImageView artwork = new ImageView(SteamStoreActivity.this);
            artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
            banner.addView(artwork, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            View shade = new View(SteamStoreActivity.this);
            shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{0x00000000, 0x55000000, 0xE6000000}));
            banner.addView(shade, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            LinearLayout details = new LinearLayout(SteamStoreActivity.this);
            details.setOrientation(LinearLayout.VERTICAL);
            details.setPadding(dp(14), dp(10), dp(14), dp(12));
            FrameLayout.LayoutParams detailsParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM);
            banner.addView(details, detailsParams);

            TextView title = new TextView(SteamStoreActivity.this);
            title.setTextColor(Color.WHITE);
            title.setTextSize(18);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            details.addView(title);

            TextView price = new TextView(SteamStoreActivity.this);
            price.setTextColor(0xFFE6EDF7);
            price.setTextSize(12);
            LinearLayout.LayoutParams priceParams = glassPanelParams(dp(3));
            details.addView(price, priceParams);

            TextView offer = new TextView(SteamStoreActivity.this);
            offer.setTextColor(Color.WHITE);
            offer.setTextSize(10);
            offer.setTypeface(null, android.graphics.Typeface.BOLD);
            offer.setGravity(Gravity.CENTER);
            offer.setPadding(dp(8), dp(5), dp(8), dp(5));
            offer.setBackground(glassSurface(12));
            FrameLayout.LayoutParams offerParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            offerParams.setMargins(0, dp(10), dp(10), 0);
            banner.addView(offer, offerParams);
            return new Holder(banner, artwork, title, price, offer);
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            SteamStorefront.StoreItem item = items.get(position);
            String imageUrl = item.imageUrl == null || item.imageUrl.isEmpty()
                    ? "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/"
                    + item.appId + "/header.jpg" : item.imageUrl;
            Glide.with(SteamStoreActivity.this).load(imageUrl)
                    .placeholder(R.drawable.cover_art_placeholder)
                    .error(R.drawable.cover_art_placeholder)
                    .centerCrop().into(holder.artwork);
            holder.title.setText(item.name);
            String priceText = item.price == null || item.price.isEmpty()
                    ? "价格暂不可用" : item.price;
            if (item.originalPrice != null && !item.originalPrice.isEmpty()
                    && !item.originalPrice.equals(item.price)) {
                priceText = item.originalPrice + " → " + priceText;
            }
            holder.price.setText(item.owned ? "已在你的库中 · " + priceText : priceText);
            holder.offer.setText(item.discountPercent > 0
                    ? "-" + item.discountPercent + "%"
                    : item.free ? "免费" : "精选");
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final ImageView artwork;
            final TextView title;
            final TextView price;
            final TextView offer;

            Holder(View itemView, ImageView artwork, TextView title, TextView price, TextView offer) {
                super(itemView);
                this.artwork = artwork;
                this.title = title;
                this.price = price;
                this.offer = offer;
            }
        }
    }

    private View createStoreCard(SteamStorefront.StoreItem item) {
        FrameLayout card = new FrameLayout(this);
        card.setBackground(glassSurface(16));
        card.setClipToOutline(true);
        card.setClipChildren(false);
        card.setClipToPadding(false);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(7), dp(7), dp(7), dp(7));
        content.setBackgroundColor(Color.TRANSPARENT);
        card.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        ImageView artwork = new ImageView(this);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artwork.setBackgroundColor(Color.TRANSPARENT);
        String imageUrl = item.imageUrl == null || item.imageUrl.isEmpty()
                ? "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/"
                + item.appId + "/header.jpg" : item.imageUrl;
        Glide.with(this).load(imageUrl)
                .placeholder(R.drawable.cover_art_placeholder)
                .error(R.drawable.cover_art_placeholder)
                .centerCrop().into(artwork);
        content.addView(artwork, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(96)));

        TextView title = new TextView(this);
        title.setText(item.name);
        title.setTextSize(13);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(36));
        titleParams.topMargin = dp(5);
        content.addView(title, titleParams);

        TextView price = new TextView(this);
        String priceText = item.price == null || item.price.isEmpty()
                ? "价格暂不可用" : item.price;
        if (item.discountPercent > 0) {
            priceText = item.discountPercent + " 折扣 · " + priceText;
        } else if (!item.originalPrice.isEmpty() && !item.originalPrice.equals(item.price)) {
            priceText = item.originalPrice + " → " + priceText;
        }
        price.setText(priceText);
        price.setTextSize(11);
        price.setMaxLines(2);
        price.setEllipsize(android.text.TextUtils.TruncateAt.END);
        content.addView(price, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(31)));

        Button action = new Button(this);
        action.setAllCaps(false);
        action.setTextSize(11);
        action.setMinHeight(dp(34));
        action.setMinimumHeight(dp(34));
        action.setPadding(dp(4), 0, dp(4), 0);
        action.setTextColor(ThemeManager.getOnSurfaceTextColor(this));
        action.setBackground(glassSurface(12));
        action.setElevation(glassElevation(2));
        LinearLayout.LayoutParams actionParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(34));
        actionParams.topMargin = dp(4);
        content.addView(action, actionParams);
        boolean pending = freeGameRequests.contains(item.appId);
        if (item.owned) {
            action.setText("已在库中");
            action.setEnabled(false);
        } else if (pending) {
            action.setText("正在添加…");
            action.setEnabled(false);
        } else if (item.free) {
            action.setText("添加到游戏库");
            action.setOnClickListener(view -> {
                if (!repository.isLoggedIn()) {
                    Toast.makeText(this, "登录 Steam 后可领取免费游戏。",
                            Toast.LENGTH_SHORT).show();
                    return;
                }
                freeGameRequests.add(item.appId);
                renderStoreSections();
                try {
                    repository.requestFreeLicense(item.appId);
                } catch (RuntimeException e) {
                    freeGameRequests.remove(item.appId);
                    renderStoreSections();
                    Toast.makeText(this, "无法添加游戏：" + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                }
            });
        } else {
            action.setText("未拥有");
            action.setEnabled(false);
        }
        return card;
    }

    private void refreshProfile() {
        if (profileName == null) return;
        String name = repository.getPersonaName();
        profileName.setText(name.isEmpty() ? "Steam 个人资料" : name);
        profileId.setText("SteamID64：" + repository.getSteamId64());
        profileStatus.setText("状态：" + repository.getPersonaStatus());
        String avatarUrl = steamAvatarUrl(repository.getPersonaAvatar());
        profileAvatarFallback.setText(name.isEmpty() ? "S"
                : name.substring(0, 1).toUpperCase(Locale.ROOT));
        if (avatarUrl == null) {
            profileAvatar.setVisibility(View.GONE);
            profileAvatarFallback.setVisibility(View.VISIBLE);
        }
        if (!java.util.Objects.equals(profileAvatarRequestUrl, avatarUrl)) {
            profileAvatarRequestUrl = avatarUrl;
            if (avatarUrl == null) {
                Glide.with(this).clear(profileAvatar);
            } else {
                String fallbackUrl = avatarUrl.replace(
                        "avatars.fastly.steamstatic.com/",
                        "avatars.steamstatic.com/");
                String legacyFallbackUrl = avatarUrl.replace(
                        "avatars.fastly.steamstatic.com/",
                        "avatars.akamai.steamstatic.com/");
                String finalFallbackUrl = avatarUrl.replace(
                        "avatars.fastly.steamstatic.com/",
                        "avatars.cloudflare.steamstatic.com/");
                profileAvatar.setVisibility(View.VISIBLE);
                profileAvatarFallback.setVisibility(View.VISIBLE);
                com.bumptech.glide.request.RequestListener<Drawable> avatarListener =
                        new com.bumptech.glide.request.RequestListener<Drawable>() {
                            @Override
                            public boolean onLoadFailed(
                                    com.bumptech.glide.load.engine.GlideException e,
                                    Object model,
                                    com.bumptech.glide.request.target.Target<Drawable> target,
                                    boolean isFirstResource) {
                                Log.w("SteamStoreActivity", "无法加载 Steam 头像", e);
                                profileAvatar.setVisibility(View.GONE);
                                profileAvatarFallback.setVisibility(View.VISIBLE);
                                return false;
                            }

                            @Override
                            public boolean onResourceReady(
                                    Drawable resource,
                                    Object model,
                                    com.bumptech.glide.request.target.Target<Drawable> target,
                                    com.bumptech.glide.load.DataSource dataSource,
                                    boolean isFirstResource) {
                                profileAvatar.setVisibility(View.VISIBLE);
                                profileAvatarFallback.setVisibility(View.GONE);
                                return false;
                            }
                        };
                com.bumptech.glide.RequestBuilder<Drawable> lastFallback =
                        Glide.with(this).load(finalFallbackUrl)
                                .listener(avatarListener)
                                .error(R.drawable.cover_art_placeholder);
                com.bumptech.glide.RequestBuilder<Drawable> fallback =
                        Glide.with(this).load(legacyFallbackUrl)
                                .listener(avatarListener)
                                .error(lastFallback);
                com.bumptech.glide.RequestBuilder<Drawable> standardFallback =
                        Glide.with(this).load(fallbackUrl)
                                .listener(avatarListener)
                                .error(fallback);
                Glide.with(this).load(avatarUrl)
                        .listener(avatarListener)
                        .error(standardFallback)
                        .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.AUTOMATIC)
                        .priority(com.bumptech.glide.Priority.IMMEDIATE)
                        .override(dp(88), dp(88))
                        .placeholder(R.drawable.cover_art_placeholder)
                        .circleCrop()
                        .into(profileAvatar);
            }
        }
        refreshProfileStatistics();
        profileLevel.setText(accountLevel.isEmpty()
                ? "等级 — · — XP"
                : "等级 " + accountLevel + (accountXp.isEmpty() ? "" : " · " + accountXp + " XP"));
        refreshProfileBadges();
        if (!badgesLoaded) loadSteamBadges();
    }

    private void refreshProfileStatistics() {
        if (profileStatsRow == null) return;
        List<SteamGame> ownedGames = repository.isInitialized()
                ? repository.getDatabase().getOwnedGames() : new ArrayList<>();
        String[] values = {String.valueOf(ownedGames.size())};
        for (int i = 0; i < profileStatsRow.getChildCount() && i < values.length; i++) {
            LinearLayout stat = (LinearLayout) profileStatsRow.getChildAt(i);
            ((TextView) stat.getChildAt(0)).setText(values[i]);
        }
    }

    private void copySteamId() {
        String steamId = repository.getSteamId64();
        if (steamId.isEmpty()) {
            Toast.makeText(this, "SteamID64 暂不可用。", Toast.LENGTH_SHORT).show();
            return;
        }
        android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                getSystemService(CLIPBOARD_SERVICE);
        if (clipboard == null) {
            Toast.makeText(this, "无法访问剪贴板。", Toast.LENGTH_SHORT).show();
            return;
        }
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("SteamID64", steamId));
        Toast.makeText(this, "SteamID64 已复制。", Toast.LENGTH_SHORT).show();
    }

    private static String steamAvatarUrl(byte[] avatarHash) {
        if (avatarHash == null || avatarHash.length == 0) return null;
        boolean hasNonZeroByte = false;
        StringBuilder hash = new StringBuilder(avatarHash.length * 2);
        for (byte value : avatarHash) {
            hasNonZeroByte |= value != 0;
            hash.append(String.format(Locale.ROOT, "%02x", value & 0xFF));
        }
        return hasNonZeroByte
            ? "https://avatars.fastly.steamstatic.com/" + hash + "_full.jpg" : null;
    }

    private void refreshProfileBadges() {
        if (profileBadgeContainer == null) return;
        profileBadgeContainer.removeAllViews();
        if (badges.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(badgesLoaded
                    ? "暂无公开徽章。"
                    : "正在加载公开 Steam 徽章…");
            empty.setTextSize(11);
            empty.setTextColor(ThemeManager.getSelectedPreset(this).onSurfaceVariant);
            profileBadgeContainer.addView(empty);
            return;
        }
        int displayed = Math.min(badges.size(), 5);
        for (int i = 0; i < displayed; i++) {
            SteamBadge badge = badges.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(5), 0, dp(5));
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            row.addView(image, new LinearLayout.LayoutParams(dp(42), dp(42)));
            LinearLayout text = new LinearLayout(this);
            text.setOrientation(LinearLayout.VERTICAL);
            text.setPadding(dp(9), 0, 0, 0);
            row.addView(text, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            TextView title = new TextView(this);
            title.setText(badge.name);
            title.setTextSize(12);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.addView(title);
            TextView detail = new TextView(this);
            detail.setText(badge.xp.isEmpty() ? "Steam 徽章" : badge.xp + " XP");
            detail.setTextSize(10);
            detail.setTextColor(ThemeManager.getSelectedPreset(this).onSurfaceVariant);
            text.addView(detail);
            profileBadgeContainer.addView(row);
            Glide.with(this).load(badge.imageUrl)
                    .placeholder(R.drawable.cover_art_placeholder)
                    .error(R.drawable.cover_art_placeholder)
                    .into(image);
        }
        if (badges.size() > displayed) {
            TextView more = new TextView(this);
            more.setText("+" + (badges.size() - displayed)
                    + " 更多徽章 · 在「成就与徽章」中查看全部");
            more.setTextSize(10);
            more.setTextColor(ThemeManager.getAccentColor(this));
            more.setPadding(0, dp(4), 0, 0);
            profileBadgeContainer.addView(more);
        }
    }

    private void refreshAchievementGameChoices() {
        if (achievementGameChoices == null) return;
        achievementGameChoices.removeAllViews();
        if (games.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("同步 Steam 游戏库后即可选择游戏。");
            empty.setTextSize(12);
            achievementGameChoices.addView(empty);
            return;
        }
        for (SteamGame game : games) {
            Button choice = new Button(this);
            choice.setAllCaps(false);
            choice.setText(game.name);
            choice.setSingleLine(true);
            choice.setMaxWidth(dp(190));
            choice.setEllipsize(android.text.TextUtils.TruncateAt.END);
            boolean selected = game.appId == selectedAchievementAppId;
            int accent = ThemeManager.getAccentColor(this);
            choice.setBackground(rectangularButton(
                    selected ? accent : 0x332D394D, selected ? accent : 0x553D4C64));
            choice.setTextColor(selected ? ThemePreset.onAccentFor(accent)
                    : ThemeManager.getOnSurfaceTextColor(this));
            choice.setOnClickListener(view -> selectAchievementGame(game));
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(42));
            params.setMargins(0, 0, dp(6), 0);
            achievementGameChoices.addView(choice, params);
        }
    }

    private void selectAchievementGame(SteamGame game) {
        selectedAchievementAppId = game.appId;
        refreshAchievementGameChoices();
        achievementItems.clear();
        achievementAdapter.notifyDataSetChanged();
        achievementsSummary.setText("正在加载成就：" + game.name + "…");
        try {
            repository.requestAchievements(game.appId);
        } catch (RuntimeException e) {
            achievementsSummary.setText("无法加载成就：" + e.getMessage());
        }
    }

    private void refreshAchievements() {
        achievementItems.clear();
        achievementItems.addAll(repository.getAchievements(selectedAchievementAppId));
        int unlocked = 0;
        for (SteamAchievement item : achievementItems) {
            if (item.unlocked) unlocked++;
        }
        achievementsSummary.setText(achievementItems.isEmpty()
                ? "该游戏暂无成就数据。"
                : unlocked + " of " + achievementItems.size() + " 项成就已解锁");
        achievementAdapter.notifyDataSetChanged();
    }

    private void showAchievementMode(boolean badgesMode) {
        if (achievementGameChoices != null) {
            achievementGameChoices.setVisibility(badgesMode ? View.GONE : View.VISIBLE);
        }
        if (achievementsSummary != null) {
            achievementsSummary.setVisibility(badgesMode ? View.GONE : View.VISIBLE);
        }
        if (achievementList != null) {
            achievementList.setVisibility(badgesMode ? View.GONE : View.VISIBLE);
        }
        if (badgesSummary != null) {
            badgesSummary.setVisibility(badgesMode ? View.VISIBLE : View.GONE);
        }
        if (badgeList != null) {
            badgeList.setVisibility(badgesMode ? View.VISIBLE : View.GONE);
        }
        if (badgesMode) loadSteamBadges();
    }

    private void loadSteamBadges() {
        if (badgesLoaded || badgesLoading) return;
        String steamId = repository.getSteamId64();
        if (steamId.isEmpty()) return;
        badgesLoading = true;
        badgeService.load(steamId, this);
    }

    private void updateBadgesSummary(String text) {
        TextView summary = badgesSummary;
        if (summary == null || summary.getWindowToken() == null) return;
        summary.setText(text);
    }

    @Override
    public void onBadgesLoaded(List<SteamBadge> result, String level, String totalXp) {
        badges.clear();
        badges.addAll(result);
        accountLevel = level == null ? "" : level;
        accountXp = totalXp == null ? "" : totalXp.replace(",", "");
        badgesLoaded = true;
        badgesLoading = false;
        updateBadgesSummary(badges.size() + " 枚徽章来自你的公开 Steam 资料。");
        if (badgeAdapter != null) badgeAdapter.notifyDataSetChanged();
        refreshProfileBadges();
        if (profileLevel != null) {
            profileLevel.setText(accountLevel.isEmpty()
                    ? "等级 — · — XP"
                    : "等级 " + accountLevel
                    + (accountXp.isEmpty() ? "" : " · " + accountXp + " XP"));
        }
    }

    @Override
    public void onBadgesFailed(String reason) {
        badges.clear();
        badgesLoaded = false;
        badgesLoading = false;
        if (badgeAdapter != null) badgeAdapter.notifyDataSetChanged();
        refreshProfileBadges();
        updateBadgesSummary("无法加载徽章：" + reason);
    }

    @Override
    public void onNewsLoaded(List<SteamNewsItem> result) {
        newsItems.clear();
        newsItems.addAll(result);
        newsLoaded = true;
        newsStatus.setText(result.size() + " 篇来自 Steam 资讯源的文章。");
        newsStatus.setOnClickListener(null);
        newsAdapter.notifyDataSetChanged();
    }

    @Override
    public void onNewsFailed(String message) {
        newsLoaded = false;
        newsStatus.setText("无法加载 Steam 资讯：" + message + " · 点击重试。");
        newsStatus.setOnClickListener(view -> {
            newsStatus.setText("正在加载 Steam 资讯…");
            newsService.load(this);
        });
    }

    private void refreshFriends() {
        if (friendAdapter == null) return;
        friends.clear();
        friends.addAll(repository.getFriends());
        friendAdapter.notifyDataSetChanged();
    }

    private void refreshDownloads() {
        if (downloadAdapter == null) return;
        downloads.clear();
        downloads.addAll(SteamDepotDownloadManager.getDownloads());
        downloadAdapter.notifyDataSetChanged();
    }

    private void submitLogin() {
        String username = usernameInput.getText().toString().trim();
        String password = passwordInput.getText().toString();
        if (username.isEmpty() || password.isEmpty()) {
            Toast.makeText(this, "输入 Steam 账号名和密码。", Toast.LENGTH_SHORT).show();
            return;
        }
        passwordInput.setText("");
        setBusy(true, "正在开始安全登录…");
        authManager.login(username, password, this);
    }

    private void startQrLogin() {
        setBusy(true, "正在准备 Steam 二维码登录…");
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(8));
        qrImage = new ImageView(this);
        qrImage.setAdjustViewBounds(true);
        content.addView(qrImage, new LinearLayout.LayoutParams(dp(260), dp(260)));
        qrStatus = new TextView(this);
        qrStatus.setText("正在等待 Steam…");
        qrStatus.setGravity(Gravity.CENTER);
        content.addView(qrStatus);
        qrDialog = new AlertDialog.Builder(this)
                .setTitle("Steam 二维码登录")
                .setView(content)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> qrAuthManager.cancel())
                .create();
        qrDialog.setOnCancelListener(dialog -> qrAuthManager.cancel());
        qrDialog.show();
        styleGlassDialog(qrDialog);
        qrAuthManager.login(this);
    }

    private void confirmLogout() {
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle("要退出 Steam 登录吗？")
                .setMessage(SteamDepotDownloadManager.hasActiveDownloads()
                        ? "加密会话将被删除，正在进行的下载会被取消。"
                        : "本机保存的加密会话将被删除。")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("退出登录", (dialog, which) -> {
                    repository.logout();
                    SteamConnectionService.stop(this);
                    loginPromptDismissed = false;
                    PreferenceManager.getDefaultSharedPreferences(this).edit()
                            .remove(PREFERENCE_LOGIN_PROMPT_DISMISSED).apply();
                    refreshState();
                })
                .create();
        alertDialog.show();
        styleGlassDialog(alertDialog);
    }

    private void refreshState() {
        boolean loggedIn = repository.isLoggedIn();
        accountPanel.setVisibility(View.GONE);
        String headerStatus = statusView.getText().toString();
        boolean loginStatus = headerStatus.startsWith("Signed in")
                || "游戏库已更新".equals(headerStatus);
        statusView.setVisibility(loggedIn && loginStatus ? View.GONE : View.VISIBLE);
        if (loggedIn) {
            dismissLoginDialog();
            dismissReconnectDialog();
            String username = repository.getUsername();
            accountView.setText(username.isEmpty() ? "已登录 Steam" : "已登录：" + username);
            rebuildGames();
            refreshAchievementGameChoices();
            refreshStoreOwnership();
            refreshProfile();
            refreshDownloads();
            // The client's own libraries decide what "installed" means; ask them on every refresh so
            // a game downloaded, moved or deleted by the client is reflected without a restart.
            refreshOfficialSteamInstallations();
        } else {
            games.clear();
            applyLibraryFilters();
            if (!repository.isConnected()) statusView.setText("正在连接 Steam…");
            else statusView.setText(loginPromptDismissed
                    ? "点此登录 Steam" : "登录 Steam 以加载游戏库。");
            statusView.setClickable(repository.isConnected());
            if (!repository.isConnected()) showReconnectDialog();
            else if (!repository.isLoggedIn()) showLoginDialog();
            if (selectedSteamTab > 1 && selectedSteamTab != 5) {
                selectSteamTab(0);
            }
        }
    }

    /**
     * Reads what the Steam client has installed, out of the client's own libraries.
     *
     * Ported from Bannerlator's library model ({@code SteamLibraryLocations} + {@code SteamAppManifest}):
     * the authority is {@code config/libraryfolders.vdf} plus each
     * {@code steamapps/appmanifest_<appid>.acf}, never this app's own database. Two consequences the
     * replaced per-container probe did not have:
     * <ul>
     *   <li>a game the client installed itself - or one copied onto a card from another device - is
     *       listed, even though this store never downloaded it;</li>
     *   <li>a game whose folder is gone is reported as <b>not</b> installed, because a manifest with
     *       {@code StateFlags & 4} alone is not proof: the install folder has to exist too.</li>
     * </ul>
     * Apps the store does not own are kept in {@link #libraryExtras} so the library tab can show
     * them without inventing database rows (a row would claim ownership the account may not have).
     */
    private void refreshOfficialSteamInstallations() {
        if (officialInstallScanRunning || isFinishing() || !repository.isInitialized()) return;
        // Every license/persona event triggers a refresh; without this the whole library was
        // re-walked on each one, on a single worker, and the Steam dialog looked frozen behind it.
        long now = System.currentTimeMillis();
        if (now - lastOfficialScanAt < OFFICIAL_SCAN_INTERVAL_MS) return;
        lastOfficialScanAt = now;
        officialInstallScanRunning = true;
        steamLibraryExecutor.execute(() -> {
            List<SteamLibrary.App> scanned;
            try {
                scanned = SteamLibrary.scan(SteamStoreActivity.this);
            }
            catch (RuntimeException e) {
                Log.e("SteamStoreActivity", "Steam 库扫描失败", e);
                scanned = Collections.emptyList();
            }
            final List<SteamLibrary.App> installed = new ArrayList<>();
            for (SteamLibrary.App app : scanned) {
                if (app.installed && app.installDir != null) installed.add(app);
            }

            boolean changed = false;
            try {
                for (SteamLibrary.App app : installed) {
                    SteamGame owned = findOwnedGame(app.appId);
                    if (owned == null) continue;
                    if (!owned.installed || owned.installedSizeBytes != app.sizeOnDisk
                            || !app.installDir.getAbsolutePath().equals(owned.installedPath)) {
                        repository.getDatabase().markInstalled(app.appId,
                                app.installDir.getAbsolutePath(), app.sizeOnDisk);
                        changed = true;
                    }
                }
            }
            catch (RuntimeException e) {
                Log.e("SteamStoreActivity", "无法写回 Steam 安装状态", e);
            }
            final boolean reload = changed;
            final List<SteamLibrary.App> result = installed;
            officialInstallScanRunning = false;
            Log.i("SteamStoreActivity", "Steam 库扫描：已安装 " + result.size() + " 个，写回 " + reload);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                libraryExtras.clear();
                for (SteamLibrary.App app : result) {
                    if (findOwnedGame(app.appId) != null) continue;
                    libraryExtras.add(new SteamGame(app.appId, app.name, app.installDirName, "game", "",
                            app.sizeOnDisk, app.sizeOnDisk, true, app.installDir.getAbsolutePath()));
                }
                if (reload || !libraryExtras.isEmpty()) {
                    rebuildGames();
                    refreshAchievementGameChoices();
                }
            });
        });
    }

    private SteamGame findOwnedGame(int appId) {
        for (SteamGame game : games) {
            if (game.appId == appId) return game;
        }
        return null;
    }

    /** Owned games from the database plus the apps the Steam client has installed. */
    private void rebuildGames() {
        games.clear();
        if (repository.isLoggedIn()) games.addAll(repository.getDatabase().getOwnedGames());
        for (SteamGame extra : libraryExtras) {
            boolean present = false;
            for (SteamGame game : games) {
                if (game.appId == extra.appId) { present = true; break; }
            }
            if (!present) games.add(extra);
        }
        // Imported local games are part of this library, not a separate screen: negative appIds
        // keep them apart from Steam's, and the action menu (chooseLocalGameAction) owns their
        // shortcut / Real Steam / remove flows.
        for (LocalGames.Entry entry : LocalGames.load(this)) {
            boolean present = false;
            for (SteamGame game : games) {
                if (game.appId == -entry.id) { present = true; break; }
            }
            if (present) continue;
            // Always "installed": the action must open the local menu (shortcut / Real Steam /
            // remove), never the Steam installer for a negative id. A missing folder is shown
            // in the details line instead.
            games.add(new SteamGame(-entry.id, "[本地] " + entry.name, entry.name,
                    "game", "", 0, 0, true, entry.dir));
        }
        applyLibraryFilters();
    }


    /**
     * The Windows Steam client: state, download and the container shortcut.
     *
     * Three separate steps on purpose, because each one can fail for a different reason and the
     * user needs to see which: the download needs Valve's update host, the shortcut needs a
     * container, and the client itself needs its first start to update into a full installation.
     */
    private void showSteamClientDialog() {
        final boolean installed = WindowsSteamClient.isInstalled(this);
        final boolean lite = SteamLite.isInstalled(this);
        StringBuilder message = new StringBuilder();
        message.append(installed ? "Valve 客户端：已安装于 Z:\\steam（首次启动会自更新为完整客户端）"
                : "Valve 客户端：未安装（下载 2.6 MB 引导程序，带商店界面，首次启动自更新）");
        message.append("\n").append(lite
                ? "SteamLite：" + SteamLite.bundledLabel() + " 已解包到 Z:\\opt\\steamlite"
                : "SteamLite：" + SteamLite.bundledLabel() + " 尚未解包（离线包，Real Steam / VAC 启动用）");
        message.append("\n\n两者用途不同：带商店界面的 Steam 用 Valve 客户端；")
                .append("从本商店“用 Real Steam 启动”游戏时走 SteamLite（无窗口，仅登录并 LaunchApp）。");

        String[] actions = {
                lite ? "重新解包 SteamLite（离线包）" : "解包 SteamLite（离线包）",
                installed ? "重新下载 Valve 客户端" : "下载 Valve 客户端（带商店界面）",
                "把 Steam 客户端快捷方式添加到容器"
        };
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Windows Steam")
                .setMessage(message.toString())
                .setItems(actions, (d, which) -> {
                    if (which == 0) unpackSteamLite();
                    else if (which == 1) downloadSteamClient();
                    else addSteamClientToContainer();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
        styleGlassDialog(dialog);
    }

    /** Unpacks the bundled 19 MB package; no network involved. */
    private void unpackSteamLite() {
        final android.app.ProgressDialog progress = new android.app.ProgressDialog(this);
        progress.setTitle("解包 " + SteamLite.bundledLabel());
        progress.setMessage("正在写入 Z:\\opt\\steamlite…");
        progress.setCancelable(false);
        progress.show();
        steamClientInstallerExecutor.execute(() -> {
            boolean ok = SteamLite.ensureInstalled(this);
            runOnUiThread(() -> {
                progress.dismiss();
                Toast.makeText(this, ok
                        ? SteamLite.bundledLabel() + " 已解包，可离线使用。"
                        : "解包失败：" + SteamLite.lastError(), Toast.LENGTH_LONG).show();
            });
        });
    }

    private void downloadSteamClient() {
        final android.app.ProgressDialog progress = new android.app.ProgressDialog(this);
        progress.setTitle("下载 Windows Steam 客户端");
        progress.setMessage("正在读取 Valve 更新清单…");
        progress.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL);
        progress.setMax(100);
        progress.setCancelable(false);
        progress.show();
        steamClientInstallerExecutor.execute(() -> {
            WindowsSteamClient.Result result = WindowsSteamClient.ensureClient(this, percent ->
                    runOnUiThread(() -> {
                        progress.setProgress(percent);
                        progress.setMessage("正在下载：" + percent + "%");
                    }));
            runOnUiThread(() -> {
                progress.dismiss();
                String text;
                switch (result) {
                    case INSTALLED:
                        text = "客户端引导程序已安装到 Z:\\steam，首次启动会自更新为完整客户端。";
                        break;
                    case ALREADY_INSTALLED:
                        text = "客户端已是最新的 64 位版本，无需下载。";
                        break;
                    default:
                        text = "下载失败：" + WindowsSteamClient.lastError();
                        break;
                }
                Toast.makeText(this, text, Toast.LENGTH_LONG).show();
            });
        });
    }

    private void addSteamClientToContainer() {
        if (!WindowsSteamClient.isInstalled(this)) {
            Toast.makeText(this, "请先下载 Valve 客户端（带商店界面）；SteamLite 是无窗口的 Real Steam 组件。", Toast.LENGTH_LONG).show();
            return;
        }
        List<Container> containers = new ContainerManager(this).getContainers();
        if (containers.isEmpty()) {
            Toast.makeText(this, "请先创建一个 Winlator 容器。", Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[containers.size()];
        for (int i = 0; i < containers.size(); i++) names[i] = containers.get(i).getName();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("把 Steam 客户端添加到容器")
                .setItems(names, (d, which) -> {
                    File shortcut = WindowsSteamClient.writeShortcut(this, containers.get(which), true);
                    Toast.makeText(this, shortcut != null
                            ? "已写入快捷方式：" + shortcut.getName()
                            : "无法写入快捷方式。", Toast.LENGTH_LONG).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
        styleGlassDialog(dialog);
    }

    private void refreshStoreOwnership() {
        for (List<SteamStorefront.StoreItem> section : storeSections.values()) {
            for (SteamStorefront.StoreItem item : section) {
                item.owned = item.owned || isStoreItemOwned(item.appId);
            }
        }
        renderStoreSections();
    }

    private static int parseEventAppId(String event) {
        int separator = event.indexOf(':');
        int nextSeparator = separator < 0 ? -1 : event.indexOf(':', separator + 1);
        if (nextSeparator < 0) return 0;
        try {
            return Integer.parseInt(event.substring(separator + 1, nextSeparator));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String eventDetail(String event) {
        int separator = event.indexOf(':');
        int nextSeparator = separator < 0 ? -1 : event.indexOf(':', separator + 1);
        return nextSeparator < 0 ? "未知错误" : event.substring(nextSeparator + 1);
    }

    private static int parseEventValueAppId(String event) {
        int separator = event.indexOf(':');
        if (separator < 0) return 0;
        try {
            return Integer.parseInt(event.substring(separator + 1));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    @Override
    public void onSteamEvent(String event) {
        runOnUiThread(() -> {
            if ("Connected".equals(event)) {
                dismissReconnectDialog();
                statusView.setText("已连接 Steam");
                if (!repository.isLoggedIn()) showLoginDialog();
            } else if ("LoggedIn".equals(event)) {
                loginPromptDismissed = false;
                PreferenceManager.getDefaultSharedPreferences(this).edit()
                        .remove(PREFERENCE_LOGIN_PROMPT_DISMISSED).apply();
                dismissLoginDialog();
                dismissReconnectDialog();
                statusView.setText("登录成功，正在加载游戏库…");
                setBusy(true, null);
                refreshState();
            } else if (event.startsWith("LoginFailed:")) {
                setBusy(false, "Steam 登录失败：" + event.substring(event.indexOf(':') + 1));
            } else if (event.startsWith("LibraryProgress:")) {
                setBusy(true, event.substring(event.indexOf(':') + 1));
            } else if (event.startsWith("LibrarySynced:")) {
                setBusy(false, null);
                statusView.setText("游戏库已更新");
                refreshState();
            } else if (event.startsWith("LibraryFailed:")) {
                setBusy(false, "游戏库同步失败：" + event.substring(event.indexOf(':') + 1));
            } else if (event.startsWith("DownloadFailed:")) {
                setBusy(false, "下载失败：" + eventDetail(event));
                refreshState();
                offerDownloadFallback(parseEventAppId(event));
            } else if (event.startsWith("DownloadComplete:")) {
                setBusy(false, "游戏已安装。请选择可执行文件以创建容器快捷方式。");
                refreshState();
            } else if (event.startsWith("DownloadStarted:")
                    || event.startsWith("DownloadQueued:")) {
                setBusy(false, "正在下载 Steam 游戏…");
                adapter.notifyDataSetChanged();
                refreshDownloads();
            } else if (event.startsWith("DownloadProgress:")
                    || event.startsWith("DownloadStatus:")
                    || event.startsWith("DownloadPaused:")) {
                refreshDownloads();
                adapter.notifyDataSetChanged();
            } else if (event.startsWith("DownloadCancelled:")) {
                setBusy(false, "下载已取消");
                adapter.notifyDataSetChanged();
                refreshDownloads();
            } else if (event.startsWith("FreeLicenseAdded:")) {
                int appId = parseEventAppId(event);
                freeGameRequests.remove(appId);
                for (List<SteamStorefront.StoreItem> section : storeSections.values()) {
                    for (SteamStorefront.StoreItem item : section) {
                        if (item.appId == appId) item.owned = true;
                    }
                }
                storeMessage.setText("免费游戏已添加到你的 Steam 账号。");
                storeMessage.setVisibility(View.VISIBLE);
                renderStoreSections();
                refreshState();
            } else if (event.startsWith("FreeLicenseFailed:")) {
                int appId = parseEventAppId(event);
                freeGameRequests.remove(appId);
                renderStoreSections();
                Toast.makeText(this, "无法领取免费游戏：" + eventDetail(event),
                        Toast.LENGTH_LONG).show();
            } else if (event.startsWith("AchievementsUpdated:")) {
                int appId = parseEventValueAppId(event);
                if (appId == selectedAchievementAppId) refreshAchievements();
            } else if (event.startsWith("AchievementsFailed:")) {
                int appId = parseEventAppId(event);
                if (appId == selectedAchievementAppId) {
                    achievementsSummary.setText("无法加载成就：" + eventDetail(event));
                    achievementAdapter.notifyDataSetChanged();
                }
            } else if ("GameUninstalled".equals(event) || event.startsWith("GameUninstalled:")) {
                refreshState();
                Toast.makeText(this, "已从本机移除该 Steam 游戏。",
                        Toast.LENGTH_SHORT).show();
            } else if (event.startsWith("GameUninstallFailed:")) {
                Toast.makeText(this, "无法移除 Steam 游戏：" + eventDetail(event),
                        Toast.LENGTH_LONG).show();
            } else if ("FriendsUpdated".equals(event)) {
                refreshFriends();
                refreshProfile();
            } else if (event.startsWith("FriendMessage:")) {
                appendFriendMessage(event);
            } else if (event.startsWith("FriendMessageSendFailed:")) {
                Toast.makeText(this, "无法发送消息："
                        + event.substring(event.indexOf(':') + 1), Toast.LENGTH_LONG).show();
            } else if (event.startsWith("ConnectionError:")
                    || event.startsWith("SessionError:")) {
                if (!repository.isConnected()) {
                    statusView.setText("Steam 已断开，正在重连…");
                    showReconnectDialog();
                } else {
                    setBusy(false, event.substring(event.indexOf(':') + 1));
                }
            } else if ("Disconnected".equals(event)) {
                statusView.setText("Steam 已断开，正在重连…");
                showReconnectDialog();
            }
        });
    }

    @Override
    public void onGuardCodeRequired(String destination, boolean codeWasWrong) {
        EditText codeInput = new EditText(this);
        codeInput.setSingleLine(true);
        codeInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        codeInput.setHint("Steam 令牌验证码");
        String prompt = codeWasWrong
                ? "验证码被拒绝，请输入新发送至以下位置的代码：" + destination + "."
                : "输入发送至以下位置的 Steam 令牌验证码：" + destination + ".";
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle("Steam 令牌验证")
                .setMessage(prompt)
                .setView(codeInput)
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> authManager.cancel())
                .setPositiveButton("继续", (dialog, which) ->
                        authManager.submitGuardCode(codeInput.getText().toString().trim()))
                .setOnCancelListener(dialog -> authManager.cancel())
                .create();
        alertDialog.show();
        styleGlassDialog(alertDialog);
    }

    @Override
    public void onDeviceApprovalRequired() {
        runOnUiThread(() -> statusView.setText(
                "请在 Steam 手机 App 中批准本次登录…"));
    }

    @Override
    public void onAuthenticated(String username) {
        runOnUiThread(() -> {
            setBusy(true, "登录已批准，正在连接 Steam 账号…");
            accountView.setText("正在以以下账号登录：" + username);
        });
    }

    @Override
    public void onAuthenticationFailed(String reason) {
        runOnUiThread(() -> setBusy(false, "Steam 登录失败：" + reason));
    }

    @Override
    public void onQrReady(String challengeUrl) {
        updateQr(challengeUrl);
    }

    @Override
    public void onQrRefreshed(String challengeUrl) {
        updateQr(challengeUrl);
    }

    @Override
    public void onQrAuthenticated(String username) {
        runOnUiThread(() -> {
            if (qrDialog != null) qrDialog.dismiss();
            setBusy(true, "二维码已批准，正在连接 Steam 账号…");
            accountView.setText("正在以以下账号登录：" + username);
        });
    }

    @Override
    public void onQrAuthenticationFailed(String reason) {
        runOnUiThread(() -> {
            if (qrDialog != null) qrDialog.dismiss();
            setBusy(false, "Steam 登录失败：" + reason);
        });
    }

    private void updateQr(String challengeUrl) {
        runOnUiThread(() -> {
            if (qrImage == null || qrDialog == null || !qrDialog.isShowing()) return;
            try {
                BitMatrix matrix = new MultiFormatWriter().encode(
                        challengeUrl, BarcodeFormat.QR_CODE, 512, 512);
                android.graphics.Bitmap bitmap = android.graphics.Bitmap.createBitmap(
                        matrix.getWidth(), matrix.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
                int[] pixels = new int[matrix.getWidth() * matrix.getHeight()];
                for (int y = 0; y < matrix.getHeight(); y++) {
                    for (int x = 0; x < matrix.getWidth(); x++) {
                        pixels[y * matrix.getWidth() + x] = matrix.get(x, y)
                                ? android.graphics.Color.BLACK : android.graphics.Color.WHITE;
                    }
                }
                bitmap.setPixels(pixels, 0, matrix.getWidth(), 0, 0,
                        matrix.getWidth(), matrix.getHeight());
                qrImage.setImageBitmap(bitmap);
                qrStatus.setText("用 Steam 手机 App 扫描，二维码会自动刷新。");
            } catch (WriterException e) {
                qrStatus.setText("无法生成 Steam 二维码：" + e.getMessage());
            }
        });
    }

    private void setBusy(boolean busy, String message) {
        progressBar.setVisibility(busy ? View.VISIBLE : View.GONE);
        loginButton.setEnabled(!busy);
        qrLoginButton.setEnabled(!busy);
        if (message != null) {
            statusView.setText(message);
            statusView.setVisibility(View.VISIBLE);
        }
    }

    private void appendFriendMessage(String event) {
        String prefix = "FriendMessage:";
        int directionEnd = event.indexOf(':', prefix.length());
        int steamIdEnd = directionEnd < 0 ? -1 : event.indexOf(':', directionEnd + 1);
        if (steamIdEnd < 0) return;
        try {
            long steamId = Long.parseUnsignedLong(
                    event.substring(directionEnd + 1, steamIdEnd));
            String message = new String(android.util.Base64.decode(
                    event.substring(steamIdEnd + 1), android.util.Base64.NO_WRAP),
                    java.nio.charset.StandardCharsets.UTF_8);
            StringBuilder history = chatHistory.computeIfAbsent(steamId, ignored -> new StringBuilder());
            if (history.length() > 0) history.append('\n');
            SteamFriend friend = findFriend(steamId);
            boolean outgoing = "outgoing".equals(event.substring(prefix.length(), directionEnd));
            String sender = outgoing ? "我" : friend == null ? "好友" : friend.name;
            history.append(sender).append(": ").append(message);
            if (steamId == activeChatSteamId && activeChatTranscript != null) {
                activeChatTranscript.setText(history.toString());
            }
        } catch (IllegalArgumentException e) {
            Log.w("SteamStoreActivity", "Ignoring malformed Steam friend message", e);
        }
    }

    private SteamFriend findFriend(long steamId) {
        for (SteamFriend friend : friends) {
            if (friend.steamId == steamId) return friend;
        }
        return null;
    }

    private void openFriendChat(SteamFriend friend) {
        activeChatSteamId = friend.steamId;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(8), dp(12), dp(4));
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        activeChatTranscript = new TextView(this);
        activeChatTranscript.setTextSize(13);
        activeChatTranscript.setMinHeight(dp(200));
        StringBuilder history = chatHistory.computeIfAbsent(friend.steamId,
                ignored -> new StringBuilder());
        activeChatTranscript.setText(history.length() == 0
                ? "本次会话暂无消息。" : history.toString());
        scroll.addView(activeChatTranscript);
        content.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(240)));
        EditText messageInput = new EditText(this);
        messageInput.setSingleLine(true);
        messageInput.setHint("消息 " + friend.name);
        content.addView(messageInput);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Steam 聊天")
                .setView(content)
                .setNegativeButton("关闭", null)
                .setPositiveButton("发送", null)
                .create();
        dialog.setOnDismissListener(ignored -> {
            activeChatSteamId = 0;
            activeChatTranscript = null;
        });
        dialog.show();
        styleGlassDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String message = messageInput.getText().toString().trim();
            if (message.isEmpty()) return;
            try {
                repository.sendFriendMessage(friend.steamId, message);
                messageInput.setText("");
            } catch (RuntimeException e) {
                Toast.makeText(this, "无法发送消息：" + e.getMessage(),
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Delete an installed game's files: local imports, app-managed installs and client installs. */
    private void confirmDeleteGame(SteamGame game) {
        File dir = game.installedPath != null ? new File(game.installedPath) : null;
        if (dir == null || !dir.isDirectory()) {
            Toast.makeText(this, "游戏目录不存在。", Toast.LENGTH_LONG).show();
            return;
        }
        String message = game.appId < 0
                ? "将删除本地导入的游戏文件（整个目录），且从游戏库移除。\n\n" + dir
                : "将删除本机上的游戏文件（整个目录）和 Steam 清单。"
                        + "游戏仍保留在你的 Steam 账号中，可再次下载。\n\n" + dir;
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("删除 " + game.name + "?")
                .setMessage(message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("删除游戏", (ignored, which) -> deleteGameFiles(game, dir))
                .create();
        dialog.show();
        styleGlassDialog(dialog);
    }

    private void deleteGameFiles(SteamGame game, File dir) {
        if (game.appId < 0) {
            removeLocalStagingLink(dir);
            boolean deleted = com.winlator.cmod.core.FileUtils.delete(dir);
            LocalGames.remove(this, -game.appId);
            rebuildGames();
            Toast.makeText(this, deleted ? "已删除本地游戏" : "已从游戏库移除（部分文件未能删除）",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (isAppManagedInstall(game)) {
            SteamConnectionService.uninstall(this, game.appId);
            return;
        }
        // Client-installed: steamapps/common/<installdir> plus appmanifest_<appid>.acf.
        boolean deleted = com.winlator.cmod.core.FileUtils.delete(dir);
        File steamApps = dir.getParentFile() != null ? dir.getParentFile().getParentFile() : null;
        if (steamApps != null) {
            File manifest = new File(steamApps, "appmanifest_" + game.appId + ".acf");
            if (manifest.isFile()) manifest.delete();
        }
        rebuildGames();
        Toast.makeText(this, deleted ? "已删除游戏文件" : "部分游戏文件未能删除",
                Toast.LENGTH_LONG).show();
    }

    /** Removes the steamapps/common symlink Real Steam staging may have created for a local import. */
    private void removeLocalStagingLink(File dir) {
        if (dir == null) return;
        try {
            File link = new File(com.winlator.cmod.core.SteamInstaller.getSteamDir(this),
                    "steamapps/common/" + dir.getName());
            if (java.nio.file.Files.isSymbolicLink(link.toPath())) link.delete();
        } catch (Exception ignored) {}
    }

    private void confirmRemoveGame(SteamGame game) {
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("移除 " + game.name + "?")
                .setMessage("这将从本机删除已下载的游戏文件。"
                        + "游戏仍保留在你的 Steam 账号中，但指向这些文件的快捷方式将失效。")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("移除游戏", (ignored, which) ->
                        SteamConnectionService.uninstall(this, game.appId))
                .create();
        dialog.show();
        styleGlassDialog(dialog);
    }

    private boolean isAppManagedInstall(SteamGame game) {
        if (game.installedPath == null || game.installedPath.trim().isEmpty()) return false;
        try {
            File appLibrary = new File(getFilesDir(), "imagefs/steam_games").getCanonicalFile();
            File installDirectory = new File(game.installedPath).getCanonicalFile();
            return appLibrary.equals(installDirectory.getParentFile());
        } catch (IOException e) {
            Log.w("SteamStoreActivity", "无法校验应用管理的游戏路径", e);
            return false;
        }
    }

    private void addShortcut(SteamGame game) {
        File gameRoot = new File(game.installedPath);
        if (!gameRoot.isDirectory()) {
            Toast.makeText(this, "已安装的游戏目录不存在，请同步或重新安装。",
                    Toast.LENGTH_LONG).show();
            return;
        }
        List<File> executables = findExecutables(gameRoot);
        if (executables.isEmpty()) {
            Toast.makeText(this, "该游戏目录中未找到 Windows .exe 文件。",
                    Toast.LENGTH_LONG).show();
            return;
        }
        String[] labels = new String[executables.size()];
        for (int i = 0; i < executables.size(); i++) {
            labels[i] = relativePath(gameRoot, executables.get(i));
        }
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle("选择游戏可执行文件")
                .setItems(labels, (dialog, which) -> chooseContainer(game, executables.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        alertDialog.show();
        styleGlassDialog(alertDialog);
    }

    private void installWithOfficialSteam(SteamGame game) {
        List<Container> containers = new ContainerManager(this).getContainers();
        if (containers.isEmpty()) {
            Toast.makeText(this, "请先创建一个 Winlator 容器，再安装 Steam。",
                    Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[containers.size()];
        for (int i = 0; i < containers.size(); i++) names[i] = containers.get(i).getName();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("安装 " + game.name + " 通过 Steam")
                .setItems(names, (ignored, which) ->
                        startOfficialSteamInstall(game, containers.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
        styleGlassDialog(dialog);
    }

    private void startOfficialSteamInstall(SteamGame game, Container container) {
        android.content.SharedPreferences.Editor preferences =
                PreferenceManager.getDefaultSharedPreferences(this).edit()
                        .putInt(STEAM_CLIENT_CONTAINER_PREFIX + game.appId, container.id);
        try {
            File steamExe = findOfficialSteamClient(container);
            if (steamExe == null) {
                preferences.putBoolean(
                        STEAM_PENDING_OFFICIAL_INSTALL_PREFIX + game.appId, true).apply();
                downloadAndLaunchSteamSetup(container);
            } else {
                preferences.remove(STEAM_PENDING_OFFICIAL_INSTALL_PREFIX + game.appId).apply();
                launchSteamCommand(container, steamExe, "steam://install/" + game.appId,
                        "安装 " + game.name + " 通过 Steam");
                statusView.setVisibility(View.VISIBLE);
                statusView.setText("已打开 Steam 以安装 " + game.name
                        + "。请在官方客户端中完成安装。");
            }
        } catch (IOException e) {
            Log.e("SteamStoreActivity", "无法启动官方 Steam 安装", e);
            Toast.makeText(this, "无法启动 Steam 安装：" + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void chooseInstallMethod(SteamGame game) {
        SteamConnectionService.install(this, game.appId);
    }

    /**
     * What to do with an installed game: the plain shortcut, or Bannerlator's Real-Steam launch.
     *
     * The second path is the one that matters online - it starts the title through Valve's client
     * with the account's token (SteamLite), so the game is VAC-secured and achievements, playtime
     * and friends presence belong to the real session. The plain shortcut stays for offline titles
     * and for games the client did not install.
     */
    private void chooseInstalledGameAction(SteamGame game) {
        if (game.appId < 0) {
            chooseLocalGameAction(game);
            return;
        }
        String[] actions = {"添加快捷方式（直接启动）", "用 Real Steam 启动（VAC）"};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(game.name)
                .setItems(actions, (d, which) -> {
                    if (which == 0) addShortcut(game);
                    else startRealSteam(game);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
        styleGlassDialog(dialog);
    }

    // ── Imported local games ─────────────────────────────────────────────────

    private static final int RC_IMPORT_LOCAL_TREE = 9211;

    /** Actions for an imported local game: plain shortcut, Real Steam (with its AppID), remove. */
    private void chooseLocalGameAction(SteamGame game) {
        LocalGames.Entry entry = LocalGames.byNegativeAppId(this, game.appId);
        if (entry == null) return;
        String[] actions = {"添加快捷方式（直接启动）", "用 Real Steam 启动（VAC）", "移除导入"};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(entry.name)
                .setItems(actions, (d, which) -> {
                    if (which == 0) {
                        File dir = new File(entry.dir);
                        File exe = entry.exe.isEmpty() ? SteamLibrary.guessExecutable(dir)
                                : new File(dir, entry.exe);
                        if (exe == null || !exe.isFile()) {
                            List<File> executables = findExecutables(dir);
                            if (executables.isEmpty()) {
                                Toast.makeText(this, "该游戏目录中未找到 Windows .exe 文件。",
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            String[] labels = new String[executables.size()];
                            for (int i = 0; i < executables.size(); i++) {
                                labels[i] = relativePath(dir, executables.get(i));
                            }
                            final LocalGames.Entry fEntry = entry;
                            AlertDialog pick = new AlertDialog.Builder(this)
                                    .setTitle("选择游戏可执行文件")
                                    .setItems(labels, (d2, w2) -> {
                                        fEntry.exe = relativePath(dir, executables.get(w2));
                                        LocalGames.update(this, fEntry);
                                        chooseContainer(game, executables.get(w2));
                                    })
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .create();
                            pick.show();
                            styleGlassDialog(pick);
                        }
                        else {
                            chooseContainer(game, exe);
                        }
                    }
                    else if (which == 1) {
                        // SteamLite's direct-exe mode needs no app manifest and no AppID: the agent
                        // logs on and starts the selected exe. Asking for an AppID was pointless.
                        if (entry.exe.isEmpty()) pickLocalExeForRealSteam(entry);
                        else launchRealSteamForLocal(entry);
                    }
                    else {
                        LocalGames.remove(this, entry.id);
                        rebuildGames();
                        Toast.makeText(this, "已移除导入（游戏文件未删除）", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
        styleGlassDialog(dialog);
    }

    /** Entry point: pick a folder from Android storage (copied into the imagefs) or name one already inside it. */
    private void importLocalGame() {
        String[] options = {"从 Android 存储选择游戏文件夹（复制到镜像内）", "游戏已在镜像内（输入路径）"};
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("导入本地游戏")
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
                        try {
                            startActivityForResult(intent, RC_IMPORT_LOCAL_TREE);
                        } catch (Exception e) {
                            Toast.makeText(this, "无法打开系统文件选择器：" + e.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                    else {
                        EditText input = new EditText(this);
                        input.setHint("相对镜像根目录，如 home/xuser/Games/MyGame");
                        new AlertDialog.Builder(this)
                                .setTitle("镜像内游戏路径")
                                .setView(input)
                                .setPositiveButton("导入", (d2, w2) -> {
                                    String path = input.getText().toString().trim()
                                            .replace('\\', '/');
                                    while (path.startsWith("/")) path = path.substring(1);
                                    File root = ImageFs.find(this).getRootDir();
                                    File dir = path.isEmpty() ? null : new File(root, path);
                                    if (dir == null || !dir.isDirectory()) {
                                        Toast.makeText(this, "目录不存在：" + path, Toast.LENGTH_LONG).show();
                                        return;
                                    }
                                    File safeDir = LocalGames.ensureAnsiDir(this, dir);
                                    if (!safeDir.getAbsolutePath().equals(dir.getAbsolutePath())) {
                                        Toast.makeText(this, "路径含中文/空格，已改名为 " + safeDir.getName()
                                                + "（游戏内容不变）", Toast.LENGTH_LONG).show();
                                    }
                                    completeLocalImport(safeDir, safeDir.getName());
                                })
                                .setNegativeButton(android.R.string.cancel, null)
                                .show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
        styleGlassDialog(dialog);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != RC_IMPORT_LOCAL_TREE || resultCode != RESULT_OK || data == null
                || data.getData() == null) return;
        Uri treeUri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (Exception ignored) {}
        importFromTree(treeUri);
    }

    /** Copy the picked folder into imagefs/localgames so every container reaches it via Z:. */
    private void importFromTree(Uri treeUri) {
        androidx.documentfile.provider.DocumentFile tree =
                androidx.documentfile.provider.DocumentFile.fromTreeUri(this, treeUri);
        if (tree == null || !tree.isDirectory()) {
            Toast.makeText(this, "无法读取所选文件夹。", Toast.LENGTH_LONG).show();
            return;
        }
        String name = tree.getName() == null || tree.getName().isEmpty() ? "LocalGame" : tree.getName();
        // A global folder, NOT under home/xuser: that home is a symlink to the last active
        // container, so a game imported there would disappear when another container is used.
        File destRoot = new File(ImageFs.find(this).getRootDir(), "localgames");
        if (!destRoot.exists() && !destRoot.mkdirs()) {
            Toast.makeText(this, "无法创建 localgames 目录。", Toast.LENGTH_LONG).show();
            return;
        }
        // The guest shell (winhandler) is an ANSI program: it reports a Chinese/spaced path as
        // "file not found". Store the files under an ASCII folder and keep the real title only
        // as the display name.
        File dest = LocalGames.uniqueChild(destRoot, LocalGames.asciiName(name));
        final File finalDest = dest;
        android.app.ProgressDialog progress = new android.app.ProgressDialog(this);
        progress.setMessage("正在复制游戏文件到镜像…\n" + name);
        progress.setCancelable(false);
        progress.show();
        final long[] copied = {0};
        steamClientInstallerExecutor.execute(() -> {
            try {
                copyDocumentTree(tree, finalDest, copied);
                runOnUiThread(() -> {
                    progress.dismiss();
                    if (isFinishing()) return;
                    Toast.makeText(this, "已复制 " + copied[0] + " 个文件", Toast.LENGTH_SHORT).show();
                    completeLocalImport(finalDest, name);
                });
            } catch (Exception e) {
                Log.e("SteamStoreActivity", "本地游戏复制失败", e);
                runOnUiThread(() -> {
                    progress.dismiss();
                    Toast.makeText(this, "复制失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void copyDocumentTree(androidx.documentfile.provider.DocumentFile src, File dst,
                                  long[] copied) throws IOException {
        if (isFinishing()) throw new IOException("已取消");
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) throw new IOException("无法创建目录 " + dst);
            for (androidx.documentfile.provider.DocumentFile child : src.listFiles()) {
                copyDocumentTree(child, new File(dst, child.getName()), copied);
            }
        }
        else {
            try (java.io.InputStream in = getContentResolver().openInputStream(src.getUri());
                 java.io.OutputStream out = new java.io.FileOutputStream(dst)) {
                if (in == null) throw new IOException("无法读取 " + src.getName());
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
            copied[0]++;
        }
    }

    /** Register the folder, let the user pick the exe, then offer the shortcut right away. */
    private void completeLocalImport(File dir, String displayName) {
        List<File> executables = findExecutables(dir);
        if (executables.isEmpty()) {
            LocalGames.add(this, displayName, dir.getAbsolutePath(), "");
            rebuildGames();
            Toast.makeText(this, "已导入，但目录中没有 .exe；可在游戏库中稍后指定。",
                    Toast.LENGTH_LONG).show();
            return;
        }
        String[] labels = new String[executables.size()];
        for (int i = 0; i < executables.size(); i++) {
            labels[i] = relativePath(dir, executables.get(i));
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("选择游戏可执行文件")
                .setItems(labels, (d, which) -> {
                    String rel = relativePath(dir, executables.get(which));
                    LocalGames.Entry entry = LocalGames.add(this, displayName, dir.getAbsolutePath(), rel);
                    rebuildGames();
                    SteamGame game = new SteamGame(-entry.id, "[本地] " + entry.name, dir.getName(),
                            "game", "", 0, 0, true, dir.getAbsolutePath());
                    chooseContainer(game, executables.get(which));
                })
                .setNegativeButton(android.R.string.cancel, (d, w) -> {
                    LocalGames.add(this, displayName, dir.getAbsolutePath(), "");
                    rebuildGames();
                })
                .create();
        dialog.show();
        styleGlassDialog(dialog);
    }

    /** Asks which exe to run (and remembers it) before the direct-exe Real Steam launch. */
    private void pickLocalExeForRealSteam(LocalGames.Entry entry) {
        File dir = new File(entry.dir);
        List<File> executables = findExecutables(dir);
        if (executables.isEmpty()) {
            Toast.makeText(this, "该游戏目录中未找到 Windows .exe 文件。", Toast.LENGTH_LONG).show();
            return;
        }
        if (executables.size() == 1) {
            entry.exe = relativePath(dir, executables.get(0));
            LocalGames.update(this, entry);
            launchRealSteamForLocal(entry);
            return;
        }
        String[] labels = new String[executables.size()];
        for (int i = 0; i < executables.size(); i++) labels[i] = relativePath(dir, executables.get(i));
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("选择游戏可执行文件")
                .setItems(labels, (d, which) -> {
                    entry.exe = relativePath(dir, executables.get(which));
                    LocalGames.update(this, entry);
                    launchRealSteamForLocal(entry);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dialog.show();
        styleGlassDialog(dialog);
    }

    /** Real Steam for a local import: the user supplied the title's AppID; SteamLite drives the launch. */
    private void launchRealSteamForLocal(LocalGames.Entry entry) {
        if (SteamRepository.getInstance().exportRefreshToken().isEmpty()) {
            Toast.makeText(this, "请先登录 Steam，Real Steam 需要账号令牌。", Toast.LENGTH_LONG).show();
            return;
        }
        File dir = new File(entry.dir);
        if (!dir.isDirectory()) {
            Toast.makeText(this, "游戏目录不存在：" + entry.dir, Toast.LENGTH_LONG).show();
            return;
        }
        setBusy(true, "正在准备 SteamLite…");
        steamLibraryExecutor.execute(() -> {
            boolean ready = SteamLite.ensureInstalled(this);
            runOnUiThread(() -> {
                if (isFinishing()) return;
                setBusy(false, null);
                if (!ready) {
                    Toast.makeText(this, "SteamLite 解包失败：" + SteamLite.lastError(),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                List<Container> containers = new ContainerManager(this).getContainers();
                if (containers.isEmpty()) {
                    Toast.makeText(this, "请先创建一个 Winlator 容器。", Toast.LENGTH_LONG).show();
                    return;
                }
                String[] names = new String[containers.size()];
                for (int i = 0; i < containers.size(); i++) names[i] = containers.get(i).getName();
                // Real Steam's agent stages the launch from Z:\steam\steamapps\common\
                // <installdir>. A game imported into imagefs/localgames is outside that root,
                // so link it there under a unique name first (no copy, no second install).
                File foundExe = entry.exe.isEmpty() ? null : new File(dir, entry.exe);
                if (foundExe != null && !foundExe.isFile()) foundExe = null;
                if (foundExe == null) {
                    List<File> candidates = findExecutables(dir);
                    if (!candidates.isEmpty()) foundExe = candidates.get(0);
                }
                // The staging dir may differ from the import dir, so keep launch paths separate.
                File localExe = foundExe;
                String exeNameCandidate = entry.exe;
                File launchDirCandidate = dir;
                if (localExe != null) {
                    File stagedExe = stageAsciiLaunchExe(localExe);
                    if (!stagedExe.getAbsoluteFile().equals(localExe.getAbsoluteFile())) {
                        // The exe was replaced by the ASCII alias in its own staging folder.
                        launchDirCandidate = stagedExe.getParentFile();
                        exeNameCandidate = stagedExe.getName();
                    } else {
                        exeNameCandidate = relativePath(dir, stagedExe);
                    }
                }
                final String stagedExeName = exeNameCandidate;
                final File launchDir = launchDirCandidate;
                // SteamLite's direct-exe mode starts the path from the spec verbatim, so the real
                // game location is passed as-is (Z:\localgames\<dir> or the Steam library).
                String gameExeWin = null;
                try {
                    File exeFile = stagedExeName == null || stagedExeName.isEmpty()
                            ? localExe : new File(launchDir, stagedExeName);
                    if (exeFile == null || !exeFile.isFile()) {
                        Toast.makeText(this, "游戏可执行文件不存在：" + (exeFile == null ? entry.exe : exeFile),
                                Toast.LENGTH_LONG).show();
                        return;
                    }
                    // Ludashi path adaptation: link the game into Z:\steam\steamapps\common
                    // and hand the agent a path under that marker; the imagefs path is the fallback.
                    String libraryWin = SteamPaths.libraryLaunchPath(this, entry.steamAppId,
                            dir.getName(), dir, exeFile);
                    gameExeWin = libraryWin != null ? libraryWin : windowsPathForImageFs(exeFile);
                    Log.i("SteamStoreActivity", "Real Steam local exe: " + gameExeWin
                            + (libraryWin != null ? " (steamapps/common link)" : " (imagefs path)"));
                } catch (Exception exeError) {
                    Log.w("SteamStoreActivity", "Real Steam 本地 exe 解析失败", exeError);
                    Toast.makeText(this, "Real Steam 准备失败：" + exeError.getMessage(),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                SteamLibrary.App app = new SteamLibrary.App(entry.steamAppId, entry.name,
                        launchDir.getName(), launchDir, 0, System.currentTimeMillis() / 1000L, true,
                        launchDir.getParentFile() == null ? "" : launchDir.getParentFile().getAbsolutePath());
                final String directExeWin = gameExeWin;
                AlertDialog dialog = new AlertDialog.Builder(this)
                        .setTitle("Real Steam 启动到容器")
                        .setItems(names, (d, which) -> {
                            boolean started = SteamLite.launch(this, containers.get(which), app,
                                    directExeWin, true);
                            Toast.makeText(this, started ? "正在通过 Steam 启动…"
                                    : "启动失败：" + SteamLite.lastError(), Toast.LENGTH_LONG).show();
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .create();
                dialog.show();
                styleGlassDialog(dialog);
            });
        });
    }

    /**
     * When the built-in depot downloader cannot get a single byte out of Steam, the way out is
     * Valve's own client: it speaks the same content protocol but with its own CDN selection,
     * retries and resume. Offering it here turns a dead end into a choice.
     */
    private void offerDownloadFallback(int appId) {
        if (appId <= 0 || isFinishing()) return;
        SteamGame game = repository.getDatabase().getGame(appId);
        String name = game == null ? ("app " + appId) : game.name;
        String reason = "内置下载器没有从 Steam 内容服务器取到数据。"
                + "如果你用的是“按应用代理”，请把本应用加入代理；或直接改用 Steam 官方客户端下载。";
        new AlertDialog.Builder(this)
                .setTitle("下载失败：" + name)
                .setMessage(reason)
                .setPositiveButton("用 Steam 客户端下载", (d, which) -> pickContainerForSteamDownload(appId, name))
                .setNeutralButton("重试内置下载", (d, which) ->
                        SteamConnectionService.install(this, appId))
                .setNegativeButton(android.R.string.cancel, null)
                .create()
                .show();
    }

    /** Container choice for the Valve client download path (steam://install/<appid>). */
    private void pickContainerForSteamDownload(final int appId, final String name) {
        File steamExe = new File(com.winlator.cmod.core.SteamInstaller.getSteamDir(this), "steam.exe");
        if (!steamExe.isFile()) {
            Toast.makeText(this, "请先在“Windows Steam”里下载 Valve 客户端。", Toast.LENGTH_LONG).show();
            return;
        }
        List<Container> containers = new ContainerManager(this).getContainers();
        if (containers.isEmpty()) {
            Toast.makeText(this, "请先创建一个 Winlator 容器。", Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[containers.size()];
        for (int i = 0; i < containers.size(); i++) names[i] = containers.get(i).getName();
        new AlertDialog.Builder(this)
                .setTitle("用 Steam 客户端下载 " + name)
                .setItems(names, (d, which) -> {
                    try {
                        launchSteamCommand(containers.get(which), steamExe,
                                "steam://install/" + appId, "安装 " + name + " 通过 Steam");
                        statusView.setVisibility(View.VISIBLE);
                        statusView.setText("已打开 Steam 以安装 " + name + "，请在客户端中完成下载。");
                    }
                    catch (IOException e) {
                        Toast.makeText(this, "无法启动 Steam：" + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .create()
                .show();
    }

    /** SteamLite launch: the game has to be in a library the client itself installed. */
    private void startRealSteam(SteamGame game) {
        if (SteamRepository.getInstance().exportRefreshToken().isEmpty()) {
            Toast.makeText(this, "请先登录 Steam，Real Steam 需要账号令牌。", Toast.LENGTH_LONG).show();
            return;
        }
        // Reading libraryfolders.vdf and every appmanifest is disk work - it used to run on the UI
        // thread here, which is what made "use Real Steam" feel like the store had hung.
        setBusy(true, "正在准备 SteamLite 与游戏库…");
        steamLibraryExecutor.execute(() -> {
            boolean ready = SteamLite.ensureInstalled(this);
            SteamLibrary.App found = null;
            if (ready) {
                for (SteamLibrary.App candidate : SteamLibrary.scan(this)) {
                    if (candidate.appId == game.appId && candidate.installed
                            && candidate.installDir != null) {
                        found = candidate;
                        break;
                    }
                }
            }
            final SteamLibrary.App app = found;
            final boolean unpacked = ready;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                setBusy(false, null);
                if (!unpacked) {
                    Toast.makeText(this, "SteamLite 解包失败：" + SteamLite.lastError(),
                            Toast.LENGTH_LONG).show();
                    return;
                }
                if (app == null) {
                    Toast.makeText(this, "Steam 客户端没有安装该游戏，无法使用 Real Steam。",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                List<Container> containers = new ContainerManager(this).getContainers();
                if (containers.isEmpty()) {
                    Toast.makeText(this, "请先创建一个 Winlator 容器。", Toast.LENGTH_LONG).show();
                    return;
                }
                String[] names = new String[containers.size()];
                for (int i = 0; i < containers.size(); i++) names[i] = containers.get(i).getName();
                AlertDialog dialog = new AlertDialog.Builder(this)
                        .setTitle("Real Steam 启动到容器")
                        .setItems(names, (d, which) -> {
                            // Real Steam means SteamLite, not Valve's client: the agent logs on
                            // and starts the exe itself. Passing the real Z: path keeps the smoke
                            // off Z:\steam\steam.exe (which would open the client UI instead).
                            File exe = app.guessExecutable();
                            if (exe == null) {
                                Toast.makeText(this, "找不到 " + app.name + " 的可执行文件。",
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            String exeWin;
                            try {
                                exeWin = windowsPathForImageFs(exe);
                            } catch (IOException e) {
                                Toast.makeText(this, "游戏不在镜像文件系统内：" + e.getMessage(),
                                        Toast.LENGTH_LONG).show();
                                return;
                            }
                            boolean started = SteamLite.launch(this, containers.get(which), app,
                                    exeWin, true);
                            Toast.makeText(this, started ? "正在通过 SteamLite 启动…"
                                    : "启动失败：" + SteamLite.lastError(), Toast.LENGTH_LONG).show();
                        })
                        .setNegativeButton(android.R.string.cancel, null)
                        .create();
                dialog.show();
                styleGlassDialog(dialog);
            });
        });
    }

    private void downloadAndLaunchSteamSetup(Container container) {
        setBusy(true, "正在下载官方 Steam 客户端安装程序…");
        steamClientInstallerExecutor.execute(() -> {
            try {
                File installer = downloadSteamSetup(container);
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    setBusy(false, "正在启动官方 Steam 安装程序…");
                    try {
                        launchSteamCommand(container, installer, "",
                                "安装官方 Steam 客户端");
                        Toast.makeText(this, "请在所选容器中完成 Steam 安装，" +
                                        "登录客户端后再次选择「通过 Steam 安装」。",
                                Toast.LENGTH_LONG).show();
                    } catch (IOException e) {
                        Log.e("SteamStoreActivity", "无法启动 Steam 安装程序", e);
                        setBusy(false, "无法启动 Steam 安装程序：" + e.getMessage());
                    }
                });
            } catch (IOException e) {
                Log.e("SteamStoreActivity", "无法下载官方 Steam 安装程序", e);
                runOnUiThread(() -> {
                    if (!isFinishing()) {
                        setBusy(false, "无法下载 Steam 安装程序：" + e.getMessage());
                    }
                });
            }
        });
    }

    private File downloadSteamSetup(Container container) throws IOException {
        File imageFsRoot = ImageFs.find(this).getRootDir().getCanonicalFile();
        File containerRoot = container.getRootDir().getCanonicalFile();
        String imageFsPath = imageFsRoot.getPath() + File.separator;
        if (!containerRoot.getPath().startsWith(imageFsPath)) {
            throw new IOException("所选容器不在 Winlator 镜像文件系统内。");
        }
        File setupDirectory = new File(containerRoot, ".steam-client-setup").getCanonicalFile();
        String containerPath = containerRoot.getPath() + File.separator;
        if (!setupDirectory.getPath().startsWith(containerPath)) {
            throw new IOException("Steam 安装程序路径越出了所选容器。");
        }
        if (!setupDirectory.exists() && !setupDirectory.mkdirs()) {
            throw new IOException("无法创建 Steam 安装程序目录。");
        }
        File destination = new File(setupDirectory, "SteamSetup.exe");
        File temporary = new File(setupDirectory, "SteamSetup.exe.part");
        if (temporary.exists() && !temporary.delete()) {
            throw new IOException("无法替换上一次未完成的 Steam 安装程序。");
        }

        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(STEAM_SETUP_URL).openConnection();
            connection.setConnectTimeout(20_000);
            connection.setReadTimeout(30_000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "WinlatorMali Steam Client Installer");
            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException("Steam 安装程序服务器返回 HTTP " + responseCode + ".");
            }
            long contentLength = connection.getContentLengthLong();
            if (contentLength > MAX_STEAM_SETUP_BYTES) {
                throw new IOException("Steam 安装程序下载超出允许大小。");
            }
            long received = 0L;
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[32 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedIOException("Steam 安装程序下载已取消。");
                    }
                    received += count;
                    if (received > MAX_STEAM_SETUP_BYTES) {
                        throw new IOException("Steam 安装程序下载超出允许大小。");
                    }
                    output.write(buffer, 0, count);
                }
                output.getFD().sync();
            }
            if (received < 2L) throw new IOException("Steam 安装程序下载不完整。");
            try (InputStream input = new java.io.FileInputStream(temporary)) {
                if (input.read() != 'M' || input.read() != 'Z') {
                    throw new IOException("Steam 安装程序的响应不是 Windows 可执行文件。");
                }
            }
            Files.move(temporary.toPath(), destination.toPath(),
                    StandardCopyOption.REPLACE_EXISTING);
            return destination;
        } finally {
            if (connection != null) connection.disconnect();
            if (temporary.exists() && !temporary.delete()) {
                Log.w("SteamStoreActivity", "无法删除未完成的 Steam 安装程序 " + temporary);
            }
        }
    }

    private void launchSteamCommand(Container container, File executable, String arguments,
                                    String shortcutName) throws IOException {
        File imageFsRoot = ImageFs.find(this).getRootDir().getCanonicalFile();
        File canonicalExecutable = executable.getCanonicalFile();
        String rootPath = imageFsRoot.getPath() + File.separator;
        if (!canonicalExecutable.getPath().startsWith(rootPath)) {
            throw new IOException("Steam 可执行文件不在 Winlator 镜像文件系统内。");
        }
        String relative = canonicalExecutable.getPath().substring(rootPath.length())
                .replace(File.separatorChar, '/');
        String windowsPath = "Z:\\" + relative.replace('/', '\\');
        String imageFsPath = imageFsRoot.getPath();
        String containerPath = container.getRootDir().getCanonicalPath();
        String containerHome = containerPath.startsWith(imageFsPath)
                ? containerPath.substring(imageFsPath.length())
                : "/home/" + ImageFs.USER;
        String winePrefix = containerHome + "/.wine";
        String executableParent = relative.contains("/")
                ? relative.substring(0, relative.lastIndexOf('/')) : "";
        String workingDirectory = winePrefix + "/dosdevices/z:/" + executableParent;

        File launchDirectory = new File(getCacheDir(), "steam-client-shortcuts");
        if (!launchDirectory.exists() && !launchDirectory.mkdirs()) {
            throw new IOException("无法创建临时 Steam 启动器目录。");
        }
        File desktopFile = new File(launchDirectory,
                "container-" + container.id + "-" + safeFileName(shortcutName) + ".desktop");
        try (java.io.PrintWriter writer = new java.io.PrintWriter(
                new java.io.FileWriter(desktopFile))) {
            writer.println("[Desktop Entry]");
            writer.println("Name=" + shortcutName);
            // No `env` prefix: the launcher rebuilds the command from the exe path and drops
            // everything in front of it (the session sets WINEPREFIX itself).
            writer.println("Exec=wine " + StringUtils.escapeFileDOSPath(windowsPath));
            writer.println("Type=Application");
            writer.println("Path=" + workingDirectory);
            writer.println("container_id:" + container.id);
            // The client needs the same two environment variables as its own shortcut:
            // without PROTON_DISABLE_LSTEAMCLIENT the layer rewrites steamclient64's imports and
            // the client dies with "There was a problem with your Steam installation".
            writer.println();
            writer.println("[Extra Data]");
            writer.println("envVars=" + WindowsSteamClient.ENV_DISABLE_LSTEAMCLIENT + "=1 "
                    + WindowsSteamClient.ENV_OTHER_PROCESS_RENDERING + "=0");
            if (!arguments.isEmpty()) {
                // Arguments travel in the extra, not on the Exec line: the launcher takes the exe
                // path from there and appends execArgs, so a steam://install/... on the Exec line
                // would be dropped.
                writer.println("execArgs=" + arguments);
            }
        }
        Intent intent = new Intent(this, com.winlator.cmod.XServerDisplayActivity.class);
        intent.putExtra("container_id", container.id);
        intent.putExtra("shortcut_path", desktopFile.getAbsolutePath());
        intent.putExtra("shortcut_name", shortcutName);
        startActivity(intent);
    }

    private File findOfficialSteamGameDirectory(Container container, int appId)
            throws IOException {
        File steamExe = findOfficialSteamClient(container);
        if (steamExe == null) return null;
        File steamApps = new File(steamExe.getParentFile(), "steamapps");
        File manifest = new File(steamApps, "appmanifest_" + appId + ".acf");
        if (!manifest.isFile()) return null;
        String installDirectoryName = null;
        boolean installed = false;
        try (BufferedReader reader = new BufferedReader(new FileReader(manifest))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.startsWith("\"StateFlags\"")) {
                    String[] fields = trimmed.split("\"");
                    if (fields.length < 4) continue;
                    try {
                        installed = (Integer.parseInt(fields[3].trim()) & 4) != 0;
                    } catch (NumberFormatException e) {
                        throw new IOException("Steam 应用清单的安装状态无效。", e);
                    }
                } else if (trimmed.startsWith("\"installdir\"")) {
                    String[] fields = trimmed.split("\"");
                    if (fields.length >= 4) installDirectoryName = fields[3];
                }
            }
        }
        if (!installed || installDirectoryName == null || installDirectoryName.trim().isEmpty()) {
            return null;
        }
        File commonDirectory = new File(steamApps, "common").getCanonicalFile();
        File gameDirectory = new File(commonDirectory, installDirectoryName).getCanonicalFile();
        if (!gameDirectory.getPath().startsWith(commonDirectory.getPath() + File.separator)
                || !gameDirectory.isDirectory()) return null;
        return gameDirectory;
    }

    private void chooseContainer(SteamGame game, File executable) {
        List<Container> containers = new ContainerManager(this).getContainers();
        if (containers.isEmpty()) {
            Toast.makeText(this, "请先创建一个 Winlator 容器，再添加游戏快捷方式。",
                    Toast.LENGTH_LONG).show();
            return;
        }
        String[] names = new String[containers.size()];
        for (int i = 0; i < containers.size(); i++) names[i] = containers.get(i).getName();
        AlertDialog alertDialog = new AlertDialog.Builder(this)
                .setTitle("选择 Winlator 容器")
                .setItems(names, (dialog, which) ->
                        writeGameShortcut(game, executable, containers.get(which)))
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        alertDialog.show();
        styleGlassDialog(alertDialog);
    }

    /** Imagefs file -> the guest's Z: path (canonical, so staging aliases resolve to the real exe). */
    private String windowsPathForImageFs(File file) throws IOException {
        File root = ImageFs.find(this).getRootDir().getCanonicalFile();
        File canonical = file.getCanonicalFile();
        if (!canonical.getPath().startsWith(root.getPath() + File.separator))
            throw new IOException("不在镜像文件系统内：" + canonical);
        return "Z:\\" + canonical.getPath().substring(root.getPath().length() + 1)
                .replace(File.separatorChar, '\\');
    }

    /** True when every path segment is plain ASCII without spaces (winhandler is an ANSI exe). */
    private static boolean isAnsiSafePath(String path) {
        return LocalGames.isAnsiSafePath(path);
    }

    /**
     * winhandler (and its ShellExecuteExA) cannot open a path with non-ASCII characters or
     * spaces on some Wine builds. When the game lives at such a path, expose its folder through
     * an ASCII symlink and launch the exe from there.
     *
     * <p>The exe keeps its own file name whenever that name is ASCII. Unity derives its data
     * folder from the executable's name ({@code MyGame.exe} -> {@code MyGame_Data}); renaming it
     * to {@code game.exe} makes the player report a missing data folder.
     */
    private File stageAsciiLaunchExe(File executable) {
        try {
            File imageFsRoot = ImageFs.find(this).getRootDir().getCanonicalFile();
            String relative = executable.getCanonicalPath().substring(imageFsRoot.getPath().length() + 1)
                    .replace(File.separatorChar, '/');
            if (isAnsiSafePath(relative)) return executable;

            File stageRoot = new File(imageFsRoot, "localgames/stage");
            if (!stageRoot.isDirectory() && !stageRoot.mkdirs()) return executable;
            String key = Integer.toHexString(executable.getParentFile().getCanonicalPath().hashCode());
            File stageDir = new File(stageRoot, "game_" + key);
            if (java.nio.file.Files.isSymbolicLink(stageDir.toPath()) && !stageDir.exists())
                stageDir.delete();
            if (!stageDir.exists()) {
                try {
                    java.nio.file.Files.createSymbolicLink(stageDir.toPath(), executable.getParentFile().toPath());
                } catch (Exception ignored) {}
            }
            if (!stageDir.isDirectory()) return executable;

            // The folder is the only non-ASCII part: keep the exe's own name (Unity's _Data rule).
            String fileName = executable.getName();
            if (isAnsiSafePath(fileName)) {
                File linked = new File(stageDir, fileName);
                if (linked.isFile()) return linked;
            }

            File stageExe = new File(stageDir, "game.exe");
            if (java.nio.file.Files.isSymbolicLink(stageExe.toPath()) && !stageExe.exists())
                stageExe.delete();
            if (!stageExe.isFile()) {
                try {
                    java.nio.file.Files.createSymbolicLink(stageExe.toPath(), executable.toPath());
                } catch (Exception ignored) {}
            }
            // The alias is called game.exe, so Unity (and any <exe>_Data lookup) needs game_Data.
            linkUnityDataFolder(executable, stageExe);
            return stageExe.isFile() ? stageExe : executable;
        } catch (Exception e) {
            Log.w("SteamStoreActivity", "ASCII staging failed", e);
            return executable;
        }
    }

    /**
     * Unity locates {@code <exe base>_Data} next to the executable it was started as. When the
     * exe had to be aliased to "game.exe", link the real data folder under that name too.
     */
    private void linkUnityDataFolder(File realExe, File stageExe) {
        try {
            if (stageExe == null || !stageExe.getParentFile().isDirectory()) return;
            String base = realExe.getName();
            int dot = base.lastIndexOf('.');
            if (dot > 0) base = base.substring(0, dot);
            File data = new File(realExe.getParentFile(), base + "_Data");
            if (!data.isDirectory()) return;
            File alias = new File(stageExe.getParentFile(), "game_Data");
            if (java.nio.file.Files.isSymbolicLink(alias.toPath()) && !alias.exists()) alias.delete();
            if (!alias.exists()) {
                java.nio.file.Files.createSymbolicLink(alias.toPath(), data.toPath());
                Log.i("SteamStoreActivity", "Unity data alias: " + alias + " -> " + data);
            }
        } catch (Exception e) {
            Log.w("SteamStoreActivity", "could not link Unity data folder", e);
        }
    }

    private void writeGameShortcut(SteamGame game, File executable, Container container) {
        // Ludashi path adaptation first: C:\LudashiGames\<appid> is a prefix symlink to the game
        // directory, so the Exec line is short, ASCII and on C: without staging copies or
        // renamed executables. The imagefs path stays as the fallback when symlinks are refused.
        try {
            File ludashiRoot = new File(game.installedPath).getCanonicalFile();
            String ludashiWin = SteamPaths.directLaunchPath(container, game.appId, ludashiRoot, executable);
            String ludashiCwd = SteamPaths.directWorkingDirectory(this, container, game.appId, ludashiRoot, executable);
            if (ludashiWin != null && ludashiCwd != null) {
                writeGameShortcutAt(game, executable, container, ludashiWin, ludashiCwd);
                return;
            }
            Log.w("SteamStoreActivity", "LudashiGames link unavailable, falling back to the imagefs path");
        } catch (IOException e) {
            Log.w("SteamStoreActivity", "Ludashi path adaptation failed: " + e.getMessage());
        }
        writeGameShortcutImageFs(game, executable, container);
    }

    /** Writes the desktop shortcut for an already-resolved Windows path and working directory. */
    private void writeGameShortcutAt(SteamGame game, File executable, Container container,
                                     String windowsPath, String workingDirectory) {
        try {
            File desktopDirectory = container.getDesktopDir();
            if (!desktopDirectory.exists() && !desktopDirectory.mkdirs()) {
                throw new IOException("无法创建容器桌面目录。");
            }
            String baseName = safeFileName(game.name);
            String shortcutName = baseName;
            for (int suffix = 2; new File(desktopDirectory, shortcutName + ".desktop").exists(); suffix++) {
                shortcutName = baseName + " (" + suffix + ")";
            }
            File desktopFile = new File(desktopDirectory, shortcutName + ".desktop");
            try (java.io.PrintWriter writer = new java.io.PrintWriter(
                    new java.io.FileWriter(desktopFile))) {
                writer.println("[Desktop Entry]");
                writer.println("Name=" + shortcutName);
                writer.println("Exec=wine \"" + windowsPath + "\"");
                writer.println("Type=Application");
                writer.println("Path=" + workingDirectory);
                writer.println("Icon=" + shortcutName);
                writer.println("container_id:" + container.id);
                writer.println();
                writer.println("[Extra Data]");
                writer.println("steam_id=" + game.appId);
                writer.println("steamAppId=" + game.appId);
                writer.println("coverArtSelectionPending=1");
            }
            File iconDirectory = container.getIconsDir(64);
            if (!iconDirectory.exists() && !iconDirectory.mkdirs()) {
                Log.w("SteamStoreActivity", "无法创建容器图标目录：" + iconDirectory);
            } else {
                ExeIconExtractor.extractAsync(executable,
                        new File(iconDirectory, shortcutName + ".png"), false, null);
            }
            Toast.makeText(this, "快捷方式已添加到 " + container.getName()
                    + "。到「快捷方式」中点击即可在该容器内直接运行。",
                    Toast.LENGTH_LONG).show();
        } catch (IOException e) {
            Toast.makeText(this, "无法创建快捷方式：" + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void writeGameShortcutImageFs(SteamGame game, File executable, Container container) {
        try {
            executable = stageAsciiLaunchExe(executable);
            File imageFsRoot = ImageFs.find(this).getRootDir().getAbsoluteFile();
            // Do NOT canonicalize the exe: it may be the ASCII staging symlink, and resolving
            // it would put the non-ASCII real path back into the shortcut.
            File shortcutExe = executable.getAbsoluteFile();
            String rootPath = imageFsRoot.getPath() + File.separator;
            if (!shortcutExe.getPath().startsWith(rootPath)) {
                throw new IOException("游戏可执行文件不在 Winlator 镜像文件系统内。");
            }
            String relative = shortcutExe.getPath().substring(rootPath.length())
                    .replace(File.separatorChar, '/');
            String windowsPath = "Z:\\" + relative.replace('/', '\\');
            File desktopDirectory = container.getDesktopDir();
            if (!desktopDirectory.exists() && !desktopDirectory.mkdirs()) {
                throw new IOException("无法创建容器桌面目录。");
            }
            String baseName = safeFileName(game.name);
            String shortcutName = baseName;
            for (int suffix = 2; new File(desktopDirectory, shortcutName + ".desktop").exists(); suffix++) {
                shortcutName = baseName + " (" + suffix + ")";
            }

            String imageFsPath = imageFsRoot.getPath();
            String containerPath = container.getRootDir().getCanonicalPath();
            String containerHome = containerPath.startsWith(imageFsPath)
                    ? containerPath.substring(imageFsPath.length())
                    : "/home/" + ImageFs.USER;
            String winePrefix = containerHome + "/.wine";
            String executableParent = relative.contains("/")
                    ? relative.substring(0, relative.lastIndexOf('/')) : "";
            String workingDirectory = winePrefix + "/dosdevices/z:/"
                    + executableParent;
            File desktopFile = new File(desktopDirectory, shortcutName + ".desktop");
            try (java.io.PrintWriter writer = new java.io.PrintWriter(
                    new java.io.FileWriter(desktopFile))) {
                writer.println("[Desktop Entry]");
                writer.println("Name=" + shortcutName);
                // Raw Windows path, quoted: Shortcut keeps Windows paths literally and winhandler's
                // CRT parses the quotes; escaping produced four backslashes and broken spaces.
                writer.println("Exec=env WINEPREFIX=\"" + winePrefix + "\" wine \""
                        + windowsPath + "\"");
                writer.println("Type=Application");
                writer.println("Path=" + workingDirectory);
                writer.println("Icon=" + shortcutName);
                writer.println("container_id:" + container.id);
                writer.println();
                writer.println("[Extra Data]");
                writer.println("steam_id=" + game.appId);
                writer.println("steamAppId=" + game.appId);
                writer.println("coverArtSelectionPending=1");
            }

            File iconDirectory = container.getIconsDir(64);
            if (!iconDirectory.exists() && !iconDirectory.mkdirs()) {
                Log.w("SteamStoreActivity", "无法创建容器图标目录：" + iconDirectory);
            } else {
                ExeIconExtractor.extractAsync(executable,
                        new File(iconDirectory, shortcutName + ".png"), false, null);
            }
            Toast.makeText(this, "快捷方式已添加到 " + container.getName()
                    + "。到「快捷方式」中点击即可在该容器内直接运行。",
                    Toast.LENGTH_LONG).show();
        } catch (IOException e) {
            Toast.makeText(this, "无法创建快捷方式：" + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private String stageSteamGameDirectory(SteamGame game, File executable,
                                           Container container) throws IOException {
        if (game.appId <= 0) throw new IOException("Steam 返回了无效的游戏 ID。");
        File appLibrary = new File(getFilesDir(), "imagefs/steam_games").getCanonicalFile();
        String appLibraryPath = appLibrary.getPath() + File.separator;
        if (!executable.getPath().startsWith(appLibraryPath)) {
            throw new IOException("下载的游戏可执行文件不在 Steam 游戏库内。");
        }
        String relative = executable.getPath().substring(appLibraryPath.length());
        int separator = relative.indexOf(File.separatorChar);
        if (separator <= 0 || separator == relative.length() - 1) {
            throw new IOException("无法解析已下载的 Steam 游戏目录。");
        }
        String installDirectory = relative.substring(0, separator);
        String relativeExecutable = relative.substring(separator + 1);
        File gameDirectory = new File(appLibrary, installDirectory).getCanonicalFile();
        if (!gameDirectory.getPath().startsWith(appLibraryPath) || !gameDirectory.isDirectory()) {
            throw new IOException("已下载的 Steam 游戏目录不存在。");
        }

        File driveC = new File(container.getRootDir(), ".wine/drive_c").getCanonicalFile();
        File commonDirectory = new File(driveC,
                "Program Files (x86)/Steam/steamapps/common").getCanonicalFile();
        if (!commonDirectory.getPath().startsWith(driveC.getPath() + File.separator)) {
            throw new IOException("Steam 游戏库解析到了容器之外。");
        }
        if (!commonDirectory.exists() && !commonDirectory.mkdirs()) {
            throw new IOException("无法创建 Steam 游戏库目录。");
        }
        File link = new File(commonDirectory, "WinlatorApp-" + game.appId);
        if (Files.isSymbolicLink(link.toPath())) {
            if (!link.getCanonicalFile().equals(gameDirectory)) Files.delete(link.toPath());
        } else if (link.exists() && !link.getCanonicalFile().equals(gameDirectory)) {
            throw new IOException("Steam 安装路径已被另一款游戏占用。");
        }
        if (!link.exists() && !Files.isSymbolicLink(link.toPath())) {
            try {
                Os.symlink(gameDirectory.getAbsolutePath(), link.getAbsolutePath());
            } catch (ErrnoException e) {
                throw new IOException("无法把下载的游戏链接到 Steam。", e);
            }
        }
        if (!link.getCanonicalFile().equals(gameDirectory)) {
            throw new IOException("Steam 游戏目录链接解析失败。");
        }
        return "C:\\Program Files (x86)\\Steam\\steamapps\\common\\WinlatorApp-"
                + game.appId + "\\" + relativeExecutable.replace(File.separatorChar, '\\');
    }

    private File findOfficialSteamClient(Container container) throws IOException {
        File driveC = new File(container.getRootDir(), ".wine/drive_c").getCanonicalFile();
        String driveCPath = driveC.getPath() + File.separator;
        File[] candidates = {
                new File(driveC, "Program Files (x86)/Steam/steam.exe"),
                new File(driveC, "Program Files/Steam/steam.exe")
        };
        for (File candidate : candidates) {
            File canonicalCandidate = candidate.getCanonicalFile();
            if (canonicalCandidate.getPath().startsWith(driveCPath)
                    && canonicalCandidate.isFile()) return canonicalCandidate;
        }
        return null;
    }

    private List<File> findExecutables(File root) {
        List<File> result = new ArrayList<>();
        int[] inspected = {0};
        collectExecutables(root, root, 0, inspected, result);
        return result;
    }

    private void collectExecutables(File root, File directory, int depth,
                                    int[] inspected, List<File> result) {
        if (depth > 5 || inspected[0] >= 1000 || result.size() >= 80) return;
        File[] children = directory.listFiles();
        if (children == null) return;
        java.util.Arrays.sort(children, (left, right) ->
                left.getName().compareToIgnoreCase(right.getName()));
        for (File child : children) {
            if (inspected[0] >= 1000 || result.size() >= 80) return;
            inspected[0]++;
            try {
                if (!child.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator)) continue;
            } catch (IOException e) {
                continue;
            }
            if (child.isDirectory()) {
                String name = child.getName().toLowerCase(Locale.ROOT);
                if (!name.contains("redist") && !name.contains("directx")
                        && !name.contains("vcredist") && !name.contains("support")) {
                    collectExecutables(root, child, depth + 1, inspected, result);
                }
            } else if (child.isFile() && child.getName().toLowerCase(Locale.ROOT).endsWith(".exe")) {
                result.add(child);
            }
        }
    }

    private static String relativePath(File root, File file) {
        String rootPath = root.getAbsolutePath() + File.separator;
        String path = file.getAbsolutePath();
        return path.startsWith(rootPath) ? path.substring(rootPath.length()) : file.getName();
    }

    private static String safeFileName(String input) {
        String name = input.replaceAll("[<>:\"/\\\\|?*\\p{Cntrl}]", "_").trim();
        return name.isEmpty() ? "Steam Game" : name;
    }

    private static String formatSize(long bytes) {
        if (bytes >= 1_073_741_824L) return String.format(Locale.US, "%.1f GB", bytes / 1_073_741_824.0);
        if (bytes >= 1_048_576L) return String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0);
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
    }

    private int gameColumnCount() {
        return isLandscapeLayout() ? 4 : 2;
    }

    private boolean isLandscapeLayout() {
        return getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    private void applySteamShadowPolicy(View view) {
        if (!ThemeManager.isFullLiquidGlassEnabled(this) || view == null) return;
        view.setElevation(0f);
        view.setTranslationZ(0f);
        view.setStateListAnimator(null);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applySteamShadowPolicy(group.getChildAt(i));
            }
        }
    }

    private LinearLayout.LayoutParams glassPanelParams(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.topMargin = topMargin;
        return params;
    }

    private android.graphics.drawable.Drawable glassSurface(float radiusDp) {
        return ThemeManager.createThemedSurfaceDrawable(this, radiusDp);
    }

    private GradientDrawable rectangularButton(int fillColor, int strokeColor) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        boolean liquidGlass = ThemeManager.isFullLiquidGlassEnabled(this);
        boolean translucentFill = Color.alpha(fillColor) < 255;
        drawable.setColor(!liquidGlass && translucentFill
                ? ThemeManager.getPrimaryColor(this) : fillColor);
        drawable.setCornerRadius(dp(9));
        drawable.setStroke(dp(1), !liquidGlass && translucentFill
                ? ThemeManager.getDividerColor(this) : strokeColor);
        return drawable;
    }

    private GradientDrawable createThemedDownloadActionBackground() {
        int accent = ThemeManager.getAccentColor(this);
        int surface = ThemeManager.getSurfaceColor(this);
        boolean liquidGlass = ThemeManager.isFullLiquidGlassEnabled(this);
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.RECTANGLE);
        drawable.setCornerRadius(dp(9));
        drawable.setColor(liquidGlass
                ? androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 88)
                : androidx.core.graphics.ColorUtils.blendARGB(surface, accent, 0.28f));
        drawable.setStroke(dp(1), liquidGlass
                ? androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 180)
                : ThemeManager.getDividerColor(this));
        return drawable;
    }

    private void styleGlassDialog(AlertDialog dialog) {
        if (dialog.getWindow() == null) return;
        dialog.getWindow().setBackgroundDrawable(ThemeManager.createThemedSurfaceDrawable(this, 22));
        if (ThemeManager.isFullLiquidGlassEnabled(this)) {
            dialog.getWindow().setElevation(0f);
            GlassWindowEffects.applyDialogBlur(dialog.getWindow(), this);
        }
    }

    private void styleFullBlurDialog(AlertDialog dialog) {
        if (dialog.getWindow() == null) return;
        dialog.getWindow().setBackgroundDrawable(ThemeManager.createThemedSurfaceDrawable(this, 22));
        if (ThemeManager.isFullLiquidGlassEnabled(this)) {
            dialog.getWindow().setElevation(0f);
            GlassWindowEffects.applyFullDialogBlur(dialog.getWindow(), this);
        }
    }

    private float glassElevation(int elevationDp) {
        return ThemeManager.isFullLiquidGlassEnabled(this) ? 0f : dp(elevationDp);
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class GameCardSpacing extends RecyclerView.ItemDecoration {
        private final int spacing;

        GameCardSpacing(int spacing) {
            this.spacing = spacing;
        }

        @Override
        public void getItemOffsets(@NonNull android.graphics.Rect outRect, @NonNull View view,
                                   @NonNull RecyclerView parent,
                                   @NonNull RecyclerView.State state) {
            outRect.set(spacing, spacing, spacing, spacing);
        }
    }

    private final class GameAdapter extends RecyclerView.Adapter<GameAdapter.GameHolder> {
        @NonNull
        @Override
        public GameHolder onCreateViewHolder(@NonNull android.view.ViewGroup parent, int viewType) {
            CardView card = new CardView(SteamStoreActivity.this);
            card.setRadius(dp(18));
            card.setCardElevation(glassElevation(5));
            card.setUseCompatPadding(!ThemeManager.isFullLiquidGlassEnabled(SteamStoreActivity.this));
            card.setCardBackgroundColor(ThemeManager.getSurfaceColor(SteamStoreActivity.this));
            card.setClipToOutline(true);
            card.setClickable(true);
            card.setFocusable(true);
            card.setForeground(getDrawable(android.R.drawable.list_selector_background));

            FrameLayout cover = new FrameLayout(SteamStoreActivity.this);
            card.addView(cover, new CardView.LayoutParams(
                    CardView.LayoutParams.MATCH_PARENT, dp(isLandscapeLayout() ? 142 : 190)));

            ImageView artwork = new ImageView(SteamStoreActivity.this);
            artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
            artwork.setImageResource(R.drawable.cover_art_placeholder);
            cover.addView(artwork, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

            TextView badge = new TextView(SteamStoreActivity.this);
            badge.setTextSize(9);
            badge.setTypeface(null, android.graphics.Typeface.BOLD);
            badge.setTextColor(Color.WHITE);
            badge.setGravity(Gravity.CENTER);
            badge.setPadding(dp(8), dp(5), dp(8), dp(5));
            FrameLayout.LayoutParams badgeParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP | Gravity.END);
            badgeParams.setMargins(0, dp(9), dp(9), 0);
            cover.addView(badge, badgeParams);

            LinearLayout info = new LinearLayout(SteamStoreActivity.this);
            info.setOrientation(LinearLayout.VERTICAL);
            int cardPadding = isLandscapeLayout() ? 6 : 8;
            info.setPadding(dp(cardPadding), dp(cardPadding), dp(cardPadding), dp(cardPadding));
            info.setBackgroundResource(R.drawable.shortcut_info_blur);
            FrameLayout.LayoutParams infoParams = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM);
            cover.addView(info, infoParams);

            TextView title = new TextView(SteamStoreActivity.this);
            title.setTextColor(ThemeManager.getOnSurfaceTextColor(SteamStoreActivity.this));
            title.setTextSize(isLandscapeLayout() ? 11 : 13);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(title);

            TextView details = new TextView(SteamStoreActivity.this);
            details.setTextColor(ThemeManager.getSelectedPreset(SteamStoreActivity.this).onSurfaceVariant);
            details.setTextSize(isLandscapeLayout() ? 8 : 9);
            details.setMaxLines(1);
            details.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            detailsParams.topMargin = dp(3);
            info.addView(details, detailsParams);

            Button action = new Button(SteamStoreActivity.this);
            action.setAllCaps(false);
            action.setTextColor(ThemeManager.getOnSurfaceTextColor(SteamStoreActivity.this));
            action.setTextSize(12);
            action.setMinHeight(dp(38));
            action.setMinimumHeight(dp(38));
            action.setMinWidth(0);
            action.setMinimumWidth(0);
            action.setMaxLines(1);
            action.setEllipsize(android.text.TextUtils.TruncateAt.END);
            action.setPadding(dp(2), 0, dp(2), 0);
            action.setTextColor(ThemeManager.getOnSurfaceTextColor(SteamStoreActivity.this));
            action.setBackground(glassSurface(12));
            action.setElevation(glassElevation(3));
            Button remove = new Button(SteamStoreActivity.this);
            remove.setAllCaps(false);
            remove.setText("移除");
            remove.setTextColor(ThemeManager.getOnSurfaceTextColor(SteamStoreActivity.this));
            remove.setTextSize(10);
            remove.setMinHeight(dp(38));
            remove.setMinimumHeight(dp(38));
            remove.setPadding(dp(3), 0, dp(3), 0);
            remove.setBackground(glassSurface(12));
            remove.setElevation(glassElevation(3));
            LinearLayout actionRow = new LinearLayout(SteamStoreActivity.this);
            actionRow.setGravity(Gravity.CENTER_VERTICAL);
            int actionHeight = isLandscapeLayout() ? 30 : 34;
            LinearLayout.LayoutParams actionRowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(actionHeight));
            actionRowParams.topMargin = dp(4);
            actionRow.addView(action, new LinearLayout.LayoutParams(0, dp(actionHeight), 1));
            LinearLayout.LayoutParams removeParams =
                    new LinearLayout.LayoutParams(dp(62), dp(actionHeight));
            removeParams.leftMargin = dp(5);
            remove.setMinWidth(0);
            remove.setMinimumWidth(0);
            remove.setMaxLines(1);
            remove.setTextSize(9);
            remove.setPadding(dp(1), 0, dp(1), 0);
            actionRow.addView(remove, removeParams);
            info.addView(actionRow, actionRowParams);

            badge.setBackground(glassSurface(14));
            return new GameHolder(card, artwork, title, details, badge, action, remove);
        }

        @Override
        public void onBindViewHolder(@NonNull GameHolder holder, int position) {
            SteamGame game = filteredGames.get(position);
            boolean downloading = SteamDepotDownloadManager.isDownloading(game.appId);
            boolean appManagedInstall = game.installed && isAppManagedInstall(game);
            holder.title.setText(game.name);
            holder.details.setText((game.appId < 0
                    ? game.installed ? "本地导入" : "本地导入（目录缺失）"
                    : game.installed
                    ? appManagedInstall ? "已安装" : "已通过 Steam 客户端安装"
                    : "账号已拥有")
                    + (game.installed && game.installedSizeBytes > 0
                    ? "  ·  " + formatSize(game.installedSizeBytes) : ""));
            holder.badge.setText(downloading ? "下载中" : game.installed ? "已安装" : "已拥有");
            boolean paused = SteamDepotDownloadManager.isPaused(game.appId);
            holder.action.setText(game.installed ? "添加快捷方式"
                    : downloading ? paused ? "继续下载" : "暂停下载"
                    : "安装");
            holder.action.setTextSize(game.installed ? 9 : 12);
            File deleteDir = game.installedPath != null ? new File(game.installedPath) : null;
            boolean deletable = game.installed && deleteDir != null && deleteDir.isDirectory();
            holder.remove.setVisibility(deletable ? View.VISIBLE : View.GONE);
            String artworkUrl = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/"
                    + game.appId + "/library_600x900.jpg";
            Glide.with(SteamStoreActivity.this)
                    .load(artworkUrl)
                    .placeholder(R.drawable.cover_art_placeholder)
                    .error(R.drawable.cover_art_placeholder)
                    .centerCrop()
                    .into(holder.artwork);
            holder.action.setOnClickListener(view -> {
                if (game.installed) {
                    // Both kinds of install go through the menu now: a game the client installed is
                    // exactly the one Real Steam can start.
                    chooseInstalledGameAction(game);
                }
                else if (SteamDepotDownloadManager.isDownloading(game.appId)) {
                    if (SteamDepotDownloadManager.isPaused(game.appId)) {
                        SteamConnectionService.resume(SteamStoreActivity.this, game.appId);
                    } else {
                        SteamConnectionService.pause(SteamStoreActivity.this, game.appId);
                    }
                }
                else chooseInstallMethod(game);
            });
            holder.remove.setOnClickListener(view -> {
                if (deletable) confirmDeleteGame(game);
            });
        }

        @Override
        public int getItemCount() {
            return filteredGames.size();
        }

        final class GameHolder extends RecyclerView.ViewHolder {
            final ImageView artwork;
            final TextView title;
            final TextView details;
            final TextView badge;
            final Button action;
            final Button remove;

            GameHolder(View itemView, ImageView artwork, TextView title,
                       TextView details, TextView badge, Button action, Button remove) {
                super(itemView);
                this.artwork = artwork;
                this.title = title;
                this.details = details;
                this.badge = badge;
                this.action = action;
                this.remove = remove;
            }
        }
    }

    private final class AchievementAdapter extends RecyclerView.Adapter<AchievementAdapter.AchievementHolder> {
        @Override
        public int getItemViewType(int position) {
            return achievementItems.isEmpty() ? 1 : 0;
        }

        @NonNull
        @Override
        public AchievementHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == 1) {
                TextView empty = new TextView(SteamStoreActivity.this);
                empty.setText("Steam 返回游戏统计后，成就会显示在这里。");
                empty.setTextSize(12);
                empty.setPadding(dp(12), dp(12), dp(12), dp(12));
                empty.setBackground(glassSurface(16));
                return new AchievementHolder(empty, null, null, null, null);
            }
            LinearLayout card = new LinearLayout(SteamStoreActivity.this);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(10), dp(9), dp(10), dp(9));
            card.setBackground(glassSurface(16));
            ImageView icon = new ImageView(SteamStoreActivity.this);
            icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
            card.addView(icon, new LinearLayout.LayoutParams(dp(54), dp(54)));
            LinearLayout text = new LinearLayout(SteamStoreActivity.this);
            text.setOrientation(LinearLayout.VERTICAL);
            text.setPadding(dp(10), 0, 0, 0);
            card.addView(text, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            TextView title = new TextView(SteamStoreActivity.this);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setMaxLines(1);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.addView(title);
            TextView description = new TextView(SteamStoreActivity.this);
            description.setTextSize(11);
            description.setMaxLines(2);
            description.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.addView(description);
            TextView state = new TextView(SteamStoreActivity.this);
            state.setTextSize(10);
            state.setTextColor(ThemeManager.getSelectedPreset(SteamStoreActivity.this).onSurfaceVariant);
            text.addView(state);
            return new AchievementHolder(card, icon, title, description, state);
        }

        @Override
        public void onBindViewHolder(@NonNull AchievementHolder holder, int position) {
            if (achievementItems.isEmpty()) return;
            SteamAchievement achievement = achievementItems.get(position);
            boolean revealDetails = !achievement.hidden || achievement.unlocked;
            holder.title.setText(revealDetails && !achievement.displayName.isEmpty()
                    ? achievement.displayName : "隐藏成就");
            holder.description.setText(revealDetails && !achievement.description.isEmpty()
                    ? achievement.description : "解锁该成就后可查看详情。");
            holder.state.setText(achievement.unlocked
                    ? achievement.unlockedAt.isEmpty() ? "已解锁" : "已解锁 · " + achievement.unlockedAt
                    : "未解锁");
            String icon = achievement.unlocked
                    ? achievement.iconUrl : achievement.lockedIconUrl;
            if (icon == null || icon.isEmpty()) {
                Glide.with(SteamStoreActivity.this).clear(holder.icon);
                holder.icon.setImageResource(R.drawable.cover_art_placeholder);
                holder.icon.setAlpha(achievement.unlocked ? 1f : 0.55f);
            } else {
                Glide.with(SteamStoreActivity.this)
                        .load(icon)
                        .placeholder(R.drawable.cover_art_placeholder)
                        .error(R.drawable.cover_art_placeholder)
                        .into(holder.icon);
                holder.icon.setAlpha(1f);
            }
        }

        @Override
        public int getItemCount() {
            return Math.max(1, achievementItems.size());
        }

        final class AchievementHolder extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView title;
            final TextView description;
            final TextView state;

            AchievementHolder(View itemView, ImageView icon, TextView title,
                              TextView description, TextView state) {
                super(itemView);
                this.icon = icon;
                this.title = title;
                this.description = description;
                this.state = state;
            }
        }
    }

    private final class BadgeAdapter extends RecyclerView.Adapter<BadgeAdapter.BadgeHolder> {
        @Override
        public int getItemViewType(int position) {
            return badges.isEmpty() ? 1 : 0;
        }

        @NonNull
        @Override
        public BadgeHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            if (viewType == 1) {
                TextView empty = new TextView(SteamStoreActivity.this);
                empty.setText("公开 Steam 徽章会显示在这里。");
                empty.setTextSize(12);
                empty.setPadding(dp(12), dp(12), dp(12), dp(12));
                empty.setBackground(glassSurface(16));
                return new BadgeHolder(empty, null, null, null);
            }
            LinearLayout card = new LinearLayout(SteamStoreActivity.this);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(dp(10), dp(9), dp(10), dp(9));
            card.setBackground(glassSurface(16));
            ImageView image = new ImageView(SteamStoreActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            card.addView(image, new LinearLayout.LayoutParams(dp(64), dp(64)));
            LinearLayout text = new LinearLayout(SteamStoreActivity.this);
            text.setOrientation(LinearLayout.VERTICAL);
            text.setPadding(dp(10), 0, 0, 0);
            card.addView(text, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            TextView title = new TextView(SteamStoreActivity.this);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.addView(title);
            TextView details = new TextView(SteamStoreActivity.this);
            details.setTextSize(11);
            details.setTextColor(ThemeManager.getSelectedPreset(SteamStoreActivity.this).onSurfaceVariant);
            details.setMaxLines(2);
            details.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.addView(details);
            return new BadgeHolder(card, image, title, details);
        }

        @Override
        public void onBindViewHolder(@NonNull BadgeHolder holder, int position) {
            if (badges.isEmpty()) return;
            SteamBadge badge = badges.get(position);
            holder.title.setText(badge.name);
            String details = badge.xp.isEmpty() ? "Steam 个人徽章" : badge.xp + " XP";
            if (!badge.unlockedAt.isEmpty()) details += " · " + badge.unlockedAt;
            holder.details.setText(details);
            Glide.with(SteamStoreActivity.this)
                    .load(badge.imageUrl)
                    .placeholder(R.drawable.cover_art_placeholder)
                    .error(R.drawable.cover_art_placeholder)
                    .into(holder.image);
        }

        @Override
        public int getItemCount() {
            return Math.max(1, badges.size());
        }

        final class BadgeHolder extends RecyclerView.ViewHolder {
            final ImageView image;
            final TextView title;
            final TextView details;

            BadgeHolder(View itemView, ImageView image, TextView title, TextView details) {
                super(itemView);
                this.image = image;
                this.title = title;
                this.details = details;
            }
        }
    }

    private final class NewsAdapter extends RecyclerView.Adapter<NewsAdapter.NewsHolder> {
        @NonNull
        @Override
        public NewsHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LinearLayout card = new LinearLayout(SteamStoreActivity.this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(12), dp(10), dp(12), dp(10));
            card.setBackground(glassSurface(16));

            ImageView image = new ImageView(SteamStoreActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setVisibility(View.GONE);
            card.addView(image, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(150)));

            TextView title = new TextView(SteamStoreActivity.this);
            title.setTextSize(15);
            title.setTypeface(null, android.graphics.Typeface.BOLD);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            titleParams.topMargin = dp(4);
            card.addView(title, titleParams);

            TextView date = new TextView(SteamStoreActivity.this);
            date.setTextSize(10);
            date.setTextColor(ThemeManager.getSelectedPreset(SteamStoreActivity.this).onSurfaceVariant);
            card.addView(date);

            TextView summary = new TextView(SteamStoreActivity.this);
            summary.setTextSize(12);
            summary.setMaxLines(4);
            summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            summaryParams.topMargin = dp(5);
            card.addView(summary, summaryParams);
            RecyclerView.LayoutParams cardParams = new RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(dp(2), dp(3), dp(2), dp(5));
            card.setLayoutParams(cardParams);
            return new NewsHolder(card, image, title, date, summary);
        }

        @Override
        public void onBindViewHolder(@NonNull NewsHolder holder, int position) {
            SteamNewsItem item = newsItems.get(position);
            holder.title.setText(item.title);
            holder.date.setText(item.published);
            holder.summary.setText(item.summary);
            if (item.imageUrl.isEmpty()) {
                Glide.with(SteamStoreActivity.this).clear(holder.image);
                holder.image.setVisibility(View.GONE);
            } else {
                holder.image.setVisibility(View.VISIBLE);
                Glide.with(SteamStoreActivity.this).load(item.imageUrl)
                        .placeholder(R.drawable.cover_art_placeholder)
                        .error(R.drawable.cover_art_placeholder)
                        .into(holder.image);
            }
            holder.itemView.setOnClickListener(view -> showNewsArticle(item));
        }

        @Override
        public int getItemCount() {
            return newsItems.size();
        }

        final class NewsHolder extends RecyclerView.ViewHolder {
            final ImageView image;
            final TextView title;
            final TextView date;
            final TextView summary;

            NewsHolder(View itemView, ImageView image, TextView title,
                       TextView date, TextView summary) {
                super(itemView);
                this.image = image;
                this.title = title;
                this.date = date;
                this.summary = summary;
            }
        }
    }

    private final class FriendAdapter extends RecyclerView.Adapter<FriendAdapter.FriendHolder> {
            @NonNull
            @Override
            public FriendHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                if (viewType == 1) {
                    TextView empty = sectionHeading("暂无 Steam 好友。");
                    return new FriendHolder(empty, null, null, null, null);
                }
                CardView card = new CardView(SteamStoreActivity.this);
                card.setRadius(dp(16));
                card.setCardElevation(glassElevation(3));
                card.setUseCompatPadding(!ThemeManager.isFullLiquidGlassEnabled(SteamStoreActivity.this));
                card.setCardBackgroundColor(Color.TRANSPARENT);
                LinearLayout row = new LinearLayout(SteamStoreActivity.this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(10), dp(8), dp(8), dp(8));
                card.addView(row);
                ImageView avatar = new ImageView(SteamStoreActivity.this);
                avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
                avatar.setBackgroundResource(R.drawable.shortcut_cover_frame);
                row.addView(avatar, new LinearLayout.LayoutParams(dp(48), dp(48)));
                LinearLayout labels = new LinearLayout(SteamStoreActivity.this);
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setPadding(dp(10), 0, dp(6), 0);
                row.addView(labels, new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                TextView name = new TextView(SteamStoreActivity.this);
                name.setTypeface(null, android.graphics.Typeface.BOLD);
                labels.addView(name);
                TextView presence = new TextView(SteamStoreActivity.this);
                presence.setTextSize(11);
                labels.addView(presence);
                Button chat = new Button(SteamStoreActivity.this);
                chat.setText("聊天");
                chat.setAllCaps(false);
                row.addView(chat);
                card.setBackground(glassSurface(16));
                return new FriendHolder(card, avatar, name, presence, chat);
            }

            @Override
            public void onBindViewHolder(@NonNull FriendHolder holder, int position) {
                if (friends.isEmpty()) return;
                SteamFriend friend = friends.get(position);
                holder.name.setText(friend.name);
                holder.presence.setText(friend.game.isEmpty() ? friend.status
                        : friend.status + " · " + friend.game);
                holder.chat.setVisibility(View.GONE);
                String avatarUrl = steamAvatarUrl(friend.avatar);
                if (avatarUrl == null) {
                    Glide.with(SteamStoreActivity.this).clear(holder.avatar);
                    holder.avatar.setImageResource(R.drawable.cover_art_placeholder);
                } else {
                    Glide.with(SteamStoreActivity.this)
                            .load(avatarUrl)
                            .placeholder(R.drawable.cover_art_placeholder)
                            .error(R.drawable.cover_art_placeholder)
                            .circleCrop()
                            .into(holder.avatar);
                }
                holder.itemView.setOnClickListener(view -> openFriendChat(friend));
                holder.chat.setOnClickListener(view -> openFriendChat(friend));
            }

            @Override
            public int getItemViewType(int position) {
                return friends.isEmpty() ? 1 : 0;
            }

            @Override
            public int getItemCount() {
                return Math.max(1, friends.size());
            }

            final class FriendHolder extends RecyclerView.ViewHolder {
                final ImageView avatar;
                final TextView name;
                final TextView presence;
                final Button chat;

                FriendHolder(View itemView, ImageView avatar, TextView name,
                             TextView presence, Button chat) {
                    super(itemView);
                    this.avatar = avatar;
                    this.name = name;
                    this.presence = presence;
                    this.chat = chat;
                }
            }
        }

    private final class DownloadAdapter extends RecyclerView.Adapter<DownloadAdapter.DownloadHolder> {
            @NonNull
            @Override
            public DownloadHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
                if (viewType == 1) {
                    TextView empty = sectionHeading("暂无下载。请到「游戏库」安装游戏。");
                    return new DownloadHolder(empty, null, null, null, null, null, null, null);
                }
                LinearLayout card = new LinearLayout(SteamStoreActivity.this);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setPadding(dp(14), dp(12), dp(14), dp(12));
                card.setBackground(glassSurface(18));
                card.setLayoutParams(new RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                TextView title = new TextView(SteamStoreActivity.this);
                title.setTypeface(null, android.graphics.Typeface.BOLD);
                card.addView(title);
                TextView status = new TextView(SteamStoreActivity.this);
                status.setTextSize(12);
                LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                statusParams.topMargin = dp(3);
                card.addView(status, statusParams);
                ProgressBar progress = new ProgressBar(SteamStoreActivity.this, null,
                        android.R.attr.progressBarStyleHorizontal);
                progress.setMax(100);
                LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(6));
                progressParams.topMargin = dp(9);
                card.addView(progress, progressParams);
                TextView size = new TextView(SteamStoreActivity.this);
                size.setTextSize(11);
                LinearLayout.LayoutParams sizeParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                sizeParams.topMargin = dp(4);
                card.addView(size, sizeParams);
                LinearLayout actions = new LinearLayout(SteamStoreActivity.this);
                actions.setGravity(Gravity.CENTER);
                Button pauseResume = new Button(SteamStoreActivity.this);
                pauseResume.setAllCaps(false);
                pauseResume.setMinHeight(dp(44));
                pauseResume.setMinimumHeight(dp(44));
                pauseResume.setBackground(createThemedDownloadActionBackground());
                pauseResume.setTextColor(ThemeManager.getOnSurfaceTextColor(SteamStoreActivity.this));
                Button cancel = new Button(SteamStoreActivity.this);
                cancel.setAllCaps(false);
                cancel.setText("取消");
                cancel.setMinHeight(dp(44));
                cancel.setMinimumHeight(dp(44));
                cancel.setBackground(ThemeManager.createThemedSurfaceDrawable(
                        SteamStoreActivity.this, 9));
                cancel.setTextColor(ThemeManager.getOnSurfaceTextColor(SteamStoreActivity.this));
                LinearLayout.LayoutParams actionButtonParams = new LinearLayout.LayoutParams(
                        0, dp(44), 1);
                actionButtonParams.setMargins(0, 0, dp(5), 0);
                actions.addView(pauseResume, actionButtonParams);
                LinearLayout.LayoutParams cancelButtonParams = new LinearLayout.LayoutParams(
                        0, dp(44), 1);
                cancelButtonParams.setMargins(dp(5), 0, 0, 0);
                actions.addView(cancel, cancelButtonParams);
                LinearLayout.LayoutParams actionsParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
                actionsParams.topMargin = dp(7);
                card.addView(actions, actionsParams);
                return new DownloadHolder(card, title, status, progress, size, actions,
                        pauseResume, cancel);
            }

            @Override
            public void onBindViewHolder(@NonNull DownloadHolder holder, int position) {
                if (downloads.isEmpty()) return;
                SteamDownload download = downloads.get(position);
                holder.title.setText(download.name);
                boolean complete = "Complete".equals(download.status);
                holder.status.setText(complete ? "已安装"
                        : download.paused ? "已暂停" : trStatus(download.status));
                boolean failed = download.status.startsWith("Failed");
                holder.status.setTextColor(failed ? 0xFFFF8B8B : 0xFFE0E7F0);
                boolean hasDepotProgress = download.currentDepotProgress >= 0;
                holder.progress.setIndeterminate(!failed && !complete && !download.paused
                        && !hasDepotProgress);
                holder.progress.setProgress(complete ? 100
                        : hasDepotProgress ? download.currentDepotProgress : 0);
                String progressLabel = complete ? "下载完成"
                        : hasDepotProgress ? "当前 depot · "
                        + download.currentDepotProgress + "%" : download.status;
                // "0 KB" on its own tells the user nothing: say which step the transfer is stuck
                // in (usually "getting the depot manifest" - the request to Valve's content
                // server directory).
                String sizeText = complete ? "已安装完成"
                        : download.downloadedBytes <= 0
                        ? "尚未传输任何数据（" + progressLabel + "）"
                        : "从 Steam 传输 " + formatSize(download.downloadedBytes)
                        + "（压缩数据，非安装后体积）";
                holder.size.setText(progressLabel + " · " + sizeText);
                holder.actions.setVisibility(complete ? View.GONE : View.VISIBLE);
                holder.pauseResume.setText(failed ? "重试"
                        : download.paused ? "继续" : "暂停");
                holder.pauseResume.setOnClickListener(view -> {
                    if (failed) {
                        SteamConnectionService.install(SteamStoreActivity.this, download.appId);
                    } else if (download.paused) {
                        SteamConnectionService.resume(SteamStoreActivity.this, download.appId);
                    } else {
                        SteamConnectionService.pause(SteamStoreActivity.this, download.appId);
                    }
                });
                holder.cancel.setOnClickListener(view ->
                        SteamConnectionService.cancel(SteamStoreActivity.this, download.appId));
            }

            @Override
            public int getItemViewType(int position) {
                return downloads.isEmpty() ? 1 : 0;
            }

            @Override
            public int getItemCount() {
                return Math.max(1, downloads.size());
            }

            final class DownloadHolder extends RecyclerView.ViewHolder {
                final TextView title;
                final TextView status;
                final ProgressBar progress;
                final TextView size;
                final View actions;
                final Button pauseResume;
                final Button cancel;

                DownloadHolder(View itemView, TextView title, TextView status, ProgressBar progress,
                               TextView size, View actions, Button pauseResume, Button cancel) {
                    super(itemView);
                    this.title = title;
                    this.status = status;
                    this.progress = progress;
                    this.size = size;
                    this.actions = actions;
                    this.pauseResume = pauseResume;
                    this.cancel = cancel;
                }
            }
    }
}
