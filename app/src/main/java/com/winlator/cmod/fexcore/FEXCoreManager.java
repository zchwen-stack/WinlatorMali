package com.winlator.cmod.fexcore;

import com.winlator.cmod.R;

import android.content.Context;
import android.widget.ArrayAdapter;
import android.widget.Spinner;

import com.winlator.cmod.contents.ContentProfile;
import com.winlator.cmod.contents.ContentsManager;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.EnvVars;
import com.winlator.cmod.core.KeyValueSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public abstract class FEXCoreManager {
    /** "FEXCore-2609-unix", "FEX-2607+323-Nightly-unix" or "2609-unix" -> "2609-unix". */
    public static String normalizeVersionName(String verName) {
        if (verName == null) return "";
        String v = verName.trim();
        String lower = v.toLowerCase(java.util.Locale.US);
        if (lower.startsWith("fexcore-")) return v.substring("fexcore-".length());
        if (lower.startsWith("fex-core-")) return v.substring("fex-core-".length());
        if (lower.startsWith("fex-")) return v.substring("fex-".length());
        return v;
    }

    public static void loadFEXCoreVersion(Context context, ContentsManager contentsManager, Spinner spinner, String fexcoreVersion) {
        String[] originalItems = context.getResources().getStringArray(R.array.fexcore_version_entries);
        List<String> itemList = new ArrayList<>(Arrays.asList(originalItems));
        for (ContentProfile profile : contentsManager.getInstalledProfiles(ContentProfile.ContentType.CONTENT_TYPE_FEXCORE)) {
            String ver = normalizeVersionName(profile.verName);
            boolean exists = false;
            for (String item : itemList) if (item.equalsIgnoreCase(ver)) { exists = true; break; }
            if (!exists) itemList.add(ver);
        }
        spinner.setAdapter(new ArrayAdapter<>(context, android.R.layout.simple_spinner_dropdown_item, itemList));
        String selected = normalizeVersionName(fexcoreVersion);
        if (selected == null || selected.isEmpty()) selected = com.winlator.cmod.core.DefaultVersion.FEXCORE;
        AppUtils.setSpinnerSelectionFromValue(spinner, selected);
    }
}
