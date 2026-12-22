package io.github.stuttererchen.homeview.ha;

import android.content.Context;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public final class ConfigManager {
    private static final String CACHE_FILE = "cached_dashboard.json";
    private final Context appCtx;
    private String lastSavedJson = "";

    public ConfigManager(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
    }

    public JSONObject loadInitialConfig() {
        File cached = new File(appCtx.getFilesDir(), CACHE_FILE);
        if (cached.exists() && cached.length() > 100) {
            try {
                String txt = readAll(new FileInputStream(cached));
                JSONObject obj = new JSONObject(txt);
                if (obj.has("views") && obj.getJSONArray("views").length() > 0) {
                    lastSavedJson = txt;
                    return obj;
                }
            } catch (Exception ignored) {
            }
        }
        try {
            String txt = readAll(appCtx.getAssets().open("default_dashboard.json"));
            lastSavedJson = txt;
            return new JSONObject(txt);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /**
     * Saves updated Lovelace config from HA if different from current snapshot.
     * Returns true if config changed and UI should rebuild.
     */
    public boolean saveIfChanged(JSONObject newConfig) {
        if (newConfig == null || !newConfig.has("views")) return false;
        String serialized = newConfig.toString();
        if (serialized.equals(lastSavedJson)) return false;
        lastSavedJson = serialized;
        try {
            File cached = new File(appCtx.getFilesDir(), CACHE_FILE);
            try (FileOutputStream fos = new FileOutputStream(cached)) {
                fos.write(serialized.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
        return true;
    }

    private static String readAll(InputStream in) throws Exception {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(8192);
            byte[] buf = new byte[4096];
            int n;
            while ((n = s.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        }
    }
}
