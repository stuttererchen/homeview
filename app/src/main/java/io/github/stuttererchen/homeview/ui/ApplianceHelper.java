package io.github.stuttererchen.homeview.ui;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Shared entity constants, state helpers, and Chinese label translations
 * for Washer (洗衣机) and Dishwasher (海尔洗碗机).
 */
public final class ApplianceHelper {
    public static final String WASHER_STATE = "";
    public static final String WASHER_LEFT = "";
    public static final String WASHER_COUNTDOWN = "";
    public static final String WASHER_PROGRAM = "";
    public static final String WASHER_OP_MODE = "";
    public static final String WASHER_WATER_TEMP = "";
    public static final String WASHER_DRYING_MODE = "";
    public static final String WASHER_SPIN_LEVEL = "";
    public static final String WASHER_RINSE_TIMES = "";
    public static final String WASHER_DETERGENT = "";
    public static final String WASHER_SOFTENER = "";
    public static final String WASHER_BTN_START = "";
    public static final String WASHER_BTN_PAUSE = "";
    public static final String WASHER_BTN_SHUTDOWN = "";

    public static final String DW_POWER = "";
    public static final String DW_RUN_STATE = "";
    public static final String DW_RUN_VAL = "启动";
    public static final String DW_PAUSE_VAL = "暂停";
    public static final String DW_RUNNING = "";
    public static final String DW_MIN = "";
    public static final String DW_HOUR = "";
    public static final String DW_STAGE = "";
    public static final String DW_PROGRAM = "";
    public static final String DW_PARTITION = "";

    public static final String DW_SW_DRY = "";
    public static final String DW_SW_DISINFECT = "";
    public static final String DW_SW_SPEED = "";
    public static final String DW_SW_QUIET = "";
    public static final String DW_SW_STORE = "";
    public static final String DW_SW_AUTODOOR = "";

    public static final String FRIDGE_COLD_TEMP = "";
    public static final String FRIDGE_FREEZE_TEMP = "";
    public static final String FRIDGE_VAR_TEMP = "";
    public static final String FRIDGE_COLD_TARGET = "";
    public static final String FRIDGE_FREEZE_TARGET = "";
    public static final String FRIDGE_MODE = "";
    public static final String FRIDGE_VAR_MODE = "";
    public static final String FRIDGE_DOOR_ALERT = "";
    public static final String FRIDGE_FAULT = "";

    public static final String[] FRIDGE_MODES = {"智能", "手动", "速冷", "速冻"};
    public static final String[] FRIDGE_VAR_MODES = {"干货", "母婴", "零度"};

    public static final String RICE_STATUS = "";
    public static final String RICE_FAULT = "";
    public static final String RICE_TOTAL = "";
    public static final String RICE_LEFT = "";
    public static final String RICE_KEEPWARM = "";
    public static final String RICE_PRE_LEFT = "";
    public static final String RICE_START_NOTIFY = "";
    public static final String RICE_CANCEL_BTN = "";
    public static final String PREF_RICE_MODE = "rice_selected_mode";

    public static final String[] RICE_MODE_LABELS = {"精煮饭", "快煮饭", "煮粥", "保温"};
    public static final int[] RICE_MODE_CODES = {2, 1, 3, 4};

    // Generic vacuum entity hooks (override via custom dashboard or PanelProfile if needed)
    public static final String VAC_ENTITY = "";
    public static final String VAC_STATUS = "";
    public static final String VAC_CLEANING = "";
    public static final String VAC_CHARGING = "";
    public static final String VAC_BATTERY = "";
    public static final String VAC_PROGRESS = "";
    public static final String VAC_AREA = "";
    public static final String VAC_TIME = "";
    public static final String VAC_ROOM = "";
    public static final String VAC_ERROR = "";
    public static final String VAC_DOCK_ERROR = "";
    public static final String VAC_DRY_LEFT = "";
    public static final String VAC_FILTER_LEFT = "";
    public static final String VAC_MAIN_BRUSH_LEFT = "";
    public static final String VAC_CLEAN_WATER = "";
    public static final String VAC_DIRTY_WATER = "";
    public static final String VAC_CLEANING_FLUID = "";
    public static final String VAC_WATER_SHORTAGE = "";
    public static final String VAC_CLEAN_MODE = "";
    public static final String VAC_MOP_INTENSITY = "";
    public static final String VAC_SW_WASH = "";
    public static final String VAC_SW_DRY = "";
    public static final String VAC_SW_EMPTY = "";
    public static final String VAC_SW_DND = "";

