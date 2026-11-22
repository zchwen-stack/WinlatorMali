package com.winlator.cmod.contents;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

public final class PanvkReleaseManager {
    private static final long MAX_DOWNLOAD_SIZE = 100L * 1024 * 1024;
    private static final int RELEASES_PER_PAGE = 100;
    private static final Repository[] REPOSITORIES = {
            new Repository("zenithblue-oss", "panvk-kbase-android",
                    "Poco X6 Pro (Mali-G615); Lenovo Tab TB336FU (G57); Pixel 7/7a (G710); "
                            + "Pixel 8/9 (G715); Galaxy Tab S10 Ultra (G720). Latest RC retested on G615.",
                    "-adrenotools.zip"),
            new Repository("GunaCharanTeja", "panvk-kbase-android",
                    "OPPO CPH2763 — Mali-G615 MC2",
                    "-adrenotools.zip"),
            new Repository("FristOneRR", "FristOneRR-Panvk-Driver",
                    "Poco M6 Pro 4G, Galaxy A15/A17, Realme 10 4G, Infinix Note 50 Pro — Mali-G57 MC2",
                    "panvk-"),
            new Repository("Noysz", "panvk-g99-jm",
                    "Mali-G57 MC2 / Helio G99 (MT6789); experimental FourFectVK test builds",
                    "fourfectvk-g57-"),
            new Repository("faux123", "panvk-faux123-driver-ace",
                    "GameForce Ace — Mali-G610 MC4",
                    "panvk_faux123_"),
            new Repository("faux123", "panvk-faux123-driver-rp4pro",
                    "Retroid Pocket 4 Pro — Mali-G77 MC9",
                    "panvk_faux123_"),
            new Repository("faux123", "panvk-faux123-driver-rg556",
                    "Anbernic RG556 — Unisoc T820, Mali-G57",
                    "panvk_faux123_"),
            new Repository("faux123", "panvk-faux123-driver-pixel7",
                    "Google Pixel 7 — Tensor G2, Mali-G710",
                    "panvk_faux123_")
    };

    public interface ProgressListener {
        void onProgress(long currentBytes, long totalBytes);
    }

    public static final class ReleaseAsset {
        public final String owner;
        public final String repository;
        public final String releaseName;
        public final String tag;
        public final String publishedAt;
        public final String deviceSupport;
        public final String description;
        public final String fileName;
        public final String downloadUrl;
        public final String sha256;
        public final long size;
        public final boolean prerelease;

        private ReleaseAsset(String owner, String repository, String releaseName, String tag,
                             String publishedAt, String deviceSupport, String description, String fileName,
                             String downloadUrl, String sha256, long size, boolean prerelease) {
            this.owner = owner;
            this.repository = repository;
            this.releaseName = releaseName;
            this.tag = tag;
            this.publishedAt = publishedAt;
            this.deviceSupport = deviceSupport;
            this.description = description;
            this.fileName = fileName;
            this.downloadUrl = downloadUrl;
            this.sha256 = sha256;
            this.size = size;
            this.prerelease = prerelease;
        }
    }

    /**
     * One author's releases, newest first. The list dialog shows one header per author and the
     * author's drivers underneath it, so a user looking for "the faux123 builds" does not have to
     * scan an interleaved stream of every repository.
     */
    public static final class AuthorGroup {
        public final String owner;
        public final String deviceSupport;
        public final List<ReleaseAsset> releases;

        private AuthorGroup(String owner, String deviceSupport, List<ReleaseAsset> releases) {
            this.owner = owner;
            this.deviceSupport = deviceSupport;
            this.releases = releases;
        }

        public String latestPublishedAt() {
            return releases.isEmpty() ? "" : releases.get(0).publishedAt;
        }

        public int repositoryCount() {
            LinkedHashSet<String> repositories = new LinkedHashSet<>();
            for (ReleaseAsset release : releases) repositories.add(release.repository);
            return repositories.size();
        }

