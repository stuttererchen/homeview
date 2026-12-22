package io.github.stuttererchen.homeview.standby;

import android.content.Context;
import android.icu.util.ChineseCalendar;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import io.github.stuttererchen.homeview.PanelProfile;
import io.github.stuttererchen.homeview.ha.EntityAutoDiscovery;
import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.StateStore;
import io.github.stuttererchen.homeview.ui.ApplianceHelper;
import io.github.stuttererchen.homeview.ui.MediaNowPlayingHelper;

/**
 * Pure-native generic StandBy data model:
 * - Auto-discovers Home Assistant entities via EntityAutoDiscovery (with optional PanelProfile overrides).
 * - Evaluates priority Alerts (door unlocked / unhealthy PM2.5) and Live Activities
 *   (active Vacuums, active Media Players / Game Consoles, Air Purifiers).
 * - Formats Gregorian + native Chinese Lunar date without WebView/Intl.
 */
public final class StandbyModel {
    public static final String ENT_SUN = "sun.sun";

    public static final int TONE_LOCK = 0;
    public static final int TONE_WARM = 1;
    public static final int TONE_SKY = 2;
    public static final int TONE_HEAT = 3;
    public static final int TONE_ALERT = 4;
    public static final int TONE_CALM = 5;

    public static final String ROUTE_OVERVIEW_PREFIX = "route:overview:";
    public static final String ROUTE_OVERVIEW_ENV = ROUTE_OVERVIEW_PREFIX + "0";
    public static final String ROUTE_OVERVIEW_LIGHTS = ROUTE_OVERVIEW_PREFIX + "1";
    public static final String ROUTE_HOME_SCENES = "route:home:scenes";

    public static final int LIVE_TONE_ACTIVE = 0;
    public static final int LIVE_TONE_DRY_PAUSED = 1;
    public static final int LIVE_TONE_DONE = 2;
    public static final int LIVE_TONE_MEDIA = 3;

    public static final int HDMI_DEVICE_NONE = 0;
    public static final int HDMI_DEVICE_SWITCH = 1;
    public static final int HDMI_DEVICE_APPLE_TV = 2;
    public static final int HDMI_DEVICE_XBOX = 3;
    public static final int HDMI_DEVICE_TV = 4;

    private static volatile int debugTvHdmiOverride = 0;

    public static void setDebugTvHdmiOverride(int mode) {
        debugTvHdmiOverride = mode;
    }

    public static int getDebugTvHdmiOverride() {
        return debugTvHdmiOverride;
    }

    public static final class LiveActivityItem {
        public String entityId;
        public String mdiIcon;
        public int tone;
        public int hdmiDevice;
        public String name;
        public String sub;
        public String badge;
        public String big;
        public String unit;
        public String meta;
        public int pct;
    }

    private static final String[] WK_LONG = {
            "", "星期日", "星期一", "星期二", "星期三", "星期四", "星期五", "星期六"
    };
    private static final String[] CN_MONTHS = {
            "正月", "二月", "三月", "四月", "五月", "六月",
            "七月", "八月", "九月", "十月", "冬月", "腊月"
    };
    private static final String[] CN_DAYS = {
            "", "初一", "初二", "初三", "初四", "初五", "初六", "初七", "初八", "初九", "十",
            "十一", "十二", "十三", "十四", "十五", "十六", "十七", "十八", "十九", "二十",
            "廿一", "廿二", "廿三", "廿四", "廿五", "廿六", "廿七", "廿八", "廿九", "三十"
    };

    private final Context appContext;

    // Environment & Climate
    public boolean sunBelowHorizon = false;
    public String primaryRoomLabel = "室内";
    public String outdoorTempStr = "--°";
    public String livingTempStr = "--°";
    public String livingHumStr = "--%";
    public boolean presenceOn = false;
    public double luxVal = Double.NaN;

    // Smart Stack Slide 1 (Additional Rooms)
    public final String[] roomLabels = {"房间 1", "房间 2", "房间 3"};
    public String masterTempStr = "--°";
    public String masterHumStr = "--%";
    public String secondTempStr = "--°";
    public String secondHumStr = "--%";
    public String bathTempStr = "--°";
    public String bathHumStr = "--%";

    // Air Quality
    public String pm25Str = "--";
    public String aqiLabel = "--";
    public int aqiPillColor = 0xFF30D158;
    public float aqiFraction = 0.08f;
    public boolean pmAlert = false;

