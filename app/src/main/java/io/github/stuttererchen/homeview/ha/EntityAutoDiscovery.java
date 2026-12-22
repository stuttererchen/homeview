package io.github.stuttererchen.homeview.ha;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.stuttererchen.homeview.PanelProfile;

/**
 * Automatic Home Assistant entity discovery & fallback Lovelace dashboard generator.
 * Allows HomeView to work out of the box on any Home Assistant instance with zero
 * hardcoded personal entity IDs, while respecting optional PanelProfile overrides.
 */
public final class EntityAutoDiscovery {

    private EntityAutoDiscovery() {}

    public static List<EntityState> findAllLights(StateStore store, PanelProfile profile) {
        List<EntityState> out = new ArrayList<>();
        if (store == null) return out;
        for (EntityState st : store.allStates()) {
            if (st == null || st.entityId == null) continue;
            if ("light".equals(st.domain) || (profile != null && profile.isLightSwitchOverride(st.entityId))) {
                out.add(st);
            }
        }
        sortByFriendlyName(out);
        return out;
    }

    public static List<EntityState> findByDomain(StateStore store, String domain) {
        List<EntityState> out = new ArrayList<>();
        if (store == null || domain == null) return out;
        for (EntityState st : store.allStates()) {
            if (st != null && domain.equals(st.domain)) {
                out.add(st);
            }
        }
        sortByFriendlyName(out);
        return out;
    }

    public static List<EntityState> findTemperatureSensors(StateStore store, PanelProfile profile) {
        List<EntityState> out = new ArrayList<>();
        if (store == null) return out;
        if (profile != null && !profile.tempSensors.isEmpty()) {
            for (String eid : profile.tempSensors) {
                EntityState st = store.get(eid);
                if (st != null) out.add(st);
            }
            if (!out.isEmpty()) return out;
        }
        String outdoorId = findOutdoorTempEntityId(store, profile);
        for (EntityState st : store.allStates()) {
            if (st == null || !"sensor".equals(st.domain)) continue;
            if (st.entityId.equals(outdoorId)) continue;
            if (isTemperatureSensor(st) && !isOutdoorKeyword(st)) {
                out.add(st);
            }
        }
        sortByFriendlyName(out);
        return out;
    }

    public static List<EntityState> findHumiditySensors(StateStore store) {
        List<EntityState> out = new ArrayList<>();
        if (store == null) return out;
        for (EntityState st : store.allStates()) {
            if (st != null && "sensor".equals(st.domain) && isHumiditySensor(st) && !isOutdoorKeyword(st)) {
                out.add(st);
            }
        }
        sortByFriendlyName(out);
        return out;
    }

    public static EntityState findPrimaryIndoorTemp(StateStore store, PanelProfile profile) {
        if (store == null) return null;
        if (profile != null && !profile.indoorTempEntity.isEmpty()) {
            EntityState st = store.get(profile.indoorTempEntity);
            if (st != null) return st;
        }
        List<EntityState> list = findTemperatureSensors(store, profile);
        for (EntityState st : list) {
            if (!st.isUnavailable() && !Double.isNaN(st.numericState())) return st;
        }
        return list.isEmpty() ? null : list.get(0);
    }

    public static EntityState findPrimaryIndoorHumidity(StateStore store, PanelProfile profile) {
        if (store == null) return null;
        if (profile != null && !profile.indoorHumidityEntity.isEmpty()) {
            EntityState st = store.get(profile.indoorHumidityEntity);
            if (st != null) return st;
        }
        List<EntityState> list = findHumiditySensors(store);
        for (EntityState st : list) {
            if (!st.isUnavailable() && !Double.isNaN(st.numericState())) return st;
        }
        return list.isEmpty() ? null : list.get(0);
    }

    public static String findOutdoorTempEntityId(StateStore store, PanelProfile profile) {
        if (store == null) return "";
        if (profile != null && !profile.outdoorTempEntity.isEmpty()) {
            return profile.outdoorTempEntity;
        }
        for (EntityState st : store.allStates()) {
            if (st == null || !"sensor".equals(st.domain)) continue;
            if (isTemperatureSensor(st) && isOutdoorKeyword(st)) {
                return st.entityId;
            }
        }
        EntityState weather = findWeatherEntity(store, profile);
        return weather != null ? weather.entityId : "";
    }