        /** This author's releases split per repository, freshest repository first. */
        public List<RepositoryGroup> repositoryGroups() {
            return groupByRepository(releases);
        }
    }

    /**
     * One author's releases for a single repository, newest first. The author dialog is entered
     * from the author list and shows these as sections, so an author running several device-
     * specific repositories (faux123 keeps one per handheld) does not interleave them.
     */
    public static final class RepositoryGroup {
        public final String owner;
        public final String repository;
        public final String deviceSupport;
        public final List<ReleaseAsset> releases;

        private RepositoryGroup(String owner, String repository, String deviceSupport,
                                List<ReleaseAsset> releases) {
            this.owner = owner;
            this.repository = repository;
            this.deviceSupport = deviceSupport;
            this.releases = releases;
        }

        public String latestPublishedAt() {
            return releases.isEmpty() ? "" : releases.get(0).publishedAt;
        }
    }

    /** Splits a release list per repository, newest release first, ties by repository name. */
    public static List<RepositoryGroup> groupByRepository(List<ReleaseAsset> releases) {
        LinkedHashMap<String, List<ReleaseAsset>> byRepository = new LinkedHashMap<>();
        if (releases != null) {
            for (ReleaseAsset asset : releases) {
                String key = asset.repository == null ? "" : asset.repository.toLowerCase(Locale.ROOT);
                List<ReleaseAsset> list = byRepository.get(key);
                if (list == null) {
                    list = new ArrayList<>();
                    byRepository.put(key, list);
                }
                list.add(asset);
            }
        }
        ArrayList<RepositoryGroup> groups = new ArrayList<>(byRepository.size());
        for (List<ReleaseAsset> list : byRepository.values()) {
            Collections.sort(list, (left, right) -> {
                int dateOrder = right.publishedAt.compareTo(left.publishedAt);
                return dateOrder != 0 ? dateOrder : left.fileName.compareToIgnoreCase(right.fileName);
            });
            LinkedHashSet<String> support = new LinkedHashSet<>();
            for (ReleaseAsset release : list) {
                if (release.deviceSupport != null && !release.deviceSupport.trim().isEmpty()) {
                    support.add(release.deviceSupport.trim());
                }
            }
            groups.add(new RepositoryGroup(list.get(0).owner, list.get(0).repository,
                    String.join("；", support), new ArrayList<>(list)));
        }
        Collections.sort(groups, (left, right) -> {
            int dateOrder = right.latestPublishedAt().compareTo(left.latestPublishedAt());
            return dateOrder != 0 ? dateOrder : left.repository.compareToIgnoreCase(right.repository);
        });
        return groups;
    }

    /**
     * Groups the flat release list by GitHub owner. Inside a group releases are newest first; groups
     * themselves are ordered by their newest release, so the author with the freshest build is on
     * top. Ties fall back to the owner name for a stable order between refreshes.
     */
    public static List<AuthorGroup> groupByAuthor(List<ReleaseAsset> releases) {
        LinkedHashMap<String, List<ReleaseAsset>> byAuthor = new LinkedHashMap<>();
        if (releases != null) {
            for (ReleaseAsset asset : releases) {
                String key = asset.owner == null ? "" : asset.owner.toLowerCase(Locale.ROOT);
                List<ReleaseAsset> list = byAuthor.get(key);
                if (list == null) {
                    list = new ArrayList<>();
                    byAuthor.put(key, list);
                }
                list.add(asset);
            }
        }
        ArrayList<AuthorGroup> groups = new ArrayList<>(byAuthor.size());
        for (List<ReleaseAsset> list : byAuthor.values()) {
            Collections.sort(list, (left, right) -> {
                int dateOrder = right.publishedAt.compareTo(left.publishedAt);
                if (dateOrder != 0) return dateOrder;
                int repositoryOrder = left.repository.compareToIgnoreCase(right.repository);
                return repositoryOrder != 0 ? repositoryOrder
                        : left.fileName.compareToIgnoreCase(right.fileName);
            });
            LinkedHashSet<String> support = new LinkedHashSet<>();
            for (ReleaseAsset release : list) {
                if (release.deviceSupport != null && !release.deviceSupport.trim().isEmpty()) {
                    support.add(release.deviceSupport.trim());
                }
            }
            groups.add(new AuthorGroup(list.get(0).owner, String.join("；", support),
                    new ArrayList<>(list)));
        }
        Collections.sort(groups, (left, right) -> {
            int dateOrder = right.latestPublishedAt().compareTo(left.latestPublishedAt());
            return dateOrder != 0 ? dateOrder : left.owner.compareToIgnoreCase(right.owner);
        });
        return groups;
    }

