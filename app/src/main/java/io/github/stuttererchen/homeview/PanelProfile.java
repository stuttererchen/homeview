package io.github.stuttererchen.homeview;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Per-device & per-home panel profile JSON, inspired by Aerial's device_profile.
 * Allows fine-tuning hardware parameters (backlight range, physical key broadcasts,
 * intercom quick-launch package) and optional Home Assistant entity bindings without
 * rebuilding the APK.
 */
public final class PanelProfile {
    private static final String PREF_NAME = "homeview_profile";
    private static final String KEY_PROFILE_JSON = "panel_profile_json";

    public static final class PhysicalKeyBinding {
        public final String action;
        public final String entityId;
        public final String domain;
        public final String service;
        public final String label;

        public PhysicalKeyBinding(String action, String entityId, String domain, String service, String label) {
            this.action = action;
            this.entityId = entityId;
            this.domain = domain;
            this.service = service;
            this.label = label;
        }
    }

    public static final class SceneBinding {
        public final String entityId;
        public final String name;
        public final String icon;
        public final String accent; // media | warm | dining | away | sky

        public SceneBinding(String entityId, String name, String icon, String accent) {
            this.entityId = entityId;
            this.name = name;
            this.icon = icon;
            this.accent = accent;
        }
    }

    public final String source; // "Default" | "BuiltInModel" | "ThisPanel"
    public final String rawJson;

    // Hardware backlight range (varies across Android wall panels / intercoms)
    public final int minBrightness;
    public final int maxBrightness;
    public final int defaultAwakeBrightness;
    public final int absentAwakeBrightness;
    public final int standbyMaxBrightness;

    // Optional Home Assistant entity overrides (empty = auto-discover from StateStore)
    public final String presenceEntity;
    public final String luxEntity;
    public final String outdoorTempEntity;
    public final String weatherEntity;
    public final String indoorTempEntity;
    public final String indoorHumidityEntity;
    public final String pm25Entity;
    public final String lockEntity;
    public final String lockBatteryEntity;
    public final String curtainEntity;
    public final String primaryClimateEntity;
    public final String primaryMediaEntity;
    public final List<String> tempSensors;
    public final List<String> lightSwitches;
    public final List<SceneBinding> scenes;
    public final Map<String, PhysicalKeyBinding> physicalKeys;
    public final Map<String, String> iconOverrides;

    private static volatile PanelProfile cached;

    private PanelProfile(String source, String rawJson, JSONObject obj, boolean isJudianM10) {
        this.source = source;
        this.rawJson = rawJson;

        int defMin = isJudianM10 ? 7 : 10;
        int defMax = isJudianM10 ? 205 : 255;
        int defAwake = isJudianM10 ? 88 : 135;
        int defAbsent = isJudianM10 ? 47 : 48;
        int defStandbyMax = isJudianM10 ? 180 : 210;

        this.minBrightness = clampInt(obj.optInt("minBrightness", defMin), 1, 200);
        this.maxBrightness = clampInt(obj.optInt("maxBrightness", defMax), Math.max(this.minBrightness + 10, 30), 255);
        this.defaultAwakeBrightness = clampInt(obj.optInt("defaultAwakeBrightness", defAwake), this.minBrightness, this.maxBrightness);
        this.absentAwakeBrightness = clampInt(obj.optInt("absentAwakeBrightness", defAbsent), this.minBrightness, this.maxBrightness);
        this.standbyMaxBrightness = clampInt(obj.optInt("standbyMaxBrightness", defStandbyMax), this.minBrightness, this.maxBrightness);

        this.presenceEntity = optClean(obj, "presenceEntity");
        this.luxEntity = optClean(obj, "luxEntity");
        this.outdoorTempEntity = optClean(obj, "outdoorTempEntity");
        this.weatherEntity = optClean(obj, "weatherEntity");
        this.indoorTempEntity = optClean(obj, "indoorTempEntity");
        this.indoorHumidityEntity = optClean(obj, "indoorHumidityEntity");
        this.pm25Entity = optClean(obj, "pm25Entity");
        this.lockEntity = optClean(obj, "lockEntity");
        this.lockBatteryEntity = optClean(obj, "lockBatteryEntity");
        this.curtainEntity = optClean(obj, "curtainEntity");
        this.primaryClimateEntity = optClean(obj, "primaryClimateEntity");
        this.primaryMediaEntity = optClean(obj, "primaryMediaEntity");

        this.tempSensors = readStringList(obj.optJSONArray("tempSensors"));
        this.lightSwitches = readStringList(obj.optJSONArray("lightSwitches"));

        List<SceneBinding> scList = new ArrayList<>();
        JSONArray scArr = obj.optJSONArray("scenes");
        if (scArr != null) {
            for (int i = 0; i < scArr.length(); i++) {
                JSONObject s = scArr.optJSONObject(i);
                if (s == null) continue;
                String eid = optClean(s, "entity");
                if (eid.isEmpty()) continue;
                scList.add(new SceneBinding(
                        eid,
                        optClean(s, "name"),
                        optClean(s, "icon"),
                        optClean(s, "accent")
                ));
            }
        }
        this.scenes = Collections.unmodifiableList(scList);

        Map<String, PhysicalKeyBinding> keyMap = new HashMap<>();
        JSONObject pkObj = obj.optJSONObject("physicalKeys");
        if (pkObj != null) {
            Iterator<String> it = pkObj.keys();
            while (it.hasNext()) {
                String action = it.next();
                if (action == null || action.trim().isEmpty()) continue;
                JSONObject item = pkObj.optJSONObject(action);
                if (item != null) {
                    String eid = optClean(item, "entity");
                    String domain = optClean(item, "domain");
                    String service = optClean(item, "service");
                    String label = optClean(item, "label");
                    if (!eid.isEmpty() || (!domain.isEmpty() && !service.isEmpty())) {
                        keyMap.put(action.trim(), new PhysicalKeyBinding(action.trim(), eid, domain, service, label));
                    }
                } else {
                    String simpleEntity = pkObj.optString(action, "").trim();
                    if (!simpleEntity.isEmpty()) {
                        keyMap.put(action.trim(), new PhysicalKeyBinding(action.trim(), simpleEntity, "", "", ""));
                    }
                }
            }
        }
        this.physicalKeys = Collections.unmodifiableMap(keyMap);

        Map<String, String> icoMap = new HashMap<>();
        JSONObject icoObj = obj.optJSONObject("iconOverrides");
        if (icoObj != null) {
            Iterator<String> it = icoObj.keys();
            while (it.hasNext()) {
                String eid = it.next();
                String ico = icoObj.optString(eid, "").trim();
                if (eid != null && !eid.isEmpty() && !ico.isEmpty()) {
                    icoMap.put(eid.trim(), ico);
                }
            }
        }
        this.iconOverrides = Collections.unmodifiableMap(icoMap);
    }