    // 2x2 Calm Home Grid & Dynamic Routing Targets
    public String lockLabel = "门锁";
    public String lockIcon = "lock";
    public int lockTone = TONE_CALM;
    public boolean lockAlert = false;

    public String sceneLabel = "场景";
    public String sceneIcon = "tune-variant";
    public int sceneTone = TONE_CALM;

    public String purifierLabel = "空净";
    public int purifierTone = TONE_CALM;
    public String primaryPurifierId = ROUTE_OVERVIEW_ENV;
    public String primaryPurifierName = "全屋环境";

    public String lightsLabel = "照明";
    public int lightsTone = TONE_CALM;

    public String curtainLabel = "窗帘";
    public int curtainTone = TONE_CALM;
    public String primaryCurtainId = ROUTE_OVERVIEW_ENV;
    public String primaryCurtainName = "窗帘";

    public String acLabel = "空调";
    public int acTone = TONE_CALM;
    public boolean acLivingActive = false;
    public boolean acMasterActive = false;
    public String primaryAcId = ROUTE_OVERVIEW_ENV;
    public String primaryAcName = "空调";
    public int activeAcCount = 0;

    public boolean hasAlert = false;

    // Live Activities
    public final List<LiveActivityItem> liveActivities = new ArrayList<>();
    public final List<LiveActivityItem> mediaLiveActivities = new ArrayList<>();

    public StandbyModel() {
        this(null);
    }

    public StandbyModel(Context ctx) {
        this.appContext = ctx != null ? ctx.getApplicationContext() : null;
    }