    public static final class Repository {
        final String owner;
        final String name;
        final String deviceSupport;
        final String zipFilter;

        Repository(String owner, String name, String deviceSupport, String zipFilter) {
            this.owner = owner;
            this.name = name;
            this.deviceSupport = deviceSupport;
            this.zipFilter = zipFilter;
        }

        boolean accepts(String fileName) {
            String lowerName = fileName.toLowerCase(Locale.ROOT);
            if (!lowerName.endsWith(".zip")) return false;
            return lowerName.startsWith(zipFilter) || lowerName.endsWith(zipFilter);
        }
    }

    private PanvkReleaseManager() {}

    /** Custom repositories the user imported, one "owner/repo" per entry. */
    private static final String PREFS_NAME = "panvk_repositories";
    private static final String KEY_CUSTOM = "custom";

    /**
     * The built-in repositories plus whatever the user imported. A custom entry joins the same
     * list, so its releases are grouped and shown exactly like a bundled author's — the only
     * difference is that any .zip asset is offered, because there is no known naming convention.
     */
    public static List<Repository> repositories(Context context) {
        ArrayList<Repository> list = new ArrayList<>();
        for (Repository repository : REPOSITORIES) list.add(repository);
        for (String slug : customRepositorySlugs(context)) {
            String[] parts = splitSlug(slug);
            if (parts == null) continue;
            boolean known = false;
            for (Repository repository : list) {
                if (repository.owner.equalsIgnoreCase(parts[0])
                        && repository.name.equalsIgnoreCase(parts[1])) {
                    known = true;
                    break;
                }
            }
            if (!known) list.add(new Repository(parts[0], parts[1], "手动导入", ""));
        }
        return list;
    }

    public static List<String> customRepositorySlugs(Context context) {
        android.content.SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return new ArrayList<>(prefs.getStringSet(KEY_CUSTOM, Collections.<String>emptySet()));
    }

    /**
     * Imports an author's repository. Accepts "owner/repo", "github.com/owner/repo" or the full
     * https URL (a trailing ".git" and "/" are dropped). Returns false when the text is not a
     * repository or it is already in the list.
     */
    public static boolean importRepository(Context context, String input) {
        String[] parts = splitSlug(input);
        if (parts == null) return false;
        String slug = parts[0] + "/" + parts[1];
        android.content.SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        LinkedHashSet<String> current =
                new LinkedHashSet<>(prefs.getStringSet(KEY_CUSTOM, Collections.<String>emptySet()));
        if (!current.add(slug)) return false;
        prefs.edit().putStringSet(KEY_CUSTOM, current).apply();
        return true;
    }

    public static void removeRepository(Context context, String slug) {
        android.content.SharedPreferences prefs =
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        LinkedHashSet<String> current =
                new LinkedHashSet<>(prefs.getStringSet(KEY_CUSTOM, Collections.<String>emptySet()));
        if (!current.remove(slug)) return;
        prefs.edit().putStringSet(KEY_CUSTOM, current).apply();
    }

