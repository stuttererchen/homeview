package io.github.stuttererchen.homeview.ha;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class EntityState {
    public final String entityId;
    public final String domain;
    public final String state;
    public final JSONObject attributes;
    public final long lastChangedMs;
    public final long lastUpdatedMs;

    public EntityState(String entityId, String state, JSONObject attributes) {
        this(entityId, state, attributes, 0L, 0L);
    }

    public EntityState(String entityId, String state, JSONObject attributes,
                       long lastChangedMs, long lastUpdatedMs) {
        this.entityId = entityId;
        int dot = entityId.indexOf('.');
        this.domain = dot > 0 ? entityId.substring(0, dot) : "";
        this.state = state != null ? state : "unknown";
        this.attributes = attributes != null ? attributes : new JSONObject();
        this.lastChangedMs = lastChangedMs;
        this.lastUpdatedMs = lastUpdatedMs;
    }

    public static long parseIso8601Ms(String iso) {
        if (iso == null) return 0L;
        String trimmed = iso.trim();
        if (trimmed.isEmpty()) return 0L;
        try {
            return OffsetDateTime.parse(trimmed).toInstant().toEpochMilli();
        } catch (Exception ignored) {
            return 0L;
        }
    }

    public static EntityState fromJson(JSONObject obj) {
        if (obj == null) return null;
        String eid = obj.optString("entity_id", "");
        if (eid.isEmpty()) return null;
        long changed = parseIso8601Ms(obj.optString("last_changed", ""));
        long updated = parseIso8601Ms(obj.optString("last_updated", ""));
        return new EntityState(eid, obj.optString("state", "unknown"), obj.optJSONObject("attributes"), changed, updated);
    }

    public boolean isUnavailable() {
        return "unavailable".equalsIgnoreCase(state) || "unknown".equalsIgnoreCase(state);
    }

    public String friendlyName() {
        String n = attributes.optString("friendly_name", "").trim();
        return n;
    }

    public double numericState() {
        if (isUnavailable() || state == null) return Double.NaN;
        try {
            return Double.parseDouble(state.trim());
        } catch (Exception ignored) {
            return Double.NaN;
        }
    }

    public boolean isOn() {
        if (isUnavailable()) return false;
        switch (domain) {
            case "light":
            case "switch":
            case "fan":
            case "input_boolean":
            case "binary_sensor":
                return "on".equalsIgnoreCase(state);
            case "cover":
                return "open".equalsIgnoreCase(state) || "opening".equalsIgnoreCase(state);
            case "climate":
            case "water_heater":
                return !"off".equalsIgnoreCase(state);
            case "media_player":
                return !"off".equalsIgnoreCase(state) && !"standby".equalsIgnoreCase(state);
            case "lock":
                return "unlocked".equalsIgnoreCase(state);
            default:
                return "on".equalsIgnoreCase(state) || "open".equalsIgnoreCase(state);
        }
    }

    public int brightnessPct() {
        if (!"on".equalsIgnoreCase(state)) return 0;
        if (attributes.has("brightness") && !attributes.isNull("brightness")) {
            double b = attributes.optDouble("brightness", 0);
            int pct = (int) Math.round(b * 100.0 / 255.0);
            return Math.max(1, Math.min(100, pct));
        }
        return 100;
    }

    public int coverPosition() {
        if (attributes.has("current_position") && !attributes.isNull("current_position")) {
            int pos = attributes.optInt("current_position", isOn() ? 100 : 0);
            return Math.max(0, Math.min(100, pos));
        }
        return isOn() ? 100 : 0;
    }

    public int lightTintColor(int fallbackColor) {
        JSONArray rgb = attributes.optJSONArray("rgb_color");
        if (rgb != null && rgb.length() == 3) {
            int r = clampByte(rgb.optInt(0, 220));
            int g = clampByte(rgb.optInt(1, 185));
            int b = clampByte(rgb.optInt(2, 135));
            // Blend slightly toward warm readable mid-tone so white text remains crisp
            r = (int) (r * 0.72 + 24);
            g = (int) (g * 0.72 + 22);
            b = (int) (b * 0.72 + 20);
            return 0xFF000000 | (clampByte(r) << 16) | (clampByte(g) << 8) | clampByte(b);
        }
        return fallbackColor;
    }

    private static int clampByte(int v) {
        return Math.max(0, Math.min(255, v));
    }

    public double currentTemperature() {
        return attributes.optDouble("current_temperature", Double.NaN);
    }

    public double targetTemperature() {
        return attributes.optDouble("temperature", Double.NaN);
    }

    public double tempStep() {
        double s = attributes.optDouble("target_temp_step", 0.5);
        return (Double.isNaN(s) || s <= 0) ? 0.5 : s;
    }

    public double minTemp() {
        double m = attributes.optDouble("min_temp", 16.0);
        return Double.isNaN(m) ? 16.0 : m;
    }

    public double maxTemp() {
        double m = attributes.optDouble("max_temp", 32.0);
        return Double.isNaN(m) ? 32.0 : m;
    }

    private List<String> stringListAttr(String key) {
        List<String> out = new ArrayList<>();
        JSONArray arr = attributes.optJSONArray(key);
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                String m = arr.optString(i, "");
                if (!m.isEmpty()) out.add(m);
            }
        }
        return out;
    }

    public List<String> hvacModes() {
        return stringListAttr("hvac_modes");
    }

    public List<String> fanModes() {
        return stringListAttr("fan_modes");
    }

    public String currentFanMode() {
        return attributes.optString("fan_mode", "");
    }

    public List<String> swingModes() {
        return stringListAttr("swing_modes");
    }

    public String currentSwingMode() {
        return attributes.optString("swing_mode", "");
    }

    public List<String> presetModes() {
        return stringListAttr("preset_modes");
    }

    public String currentPresetMode() {
        return attributes.optString("preset_mode", "");
    }

    public List<String> operationList() {
        return stringListAttr("operation_list");
    }

    public List<String> selectOptions() {
        return stringListAttr("options");
    }

    public boolean supportsColorTemp() {
        for (String m : stringListAttr("supported_color_modes")) {
            if ("color_temp".equalsIgnoreCase(m)) return true;
        }
        return false;
    }

    public boolean supportsRgb() {
        for (String m : stringListAttr("supported_color_modes")) {
            if ("rgb".equalsIgnoreCase(m)
                    || "hs".equalsIgnoreCase(m)
                    || "xy".equalsIgnoreCase(m)
                    || "rgbw".equalsIgnoreCase(m)
                    || "rgbww".equalsIgnoreCase(m)) {
                return true;
            }
        }
        return false;
    }

    public int colorTempKelvin() {
        int k = attributes.optInt("color_temp_kelvin", 0);
        if (k > 0) return k;
        return 4000;
    }

    public int minColorTempKelvin() {
        int k = attributes.optInt("min_color_temp_kelvin", 0);
        return k > 0 ? k : 2700;
    }

    public int maxColorTempKelvin() {
        int k = attributes.optInt("max_color_temp_kelvin", 0);
        return k > 0 ? k : 6500;
    }

    public int[] rgbColor() {
        JSONArray rgb = attributes.optJSONArray("rgb_color");
        if (rgb != null && rgb.length() == 3) {
            return new int[]{
                    clampByte(rgb.optInt(0, 255)),
                    clampByte(rgb.optInt(1, 255)),
                    clampByte(rgb.optInt(2, 255))
            };
        }
        return null;
    }

    public int fanPercentage() {
        if (!isOn()) return 0;
        if (attributes.has("percentage") && !attributes.isNull("percentage")) {
            int p = (int) Math.round(attributes.optDouble("percentage", 0));
            return Math.max(0, Math.min(100, p));
        }
        return 100;
    }

    public double fanPercentageStep() {
        double s = attributes.optDouble("percentage_step", 25.0);
        return (Double.isNaN(s) || s <= 0.0) ? 25.0 : s;
    }

    public boolean isOscillating() {
        return attributes.optBoolean("oscillating", false);
    }

    public boolean supportsOscillate() {
        return (attributes.optInt("supported_features", 0) & 2) != 0;
    }

    public List<String> sourceList() {
        return stringListAttr("source_list");
    }

    public String currentSource() {
        return attributes.optString("source", "");
    }

    public double volumeLevel() {
        double v = attributes.optDouble("volume_level", Double.NaN);
        if (Double.isNaN(v)) return Double.NaN;
        return Math.max(0.0, Math.min(1.0, v));
    }

    public boolean isVolumeMuted() {
        return attributes.optBoolean("is_volume_muted", false);
    }

    public String mediaTitle() {
        return attributes.optString("media_title", "");
    }

    public String mediaArtist() {
        return attributes.optString("media_artist", "");
    }

    public String appId() {
        return attributes.optString("app_id", "");
    }

    public String appName() {
        return attributes.optString("app_name", "");
    }

    public int supportedFeatures() {
        return attributes.optInt("supported_features", 0);
    }

    public static String translateSwingMode(String mode) {
        if (mode == null) return "--";
        switch (mode.toLowerCase(Locale.US)) {
            case "off": return "关闭";
            case "vertical": return "上下扫风";
            case "horizontal": return "左右扫风";
            case "both": return "全向扫风";
            default: return mode;
        }
    }

    public String unit() {
        return attributes.optString("unit_of_measurement", "");
    }

    public String formattedValueWithUnit() {
        if (isUnavailable()) return "--";
        String u = unit();
        if (!u.isEmpty()) {
            return state + " " + u;
        }
        return displayStateCn();
    }

    public static String translateHvacMode(String mode) {
        if (mode == null) return "--";
        switch (mode.toLowerCase(Locale.US)) {
            case "off": return "关闭";
            case "cool": return "制冷";
            case "heat": return "制热";
            case "dry": return "除湿";
            case "fan_only": return "送风";
            case "auto": return "自动";
            case "heat_cool": return "温控";
            default: return mode;
        }
    }

    public String displayStateCn() {
        String s = state.toLowerCase(Locale.US);
        switch (s) {
            case "on":
                if ("light".equals(domain) && attributes.has("brightness") && !attributes.isNull("brightness")) {
                    return "开启 · " + brightnessPct() + "%";
                }
                return "开启";
            case "off": return "关闭";
            case "open": return "已打开";
            case "opening": return "打开中";
            case "closed": return "已关闭";
            case "closing": return "关闭中";
            case "locked": return "已锁定";
            case "unlocked": return "已解锁";
            case "playing": return "播放中";
            case "paused": return "已暂停";
            case "idle": return "空闲";
            case "standby": return "待机";
            case "buffering": return "缓冲中";
            case "cool": return "制冷";
            case "heat": return "制热";
            case "dry": return "除湿";
            case "fan_only": return "送风";
            case "auto": return "自动";
            case "running": return "运行中";
            case "washing": return "洗涤中";
            case "rinsing": return "漂洗中";
            case "spinning": return "脱水中";
            case "drying": return "烘干中";
            case "finished":
            case "done": return "已完成";
            case "delay": return "预约中";
            case "unavailable": return "离线";
            case "unknown": return "未知";
            default:
                String u = unit();
                return u.isEmpty() ? state : (state + " " + u);
        }
    }
}
