package com.winlator.cmod.contentdialog;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.preference.PreferenceManager;

import com.winlator.cmod.R;
import com.winlator.cmod.XServerDisplayActivity;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.renderer.PostProcessing;
import com.winlator.cmod.widget.SeekBar;
import com.winlator.cmod.widget.XServerView;
import com.winlator.cmod.xserver.XServer;

import android.widget.ImageView;

/** In-game graphics settings for the EGL renderer: color presets, upscaler, sharpening, effects and FPS limit. */
public class GraphicsEnhancementsDialog extends ContentDialog {
    private static final int[] FPS_LIMITS = {0, 30, 45, 60, 90, 120};

    private final XServerDisplayActivity activity;
    private final SharedPreferences preferences;
    private final boolean isDarkMode;
    private final String initialConfig;
    private final int initialFpsLimit;
    private PostProcessing settings;
    private boolean updatingUI = false;
    private final android.os.Handler winFgApplyHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable winFgApplyRunnable;

    private final Spinner sUpscaler;
    private final View llUpscalerSharpness;
    private final SeekBar sbUpscalerSharpness;
    private final CheckBox cbFitGameWindow;
    private final CheckBox cbFrameGen;
    private final Spinner sColorPreset;
    private final Spinner sFrameGenTarget;
    private final Spinner sFrameGenQuality;
    private final Spinner sFrameGenEngine;
    private final TextView tvFrameGenEngineHint;
    private final TextView tvFrameGenTitle;
    private final View llFrameGenEngine;
    private final View llFrameGenMode;
    private final View llFrameGenQuality;
    private final View llFrameGenMultiplier;
    private final Spinner sFrameGenMultiplier;
    private final View llWinFgSettings;
    private final Spinner sFrameGenModel;
    private final SeekBar sbFrameGenFlowScale;
    private static final String[] FG_ENGINE_NAMES = {"Win-FG（内置）", "LSFG（需导入 Lossless.dll）", "WFG（Ludashi）"};
    private static final String[] FG_ENGINE_VALUES = {"winfg", "lsfg", "wfg"};
    // Bannerlator's win-fg interpolation models: 3 = single-direction optical flow, 4 = bidirectional.
    private static final String[] FG_MODEL_NAMES = {"光学流（单方向，开销低）", "双向（遮挡更稳，更平滑）"};
    private static final int[] FG_MODELS = {3, 4};
    private static final String[] FG_QUALITY_NAMES = {"均衡（更快）", "画质（运动更平滑，GPU 约多 40%）"};
    private static final String[] FG_TARGET_NAMES = {"2x（固定）", "自动 - 目标 60 fps", "自动 - 目标 90 fps", "自动 - 目标 120 fps"};
    private static final int[] FG_TARGETS = {0, 60, 90, 120};
    private static final String[] FG_MULTIPLIER_NAMES = {"2x", "3x", "4x"};
    private static final int[] FG_MULTIPLIERS = {2, 3, 4};
    private final View llPresetStrength;
    private final SeekBar sbPresetStrength;
    private final Spinner sSharpenMode;
    private final View llSharpenSettings;
    private final SeekBar sbSharpenLevel;
    private final SeekBar sbBrightness;
    private final SeekBar sbContrast;
    private final SeekBar sbGamma;
    private final CheckBox cbHDR;
    private final CheckBox cbFXAA;
    private final CheckBox cbToon;
    private final CheckBox cbCRT;
    private final CheckBox cbNTSC;
    private final Spinner sFPSLimit;
    private final EditText etCustomFPSLimit;
    private final View llAdvanced;
    private final ImageView ivAdvancedArrow;