    /** "https://github.com/Owner/Repo.git" -> {"Owner", "Repo"}; null when it is not one. */
    private static String[] splitSlug(String input) {
        if (input == null) return null;
        String text = input.trim();
        int scheme = text.indexOf("://");
        if (scheme >= 0) text = text.substring(scheme + 3);
        if (text.startsWith("www.")) text = text.substring(4);
        if (text.startsWith("github.com/")) text = text.substring("github.com/".length());
        while (text.endsWith("/")) text = text.substring(0, text.length() - 1);
        if (text.endsWith(".git")) text = text.substring(0, text.length() - 4);
        String[] parts = text.split("/");
        if (parts.length != 2) return null;
        // GitHub slugs are letters, digits, '-', '_' and '.'; anything else is a typo or a path.
        if (!parts[0].matches("[A-Za-z0-9._-]+") || !parts[1].matches("[A-Za-z0-9._-]+")) return null;
        return parts;
    }

    public static List<ReleaseAsset> fetchReleases(Context context) throws IOException {
        ArrayList<ReleaseAsset> releases = new ArrayList<>();
        for (Repository repository : repositories(context)) {
            for (int page = 1; ; page++) {
                String endpoint = "https://api.github.com/repos/" + repository.owner + "/"
                        + repository.name + "/releases?per_page=" + RELEASES_PER_PAGE
                        + "&page=" + page;
                JSONArray releaseArray;
                try {
                    releaseArray = new JSONArray(readUrl(endpoint));
                } catch (JSONException e) {
                    throw new IOException("Invalid GitHub releases response for " + repository.owner
                            + "/" + repository.name, e);
                }
                for (int i = 0; i < releaseArray.length(); i++) {
                    JSONObject release = releaseArray.optJSONObject(i);
                    if (release == null || release.optBoolean("draft", false)) continue;
                    JSONArray assets = release.optJSONArray("assets");
                    if (assets == null) continue;
                    for (int assetIndex = 0; assetIndex < assets.length(); assetIndex++) {
                        JSONObject asset = assets.optJSONObject(assetIndex);
                        if (asset == null) continue;
                        String fileName = asset.optString("name", "").trim();
                        long size = asset.optLong("size", 0L);
                        String downloadUrl = asset.optString("browser_download_url", "").trim();
                        if (!repository.accepts(fileName) || size <= 0 || size > MAX_DOWNLOAD_SIZE
                                || !isAllowedAssetUrl(repository, downloadUrl)) continue;
                        String digest = asset.optString("digest", "");
                        String sha256 = digest.startsWith("sha256:")
                                ? digest.substring("sha256:".length()).toLowerCase(Locale.ROOT) : "";
                        releases.add(new ReleaseAsset(repository.owner, repository.name,
                                release.optString("name", release.optString("tag_name", "")),
                                release.optString("tag_name", ""),
                                release.optString("published_at", ""),
                                repository.deviceSupport, summarizeDescription(release.optString("body", "")),
                                fileName, downloadUrl, sha256, size,
                                release.optBoolean("prerelease", false)));
                    }
                }
                if (releaseArray.length() < RELEASES_PER_PAGE) break;
            }
        }
        Collections.sort(releases, (left, right) -> {
            int dateOrder = right.publishedAt.compareTo(left.publishedAt);
            if (dateOrder != 0) return dateOrder;
            int ownerOrder = left.owner.compareToIgnoreCase(right.owner);
            if (ownerOrder != 0) return ownerOrder;
            int repositoryOrder = left.repository.compareToIgnoreCase(right.repository);
            return repositoryOrder != 0 ? repositoryOrder : left.fileName.compareToIgnoreCase(right.fileName);
        });
        return releases;
    }