    public static final String[] VAC_ROUTINE_ENTITIES = {};
    public static final String[] VAC_ROUTINE_LABELS = {};
    public static final String[] VAC_CLEAN_MODES = {"smart_mode", "vac_and_mop", "vacuum", "mop"};
    public static final String[] VAC_CLEAN_MODE_LABELS = {"AI智能", "扫拖一体", "纯扫", "纯拖"};
    public static final String[] VAC_FAN_SPEEDS = {"smart_mode", "quiet", "balanced", "turbo", "max", "max_plus"};
    public static final String[] VAC_FAN_SPEED_LABELS = {"智能", "安静", "标准", "强力", "MAX", "MAX+"};
    public static final String[] VAC_DOCK_SW_ENTITIES = {};
    public static final String[] VAC_DOCK_SW_LABELS = {};

    // Water Purifier optional hooks
    public static final String WP_STATUS = "";
    public static final String WP_TDS_OUT = "";
    public static final String WP_TEMP = "";
    public static final String WP_PURE_OUT = "";
    public static final String WP_FAULT = "";
    public static final String WP_NO_OLD_MODE = "";
    public static final String WP_SW_HOLIDAY = "";
    public static final String WP_SW_ALARM = "";
    public static final String WP_BTN_STOP = "";
    public static final String WP_PPC_LIFE = "";
    public static final String WP_PPC_DAYS = "";
    public static final String WP_PPC_FLOW = "";
    public static final String WP_RO_LIFE = "";
    public static final String WP_RO_DAYS = "";
    public static final String WP_RO_FLOW = "";
    public static final String[] WP_MODES = {"默认", "水质优先", "节水优先"};

    // Electric Blanket optional hooks
    public static final String BLANKET_CLIMATE = "";
    public static final String BLANKET_POWER = "";
    public static final String BLANKET_AB_GEARS = "";
    public static final String BLANKET_MODE = "";
    public static final String BLANKET_HEAT_LEVEL = "";
    public static final String BLANKET_SW_ANTI_SCALD = "";
    public static final String BLANKET_SW_CHILD_LOCK = "";
    public static final String BLANKET_SW_AUTO_SCREEN_OFF = "";
    public static final String BLANKET_FAULT = "";
    public static final String[] BLANKET_MODES = {"普通", "除螨"};

    // Range Hood optional hooks
    public static final String HOOD_FAN = "";
    public static final String HOOD_POWER = "";
    public static final String HOOD_LIGHT = "";
    public static final String HOOD_PM25 = "";
    public static final String HOOD_DELAY_SW = "";
    public static final String HOOD_DELAY_MIN = "";
    public static final String HOOD_DELAY_LEFT = "";
    public static final String HOOD_TIMER_SW = "";
    public static final String HOOD_TIMER_MIN = "";
    public static final String HOOD_DRY_STATUS = "";
    public static final String HOOD_DRY_LEFT = "";
    public static final String HOOD_DRY_GUIDE = "";
    public static final String HOOD_DRY_START = "";
    public static final String HOOD_DRY_STOP = "";
    public static final String HOOD_GESTURE_SW = "";
    public static final String HOOD_FAULT = "";