    public void updateFromStore(StateStore store) {
        if (store == null) return;
        PanelProfile profile = appContext != null ? PanelProfile.get(appContext) : null;

        // 1. Outdoor & Sun
        EntityState sunObj = store.get(ENT_SUN);
        sunBelowHorizon = (sunObj != null && "below_horizon".equalsIgnoreCase(sunObj.state));
        double outT = EntityAutoDiscovery.readOutdoorTemp(store, profile);
        outdoorTempStr = Double.isNaN(outT) ? "--°" : String.format(Locale.US, "%.1f°", outT);

        // 2. Primary Indoor Temp / Hum + Presence + Lux
        EntityState priT = EntityAutoDiscovery.findPrimaryIndoorTemp(store, profile);
        EntityState priH = EntityAutoDiscovery.findPrimaryIndoorHumidity(store, profile);
        double livT = validNum(priT);
        double livH = validNum(priH);
        livingTempStr = Double.isNaN(livT) ? "--°" : String.format(Locale.US, "%.1f°", livT);
        livingHumStr = Double.isNaN(livH) ? "--%" : (Math.round(livH) + "%");
        if (priT != null && !priT.friendlyName().isEmpty()) {
            primaryRoomLabel = shortenSensorRoomName(priT.friendlyName(), "室内");
        } else {
            primaryRoomLabel = "室内";
        }

        EntityState pres = EntityAutoDiscovery.findPresenceSensor(store, profile);
        presenceOn = (pres != null && pres.isOn());
        double nlx = validNum(EntityAutoDiscovery.findLuxSensor(store, profile));
        if (!Double.isNaN(nlx)) luxVal = nlx;

        // 3. Additional Rooms (Smart Stack Slide 1)
        List<EntityState> temps = EntityAutoDiscovery.findTemperatureSensors(store, profile);
        List<EntityState> hums = EntityAutoDiscovery.findHumiditySensors(store);
        List<EntityState> extraTemps = new ArrayList<>();
        for (EntityState ts : temps) {
            if (priT != null && ts.entityId.equals(priT.entityId)) continue;
            extraTemps.add(ts);
        }
        String[] tVals = {"--°", "--°", "--°"};
        String[] hVals = {"--%", "--%", "--%"};
        for (int i = 0; i < 3; i++) {
            if (i < extraTemps.size()) {
                EntityState ts = extraTemps.get(i);
                roomLabels[i] = shortenSensorRoomName(ts.friendlyName(), "房间 " + (i + 1));
                double tv = validNum(ts);
                tVals[i] = Double.isNaN(tv) ? "--°" : String.format(Locale.US, "%.1f°", tv);
                EntityState matchedH = findMatchingHumidity(ts, hums);
                double hv = validNum(matchedH);
                hVals[i] = Double.isNaN(hv) ? "--%" : (Math.round(hv) + "%");
            } else {
                roomLabels[i] = "房间 " + (i + 1);
            }
        }
        masterTempStr = tVals[0];
        masterHumStr = hVals[0];
        secondTempStr = tVals[1];
        secondHumStr = hVals[1];
        bathTempStr = tVals[2];
        bathHumStr = hVals[2];

        // 4. PM2.5 / AQI
        double pm = validNum(EntityAutoDiscovery.findPm25Sensor(store, profile));
        pmAlert = false;
        if (!Double.isNaN(pm)) {
            int p = (int) Math.round(pm);
            pm25Str = String.valueOf(p);
            if (p <= 35) {
                aqiLabel = "优";
                aqiPillColor = 0xFF30D158;
            } else if (p <= 75) {
                aqiLabel = "良";
                aqiPillColor = 0xFFFFD60A;
            } else if (p <= 115) {
                aqiLabel = "轻度污染";
                aqiPillColor = 0xFFFF9F0A;
            } else if (p <= 150) {
                aqiLabel = "中度污染";
                aqiPillColor = 0xFFFF6961;
                pmAlert = true;
            } else {
                aqiLabel = "重度污染";
                aqiPillColor = 0xFFFF453A;
                pmAlert = true;
            }
            aqiFraction = Math.max(0.03f, Math.min(0.97f, p / 200.0f));
        } else {
            pm25Str = "--";
            aqiLabel = "--";
            aqiFraction = 0.08f;
        }

        // 5. Lock
        EntityState lock = EntityAutoDiscovery.findPrimaryLock(store, profile);
        lockAlert = false;
        if (lock != null && !lock.isUnavailable()) {
            if (lock.isOn()) {
                lockLabel = "已开锁";
                lockIcon = "lock-open";
                lockTone = TONE_ALERT;
                lockAlert = true;
            } else {
                lockLabel = "已锁";
                lockIcon = "lock";
                lockTone = TONE_LOCK;
            }
        } else {
            lockLabel = "门锁";
            lockIcon = "lock";
            lockTone = TONE_CALM;
        }

        // 6. Scene tile
        List<EntityState> scenes = EntityAutoDiscovery.findScenes(store);
        sceneLabel = scenes.isEmpty() ? "场景" : (scenes.size() + " 场景");
        sceneIcon = "tune-variant";
        sceneTone = TONE_CALM;

        // 7. Lights
        int lightsOn = 0;
        for (EntityState l : EntityAutoDiscovery.findAllLights(store, profile)) {
            if (l.isOn()) lightsOn++;
        }
        if (lightsOn > 0) {
            lightsLabel = lightsOn + " 盏";
            lightsTone = TONE_WARM;
        } else {
            lightsLabel = "照明";
            lightsTone = TONE_CALM;
        }

        // 8. Curtain / Cover
        EntityState cov = EntityAutoDiscovery.findPrimaryCover(store, profile);
        if (cov != null && !cov.isUnavailable()) {
            primaryCurtainId = cov.entityId;
            primaryCurtainName = cov.friendlyName().isEmpty() ? "窗帘" : cov.friendlyName();
            int pos = cov.coverPosition();
            if (cov.isOn() && pos > 0) {
                curtainLabel = pos >= 98 ? "已开" : (pos + "%");
                curtainTone = TONE_WARM;
            } else {
                curtainLabel = "窗帘";
                curtainTone = TONE_CALM;
            }
        } else {
            primaryCurtainId = ROUTE_OVERVIEW_ENV;
            primaryCurtainName = "窗帘";
            curtainLabel = "窗帘";
            curtainTone = TONE_CALM;
        }

        // 9. Climate / AC
        List<EntityState> climates = EntityAutoDiscovery.findByDomain(store, "climate");
        EntityState firstOnAc = null;
        int onAcCount = 0;
        for (EntityState ac : climates) {
            if (ac.isOn()) {
                onAcCount++;
                if (firstOnAc == null) firstOnAc = ac;
            }
        }
        activeAcCount = onAcCount;
        acLivingActive = onAcCount >= 1;
        acMasterActive = onAcCount >= 2;
        EntityState primaryAc = firstOnAc != null ? firstOnAc : EntityAutoDiscovery.findPrimaryClimate(store, profile);
        if (primaryAc != null) {
            primaryAcId = primaryAc.entityId;
            primaryAcName = primaryAc.friendlyName().isEmpty() ? "空调" : primaryAc.friendlyName();
        } else {
            primaryAcId = ROUTE_OVERVIEW_ENV;
            primaryAcName = "全屋环境";
        }
        if (firstOnAc != null) {
            double t = firstOnAc.targetTemperature();
            acLabel = !Double.isNaN(t) ? (Math.round(t) + "°") : firstOnAc.displayStateCn();
            acTone = "heat".equalsIgnoreCase(firstOnAc.state) ? TONE_HEAT : TONE_SKY;
        } else {
            acLabel = "空调";
            acTone = TONE_CALM;
        }

        // 10. Air Purifier / Fan
        List<EntityState> fans = EntityAutoDiscovery.findByDomain(store, "fan");
        EntityState pur = fans.isEmpty() ? null : fans.get(0);
        if (pur != null) {
            primaryPurifierId = pur.entityId;
            primaryPurifierName = pur.friendlyName().isEmpty() ? "风扇/空净" : pur.friendlyName();
            if (pur.isOn()) {
                purifierLabel = "运行中";
                purifierTone = TONE_SKY;
            } else {
                purifierLabel = "空净";
                purifierTone = TONE_CALM;
            }
        } else {
            primaryPurifierId = ROUTE_OVERVIEW_ENV;
            primaryPurifierName = "全屋环境";
            purifierLabel = "空净";
            purifierTone = TONE_CALM;
        }

        hasAlert = lockAlert || pmAlert;
        evaluateLiveActivities(store, System.currentTimeMillis());
    }