    private static String summarizeDescription(String body) {
        if (body == null || body.trim().isEmpty()) return "No release description provided.";
        for (String line : body.split("\\r?\\n")) {
            String summary = line.trim();
            if (summary.isEmpty() || summary.startsWith("#") || summary.startsWith("[")) continue;
            summary = summary.replaceAll("\\[([^\\]]+)\\]\\([^)]+\\)", "$1")
                    .replaceAll("[*_`>#]", "")
                    .replaceAll("\\s+", " ")
                    .trim();
            if (!summary.isEmpty()) {
                if (summary.length() > 220) summary = summary.substring(0, 217).trim() + "...";
                return summary;
            }
        }
        return "No release description provided.";
    }

    public static File download(Context context, ReleaseAsset asset, ProgressListener listener)
            throws IOException {
        HttpURLConnection connection = null;
        File destination = File.createTempFile("panvk-", ".zip", context.getCacheDir());
        boolean completed = false;
        try {
            URL url = new URL(asset.downloadUrl);
            if (!"https".equalsIgnoreCase(url.getProtocol())
                    || !"github.com".equalsIgnoreCase(url.getHost())) {
                throw new IOException("Unexpected PanVK download host");
            }
            connection = (HttpURLConnection) url.openConnection();
            connection.setConnectTimeout(20000);
            connection.setReadTimeout(60000);
            connection.setRequestProperty("User-Agent", "Winlator-Mali-Plus");
            connection.setRequestProperty("Accept", "application/octet-stream");
            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException("GitHub download HTTP " + responseCode);
            }
            long responseSize = connection.getContentLengthLong();
            if (responseSize > MAX_DOWNLOAD_SIZE || (responseSize > 0 && responseSize != asset.size)) {
                throw new IOException("PanVK ZIP size does not match the release");
            }

            MessageDigest digest = newSha256();
            long downloaded = 0;
            try (InputStream input = new BufferedInputStream(connection.getInputStream());
                 FileOutputStream output = new FileOutputStream(destination)) {
                byte[] buffer = new byte[32768];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    downloaded += count;
                    if (downloaded > MAX_DOWNLOAD_SIZE || downloaded > asset.size) {
                        throw new IOException("PanVK ZIP exceeds its published size");
                    }
                    digest.update(buffer, 0, count);
                    output.write(buffer, 0, count);
                    if (listener != null) listener.onProgress(downloaded, asset.size);
                }
                output.getFD().sync();
            }
            if (downloaded != asset.size) throw new IOException("PanVK ZIP download was incomplete");
            if (!asset.sha256.isEmpty() && !asset.sha256.equals(toHex(digest.digest()))) {
                throw new IOException("PanVK ZIP SHA-256 verification failed");
            }
            completed = true;
            return destination;
        } finally {
            if (connection != null) connection.disconnect();
            if (!completed && destination.exists() && !destination.delete()) {
                throw new IOException("Unable to remove incomplete PanVK ZIP");
            }
        }
    }

    private static String readUrl(String address) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(address).openConnection();
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(25000);
            connection.setRequestProperty("User-Agent", "Winlator-Mali-Plus");
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            int responseCode = connection.getResponseCode();
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw new IOException("GitHub release list HTTP " + responseCode);
            }
            try (InputStream input = connection.getInputStream()) {
                byte[] buffer = new byte[8192];
                ByteArrayOutputStream response = new ByteArrayOutputStream();
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (response.size() + count > 8 * 1024 * 1024) {
                        throw new IOException("GitHub release list is too large");
                    }
                    response.write(buffer, 0, count);
                }
                return new String(response.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static boolean isAllowedAssetUrl(Repository repository, String address) {
        try {
            URL url = new URL(address);
            return "https".equalsIgnoreCase(url.getProtocol())
                    && "github.com".equalsIgnoreCase(url.getHost())
                    && url.getPath().startsWith("/" + repository.owner + "/" + repository.name
                    + "/releases/download/");
        } catch (Exception e) {
            return false;
        }
    }

    private static MessageDigest newSha256() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 is unavailable", e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return result.toString();
    }
}