    public static final String[] HOOD_SPEED_LABELS = {"低风", "中风", "高风", "超强"};
    public static final int[] HOOD_SPEED_PCTS = {25, 50, 75, 100};

    public static final String[] PRIMARY_WASHER_PROGRAMS = {
            "standard", "quick", "mixing", "cotton_linen",
            "bedding", "wool", "down", "silk",
            "underwear", "baby_care", "bath_towel", "deep_self_clean",
            "rinse_and_spin", "spin", "timed_drying", "air_refresh"
    };

    public static final String[] DW_PREFERRED_PROGRAMS = {
            "智能", "日常", "超快", "强力",
            "节能", "轻油", "玻璃", "果蔬",
            "海鲜", "爱婴洗", "夜洗", "微蒸汽",
            "烤盘", "自清洁"
    };

    private static final Map<String, String> WASHER_PROGRAMS_CN = new HashMap<>();
    static {
        WASHER_PROGRAMS_CN.put("standard", "标准洗");
        WASHER_PROGRAMS_CN.put("quick", "快洗");
        WASHER_PROGRAMS_CN.put("sanitize", "除菌洗");
        WASHER_PROGRAMS_CN.put("wool", "羊毛");
        WASHER_PROGRAMS_CN.put("air_refresh", "空气洗");
        WASHER_PROGRAMS_CN.put("custom", "自定义");
        WASHER_PROGRAMS_CN.put("bedding", "床品大件");
        WASHER_PROGRAMS_CN.put("down", "羽绒服");
        WASHER_PROGRAMS_CN.put("silk", "真丝");
        WASHER_PROGRAMS_CN.put("rinse_and_spin", "漂洗+脱水");
        WASHER_PROGRAMS_CN.put("spin", "单脱水");
        WASHER_PROGRAMS_CN.put("down_clean", "羽绒洗");
        WASHER_PROGRAMS_CN.put("baby_care", "婴童洗");
        WASHER_PROGRAMS_CN.put("anti_allergen", "抗过敏");
        WASHER_PROGRAMS_CN.put("sportswear", "运动服");
        WASHER_PROGRAMS_CN.put("night", "夜间洗");
        WASHER_PROGRAMS_CN.put("new_clothes", "新衣洗");
        WASHER_PROGRAMS_CN.put("shirts", "衬衫");
        WASHER_PROGRAMS_CN.put("synthetics", "化纤");
        WASHER_PROGRAMS_CN.put("underwear", "内衣");
        WASHER_PROGRAMS_CN.put("gentle", "轻柔洗");
        WASHER_PROGRAMS_CN.put("intensive", "强力洗");
        WASHER_PROGRAMS_CN.put("cotton_linen", "棉麻");
        WASHER_PROGRAMS_CN.put("season", "换季洗");
        WASHER_PROGRAMS_CN.put("warming", "暖衣");
        WASHER_PROGRAMS_CN.put("bra", "文胸");
        WASHER_PROGRAMS_CN.put("panties", "内裤");
        WASHER_PROGRAMS_CN.put("boiling_wash", "高温煮洗");
        WASHER_PROGRAMS_CN.put("soaking", "浸泡洗");
        WASHER_PROGRAMS_CN.put("socks", "袜子");
        WASHER_PROGRAMS_CN.put("towels", "毛巾");
        WASHER_PROGRAMS_CN.put("anti_mite", "除螨洗");
        WASHER_PROGRAMS_CN.put("exo_40_60", "节能40-60");
        WASHER_PROGRAMS_CN.put("twenty_c", "20℃冷水");
        WASHER_PROGRAMS_CN.put("t_shirts", "T恤");
        WASHER_PROGRAMS_CN.put("stain_removal", "特渍洗");
        WASHER_PROGRAMS_CN.put("small_things", "小件洗");
        WASHER_PROGRAMS_CN.put("mixing", "混合洗");
        WASHER_PROGRAMS_CN.put("bath_towel", "浴巾");
        WASHER_PROGRAMS_CN.put("jeans", "牛仔");
        WASHER_PROGRAMS_CN.put("outdoors", "户外服");
        WASHER_PROGRAMS_CN.put("timed_drying", "定时烘干");
        WASHER_PROGRAMS_CN.put("outdoor_jackets", "冲锋衣");
        WASHER_PROGRAMS_CN.put("yoga", "瑜伽服");
        WASHER_PROGRAMS_CN.put("quilt_drying", "烘被子");
        WASHER_PROGRAMS_CN.put("flax", "亚麻");
        WASHER_PROGRAMS_CN.put("suit", "西装");
        WASHER_PROGRAMS_CN.put("sport_shoes", "运动鞋");
        WASHER_PROGRAMS_CN.put("rack_drying", "支架烘");
        WASHER_PROGRAMS_CN.put("summer_quilt", "夏凉被");
        WASHER_PROGRAMS_CN.put("wind_breaker", "风衣");
        WASHER_PROGRAMS_CN.put("steam_care", "蒸汽护理");
        WASHER_PROGRAMS_CN.put("descaling", "除垢");
        WASHER_PROGRAMS_CN.put("deep_self_clean", "筒自洁");
        WASHER_PROGRAMS_CN.put("pet_care", "除宠毛");
        WASHER_PROGRAMS_CN.put("small_things_drying", "小件烘");
    }

