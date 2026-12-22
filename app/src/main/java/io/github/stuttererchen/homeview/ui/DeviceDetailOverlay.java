package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Pure-native Apple Home centered two-column Liquid Glass device detail control overlay:
 * - Covers lights (brightness + kelvin slider + presets + RGB swatches), climates/water_heater/blanket
 *   (temp vertical slider + +/- step buttons + modes + fan segmented bar + swing + ECO/soft-wind),
 *   fans/purifier/hood (speed vertical slider + presets + steps + oscillate + hood light/PM2.5),
 *   and covers (position vertical slider + open/stop/close + quick percentages).
 * - Zero LAYER_TYPE_HARDWARE / .withLayer(), zero canvas.clipPath(), zero onDraw allocations.
 * - 60 FPS drag preview with single HA service commit on ACTION_UP + 20s inactivity auto-dismiss.
 */
public final class DeviceDetailOverlay extends FrameLayout implements StateStore.GlobalListener {

    public interface DetailOpener {
        void openDeviceDetail(String entityId, String title, String iconName, JSONObject cardCfg);
    }

    private interface StateBinder {
        void refresh(EntityState st);
    }

    private interface OptimisticPowerUpdater {
        void onPowerToggled(boolean nextOn);
    }

    private static final long AUTO_DISMISS_MS = 20_000L;
    private static final long OPTIMISTIC_LOCK_MS = 1500L;
    private static final int MEDIA_FEATURE_TURN_ON = 128;

    private static final int[] KELVIN_CANDIDATES = {2200, 2700, 3200, 4000, 5000, 6500};
    private static final int[] RGB_PRESETS = {
            0xFFFF9F0A, // Warm Orange
            0xFFFF6482, // Soft Pink
            0xFFBF5AF2, // Lavender Purple
            0xFF0A84FF, // Aurora Blue
            0xFF5AC8FA, // Sky Cyan
            0xFF30D158  // Forest Green
    };

    private final StateStore store;
    private final HaWebSocketClient ws;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final View scrimView;
    private final LinearLayout panelCard;
    private final GradientDrawable headerBadgeBg;
    private final MdiIcons.IconView headerIcon;
    private final TextView headerTitle;
    private final TextView headerSubtitle;
    private final LinearLayout powerPill;
    private final GlassDrawable powerPillBg;
    private final MdiIcons.IconView powerPillIcon;
    private final TextView powerPillLabel;
    private final LinearLayout bodyRoot;

    private final List<StateBinder> binders = new ArrayList<>();
    private final List<String> companionEntityIds = new ArrayList<>();

    private String currentEntityId;
    private String currentDomain = "";
    private String currentTitle = "";
    private String currentIconName = "mdi:lightbulb";
    private JSONObject currentCardCfg;
    private AdaptiveLightingBinding currentAdaptiveBinding;
    private int currentAccentColor = Theme.BADGE_APPLIANCE;
    private boolean globalSubscribed = false;
    private boolean refreshPending = false;
    private long optimisticLockUntilMs = 0L;
    private OptimisticPowerUpdater optimisticPowerUpdater;
    private boolean showing = false;

    private final Runnable autoDismissRunnable = new Runnable() {
        @Override
        public void run() {
            dismiss();
        }
    };

