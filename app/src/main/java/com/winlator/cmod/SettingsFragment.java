package com.winlator.cmod;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.collection.ArrayMap;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.PreferenceManager;

import com.google.android.material.navigation.NavigationView;
import com.winlator.cmod.box64.Box64EditPresetDialog;
import com.winlator.cmod.box64.Box64Preset;
import com.winlator.cmod.box64.Box64PresetManager;
import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.ArrayUtils;
import com.winlator.cmod.core.Callback;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.PreloaderDialog;
import com.winlator.cmod.fexcore.FEXCoreEditPresetDialog;
import com.winlator.cmod.fexcore.FEXCorePreset;
import com.winlator.cmod.fexcore.FEXCorePresetManager;
import com.winlator.cmod.midi.MidiManager;
import com.winlator.cmod.xenvironment.ImageFsInstaller;

import org.json.JSONArray;
import org.json.JSONException;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;

public class SettingsFragment extends Fragment {
    public static final String DEFAULT_WINE_DEBUG_CHANNELS = "warn,err,fixme";
    public static final String DEFAULT_WINLATOR_PATH = Environment.getExternalStorageDirectory().getPath() + "/Winlator";
    public static final String DEFAULT_SHORTCUT_EXPORT_PATH = DEFAULT_WINLATOR_PATH + "/Shortcuts";
    private Callback<Uri> installSoundFontCallback;
    private PreloaderDialog preloaderDialog;
    private SharedPreferences preferences;

	// Disable or enable True Mouse Control
	private CheckBox cbCursorLock;
    // Disable or enable Xinput Processing
    private CheckBox cbXinputToggle;

    private CheckBox cbEnableCustomApiKey;
    private EditText etCustomApiKey;

    boolean isDarkMode = true;

