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

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

public final class MediaCardView extends LinearLayout implements StateStore.EntityListener {
    private static final int FEATURE_TURN_ON = 128;

    private final JSONObject cfg;
    private final String entityId;
    private final String title;
    private final String iconName;
    private final StateStore store;
    private final HaWebSocketClient ws;
    private final DeviceDetailOverlay.DetailOpener detailOpener;
    private GlassTouchEffect glassTouch;

    private final GlassDrawable cardBg;
    private final FrameLayout iconCircle;
    private final GradientDrawable iconCircleBg;
    private final MdiIcons.IconView iconView;
    private final TextView titleView;
    private final TextView stateView;
    private final MdiIcons.IconView playPauseIcon;
    private final List<GradientDrawable> mediaBtnBgs = new ArrayList<>();
    private final List<MdiIcons.IconView> mediaBtnIcons = new ArrayList<>();
    private final List<SubButtonPillView> subPills = new ArrayList<>();

    private boolean isPlaying = false;
    private boolean isOn = false;
    private boolean visualInitialized = false;
    private int supportedFeatures = 0;
    private final MotionHelper.ColorTransition colorAnim = new MotionHelper.ColorTransition();

    private int lastCardBg = Theme.CARD_OFF;
    private int lastCircleBg = Theme.ICON_CIRCLE_OFF;
    private int lastBtnBg = Theme.PILL_OFF;
    private String lastStateText = null;