    private ApplianceHelper() {}

    private static boolean nonEmptyEq(String expected, String actual) {
        return expected != null && !expected.isEmpty() && expected.equals(actual);
    }

    public static boolean isWasherEntity(String eid) {
        return nonEmptyEq(WASHER_STATE, eid);
    }

    public static boolean isDishwasherEntity(String eid, JSONObject cfg) {
        return nonEmptyEq(DW_POWER, eid) || (cfg != null && cfg.optJSONObject("appliance") != null);
    }

    public static boolean isFridgeEntity(String eid) {
        return nonEmptyEq(FRIDGE_COLD_TEMP, eid);
    }

    public static boolean isFridgeBoostMode(String mode) {
        return "速冷".equals(mode) || "速冻".equals(mode);
    }

    public static boolean isFridgeDoorOpen(String raw) {
        return raw != null && raw.contains("未关");
    }

    public static boolean isRiceCookerEntity(String eid) {
        return nonEmptyEq(RICE_STATUS, eid);
    }

    public static boolean isRiceActive(String st) {
        return "烹饪中".equals(st) || "预约中".equals(st) || "保温中".equals(st) || "设备异常".equals(st);
    }

    public static String riceModeLabel(int code) {
        for (int i = 0; i < RICE_MODE_CODES.length; i++) {
            if (RICE_MODE_CODES[i] == code) return RICE_MODE_LABELS[i];
        }
        return "精煮饭";
    }

    public static int durationMinutes(EntityState es) {
        if (es == null || es.state == null || es.isUnavailable()) return -1;
        String s = es.state.trim();
        if (s.isEmpty()) return -1;
        double val;
        try {
            val = Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return -1;
        }
        if (Double.isNaN(val) || val < 0.0) return -1;
        String unit = es.attributes.optString("unit_of_measurement", "").trim().toLowerCase(Locale.US);
        if ("s".equals(unit) || "sec".equals(unit) || "secs".equals(unit)
                || "second".equals(unit) || "seconds".equals(unit) || "秒".equals(unit)) {
            if (val <= 0.0) return 0;
            return Math.max(1, (int) Math.ceil(val / 60.0));
        }
        if ("h".equals(unit) || "hr".equals(unit) || "hrs".equals(unit)
                || "hour".equals(unit) || "hours".equals(unit) || "小时".equals(unit)) {
            return (int) Math.round(val * 60.0);
        }
        return (int) Math.round(val);
    }

    public static boolean isVacuumEntity(String eid) {
        return nonEmptyEq(VAC_ENTITY, eid);
    }