    public static PanelProfile get(Context ctx) {
        PanelProfile p = cached;
        if (p == null && ctx != null) {
            synchronized (PanelProfile.class) {
                p = cached;
                if (p == null) {
                    p = load(ctx);
                    cached = p;
                }
            }
        }
        return p != null ? p : new PanelProfile("Default", "{}", new JSONObject(), isJudianM10Device());
    }

    public static synchronized PanelProfile reload(Context ctx) {
        cached = load(ctx);
        return cached;
    }

    public static synchronized boolean saveCustomJson(Context ctx, String json) {
        if (ctx == null) return false;
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        if (json == null || json.trim().isEmpty() || "default".equalsIgnoreCase(json.trim())) {
            sp.edit().remove(KEY_PROFILE_JSON).apply();
            cached = load(ctx);
            return true;
        }
        try {
            JSONObject parsed = new JSONObject(json.trim());
            sp.edit().putString(KEY_PROFILE_JSON, parsed.toString()).apply();
            cached = load(ctx);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public boolean isLightSwitchOverride(String entityId) {
        return entityId != null && lightSwitches.contains(entityId);
    }

    private static PanelProfile load(Context ctx) {
        boolean m10 = isJudianM10Device();
        SharedPreferences sp = ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        String raw = sp.getString(KEY_PROFILE_JSON, "");
        if (raw != null && !raw.trim().isEmpty()) {
            try {
                JSONObject obj = new JSONObject(raw);
                return new PanelProfile("ThisPanel", obj.toString(), obj, m10);
            } catch (Exception ignored) {
            }
        }
        return new PanelProfile(m10 ? "BuiltInModel" : "Default", "{}", new JSONObject(), m10);
    }

    public static boolean isJudianM10Device() {
        String m = (Build.MODEL == null ? "" : Build.MODEL).toLowerCase(Locale.US);
        String d = (Build.DEVICE == null ? "" : Build.DEVICE).toLowerCase(Locale.US);
        String b = (Build.BRAND == null ? "" : Build.BRAND).toLowerCase(Locale.US);
        String f = (Build.FINGERPRINT == null ? "" : Build.FINGERPRINT).toLowerCase(Locale.US);
        return m.contains("m10") || d.contains("judian") || b.contains("judian") || f.contains("judian");
    }

    private static String optClean(JSONObject obj, String key) {
        String s = obj.optString(key, "");
        return s != null ? s.trim() : "";
    }

    private static List<String> readStringList(JSONArray arr) {
        if (arr == null || arr.length() == 0) return Collections.emptyList();
        List<String> list = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
            String v = arr.optString(i, "").trim();
            if (!v.isEmpty()) list.add(v);
        }
        return Collections.unmodifiableList(list);
    }

    private static int clampInt(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