    public static double readOutdoorTemp(StateStore store, PanelProfile profile) {
        if (store == null) return Double.NaN;
        if (profile != null && !profile.outdoorTempEntity.isEmpty()) {
            EntityState st = store.get(profile.outdoorTempEntity);
            if (st != null && !st.isUnavailable()) {
                double v = st.numericState();
                if (!Double.isNaN(v)) return v;
                double attrT = st.attributes.optDouble("temperature", Double.NaN);
                if (!Double.isNaN(attrT)) return attrT;
            }
        }
        for (EntityState st : store.allStates()) {
            if (st == null || !"sensor".equals(st.domain) || st.isUnavailable()) continue;
            if (isTemperatureSensor(st) && isOutdoorKeyword(st)) {
                double v = st.numericState();
                if (!Double.isNaN(v)) return v;
            }
        }
        EntityState weather = findWeatherEntity(store, profile);
        if (weather != null && !weather.isUnavailable()) {
            return weather.attributes.optDouble("temperature", Double.NaN);
        }
        return Double.NaN;
    }

    public static EntityState findWeatherEntity(StateStore store, PanelProfile profile) {
        if (store == null) return null;
        if (profile != null && !profile.weatherEntity.isEmpty()) {
            EntityState st = store.get(profile.weatherEntity);
            if (st != null) return st;
        }
        for (EntityState st : store.allStates()) {
            if (st != null && "weather".equals(st.domain)) return st;
        }
        return null;
    }

    public static EntityState findPresenceSensor(StateStore store, PanelProfile profile) {
        if (store == null) return null;
        if (profile != null && !profile.presenceEntity.isEmpty()) {
            return store.get(profile.presenceEntity);
        }
        for (EntityState st : store.allStates()) {
            if (st == null || !"binary_sensor".equals(st.domain)) continue;
            String dc = st.attributes.optString("device_class", "").toLowerCase(Locale.US);
            if ("occupancy".equals(dc) || "presence".equals(dc) || "motion".equals(dc)) {
                return st;
            }
        }
        return null;
    }

    public static List<EntityState> findAllPresenceSensors(StateStore store) {
        List<EntityState> out = new ArrayList<>();
        if (store == null) return out;
        for (EntityState st : store.allStates()) {
            if (st == null || !"binary_sensor".equals(st.domain)) continue;
            String dc = st.attributes.optString("device_class", "").toLowerCase(Locale.US);
            if ("occupancy".equals(dc) || "presence".equals(dc) || "motion".equals(dc)) {
                out.add(st);
            }
        }
        sortByFriendlyName(out);
        return out;
    }

    public static EntityState findLuxSensor(StateStore store, PanelProfile profile) {
        if (store == null) return null;
        if (profile != null && !profile.luxEntity.isEmpty()) {
            return store.get(profile.luxEntity);
        }
        for (EntityState st : store.allStates()) {
            if (st == null || !"sensor".equals(st.domain)) continue;
            String dc = st.attributes.optString("device_class", "").toLowerCase(Locale.US);
            String u = st.unit().toLowerCase(Locale.US);
            if ("illuminance".equals(dc) || "lx".equals(u) || "lux".equals(u)) {
                return st;
            }
        }
        return null;
    }

    public static EntityState findPm25Sensor(StateStore store, PanelProfile profile) {
        if (store == null) return null;
        if (profile != null && !profile.pm25Entity.isEmpty()) {
            return store.get(profile.pm25Entity);
        }
        for (EntityState st : store.allStates()) {
            if (st == null || !"sensor".equals(st.domain)) continue;
            String dc = st.attributes.optString("device_class", "").toLowerCase(Locale.US);
            String eid = st.entityId.toLowerCase(Locale.US);
            if ("pm25".equals(dc) || eid.contains("pm25") || eid.contains("pm2_5")) {
                return st;
            }
        }
        return null;
    }

    public static EntityState findPrimaryLock(StateStore store, PanelProfile profile) {
        if (store == null) return null;
        if (profile != null && !profile.lockEntity.isEmpty()) {
            EntityState st = store.get(profile.lockEntity);
            if (st != null) return st;
        }
        List<EntityState> locks = findByDomain(store, "lock");
        return locks.isEmpty() ? null : locks.get(0);
    }

    public static EntityState findLockBattery(StateStore store, PanelProfile profile, EntityState lock) {
        if (store == null) return null;
        if (profile != null && !profile.lockBatteryEntity.isEmpty()) {
            EntityState st = store.get(profile.lockBatteryEntity);
            if (st != null) return st;
        }
        if (lock == null) return null;
        String lockName = lock.friendlyName().toLowerCase(Locale.US);
        for (EntityState st : store.allStates()) {
            if (st == null || !"sensor".equals(st.domain)) continue;
            String dc = st.attributes.optString("device_class", "").toLowerCase(Locale.US);
            if (!"battery".equals(dc)) continue;
            String low = (st.entityId + " " + st.friendlyName()).toLowerCase(Locale.US);
            if (low.contains("lock") || low.contains("门锁") || (!lockName.isEmpty() && low.contains(lockName))) {
                return st;
            }
        }
        return null;
    }

