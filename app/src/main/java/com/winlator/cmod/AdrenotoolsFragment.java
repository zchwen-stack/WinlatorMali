package com.winlator.cmod;

import android.app.Activity;
import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import com.winlator.cmod.R;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.winlator.cmod.contentdialog.ContentDialog;
import com.winlator.cmod.contents.AdrenotoolsManager;
import com.winlator.cmod.contents.Downloader;
import com.winlator.cmod.contents.PanvkReleaseManager;
import com.winlator.cmod.contents.PanvkReleaseManager.ReleaseAsset;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Adrenotools driver manager. Besides importing a local .zip, this build can browse PanVK driver
 * releases on GitHub, download one with SHA-256 verification and import it in the background
 * (ported from WinlatorMaliPlus, strings localised).
 */
public class AdrenotoolsFragment extends Fragment {

    private AdrenotoolsManager adrenotoolsManager;
    private RecyclerView recyclerView;
    private TextView tvEmpty;
    private Button btDownloadPanVK;
    private ProgressDialog panvkProgressDialog;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService panvkExecutor = Executors.newSingleThreadExecutor();

    /** The last fetched release list, kept so the author dialog can pop back to the author list. */
    private List<ReleaseAsset> panvkReleases;

    private void updateEmptyState() {
        if (tvEmpty == null || recyclerView.getAdapter() == null) return;
        tvEmpty.setVisibility(recyclerView.getAdapter().getItemCount() == 0 ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        this.adrenotoolsManager = new AdrenotoolsManager(getActivity());
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        ViewGroup layout = (ViewGroup) inflater.inflate(R.layout.adrenotools_fragment, container, false);
        recyclerView = layout.findViewById(R.id.RecyclerView);
        tvEmpty = layout.findViewById(R.id.TVEmpty);
        recyclerView.setLayoutManager(new LinearLayoutManager(recyclerView.getContext()));
        recyclerView.addItemDecoration(new DividerItemDecoration(recyclerView.getContext(), DividerItemDecoration.VERTICAL));
        recyclerView.setAdapter(new DriversAdapter(adrenotoolsManager.enumarateInstalledDrivers()));
        updateEmptyState();
        View btInstallDriver = layout.findViewById(R.id.BTInstallDriver);
        btInstallDriver.setOnClickListener((v) -> {
            ContentDialog.confirm(getContext(),
                    getString(R.string.install_drivers_message) + " " + getString(R.string.install_drivers_warning),
                    () -> {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("*/*");
                        getActivity().startActivityFromFragment(this, intent, MainActivity.OPEN_FILE_REQUEST_CODE);
                    });
        });
        btDownloadPanVK = layout.findViewById(R.id.BTDownloadPanVK);
        btDownloadPanVK.setOnClickListener(v -> fetchPanvkReleases());
        // Long press: import an author's GitHub repository (owner/repo) so its builds show up in
        // the same release list as the bundled authors.
        btDownloadPanVK.setOnLongClickListener(v -> {
            showRepositoryDialog();
            return true;
        });
        return layout;
    }

    @Override
    public void onViewCreated(View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        ThemeManager.applyThemeToView(view, getContext());
        ((AppCompatActivity) getActivity()).getSupportActionBar().setTitle(R.string.adrenotools_gpu_drivers);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == MainActivity.OPEN_FILE_REQUEST_CODE && resultCode == Activity.RESULT_OK
                && data != null && data.getData() != null) {
            Uri uri = data.getData();
            String driver = adrenotoolsManager.installDriver(uri);
            if (!driver.isEmpty()) {
                ((DriversAdapter) recyclerView.getAdapter()).addItem(driver);
                com.winlator.cmod.core.AppUtils.showToast(getContext(), "已安装驱动：" + driver);
            } else {
                // Never fail silently: an imported package that is not shown is exactly what
                // "installed but the driver is missing from the list" looked like.
                String reason = adrenotoolsManager.getLastInstallError();
                com.winlator.cmod.core.AppUtils.showToast(getContext(),
                        "驱动安装失败：" + (reason == null || reason.isEmpty() ? "无法读取所选文件" : reason));
            }
        }
    }

    // ---- PanVK release download -------------------------------------------------