    public MediaCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws) {
        this(ctx, cfg, store, ws, null);
    }

    public MediaCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws,
                         DeviceDetailOverlay.DetailOpener detailOpener) {
        super(ctx);
        this.cfg = cfg;
        this.entityId = cfg.optString("entity", "");
        this.title = cfg.optString("name", entityId);
        this.iconName = MdiIcons.resolveForEntity(this.entityId, cfg.optString("icon", "mdi:television"));
        this.store = store;
        this.ws = ws;
        this.detailOpener = detailOpener;

        JSONArray subs = cfg.optJSONArray("sub_button");
        boolean hasSubs = subs != null && subs.length() > 0;

        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Theme.dp(ctx, 8), Theme.dp(ctx, 6), Theme.dp(ctx, 8), Theme.dp(ctx, 6));
        cardBg = new GlassDrawable(ctx, false, Theme.CARD_OFF, Theme.dpf(ctx, Theme.CARD_RADIUS_DP));
        setBackground(cardBg);

        int circleSize = Theme.dp(ctx, 34);
        iconCircle = new FrameLayout(ctx);
        iconCircleBg = Theme.pill(Theme.ICON_CIRCLE_OFF, circleSize * 0.5f);
        iconCircle.setBackground(iconCircleBg);
        iconView = new MdiIcons.IconView(ctx, this.iconName, 27, Theme.TEXT_SECONDARY);
        iconView.setActive(false);
        if (iconView.isColorMode()) {
            iconCircleBg.setColor(Theme.ICON_SLOT_OFF);
            lastCircleBg = Theme.ICON_SLOT_OFF;
        }
        FrameLayout.LayoutParams ivlp = new FrameLayout.LayoutParams(circleSize, circleSize);
        ivlp.gravity = Gravity.CENTER;
        iconCircle.addView(iconView, ivlp);
        iconCircle.setClickable(true);
        attachPressFeedback(iconCircle);
        iconCircle.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                triggerPower();
            }
        });
        LayoutParams clp = new LayoutParams(circleSize, circleSize);
        clp.rightMargin = Theme.dp(ctx, 6);
        addView(iconCircle, clp);

        LinearLayout textBox = new LinearLayout(ctx);
        textBox.setOrientation(VERTICAL);
        titleView = new TextView(ctx);
        titleView.setText(this.title);
        titleView.setTextColor(Theme.TEXT_PRIMARY);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        titleView.setTypeface(Fonts.semibold(ctx));
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        textBox.addView(titleView);

        stateView = new TextView(ctx);
        stateView.setTextColor(Theme.TEXT_SECONDARY);
        stateView.setTypeface(Fonts.medium(ctx));
        stateView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.8f);
        stateView.setSingleLine(true);
        stateView.setEllipsize(TextUtils.TruncateAt.END);
        textBox.addView(stateView);
        addView(textBox, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        if (subs != null) {
            for (int i = 0; i < subs.length(); i++) {
                JSONObject sb = subs.optJSONObject(i);
                if (sb == null) continue;
                SubButtonPillView pill = new SubButtonPillView(ctx, sb, entityId, store, ws, true);
                LayoutParams plp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                plp.leftMargin = Theme.dp(ctx, 4);
                addView(pill, plp);
                subPills.add(pill);
            }
        }

        int btnGap = Theme.dp(ctx, 6);
        int btnSize = Theme.dp(ctx, hasSubs ? 31 : 34);
        playPauseIcon = addMediaBtn(ctx, "mdi:play", "media_play_pause", btnGap, btnSize);

        if (detailOpener != null && !entityId.isEmpty()) {
            setClickable(true);
            glassTouch = MotionHelper.attachGlassPress(this, Theme.dpf(ctx, Theme.CARD_RADIUS_DP), 0.985f);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    MediaCardView.this.detailOpener.openDeviceDetail(entityId, title, iconName, MediaCardView.this.cfg);
                }
            });
        }

        updateVisual(store.get(entityId));
        store.subscribe(entityId, this);
        for (String compEid : MediaNowPlayingHelper.companionEntitiesFor(entityId)) {
            if (!compEid.equals(entityId)) {
                store.subscribe(compEid, this);
            }
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        colorAnim.cancel();
        if (glassTouch != null) glassTouch.cancelImmediate();
        animate().cancel();
        super.onDetachedFromWindow();
    }

    private MdiIcons.IconView addMediaBtn(Context ctx, String icon, final String action, int leftMarginPx, int sz) {
        FrameLayout btn = new FrameLayout(ctx);
        GradientDrawable btnBg = Theme.pill(Theme.PILL_OFF, sz * 0.5f);
        btn.setBackground(btnBg);
        MdiIcons.IconView iv = new MdiIcons.IconView(ctx, icon, 15, Theme.TEXT_PRIMARY);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(sz, sz);
        lp.gravity = Gravity.CENTER;
        btn.addView(iv, lp);
        btn.setClickable(true);
        attachPressFeedback(btn);
        btn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("power_toggle".equals(action)) {
                    triggerPower();
                } else {
                    ws.callEntityService("media_player", action, entityId, null);
                }
            }
        });
        LayoutParams blp = new LayoutParams(sz, sz);
        blp.leftMargin = leftMarginPx;
        addView(btn, blp);
        mediaBtnBgs.add(btnBg);
        mediaBtnIcons.add(iv);
        return iv;
    }

    private void triggerPower() {
        if (isOn) {
            ws.callEntityService("media_player", "turn_off", entityId, null);
        } else {
            ws.callEntityService("media_player", "turn_on", entityId, null);
        }
    }

    private static void attachPressFeedback(View target) {
        MotionHelper.attachGlassPress(target, -1f, 0.93f);
    }

    @Override
    public void onEntityChanged(String eid, EntityState state) {
        updateVisual(store.get(entityId));
    }

    private void updateVisual(EntityState st) {
        if (st == null) {
            if (!"--".equals(lastStateText)) {
                lastStateText = "--";
                stateView.setText("--");
            }
            return;
        }
        isOn = st.isOn();
        supportedFeatures = st.attributes.optInt("supported_features", 0);
        MediaNowPlayingHelper.NowPlayingInfo info = MediaNowPlayingHelper.resolve(store, entityId);
        isPlaying = info.activePlaying;

        StringBuilder sb = new StringBuilder(isOn ? info.stateLabel : st.displayStateCn());
        if (isOn) {
            if (!info.contentSummary.isEmpty()) {
                sb.append(" · ").append(info.contentSummary);
            }
            if (st.attributes.has("volume_level") && !st.attributes.isNull("volume_level")) {
                double vol = st.attributes.optDouble("volume_level", -1.0);
                if (vol >= 0.0 && vol <= 1.0) {
                    sb.append(" · 音量 ").append(Math.round(vol * 100.0)).append("%");
                }
            }
        }
        String sTxt = sb.toString();
        if (!sTxt.equals(lastStateText)) {
            lastStateText = sTxt;
            stateView.setText(sTxt);
        }

        playPauseIcon.setIcon(isPlaying ? "mdi:pause" : "mdi:play");
        int cBg = isOn ? Theme.CARD_ON_WHITE : Theme.CARD_OFF;
        int circBg = iconView.isColorMode()
                ? (isOn ? Theme.ICON_SLOT_ON : Theme.ICON_SLOT_OFF)
                : (isOn ? Theme.BADGE_MEDIA : Theme.ICON_CIRCLE_OFF);
        iconView.setActive(isOn);
        cardBg.setOn(isOn);
        if (!visualInitialized) {
            visualInitialized = true;
            lastCardBg = cBg;
            lastCircleBg = circBg;
            cardBg.setFillColor(cBg);
            iconCircleBg.setColor(circBg);
        } else if (cBg != lastCardBg || circBg != lastCircleBg) {
            colorAnim.animate(cardBg, lastCardBg, cBg, iconCircleBg, lastCircleBg, circBg, 190L);
            if (isOn && lastCardBg == Theme.CARD_OFF) {
                MotionHelper.popView(iconCircle, 1.12f);
            }
            lastCardBg = cBg;
            lastCircleBg = circBg;
        }
        iconView.setColor(isOn ? Theme.ICON_ON_ACCENT : Theme.TEXT_SECONDARY);
        titleView.setTextColor(isOn ? Theme.TEXT_DARK_PRIMARY : Theme.TEXT_PRIMARY);
        stateView.setTextColor(isOn ? Theme.TEXT_DARK_SECONDARY : Theme.TEXT_SECONDARY);

        int btnBg = isOn ? Theme.PILL_ON_LIGHT_CARD : Theme.PILL_OFF;
        int btnFg = isOn ? Theme.TEXT_DARK_PRIMARY : Theme.TEXT_PRIMARY;
        boolean bgChanged = (btnBg != lastBtnBg);
        lastBtnBg = btnBg;
        for (int i = 0; i < mediaBtnBgs.size(); i++) {
            if (bgChanged) mediaBtnBgs.get(i).setColor(btnBg);
            mediaBtnIcons.get(i).setColor(btnFg);
        }
        for (SubButtonPillView pill : subPills) {
            pill.setOnLightSurface(isOn);
        }
        if (glassTouch != null) {
            glassTouch.setLightSurface(isOn && !Theme.isNight());
        }
    }
}