    public boolean evaluateLiveActivities(StateStore store) {
        return evaluateLiveActivities(store, System.currentTimeMillis());
    }

    public boolean evaluateLiveActivities(StateStore store, long nowMs) {
        if (store == null) return false;

        List<LiveActivityItem> nextAppliances = new ArrayList<>();
        List<LiveActivityItem> nextMedia = new ArrayList<>();

        // Active Vacuums
        for (EntityState vac : EntityAutoDiscovery.findByDomain(store, "vacuum")) {
            if (ApplianceHelper.isVacuumActive(vac.state, "", false)) {
                LiveActivityItem it = new LiveActivityItem();
                it.entityId = vac.entityId;
                it.mdiIcon = "robot-vacuum";
                it.tone = LIVE_TONE_ACTIVE;
                it.name = vac.friendlyName().isEmpty() ? "扫地机器人" : vac.friendlyName();
                it.sub = ApplianceHelper.translateVacuumStatus("", vac.state);
                it.badge = "清扫中";
                int bat = vac.attributes.optInt("battery_level", -1);
                it.big = bat >= 0 ? String.valueOf(bat) : "运行";
                it.unit = bat >= 0 ? "% 电量" : "";
                it.meta = "";
                it.pct = bat >= 0 ? bat : 50;
                nextAppliances.add(it);
            }
        }

        // Active Media Players
        for (EntityState mp : EntityAutoDiscovery.findByDomain(store, "media_player")) {
            if (mp == null || mp.isUnavailable() || !mp.isOn()) continue;
            MediaNowPlayingHelper.NowPlayingInfo info = MediaNowPlayingHelper.resolve(store, mp.entityId);
            int hdmi = detectTvHdmiDevice(mp.currentSource());
            boolean show = info.activePlaying || info.activePaused || hdmi != HDMI_DEVICE_NONE;
            if (!show) continue;

            LiveActivityItem it = new LiveActivityItem();
            it.entityId = mp.entityId;
            it.mdiIcon = isTvLike(mp) ? "television" : "speaker-wireless";
            it.tone = LIVE_TONE_MEDIA;
            it.hdmiDevice = hdmi;
            it.name = mp.friendlyName().isEmpty() ? mp.entityId : mp.friendlyName();
            it.sub = !info.contentSummary.isEmpty() ? info.contentSummary : info.stateLabel;
            it.badge = info.activePlaying ? "播放中" : (info.activePaused ? "已暂停" : "已开启");
            double vol = mp.attributes.optDouble("volume_level", -1.0);
            if (vol >= 0.0 && vol <= 1.0) {
                int vPct = (int) Math.round(vol * 100.0);
                it.big = vPct + "%";
                it.unit = "当前音量";
                it.pct = vPct;
            } else {
                it.big = info.activePlaying ? "▶" : "❚❚";
                it.unit = "";
                it.pct = info.activePlaying ? 100 : 40;
            }
            String src = mp.currentSource().trim();
            it.meta = (!src.isEmpty() && !"null".equalsIgnoreCase(src)) ? src : "";
            nextMedia.add(it);
            if (nextMedia.size() >= 3) break;
        }

        boolean changed = !sameItems(liveActivities, nextAppliances)
                || !sameItems(mediaLiveActivities, nextMedia);
        if (changed) {
            liveActivities.clear();
            liveActivities.addAll(nextAppliances);
            mediaLiveActivities.clear();
            mediaLiveActivities.addAll(nextMedia);
        }
        return changed;
    }

