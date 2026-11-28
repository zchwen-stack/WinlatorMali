package com.winlator.cmod;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;

import com.google.android.material.navigation.NavigationView;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.core.UiSounds;

/**
 * TV-style home (REMAKE-RC9): the deck layout Bannerulator's TV mode uses, rebuilt for this
 * View-based UI. Landscape-first, every destination is a large tile with its own icon (Steam
 * store, settings, shortcuts, ...), the accent ring follows D-pad / controller focus and every
 * tile plays the UI click. The tiles open exactly the fragments the drawer menu opens.
 *
 * RC10: compact "tablet" density (4-6 columns computed from the width, short tiles, 3 columns
 * in portrait). RC11: rows are plain LinearLayouts with weighted children - GridLayout with
 * weighted specs inside a ScrollView measured its cells to zero and the home came up blank.
 */
public class TvHomeFragment extends Fragment {
    private static final class Tile {
        final int labelRes;
        final int iconRes;
        final int menuId;
        Tile(int labelRes, int iconRes, int menuId) {
            this.labelRes = labelRes;
            this.iconRes = iconRes;
            this.menuId = menuId;
        }
    }

    private static final Tile[] TILES = {
            new Tile(R.string.shortcuts, R.drawable.icon_shortcut, R.id.main_menu_shortcuts),
            new Tile(R.string.containers, R.drawable.icon_container, R.id.main_menu_containers),
            new Tile(R.string.steam_store, R.drawable.ic_steam_custom, R.id.main_menu_steam),
            new Tile(R.string.input_controls, R.drawable.icon_input_controls, R.id.main_menu_input_controls),
            new Tile(R.string.contents, R.drawable.ic_package_install, R.id.main_menu_contents),
            new Tile(R.string.tv_home_community, R.drawable.ic_community_configs, R.id.main_menu_community_configs),
            new Tile(R.string.file_manager, R.drawable.icon_menu_file_manager, R.id.main_menu_file_manager),
            new Tile(R.string.manage_graphics_drivers, R.drawable.ic_graphics_management, R.id.main_menu_manage_graphics_drivers),
            new Tile(R.string.adrenotools_gpu_drivers, R.drawable.ic_graphics_enhancements, R.id.main_menu_adrenotools_gpu_drivers),
            new Tile(R.string.settings, R.drawable.icon_settings, R.id.main_menu_settings),
            new Tile(R.string.about, R.drawable.icon_about, R.id.main_menu_about),
    };

    private int themeColor(int attr, int fallback) {
        TypedValue value = new TypedValue();
        return requireContext().getTheme().resolveAttribute(attr, value, true) ? value.data : fallback;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.tv_home_fragment, container, false);
        LinearLayout rows = view.findViewById(R.id.LLHome);
        if (rows == null) return view;

        boolean portrait = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT;
        int widthPx = getResources().getDisplayMetrics().widthPixels;
        float density = getResources().getDisplayMetrics().density;
        int widthDp = (int) (widthPx / density);
        // Tablet-like overview: as many columns as fit at ~130dp per tile (4..6) so the whole
        // grid is visible in landscape; 3 columns in portrait.
        int columns = portrait ? 3 : Math.max(4, Math.min(6, widthDp / 130));
        int tileHeight = (int) ((portrait ? 120 : 92) * density);
        int iconSize = (int) ((portrait ? 48 : 36) * density);

        // Colours: the accent for icons and focus, the theme's primary text for labels - never a
        // hard-coded colour that can vanish on a dark or light theme.
        int accent = ThemeManager.getAccentColor(requireContext());
        if (Color.luminance(accent) < 0.08f) accent = 0xFF4FC3F7; // unreadable on a dark theme
        int textColor = themeColor(android.R.attr.textColorPrimary, 0xFFEEEEEE);

        TextView title = view.findViewById(R.id.TVHomeTitle);
        if (title != null) title.setTextColor(accent);
        TextView subtitle = view.findViewById(R.id.TVHomeSubtitle);
        if (subtitle != null) subtitle.setVisibility(View.GONE);

        LinearLayout row = null;
        for (int i = 0; i < TILES.length; i++) {
            if (i % columns == 0) {
                row = new LinearLayout(requireContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                rows.addView(row);
            }
            row.addView(buildTile(TILES[i], tileHeight, iconSize, accent, textColor, i));
        }
        return view;
    }

    private LinearLayout buildTile(Tile tile, int tileHeight, int iconSize, int accent, int textColor, int index) {
        float density = getResources().getDisplayMetrics().density;
        LinearLayout item = new LinearLayout(requireContext());
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setBackgroundResource(R.drawable.tv_tile_bg);
        item.setClickable(true);
        item.setFocusable(true);
        item.setFocusableInTouchMode(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, tileHeight, 1f);
        int margin = (int) (4 * density);
        lp.setMargins(margin, margin, margin, margin);
        item.setLayoutParams(lp);
        item.setContentDescription(getString(tile.labelRes));

        ImageView icon = new ImageView(requireContext());
        icon.setImageResource(tile.iconRes);
        icon.setImageTintList(ColorStateList.valueOf(accent));
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconLp.gravity = Gravity.CENTER_HORIZONTAL;
        icon.setLayoutParams(iconLp);
        item.addView(icon);

        TextView label = new TextView(requireContext());
        label.setText(tile.labelRes);
        label.setTextSize(13);
        label.setTextColor(textColor);
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = (int) (6 * density);
        label.setLayoutParams(labelLp);
        item.addView(label);

        // The first tile takes focus on a D-pad so the ring is visible right away.
        if (index == 0) item.post(() -> { if (item.isAttachedToWindow()) item.requestFocus(); });
        item.setOnClickListener(v -> {
            UiSounds.click(v.getContext());
            open(tile);
        });
        return item;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        if (getActivity() instanceof AppCompatActivity) {
            ((AppCompatActivity) getActivity()).getSupportActionBar().setTitle(R.string.app_name);
        }
    }

    private void open(Tile tile) {
        AppCompatActivity activity = (AppCompatActivity) getActivity();
        if (!(activity instanceof MainActivity)) return;
        View nav = activity.findViewById(R.id.NavigationView);
        if (nav instanceof NavigationView) {
            Menu menu = ((NavigationView) nav).getMenu();
            MenuItem item = menu.findItem(tile.menuId);
            if (item != null) {
                ((MainActivity) activity).onNavigationItemSelected(item);
                return;
            }
        }
        AppUtils.showToast(activity, getString(R.string.tv_home_unavailable));
    }
}