    public static boolean isWaterPurifierEntity(String eid) {
        return nonEmptyEq(WP_STATUS, eid);
    }

    public static boolean isWaterPurifierProducing(String status) {
        return "净水中".equals(status);
    }

    public static boolean isRangeHoodEntity(String eid) {
        return nonEmptyEq(HOOD_FAN, eid);
    }

    public static boolean isHoodDryCleaningActive(String status) {
        return "运行中".equals(status) || "等待中".equals(status);
    }

    public static boolean isHoodFault(String fault) {
        if (fault == null) return false;
        String f = fault.trim();
        return !f.isEmpty() && !"0".equals(f)
                && !"unavailable".equalsIgnoreCase(f) && !"unknown".equalsIgnoreCase(f);
    }

    public static String hoodSpeedLabel(int pct) {
        if (pct <= 0) return "";
        if (pct <= 25) return "低风";
        if (pct <= 50) return "中风";
        if (pct <= 75) return "高风";
        return "超强";
    }

    public static int hoodSpeedIndex(int pct) {
        if (pct <= 0) return -1;
        if (pct <= 25) return 0;
        if (pct <= 50) return 1;
        if (pct <= 75) return 2;
        return 3;
    }

    public static String formatHoodSecShort(int sec) {
        if (sec <= 0) return "";
        if (sec < 60) return sec + "秒";
        int m = sec / 60;
        int s = sec % 60;
        return s > 0 ? (m + "分" + s + "秒") : (m + "分");
    }

    public static boolean isVacuumError(String vacState, String status, String vacErr, String dockErr) {
        if ("error".equalsIgnoreCase(vacState) || "error".equalsIgnoreCase(status)
                || "charging_problem".equalsIgnoreCase(status)) {
            return true;
        }
        if (vacErr != null && !vacErr.isEmpty() && !"none".equalsIgnoreCase(vacErr)
                && !"unavailable".equalsIgnoreCase(vacErr) && !"unknown".equalsIgnoreCase(vacErr)) {
            return true;
        }
        if (dockErr != null && !dockErr.isEmpty() && !"ok".equalsIgnoreCase(dockErr)
                && !"none".equalsIgnoreCase(dockErr) && !"unavailable".equalsIgnoreCase(dockErr)
                && !"unknown".equalsIgnoreCase(dockErr)) {
            return true;
        }
        return false;
    }

    public static boolean isVacuumPaused(String vacState, String status) {
        return "paused".equalsIgnoreCase(vacState) || "paused".equalsIgnoreCase(status);
    }

    public static boolean isVacuumActive(String vacState, String status, boolean cleaningFlag) {
        if (cleaningFlag) return true;
        String vs = vacState != null ? vacState.trim().toLowerCase(Locale.US) : "";
        switch (vs) {
            case "cleaning":
            case "returning":
            case "spot_cleaning":
            case "segment_cleaning":
            case "zoned_cleaning":
            case "emptying_the_bin":
                return true;
        }
        String st = status != null ? status.trim().toLowerCase(Locale.US) : "";
        switch (st) {
            case "starting":
            case "cleaning":
            case "returning_home":
            case "spot_cleaning":
            case "docking":
            case "going_to_target":
            case "zoned_cleaning":
            case "segment_cleaning":
            case "emptying_the_bin":
            case "washing_the_mop":
            case "going_to_wash_the_mop":
            case "mapping":
            case "robot_status_mopping":
            case "clean_mop_cleaning":
            case "clean_mop_mopping":
            case "segment_mopping":
            case "segment_clean_mop_cleaning":
            case "segment_clean_mop_mopping":
            case "zoned_mopping":
            case "zoned_clean_mop_cleaning":
            case "zoned_clean_mop_mopping":
            case "back_to_dock_washing_duster":
                return true;
            default:
                return false;
        }
    }

