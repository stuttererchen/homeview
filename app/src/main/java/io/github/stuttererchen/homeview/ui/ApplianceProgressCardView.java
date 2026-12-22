package io.github.stuttererchen.homeview.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Unified Pure-Canvas Apple HomeView capsule for Washer & Dishwasher:
 * - Split-zone tap logic matching Light/Cover/Climate/Media capsules:
 *     Left icon zone (<= 58dp): direct Start/Pause toggle + 1.12x icon micro-pop
 *     Right body zone (> 58dp): open DeviceDetailOverlay for program & option selection
 * - Zero child views, zero clipPath, zero per-frame allocations on PowerVR GE8300.
 */
public final class ApplianceProgressCardView extends View implements StateStore.EntityListener {
    private static final long OPTIMISTIC_LOCK_MS = 4000L;
    private static final String PREF_PROGRESS = "appliance_progress";

    private final StateStore store;
    private final HaWebSocketClient ws;
    private final DeviceDetailOverlay.DetailOpener detailOpener;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final JSONObject cfg;

    private final boolean isWasher;
    private final boolean isFridge;
    private final boolean isRice;
    private final boolean isVacuum;
    private final boolean isWaterPurifier;
    private final boolean isRangeHood;
    private final String entityId;
    private final String title;
    private final String iconName;
    private final String peakKey;

    // Dishwasher fields
    private final String runStateEntity;
    private final String runValue;
    private final String pauseValue;
    private final String runningEntity;
    private final String minutesEntity;
    private final String hoursEntity;
    private final String stageEntity;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint subPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgeBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint badgePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final RectF cardRect = new RectF();
    private final RectF rimRect = new RectF();
    private final RectF badgeRect = new RectF();
    private final Bitmap iconBitmap;
    private final Bitmap iconOffBitmap;
    private final boolean isColorIcon;
    private final GlassTouchEffect glassTouch;

    private final float density;
    private final float cornerRadius;
    private final float touchSlopPx;
    private final float iconHitRightPx;

    private int rimH = -1;
    private boolean rimOn = false;

    private boolean isUnavailable = false;
    private boolean activeVisual = false;
    private boolean pausedVisual = false;
    private boolean alertVisual = false;
    private float fillFrac = 0f;
    private float animFillFrac = 0f;
    private float activeFrac = 0f;
    private float iconScale = 1f;
    private boolean visualInitialized = false;

    private ValueAnimator fillAnim;
    private ValueAnimator activeAnim;
    private ValueAnimator popAnim;

    private String drawnSubText = "";
    private String drawnBadgeText = "";
    private CharSequence cachedDrawnTitle = "";
    private CharSequence cachedDrawnSub = "";
    private float cachedTitleMaxW = -1f;
    private float cachedSubMaxW = -1f;
    private String cachedTitleKey = "";
    private String cachedSubKey = "";
    private float badgeWidthPx = 0f;

    private boolean touchPending = false;
    private float downX = 0f;
    private float downY = 0f;

    private boolean optimisticPaused = false;
    private boolean optimisticRiceRunning = false;
    private String optimisticFridgeMode = "";
    private boolean optimisticVacRunning = false;
    private String optimisticWpMode = "";
    private boolean optimisticHoodOn = false;
    private long optimisticLockUntilMs = 0L;