    public static EntityState findPrimaryCover(StateStore store, PanelProfile profile) {
        if (store == null) return null;
        if (profile != null && !profile.curtainEntity.isEmpty()) {
            EntityState st = store.get(profile.curtainEntity);
            if (st != null) return st;
        }
        List<EntityState> covers = findByDomain(store, "cover");
        return covers.isEmpty() ? null : covers.get(0);
    }

    public static EntityState findPrimaryClimate(StateStore store, PanelProfile profile) {
        if (store == null) return null;
        if (profile != null && !profile.primaryClimateEntity.isEmpty()) {
            EntityState st = store.get(profile.primaryClimateEntity);
            if (st != null) return st;
        }
        List<EntityState> list = findByDomain(store, "climate");
        for (EntityState st : list) {
            if (st.isOn()) return st;
        }
        return list.isEmpty() ? null : list.get(0);
    }

    public static List<EntityState> findScenes(StateStore store) {
        List<EntityState> out = findByDomain(store, "scene");
        if (out.isEmpty()) {
            out = findByDomain(store, "script");
        }
        return out;
    }

    public static boolean isTemperatureSensor(EntityState st) {
        if (st == null) return false;
        String dc = st.attributes.optString("device_class", "").toLowerCase(Locale.US);
        String u = st.unit();
        if ("temperature".equals(dc)) return true;
        return "°C".equals(u) || "℃".equals(u) || "°F".equals(u);
    }

    public static boolean isHumiditySensor(EntityState st) {
        if (st == null) return false;
        String dc = st.attributes.optString("device_class", "").toLowerCase(Locale.US);
        if ("humidity".equals(dc)) return true;
        String low = st.entityId.toLowerCase(Locale.US);
        return "%".equals(st.unit()) && (low.contains("humidity") || low.contains("hum"));
    }

    private static boolean isOutdoorKeyword(EntityState st) {
        String low = (st.entityId + " " + st.friendlyName()).toLowerCase(Locale.US);
        return low.contains("outdoor") || low.contains("outside") || low.contains("exterior")
                || low.contains("室外") || low.contains("户外") || low.contains("天气");
    }