    public static String translateVacuumStatus(String status, String vacState) {
        String key = (status != null && !status.isEmpty()
                && !"unavailable".equalsIgnoreCase(status) && !"unknown".equalsIgnoreCase(status))
                ? status.trim().toLowerCase(Locale.US)
                : (vacState != null ? vacState.trim().toLowerCase(Locale.US) : "");
        switch (key) {
            case "cleaning":
            case "segment_cleaning":
            case "zoned_cleaning":
                return "清扫中";
            case "starting":
                return "准备中";
            case "spot_cleaning":
                return "定点清扫";
            case "robot_status_mopping":
            case "segment_mopping":
            case "zoned_mopping":
                return "拖地中";
            case "clean_mop_cleaning":
            case "clean_mop_mopping":
            case "segment_clean_mop_cleaning":
            case "segment_clean_mop_mopping":
            case "zoned_clean_mop_cleaning":
            case "zoned_clean_mop_mopping":
                return "扫拖中";
            case "paused":
                return "已暂停";
            case "returning_home":
            case "returning":
            case "docking":
                return "回充中";
            case "going_to_wash_the_mop":
            case "back_to_dock_washing_duster":
                return "回洗拖布";
            case "washing_the_mop":
                return "洗拖布";
            case "emptying_the_bin":
                return "集尘中";
            case "charging":
                return "充电中";
            case "charging_complete":
            case "docked":
                return "已回充";
            case "idle":
                return "待机中";
            case "mapping":
                return "建图中";
            case "updating":
                return "升级中";
            case "error":
            case "charging_problem":
                return "异常";
            case "device_offline":
            case "unavailable":
                return "离线";
            case "":
            case "unknown":
                return "--";
            default:
                return key;
        }
    }

    public static String translateVacuumCleanMode(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        switch (raw.trim().toLowerCase(Locale.US)) {
            case "smart_mode": return "AI智能";
            case "vac_and_mop": return "扫拖一体";
            case "vacuum": return "纯扫";
            case "mop": return "纯拖";
            case "custom": return "自定义";
            default: return raw;
        }
    }

    public static boolean isApplianceCard(JSONObject cfg) {
        if (cfg == null) return false;
        String eid = cfg.optString("entity", "");
        return isWasherEntity(eid) || isDishwasherEntity(eid, cfg)
                || isFridgeEntity(eid) || isRiceCookerEntity(eid)
                || isVacuumEntity(eid) || isWaterPurifierEntity(eid)
                || isRangeHoodEntity(eid);
    }

    public static boolean isWasherOff(String raw) {
        if (raw == null || raw.isEmpty()) return true;
        String s = raw.trim().toLowerCase(Locale.US);
        return "null".equals(s) || "off".equals(s) || "unavailable".equals(s) || "unknown".equals(s);
    }

    public static boolean isWasherRunning(String raw) {
        if (raw == null || raw.isEmpty()) return false;
        switch (raw.trim().toLowerCase(Locale.US)) {
            case "weighing":
            case "soaking":
            case "washing":
            case "rinsing":
            case "spinning":
            case "drying":
            case "cooling":
            case "under_delay_start":
            case "aftercare":
            case "steam_caring":
            case "descaling":
            case "pre_heating":
            case "pre_heat_complete":
            case "in_care":
            case "running":
                return true;
            default:
                return false;
        }
    }

    public static boolean isWasherPaused(String raw, int remainMin) {
        if (raw == null || raw.isEmpty()) return false;
        String s = raw.trim().toLowerCase(Locale.US);
        if ("paused".equals(s) || "waiting_for_aftercare".equals(s) || "waiting_for_drying".equals(s)) {
            return true;
        }
        // Roborock Zeo leaves residual washing_left = 1 min after returning to standby
        return "standby".equals(s) && remainMin > 1;
    }