    public static int detectTvHdmiDevice(String rawSource) {
        if (rawSource == null) return HDMI_DEVICE_NONE;
        String s = rawSource.trim().toLowerCase(Locale.US);
        if (s.contains("switch") || s.contains("nintendo") || s.contains("ns2")) return HDMI_DEVICE_SWITCH;
        if (s.contains("apple tv") || s.contains("appletv")) return HDMI_DEVICE_APPLE_TV;
        if (s.contains("xbox")) return HDMI_DEVICE_XBOX;
        return HDMI_DEVICE_NONE;
    }

    public static String formatDateHeader(long nowMs) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(nowMs);
        int month = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int dow = cal.get(Calendar.DAY_OF_WEEK);
        String wk = (dow >= 1 && dow < WK_LONG.length) ? WK_LONG[dow] : "";

        String lunar = "";
        try {
            ChineseCalendar cc = new ChineseCalendar();
            cc.setTimeInMillis(nowMs);
            int lMonth = cc.get(ChineseCalendar.MONTH);
            int lDay = cc.get(ChineseCalendar.DAY_OF_MONTH);
            boolean leap = cc.get(ChineseCalendar.IS_LEAP_MONTH) != 0;
            if (lMonth >= 0 && lMonth < CN_MONTHS.length && lDay >= 1 && lDay < CN_DAYS.length) {
                lunar = " · 农历" + (leap ? "闰" : "") + CN_MONTHS[lMonth] + CN_DAYS[lDay];
            }
        } catch (Exception ignored) {
        }
        return month + "月" + day + "日 " + wk + lunar;
    }

    private static boolean isTvLike(EntityState mp) {
        String dc = mp.attributes.optString("device_class", "").toLowerCase(Locale.US);
        String low = (mp.entityId + " " + mp.friendlyName()).toLowerCase(Locale.US);
        return "tv".equals(dc) || low.contains("tv") || low.contains("电视") || low.contains("投影");
    }

    private static String shortenSensorRoomName(String raw, String fallback) {
        if (raw == null || raw.trim().isEmpty()) return fallback;
        String s = raw.trim()
                .replace("温度传感器", "")
                .replace("温湿度计", "")
                .replace("温度", "")
                .replace("Temperature", "")
                .replace("temperature", "")
                .trim();
        if (s.isEmpty()) return fallback;
        return s.length() > 6 ? s.substring(0, 6) : s;
    }

    private static EntityState findMatchingHumidity(EntityState tempSensor, List<EntityState> hums) {
        if (tempSensor == null || hums == null || hums.isEmpty()) return null;
        String tPrefix = tempSensor.entityId.replace("temperature", "").replace("_temp", "");
        String tRoom = shortenSensorRoomName(tempSensor.friendlyName(), "");
        for (EntityState h : hums) {
            if (h.entityId.startsWith(tPrefix.substring(0, Math.min(18, tPrefix.length())))) {
                return h;
            }
            if (!tRoom.isEmpty() && h.friendlyName().contains(tRoom)) {
                return h;
            }
        }
        return null;
    }

    private static double validNum(EntityState st) {
        if (st == null || st.isUnavailable()) return Double.NaN;
        return st.numericState();
    }

    private static boolean sameItems(List<LiveActivityItem> a, List<LiveActivityItem> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            LiveActivityItem x = a.get(i);
            LiveActivityItem y = b.get(i);
            if (!eq(x.entityId, y.entityId) || !eq(x.name, y.name) || !eq(x.sub, y.sub)
                    || !eq(x.badge, y.badge) || !eq(x.big, y.big) || x.pct != y.pct) {
                return false;
            }
        }
        return true;
    }

    private static boolean eq(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }
}
