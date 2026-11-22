package com.winlator.cmod.store;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputType;
import android.util.Log;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceManager;

import org.json.JSONObject;

import java.lang.reflect.Field;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import in.dragonbra.javasteam.depotdownloader.CDNClientPool;
import in.dragonbra.javasteam.depotdownloader.DepotDownloader;
import in.dragonbra.javasteam.steam.cdn.Client;
import in.dragonbra.javasteam.steam.cdn.Server;
import okhttp3.OkHttpClient;

/**
 * Steam depot download tuning: the download region (Steam CellID, default China), an optional
 * domestic proxy and optional custom CDN hosts.
 *
 * <p>JavaSteam asks Steam for its content-server list with the account's CellID
 * ({@code CDNClientPool.updateServerList} -> {@code getServersForSteamPipe(cellId)}), so the
 * region choice is the same mechanism GameNative exposes: pick a cell, and the CM hands back
 * the CDN cluster for that cell. A cell is applied at logon and, defensively, on the client
 * before a download starts. Proxy and extra hosts remain as the last-resort escapes.
 */
final class SteamCdnHelper {
    private static final String TAG = "SteamCdnHelper";
    static final String PREF_PROXY = "steam_cdn_proxy";
    static final String PREF_HOSTS = "steam_cdn_hosts";
    static final String PREF_CELL = "steam_cdn_cell";
    /** Steam CellID 47 = China - Shanghai; 0 in the list is Steam's automatic choice. */
    static final int DEFAULT_CELL = 47;

    private SteamCdnHelper() {}

