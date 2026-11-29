package com.winlator.cmod;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Html;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.core.AppUtils;
import com.winlator.cmod.contents.CustomWrapperManager;
import com.winlator.cmod.core.FileUtils;
import com.winlator.cmod.core.PreloaderDialog;
import com.winlator.cmod.core.StreamUtils;
import com.winlator.cmod.core.TarCompressorUtils;

import java.io.File;
import java.io.IOException;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

public class ManageGraphicsDriversFragment extends Fragment {
    private String selectedDriverFile;
    private static final int CUSTOM_WRAPPER_REQUEST_CODE = 7302;
    private String pendingCustomWrapperName;
    private String pendingCustomWrapperReplaceId;
    private RecyclerView recyclerView;
    private final List<DriverInfo> driverList = new ArrayList<>();

    private static class DriverInfo {
        final String fileName;
        String customId = null;
        String customName = null;
        String version = "Unknown";
        String notes = "";
        boolean hasInfo = false;
        boolean isUpdated = false;

        public DriverInfo(String fileName) {
            this.fileName = fileName;
        }
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setHasOptionsMenu(true);
    }

    @Override
    public void onCreateOptionsMenu(@NonNull Menu menu, @NonNull MenuInflater inflater) {
        MenuItem resetAllItem = menu.add(Menu.NONE, 1, Menu.NONE, R.string.reset_all);
        resetAllItem.setIcon(R.drawable.ic_reset_all);
        resetAllItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);

