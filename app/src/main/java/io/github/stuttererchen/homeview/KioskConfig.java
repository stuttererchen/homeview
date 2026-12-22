package io.github.stuttererchen.homeview;

import android.content.Context;
import android.content.SharedPreferences;

import java.net.URI;

/**
 * Runtime-configurable Home Assistant & panel settings backed by SharedPreferences.
 * No personal IP addresses, usernames, passwords, or tokens are bundled in source.
 */
public final class KioskConfig {
    public static final String VERSION_NAME = "1.0.0";
    public static final String PREF_NAME = "homeview_config";

    private static final String KEY_HA_URL = "ha_url";
    private static final String KEY_HA_TOKEN = "ha_token";
    private static final String KEY_DASHBOARD_PATH = "dashboard_path";
    private static final String KEY_HOME_TITLE = "home_title";
    private static final String KEY_ORIENTATION = "orientation"; // landscape | portrait | auto
    private static final String KEY_INTERCOM_PKG = "intercom_package";
    private static final String KEY_STANDBY_IDLE_SEC = "standby_idle_sec";

    private static volatile SharedPreferences prefs;

    private KioskConfig() {}

    public static void init(Context ctx) {
        if (prefs == null && ctx != null) {
            synchronized (KioskConfig.class) {
                if (prefs == null) {
                    prefs = ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
                }
            }
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        init(ctx);
        return prefs;
    }

    public static String getHaUrl(Context ctx) {
        SharedPreferences p = prefs(ctx);
        return p != null ? normalizeUrl(p.getString(KEY_HA_URL, "")) : "";
    }

    public static String getHaToken(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p == null) return "";
        String t = p.getString(KEY_HA_TOKEN, "");
        return t != null ? t.trim() : "";
    }

    public static String getDashboardPath(Context ctx) {
        SharedPreferences p = prefs(ctx);
        if (p == null) return "";
        String path = p.getString(KEY_DASHBOARD_PATH, "");
        if (path == null) return "";
        path = path.trim();
        while (path.startsWith("/")) path = path.substring(1);
        while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        return path;
    }

    public static String getHomeTitle(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String t = p != null ? p.getString(KEY_HOME_TITLE, "") : "";
        return (t != null && !t.trim().isEmpty()) ? t.trim() : "HomeView";
    }

    public static String getOrientation(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String o = p != null ? p.getString(KEY_ORIENTATION, "landscape") : "landscape";
        if ("portrait".equalsIgnoreCase(o)) return "portrait";
        if ("auto".equalsIgnoreCase(o)) return "auto";
        return "landscape";
    }

    public static String getIntercomPackage(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String pkg = p != null ? p.getString(KEY_INTERCOM_PKG, "") : "";
        return pkg != null ? pkg.trim() : "";
    }

    public static int getStandbyIdleSeconds(Context ctx) {
        SharedPreferences p = prefs(ctx);
        int sec = p != null ? p.getInt(KEY_STANDBY_IDLE_SEC, 90) : 90;
        return Math.max(0, Math.min(3600, sec));
    }

    public static boolean isConfigured(Context ctx) {
        return !getHaUrl(ctx).isEmpty() && !getHaToken(ctx).isEmpty();
    }

    public static void saveConnection(Context ctx, String haUrl, String token, String dashboardPath) {
        SharedPreferences p = prefs(ctx);
        if (p == null) return;
        SharedPreferences.Editor ed = p.edit();
        if (haUrl != null) ed.putString(KEY_HA_URL, normalizeUrl(haUrl));
        if (token != null) ed.putString(KEY_HA_TOKEN, token.trim());
        if (dashboardPath != null) ed.putString(KEY_DASHBOARD_PATH, dashboardPath.trim());
        ed.apply();
    }

    public static void saveHaUrl(Context ctx, String haUrl) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_HA_URL, normalizeUrl(haUrl)).apply();
    }

    public static void saveHaToken(Context ctx, String token) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_HA_TOKEN, token == null ? "" : token.trim()).apply();
    }

    public static void saveDashboardPath(Context ctx, String dashboardPath) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_DASHBOARD_PATH, dashboardPath == null ? "" : dashboardPath.trim()).apply();
    }

    public static void saveHomeTitle(Context ctx, String title) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_HOME_TITLE, title == null ? "" : title.trim()).apply();
    }

    public static void saveOrientation(Context ctx, String orientation) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_ORIENTATION, orientation == null ? "landscape" : orientation.trim()).apply();
    }

    public static void saveIntercomPackage(Context ctx, String pkg) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putString(KEY_INTERCOM_PKG, pkg == null ? "" : pkg.trim()).apply();
    }

    public static void saveStandbyIdleSeconds(Context ctx, int sec) {
        SharedPreferences p = prefs(ctx);
        if (p != null) p.edit().putInt(KEY_STANDBY_IDLE_SEC, Math.max(0, Math.min(3600, sec))).apply();
    }

    public static void clearToken(Context ctx) {
        saveHaToken(ctx, "");
    }

    public static String normalizeUrl(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            s = "http://" + s;
        }
        while (s.endsWith("/")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    public static ParsedEndpoint parseEndpoint(Context ctx) {
        return parseEndpointUrl(getHaUrl(ctx));
    }

    public static ParsedEndpoint parseEndpointUrl(String rawUrl) {
        String norm = normalizeUrl(rawUrl);
        if (norm.isEmpty()) return null;
        try {
            URI uri = URI.create(norm);
            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase() : "http";
            boolean tls = "https".equals(scheme);
            String host = uri.getHost();
            if (host == null || host.isEmpty()) return null;
            int port = uri.getPort();
            if (port <= 0) port = tls ? 443 : 8123;
            String basePath = uri.getRawPath();
            if (basePath == null || "/".equals(basePath)) basePath = "";
            if (basePath.endsWith("/")) basePath = basePath.substring(0, basePath.length() - 1);
            return new ParsedEndpoint(tls, host, port, basePath, norm);
        } catch (Exception ignored) {
            return null;
        }
    }

    public static final class ParsedEndpoint {
        public final boolean tls;
        public final String host;
        public final int port;
        public final String basePath;
        public final String httpBase;

        public ParsedEndpoint(boolean tls, String host, int port, String basePath, String httpBase) {
            this.tls = tls;
            this.host = host;
            this.port = port;
            this.basePath = basePath;
            this.httpBase = httpBase;
        }

        public String hostHeader() {
            if ((tls && port == 443) || (!tls && port == 80)) {
                return host;
            }
            return host + ":" + port;
        }

        public String wsPath() {
            return basePath + "/api/websocket";
        }
    }
}
