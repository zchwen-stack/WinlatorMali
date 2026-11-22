package com.winlator.cmod.core;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;
import android.widget.CheckBox;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Disables every user-installed app through Shizuku (shell), and enables them again.
 *
 * <p>The list of packages it disabled is kept in SharedPreferences, so the switch can restore
 * exactly what it took away even after the process was restarted. The app itself, Shizuku and
 * the current launcher / input method are never touched: without them the device could not be
 * operated to switch the apps back on.
 */
public final class UserAppDisabler {

    private static final String PREFS = "user_app_disabler";
    private static final String KEY_DISABLED = "disabled_packages";
    private static final String SHIZUKU_PACKAGE = "moe.shizuku.manager";

    public static final class Result {
        public final boolean ok;
        public final int count;
        public final String message;

        Result(boolean ok, int count, String message) {
            this.ok = ok;
            this.count = count;
            this.message = message;
        }
    }

    private UserAppDisabler() {
    }

    public static boolean isEnabled(Context context) {
        return !readDisabled(context).isEmpty();
    }

    public static int disabledCount(Context context) {
        return readDisabled(context).size();
    }

    /** Disables every user app except this one (and the launcher / input method / Shizuku). */
    public static Result disableAll(Context context) {
        if (!ShizukuBridge.isInstalledAndRunning())
            return new Result(false, 0, "未检测到 Shizuku，请先安装并启动 Shizuku");
        if (!ShizukuBridge.hasPermission())
            return new Result(false, 0, "未获得 Shizuku 授权");

        List<String> packages = listUserPackages();
        if (packages.isEmpty())
            return new Result(false, 0, "没有找到可禁用的用户应用");

        Set<String> skip = new HashSet<>();
        skip.add(context.getPackageName());
        skip.add(SHIZUKU_PACKAGE);
        skip.add(defaultLauncher(context));
        skip.add(defaultInputMethod(context));

        Set<String> disabled = new HashSet<>();
        for (String pkg : packages) {
            if (pkg == null || pkg.isEmpty() || skip.contains(pkg)) continue;
            if (pm("disable-user", pkg) == 0) disabled.add(pkg);
        }

        // Keep what was already disabled by an earlier run, so nothing is left behind.
        Set<String> all = readDisabled(context);
        all.addAll(disabled);
        writeDisabled(context, all);

        if (disabled.isEmpty())
            return new Result(false, all.size(), "没有应用被禁用（可能已全部禁用）");
        return new Result(true, all.size(), "已禁用 " + all.size() + " 个用户应用");
    }

    /** Enables the packages this switch disabled. */
    public static Result enableAll(Context context) {
        if (!ShizukuBridge.isInstalledAndRunning())
            return new Result(false, 0, "未检测到 Shizuku，无法恢复应用");
        if (!ShizukuBridge.hasPermission())
            return new Result(false, 0, "未获得 Shizuku 授权");

        Set<String> disabled = readDisabled(context);
        if (disabled.isEmpty())
            return new Result(true, 0, "没有需要恢复的应用");

        int restored = 0;
        List<String> failed = new ArrayList<>();
        for (String pkg : disabled) {
            if (pm("enable", pkg) == 0) restored++;
            else failed.add(pkg);
        }

        Set<String> left = new HashSet<>(failed);
        writeDisabled(context, left);
        if (!failed.isEmpty())
            return new Result(false, left.size(), "已恢复 " + restored + " 个，仍剩 " + left.size() + " 个未恢复");
        return new Result(true, 0, "已恢复 " + restored + " 个用户应用");
    }

    /** Wires a checkbox in the RAM booster panel to the switch, including its state and hint. */
    public static void bind(final CheckBox toggle, final TextView hint, final Context context) {
        if (toggle == null) return;
        toggle.setChecked(isEnabled(context));
        updateHint(hint, context, null);

        toggle.setOnClickListener(v -> {
            final boolean enable = toggle.isChecked();
            if (!ShizukuBridge.isInstalledAndRunning()) {
                toggle.setChecked(isEnabled(context));
                Toast.makeText(context, "未检测到 Shizuku，请先安装并启动 Shizuku", Toast.LENGTH_LONG).show();
                return;
            }
            if (!ShizukuBridge.hasPermission()) {
                // The permission dialog belongs to the UI thread; ask here, not on the worker.
                ShizukuBridge.requestPermission();
                toggle.setChecked(isEnabled(context));
                Toast.makeText(context, "请在 Shizuku 弹窗中允许本应用，然后重新开启", Toast.LENGTH_LONG).show();
                return;
            }
            toggle.setEnabled(false);
            new Thread(() -> {
                final Result result = enable ? disableAll(context) : enableAll(context);
                if (hint == null) return;
                toggle.post(() -> {
                    toggle.setEnabled(true);
                    toggle.setChecked(isEnabled(context));
                    updateHint(hint, context, result.message);
                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show();
                });
            }, "UserAppDisabler").start();
        });
    }

    private static void updateHint(TextView hint, Context context, String override) {
        if (hint == null) return;
        int count = disabledCount(context);
        if (override != null) hint.setText(override);
        else if (count > 0) hint.setText("已禁用 " + count + " 个用户应用，关闭开关即可恢复。");
        else hint.setText("需 Shizuku 授权。开启后禁用除本应用外的用户应用（跳过 Shizuku、桌面与输入法）。");
    }

    private static List<String> listUserPackages() {
        List<String> packages = new ArrayList<>();
        Process process = ShizukuBridge.exec(new String[]{"/system/bin/pm", "list", "packages", "-3"});
        if (process == null) return packages;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.startsWith("package:")) {
                    String pkg = line.substring("package:".length()).trim();
                    if (!pkg.isEmpty()) packages.add(pkg);
                }
            }
            drain(process.getErrorStream());
            process.waitFor();
        } catch (Throwable ignored) {
        }
        return packages;
    }

    /** Runs {@code pm disable-user|enable --user 0 <pkg>}; returns the exit code. */
    private static int pm(String action, String pkg) {
        Process process = ShizukuBridge.exec(new String[]{"/system/bin/pm", action, "--user", "0", pkg});
        if (process == null) return -1;
        try {
            drain(process.getInputStream());
            drain(process.getErrorStream());
            return process.waitFor();
        } catch (Throwable t) {
            return -1;
        }
    }

    private static void drain(InputStream in) {
        try {
            byte[] buffer = new byte[512];
            while (in.read(buffer) != -1) {
                // pm prints one short line per package; read it so the process never blocks.
            }
        } catch (Throwable ignored) {
        }
    }

    private static String defaultLauncher(Context context) {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo info = context.getPackageManager().resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY);
            return info != null && info.activityInfo != null ? info.activityInfo.packageName : "";
        } catch (Throwable t) {
            return "";
        }
    }

    private static String defaultInputMethod(Context context) {
        try {
            String ime = Settings.Secure.getString(context.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
            if (ime == null) return "";
            int slash = ime.indexOf('/');
            return slash > 0 ? ime.substring(0, slash) : ime;
        } catch (Throwable t) {
            return "";
        }
    }

    private static Set<String> readDisabled(Context context) {
        SharedPreferences preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return new HashSet<>(preferences.getStringSet(KEY_DISABLED, Collections.emptySet()));
    }

    private static void writeDisabled(Context context, Set<String> packages) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putStringSet(KEY_DISABLED, new HashSet<>(packages))
                .apply();
    }
}