        MenuItem installWrapper = menu.add(Menu.NONE, 2, Menu.NONE, "安装自定义 Wrapper");
        installWrapper.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == 1) {
            ContentDialog.confirm(getContext(), R.string.reset_all_drivers_confirm, () -> {
                File internalDriversDir = new File(getContext().getFilesDir(), "graphics_driver");
                if (internalDriversDir.exists()) {
                    FileUtils.delete(internalDriversDir);
                    AppUtils.showToast(getContext(), R.string.driver_reset_success);
                    loadDrivers();
                }
            });
            return true;
        }
        if (item.getItemId() == 2) {
            promptForWrapperName(null);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ((AppCompatActivity) getActivity()).getSupportActionBar().setTitle(R.string.manage_graphics_drivers);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.manage_graphics_drivers_fragment, container, false);

        TextView tvDescription = view.findViewById(R.id.TVDescription);
        if (tvDescription != null) {
            String desc = "Manage and update internal graphics driver components. <b>Updated files</b> are stored in internal storage and <b>prioritized</b> over bundled versions.";
            tvDescription.setText(Html.fromHtml(desc, Html.FROM_HTML_MODE_LEGACY));
        }

        recyclerView = view.findViewById(R.id.RecyclerView);
        recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));

        ThemeManager.applyThemeToView(view, getContext());

        loadDrivers();

        return view;
    }

    private void loadDrivers() {
        final Activity activity = getActivity();
        if (activity == null) return;

        final PreloaderDialog preloaderDialog = new PreloaderDialog(activity);
        preloaderDialog.showOnUiThread(R.string.loading);

        new Thread(() -> {
            driverList.clear();
            for (String wrapper : com.winlator.cmod.container.Container.WRAPPER_DRIVERS) {
                // panvk+wrapper is not a standalone archive: it deploys wrapper.tzst
                // and overlays wrapper-panvk.tzst, so there is nothing to manage here.
                if (wrapper.equals("panvk+wrapper")) continue;
                driverList.add(new DriverInfo(wrapper + ".tzst"));
            }
            driverList.add(new DriverInfo("panvk-26.3.1.tzst"));
            driverList.add(new DriverInfo("leegao_bcn.tzst"));
            driverList.add(new DriverInfo("leegao_bcn_legacy.tzst"));
            driverList.add(new DriverInfo("gladio-1.1.tzst"));
            driverList.add(new DriverInfo("extra_libs.tzst"));

            // User-installed wrapper packages (libvulkan_wrapper.so in a .tzst).
            android.content.Context listCtx = getContext();
            if (listCtx != null) {
                for (CustomWrapperManager.Entry e : CustomWrapperManager.list(listCtx)) {
                    DriverInfo di = new DriverInfo("custom:" + e.id);
                    di.customId = e.id;
                    di.customName = e.name;
                    di.version = e.version.isEmpty() ? "custom" : e.version;
                    di.notes = e.notes;
                    di.hasInfo = true;
                    di.isUpdated = true;
                    driverList.add(di);
                }
            }

            android.content.Context context = getContext();
            if (context != null) {
                for (DriverInfo info : driverList) {
                    fetchDriverInfo(context, info);
                }
            }

            activity.runOnUiThread(() -> {
                preloaderDialog.closeOnUiThread();
                if (isAdded()) {
                    recyclerView.setAdapter(new DriverAdapter(driverList));
                }
            });
        }).start();
    }

    private void fetchDriverInfo(android.content.Context context, DriverInfo info) {
        if (info.customId != null) return;
        File internalFile = new File(context.getFilesDir(), "graphics_driver/" + info.fileName);
        info.isUpdated = internalFile.exists();
        
        String content;
        if (info.isUpdated) {
            content = TarCompressorUtils.readTextFile(TarCompressorUtils.Type.ZSTD, internalFile, "version.txt");
        } else {
            content = TarCompressorUtils.readTextFile(TarCompressorUtils.Type.ZSTD, context, "graphics_driver/" + info.fileName, "version.txt");
        }

        if (content != null) {
            info.hasInfo = true;
            String[] lines = content.split("\n");
            boolean parsingNotes = false;
            StringBuilder notesBuilder = new StringBuilder();

            for (String line : lines) {
                String trimmedLine = line.trim();
                String lowerLine = trimmedLine.toLowerCase();
                if (lowerLine.startsWith("version:")) {
                    info.version = trimmedLine.substring(8).trim();
                } else if (lowerLine.startsWith("notes:")) {
                    parsingNotes = true;
                    notesBuilder.append(trimmedLine.substring(6).trim());
                } else if (parsingNotes) {
                    if (notesBuilder.length() > 0) notesBuilder.append("\n");
                    notesBuilder.append(trimmedLine);
                }
            }
            info.notes = notesBuilder.toString().trim();
        } else {
            // The Vulkan wrappers restored from the 1.1 release carry no version.txt.
            switch (info.fileName) {
                case "wrapper-1.1.tzst":
                    info.version = "1.1 release";
                    info.notes = "The main Vulkan wrapper shipped with Winlator Mali 1.1.";
                    break;
                case "wrapper-v2.tzst":
                    info.version = "v2 (1.1 release)";
                    info.notes = "The v2 build of the Vulkan wrapper from Winlator Mali 1.1.";
                    break;
                case "wrapper-leegao.tzst":
                    info.version = "leegao (1.1 release)";
                    info.notes = "leegao's Vulkan wrapper, as shipped with Winlator Mali 1.1.";
                    break;
                case "wrapper-gamenative.tzst":
                    info.version = "GameNative (1.1 release)";
                    info.notes = "GameNative's lightweight Vulkan wrapper, as shipped with Winlator Mali 1.1.";
                    break;
            }
        }
    }

    private class DriverAdapter extends RecyclerView.Adapter<DriverAdapter.ViewHolder> {
        private final List<DriverInfo> data;

        public DriverAdapter(List<DriverInfo> data) {
            this.data = data;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.manage_graphics_drivers_list_item, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            DriverInfo info = data.get(position);
            holder.tvName.setText(info.customName != null ? info.customName : info.fileName.replace(".tzst", ""));
            
            android.content.Context ctx = holder.itemView.getContext();
            ThemeManager.applyThemeToView(holder.itemView, ctx);

            String statusStr;
            if (info.isUpdated) {
                int accentColor = ThemeManager.getAccentColor(ctx);
                statusStr = "<font color='" + String.format("#%06X", (0xFFFFFF & accentColor)) + "'><b>" + getString(R.string.updated) + "</b></font>";
            } else {
                statusStr = getString(R.string.bundled);
            }
            holder.tvVersion.setText(Html.fromHtml(getString(R.string.version) + ": " + info.version + " (" + statusStr + ")", Html.FROM_HTML_MODE_LEGACY));

            holder.btInfo.setOnClickListener(v -> {
                String details = "<b>File:</b> " + info.fileName + "<br/>" +
                                 "<b>Version:</b> " + info.version + "<br/><br/>" +
                                 "<b>Notes:</b><br/>" + (info.notes.isEmpty() ? getString(R.string.no_notes_available) : info.notes.replace("\n", "<br/>"));
                
                ContentDialog dialog = new ContentDialog(getContext());
                dialog.setTitle(R.string.driver_details);
                dialog.setIcon(R.drawable.ic_driver_info);
                dialog.setMessage(details);
                dialog.getContentView().setMinimumWidth(AppUtils.getPreferredDialogWidth(getContext()));
                dialog.findViewById(R.id.BTCancel).setVisibility(View.GONE);
                dialog.show();
            });

            holder.btUpdate.setOnClickListener(v -> {
                if (info.customId != null) {
                    promptForWrapperName(info.customId);
                    return;
                }
                String message = getString(R.string.update_driver_initial_confirm, info.fileName);
                ContentDialog.confirm(getContext(), message, () -> {
                    selectedDriverFile = info.fileName;
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                    getActivity().startActivityFromFragment(ManageGraphicsDriversFragment.this, intent, MainActivity.OPEN_FILE_REQUEST_CODE);
                });
            });

            holder.btRemove.setVisibility(info.isUpdated ? View.VISIBLE : View.GONE);
            holder.btRemove.setOnClickListener(v -> {
                if (info.customId != null) {
                    ContentDialog.confirm(getContext(), "删除自定义 Wrapper \"" + info.customName + "\"？", () -> {
                        CustomWrapperManager.remove(getContext(), info.customId);
                        AppUtils.showToast(getContext(), "自定义 Wrapper 已删除");
                        loadDrivers();
                    });
                    return;
                }
                ContentDialog.confirm(getContext(), R.string.reset_driver_confirm, () -> {
                    File file = new File(getContext().getFilesDir(), "graphics_driver/" + info.fileName);
                    if (file.exists() && file.delete()) {
                        AppUtils.showToast(getContext(), R.string.driver_reset_success);
                        loadDrivers();
                    }
                });
            });
        }

        @Override
        public int getItemCount() {
            return data.size();
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            final TextView tvName, tvVersion;
            final ImageButton btInfo, btUpdate, btRemove;
            final ImageView ivIcon;

            ViewHolder(View view) {
                super(view);
                tvName = view.findViewById(R.id.TVName);
                tvVersion = view.findViewById(R.id.TVVersion);
                btInfo = view.findViewById(R.id.BTInfo);
                btUpdate = view.findViewById(R.id.BTUpdate);
                btRemove = view.findViewById(R.id.BTRemove);
                ivIcon = view.findViewById(R.id.IVIcon);
            }
        }
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        if (requestCode == CUSTOM_WRAPPER_REQUEST_CODE) {
            if (resultCode != Activity.RESULT_OK || data == null) return;
            Uri uri = data.getData();
            if (uri == null) return;
            final String name = pendingCustomWrapperName;
            final String replaceId = pendingCustomWrapperReplaceId;
            pendingCustomWrapperName = null;
            pendingCustomWrapperReplaceId = null;
            final PreloaderDialog preloaderDialog = new PreloaderDialog(getActivity());
            preloaderDialog.showOnUiThread(R.string.updating_system_files);
            final android.content.Context ctx = getContext();
            new Thread(() -> {
                CustomWrapperManager.Entry entry = CustomWrapperManager.install(ctx, uri, name);
                if (entry != null && replaceId != null) CustomWrapperManager.remove(ctx, replaceId);
                if (getActivity() == null) return;
                getActivity().runOnUiThread(() -> {
                    preloaderDialog.closeOnUiThread();
                    AppUtils.showToast(getContext(), entry != null
                            ? "已安装 " + entry.name + "，可在容器设置 → 显卡驱动中选择 Wrapper (" + entry.name + ")"
                            : "无效：需为 .tzst/.zip（含 libvulkan_wrapper.so）或直接的 .so");
                    loadDrivers();
                });
            }).start();
            return;
        }
        if (requestCode == MainActivity.OPEN_FILE_REQUEST_CODE && resultCode == Activity.RESULT_OK && data != null) {
            Uri uri = data.getData();
            String fileName = FileUtils.getUriFileName(getContext(), uri);
            // The picked archive is copied as-is onto the selected slot; it is unpacked into the
            // rootfs on every container start (XServerDisplayActivity.deployDriverPackage).
            String message = fileName != null && !fileName.equals(selectedDriverFile)
                    ? getString(R.string.update_driver_confirm_anyname, fileName, selectedDriverFile)
                    : getString(R.string.update_driver_confirm, selectedDriverFile);
            ContentDialog.confirm(getContext(), message, () -> updateDriver(uri));
        }
    }

    private void promptForWrapperName(@Nullable String replaceId) {
        android.widget.EditText et = new android.widget.EditText(getContext());
        et.setHint("名称（显示在显卡驱动列表）");
        if (replaceId != null) {
            CustomWrapperManager.Entry e = CustomWrapperManager.findById(getContext(), replaceId);
            if (e != null) et.setText(e.name);
        }
        new android.app.AlertDialog.Builder(getContext())
                .setTitle(replaceId == null ? "安装自定义 Wrapper" : "替换自定义 Wrapper")
                .setMessage("选择 .tzst / .zip / .so（需包含或本身为 libvulkan_wrapper.so）")
                .setView(et)
                .setPositiveButton("选择文件", (d, w) -> {
                    String name = et.getText().toString().trim();
                    if (name.isEmpty()) {
                        AppUtils.showToast(getContext(), "请输入名称");
                        return;
                    }
                    pendingCustomWrapperName = name;
                    pendingCustomWrapperReplaceId = replaceId;
                    Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("*/*");
                    getActivity().startActivityFromFragment(ManageGraphicsDriversFragment.this, intent, CUSTOM_WRAPPER_REQUEST_CODE);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void updateDriver(Uri uri) {
        final PreloaderDialog preloaderDialog = new PreloaderDialog(getActivity());
        preloaderDialog.showOnUiThread(R.string.updating_system_files);
        final android.content.Context ctx = getContext();
        final String slot = selectedDriverFile;

        new Thread(() -> {
            String error = null;
            long size = 0;
            try {
                File driversDir = new File(ctx.getFilesDir(), "graphics_driver");
                if (!driversDir.isDirectory() && !driversDir.mkdirs()) throw new IOException("cannot create graphics_driver");
                File dest = new File(driversDir, slot);
                File tmp = new File(driversDir, slot + ".tmp");
                try (InputStream in = ctx.getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(tmp)) {
                    if (in == null) throw new IOException("cannot open the selected file");
                    byte[] buf = new byte[1 << 16];
                    for (int r; (r = in.read(buf)) > 0; ) { out.write(buf, 0, r); size += r; }
                    out.flush();
                }
                if (size < 8) throw new IOException("file is empty");
                if (dest.exists() && !dest.delete()) throw new IOException("cannot replace " + slot);
                if (!tmp.renameTo(dest)) throw new IOException("cannot move onto " + slot);
            } catch (Exception e) {
                error = e.getMessage();
            }
            final String err = error;
            final long bytes = size;
            if (getActivity() == null) return;
            getActivity().runOnUiThread(() -> {
                preloaderDialog.closeOnUiThread();
                if (err == null) {
                    AppUtils.showToast(getContext(), "已安装 " + slot + " (" + bytes / 1024 + " KB)，进入容器时解压生效");
                } else {
                    AppUtils.showToast(getContext(), getString(R.string.driver_update_failed) + " " + err);
                }
                loadDrivers();
            });
        }).start();
    }

}
