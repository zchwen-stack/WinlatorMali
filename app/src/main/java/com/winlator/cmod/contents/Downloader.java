package com.winlator.cmod.contents;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

public class Downloader {

    public interface DownloadProgressListener {
        void onProgress(long currentBytes, long totalBytes, int percent, float speedMBs);

        // Checked between chunks: true stops the download (it then counts as failed).
        default boolean isCancelled() {
            return false;
        }
    }

    // ---- CN download acceleration -------------------------------------------------
    // GitHub release assets are slow/unreachable on CN networks. When the boost is
    // enabled (default), github.com / objects.githubusercontent.com URLs are first
    // tried through public anti-leech mirrors; any failure falls back to origin.
    private static final String[] CN_MIRRORS = {
        "https://gh-proxy.org/",
        "https://ghfast.top/",
        "https://ghproxy.net/",
        "https://gh-proxy.com/"
    };

    private static android.content.Context appContext = null;

    /** Call once from the launcher activity; keeps a process-wide application context. */
    public static void init(android.content.Context context) {
        if (context != null) appContext = context.getApplicationContext();
    }

    private static boolean cnBoostEnabled() {
        try {
            if (appContext == null) return true;
            return androidx.preference.PreferenceManager.getDefaultSharedPreferences(appContext)
                    .getBoolean("cn_download_boost", true);
        } catch (Exception e) {
            return true;
        }
    }

    private static boolean isGithubUrl(String address) {
        return address != null && (address.startsWith("https://github.com/")
                || address.startsWith("https://objects.githubusercontent.com/")
                || address.startsWith("https://raw.githubusercontent.com/")
                || address.startsWith("https://release.githubusercontent.com/"));
    }

    /** Ordered candidate list: mirrors first (when applicable), origin always last. */
    private static java.util.List<String> candidates(String address) {
        java.util.List<String> list = new java.util.ArrayList<>();
        if (cnBoostEnabled() && isGithubUrl(address)) {
            for (String m : CN_MIRRORS) list.add(m + address);
        }
        list.add(address);
        return list;
    }

    private static HttpURLConnection open(String address, int connectTimeout, int readTimeout) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14)");
        connection.setConnectTimeout(connectTimeout);
        connection.setReadTimeout(readTimeout);
        connection.setInstanceFollowRedirects(true);
        return connection;
    }
    // -------------------------------------------------------------------------------
    public static boolean downloadFile(String address, File file) {
        return downloadFile(address, file, null);
    }

    public static boolean downloadFile(String address, File file, DownloadProgressListener listener) {
        for (String candidate : candidates(address)) {
            boolean ok = downloadFileOnce(candidate, file, listener);
            if (ok) return true;
            file.delete(); // partial/failed mirror attempt must not leak
        }
        return false;
    }

    private static boolean downloadFileOnce(String address, File file, DownloadProgressListener listener) {
        HttpURLConnection connection = null;
        InputStream input = null;
        OutputStream output = null;
        try {
            connection = open(address, 12000, 60000);
            connection.connect();

            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return false;
            }

            long totalBytes = connection.getContentLengthLong();
            input = connection.getInputStream();
            output = new FileOutputStream(file.getAbsolutePath());

            byte[] data = new byte[65536];
            int count;
            long currentBytes = 0;
            long startTime = System.currentTimeMillis();
            long lastUpdateTime = 0;

            while ((count = input.read(data)) != -1) {
                output.write(data, 0, count);
                currentBytes += count;

                long now = System.currentTimeMillis();
                if (listener != null && (now - lastUpdateTime > 100 || currentBytes == totalBytes)) {
                    lastUpdateTime = now;
                    int percent = totalBytes > 0 ? (int) ((currentBytes * 100) / totalBytes) : -1;
                    float elapsedSec = (now - startTime) / 1000f;
                    float speedMBs = elapsedSec > 0 ? (currentBytes / (1024f * 1024f)) / elapsedSec : 0f;
                    listener.onProgress(currentBytes, totalBytes, percent, speedMBs);
                }
            }

            output.flush();
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        } finally {
            try {
                if (output != null) output.close();
                if (input != null) input.close();
                if (connection != null) connection.disconnect();
            } catch (Exception ignored) {}
        }
    }

    public static String downloadString(String address) {
        for (String candidate : candidates(address)) {
            String result = downloadStringOnce(candidate);
            if (result != null) return result;
        }
        return null;
    }

    private static String downloadStringOnce(String address) {
        HttpURLConnection connection = null;
        InputStream input = null;
        BufferedReader reader = null;
        try {
            connection = open(address, 10000, 30000);
            connection.connect();

            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                return null;
            }

            input = connection.getInputStream();
            reader = new BufferedReader(new InputStreamReader(input));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append("\n");
            }
            return sb.toString();
        } catch (Exception e) {
            e.printStackTrace();
            return null;
        } finally {
            try {
                if (reader != null) reader.close();
                if (input != null) input.close();
                if (connection != null) connection.disconnect();
            } catch (Exception ignored) {}
        }
    }

    public static String formatFileSize(long bytes) {
        if (bytes <= 0) return "";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024f);
        if (bytes < 1024 * 1024 * 1024) return String.format("%.1f MB", bytes / (1024f * 1024f));
        return String.format("%.2f GB", bytes / (1024f * 1024f * 1024f));
    }
}