    private final SharedPreferences.OnSharedPreferenceChangeListener ricePrefListener =
            new SharedPreferences.OnSharedPreferenceChangeListener() {
                @Override
                public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, String key) {
                    if (isRice && ApplianceHelper.PREF_RICE_MODE.equals(key)) {
                        refresh();
                    }
                }
            };

    private final Runnable delayedDwStartRunnable = new Runnable() {
        @Override
        public void run() {
            sendSelectOption(runStateEntity, runValue);
        }
    };

    private final Runnable washerStartVerifyRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isAttachedToWindow()) return;
            String curRaw = st(ApplianceHelper.WASHER_STATE);
            if (!ApplianceHelper.isWasherRunning(curRaw)) {
                optimisticLockUntilMs = 0L;
                refresh();
                Toast.makeText(getContext(), "洗衣机未响应，请检查机门/电源或远程授权", Toast.LENGTH_LONG).show();
            }
        }
    };

    public ApplianceProgressCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws) {
        this(ctx, cfg, store, ws, null);
    }

    public ApplianceProgressCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws,
                                     DeviceDetailOverlay.DetailOpener detailOpener) {
        super(ctx);
        this.cfg = cfg != null ? cfg : new JSONObject();
        this.store = store;
        this.ws = ws;
        this.detailOpener = detailOpener;
        this.prefs = ctx.getApplicationContext().getSharedPreferences(PREF_PROGRESS, Context.MODE_PRIVATE);
        this.glassTouch = new GlassTouchEffect(this);

        this.density = ctx.getResources().getDisplayMetrics().density;
        this.cornerRadius = Theme.dpf(ctx, Theme.CARD_RADIUS_DP);
        this.touchSlopPx = 12f * density;
        this.iconHitRightPx = 58f * density;

        this.entityId = this.cfg.optString("entity", "");
        this.isWasher = ApplianceHelper.isWasherEntity(this.entityId);
        this.isFridge = ApplianceHelper.isFridgeEntity(this.entityId);
        this.isRice = ApplianceHelper.isRiceCookerEntity(this.entityId);
        this.isVacuum = ApplianceHelper.isVacuumEntity(this.entityId);
        this.isWaterPurifier = ApplianceHelper.isWaterPurifierEntity(this.entityId);
        this.isRangeHood = ApplianceHelper.isRangeHoodEntity(this.entityId);
        this.title = isFridge
                ? "米家冰箱"
                : (isRice
                        ? "米家小饭煲"
                        : (isVacuum
                                ? "石头 P20 Ultra"
                                : (isWaterPurifier
                                        ? "米家净水器 1200G"
                                        : (isRangeHood
                                                ? "米家净烟机 P1"
                                                : this.cfg.optString("name", isWasher ? "洗衣机" : "海尔洗碗机")))));
        this.iconName = MdiIcons.resolveForEntity(this.entityId, isFridge
                ? "mdi:fridge-outline"
                : (isRice
                        ? "mdi:pot-steam-outline"
                        : (isVacuum
                                ? "mdi:robot-vacuum"
                                : (isWaterPurifier
                                        ? "mdi:water-check"
                                        : (isRangeHood
                                                ? "hp-range-hood"
                                                : this.cfg.optString("icon", isWasher ? "mdi:washing-machine" : "mdi:dishwasher"))))));
        this.peakKey = (isWasher ? ApplianceHelper.WASHER_STATE : this.entityId) + "_peak";

        JSONObject ap = this.cfg.optJSONObject("appliance");
        if (ap == null) ap = new JSONObject();
        this.runStateEntity = ap.optString("run_state_entity", ApplianceHelper.DW_RUN_STATE);
        this.runValue = ap.optString("run_value", ApplianceHelper.DW_RUN_VAL);
        this.pauseValue = ap.optString("pause_value", ApplianceHelper.DW_PAUSE_VAL);
        this.runningEntity = ap.optString("running_entity", ApplianceHelper.DW_RUNNING);
        this.minutesEntity = ap.optString("remaining_minutes_entity", ApplianceHelper.DW_MIN);
        this.hoursEntity = ap.optString("remaining_hours_entity", ApplianceHelper.DW_HOUR);
        this.stageEntity = ap.optString("stage_entity", ApplianceHelper.DW_STAGE);

        this.isColorIcon = MdiIcons.hasColorIcon(ctx, this.iconName);
        if (this.isColorIcon) {
            this.iconBitmap = MdiIcons.getColorBitmap(ctx, this.iconName, 29f * density);
            this.iconOffBitmap = MdiIcons.getColorOffBitmap(ctx, this.iconName, 29f * density);
        } else {
            this.iconBitmap = MdiIcons.getAlphaBitmap(ctx, this.iconName, 19f * density);
            this.iconOffBitmap = null;
        }

        bgPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(1.5f * density);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(Math.max(1f, density));
        circlePaint.setStyle(Paint.Style.FILL);
        badgeBgPaint.setStyle(Paint.Style.FILL);

        titlePaint.setColor(Theme.TEXT_PRIMARY);
        titlePaint.setTextSize(13.0f * density);
        titlePaint.setTypeface(Fonts.semibold(ctx));

        subPaint.setColor(Theme.TEXT_SECONDARY);
        subPaint.setTextSize(11.0f * density);
        subPaint.setTypeface(Fonts.medium(ctx));

        badgePaint.setColor(Theme.TEXT_PRIMARY);
        badgePaint.setTextSize(11.0f * density);
        badgePaint.setTypeface(Fonts.semibold(ctx));
        Fonts.numeric(badgePaint);

        setClickable(true);

        Set<String> watched = new HashSet<>();
        if (isWasher) {
            subscribeIfPresent(watched, ApplianceHelper.WASHER_STATE);
            subscribeIfPresent(watched, ApplianceHelper.WASHER_LEFT);
            subscribeIfPresent(watched, ApplianceHelper.WASHER_PROGRAM);
            subscribeIfPresent(watched, ApplianceHelper.WASHER_OP_MODE);
        } else if (isFridge) {
            subscribeIfPresent(watched, ApplianceHelper.FRIDGE_COLD_TEMP);
            subscribeIfPresent(watched, ApplianceHelper.FRIDGE_FREEZE_TEMP);
            subscribeIfPresent(watched, ApplianceHelper.FRIDGE_VAR_TEMP);
            subscribeIfPresent(watched, ApplianceHelper.FRIDGE_MODE);
            subscribeIfPresent(watched, ApplianceHelper.FRIDGE_VAR_MODE);
            subscribeIfPresent(watched, ApplianceHelper.FRIDGE_DOOR_ALERT);
            subscribeIfPresent(watched, ApplianceHelper.FRIDGE_FAULT);
        } else if (isRice) {
            subscribeIfPresent(watched, ApplianceHelper.RICE_STATUS);
            subscribeIfPresent(watched, ApplianceHelper.RICE_FAULT);
            subscribeIfPresent(watched, ApplianceHelper.RICE_TOTAL);
            subscribeIfPresent(watched, ApplianceHelper.RICE_LEFT);
            subscribeIfPresent(watched, ApplianceHelper.RICE_KEEPWARM);
            subscribeIfPresent(watched, ApplianceHelper.RICE_PRE_LEFT);
            this.prefs.registerOnSharedPreferenceChangeListener(ricePrefListener);
        } else if (isVacuum) {
            subscribeIfPresent(watched, ApplianceHelper.VAC_ENTITY);
            subscribeIfPresent(watched, ApplianceHelper.VAC_STATUS);
            subscribeIfPresent(watched, ApplianceHelper.VAC_CLEANING);
            subscribeIfPresent(watched, ApplianceHelper.VAC_CHARGING);
            subscribeIfPresent(watched, ApplianceHelper.VAC_BATTERY);
            subscribeIfPresent(watched, ApplianceHelper.VAC_PROGRESS);
            subscribeIfPresent(watched, ApplianceHelper.VAC_AREA);
            subscribeIfPresent(watched, ApplianceHelper.VAC_ROOM);
            subscribeIfPresent(watched, ApplianceHelper.VAC_ERROR);
            subscribeIfPresent(watched, ApplianceHelper.VAC_DOCK_ERROR);
            subscribeIfPresent(watched, ApplianceHelper.VAC_CLEAN_WATER);
            subscribeIfPresent(watched, ApplianceHelper.VAC_DIRTY_WATER);
            subscribeIfPresent(watched, ApplianceHelper.VAC_WATER_SHORTAGE);
            subscribeIfPresent(watched, ApplianceHelper.VAC_CLEAN_MODE);
            subscribeIfPresent(watched, ApplianceHelper.VAC_SW_WASH);
            subscribeIfPresent(watched, ApplianceHelper.VAC_SW_DRY);
            subscribeIfPresent(watched, ApplianceHelper.VAC_SW_EMPTY);
        } else if (isWaterPurifier) {
            subscribeIfPresent(watched, ApplianceHelper.WP_STATUS);
            subscribeIfPresent(watched, ApplianceHelper.WP_TDS_OUT);
            subscribeIfPresent(watched, ApplianceHelper.WP_TEMP);
            subscribeIfPresent(watched, ApplianceHelper.WP_FAULT);
            subscribeIfPresent(watched, ApplianceHelper.WP_NO_OLD_MODE);
            subscribeIfPresent(watched, ApplianceHelper.WP_SW_HOLIDAY);
            subscribeIfPresent(watched, ApplianceHelper.WP_PPC_LIFE);
            subscribeIfPresent(watched, ApplianceHelper.WP_RO_LIFE);
        } else if (isRangeHood) {
            subscribeIfPresent(watched, ApplianceHelper.HOOD_FAN);
            subscribeIfPresent(watched, ApplianceHelper.HOOD_LIGHT);
            subscribeIfPresent(watched, ApplianceHelper.HOOD_PM25);
            subscribeIfPresent(watched, ApplianceHelper.HOOD_DELAY_LEFT);
            subscribeIfPresent(watched, ApplianceHelper.HOOD_DRY_STATUS);
            subscribeIfPresent(watched, ApplianceHelper.HOOD_DRY_LEFT);
            subscribeIfPresent(watched, ApplianceHelper.HOOD_DRY_GUIDE);
            subscribeIfPresent(watched, ApplianceHelper.HOOD_FAULT);
        } else {
            subscribeIfPresent(watched, entityId);
            subscribeIfPresent(watched, runStateEntity);
            subscribeIfPresent(watched, runningEntity);
            subscribeIfPresent(watched, minutesEntity);
            subscribeIfPresent(watched, hoursEntity);
            subscribeIfPresent(watched, stageEntity);
            subscribeIfPresent(watched, ApplianceHelper.DW_PROGRAM);
        }

        refresh();
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(delayedDwStartRunnable);
        handler.removeCallbacks(washerStartVerifyRunnable);
        if (isRice) {
            prefs.unregisterOnSharedPreferenceChangeListener(ricePrefListener);
        }
        if (fillAnim != null) {
            fillAnim.cancel();
            fillAnim = null;
        }
        if (activeAnim != null) {
            activeAnim.cancel();
            activeAnim = null;
        }
        if (popAnim != null) {
            popAnim.cancel();
            popAnim = null;
        }
        glassTouch.cancelImmediate();
        animate().cancel();
        super.onDetachedFromWindow();
    }

    private void subscribeIfPresent(Set<String> seen, String eid) {
        if (eid != null && !eid.isEmpty() && seen.add(eid)) {
            store.subscribe(eid, this);
        }
    }

    private String st(String eid) {
        if (eid == null || eid.isEmpty()) return "";
        EntityState es = store.get(eid);
        return (es != null && es.state != null) ? es.state : "";
    }

    private double num(String eid) {
        String s = st(eid).trim();
        if (s.isEmpty()) return Double.NaN;
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private int numInt(String eid) {
        double v = num(eid);
        return Double.isNaN(v) ? -1 : (int) Math.round(v);
    }

    private void animateFillTo(float target) {
        if (fillAnim != null) {
            fillAnim.cancel();
            fillAnim = null;
        }
        if (Math.abs(animFillFrac - target) < 0.005f) {
            animFillFrac = target;
            invalidate();
            return;
        }
        fillAnim = ValueAnimator.ofFloat(animFillFrac, target);
        fillAnim.setDuration(240L);
        fillAnim.setInterpolator(MotionHelper.DECEL);
        fillAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator va) {
                animFillFrac = (Float) va.getAnimatedValue();
                invalidate();
            }
        });
        fillAnim.start();
    }

    private void setActiveAnimated(boolean targetActive, boolean popIcon) {
        activeAnim = MotionHelper.animateFloat(activeAnim, activeFrac, targetActive ? 1f : 0f, 190L,
                new MotionHelper.FloatConsumer() {
                    @Override
                    public void onValue(float val) {
                        activeFrac = val;
                        invalidate();
                    }
                });
        if (popIcon) {
            triggerIconPop();
        }
    }

    private void triggerIconPop() {
        popAnim = MotionHelper.animatePop(popAnim, new MotionHelper.FloatConsumer() {
            @Override
            public void onValue(float val) {
                iconScale = val;
                invalidate();
            }
        });
    }

    @Override
    public void onEntityChanged(String eid, EntityState state) {
        refresh();
    }

    private void refresh() {
        boolean prevActive = activeVisual;
        boolean nextActive;
        boolean nextPaused;
        boolean nextAlert = false;
        boolean nextUnavail;
        int remain = -1;
        String sub;
        String badge;
        boolean loaded;
        float customFillFrac = -1f;

        if (isWasher) {
            EntityState wst = store.get(ApplianceHelper.WASHER_STATE);
            String raw = (wst != null && wst.state != null) ? wst.state : "null";
            nextUnavail = (wst == null || "unavailable".equalsIgnoreCase(raw) || "unknown".equalsIgnoreCase(raw));
            loaded = (wst != null);

            remain = numInt(ApplianceHelper.WASHER_LEFT);
            boolean runningNow = !nextUnavail && ApplianceHelper.isWasherRunning(raw);
            if (runningNow) {
                handler.removeCallbacks(washerStartVerifyRunnable);
            }
            boolean pausedNow = !nextUnavail && ApplianceHelper.isWasherPaused(raw, remain);
            boolean offNow = nextUnavail || ApplianceHelper.isWasherOff(raw);

            if (SystemClock.uptimeMillis() < optimisticLockUntilMs && !nextUnavail) {
                if (pausedNow == optimisticPaused) {
                    optimisticLockUntilMs = 0L;
                } else {
                    runningNow = !optimisticPaused;
                    pausedNow = optimisticPaused;
                    offNow = false;
                }
            }

            nextActive = runningNow || pausedNow;
            nextPaused = pausedNow;

            String progCn = ApplianceHelper.translateWasherProgram(st(ApplianceHelper.WASHER_PROGRAM));
            String stateCn;
            if (nextUnavail) {
                stateCn = "离线";
            } else if (offNow) {
                stateCn = "已关机";
            } else if (pausedNow) {
                stateCn = "已暂停";
            } else {
                stateCn = ApplianceHelper.translateWasherState(raw, remain);
            }

            if (nextUnavail) {
                sub = "离线";
            } else if (offNow) {
                sub = progCn.isEmpty() ? "已关机" : ("已关机 · " + progCn);
            } else {
                sub = progCn.isEmpty() ? stateCn : (stateCn + " · " + progCn);
            }

            if (nextActive) {
                String remShort = ApplianceHelper.formatRemainShort(remain);
                badge = !remShort.isEmpty() ? remShort : (nextPaused ? "已暂停" : "运行中");
            } else {
                badge = !progCn.isEmpty() ? progCn : "选程序";
            }
        } else if (isFridge) {
            EntityState coldSt = store.get(ApplianceHelper.FRIDGE_COLD_TEMP);
            nextUnavail = (coldSt == null || coldSt.isUnavailable());
            loaded = (coldSt != null);

            String coldT = fmtTempInt(st(ApplianceHelper.FRIDGE_COLD_TEMP));
            String freezeT = fmtTempInt(st(ApplianceHelper.FRIDGE_FREEZE_TEMP));
            String varT = fmtTempInt(st(ApplianceHelper.FRIDGE_VAR_TEMP));
            String mode = cleanState(st(ApplianceHelper.FRIDGE_MODE));
            String doorAlert = cleanState(st(ApplianceHelper.FRIDGE_DOOR_ALERT));
            String fault = cleanState(st(ApplianceHelper.FRIDGE_FAULT));

            if (SystemClock.uptimeMillis() < optimisticLockUntilMs && !optimisticFridgeMode.isEmpty()) {
                if (optimisticFridgeMode.equals(mode)) {
                    optimisticLockUntilMs = 0L;
                    optimisticFridgeMode = "";
                } else {
                    mode = optimisticFridgeMode;
                }
            }

            boolean doorOpen = ApplianceHelper.isFridgeDoorOpen(doorAlert);
            boolean hasFault = !fault.isEmpty() && !"0".equals(fault);
            boolean boost = ApplianceHelper.isFridgeBoostMode(mode);

            nextAlert = !nextUnavail && (doorOpen || hasFault);
            nextPaused = nextAlert;
            nextActive = !nextUnavail && (nextAlert || boost);

            if (nextUnavail) {
                sub = "离线";
                badge = "--";
            } else if (doorOpen) {
                sub = "门未关提醒 · 请检查冰箱门";
                badge = "门未关";
            } else if (hasFault) {
                sub = "冰箱异常 · 请检查";
                badge = "异常";
            } else {
                StringBuilder sb = new StringBuilder();
                if (!coldT.isEmpty()) sb.append("冷藏 ").append(coldT);
                if (!freezeT.isEmpty()) {
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append("冷冻 ").append(freezeT);
                }
                if (!varT.isEmpty()) {
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append("变温 ").append(varT);
                }
                sub = sb.length() > 0 ? sb.toString() : "运行正常";
                badge = !mode.isEmpty() ? mode : "智能";
            }
        } else if (isRice) {
            EntityState rSt = store.get(ApplianceHelper.RICE_STATUS);
            nextUnavail = (rSt == null || rSt.isUnavailable());
            loaded = (rSt != null);
            String status = cleanState(st(ApplianceHelper.RICE_STATUS));
            String fault = cleanState(st(ApplianceHelper.RICE_FAULT));

            int totalMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_TOTAL));
            int leftMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_LEFT));
            int kwMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_KEEPWARM));
            int preMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_PRE_LEFT));
            int armedCode = prefs.getInt(ApplianceHelper.PREF_RICE_MODE, 2);
            String armedLabel = ApplianceHelper.riceModeLabel(armedCode);

            if (SystemClock.uptimeMillis() < optimisticLockUntilMs && !nextUnavail) {
                boolean activeNow = ApplianceHelper.isRiceActive(status);
                if (activeNow == optimisticRiceRunning) {
                    optimisticLockUntilMs = 0L;
                } else {
                    status = optimisticRiceRunning ? "烹饪中" : "待机中";
                }
            }

            if (nextUnavail) {
                nextActive = false;
                nextPaused = false;
                sub = "离线";
                badge = "--";
            } else if ("设备异常".equals(status)) {
                nextActive = true;
                nextPaused = true;
                nextAlert = true;
                sub = (!fault.isEmpty() && !"No Faults".equalsIgnoreCase(fault)) ? fault : "电饭煲异常";
                badge = "异常";
            } else if ("烹饪中".equals(status)) {
                nextActive = true;
                nextPaused = true;
                remain = leftMin > 0 ? leftMin : totalMin;
                sub = totalMin > 0 ? ("烹饪中 · 全程 " + totalMin + " 分钟") : "烹饪中";
                badge = leftMin > 0 ? ApplianceHelper.formatRemainShort(leftMin) : "烹饪中";
            } else if ("预约中".equals(status)) {
                nextActive = true;
                nextPaused = false;
                remain = preMin;
                sub = "预约定时烹饪";
                badge = preMin > 0 ? ApplianceHelper.formatRemainShort(preMin) : "预约中";
            } else if ("保温中".equals(status)) {
                nextActive = true;
                nextPaused = true;
                sub = kwMin > 0 ? ("自动保温 · 已保温 " + kwMin + " 分钟") : "自动保温中";
                badge = kwMin > 0 ? (kwMin + "m") : "保温中";
            } else if ("烹饪已完成".equals(status)) {
                nextActive = false;
                nextPaused = false;
                sub = "烹饪已完成";
                badge = "已完成";
            } else {
                nextActive = false;
                nextPaused = false;
                sub = "待机中 · 预设 " + armedLabel;
                badge = armedLabel;
            }
        } else if (isVacuum) {
            EntityState vSt = store.get(ApplianceHelper.VAC_ENTITY);
            String vacRaw = cleanState(st(ApplianceHelper.VAC_ENTITY));
            String vacStatus = cleanState(st(ApplianceHelper.VAC_STATUS));
            nextUnavail = (vSt == null || vSt.isUnavailable()) && vacStatus.isEmpty();
            loaded = (vSt != null);

            boolean cleaningFlag = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_CLEANING));
            boolean washOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_WASH));
            boolean dryOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_DRY));
            boolean emptyOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_EMPTY));
            boolean cleanWaterIssue = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_CLEAN_WATER));
            boolean dirtyWaterIssue = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_DIRTY_WATER));
            boolean waterShortage = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_WATER_SHORTAGE));
            String vacErr = cleanState(st(ApplianceHelper.VAC_ERROR));
            String dockErr = cleanState(st(ApplianceHelper.VAC_DOCK_ERROR));
            boolean errFlag = ApplianceHelper.isVacuumError(vacRaw, vacStatus, vacErr, dockErr);

            int bat = numInt(ApplianceHelper.VAC_BATTERY);
            int progress = numInt(ApplianceHelper.VAC_PROGRESS);
            String room = cleanState(st(ApplianceHelper.VAC_ROOM));
            double areaD = num(ApplianceHelper.VAC_AREA);
            String areaTxt = (!Double.isNaN(areaD) && areaD > 0) ? (Math.round(areaD) + "m²") : "";
            String modeCn = ApplianceHelper.translateVacuumCleanMode(cleanState(st(ApplianceHelper.VAC_CLEAN_MODE)));

            boolean vacActiveNow = !nextUnavail
                    && (ApplianceHelper.isVacuumActive(vacRaw, vacStatus, cleaningFlag) || washOn || emptyOn);
            boolean vacPausedNow = !nextUnavail && !vacActiveNow && ApplianceHelper.isVacuumPaused(vacRaw, vacStatus);

            if (SystemClock.uptimeMillis() < optimisticLockUntilMs && !nextUnavail) {
                boolean runningStateNow = vacActiveNow && !vacPausedNow;
                if (runningStateNow == optimisticVacRunning) {
                    optimisticLockUntilMs = 0L;
                } else {
                    vacActiveNow = true;
                    vacPausedNow = !optimisticVacRunning;
                }
            }

            if (nextUnavail) {
                nextActive = false;
                nextPaused = false;
                customFillFrac = 0f;
                sub = "离线";
                badge = "--";
            } else if (cleanWaterIssue || waterShortage || dirtyWaterIssue || errFlag) {
                nextActive = true;
                nextPaused = true;
                nextAlert = true;
                customFillFrac = 1.0f;
                sub = (cleanWaterIssue || waterShortage) ? "清水箱缺水"
                        : (dirtyWaterIssue ? "脏水箱异常" : "扫地机异常");
                badge = "异常";
            } else if (vacActiveNow) {
                nextActive = true;
                nextPaused = false;
                customFillFrac = (progress > 0 && progress <= 100) ? Math.max(0.08f, progress / 100f) : 1.0f;
                String stLabel = ApplianceHelper.translateVacuumStatus(vacStatus, vacRaw);
                if (washOn && !"洗拖布".equals(stLabel)) stLabel = "洗拖布";
                else if (emptyOn && !"集尘中".equals(stLabel)) stLabel = "集尘中";
                StringBuilder sb = new StringBuilder(stLabel);
                if (!room.isEmpty()) sb.append(" · ").append(room);
                if (!areaTxt.isEmpty()) sb.append(" · ").append(areaTxt);
                sub = sb.toString();
                badge = (progress > 0 && progress < 100) ? (progress + "%")
                        : (bat >= 0 ? (bat + "%") : "任务中");
            } else if (vacPausedNow) {
                nextActive = true;
                nextPaused = true;
                customFillFrac = (progress > 0 && progress <= 100) ? Math.max(0.08f, progress / 100f) : 1.0f;
                sub = bat >= 0 ? ("已暂停 · 电量 " + bat + "%") : "已暂停";
                badge = "已暂停";
            } else if (dryOn) {
                nextActive = true;
                nextPaused = true;
                customFillFrac = 1.0f;
                sub = "热风烘干拖布";
                badge = "烘干中";
            } else {
                nextActive = false;
                nextPaused = false;
                customFillFrac = 0f;
                String stLabel = ApplianceHelper.translateVacuumStatus(vacStatus, vacRaw);
                if ("--".equals(stLabel)) stLabel = "已回充";
                sub = modeCn.isEmpty() ? stLabel : (stLabel + " · " + modeCn);
                badge = bat >= 0 ? (bat + "%") : "待机";
            }
        } else if (isWaterPurifier) {
            EntityState wpSt = store.get(ApplianceHelper.WP_STATUS);
            String status = cleanState(st(ApplianceHelper.WP_STATUS));
            nextUnavail = (wpSt == null || wpSt.isUnavailable());
            loaded = (wpSt != null);

            String tds = cleanState(st(ApplianceHelper.WP_TDS_OUT));
            String temp = cleanState(st(ApplianceHelper.WP_TEMP));
            String fault = cleanState(st(ApplianceHelper.WP_FAULT));
            String mode = cleanState(st(ApplianceHelper.WP_NO_OLD_MODE));
            boolean holiday = "on".equalsIgnoreCase(st(ApplianceHelper.WP_SW_HOLIDAY));
            int ppc = numInt(ApplianceHelper.WP_PPC_LIFE);
            int ro = numInt(ApplianceHelper.WP_RO_LIFE);
            int minLife = (ppc >= 0 && ro >= 0) ? Math.min(ppc, ro) : Math.max(ppc, ro);

            if (SystemClock.uptimeMillis() < optimisticLockUntilMs && !optimisticWpMode.isEmpty()) {
                if (optimisticWpMode.equals(mode)) {
                    optimisticLockUntilMs = 0L;
                    optimisticWpMode = "";
                } else {
                    mode = optimisticWpMode;
                }
            }

            boolean hasFault = !fault.isEmpty() && !"0".equals(fault);
            boolean producing = !nextUnavail && ApplianceHelper.isWaterPurifierProducing(status);

            if (nextUnavail) {
                nextActive = false;
                nextPaused = false;
                customFillFrac = 0f;
                sub = "离线";
                badge = "--";
            } else if (hasFault) {
                nextActive = true;
                nextPaused = true;
                nextAlert = true;
                customFillFrac = 1.0f;
                sub = "净水器异常";
                badge = "异常";
            } else if (producing) {
                nextActive = true;
                nextPaused = false;
                customFillFrac = 1.0f;
                sub = temp.isEmpty() ? "净水中" : ("净水中 · 水温 " + temp + "°C");
                badge = tds.isEmpty() ? "净水中" : ("TDS " + tds);
            } else {
                nextActive = false;
                nextPaused = false;
                customFillFrac = 0f;
                StringBuilder sb = new StringBuilder(holiday ? "假期模式" : (!mode.isEmpty() && !"默认".equals(mode) ? mode : (status.isEmpty() ? "待机中" : status)));
                if (!temp.isEmpty()) sb.append(" · ").append(temp).append("°C");
                if (minLife >= 0) sb.append(" · 滤芯 ").append(minLife).append("%");
                sub = sb.toString();
                badge = tds.isEmpty() ? (!mode.isEmpty() ? mode : "待机") : ("TDS " + tds);
            }
        } else if (isRangeHood) {
            EntityState fanSt = store.get(ApplianceHelper.HOOD_FAN);
            nextUnavail = (fanSt == null || fanSt.isUnavailable());
            loaded = (fanSt != null);
            boolean fanOn = !nextUnavail && fanSt.isOn();
            int pct = (!nextUnavail && fanSt.attributes != null) ? fanSt.attributes.optInt("percentage", 0) : 0;

            if (SystemClock.uptimeMillis() < optimisticLockUntilMs && !nextUnavail) {
                if (optimisticHoodOn == fanOn) {
                    optimisticLockUntilMs = 0L;
                } else {
                    fanOn = optimisticHoodOn;
                    if (fanOn && pct <= 0) pct = 50;
                }
            }

            boolean lightOn = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_LIGHT));
            int pm = numInt(ApplianceHelper.HOOD_PM25);
            int delayLeft = numInt(ApplianceHelper.HOOD_DELAY_LEFT);
            String drySt = cleanState(st(ApplianceHelper.HOOD_DRY_STATUS));
            int dryLeft = numInt(ApplianceHelper.HOOD_DRY_LEFT);
            boolean dryGuide = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_DRY_GUIDE));
            String fault = cleanState(st(ApplianceHelper.HOOD_FAULT));

            if (nextUnavail) {
                nextActive = false;
                nextPaused = false;
                customFillFrac = 0f;
                sub = "离线";
                badge = "--";
            } else if (ApplianceHelper.isHoodFault(fault)) {
                nextActive = true;
                nextPaused = true;
                nextAlert = true;
                customFillFrac = 1.0f;
                sub = "净烟机异常 · 代码 " + fault;
                badge = "异常";
            } else if (ApplianceHelper.isHoodDryCleaningActive(drySt)) {
                nextActive = true;
                nextPaused = true;
                customFillFrac = 0.65f;
                sub = dryLeft > 0
                        ? ("智能干洗 · 剩 " + ApplianceHelper.formatHoodSecShort(dryLeft))
                        : "智能干洗中";
                badge = "干洗中";
            } else if (fanOn) {
                nextActive = true;
                nextPaused = (delayLeft > 0);
                customFillFrac = pct > 0 ? Math.max(0.25f, Math.min(1.0f, pct / 100f)) : 0.5f;
                String sp = ApplianceHelper.hoodSpeedLabel(pct);
                if (delayLeft > 0) {
                    sub = "延时关机 " + ApplianceHelper.formatHoodSecShort(delayLeft)
                            + (pm >= 0 ? (" · PM2.5 " + pm) : "");
                    badge = ApplianceHelper.formatHoodSecShort(delayLeft);
                } else {
                    StringBuilder sb = new StringBuilder(sp.isEmpty() ? "排烟中" : (sp + "排烟"));
                    if (pm >= 0) sb.append(" · PM2.5 ").append(pm);
                    if (lightOn) sb.append(" · 照明开");
                    sub = sb.toString();
                    badge = !sp.isEmpty() ? sp : "运行中";
                }
            } else {
                nextActive = false;
                nextPaused = false;
                customFillFrac = 0f;
                String head = lightOn ? "照明开" : (dryGuide ? "建议智能干洗" : "待机中");
                sub = pm >= 0 ? (head + " · PM2.5 " + pm + " µg/m³") : head;
                badge = pm >= 0 ? ("PM " + pm) : (lightOn ? "照明开" : "待机");
            }
        } else {
            if (isVacuum) {
            boolean vacActive = activeVisual && !pausedVisual && !alertVisual;
            if (vacActive) {
                optimisticVacRunning = false;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("vacuum", "pause", ApplianceHelper.VAC_ENTITY, null);
                Toast.makeText(getContext(), "已暂停石头 P20 Ultra", Toast.LENGTH_SHORT).show();
            } else {
                optimisticVacRunning = true;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("vacuum", "start", ApplianceHelper.VAC_ENTITY, null);
                Toast.makeText(getContext(), "已启动石头 P20 Ultra 清扫", Toast.LENGTH_SHORT).show();
            }
            refresh();
            return;
        }

        if (isWaterPurifier) {
            String status = cleanState(st(ApplianceHelper.WP_STATUS));
            if (ApplianceHelper.isWaterPurifierProducing(status)) {
                ws.callEntityService("button", "press", ApplianceHelper.WP_BTN_STOP, null);
                Toast.makeText(getContext(), "已停止制水", Toast.LENGTH_SHORT).show();
            } else {
                String curMode = cleanState(st(ApplianceHelper.WP_NO_OLD_MODE));
                if (SystemClock.uptimeMillis() < optimisticLockUntilMs && !optimisticWpMode.isEmpty()) {
                    curMode = optimisticWpMode;
                }
                int idx = 0;
                for (int i = 0; i < ApplianceHelper.WP_MODES.length; i++) {
                    if (ApplianceHelper.WP_MODES[i].equals(curMode)) {
                        idx = (i + 1) % ApplianceHelper.WP_MODES.length;
                        break;
                    }
                }
                String nextMode = ApplianceHelper.WP_MODES[idx];
                optimisticWpMode = nextMode;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                sendSelectOption(ApplianceHelper.WP_NO_OLD_MODE, nextMode);
                Toast.makeText(getContext(), "无陈水模式：" + nextMode, Toast.LENGTH_SHORT).show();
            }
            refresh();
            return;
        }

        EntityState p = store.get(entityId);
            nextUnavail = (p == null || p.isUnavailable());
            boolean powerOn = (!nextUnavail && p.isOn());

            EntityState r = runningEntity.isEmpty() ? null : store.get(runningEntity);
            boolean runningFlag = powerOn && (runningEntity.isEmpty() || (r != null && r.isOn()));
            loaded = (p != null) && (runningEntity.isEmpty() || r != null);

            boolean pausedNow = powerOn && runningFlag && pauseValue.equals(st(runStateEntity));
            if (SystemClock.uptimeMillis() < optimisticLockUntilMs && !nextUnavail) {
                if (powerOn && runningFlag && (pausedNow == optimisticPaused)) {
                    optimisticLockUntilMs = 0L;
                } else {
                    powerOn = true;
                    runningFlag = true;
                    pausedNow = optimisticPaused;
                }
            }

            nextActive = powerOn && runningFlag;
            nextPaused = nextActive && pausedNow;

            double minVal = num(minutesEntity);
            if (!Double.isNaN(minVal)) {
                double hrVal = num(hoursEntity);
                remain = (int) Math.round((Double.isNaN(hrVal) ? 0.0 : hrVal) * 60.0 + minVal);
            }

            String stage = st(stageEntity).trim();
            if ("unavailable".equalsIgnoreCase(stage) || "unknown".equalsIgnoreCase(stage)) {
                stage = "";
            }
            String prog = st(ApplianceHelper.DW_PROGRAM).trim();
            if ("unavailable".equalsIgnoreCase(prog) || "unknown".equalsIgnoreCase(prog)) {
                prog = "";
            }

            if (nextUnavail) {
                sub = "离线";
            } else if (!powerOn) {
                sub = prog.isEmpty() ? "关闭" : ("关闭 · " + prog);
            } else if (nextPaused) {
                sub = !stage.isEmpty() ? ("已暂停 · " + stage) : (prog.isEmpty() ? "已暂停" : ("已暂停 · " + prog));
            } else if (nextActive) {
                String head = !stage.isEmpty() ? stage : "运行中";
                sub = prog.isEmpty() ? head : (head + " · " + prog);
            } else {
                String head = !stage.isEmpty() ? stage : "待机";
                sub = prog.isEmpty() ? head : (head + " · " + prog);
            }

            if (nextActive) {
                String remShort = ApplianceHelper.formatRemainShort(remain);
                badge = !remShort.isEmpty() ? remShort : (nextPaused ? "已暂停" : "运行中");
            } else {
                badge = !prog.isEmpty() ? prog : "选程序";
            }
        }

        if (customFillFrac >= 0f) {
            fillFrac = customFillFrac;
        } else if (isFridge) {
            fillFrac = nextActive ? 1.0f : 0f;
        } else if (isRice) {
            String rStatus = cleanState(st(ApplianceHelper.RICE_STATUS));
            int totalMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_TOTAL));
            int leftMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_LEFT));
            if ("烹饪中".equals(rStatus) && leftMin > 0 && totalMin > 0) {
                fillFrac = Math.max(0.08f, Math.min(1.0f, leftMin / (float) totalMin));
            } else {
                fillFrac = nextActive ? 1.0f : 0f;
            }
        } else {
            int peak = prefs.getInt(peakKey, 0);
            if (nextActive && remain > 0 && remain > peak) {
                peak = remain;
                prefs.edit().putInt(peakKey, peak).apply();
            } else if (loaded && !nextActive && peak != 0) {
                peak = 0;
                prefs.edit().remove(peakKey).apply();
            }

            if (nextActive) {
                if (remain > 0 && peak > 0) {
                    fillFrac = Math.max(0.06f, Math.min(1.0f, remain / (float) peak));
                } else {
                    fillFrac = 1.0f;
                }
            } else {
                fillFrac = 0f;
            }
        }

        isUnavailable = nextUnavail;
        activeVisual = nextActive && !nextUnavail;
        pausedVisual = nextPaused;
        alertVisual = nextAlert;
        drawnSubText = sub;
        drawnBadgeText = badge;
        badgeWidthPx = measureBadgeWidth(badge);
        cachedTitleKey = "";
        cachedSubKey = "";

        if (!visualInitialized) {
            visualInitialized = true;
            animFillFrac = fillFrac;
            activeFrac = activeVisual ? 1f : 0f;
            invalidate();
        } else {
            animateFillTo(fillFrac);
            if (prevActive != activeVisual) {
                setActiveAnimated(activeVisual, !prevActive && activeVisual);
            } else {
                invalidate();
            }
        }
    }

    private float measureBadgeWidth(String text) {
        if (text == null || text.isEmpty()) return 0f;
        float tw = badgePaint.measureText(text);
        return Math.max(46f * density, tw + 18f * density);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cardRect.set(0f, 0f, w, h);
        float rimInset = Math.max(0.5f, 0.5f * density);
        rimRect.set(rimInset, rimInset, Math.max(rimInset, w - rimInset), Math.max(rimInset, h - rimInset));
        cachedTitleMaxW = -1f;
        cachedSubMaxW = -1f;
        rimH = -1;
    }

    private void updateRimShader(int h, boolean active) {
        if (h <= 0) return;
        if (rimH == h && rimOn == active && rimPaint.getShader() != null) return;
        rimH = h;
        rimOn = active;
        rimPaint.setShader(new LinearGradient(
                0f, 0f, 0f, h,
                active ? Theme.RIM_ON_TOP : Theme.RIM_OFF_TOP,
                active ? Theme.RIM_ON_BOTTOM : Theme.RIM_OFF_BOTTOM,
                Shader.TileMode.CLAMP
        ));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        float r = Math.min(cornerRadius, h * 0.5f);
        float t = isUnavailable ? 0f : activeFrac;

        int bgCol = isUnavailable ? Theme.CARD_UNAVAILABLE
                : MotionHelper.lerpArgb(Theme.CARD_OFF, Theme.CARD_LIGHT_BASE_ON, t);
        bgPaint.setColor(bgCol);
        canvas.drawRoundRect(cardRect, r, r, bgPaint);

        if (t > 0.01f && animFillFrac > 0.005f && !isUnavailable) {
            int fCol = pausedVisual ? Theme.CARD_HEAT_FILL_ON : Theme.CARD_COOL_FILL_ON;
            int eCol = pausedVisual ? Theme.CARD_LIGHT_EDGE : Theme.CARD_COVER_EDGE;
            fillPaint.setColor(fCol);
            fillPaint.setAlpha(Math.round(255 * t));
            if (animFillFrac >= 0.99f) {
                canvas.drawRoundRect(cardRect, r, r, fillPaint);
            } else {
                float fillW = w * animFillFrac;
                int save = canvas.save();
                canvas.clipRect(0f, 0f, fillW, h);
                canvas.drawRoundRect(cardRect, r, r, fillPaint);
                canvas.restoreToCount(save);
                if (fillW > r && fillW < w - r) {
                    edgePaint.setColor(eCol);
                    edgePaint.setAlpha(Math.round(255 * t));
                    canvas.drawLine(fillW, density, fillW, h - density, edgePaint);
                }
            }
            fillPaint.setAlpha(255);
            edgePaint.setAlpha(255);
        }

        float circleR = Math.min(18f * density, h * 0.30f);
        float circleCx = 10f * density + circleR;
        float circleCy = h * 0.5f;
        int activeBadgeCol = alertVisual ? Theme.ALERT_RED
                : (pausedVisual ? Theme.BADGE_PAUSED : Theme.BADGE_APPLIANCE);
        circlePaint.setColor(isColorIcon
                ? MotionHelper.lerpArgb(Theme.ICON_SLOT_OFF, Theme.ICON_SLOT_ON, t)
                : MotionHelper.lerpArgb(Theme.ICON_CIRCLE_OFF, activeBadgeCol, t));
        iconPaint.setColor(isColorIcon
                ? 0xFFFFFFFF
                : MotionHelper.lerpArgb(Theme.TEXT_SECONDARY, Theme.ICON_ON_ACCENT, t));

        if (Math.abs(iconScale - 1f) > 0.002f) {
            int sIcon = canvas.save();
            canvas.scale(iconScale, iconScale, circleCx, circleCy);
            canvas.drawCircle(circleCx, circleCy, circleR, circlePaint);
            MdiIcons.drawTransitionIcon(canvas, isColorIcon, iconBitmap, iconOffBitmap, circleCx, circleCy, t, iconPaint);
            canvas.restoreToCount(sIcon);
        } else {
            canvas.drawCircle(circleCx, circleCy, circleR, circlePaint);
            MdiIcons.drawTransitionIcon(canvas, isColorIcon, iconBitmap, iconOffBitmap, circleCx, circleCy, t, iconPaint);
        }

        float badgeH = 26f * density;
        float badgeRight = w - 10f * density;
        float badgeLeft = badgeRight - badgeWidthPx;
        float rightTextLimit = (badgeWidthPx > 0f && w > 140f * density) ? (badgeLeft - 8f * density) : badgeRight;

        float textX = circleCx + circleR + 8f * density;
        float maxW = Math.max(20f, rightTextLimit - textX);

        if (!title.equals(cachedTitleKey) || Math.abs(maxW - cachedTitleMaxW) > 1f) {
            cachedTitleKey = title;
            cachedTitleMaxW = maxW;
            cachedDrawnTitle = TextUtils.ellipsize(title, titlePaint, maxW, TextUtils.TruncateAt.END);
        }
        titlePaint.setColor(MotionHelper.lerpArgb(Theme.TEXT_PRIMARY, Theme.TEXT_DARK_PRIMARY, t));
        float tY = h * 0.37f - (titlePaint.ascent() + titlePaint.descent()) * 0.5f;
        canvas.drawText(cachedDrawnTitle, 0, cachedDrawnTitle.length(), textX, tY, titlePaint);

        if (!drawnSubText.equals(cachedSubKey) || Math.abs(maxW - cachedSubMaxW) > 1f) {
            cachedSubKey = drawnSubText;
            cachedSubMaxW = maxW;
            cachedDrawnSub = TextUtils.ellipsize(drawnSubText, subPaint, maxW, TextUtils.TruncateAt.END);
        }
        subPaint.setColor(MotionHelper.lerpArgb(Theme.TEXT_SECONDARY, Theme.TEXT_DARK_SECONDARY, t));
        float sY = h * 0.69f - (subPaint.ascent() + subPaint.descent()) * 0.5f;
        canvas.drawText(cachedDrawnSub, 0, cachedDrawnSub.length(), textX, sY, subPaint);

        if (badgeWidthPx > 0f && w > 140f * density) {
            float badgeTop = (h - badgeH) * 0.5f;
            badgeRect.set(badgeLeft, badgeTop, badgeRight, badgeTop + badgeH);
            badgeBgPaint.setColor(MotionHelper.lerpArgb(Theme.PILL_OFF, Theme.PILL_ON_LIGHT_CARD, t));
            canvas.drawRoundRect(badgeRect, badgeH * 0.5f, badgeH * 0.5f, badgeBgPaint);

            badgePaint.setColor(MotionHelper.lerpArgb(Theme.TEXT_PRIMARY, Theme.TEXT_DARK_PRIMARY, t));
            float tw = badgePaint.measureText(drawnBadgeText);
            float bx = badgeLeft + (badgeWidthPx - tw) * 0.5f;
            float by = h * 0.5f - (badgePaint.ascent() + badgePaint.descent()) * 0.5f;
            canvas.drawText(drawnBadgeText, bx, by, badgePaint);
        }

        updateRimShader(h, activeVisual);
        float rimR = Math.max(0f, r - 0.5f * density);
        canvas.drawRoundRect(rimRect, rimR, rimR, rimPaint);

        glassTouch.setLightSurface(activeVisual && !Theme.isNight());
        glassTouch.draw(canvas, cardRect, r);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (isUnavailable && !isWasher) return false;
        int action = ev.getActionMasked();
        float x = ev.getX();
        float y = ev.getY();

        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                touchPending = true;
                glassTouch.onDown(x, y);
                animate().cancel();
                animate().scaleX(0.985f).scaleY(0.985f).setDuration(75L).setInterpolator(MotionHelper.DECEL).start();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (!touchPending) return false;
                glassTouch.onMove(x, y);
                if (Math.hypot(x - downX, y - downY) >= touchSlopPx) {
                    touchPending = false;
                    glassTouch.onCancel();
                    animate().cancel();
                    animate().scaleX(1.0f).scaleY(1.0f).setDuration(150L).setInterpolator(MotionHelper.DECEL).start();
                    return false;
                }
                return true;

            case MotionEvent.ACTION_UP:
                glassTouch.onUp();
                animate().cancel();
                animate().scaleX(1.0f).scaleY(1.0f).setDuration(180L).setInterpolator(MotionHelper.DECEL).start();
                if (touchPending) {
                    touchPending = false;
                    if (downX <= iconHitRightPx || detailOpener == null) {
                        handleIconStartPause();
                    } else {
                        detailOpener.openDeviceDetail(entityId, title, iconName, cfg);
                    }
                    return true;
                }
                return false;

            case MotionEvent.ACTION_CANCEL:
                touchPending = false;
                glassTouch.onCancel();
                animate().cancel();
                animate().scaleX(1.0f).scaleY(1.0f).setDuration(150L).setInterpolator(MotionHelper.DECEL).start();
                return true;
        }
        return super.onTouchEvent(ev);
    }

    private void handleIconStartPause() {
        triggerIconPop();
        if (isWasher) {
            if (isUnavailable) {
                Toast.makeText(getContext(), "洗衣机离线，暂无法操作", Toast.LENGTH_SHORT).show();
                return;
            }
            handler.removeCallbacks(washerStartVerifyRunnable);
            String raw = st(ApplianceHelper.WASHER_STATE);
            int remain = numInt(ApplianceHelper.WASHER_LEFT);
            boolean running = ApplianceHelper.isWasherRunning(raw);
            boolean paused = ApplianceHelper.isWasherPaused(raw, remain);
            if (SystemClock.uptimeMillis() < optimisticLockUntilMs) {
                running = !optimisticPaused;
                paused = optimisticPaused;
            }
            if (running && !paused) {
                optimisticPaused = true;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("button", "press", ApplianceHelper.WASHER_BTN_PAUSE, null,
                        new HaWebSocketClient.ServiceResultCallback() {
                            @Override
                            public void onResult(final boolean ok, final String err) {
                                handler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (!ok && isAttachedToWindow()) {
                                            optimisticLockUntilMs = 0L;
                                            refresh();
                                            Toast.makeText(getContext(),
                                                    "暂停失败：" + (err != null ? err : "请重试"),
                                                    Toast.LENGTH_SHORT).show();
                                        }
                                    }
                                });
                            }
                        });
                Toast.makeText(getContext(), "已发送暂停指令", Toast.LENGTH_SHORT).show();
            } else {
                optimisticPaused = false;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("button", "press", ApplianceHelper.WASHER_BTN_START, null,
                        new HaWebSocketClient.ServiceResultCallback() {
                            @Override
                            public void onResult(final boolean ok, final String err) {
                                handler.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (!ok && isAttachedToWindow()) {
                                            handler.removeCallbacks(washerStartVerifyRunnable);
                                            optimisticLockUntilMs = 0L;
                                            refresh();
                                            Toast.makeText(getContext(),
                                                    "启动失败：" + (err != null ? err : "请重试"),
                                                    Toast.LENGTH_SHORT).show();
                                        }
                                    }
                                });
                            }
                        });
                Toast.makeText(getContext(), "已发送启动指令", Toast.LENGTH_SHORT).show();
                handler.postDelayed(washerStartVerifyRunnable, 6000L);
            }
            refresh();
            return;
        }

        if (isFridge) {
            String mode = cleanState(st(ApplianceHelper.FRIDGE_MODE));
            if (SystemClock.uptimeMillis() < optimisticLockUntilMs && !optimisticFridgeMode.isEmpty()) {
                mode = optimisticFridgeMode;
            }
            String target = ApplianceHelper.isFridgeBoostMode(mode) ? "智能" : "速冷";
            optimisticFridgeMode = target;
            optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
            sendSelectOption(ApplianceHelper.FRIDGE_MODE, target);
            Toast.makeText(getContext(),
                    "智能".equals(target) ? "已恢复冰箱智能模式" : "已开启冰箱速冷模式",
                    Toast.LENGTH_SHORT).show();
            refresh();
            return;
        }

        if (isRice) {
            String status = cleanState(st(ApplianceHelper.RICE_STATUS));
            if (SystemClock.uptimeMillis() < optimisticLockUntilMs) {
                status = optimisticRiceRunning ? "烹饪中" : "待机中";
            }
            if (ApplianceHelper.isRiceActive(status)) {
                optimisticRiceRunning = false;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("button", "press", ApplianceHelper.RICE_CANCEL_BTN, null);
                Toast.makeText(getContext(), "已停止电饭煲", Toast.LENGTH_SHORT).show();
            } else {
                int armedCode = prefs.getInt(ApplianceHelper.PREF_RICE_MODE, 2);
                optimisticRiceRunning = true;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                sendNotifyMessage(ApplianceHelper.RICE_START_NOTIFY, "[" + armedCode + "]");
                Toast.makeText(getContext(), "已启动电饭煲：" + ApplianceHelper.riceModeLabel(armedCode),
                        Toast.LENGTH_SHORT).show();
            }
            refresh();
            return;
        }

        if (isVacuum) {
            boolean vacActive = activeVisual && !pausedVisual && !alertVisual;
            if (vacActive) {
                optimisticVacRunning = false;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("vacuum", "pause", ApplianceHelper.VAC_ENTITY, null);
                Toast.makeText(getContext(), "已暂停石头 P20 Ultra", Toast.LENGTH_SHORT).show();
            } else {
                optimisticVacRunning = true;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("vacuum", "start", ApplianceHelper.VAC_ENTITY, null);
                Toast.makeText(getContext(), "已启动石头 P20 Ultra 清扫", Toast.LENGTH_SHORT).show();
            }
            refresh();
            return;
        }

        if (isWaterPurifier) {
            String status = cleanState(st(ApplianceHelper.WP_STATUS));
            if (ApplianceHelper.isWaterPurifierProducing(status)) {
                ws.callEntityService("button", "press", ApplianceHelper.WP_BTN_STOP, null);
                Toast.makeText(getContext(), "已停止制水", Toast.LENGTH_SHORT).show();
            } else {
                String curMode = cleanState(st(ApplianceHelper.WP_NO_OLD_MODE));
                if (SystemClock.uptimeMillis() < optimisticLockUntilMs && !optimisticWpMode.isEmpty()) {
                    curMode = optimisticWpMode;
                }
                int idx = 0;
                for (int i = 0; i < ApplianceHelper.WP_MODES.length; i++) {
                    if (ApplianceHelper.WP_MODES[i].equals(curMode)) {
                        idx = (i + 1) % ApplianceHelper.WP_MODES.length;
                        break;
                    }
                }
                String nextMode = ApplianceHelper.WP_MODES[idx];
                optimisticWpMode = nextMode;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                sendSelectOption(ApplianceHelper.WP_NO_OLD_MODE, nextMode);
                Toast.makeText(getContext(), "无陈水模式：" + nextMode, Toast.LENGTH_SHORT).show();
            }
            refresh();
            return;
        }

        if (isRangeHood) {
            EntityState fanSt = store.get(ApplianceHelper.HOOD_FAN);
            boolean fanOn = fanSt != null && !fanSt.isUnavailable() && fanSt.isOn();
            if (SystemClock.uptimeMillis() < optimisticLockUntilMs) {
                fanOn = optimisticHoodOn;
            }
            if (fanOn) {
                optimisticHoodOn = false;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("fan", "turn_off", ApplianceHelper.HOOD_FAN, null);
                Toast.makeText(getContext(), "已关闭米家净烟机 P1", Toast.LENGTH_SHORT).show();
            } else {
                optimisticHoodOn = true;
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("fan", "turn_on", ApplianceHelper.HOOD_FAN, null);
                Toast.makeText(getContext(), "已开启米家净烟机 P1", Toast.LENGTH_SHORT).show();
            }
            refresh();
            return;
        }

        EntityState p = store.get(entityId);
        boolean powerOn = (p != null && !p.isUnavailable() && p.isOn());
        EntityState r = runningEntity.isEmpty() ? null : store.get(runningEntity);
        boolean runningFlag = powerOn && (runningEntity.isEmpty() || (r != null && r.isOn()));
        boolean pausedNow = powerOn && runningFlag && pauseValue.equals(st(runStateEntity));
        if (SystemClock.uptimeMillis() < optimisticLockUntilMs) {
            powerOn = true;
            runningFlag = true;
            pausedNow = optimisticPaused;
        }

        if (powerOn && runningFlag && !pausedNow) {
            optimisticPaused = true;
            optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
            sendSelectOption(runStateEntity, pauseValue);
            Toast.makeText(getContext(), "已暂停洗碗机", Toast.LENGTH_SHORT).show();
        } else if (powerOn) {
            optimisticPaused = false;
            optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
            sendSelectOption(runStateEntity, runValue);
            Toast.makeText(getContext(), "已启动洗碗机", Toast.LENGTH_SHORT).show();
        } else {
            optimisticPaused = false;
            optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
            ws.callEntityService("switch", "turn_on", entityId, null);
            handler.removeCallbacks(delayedDwStartRunnable);
            handler.postDelayed(delayedDwStartRunnable, 600L);
            Toast.makeText(getContext(), "已开机并启动洗碗机", Toast.LENGTH_SHORT).show();
        }
        refresh();
    }

    private void sendSelectOption(String selectEntity, String option) {
        if (selectEntity == null || selectEntity.isEmpty()) return;
        int dot = selectEntity.indexOf('.');
        if (dot <= 0) return;
        try {
            JSONObject extra = new JSONObject();
            extra.put("option", option);
            ws.callEntityService(selectEntity.substring(0, dot), "select_option", selectEntity, extra);
        } catch (Exception ignored) {
        }
    }

    private void sendNotifyMessage(String notifyEntity, String message) {
        if (notifyEntity == null || notifyEntity.isEmpty()) return;
        try {
            JSONObject extra = new JSONObject();
            extra.put("message", message);
            ws.callEntityService("notify", "send_message", notifyEntity, extra);
        } catch (Exception ignored) {
        }
    }

    private static String cleanState(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty() || "unavailable".equalsIgnoreCase(s) || "unknown".equalsIgnoreCase(s)) {
            return "";
        }
        return s;
    }

    private static String fmtTempInt(String raw) {
        String s = cleanState(raw);
        if (s.isEmpty()) return "";
        try {
            return Math.round(Double.parseDouble(s)) + "°";
        } catch (NumberFormatException e) {
            return s + "°";
        }
    }
}
