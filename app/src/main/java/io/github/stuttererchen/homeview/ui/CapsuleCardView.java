package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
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

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Apple HomeView rounded tile (reuses GradientDrawables and skips unchanged text updates).
 */
public final class CapsuleCardView extends LinearLayout implements StateStore.EntityListener {
    private static final long OPTIMISTIC_LOCK_MS = 900L;

    private final JSONObject cfg;
    private final String entityId;
    private final String cardName;
    private final String iconName;
    private final boolean isSwitch;
    private final boolean isWasherState;
    private final boolean showState;
    private final HaWebSocketClient ws;
    private final DeviceDetailOverlay.DetailOpener detailOpener;

    private final GlassDrawable cardBg;
    private final FrameLayout iconCircle;
    private final GradientDrawable iconCircleBg;
    private final MdiIcons.IconView iconView;
    private final TextView titleView;
    private final TextView stateView;
    private final List<SubButtonPillView> subPills = new ArrayList<>();

    private boolean isOn = false;
    private boolean visualInitialized = false;
    private long optimisticLockUntilMs = 0L;
    private final MotionHelper.ColorTransition colorAnim = new MotionHelper.ColorTransition();
    private GlassTouchEffect glassTouch;
    private int lastBgColor = Theme.CARD_OFF;
    private int lastCircleColor = Theme.ICON_CIRCLE_OFF;
    private String lastStateText = null;

    public CapsuleCardView(Context ctx, JSONObject cfg, boolean isSwitch, StateStore store, HaWebSocketClient ws) {
        this(ctx, cfg, isSwitch, store, ws, null);
    }