    public GraphicsEnhancementsDialog(XServerDisplayActivity activity) {
        super(activity, R.layout.graphics_enhancements_dialog);
        this.activity = activity;
        setIcon(R.drawable.ic_graphics_enhancements);
        setTitle(R.string.graphics_enhancements);

        preferences = PreferenceManager.getDefaultSharedPreferences(activity);
        isDarkMode = preferences.getBoolean("dark_mode", true);

        XServerView xServerView = activity.getXServerView();
        XServer xServer = activity.getXServer();
        // X++ has no XServerView: the activity keeps the live config. Reading the saved one here
        // made the dialog open with frame generation "off" and cancel it on the next apply.
        initialConfig = activity.getRuntimePostProcessing();
        // The user's own limit, not the temporary pace frame generation applies while armed.
        initialFpsLimit = activity.getUserFpsLimit();
        settings = new PostProcessing(initialConfig);

        sUpscaler = findViewById(R.id.SUpscaler);
        llUpscalerSharpness = findViewById(R.id.LLUpscalerSharpness);
        sbUpscalerSharpness = findViewById(R.id.SBUpscalerSharpness);
        cbFitGameWindow = findViewById(R.id.CBFitGameWindow);
        cbFrameGen = findViewById(R.id.CBFrameGen);
        sColorPreset = findViewById(R.id.SColorPreset);
        sFrameGenTarget = findViewById(R.id.SFrameGenTarget);
        sFrameGenQuality = findViewById(R.id.SFrameGenQuality);
        sFrameGenEngine = findViewById(R.id.SFrameGenEngine);
        tvFrameGenEngineHint = findViewById(R.id.TVFrameGenEngineHint);
        tvFrameGenTitle = findViewById(R.id.TVFrameGenTitle);
        llFrameGenEngine = findViewById(R.id.LLFrameGenEngine);
        llFrameGenMode = findViewById(R.id.LLFrameGenMode);
        llFrameGenQuality = findViewById(R.id.LLFrameGenQuality);
        llFrameGenMultiplier = findViewById(R.id.LLFrameGenMultiplier);
        sFrameGenMultiplier = findViewById(R.id.SFrameGenMultiplier);
        llWinFgSettings = findViewById(R.id.LLWinFgSettings);
        sFrameGenModel = findViewById(R.id.SFrameGenModel);
        sbFrameGenFlowScale = findViewById(R.id.SBFrameGenFlowScale);
        // X++ EGL renderer: WFG has no Vulkan context there, so the whole frame-generation
        // section is hidden instead of offering a switch that cannot do anything.
        if (activity != null && activity.isXppEglSession()) {
            for (View v : new View[]{tvFrameGenTitle, cbFrameGen, llFrameGenEngine, llFrameGenMode,
                    llFrameGenQuality, llFrameGenMultiplier, llWinFgSettings, tvFrameGenEngineHint}) {
                if (v != null) v.setVisibility(View.GONE);
            }
        }
        llPresetStrength = findViewById(R.id.LLPresetStrength);
        sbPresetStrength = findViewById(R.id.SBPresetStrength);
        sSharpenMode = findViewById(R.id.SSharpenMode);
        llSharpenSettings = findViewById(R.id.LLSharpenSettings);
        sbSharpenLevel = findViewById(R.id.SBSharpenLevel);
        sbBrightness = findViewById(R.id.SBBrightness);
        sbContrast = findViewById(R.id.SBContrast);
        sbGamma = findViewById(R.id.SBGamma);
        cbHDR = findViewById(R.id.CBEnableHDR);
        cbFXAA = findViewById(R.id.CBEnableFXAA);
        cbToon = findViewById(R.id.CBEnableToon);
        cbCRT = findViewById(R.id.CBEnableCRT);
        cbNTSC = findViewById(R.id.CBEnableNTSC);
        sFPSLimit = findViewById(R.id.SFPSLimit);
        etCustomFPSLimit = findViewById(R.id.ETCustomFPSLimit);
        llAdvanced = findViewById(R.id.LLAdvanced);
        ivAdvancedArrow = findViewById(R.id.IVAdvancedArrow);

        fitScrollToDialog();
        applyThemeToEditText(etCustomFPSLimit, isDarkMode);
        for (Spinner spinner : new Spinner[]{sUpscaler, sColorPreset, sSharpenMode, sFPSLimit, sFrameGenTarget, sFrameGenQuality, sFrameGenEngine, sFrameGenModel, sFrameGenMultiplier}) {
            spinner.setPopupBackgroundResource(isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);
        }
        sUpscaler.setAdapter(createAdapter(activity, PostProcessing.UPSCALERS));
        sColorPreset.setAdapter(createAdapter(activity, PostProcessing.PRESET_NAMES));
        sFrameGenTarget.setAdapter(createAdapter(activity, FG_TARGET_NAMES));
        sFrameGenQuality.setAdapter(createAdapter(activity, FG_QUALITY_NAMES));
        sFrameGenEngine.setAdapter(createAdapter(activity, FG_ENGINE_NAMES));
        sFrameGenModel.setAdapter(createAdapter(activity, FG_MODEL_NAMES));
        sFrameGenMultiplier.setAdapter(createAdapter(activity, FG_MULTIPLIER_NAMES));
        sFrameGenMultiplier.setSelection(fgMultiplierIndex(activity.getFrameGenMultiplier()));
        sSharpenMode.setAdapter(createAdapter(activity, PostProcessing.SHARPEN_MODES));
        sbUpscalerSharpness.setSuffix("%");
        sbPresetStrength.setSuffix("%");
        sbFrameGenFlowScale.setSuffix("%");

        loadFpsLimit(initialFpsLimit);
        settings.fpsLimit = initialFpsLimit;
        updateUI();
        setupListeners();

        // Advanced starts collapsed unless something in it is already in use.
        setAdvancedExpanded(settings.hasAdvancedOptions());
        findViewById(R.id.LLAdvancedHeader).setOnClickListener(v -> setAdvancedExpanded(llAdvanced.getVisibility() != View.VISIBLE));

        findViewById(R.id.IVFPSLimitInfo).setOnClickListener(v -> showFPSLimitInfo());
        findViewById(R.id.IVFrameGenInfo).setOnClickListener(v -> showFrameGenInfo());

        View btSaveForGame = findViewById(R.id.BTSaveForGame);
        btSaveForGame.setVisibility(activity.hasShortcut() ? View.VISIBLE : View.GONE);
        btSaveForGame.setOnClickListener(v -> {
            activity.savePostProcessing(settings.toString(), true);
            AppUtils.showToast(activity, "已为此游戏保存");
        });

        findViewById(R.id.BTSaveAsDefault).setOnClickListener(v -> {
            activity.savePostProcessing(settings.toString(), false);
            AppUtils.showToast(activity, "已保存为容器默认");
        });

        findViewById(R.id.BTResetEnhancements).setOnClickListener(v -> {
            settings = new PostProcessing();
            updateUI();
            applySettings();
        });

        setOnConfirmCallback(() -> {
            // A slider drag that ended less than 300 ms ago is still pending: commit it now.
            if (winFgApplyRunnable != null) {
                winFgApplyHandler.removeCallbacks(winFgApplyRunnable);
                winFgApplyRunnable.run();
                winFgApplyRunnable = null;
            }
            applySettings();
            applyFpsLimit();
        });

        setOnCancelCallback(() -> {
            activity.setRuntimePostProcessing(initialConfig);
            activity.setUserFpsLimit(initialFpsLimit);
            PostProcessing initial = new PostProcessing(initialConfig);
            initial.fpsLimit = initialFpsLimit;
            // X++ applied the changes live; restore the frame generation state the dialog opened with.
            if (activity.isNativeX11Session()) {
                activity.applyNativeFrameGeneration(initial.frameGen, "wfg",
                        activity.getFrameGenMultiplier());
            } else if (xServerView != null && xServerView.isVulkanRendererActive()) {
                activity.applyNativeFrameGeneration(initial.frameGen,
                        activity.getRendererSetting("frameGenEngine", "winfg"),
                        activity.getFrameGenMultiplier());
            }
            com.winlator.cmod.core.RefreshRateUtils.setFrameCadence(activity, initial.displayCadence());
        });
    }