    private static final int REQUEST_CODE_WINLATOR_PATH = 1002;
    private static final int REQUEST_CODE_SHORTCUT_EXPORT_PATH = 1003;
    private static final int REQUEST_CODE_INSTALL_SOUNDFONT = 1001;
    private static final int REQUEST_CODE_IMPORT_BOX64_PRESET = 1004;
    private static final int REQUEST_CODE_IMPORT_FEXCORE_PRESET = 1005;
    private static final int REQUEST_CODE_IMPORT_LOSSLESS_DLL = 1006;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(false);
        preloaderDialog = new PreloaderDialog(getActivity());
    }

    private void wireGifCursorScale(View view) {
        android.widget.Spinner spinner = view.findViewById(R.id.SGifCursorScale);
        if (spinner == null) return;
        final String[] labels = {"1.0x", "1.25x", "1.5x", "1.75x", "2.0x", "2.5x", "3.0x"};
        final float[] values = {1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f};
        android.widget.ArrayAdapter<String> adapter = new android.widget.ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_dropdown_item, labels);
        spinner.setAdapter(adapter);
        android.content.SharedPreferences sp = android.preference.PreferenceManager.getDefaultSharedPreferences(requireContext());
        float cur = sp.getFloat(com.winlator.cmod.xserver.GifCursorEngine.PREF_SCALE, 1.0f);
        int sel = 0;
        for (int i = 0; i < values.length; i++) if (Math.abs(values[i] - cur) < 0.01f) { sel = i; break; }
        spinner.setSelection(sel);
        spinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View v, int position, long id) {
                float val = values[Math.max(0, Math.min(values.length - 1, position))];
                sp.edit().putFloat(com.winlator.cmod.xserver.GifCursorEngine.PREF_SCALE, val).apply();
                com.winlator.cmod.xserver.GifCursorEngine.setCursorScale(val);
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
    }

    private void wireGifCursorStyles(View view) {
        android.content.SharedPreferences sp = android.preference.PreferenceManager.getDefaultSharedPreferences(requireContext());
        final String[] moveLabels = {"移动（e笑", "移动（四叶", "移动（头叶"};
        final String[] busyLabels = {"busy", "busy（草晶蝶", "working", "working（兰"};

        android.widget.Spinner moveSpinner = view.findViewById(R.id.SGifCursorMoveStyle);
        if (moveSpinner != null) {
            moveSpinner.setAdapter(new android.widget.ArrayAdapter<>(requireContext(),
                    android.R.layout.simple_spinner_dropdown_item, moveLabels));
            int cur = sp.getInt(com.winlator.cmod.xserver.GifCursorEngine.PREF_MOVE_STYLE, 0);
            moveSpinner.setSelection(Math.max(0, Math.min(moveLabels.length - 1, cur)));
            moveSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(android.widget.AdapterView<?> parent, View v, int position, long id) {
                    sp.edit().putInt(com.winlator.cmod.xserver.GifCursorEngine.PREF_MOVE_STYLE, position).apply();
                    com.winlator.cmod.xserver.GifCursorEngine.setMoveStyle(position);
                }
                @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
            });
        }

        android.widget.Spinner busySpinner = view.findViewById(R.id.SGifCursorBusyStyle);
        if (busySpinner != null) {
            busySpinner.setAdapter(new android.widget.ArrayAdapter<>(requireContext(),
                    android.R.layout.simple_spinner_dropdown_item, busyLabels));
            int cur = sp.getInt(com.winlator.cmod.xserver.GifCursorEngine.PREF_BUSY_STYLE, 0);
            busySpinner.setSelection(Math.max(0, Math.min(busyLabels.length - 1, cur)));
            busySpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override public void onItemSelected(android.widget.AdapterView<?> parent, View v, int position, long id) {
                    sp.edit().putInt(com.winlator.cmod.xserver.GifCursorEngine.PREF_BUSY_STYLE, position).apply();
                    com.winlator.cmod.xserver.GifCursorEngine.setBusyStyle(position);
                }
                @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
            });
        }
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        // Apply dynamic styles to all labels
        applyDynamicStylesRecursively(view);
        ((AppCompatActivity)getActivity()).getSupportActionBar().setTitle(R.string.settings);
        wireGifCursorScale(view);
        wireGifCursorStyles(view);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.settings_fragment, container, false);
        final Context context = getContext();
        preferences = PreferenceManager.getDefaultSharedPreferences(context);

        // Check for Dark Mode preference
        isDarkMode = preferences.getBoolean("dark_mode", true);
        // Apply dynamic styles
        applyDynamicStyles(view, isDarkMode);

        final com.google.android.material.tabs.TabLayout tabLayout = view.findViewById(R.id.TabLayout);
        final View llTabAppearance = view.findViewById(R.id.LLTabAppearance);
        final View llTabEmulation = view.findViewById(R.id.LLTabEmulation);
        final View llTabInputDisplay = view.findViewById(R.id.LLTabInputDisplay);
        final View llTabStorageAudio = view.findViewById(R.id.LLTabStorageAudio);
        final View llTabPerformance = view.findViewById(R.id.LLTabPerformance);
        final View llTabAdvanced = view.findViewById(R.id.LLTabAdvanced);

        if (tabLayout != null) {
            final int tabTextColor = isDarkMode ? 0xFFFFFFFF : 0xFF121212;
            final int accent = ThemeManager.getAccentColor(context);
            tabLayout.setSelectedTabIndicatorColor(accent);
            tabLayout.setTabTextColors(tabTextColor, tabTextColor);
            tabLayout.addOnTabSelectedListener(new com.google.android.material.tabs.TabLayout.OnTabSelectedListener() {
                @Override
                public void onTabSelected(com.google.android.material.tabs.TabLayout.Tab tab) {
                    tabLayout.setTabTextColors(tabTextColor, tabTextColor);
                    if (llTabAppearance != null) llTabAppearance.setVisibility(View.GONE);
                    if (llTabEmulation != null) llTabEmulation.setVisibility(View.GONE);
                    if (llTabInputDisplay != null) llTabInputDisplay.setVisibility(View.GONE);
                    if (llTabStorageAudio != null) llTabStorageAudio.setVisibility(View.GONE);
                    if (llTabPerformance != null) llTabPerformance.setVisibility(View.GONE);
                    if (llTabAdvanced != null) llTabAdvanced.setVisibility(View.GONE);

                    switch (tab.getPosition()) {
                        case 0:
                            if (llTabAppearance != null) llTabAppearance.setVisibility(View.VISIBLE);
                            break;
                        case 1:
                            if (llTabEmulation != null) llTabEmulation.setVisibility(View.VISIBLE);
                            break;
                        case 2:
                            if (llTabInputDisplay != null) llTabInputDisplay.setVisibility(View.VISIBLE);
                            break;
                        case 3:
                            if (llTabStorageAudio != null) llTabStorageAudio.setVisibility(View.VISIBLE);
                            break;
                        case 4:
                            if (llTabPerformance != null) llTabPerformance.setVisibility(View.VISIBLE);
                            break;
                        case 5:
                            if (llTabAdvanced != null) llTabAdvanced.setVisibility(View.VISIBLE);
                            break;
                    }
                }

                @Override
                public void onTabUnselected(com.google.android.material.tabs.TabLayout.Tab tab) {}

                @Override
                public void onTabReselected(com.google.android.material.tabs.TabLayout.Tab tab) {}
            });
        }

        final Spinner sThemePreset = view.findViewById(R.id.SThemePreset);
        if (sThemePreset != null) {
            String[] presetNames = ThemeManager.getPresetNames(context);
            android.widget.ArrayAdapter<String> presetAdapter = new android.widget.ArrayAdapter<>(context, R.layout.custom_spinner_item, presetNames);
            presetAdapter.setDropDownViewResource(R.layout.custom_spinner_dropdown_item);
            sThemePreset.setAdapter(presetAdapter);
            sThemePreset.setSelection(ThemeManager.getSelectedPresetIndex(context));
            sThemePreset.setPopupBackgroundResource(isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);

            sThemePreset.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(android.widget.AdapterView<?> parent, View v, int position, long id) {
                    if (position != ThemeManager.getSelectedPresetIndex(context)) {
                        ThemeManager.setSelectedPresetIndex(context, position);
                        if (ThemeManager.isCustomPresetSelected(context)) {
                            new com.winlator.cmod.contentdialog.CustomThemeDialog(context).show();
                        } else {
                            if (getActivity() != null) getActivity().recreate();
                        }
                    }
                }

                @Override
                public void onNothingSelected(android.widget.AdapterView<?> parent) {}
            });
        }

        View btCustomizeTheme = view.findViewById(R.id.BTCustomizeTheme);
        if (btCustomizeTheme != null) {
            btCustomizeTheme.setOnClickListener(v -> new com.winlator.cmod.contentdialog.CustomThemeDialog(context).show());
        }

        initCustomApiKeySettings(view);

        // Initialize the cursor lock checkbox
        cbCursorLock = view.findViewById(R.id.CBCursorLock);
        cbCursorLock.setChecked(preferences.getBoolean("cursor_lock", true));

        // Initialize the xinput toggle checkbox
        cbXinputToggle = view.findViewById(R.id.CBXinputToggle);
        cbXinputToggle.setChecked(preferences.getBoolean("xinput_toggle", false));

        Button btnChooseWinlatorPath = view.findViewById(R.id.BTChooseWinlatorPath);
        TextView tvWinlatorPath = view.findViewById(R.id.TVWinlatorPath);

        String savedUriString = preferences.getString("winlator_path_uri", null);
        if (savedUriString == null) {
            // No saved path, set default path
            tvWinlatorPath.setText(DEFAULT_WINLATOR_PATH);
        } else {
            // Parse and display the saved URI path
            Uri savedUri = Uri.parse(savedUriString);
            String displayPath = FileUtils.getFilePathFromUri(getContext(), savedUri);
            tvWinlatorPath.setText(displayPath != null ? displayPath : savedUriString);
        }

        btnChooseWinlatorPath.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE); // Launch File Picker for directory selection
            startActivityForResult(intent, REQUEST_CODE_WINLATOR_PATH);
        });

        Button btChooseShortcutExportPath = view.findViewById(R.id.BTChooseShortcutExportPath);
        TextView tvShortcutExportPath = view.findViewById(R.id.TVShortcutExportPath);

        savedUriString = preferences.getString("shortcuts_export_path_uri", null);

        if (savedUriString != null) {
            Uri savedUri = Uri.parse(savedUriString);
            String displayPath = FileUtils.getFilePathFromUri(context, savedUri);
            tvShortcutExportPath.setText(displayPath != null ? displayPath : savedUriString);
        }
        else {
            tvShortcutExportPath.setText(DEFAULT_SHORTCUT_EXPORT_PATH);
        }

        btChooseShortcutExportPath.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            startActivityForResult(intent, REQUEST_CODE_SHORTCUT_EXPORT_PATH);
        });

        final Spinner sBox64Preset = view.findViewById(R.id.SBox64Preset);
        loadBox64PresetSpinners(view, sBox64Preset);

        final Spinner sFEXCorePreset = view.findViewById(R.id.SFEXCorePreset);
        loadFEXCorePresetSpinners(view, sFEXCorePreset);

        final Spinner sMIDISoundFont = view.findViewById(R.id.SMIDISoundFont);

        sMIDISoundFont.setPopupBackgroundResource(isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);

        final View btInstallSF = view.findViewById(R.id.BTInstallSF);
        final View btRemoveSF = view.findViewById(R.id.BTRemoveSF);

        MidiManager.loadSFSpinnerWithoutDisabled(sMIDISoundFont);
        btInstallSF.setOnClickListener(v -> {
            installSoundFontCallback = uri -> {
                PreloaderDialog dialog = new PreloaderDialog(requireActivity());
                dialog.showOnUiThread(R.string.installing_content);
                MidiManager.installSF2File(context, uri, new MidiManager.OnSoundFontInstalledCallback() {
                    @Override
                    public void onSuccess() {
                        dialog.closeOnUiThread();
                        requireActivity().runOnUiThread(() -> {
                            ContentDialog.alert(context, R.string.sound_font_installed_success, null);
                            MidiManager.loadSFSpinnerWithoutDisabled(sMIDISoundFont);
                        });
                    }

                    @Override
                    public void onFailed(int reason) {
                        dialog.closeOnUiThread();
                        int resId = switch (reason) {
                            case MidiManager.ERROR_BADFORMAT -> R.string.sound_font_bad_format;
                            case MidiManager.ERROR_EXIST -> R.string.sound_font_already_exist;
                            default -> R.string.sound_font_installed_failed;
                        };
                        requireActivity().runOnUiThread(() -> ContentDialog.alert(context, resId, null));
                    }
                });
            };

            // Open the file picker with the request code for SoundFont installation
            openFile(REQUEST_CODE_INSTALL_SOUNDFONT);
        });

        btRemoveSF.setOnClickListener(v -> {
            if (sMIDISoundFont.getSelectedItemPosition() != 0) {
                ContentDialog.confirm(context, R.string.do_you_want_to_remove_this_sound_font, () -> {
                    if (MidiManager.removeSF2File(context, sMIDISoundFont.getSelectedItem().toString())) {
                        AppUtils.showToast(context, R.string.sound_font_removed_success);
                        MidiManager.loadSFSpinnerWithoutDisabled(sMIDISoundFont);
                    } else
                        AppUtils.showToast(context, R.string.sound_font_removed_failed);
                });
            } else
                AppUtils.showToast(context, R.string.cannot_remove_default_sound_font);
        });

        final CheckBox cbUseDRI3 = view.findViewById(R.id.CBUseDRI3);
        cbUseDRI3.setChecked(preferences.getBoolean("use_dri3", true));

        final CheckBox cbUseXR = view.findViewById(R.id.CBUseXR);
        cbUseXR.setChecked(preferences.getBoolean("use_xr", true));
        if (!XrActivity.isSupported()) {
            cbUseXR.setVisibility(View.GONE);
        }

        final CheckBox cbEnableWineDebug = view.findViewById(R.id.CBEnableWineDebug);
        cbEnableWineDebug.setChecked(preferences.getBoolean("enable_wine_debug", false));

        final ArrayList<String> wineDebugChannels = new ArrayList<>(Arrays.asList(preferences.getString("wine_debug_channels", DEFAULT_WINE_DEBUG_CHANNELS).split(",")));
        loadWineDebugChannels(view, wineDebugChannels);

        final CheckBox cbDownloadBoost = view.findViewById(R.id.CBDownloadBoost);
        if (cbDownloadBoost != null) {
            cbDownloadBoost.setChecked(preferences.getBoolean("cn_download_boost", true));
            cbDownloadBoost.setOnCheckedChangeListener((btn, isChecked) ->
                    preferences.edit().putBoolean("cn_download_boost", isChecked).apply());
        }

        final CheckBox cbEnableBox64Logs = view.findViewById(R.id.CBEnableBox64Logs);
        cbEnableBox64Logs.setChecked(preferences.getBoolean("enable_box64_logs", false));

        final CheckBox cbEnablePanVKContainerLog = view.findViewById(R.id.CBEnablePanVKContainerLog);
        if (cbEnablePanVKContainerLog != null)
            cbEnablePanVKContainerLog.setChecked(
                    com.winlator.cmod.core.ContainerLogger.isEnabled(requireContext()));

        final CheckBox cbFullWineDebug = view.findViewById(R.id.CBFullWineDebug);
        if (cbFullWineDebug != null)
            cbFullWineDebug.setChecked(preferences.getBoolean(
                    com.winlator.cmod.core.ContainerLogger.PREF_FULL_WINE_DEBUG, false));

        final TextView tvCursorSpeed = view.findViewById(R.id.TVCursorSpeed);
        final SeekBar sbCursorSpeed = view.findViewById(R.id.SBCursorSpeed);
        sbCursorSpeed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                tvCursorSpeed.setText(progress+"%");
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });
        sbCursorSpeed.setProgress((int)(preferences.getFloat("cursor_speed", 1.0f) * 100));

        final CheckBox cbEnableFileProvider = view.findViewById(R.id.CBEnableFileProvider);
        final View btHelpFileProvider = view.findViewById(R.id.BTHelpFileProvider);

        cbEnableFileProvider.setChecked(preferences.getBoolean("enable_file_provider", true));
        cbEnableFileProvider.setOnClickListener(v -> AppUtils.showToast(context, R.string.take_effect_next_startup));
        btHelpFileProvider.setOnClickListener(v -> AppUtils.showHelpBox(context, v, R.string.help_file_provider));

        final CheckBox cbOpenInBrowser = view.findViewById(R.id.CBOpenWithAndroidBrowser);
        cbOpenInBrowser.setChecked(preferences.getBoolean("open_with_android_browser", false));

        final CheckBox cbShareClipboard = view.findViewById(R.id.CBShareAndroidClipboard);
        cbShareClipboard.setChecked(preferences.getBoolean("share_android_clipboard", false));

        final CheckBox cbShowAdrenoTools = view.findViewById(R.id.CBShowAdrenoTools);
        cbShowAdrenoTools.setChecked(preferences.getBoolean("show_adrenotools_unsupported", false));
        cbShowAdrenoTools.setOnCheckedChangeListener((buttonView, isChecked) -> {
            preferences.edit().putBoolean("show_adrenotools_unsupported", isChecked).apply();
            if (getActivity() != null) {
                NavigationView navView = getActivity().findViewById(R.id.NavigationView);
                if (navView != null) {
                    android.view.MenuItem item = navView.getMenu().findItem(R.id.main_menu_adrenotools_gpu_drivers);
                    if (item != null) {
                        item.setVisible(isChecked || com.winlator.cmod.core.GPUInformation.isAdrenoGPU(context));
                    }
                }
            }
        });

        final EditText etDownloadableContentsURL = view.findViewById(R.id.ETDownloadableContentsURL);
        String savedCatalogUrl = preferences.getString("downloadable_contents_url", ContentsManager.BANNERLATOR_PROFILES);
        if (savedCatalogUrl.contains("gitlab") || savedCatalogUrl.contains("Sd/")) {
            savedCatalogUrl = ContentsManager.BANNERLATOR_PROFILES;
        }
        etDownloadableContentsURL.setText(savedCatalogUrl);

        final Spinner sCatalogPreset = view.findViewById(R.id.SCatalogPreset);
        if (sCatalogPreset != null) {
            String[] presets = {
                "☁️ Bannerlator (The412Banner)",
                "☁️ WinNative (nicholasx417)",
                "☁️ StevenMXZ Contents",
                "🌐 自定义目录地址"
            };
            boolean isDarkMode = preferences.getBoolean("dark_mode", true);
            ArrayAdapter<String> adapter = new ArrayAdapter<String>(context, android.R.layout.simple_spinner_dropdown_item, presets) {
                @NonNull
                @Override
                public View getView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                    View v = super.getView(position, convertView, parent);
                    if (v instanceof TextView) {
                        ((TextView) v).setTextColor(isDarkMode ? Color.WHITE : Color.BLACK);
                    }
                    return v;
                }

                @Override
                public View getDropDownView(int position, @Nullable View convertView, @NonNull ViewGroup parent) {
                    View v = super.getDropDownView(position, convertView, parent);
                    if (v instanceof TextView) {
                        ((TextView) v).setTextColor(isDarkMode ? Color.WHITE : Color.BLACK);
                        v.setBackgroundColor(isDarkMode ? 0xFF2A2A2A : 0xFFFFFFFF);
                    }
                    return v;
                }
            };
            sCatalogPreset.setAdapter(adapter);
            sCatalogPreset.setPopupBackgroundResource(isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);

            if (savedCatalogUrl.equals(ContentsManager.BANNERLATOR_PROFILES)) {
                sCatalogPreset.setSelection(0, false);
            } else if (savedCatalogUrl.equals(ContentsManager.WINNATIVE_PROFILES)) {
                sCatalogPreset.setSelection(1, false);
            } else if (savedCatalogUrl.equals(ContentsManager.STEVENMXZ_PROFILES)) {
                sCatalogPreset.setSelection(2, false);
            } else {
                sCatalogPreset.setSelection(3, false);
            }

            sCatalogPreset.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                    switch (position) {
                        case 0 -> etDownloadableContentsURL.setText(ContentsManager.BANNERLATOR_PROFILES);
                        case 1 -> etDownloadableContentsURL.setText(ContentsManager.WINNATIVE_PROFILES);
                        case 2 -> etDownloadableContentsURL.setText(ContentsManager.STEVENMXZ_PROFILES);
                    }
                }

                @Override
                public void onNothingSelected(AdapterView<?> parent) {}
            });
        }

        final CheckBox cbGameModeSignal = view.findViewById(R.id.CBGameModeSignal);
        final CheckBox cbThreadPriorityBoost = view.findViewById(R.id.CBThreadPriorityBoost);
        final CheckBox cbPreferBigCores = view.findViewById(R.id.CBPreferBigCores);
        final CheckBox cbHighRefreshRate = view.findViewById(R.id.CBHighRefreshRate);
        final CheckBox cbSustainedPerformance = view.findViewById(R.id.CBSustainedPerformance);
        final CheckBox cbSamsungBoost = view.findViewById(R.id.CBSamsungBoost);
        final View llSamsungBoost = view.findViewById(R.id.LLSamsungBoost);

        if (cbGameModeSignal != null) cbGameModeSignal.setChecked(preferences.getBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_GAME_MODE_SIGNAL, true));
        if (cbThreadPriorityBoost != null) cbThreadPriorityBoost.setChecked(preferences.getBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_THREAD_PRIORITY_BOOST, true));
        if (cbPreferBigCores != null) cbPreferBigCores.setChecked(preferences.getBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_PREFER_BIG_CORES, false));
        if (cbHighRefreshRate != null) cbHighRefreshRate.setChecked(preferences.getBoolean("high_refresh_rate_mode", false));
        if (cbSustainedPerformance != null) cbSustainedPerformance.setChecked(preferences.getBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_SUSTAINED_PERFORMANCE, false));
        if (cbSamsungBoost != null) cbSamsungBoost.setChecked(preferences.getBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_SAMSUNG_PERF_BOOST, true));
        if (llSamsungBoost != null) {
            llSamsungBoost.setVisibility(com.winlator.cmod.perf.SamsungSPerfDriver.isSamsungDevice() ? View.VISIBLE : View.GONE);
        }

        view.findViewById(R.id.BTReInstallImagefs).setOnClickListener(v -> {
            ContentDialog.confirm(context, R.string.do_you_want_to_reinstall_imagefs, () -> ImageFsInstaller.installFromAssets((MainActivity) getActivity()));
        });

        // PanVK diagnostic log export (Advanced tab) — shares the loader/Mesa
        // stderr collected during the last PanVK session.
        View btnExport = view.findViewById(R.id.BTExportPanVKLog);
        if (btnExport != null) btnExport.setOnClickListener(v -> {
            Context ctx = getContext();
            if (ctx == null) return;
            File crashLog = new File(ctx.getFilesDir(), "crash.log");
            File driverLog = new File(ctx.getFilesDir(), "driver_stderr.log");
            File containerLog = new File(ctx.getFilesDir(),
                    com.winlator.cmod.core.ContainerLogger.LOG_FILE_NAME);
            java.util.ArrayList<android.net.Uri> uris = new java.util.ArrayList<>();
            // The manifest FileProvider authority is ${applicationId}.tileprovider —
            // a mismatch here makes getUriForFile throw (the crash on tap).
            String authority = ctx.getPackageName() + ".tileprovider";
            if (crashLog.isFile() && crashLog.length() > 0)
                uris.add(androidx.core.content.FileProvider.getUriForFile(ctx, authority, crashLog));
            if (driverLog.isFile() && driverLog.length() > 0)
                uris.add(androidx.core.content.FileProvider.getUriForFile(ctx, authority, driverLog));
            if (containerLog.isFile() && containerLog.length() > 0)
                uris.add(androidx.core.content.FileProvider.getUriForFile(ctx, authority, containerLog));
            if (uris.isEmpty()) {
                com.winlator.cmod.core.AppUtils.showToast(ctx, "暂无崩溃或驱动日志");
                return;
            }
            try {
                Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
                intent.setType("text/plain");
                intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                ctx.startActivity(Intent.createChooser(intent, "PanVK 诊断日志（含崩溃栈）"));
            } catch (Exception e) {
                com.winlator.cmod.core.AppUtils.showToast(ctx, "分享失败: " + e);
            }
        });

        setupLogCaptureControls(view);
        setupLsfgImport(view);

        view.findViewById(R.id.BTConfirm).setOnClickListener((v) -> {
            SharedPreferences.Editor editor = preferences.edit();

            editor.putBoolean("dark_mode", true);
            editor.putString("box64_preset", Box64PresetManager.getSpinnerSelectedId(sBox64Preset));
            editor.putString("fexcore_preset", FEXCorePresetManager.getSpinnerSelectedId(sFEXCorePreset));
            editor.putBoolean("use_dri3", cbUseDRI3.isChecked());
            editor.putBoolean("use_xr", cbUseXR.isChecked());
            editor.putFloat("cursor_speed", sbCursorSpeed.getProgress() / 100.0f);
            editor.putBoolean("enable_wine_debug", cbEnableWineDebug.isChecked());
            editor.putBoolean("enable_box64_logs", cbEnableBox64Logs.isChecked());
            if (cbEnablePanVKContainerLog != null)
                editor.putBoolean(com.winlator.cmod.core.ContainerLogger.PREF_ENABLED, cbEnablePanVKContainerLog.isChecked());
            if (cbFullWineDebug != null)
                editor.putBoolean(com.winlator.cmod.core.ContainerLogger.PREF_FULL_WINE_DEBUG, cbFullWineDebug.isChecked());
            editor.putBoolean("cursor_lock", cbCursorLock.isChecked()); // Save cursor lock state
            editor.putBoolean("xinput_toggle", cbXinputToggle.isChecked()); // Save xinput toggle state
            editor.putBoolean("enable_file_provider", cbEnableFileProvider.isChecked());
            editor.putBoolean("open_with_android_browser", cbOpenInBrowser.isChecked());
            editor.putBoolean("share_android_clipboard", cbShareClipboard.isChecked());
            editor.putBoolean("show_adrenotools_unsupported", cbShowAdrenoTools.isChecked());

            if (cbGameModeSignal != null) editor.putBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_GAME_MODE_SIGNAL, cbGameModeSignal.isChecked());
            if (cbThreadPriorityBoost != null) editor.putBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_THREAD_PRIORITY_BOOST, cbThreadPriorityBoost.isChecked());
            if (cbPreferBigCores != null) editor.putBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_PREFER_BIG_CORES, cbPreferBigCores.isChecked());
            if (cbHighRefreshRate != null) editor.putBoolean("high_refresh_rate_mode", cbHighRefreshRate.isChecked());
            if (cbSustainedPerformance != null) editor.putBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_SUSTAINED_PERFORMANCE, cbSustainedPerformance.isChecked());
            if (cbSamsungBoost != null) editor.putBoolean(com.winlator.cmod.perf.PerformanceManager.PREF_SAMSUNG_PERF_BOOST, cbSamsungBoost.isChecked());

            editor.putString("downloadable_contents_url", etDownloadableContentsURL.getText().toString());

            if (!wineDebugChannels.isEmpty()) {
                editor.putString("wine_debug_channels", String.join(",", wineDebugChannels));
            } else if (preferences.contains("wine_debug_channels")) {
                editor.remove("wine_debug_channels");
            }

            saveCustomApiKeySettings(editor);

            if (editor.commit()) {
                NavigationView navigationView = getActivity().findViewById(R.id.NavigationView);
                navigationView.setCheckedItem(R.id.main_menu_containers);
                FragmentManager fragmentManager = getParentFragmentManager();
                fragmentManager.beginTransaction()
                        .replace(R.id.FLFragmentContainer, new ContainersFragment())
                        .commit();
            }
        });

        return view;
    }

    private void updateTheme(boolean isDarkMode) {
        getActivity().setTheme(R.style.AppTheme_Dark);
        ThemeManager.applyTheme(getActivity());
        getActivity().recreate();
    }


    private void applyDynamicStyles(View view, boolean isDarkMode) {

        Spinner sBox64Preset = view.findViewById(R.id.SBox64Preset);
        sBox64Preset.setPopupBackgroundResource(isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);

        Spinner sFEXCorePreset = view.findViewById(R.id.SFEXCorePreset);
        if (sFEXCorePreset != null) sFEXCorePreset.setPopupBackgroundResource(isDarkMode ? R.drawable.content_dialog_background_dark : R.drawable.content_dialog_background);

        com.winlator.cmod.ThemeManager.applyThemeToView(view, getContext());
    }

    private void applyDynamicStylesRecursively(View view) {
        TextView box64Label = view.findViewById(R.id.TVBox64);
        applyFieldSetLabelStyle(box64Label, isDarkMode);

        TextView fexcoreLabel = view.findViewById(R.id.TVFEXCore);
        applyFieldSetLabelStyle(fexcoreLabel, isDarkMode);

        TextView soundLabel = view.findViewById(R.id.TVSound);
        applyFieldSetLabelStyle(soundLabel, isDarkMode);

        TextView themeLabel = view.findViewById(R.id.TVTheme);
        applyFieldSetLabelStyle(themeLabel, isDarkMode);

        TextView shortcutSettingsLabel = view.findViewById(R.id.TVShortcutSettings);
        applyFieldSetLabelStyle(shortcutSettingsLabel, isDarkMode);

        TextView tvCustomApiKey = view.findViewById(R.id.TVCustomApiKey);
        applyFieldSetLabelStyle(tvCustomApiKey, isDarkMode);

        // Inputs tab labels
        TextView xServerLabel = view.findViewById(R.id.TVXServer);
        applyFieldSetLabelStyle(xServerLabel, isDarkMode);

        // Advanced tab labels
        TextView logsLabel = view.findViewById(R.id.TVLogs);
        applyFieldSetLabelStyle(logsLabel, isDarkMode);

        TextView experimentalLabel = view.findViewById(R.id.TVExperimental);
        applyFieldSetLabelStyle(experimentalLabel, isDarkMode);

        TextView systemLabel = view.findViewById(R.id.TVSystem);
        applyFieldSetLabelStyle(systemLabel, isDarkMode);

        TextView ImageFsLabel = view.findViewById(R.id.TVImageFs);
        applyFieldSetLabelStyle(ImageFsLabel, isDarkMode);

    }

    private void applyFieldSetLabelStyle(TextView textView, boolean isDarkMode) {
        ThemeManager.applyFieldSetLabelStyle(textView, isDarkMode);
    }

    private void initCustomApiKeySettings(View view) {
        cbEnableCustomApiKey = view.findViewById(R.id.CBEnableCustomApiKey);
        etCustomApiKey = view.findViewById(R.id.ETCustomApiKey);

        // Load saved preferences
        boolean isCustomApiKeyEnabled = preferences.getBoolean("enable_custom_api_key", false);
        String customApiKey = preferences.getString("custom_api_key", "");

        cbEnableCustomApiKey.setChecked(isCustomApiKeyEnabled);
        etCustomApiKey.setText(customApiKey);

        // Show/hide the EditText based on checkbox state
        etCustomApiKey.setVisibility(isCustomApiKeyEnabled ? View.VISIBLE : View.GONE);

        cbEnableCustomApiKey.setOnCheckedChangeListener((buttonView, isChecked) -> {
            etCustomApiKey.setVisibility(isChecked ? View.VISIBLE : View.GONE);
        });

        // Help button listener to open API documentation
        view.findViewById(R.id.BTHelpApiKey).setOnClickListener(v -> {
            String url = "https://www.steamgriddb.com/profile/preferences/api";
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
        });
    }

    private void saveCustomApiKeySettings(SharedPreferences.Editor editor) {
        // Save custom API key preferences
        boolean isCustomApiKeyEnabled = cbEnableCustomApiKey.isChecked();
        editor.putBoolean("enable_custom_api_key", isCustomApiKeyEnabled);

        if (isCustomApiKeyEnabled) {
            String customApiKey = etCustomApiKey.getText().toString().trim();
            editor.putString("custom_api_key", customApiKey);
        } else {
            editor.remove("custom_api_key");
        }
    }

    private void loadBox64PresetSpinners(View view, final Spinner sBox64Preset) {
        final ArrayMap<String, Spinner> spinners = new ArrayMap<String, Spinner>() {{
            put("box64", sBox64Preset);
        }};
        final Context context = getContext();

        Callback<String> updateSpinner = (prefix) -> {
            Box64PresetManager.loadSpinner(prefix, spinners.get(prefix), preferences.getString(prefix+"_preset", Box64Preset.COMPATIBILITY));
        };

        Callback<String> onAddPreset = (prefix) -> {
            Box64EditPresetDialog dialog = new Box64EditPresetDialog(context, prefix, null);
            dialog.setOnConfirmCallback(() -> updateSpinner.call(prefix));
            dialog.show();
        };

        Callback<String> onEditPreset = (prefix) -> {
            Box64EditPresetDialog dialog = new Box64EditPresetDialog(context, prefix, Box64PresetManager.getSpinnerSelectedId(spinners.get(prefix)));
            dialog.setOnConfirmCallback(() -> updateSpinner.call(prefix));
            dialog.show();
        };

        Callback<String> onDuplicatePreset = (prefix) -> ContentDialog.confirm(context, R.string.do_you_want_to_duplicate_this_preset, () -> {
            Spinner spinner = spinners.get(prefix);
            Box64PresetManager.duplicatePreset(prefix, context, Box64PresetManager.getSpinnerSelectedId(spinner));
            updateSpinner.call(prefix);
            spinner.setSelection(spinner.getCount()-1);
        });

        Callback<String> onRemovePreset = (prefix) -> {
            final String presetId = Box64PresetManager.getSpinnerSelectedId(spinners.get(prefix));
            if (!presetId.startsWith(Box64Preset.CUSTOM)) {
                AppUtils.showToast(context, R.string.you_cannot_remove_this_preset);
                return;
            }
            ContentDialog.confirm(context, R.string.do_you_want_to_remove_this_preset, () -> {
                Box64PresetManager.removePreset(prefix, context, presetId);
                updateSpinner.call(prefix);
            });
        };

        Callback<String> onExportPreset = (String prefix) -> {
            final String presetId = Box64PresetManager.getSpinnerSelectedId(spinners.get(prefix));
            if (!presetId.startsWith(Box64Preset.CUSTOM)) {
                AppUtils.showToast(context, "无法导出此预设");
                return;
            }
            getActivity().runOnUiThread(() ->  {
                Box64PresetManager.exportPreset(prefix, context, presetId);
            });
        };

        Callback<String> onImportPreset = (String prefix) -> {
          openFile(REQUEST_CODE_IMPORT_BOX64_PRESET);
        };

        updateSpinner.call("box64");

        view.findViewById(R.id.BTAddBox64Preset).setOnClickListener((v) -> onAddPreset.call("box64"));
        view.findViewById(R.id.BTEditBox64Preset).setOnClickListener((v) -> onEditPreset.call("box64"));
        view.findViewById(R.id.BTDuplicateBox64Preset).setOnClickListener((v) -> onDuplicatePreset.call("box64"));
        view.findViewById(R.id.BTRemoveBox64Preset).setOnClickListener((v) -> onRemovePreset.call("box64"));
        view.findViewById(R.id.BTExportBox64Preset).setOnClickListener((v) -> onExportPreset.call("box64"));
        view.findViewById(R.id.BTImportBox64Preset).setOnClickListener((v) -> onImportPreset.call("box64"));
    }

    private void loadFEXCorePresetSpinners(View view, final Spinner sFEXCorePreset) {
        final Context context = getContext();

        Callback<String> updateSpinner = (String prefix) -> {
            FEXCorePresetManager.loadSpinner(sFEXCorePreset, preferences.getString(prefix + "_preset", FEXCorePreset.COMPATIBILITY));
        };

        Callback<String> onAddPreset = (String prefix) -> {
            FEXCoreEditPresetDialog dialog = new FEXCoreEditPresetDialog(context, null);
            dialog.setOnConfirmCallback(() -> updateSpinner.call(prefix));
            dialog.show();
        };

        Callback<String> onEditPreset = (prefix) -> {
            FEXCoreEditPresetDialog dialog = new FEXCoreEditPresetDialog(context, FEXCorePresetManager.getSpinnerSelectedId(sFEXCorePreset));
            dialog.setOnConfirmCallback(() -> updateSpinner.call(prefix));
            dialog.show();
        };

        Callback<String> onDuplicatePreset = (String prefix) -> ContentDialog.confirm(context, R.string.do_you_want_to_duplicate_this_preset, () -> {
            FEXCorePresetManager.duplicatePreset(context, FEXCorePresetManager.getSpinnerSelectedId(sFEXCorePreset));
            updateSpinner.call(prefix);
            sFEXCorePreset.setSelection(sFEXCorePreset.getCount()-1);
        });

        Callback<String> onRemovePreset = (prefix) -> {
            final String presetId = FEXCorePresetManager.getSpinnerSelectedId(sFEXCorePreset);
            if (!presetId.startsWith(FEXCorePreset.CUSTOM)) {
                AppUtils.showToast(context, R.string.you_cannot_remove_this_preset);
                return;
            }
            ContentDialog.confirm(context, R.string.do_you_want_to_remove_this_preset, () -> {
                FEXCorePresetManager.removePreset(context, presetId);
                updateSpinner.call(prefix);
            });
        };

        Callback<String> onExportPreset = (String prefix) -> {
            final String presetId = FEXCorePresetManager.getSpinnerSelectedId(sFEXCorePreset);
            if (!presetId.startsWith(FEXCorePreset.CUSTOM)) {
                AppUtils.showToast(context, "无法导出此预设");
                return;
            }
            getActivity().runOnUiThread(() ->  {
                FEXCorePresetManager.exportPreset(context, presetId);
            });
        };

        Callback<String> onImportPreset = (String prefix) -> {
            openFile(REQUEST_CODE_IMPORT_FEXCORE_PRESET);
        };

        updateSpinner.call("fexcore");

        view.findViewById(R.id.BTAddFEXCorePreset).setOnClickListener((v) -> onAddPreset.call("fexcore"));
        view.findViewById(R.id.BTEditFEXCorePreset).setOnClickListener((v) -> onEditPreset.call("fexcore"));
        view.findViewById(R.id.BTDuplicateFEXCorePreset).setOnClickListener((v) -> onDuplicatePreset.call("fexcore"));
        view.findViewById(R.id.BTRemoveFEXCorePreset).setOnClickListener((v) -> onRemovePreset.call("fexcore"));
        view.findViewById(R.id.BTExportFEXCorePreset).setOnClickListener((v) -> onExportPreset.call("fexcore"));
        view.findViewById(R.id.BTImportFEXCorePreset).setOnClickListener((v) -> onImportPreset.call("fexcore"));
    }


    private void openFile(int requestCode) {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");

        // Start activity for result based on the provided request code
        getActivity().startActivityFromFragment(this, intent, requestCode);
    }


    private void loadWineDebugChannels(final View view, final ArrayList<String> debugChannels) {
        final Context context = getContext();
        LinearLayout container = view.findViewById(R.id.LLWineDebugChannels);
        container.removeAllViews();

        LayoutInflater inflater = LayoutInflater.from(context);
        View itemView = inflater.inflate(R.layout.wine_debug_channel_list_item, container, false);
        itemView.findViewById(R.id.TextView).setVisibility(View.GONE);
        itemView.findViewById(R.id.BTRemove).setVisibility(View.GONE);

        View addButton = itemView.findViewById(R.id.BTAdd);
        addButton.setVisibility(View.VISIBLE);
        addButton.setOnClickListener((v) -> {
            JSONArray jsonArray = null;
            try {
                jsonArray = new JSONArray(FileUtils.readString(context, "wine_debug_channels.json"));
            }
            catch (JSONException e) {}

            final String[] items = ArrayUtils.toStringArray(jsonArray);
            ContentDialog.showMultipleChoiceList(context, R.string.wine_debug_channel, items, (selectedPositions) -> {
                for (int selectedPosition : selectedPositions) if (!debugChannels.contains(items[selectedPosition])) debugChannels.add(items[selectedPosition]);
                loadWineDebugChannels(view, debugChannels);
            });
        });

        View resetButton = itemView.findViewById(R.id.BTReset);
        resetButton.setVisibility(View.VISIBLE);
        resetButton.setOnClickListener((v) -> {
            debugChannels.clear();
            debugChannels.addAll(Arrays.asList(DEFAULT_WINE_DEBUG_CHANNELS.split(",")));
            loadWineDebugChannels(view, debugChannels);
        });
        container.addView(itemView);

        for (int i = 0; i < debugChannels.size(); i++) {
            itemView = inflater.inflate(R.layout.wine_debug_channel_list_item, container, false);
            TextView textView = itemView.findViewById(R.id.TextView);
            textView.setText(debugChannels.get(i));
            final int index = i;
            itemView.findViewById(R.id.BTRemove).setOnClickListener((v) -> {
                debugChannels.remove(index);
                loadWineDebugChannels(view, debugChannels);
            });
            container.addView(itemView);
        }
    }

    public static void resetEmulatorsVersion(AppCompatActivity activity) {
        SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(activity);
        SharedPreferences.Editor editor = preferences.edit();
        editor.remove("current_box64_version");
        editor.remove("current_wowbox64_version");
        editor.remove("current_fexcore_version");
        editor.apply();
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (resultCode == Activity.RESULT_OK && data != null) {
            Uri uri = data.getData();

            if (uri != null) {

                SharedPreferences.Editor editor = preferences.edit();

                switch (requestCode) {

                    case REQUEST_CODE_WINLATOR_PATH:
                        // Save the selected URI as a string in SharedPreferences
                        editor.putString("winlator_path_uri", uri.toString());
                        editor.apply();

                        // Take persistable URI permission
                        try {
                            // Take persistable URI permission with explicit flags
                            requireContext().getContentResolver().takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            );
                        } catch (SecurityException e) {
                            AppUtils.showToast(getContext(), "无法获取持久化权限：" + e.getMessage());
                        }

                        // Convert the URI to an absolute path and display it
                        String fullPath = FileUtils.getFilePathFromUri(getContext(), uri);

                        // Update the TextView with the absolute path or URI string if conversion fails
                        TextView tvWinlatorPath = getView().findViewById(R.id.TVWinlatorPath);
                        tvWinlatorPath.setText(fullPath != null ? fullPath : uri.toString());
                        break;

                    case REQUEST_CODE_SHORTCUT_EXPORT_PATH:
                        editor.putString("shortcuts_export_path_uri", uri.toString());
                        editor.apply();

                        // Take persistable URI permission
                        try {
                            // Take persistable URI permission with explicit flags
                            requireContext().getContentResolver().takePersistableUriPermission(
                                    uri,
                                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            );
                        } catch (SecurityException e) {
                            AppUtils.showToast(getContext(), "无法获取持久化权限：" + e.getMessage());
                        }

                        // Convert the URI to an absolute path and display it
                        String path = FileUtils.getFilePathFromUri(getContext(), uri);

                        // Update the TextView with the absolute path or URI string if conversion fails
                        TextView tvShortcutExportPath = getView().findViewById(R.id.TVShortcutExportPath);
                        tvShortcutExportPath.setText(path != null ? path : uri.toString());
                        break;

                    // Case for installing a SoundFont
                    case REQUEST_CODE_INSTALL_SOUNDFONT:
                        if (installSoundFontCallback != null) {
                            try {
                                installSoundFontCallback.call(uri);
                            } catch (Exception e) {
                                AppUtils.showToast(getContext(), R.string.unable_to_install_soundfont);
                            } finally {
                                installSoundFontCallback = null;
                            }
                        }
                        break;

                    case REQUEST_CODE_IMPORT_BOX64_PRESET:
                        try {
                            Spinner sBox64Preset = getView().findViewById(R.id.SBox64Preset);
                            InputStream is = getActivity().getContentResolver().openInputStream(uri);
                            Box64PresetManager.importPreset("box64", getContext(), is);
                            Box64PresetManager.loadSpinner("box64", sBox64Preset, preferences.getString("box64_preset", Box64Preset.COMPATIBILITY));
                        } catch (FileNotFoundException e) {
                        }
                        break;
                    case REQUEST_CODE_IMPORT_FEXCORE_PRESET:
                        try {
                            Spinner sFEXCorePreset = getView().findViewById(R.id.SFEXCorePreset);
                            InputStream is = getActivity().getContentResolver().openInputStream(uri);
                            FEXCorePresetManager.importPreset( getContext(), is);
                            FEXCorePresetManager.loadSpinner(sFEXCorePreset, preferences.getString("fexcore_preset", FEXCorePreset.INTERMEDIATE));
                        } catch (FileNotFoundException e) {
                        }
                        break;
                    case REQUEST_CODE_IMPORT_LOSSLESS_DLL:
                        if (data != null && data.getData() != null) importLosslessDll(data.getData());
                        break;
                        // Add future cases here for other request codes...
                    default:
                        break;
                }
            }
        }
    }

    private void moveFiles(File sourceDir, File targetDir) throws IOException {
        File[] files = sourceDir.listFiles();
        if (files != null) {
            for (File file : files) {
                File targetFile = new File(targetDir, file.getName());
                if (file.isDirectory()) {
                    if (!targetFile.exists()) {
                        targetFile.mkdirs();
                    }
                    moveFiles(file, targetFile); // Recursively move directory contents
                } else {
                    if (!file.renameTo(targetFile)) {
                        throw new IOException("Failed to move file: " + file.getAbsolutePath());
                    }
                }
            }
        }
        // Clear the temporary directory after moving
        FileUtils.clear(sourceDir);
    }

    /** Shows the Lossless.dll state and wires the import button (LSFG cache source). */
    private void setupLsfgImport(View view) {
        final TextView tvStatus = view.findViewById(R.id.TVLosslessDllStatus);
        final View btImport = view.findViewById(R.id.BTImportLosslessDll);
        if (tvStatus == null || btImport == null) return;
        Context ctx = getContext();
        if (ctx != null && com.winlator.cmod.core.LsfgNative.isDllAvailable(ctx)) {
            tvStatus.setText(R.string.lossless_dll_imported);
        }
        btImport.setOnClickListener(v -> openFile(REQUEST_CODE_IMPORT_LOSSLESS_DLL));
    }

    private void importLosslessDll(Uri uri) {
        Activity activity = getActivity();
        Context context = getContext();
        if (activity == null || context == null) return;

        PreloaderDialog dialog = new PreloaderDialog(activity);
        dialog.showOnUiThread("正在校验并生成 LSFG 缓存…");
        new Thread(() -> {
            File dll = com.winlator.cmod.core.LsfgNative.dllFile(context);
            File parent = dll.getParentFile();
            File temp = new File(parent, "Lossless.dll.import");
            int status;
            try {
                if (!parent.isDirectory() && !parent.mkdirs()) {
                    throw new IOException("Unable to create LSFG storage directory");
                }
                InputStream source = context.getContentResolver().openInputStream(uri);
                if (source == null) throw new IOException("Unable to open the selected file");
                try (InputStream input = source; FileOutputStream output = new FileOutputStream(temp)) {
                    byte[] buffer = new byte[8192];
                    int count;
                    while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                }

                status = com.winlator.cmod.core.LsfgNative.validateDll(temp);
                if (status == com.winlator.cmod.core.LsfgNative.STATUS_OK) {
                    Files.move(temp.toPath(), dll.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    status = com.winlator.cmod.core.LsfgNative.ensureCache(context, false);
                }
            } catch (IOException e) {
                android.util.Log.e("SettingsFragment", "Failed to import Lossless.dll", e);
                status = com.winlator.cmod.core.LsfgNative.STATUS_CACHE_UNUSABLE;
            } finally {
                if (temp.exists() && !temp.delete()) {
                    android.util.Log.w("SettingsFragment", "Unable to remove temporary Lossless.dll import");
                }
            }

            int result = status;
            activity.runOnUiThread(() -> {
                dialog.closeOnUiThread();
                View currentView = getView();
                if (currentView != null && com.winlator.cmod.core.LsfgNative.isDllAvailable(context)) {
                    TextView statusView = currentView.findViewById(R.id.TVLosslessDllStatus);
                    if (statusView != null) statusView.setText(R.string.lossless_dll_imported);
                }
                if (result == com.winlator.cmod.core.LsfgNative.STATUS_OK) {
                    AppUtils.showToast(context, "Lossless.dll 校验通过，LSFG 缓存已生成");
                } else {
                    AppUtils.showToast(context, "Lossless.dll 导入失败：" + com.winlator.cmod.core.LsfgNative.explain(result));
                }
            });
        }, "lsfg-dll-import").start();
    }

    /**
     * Wires the "高级 → 日志" one-tap capture.
     *
     * <p>Shizuku is optional: its status is shown live, the grant button asks for
     * access (the Shizuku app shows the dialog), and the capture button keeps
     * working without it — it then only reads this app's own logcat lines, which
     * is still enough to see the compositor, the renderer and the container
     * stderr, just not other processes'.
     */
    private void setupLogCaptureControls(View view) {
        final TextView tvStatus = view.findViewById(R.id.TVShizukuStatus);
        final Button btGrant = view.findViewById(R.id.BTShizukuGrant);
        final Button btCapture = view.findViewById(R.id.BTCaptureFullLog);
        if (tvStatus == null || btCapture == null) return;

        refreshShizukuStatus(tvStatus);

        if (btGrant != null) btGrant.setOnClickListener(v -> {
            if (!com.winlator.cmod.core.ShizukuBridge.isInstalledAndRunning()) {
                AppUtils.showToast(getContext(), "未检测到正在运行的 Shizuku，请先在 Shizuku 中启动服务");
                return;
            }
            if (com.winlator.cmod.core.ShizukuBridge.hasPermission()) {
                AppUtils.showToast(getContext(), "已获得 Shizuku 授权");
                refreshShizukuStatus(tvStatus);
                return;
            }
            if (!com.winlator.cmod.core.ShizukuBridge.requestPermission()) {
                AppUtils.showToast(getContext(), "无法发起授权请求；请确认已安装 Shizuku");
            } else {
                // The dialog is asynchronous and owned by the Shizuku app: poll the
                // grant state for a short while instead of guessing a delay.
                v.postDelayed(() -> refreshShizukuStatus(tvStatus), 1200);
                v.postDelayed(() -> refreshShizukuStatus(tvStatus), 3500);
            }
        });

        btCapture.setOnClickListener(v -> {
            Context ctx = getContext();
            if (ctx == null) return;
            final PreloaderDialog dialog = new PreloaderDialog(getActivity());
            dialog.showOnUiThread("正在抓取日志…");
            btCapture.setEnabled(false);
            new Thread(() -> {
                File report = null;
                File out = null;
                try {
                    report = com.winlator.cmod.core.LogExporter.capture(ctx);
                    out = com.winlator.cmod.core.LogExporter.zip(ctx, report);
                } catch (Throwable t) {
                    android.util.Log.e("SettingsFragment", "log capture failed", t);
                } finally {
                    dialog.closeOnUiThread();
                    final File result = out;
                    final boolean shizuku = com.winlator.cmod.core.ShizukuBridge.isReady();
                    if (getActivity() != null) getActivity().runOnUiThread(() -> {
                        btCapture.setEnabled(true);
                        refreshShizukuStatus(tvStatus);
                        if (result == null) {
                            AppUtils.showToast(getContext(), "抓取失败，请检查存储空间");
                        } else {
                            AppUtils.showToast(getContext(), shizuku
                                    ? "已生成全量日志（Shizuku 全设备）"
                                    : "已生成日志（仅本应用；授权 Shizuku 可抓全设备）");
                            shareLog(ctx, result);
                        }
                    });
                }
            }, "winlator-log-capture").start();
        });

        // X11 display layer capture: screenshot + SurfaceFlinger layers + window dumps.
        // The guest X window tree needs a live session, so the in-session drawer item
        // "黑屏诊断抓取" is the complete variant; this one still captures the layer
        // that is on screen right now.
        final Button btX11 = view.findViewById(R.id.BTCaptureX11Layer);
        if (btX11 != null) btX11.setOnClickListener(v -> {
            Context ctx = getContext();
            if (ctx == null) return;
            final PreloaderDialog dialog = new PreloaderDialog(getActivity());
            dialog.showOnUiThread("正在抓取 X11 显示层…");
            btX11.setEnabled(false);
            new Thread(() -> {
                File out = null;
                try {
                    File report = com.winlator.cmod.core.LogExporter.capture(ctx, null);
                    out = com.winlator.cmod.core.LogExporter.zip(ctx, report);
                } catch (Throwable t) {
                    android.util.Log.e("SettingsFragment", "x11 capture failed", t);
                } finally {
                    dialog.closeOnUiThread();
                    final File result = out;
                    final boolean shizuku = com.winlator.cmod.core.ShizukuBridge.isReady();
                    if (getActivity() != null) getActivity().runOnUiThread(() -> {
                        btX11.setEnabled(true);
                        refreshShizukuStatus(tvStatus);
                        if (result == null) {
                            AppUtils.showToast(getContext(), "抓取失败，请检查存储空间");
                        } else {
                            AppUtils.showToast(getContext(), shizuku
                                    ? "已抓取 X11 显示层；黑屏时请在会话内菜单里抓取（含窗口树）"
                                    : "未授权 Shizuku：没有截图与 SurfaceFlinger 图层");
                            shareLog(ctx, result);
                        }
                    });
                }
            }, "winlator-x11-capture").start();
        });
    }

    private void refreshShizukuStatus(TextView tvStatus) {
        if (tvStatus == null) return;
        try {
            tvStatus.setText("Shizuku：" + com.winlator.cmod.core.ShizukuBridge.statusText());
        } catch (Throwable t) {
            tvStatus.setText("Shizuku：不可用");
        }
    }

    private void shareLog(Context ctx, File file) {
        try {
            String authority = ctx.getPackageName() + ".tileprovider";
            Uri uri = androidx.core.content.FileProvider.getUriForFile(ctx, authority, file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("application/zip");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            ctx.startActivity(Intent.createChooser(intent, "导出 Winlator 日志"));
        } catch (Exception e) {
            AppUtils.showToast(ctx, "已保存到 " + file.getAbsolutePath());
        }
    }
}