    /**
     * Import an author's GitHub repository (owner/repo or the full URL) so its releases are listed
     * with the bundled authors. The entry is stored locally and survives restarts; the neutral
     * button removes one again.
     */
    private void showRepositoryDialog() {
        if (getContext() == null) return;
        final android.content.Context context = requireContext();
        final java.util.List<String> custom = PanvkReleaseManager.customRepositorySlugs(context);

        final android.widget.EditText input = new android.widget.EditText(context);
        input.setHint("owner/repo  或  https://github.com/owner/repo");
        input.setSingleLine(true);
        int pad = (int)(16 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad, pad, pad);

        StringBuilder message = new StringBuilder("导入后，该作者的全部 PanVK 驱动会与内置作者一起显示。");
        if (!custom.isEmpty()) message.append("\n已导入：").append(android.text.TextUtils.join("、", custom));

        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(context)
                .setTitle("导入 PanVK 作者仓库")
                .setMessage(message)
                .setView(input)
                .setPositiveButton("导入", (dialog, which) -> {
                    if (PanvkReleaseManager.importRepository(context, input.getText().toString())) {
                        fetchPanvkReleases();
                    }
                    else {
                        ContentDialog.alert(context, "无法识别该仓库：请输入 owner/repo 形式，且不要重复导入。", null);
                    }
                })
                .setNegativeButton("取消", null);
        if (!custom.isEmpty()) {
            builder.setNeutralButton("移除", (dialog, which) -> {
                new android.app.AlertDialog.Builder(context)
                        .setTitle("移除已导入的仓库")
                        .setItems(custom.toArray(new String[0]), (d, index) -> {
                            PanvkReleaseManager.removeRepository(context, custom.get(index));
                            fetchPanvkReleases();
                        })
                        .setNegativeButton("取消", null)
                        .show();
            });
        }
        builder.show();
    }

    private void fetchPanvkReleases() {
        if (getContext() == null || btDownloadPanVK == null) return;
        final Context appContext = requireContext().getApplicationContext();
        btDownloadPanVK.setEnabled(false);
        ProgressDialog progress = new ProgressDialog(requireContext());
        progress.setMessage(getString(R.string.panvk_fetching_releases));
        progress.setIndeterminate(true);
        progress.setCancelable(false);
        progress.show();
        panvkProgressDialog = progress;
        panvkExecutor.execute(() -> {
            List<ReleaseAsset> releases = null;
            IOException failure = null;
            try {
                releases = PanvkReleaseManager.fetchReleases(appContext);
            } catch (IOException e) {
                failure = e;
            }
            List<ReleaseAsset> result = releases;
            IOException error = failure;
            mainHandler.post(() -> {
                if (progress.isShowing()) progress.dismiss();
                if (panvkProgressDialog == progress) panvkProgressDialog = null;
                if (btDownloadPanVK != null) btDownloadPanVK.setEnabled(true);
                if (!isAdded() || getContext() == null) return;
                if (error != null) {
                    ContentDialog.alert(requireContext(),
                            "无法从 GitHub 获取 PanVK 驱动列表：" + error.getMessage(), null);
                } else if (result == null || result.isEmpty()) {
                    ContentDialog.alert(requireContext(), R.string.panvk_no_releases, null);
                } else {
                    showPanvkReleases(result);
                }
            });
        });
    }

    private void showPanvkReleases(List<ReleaseAsset> releases) {
        panvkReleases = releases;
        showPanvkAuthors(releases);
    }