    public static String translateWasherState(String raw, int remainMin) {
        if (raw == null || raw.isEmpty()) return "已关机";
        switch (raw.trim().toLowerCase(Locale.US)) {
            case "null":
            case "off":
                return "已关机";
            case "standby":
                return remainMin > 1 ? "已暂停" : "待机";
            case "paused":
                return "已暂停";
            case "weighing":
                return "称重中";
            case "soaking":
                return "浸泡中";
            case "washing":
                return "洗涤中";
            case "rinsing":
                return "漂洗中";
            case "spinning":
                return "脱水中";
            case "drying":
                return "烘干中";
            case "cooling":
                return "冷却中";
            case "under_delay_start":
                return "预约中";
            case "done":
            case "cloth_ready":
            case "finished":
                return "已完成";
            case "updating":
                return "升级中";
            case "aftercare":
            case "in_care":
                return "护理中";
            case "waiting_for_aftercare":
                return "待护理";
            case "waiting_for_drying":
                return "待烘干";
            case "steam_caring":
                return "蒸汽护理";
            case "descaling":
                return "筒自洁";
            case "pre_heating":
                return "预热中";
            case "pre_heat_complete":
                return "预热完成";
            case "unavailable":
                return "离线";
            case "unknown":
                return "未知";
            default:
                return raw;
        }
    }

    public static String translateWasherProgram(String slug) {
        if (slug == null || slug.isEmpty() || "null".equalsIgnoreCase(slug)
                || "unavailable".equalsIgnoreCase(slug) || "unknown".equalsIgnoreCase(slug)) {
            return "";
        }
        String key = slug.trim().toLowerCase(Locale.US);
        String cn = WASHER_PROGRAMS_CN.get(key);
        return cn != null ? cn : slug;
    }

    public static String translateWasherOpMode(String raw) {
        if (raw == null || raw.isEmpty() || "null".equalsIgnoreCase(raw)) return "";
        switch (raw.trim().toLowerCase(Locale.US)) {
            case "wash": return "单洗";
            case "wash_and_dry": return "洗烘一体";
            case "dry": return "单烘";
            case "treatment": return "护理";
            default: return raw;
        }
    }

    public static String translateWasherWaterTemp(String raw) {
        if (raw == null || raw.isEmpty() || "null".equalsIgnoreCase(raw)) return "";
        switch (raw.trim().toLowerCase(Locale.US)) {
            case "normal": return "常温";
            case "low": return "低温";
            case "medium": return "中温";
            case "high": return "高温";
            case "max": return "最高";
            case "twenty_c": return "20℃";
            case "ninety_c": return "90℃";
            default: return raw;
        }
    }

    public static String translateWasherDryingMode(String raw) {
        if (raw == null || raw.isEmpty() || "null".equalsIgnoreCase(raw)) return "";
        switch (raw.trim().toLowerCase(Locale.US)) {
            case "none": return "不烘干";
            case "quick": return "快速烘";
            case "iron": return "熨烫";
            case "store": return "即穿储藏";
            default: return raw;
        }
    }

    public static String translateWasherSpinLevel(String raw) {
        if (raw == null || raw.isEmpty() || "null".equalsIgnoreCase(raw)) return "";
        switch (raw.trim().toLowerCase(Locale.US)) {
            case "none": return "免脱水";
            case "very_low": return "极低";
            case "low": return "低速";
            case "mid": return "中速";
            case "high": return "高速";
            case "very_high": return "极高";
            case "max": return "最高";
            default: return raw;
        }
    }

    public static String translateWasherRinseTimes(String raw) {
        if (raw == null || raw.isEmpty() || "null".equalsIgnoreCase(raw)) return "";
        switch (raw.trim().toLowerCase(Locale.US)) {
            case "none": return "0次";
            case "min": return "1次";
            case "low": return "2次";
            case "mid": return "3次";
            case "high": return "4次";
            case "max": return "5次";
            default: return raw;
        }
    }