    /**
     * Generates a clean multi-tab Lovelace JSON structure directly from live Home Assistant states
     * when the user hasn't created a custom Lovelace dashboard yet.
     */
    public static JSONObject buildAutoDashboard(StateStore store, PanelProfile profile) {
        JSONObject root = new JSONObject();
        JSONArray views = new JSONArray();
        if (store == null || store.size() == 0) {
            try {
                root.put("title", "HomeView");
                root.put("views", views);
            } catch (Exception ignored) {}
            return root;
        }

        List<EntityState> lights = findAllLights(store, profile);
        List<EntityState> climates = findByDomain(store, "climate");
        List<EntityState> covers = findByDomain(store, "cover");
        List<EntityState> fans = findByDomain(store, "fan");
        List<EntityState> locks = findByDomain(store, "lock");
        List<EntityState> waterHeaters = findByDomain(store, "water_heater");
        List<EntityState> vacuums = findByDomain(store, "vacuum");
        List<EntityState> media = findByDomain(store, "media_player");
        List<EntityState> switches = new ArrayList<>();
        for (EntityState st : findByDomain(store, "switch")) {
            if (st.entityId.startsWith("switch.adaptive_lighting_")) continue;
            if (profile != null && profile.isLightSwitchOverride(st.entityId)) continue;
            switches.add(st);
        }

        try {
            root.put("title", "HomeView");

            // Tab 1: 首页 (Overview: primary lights + comfort + security)
            JSONObject homeView = new JSONObject();
            homeView.put("title", "首页");
            homeView.put("path", "home");
            homeView.put("icon", "mdi:home");
            JSONArray homeSecs = new JSONArray();

            if (!lights.isEmpty()) {
                JSONArray cards = new JSONArray();
                cards.put(makeSeparator("照明控制", "mdi:lightbulb-group"));
                int lim = Math.min(lights.size(), 12);
                for (int i = 0; i < lim; i++) {
                    cards.put(makeLightCard(lights.get(i)));
                }
                homeSecs.put(makeSection(cards));
            }

            JSONArray comfortCards = new JSONArray();
            if (!climates.isEmpty() || !covers.isEmpty() || !fans.isEmpty() || !locks.isEmpty()) {
                comfortCards.put(makeSeparator("环境与安防", "mdi:thermostat"));
                for (EntityState c : climates) comfortCards.put(makeCard("climate", "", c.entityId, c.friendlyName(), "mdi:air-conditioner"));
                for (EntityState c : covers) comfortCards.put(makeCard("cover", "", c.entityId, c.friendlyName(), "mdi:curtains"));
                for (EntityState f : fans) comfortCards.put(makeCard("button", "switch", f.entityId, f.friendlyName(), "mdi:fan"));
                for (EntityState l : locks) comfortCards.put(makeCard("button", "state", l.entityId, l.friendlyName(), "mdi:shield-lock"));
                homeSecs.put(makeSection(comfortCards));
            }
            if (homeSecs.length() > 0) {
                homeView.put("sections", homeSecs);
                views.put(homeView);
            }

            // Tab 2: 灯光 (if many lights)
            if (lights.size() > 6) {
                JSONObject v = new JSONObject();
                v.put("title", "灯光");
                v.put("path", "lights");
                v.put("icon", "mdi:lightbulb");
                JSONArray secs = new JSONArray();
                JSONArray cards = new JSONArray();
                cards.put(makeSeparator("全部灯光", "mdi:lightbulb-group"));
                for (EntityState l : lights) cards.put(makeLightCard(l));
                secs.put(makeSection(cards));
                v.put("sections", secs);
                views.put(v);
            }

            // Tab 3: 家电与开关
            if (!vacuums.isEmpty() || !waterHeaters.isEmpty() || !switches.isEmpty()) {
                JSONObject v = new JSONObject();
                v.put("title", "设备");
                v.put("path", "devices");
                v.put("icon", "mdi:power-plug");
                JSONArray secs = new JSONArray();
                JSONArray cards = new JSONArray();
                cards.put(makeSeparator("家电与开关", "mdi:devices"));
                for (EntityState wh : waterHeaters) cards.put(makeCard("climate", "", wh.entityId, wh.friendlyName(), "mdi:water-boiler"));
                for (EntityState vac : vacuums) cards.put(makeCard("button", "state", vac.entityId, vac.friendlyName(), "mdi:robot-vacuum"));
                int swLim = Math.min(switches.size(), 18);
                for (int i = 0; i < swLim; i++) {
                    EntityState sw = switches.get(i);
                    cards.put(makeCard("button", "switch", sw.entityId, sw.friendlyName(), "mdi:power"));
                }
                secs.put(makeSection(cards));
                v.put("sections", secs);
                views.put(v);
            }

            // Tab 4: 影音
            if (!media.isEmpty()) {
                JSONObject v = new JSONObject();
                v.put("title", "影音");
                v.put("path", "media");
                v.put("icon", "mdi:television-play");
                JSONArray secs = new JSONArray();
                JSONArray cards = new JSONArray();
                cards.put(makeSeparator("影音媒体", "mdi:television-play"));
                for (EntityState mp : media) {
                    cards.put(makeCard("media-player", "", mp.entityId, mp.friendlyName(), "mdi:speaker-wireless"));
                }
                secs.put(makeSection(cards));
                v.put("sections", secs);
                views.put(v);
            }

            root.put("views", views);
        } catch (Exception ignored) {
        }
        return root;
    }

    private static JSONObject makeSection(JSONArray cards) throws Exception {
        JSONObject sec = new JSONObject();
        sec.put("type", "grid");
        sec.put("cards", cards);
        return sec;
    }

    private static JSONObject makeSeparator(String name, String icon) throws Exception {
        JSONObject sep = new JSONObject();
        sep.put("card_type", "separator");
        sep.put("name", name);
        sep.put("icon", icon);
        return sep;
    }

    private static JSONObject makeLightCard(EntityState st) throws Exception {
        boolean dimmable = st.attributes.has("brightness")
                || st.attributes.has("supported_color_modes")
                || st.attributes.has("color_temp_kelvin");
        return makeCard("button", dimmable ? "slider" : "switch", st.entityId, st.friendlyName(), "mdi:lightbulb");
    }

    private static JSONObject makeCard(String cardType, String buttonType, String entityId, String name, String icon) throws Exception {
        JSONObject c = new JSONObject();
        c.put("card_type", cardType);
        if (buttonType != null && !buttonType.isEmpty()) {
            c.put("button_type", buttonType);
        }
        c.put("entity", entityId);
        c.put("name", name != null && !name.isEmpty() ? name : entityId);
        c.put("icon", icon);
        return c;
    }

    private static void sortByFriendlyName(List<EntityState> list) {
        Collections.sort(list, new Comparator<EntityState>() {
            @Override
            public int compare(EntityState a, EntityState b) {
                String na = a.friendlyName();
                String nb = b.friendlyName();
                return na.compareToIgnoreCase(nb);
            }
        });
    }
}