    private final Runnable delayedDwStartRunnable = new Runnable() {
        @Override
        public void run() {
            if (!showing) return;
            sendSelectOption(ApplianceHelper.DW_RUN_STATE, ApplianceHelper.DW_RUN_VAL);
        }
    };

    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshPending = false;
            if (!showing || currentEntityId == null) return;
            long now = SystemClock.uptimeMillis();
            if (now < optimisticLockUntilMs) {
                refreshPending = true;
                handler.postDelayed(this, Math.max(30L, optimisticLockUntilMs - now + 20L));
                return;
            }
            applyCurrentState();
        }
    };

    public DeviceDetailOverlay(Context ctx, StateStore store, HaWebSocketClient ws) {
        super(ctx);
        this.store = store;
        this.ws = ws;

        forceHasOverlappingRendering(false);
        setVisibility(GONE);
        setAlpha(0f);

        scrimView = new View(ctx) {
            @Override
            public boolean hasOverlappingRendering() {
                return false;
            }
        };
        scrimView.forceHasOverlappingRendering(false);
        scrimView.setBackgroundColor(Theme.MODAL_SCRIM_DARK);
        scrimView.setClickable(true);
        scrimView.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        addView(scrimView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        panelCard = new LinearLayout(ctx) {
            @Override
            public boolean hasOverlappingRendering() {
                return false;
            }
        };
        panelCard.forceHasOverlappingRendering(false);
        panelCard.setOrientation(LinearLayout.VERTICAL);
        panelCard.setClickable(true);
        panelCard.setBackground(Theme.borderedPill(
                Theme.POPOVER_BG, Theme.POPOVER_BORDER,
                Math.max(1, Theme.dp(ctx, 1f)),
                Theme.dpf(ctx, Theme.POPOVER_RADIUS_DP)));
        panelCard.setPadding(
                Theme.dp(ctx, 18f),
                Theme.dp(ctx, 16f),
                Theme.dp(ctx, 18f),
                Theme.dp(ctx, 18f));

        // Top Header Bar
        LinearLayout headerRow = new LinearLayout(ctx);
        headerRow.forceHasOverlappingRendering(false);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.bottomMargin = Theme.dp(ctx, 14f);

        int badgeSz = Theme.dp(ctx, 42f);
        FrameLayout headerBadge = new FrameLayout(ctx);
        headerBadge.forceHasOverlappingRendering(false);
        headerBadgeBg = Theme.pill(Theme.ICON_CIRCLE_OFF, badgeSz * 0.5f);
        headerBadge.setBackground(headerBadgeBg);
        headerIcon = new MdiIcons.IconView(ctx, "mdi:lightbulb", 30, Theme.ICON_ON_ACCENT);
        FrameLayout.LayoutParams hilp = new FrameLayout.LayoutParams(badgeSz, badgeSz);
        hilp.gravity = Gravity.CENTER;
        headerBadge.addView(headerIcon, hilp);
        LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(badgeSz, badgeSz);
        hblp.rightMargin = Theme.dp(ctx, 10f);
        headerRow.addView(headerBadge, hblp);

        LinearLayout titleBox = new LinearLayout(ctx);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        headerTitle = new TextView(ctx);
        headerTitle.setTextColor(Theme.TEXT_PRIMARY);
        headerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        headerTitle.setTypeface(Fonts.semibold(ctx));
        headerTitle.setSingleLine(true);
        headerTitle.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(headerTitle);

        headerSubtitle = new TextView(ctx);
        headerSubtitle.setTextColor(Theme.TEXT_SECONDARY);
        headerSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.0f);
        headerSubtitle.setTypeface(Fonts.medium(ctx));
        Fonts.numeric(headerSubtitle);
        headerSubtitle.setSingleLine(true);
        headerSubtitle.setEllipsize(TextUtils.TruncateAt.END);
        titleBox.addView(headerSubtitle);
        headerRow.addView(titleBox, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        powerPill = new LinearLayout(ctx);
        powerPill.forceHasOverlappingRendering(false);
        powerPill.setOrientation(LinearLayout.HORIZONTAL);
        powerPill.setGravity(Gravity.CENTER);
        powerPill.setMinimumHeight(Theme.dp(ctx, 34f));
        powerPill.setPadding(Theme.dp(ctx, 12f), Theme.dp(ctx, 6f), Theme.dp(ctx, 12f), Theme.dp(ctx, 6f));
        powerPillBg = new GlassDrawable(ctx, false, Theme.PILL_OFF, Theme.dpf(ctx, 17f));
        powerPill.setBackground(powerPillBg);
        powerPill.setClickable(true);
        MotionHelper.attachGlassPress(powerPill, -1f, 0.94f);
        powerPillIcon = new MdiIcons.IconView(ctx, "mdi:power", 15, Theme.TEXT_PRIMARY);
        LinearLayout.LayoutParams pplp = new LinearLayout.LayoutParams(Theme.dp(ctx, 16f), Theme.dp(ctx, 16f));
        pplp.rightMargin = Theme.dp(ctx, 4f);
        powerPill.addView(powerPillIcon, pplp);
        powerPillLabel = new TextView(ctx);
        powerPillLabel.setTextColor(Theme.TEXT_PRIMARY);
        powerPillLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.0f);
        powerPillLabel.setTypeface(Fonts.semibold(ctx));
        powerPillLabel.setSingleLine(true);
        powerPill.addView(powerPillLabel);
        LinearLayout.LayoutParams pRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Theme.dp(ctx, 34f));
        pRowLp.leftMargin = Theme.dp(ctx, 8f);
        headerRow.addView(powerPill, pRowLp);

        int closeSz = Theme.dp(ctx, 34f);
        FrameLayout closeBtn = new FrameLayout(ctx);
        closeBtn.forceHasOverlappingRendering(false);
        closeBtn.setBackground(new GlassDrawable(ctx, false, Theme.PILL_OFF, closeSz * 0.5f));
        closeBtn.setClickable(true);
        MotionHelper.attachGlassPress(closeBtn, -1f, 0.92f);
        MdiIcons.IconView closeIv = new MdiIcons.IconView(ctx, "mdi:close", 17, Theme.TEXT_PRIMARY);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(closeSz, closeSz);
        clp.gravity = Gravity.CENTER;
        closeBtn.addView(closeIv, clp);
        closeBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        LinearLayout.LayoutParams cRowLp = new LinearLayout.LayoutParams(closeSz, closeSz);
        cRowLp.leftMargin = Theme.dp(ctx, 8f);
        headerRow.addView(closeBtn, cRowLp);

        panelCard.addView(headerRow, hlp);

        bodyRoot = new LinearLayout(ctx);
        bodyRoot.forceHasOverlappingRendering(false);
        bodyRoot.setOrientation(LinearLayout.HORIZONTAL);
        bodyRoot.setGravity(Gravity.TOP);
        panelCard.addView(bodyRoot, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LayoutParams panelLp = new LayoutParams(Theme.dp(ctx, 580f), LayoutParams.WRAP_CONTENT);
        panelLp.gravity = Gravity.CENTER;
        addView(panelCard, panelLp);
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
    }

    public boolean isShowing() {
        return showing && getVisibility() == VISIBLE;
    }

    public void show(String entityId, String title, String iconName, JSONObject cardCfg) {
        show(entityId, title, iconName, cardCfg, Float.NaN, Float.NaN);
    }

    public void show(String entityId, String title, String iconName, JSONObject cardCfg,
                     float sourceCenterX, float sourceCenterY) {
        if (entityId == null || entityId.isEmpty()) return;
        this.currentEntityId = entityId;
        int dot = entityId.indexOf('.');
        this.currentDomain = dot > 0 ? entityId.substring(0, dot) : "";
        this.currentTitle = (title != null && !title.isEmpty()) ? title : entityId;
        if (isElectricBlanketDetail()) {
            this.currentTitle = ApplianceHelper.normalizeBlanketTitle(this.currentTitle);
        }
        this.currentIconName = MdiIcons.resolveForEntity(
                entityId,
                (iconName != null && !iconName.isEmpty()) ? iconName : defaultIconForDomain(currentDomain));
        this.currentCardCfg = cardCfg != null ? cardCfg : new JSONObject();
        this.currentAccentColor = "light".equals(currentDomain)
                ? Theme.BADGE_LIGHT_ON
                : (isElectricBlanketDetail()
                        ? Theme.BADGE_HEAT
                        : (isWasherDetail() || isDishwasherDetail() || isFridgeDetail() || isRiceDetail()
                                || isVacuumDetail() || isWaterPurifierDetail()
                                ? Theme.BADGE_APPLIANCE
                                : Theme.badgeColorFor(entityId, currentTitle)));
        handler.removeCallbacks(refreshRunnable);
        refreshPending = false;
        this.optimisticLockUntilMs = 0L;
        this.optimisticPowerUpdater = null;

        binders.clear();
        companionEntityIds.clear();
        currentAdaptiveBinding = null;
        bodyRoot.removeAllViews();

        EntityState st = store.get(entityId);
        headerTitle.setText(currentTitle);
        headerIcon.setIcon(currentIconName);

        buildContentForEntity(st);
        applyCurrentState();

        if (!globalSubscribed) {
            globalSubscribed = true;
            store.addGlobalListener(this);
        }
        resetAutoDismissTimer();

        boolean wasHidden = !showing || getVisibility() != VISIBLE;
        showing = true;
        if (wasHidden) {
            animate().cancel();
            panelCard.animate().cancel();
            setVisibility(VISIBLE);
            setAlpha(0f);
            if (!Float.isNaN(sourceCenterX) && !Float.isNaN(sourceCenterY)
                    && getWidth() > 0 && getHeight() > 0) {
                Context ctx = getContext();
                float maxDx = Theme.dpf(ctx, 96f);
                float maxDy = Theme.dpf(ctx, 56f);
                float dx = Math.max(-maxDx, Math.min(maxDx, (sourceCenterX - getWidth() * 0.5f) * 0.28f));
                float dy = Math.max(-maxDy, Math.min(maxDy, (sourceCenterY - getHeight() * 0.5f) * 0.28f));
                panelCard.setScaleX(0.86f);
                panelCard.setScaleY(0.86f);
                panelCard.setTranslationX(dx);
                panelCard.setTranslationY(dy);
                animate().alpha(1f).setDuration(220L).setInterpolator(MotionHelper.APPLE_EASE).withEndAction(null).start();
                panelCard.animate()
                        .scaleX(1f).scaleY(1f).translationX(0f).translationY(0f)
                        .setDuration(250L).setInterpolator(MotionHelper.APPLE_EASE).start();
            } else {
                panelCard.setScaleX(0.94f);
                panelCard.setScaleY(0.94f);
                panelCard.setTranslationX(0f);
                panelCard.setTranslationY(Theme.dpf(getContext(), 10f));
                animate().alpha(1f).setDuration(210L).setInterpolator(MotionHelper.APPLE_EASE).withEndAction(null).start();
                panelCard.animate()
                        .scaleX(1f).scaleY(1f).translationX(0f).translationY(0f)
                        .setDuration(220L).setInterpolator(MotionHelper.APPLE_EASE).start();
            }
        }
    }

    public void dismiss() {
        if (!showing && getVisibility() != VISIBLE) return;
        showing = false;
        handler.removeCallbacks(autoDismissRunnable);
        handler.removeCallbacks(refreshRunnable);
        handler.removeCallbacks(delayedDwStartRunnable);
        refreshPending = false;
        optimisticPowerUpdater = null;
        if (globalSubscribed) {
            globalSubscribed = false;
            store.removeGlobalListener(this);
        }
        animate().cancel();
        panelCard.animate().cancel();
        panelCard.animate()
                .scaleX(0.96f).scaleY(0.96f).translationY(Theme.dpf(getContext(), 6f))
                .setDuration(150L).setInterpolator(MotionHelper.APPLE_EASE).start();
        animate().alpha(0f).setDuration(150L).setInterpolator(MotionHelper.APPLE_EASE)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        setVisibility(GONE);
                        panelCard.setScaleX(1f);
                        panelCard.setScaleY(1f);
                        panelCard.setTranslationX(0f);
                        panelCard.setTranslationY(0f);
                        binders.clear();
                        companionEntityIds.clear();
                        bodyRoot.removeAllViews();
                    }
                }).start();
    }

    public void dismissImmediate() {
        showing = false;
        handler.removeCallbacksAndMessages(null);
        refreshPending = false;
        optimisticPowerUpdater = null;
        if (globalSubscribed) {
            globalSubscribed = false;
            store.removeGlobalListener(this);
        }
        animate().cancel();
        panelCard.animate().cancel();
        panelCard.setScaleX(1f);
        panelCard.setScaleY(1f);
        panelCard.setTranslationX(0f);
        panelCard.setTranslationY(0f);
        setAlpha(0f);
        setVisibility(GONE);
        binders.clear();
        companionEntityIds.clear();
        currentAdaptiveBinding = null;
        bodyRoot.removeAllViews();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (showing && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            resetAutoDismissTimer();
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null);
        if (globalSubscribed) {
            globalSubscribed = false;
            store.removeGlobalListener(this);
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void onStatesReplaced() {
        scheduleRefresh();
    }

    @Override
    public void onStateUpdated(String entityId, EntityState state) {
        if (!showing || currentEntityId == null) return;
        if (entityId.equals(currentEntityId) || companionEntityIds.contains(entityId)) {
            scheduleRefresh();
        }
    }

    private void scheduleRefresh() {
        if (!showing || refreshPending) return;
        refreshPending = true;
        handler.post(refreshRunnable);
    }

    private void resetAutoDismissTimer() {
        handler.removeCallbacks(autoDismissRunnable);
        if (showing) {
            handler.postDelayed(autoDismissRunnable, AUTO_DISMISS_MS);
        }
    }

    private void applyCurrentState() {
        if (currentEntityId == null) return;
        EntityState st = store.get(currentEntityId);
        updateHeader(st);
        for (StateBinder b : binders) {
            b.refresh(st);
        }
    }

    private boolean isWasherDetail() {
        return ApplianceHelper.isWasherEntity(currentEntityId);
    }

    private boolean isDishwasherDetail() {
        return ApplianceHelper.isDishwasherEntity(currentEntityId, currentCardCfg);
    }

    private boolean isFridgeDetail() {
        return ApplianceHelper.isFridgeEntity(currentEntityId);
    }

    private boolean isRiceDetail() {
        return ApplianceHelper.isRiceCookerEntity(currentEntityId);
    }

    private boolean isVacuumDetail() {
        return ApplianceHelper.isVacuumEntity(currentEntityId);
    }

    private boolean isWaterPurifierDetail() {
        return ApplianceHelper.isWaterPurifierEntity(currentEntityId);
    }

    private boolean isRangeHoodDetail() {
        return ApplianceHelper.isRangeHoodEntity(currentEntityId);
    }

    private boolean isElectricBlanketDetail() {
        return ApplianceHelper.isBlanketEntity(currentEntityId);
    }

    private String st(String eid) {
        if (eid == null || eid.isEmpty()) return "";
        EntityState es = store.get(eid);
        return (es != null && es.state != null) ? es.state : "";
    }

    private int numInt(String eid) {
        String s = st(eid).trim();
        if (s.isEmpty()) return -1;
        try {
            return (int) Math.round(Double.parseDouble(s));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private void applyHeaderIconStyle(boolean active, int fallbackBgColor, int fallbackTint) {
        if (headerIcon.isColorMode()) {
            headerIcon.setActive(active);
            int slotBg = (fallbackBgColor == Theme.ALERT_RED)
                    ? ((Theme.ALERT_RED & 0x00FFFFFF) | 0x33000000)
                    : (active ? Theme.ICON_SLOT_ON : Theme.ICON_SLOT_OFF);
            headerBadgeBg.setColor(slotBg);
        } else {
            headerBadgeBg.setColor(active ? fallbackBgColor : Theme.ICON_CIRCLE_OFF);
            headerIcon.setColor(active ? fallbackTint : Theme.TEXT_SECONDARY);
        }
    }

    private void updateHeader(EntityState st) {
        if (isWasherDetail()) {
            String raw = (st != null && st.state != null) ? st.state : "null";
            boolean unavail = (st == null || "unavailable".equalsIgnoreCase(raw) || "unknown".equalsIgnoreCase(raw));
            int remain = numInt(ApplianceHelper.WASHER_LEFT);
            boolean running = !unavail && ApplianceHelper.isWasherRunning(raw);
            boolean paused = !unavail && ApplianceHelper.isWasherPaused(raw, remain);
            boolean off = unavail || ApplianceHelper.isWasherOff(raw);
            int badgeCol = running ? Theme.BADGE_APPLIANCE : (paused ? Theme.BADGE_PAUSED : Theme.ICON_CIRCLE_OFF);
            boolean active = !unavail && !off;

            applyHeaderIconStyle(running || paused, badgeCol, Theme.ICON_ON_ACCENT);

            if (unavail) {
                headerSubtitle.setText("离线");
            } else {
                StringBuilder sb = new StringBuilder(ApplianceHelper.translateWasherState(raw, remain));
                String progCn = ApplianceHelper.translateWasherProgram(st(ApplianceHelper.WASHER_PROGRAM));
                if (!progCn.isEmpty()) sb.append(" · ").append(progCn);
                String opCn = ApplianceHelper.translateWasherOpMode(st(ApplianceHelper.WASHER_OP_MODE));
                if (!opCn.isEmpty()) sb.append(" · ").append(opCn);
                String rem = ApplianceHelper.formatRemainShort(remain);
                if (!rem.isEmpty()) sb.append(" · 剩余 ").append(rem);
                headerSubtitle.setText(sb.toString());
            }

            powerPillBg.setOn(active);
            powerPillBg.setFillColor(active ? Theme.BADGE_APPLIANCE : Theme.PILL_OFF);
            int fg = active ? Theme.textOnColor(Theme.BADGE_APPLIANCE) : Theme.TEXT_PRIMARY;
            powerPillIcon.setColor(fg);
            powerPillLabel.setTextColor(fg);
            powerPillLabel.setText("关机");
            return;
        }

        if (isDishwasherDetail()) {
            boolean unavail = (st == null || st.isUnavailable());
            boolean powerOn = !unavail && st.isOn();
            EntityState runSt = store.get(ApplianceHelper.DW_RUNNING);
            boolean running = powerOn && runSt != null && runSt.isOn();
            boolean paused = running && ApplianceHelper.DW_PAUSE_VAL.equals(st(ApplianceHelper.DW_RUN_STATE));

            int badgeCol = paused ? Theme.BADGE_PAUSED : Theme.BADGE_APPLIANCE;
            boolean highlightBadge = !unavail && (powerOn || running);
            applyHeaderIconStyle(highlightBadge, badgeCol, Theme.ICON_ON_ACCENT);

            String prog = st(ApplianceHelper.DW_PROGRAM).trim();
            if ("unavailable".equalsIgnoreCase(prog) || "unknown".equalsIgnoreCase(prog)) prog = "";
            String stage = st(ApplianceHelper.DW_STAGE).trim();
            if ("unavailable".equalsIgnoreCase(stage) || "unknown".equalsIgnoreCase(stage)) stage = "";
            int m = numInt(ApplianceHelper.DW_MIN);
            int h = Math.max(0, numInt(ApplianceHelper.DW_HOUR));
            int remain = m >= 0 ? (h * 60 + m) : -1;

            if (unavail) {
                headerSubtitle.setText("离线");
            } else if (!powerOn) {
                headerSubtitle.setText(prog.isEmpty() ? "已关机" : ("已关机 · 预设 " + prog));
            } else {
                StringBuilder sb = new StringBuilder(paused ? "已暂停" : (running ? "运行中" : "已开机"));
                if (!stage.isEmpty() && !stage.equals("待机")) sb.append(" · ").append(stage);
                if (!prog.isEmpty()) sb.append(" · ").append(prog);
                String rem = ApplianceHelper.formatRemainShort(remain);
                if (running && !rem.isEmpty()) sb.append(" · 剩余 ").append(rem);
                headerSubtitle.setText(sb.toString());
            }

            powerPillBg.setOn(powerOn);
            powerPillBg.setFillColor(powerOn ? Theme.BADGE_APPLIANCE : Theme.PILL_OFF);
            int fg = powerOn ? Theme.textOnColor(Theme.BADGE_APPLIANCE) : Theme.TEXT_PRIMARY;
            powerPillIcon.setColor(fg);
            powerPillLabel.setTextColor(fg);
            powerPillLabel.setText(powerOn ? "关机" : "开机");
            return;
        }

        if (isFridgeDetail()) {
            boolean unavail = (st == null || st.isUnavailable());
            String coldT = formatTempIntText(st(ApplianceHelper.FRIDGE_COLD_TEMP));
            String freezeT = formatTempIntText(st(ApplianceHelper.FRIDGE_FREEZE_TEMP));
            String varT = formatTempIntText(st(ApplianceHelper.FRIDGE_VAR_TEMP));
            String mode = st(ApplianceHelper.FRIDGE_MODE).trim();
            if ("unavailable".equalsIgnoreCase(mode) || "unknown".equalsIgnoreCase(mode)) mode = "";
            String doorRaw = st(ApplianceHelper.FRIDGE_DOOR_ALERT).trim();
            boolean doorOpen = ApplianceHelper.isFridgeDoorOpen(doorRaw);

            int badgeCol = doorOpen ? Theme.ALERT_RED
                    : (ApplianceHelper.isFridgeBoostMode(mode) ? Theme.BADGE_APPLIANCE : Theme.BADGE_CLIMATE);
            applyHeaderIconStyle(!unavail, badgeCol, Theme.textOnColor(badgeCol));

            if (unavail) {
                headerSubtitle.setText("离线");
            } else if (doorOpen) {
                headerSubtitle.setText("门未关提醒 · 请检查冰箱门");
            } else {
                StringBuilder sb = new StringBuilder(mode.isEmpty() ? "智能" : mode).append("模式");
                if (!coldT.isEmpty()) sb.append(" · 冷藏 ").append(coldT);
                if (!freezeT.isEmpty()) sb.append(" · 冷冻 ").append(freezeT);
                if (!varT.isEmpty()) sb.append(" · 变温 ").append(varT);
                headerSubtitle.setText(sb.toString());
            }

            boolean smartOn = !unavail && "智能".equals(mode);
            powerPillBg.setOn(smartOn);
            powerPillBg.setFillColor(smartOn ? Theme.BADGE_APPLIANCE : Theme.PILL_OFF);
            int fg = smartOn ? Theme.textOnColor(Theme.BADGE_APPLIANCE) : Theme.TEXT_PRIMARY;
            powerPillIcon.setColor(fg);
            powerPillLabel.setTextColor(fg);
            powerPillLabel.setText("智能");
            return;
        }

        if (isRiceDetail()) {
            boolean unavail = (st == null || st.isUnavailable());
            String status = (!unavail && st.state != null) ? st.state.trim() : "";
            String fault = st(ApplianceHelper.RICE_FAULT).trim();
            int totalMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_TOTAL));
            int leftMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_LEFT));
            int kwMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_KEEPWARM));
            int preMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_PRE_LEFT));
            SharedPreferences prefs = getContext().getApplicationContext()
                    .getSharedPreferences("appliance_progress", Context.MODE_PRIVATE);
            String armedLabel = ApplianceHelper.riceModeLabel(prefs.getInt(ApplianceHelper.PREF_RICE_MODE, 2));

            boolean active = !unavail && ApplianceHelper.isRiceActive(status);
            int badgeCol = "设备异常".equals(status) ? Theme.ALERT_RED
                    : ("预约中".equals(status) ? Theme.BADGE_APPLIANCE
                    : (("烹饪中".equals(status) || "保温中".equals(status)) ? Theme.BADGE_PAUSED : Theme.ICON_CIRCLE_OFF));
            applyHeaderIconStyle(active, badgeCol, Theme.ICON_ON_ACCENT);

            if (unavail) {
                headerSubtitle.setText("离线");
            } else if ("设备异常".equals(status)) {
                headerSubtitle.setText((!fault.isEmpty() && !"No Faults".equalsIgnoreCase(fault)) ? ("异常 · " + fault) : "设备异常");
            } else if ("烹饪中".equals(status)) {
                StringBuilder sb = new StringBuilder("烹饪中");
                if (leftMin > 0) sb.append(" · 剩余 ").append(ApplianceHelper.formatRemainLong(leftMin));
                if (totalMin > 0) sb.append(" · 全程 ").append(totalMin).append(" 分钟");
                headerSubtitle.setText(sb.toString());
            } else if ("预约中".equals(status)) {
                headerSubtitle.setText(preMin > 0 ? ("预约中 · " + ApplianceHelper.formatRemainLong(preMin) + "后启动") : "预约定时烹饪");
            } else if ("保温中".equals(status)) {
                headerSubtitle.setText(kwMin > 0 ? ("自动保温 · 已保温 " + kwMin + " 分钟") : "自动保温中");
            } else if ("烹饪已完成".equals(status)) {
                headerSubtitle.setText("烹饪已完成 · 预设 " + armedLabel);
            } else {
                headerSubtitle.setText((status.isEmpty() ? "待机中" : status) + " · 预设 " + armedLabel);
            }

            powerPillBg.setOn(active);
            powerPillBg.setFillColor(active ? badgeCol : Theme.PILL_OFF);
            int fg = active ? Theme.textOnColor(badgeCol) : Theme.TEXT_PRIMARY;
            powerPillIcon.setColor(fg);
            powerPillLabel.setTextColor(fg);
            powerPillLabel.setText("停止");
            return;
        }

        if (isVacuumDetail()) {
            String vacRaw = (st != null && st.state != null) ? st.state.trim() : "";
            String vacStatus = st(ApplianceHelper.VAC_STATUS).trim();
            boolean unavail = (st == null || st.isUnavailable())
                    && (vacStatus.isEmpty() || "unavailable".equalsIgnoreCase(vacStatus));
            boolean cleaningFlag = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_CLEANING));
            boolean washOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_WASH));
            boolean dryOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_DRY));
            boolean emptyOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_EMPTY));
            boolean problem = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_CLEAN_WATER))
                    || "on".equalsIgnoreCase(st(ApplianceHelper.VAC_DIRTY_WATER))
                    || "on".equalsIgnoreCase(st(ApplianceHelper.VAC_WATER_SHORTAGE))
                    || ApplianceHelper.isVacuumError(vacRaw, vacStatus,
                            st(ApplianceHelper.VAC_ERROR).trim(), st(ApplianceHelper.VAC_DOCK_ERROR).trim());
            boolean active = !unavail && (ApplianceHelper.isVacuumActive(vacRaw, vacStatus, cleaningFlag) || washOn || emptyOn);
            boolean paused = !unavail && !active && ApplianceHelper.isVacuumPaused(vacRaw, vacStatus);

            int badgeCol = problem ? Theme.ALERT_RED
                    : ((paused || dryOn) ? Theme.BADGE_PAUSED
                    : (active ? Theme.BADGE_APPLIANCE : Theme.ICON_CIRCLE_OFF));
            boolean highlightBadge = !unavail && (problem || active || paused || dryOn);
            applyHeaderIconStyle(highlightBadge, badgeCol, Theme.ICON_ON_ACCENT);

            int bat = numInt(ApplianceHelper.VAC_BATTERY);
            String room = st(ApplianceHelper.VAC_ROOM).trim();
            if ("unavailable".equalsIgnoreCase(room) || "unknown".equalsIgnoreCase(room)) room = "";
            String modeCn = ApplianceHelper.translateVacuumCleanMode(st(ApplianceHelper.VAC_CLEAN_MODE).trim());
            String stLabel = ApplianceHelper.translateVacuumStatus(vacStatus, vacRaw);
            if ("--".equals(stLabel)) stLabel = "已回充";

            if (unavail) {
                headerSubtitle.setText("离线");
            } else if (problem) {
                headerSubtitle.setText("异常或水箱提醒 · 请检查基站与尘盒");
            } else {
                StringBuilder sb = new StringBuilder(dryOn && !active ? "热风烘干拖布" : stLabel);
                if (active && !room.isEmpty()) sb.append(" · ").append(room);
                if (bat >= 0) sb.append(" · 电量 ").append(bat).append("%");
                if (!modeCn.isEmpty()) sb.append(" · ").append(modeCn);
                headerSubtitle.setText(sb.toString());
            }

            powerPillBg.setOn(active);
            powerPillBg.setFillColor(active ? Theme.BADGE_APPLIANCE : Theme.PILL_OFF);
            int fg = active ? Theme.textOnColor(Theme.BADGE_APPLIANCE) : Theme.TEXT_PRIMARY;
            powerPillIcon.setColor(fg);
            powerPillLabel.setTextColor(fg);
            powerPillLabel.setText("回充");
            return;
        }

        if (isWaterPurifierDetail()) {
            boolean unavail = (st == null || st.isUnavailable());
            String status = (!unavail && st.state != null) ? st.state.trim() : "";
            String tds = st(ApplianceHelper.WP_TDS_OUT).trim();
            String temp = st(ApplianceHelper.WP_TEMP).trim();
            String fault = st(ApplianceHelper.WP_FAULT).trim();
            boolean hasFault = !fault.isEmpty() && !"0".equals(fault)
                    && !"unavailable".equalsIgnoreCase(fault) && !"unknown".equalsIgnoreCase(fault);
            boolean producing = !unavail && ApplianceHelper.isWaterPurifierProducing(status);
            boolean holiday = "on".equalsIgnoreCase(st(ApplianceHelper.WP_SW_HOLIDAY));

            int badgeCol = hasFault ? Theme.ALERT_RED
                    : (producing ? Theme.BADGE_APPLIANCE
                    : (holiday ? Theme.BADGE_PAUSED : Theme.ICON_CIRCLE_OFF));
            boolean highlightBadge = !unavail && (hasFault || producing || holiday);
            applyHeaderIconStyle(highlightBadge, badgeCol, Theme.ICON_ON_ACCENT);

            if (unavail) {
                headerSubtitle.setText("离线");
            } else if (hasFault) {
                headerSubtitle.setText("净水器异常 · 请检查设备");
            } else {
                StringBuilder sb = new StringBuilder(status.isEmpty() ? "待机中" : status);
                if (!tds.isEmpty() && !"unavailable".equalsIgnoreCase(tds)) sb.append(" · TDS ").append(tds);
                if (!temp.isEmpty() && !"unavailable".equalsIgnoreCase(temp)) sb.append(" · 水温 ").append(temp).append("°C");
                headerSubtitle.setText(sb.toString());
            }

            boolean pillActive = !unavail && (producing || holiday);
            int pillFill = producing ? Theme.BADGE_APPLIANCE : Theme.BADGE_PAUSED;
            powerPillBg.setOn(pillActive);
            powerPillBg.setFillColor(pillActive ? pillFill : Theme.PILL_OFF);
            int fg = pillActive ? Theme.textOnColor(pillFill) : Theme.TEXT_PRIMARY;
            powerPillIcon.setColor(fg);
            powerPillLabel.setTextColor(fg);
            powerPillLabel.setText(producing ? "停止" : "假期模式");
            return;
        }

        if (isElectricBlanketDetail()) {
            EntityState sw = store.get(ApplianceHelper.BLANKET_POWER);
            boolean unavail = (sw == null || sw.isUnavailable()) && (st == null || st.isUnavailable());
            boolean blanketOn = !unavail && ApplianceHelper.isBlanketPoweredOn(store);
            int[] ab = ApplianceHelper.parseBlanketAbGears(store);
            String mode = ApplianceHelper.getBlanketMode(store);
            String fault = st(ApplianceHelper.BLANKET_FAULT).trim();
            boolean hasFault = !fault.isEmpty() && !"正常".equals(fault)
                    && !"No Faults".equalsIgnoreCase(fault)
                    && !"unavailable".equalsIgnoreCase(fault) && !"unknown".equalsIgnoreCase(fault);

            int badgeCol = hasFault ? Theme.ALERT_RED : Theme.BADGE_HEAT;
            boolean highlightBadge = !unavail && (hasFault || blanketOn);
            applyHeaderIconStyle(highlightBadge, badgeCol, Theme.ICON_ON_ACCENT);

            if (unavail) {
                headerSubtitle.setText("离线");
            } else if (!blanketOn) {
                headerSubtitle.setText(hasFault ? ("已关闭 · 异常 " + fault) : "已关闭");
            } else {
                StringBuilder sb = new StringBuilder(mode)
                        .append(" · A区 ").append(ApplianceHelper.formatBlanketGearShort(ab[0]))
                        .append(" · B区 ").append(ApplianceHelper.formatBlanketGearShort(ab[1]));
                if (hasFault) sb.append(" · 异常 ").append(fault);
                headerSubtitle.setText(sb.toString());
            }

            powerPillBg.setOn(blanketOn);
            powerPillBg.setFillColor(blanketOn ? Theme.BADGE_HEAT : Theme.PILL_OFF);
            int fg = blanketOn ? Theme.textOnColor(Theme.BADGE_HEAT) : Theme.TEXT_PRIMARY;
            powerPillIcon.setColor(fg);
            powerPillLabel.setTextColor(fg);
            powerPillLabel.setText(blanketOn ? "关闭" : "开启");
            return;
        }

        if (isRangeHoodDetail()) {
            boolean unavail = (st == null || st.isUnavailable());
            boolean fanOn = !unavail && st.isOn();
            int pct = (!unavail && st.attributes != null) ? st.attributes.optInt("percentage", 0) : 0;
            boolean lightOn = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_LIGHT));
            int pm = numInt(ApplianceHelper.HOOD_PM25);
            int delayLeft = numInt(ApplianceHelper.HOOD_DELAY_LEFT);
            String drySt = st(ApplianceHelper.HOOD_DRY_STATUS).trim();
            int dryLeft = numInt(ApplianceHelper.HOOD_DRY_LEFT);
            String fault = st(ApplianceHelper.HOOD_FAULT).trim();
            boolean hasFault = ApplianceHelper.isHoodFault(fault);
            boolean dryActive = !unavail && ApplianceHelper.isHoodDryCleaningActive(drySt);

            int badgeCol = hasFault ? Theme.ALERT_RED
                    : ((dryActive || (fanOn && delayLeft > 0)) ? Theme.BADGE_PAUSED
                    : (fanOn ? Theme.BADGE_APPLIANCE : Theme.ICON_CIRCLE_OFF));
            boolean highlightBadge = !unavail && (hasFault || dryActive || fanOn);
            applyHeaderIconStyle(highlightBadge, badgeCol, Theme.ICON_ON_ACCENT);

            if (unavail) {
                headerSubtitle.setText("离线");
            } else if (hasFault) {
                headerSubtitle.setText("净烟机异常 · 代码 " + fault);
            } else if (dryActive) {
                headerSubtitle.setText(dryLeft > 0
                        ? ("智能干洗中 · 剩余 " + ApplianceHelper.formatHoodSecShort(dryLeft))
                        : "智能干洗运行中");
            } else if (fanOn) {
                String sp = ApplianceHelper.hoodSpeedLabel(pct);
                StringBuilder sb = new StringBuilder(delayLeft > 0
                        ? ("延时关机 · 剩 " + ApplianceHelper.formatHoodSecShort(delayLeft))
                        : (sp.isEmpty() ? "排烟中" : (sp + "排烟 · " + pct + "%")));
                if (pm >= 0) sb.append(" · PM2.5 ").append(pm);
                if (lightOn) sb.append(" · 照明开");
                headerSubtitle.setText(sb.toString());
            } else {
                StringBuilder sb = new StringBuilder(lightOn ? "待机 · 照明开" : "待机中");
                if (pm >= 0) sb.append(" · 厨房 PM2.5 ").append(pm).append(" µg/m³");
                headerSubtitle.setText(sb.toString());
            }

            powerPillBg.setOn(fanOn);
            powerPillBg.setFillColor(fanOn ? Theme.BADGE_APPLIANCE : Theme.PILL_OFF);
            int fg = fanOn ? Theme.textOnColor(Theme.BADGE_APPLIANCE) : Theme.TEXT_PRIMARY;
            powerPillIcon.setColor(fg);
            powerPillLabel.setTextColor(fg);
            powerPillLabel.setText(fanOn ? "关机" : "开机");
            return;
        }

        boolean unavail = (st == null || st.isUnavailable());
        boolean on = !unavail && st.isOn();
        int badgeCol = currentAccentColor;
        if ("climate".equals(currentDomain) && st != null && "heat".equalsIgnoreCase(st.state)) {
            badgeCol = Theme.BADGE_HEAT;
        }
        applyHeaderIconStyle(on, badgeCol, Theme.textOnColor(badgeCol));

        if (unavail) {
            headerSubtitle.setText("离线");
        } else if ("light".equals(currentDomain)) {
            if (on) {
                StringBuilder sb = new StringBuilder("开启 · ").append(st.brightnessPct()).append("%");
                boolean adaptiveOn = isAdaptiveLightingActive(currentAdaptiveBinding, st);
                if (adaptiveOn) {
                    sb.append(" · 自适应");
                }
                if (st.supportsColorTemp() && st.colorTempKelvin() > 0) {
                    sb.append(" · ").append(st.colorTempKelvin()).append("K");
                }
                headerSubtitle.setText(sb.toString());
            } else {
                headerSubtitle.setText("关闭");
            }
        } else if ("climate".equals(currentDomain) || "water_heater".equals(currentDomain)) {
            String modeTxt = EntityState.translateHvacMode(st.state);
            double ct = st.currentTemperature();
            double tt = st.targetTemperature();
            double hum = st.attributes.optDouble("current_humidity", Double.NaN);
            StringBuilder sb = new StringBuilder(modeTxt);
            if (!Double.isNaN(tt) && on) {
                sb.append(" · 目标 ").append(formatTemp(tt, st.tempStep(), currentDomain));
            }
            if (!Double.isNaN(ct)) {
                sb.append(" · 当前 ").append(formatTemp(ct, st.tempStep(), currentDomain));
            }
            if (!Double.isNaN(hum) && hum > 0.0 && hum <= 100.0) {
                sb.append(" · ").append(Math.round(hum)).append("%");
            }
            String acPrefix = resolveXiaomiAcPrefix(currentEntityId);
            if (acPrefix != null) {
                EntityState pwrSt = store.get("sensor." + acPrefix + "_power_consumption_p_20_1");
                if (pwrSt != null && !pwrSt.isUnavailable() && pwrSt.state != null) {
                    try {
                        double kwh = Double.parseDouble(pwrSt.state.trim());
                        if (!Double.isNaN(kwh)) {
                            String kwhTxt = (Math.abs(kwh - Math.round(kwh)) < 0.05)
                                    ? String.valueOf(Math.round(kwh))
                                    : String.format(Locale.US, "%.1f", kwh);
                            sb.append(" · 累计 ").append(kwhTxt).append(" kWh");
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            headerSubtitle.setText(sb.toString());
        } else if ("fan".equals(currentDomain)) {
            if (on) {
                StringBuilder sb = new StringBuilder("开启 · ").append(st.fanPercentage()).append("%");
                String pm = st.currentPresetMode();
                if (!pm.isEmpty()) sb.append(" · ").append(pm);
                headerSubtitle.setText(sb.toString());
            } else {
                headerSubtitle.setText("关闭");
            }
        } else if ("cover".equals(currentDomain)) {
            int pos = st.coverPosition();
            if ("opening".equalsIgnoreCase(st.state)) {
                headerSubtitle.setText("打开中 · " + pos + "%");
            } else if ("closing".equalsIgnoreCase(st.state)) {
                headerSubtitle.setText("关闭中 · " + pos + "%");
            } else {
                headerSubtitle.setText(pos <= 0 ? "已关闭 · 0%" : ("已打开 · " + pos + "%"));
            }
        } else if ("media_player".equals(currentDomain)) {
            MediaNowPlayingHelper.NowPlayingInfo info = MediaNowPlayingHelper.resolve(store, currentEntityId);
            StringBuilder sb = new StringBuilder(on ? info.stateLabel : st.displayStateCn());
            if (on && !info.contentSummary.isEmpty()) {
                sb.append(" · ").append(info.contentSummary);
            }
            double vol = st.volumeLevel();
            if (st.isVolumeMuted()) {
                sb.append(" · 已静音");
            } else if (!Double.isNaN(vol)) {
                sb.append(" · 音量 ").append(Math.round(vol * 100.0)).append("%");
            }
            headerSubtitle.setText(sb.toString());
        } else {
            headerSubtitle.setText(st.displayStateCn());
        }

        // Power pill
        powerPillBg.setOn(on);
        powerPillBg.setFillColor(on ? badgeCol : Theme.PILL_OFF);
        int fg = on ? Theme.textOnColor(badgeCol) : Theme.TEXT_PRIMARY;
        powerPillIcon.setColor(fg);
        powerPillLabel.setTextColor(fg);
        if ("cover".equals(currentDomain)) {
            powerPillLabel.setText(on ? "全关" : "全开");
        } else {
            powerPillLabel.setText(on ? "关闭" : "开启");
        }
    }

    private void buildContentForEntity(EntityState st) {
        final Context ctx = getContext();
        powerPill.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isWasherDetail()) {
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    ws.callEntityService("button", "press", ApplianceHelper.WASHER_BTN_SHUTDOWN, null);
                    Toast.makeText(ctx, "已发送洗衣机关机指令", Toast.LENGTH_SHORT).show();
                    resetAutoDismissTimer();
                    return;
                }
                if (isDishwasherDetail()) {
                    EntityState cur = store.get(currentEntityId);
                    boolean curOn = cur != null && !cur.isUnavailable() && cur.isOn();
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    ws.callEntityService("switch", curOn ? "turn_off" : "turn_on", currentEntityId, null);
                    resetAutoDismissTimer();
                    return;
                }
                if (isFridgeDetail()) {
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    sendSelectOption(ApplianceHelper.FRIDGE_MODE, "智能");
                    Toast.makeText(ctx, "已切换冰箱为智能模式", Toast.LENGTH_SHORT).show();
                    resetAutoDismissTimer();
                    return;
                }
                if (isRiceDetail()) {
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    ws.callEntityService("button", "press", ApplianceHelper.RICE_CANCEL_BTN, null);
                    Toast.makeText(ctx, "已发送电饭煲停止指令", Toast.LENGTH_SHORT).show();
                    resetAutoDismissTimer();
                    return;
                }
                if (isVacuumDetail()) {
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    ws.callEntityService("vacuum", "return_to_base", ApplianceHelper.VAC_ENTITY, null);
                    Toast.makeText(ctx, "已发送扫地机回充指令", Toast.LENGTH_SHORT).show();
                    resetAutoDismissTimer();
                    return;
                }
                if (isWaterPurifierDetail()) {
                    EntityState cur = store.get(ApplianceHelper.WP_STATUS);
                    String status = (cur != null && cur.state != null) ? cur.state.trim() : "";
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    if (ApplianceHelper.isWaterPurifierProducing(status)) {
                        ws.callEntityService("button", "press", ApplianceHelper.WP_BTN_STOP, null);
                        Toast.makeText(ctx, "已发送停止制水指令", Toast.LENGTH_SHORT).show();
                    } else {
                        ws.toggleEntity(ApplianceHelper.WP_SW_HOLIDAY);
                        Toast.makeText(ctx, "已切换假期模式", Toast.LENGTH_SHORT).show();
                    }
                    resetAutoDismissTimer();
                    return;
                }
                if (isElectricBlanketDetail()) {
                    boolean curOn = ApplianceHelper.isBlanketPoweredOn(store);
                    boolean nextOn = !curOn;
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    ws.callEntityService("switch", nextOn ? "turn_on" : "turn_off", ApplianceHelper.BLANKET_POWER, null);
                    if (optimisticPowerUpdater != null) {
                        optimisticPowerUpdater.onPowerToggled(nextOn);
                    }
                    Toast.makeText(ctx, nextOn ? "已开启智能电热毯" : "已关闭智能电热毯", Toast.LENGTH_SHORT).show();
                    resetAutoDismissTimer();
                    return;
                }
                if (isRangeHoodDetail()) {
                    EntityState cur = store.get(ApplianceHelper.HOOD_FAN);
                    boolean curOn = cur != null && !cur.isUnavailable() && cur.isOn();
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    ws.callEntityService("fan", curOn ? "turn_off" : "turn_on", ApplianceHelper.HOOD_FAN, null);
                    Toast.makeText(ctx, curOn ? "已关闭米家净烟机 P1" : "已开启米家净烟机 P1", Toast.LENGTH_SHORT).show();
                    resetAutoDismissTimer();
                    return;
                }
                EntityState cur = store.get(currentEntityId);
                boolean curOn = cur != null && !cur.isUnavailable() && cur.isOn();
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                if ("cover".equals(currentDomain)) {
                    ws.callEntityService("cover", curOn ? "close_cover" : "open_cover", currentEntityId, null);
                } else {
                    ws.callEntityService(currentDomain, curOn ? "turn_off" : "turn_on", currentEntityId, null);
                }
                if (optimisticPowerUpdater != null) {
                    optimisticPowerUpdater.onPowerToggled(!curOn);
                }
                resetAutoDismissTimer();
            }
        });

        if (isWasherDetail()) {
            buildWasherDetail(ctx, st);
            return;
        }
        if (isDishwasherDetail()) {
            buildDishwasherDetail(ctx, st);
            return;
        }
        if (isFridgeDetail()) {
            buildFridgeDetail(ctx, st);
            return;
        }
        if (isRiceDetail()) {
            buildRiceCookerDetail(ctx, st);
            return;
        }
        if (isVacuumDetail()) {
            buildVacuumDetail(ctx, st);
            return;
        }
        if (isWaterPurifierDetail()) {
            buildWaterPurifierDetail(ctx, st);
            return;
        }
        if (isRangeHoodDetail()) {
            buildRangeHoodDetail(ctx, st);
            return;
        }
        if (isElectricBlanketDetail()) {
            buildElectricBlanketDetail(ctx, st);
            return;
        }

        switch (currentDomain) {
            case "light":
                buildLightDetail(ctx, st);
                break;
            case "climate":
            case "water_heater":
                buildClimateDetail(ctx, st);
                break;
            case "fan":
                buildFanDetail(ctx, st);
                break;
            case "cover":
                buildCoverDetail(ctx, st);
                break;
            case "media_player":
                buildMediaDetail(ctx, st);
                break;
            default:
                buildCoverDetail(ctx, st);
                break;
        }
    }

    // ==================== 1. Light Detail ====================

    private void buildLightDetail(Context ctx, EntityState initSt) {
        final int accent = Theme.BADGE_LIGHT_ON;
        final VerticalPillSliderView brightSlider = new VerticalPillSliderView(ctx, accent, Theme.TEXT_DARK_PRIMARY, 0, true,
                new VerticalPillSliderView.Listener() {
                    @Override
                    public String formatLabel(float frac) {
                        int pct = Math.round(frac * 100f);
                        return pct <= 0 ? "关闭" : (pct + "%");
                    }

                    @Override
                    public void onCommitted(float frac) {
                        int pct = Math.max(0, Math.min(100, Math.round(frac * 100f)));
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        if (pct <= 0) {
                            ws.callEntityService("light", "turn_off", currentEntityId, null);
                        } else {
                            JSONObject extra = new JSONObject();
                            try {
                                extra.put("brightness_pct", pct);
                            } catch (Exception ignored) {
                            }
                            ws.callEntityService("light", "turn_on", currentEntityId, extra);
                        }
                    }
                });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 114f), Theme.dp(ctx, 236f));
        slp.rightMargin = Theme.dp(ctx, 16f);
        bodyRoot.addView(brightSlider, slp);

        LinearLayout rightCol = new LinearLayout(ctx);
        rightCol.forceHasOverlappingRendering(false);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        boolean hasCt = initSt != null && initSt.supportsColorTemp();
        boolean hasRgb = initSt != null && initSt.supportsRgb();

        if (hasCt) {
            final int minK = initSt.minColorTempKelvin();
            final int maxK = Math.max(minK + 100, initSt.maxColorTempKelvin());
            final AdaptiveLightingBinding al = findAdaptiveLightingBinding(currentEntityId);
            currentAdaptiveBinding = al;
            if (al != null) {
                companionEntityIds.add(al.switchEntityId);
                if (al.adaptColorSwitchId != null) {
                    companionEntityIds.add(al.adaptColorSwitchId);
                }
            }

            final TextView ctTitle = addSectionTitle(ctx, rightCol, "色温 · " + initSt.colorTempKelvin() + "K", 6f);
            Fonts.numeric(ctTitle);

            final AdaptiveSwatchCircleView[] adaptiveRef = new AdaptiveSwatchCircleView[1];
            final SwatchCircleView[][] ctRef = new SwatchCircleView[1][];
            final SwatchCircleView[][] rgbRef = new SwatchCircleView[1][];

            final ColorTempBarView ctBar = new ColorTempBarView(ctx, minK, maxK, new ColorTempBarView.Listener() {
                @Override
                public void onPreview(int kelvin) {
                    ctTitle.setText("色温 · " + kelvin + "K");
                }

                @Override
                public void onCommitted(int kelvin) {
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    if (al != null) {
                        if (adaptiveRef[0] != null) adaptiveRef[0].setSelected(false);
                        setAdaptiveManualControl(al, true);
                    }
                    JSONObject extra = new JSONObject();
                    try {
                        extra.put("color_temp_kelvin", kelvin);
                    } catch (Exception ignored) {
                    }
                    ws.callEntityService("light", "turn_on", currentEntityId, extra);
                }
            });
            LinearLayout.LayoutParams ctlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 42f));
            ctlp.bottomMargin = Theme.dp(ctx, 12f);
            rightCol.addView(ctBar, ctlp);

            addSectionTitle(ctx, rightCol, "快捷色温", 6f);
            final List<Integer> ctValues = buildUniqueKelvins(minK, maxK);
            if (al != null && ctValues.size() > 5) {
                ctValues.remove(2);
            }
            LinearLayout ctSwatchRow = new LinearLayout(ctx);
            ctSwatchRow.setOrientation(LinearLayout.HORIZONTAL);
            ctSwatchRow.setGravity(Gravity.CENTER_VERTICAL);
            float swatchGapDp = al != null ? 10f : 12f;
            if (al != null) {
                AdaptiveSwatchCircleView adSw = new AdaptiveSwatchCircleView(ctx, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        if (adaptiveRef[0] != null) adaptiveRef[0].setSelected(true);
                        if (ctRef[0] != null) {
                            for (SwatchCircleView s : ctRef[0]) s.setSelected(false);
                        }
                        if (rgbRef[0] != null) {
                            for (SwatchCircleView s : rgbRef[0]) s.setSelected(false);
                        }
                        ctTitle.setText("色温 · 自适应");
                        activateAdaptiveLighting(al);
                    }
                });
                int sz = Theme.dp(ctx, 36f);
                ctSwatchRow.addView(adSw, new LinearLayout.LayoutParams(sz, sz));
                adaptiveRef[0] = adSw;
            }
            final SwatchCircleView[] ctSwatches = new SwatchCircleView[ctValues.size()];
            ctRef[0] = ctSwatches;
            for (int i = 0; i < ctValues.size(); i++) {
                final int kv = ctValues.get(i);
                SwatchCircleView sw = new SwatchCircleView(ctx, kelvinToPreviewColor(kv), new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        if (al != null) {
                            if (adaptiveRef[0] != null) adaptiveRef[0].setSelected(false);
                            setAdaptiveManualControl(al, true);
                        }
                        ctBar.setKelvin(kv);
                        ctTitle.setText("色温 · " + kv + "K");
                        JSONObject extra = new JSONObject();
                        try {
                            extra.put("color_temp_kelvin", kv);
                        } catch (Exception ignored) {
                        }
                        ws.callEntityService("light", "turn_on", currentEntityId, extra);
                    }
                });
                int sz = Theme.dp(ctx, 36f);
                LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(sz, sz);
                if (i > 0 || al != null) swLp.leftMargin = Theme.dp(ctx, swatchGapDp);
                ctSwatchRow.addView(sw, swLp);
                ctSwatches[i] = sw;
            }
            LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            srLp.bottomMargin = hasRgb ? Theme.dp(ctx, 14f) : 0;
            rightCol.addView(ctSwatchRow, srLp);

            final SwatchCircleView[] rgbSwatches;
            if (hasRgb) {
                addSectionTitle(ctx, rightCol, "氛围彩光", 6f);
                LinearLayout rgbRow = new LinearLayout(ctx);
                rgbRow.setOrientation(LinearLayout.HORIZONTAL);
                rgbRow.setGravity(Gravity.CENTER_VERTICAL);
                rgbSwatches = new SwatchCircleView[RGB_PRESETS.length];
                rgbRef[0] = rgbSwatches;
                for (int i = 0; i < RGB_PRESETS.length; i++) {
                    final int col = RGB_PRESETS[i];
                    SwatchCircleView sw = new SwatchCircleView(ctx, col, new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                            if (al != null) {
                                if (adaptiveRef[0] != null) adaptiveRef[0].setSelected(false);
                                setAdaptiveManualControl(al, true);
                            }
                            JSONObject extra = new JSONObject();
                            try {
                                JSONArray arr = new JSONArray();
                                arr.put((col >> 16) & 0xFF);
                                arr.put((col >> 8) & 0xFF);
                                arr.put(col & 0xFF);
                                extra.put("rgb_color", arr);
                            } catch (Exception ignored) {
                            }
                            ws.callEntityService("light", "turn_on", currentEntityId, extra);
                        }
                    });
                    int sz = Theme.dp(ctx, 36f);
                    LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(sz, sz);
                    if (i > 0) swLp.leftMargin = Theme.dp(ctx, 12f);
                    rgbRow.addView(sw, swLp);
                    rgbSwatches[i] = sw;
                }
                rightCol.addView(rgbRow, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else {
                rgbSwatches = null;
            }

            binders.add(new StateBinder() {
                @Override
                public void refresh(EntityState st) {
                    boolean on = st != null && !st.isUnavailable() && st.isOn();
                    int pct = on ? st.brightnessPct() : 0;
                    brightSlider.setFraction(pct / 100f);

                    int curK = st != null ? st.colorTempKelvin() : 4000;
                    ctBar.setKelvin(curK);
                    boolean adaptiveOn = isAdaptiveLightingActive(al, st);
                    if (adaptiveRef[0] != null) {
                        adaptiveRef[0].setSelected(adaptiveOn);
                    }
                    ctTitle.setText(adaptiveOn ? ("色温 · 自适应 · " + curK + "K") : ("色温 · " + curK + "K"));
                    int bestIdx = -1;
                    int bestDiff = Integer.MAX_VALUE;
                    for (int i = 0; i < ctValues.size(); i++) {
                        int d = Math.abs(ctValues.get(i) - curK);
                        if (d < bestDiff) {
                            bestDiff = d;
                            bestIdx = i;
                        }
                    }
                    boolean ctMode = on && (st == null || st.rgbColor() == null || "color_temp".equalsIgnoreCase(st.attributes.optString("color_mode", "")));
                    for (int i = 0; i < ctSwatches.length; i++) {
                        ctSwatches[i].setSelected(ctMode && !adaptiveOn && i == bestIdx && bestDiff <= 450);
                    }
                    if (rgbSwatches != null) {
                        int[] rgb = (on && st != null) ? st.rgbColor() : null;
                        boolean isRgbMode = rgb != null && !"color_temp".equalsIgnoreCase(st.attributes.optString("color_mode", ""));
                        int bestRgb = -1;
                        int minRgbDist = Integer.MAX_VALUE;
                        if (isRgbMode) {
                            for (int i = 0; i < RGB_PRESETS.length; i++) {
                                int c = RGB_PRESETS[i];
                                int dr = ((c >> 16) & 0xFF) - rgb[0];
                                int dg = ((c >> 8) & 0xFF) - rgb[1];
                                int db = (c & 0xFF) - rgb[2];
                                int dist = dr * dr + dg * dg + db * db;
                                if (dist < minRgbDist) {
                                    minRgbDist = dist;
                                    bestRgb = i;
                                }
                            }
                        }
                        for (int i = 0; i < rgbSwatches.length; i++) {
                            rgbSwatches[i].setSelected(isRgbMode && i == bestRgb && minRgbDist < 3600);
                        }
                    }
                }
            });
        } else {
            // Brightness-only light (e.g., dining chandelier group)
            addSectionTitle(ctx, rightCol, "快捷亮度", 8f);
            final int[] pcts = {10, 35, 65, 100};
            final String[] labels = {"夜灯 10%", "柔和 35%", "舒适 65%", "全亮 100%"};
            final OptionPill[] pills = new OptionPill[4];
            for (int r = 0; r < 2; r++) {
                LinearLayout row = makePillRow(ctx, r == 0 ? 10f : 0f);
                for (int c = 0; c < 2; c++) {
                    final int idx = r * 2 + c;
                    final int targetPct = pcts[idx];
                    OptionPill p = makeOptionPill(ctx, labels[idx], accent, c > 0, new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                            brightSlider.setFraction(targetPct / 100f);
                            JSONObject extra = new JSONObject();
                            try {
                                extra.put("brightness_pct", targetPct);
                            } catch (Exception ignored) {
                            }
                            ws.callEntityService("light", "turn_on", currentEntityId, extra);
                        }
                    });
                    row.addView(p.view, makeWeightLp(ctx, 44f, c > 0 ? 10f : 0f));
                    pills[idx] = p;
                }
                rightCol.addView(row);
            }
            binders.add(new StateBinder() {
                @Override
                public void refresh(EntityState st) {
                    boolean on = st != null && !st.isUnavailable() && st.isOn();
                    int pct = on ? st.brightnessPct() : 0;
                    brightSlider.setFraction(pct / 100f);
                    for (int i = 0; i < pills.length; i++) {
                        pills[i].setSelected(on && Math.abs(pct - pcts[i]) <= 6, accent);
                    }
                }
            });
        }

        bodyRoot.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    // ==================== 2a. Xiaomi Dual-Zone (A/B) Electric Blanket Detail ====================

    private interface BlanketZoneCallback {
        void onGearSelected(int nextGear);
    }

    private LinearLayout buildBlanketZoneSliderColumn(Context ctx, String zoneLabel,
                                                      final int[] gearRef,
                                                      final VerticalPillSliderView[] sliderOut,
                                                      final BlanketZoneCallback cb) {
        LinearLayout col = new LinearLayout(ctx);
        col.forceHasOverlappingRendering(false);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView lbl = new TextView(ctx);
        lbl.setText(zoneLabel);
        lbl.setTextColor(Theme.TEXT_SECONDARY);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        lbl.setTypeface(Fonts.semibold(ctx));
        lbl.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lLp.bottomMargin = Theme.dp(ctx, 6f);
        col.addView(lbl, lLp);

        LinearLayout.LayoutParams btnLpTop = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 34f));
        btnLpTop.bottomMargin = Theme.dp(ctx, 6f);
        col.addView(wrapIconButton(ctx, "mdi:plus", new OnClickListener() {
            @Override
            public void onClick(View v) {
                int next = Math.min(6, gearRef[0] + 1);
                cb.onGearSelected(next);
            }
        }), btnLpTop);

        VerticalPillSliderView slider = new VerticalPillSliderView(ctx, Theme.BADGE_HEAT, Color.WHITE, 6,
                new VerticalPillSliderView.Listener() {
                    @Override
                    public String formatLabel(float frac) {
                        int g = Math.max(0, Math.min(6, Math.round(frac * 6f)));
                        return g == 0 ? "关闭" : (g + "挡");
                    }

                    @Override
                    public void onCommitted(float frac) {
                        int g = Math.max(0, Math.min(6, Math.round(frac * 6f)));
                        cb.onGearSelected(g);
                    }
                });
        sliderOut[0] = slider;
        LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 140f));
        sLp.bottomMargin = Theme.dp(ctx, 6f);
        col.addView(slider, sLp);

        LinearLayout.LayoutParams btnLpBot = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 34f));
        col.addView(wrapIconButton(ctx, "mdi:minus", new OnClickListener() {
            @Override
            public void onClick(View v) {
                int next = Math.max(0, gearRef[0] - 1);
                cb.onGearSelected(next);
            }
        }), btnLpBot);

        return col;
    }

    private void buildElectricBlanketDetail(final Context ctx, EntityState initSt) {
        companionEntityIds.add(ApplianceHelper.BLANKET_CLIMATE);
        companionEntityIds.add(ApplianceHelper.BLANKET_POWER);
        companionEntityIds.add(ApplianceHelper.BLANKET_AB_GEARS);
        companionEntityIds.add(ApplianceHelper.BLANKET_MODE);
        companionEntityIds.add(ApplianceHelper.BLANKET_HEAT_LEVEL);
        companionEntityIds.add(ApplianceHelper.BLANKET_SW_ANTI_SCALD);
        companionEntityIds.add(ApplianceHelper.BLANKET_SW_CHILD_LOCK);
        companionEntityIds.add(ApplianceHelper.BLANKET_SW_AUTO_SCREEN_OFF);
        companionEntityIds.add(ApplianceHelper.BLANKET_FAULT);

        int[] initAb = ApplianceHelper.parseBlanketAbGears(store);
        final boolean[] optOn = new boolean[]{ApplianceHelper.isBlanketPoweredOn(store)};
        final int[] optA = new int[]{initAb[0]};
        final int[] optB = new int[]{initAb[1]};
        final String[] optMode = new String[]{ApplianceHelper.getBlanketMode(store)};
        final boolean[] optAntiScald = new boolean[]{"on".equalsIgnoreCase(st(ApplianceHelper.BLANKET_SW_ANTI_SCALD))};
        final boolean[] optChildLock = new boolean[]{"on".equalsIgnoreCase(st(ApplianceHelper.BLANKET_SW_CHILD_LOCK))};
        final boolean[] optAutoScreen = new boolean[]{"on".equalsIgnoreCase(st(ApplianceHelper.BLANKET_SW_AUTO_SCREEN_OFF))};

        final VerticalPillSliderView[] sliderARef = new VerticalPillSliderView[1];
        final VerticalPillSliderView[] sliderBRef = new VerticalPillSliderView[1];
        final List<OptionPill> modePills = new ArrayList<>();
        final List<OptionPill> presetPills = new ArrayList<>();
        final List<OptionPill> switchPills = new ArrayList<>();

        final Runnable refreshBlanketUi = new Runnable() {
            @Override
            public void run() {
                boolean on = optOn[0];
                int a = on ? optA[0] : 0;
                int b = on ? optB[0] : 0;
                if (sliderARef[0] != null) sliderARef[0].setFraction(a / 6f);
                if (sliderBRef[0] != null) sliderBRef[0].setFraction(b / 6f);

                for (int i = 0; i < ApplianceHelper.BLANKET_MODES.length && i < modePills.size(); i++) {
                    boolean sel = on && ApplianceHelper.BLANKET_MODES[i].equals(optMode[0]);
                    modePills.get(i).setSelected(sel, Theme.BADGE_HEAT);
                }

                boolean isNormal = on && !"除螨".equals(optMode[0]);
                if (presetPills.size() >= 6) {
                    presetPills.get(0).setSelected(isNormal && a == 2 && b == 2, Theme.BADGE_HEAT);
                    presetPills.get(1).setSelected(isNormal && a == 4 && b == 4, Theme.BADGE_HEAT);
                    presetPills.get(2).setSelected(isNormal && a == 6 && b == 6, Theme.BADGE_HEAT);
                    presetPills.get(3).setSelected(isNormal && a > 0 && b == 0, Theme.BADGE_HEAT);
                    presetPills.get(4).setSelected(isNormal && a == 0 && b > 0, Theme.BADGE_HEAT);
                    presetPills.get(5).setSelected(!on || (a == 0 && b == 0), Theme.BADGE_NEUTRAL);
                }

                if (switchPills.size() >= 3) {
                    switchPills.get(0).setSelected(optAntiScald[0], Theme.BADGE_HEAT);
                    switchPills.get(1).setSelected(optChildLock[0], Theme.BADGE_PAUSED);
                    switchPills.get(2).setSelected(optAutoScreen[0], Theme.BADGE_CLIMATE);
                }

                headerBadgeBg.setColor(on ? Theme.BADGE_HEAT : Theme.ICON_CIRCLE_OFF);
                headerIcon.setColor(on ? Theme.ICON_ON_ACCENT : Theme.TEXT_SECONDARY);
                powerPillBg.setOn(on);
                powerPillBg.setFillColor(on ? Theme.BADGE_HEAT : Theme.PILL_OFF);
                int fg = on ? Theme.textOnColor(Theme.BADGE_HEAT) : Theme.TEXT_PRIMARY;
                powerPillIcon.setColor(fg);
                powerPillLabel.setTextColor(fg);
                powerPillLabel.setText(on ? "关闭" : "开启");

                if (!on) {
                    headerSubtitle.setText("已关闭");
                } else {
                    headerSubtitle.setText(optMode[0]
                            + " · A区 " + ApplianceHelper.formatBlanketGearShort(optA[0])
                            + " · B区 " + ApplianceHelper.formatBlanketGearShort(optB[0]));
                }
            }
        };

        final class BlanketCommander {
            void sendAb(int nextA, int nextB, boolean forceNormalMode) {
                int ca = Math.max(0, Math.min(6, nextA));
                int cb = Math.max(0, Math.min(6, nextB));
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                if (ca == 0 && cb == 0) {
                    optOn[0] = false;
                    optA[0] = 0;
                    optB[0] = 0;
                    ws.callEntityService("switch", "turn_off", ApplianceHelper.BLANKET_POWER, null);
                } else {
                    if (!optOn[0]) {
                        ws.callEntityService("switch", "turn_on", ApplianceHelper.BLANKET_POWER, null);
                    }
                    if (forceNormalMode && "除螨".equals(optMode[0])) {
                        optMode[0] = "普通";
                        sendSelectOption(ApplianceHelper.BLANKET_MODE, "普通");
                    }
                    optOn[0] = true;
                    optA[0] = ca;
                    optB[0] = cb;
                    try {
                        JSONObject extra = new JSONObject();
                        extra.put("value", ca + "-" + cb);
                        ws.callEntityService("text", "set_value", ApplianceHelper.BLANKET_AB_GEARS, extra);
                    } catch (Exception ignored) {
                    }
                }
                refreshBlanketUi.run();
                resetAutoDismissTimer();
            }
        }
        final BlanketCommander commander = new BlanketCommander();

        optimisticPowerUpdater = new OptimisticPowerUpdater() {
            @Override
            public void onPowerToggled(boolean nextOn) {
                optOn[0] = nextOn;
                if (nextOn && optA[0] == 0 && optB[0] == 0) {
                    optA[0] = 3;
                    optB[0] = 3;
                }
                refreshBlanketUi.run();
            }
        };

        // Left Column: Dual A/B Vertical Gear Sliders (0=Off .. 6=Gear 6)
        LinearLayout leftDualCol = new LinearLayout(ctx);
        leftDualCol.forceHasOverlappingRendering(false);
        leftDualCol.setOrientation(LinearLayout.HORIZONTAL);
        leftDualCol.setGravity(Gravity.TOP);

        LinearLayout colA = buildBlanketZoneSliderColumn(ctx, "A区", optA, sliderARef, new BlanketZoneCallback() {
            @Override
            public void onGearSelected(int nextGear) {
                commander.sendAb(nextGear, optOn[0] ? optB[0] : 0, true);
            }
        });
        LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 102f), ViewGroup.LayoutParams.WRAP_CONTENT);
        aLp.rightMargin = Theme.dp(ctx, 10f);
        leftDualCol.addView(colA, aLp);

        LinearLayout colB = buildBlanketZoneSliderColumn(ctx, "B区", optB, sliderBRef, new BlanketZoneCallback() {
            @Override
            public void onGearSelected(int nextGear) {
                commander.sendAb(optOn[0] ? optA[0] : 0, nextGear, true);
            }
        });
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 102f), ViewGroup.LayoutParams.WRAP_CONTENT);
        leftDualCol.addView(colB, bLp);

        LinearLayout.LayoutParams leftWrapLp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 214f), ViewGroup.LayoutParams.WRAP_CONTENT);
        leftWrapLp.rightMargin = Theme.dp(ctx, 16f);
        bodyRoot.addView(leftDualCol, leftWrapLp);

        // Right Column: Mode + Presets + Protection Switches
        LinearLayout rightCol = new LinearLayout(ctx);
        rightCol.forceHasOverlappingRendering(false);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        addSectionTitle(ctx, rightCol, "工作模式", 6f);
        LinearLayout modeRow = makePillRow(ctx, 12f);
        for (int i = 0; i < ApplianceHelper.BLANKET_MODES.length; i++) {
            final String m = ApplianceHelper.BLANKET_MODES[i];
            OptionPill pill = makeOptionPill(ctx, m + "模式", Theme.BADGE_HEAT, i > 0, new OnClickListener() {
                @Override
                public void onClick(View v) {
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    if (!optOn[0]) {
                        ws.callEntityService("switch", "turn_on", ApplianceHelper.BLANKET_POWER, null);
                    }
                    optOn[0] = true;
                    optMode[0] = m;
                    if ("除螨".equals(m)) {
                        optA[0] = 6;
                        optB[0] = 6;
                    }
                    sendSelectOption(ApplianceHelper.BLANKET_MODE, m);
                    refreshBlanketUi.run();
                    resetAutoDismissTimer();
                }
            });
            modePills.add(pill);
            modeRow.addView(pill.view, makeWeightLp(ctx, 38f, i > 0 ? 8f : 0f));
        }
        rightCol.addView(modeRow);

        addSectionTitle(ctx, rightCol, "快捷预设", 6f);
        final String[] presetLabels = {"双区 2挡", "双区 4挡", "双区 6挡", "仅开 A区", "仅开 B区", "全部关闭"};
        for (int r = 0; r < 2; r++) {
            LinearLayout row = makePillRow(ctx, r == 0 ? 8f : 12f);
            for (int c = 0; c < 3; c++) {
                final int idx = r * 3 + c;
                OptionPill pill = makeOptionPill(ctx, presetLabels[idx], Theme.BADGE_HEAT, c > 0, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (idx == 0) commander.sendAb(2, 2, true);
                        else if (idx == 1) commander.sendAb(4, 4, true);
                        else if (idx == 2) commander.sendAb(6, 6, true);
                        else if (idx == 3) commander.sendAb(optA[0] > 0 ? optA[0] : 3, 0, true);
                        else if (idx == 4) commander.sendAb(0, optB[0] > 0 ? optB[0] : 3, true);
                        else commander.sendAb(0, 0, false);
                    }
                });
                presetPills.add(pill);
                row.addView(pill.view, makeWeightLp(ctx, 36f, c > 0 ? 8f : 0f));
            }
            rightCol.addView(row);
        }

        addSectionTitle(ctx, rightCol, "保护与设置", 6f);
        LinearLayout swRow = makePillRow(ctx, 0f);
        final String[] swEntities = {
                ApplianceHelper.BLANKET_SW_ANTI_SCALD,
                ApplianceHelper.BLANKET_SW_CHILD_LOCK,
                ApplianceHelper.BLANKET_SW_AUTO_SCREEN_OFF
        };
        final String[] swLabels = {"防烫伤", "童锁", "自动息屏"};
        final boolean[][] swOptRefs = {optAntiScald, optChildLock, optAutoScreen};
        for (int i = 0; i < swEntities.length; i++) {
            final String swEid = swEntities[i];
            final boolean[] swOpt = swOptRefs[i];
            OptionPill pill = makeOptionPill(ctx, swLabels[i], Theme.BADGE_HEAT, i > 0, new OnClickListener() {
                @Override
                public void onClick(View v) {
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    swOpt[0] = !swOpt[0];
                    ws.toggleEntity(swEid);
                    refreshBlanketUi.run();
                    resetAutoDismissTimer();
                }
            });
            switchPills.add(pill);
            swRow.addView(pill.view, makeWeightLp(ctx, 38f, i > 0 ? 8f : 0f));
        }
        rightCol.addView(swRow);

        bodyRoot.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                if (SystemClock.uptimeMillis() < optimisticLockUntilMs) {
                    refreshBlanketUi.run();
                    return;
                }
                optOn[0] = ApplianceHelper.isBlanketPoweredOn(store);
                int[] ab = ApplianceHelper.parseBlanketAbGears(store);
                optA[0] = ab[0];
                optB[0] = ab[1];
                optMode[0] = ApplianceHelper.getBlanketMode(store);
                optAntiScald[0] = "on".equalsIgnoreCase(st(ApplianceHelper.BLANKET_SW_ANTI_SCALD));
                optChildLock[0] = "on".equalsIgnoreCase(st(ApplianceHelper.BLANKET_SW_CHILD_LOCK));
                optAutoScreen[0] = "on".equalsIgnoreCase(st(ApplianceHelper.BLANKET_SW_AUTO_SCREEN_OFF));
                refreshBlanketUi.run();
            }
        });
        refreshBlanketUi.run();
    }

    // ==================== 2. Climate / Water Heater / Electric Blanket Detail ====================

    private void buildClimateDetail(Context ctx, EntityState initSt) {
        final String domain = currentDomain;
        final double minT = initSt != null ? initSt.minTemp() : 16.0;
        final double maxT = Math.max(minT + 1.0, initSt != null ? initSt.maxTemp() : 31.0);
        final double step = initSt != null ? initSt.tempStep() : 0.5;
        final int stepsCount = Math.max(1, (int) Math.round((maxT - minT) / step));
        final int initAccent = ("water_heater".equals(domain) || currentTitle.contains("电热毯"))
                ? Theme.BADGE_HEAT : Theme.BADGE_CLIMATE;

        LinearLayout leftCol = new LinearLayout(ctx);
        leftCol.forceHasOverlappingRendering(false);
        leftCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 114f), Theme.dp(ctx, 36f));
        plp.bottomMargin = Theme.dp(ctx, 8f);

        final double[] currentTargetRef = new double[]{
                (initSt != null && !Double.isNaN(initSt.targetTemperature()))
                        ? initSt.targetTemperature()
                        : Math.round((minT + maxT) * 0.5)
        };
        final Runnable[] onTempOptimisticRef = new Runnable[1];

        final VerticalPillSliderView tempSlider = new VerticalPillSliderView(ctx, initAccent, Color.WHITE, stepsCount,
                new VerticalPillSliderView.Listener() {
                    @Override
                    public String formatLabel(float frac) {
                        double t = snapTemp(minT + frac * (maxT - minT), minT, maxT, step);
                        return formatTemp(t, step, domain);
                    }

                    @Override
                    public void onCommitted(float frac) {
                        double t = snapTemp(minT + frac * (maxT - minT), minT, maxT, step);
                        currentTargetRef[0] = t;
                        sendTargetTemperature(domain, t, step);
                        if (onTempOptimisticRef[0] != null) {
                            onTempOptimisticRef[0].run();
                        }
                    }
                });
        final List<String> fanModes = initSt != null ? initSt.fanModes() : new ArrayList<String>();
        final String acPrefix = resolveXiaomiAcPrefix(currentEntityId);
        int sliderHtDp = (acPrefix != null && !fanModes.isEmpty()) ? 190 : 148;
        LinearLayout.LayoutParams tslp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 114f), Theme.dp(ctx, sliderHtDp));
        tslp.bottomMargin = Theme.dp(ctx, 8f);

        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 114f), Theme.dp(ctx, 36f));

        FrameLayout plusWrap = wrapIconButton(ctx, "mdi:plus", new OnClickListener() {
            @Override
            public void onClick(View v) {
                double next = snapTemp(currentTargetRef[0] + step, minT, maxT, step);
                currentTargetRef[0] = next;
                tempSlider.setFraction((float) ((next - minT) / (maxT - minT)));
                sendTargetTemperature(domain, next, step);
                if (onTempOptimisticRef[0] != null) {
                    onTempOptimisticRef[0].run();
                }
            }
        });
        FrameLayout minusWrap = wrapIconButton(ctx, "mdi:minus", new OnClickListener() {
            @Override
            public void onClick(View v) {
                double next = snapTemp(currentTargetRef[0] - step, minT, maxT, step);
                currentTargetRef[0] = next;
                tempSlider.setFraction((float) ((next - minT) / (maxT - minT)));
                sendTargetTemperature(domain, next, step);
                if (onTempOptimisticRef[0] != null) {
                    onTempOptimisticRef[0].run();
                }
            }
        });
        // Unused unused placeholder removal: keep plusBtn/minusBtn unused clean
        leftCol.addView(plusWrap, plp);
        leftCol.addView(tempSlider, tslp);
        leftCol.addView(minusWrap, mlp);

        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 114f), ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.rightMargin = Theme.dp(ctx, 16f);
        bodyRoot.addView(leftCol, lclp);

        LinearLayout rightCol = new LinearLayout(ctx);
        rightCol.forceHasOverlappingRendering(false);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        final List<String> swingModes = initSt != null ? initSt.swingModes() : new ArrayList<String>();
        final List<String> hvacModes = initSt != null ? initSt.hvacModes() : new ArrayList<String>();
        final List<String> opModes = initSt != null ? initSt.operationList() : new ArrayList<String>();
        final List<String> presetModes = initSt != null ? initSt.presetModes() : new ArrayList<String>();

        if ("water_heater".equals(domain)) {
            // Water Heater right column: Operation list (grid of <=4 per row) + companion inlet temp sensor
            addSectionTitle(ctx, rightCol, "运行模式", 6f);
            final List<String> ops = opModes.isEmpty()
                    ? java.util.Arrays.asList("自定义", "AI控温", "儿童洗", "舒适洗", "厨房用", "宠物洗", "off")
                    : opModes;
            final List<OptionPill> opPills = new ArrayList<>();
            int perRow = ops.size() <= 4 ? ops.size() : 4;
            int rows = (int) Math.ceil(ops.size() / (double) perRow);
            for (int r = 0; r < rows; r++) {
                LinearLayout row = makePillRow(ctx, r < rows - 1 ? 8f : 12f);
                for (int c = 0; c < perRow; c++) {
                    int idx = r * perRow + c;
                    if (idx >= ops.size()) {
                        row.addView(new View(ctx), makeWeightLp(ctx, 36f, c > 0 ? 6f : 0f));
                        continue;
                    }
                    final String mode = ops.get(idx);
                    String label = "off".equalsIgnoreCase(mode) ? "关闭" : mode;
                    OptionPill p = makeOptionPill(ctx, label, Theme.BADGE_HEAT, c > 0, new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                            JSONObject extra = new JSONObject();
                            try {
                                extra.put("operation_mode", mode);
                            } catch (Exception ignored) {
                            }
                            ws.callEntityService("water_heater", "set_operation_mode", currentEntityId, extra);
                        }
                    });
                    row.addView(p.view, makeWeightLp(ctx, 36f, c > 0 ? 6f : 0f));
                    opPills.add(p);
                }
                rightCol.addView(row);
            }

            // Companion inlet sensor from sub_button
            final String sensorEid = findSubEntityByPrefix("sensor.");
            if (!sensorEid.isEmpty()) {
                companionEntityIds.add(sensorEid);
                addSectionTitle(ctx, rightCol, "实时水况", 6f);
                LinearLayout infoCard = new LinearLayout(ctx);
                infoCard.setOrientation(LinearLayout.HORIZONTAL);
                infoCard.setGravity(Gravity.CENTER_VERTICAL);
                infoCard.setBackground(new GlassDrawable(ctx, false, Theme.CARD_OFF, Theme.dpf(ctx, 16f)));
                infoCard.setPadding(Theme.dp(ctx, 12f), Theme.dp(ctx, 10f), Theme.dp(ctx, 12f), Theme.dp(ctx, 10f));
                MdiIcons.IconView iv = new MdiIcons.IconView(ctx, "mdi:water-thermometer", 18, Theme.BADGE_CLIMATE);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Theme.dp(ctx, 20f), Theme.dp(ctx, 20f));
                ilp.rightMargin = Theme.dp(ctx, 8f);
                infoCard.addView(iv, ilp);
                TextView lbl = new TextView(ctx);
                lbl.setText("当前进水温度");
                lbl.setTextColor(Theme.TEXT_SECONDARY);
                lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                lbl.setTypeface(Fonts.medium(ctx));
                infoCard.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                final TextView valTv = new TextView(ctx);
                valTv.setTextColor(Theme.TEXT_PRIMARY);
                valTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
                valTv.setTypeface(Fonts.bold(ctx));
                Fonts.numeric(valTv);
                infoCard.addView(valTv);
                rightCol.addView(infoCard, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                binders.add(new StateBinder() {
                    @Override
                    public void refresh(EntityState st) {
                        EntityState s = store.get(sensorEid);
                        valTv.setText(s != null ? s.formattedValueWithUnit() : "--");
                    }
                });
            }

            binders.add(new StateBinder() {
                @Override
                public void refresh(EntityState st) {
                    if (st == null) return;
                    double tt = st.targetTemperature();
                    if (!Double.isNaN(tt)) {
                        currentTargetRef[0] = tt;
                        tempSlider.setFraction((float) ((tt - minT) / (maxT - minT)));
                    }
                    String cur = st.state != null ? st.state : "";
                    for (int i = 0; i < opPills.size(); i++) {
                        boolean sel = cur.equalsIgnoreCase(ops.get(i));
                        int col = "off".equalsIgnoreCase(cur) ? Theme.BADGE_NEUTRAL : Theme.BADGE_HEAT;
                        opPills.get(i).setSelected(sel, col);
                    }
                }
            });
        } else if (!fanModes.isEmpty()) {
            // Full Air Conditioner right column: HVAC modes + Fan mode segmented bar + Swing modes + Companion features
            addSectionTitle(ctx, rightCol, "运行模式", 4f);
            final List<String> modes = hvacModes.isEmpty()
                    ? java.util.Arrays.asList("cool", "dry", "fan_only", "heat", "off")
                    : hvacModes;
            final List<OptionPill> hvacPills = new ArrayList<>();
            LinearLayout hvacRow = makePillRow(ctx, 8f);
            for (int i = 0; i < modes.size(); i++) {
                final String m = modes.get(i);
                final int mCol = colorForHvacMode(m);
                OptionPill p = makeOptionPill(ctx, EntityState.translateHvacMode(m), mCol, i > 0, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        JSONObject extra = new JSONObject();
                        try {
                            extra.put("hvac_mode", m);
                        } catch (Exception ignored) {
                        }
                        ws.callEntityService("climate", "set_hvac_mode", currentEntityId, extra);
                    }
                });
                hvacRow.addView(p.view, makeWeightLp(ctx, 34f, i > 0 ? 6f : 0f));
                hvacPills.add(p);
            }
            rightCol.addView(hvacRow);

            // Fan mode segmented bar
            final TextView fanTitle = addSectionTitle(ctx, rightCol, "风速档位", 4f);
            final List<String> fanShort = new ArrayList<>();
            for (String fm : fanModes) {
                fanShort.add(shortenFanLabel(fm));
            }
            final SegmentedBarView fanBar = new SegmentedBarView(ctx, fanShort, Theme.BADGE_CLIMATE,
                    new SegmentedBarView.Listener() {
                        @Override
                        public void onPreview(int index) {
                            if (index >= 0 && index < fanModes.size()) {
                                fanTitle.setText("风速档位 · " + fanModes.get(index));
                            }
                        }

                        @Override
                        public void onCommitted(int index) {
                            if (index >= 0 && index < fanModes.size()) {
                                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                                JSONObject extra = new JSONObject();
                                try {
                                    extra.put("fan_mode", fanModes.get(index));
                                } catch (Exception ignored) {
                                }
                                ws.callEntityService("climate", "set_fan_mode", currentEntityId, extra);
                            }
                        }
                    });
            LinearLayout.LayoutParams fblp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 36f));
            fblp.bottomMargin = Theme.dp(ctx, 8f);
            rightCol.addView(fanBar, fblp);

            // Swing modes
            final List<OptionPill> swingPills = new ArrayList<>();
            if (!swingModes.isEmpty()) {
                addSectionTitle(ctx, rightCol, "扫风方向", 4f);
                LinearLayout swingRow = makePillRow(ctx, 8f);
                for (int i = 0; i < swingModes.size(); i++) {
                    final String sm = swingModes.get(i);
                    OptionPill p = makeOptionPill(ctx, EntityState.translateSwingMode(sm), Theme.BADGE_CLIMATE, i > 0, new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                            JSONObject extra = new JSONObject();
                            try {
                                extra.put("swing_mode", sm);
                            } catch (Exception ignored) {
                            }
                            ws.callEntityService("climate", "set_swing_mode", currentEntityId, extra);
                        }
                    });
                    swingRow.addView(p.view, makeWeightLp(ctx, 33f, i > 0 ? 6f : 0f));
                    swingPills.add(p);
                }
                rightCol.addView(swingRow);
            }

            // Xiaomi AC high-frequency feature toggles or generic sub_button switches
            if (acPrefix != null) {
                addXiaomiAcFeatureSwitches(ctx, rightCol, acPrefix);
            } else {
                addCompanionSwitches(ctx, rightCol);
            }

            binders.add(new StateBinder() {
                @Override
                public void refresh(EntityState st) {
                    if (st == null) return;
                    boolean on = !st.isUnavailable() && st.isOn();
                    int acCol = "heat".equalsIgnoreCase(st.state) ? Theme.BADGE_HEAT : Theme.BADGE_CLIMATE;
                    tempSlider.setAccentColor(acCol);
                    fanBar.setAccentColor(acCol);
                    double tt = st.targetTemperature();
                    if (!Double.isNaN(tt)) {
                        currentTargetRef[0] = tt;
                        tempSlider.setFraction((float) ((tt - minT) / (maxT - minT)));
                    }
                    String curMode = st.state != null ? st.state : "";
                    for (int i = 0; i < hvacPills.size(); i++) {
                        String m = modes.get(i);
                        hvacPills.get(i).setSelected(curMode.equalsIgnoreCase(m), colorForHvacMode(m));
                    }
                    String curFan = st.currentFanMode();
                    int fanIdx = -1;
                    for (int i = 0; i < fanModes.size(); i++) {
                        if (fanModes.get(i).equalsIgnoreCase(curFan)) {
                            fanIdx = i;
                            break;
                        }
                    }
                    fanBar.setSelectedIndex(on ? fanIdx : -1);
                    fanTitle.setText(curFan.isEmpty() ? "风速档位" : ("风速档位 · " + curFan));

                    String curSwing = st.currentSwingMode();
                    for (int i = 0; i < swingPills.size(); i++) {
                        swingPills.get(i).setSelected(on && swingModes.get(i).equalsIgnoreCase(curSwing), Theme.BADGE_CLIMATE);
                    }
                }
            });
        } else {
            // Electric Blanket or simple Climate without fan_modes
            final boolean[] optimisticOnRef = new boolean[]{initSt != null && !initSt.isUnavailable() && initSt.isOn()};
            final String[] optimisticHvacRef = new String[]{(initSt != null && initSt.state != null) ? initSt.state : "off"};
            final String[] optimisticPresetRef = new String[]{initSt != null ? initSt.currentPresetMode() : ""};
            final Runnable[] applySimpleClimateUiRef = new Runnable[1];

            addSectionTitle(ctx, rightCol, "电源与预设模式", 6f);
            LinearLayout topRow = makePillRow(ctx, 12f);
            final List<OptionPill> modePills = new ArrayList<>();
            final List<String> topKeys = new ArrayList<>();
            final List<Boolean> topIsPreset = new ArrayList<>();
            for (final String hm : hvacModes) {
                topKeys.add(hm);
                topIsPreset.add(false);
                OptionPill p = makeOptionPill(ctx, EntityState.translateHvacMode(hm),
                        "heat".equalsIgnoreCase(hm) ? Theme.BADGE_HEAT : Theme.BADGE_NEUTRAL,
                        !modePills.isEmpty(), new OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                                JSONObject extra = new JSONObject();
                                try {
                                    extra.put("hvac_mode", hm);
                                } catch (Exception ignored) {
                                }
                                ws.callEntityService("climate", "set_hvac_mode", currentEntityId, extra);
                                optimisticOnRef[0] = !"off".equalsIgnoreCase(hm);
                                optimisticHvacRef[0] = hm;
                                if (applySimpleClimateUiRef[0] != null) {
                                    applySimpleClimateUiRef[0].run();
                                }
                            }
                        });
                topRow.addView(p.view, makeWeightLp(ctx, 36f, modePills.isEmpty() ? 0f : 6f));
                modePills.add(p);
            }
            for (final String pm : presetModes) {
                topKeys.add(pm);
                topIsPreset.add(true);
                OptionPill p = makeOptionPill(ctx, pm, Theme.BADGE_HEAT, !modePills.isEmpty(), new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        EntityState cur = store.get(currentEntityId);
                        if (cur != null && !cur.isOn()) {
                            ws.callEntityService("climate", "turn_on", currentEntityId, null);
                        }
                        JSONObject extra = new JSONObject();
                        try {
                            extra.put("preset_mode", pm);
                        } catch (Exception ignored) {
                        }
                        ws.callEntityService("climate", "set_preset_mode", currentEntityId, extra);
                        optimisticOnRef[0] = true;
                        optimisticHvacRef[0] = "heat";
                        optimisticPresetRef[0] = pm;
                        if (applySimpleClimateUiRef[0] != null) {
                            applySimpleClimateUiRef[0].run();
                        }
                    }
                });
                topRow.addView(p.view, makeWeightLp(ctx, 36f, modePills.isEmpty() ? 0f : 6f));
                modePills.add(p);
            }
            rightCol.addView(topRow);

            addSectionTitle(ctx, rightCol, "快捷温度档位", 6f);
            final List<Integer> quickTemps = new ArrayList<>();
            final List<OptionPill> tempPills = new ArrayList<>();
            int count = Math.min(6, (int) Math.round((maxT - minT) / Math.max(1.0, step)) + 1);
            int stepInt = Math.max(1, (int) Math.round(step));
            for (int i = 0; i < count; i++) {
                quickTemps.add((int) Math.round(minT) + i * stepInt);
            }
            int rows = (int) Math.ceil(quickTemps.size() / 3.0);
            for (int r = 0; r < rows; r++) {
                LinearLayout row = makePillRow(ctx, r < rows - 1 ? 8f : 0f);
                for (int c = 0; c < 3; c++) {
                    int idx = r * 3 + c;
                    if (idx >= quickTemps.size()) {
                        row.addView(new View(ctx), makeWeightLp(ctx, 40f, c > 0 ? 8f : 0f));
                        continue;
                    }
                    final int tVal = quickTemps.get(idx);
                    String lbl = (minT == 21 && maxT == 26)
                            ? ((tVal - 20) + "挡 · " + tVal + "°")
                            : (tVal + "°C");
                    OptionPill p = makeOptionPill(ctx, lbl, Theme.BADGE_HEAT, c > 0, new OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            currentTargetRef[0] = tVal;
                            tempSlider.setFraction((float) ((tVal - minT) / (maxT - minT)));
                            sendTargetTemperature("climate", tVal, step);
                            if (onTempOptimisticRef[0] != null) {
                                onTempOptimisticRef[0].run();
                            }
                        }
                    });
                    row.addView(p.view, makeWeightLp(ctx, 40f, c > 0 ? 8f : 0f));
                    tempPills.add(p);
                }
                rightCol.addView(row);
            }

            final Runnable updateSimplePillsRunnable = new Runnable() {
                @Override
                public void run() {
                    boolean on = optimisticOnRef[0];
                    String hm = optimisticHvacRef[0];
                    String pm = optimisticPresetRef[0];
                    for (int i = 0; i < modePills.size(); i++) {
                        boolean isPre = topIsPreset.get(i);
                        boolean sel = isPre ? (on && pm.equalsIgnoreCase(topKeys.get(i))) : hm.equalsIgnoreCase(topKeys.get(i));
                        int col = "off".equalsIgnoreCase(topKeys.get(i)) ? Theme.BADGE_NEUTRAL : Theme.BADGE_HEAT;
                        modePills.get(i).setSelected(sel, col);
                    }
                    for (int i = 0; i < tempPills.size(); i++) {
                        tempPills.get(i).setSelected(on && Math.round(currentTargetRef[0]) == quickTemps.get(i), Theme.BADGE_HEAT);
                    }
                }
            };

            applySimpleClimateUiRef[0] = new Runnable() {
                @Override
                public void run() {
                    updateSimplePillsRunnable.run();
                    boolean on = optimisticOnRef[0];
                    String hm = optimisticHvacRef[0];
                    int badgeCol = ("heat".equalsIgnoreCase(hm) || currentTitle.contains("电热毯"))
                            ? Theme.BADGE_HEAT : currentAccentColor;
                    headerBadgeBg.setColor(on ? badgeCol : Theme.ICON_CIRCLE_OFF);
                    headerIcon.setColor(on ? Theme.textOnColor(badgeCol) : Theme.TEXT_SECONDARY);
                    powerPillBg.setOn(on);
                    powerPillBg.setFillColor(on ? badgeCol : Theme.PILL_OFF);
                    int fg = on ? Theme.textOnColor(badgeCol) : Theme.TEXT_PRIMARY;
                    powerPillIcon.setColor(fg);
                    powerPillLabel.setTextColor(fg);
                    powerPillLabel.setText(on ? "关闭" : "开启");

                    StringBuilder sb = new StringBuilder(EntityState.translateHvacMode(hm));
                    if (on && !Double.isNaN(currentTargetRef[0])) {
                        sb.append(" · 目标 ").append(formatTemp(currentTargetRef[0], step, domain));
                    }
                    EntityState curSt = store.get(currentEntityId);
                    if (curSt != null) {
                        double ct = curSt.currentTemperature();
                        if (!Double.isNaN(ct)) {
                            sb.append(" · 当前 ").append(formatTemp(ct, step, domain));
                        }
                    }
                    headerSubtitle.setText(sb.toString());
                }
            };

            onTempOptimisticRef[0] = new Runnable() {
                @Override
                public void run() {
                    optimisticOnRef[0] = true;
                    optimisticHvacRef[0] = "heat";
                    applySimpleClimateUiRef[0].run();
                }
            };

            optimisticPowerUpdater = new OptimisticPowerUpdater() {
                @Override
                public void onPowerToggled(boolean nextOn) {
                    optimisticOnRef[0] = nextOn;
                    optimisticHvacRef[0] = nextOn ? "heat" : "off";
                    applySimpleClimateUiRef[0].run();
                }
            };

            binders.add(new StateBinder() {
                @Override
                public void refresh(EntityState st) {
                    if (st == null) return;
                    boolean on = !st.isUnavailable() && st.isOn();
                    double tt = st.targetTemperature();
                    if (!Double.isNaN(tt)) {
                        currentTargetRef[0] = tt;
                        tempSlider.setFraction((float) ((tt - minT) / (maxT - minT)));
                    }
                    optimisticOnRef[0] = on;
                    optimisticHvacRef[0] = st.state != null ? st.state : "";
                    optimisticPresetRef[0] = st.currentPresetMode();
                    updateSimplePillsRunnable.run();
                }
            });
        }

        bodyRoot.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    // ==================== 3. Fan / Purifier / Range Hood Detail ====================

    private void buildFanDetail(Context ctx, EntityState initSt) {
        final int accent = Theme.BADGE_CLIMATE;
        final double pctStep = initSt != null ? initSt.fanPercentageStep() : 25.0;
        final int steps = Math.max(2, (int) Math.round(100.0 / pctStep));

        final VerticalPillSliderView speedSlider = new VerticalPillSliderView(ctx, accent, Theme.TEXT_DARK_PRIMARY, steps,
                new VerticalPillSliderView.Listener() {
                    @Override
                    public String formatLabel(float frac) {
                        int pct = Math.max(0, Math.min(100, Math.round(frac * 100f)));
                        return pct <= 0 ? "关闭" : (pct + "%");
                    }

                    @Override
                    public void onCommitted(float frac) {
                        int pct = Math.max(0, Math.min(100, Math.round(frac * 100f)));
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        if (pct <= 0) {
                            ws.callEntityService("fan", "turn_off", currentEntityId, null);
                        } else {
                            JSONObject extra = new JSONObject();
                            try {
                                extra.put("percentage", pct);
                            } catch (Exception ignored) {
                            }
                            ws.callEntityService("fan", "set_percentage", currentEntityId, extra);
                        }
                    }
                });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 114f), Theme.dp(ctx, 236f));
        slp.rightMargin = Theme.dp(ctx, 16f);
        bodyRoot.addView(speedSlider, slp);

        LinearLayout rightCol = new LinearLayout(ctx);
        rightCol.forceHasOverlappingRendering(false);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        final List<String> presets = initSt != null ? initSt.presetModes() : new ArrayList<String>();
        final List<OptionPill> presetPills = new ArrayList<>();
        if (!presets.isEmpty()) {
            addSectionTitle(ctx, rightCol, "运行模式", 6f);
            LinearLayout presetRow = makePillRow(ctx, 12f);
            for (int i = 0; i < presets.size(); i++) {
                final String pm = presets.get(i);
                OptionPill p = makeOptionPill(ctx, pm, accent, i > 0, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        JSONObject extra = new JSONObject();
                        try {
                            extra.put("preset_mode", pm);
                        } catch (Exception ignored) {
                        }
                        ws.callEntityService("fan", "set_preset_mode", currentEntityId, extra);
                    }
                });
                presetRow.addView(p.view, makeWeightLp(ctx, 38f, i > 0 ? 8f : 0f));
                presetPills.add(p);
            }
            rightCol.addView(presetRow);
        }

        addSectionTitle(ctx, rightCol, "风速档位", 6f);
        final int[] stepPcts = new int[steps];
        final String[] stepLabels = new String[steps];
        final String[] cnNums = {"一档", "二档", "三档", "四档", "五档"};
        for (int i = 0; i < steps; i++) {
            int p = (i == steps - 1) ? 100 : Math.min(100, (int) Math.round((i + 1) * pctStep));
            stepPcts[i] = p;
            stepLabels[i] = i < cnNums.length ? cnNums[i] : ((i + 1) + "档");
        }
        final List<OptionPill> stepPills = new ArrayList<>();
        LinearLayout stepRow = makePillRow(ctx, 12f);
        for (int i = 0; i < steps; i++) {
            final int targetPct = stepPcts[i];
            OptionPill p = makeOptionPill(ctx, stepLabels[i], accent, i > 0, new OnClickListener() {
                @Override
                public void onClick(View v) {
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    speedSlider.setFraction(targetPct / 100f);
                    JSONObject extra = new JSONObject();
                    try {
                        extra.put("percentage", targetPct);
                    } catch (Exception ignored) {
                    }
                    ws.callEntityService("fan", "set_percentage", currentEntityId, extra);
                }
            });
            stepRow.addView(p.view, makeWeightLp(ctx, 38f, i > 0 ? 8f : 0f));
            stepPills.add(p);
        }
        rightCol.addView(stepRow);

        final boolean canOsc = initSt != null && initSt.supportsOscillate();
        final OptionPill oscPill;
        if (canOsc) {
            addSectionTitle(ctx, rightCol, "附加功能", 6f);
            LinearLayout extraRow = makePillRow(ctx, 8f);
            oscPill = makeOptionPill(ctx, "左右摇头", accent, false, new OnClickListener() {
                @Override
                public void onClick(View v) {
                    EntityState cur = store.get(currentEntityId);
                    boolean nextOsc = cur == null || !cur.isOscillating();
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    JSONObject extra = new JSONObject();
                    try {
                        extra.put("oscillating", nextOsc);
                    } catch (Exception ignored) {
                    }
                    ws.callEntityService("fan", "oscillate", currentEntityId, extra);
                }
            });
            extraRow.addView(oscPill.view, makeWeightLp(ctx, 38f, 0f));
            rightCol.addView(extraRow);
        } else {
            oscPill = null;
        }

        // Companion sub_button (e.g., 净烟机照明 light.* or 净化器 PM2.5 sensor.*)
        addCompanionControlsForFan(ctx, rightCol, !canOsc);

        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                boolean on = st != null && !st.isUnavailable() && st.isOn();
                int pct = on ? st.fanPercentage() : 0;
                speedSlider.setFraction(pct / 100f);

                String curPre = st != null ? st.currentPresetMode() : "";
                for (int i = 0; i < presetPills.size(); i++) {
                    presetPills.get(i).setSelected(on && presets.get(i).equalsIgnoreCase(curPre), accent);
                }
                int bestIdx = -1;
                int bestDiff = Integer.MAX_VALUE;
                if (on && pct > 0) {
                    for (int i = 0; i < stepPcts.length; i++) {
                        int d = Math.abs(stepPcts[i] - pct);
                        if (d < bestDiff) {
                            bestDiff = d;
                            bestIdx = i;
                        }
                    }
                }
                for (int i = 0; i < stepPills.size(); i++) {
                    stepPills.get(i).setSelected(i == bestIdx && bestDiff <= 18, accent);
                }
                if (oscPill != null) {
                    oscPill.setSelected(on && st != null && st.isOscillating(), accent);
                }
            }
        });

        bodyRoot.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    // ==================== 4. Cover Detail ====================

    private void buildCoverDetail(Context ctx, EntityState initSt) {
        final int accent = Theme.BADGE_COVER;
        final VerticalPillSliderView posSlider = new VerticalPillSliderView(ctx, accent, Theme.TEXT_DARK_PRIMARY, 0,
                new VerticalPillSliderView.Listener() {
                    @Override
                    public String formatLabel(float frac) {
                        int pos = Math.max(0, Math.min(100, Math.round(frac * 100f)));
                        return pos <= 0 ? "已关闭" : (pos + "%");
                    }

                    @Override
                    public void onCommitted(float frac) {
                        int pos = Math.max(0, Math.min(100, Math.round(frac * 100f)));
                        sendCoverPosition(pos);
                    }
                });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 114f), Theme.dp(ctx, 236f));
        slp.rightMargin = Theme.dp(ctx, 16f);
        bodyRoot.addView(posSlider, slp);

        LinearLayout rightCol = new LinearLayout(ctx);
        rightCol.forceHasOverlappingRendering(false);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        addSectionTitle(ctx, rightCol, "快捷控制", 6f);
        LinearLayout actionRow = makePillRow(ctx, 16f);
        final OptionPill openPill = makeOptionPill(ctx, "全开", accent, false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                posSlider.setFraction(1f);
                sendCoverPosition(100);
            }
        });
        final OptionPill stopPill = makeOptionPill(ctx, "暂停", Theme.BADGE_HEAT, true, new OnClickListener() {
            @Override
            public void onClick(View v) {
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("cover", "stop_cover", currentEntityId, null);
            }
        });
        final OptionPill closePill = makeOptionPill(ctx, "全关", Theme.BADGE_NEUTRAL, true, new OnClickListener() {
            @Override
            public void onClick(View v) {
                posSlider.setFraction(0f);
                sendCoverPosition(0);
            }
        });
        actionRow.addView(openPill.view, makeWeightLp(ctx, 44f, 0f));
        actionRow.addView(stopPill.view, makeWeightLp(ctx, 44f, 8f));
        actionRow.addView(closePill.view, makeWeightLp(ctx, 44f, 8f));
        rightCol.addView(actionRow);

        addSectionTitle(ctx, rightCol, "精准开合位置", 6f);
        final int[] quickPos = {0, 25, 50, 75, 100};
        final OptionPill[] posPills = new OptionPill[quickPos.length];
        LinearLayout posRow = makePillRow(ctx, 0f);
        for (int i = 0; i < quickPos.length; i++) {
            final int pVal = quickPos[i];
            OptionPill p = makeOptionPill(ctx, pVal + "%", accent, i > 0, new OnClickListener() {
                @Override
                public void onClick(View v) {
                    posSlider.setFraction(pVal / 100f);
                    sendCoverPosition(pVal);
                }
            });
            posRow.addView(p.view, makeWeightLp(ctx, 40f, i > 0 ? 6f : 0f));
            posPills[i] = p;
        }
        rightCol.addView(posRow);

        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                if (st == null) return;
                int pos = st.coverPosition();
                posSlider.setFraction(pos / 100f);
                boolean moving = "opening".equalsIgnoreCase(st.state) || "closing".equalsIgnoreCase(st.state);
                openPill.setSelected(!moving && pos >= 98, accent);
                stopPill.setSelected(moving, Theme.BADGE_HEAT);
                closePill.setSelected(!moving && pos <= 2, Theme.PILL_ON);
                for (int i = 0; i < posPills.length; i++) {
                    posPills[i].setSelected(!moving && Math.abs(pos - quickPos[i]) <= 3, accent);
                }
            }
        });

        bodyRoot.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    // ==================== 5. Media Player Detail ====================

    private void buildMediaDetail(Context ctx, EntityState initSt) {
        final int accent = Theme.BADGE_MEDIA;
        companionEntityIds.addAll(MediaNowPlayingHelper.companionEntitiesFor(currentEntityId));

        final VerticalPillSliderView volSlider = new VerticalPillSliderView(ctx, accent, Color.WHITE, 0, false,
                new VerticalPillSliderView.Listener() {
                    @Override
                    public String formatLabel(float frac) {
                        int pct = Math.round(frac * 100f);
                        return pct <= 0 ? "静音" : (pct + "%");
                    }

                    @Override
                    public void onCommitted(float frac) {
                        int pct = Math.max(0, Math.min(100, Math.round(frac * 100f)));
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        JSONObject extra = new JSONObject();
                        try {
                            extra.put("volume_level", Math.round(pct) / 100.0);
                        } catch (Exception ignored) {
                        }
                        ws.callEntityService("media_player", "volume_set", currentEntityId, extra);
                    }
                });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 114f), Theme.dp(ctx, 236f));
        slp.rightMargin = Theme.dp(ctx, 16f);
        bodyRoot.addView(volSlider, slp);

        LinearLayout rightCol = new LinearLayout(ctx);
        rightCol.forceHasOverlappingRendering(false);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        // Now playing summary card
        LinearLayout nowCard = new LinearLayout(ctx);
        nowCard.setOrientation(LinearLayout.HORIZONTAL);
        nowCard.setGravity(Gravity.CENTER_VERTICAL);
        nowCard.setBackground(new GlassDrawable(ctx, false, Theme.CARD_OFF, Theme.dpf(ctx, 16f)));
        nowCard.setPadding(Theme.dp(ctx, 12f), Theme.dp(ctx, 9f), Theme.dp(ctx, 12f), Theme.dp(ctx, 9f));
        MdiIcons.IconView nowIcon = new MdiIcons.IconView(ctx, currentIconName, 17, accent);
        LinearLayout.LayoutParams nilp = new LinearLayout.LayoutParams(Theme.dp(ctx, 19f), Theme.dp(ctx, 19f));
        nilp.rightMargin = Theme.dp(ctx, 8f);
        nowCard.addView(nowIcon, nilp);
        final TextView nowTitleTv = new TextView(ctx);
        nowTitleTv.setTextColor(Theme.TEXT_PRIMARY);
        nowTitleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        nowTitleTv.setTypeface(Fonts.semibold(ctx));
        nowTitleTv.setSingleLine(true);
        nowTitleTv.setEllipsize(TextUtils.TruncateAt.END);
        nowCard.addView(nowTitleTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams nclp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nclp.bottomMargin = Theme.dp(ctx, 10f);
        rightCol.addView(nowCard, nclp);

        // Transport controls
        addSectionTitle(ctx, rightCol, "播放控制", 6f);
        LinearLayout ctrlRow = makePillRow(ctx, 10f);
        OptionPill prevPill = makeOptionPill(ctx, "上一曲", accent, false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                ws.callEntityService("media_player", "media_previous_track", currentEntityId, null);
            }
        });
        ctrlRow.addView(prevPill.view, makeWeightLp(ctx, 36f, 0f));

        final OptionPill playPill = makeOptionPill(ctx, "播放", accent, true, new OnClickListener() {
            @Override
            public void onClick(View v) {
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("media_player", "media_play_pause", currentEntityId, null);
            }
        });
        ctrlRow.addView(playPill.view, makeWeightLp(ctx, 36f, 8f));

        OptionPill nextPill = makeOptionPill(ctx, "下一曲", accent, true, new OnClickListener() {
            @Override
            public void onClick(View v) {
                ws.callEntityService("media_player", "media_next_track", currentEntityId, null);
            }
        });
        ctrlRow.addView(nextPill.view, makeWeightLp(ctx, 36f, 8f));

        final OptionPill mutePill = makeOptionPill(ctx, "静音", accent, true, new OnClickListener() {
            @Override
            public void onClick(View v) {
                EntityState cur = store.get(currentEntityId);
                boolean muted = cur != null && cur.isVolumeMuted();
                JSONObject extra = new JSONObject();
                try {
                    extra.put("is_volume_muted", !muted);
                } catch (Exception ignored) {
                }
                ws.callEntityService("media_player", "volume_mute", currentEntityId, extra);
            }
        });
        ctrlRow.addView(mutePill.view, makeWeightLp(ctx, 36f, 8f));
        rightCol.addView(ctrlRow);

        // Quick volume presets
        addSectionTitle(ctx, rightCol, "快捷音量", 6f);
        final int[] quickVols = {15, 35, 55, 75};
        final OptionPill[] volPills = new OptionPill[quickVols.length];
        LinearLayout volRow = makePillRow(ctx, 10f);
        for (int i = 0; i < quickVols.length; i++) {
            final int vp = quickVols[i];
            OptionPill p = makeOptionPill(ctx, vp + "%", accent, i > 0, new OnClickListener() {
                @Override
                public void onClick(View v) {
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    volSlider.setFraction(vp / 100f);
                    JSONObject extra = new JSONObject();
                    try {
                        extra.put("volume_level", vp / 100.0);
                    } catch (Exception ignored) {
                    }
                    ws.callEntityService("media_player", "volume_set", currentEntityId, extra);
                }
            });
            volRow.addView(p.view, makeWeightLp(ctx, 34f, i > 0 ? 8f : 0f));
            volPills[i] = p;
        }
        rightCol.addView(volRow);

        // Source selector if exposed
        final List<String> sources = initSt != null ? initSt.sourceList() : new ArrayList<String>();
        final List<OptionPill> srcPills = new ArrayList<>();
        final List<String> srcValues = new ArrayList<>();
        if (!sources.isEmpty()) {
            addSectionTitle(ctx, rightCol, "音源切换", 6f);
            int maxSources = Math.min(8, sources.size());
            int cols = Math.min(4, maxSources);
            int rows = (maxSources + cols - 1) / cols;
            for (int r = 0; r < rows; r++) {
                LinearLayout row = makePillRow(ctx, r < rows - 1 ? 8f : 0f);
                for (int c = 0; c < cols; c++) {
                    int idx = r * cols + c;
                    if (idx < maxSources) {
                        final String src = sources.get(idx);
                        OptionPill sp = makeOptionPill(ctx, src, accent, c > 0, new OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                                JSONObject extra = new JSONObject();
                                try {
                                    extra.put("source", src);
                                } catch (Exception ignored) {
                                }
                                ws.callEntityService("media_player", "select_source", currentEntityId, extra);
                            }
                        });
                        row.addView(sp.view, makeWeightLp(ctx, 34f, c > 0 ? 8f : 0f));
                        srcPills.add(sp);
                        srcValues.add(src);
                    } else {
                        View spacer = new View(ctx);
                        row.addView(spacer, makeWeightLp(ctx, 34f, 8f));
                    }
                }
                rightCol.addView(row);
            }
        }

        appendCompanionSubButtons(ctx, rightCol);

        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                if (st == null) return;
                MediaNowPlayingHelper.NowPlayingInfo info = MediaNowPlayingHelper.resolve(store, currentEntityId);
                boolean playing = info.activePlaying;
                boolean muted = st.isVolumeMuted();
                double vol = st.volumeLevel();
                int volPct = (!Double.isNaN(vol)) ? (int) Math.round(vol * 100.0) : 0;
                volSlider.setFraction(muted ? 0f : (volPct / 100f));

                nowTitleTv.setText(info.detailBanner);

                playPill.view.setText(playing ? "暂停" : "播放");
                playPill.setSelected(playing, accent);
                mutePill.setSelected(muted, Theme.BADGE_HEAT);

                for (int i = 0; i < volPills.length; i++) {
                    volPills[i].setSelected(!muted && Math.abs(volPct - quickVols[i]) <= 6, accent);
                }
                String curSrc = st.currentSource();
                for (int i = 0; i < srcPills.size(); i++) {
                    srcPills.get(i).setSelected(srcValues.get(i).equalsIgnoreCase(curSrc), accent);
                }
            }
        });

        bodyRoot.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
    }

    // ==================== 6. Washer & Dishwasher Detail ====================

    private void buildWasherDetail(final Context ctx, EntityState initSt) {
        companionEntityIds.add(ApplianceHelper.WASHER_LEFT);
        companionEntityIds.add(ApplianceHelper.WASHER_COUNTDOWN);
        companionEntityIds.add(ApplianceHelper.WASHER_PROGRAM);
        companionEntityIds.add(ApplianceHelper.WASHER_OP_MODE);
        companionEntityIds.add(ApplianceHelper.WASHER_WATER_TEMP);
        companionEntityIds.add(ApplianceHelper.WASHER_DRYING_MODE);
        companionEntityIds.add(ApplianceHelper.WASHER_SPIN_LEVEL);
        companionEntityIds.add(ApplianceHelper.WASHER_RINSE_TIMES);
        companionEntityIds.add(ApplianceHelper.WASHER_DETERGENT);
        companionEntityIds.add(ApplianceHelper.WASHER_SOFTENER);

        LinearLayout leftCol = new LinearLayout(ctx);
        leftCol.forceHasOverlappingRendering(false);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.rightMargin = Theme.dp(ctx, 16f);

        final ApplianceStatusCapsuleView statusCapsule = new ApplianceStatusCapsuleView(ctx, Theme.BADGE_APPLIANCE);
        leftCol.addView(statusCapsule, new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 210f)));

        final OptionPill actionPill = makeOptionPill(ctx, "启动", Theme.BADGE_APPLIANCE, false, null);
        final Runnable verifyWasherStart = new Runnable() {
            @Override
            public void run() {
                if (!actionPill.view.isAttachedToWindow()
                        || !ApplianceHelper.WASHER_STATE.equals(currentEntityId)) {
                    return;
                }
                EntityState cur = store.get(ApplianceHelper.WASHER_STATE);
                String curRaw = (cur != null && cur.state != null) ? cur.state : "null";
                if (!ApplianceHelper.isWasherRunning(curRaw)) {
                    Toast.makeText(ctx, "洗衣机未响应，请检查机门/电源或远程授权", Toast.LENGTH_LONG).show();
                }
            }
        };
        actionPill.view.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                EntityState cur = store.get(ApplianceHelper.WASHER_STATE);
                String raw = (cur != null && cur.state != null) ? cur.state : "null";
                if (cur == null || "unavailable".equalsIgnoreCase(raw) || "unknown".equalsIgnoreCase(raw)) {
                    Toast.makeText(ctx, "洗衣机离线，暂无法操作", Toast.LENGTH_SHORT).show();
                    return;
                }
                actionPill.view.removeCallbacks(verifyWasherStart);
                int rem = numInt(ApplianceHelper.WASHER_LEFT);
                boolean running = ApplianceHelper.isWasherRunning(raw);
                boolean paused = ApplianceHelper.isWasherPaused(raw, rem);
                optimisticLockUntilMs = SystemClock.uptimeMillis() + 2500L;
                if (running && !paused) {
                    ws.callEntityService("button", "press", ApplianceHelper.WASHER_BTN_PAUSE, null,
                            new HaWebSocketClient.ServiceResultCallback() {
                                @Override
                                public void onResult(final boolean ok, final String err) {
                                    actionPill.view.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (!ok && actionPill.view.isAttachedToWindow()) {
                                                Toast.makeText(ctx,
                                                        "暂停失败：" + (err != null ? err : "请重试"),
                                                        Toast.LENGTH_SHORT).show();
                                            }
                                        }
                                    });
                                }
                            });
                    Toast.makeText(ctx, "已发送暂停指令", Toast.LENGTH_SHORT).show();
                } else {
                    ws.callEntityService("button", "press", ApplianceHelper.WASHER_BTN_START, null,
                            new HaWebSocketClient.ServiceResultCallback() {
                                @Override
                                public void onResult(final boolean ok, final String err) {
                                    actionPill.view.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (!ok && actionPill.view.isAttachedToWindow()) {
                                                actionPill.view.removeCallbacks(verifyWasherStart);
                                                Toast.makeText(ctx,
                                                        "启动失败：" + (err != null ? err : "请重试"),
                                                        Toast.LENGTH_SHORT).show();
                                            }
                                        }
                                    });
                                }
                            });
                    Toast.makeText(ctx, "已发送启动指令", Toast.LENGTH_SHORT).show();
                    actionPill.view.postDelayed(verifyWasherStart, 6000L);
                }
            }
        });
        LinearLayout.LayoutParams aplp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 40f));
        aplp.topMargin = Theme.dp(ctx, 10f);
        leftCol.addView(actionPill.view, aplp);
        bodyRoot.addView(leftCol, lclp);

        LinearLayout rightCol = makeScrollableRightCol(ctx, 326);

        // 1) Wash Program (curated primary 16 + collapsible rest in 2 pure-Canvas PillGridViews)
        EntityState progSt = store.get(ApplianceHelper.WASHER_PROGRAM);
        List<String> allProgOpts = progSt != null ? progSt.selectOptions() : new ArrayList<String>();
        String curProgVal = progSt != null && progSt.state != null ? progSt.state : "";

        Set<String> availableSet = new HashSet<>();
        for (String o : allProgOpts) {
            if (o != null && !o.isEmpty() && !"null".equalsIgnoreCase(o)) {
                availableSet.add(o);
            }
        }
        final List<String> primarySlugs = new ArrayList<>();
        final List<String> primaryLabels = new ArrayList<>();
        Set<String> primaryUsed = new HashSet<>();
        for (String p : ApplianceHelper.PRIMARY_WASHER_PROGRAMS) {
            if (availableSet.isEmpty() || availableSet.contains(p)) {
                primarySlugs.add(p);
                String cn = ApplianceHelper.translateWasherProgram(p);
                primaryLabels.add(cn.isEmpty() ? p : cn);
                primaryUsed.add(p);
            }
        }
        if (!curProgVal.isEmpty() && !"null".equalsIgnoreCase(curProgVal) && !primaryUsed.contains(curProgVal)) {
            primarySlugs.add(0, curProgVal);
            String cn = ApplianceHelper.translateWasherProgram(curProgVal);
            primaryLabels.add(0, cn.isEmpty() ? curProgVal : cn);
            primaryUsed.add(curProgVal);
        }
        final List<String> extraSlugs = new ArrayList<>();
        final List<String> extraLabels = new ArrayList<>();
        for (String o : allProgOpts) {
            if (o != null && !o.isEmpty() && !"null".equalsIgnoreCase(o) && !primaryUsed.contains(o)) {
                extraSlugs.add(o);
                String cn = ApplianceHelper.translateWasherProgram(o);
                extraLabels.add(cn.isEmpty() ? o : cn);
            }
        }

        addSectionTitle(ctx, rightCol, "洗涤程序", 5f);
        final PillGridView primaryGrid = new PillGridView(
                ctx, primaryLabels, 4, 32f, 6f, 5f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= primarySlugs.size()) return;
                        String slug = primarySlugs.get(index);
                        String lbl = primaryLabels.get(index);
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        sendSelectOption(ApplianceHelper.WASHER_PROGRAM, slug);
                        Toast.makeText(ctx, "已选择程序：" + lbl, Toast.LENGTH_SHORT).show();
                    }
                });
        LinearLayout.LayoutParams pglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pglp.bottomMargin = Theme.dp(ctx, !extraSlugs.isEmpty() ? 6f : 9f);
        rightCol.addView(primaryGrid, pglp);

        final PillGridView extraGrid;
        if (!extraSlugs.isEmpty()) {
            extraGrid = new PillGridView(
                    ctx, extraLabels, 4, 31f, 6f, 5f, Theme.BADGE_APPLIANCE, false,
                    new PillGridView.OnPillClickListener() {
                        @Override
                        public void onPillClick(int index) {
                            if (index < 0 || index >= extraSlugs.size()) return;
                            String slug = extraSlugs.get(index);
                            String lbl = extraLabels.get(index);
                            optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                            sendSelectOption(ApplianceHelper.WASHER_PROGRAM, slug);
                            Toast.makeText(ctx, "已选择程序：" + lbl, Toast.LENGTH_SHORT).show();
                        }
                    });
            extraGrid.setVisibility(GONE);

            final OptionPill moreToggle = makeOptionPill(
                    ctx, "展开更多程序 (" + extraSlugs.size() + ")", Theme.BADGE_APPLIANCE, false, null);
            moreToggle.view.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    boolean show = extraGrid.getVisibility() != VISIBLE;
                    extraGrid.setVisibility(show ? VISIBLE : GONE);
                    moreToggle.view.setText(show
                            ? "收起更多程序"
                            : ("展开更多程序 (" + extraSlugs.size() + ")"));
                }
            });
            LinearLayout toggleRow = makePillRow(ctx, 7f);
            toggleRow.addView(moreToggle.view, makeWeightLp(ctx, 30f, 0f));
            rightCol.addView(toggleRow);

            LinearLayout.LayoutParams eglp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            eglp.bottomMargin = Theme.dp(ctx, 8f);
            rightCol.addView(extraGrid, eglp);
        } else {
            extraGrid = null;
        }

        // 2) Operating Mode, Drying Mode, Water Temp, Spin Level, Rinse Times (1 PillGridView each)
        final SelectGridGroup opGroup = addWasherSelectGrid(ctx, rightCol, "运行模式", ApplianceHelper.WASHER_OP_MODE, 4, Theme.BADGE_APPLIANCE);
        final SelectGridGroup dryGroup = addWasherSelectGrid(ctx, rightCol, "烘干模式", ApplianceHelper.WASHER_DRYING_MODE, 4, Theme.BADGE_APPLIANCE);
        final SelectGridGroup tempGroup = addWasherSelectGrid(ctx, rightCol, "洗涤水温", ApplianceHelper.WASHER_WATER_TEMP, 4, Theme.BADGE_HEAT);
        final SelectGridGroup spinGroup = addWasherSelectGrid(ctx, rightCol, "脱水转速", ApplianceHelper.WASHER_SPIN_LEVEL, 4, Theme.BADGE_APPLIANCE);
        final SelectGridGroup rinseGroup = addWasherSelectGrid(ctx, rightCol, "漂洗次数", ApplianceHelper.WASHER_RINSE_TIMES, 6, Theme.BADGE_APPLIANCE);

        final SharedPreferences prefs = ctx.getApplicationContext()
                .getSharedPreferences("appliance_progress", Context.MODE_PRIVATE);

        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                String raw = (st != null && st.state != null) ? st.state : "null";
                boolean unavail = (st == null || "unavailable".equalsIgnoreCase(raw) || "unknown".equalsIgnoreCase(raw));
                int remain = numInt(ApplianceHelper.WASHER_LEFT);
                boolean running = !unavail && ApplianceHelper.isWasherRunning(raw);
                boolean paused = !unavail && ApplianceHelper.isWasherPaused(raw, remain);
                boolean active = running || paused;

                int peak = prefs.getInt(ApplianceHelper.WASHER_STATE + "_peak", 0);
                float fillFrac = 0f;
                if (active) {
                    fillFrac = (remain > 0 && peak > 0)
                            ? Math.max(0.08f, Math.min(1.0f, remain / (float) peak))
                            : 1.0f;
                }
                int accentCol = paused ? Theme.BADGE_PAUSED : Theme.BADGE_APPLIANCE;
                String primaryTxt = active
                        ? (remain > 0 ? ApplianceHelper.formatRemainShort(remain) : (paused ? "已暂停" : "运行中"))
                        : ApplianceHelper.translateWasherState(raw, remain);
                String progCn = ApplianceHelper.translateWasherProgram(st(ApplianceHelper.WASHER_PROGRAM));
                String secTxt = active
                        ? (paused ? "已暂停" : ApplianceHelper.translateWasherState(raw, remain))
                        : (progCn.isEmpty() ? "点右侧选程序" : progCn);
                statusCapsule.setStatus(fillFrac, accentCol, primaryTxt, secTxt);

                if (running && !paused) {
                    actionPill.view.setText("暂停");
                    actionPill.setSelected(true, Theme.BADGE_PAUSED);
                } else if (paused) {
                    actionPill.view.setText("继续");
                    actionPill.setSelected(true, Theme.BADGE_APPLIANCE);
                } else {
                    actionPill.view.setText("启动");
                    actionPill.setSelected(false, Theme.BADGE_APPLIANCE);
                }

                String curProg = st(ApplianceHelper.WASHER_PROGRAM);
                primaryGrid.setSelectedIndex(indexOfIgnoreCase(primarySlugs, curProg));
                if (extraGrid != null) {
                    extraGrid.setSelectedIndex(indexOfIgnoreCase(extraSlugs, curProg));
                }
                opGroup.refresh();
                dryGroup.refresh();
                tempGroup.refresh();
                spinGroup.refresh();
                rinseGroup.refresh();
            }
        });
    }

    private final class SelectGridGroup {
        final String entityId;
        final PillGridView grid;
        final List<String> values;

        SelectGridGroup(String entityId, PillGridView grid, List<String> values) {
            this.entityId = entityId;
            this.grid = grid;
            this.values = values;
        }

        void refresh() {
            if (grid != null) {
                grid.setSelectedIndex(indexOfIgnoreCase(values, st(entityId)));
            }
        }
    }

    private SelectGridGroup addWasherSelectGrid(final Context ctx, LinearLayout parent, String title,
                                                final String selectEntityId, int cols, int accent) {
        EntityState es = store.get(selectEntityId);
        List<String> rawOpts = es != null ? es.selectOptions() : new ArrayList<String>();
        final List<String> validOpts = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (String o : rawOpts) {
            if (o != null && !o.isEmpty() && !"null".equalsIgnoreCase(o)) {
                validOpts.add(o);
                labels.add(translateWasherAttrOption(selectEntityId, o));
            }
        }
        if (validOpts.isEmpty()) return new SelectGridGroup(selectEntityId, null, validOpts);

        addSectionTitle(ctx, parent, title, 4f);
        PillGridView grid = new PillGridView(ctx, labels, cols, 31f, 6f, 5f, accent, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= validOpts.size()) return;
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        sendSelectOption(selectEntityId, validOpts.get(index));
                    }
                });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        glp.bottomMargin = Theme.dp(ctx, 8f);
        parent.addView(grid, glp);
        return new SelectGridGroup(selectEntityId, grid, validOpts);
    }

    private static int indexOfIgnoreCase(List<String> items, String target) {
        if (target == null || target.isEmpty()) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (target.equalsIgnoreCase(items.get(i))) return i;
        }
        return -1;
    }

    private static String translateWasherAttrOption(String selectEntityId, String opt) {
        if (ApplianceHelper.WASHER_OP_MODE.equals(selectEntityId)) {
            return ApplianceHelper.translateWasherOpMode(opt);
        }
        if (ApplianceHelper.WASHER_DRYING_MODE.equals(selectEntityId)) {
            return ApplianceHelper.translateWasherDryingMode(opt);
        }
        if (ApplianceHelper.WASHER_WATER_TEMP.equals(selectEntityId)) {
            return ApplianceHelper.translateWasherWaterTemp(opt);
        }
        if (ApplianceHelper.WASHER_SPIN_LEVEL.equals(selectEntityId)) {
            return ApplianceHelper.translateWasherSpinLevel(opt);
        }
        if (ApplianceHelper.WASHER_RINSE_TIMES.equals(selectEntityId)) {
            return ApplianceHelper.translateWasherRinseTimes(opt);
        }
        return opt;
    }

    private void buildDishwasherDetail(final Context ctx, EntityState initSt) {
        companionEntityIds.add(ApplianceHelper.DW_RUNNING);
        companionEntityIds.add(ApplianceHelper.DW_RUN_STATE);
        companionEntityIds.add(ApplianceHelper.DW_STAGE);
        companionEntityIds.add(ApplianceHelper.DW_MIN);
        companionEntityIds.add(ApplianceHelper.DW_HOUR);
        companionEntityIds.add(ApplianceHelper.DW_PROGRAM);
        companionEntityIds.add(ApplianceHelper.DW_PARTITION);
        companionEntityIds.add(ApplianceHelper.DW_SW_DRY);
        companionEntityIds.add(ApplianceHelper.DW_SW_DISINFECT);
        companionEntityIds.add(ApplianceHelper.DW_SW_SPEED);
        companionEntityIds.add(ApplianceHelper.DW_SW_QUIET);
        companionEntityIds.add(ApplianceHelper.DW_SW_STORE);
        companionEntityIds.add(ApplianceHelper.DW_SW_AUTODOOR);

        LinearLayout leftCol = new LinearLayout(ctx);
        leftCol.forceHasOverlappingRendering(false);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.rightMargin = Theme.dp(ctx, 16f);

        final ApplianceStatusCapsuleView statusCapsule = new ApplianceStatusCapsuleView(ctx, Theme.BADGE_APPLIANCE);
        leftCol.addView(statusCapsule, new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 210f)));

        final OptionPill actionPill = makeOptionPill(ctx, "启动", Theme.BADGE_APPLIANCE, false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                EntityState pwr = store.get(currentEntityId);
                boolean powerOn = pwr != null && !pwr.isUnavailable() && pwr.isOn();
                EntityState runSt = store.get(ApplianceHelper.DW_RUNNING);
                boolean running = powerOn && runSt != null && runSt.isOn();
                boolean paused = running && ApplianceHelper.DW_PAUSE_VAL.equals(st(ApplianceHelper.DW_RUN_STATE));
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                if (powerOn && running && !paused) {
                    sendSelectOption(ApplianceHelper.DW_RUN_STATE, ApplianceHelper.DW_PAUSE_VAL);
                    Toast.makeText(ctx, "已暂停洗碗机", Toast.LENGTH_SHORT).show();
                } else if (powerOn) {
                    sendSelectOption(ApplianceHelper.DW_RUN_STATE, ApplianceHelper.DW_RUN_VAL);
                    Toast.makeText(ctx, "已启动洗碗机", Toast.LENGTH_SHORT).show();
                } else {
                    ws.callEntityService("switch", "turn_on", currentEntityId, null);
                    handler.removeCallbacks(delayedDwStartRunnable);
                    handler.postDelayed(delayedDwStartRunnable, 600L);
                    Toast.makeText(ctx, "已开机并启动洗碗机", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams aplp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 40f));
        aplp.topMargin = Theme.dp(ctx, 10f);
        leftCol.addView(actionPill.view, aplp);
        bodyRoot.addView(leftCol, lclp);

        LinearLayout rightCol = makeScrollableRightCol(ctx, 326);

        // 1) Dishwasher Programs (1 PillGridView)
        EntityState progSt = store.get(ApplianceHelper.DW_PROGRAM);
        List<String> liveOpts = progSt != null ? progSt.selectOptions() : new ArrayList<String>();
        Set<String> liveSet = new HashSet<>(liveOpts);
        final List<String> orderedProgs = new ArrayList<>();
        Set<String> addedProgs = new HashSet<>();
        for (String pref : ApplianceHelper.DW_PREFERRED_PROGRAMS) {
            if (liveSet.isEmpty() || liveSet.contains(pref)) {
                orderedProgs.add(pref);
                addedProgs.add(pref);
            }
        }
        for (String o : liveOpts) {
            if (o != null && !o.isEmpty() && !addedProgs.contains(o)) {
                orderedProgs.add(o);
                addedProgs.add(o);
            }
        }

        addSectionTitle(ctx, rightCol, "洗涤程序", 5f);
        final PillGridView progGrid = new PillGridView(
                ctx, orderedProgs, 4, 31f, 6f, 5f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= orderedProgs.size()) return;
                        String opt = orderedProgs.get(index);
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        sendSelectOption(ApplianceHelper.DW_PROGRAM, opt);
                        Toast.makeText(ctx, "已选择程序：" + opt, Toast.LENGTH_SHORT).show();
                    }
                });
        LinearLayout.LayoutParams dglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dglp.bottomMargin = Theme.dp(ctx, 8f);
        rightCol.addView(progGrid, dglp);

        // 2) Partition Wash (1 PillGridView)
        EntityState partSt = store.get(ApplianceHelper.DW_PARTITION);
        final List<String> partOpts = partSt != null ? partSt.selectOptions() : new ArrayList<String>();
        if (partOpts.isEmpty()) {
            partOpts.add("取消分区洗");
            partOpts.add("上层洗");
            partOpts.add("下层洗");
        }
        List<String> partLabels = new ArrayList<>(partOpts.size());
        for (String po : partOpts) {
            partLabels.add(ApplianceHelper.translateDwPartition(po));
        }
        addSectionTitle(ctx, rightCol, "分区洗涤", 4f);
        final PillGridView partGrid = new PillGridView(
                ctx, partLabels, 3, 31f, 6f, 5f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= partOpts.size()) return;
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        sendSelectOption(ApplianceHelper.DW_PARTITION, partOpts.get(index));
                    }
                });
        LinearLayout.LayoutParams partLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        partLp.bottomMargin = Theme.dp(ctx, 8f);
        rightCol.addView(partGrid, partLp);

        // 3) Dishwasher Extra Function Switches (1 multi-select PillGridView)
        final String[] swEntities = {
                ApplianceHelper.DW_SW_DRY,
                ApplianceHelper.DW_SW_DISINFECT,
                ApplianceHelper.DW_SW_SPEED,
                ApplianceHelper.DW_SW_QUIET,
                ApplianceHelper.DW_SW_STORE,
                ApplianceHelper.DW_SW_AUTODOOR
        };
        List<String> swLabelList = new ArrayList<>(swEntities.length);
        swLabelList.add("加强干燥");
        swLabelList.add("加强消毒");
        swLabelList.add("加速洗");
        swLabelList.add("静音洗");
        swLabelList.add("智存");
        swLabelList.add("自动开门");
        final boolean[] swStates = new boolean[swEntities.length];

        addSectionTitle(ctx, rightCol, "附加功能", 4f);
        final PillGridView swGrid = new PillGridView(
                ctx, swLabelList, 3, 31f, 6f, 5f, Theme.BADGE_SECURITY, true,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= swEntities.length) return;
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        ws.toggleEntity(swEntities[index]);
                    }
                });
        rightCol.addView(swGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        final SharedPreferences prefs = ctx.getApplicationContext()
                .getSharedPreferences("appliance_progress", Context.MODE_PRIVATE);

        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                boolean unavail = (st == null || st.isUnavailable());
                boolean powerOn = !unavail && st.isOn();
                EntityState runSt = store.get(ApplianceHelper.DW_RUNNING);
                boolean running = powerOn && runSt != null && runSt.isOn();
                boolean paused = running && ApplianceHelper.DW_PAUSE_VAL.equals(st(ApplianceHelper.DW_RUN_STATE));

                int m = numInt(ApplianceHelper.DW_MIN);
                int h = Math.max(0, numInt(ApplianceHelper.DW_HOUR));
                int remain = m >= 0 ? (h * 60 + m) : -1;

                int peak = prefs.getInt(currentEntityId + "_peak", 0);
                float fillFrac = 0f;
                if (running) {
                    fillFrac = (remain > 0 && peak > 0)
                            ? Math.max(0.08f, Math.min(1.0f, remain / (float) peak))
                            : 1.0f;
                }
                String stage = st(ApplianceHelper.DW_STAGE).trim();
                if ("unavailable".equalsIgnoreCase(stage) || "unknown".equalsIgnoreCase(stage)) stage = "";
                String prog = st(ApplianceHelper.DW_PROGRAM).trim();

                int accentCol = paused ? Theme.BADGE_PAUSED : Theme.BADGE_APPLIANCE;
                String primaryTxt = running
                        ? (remain > 0 ? ApplianceHelper.formatRemainShort(remain) : (paused ? "已暂停" : "运行中"))
                        : (powerOn ? "待机" : "已关机");
                String secTxt = running
                        ? (paused ? "已暂停" : (!stage.isEmpty() ? stage : "洗涤中"))
                        : (prog.isEmpty() ? "点右侧选程序" : prog);
                statusCapsule.setStatus(fillFrac, accentCol, primaryTxt, secTxt);

                if (powerOn && running && !paused) {
                    actionPill.view.setText("暂停");
                    actionPill.setSelected(true, Theme.BADGE_PAUSED);
                } else {
                    actionPill.view.setText("启动");
                    actionPill.setSelected(paused, Theme.BADGE_APPLIANCE);
                }

                progGrid.setSelectedIndex(indexOfIgnoreCase(orderedProgs, prog));
                partGrid.setSelectedIndex(indexOfIgnoreCase(partOpts, st(ApplianceHelper.DW_PARTITION)));
                for (int i = 0; i < swEntities.length; i++) {
                    EntityState sw = store.get(swEntities[i]);
                    swStates[i] = sw != null && !sw.isUnavailable() && sw.isOn();
                }
                swGrid.setSelectedStates(swStates);
            }
        });
    }

    private void buildFridgeDetail(final Context ctx, EntityState initSt) {
        companionEntityIds.add(ApplianceHelper.FRIDGE_FREEZE_TEMP);
        companionEntityIds.add(ApplianceHelper.FRIDGE_VAR_TEMP);
        companionEntityIds.add(ApplianceHelper.FRIDGE_COLD_TARGET);
        companionEntityIds.add(ApplianceHelper.FRIDGE_FREEZE_TARGET);
        companionEntityIds.add(ApplianceHelper.FRIDGE_MODE);
        companionEntityIds.add(ApplianceHelper.FRIDGE_VAR_MODE);
        companionEntityIds.add(ApplianceHelper.FRIDGE_DOOR_ALERT);
        companionEntityIds.add(ApplianceHelper.FRIDGE_FAULT);

        LinearLayout leftCol = new LinearLayout(ctx);
        leftCol.forceHasOverlappingRendering(false);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.rightMargin = Theme.dp(ctx, 16f);

        final ApplianceStatusCapsuleView statusCapsule = new ApplianceStatusCapsuleView(ctx, Theme.BADGE_APPLIANCE);
        leftCol.addView(statusCapsule, new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 210f)));

        final OptionPill actionPill = makeOptionPill(ctx, "一键速冷", Theme.BADGE_APPLIANCE, false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                String mode = st(ApplianceHelper.FRIDGE_MODE).trim();
                String target = ApplianceHelper.isFridgeBoostMode(mode) ? "智能" : "速冷";
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                sendSelectOption(ApplianceHelper.FRIDGE_MODE, target);
                Toast.makeText(ctx,
                        "智能".equals(target) ? "已恢复冰箱智能模式" : "已开启冰箱速冷模式",
                        Toast.LENGTH_SHORT).show();
            }
        });
        LinearLayout.LayoutParams aplp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 40f));
        aplp.topMargin = Theme.dp(ctx, 10f);
        leftCol.addView(actionPill.view, aplp);
        bodyRoot.addView(leftCol, lclp);

        LinearLayout rightCol = makeScrollableRightCol(ctx, 326);

        // 1) Fridge Mode
        EntityState modeSt = store.get(ApplianceHelper.FRIDGE_MODE);
        List<String> liveModeOpts = modeSt != null ? modeSt.selectOptions() : new ArrayList<String>();
        final List<String> modeOpts = new ArrayList<>();
        Set<String> modeAdded = new HashSet<>();
        Set<String> liveModeSet = new HashSet<>(liveModeOpts);
        for (String pref : ApplianceHelper.FRIDGE_MODES) {
            if (liveModeSet.isEmpty() || liveModeSet.contains(pref)) {
                modeOpts.add(pref);
                modeAdded.add(pref);
            }
        }
        for (String o : liveModeOpts) {
            if (o != null && !o.isEmpty() && !modeAdded.contains(o)) {
                modeOpts.add(o);
                modeAdded.add(o);
            }
        }
        addSectionTitle(ctx, rightCol, "冰箱模式", 4f);
        final PillGridView modeGrid = new PillGridView(
                ctx, modeOpts, 4, 32f, 6f, 5f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= modeOpts.size()) return;
                        String opt = modeOpts.get(index);
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        sendSelectOption(ApplianceHelper.FRIDGE_MODE, opt);
                        Toast.makeText(ctx, "已切换冰箱模式：" + opt, Toast.LENGTH_SHORT).show();
                    }
                });
        LinearLayout.LayoutParams mglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mglp.bottomMargin = Theme.dp(ctx, 9f);
        rightCol.addView(modeGrid, mglp);

        // 2) Cold Compartment Target Temp (2..8°C)
        final int[] coldVals = {2, 3, 4, 5, 6, 7, 8};
        List<String> coldLabels = new ArrayList<>(coldVals.length);
        for (int v : coldVals) coldLabels.add(v + "°");
        final TextView coldTitle = addSectionTitle(ctx, rightCol, "冷藏室设定温度", 4f);
        Fonts.numeric(coldTitle);
        final PillGridView coldGrid = new PillGridView(
                ctx, coldLabels, 7, 31f, 5f, 5f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= coldVals.length) return;
                        int val = coldVals[index];
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        sendNumberValue(ApplianceHelper.FRIDGE_COLD_TARGET, val);
                        Toast.makeText(ctx, "冷藏室已设为 " + val + "°C", Toast.LENGTH_SHORT).show();
                    }
                });
        LinearLayout.LayoutParams cglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cglp.bottomMargin = Theme.dp(ctx, 9f);
        rightCol.addView(coldGrid, cglp);

        // 3) Freezer Target Temp (-24..-16°C)
        final int[] freezeVals = {-24, -23, -22, -21, -20, -19, -18, -17, -16};
        List<String> freezeLabels = new ArrayList<>(freezeVals.length);
        for (int v : freezeVals) freezeLabels.add(v + "°");
        final TextView freezeTitle = addSectionTitle(ctx, rightCol, "冷冻室设定温度", 4f);
        Fonts.numeric(freezeTitle);
        final PillGridView freezeGrid = new PillGridView(
                ctx, freezeLabels, 5, 31f, 6f, 5f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= freezeVals.length) return;
                        int val = freezeVals[index];
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        sendNumberValue(ApplianceHelper.FRIDGE_FREEZE_TARGET, val);
                        Toast.makeText(ctx, "冷冻室已设为 " + val + "°C", Toast.LENGTH_SHORT).show();
                    }
                });
        LinearLayout.LayoutParams fglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fglp.bottomMargin = Theme.dp(ctx, 9f);
        rightCol.addView(freezeGrid, fglp);

        // 4) Variable Compartment Mode
        EntityState varSt = store.get(ApplianceHelper.FRIDGE_VAR_MODE);
        List<String> liveVarOpts = varSt != null ? varSt.selectOptions() : new ArrayList<String>();
        final List<String> varOpts = new ArrayList<>();
        Set<String> varAdded = new HashSet<>();
        Set<String> liveVarSet = new HashSet<>(liveVarOpts);
        for (String pref : ApplianceHelper.FRIDGE_VAR_MODES) {
            if (liveVarSet.isEmpty() || liveVarSet.contains(pref)) {
                varOpts.add(pref);
                varAdded.add(pref);
            }
        }
        for (String o : liveVarOpts) {
            if (o != null && !o.isEmpty() && !varAdded.contains(o)) {
                varOpts.add(o);
                varAdded.add(o);
            }
        }
        final TextView varTitle = addSectionTitle(ctx, rightCol, "三档变温舱", 4f);
        Fonts.numeric(varTitle);
        final PillGridView varGrid = new PillGridView(
                ctx, varOpts, 3, 32f, 6f, 5f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= varOpts.size()) return;
                        String opt = varOpts.get(index);
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        sendSelectOption(ApplianceHelper.FRIDGE_VAR_MODE, opt);
                        Toast.makeText(ctx, "变温舱已切换：" + opt, Toast.LENGTH_SHORT).show();
                    }
                });
        rightCol.addView(varGrid, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                String coldCur = formatTempIntText(st(ApplianceHelper.FRIDGE_COLD_TEMP));
                String freezeCur = formatTempIntText(st(ApplianceHelper.FRIDGE_FREEZE_TEMP));
                String varCur = formatTempIntText(st(ApplianceHelper.FRIDGE_VAR_TEMP));
                int coldTgt = numInt(ApplianceHelper.FRIDGE_COLD_TARGET);
                int freezeTgt = numInt(ApplianceHelper.FRIDGE_FREEZE_TARGET);
                String mode = st(ApplianceHelper.FRIDGE_MODE).trim();
                if ("unavailable".equalsIgnoreCase(mode) || "unknown".equalsIgnoreCase(mode)) mode = "";
                String varMode = st(ApplianceHelper.FRIDGE_VAR_MODE).trim();
                String doorRaw = st(ApplianceHelper.FRIDGE_DOOR_ALERT).trim();
                String faultRaw = st(ApplianceHelper.FRIDGE_FAULT).trim();

                boolean doorOpen = ApplianceHelper.isFridgeDoorOpen(doorRaw);
                boolean hasFault = !faultRaw.isEmpty() && !"0".equals(faultRaw)
                        && !"unavailable".equalsIgnoreCase(faultRaw) && !"unknown".equalsIgnoreCase(faultRaw);
                boolean boost = ApplianceHelper.isFridgeBoostMode(mode);
                boolean alert = doorOpen || hasFault;

                String primaryTxt = doorOpen ? "门未关"
                        : (hasFault ? "异常"
                        : ((coldCur.isEmpty() ? "--" : coldCur) + "/" + (freezeCur.isEmpty() ? "--" : freezeCur)));
                String secTxt = alert ? "请检查冰箱"
                        : ((mode.isEmpty() ? "智能" : mode) + (varCur.isEmpty() ? "" : (" · 变温 " + varCur)));
                float fillFrac = (alert || boost) ? 1.0f : 0f;
                int capAccent = alert ? Theme.BADGE_PAUSED : Theme.BADGE_APPLIANCE;
                statusCapsule.setStatus(fillFrac, capAccent, primaryTxt, secTxt);

                if (boost) {
                    actionPill.view.setText("恢复智能");
                    actionPill.setSelected(true, Theme.BADGE_APPLIANCE);
                } else {
                    actionPill.view.setText("一键速冷");
                    actionPill.setSelected(false, Theme.BADGE_APPLIANCE);
                }

                StringBuilder coldSb = new StringBuilder("冷藏室");
                if (!coldCur.isEmpty()) coldSb.append(" · 当前 ").append(coldCur).append("C");
                if (coldTgt != -1) coldSb.append(" / 目标 ").append(coldTgt).append("°C");
                coldTitle.setText(coldSb.toString());

                StringBuilder freezeSb = new StringBuilder("冷冻室");
                if (!freezeCur.isEmpty()) freezeSb.append(" · 当前 ").append(freezeCur).append("C");
                if (freezeTgt != -1) freezeSb.append(" / 目标 ").append(freezeTgt).append("°C");
                freezeTitle.setText(freezeSb.toString());

                varTitle.setText(varCur.isEmpty() ? "三档变温舱" : ("三档变温舱 · 当前 " + varCur + "C"));

                modeGrid.setSelectedIndex(indexOfIgnoreCase(modeOpts, mode));
                int coldIdx = -1;
                for (int i = 0; i < coldVals.length; i++) {
                    if (coldVals[i] == coldTgt) {
                        coldIdx = i;
                        break;
                    }
                }
                coldGrid.setSelectedIndex(coldIdx);
                int freezeIdx = -1;
                for (int i = 0; i < freezeVals.length; i++) {
                    if (freezeVals[i] == freezeTgt) {
                        freezeIdx = i;
                        break;
                    }
                }
                freezeGrid.setSelectedIndex(freezeIdx);
                varGrid.setSelectedIndex(indexOfIgnoreCase(varOpts, varMode));
            }
        });
    }

    private void buildRiceCookerDetail(final Context ctx, EntityState initSt) {
        companionEntityIds.add(ApplianceHelper.RICE_FAULT);
        companionEntityIds.add(ApplianceHelper.RICE_TOTAL);
        companionEntityIds.add(ApplianceHelper.RICE_LEFT);
        companionEntityIds.add(ApplianceHelper.RICE_KEEPWARM);
        companionEntityIds.add(ApplianceHelper.RICE_PRE_LEFT);

        final SharedPreferences prefs = ctx.getApplicationContext()
                .getSharedPreferences("appliance_progress", Context.MODE_PRIVATE);

        LinearLayout leftCol = new LinearLayout(ctx);
        leftCol.forceHasOverlappingRendering(false);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.rightMargin = Theme.dp(ctx, 16f);

        final ApplianceStatusCapsuleView statusCapsule = new ApplianceStatusCapsuleView(ctx, Theme.BADGE_PAUSED);
        leftCol.addView(statusCapsule, new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 210f)));

        final OptionPill actionPill = makeOptionPill(ctx, "开始烹饪", Theme.BADGE_APPLIANCE, false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                EntityState cur = store.get(ApplianceHelper.RICE_STATUS);
                String status = (cur != null && cur.state != null) ? cur.state.trim() : "";
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                if (ApplianceHelper.isRiceActive(status)) {
                    ws.callEntityService("button", "press", ApplianceHelper.RICE_CANCEL_BTN, null);
                    Toast.makeText(ctx, "已停止电饭煲", Toast.LENGTH_SHORT).show();
                } else {
                    int code = prefs.getInt(ApplianceHelper.PREF_RICE_MODE, 2);
                    sendNotifyMessage(ApplianceHelper.RICE_START_NOTIFY, "[" + code + "]");
                    Toast.makeText(ctx, "已启动电饭煲：" + ApplianceHelper.riceModeLabel(code),
                            Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams aplp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 40f));
        aplp.topMargin = Theme.dp(ctx, 10f);
        leftCol.addView(actionPill.view, aplp);
        bodyRoot.addView(leftCol, lclp);

        LinearLayout rightCol = new LinearLayout(ctx);
        rightCol.forceHasOverlappingRendering(false);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        List<String> modeLabels = new ArrayList<>(ApplianceHelper.RICE_MODE_LABELS.length);
        for (String lbl : ApplianceHelper.RICE_MODE_LABELS) {
            modeLabels.add(lbl);
        }
        addSectionTitle(ctx, rightCol, "烹饪模式（点左下角开始烹饪）", 6f);
        final PillGridView[] gridRef = new PillGridView[1];
        PillGridView interactiveModeGrid = new PillGridView(
                ctx, modeLabels, 2, 38f, 8f, 8f, Theme.BADGE_PAUSED, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= ApplianceHelper.RICE_MODE_CODES.length) return;
                        int code = ApplianceHelper.RICE_MODE_CODES[index];
                        prefs.edit().putInt(ApplianceHelper.PREF_RICE_MODE, code).apply();
                        gridRef[0].setSelectedIndex(index);
                        applyCurrentState();
                        Toast.makeText(ctx, "已预设：" + ApplianceHelper.RICE_MODE_LABELS[index],
                                Toast.LENGTH_SHORT).show();
                    }
                });
        gridRef[0] = interactiveModeGrid;
        LinearLayout.LayoutParams mglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mglp.bottomMargin = Theme.dp(ctx, 12f);
        rightCol.addView(interactiveModeGrid, mglp);

        addSectionTitle(ctx, rightCol, "实时运行信息", 6f);
        LinearLayout row1 = makePillRow(ctx, 8f);
        final TextView stateVal = makeRiceInfoTile(ctx, row1, "工作状态", false);
        final TextView totalVal = makeRiceInfoTile(ctx, row1, "食谱总时长", true);
        rightCol.addView(row1);

        LinearLayout row2 = makePillRow(ctx, 0f);
        final TextView remainVal = makeRiceInfoTile(ctx, row2, "剩余 / 预约", false);
        final TextView extraVal = makeRiceInfoTile(ctx, row2, "保温 / 故障", true);
        rightCol.addView(row2);

        bodyRoot.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                boolean unavail = (st == null || st.isUnavailable());
                String status = (!unavail && st.state != null) ? st.state.trim() : "";
                String fault = st(ApplianceHelper.RICE_FAULT).trim();
                int totalMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_TOTAL));
                int leftMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_LEFT));
                int kwMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_KEEPWARM));
                int preMin = ApplianceHelper.durationMinutes(store.get(ApplianceHelper.RICE_PRE_LEFT));

                int armedCode = prefs.getInt(ApplianceHelper.PREF_RICE_MODE, 2);
                String armedLabel = ApplianceHelper.riceModeLabel(armedCode);
                int selIdx = 0;
                for (int i = 0; i < ApplianceHelper.RICE_MODE_CODES.length; i++) {
                    if (ApplianceHelper.RICE_MODE_CODES[i] == armedCode) {
                        selIdx = i;
                        break;
                    }
                }
                gridRef[0].setSelectedIndex(selIdx);

                boolean active = !unavail && ApplianceHelper.isRiceActive(status);
                float fillFrac = 0f;
                if ("烹饪中".equals(status) && leftMin > 0 && totalMin > 0) {
                    fillFrac = Math.max(0.08f, Math.min(1.0f, leftMin / (float) totalMin));
                } else if (active) {
                    fillFrac = 1.0f;
                }
                int capAccent = "预约中".equals(status) ? Theme.BADGE_APPLIANCE : Theme.BADGE_PAUSED;
                String primaryTxt;
                if (unavail) {
                    primaryTxt = "离线";
                } else if ("设备异常".equals(status)) {
                    primaryTxt = "异常";
                } else if ("烹饪中".equals(status)) {
                    primaryTxt = leftMin > 0 ? ApplianceHelper.formatRemainShort(leftMin) : "烹饪中";
                } else if ("预约中".equals(status)) {
                    primaryTxt = preMin > 0 ? ApplianceHelper.formatRemainShort(preMin) : "预约中";
                } else if ("保温中".equals(status)) {
                    primaryTxt = kwMin > 0 ? (kwMin + "m") : "保温中";
                } else if ("烹饪已完成".equals(status)) {
                    primaryTxt = "已完成";
                } else {
                    primaryTxt = "待机";
                }
                String secTxt = active ? status : ("预设 · " + armedLabel);
                statusCapsule.setStatus(fillFrac, capAccent, primaryTxt, secTxt);

                if (active) {
                    actionPill.view.setText("停止烹饪");
                    actionPill.setSelected(true, Theme.BADGE_PAUSED);
                } else {
                    actionPill.view.setText("开始烹饪");
                    actionPill.setSelected(false, Theme.BADGE_APPLIANCE);
                }

                stateVal.setText(unavail ? "离线" : (status.isEmpty() ? "--" : status));
                totalVal.setText(totalMin > 0 ? (totalMin + " 分钟") : "--");
                if ("烹饪中".equals(status) && leftMin > 0) {
                    remainVal.setText(leftMin + " 分钟");
                } else if ("预约中".equals(status) && preMin > 0) {
                    remainVal.setText(preMin + " 分钟");
                } else {
                    remainVal.setText("--");
                }
                if (!fault.isEmpty() && !"No Faults".equalsIgnoreCase(fault)
                        && !"unavailable".equalsIgnoreCase(fault) && !"unknown".equalsIgnoreCase(fault)) {
                    extraVal.setText(fault);
                    extraVal.setTextColor(Theme.ALERT_RED);
                } else if ("保温中".equals(status) && kwMin >= 0) {
                    extraVal.setText("已保温 " + kwMin + " 分钟");
                    extraVal.setTextColor(Theme.TEXT_PRIMARY);
                } else {
                    extraVal.setText("正常");
                    extraVal.setTextColor(Theme.BADGE_SECURITY);
                }
            }
        });
    }

    private static TextView makeRiceInfoTile(Context ctx, LinearLayout row, String label, boolean withLeftGap) {
        LinearLayout tile = new LinearLayout(ctx);
        tile.forceHasOverlappingRendering(false);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setBackground(new GlassDrawable(ctx, false, Theme.CARD_OFF, Theme.dpf(ctx, 14f)));
        tile.setPadding(Theme.dp(ctx, 12f), Theme.dp(ctx, 9f), Theme.dp(ctx, 12f), Theme.dp(ctx, 9f));

        TextView lblTv = new TextView(ctx);
        lblTv.setText(label);
        lblTv.setTextColor(Theme.TEXT_SECONDARY);
        lblTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.0f);
        lblTv.setTypeface(Fonts.medium(ctx));
        lblTv.setSingleLine(true);
        tile.addView(lblTv);

        TextView valTv = new TextView(ctx);
        valTv.setText("--");
        valTv.setTextColor(Theme.TEXT_PRIMARY);
        valTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        valTv.setTypeface(Fonts.bold(ctx));
        Fonts.numeric(valTv);
        valTv.setSingleLine(true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.topMargin = Theme.dp(ctx, 2f);
        tile.addView(valTv, vlp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (withLeftGap) lp.leftMargin = Theme.dp(ctx, 8f);
        row.addView(tile, lp);
        return valTv;
    }

    // ==================== 10. Roborock P20 Ultra Detail ====================

    private void buildVacuumDetail(final Context ctx, EntityState initSt) {
        companionEntityIds.add(ApplianceHelper.VAC_STATUS);
        companionEntityIds.add(ApplianceHelper.VAC_CLEANING);
        companionEntityIds.add(ApplianceHelper.VAC_CHARGING);
        companionEntityIds.add(ApplianceHelper.VAC_BATTERY);
        companionEntityIds.add(ApplianceHelper.VAC_PROGRESS);
        companionEntityIds.add(ApplianceHelper.VAC_AREA);
        companionEntityIds.add(ApplianceHelper.VAC_TIME);
        companionEntityIds.add(ApplianceHelper.VAC_ROOM);
        companionEntityIds.add(ApplianceHelper.VAC_ERROR);
        companionEntityIds.add(ApplianceHelper.VAC_DOCK_ERROR);
        companionEntityIds.add(ApplianceHelper.VAC_CLEAN_WATER);
        companionEntityIds.add(ApplianceHelper.VAC_DIRTY_WATER);
        companionEntityIds.add(ApplianceHelper.VAC_WATER_SHORTAGE);
        companionEntityIds.add(ApplianceHelper.VAC_CLEAN_MODE);
        companionEntityIds.add(ApplianceHelper.VAC_SW_WASH);
        companionEntityIds.add(ApplianceHelper.VAC_SW_DRY);
        companionEntityIds.add(ApplianceHelper.VAC_SW_EMPTY);
        companionEntityIds.add(ApplianceHelper.VAC_SW_DND);
        companionEntityIds.add(ApplianceHelper.VAC_FILTER_LEFT);
        companionEntityIds.add(ApplianceHelper.VAC_MAIN_BRUSH_LEFT);

        LinearLayout leftCol = new LinearLayout(ctx);
        leftCol.forceHasOverlappingRendering(false);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.rightMargin = Theme.dp(ctx, 16f);

        final ApplianceStatusCapsuleView statusCapsule = new ApplianceStatusCapsuleView(ctx, Theme.BADGE_APPLIANCE);
        leftCol.addView(statusCapsule, new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 206f)));

        final OptionPill actionPill = makeOptionPill(ctx, "开始清扫", Theme.BADGE_APPLIANCE, false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                EntityState cur = store.get(ApplianceHelper.VAC_ENTITY);
                String vacRaw = (cur != null && cur.state != null) ? cur.state.trim() : "";
                String vacStatus = st(ApplianceHelper.VAC_STATUS).trim();
                boolean cleaningFlag = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_CLEANING));
                boolean washOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_WASH));
                boolean emptyOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_EMPTY));
                boolean active = ApplianceHelper.isVacuumActive(vacRaw, vacStatus, cleaningFlag) || washOn || emptyOn;
                boolean paused = !active && ApplianceHelper.isVacuumPaused(vacRaw, vacStatus);
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                if (active && !paused) {
                    ws.callEntityService("vacuum", "pause", ApplianceHelper.VAC_ENTITY, null);
                    Toast.makeText(ctx, "已暂停石头 P20 Ultra", Toast.LENGTH_SHORT).show();
                } else {
                    ws.callEntityService("vacuum", "start", ApplianceHelper.VAC_ENTITY, null);
                    Toast.makeText(ctx, "已启动石头 P20 Ultra 清扫", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams aplp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 40f));
        aplp.topMargin = Theme.dp(ctx, 10f);
        leftCol.addView(actionPill.view, aplp);
        bodyRoot.addView(leftCol, lclp);

        LinearLayout rightCol = makeScrollableRightCol(ctx, 326);

        // 1) Quick Cleaning Routines
        List<String> routineLabels = new ArrayList<>(ApplianceHelper.VAC_ROUTINE_LABELS.length);
        for (String lbl : ApplianceHelper.VAC_ROUTINE_LABELS) routineLabels.add(lbl);
        addSectionTitle(ctx, rightCol, "快捷清扫任务", 4f);
        PillGridView routineGrid = new PillGridView(
                ctx, routineLabels, 3, 31f, 6f, 5f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= ApplianceHelper.VAC_ROUTINE_ENTITIES.length) return;
                        ws.callEntityService("button", "press", ApplianceHelper.VAC_ROUTINE_ENTITIES[index], null);
                        Toast.makeText(ctx, "已启动任务：" + ApplianceHelper.VAC_ROUTINE_LABELS[index],
                                Toast.LENGTH_SHORT).show();
                    }
                });
        LinearLayout.LayoutParams rglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rglp.bottomMargin = Theme.dp(ctx, 8f);
        rightCol.addView(routineGrid, rglp);

        // 2) Cleaning Mode
        List<String> modeLabels = new ArrayList<>(ApplianceHelper.VAC_CLEAN_MODE_LABELS.length);
        for (String lbl : ApplianceHelper.VAC_CLEAN_MODE_LABELS) modeLabels.add(lbl);
        addSectionTitle(ctx, rightCol, "清扫模式", 4f);
        final PillGridView[] modeGridRef = new PillGridView[1];
        PillGridView modeGrid = new PillGridView(
                ctx, modeLabels, 4, 31f, 6f, 5f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= ApplianceHelper.VAC_CLEAN_MODES.length) return;
                        modeGridRef[0].setSelectedIndex(index);
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        sendSelectOption(ApplianceHelper.VAC_CLEAN_MODE, ApplianceHelper.VAC_CLEAN_MODES[index]);
                        Toast.makeText(ctx, "清扫模式：" + ApplianceHelper.VAC_CLEAN_MODE_LABELS[index],
                                Toast.LENGTH_SHORT).show();
                    }
                });
        modeGridRef[0] = modeGrid;
        LinearLayout.LayoutParams mglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mglp.bottomMargin = Theme.dp(ctx, 8f);
        rightCol.addView(modeGrid, mglp);

        // 3) Fan Suction Level
        List<String> fanLabels = new ArrayList<>(ApplianceHelper.VAC_FAN_SPEED_LABELS.length);
        for (String lbl : ApplianceHelper.VAC_FAN_SPEED_LABELS) fanLabels.add(lbl);
        addSectionTitle(ctx, rightCol, "吸力档位", 4f);
        final PillGridView[] fanGridRef = new PillGridView[1];
        PillGridView fanGrid = new PillGridView(
                ctx, fanLabels, 3, 31f, 6f, 5f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= ApplianceHelper.VAC_FAN_SPEEDS.length) return;
                        fanGridRef[0].setSelectedIndex(index);
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        JSONObject extra = new JSONObject();
                        try {
                            extra.put("fan_speed", ApplianceHelper.VAC_FAN_SPEEDS[index]);
                        } catch (Exception ignored) {
                        }
                        ws.callEntityService("vacuum", "set_fan_speed", ApplianceHelper.VAC_ENTITY, extra);
                        Toast.makeText(ctx, "吸力档位：" + ApplianceHelper.VAC_FAN_SPEED_LABELS[index],
                                Toast.LENGTH_SHORT).show();
                    }
                });
        fanGridRef[0] = fanGrid;
        LinearLayout.LayoutParams fglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fglp.bottomMargin = Theme.dp(ctx, 8f);
        rightCol.addView(fanGrid, fglp);

        // 4) Dock & Do-Not-Disturb multi-toggle
        List<String> dockLabels = new ArrayList<>(ApplianceHelper.VAC_DOCK_SW_LABELS.length);
        for (String lbl : ApplianceHelper.VAC_DOCK_SW_LABELS) dockLabels.add(lbl);
        addSectionTitle(ctx, rightCol, "基站与勿扰", 4f);
        PillGridView dockGrid = new PillGridView(
                ctx, dockLabels, 4, 31f, 6f, 5f, Theme.BADGE_APPLIANCE, true,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= ApplianceHelper.VAC_DOCK_SW_ENTITIES.length) return;
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        ws.toggleEntity(ApplianceHelper.VAC_DOCK_SW_ENTITIES[index]);
                    }
                });
        LinearLayout.LayoutParams dglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dglp.bottomMargin = Theme.dp(ctx, 6f);
        rightCol.addView(dockGrid, dglp);

        final TextView infoTv = new TextView(ctx);
        infoTv.setTextColor(Theme.TEXT_SECONDARY);
        infoTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.2f);
        infoTv.setTypeface(Fonts.medium(ctx));
        Fonts.numeric(infoTv);
        infoTv.setSingleLine(true);
        infoTv.setEllipsize(TextUtils.TruncateAt.END);
        rightCol.addView(infoTv);

        final PillGridView modeRef = modeGrid;
        final PillGridView fanRef = fanGrid;
        final PillGridView dockRef = dockGrid;
        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                String vacRaw = (st != null && st.state != null) ? st.state.trim() : "";
                String vacStatus = st(ApplianceHelper.VAC_STATUS).trim();
                boolean unavail = (st == null || st.isUnavailable())
                        && (vacStatus.isEmpty() || "unavailable".equalsIgnoreCase(vacStatus));

                boolean cleaningFlag = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_CLEANING));
                boolean washOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_WASH));
                boolean dryOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_DRY));
                boolean emptyOn = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_SW_EMPTY));
                boolean cleanWaterIssue = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_CLEAN_WATER));
                boolean dirtyWaterIssue = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_DIRTY_WATER));
                boolean waterShortage = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_WATER_SHORTAGE));
                String vacErr = st(ApplianceHelper.VAC_ERROR).trim();
                String dockErr = st(ApplianceHelper.VAC_DOCK_ERROR).trim();
                boolean errFlag = ApplianceHelper.isVacuumError(vacRaw, vacStatus, vacErr, dockErr);

                int bat = numInt(ApplianceHelper.VAC_BATTERY);
                int progress = numInt(ApplianceHelper.VAC_PROGRESS);
                String room = st(ApplianceHelper.VAC_ROOM).trim();
                if ("unavailable".equalsIgnoreCase(room) || "unknown".equalsIgnoreCase(room)) room = "";
                int area = numInt(ApplianceHelper.VAC_AREA);

                boolean active = !unavail
                        && (ApplianceHelper.isVacuumActive(vacRaw, vacStatus, cleaningFlag) || washOn || emptyOn);
                boolean paused = !unavail && !active && ApplianceHelper.isVacuumPaused(vacRaw, vacStatus);

                float fillFrac;
                if (unavail) {
                    fillFrac = 0f;
                } else if (active || paused) {
                    fillFrac = (progress > 0 && progress <= 100) ? Math.max(0.08f, progress / 100f) : 1.0f;
                } else {
                    fillFrac = bat >= 0 ? Math.max(0.08f, Math.min(1.0f, bat / 100f)) : 0f;
                }

                int capAccent = (cleanWaterIssue || dirtyWaterIssue || waterShortage || errFlag) ? Theme.ALERT_RED
                        : ((paused || dryOn) ? Theme.BADGE_PAUSED : Theme.BADGE_APPLIANCE);
                String primaryTxt;
                if (unavail) {
                    primaryTxt = "离线";
                } else if (active || paused) {
                    primaryTxt = progress > 0 ? (progress + "%") : (bat >= 0 ? (bat + "%") : "--");
                } else {
                    primaryTxt = bat >= 0 ? (bat + "%") : "--";
                }

                String stLabel = ApplianceHelper.translateVacuumStatus(vacStatus, vacRaw);
                if ("--".equals(stLabel)) stLabel = "已回充";
                String secTxt;
                if (unavail) {
                    secTxt = "离线";
                } else if (active) {
                    secTxt = !room.isEmpty() ? (stLabel + " · " + room)
                            : (area > 0 ? (stLabel + " · " + area + "m²") : stLabel);
                } else if (dryOn) {
                    secTxt = "热风烘干";
                } else {
                    secTxt = stLabel;
                }
                statusCapsule.setStatus(fillFrac, capAccent, primaryTxt, secTxt);

                if (active && !paused) {
                    actionPill.view.setText("暂停清扫");
                    actionPill.setSelected(true, Theme.BADGE_PAUSED);
                } else {
                    actionPill.view.setText("开始清扫");
                    actionPill.setSelected(false, Theme.BADGE_APPLIANCE);
                }

                String curMode = st(ApplianceHelper.VAC_CLEAN_MODE).trim();
                int modeIdx = -1;
                for (int i = 0; i < ApplianceHelper.VAC_CLEAN_MODES.length; i++) {
                    if (ApplianceHelper.VAC_CLEAN_MODES[i].equalsIgnoreCase(curMode)) {
                        modeIdx = i;
                        break;
                    }
                }
                modeRef.setSelectedIndex(modeIdx);

                String curFan = st != null ? st.attributes.optString("fan_speed", "") : "";
                int fanIdx = -1;
                for (int i = 0; i < ApplianceHelper.VAC_FAN_SPEEDS.length; i++) {
                    if (ApplianceHelper.VAC_FAN_SPEEDS[i].equalsIgnoreCase(curFan)) {
                        fanIdx = i;
                        break;
                    }
                }
                fanRef.setSelectedIndex(fanIdx);

                boolean[] dockMask = new boolean[ApplianceHelper.VAC_DOCK_SW_ENTITIES.length];
                for (int i = 0; i < dockMask.length; i++) {
                    dockMask[i] = "on".equalsIgnoreCase(st(ApplianceHelper.VAC_DOCK_SW_ENTITIES[i]));
                }
                dockRef.setSelectedStates(dockMask);

                if (cleanWaterIssue || waterShortage) {
                    infoTv.setText("异常提醒：基站清水箱缺水");
                    infoTv.setTextColor(Theme.ALERT_RED);
                } else if (dirtyWaterIssue) {
                    infoTv.setText("异常提醒：基站脏水箱异常或已满");
                    infoTv.setTextColor(Theme.ALERT_RED);
                } else if (errFlag) {
                    infoTv.setText("故障提醒：" + (!vacErr.isEmpty() && !"none".equalsIgnoreCase(vacErr) ? vacErr : dockErr));
                    infoTv.setTextColor(Theme.ALERT_RED);
                } else {
                    int filterH = numInt(ApplianceHelper.VAC_FILTER_LEFT);
                    int brushH = numInt(ApplianceHelper.VAC_MAIN_BRUSH_LEFT);
                    StringBuilder sb = new StringBuilder();
                    if (filterH >= 0) sb.append("滤网余 ").append(filterH).append("h");
                    if (brushH >= 0) {
                        if (sb.length() > 0) sb.append(" · ");
                        sb.append("主刷余 ").append(brushH).append("h");
                    }
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append("水箱与基站正常");
                    infoTv.setText(sb.toString());
                    infoTv.setTextColor(Theme.TEXT_SECONDARY);
                }
            }
        });
    }

    // ==================== 11. Xiaomi Water Purifier S1 1200G Detail ====================

    private void buildWaterPurifierDetail(final Context ctx, EntityState initSt) {
        companionEntityIds.add(ApplianceHelper.WP_TDS_OUT);
        companionEntityIds.add(ApplianceHelper.WP_TEMP);
        companionEntityIds.add(ApplianceHelper.WP_PURE_OUT);
        companionEntityIds.add(ApplianceHelper.WP_FAULT);
        companionEntityIds.add(ApplianceHelper.WP_NO_OLD_MODE);
        companionEntityIds.add(ApplianceHelper.WP_SW_HOLIDAY);
        companionEntityIds.add(ApplianceHelper.WP_SW_ALARM);
        companionEntityIds.add(ApplianceHelper.WP_PPC_LIFE);
        companionEntityIds.add(ApplianceHelper.WP_PPC_DAYS);
        companionEntityIds.add(ApplianceHelper.WP_PPC_FLOW);
        companionEntityIds.add(ApplianceHelper.WP_RO_LIFE);
        companionEntityIds.add(ApplianceHelper.WP_RO_DAYS);
        companionEntityIds.add(ApplianceHelper.WP_RO_FLOW);

        LinearLayout leftCol = new LinearLayout(ctx);
        leftCol.forceHasOverlappingRendering(false);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.rightMargin = Theme.dp(ctx, 16f);

        final ApplianceStatusCapsuleView statusCapsule = new ApplianceStatusCapsuleView(ctx, Theme.BADGE_APPLIANCE);
        leftCol.addView(statusCapsule, new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 210f)));

        final OptionPill actionPill = makeOptionPill(ctx, "提示音：关", Theme.BADGE_APPLIANCE, false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                String status = st(ApplianceHelper.WP_STATUS).trim();
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                if (ApplianceHelper.isWaterPurifierProducing(status)) {
                    ws.callEntityService("button", "press", ApplianceHelper.WP_BTN_STOP, null);
                    Toast.makeText(ctx, "已发送停止制水指令", Toast.LENGTH_SHORT).show();
                } else {
                    ws.toggleEntity(ApplianceHelper.WP_SW_ALARM);
                    Toast.makeText(ctx, "已切换净水器提示音", Toast.LENGTH_SHORT).show();
                }
            }
        });
        LinearLayout.LayoutParams aplp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 40f));
        aplp.topMargin = Theme.dp(ctx, 10f);
        leftCol.addView(actionPill.view, aplp);
        bodyRoot.addView(leftCol, lclp);

        LinearLayout rightCol = new LinearLayout(ctx);
        rightCol.forceHasOverlappingRendering(false);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        List<String> modeLabels = new ArrayList<>(ApplianceHelper.WP_MODES.length);
        for (String m : ApplianceHelper.WP_MODES) modeLabels.add(m);
        addSectionTitle(ctx, rightCol, "无陈水模式", 6f);
        final PillGridView[] modeGridRef = new PillGridView[1];
        PillGridView modeGrid = new PillGridView(
                ctx, modeLabels, 3, 38f, 8f, 8f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= ApplianceHelper.WP_MODES.length) return;
                        String target = ApplianceHelper.WP_MODES[index];
                        modeGridRef[0].setSelectedIndex(index);
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        sendSelectOption(ApplianceHelper.WP_NO_OLD_MODE, target);
                        Toast.makeText(ctx, "无陈水模式：" + target, Toast.LENGTH_SHORT).show();
                    }
                });
        modeGridRef[0] = modeGrid;
        LinearLayout.LayoutParams mglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mglp.bottomMargin = Theme.dp(ctx, 12f);
        rightCol.addView(modeGrid, mglp);

        addSectionTitle(ctx, rightCol, "滤芯寿命与实时水质", 6f);
        LinearLayout row1 = makePillRow(ctx, 8f);
        final TextView ppcVal = makeRiceInfoTile(ctx, row1, "PPC 复合滤芯", false);
        final TextView roVal = makeRiceInfoTile(ctx, row1, "RO 反渗透滤芯", true);
        rightCol.addView(row1);

        LinearLayout row2 = makePillRow(ctx, 0f);
        final TextView waterVal = makeRiceInfoTile(ctx, row2, "实时水质 / 水温", false);
        final TextView outHolidayVal = makeRiceInfoTile(ctx, row2, "本次制水 / 假期", true);
        rightCol.addView(row2);

        bodyRoot.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final PillGridView modeRef = modeGrid;
        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                boolean unavail = (st == null || st.isUnavailable());
                String status = (!unavail && st.state != null) ? st.state.trim() : "";
                String tds = st(ApplianceHelper.WP_TDS_OUT).trim();
                String temp = st(ApplianceHelper.WP_TEMP).trim();
                String pureOut = st(ApplianceHelper.WP_PURE_OUT).trim();
                String fault = st(ApplianceHelper.WP_FAULT).trim();
                String curMode = st(ApplianceHelper.WP_NO_OLD_MODE).trim();
                boolean holiday = "on".equalsIgnoreCase(st(ApplianceHelper.WP_SW_HOLIDAY));
                boolean alarmOn = "on".equalsIgnoreCase(st(ApplianceHelper.WP_SW_ALARM));

                int ppcLife = numInt(ApplianceHelper.WP_PPC_LIFE);
                int ppcDays = numInt(ApplianceHelper.WP_PPC_DAYS);
                int roLife = numInt(ApplianceHelper.WP_RO_LIFE);
                int roDays = numInt(ApplianceHelper.WP_RO_DAYS);
                int minLife = (ppcLife >= 0 && roLife >= 0) ? Math.min(ppcLife, roLife) : Math.max(ppcLife, roLife);

                boolean hasFault = !fault.isEmpty() && !"0".equals(fault)
                        && !"unavailable".equalsIgnoreCase(fault) && !"unknown".equalsIgnoreCase(fault);
                boolean producing = !unavail && ApplianceHelper.isWaterPurifierProducing(status);

                float fillFrac = unavail ? 0f
                        : (producing ? 1.0f : (minLife >= 0 ? Math.max(0.08f, Math.min(1.0f, minLife / 100f)) : 0f));
                int capAccent = hasFault ? Theme.ALERT_RED
                        : (holiday && !producing ? Theme.BADGE_PAUSED : Theme.BADGE_APPLIANCE);
                String primaryTxt = unavail ? "离线"
                        : ((!tds.isEmpty() && !"unavailable".equalsIgnoreCase(tds)) ? ("TDS " + tds) : "--");
                String secTxt;
                if (unavail) {
                    secTxt = "离线";
                } else {
                    String head = status.isEmpty() ? "待机中" : status;
                    secTxt = (!temp.isEmpty() && !"unavailable".equalsIgnoreCase(temp))
                            ? (head + " · " + temp + "°C") : head;
                }
                statusCapsule.setStatus(fillFrac, capAccent, primaryTxt, secTxt);

                if (producing) {
                    actionPill.view.setText("停止制水");
                    actionPill.setSelected(true, Theme.BADGE_PAUSED);
                } else {
                    actionPill.view.setText(alarmOn ? "提示音：开" : "提示音：关");
                    actionPill.setSelected(alarmOn, Theme.BADGE_APPLIANCE);
                }

                int modeIdx = -1;
                for (int i = 0; i < ApplianceHelper.WP_MODES.length; i++) {
                    if (ApplianceHelper.WP_MODES[i].equals(curMode)) {
                        modeIdx = i;
                        break;
                    }
                }
                modeRef.setSelectedIndex(modeIdx);

                if (ppcLife >= 0) {
                    ppcVal.setText(ppcDays >= 0 ? (ppcLife + "% · 剩 " + ppcDays + " 天") : (ppcLife + "%"));
                    ppcVal.setTextColor(ppcLife <= 15 ? Theme.BADGE_PAUSED : Theme.TEXT_PRIMARY);
                } else {
                    ppcVal.setText("--");
                    ppcVal.setTextColor(Theme.TEXT_PRIMARY);
                }

                if (roLife >= 0) {
                    roVal.setText(roDays >= 0 ? (roLife + "% · 剩 " + roDays + " 天") : (roLife + "%"));
                    roVal.setTextColor(roLife <= 15 ? Theme.BADGE_PAUSED : Theme.TEXT_PRIMARY);
                } else {
                    roVal.setText("--");
                    roVal.setTextColor(Theme.TEXT_PRIMARY);
                }

                String tdsTxt = (!tds.isEmpty() && !"unavailable".equalsIgnoreCase(tds)) ? ("TDS " + tds) : "--";
                String tempTxt = (!temp.isEmpty() && !"unavailable".equalsIgnoreCase(temp)) ? (temp + "°C") : "--";
                waterVal.setText(tdsTxt + " · " + tempTxt);

                String outTxt = (!pureOut.isEmpty() && !"unavailable".equalsIgnoreCase(pureOut)) ? (pureOut + " mL") : "--";
                outHolidayVal.setText(outTxt + " · " + (holiday ? "假期开" : "假期关"));
            }
        });
    }

    // ==================== 12. Xiaomi Smart Range Hood P1 Detail ====================

    private void buildRangeHoodDetail(final Context ctx, EntityState initSt) {
        companionEntityIds.add(ApplianceHelper.HOOD_POWER);
        companionEntityIds.add(ApplianceHelper.HOOD_LIGHT);
        companionEntityIds.add(ApplianceHelper.HOOD_PM25);
        companionEntityIds.add(ApplianceHelper.HOOD_DELAY_SW);
        companionEntityIds.add(ApplianceHelper.HOOD_DELAY_MIN);
        companionEntityIds.add(ApplianceHelper.HOOD_DELAY_LEFT);
        companionEntityIds.add(ApplianceHelper.HOOD_TIMER_SW);
        companionEntityIds.add(ApplianceHelper.HOOD_TIMER_MIN);
        companionEntityIds.add(ApplianceHelper.HOOD_DRY_STATUS);
        companionEntityIds.add(ApplianceHelper.HOOD_DRY_LEFT);
        companionEntityIds.add(ApplianceHelper.HOOD_DRY_GUIDE);
        companionEntityIds.add(ApplianceHelper.HOOD_GESTURE_SW);
        companionEntityIds.add(ApplianceHelper.HOOD_FAULT);

        LinearLayout leftCol = new LinearLayout(ctx);
        leftCol.forceHasOverlappingRendering(false);
        leftCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lclp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), ViewGroup.LayoutParams.WRAP_CONTENT);
        lclp.rightMargin = Theme.dp(ctx, 16f);

        final ApplianceStatusCapsuleView statusCapsule = new ApplianceStatusCapsuleView(ctx, Theme.BADGE_APPLIANCE);
        leftCol.addView(statusCapsule, new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 210f)));

        final OptionPill lightPill = makeOptionPill(ctx, "照明：关", Theme.BADGE_LIGHT, false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean lightOn = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_LIGHT));
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.callEntityService("light", lightOn ? "turn_off" : "turn_on", ApplianceHelper.HOOD_LIGHT, null);
                Toast.makeText(ctx, lightOn ? "已关闭净烟机照明" : "已开启净烟机照明", Toast.LENGTH_SHORT).show();
                resetAutoDismissTimer();
            }
        });
        LinearLayout.LayoutParams lplp = new LinearLayout.LayoutParams(
                Theme.dp(ctx, 118f), Theme.dp(ctx, 40f));
        lplp.topMargin = Theme.dp(ctx, 10f);
        leftCol.addView(lightPill.view, lplp);
        bodyRoot.addView(leftCol, lclp);

        LinearLayout rightCol = new LinearLayout(ctx);
        rightCol.forceHasOverlappingRendering(false);
        rightCol.setOrientation(LinearLayout.VERTICAL);

        List<String> speedLabels = new ArrayList<>(ApplianceHelper.HOOD_SPEED_LABELS.length);
        for (String lbl : ApplianceHelper.HOOD_SPEED_LABELS) speedLabels.add(lbl);
        addSectionTitle(ctx, rightCol, "风速档位", 6f);
        final PillGridView[] speedGridRef = new PillGridView[1];
        PillGridView speedGrid = new PillGridView(
                ctx, speedLabels, 4, 38f, 8f, 8f, Theme.BADGE_APPLIANCE, false,
                new PillGridView.OnPillClickListener() {
                    @Override
                    public void onPillClick(int index) {
                        if (index < 0 || index >= ApplianceHelper.HOOD_SPEED_PCTS.length) return;
                        int targetPct = ApplianceHelper.HOOD_SPEED_PCTS[index];
                        speedGridRef[0].setSelectedIndex(index);
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        JSONObject extra = new JSONObject();
                        try {
                            extra.put("percentage", targetPct);
                        } catch (Exception ignored) {
                        }
                        ws.callEntityService("fan", "turn_on", ApplianceHelper.HOOD_FAN, extra);
                        Toast.makeText(ctx, "净烟机风速：" + ApplianceHelper.HOOD_SPEED_LABELS[index], Toast.LENGTH_SHORT).show();
                        resetAutoDismissTimer();
                    }
                });
        speedGridRef[0] = speedGrid;
        LinearLayout.LayoutParams sglp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sglp.bottomMargin = Theme.dp(ctx, 10f);
        rightCol.addView(speedGrid, sglp);

        addSectionTitle(ctx, rightCol, "快捷功能", 6f);
        LinearLayout ctrlRow1 = makePillRow(ctx, 8f);
        final OptionPill delayPill = makeOptionPill(ctx, "延时关机", Theme.BADGE_APPLIANCE, false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean cur = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_DELAY_SW));
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.toggleEntity(ApplianceHelper.HOOD_DELAY_SW);
                Toast.makeText(ctx, cur ? "已关闭关机延时" : "已开启关机延时", Toast.LENGTH_SHORT).show();
                resetAutoDismissTimer();
            }
        });
        final OptionPill gesturePill = makeOptionPill(ctx, "手势感应", Theme.BADGE_APPLIANCE, true, new OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean cur = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_GESTURE_SW));
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.toggleEntity(ApplianceHelper.HOOD_GESTURE_SW);
                Toast.makeText(ctx, cur ? "已关闭手势感应" : "已开启手势感应", Toast.LENGTH_SHORT).show();
                resetAutoDismissTimer();
            }
        });
        ctrlRow1.addView(delayPill.view, makeWeightLp(ctx, 40f, 0f));
        ctrlRow1.addView(gesturePill.view, makeWeightLp(ctx, 40f, 8f));
        rightCol.addView(ctrlRow1);

        LinearLayout ctrlRow2 = makePillRow(ctx, 10f);
        final OptionPill timerPill = makeOptionPill(ctx, "定时关机", Theme.BADGE_APPLIANCE, false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean cur = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_TIMER_SW));
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                ws.toggleEntity(ApplianceHelper.HOOD_TIMER_SW);
                Toast.makeText(ctx, cur ? "已取消定时关机" : "已开启定时关机", Toast.LENGTH_SHORT).show();
                resetAutoDismissTimer();
            }
        });
        final OptionPill dryPill = makeOptionPill(ctx, "智能干洗", Theme.BADGE_APPLIANCE, true, new OnClickListener() {
            @Override
            public void onClick(View v) {
                String drySt = st(ApplianceHelper.HOOD_DRY_STATUS).trim();
                boolean dryActive = ApplianceHelper.isHoodDryCleaningActive(drySt);
                optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                if (dryActive) {
                    ws.callEntityService("button", "press", ApplianceHelper.HOOD_DRY_STOP, null);
                    Toast.makeText(ctx, "已发送停止智能干洗", Toast.LENGTH_SHORT).show();
                } else {
                    ws.callEntityService("button", "press", ApplianceHelper.HOOD_DRY_START, null);
                    Toast.makeText(ctx, "已启动智能干洗", Toast.LENGTH_SHORT).show();
                }
                resetAutoDismissTimer();
            }
        });
        ctrlRow2.addView(timerPill.view, makeWeightLp(ctx, 40f, 0f));
        ctrlRow2.addView(dryPill.view, makeWeightLp(ctx, 40f, 8f));
        rightCol.addView(ctrlRow2);

        addSectionTitle(ctx, rightCol, "环境与状态", 6f);
        LinearLayout infoRow = makePillRow(ctx, 0f);
        final TextView pmVal = makeRiceInfoTile(ctx, infoRow, "厨房 PM2.5", false);
        final TextView runVal = makeRiceInfoTile(ctx, infoRow, "运行与干洗", true);
        rightCol.addView(infoRow);

        bodyRoot.addView(rightCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final PillGridView speedRef = speedGrid;
        binders.add(new StateBinder() {
            @Override
            public void refresh(EntityState st) {
                boolean unavail = (st == null || st.isUnavailable());
                boolean fanOn = !unavail && st.isOn();
                int pct = (!unavail && st.attributes != null) ? st.attributes.optInt("percentage", 0) : 0;
                boolean lightOn = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_LIGHT));
                int pm = numInt(ApplianceHelper.HOOD_PM25);
                boolean delayOn = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_DELAY_SW));
                int delayMin = numInt(ApplianceHelper.HOOD_DELAY_MIN);
                int delayLeft = numInt(ApplianceHelper.HOOD_DELAY_LEFT);
                boolean timerOn = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_TIMER_SW));
                int timerMin = numInt(ApplianceHelper.HOOD_TIMER_MIN);
                boolean gestureOn = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_GESTURE_SW));
                String drySt = st(ApplianceHelper.HOOD_DRY_STATUS).trim();
                if ("unavailable".equalsIgnoreCase(drySt) || "unknown".equalsIgnoreCase(drySt)) drySt = "";
                int dryLeft = numInt(ApplianceHelper.HOOD_DRY_LEFT);
                boolean dryGuide = "on".equalsIgnoreCase(st(ApplianceHelper.HOOD_DRY_GUIDE));
                boolean dryActive = !unavail && ApplianceHelper.isHoodDryCleaningActive(drySt);
                String fault = st(ApplianceHelper.HOOD_FAULT).trim();
                boolean hasFault = ApplianceHelper.isHoodFault(fault);

                float fillFrac = unavail ? 0f
                        : (hasFault ? 1.0f
                        : (dryActive ? 0.65f
                        : (fanOn ? (pct > 0 ? Math.max(0.25f, Math.min(1.0f, pct / 100f)) : 0.5f) : 0f)));
                int capAccent = hasFault ? Theme.ALERT_RED
                        : ((dryActive || (fanOn && delayLeft > 0)) ? Theme.BADGE_PAUSED : Theme.BADGE_APPLIANCE);
                String primaryTxt;
                String secTxt;
                if (unavail) {
                    primaryTxt = "离线";
                    secTxt = "离线";
                } else if (hasFault) {
                    primaryTxt = "异常";
                    secTxt = "故障代码 " + fault;
                } else if (dryActive) {
                    primaryTxt = "干洗中";
                    secTxt = dryLeft > 0 ? ("剩 " + ApplianceHelper.formatHoodSecShort(dryLeft)) : "智能干洗中";
                } else if (fanOn) {
                    String sp = ApplianceHelper.hoodSpeedLabel(pct);
                    primaryTxt = sp.isEmpty() ? (pct + "%") : sp;
                    if (delayLeft > 0) {
                        secTxt = "延时 " + ApplianceHelper.formatHoodSecShort(delayLeft);
                    } else {
                        secTxt = pm >= 0 ? ("PM2.5 " + pm + " µg/m³") : (pct + "% 风速");
                    }
                } else {
                    primaryTxt = pm >= 0 ? ("PM " + pm) : "待机";
                    secTxt = lightOn ? "照明已开启" : (pm >= 0 ? "厨房 PM2.5" : "待机中");
                }
                statusCapsule.setStatus(fillFrac, capAccent, primaryTxt, secTxt);

                lightPill.view.setText(lightOn ? "照明：开" : "照明：关");
                lightPill.setSelected(lightOn, Theme.BADGE_LIGHT);

                speedRef.setSelectedIndex(fanOn ? ApplianceHelper.hoodSpeedIndex(pct) : -1);

                delayPill.view.setText(delayMin > 0 ? ("延时关机 · " + delayMin + "分") : "延时关机");
                delayPill.setSelected(delayOn, Theme.BADGE_APPLIANCE);

                gesturePill.view.setText(gestureOn ? "手势感应：开" : "手势感应：关");
                gesturePill.setSelected(gestureOn, Theme.BADGE_APPLIANCE);

                timerPill.view.setText(timerMin > 0 ? ("定时关机 · " + timerMin + "分") : "定时关机");
                timerPill.setSelected(timerOn, Theme.BADGE_APPLIANCE);

                if (dryActive) {
                    dryPill.view.setText(dryLeft > 0 ? ("停止干洗 " + ApplianceHelper.formatHoodSecShort(dryLeft)) : "停止干洗");
                    dryPill.setSelected(true, Theme.BADGE_PAUSED);
                } else if (dryGuide) {
                    dryPill.view.setText("建议干洗");
                    dryPill.setSelected(true, Theme.BADGE_PAUSED);
                } else {
                    dryPill.view.setText("智能干洗");
                    dryPill.setSelected(false, Theme.BADGE_APPLIANCE);
                }

                if (pm >= 0) {
                    String aqiWord = pm <= 35 ? "优" : (pm <= 75 ? "良" : (pm <= 115 ? "轻度" : "偏高"));
                    pmVal.setText(pm + " µg/m³ · " + aqiWord);
                    pmVal.setTextColor(pm > 115 ? Theme.BADGE_PAUSED : Theme.TEXT_PRIMARY);
                } else {
                    pmVal.setText("--");
                    pmVal.setTextColor(Theme.TEXT_PRIMARY);
                }

                if (hasFault) {
                    runVal.setText("故障代码 " + fault);
                    runVal.setTextColor(Theme.ALERT_RED);
                } else if (dryActive) {
                    runVal.setText(dryLeft > 0 ? ("干洗剩 " + ApplianceHelper.formatHoodSecShort(dryLeft)) : "智能干洗中");
                    runVal.setTextColor(Theme.BADGE_PAUSED);
                } else if (delayLeft > 0) {
                    runVal.setText("延时剩 " + ApplianceHelper.formatHoodSecShort(delayLeft));
                    runVal.setTextColor(Theme.BADGE_PAUSED);
                } else {
                    String dryWord = drySt.isEmpty() ? "未开启" : drySt;
                    runVal.setText("干洗" + dryWord + " · 照明" + (lightOn ? "开" : "关"));
                    runVal.setTextColor(Theme.TEXT_PRIMARY);
                }
            }
        });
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

    private void sendNumberValue(String numberEntity, int value) {
        if (numberEntity == null || numberEntity.isEmpty()) return;
        try {
            JSONObject extra = new JSONObject();
            extra.put("value", value);
            ws.callEntityService("number", "set_value", numberEntity, extra);
        } catch (Exception ignored) {
        }
    }

    private static String formatTempIntText(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty() || "unavailable".equalsIgnoreCase(s) || "unknown".equalsIgnoreCase(s)) return "";
        try {
            return Math.round(Double.parseDouble(s)) + "°";
        } catch (NumberFormatException e) {
            return s + "°";
        }
    }

    private LinearLayout makeScrollableRightCol(Context ctx, final int maxHeightDp) {
        final int maxHeightPx = Theme.dp(ctx, maxHeightDp);
        ScrollView sv = new ScrollView(ctx) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int capped = MeasureSpec.makeMeasureSpec(maxHeightPx, MeasureSpec.AT_MOST);
                super.onMeasure(widthMeasureSpec, capped);
            }
        };
        sv.forceHasOverlappingRendering(false);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(OVER_SCROLL_NEVER);

        LinearLayout rightCol = new LinearLayout(ctx);
        rightCol.forceHasOverlappingRendering(false);
        rightCol.setOrientation(LinearLayout.VERTICAL);
        sv.addView(rightCol, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        bodyRoot.addView(sv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return rightCol;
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

    private void appendCompanionSubButtons(Context ctx, LinearLayout rightCol) {
        JSONArray subs = currentCardCfg != null ? currentCardCfg.optJSONArray("sub_button") : null;
        if (subs == null || subs.length() == 0) return;
        LinearLayout row = new LinearLayout(ctx);
        row.forceHasOverlappingRendering(false);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int count = 0;
        for (int i = 0; i < subs.length(); i++) {
            JSONObject sb = subs.optJSONObject(i);
            if (sb == null) continue;
            String eid = sb.optString("entity", "");
            if (!eid.isEmpty()) companionEntityIds.add(eid);
            SubButtonPillView pill = new SubButtonPillView(ctx, sb, currentEntityId, store, ws, false);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (count > 0) plp.leftMargin = Theme.dp(ctx, 8f);
            row.addView(pill, plp);
            count++;
        }
        if (count > 0) {
            addSectionTitle(ctx, rightCol, "附加功能", 6f);
            rightCol.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    // ==================== Companion Sub-Entity Helpers ====================

    private String findSubEntityByPrefix(String prefix) {
        JSONArray subs = currentCardCfg != null ? currentCardCfg.optJSONArray("sub_button") : null;
        if (subs == null) return "";
        for (int i = 0; i < subs.length(); i++) {
            JSONObject sb = subs.optJSONObject(i);
            if (sb == null) continue;
            String eid = sb.optString("entity", "");
            if (eid.startsWith(prefix)) return eid;
        }
        return "";
    }

    private static final class AdaptiveLightingBinding {
        final String switchEntityId;
        final String adaptColorSwitchId;
        final List<String> matchedLights;

        AdaptiveLightingBinding(String switchEntityId, String adaptColorSwitchId, List<String> matchedLights) {
            this.switchEntityId = switchEntityId;
            this.adaptColorSwitchId = adaptColorSwitchId;
            this.matchedLights = matchedLights;
        }
    }

    private AdaptiveLightingBinding findAdaptiveLightingBinding(String lightEntityId) {
        if (lightEntityId == null || !lightEntityId.startsWith("light.")) return null;
        Set<String> candidates = new HashSet<>();
        List<String> candidateOrder = new ArrayList<>();
        candidates.add(lightEntityId.toLowerCase(Locale.US));
        candidateOrder.add(lightEntityId);

        EntityState lightSt = store.get(lightEntityId);
        if (lightSt != null) {
            JSONArray members = lightSt.attributes.optJSONArray("entity_id");
            if (members != null) {
                for (int i = 0; i < members.length(); i++) {
                    String m = members.optString(i, "");
                    if (!m.isEmpty() && candidates.add(m.toLowerCase(Locale.US))) {
                        candidateOrder.add(m);
                    }
                }
            }
        }

        for (EntityState st : store.allStates()) {
            String eid = st.entityId;
            if (eid == null || !eid.startsWith("switch.adaptive_lighting_")) continue;
            if (eid.startsWith("switch.adaptive_lighting_adapt_brightness_")
                    || eid.startsWith("switch.adaptive_lighting_adapt_color_")
                    || eid.startsWith("switch.adaptive_lighting_sleep_mode_")
                    || eid.endsWith("_adapt_brightness")
                    || eid.endsWith("_adapt_color")
                    || eid.endsWith("_sleep_mode")) {
                continue;
            }
            JSONObject cfg = st.attributes.optJSONObject("configuration");
            JSONArray lightsArr = (cfg != null) ? cfg.optJSONArray("lights") : null;
            if (lightsArr == null) lightsArr = st.attributes.optJSONArray("lights");
            if (lightsArr == null) continue;

            Set<String> configured = new HashSet<>();
            for (int i = 0; i < lightsArr.length(); i++) {
                String le = lightsArr.optString(i, "");
                if (!le.isEmpty()) configured.add(le.toLowerCase(Locale.US));
            }
            List<String> matched = new ArrayList<>();
            for (String cand : candidateOrder) {
                if (configured.contains(cand.toLowerCase(Locale.US))) {
                    matched.add(cand);
                }
            }
            if (!matched.isEmpty()) {
                String suffix = eid.substring("switch.adaptive_lighting_".length());
                String colorSw = "switch.adaptive_lighting_" + suffix + "_adapt_color";
                if (store.get(colorSw) == null) {
                    String legacyColorSw = "switch.adaptive_lighting_adapt_color_" + suffix;
                    colorSw = store.get(legacyColorSw) != null ? legacyColorSw : null;
                }
                return new AdaptiveLightingBinding(eid, colorSw, matched);
            }
        }
        return null;
    }

    private boolean isAdaptiveLightingActive(AdaptiveLightingBinding al, EntityState lightSt) {
        if (al == null || lightSt == null || lightSt.isUnavailable() || !lightSt.isOn()) {
            return false;
        }
        String colorMode = lightSt.attributes.optString("color_mode", "").toLowerCase(Locale.US);
        if ("rgb".equals(colorMode) || "hs".equals(colorMode) || "xy".equals(colorMode)
                || "rgbw".equals(colorMode) || "rgbww".equals(colorMode)) {
            return false;
        }
        EntityState sw = store.get(al.switchEntityId);
        if (sw == null || sw.isUnavailable() || !sw.isOn()) {
            return false;
        }
        if (al.adaptColorSwitchId != null) {
            EntityState colSw = store.get(al.adaptColorSwitchId);
            if (colSw != null && !colSw.isUnavailable() && !colSw.isOn()) {
                return false;
            }
        }
        JSONArray manualArr = sw.attributes.optJSONArray("manual_control");
        if (manualArr != null) {
            Set<String> manualSet = new HashSet<>();
            for (int i = 0; i < manualArr.length(); i++) {
                String me = manualArr.optString(i, "");
                if (!me.isEmpty()) manualSet.add(me.toLowerCase(Locale.US));
            }
            for (String m : al.matchedLights) {
                if (manualSet.contains(m.toLowerCase(Locale.US))) {
                    return false;
                }
            }
        }
        return true;
    }

    private void setAdaptiveManualControl(AdaptiveLightingBinding al, boolean manualControl) {
        if (al == null) return;
        JSONObject data = new JSONObject();
        try {
            data.put("entity_id", al.switchEntityId);
            data.put("lights", new JSONArray(al.matchedLights));
            data.put("manual_control", manualControl);
        } catch (Exception ignored) {
        }
        ws.callService("adaptive_lighting", "set_manual_control", data, null);
    }

    private void activateAdaptiveLighting(AdaptiveLightingBinding al) {
        if (al == null) return;
        EntityState sw = store.get(al.switchEntityId);
        if (sw != null && !sw.isOn()) {
            ws.callEntityService("switch", "turn_on", al.switchEntityId, null);
        }
        if (al.adaptColorSwitchId != null) {
            EntityState colSw = store.get(al.adaptColorSwitchId);
            if (colSw != null && !colSw.isOn()) {
                ws.callEntityService("switch", "turn_on", al.adaptColorSwitchId, null);
            }
        }
        setAdaptiveManualControl(al, false);
        JSONObject applyData = new JSONObject();
        try {
            applyData.put("entity_id", al.switchEntityId);
            applyData.put("lights", new JSONArray(al.matchedLights));
            applyData.put("adapt_color", true);
            applyData.put("adapt_brightness", false);
            applyData.put("turn_on_lights", true);
        } catch (Exception ignored) {
        }
        ws.callService("adaptive_lighting", "apply", applyData, null);
    }

    private String resolveXiaomiAcPrefix(String entityId) {
        if (entityId != null && entityId.startsWith("climate.xiaomi_cn_")) {
            String prefix = entityId.substring("climate.".length());
            if (store != null && (store.get("switch." + prefix + "_eco_p_2_7") != null
                    || store.get("switch." + prefix + "_sleep_mode_p_2_11") != null)) {
                return prefix;
            }
        }
        return null;
    }

    private void addXiaomiAcFeatureSwitches(Context ctx, LinearLayout rightCol, String prefix) {
        companionEntityIds.add("sensor." + prefix + "_power_consumption_p_20_1");

        final boolean isLivingPro = store != null && store.get("select." + prefix + "_wind_direction_p_3_11") != null;
        final String windEid = isLivingPro
                ? ("select." + prefix + "_wind_direction_p_3_11")
                : ("switch." + prefix + "_soft_wind_p_2_12");
        final String ecoEid = "switch." + prefix + "_eco_p_2_7";
        final String heaterEid = "switch." + prefix + "_heater_p_2_9";
        final String dryerEid = "switch." + prefix + "_dryer_p_2_10";
        final String sleepEid = "switch." + prefix + "_sleep_mode_p_2_11";

        final String[] eids = {windEid, ecoEid, heaterEid, dryerEid, sleepEid};
        final String[] labels = {
                isLivingPro ? "防直吹" : "柔风模式",
                "ECO 节能",
                "电辅热",
                "干燥防霉",
                "睡眠模式"
        };
        final int[] colors = {
                Theme.BADGE_CLIMATE,
                Theme.BADGE_SECURITY,
                Theme.BADGE_HEAT,
                Theme.BADGE_APPLIANCE,
                Theme.BADGE_APPLIANCE
        };

        final List<OptionPill> featurePills = new ArrayList<>();
        final List<String> activeEids = new ArrayList<>();
        final List<Integer> activeColors = new ArrayList<>();

        addSectionTitle(ctx, rightCol, "特色功能", 4f);
        LinearLayout row1 = makePillRow(ctx, 6f);
        LinearLayout row2 = makePillRow(ctx, 0f);
        for (int i = 0; i < eids.length; i++) {
            final String eid = eids[i];
            if (store.get(eid) == null) continue;
            companionEntityIds.add(eid);
            final boolean isSelectWind = isLivingPro && i == 0;
            final LinearLayout targetRow = featurePills.size() < 3 ? row1 : row2;
            boolean marginLeft = (targetRow == row1) ? (featurePills.size() > 0) : (featurePills.size() > 3);
            OptionPill p = makeOptionPill(ctx, labels[i], colors[i], marginLeft, new OnClickListener() {
                @Override
                public void onClick(View v) {
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    if (isSelectWind) {
                        EntityState cur = store.get(eid);
                        boolean active = cur != null && "防直吹".equals(cur.state);
                        sendSelectOption(eid, active ? "关" : "防直吹");
                    } else {
                        ws.toggleEntity(eid);
                    }
                }
            });
            targetRow.addView(p.view, makeWeightLp(ctx, 33f, marginLeft ? 7f : 0f));
            featurePills.add(p);
            activeEids.add(eid);
            activeColors.add(colors[i]);
        }
        if (row1.getChildCount() > 0) rightCol.addView(row1);
        if (row2.getChildCount() > 0) rightCol.addView(row2);

        if (!featurePills.isEmpty()) {
            binders.add(new StateBinder() {
                @Override
                public void refresh(EntityState st) {
                    for (int i = 0; i < activeEids.size(); i++) {
                        String eid = activeEids.get(i);
                        EntityState cs = store.get(eid);
                        boolean active = false;
                        if (cs != null && !cs.isUnavailable()) {
                            active = eid.startsWith("select.") ? "防直吹".equals(cs.state) : cs.isOn();
                        }
                        featurePills.get(i).setSelected(active, activeColors.get(i));
                    }
                }
            });
        }
    }

    private void addCompanionSwitches(Context ctx, LinearLayout rightCol) {
        JSONArray subs = currentCardCfg != null ? currentCardCfg.optJSONArray("sub_button") : null;
        if (subs == null) return;
        final List<String> eids = new ArrayList<>();
        final List<OptionPill> pills = new ArrayList<>();
        LinearLayout row = null;
        for (int i = 0; i < subs.length(); i++) {
            JSONObject sb = subs.optJSONObject(i);
            if (sb == null) continue;
            final String eid = sb.optString("entity", "");
            if (eid.isEmpty() || !eid.startsWith("switch.")) continue;
            if (row == null) {
                addSectionTitle(ctx, rightCol, "特色功能", 5f);
                row = makePillRow(ctx, 0f);
            }
            companionEntityIds.add(eid);
            String nm = sb.optString("name", "");
            if (nm.isEmpty()) {
                nm = eid.contains("eco") ? "ECO 节能" : (eid.contains("soft_wind") ? "柔风模式" : "附加开关");
            }
            OptionPill p = makeOptionPill(ctx, nm, Theme.BADGE_CLIMATE, !pills.isEmpty(), new OnClickListener() {
                @Override
                public void onClick(View v) {
                    ws.toggleEntity(eid);
                }
            });
            row.addView(p.view, makeWeightLp(ctx, 34f, pills.isEmpty() ? 0f : 8f));
            eids.add(eid);
            pills.add(p);
        }
        if (row != null) {
            rightCol.addView(row);
            binders.add(new StateBinder() {
                @Override
                public void refresh(EntityState st) {
                    for (int i = 0; i < eids.size(); i++) {
                        EntityState cs = store.get(eids.get(i));
                        boolean on = cs != null && !cs.isUnavailable() && cs.isOn();
                        pills.get(i).setSelected(on, Theme.BADGE_SECURITY);
                    }
                }
            });
        }
    }

    private void addCompanionControlsForFan(Context ctx, LinearLayout rightCol, boolean addHeader) {
        JSONArray subs = currentCardCfg != null ? currentCardCfg.optJSONArray("sub_button") : null;
        if (subs == null) return;
        for (int i = 0; i < subs.length(); i++) {
            JSONObject sb = subs.optJSONObject(i);
            if (sb == null) continue;
            final String eid = sb.optString("entity", "");
            if (eid.isEmpty()) continue;
            if (eid.startsWith("light.") || eid.startsWith("switch.")) {
                if (addHeader) {
                    addSectionTitle(ctx, rightCol, "附加功能", 6f);
                    addHeader = false;
                }
                companionEntityIds.add(eid);
                String nm = sb.optString("name", "照明");
                LinearLayout row = makePillRow(ctx, 0f);
                final OptionPill p = makeOptionPill(ctx, nm, Theme.BADGE_LIGHT, false, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        ws.toggleEntity(eid);
                    }
                });
                row.addView(p.view, makeWeightLp(ctx, 38f, 0f));
                rightCol.addView(row);
                binders.add(new StateBinder() {
                    @Override
                    public void refresh(EntityState st) {
                        EntityState ls = store.get(eid);
                        boolean on = ls != null && !ls.isUnavailable() && ls.isOn();
                        p.setSelected(on, eid.startsWith("light.") ? Theme.BADGE_LIGHT : Theme.BADGE_CLIMATE);
                    }
                });
            } else if (eid.startsWith("sensor.")) {
                if (addHeader) {
                    addSectionTitle(ctx, rightCol, "环境读数", 6f);
                    addHeader = false;
                }
                companionEntityIds.add(eid);
                LinearLayout card = new LinearLayout(ctx);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setBackground(new GlassDrawable(ctx, false, Theme.CARD_OFF, Theme.dpf(ctx, 16f)));
                card.setPadding(Theme.dp(ctx, 12f), Theme.dp(ctx, 9f), Theme.dp(ctx, 12f), Theme.dp(ctx, 9f));
                MdiIcons.IconView iv = new MdiIcons.IconView(ctx, sb.optString("icon", "mdi:blur"), 17, Theme.BADGE_CLIMATE);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Theme.dp(ctx, 19f), Theme.dp(ctx, 19f));
                ilp.rightMargin = Theme.dp(ctx, 8f);
                card.addView(iv, ilp);
                TextView lbl = new TextView(ctx);
                lbl.setText(eid.contains("pm2_5") ? "当前 PM2.5 浓度" : "实时监测");
                lbl.setTextColor(Theme.TEXT_SECONDARY);
                lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                lbl.setTypeface(Fonts.medium(ctx));
                card.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                final TextView vTv = new TextView(ctx);
                vTv.setTextColor(Theme.TEXT_PRIMARY);
                vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                vTv.setTypeface(Fonts.bold(ctx));
                Fonts.numeric(vTv);
                card.addView(vTv);
                rightCol.addView(card, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                binders.add(new StateBinder() {
                    @Override
                    public void refresh(EntityState st) {
                        EntityState s = store.get(eid);
                        vTv.setText(s != null ? s.formattedValueWithUnit() : "--");
                    }
                });
            }
        }
    }

    // ==================== Service Dispatch Helpers ====================

    private void sendTargetTemperature(String domain, double temp, double step) {
        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
        EntityState cur = store.get(currentEntityId);
        if ("climate".equals(domain) && cur != null && !cur.isOn()) {
            ws.callEntityService("climate", "turn_on", currentEntityId, null);
        }
        try {
            JSONObject extra = new JSONObject();
            if ("water_heater".equals(domain) && step >= 1.0) {
                extra.put("temperature", (int) Math.round(temp));
            } else {
                extra.put("temperature", temp);
            }
            ws.callEntityService(domain, "set_temperature", currentEntityId, extra);
        } catch (Exception ignored) {
        }
    }

    private void sendCoverPosition(int pos) {
        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
        if (pos <= 0) {
            ws.callEntityService("cover", "close_cover", currentEntityId, null);
        } else if (pos >= 100) {
            ws.callEntityService("cover", "open_cover", currentEntityId, null);
        } else {
            try {
                JSONObject extra = new JSONObject();
                extra.put("position", pos);
                ws.callEntityService("cover", "set_cover_position", currentEntityId, extra);
            } catch (Exception ignored) {
            }
        }
    }

    // ==================== Static Formatting & Layout Helpers ====================

    private static double snapTemp(double raw, double minT, double maxT, double step) {
        double clamped = Math.max(minT, Math.min(maxT, raw));
        double snapped = minT + Math.round((clamped - minT) / step) * step;
        snapped = Math.max(minT, Math.min(maxT, snapped));
        return step >= 1.0 ? Math.round(snapped) : Math.round(snapped * 10.0) / 10.0;
    }

    private static String formatTemp(double t, double step, String domain) {
        if (Math.abs(t - Math.round(t)) < 0.05 && (step >= 1.0 || "water_heater".equals(domain))) {
            return Math.round(t) + "°";
        }
        return String.format(Locale.US, "%.1f°", t);
    }

    private static int colorForHvacMode(String mode) {
        if (mode == null) return Theme.BADGE_CLIMATE;
        switch (mode.toLowerCase(Locale.US)) {
            case "cool": return Theme.BADGE_CLIMATE;
            case "heat": return Theme.BADGE_HEAT;
            case "dry": return Theme.BADGE_MEDIA;
            case "fan_only": return Theme.BADGE_SECURITY;
            case "off": return Theme.BADGE_NEUTRAL;
            default: return Theme.BADGE_APPLIANCE;
        }
    }

    private static String shortenFanLabel(String fm) {
        if (fm == null) return "";
        if ("自动".equals(fm)) return "自动";
        if ("一档".equals(fm)) return "1";
        if ("二档".equals(fm)) return "2";
        if ("三档".equals(fm)) return "3";
        if ("四档".equals(fm)) return "4";
        if ("五档".equals(fm)) return "5";
        if ("六档".equals(fm)) return "6";
        if ("七档".equals(fm)) return "7";
        if (fm.toLowerCase(Locale.US).startsWith("max")) return "Max";
        return fm;
    }

    private static List<Integer> buildUniqueKelvins(int minK, int maxK) {
        List<Integer> list = new ArrayList<>();
        for (int cand : KELVIN_CANDIDATES) {
            int k = Math.max(minK, Math.min(maxK, cand));
            if (list.isEmpty() || Math.abs(k - list.get(list.size() - 1)) >= 250) {
                list.add(k);
            }
        }
        if (list.size() < 4) {
            list.clear();
            for (int i = 0; i < 6; i++) {
                list.add(Math.round(minK + (maxK - minK) * (i / 5f)));
            }
        }
        return list;
    }

    private static int kelvinToPreviewColor(int k) {
        if (k <= 2300) return 0xFFFF9F43;
        if (k <= 2800) return 0xFFFFBE6B;
        if (k <= 3400) return 0xFFFFD89B;
        if (k <= 4200) return 0xFFFFEDCE;
        if (k <= 5200) return 0xFFFFF8EE;
        return 0xFFCFE6FF;
    }

    private static String defaultIconForDomain(String domain) {
        switch (domain) {
            case "light": return "mdi:lightbulb";
            case "climate": return "mdi:air-conditioner";
            case "water_heater": return "mdi:water-boiler";
            case "fan": return "mdi:fan";
            case "cover": return "mdi:curtains";
            default: return "mdi:lightbulb";
        }
    }

    private static TextView addSectionTitle(Context ctx, LinearLayout parent, String text, float bottomDp) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(Theme.TEXT_SECONDARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Fonts.semibold(ctx));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(ctx, bottomDp);
        parent.addView(tv, lp);
        return tv;
    }

    private static LinearLayout makePillRow(Context ctx, float bottomDp) {
        LinearLayout row = new LinearLayout(ctx);
        row.forceHasOverlappingRendering(false);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (bottomDp > 0f) lp.bottomMargin = Theme.dp(ctx, bottomDp);
        row.setLayoutParams(lp);
        return row;
    }

    private static LinearLayout.LayoutParams makeWeightLp(Context ctx, float heightDp, float leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Theme.dp(ctx, heightDp), 1f);
        if (leftMarginDp > 0f) lp.leftMargin = Theme.dp(ctx, leftMarginDp);
        return lp;
    }

    private static FrameLayout wrapIconButton(Context ctx, String iconName, OnClickListener listener) {
        FrameLayout btn = new FrameLayout(ctx);
        btn.forceHasOverlappingRendering(false);
        btn.setBackground(new GlassDrawable(ctx, false, Theme.PILL_OFF, Theme.dpf(ctx, 18f)));
        btn.setClickable(true);
        MotionHelper.attachGlassPress(btn, -1f, 0.92f);
        MdiIcons.IconView iv = new MdiIcons.IconView(ctx, iconName, 18, Theme.TEXT_PRIMARY);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(Theme.dp(ctx, 20f), Theme.dp(ctx, 20f));
        lp.gravity = Gravity.CENTER;
        btn.addView(iv, lp);
        btn.setOnClickListener(listener);
        return btn;
    }

    private static final class OptionPill {
        final TextView view;
        final GlassDrawable bg;

        OptionPill(TextView view, GlassDrawable bg) {
            this.view = view;
            this.bg = bg;
        }

        void setSelected(boolean selected, int accentColor) {
            bg.setOn(selected);
            int fill = selected ? accentColor : Theme.PILL_OFF;
            bg.setFillColor(fill);
            view.setTextColor(selected ? Theme.textOnColor(accentColor) : Theme.TEXT_PRIMARY);
        }
    }

    private static OptionPill makeOptionPill(Context ctx, String text, int accentColor, boolean withMargin, OnClickListener onClick) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(Theme.TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.0f);
        tv.setTypeface(Fonts.semibold(ctx));
        Fonts.numeric(tv);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(Theme.dp(ctx, 6f), 0, Theme.dp(ctx, 6f), 0);
        GlassDrawable bg = new GlassDrawable(ctx, false, Theme.PILL_OFF, Theme.dpf(ctx, 18f));
        tv.setBackground(bg);
        tv.setClickable(true);
        MotionHelper.attachGlassPress(tv, -1f, 0.94f);
        tv.setOnClickListener(onClick);
        return new OptionPill(tv, bg);
    }

    // ==================== Zero-clipPath Custom Views ====================

    private static final class VerticalPillSliderView extends View {
        interface Listener {
            String formatLabel(float frac);
            void onCommitted(float frac);
        }

        private final int textColorOnFill;
        private final int stepCount;
        private final Listener listener;
        private final float density;
        private final float cornerRadius;

        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint valuePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cardRect = new RectF();
        private final RectF rimRect = new RectF();

        private int accentColor;
        private final boolean brightFillMode;
        private float fillFrac = 0f;
        private boolean dragging = false;

        VerticalPillSliderView(Context ctx, int accentColor, int textColorOnFill, int stepCount, Listener listener) {
            this(ctx, accentColor, textColorOnFill, stepCount, false, listener);
        }

        VerticalPillSliderView(Context ctx, int accentColor, int textColorOnFill, int stepCount,
                               boolean brightFillMode, Listener listener) {
            super(ctx);
            this.accentColor = accentColor;
            this.textColorOnFill = textColorOnFill;
            this.stepCount = stepCount;
            this.brightFillMode = brightFillMode;
            this.listener = listener;
            this.density = ctx.getResources().getDisplayMetrics().density;
            this.cornerRadius = 26f * density;

            bgPaint.setStyle(Paint.Style.FILL);
            bgPaint.setColor(Theme.CARD_OFF);

            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(Theme.lightFillFor(accentColor));

            edgePaint.setStyle(Paint.Style.STROKE);
            edgePaint.setStrokeWidth(1.5f * density);
            edgePaint.setColor(Theme.brightEdgeFor(accentColor));

            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1f, density));

            valuePaint.setColor(Theme.TEXT_PRIMARY);
            valuePaint.setTextSize(20f * density);
            valuePaint.setTextAlign(Paint.Align.CENTER);
            valuePaint.setTypeface(Fonts.bold(ctx));
            Fonts.numeric(valuePaint);

            setClickable(true);
            forceHasOverlappingRendering(false);
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        void setAccentColor(int color) {
            if (this.accentColor != color) {
                this.accentColor = color;
                fillPaint.setColor(Theme.lightFillFor(color));
                edgePaint.setColor(Theme.brightEdgeFor(color));
                invalidate();
            }
        }

        void setFraction(float frac) {
            if (dragging) return;
            float clamped = Math.max(0f, Math.min(1f, frac));
            if (Math.abs(clamped - fillFrac) > 0.002f) {
                fillFrac = clamped;
                invalidate();
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            cardRect.set(0f, 0f, w, h);
            float inset = Math.max(0.5f, 0.5f * density);
            rimRect.set(inset, inset, Math.max(inset, w - inset), Math.max(inset, h - inset));
            if (h > 0) {
                rimPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, h,
                        Theme.RIM_OFF_TOP, Theme.RIM_OFF_BOTTOM,
                        Shader.TileMode.CLAMP));
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float r = Math.min(cornerRadius, w * 0.5f);
            canvas.drawRoundRect(cardRect, r, r, bgPaint);

            float fillTop = h * (1f - fillFrac);
            if (fillFrac > 0.005f) {
                if (fillFrac >= 0.99f) {
                    canvas.drawRoundRect(cardRect, r, r, fillPaint);
                } else {
                    int save = canvas.save();
                    canvas.clipRect(0f, fillTop, w, h);
                    canvas.drawRoundRect(cardRect, r, r, fillPaint);
                    canvas.restoreToCount(save);
                    if (fillTop > r && fillTop < h - r) {
                        canvas.drawLine(density, fillTop, w - density, fillTop, edgePaint);
                    }
                }
            }

            String lbl = listener.formatLabel(fillFrac);
            float ty = h * 0.5f - (valuePaint.ascent() + valuePaint.descent()) * 0.5f;
            if (fillFrac > 0.005f) {
                if (fillFrac >= 0.99f) {
                    valuePaint.setColor(Theme.TEXT_DARK_PRIMARY);
                    canvas.drawText(lbl, w * 0.5f, ty, valuePaint);
                } else {
                    int sTop = canvas.save();
                    canvas.clipRect(0f, 0f, w, fillTop);
                    valuePaint.setColor(Theme.TEXT_PRIMARY);
                    canvas.drawText(lbl, w * 0.5f, ty, valuePaint);
                    canvas.restoreToCount(sTop);

                    int sBot = canvas.save();
                    canvas.clipRect(0f, fillTop, w, h);
                    valuePaint.setColor(Theme.TEXT_DARK_PRIMARY);
                    canvas.drawText(lbl, w * 0.5f, ty, valuePaint);
                    canvas.restoreToCount(sBot);
                }
            } else {
                valuePaint.setColor(Theme.TEXT_PRIMARY);
                canvas.drawText(lbl, w * 0.5f, ty, valuePaint);
            }

            float rimR = Math.max(0f, r - 0.5f * density);
            canvas.drawRoundRect(rimRect, rimR, rimR, rimPaint);
        }

        private float yToFraction(float y) {
            int h = getHeight();
            if (h <= 0) return fillFrac;
            float pad = 10f * density;
            float raw = 1f - ((y - pad) / Math.max(1f, h - pad * 2f));
            raw = Math.max(0f, Math.min(1f, raw));
            if (stepCount > 0) {
                raw = Math.round(raw * stepCount) / (float) stepCount;
            }
            return raw;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    fillFrac = yToFraction(ev.getY());
                    invalidate();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float next = yToFraction(ev.getY());
                    if (Math.abs(next - fillFrac) > 0.002f) {
                        fillFrac = next;
                        invalidate();
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    dragging = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    fillFrac = yToFraction(ev.getY());
                    invalidate();
                    listener.onCommitted(fillFrac);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    private static final class ColorTempBarView extends View {
        interface Listener {
            void onPreview(int kelvin);
            void onCommitted(int kelvin);
        }

        private static final int[] GRADIENT_COLORS = {
                0xFFFFB156, 0xFFFFE0A3, 0xFFFFF8EE, 0xFFCFE6FF
        };
        private static final float[] GRADIENT_STOPS = {0f, 0.35f, 0.68f, 1f};

        private final int minK;
        private final int maxK;
        private final Listener listener;
        private final float density;

        private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF barRect = new RectF();
        private final RectF rimRect = new RectF();

        private float frac = 0.5f;
        private boolean dragging = false;

        ColorTempBarView(Context ctx, int minK, int maxK, Listener listener) {
            super(ctx);
            this.minK = minK;
            this.maxK = Math.max(minK + 100, maxK);
            this.listener = listener;
            this.density = ctx.getResources().getDisplayMetrics().density;

            barPaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1f, density));
            rimPaint.setColor(Theme.POPOVER_BORDER);

            thumbShadowPaint.setStyle(Paint.Style.FILL);
            thumbShadowPaint.setColor(0x55000000);
            thumbPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setColor(Color.WHITE);
            thumbStrokePaint.setStyle(Paint.Style.STROKE);
            thumbStrokePaint.setStrokeWidth(2f * density);
            thumbStrokePaint.setColor(0x44000000);

            setClickable(true);
            forceHasOverlappingRendering(false);
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        void setKelvin(int kelvin) {
            if (dragging) return;
            float f = (kelvin - minK) / (float) (maxK - minK);
            float clamped = Math.max(0f, Math.min(1f, f));
            if (Math.abs(clamped - frac) > 0.002f) {
                frac = clamped;
                invalidate();
            }
        }

        private int fracToKelvin(float f) {
            int raw = Math.round(minK + f * (maxK - minK));
            return Math.max(minK, Math.min(maxK, Math.round(raw / 50f) * 50));
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            barRect.set(0f, 0f, w, h);
            float inset = Math.max(0.5f, 0.5f * density);
            rimRect.set(inset, inset, Math.max(inset, w - inset), Math.max(inset, h - inset));
            if (w > 0) {
                barPaint.setShader(new LinearGradient(
                        0f, 0f, w, 0f, GRADIENT_COLORS, GRADIENT_STOPS, Shader.TileMode.CLAMP));
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float r = h * 0.5f;
            canvas.drawRoundRect(barRect, r, r, barPaint);
            canvas.drawRoundRect(rimRect, Math.max(0f, r - 0.5f * density), Math.max(0f, r - 0.5f * density), rimPaint);

            float thumbR = 14f * density;
            float pad = r;
            float cx = pad + frac * Math.max(0f, w - pad * 2f);
            float cy = h * 0.5f;
            canvas.drawCircle(cx, cy + 1f * density, thumbR + 1.5f * density, thumbShadowPaint);
            canvas.drawCircle(cx, cy, thumbR, thumbPaint);
            canvas.drawCircle(cx, cy, thumbR, thumbStrokePaint);
        }

        private float xToFraction(float x) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0) return frac;
            float pad = h * 0.5f;
            float f = (x - pad) / Math.max(1f, w - pad * 2f);
            return Math.max(0f, Math.min(1f, f));
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    frac = xToFraction(ev.getX());
                    invalidate();
                    listener.onPreview(fracToKelvin(frac));
                    return true;
                case MotionEvent.ACTION_MOVE:
                    frac = xToFraction(ev.getX());
                    invalidate();
                    listener.onPreview(fracToKelvin(frac));
                    return true;
                case MotionEvent.ACTION_UP:
                    dragging = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    frac = xToFraction(ev.getX());
                    invalidate();
                    listener.onCommitted(fracToKelvin(frac));
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    private static final class SegmentedBarView extends View {
        interface Listener {
            void onPreview(int index);
            void onCommitted(int index);
        }

        private final List<String> labels;
        private int accentColor;
        private final Listener listener;
        private final float density;

        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint dividerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cardRect = new RectF();
        private final RectF pillRect = new RectF();
        private final RectF rimRect = new RectF();

        private int selectedIndex = -1;
        private boolean dragging = false;

        SegmentedBarView(Context ctx, List<String> labels, int accentColor, Listener listener) {
            super(ctx);
            this.labels = labels;
            this.accentColor = accentColor;
            this.listener = listener;
            this.density = ctx.getResources().getDisplayMetrics().density;

            bgPaint.setStyle(Paint.Style.FILL);
            bgPaint.setColor(Theme.CARD_OFF);

            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(Theme.sliderFillFor(accentColor));

            pillPaint.setStyle(Paint.Style.FILL);
            pillPaint.setColor(accentColor);

            dividerPaint.setStyle(Paint.Style.STROKE);
            dividerPaint.setStrokeWidth(Math.max(1f, 0.8f * density));
            dividerPaint.setColor(Theme.DIVIDER);

            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1f, density));
            rimPaint.setColor(Theme.POPOVER_BORDER);

            textPaint.setTextSize((labels.size() >= 7 ? 10.5f : 11.5f) * density);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Fonts.semibold(ctx));
            Fonts.numeric(textPaint);

            setClickable(true);
            forceHasOverlappingRendering(false);
        }

        void setAccentColor(int color) {
            if (this.accentColor != color) {
                this.accentColor = color;
                fillPaint.setColor(Theme.sliderFillFor(color));
                pillPaint.setColor(color);
                invalidate();
            }
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        void setSelectedIndex(int idx) {
            if (dragging) return;
            if (idx != this.selectedIndex) {
                this.selectedIndex = idx;
                invalidate();
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            cardRect.set(0f, 0f, w, h);
            float inset = Math.max(0.5f, 0.5f * density);
            rimRect.set(inset, inset, Math.max(inset, w - inset), Math.max(inset, h - inset));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            int n = labels.size();
            if (w <= 0 || h <= 0 || n <= 0) return;

            float r = h * 0.5f;
            canvas.drawRoundRect(cardRect, r, r, bgPaint);

            float slotW = w / (float) n;
            if (n >= 6) {
                float divTop = h * 0.28f;
                float divBot = h * 0.72f;
                for (int i = 1; i < n; i++) {
                    if (selectedIndex >= 0 && (i == selectedIndex || i == selectedIndex + 1)) continue;
                    float x = i * slotW;
                    canvas.drawLine(x, divTop, x, divBot, dividerPaint);
                }
            }
            if (selectedIndex >= 0 && selectedIndex < n) {
                float fillRight = Math.min(w, (selectedIndex + 1) * slotW);
                if (selectedIndex == n - 1) {
                    canvas.drawRoundRect(cardRect, r, r, fillPaint);
                } else {
                    int save = canvas.save();
                    canvas.clipRect(0f, 0f, fillRight, h);
                    canvas.drawRoundRect(cardRect, r, r, fillPaint);
                    canvas.restoreToCount(save);
                }
                float pad = 3f * density;
                pillRect.set(selectedIndex * slotW + pad, pad, (selectedIndex + 1) * slotW - pad, h - pad);
                float pr = (h - pad * 2f) * 0.5f;
                canvas.drawRoundRect(pillRect, pr, pr, pillPaint);
            }

            float ty = h * 0.5f - (textPaint.ascent() + textPaint.descent()) * 0.5f;
            int selTxtCol = Theme.textOnColor(accentColor);
            for (int i = 0; i < n; i++) {
                float cx = (i + 0.5f) * slotW;
                textPaint.setColor(i == selectedIndex ? selTxtCol : Theme.TEXT_SECONDARY);
                canvas.drawText(labels.get(i), cx, ty, textPaint);
            }

            canvas.drawRoundRect(rimRect, Math.max(0f, r - 0.5f * density), Math.max(0f, r - 0.5f * density), rimPaint);
        }

        private int xToIndex(float x) {
            int w = getWidth();
            int n = labels.size();
            if (w <= 0 || n <= 0) return 0;
            int idx = (int) Math.floor((x / w) * n);
            return Math.max(0, Math.min(n - 1, idx));
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    dragging = true;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                    selectedIndex = xToIndex(ev.getX());
                    invalidate();
                    listener.onPreview(selectedIndex);
                    return true;
                case MotionEvent.ACTION_MOVE:
                    int next = xToIndex(ev.getX());
                    if (next != selectedIndex) {
                        selectedIndex = next;
                        invalidate();
                        listener.onPreview(selectedIndex);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    dragging = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    selectedIndex = xToIndex(ev.getX());
                    invalidate();
                    listener.onCommitted(selectedIndex);
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
                    return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    private static final class ApplianceStatusCapsuleView extends View {
        private final float density;
        private final float cornerRadius;

        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint primaryPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint secPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cardRect = new RectF();
        private final RectF rimRect = new RectF();

        private float fillFrac = 0f;
        private int accentColor = Theme.BADGE_APPLIANCE;
        private String primaryText = "--";
        private String secText = "";

        ApplianceStatusCapsuleView(Context ctx, int accentColor) {
            super(ctx);
            this.accentColor = accentColor;
            this.density = ctx.getResources().getDisplayMetrics().density;
            this.cornerRadius = 26f * density;

            bgPaint.setStyle(Paint.Style.FILL);
            bgPaint.setColor(Theme.CARD_OFF);
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(Theme.lightFillFor(accentColor));
            edgePaint.setStyle(Paint.Style.STROKE);
            edgePaint.setStrokeWidth(1.5f * density);
            edgePaint.setColor(Theme.brightEdgeFor(accentColor));
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1f, density));

            primaryPaint.setTextSize(20f * density);
            primaryPaint.setTextAlign(Paint.Align.CENTER);
            primaryPaint.setTypeface(Fonts.bold(ctx));
            Fonts.numeric(primaryPaint);

            secPaint.setTextSize(11.5f * density);
            secPaint.setTextAlign(Paint.Align.CENTER);
            secPaint.setTypeface(Fonts.medium(ctx));

            forceHasOverlappingRendering(false);
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        void setStatus(float frac, int accent, String primary, String secondary) {
            this.fillFrac = Math.max(0f, Math.min(1f, frac));
            this.accentColor = accent;
            fillPaint.setColor(Theme.lightFillFor(accent));
            edgePaint.setColor(Theme.brightEdgeFor(accent));
            this.primaryText = primary != null ? primary : "--";
            this.secText = secondary != null ? secondary : "";
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            cardRect.set(0f, 0f, w, h);
            float inset = Math.max(0.5f, 0.5f * density);
            rimRect.set(inset, inset, Math.max(inset, w - inset), Math.max(inset, h - inset));
            if (h > 0) {
                rimPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, h,
                        Theme.RIM_OFF_TOP, Theme.RIM_OFF_BOTTOM,
                        Shader.TileMode.CLAMP));
            }
        }

        private void drawLabels(Canvas canvas, float cx, float py, float sy, int priCol, int secCol) {
            primaryPaint.setColor(priCol);
            canvas.drawText(primaryText, cx, py, primaryPaint);
            if (!secText.isEmpty()) {
                secPaint.setColor(secCol);
                canvas.drawText(secText, cx, sy, secPaint);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float r = Math.min(cornerRadius, w * 0.5f);
            canvas.drawRoundRect(cardRect, r, r, bgPaint);

            float fillTop = h * (1f - fillFrac);
            if (fillFrac > 0.005f) {
                if (fillFrac >= 0.99f) {
                    canvas.drawRoundRect(cardRect, r, r, fillPaint);
                } else {
                    int save = canvas.save();
                    canvas.clipRect(0f, fillTop, w, h);
                    canvas.drawRoundRect(cardRect, r, r, fillPaint);
                    canvas.restoreToCount(save);
                    if (fillTop > r && fillTop < h - r) {
                        canvas.drawLine(density, fillTop, w - density, fillTop, edgePaint);
                    }
                }
            }

            float cx = w * 0.5f;
            float hasSecOffset = secText.isEmpty() ? 0f : (-11f * density);
            float py = h * 0.5f + hasSecOffset - (primaryPaint.ascent() + primaryPaint.descent()) * 0.5f;
            float sy = h * 0.5f + 13f * density - (secPaint.ascent() + secPaint.descent()) * 0.5f;

            if (fillFrac > 0.005f) {
                if (fillFrac >= 0.99f) {
                    drawLabels(canvas, cx, py, sy, Theme.TEXT_DARK_PRIMARY, Theme.TEXT_DARK_SECONDARY);
                } else {
                    int sTop = canvas.save();
                    canvas.clipRect(0f, 0f, w, fillTop);
                    drawLabels(canvas, cx, py, sy, Theme.TEXT_PRIMARY, Theme.TEXT_SECONDARY);
                    canvas.restoreToCount(sTop);

                    int sBot = canvas.save();
                    canvas.clipRect(0f, fillTop, w, h);
                    drawLabels(canvas, cx, py, sy, Theme.TEXT_DARK_PRIMARY, Theme.TEXT_DARK_SECONDARY);
                    canvas.restoreToCount(sBot);
                }
            } else {
                drawLabels(canvas, cx, py, sy, Theme.TEXT_PRIMARY, Theme.TEXT_SECONDARY);
            }

            float rimR = Math.max(0f, r - 0.5f * density);
            canvas.drawRoundRect(rimRect, rimR, rimR, rimPaint);
        }
    }

    private static final class PillGridView extends View {
        interface OnPillClickListener {
            void onPillClick(int index);
        }

        private final List<String> labels;
        private final int cols;
        private final int rows;
        private final float pillH;
        private final float hGap;
        private final float vGap;
        private final float radius;
        private final float touchSlopPx;
        private final float strokeInset;
        private final int accentColor;
        private final int selectedTextColor;
        private final boolean multiSelect;
        private final OnPillClickListener listener;

        private final boolean[] selectedMask;
        private final CharSequence[] ellipsized;
        private int selectedIndex = -1;
        private int pressedIndex = -1;
        private float downX = 0f;
        private float downY = 0f;
        private int cachedWidth = -1;

        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF cellRect = new RectF();
        private final RectF strokeRect = new RectF();

        PillGridView(Context ctx, List<String> labels, int cols,
                     float pillHeightDp, float hGapDp, float vGapDp,
                     int accentColor, boolean multiSelect, OnPillClickListener listener) {
            super(ctx);
            float density = ctx.getResources().getDisplayMetrics().density;
            this.labels = labels;
            this.cols = Math.max(1, cols);
            this.rows = labels.isEmpty() ? 0 : (labels.size() + this.cols - 1) / this.cols;
            this.pillH = pillHeightDp * density;
            this.hGap = hGapDp * density;
            this.vGap = vGapDp * density;
            this.radius = this.pillH * 0.5f;
            this.touchSlopPx = 10f * density;
            this.strokeInset = Math.max(0.5f, 0.5f * density);
            this.accentColor = accentColor;
            this.selectedTextColor = Theme.textOnColor(accentColor);
            this.multiSelect = multiSelect;
            this.listener = listener;
            this.selectedMask = new boolean[labels.size()];
            this.ellipsized = new CharSequence[labels.size()];

            fillPaint.setStyle(Paint.Style.FILL);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, density));
            textPaint.setTextSize(11.8f * density);
            textPaint.setTextAlign(Paint.Align.CENTER);
            textPaint.setTypeface(Fonts.semibold(ctx));
            Fonts.numeric(textPaint);

            setClickable(true);
            forceHasOverlappingRendering(false);
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        void setSelectedIndex(int idx) {
            if (this.selectedIndex != idx) {
                this.selectedIndex = idx;
                invalidate();
            }
        }

        void setSelectedStates(boolean[] next) {
            if (next == null) return;
            boolean changed = false;
            int n = Math.min(selectedMask.length, next.length);
            for (int i = 0; i < n; i++) {
                if (selectedMask[i] != next[i]) {
                    selectedMask[i] = next[i];
                    changed = true;
                }
            }
            if (changed) invalidate();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            int h = rows == 0 ? 0 : Math.round(rows * pillH + Math.max(0, rows - 1) * vGap);
            setMeasuredDimension(w, h);
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w > 0 && w != cachedWidth) {
                cachedWidth = w;
                float cellW = (w - (cols - 1) * hGap) / cols;
                float maxTextW = Math.max(10f, cellW - 10f * getResources().getDisplayMetrics().density);
                for (int i = 0; i < labels.size(); i++) {
                    String s = labels.get(i);
                    ellipsized[i] = TextUtils.ellipsize(s != null ? s : "", textPaint, maxTextW, TextUtils.TruncateAt.END);
                }
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int n = labels.size();
            if (w <= 0 || n == 0) return;

            float cellW = (w - (cols - 1) * hGap) / cols;
            float textOffset = -(textPaint.ascent() + textPaint.descent()) * 0.5f;

            for (int i = 0; i < n; i++) {
                int r = i / cols;
                int c = i % cols;
                float left = c * (cellW + hGap);
                float top = r * (pillH + vGap);
                cellRect.set(left, top, left + cellW, top + pillH);
                strokeRect.set(left + strokeInset, top + strokeInset,
                        left + cellW - strokeInset, top + pillH - strokeInset);

                boolean sel = multiSelect ? selectedMask[i] : (i == selectedIndex);
                fillPaint.setColor(sel ? accentColor : (i == pressedIndex ? Theme.PILL_PRESSED : Theme.PILL_OFF));
                canvas.drawRoundRect(cellRect, radius, radius, fillPaint);

                borderPaint.setColor(sel ? Theme.PILL_BORDER_ACTIVE : Theme.PILL_BORDER);
                canvas.drawRoundRect(strokeRect, Math.max(0f, radius - strokeInset),
                        Math.max(0f, radius - strokeInset), borderPaint);

                textPaint.setColor(sel ? selectedTextColor : Theme.TEXT_PRIMARY);
                CharSequence txt = ellipsized[i] != null ? ellipsized[i] : labels.get(i);
                canvas.drawText(txt, 0, txt.length(), left + cellW * 0.5f, top + pillH * 0.5f + textOffset, textPaint);
            }
        }

        private int hitTest(float x, float y) {
            int w = getWidth();
            if (w <= 0 || labels.isEmpty()) return -1;
            float cellW = (w - (cols - 1) * hGap) / cols;
            int col = (int) Math.floor(x / (cellW + hGap));
            int row = (int) Math.floor(y / (pillH + vGap));
            if (col < 0 || col >= cols || row < 0 || row >= rows) return -1;
            float localX = x - col * (cellW + hGap);
            float localY = y - row * (pillH + vGap);
            if (localX > cellW || localY > pillH) return -1;
            int idx = row * cols + col;
            return (idx >= 0 && idx < labels.size()) ? idx : -1;
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            float x = ev.getX();
            float y = ev.getY();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    downX = x;
                    downY = y;
                    pressedIndex = hitTest(x, y);
                    if (pressedIndex >= 0) {
                        invalidate();
                        return true;
                    }
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (pressedIndex >= 0 && Math.hypot(x - downX, y - downY) >= touchSlopPx) {
                        pressedIndex = -1;
                        invalidate();
                        return false;
                    }
                    return pressedIndex >= 0;
                case MotionEvent.ACTION_UP:
                    if (pressedIndex >= 0) {
                        int idx = pressedIndex;
                        pressedIndex = -1;
                        invalidate();
                        if (listener != null) {
                            listener.onPillClick(idx);
                        }
                        return true;
                    }
                    return false;
                case MotionEvent.ACTION_CANCEL:
                    if (pressedIndex >= 0) {
                        pressedIndex = -1;
                        invalidate();
                    }
                    return true;
            }
            return super.onTouchEvent(ev);
        }
    }

    private static final class SwatchCircleView extends View {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;
        private boolean selected = false;

        SwatchCircleView(Context ctx, int color, OnClickListener listener) {
            super(ctx);
            this.density = ctx.getResources().getDisplayMetrics().density;
            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(color);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(2.4f * density);
            ringPaint.setColor(Theme.TEXT_PRIMARY);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, density));
            borderPaint.setColor(Theme.POPOVER_BORDER);
            setClickable(true);
            MotionHelper.attachGlassPress(this, -1f, 0.90f);
            setOnClickListener(listener);
            forceHasOverlappingRendering(false);
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        @Override
        public void setSelected(boolean selected) {
            super.setSelected(selected);
            if (this.selected != selected) {
                this.selected = selected;
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float maxR = Math.min(cx, cy);
            if (selected) {
                canvas.drawCircle(cx, cy, maxR - 1.5f * density, ringPaint);
                canvas.drawCircle(cx, cy, maxR - 4.5f * density, fillPaint);
            } else {
                canvas.drawCircle(cx, cy, maxR - 1f * density, fillPaint);
                canvas.drawCircle(cx, cy, maxR - 1f * density, borderPaint);
            }
        }
    }

    private static final class AdaptiveSwatchCircleView extends View {
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;
        private boolean selected = false;

        AdaptiveSwatchCircleView(Context ctx, OnClickListener listener) {
            super(ctx);
            this.density = ctx.getResources().getDisplayMetrics().density;
            fillPaint.setStyle(Paint.Style.FILL);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(2.4f * density);
            ringPaint.setColor(Theme.TEXT_PRIMARY);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, density));
            borderPaint.setColor(Theme.POPOVER_BORDER);
            iconPaint.setStyle(Paint.Style.STROKE);
            iconPaint.setStrokeCap(Paint.Cap.ROUND);
            iconPaint.setStrokeWidth(Math.max(1.2f, 1.4f * density));
            iconPaint.setColor(0xD91A2230);
            setClickable(true);
            MotionHelper.attachGlassPress(this, -1f, 0.90f);
            setOnClickListener(listener);
            forceHasOverlappingRendering(false);
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        @Override
        public void setSelected(boolean selected) {
            super.setSelected(selected);
            if (this.selected != selected) {
                this.selected = selected;
                invalidate();
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float maxR = Math.min(cx, cy);
            fillPaint.setShader(new LinearGradient(
                    cx - maxR * 0.55f, cy - maxR,
                    cx + maxR * 0.55f, cy + maxR,
                    new int[]{0xFFFFA84C, 0xFFFFF8EC, 0xFF7AC6FF},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float maxR = Math.min(cx, cy);
            if (selected) {
                canvas.drawCircle(cx, cy, maxR - 1.5f * density, ringPaint);
                canvas.drawCircle(cx, cy, maxR - 4.5f * density, fillPaint);
            } else {
                canvas.drawCircle(cx, cy, maxR - 1f * density, fillPaint);
                canvas.drawCircle(cx, cy, maxR - 1f * density, borderPaint);
            }
            float innerR = 2.6f * density;
            float r1 = 4.6f * density;
            float r2 = 6.5f * density;
            canvas.drawCircle(cx, cy, innerR, iconPaint);
            for (int i = 0; i < 8; i++) {
                double ang = i * (Math.PI * 0.25);
                float cos = (float) Math.cos(ang);
                float sin = (float) Math.sin(ang);
                canvas.drawLine(cx + r1 * cos, cy + r1 * sin, cx + r2 * cos, cy + r2 * sin, iconPaint);
            }
        }
    }
}