    public static String translateDwPartition(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        if ("取消分区洗".equals(raw)) return "全腔洗";
        return raw;
    }

    public static String formatRemainShort(int mins) {
        if (mins <= 0) return "";
        if (mins >= 60) {
            int h = mins / 60;
            int m = mins % 60;
            return h + "h" + String.format(Locale.US, "%02dm", m);
        }
        return mins + "m";
    }

    public static String formatRemainLong(int mins) {
        if (mins <= 0) return "";
        if (mins >= 60) {
            int h = mins / 60;
            int m = mins % 60;
            return m > 0 ? (h + "小时" + m + "分") : (h + "小时");
        }
        return mins + " 分钟";
    }

    public static boolean isBlanketEntity(String eid) {
        return nonEmptyEq(BLANKET_CLIMATE, eid) || nonEmptyEq(BLANKET_POWER, eid);
    }

    public static String normalizeBlanketTitle(String rawTitle) {
        if (rawTitle == null || rawTitle.isEmpty() || rawTitle.contains("水暖")) {
            return "智能电热毯";
        }
        return rawTitle;
    }

    public static boolean isBlanketPoweredOn(StateStore store) {
        if (store == null) return false;
        EntityState sw = store.get(BLANKET_POWER);
        if (sw != null && !sw.isUnavailable()) {
            return sw.isOn();
        }
        EntityState cl = store.get(BLANKET_CLIMATE);
        return cl != null && !cl.isUnavailable() && cl.isOn();
    }

    public static String getBlanketMode(StateStore store) {
        if (store == null) return "普通";
        EntityState m = store.get(BLANKET_MODE);
        if (m != null && !m.isUnavailable() && m.state != null) {
            String s = m.state.trim();
            if (!s.isEmpty() && !"null".equalsIgnoreCase(s)) {
                return s;
            }
        }
        EntityState cl = store.get(BLANKET_CLIMATE);
        if (cl != null && cl.attributes != null) {
            String pm = cl.attributes.optString("preset_mode", "").trim();
            if (!pm.isEmpty() && !"null".equalsIgnoreCase(pm)) {
                return pm;
            }
        }
        return "普通";
    }

    public static int[] parseBlanketAbGears(StateStore store) {
        if (store != null) {
            EntityState txt = store.get(BLANKET_AB_GEARS);
            if (txt != null && !txt.isUnavailable() && txt.state != null) {
                int[] parsed = parseGearPair(txt.state);
                if (parsed != null) return parsed;
            }
            EntityState cl = store.get(BLANKET_CLIMATE);
            if (cl != null && cl.attributes != null) {
                if (cl.attributes.has("zone_a_gear") && cl.attributes.has("zone_b_gear")) {
                    int a = clampGear(cl.attributes.optInt("zone_a_gear", 0));
                    int b = clampGear(cl.attributes.optInt("zone_b_gear", 0));
                    return new int[]{a, b};
                }
                int[] parsed = parseGearPair(cl.attributes.optString("ab_gears_raw", ""));
                if (parsed != null) return parsed;
            }
        }
        return new int[]{0, 0};
    }

    private static int[] parseGearPair(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        int dash = s.indexOf('-');
        if (dash <= 0 || dash >= s.length() - 1) return null;
        try {
            int a = clampGear(Integer.parseInt(s.substring(0, dash).trim()));
            int b = clampGear(Integer.parseInt(s.substring(dash + 1).trim()));
            return new int[]{a, b};
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static int clampGear(int g) {
        return Math.max(0, Math.min(6, g));
    }

    public static String formatBlanketGearShort(int gear) {
        return gear <= 0 ? "关" : (gear + "挡");
    }

    public static String formatBlanketAbBadge(int zoneA, int zoneB) {
        return "A" + (zoneA <= 0 ? "关" : String.valueOf(zoneA))
                + "·B" + (zoneB <= 0 ? "关" : String.valueOf(zoneB));
    }
}
