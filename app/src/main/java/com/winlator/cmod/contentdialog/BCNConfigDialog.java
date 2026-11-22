package com.winlator.cmod.contentdialog;

import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.Spinner;
import android.widget.TextView;

import com.winlator.cmod.R;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

// Two builds of the leegao BCn layer, both installing as the same Vulkan layer, so one is chosen per container or
// shortcut and extracted on launch:
//  - Current: BC textures go to whichever native format fits (ETC2/EAC/ASTC). Options: keep a raw copy of every
//    texture (BCN_KEEP_RAW) and the direct upload path (BCN_NATIVE_DIRECT; off = slower staging-buffer fallback).
//  - Legacy (September build): every BC texture is transcoded to one chosen format (ASTC / ETC2 / ETC1) at a
//    quality preset, for games that render wrong with the current build.
public class BCNConfigDialog extends ContentDialog {
    private static final List<String> EMULATION_KEYS = Arrays.asList("auto", "full", "partial", "none");
    private static final String[] EMULATION_LABELS = {"Auto", "Full", "Partial", "None"};
    private static final List<String> CACHE_KEYS = Arrays.asList("1", "0");
    private static final String[] CACHE_LABELS = {"Enabled", "Disabled"};
    private static final List<String> VERSION_KEYS = Arrays.asList("current", "legacy");
    private static final String[] VERSION_LABELS = {"Current (native, faster)", "Legacy (ASTC / ETC2)"};
    private static final List<String> TRANSCODE_KEYS = Arrays.asList("astc", "etc2", "etc1");
    private static final String[] TRANSCODE_LABELS = {"ASTC", "ETC2", "ETC1"};
    private static final List<String> QUALITY_KEYS = Arrays.asList("auto", "fast", "balanced", "high");
    private static final String[] QUALITY_LABELS = {"Auto", "Fast", "Balanced", "High"};

    public BCNConfigDialog(View anchor) {
        super(anchor.getContext(), R.layout.bcn_config_dialog);
        setIcon(R.drawable.ic_driver_info);
        setTitle(R.string.bcn_layer_configuration);

        CheckBox cbEnabled = findViewById(R.id.CBBCnEnabled);
        CheckBox cbKeepRaw = findViewById(R.id.CBBCnKeepRaw);
        CheckBox cbNativeDirect = findViewById(R.id.CBBCnNativeDirect);
        Spinner sEmulation = findViewById(R.id.SGraphicsDriverBCnEmulation);
        Spinner sCache = findViewById(R.id.SGraphicsDriverBCnEmulationCache);
        Spinner sVersion = findViewById(R.id.SBCnVersion);
        Spinner sTranscode = findViewById(R.id.SBCnTranscode);
        Spinner sQuality = findViewById(R.id.SBCnQuality);
        View options = findViewById(R.id.LLBCnOptions);
        View currentOptions = findViewById(R.id.LLBCnCurrent);
        View legacyOptions = findViewById(R.id.LLBCnLegacy);

        HashMap<String, String> config = GraphicsDriverConfigDialog.parseGraphicsDriverConfig(anchor.getTag().toString());

        cbEnabled.setChecked(!"0".equals(config.getOrDefault("bcnEnabled", "1")));
        cbKeepRaw.setChecked("1".equals(config.getOrDefault("bcnKeepRaw", "0")));
        cbNativeDirect.setChecked(!"0".equals(config.getOrDefault("bcnNativeDirect", "1")));
        setUpSpinner(sEmulation, EMULATION_LABELS, EMULATION_KEYS, config.getOrDefault("bcnEmulation", "auto"));
        setUpSpinner(sCache, CACHE_LABELS, CACHE_KEYS, config.getOrDefault("bcnEmulationCache", "1"));
        setUpSpinner(sVersion, VERSION_LABELS, VERSION_KEYS, config.getOrDefault("bcnVersion", "current"));
        setUpSpinner(sTranscode, TRANSCODE_LABELS, TRANSCODE_KEYS, config.getOrDefault("bcnTranscode", "astc"));
        setUpSpinner(sQuality, QUALITY_LABELS, QUALITY_KEYS, config.getOrDefault("bcnQuality", "auto"));

        Runnable refresh = () -> {
            options.setVisibility(cbEnabled.isChecked() ? View.VISIBLE : View.GONE);
            boolean legacy = sVersion.getSelectedItemPosition() == 1;
            currentOptions.setVisibility(legacy ? View.GONE : View.VISIBLE);
            legacyOptions.setVisibility(legacy ? View.VISIBLE : View.GONE);
        };
        refresh.run();
        cbEnabled.setOnClickListener(v -> refresh.run());
        sVersion.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) { refresh.run(); }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        findViewById(R.id.IVTranscodeInfo).setOnClickListener(v -> showInfo());