    static SharedPreferences prefs(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context);
    }

    static int cellId(Context context) {
        return prefs(context).getInt(PREF_CELL, DEFAULT_CELL);
    }

    /** Region list from assets/steam_regions.json (the same CellID table GameNative ships). */
    private static Map<Integer, String> regions(Context context) {
        LinkedHashMap<Integer, String> map = new LinkedHashMap<>();
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            try (java.io.InputStream in = context.getAssets().open("steam_regions.json")) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            }
            JSONObject json = new JSONObject(out.toString("UTF-8"));
            java.util.Iterator<String> keys = json.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                try { map.put(Integer.parseInt(key), json.getString(key)); }
                catch (NumberFormatException ignored) {}
            }
        } catch (Throwable t) {
            Log.w(TAG, "steam_regions.json unavailable: " + t.getMessage());
            map.put(0, "自动");
            map.put(47, "中国 - 上海");
        }
        return map;
    }

    /**
     * Points the logged-on Steam client at the configured CellID. JavaSteam keeps it in a
     * private CMClient field filled from the logon response; the CDN pool reads it every time
     * it refreshes its server list.
     */
    static void applyCellId(Context context) {
        int cell = cellId(context);
        if (cell <= 0) return;
        try {
            Object client = SteamRepository.getInstance().getClient();
            if (client == null) return;
            Class<?> type = client.getClass();
            while (type != null) {
                try {
                    Field field = type.getDeclaredField("cellID");
                    field.setAccessible(true);
                    field.set(client, cell);
                    return;
                } catch (NoSuchFieldException e) {
                    type = type.getSuperclass();
                }
            }
            Log.w(TAG, "cellID field not found on " + client.getClass().getName());
        } catch (Throwable t) {
            Log.w(TAG, "cellID not applied: " + t.getMessage());
        }
    }

    /** True when the user configured either escape hatch. */
    static boolean isConfigured(Context context) {
        SharedPreferences p = prefs(context);
        return !p.getString(PREF_PROXY, "").trim().isEmpty()
                || !p.getString(PREF_HOSTS, "").trim().isEmpty();
    }

    /**
     * Apply the configured region / proxy / custom CDN hosts to a running downloader. Safe to
     * call on every progress event; does nothing once everything is in place. Returns true when
     * the pool was reachable (whether or not anything needed changing).
     */
    static boolean apply(Context context, DepotDownloader downloader) {
        if (downloader == null || context == null) return false;
        try {
            Field poolField = DepotDownloader.class.getDeclaredField("cdnClientPool");
            poolField.setAccessible(true);
            CDNClientPool pool = (CDNClientPool) poolField.get(downloader);
            if (pool == null) return false;

            applyCellId(context);
            applyProxy(context, pool);
            applyCustomHosts(context, pool);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "CDN tuning not applied: " + t.getMessage());
            return false;
        }
    }

    private static void applyProxy(Context context, CDNClientPool pool) throws Exception {
        String spec = prefs(context).getString(PREF_PROXY, "").trim();
        Field clientField = CDNClientPool.class.getDeclaredField("cdnClient");
        clientField.setAccessible(true);
        Client client = (Client) clientField.get(pool);
        if (client == null) return;
        Field httpField = Client.class.getDeclaredField("httpClient");
        httpField.setAccessible(true);
        OkHttpClient http = (OkHttpClient) httpField.get(client);
        if (http == null) return;

        Proxy wanted = null;
        if (!spec.isEmpty()) {
            String host = spec;
            int port = 8080;
            int colon = spec.lastIndexOf(':');
            if (colon > 0) {
                host = spec.substring(0, colon).trim();
                try { port = Integer.parseInt(spec.substring(colon + 1).trim()); }
                catch (NumberFormatException ignored) {}
            }
            wanted = new Proxy(Proxy.Type.HTTP, new InetSocketAddress(host, port));
        }
        Proxy current = http.proxy();
        boolean same = wanted == null ? current == null
                : current != null && current.equals(wanted);
        if (same) return;
        OkHttpClient rebuilt = http.newBuilder().proxy(wanted).build();
        httpField.set(client, rebuilt);
        Log.i(TAG, "CDN proxy " + (wanted == null ? "cleared" : "set to " + spec));
    }

    @SuppressWarnings("unchecked")
    private static void applyCustomHosts(Context context, CDNClientPool pool) throws Exception {
        String spec = prefs(context).getString(PREF_HOSTS, "").trim();
        Field serversField = CDNClientPool.class.getDeclaredField("servers");
        serversField.setAccessible(true);
        AtomicReference<List<Server>> ref = (AtomicReference<List<Server>>) serversField.get(pool);
        List<Server> current = ref.get();
        if (current == null) current = new ArrayList<>();

        List<Server> custom = new ArrayList<>();
        if (!spec.isEmpty()) {
            for (String part : spec.split("[,，;；\\s]+")) {
                String entry = part.trim();
                if (entry.isEmpty()) continue;
                String host = entry;
                int port = 443;
                int colon = entry.lastIndexOf(':');
                if (colon > 0) {
                    host = entry.substring(0, colon).trim();
                    try { port = Integer.parseInt(entry.substring(colon + 1).trim()); }
                    catch (NumberFormatException ignored) {}
                }
                if (host.isEmpty()) continue;
                Server server = new Server();
                server.setProtocol$javasteam(Server.ConnectionProtocol.HTTPS);
                server.setHost$javasteam(host);
                server.setVHost$javasteam(host);
                server.setPort$javasteam(port);
                server.setType$javasteam("CDN");
                server.setWeightedLoad$javasteam(0f);
                server.setAllowedAppIds$javasteam(new int[0]);
                custom.add(server);
            }
        }
        // Already in place? (first N servers are exactly our custom hosts)
        if (custom.isEmpty()) return;
        boolean inPlace = current.size() >= custom.size();
        if (inPlace) {
            for (int i = 0; i < custom.size(); i++) {
                Server have = current.get(i);
                Server want = custom.get(i);
                if (!want.getHost().equals(have.getHost()) || want.getPort() != have.getPort()) {
                    inPlace = false;
                    break;
                }
            }
        }
        if (inPlace) return;
        List<Server> merged = new ArrayList<>(custom);
        for (Server server : current) {
            boolean dup = false;
            for (Server c : custom) {
                if (c.getHost().equals(server.getHost()) && c.getPort() == server.getPort()) {
                    dup = true;
                    break;
                }
            }
            if (!dup) merged.add(server);
        }
        ref.set(merged);
        Field nextField = CDNClientPool.class.getDeclaredField("nextServer");
        nextField.setAccessible(true);
        ((AtomicInteger) nextField.get(pool)).set(0);
        Log.i(TAG, "Prepended " + custom.size() + " custom CDN host(s)");
    }

    /** The settings dialog: download region (default China) + proxy + custom CDN hosts. */
    static void showSettingsDialog(Activity activity) {
        SharedPreferences p = prefs(activity);
        Map<Integer, String> regions = regions(activity);
        List<Integer> ids = new ArrayList<>(regions.keySet());
        final int[] selected = {cellId(activity)};

        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * activity.getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad / 2, pad, 0);

        TextView region = new TextView(activity);
        region.setPadding(0, 0, 0, pad / 2);
        region.setText("下载节点：" + regions.getOrDefault(selected[0], "自动"));
        region.setOnClickListener(v -> {
            String[] names = new String[ids.size()];
            int current = 0;
            for (int i = 0; i < ids.size(); i++) {
                String name = regions.get(ids.get(i));
                names[i] = ids.get(i) == 0 ? "自动（Steam 分配）" : name;
                if (ids.get(i) == selected[0]) current = i;
            }
            new AlertDialog.Builder(activity)
                    .setTitle("Steam 下载节点")
                    .setSingleChoiceItems(names, current, (dialog, which) -> {
                        selected[0] = ids.get(which);
                        region.setText("下载节点：" + regions.getOrDefault(selected[0], "自动"));
                        dialog.dismiss();
                    })
                    .show();
        });
        root.addView(region);

        EditText proxy = new EditText(activity);
        proxy.setHint("下载代理 host:port（留空不用）");
        proxy.setInputType(InputType.TYPE_CLASS_TEXT);
        proxy.setText(p.getString(PREF_PROXY, ""));
        root.addView(proxy);

        EditText hosts = new EditText(activity);
        hosts.setHint("额外 CDN 节点，逗号分隔 host[:port]（留空自动）");
        hosts.setInputType(InputType.TYPE_CLASS_TEXT);
        hosts.setText(p.getString(PREF_HOSTS, ""));
        root.addView(hosts);

        new AlertDialog.Builder(activity)
                .setTitle("Steam 下载网络设置")
                .setView(root)
                .setMessage("下载节点决定 Steam 分配给账号的 CDN 区域（默认中国 - 上海，可切换各地节点）。"
                        + "下载卡 0 KB 时可再填本机加速器的 HTTP 代理（如 127.0.0.1:7890）或额外 CDN 节点。")
                .setPositiveButton("保存", (d, w) -> {
                    p.edit().putInt(PREF_CELL, selected[0])
                            .putString(PREF_PROXY, proxy.getText().toString().trim())
                            .putString(PREF_HOSTS, hosts.getText().toString().trim()).apply();
                    applyCellId(activity);
                    Toast.makeText(activity, "已保存，将在下次下载/重试时生效", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
}