    public CapsuleCardView(Context ctx, JSONObject cfg, boolean isSwitch, StateStore store, HaWebSocketClient ws,
                           DeviceDetailOverlay.DetailOpener detailOpener) {
        super(ctx);
        this.cfg = cfg;
        this.entityId = cfg.optString("entity", "");
        this.cardName = cfg.optString("name", entityId);
        this.iconName = MdiIcons.resolveForEntity(this.entityId, cfg.optString("icon", "mdi:lightbulb"));
        this.isSwitch = isSwitch;
        this.isWasherState = false;
        this.showState = cfg.optBoolean("show_state", true);
        this.ws = ws;
        this.detailOpener = detailOpener;

        JSONArray subs = cfg.optJSONArray("sub_button");
        boolean compactPills = subs != null && subs.length() >= 3;

        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int padH = Theme.dp(ctx, compactPills ? 8 : 10);
        setPadding(padH, Theme.dp(ctx, 6), padH, Theme.dp(ctx, 6));
        cardBg = new GlassDrawable(ctx, false, Theme.CARD_OFF, Theme.dpf(ctx, Theme.CARD_RADIUS_DP));
        setBackground(cardBg);

        int circleSize = Theme.dp(ctx, compactPills ? 32 : 36);
        iconCircle = new FrameLayout(ctx);
        iconCircleBg = Theme.pill(Theme.ICON_CIRCLE_OFF, circleSize * 0.5f);
        iconCircle.setBackground(iconCircleBg);
        iconView = new MdiIcons.IconView(ctx, this.iconName, compactPills ? 25 : 29, Theme.TEXT_SECONDARY);
        iconView.setActive(false);
        if (iconView.isColorMode()) {
            iconCircleBg.setColor(Theme.ICON_SLOT_OFF);
            lastCircleColor = Theme.ICON_SLOT_OFF;
        }
        FrameLayout.LayoutParams ivlp = new FrameLayout.LayoutParams(circleSize, circleSize);
        ivlp.gravity = Gravity.CENTER;
        iconCircle.addView(iconView, ivlp);
        final boolean hasDetail = this.detailOpener != null && this.entityId.startsWith("fan.");
        if (hasDetail) {
            iconCircle.setClickable(true);
            MotionHelper.attachGlassPress(iconCircle, -1f, 0.92f);
            iconCircle.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    isOn = !isOn;
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    applyVisual(isOn, false, isOn ? "开启" : "关闭");
                    ws.toggleEntity(entityId);
                }
            });
        }
        LayoutParams clp = new LayoutParams(circleSize, circleSize);
        clp.rightMargin = Theme.dp(ctx, compactPills ? 6 : 8);
        addView(iconCircle, clp);

        LinearLayout textBox = new LinearLayout(ctx);
        textBox.setOrientation(VERTICAL);
        textBox.setGravity(Gravity.CENTER_VERTICAL);

        titleView = new TextView(ctx);
        titleView.setText(cardName);
        titleView.setTextColor(Theme.TEXT_PRIMARY);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.0f);
        titleView.setTypeface(Fonts.semibold(ctx));
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        textBox.addView(titleView);

        stateView = new TextView(ctx);
        stateView.setTextColor(Theme.TEXT_SECONDARY);
        stateView.setTypeface(Fonts.medium(ctx));
        stateView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.0f);
        stateView.setSingleLine(true);
        stateView.setEllipsize(TextUtils.TruncateAt.END);
        stateView.setVisibility(showState ? VISIBLE : GONE);
        textBox.addView(stateView);

        addView(textBox, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        if (subs != null) {
            for (int i = 0; i < subs.length(); i++) {
                JSONObject sb = subs.optJSONObject(i);
                if (sb == null) continue;
                SubButtonPillView pill = new SubButtonPillView(ctx, sb, entityId, store, ws, compactPills);
                LayoutParams plp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                plp.leftMargin = Theme.dp(ctx, compactPills ? 2 : 5);
                addView(pill, plp);
                subPills.add(pill);
            }
        }

        if (hasDetail) {
            setClickable(true);
            glassTouch = MotionHelper.attachGlassPress(this, Theme.dpf(ctx, Theme.CARD_RADIUS_DP), 0.985f);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    detailOpener.openDeviceDetail(entityId, cardName, iconName, CapsuleCardView.this.cfg);
                }
            });
        } else if (isSwitch && !entityId.isEmpty()) {
            setClickable(true);
            glassTouch = MotionHelper.attachGlassPress(this, Theme.dpf(ctx, Theme.CARD_RADIUS_DP), 0.985f);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    isOn = !isOn;
                    optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                    applyVisual(isOn, false, isOn ? "开启" : "关闭");
                    ws.toggleEntity(entityId);
                }
            });
        }

        updateFromState(store.get(entityId));
        store.subscribe(entityId, this);
    }

    @Override
    protected void onDetachedFromWindow() {
        colorAnim.cancel();
        if (glassTouch != null) glassTouch.cancelImmediate();
        animate().cancel();
        super.onDetachedFromWindow();
    }

    @Override
    public void onEntityChanged(String eid, EntityState state) {
        if (SystemClock.uptimeMillis() < optimisticLockUntilMs && state != null && state.isOn() != isOn) {
            return;
        }
        optimisticLockUntilMs = 0L;
        updateFromState(state);
    }

    private void updateFromState(EntityState st) {
        if (st == null) {
            isOn = false;
            applyVisual(false, false, "--");
            return;
        }
        if (isWasherState) {
            String s = st.state != null ? st.state : "";
            isOn = !s.isEmpty()
                    && !"null".equals(s)
                    && !"standby".equals(s)
                    && !"done".equals(s)
                    && !"cloth_ready".equals(s)
                    && !"off".equals(s)
                    && !"unavailable".equals(s)
                    && !"unknown".equals(s);
        } else {
            isOn = st.isOn();
        }
        applyVisual(isOn, st.isUnavailable(), st.displayStateCn());
    }

    private void applyVisual(boolean on, boolean unavailable, String stateText) {
        boolean activeWhite = !unavailable && on && (isSwitch || entityId.startsWith("lock.") || isWasherState);
        int bgColor;
        if (unavailable) {
            bgColor = Theme.CARD_UNAVAILABLE;
        } else if (activeWhite) {
            bgColor = Theme.CARD_ON_WHITE;
        } else {
            bgColor = Theme.CARD_OFF;
        }
        int badgeColor = Theme.badgeColorFor(entityId, cardName);
        int circleFill = iconView.isColorMode()
                ? (activeWhite ? Theme.ICON_SLOT_ON : Theme.ICON_SLOT_OFF)
                : (activeWhite ? badgeColor : Theme.ICON_CIRCLE_OFF);
        iconView.setActive(activeWhite);
        cardBg.setOn(activeWhite);
        if (!visualInitialized) {
            visualInitialized = true;
            lastBgColor = bgColor;
            lastCircleColor = circleFill;
            cardBg.setFillColor(bgColor);
            iconCircleBg.setColor(circleFill);
        } else if (bgColor != lastBgColor || circleFill != lastCircleColor) {
            colorAnim.animate(cardBg, lastBgColor, bgColor, iconCircleBg, lastCircleColor, circleFill, 190L);
            if (!unavailable && on && isSwitch) {
                MotionHelper.popView(iconCircle, 1.12f);
            }
            lastBgColor = bgColor;
            lastCircleColor = circleFill;
        }
        iconView.setColor(activeWhite ? Theme.ICON_ON_ACCENT : Theme.TEXT_SECONDARY);
        titleView.setTextColor(activeWhite ? Theme.TEXT_DARK_PRIMARY : Theme.TEXT_PRIMARY);
        stateView.setTextColor(activeWhite ? Theme.TEXT_DARK_SECONDARY : Theme.TEXT_SECONDARY);
        if (showState && stateText != null && !stateText.equals(lastStateText)) {
            lastStateText = stateText;
            stateView.setText(stateText);
        }
        for (SubButtonPillView pill : subPills) {
            pill.setOnLightSurface(activeWhite);
        }
        if (glassTouch != null) {
            glassTouch.setLightSurface(activeWhite && !Theme.isNight());
        }
    }
}