        setOnConfirmCallback(() -> {
            config.put("bcnEnabled", cbEnabled.isChecked() ? "1" : "0");
            config.put("bcnEmulation", EMULATION_KEYS.get(sEmulation.getSelectedItemPosition()));
            config.put("bcnEmulationCache", CACHE_KEYS.get(sCache.getSelectedItemPosition()));
            config.put("bcnKeepRaw", cbKeepRaw.isChecked() ? "1" : "0");
            config.put("bcnNativeDirect", cbNativeDirect.isChecked() ? "1" : "0");
            config.put("bcnVersion", VERSION_KEYS.get(sVersion.getSelectedItemPosition()));
            config.put("bcnTranscode", TRANSCODE_KEYS.get(sTranscode.getSelectedItemPosition()));
            config.put("bcnQuality", QUALITY_KEYS.get(sQuality.getSelectedItemPosition()));
            anchor.setTag(GraphicsDriverConfigDialog.toGraphicsDriverConfig(config));
        });
    }

    private void setUpSpinner(Spinner spinner, String[] labels, List<String> keys, String selected) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(getContext(), android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(Math.max(0, keys.indexOf(selected)));
    }

    private void showInfo() {
        ContentDialog dialog = new ContentDialog(getContext(), R.layout.bcn_info_dialog);
        dialog.setTitle(R.string.bcn_layer_configuration);
        dialog.setIcon(R.drawable.ic_driver_info);

        TextView tvMessage = dialog.findViewById(R.id.TVInfoMessage);
        String message = "<b>BCn 纹理层</b><br/><br/>" +
                "<b>leegao BCn 层</b>让使用 BC1-BC7 压缩纹理的游戏（大多数 DirectX 游戏）能在 Mali 上运行——" +
                "Mali 本身不支持这些格式，该层会在纹理创建时进行转换。<br/><br/>" +
                "<b>启用 BCn 模拟：</b>关闭即禁用该层；此时在原厂 Mali 驱动上 BC 纹理会失效。<br/><br/>" +
                "<b>层版本：</b><br/>" +
                "&#8226; <b>当前版</b>：把每个纹理转换成最适合它的原生格式（ETC2、EAC 或 ASTC）。更快，显存占用与原生 BCn 相同。默认用它。<br/>" +
                "&#8226; <b>旧版</b>：9 月的构建。把所有纹理转换成你指定的单一格式与画质预设。如果某个游戏在当前版下纹理显示异常，可以试它。<br/><br/>" +
                "<b>直接纹理上传</b>（当前版）：快速上传路径。只有在纹理损坏或游戏加载崩溃时才关掉；关闭后走较慢的暂存缓冲区路径。<br/><br/>" +
                "<b>保留原始纹理数据</b>（当前版）：保留每个纹理的原始 BC 数据，供需要回读纹理的游戏获得精确数据，代价是 BCn 纹理显存约为 2 倍。关闭时只对可能被回读的纹理保留。<br/><br/>" +
                "<b>转换为</b>（旧版）：ASTC 画质最好；ETC2 转换更快；ETC1 最旧、画质最低。<br/><br/>" +
                "<b>画质</b>（旧版）：自动按 GPU 选择；快速转换最快，高画质最好看。<br/><br/>" +
                "改动会在下次启动游戏或容器时生效。";
        tvMessage.setText(android.text.Html.fromHtml(message, android.text.Html.FROM_HTML_MODE_LEGACY));
        dialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
        dialog.show();
    }
}
