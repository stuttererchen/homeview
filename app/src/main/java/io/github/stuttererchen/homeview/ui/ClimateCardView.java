package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Apple HomeView Climate card (reused drawables & deduplicated text updates).
 */
public final class ClimateCardView extends LinearLayout implements StateStore.EntityListener {
    private static final long OPTIMISTIC_LOCK_MS = 1200L;

    private final JSONObject cfg;
    private final String entityId;
    private final String serviceDomain;
    private final String cardName;
    private final String iconName;
    private final HaWebSocketClient ws;
    private final DeviceDetailOverlay.DetailOpener detailOpener;
    private GlassTouchEffect glassTouch;

    private final GlassDrawable cardBg;
    private final GradientDrawable iconCircleBg;
    private final GradientDrawable statusBadgeBg;
    private final MdiIcons.IconView iconView;
    private final TextView titleView;
    private final TextView stateView;
    private final TextView statusBadgeView;
    private final List<SubButtonPillView> subPills = new ArrayList<>();

    private double targetTemp = 26.0;
    private double tempStep = 0.5;
    private boolean isOn = false;
    private boolean visualInitialized = false;
    private final MotionHelper.ColorTransition colorAnim = new MotionHelper.ColorTransition();

    private int lastCardBg = Theme.CARD_OFF;
    private int lastCircleBg = Theme.ICON_CIRCLE_OFF;
    private int lastBadgeBg = Theme.PILL_OFF;
    private String lastBadgeText = null;
    private String lastStateText = null;