    private void setAdvancedExpanded(boolean expanded) {
        llAdvanced.setVisibility(expanded ? View.VISIBLE : View.GONE);
        ivAdvancedArrow.setImageResource(expanded ? R.drawable.icon_list_item_expanded : R.drawable.icon_list_item_folded);
    }

    /**
     * Keeps the layout's fixed scroll height, but on short (landscape) screens the dialog squeezes its content
     * area below that height, hiding the bottom of the list. Shrink the ScrollView to the visible area so the
     * last options can still be scrolled into view. Only this dialog is affected.
     */
    private void fitScrollToDialog() {
        ViewGroup frame = getContentView().findViewById(R.id.FrameLayout);
        if (frame == null || frame.getChildCount() == 0) return;
        View scrollView = frame.getChildAt(0);
        frame.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            int available = bottom - top;
            ViewGroup.LayoutParams params = scrollView.getLayoutParams();
            if (available > 0 && available < scrollView.getHeight() && params.height != available) {
                params.height = available;
                scrollView.post(() -> scrollView.setLayoutParams(params));
            }
        });
    }

    private void setupListeners() {
        setOnItemSelected(sUpscaler, position -> settings.upscaler = position);
        setOnItemSelected(sColorPreset, position -> settings.setPresetIndex(position));
        setOnItemSelected(sFrameGenTarget, position -> settings.frameGenTarget = FG_TARGETS[position]);
        setOnItemSelected(sFrameGenQuality, position -> settings.frameGenQuality = position == 1);
        setOnItemSelected(sFrameGenMultiplier, position -> {
            if (updatingUI) return;
            int multiplier = FG_MULTIPLIERS[position];
            activity.saveFrameGenMultiplier(multiplier);
            XServerView view = activity.getXServerView();
            if (view != null || activity.isNativeX11Session())
                activity.applyNativeFrameGeneration(settings.frameGen,
                        activity.isNativeX11Session() ? "wfg"
                                : activity.getRendererSetting("frameGenEngine", "winfg"), multiplier);
        });
        setOnItemSelected(sFrameGenEngine, position -> {
            String engine = FG_ENGINE_VALUES[position];
            activity.saveFrameGenEngine(engine);
            updateFrameGenEngineHint(engine);
            updateVisibility();
        });
        setOnItemSelected(sFrameGenModel, position -> {
            if (updatingUI) return;
            activity.saveWinFgTuning(FG_MODELS[position], activity.getWinFgFlowScale());
        });
        // Dragging the slider used to rebuild the win-fg chain (and its pipelines) on every step, which
        // froze the game for a moment each time. Apply once the finger settles.
        sbFrameGenFlowScale.setOnValueChangeListener((sb, value) -> {
            if (updatingUI) return;
            if (winFgApplyRunnable != null) winFgApplyHandler.removeCallbacks(winFgApplyRunnable);
            winFgApplyRunnable = () -> activity.saveWinFgTuning(activity.getWinFgModel(), value / 100f);
            winFgApplyHandler.postDelayed(winFgApplyRunnable, 300);
        });
        setOnItemSelected(sSharpenMode, position -> settings.sharpenMode = position - 1);
        setOnItemSelected(sFPSLimit, position -> {
            etCustomFPSLimit.setVisibility(position == FPS_LIMITS.length ? View.VISIBLE : View.GONE);
            applyFpsLimit();
        });

        sbUpscalerSharpness.setOnValueChangeListener((sb, value) -> onSettingChanged(() -> settings.upscalerSharpness = value / 100f));
        sbPresetStrength.setOnValueChangeListener((sb, value) -> onSettingChanged(() -> settings.presetStrength = value / 100f));
        sbSharpenLevel.setOnValueChangeListener((sb, value) -> onSettingChanged(() -> settings.sharpenLevel = value));
        sbBrightness.setOnValueChangeListener((sb, value) -> onSettingChanged(() -> settings.brightness = value));
        sbContrast.setOnValueChangeListener((sb, value) -> onSettingChanged(() -> settings.contrast = value));
        sbGamma.setOnValueChangeListener((sb, value) -> onSettingChanged(() -> settings.gamma = value));

        cbFitGameWindow.setOnCheckedChangeListener((v, checked) -> onSettingChanged(() -> settings.fitWindow = checked));
        cbFrameGen.setOnCheckedChangeListener((v, checked) -> {
            onSettingChanged(() -> settings.frameGen = checked);
            updateVisibility();
        });
        cbHDR.setOnCheckedChangeListener((v, checked) -> onSettingChanged(() -> settings.hdr = checked));
        cbFXAA.setOnCheckedChangeListener((v, checked) -> onSettingChanged(() -> settings.fxaa = checked));
        cbToon.setOnCheckedChangeListener((v, checked) -> onSettingChanged(() -> settings.toon = checked));
        cbCRT.setOnCheckedChangeListener((v, checked) -> onSettingChanged(() -> settings.crt = checked));
        cbNTSC.setOnCheckedChangeListener((v, checked) -> onSettingChanged(() -> settings.ntsc = checked));

        etCustomFPSLimit.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                applyFpsLimit();
            }
            @Override
            public void afterTextChanged(android.text.Editable s) {}
        });
    }

    private interface OnPositionSelected {
        void call(int position);
    }

    private void setOnItemSelected(Spinner spinner, OnPositionSelected callback) {
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                onSettingChanged(() -> callback.call(position));
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void onSettingChanged(Runnable change) {
        if (updatingUI) return;
        change.run();
        updateVisibility();
        applySettings();
    }

    private void updateUI() {
        updatingUI = true;
        sUpscaler.setSelection(settings.upscaler);
        sbUpscalerSharpness.setValue(settings.upscalerSharpness * 100f);
        cbFitGameWindow.setChecked(settings.fitWindow);
        cbFrameGen.setChecked(settings.frameGen);
        sColorPreset.setSelection(settings.getPresetIndex());
        int fgTargetIndex = 0;
        for (int i = 0; i < FG_TARGETS.length; i++) if (FG_TARGETS[i] == settings.frameGenTarget) fgTargetIndex = i;
        sFrameGenTarget.setSelection(fgTargetIndex);
        sFrameGenQuality.setSelection(settings.frameGenQuality ? 1 : 0);
        // X++ always runs the Ludashi WFG engine (all renderer choices present it the same way);
        // the X11 Vulkan path keeps Win-FG / LSFG.
        String engine = activity.getRendererSetting("frameGenEngine", "winfg");
        if (activity.isNativeX11Session()) {
            engine = "wfg";
            activity.saveFrameGenEngine("wfg");
        }
        else if ("wfg".equalsIgnoreCase(engine)) {
            engine = "winfg";
        }
        sFrameGenEngine.setSelection("wfg".equalsIgnoreCase(engine) ? 2 : ("lsfg".equalsIgnoreCase(engine) ? 1 : 0));
        sFrameGenModel.setSelection(activity.getWinFgModel() == 3 ? 0 : 1);
        sbFrameGenFlowScale.setValue(activity.getWinFgFlowScale() * 100f);
        updateFrameGenEngineHint(engine);
        sbPresetStrength.setValue(settings.presetStrength * 100f);
        sSharpenMode.setSelection(settings.sharpenMode + 1);
        sbSharpenLevel.setValue(settings.sharpenLevel);
        sbBrightness.setValue(settings.brightness);
        sbContrast.setValue(settings.contrast);
        sbGamma.setValue(settings.gamma);
        cbHDR.setChecked(settings.hdr);
        cbFXAA.setChecked(settings.fxaa);
        cbToon.setChecked(settings.toon);
        cbCRT.setChecked(settings.crt);
        cbNTSC.setChecked(settings.ntsc);
        updateVisibility();
        // Spinner selections are delivered asynchronously; keep listeners muted until they settle.
        sUpscaler.post(() -> updatingUI = false);
    }

    private static int fgMultiplierIndex(int multiplier) {
        for (int i = 0; i < FG_MULTIPLIERS.length; i++) if (FG_MULTIPLIERS[i] == multiplier) return i;
        return 0;
    }

    private void updateVisibility() {
        boolean edgeUpscaler = settings.upscaler == PostProcessing.UPSCALER_SGSR || settings.upscaler == PostProcessing.UPSCALER_FSR;
        llUpscalerSharpness.setVisibility(edgeUpscaler ? View.VISIBLE : View.GONE);
        llPresetStrength.setVisibility(settings.preset != 0 ? View.VISIBLE : View.GONE);
        llSharpenSettings.setVisibility(settings.sharpenMode != PostProcessing.SHARPEN_OFF ? View.VISIBLE : View.GONE);
        // Engine selection and Win-FG tuning are Vulkan-only. The OpenGL renderer always runs
        // ZeroFG and reads only the target/quality entries above, so showing "Win-FG / LSFG"
        // and model/flow there would be settings that do nothing.
        XServerView xServerView = activity.getXServerView();
        boolean xpp = activity.isNativeX11Session();
        boolean vulkan = xServerView != null && xServerView.isVulkanRendererActive();
        // X++ runs Ludashi's WFG: engine is fixed, ZeroFG has no meaning there.
        if (tvFrameGenTitle != null)
            tvFrameGenTitle.setText(xpp ? "帧生成（WFG）" : (vulkan ? "帧生成" : "帧生成（ZeroFG）"));
        if (llFrameGenEngine != null)
            llFrameGenEngine.setVisibility(xpp ? View.GONE : (vulkan ? View.VISIBLE : View.GONE));
        if (tvFrameGenEngineHint != null && xpp) {
            tvFrameGenEngineHint.setText("WFG（Ludashi 插帧）：X++ 下 EGL / Vulkan / DisplayX 共用同一引擎，"
                    + "倍率决定每帧生成的中间帧数，流光强度对应运动补偿力度；"
                    + "启用后本次启动以 Vulkan 呈现承载 WFG（Ludashi 引擎限制）。");
        }
        if (llFrameGenMode != null)
            llFrameGenMode.setVisibility(xpp ? View.GONE : (vulkan ? View.GONE : View.VISIBLE));
        if (llFrameGenQuality != null)
            llFrameGenQuality.setVisibility(xpp ? View.GONE : (vulkan ? View.GONE : View.VISIBLE));
        if (llFrameGenMultiplier != null)
            llFrameGenMultiplier.setVisibility(xpp || vulkan ? View.VISIBLE : View.GONE);
        String engine = activity.getRendererSetting("frameGenEngine", "winfg");
        boolean winFg = !"lsfg".equalsIgnoreCase(engine);
        llWinFgSettings.setVisibility(settings.frameGen && (xpp || (winFg && vulkan)) ? View.VISIBLE : View.GONE);
    }

    private void applySettings() {
        XServerView xServerView = activity.getXServerView();
        // X++: the activity keeps the live config (there is no XServerView to store it).
        activity.setRuntimePostProcessing(settings.toString());
        // With the Vulkan host renderer the switch arms the native generator (Win-FG, or LSFG when
        // a Lossless.dll cache is imported) instead of the EGL ZeroFG path, which Vulkan bypasses.
        if (activity.isNativeX11Session()) {
            activity.applyNativeFrameGeneration(settings.frameGen, "wfg",
                    FG_MULTIPLIERS[Math.max(0, sFrameGenMultiplier.getSelectedItemPosition())]);
        }
        else if (xServerView != null && xServerView.isVulkanRendererActive()) {
            activity.applyNativeFrameGeneration(settings.frameGen,
                    activity.getRendererSetting("frameGenEngine", "winfg"),
                    FG_MULTIPLIERS[Math.max(0, sFrameGenMultiplier.getSelectedItemPosition())]);
        }
        // Frame generation changes the rate the screen shows, and with it the refresh rate that suits it.
        com.winlator.cmod.core.RefreshRateUtils.setFrameCadence(activity, settings.displayCadence());
    }

    /** Warns in place when LSFG is selected but its Lossless.dll/cache is missing. */
    private void updateFrameGenEngineHint(String engine) {
        if (tvFrameGenEngineHint == null) return;
        if ("wfg".equalsIgnoreCase(engine)) {
            tvFrameGenEngineHint.setText("WFG（Ludashi）：X++ 全渲染统一使用的插帧引擎，已在会话中启用。");
            return;
        }
        if ("lsfg".equalsIgnoreCase(engine)) {
            boolean ready = com.winlator.cmod.core.LsfgNative.isCacheValid(activity);
            tvFrameGenEngineHint.setText(ready
                    ? "LSFG：已找到 Lossless.dll 缓存，Vulkan 渲染时启用。"
                    : "LSFG：尚未导入 Lossless.dll（设置 → 帧生成），未导入时会自动改用 Win-FG。");
        } else if (activity.isVulkanNativeScanoutActive()) {
            // Direct scanout bypasses the compositor, where the generated frame is inserted.
            tvFrameGenEngineHint.setText("Win-FG：当前为原生直通（scanout）模式，插帧无法插入。"
                    + "请在容器设置里关闭 native 渲染后重启游戏。");
        } else {
            tvFrameGenEngineHint.setText("Win-FG：内置引擎，不依赖外部文件。");
        }
    }

    private void loadFpsLimit(int fpsLimit) {
        int selection = FPS_LIMITS.length;
        for (int i = 0; i < FPS_LIMITS.length; i++) {
            if (FPS_LIMITS[i] == fpsLimit) selection = i;
        }
        if (selection == FPS_LIMITS.length) {
            etCustomFPSLimit.setText(String.valueOf(fpsLimit));
            etCustomFPSLimit.setVisibility(View.VISIBLE);
        }
        sFPSLimit.setSelection(selection);
    }

    private void applyFpsLimit() {
        if (updatingUI) return;
        int position = sFPSLimit.getSelectedItemPosition();
        int fpsLimit = position < FPS_LIMITS.length ? FPS_LIMITS[position] : parseIntSafe(etCustomFPSLimit.getText().toString());
        settings.fpsLimit = fpsLimit;

        if (activity.getUserFpsLimit() != fpsLimit) activity.setUserFpsLimit(fpsLimit);
        com.winlator.cmod.core.RefreshRateUtils.setFrameCadence(activity, settings.displayCadence());
    }

    private static int parseIntSafe(String text) {
        try {
            if (text != null && !text.trim().isEmpty()) return Math.max(0, Integer.parseInt(text.trim()));
        } catch (NumberFormatException ignored) {}
        return 0;
    }

    private void showFrameGenInfo() {
        ContentDialog dialog = new ContentDialog(getContext(), R.layout.info_message_dialog);
        dialog.setTitle("帧生成");
        dialog.setIcon(R.drawable.ic_driver_info);

        TextView tvMessage = dialog.findViewById(R.id.TVInfoMessage);
        XServerView xServerView = activity.getXServerView();
        boolean vulkan = xServerView != null && xServerView.isVulkanRendererActive();
        String message;
        if (activity.isNativeX11Session()) {
            message = "<b>帧生成（WFG · Ludashi 引擎）</b><br/>" +
                    "X++ 显示服务器使用的插帧引擎：在游戏自身两帧之间依据双向光流生成新帧，让画面比实际渲染更流畅。" +
                    "由 X++ 的 Vulkan 呈现链路承载，中间帧与真实帧在同一个交换链里按 vblank 顺序上屏。<br/><br/>" +
                    "<b>倍率：</b>每个游戏帧生成的中间帧数。倍率会按面板自动钳制：60 Hz 面板 2x、90 Hz 3x、120 Hz 4x，" +
                    "因为屏幕每秒只能显示刷新率那么多帧，更高的倍率只会让队列溢出变成跳帧。<br/>" +
                    "<b>流光强度：</b>对应运动补偿力度，越高越平滑，GPU 开销越大。<br/><br/>" +
                    "<b>启动时自动做的事：</b><br/>" +
                    "- 游戏帧率自动锁到 刷新率 ÷ 倍率（60 Hz 2x 即 30 fps），关闭帧生成后恢复你原来的上限；" +
                    "你手动设的上限若高于这个预算会被夹到预算内。<br/>" +
                    "- 给 Surface 投票最高刷新率（60 → 120 Hz），让 2x 有位置显示。<br/>" +
                    "- 只在画面真的有新内容时插帧：光标移动、GIF 光标、HUD 刷新不会触发中间帧，也不会插在帧序列中间。<br/><br/>" +
                    "<b>HUD：</b><i>显示帧率 · 游戏帧率×倍率 · 延迟</i>。延迟是最新游戏帧等待上屏的时间，链路正常时约 1 个显示周期。<br/><br/>" +
                    "<b>要求与限制：</b><br/>" +
                    "- 引擎需要游戏帧率 ≥ 24 fps 且低于面板刷新率，低于 24 时自动停止插帧直出。<br/>" +
                    "- 需要自定义 Vulkan 驱动支持 STORAGE 用途的交换链；不支持时自动走复制路径（已在 Mali 上验证）。<br/>" +
                    "- 增加约一个显示周期的输入延迟。<br/><br/>" +
                    "<b>最佳效果：</b>把游戏锁在稳定帧率（30 fps 配 2x），稳定输入才有均匀输出。";
        } else if (!vulkan) {
            message = "<b>帧生成（ZeroFG）</b><br/>" +
                    "在游戏自身两帧之间依据画面运动生成新帧，让画面比实际渲染更流畅。<br/><br/>" +
                    "<b>模式：</b><br/>" +
                    "- <b>2x（固定）</b>：每个游戏帧生成一帧（30 变 60）。适合游戏跑在 10-50 fps 的情况。<br/>" +
                    "- <b>自动 - 目标 N fps</b>：画面严格按目标帧率显示，不会超过，需要多少生成帧就用多少（最高 4 倍）。" +
                    "倍率可以是小数：30 fps 目标 60 为 2 倍，24 fps 为 2.5 倍，20 fps 为 3 倍；低于 1.2 倍（50+ fps 目标 60）时不做插帧。<br/>" +
                    "- 屏幕刷新率会跟着显示帧率调整（目标 60 时用 60 或 120 Hz），让帧间隔均匀。<br/><br/>" +
                    "<b>最佳效果：</b><br/>" +
                    "- 用上面的帧率限制把游戏锁在稳定帧率（例如锁 30、目标 60）：稳定的游戏帧率才有均匀的运动。<br/>" +
                    "- HUD 会显示 <i>显示帧率 · 游戏帧率 × 倍率 · 每生成帧耗时</i>。<br/><br/>" +
                    "<b>代价：</b><br/>" +
                    "- 每生成一帧约 3 ms（800x600）到 5 ms（1280x720）GPU 时间，以高 GPU 优先级运行以保证准时。<br/>" +
                    "- 增加约一帧输入延迟：两帧之间的那一帧必须等更新的帧生成后才能出现。<br/>" +
                    "- 生成耗时超过游戏帧间隔时会自动降低倍率，保证生成的帧都能真正显示出来。<br/><br/>" +
                    "<b>画质：</b><br/>" +
                    "- <b>均衡</b>：两遍运动细化（默认）。<br/>" +
                    "- <b>画质</b>：四遍，移动物体的运动更准确（拖影与扭曲更少，在 800x600 及以下最明显），GPU 时间约多 40%。适合受 CPU 限制的游戏。";
        } else {
            message = "<b>帧生成（Vulkan）</b><br/>" +
                    "在游戏自身两帧之间依据画面运动生成新帧，让画面比实际渲染更流畅。<br/><br/>" +
                    "<b>引擎：</b><br/>" +
                    "- <b>Win-FG</b>：内置引擎，不依赖外部文件，Vulkan 渲染器默认使用。<br/>" +
                    "- <b>LSFG</b>：Lossless Scaling 的插帧引擎，需要先在 设置 → 帧生成 导入 Lossless.dll；未导入时会自动回退 Win-FG。<br/><br/>" +
                    "<b>模式：</b><br/>" +
                    "- <b>2x（固定）</b>：每个游戏帧生成一帧（30 变 60）。适合游戏跑在 10-50 fps 的情况。<br/>" +
                    "- <b>自动 - 目标 N fps</b>：画面严格按目标帧率显示，不会超过，需要多少生成帧就用多少（最高 4 倍）。" +
                    "倍率可以是小数：30 fps 目标 60 为 2 倍，24 fps 为 2.5 倍，20 fps 为 3 倍；低于 1.2 倍（50+ fps 目标 60）时不做插帧。<br/>" +
                    "- 屏幕刷新率会跟着显示帧率调整（目标 60 时用 60 或 120 Hz），让帧间隔均匀。<br/><br/>" +
                    "<b>Win-FG 设置：</b><br/>" +
                    "- <b>插值模型</b>：光学流（单方向，开销低）或双向（遮挡更稳、更平滑）。<br/>" +
                    "- <b>Flow Scale</b>：越高运动估计越平滑，GPU 开销越大；性能预设固定为 Performance（Bannerlator 同款）。<br/><br/>" +
                    "<b>最佳效果：</b><br/>" +
                    "- 用上面的帧率限制把游戏锁在稳定帧率（例如锁 30、目标 60）：稳定的游戏帧率才有均匀的运动。<br/>" +
                    "- HUD 会显示 <i>显示帧率 · 游戏帧率 × 倍率 · 每生成帧耗时</i>。<br/><br/>" +
                    "<b>代价：</b><br/>" +
                    "- 增加约一帧输入延迟：两帧之间的那一帧必须等更新的帧生成后才能出现。<br/>" +
                    "- 需要 Vulkan 1.1 及以上（1.1/1.2 走兼容后端），倍率运行时自动切到 FIFO 并锁帧。<br/><br/>" +
                    "<b>画质：</b><br/>" +
                    "- <b>均衡</b>：两遍运动细化（默认）。<br/>" +
                    "- <b>画质</b>：四遍，移动物体的运动更准确（拖影与扭曲更少，在 800x600 及以下最明显），GPU 时间约多 40%。适合受 CPU 限制的游戏。";
        }
        tvMessage.setText(android.text.Html.fromHtml(message, android.text.Html.FROM_HTML_MODE_LEGACY));

        dialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
        dialog.show();
    }

    private void showFPSLimitInfo() {
        ContentDialog dialog = new ContentDialog(getContext(), R.layout.info_message_dialog);
        dialog.setTitle("通用 FPS 限制器");
        dialog.setIcon(R.drawable.ic_driver_info);

        TextView tvMessage = dialog.findViewById(R.id.TVInfoMessage);
        String message = "<b>通用 FPS 限制器</b><br/>" +
                "系统级高精度限帧器，在画面到达屏幕前约束游戏引擎。<br/><br/>" +
                "<b>原理：</b><br/>" +
                "- 微秒级线程休眠+自旋等待，保证帧按精确间隔呈现。<br/>" +
                "- 与驱动级限制（DXVK 等）不同，它对所有包装器（DXVK、WineD3D 等）都有效，同时降低 CPU 发热和输入抖动。";
        tvMessage.setText(android.text.Html.fromHtml(message, android.text.Html.FROM_HTML_MODE_LEGACY));

        dialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
        dialog.show();
    }

    private ArrayAdapter<String> createAdapter(Context context, String[] items) {
        int textColor = isDarkMode ? Color.WHITE : Color.BLACK;
        ArrayAdapter<String> adapter = new ArrayAdapter<String>(context, android.R.layout.simple_spinner_dropdown_item, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                if (v instanceof TextView) ((TextView) v).setTextColor(textColor);
                return v;
            }

            @Override
            public View getDropDownView(int position, View convertView, ViewGroup parent) {
                View v = super.getDropDownView(position, convertView, parent);
                if (v instanceof TextView) ((TextView) v).setTextColor(textColor);
                return v;
            }
        };
        return adapter;
    }
}