    /** Builds the shared PanVK dialog shell: title bar, list, one neutral button. */
    private android.app.Dialog createPanvkDialog(android.content.Context context) {
        final android.app.Dialog dialog = new android.app.Dialog(context);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_panvk_releases);
        dialog.show();
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(ThemeManager.createThemedSurfaceDrawable(context, 16f));
            int width = (int) (context.getResources().getDisplayMetrics().widthPixels * 0.94f);
            window.setLayout(width, android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        }
        return dialog;
    }

    /** Level 1: one row per author. Tapping a row opens that author's repositories. */
    private void showPanvkAuthors(List<ReleaseAsset> releases) {
        android.content.Context context = requireContext();
        List<PanvkReleaseManager.AuthorGroup> groups = PanvkReleaseManager.groupByAuthor(releases);

        final android.app.Dialog dialog = createPanvkDialog(context);
        TextView title = dialog.findViewById(R.id.TVPanvkDialogTitle);
        title.setText(R.string.panvk_choose_author);

        RecyclerView list = dialog.findViewById(R.id.RVPanvkReleases);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setAdapter(new PanvkAuthorAdapter(groups, group -> {
            dialog.dismiss();
            showPanvkAuthorReleases(group);
        }));

        Button cancel = dialog.findViewById(R.id.BTCancelPanvk);
        cancel.setText(R.string.cancel);
        cancel.setOnClickListener(v -> dialog.dismiss());
    }

    /** Level 2: the picked author's repositories, each section listing its releases newest first. */
    private void showPanvkAuthorReleases(PanvkReleaseManager.AuthorGroup group) {
        android.content.Context context = requireContext();
        List<PanvkReleaseManager.RepositoryGroup> repositories = group.repositoryGroups();

        final android.app.Dialog dialog = createPanvkDialog(context);
        TextView title = dialog.findViewById(R.id.TVPanvkDialogTitle);
        title.setText(getString(R.string.panvk_author_repositories, group.owner,
                repositories.size(), group.releases.size()));

        RecyclerView list = dialog.findViewById(R.id.RVPanvkReleases);
        list.setLayoutManager(new LinearLayoutManager(context));
        list.setAdapter(new PanvkRepoAdapter(repositories, release -> {
            dialog.dismiss();
            confirmPanvkDownload(release);
        }));

        Button back = dialog.findViewById(R.id.BTCancelPanvk);
        back.setText(R.string.panvk_back_to_authors);
        back.setOnClickListener(v -> {
            dialog.dismiss();
            if (panvkReleases != null) showPanvkAuthors(panvkReleases);
        });
    }

    private interface OnReleaseClickListener {
        void onRelease(ReleaseAsset release);
    }

    private interface OnAuthorClickListener {
        void onAuthor(PanvkReleaseManager.AuthorGroup group);
    }

    /** Author list: one clickable card per GitHub owner. */
    private static final class PanvkAuthorAdapter extends RecyclerView.Adapter<AuthorHolder> {
        private final List<PanvkReleaseManager.AuthorGroup> groups;
        private final OnAuthorClickListener listener;

        PanvkAuthorAdapter(List<PanvkReleaseManager.AuthorGroup> groups, OnAuthorClickListener listener) {
            this.groups = groups;
            this.listener = listener;
        }

        @Override
        public AuthorHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            return new AuthorHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.panvk_author_list_item, parent, false));
        }

        @Override
        public void onBindViewHolder(AuthorHolder holder, int position) {
            PanvkReleaseManager.AuthorGroup group = groups.get(position);
            holder.name.setText("@" + group.owner);
            String latest = group.latestPublishedAt();
            if (latest.length() >= 10) latest = latest.substring(0, 10);
            StringBuilder meta = new StringBuilder(String.format(Locale.ROOT,
                    "最新发布 %1$s · %2$d 个驱动", latest, group.releases.size()));
            if (group.deviceSupport != null && !group.deviceSupport.isEmpty()) {
                meta.append('\n').append(group.deviceSupport);
            }
            holder.meta.setText(meta.toString());

            StringBuilder repositories = new StringBuilder();
            for (PanvkReleaseManager.RepositoryGroup repository : group.repositoryGroups()) {
                if (repositories.length() > 0) repositories.append(" · ");
                repositories.append(repository.repository);
            }
            holder.repositories.setText(repositories);
            holder.itemView.setOnClickListener(v -> listener.onAuthor(group));
        }

        @Override
        public int getItemCount() {
            return groups.size();
        }
    }

    private static final class RepoRow {
        final PanvkReleaseManager.RepositoryGroup group;
        final ReleaseAsset release;

        private RepoRow(PanvkReleaseManager.RepositoryGroup group, ReleaseAsset release) {
            this.group = group;
            this.release = release;
        }
    }

    /** One section header per repository; that repository's drives follow, newest first. */
    private class PanvkRepoAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_HEADER = 0;
        private static final int TYPE_RELEASE = 1;

        private final ArrayList<RepoRow> rows = new ArrayList<>();
        private final OnReleaseClickListener listener;

        PanvkRepoAdapter(List<PanvkReleaseManager.RepositoryGroup> groups, OnReleaseClickListener listener) {
            this.listener = listener;
            for (PanvkReleaseManager.RepositoryGroup group : groups) {
                rows.add(new RepoRow(group, null));
                for (ReleaseAsset release : group.releases) {
                    rows.add(new RepoRow(group, release));
                }
            }
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).release == null ? TYPE_HEADER : TYPE_RELEASE;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_HEADER) {
                return new RepoHeaderHolder(inflater.inflate(R.layout.panvk_repository_header, parent, false));
            }
            return new ReleaseHolder(inflater.inflate(R.layout.panvk_release_list_item, parent, false));
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            RepoRow row = rows.get(position);
            if (holder instanceof RepoHeaderHolder) {
                RepoHeaderHolder header = (RepoHeaderHolder) holder;
                PanvkReleaseManager.RepositoryGroup group = row.group;
                header.name.setText(group.repository);
                String latest = group.latestPublishedAt();
                if (latest.length() >= 10) latest = latest.substring(0, 10);
                StringBuilder meta = new StringBuilder(String.format(Locale.ROOT,
                        "最新发布 %1$s · %2$d 个驱动", latest, group.releases.size()));
                if (group.deviceSupport != null && !group.deviceSupport.isEmpty()) {
                    meta.append('\n').append(group.deviceSupport);
                }
                header.meta.setText(meta.toString());
            } else {
                ReleaseHolder releaseHolder = (ReleaseHolder) holder;
                ReleaseAsset release = row.release;
                releaseHolder.author.setText(release.repository);
                releaseHolder.name.setText(release.fileName);
                String published = release.publishedAt.length() >= 10
                        ? release.publishedAt.substring(0, 10) : release.publishedAt;
                String releaseType = release.prerelease ? "预览版" : "正式版";
                releaseHolder.details.setText(String.format(Locale.ROOT,
                        "• %1$s\n%2$s · %3$s · %4$s · %5$s · 已测试：%6$s",
                        release.description, release.tag, releaseType, published,
                        Downloader.formatFileSize(release.size), release.deviceSupport));
                releaseHolder.itemView.setOnClickListener(v -> listener.onRelease(release));
            }
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }
    }

    private static final class AuthorHolder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView meta;
        final TextView repositories;

        AuthorHolder(View view) {
            super(view);
            name = view.findViewById(R.id.TVAuthorName);
            meta = view.findViewById(R.id.TVAuthorMeta);
            repositories = view.findViewById(R.id.TVAuthorRepositories);
        }
    }

    private static final class RepoHeaderHolder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView meta;

        RepoHeaderHolder(View view) {
            super(view);
            name = view.findViewById(R.id.TVRepositoryName);
            meta = view.findViewById(R.id.TVRepositoryMeta);
        }
    }

    private static final class ReleaseHolder extends RecyclerView.ViewHolder {
        final TextView author;
        final TextView name;
        final TextView details;

        ReleaseHolder(View view) {
            super(view);
            author = view.findViewById(R.id.TVReleaseAuthor);
            name = view.findViewById(R.id.TVReleaseName);
            details = view.findViewById(R.id.TVReleaseDetails);
        }
    }

    private void confirmPanvkDownload(ReleaseAsset release) {
        String published = release.publishedAt.length() >= 10
                ? release.publishedAt.substring(0, 10) : release.publishedAt;
        String message = getString(R.string.panvk_download_confirm, release.owner,
                release.repository, release.fileName, published, release.deviceSupport);
        ContentDialog.confirm(requireContext(), message, () -> downloadAndImportPanvk(release));
    }

    private void downloadAndImportPanvk(ReleaseAsset release) {
        if (btDownloadPanVK != null) btDownloadPanVK.setEnabled(false);
        android.content.Context appContext = requireContext().getApplicationContext();
        ProgressDialog progress = new ProgressDialog(requireContext());
        progress.setMessage(getString(R.string.panvk_downloading));
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setIndeterminate(true);
        progress.setCancelable(false);
        progress.show();
        panvkProgressDialog = progress;
        panvkExecutor.execute(() -> {
            String installedDriver = "";
            IOException failure = null;
            File downloaded = null;
            try {
                downloaded = PanvkReleaseManager.download(appContext, release,
                        (current, total) -> mainHandler.post(() -> {
                            if (!progress.isShowing()) return;
                            if (total > 0) {
                                progress.setIndeterminate(false);
                                progress.setMax(100);
                                progress.setProgress((int) (current * 100 / total));
                            }
                        }));
                try (FileInputStream input = new FileInputStream(downloaded)) {
                    installedDriver = adrenotoolsManager.installDriver(input);
                }
                if (installedDriver.isEmpty()) {
                    failure = new IOException("下载的 ZIP 不是有效的 Adrenotools 驱动");
                }
            } catch (IOException e) {
                failure = e;
            } finally {
                if (downloaded != null && downloaded.exists() && !downloaded.delete()) {
                    android.util.Log.w("AdrenotoolsFragment", "无法删除下载的 PanVK ZIP");
                }
            }
            String driver = installedDriver;
            IOException error = failure;
            mainHandler.post(() -> {
                if (progress.isShowing()) progress.dismiss();
                if (panvkProgressDialog == progress) panvkProgressDialog = null;
                if (btDownloadPanVK != null) btDownloadPanVK.setEnabled(true);
                if (!isAdded() || getContext() == null) return;
                if (error != null) {
                    ContentDialog.alert(requireContext(),
                            getString(R.string.panvk_download_failed) + "\n\n" + error.getMessage(), null);
                } else {
                    if (recyclerView != null && recyclerView.getAdapter() instanceof DriversAdapter) {
                        ((DriversAdapter) recyclerView.getAdapter()).addItem(driver);
                    }
                    ContentDialog.alert(requireContext(),
                            getString(R.string.panvk_import_complete, adrenotoolsManager.getDriverName(driver)),
                            null);
                }
            });
        });
    }

    @Override
    public void onDestroy() {
        if (panvkProgressDialog != null && panvkProgressDialog.isShowing()) {
            panvkProgressDialog.dismiss();
        }
        panvkExecutor.shutdownNow();
        super.onDestroy();
    }

    private class DriversAdapter extends RecyclerView.Adapter<DriversAdapter.ViewHolder> {
        private ArrayList<String> driversList;

        public class ViewHolder extends RecyclerView.ViewHolder {
            private TextView tvName;
            private TextView tvVersion;
            private ImageButton btMenu;

            public ViewHolder(View v) {
                super(v);
                tvName = v.findViewById(R.id.TVName);
                tvVersion = v.findViewById(R.id.TVVersion);
                btMenu = v.findViewById(R.id.BTMenu);
            }
        }

        public DriversAdapter(ArrayList<String> driversList) {
            this.driversList = driversList;
        }

        @Override
        public ViewHolder onCreateViewHolder(ViewGroup viewGroup, int viewType) {
            View view = LayoutInflater.from(viewGroup.getContext()).inflate(R.layout.adrenotools_list_item, viewGroup, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(ViewHolder viewHolder, final int position) {
            String driver = driversList.get(position);
            String name = adrenotoolsManager.getDriverName(driver);
            viewHolder.tvName.setText(name);
            viewHolder.tvVersion.setText(adrenotoolsManager.getDriverVersion(driver));
            viewHolder.btMenu.setOnClickListener((v) -> {
                // Looked up at click time: the position captured at bind time is stale after an earlier removal.
                int current = viewHolder.getBindingAdapterPosition();
                if (current == RecyclerView.NO_POSITION) return;
                ContentDialog.confirm(getContext(), "移除驱动「" + name + "」？", () -> removeAtIndex(current));
            });
        }

        public void addItem(String item) {
            driversList.add(item);
            notifyItemInserted(getItemCount() - 1);
            updateEmptyState();
        }

        public void removeAtIndex(int index) {
            if (index < 0 || index >= driversList.size()) return;
            String deletedDriver = driversList.remove(index);
            adrenotoolsManager.removeDriver(deletedDriver);
            notifyItemRemoved(index);
            notifyItemRangeChanged(index, getItemCount());
            updateEmptyState();
        }

        @Override
        public int getItemCount() {
            return driversList.size();
        }
    }
}