    public ClimateCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws) {
        this(ctx, cfg, store, ws, null);
    }

    public ClimateCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws,
                           final DeviceDetailOverlay.DetailOpener detailOpener) {
        super(ctx);
        this.cfg = cfg;
        this.entityId = cfg.optString("entity", "");
        this.serviceDomain = this.entityId.startsWith("water_heater.") ? "water_heater" : "climate";
        this.cardName = cfg.optString("name", entityId);
        this.iconName = MdiIcons.resolveForEntity(this.entityId, cfg.optString("icon", "mdi:air-conditioner"));
        this.ws = ws;
        this.detailOpener = detailOpener;

        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 8), Theme.dp(ctx, 12), Theme.dp(ctx, 8));
        cardBg = new GlassDrawable(ctx, false, Theme.CARD_OFF, Theme.dpf(ctx, Theme.CARD_RADIUS_DP));
        setBackground(cardBg);

        int circleSize = Theme.dp(ctx, 38);
        FrameLayout iconCircle = new FrameLayout(ctx);
        iconCircleBg = Theme.pill(Theme.ICON_CIRCLE_OFF, circleSize * 0.5f);
        iconCircle.setBackground(iconCircleBg);
        iconView = new MdiIcons.IconView(ctx, this.iconName, 29, Theme.TEXT_SECONDARY);
        iconView.setActive(false);
        if (iconView.isColorMode()) {
            iconCircleBg.setColor(Theme.ICON_SLOT_OFF);
            lastCircleBg = Theme.ICON_SLOT_OFF;
        }
        FrameLayout.LayoutParams ivlp = new FrameLayout.LayoutParams(circleSize, circleSize);
        ivlp.gravity = Gravity.CENTER;
        iconCircle.addView(iconView, ivlp);
        iconCircle.setClickable(true);
        MotionHelper.attachGlassPress(iconCircle, -1f, 0.93f);
        iconCircle.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isOn) {
                    ws.callEntityService(serviceDomain, "turn_off", entityId, null);
                } else {
                    ws.callEntityService(serviceDomain, "turn_on", entityId, null);
                }
            }
        });
        LayoutParams clp = new LayoutParams(circleSize, circleSize);
        clp.rightMargin = Theme.dp(ctx, 10);
        addView(iconCircle, clp);

        LinearLayout textBox = new LinearLayout(ctx);
        textBox.setOrientation(VERTICAL);
        textBox.setGravity(Gravity.CENTER_VERTICAL);
        titleView = new TextView(ctx);
        titleView.setText(cardName);
        titleView.setTextColor(Theme.TEXT_PRIMARY);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        titleView.setTypeface(Fonts.semibold(ctx));
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        textBox.addView(titleView);

        stateView = new TextView(ctx);
        stateView.setTextColor(Theme.TEXT_SECONDARY);
        stateView.setTypeface(Fonts.medium(ctx));
        stateView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.0f);
        Fonts.numeric(stateView);
        stateView.setSingleLine(true);
        stateView.setEllipsize(TextUtils.TruncateAt.END);
        textBox.addView(stateView);

        addView(textBox, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        if ("water_heater".equals(serviceDomain)) {
            JSONArray subs = cfg.optJSONArray("sub_button");
            if (subs != null) {
                for (int i = 0; i < subs.length(); i++) {
                    JSONObject sb = subs.optJSONObject(i);
                    if (sb == null) continue;
                    String sEid = sb.optString("entity", "");
                    if (!sEid.startsWith("sensor.")) continue;
                    SubButtonPillView pill = new SubButtonPillView(ctx, sb, entityId, store, ws, true,
                            detailOpener, cardName, iconName, cfg);
                    LayoutParams plp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                    plp.leftMargin = Theme.dp(ctx, 6);
                    addView(pill, plp);
                    subPills.add(pill);
                }
            }
        }

        statusBadgeView = new TextView(ctx);
        statusBadgeBg = Theme.pill(Theme.PILL_OFF, Theme.dpf(ctx, 13f));
        statusBadgeView.setBackground(statusBadgeBg);
        statusBadgeView.setTextColor(Theme.TEXT_SECONDARY);
        statusBadgeView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        statusBadgeView.setTypeface(Fonts.semibold(ctx));
        Fonts.numeric(statusBadgeView);
        statusBadgeView.setGravity(Gravity.CENTER);
        statusBadgeView.setSingleLine(true);
        statusBadgeView.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 5), Theme.dp(ctx, 10), Theme.dp(ctx, 5));
        LayoutParams blp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Theme.dp(ctx, 6);
        addView(statusBadgeView, blp);

        if (detailOpener != null) {
            setClickable(true);
            glassTouch = MotionHelper.attachGlassPress(this, Theme.dpf(ctx, Theme.CARD_RADIUS_DP), 0.985f);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    detailOpener.openDeviceDetail(entityId, cardName, iconName, ClimateCardView.this.cfg);
                }
            });
        }

        updateVisual(store.get(entityId));
        store.subscribe(entityId, this);
    }

    @Override
    protected void onDetachedFromWindow() {
        colorAnim.cancel();
        if (glassTouch != null) glassTouch.cancelImmediate();
        super.onDetachedFromWindow();
    }

    @Override
    public void onEntityChanged(String eid, EntityState state) {
        updateVisual(state);
    }

    private void updateVisual(EntityState st) {
        if (st == null || st.isUnavailable()) {
            String offlineTxt = st == null ? "--" : "离线";
            if (!offlineTxt.equals(lastStateText)) {
                lastStateText = offlineTxt;
                stateView.setText(offlineTxt);
            }
            if (!"--".equals(lastBadgeText)) {
                lastBadgeText = "--";
                statusBadgeView.setText("--");
            }
            return;
        }
        isOn = st.isOn();
        tempStep = st.tempStep();

        double tt = st.targetTemperature();
        if (!Double.isNaN(tt)) {
            targetTemp = tt;
        }
        String modeText = EntityState.translateHvacMode(st.state);
        String tShort = Double.isNaN(targetTemp) ? "--" : formatShortTemp(targetTemp, tempStep, serviceDomain);

        String badgeTxt;
        if ("water_heater".equals(serviceDomain)) {
            badgeTxt = tShort;
        } else if (isOn) {
            badgeTxt = "fan_only".equalsIgnoreCase(st.state) ? modeText : (modeText + " · " + tShort);
        } else {
            badgeTxt = Double.isNaN(targetTemp) ? "已关闭" : ("设定 " + tShort);
        }
        if (!badgeTxt.equals(lastBadgeText)) {
            lastBadgeText = badgeTxt;
            statusBadgeView.setText(badgeTxt);
        }

        double ct = st.currentTemperature();
        double hum = st.attributes.optDouble("current_humidity", Double.NaN);
        String sTxt;
        if ("water_heater".equals(serviceDomain)) {
            sTxt = !Double.isNaN(ct) ? (modeText + " · " + formatShortTemp(ct, tempStep, serviceDomain)) : modeText;
        } else if (isOn) {
            if (!Double.isNaN(ct)) {
                sTxt = "室温 " + formatShortTemp(ct, tempStep, serviceDomain);
                if (!Double.isNaN(hum) && hum > 0.0 && hum <= 100.0) {
                    sTxt += " · " + Math.round(hum) + "%";
                }
            } else {
                sTxt = modeText;
            }
        } else {
            sTxt = !Double.isNaN(ct) ? ("关闭 · " + formatShortTemp(ct, tempStep, serviceDomain)) : "关闭";
        }
        if (!sTxt.equals(lastStateText)) {
            lastStateText = sTxt;
            stateView.setText(sTxt);
        }

        int bg = isOn ? Theme.CARD_ON_WHITE : Theme.CARD_OFF;
        boolean heatTone = "heat".equalsIgnoreCase(st.state)
                || "water_heater".equals(serviceDomain)
                || cardName.contains("电热毯")
                || cardName.contains("热水器");
        int activeBadge = heatTone ? Theme.BADGE_HEAT : Theme.BADGE_CLIMATE;
        int cBg = iconView.isColorMode()
                ? (isOn ? Theme.ICON_SLOT_ON : Theme.ICON_SLOT_OFF)
                : (isOn ? activeBadge : Theme.ICON_CIRCLE_OFF);
        iconView.setActive(isOn);
        cardBg.setOn(isOn);
        if (!visualInitialized) {
            visualInitialized = true;
            lastCardBg = bg;
            lastCircleBg = cBg;
            cardBg.setFillColor(bg);
            iconCircleBg.setColor(cBg);
        } else if (bg != lastCardBg || cBg != lastCircleBg) {
            colorAnim.animate(cardBg, lastCardBg, bg, iconCircleBg, lastCircleBg, cBg, 190L);
            lastCardBg = bg;
            lastCircleBg = cBg;
        }
        iconView.setColor(isOn ? Theme.ICON_ON_ACCENT : Theme.TEXT_SECONDARY);
        titleView.setTextColor(isOn ? Theme.TEXT_DARK_PRIMARY : Theme.TEXT_PRIMARY);
        stateView.setTextColor(isOn ? Theme.TEXT_DARK_SECONDARY : Theme.TEXT_SECONDARY);

        int badgeBgCol = isOn ? (heatTone ? Theme.CLIMATE_HEAT_PILL_BG : Theme.CLIMATE_COOL_PILL_BG) : Theme.PILL_OFF;
        int badgeFgCol = isOn ? (heatTone ? Theme.CLIMATE_HEAT_PILL_FG : Theme.CLIMATE_COOL_PILL_FG) : Theme.TEXT_SECONDARY;
        if (badgeBgCol != lastBadgeBg) {
            lastBadgeBg = badgeBgCol;
            statusBadgeBg.setColor(badgeBgCol);
        }
        statusBadgeView.setTextColor(badgeFgCol);

        for (SubButtonPillView pill : subPills) {
            pill.setOnLightSurface(isOn);
        }
        if (glassTouch != null) {
            glassTouch.setLightSurface(isOn && !Theme.isNight());
        }
    }

    private static String formatShortTemp(double t, double step, String domain) {
        if (Math.abs(t - Math.round(t)) < 0.05 && (step >= 1.0 || "water_heater".equals(domain))) {
            return Math.round(t) + "°";
        }
        return String.format(Locale.US, "%.1f°", t);
    }
}
