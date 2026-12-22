package io.github.stuttererchen.homeview.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import io.github.stuttererchen.homeview.KioskConfig;
import io.github.stuttererchen.homeview.ha.KioskRuntime;
import io.github.stuttererchen.homeview.ha.StateStore;
import io.github.stuttererchen.homeview.standby.AwakePresenceBrightnessController;
import io.github.stuttererchen.homeview.standby.StandbyBrightnessController;

/**
 * Pure-native Apple Control Center top-right floating overlay for HomePlay v5.52:
 * - Zero LAYER_TYPE_HARDWARE / .withLayer(), zero canvas.clipPath(), zero per-frame allocations in onDraw
 * - 60 FPS 1:1 top-right pull & swipe-up dismiss with VelocityTracker fling + overscroll rubber-band
 * - Compact top-right card (368dp): status header + 2x2 square quick tiles + 2 vertical thick pill sliders
 * - Quick actions: 3-state Theme cycler (Auto/Day/Night), Reload HA dashboard, Wi-Fi Settings, System Settings
 * - Live vertical backlight (synced with AwakePresenceBrightnessController) & STREAM_MUSIC volume + quick mute
 */
public final class ControlCenterOverlay extends FrameLayout {

    public interface ActionListener {
        void onCycleThemeMode();
        void onReloadDashboard();
        void onSelectPalette(int palette);
        void onOpenSetup();
        void onOpenApps();
    }

    private static final long NORMAL_SETTLE_MS = 240L;
    private static final long FLING_SETTLE_MS = 185L;
    private static final long CLOCK_TICK_MS = 15_000L;

    private final StateStore stateStore;
    private final ActionListener actionListener;
    private final AudioManager audioManager;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("M/d E", Locale.CHINA);

    private final View scrimView;
    private final LinearLayout panelCard;
    private final TextView clockText;
    private final TextView dateText;
    private final GradientDrawable connDotBg;
    private final TextView connText;

    private final VerticalBrightnessSliderHelper brightnessSlider;
    private final VerticalVolumeSliderHelper volumeSlider;
    private GradientDrawable themeBadgeBg;
    private MdiIcons.IconView themeIconView;
    private TextView themeTitleView;
    private MdiIcons.IconView reloadIconView;
    private TextView reloadTitleView;

    private final LinearLayout[] palettePills = new LinearLayout[Theme.PALETTE_COUNT];
    private final GlassDrawable[] palettePillBgs = new GlassDrawable[Theme.PALETTE_COUNT];
    private final GlassTouchEffect[] palettePillTouches = new GlassTouchEffect[Theme.PALETTE_COUNT];
    private final GradientDrawable[] paletteSwatchBgs = new GradientDrawable[Theme.PALETTE_COUNT];
    private final TextView[] paletteLabels = new TextView[Theme.PALETTE_COUNT];

    private final float topMarginPx;
    private final float dragRangePx;
    private final float defaultTravelPx;
    private final float overscrollMaxPx;
    private final float dragSlopPx;
    private final float flingVelPxPerSec;

    private float openProgress = 0f;
    private ValueAnimator settleAnim;
    private VelocityTracker velocityTracker;

    // External pull-down state (driven by MainActivity GestureRootLayout)
    private boolean extPullActive = false;
    private float extDownY = 0f;

    // Internal swipe-up dismiss / overscroll state
    private boolean intTracking = false;
    private boolean intDragging = false;
    private float intDownX = 0f;
    private float intDownY = 0f;
    private float intAnchorY = 0f;
    private float intAnchorProgress = 1f;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            if (getVisibility() == VISIBLE) {
                refreshClockAndStatus();
                handler.postDelayed(this, CLOCK_TICK_MS);
            }
        }
    };

    private final Runnable resetReloadLabel = new Runnable() {
        @Override
        public void run() {
            if (reloadTitleView != null) {
                reloadTitleView.setText("重载面板");
            }
        }
    };

    public ControlCenterOverlay(Context ctx, StateStore store, int initialThemeMode, int initialPalette, ActionListener listener) {
        super(ctx);
        this.stateStore = store;
        this.actionListener = listener;
        this.audioManager = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);

        this.topMarginPx = Theme.dpf(ctx, 14f);
        this.dragRangePx = Theme.dpf(ctx, 210f);
        this.defaultTravelPx = Theme.dpf(ctx, 260f);
        this.overscrollMaxPx = Theme.dpf(ctx, 24f);
        this.dragSlopPx = Theme.dpf(ctx, 14f);
        this.flingVelPxPerSec = Theme.dpf(ctx, 520f);

        setVisibility(GONE);

        // 1. Fullscreen dark scrim (non-overlapping single-pass fill)
        scrimView = new View(ctx) {
            @Override
            public boolean hasOverlappingRendering() {
                return false;
            }
        };
        scrimView.forceHasOverlappingRendering(false);
        scrimView.setBackgroundColor(Theme.MODAL_SCRIM_DARK);
        scrimView.setAlpha(0f);
        scrimView.setClickable(true);
        scrimView.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (openProgress > 0.1f) {
                    animateClosed();
                }
            }
        });
        addView(scrimView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        // 2. Top-right floating panel card (368dp wide on 960x480dp screen)
        panelCard = new LinearLayout(ctx) {
            @Override
            public boolean hasOverlappingRendering() {
                return false;
            }

            @Override
            protected void onSizeChanged(int w, int h, int oldw, int oldh) {
                super.onSizeChanged(w, h, oldw, oldh);
                setPivotX(w);
                setPivotY(0f);
                applyProgressVisuals();
            }
        };
        panelCard.forceHasOverlappingRendering(false);
        panelCard.setOrientation(LinearLayout.VERTICAL);
        panelCard.setClickable(true);
        panelCard.setBackground(Theme.borderedPill(
                Theme.POPOVER_BG, Theme.POPOVER_BORDER,
                Math.max(1, Theme.dp(ctx, 1f)), Theme.dpf(ctx, Theme.POPOVER_RADIUS_DP)));
        panelCard.setPadding(
                Theme.dp(ctx, 16f),
                Theme.dp(ctx, 14f),
                Theme.dp(ctx, 16f),
                Theme.dp(ctx, 10f)
        );

        LayoutParams panelLp = new LayoutParams(Theme.dp(ctx, 368f), LayoutParams.WRAP_CONTENT);
        panelLp.gravity = Gravity.TOP | Gravity.END;
        panelLp.topMargin = Math.round(topMarginPx);
        panelLp.rightMargin = Theme.dp(ctx, 14f);
        addView(panelCard, panelLp);

        // Section A: Compact Top Status Row (24dp height, 12dp bottomMargin)
        LinearLayout statusRow = new LinearLayout(ctx);
        statusRow.forceHasOverlappingRendering(false);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams srlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 24f));
        srlp.bottomMargin = Theme.dp(ctx, 12f);

        clockText = new TextView(ctx);
        clockText.setTextColor(Theme.TEXT_PRIMARY);
        clockText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        clockText.setTypeface(Fonts.bold(ctx));
        Fonts.numeric(clockText);
        clockText.setSingleLine(true);
        statusRow.addView(clockText);

        dateText = new TextView(ctx);
        dateText.setTextColor(Theme.TEXT_SECONDARY);
        dateText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        dateText.setTypeface(Fonts.medium(ctx));
        dateText.setSingleLine(true);
        dateText.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams dtlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        dtlp.leftMargin = Theme.dp(ctx, 6f);
        dtlp.rightMargin = Theme.dp(ctx, 6f);
        statusRow.addView(dateText, dtlp);

        LinearLayout haPill = new LinearLayout(ctx);
        haPill.forceHasOverlappingRendering(false);
        haPill.setOrientation(LinearLayout.HORIZONTAL);
        haPill.setGravity(Gravity.CENTER_VERTICAL);
        haPill.setBackground(Theme.pill(Theme.PILL_OFF, Theme.dpf(ctx, 11f)));
        haPill.setPadding(Theme.dp(ctx, 6f), Theme.dp(ctx, 2f), Theme.dp(ctx, 6f), Theme.dp(ctx, 2f));

        View dot = new View(ctx);
        int dotSz = Theme.dp(ctx, 6f);
        connDotBg = Theme.pill(Theme.BADGE_SECURITY, dotSz * 0.5f);
        dot.setBackground(connDotBg);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dotSz, dotSz);
        dotLp.rightMargin = Theme.dp(ctx, 5f);
        haPill.addView(dot, dotLp);

        connText = new TextView(ctx);
        connText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        connText.setTextColor(Theme.TEXT_PRIMARY);
        connText.setTypeface(Fonts.medium(ctx));
        connText.setSingleLine(true);
        haPill.addView(connText);
        statusRow.addView(haPill);

        TextView verText = new TextView(ctx);
        verText.setText("v" + KioskConfig.VERSION_NAME);
        verText.setTextColor(Theme.TEXT_SECONDARY);
        verText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        verText.setTypeface(Fonts.medium(ctx));
        verText.setSingleLine(true);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vlp.leftMargin = Theme.dp(ctx, 6f);
        statusRow.addView(verText, vlp);

        panelCard.addView(statusRow, srlp);

        // Section B: Main Split Row (172dp height: Left 2x2 square tiles + Right dual vertical pill sliders)
        LinearLayout splitRow = new LinearLayout(ctx);
        splitRow.forceHasOverlappingRendering(false);
        splitRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams splitLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 172f));

        int halfGap = Theme.dp(ctx, 5f);

        // Left half: 2x2 square action tiles
        LinearLayout tilesGrid = new LinearLayout(ctx);
        tilesGrid.forceHasOverlappingRendering(false);
        tilesGrid.setOrientation(LinearLayout.VERTICAL);

        LinearLayout tileRow1 = new LinearLayout(ctx);
        tileRow1.forceHasOverlappingRendering(false);
        tileRow1.setOrientation(LinearLayout.HORIZONTAL);

        addSquareActionTile(ctx, tileRow1, 0, "自动主题", "mdi:brightness-6", Theme.BADGE_MEDIA,
                false, true, halfGap, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (actionListener != null) {
                            actionListener.onCycleThemeMode();
                        }
                    }
                });

        addSquareActionTile(ctx, tileRow1, 1, "重载面板", "mdi:refresh", Theme.BADGE_SECURITY,
                true, false, halfGap, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (reloadIconView != null) {
                            reloadIconView.animate().cancel();
                            reloadIconView.setRotation(0f);
                            reloadIconView.animate().rotation(360f).setDuration(420L)
                                    .setInterpolator(MotionHelper.DECEL).start();
                        }
                        if (reloadTitleView != null) {
                            reloadTitleView.setText("重载中...");
                            handler.removeCallbacks(resetReloadLabel);
                            handler.postDelayed(resetReloadLabel, 1200L);
                        }
                        Toast.makeText(getContext(), "正在重连并刷新面板配置", Toast.LENGTH_SHORT).show();
                        if (actionListener != null) {
                            actionListener.onReloadDashboard();
                        }
                    }
                });

        LinearLayout.LayoutParams tr1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        tr1Lp.bottomMargin = halfGap;
        tilesGrid.addView(tileRow1, tr1Lp);

        LinearLayout tileRow2 = new LinearLayout(ctx);
        tileRow2.forceHasOverlappingRendering(false);
        tileRow2.setOrientation(LinearLayout.HORIZONTAL);

        addSquareActionTile(ctx, tileRow2, 2, "Wi-Fi", "mdi:wifi", Theme.BADGE_CLIMATE,
                false, true, halfGap, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openSystemSettingsScreen(Settings.ACTION_WIFI_SETTINGS);
                    }
                });

        addSquareActionTile(ctx, tileRow2, 3, "系统设置", "mdi:cog", Theme.BADGE_NEUTRAL,
                true, false, halfGap, new OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openSystemSettingsScreen(Settings.ACTION_SETTINGS);
                    }
                });

        LinearLayout.LayoutParams tr2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        tr2Lp.topMargin = halfGap;
        tilesGrid.addView(tileRow2, tr2Lp);

        LinearLayout.LayoutParams leftHalfLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        leftHalfLp.rightMargin = halfGap;
        splitRow.addView(tilesGrid, leftHalfLp);

        // Right half: Dual vertical thick pill sliders (Brightness + Volume)
        LinearLayout slidersColRow = new LinearLayout(ctx);
        slidersColRow.forceHasOverlappingRendering(false);
        slidersColRow.setOrientation(LinearLayout.HORIZONTAL);

        brightnessSlider = new VerticalBrightnessSliderHelper(ctx);
        LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        bLp.rightMargin = halfGap;
        slidersColRow.addView(brightnessSlider.view, bLp);

        volumeSlider = new VerticalVolumeSliderHelper(ctx);
        LinearLayout.LayoutParams volLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        volLp.leftMargin = halfGap;
        slidersColRow.addView(volumeSlider.view, volLp);

        LinearLayout.LayoutParams rightHalfLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        rightHalfLp.leftMargin = halfGap;
        splitRow.addView(slidersColRow, rightHalfLp);

        panelCard.addView(splitRow, splitLp);

        // Section B2: Compact 4-Palette Switcher Strip (42dp height)
        LinearLayout paletteRow = new LinearLayout(ctx);
        paletteRow.forceHasOverlappingRendering(false);
        paletteRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 42f));
        prLp.topMargin = Theme.dp(ctx, 10f);

        int pillGapHalf = Theme.dp(ctx, 3f);
        float pillRadiusPx = Theme.dpf(ctx, 14f);
        int dotSizePx = Theme.dp(ctx, 11f);
        int strokePx = Math.max(1, Theme.dp(ctx, 1f));
        int selPalette = Theme.clampPalette(initialPalette);

        for (int p = 0; p < Theme.PALETTE_COUNT; p++) {
            final int palIndex = p;
            boolean isSelected = (p == selPalette);

            LinearLayout pill = new LinearLayout(ctx);
            pill.forceHasOverlappingRendering(false);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER);
            pill.setClickable(true);
            pill.setPadding(Theme.dp(ctx, 4f), 0, Theme.dp(ctx, 4f), 0);

            GlassDrawable bg = new GlassDrawable(ctx, isSelected,
                    isSelected ? Theme.CARD_ON_WHITE : Theme.CARD_OFF, pillRadiusPx);
            pill.setBackground(bg);

            GlassTouchEffect touch = MotionHelper.attachGlassPress(pill, pillRadiusPx, 0.95f);
            touch.setLightSurface(isSelected && !Theme.isNight());

            final View swatchDot = new View(ctx);
            GradientDrawable swatchBg = Theme.borderedPill(
                    Theme.palettePreviewColor(p),
                    isSelected ? Theme.PILL_BORDER_ACTIVE : Theme.PILL_BORDER,
                    strokePx,
                    dotSizePx * 0.5f);
            swatchDot.setBackground(swatchBg);
            LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(dotSizePx, dotSizePx);
            swLp.rightMargin = Theme.dp(ctx, 5f);
            pill.addView(swatchDot, swLp);

            TextView label = new TextView(ctx);
            label.setText(Theme.paletteShortName(p));
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            label.setTypeface(isSelected ? Fonts.bold(ctx) : Fonts.medium(ctx));
            label.setTextColor(isSelected ? Theme.TEXT_ON_LIGHT : Theme.TEXT_PRIMARY);
            label.setSingleLine(true);
            pill.addView(label);

            pill.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    MotionHelper.popView(swatchDot, 1.18f);
                    if (actionListener != null) {
                        actionListener.onSelectPalette(palIndex);
                    }
                }
            });

            palettePills[p] = pill;
            palettePillBgs[p] = bg;
            palettePillTouches[p] = touch;
            paletteSwatchBgs[p] = swatchBg;
            paletteLabels[p] = label;

            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (p > 0) plp.leftMargin = pillGapHalf;
            if (p < Theme.PALETTE_COUNT - 1) plp.rightMargin = pillGapHalf;
            paletteRow.addView(pill, plp);
        }
        panelCard.addView(paletteRow, prLp);

        // Section B3: Generic Panel Quick Row (HA Setup + Stock Intercom/Apps)
        LinearLayout panelOpsRow = new LinearLayout(ctx);
        panelOpsRow.forceHasOverlappingRendering(false);
        panelOpsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams opsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 40f));
        opsLp.topMargin = Theme.dp(ctx, 8f);

        panelOpsRow.addView(buildFooterPill(ctx, "HA 配置", "mdi:cog", new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissImmediate();
                if (actionListener != null) actionListener.onOpenSetup();
            }
        }), makeFooterPillLp(ctx, false));

        panelOpsRow.addView(buildFooterPill(ctx, "原厂门禁/应用", "mdi:door-open", new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissImmediate();
                if (actionListener != null) actionListener.onOpenApps();
            }
        }), makeFooterPillLp(ctx, true));

        panelCard.addView(panelOpsRow, opsLp);

        // Section C: Bottom Grabber Pill (44 x 4 dp)
        View grabber = new View(ctx);
        grabber.setBackground(Theme.pill(Theme.CC_GRABBER, Theme.dpf(ctx, 2f)));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(Theme.dp(ctx, 44f), Theme.dp(ctx, 4f));
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        glp.topMargin = Theme.dp(ctx, 10f);
        panelCard.addView(grabber, glp);

        updateThemeMode(initialThemeMode);
        syncLiveState();
        applyProgressVisuals();
    }

    private LinearLayout.LayoutParams makeFooterPillLp(Context ctx, boolean leftMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        if (leftMargin) lp.leftMargin = Theme.dp(ctx, 8f);
        return lp;
    }

    private LinearLayout buildFooterPill(Context ctx, String labelText, String iconName, OnClickListener onClick) {
        LinearLayout pill = new LinearLayout(ctx);
        pill.forceHasOverlappingRendering(false);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER);
        pill.setClickable(true);
        float radius = Theme.dpf(ctx, 14f);
        pill.setBackground(new GlassDrawable(ctx, false, Theme.CARD_OFF, radius));
        MotionHelper.attachGlassPress(pill, radius, 0.96f);

        MdiIcons.IconView iv = new MdiIcons.IconView(ctx, iconName, 16, Theme.TEXT_PRIMARY);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Theme.dp(ctx, 16f), Theme.dp(ctx, 16f));
        ilp.rightMargin = Theme.dp(ctx, 6f);
        pill.addView(iv, ilp);

        TextView tv = new TextView(ctx);
        tv.setText(labelText);
        tv.setTextColor(Theme.TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Fonts.semibold(ctx));
        tv.setSingleLine(true);
        pill.addView(tv);

        pill.setOnClickListener(onClick);
        return pill;
    }

    private void addSquareActionTile(Context ctx, LinearLayout row, int index, String title, String iconName,
                                     int badgeColor, boolean marginLeft, boolean marginRight, int gapHalfPx,
                                     OnClickListener onClick) {
        LinearLayout tile = new LinearLayout(ctx);
        tile.forceHasOverlappingRendering(false);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(new GlassDrawable(ctx, false, Theme.CARD_OFF, Theme.dpf(ctx, 18f)));
        tile.setPadding(Theme.dp(ctx, 6f), Theme.dp(ctx, 8f), Theme.dp(ctx, 6f), Theme.dp(ctx, 8f));
        tile.setClickable(true);
        MotionHelper.attachGlassPress(tile, Theme.dpf(ctx, 18f), 0.95f);

        final int csz = Theme.dp(ctx, 40f);
        final FrameLayout badge = new FrameLayout(ctx);
        badge.forceHasOverlappingRendering(false);
        MdiIcons.IconView iv = new MdiIcons.IconView(ctx, iconName, 28, Theme.ICON_ON_ACCENT);
        iv.setActive(true);
        GradientDrawable badgeBg = Theme.pill(iv.isColorMode() ? Theme.ICON_SLOT_ON : badgeColor, csz * 0.5f);
        badge.setBackground(badgeBg);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(csz, csz);
        ilp.gravity = Gravity.CENTER;
        badge.addView(iv, ilp);

        final OnClickListener innerClick = onClick;
        tile.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                MotionHelper.popView(badge, 1.12f);
                if (innerClick != null) innerClick.onClick(v);
            }
        });

        tile.addView(badge, new LinearLayout.LayoutParams(csz, csz));

        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextColor(Theme.TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        tv.setTypeface(Fonts.semibold(ctx));
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tvLp.topMargin = Theme.dp(ctx, 7f);
        tile.addView(tv, tvLp);

        if (index == 0) {
            themeBadgeBg = badgeBg;
            themeIconView = iv;
            themeTitleView = tv;
        } else if (index == 1) {
            reloadIconView = iv;
            reloadTitleView = tv;
        }

        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        if (marginLeft) tlp.leftMargin = gapHalfPx;
        if (marginRight) tlp.rightMargin = gapHalfPx;
        row.addView(tile, tlp);
    }

    public void updateThemeMode(int mode) {
        String icon;
        String label;
        int badgeColor;
        if (mode == 1) {
            icon = "mdi:white-balance-sunny";
            label = "日间主题";
            badgeColor = Theme.BADGE_LIGHT;
        } else if (mode == 2) {
            icon = "mdi:weather-night";
            label = "夜间主题";
            badgeColor = Theme.BADGE_CLIMATE;
        } else {
            icon = "mdi:brightness-6";
            label = "自动主题";
            badgeColor = Theme.BADGE_MEDIA;
        }
        if (themeIconView != null) {
            themeIconView.setIcon(icon);
            themeIconView.setActive(true);
        }
        if (themeBadgeBg != null) {
            boolean useSlot = themeIconView != null && themeIconView.isColorMode();
            themeBadgeBg.setColor(useSlot ? Theme.ICON_SLOT_ON : badgeColor);
        }
        if (themeTitleView != null) {
            themeTitleView.setText(label);
        }
    }

    public void updatePalette(int palette) {
        int sel = Theme.clampPalette(palette);
        Context ctx = getContext();
        int strokePx = Math.max(1, Theme.dp(ctx, 1f));
        for (int p = 0; p < Theme.PALETTE_COUNT; p++) {
            boolean isSelected = (p == sel);
            if (palettePillBgs[p] != null) {
                palettePillBgs[p].setOn(isSelected);
                palettePillBgs[p].setFillColor(isSelected ? Theme.CARD_ON_WHITE : Theme.CARD_OFF);
            }
            if (palettePillTouches[p] != null) {
                palettePillTouches[p].setLightSurface(isSelected && !Theme.isNight());
            }
            if (paletteSwatchBgs[p] != null) {
                paletteSwatchBgs[p].setStroke(strokePx,
                        isSelected ? Theme.PILL_BORDER_ACTIVE : Theme.PILL_BORDER);
            }
            if (paletteLabels[p] != null) {
                paletteLabels[p].setTypeface(isSelected ? Fonts.bold(ctx) : Fonts.medium(ctx));
                paletteLabels[p].setTextColor(isSelected ? Theme.TEXT_ON_LIGHT : Theme.TEXT_PRIMARY);
            }
        }
    }

    private void openSystemSettingsScreen(String action) {
        animateClosed();
        try {
            Intent intent = new Intent(action);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            getContext().startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(getContext(), "无法打开系统页面", Toast.LENGTH_SHORT).show();
        }
    }

    public boolean isOpenOrAnimating() {
        return getVisibility() == VISIBLE && (openProgress > 0.005f || (settleAnim != null && settleAnim.isRunning()) || extPullActive);
    }

    public void updateConnectionState(boolean connected) {
        if (connDotBg != null) {
            connDotBg.setColor(connected ? Theme.BADGE_SECURITY : Theme.BADGE_HEAT);
        }
        if (connText != null) {
            connText.setText(connected ? "HA 在线" : "HA 离线");
        }
    }

    public void syncLiveState() {
        refreshClockAndStatus();
        brightnessSlider.syncFromSystem();
        volumeSlider.syncFromSystem();
    }

    private void refreshClockAndStatus() {
        Date now = new Date();
        clockText.setText(timeFmt.format(now));
        dateText.setText(dateFmt.format(now));
        boolean connected = stateStore != null && stateStore.isConnected();
        updateConnectionState(connected);
    }

    public void beginExternalPull(float downY, float currentY) {
        cancelSettleAnim();
        recycleVelocityTracker();
        velocityTracker = VelocityTracker.obtain();
        extPullActive = true;
        extDownY = downY;

        if (getVisibility() != VISIBLE) {
            setVisibility(VISIBLE);
            syncLiveState();
            startClockTick();
        }
        float raw = Math.max(0f, (currentY - extDownY) / dragRangePx);
        openProgress = applyRubberBand(raw);
        applyProgressVisuals();
    }

    public void handleExternalPullEvent(MotionEvent ev) {
        if (!extPullActive) return;
        if (velocityTracker != null) {
            velocityTracker.addMovement(ev);
        }
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) {
            float raw = Math.max(0f, (ev.getY() - extDownY) / dragRangePx);
            openProgress = applyRubberBand(raw);
            applyProgressVisuals();
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            extPullActive = false;
            float vy = 0f;
            if (velocityTracker != null) {
                velocityTracker.computeCurrentVelocity(1000);
                vy = velocityTracker.getYVelocity();
            }
            recycleVelocityTracker();

            boolean open;
            long dur;
            if (action == MotionEvent.ACTION_CANCEL) {
                open = false;
                dur = NORMAL_SETTLE_MS;
            } else if (vy > flingVelPxPerSec) {
                open = true;
                dur = FLING_SETTLE_MS;
            } else if (vy < -flingVelPxPerSec) {
                open = false;
                dur = FLING_SETTLE_MS;
            } else {
                open = openProgress >= 0.28f;
                dur = NORMAL_SETTLE_MS;
            }
            animateToProgress(open ? 1f : 0f, dur);
        }
    }

    public void showImmediateOpen() {
        cancelSettleAnim();
        extPullActive = false;
        intTracking = false;
        intDragging = false;
        recycleVelocityTracker();
        openProgress = 1f;
        setVisibility(VISIBLE);
        syncLiveState();
        startClockTick();
        applyProgressVisuals();
    }

    public void animateOpen() {
        cancelSettleAnim();
        extPullActive = false;
        if (getVisibility() != VISIBLE) {
            openProgress = 0f;
            setVisibility(VISIBLE);
            syncLiveState();
            startClockTick();
            applyProgressVisuals();
        }
        animateToProgress(1f, NORMAL_SETTLE_MS);
    }

    public void animateClosed() {
        extPullActive = false;
        intTracking = false;
        intDragging = false;
        recycleVelocityTracker();
        if (getVisibility() != VISIBLE && openProgress <= 0.001f) {
            return;
        }
        animateToProgress(0f, NORMAL_SETTLE_MS);
    }

    public void dismissImmediate() {
        cancelSettleAnim();
        extPullActive = false;
        intTracking = false;
        intDragging = false;
        recycleVelocityTracker();
        stopClockTick();
        openProgress = 0f;
        applyProgressVisuals();
        setVisibility(GONE);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (getVisibility() != VISIBLE || openProgress <= 0.05f || extPullActive) {
            return false;
        }
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                intDownX = ev.getX();
                intDownY = ev.getY();
                intTracking = true;
                intDragging = false;
                return false;

            case MotionEvent.ACTION_MOVE:
                if (!intTracking) return false;
                float dx = ev.getX() - intDownX;
                float dy = ev.getY() - intDownY;
                float absDx = Math.abs(dx);
                float absDy = Math.abs(dy);
                if (absDy > dragSlopPx && absDy > 1.35f * absDx) {
                    intDragging = true;
                    cancelSettleAnim();
                    intAnchorY = ev.getY();
                    intAnchorProgress = openProgress;
                    recycleVelocityTracker();
                    velocityTracker = VelocityTracker.obtain();
                    velocityTracker.addMovement(ev);
                    return true;
                }
                if (absDx > dragSlopPx && absDx > absDy) {
                    intTracking = false;
                }
                return false;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                intTracking = false;
                return false;
        }
        return false;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (getVisibility() != VISIBLE || extPullActive) {
            return false;
        }
        if (velocityTracker != null) {
            velocityTracker.addMovement(ev);
        }
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                return true;
            case MotionEvent.ACTION_MOVE:
                if (intDragging) {
                    float raw = Math.max(0f, intAnchorProgress + (ev.getY() - intAnchorY) / dragRangePx);
                    openProgress = applyRubberBand(raw);
                    applyProgressVisuals();
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (intDragging) {
                    intDragging = false;
                    intTracking = false;
                    float vy = 0f;
                    if (velocityTracker != null) {
                        velocityTracker.computeCurrentVelocity(1000);
                        vy = velocityTracker.getYVelocity();
                    }
                    recycleVelocityTracker();
                    boolean open;
                    long dur;
                    if (vy < -flingVelPxPerSec) {
                        open = false;
                        dur = FLING_SETTLE_MS;
                    } else if (vy > flingVelPxPerSec) {
                        open = true;
                        dur = FLING_SETTLE_MS;
                    } else {
                        open = openProgress >= 0.72f;
                        dur = NORMAL_SETTLE_MS;
                    }
                    animateToProgress(open ? 1f : 0f, dur);
                    return true;
                }
                intTracking = false;
                recycleVelocityTracker();
                return false;
        }
        return super.onTouchEvent(ev);
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelSettleAnim();
        stopClockTick();
        handler.removeCallbacksAndMessages(null);
        recycleVelocityTracker();
        super.onDetachedFromWindow();
    }

    private float applyRubberBand(float raw) {
        if (raw <= 1f) return Math.max(0f, raw);
        float extra = raw - 1f;
        return 1f + 0.35f * (1f - 1f / (1f + extra * 2.2f));
    }

    private void applyProgressVisuals() {
        float clamped = Math.max(0f, Math.min(1f, openProgress));
        scrimView.setAlpha(clamped);

        float panelH = panelCard.getHeight();
        float travelPx = panelH > 0f ? (panelH + topMarginPx) : defaultTravelPx;

        if (openProgress <= 1f) {
            panelCard.setTranslationY(-(1f - clamped) * travelPx);
            panelCard.setScaleX(1f);
            panelCard.setScaleY(1f);
            panelCard.setAlpha(Math.min(1f, 0.2f + 0.8f * (clamped / 0.30f)));
        } else {
            float overFrac = Math.min(1f, (openProgress - 1f) / 0.35f);
            panelCard.setTranslationY(overFrac * overscrollMaxPx);
            panelCard.setScaleX(1f);
            panelCard.setScaleY(1f);
            panelCard.setAlpha(1f);
        }
    }

    private void animateToProgress(final float target, long durationMs) {
        cancelSettleAnim();
        if (Math.abs(openProgress - target) < 0.005f) {
            openProgress = target;
            applyProgressVisuals();
            if (target <= 0f) {
                stopClockTick();
                setVisibility(GONE);
            }
            return;
        }
        settleAnim = ValueAnimator.ofFloat(openProgress, target);
        settleAnim.setDuration(durationMs);
        settleAnim.setInterpolator(MotionHelper.APPLE_EASE);
        settleAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                openProgress = (Float) animation.getAnimatedValue();
                applyProgressVisuals();
            }
        });
        settleAnim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled = false;

            @Override
            public void onAnimationCancel(Animator animation) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                settleAnim = null;
                if (!cancelled && target <= 0f && !extPullActive) {
                    stopClockTick();
                    setVisibility(GONE);
                }
            }
        });
        settleAnim.start();
    }

    private void cancelSettleAnim() {
        if (settleAnim != null) {
            settleAnim.cancel();
            settleAnim = null;
        }
    }

    private void recycleVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    private void startClockTick() {
        handler.removeCallbacks(clockTick);
        handler.postDelayed(clockTick, CLOCK_TICK_MS);
    }

    private void stopClockTick() {
        handler.removeCallbacks(clockTick);
    }

    // ==================== Vertical Brightness & Volume Helpers ====================

    private final class VerticalBrightnessSliderHelper {
        final VerticalControlSliderView view;
        private final Context appCtx;
        private final KioskRuntime runtime;
        private final AwakePresenceBrightnessController brightCtrl;
        private int hwBrightness;

        VerticalBrightnessSliderHelper(Context ctx) {
            this.appCtx = ctx.getApplicationContext();
            this.runtime = KioskRuntime.get(ctx);
            this.brightCtrl = runtime.getPresenceBrightnessController();
            this.hwBrightness = StandbyBrightnessController.defaultAwake(this.appCtx);
            this.view = new VerticalControlSliderView(
                    ctx,
                    "亮度",
                    "mdi:brightness-6",
                    null,
                    Theme.BADGE_LIGHT_ON,
                    Theme.ICON_ON_ACCENT,
                    Theme.CARD_LIGHT_FILL_ON,
                    Theme.CARD_LIGHT_EDGE,
                    new VerticalControlSliderView.Callback() {
                        @Override
                        public void onFractionChanged(float frac, boolean committed) {
                            int minB = StandbyBrightnessController.minAwake(appCtx);
                            int maxB = StandbyBrightnessController.maxAwake(appCtx);
                            int span = Math.max(1, maxB - minB);
                            int nextHw = minB + Math.round(frac * span);
                            if (nextHw != hwBrightness || committed) {
                                hwBrightness = nextHw;
                                runtime.setUserAwakeBrightness(nextHw, committed);
                                updateLabels();
                            }
                        }

                        @Override
                        public void onIconClicked() {
                        }
                    }
            );
        }

        void syncFromSystem() {
            hwBrightness = brightCtrl.getCurrentTargetBrightness();
            int minB = StandbyBrightnessController.minAwake(appCtx);
            int maxB = StandbyBrightnessController.maxAwake(appCtx);
            float span = Math.max(1, maxB - minB);
            float frac = Math.max(0f, Math.min(1f, (hwBrightness - minB) / span));
            view.setProgressFraction(frac);
            updateLabels();
        }

        private void updateLabels() {
            int minB = StandbyBrightnessController.minAwake(appCtx);
            int maxB = StandbyBrightnessController.maxAwake(appCtx);
            int span = Math.max(1, maxB - minB);
            int pct = Math.max(0, Math.min(100, Math.round((hwBrightness - minB) * 100f / span)));
            view.setValueText(pct, false);
        }
    }

    private final class VerticalVolumeSliderHelper {
        final VerticalControlSliderView view;
        private int maxVol;
        private int curVol;
        private int lastNonZeroVol;

        VerticalVolumeSliderHelper(Context ctx) {
            int max = audioManager != null ? audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : 100;
            this.maxVol = max > 0 ? max : 15;
            this.lastNonZeroVol = Math.max(1, Math.round(this.maxVol * 0.35f));
            this.view = new VerticalControlSliderView(
                    ctx,
                    "音量",
                    "mdi:volume-high",
                    "mdi:volume-off",
                    Theme.BADGE_COVER_ON,
                    Theme.ICON_ON_ACCENT,
                    Theme.CARD_COOL_FILL_ON,
                    Theme.CARD_COVER_EDGE,
                    new VerticalControlSliderView.Callback() {
                        @Override
                        public void onFractionChanged(float frac, boolean committed) {
                            int next = Math.max(0, Math.min(maxVol, Math.round(frac * maxVol)));
                            if (next != curVol) {
                                applyVolume(next);
                            }
                        }

                        @Override
                        public void onIconClicked() {
                            if (curVol > 0) {
                                lastNonZeroVol = curVol;
                                applyVolume(0);
                            } else {
                                int restore = Math.max(1, Math.min(maxVol, lastNonZeroVol));
                                applyVolume(restore);
                            }
                            view.popIcon();
                            view.setProgressFraction(maxVol > 0 ? (curVol / (float) maxVol) : 0f);
                        }
                    }
            );
        }

        void syncFromSystem() {
            if (audioManager != null) {
                int max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                if (max > 0) maxVol = max;
                curVol = Math.max(0, Math.min(maxVol, audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)));
                if (curVol > 0) lastNonZeroVol = curVol;
            }
            view.setProgressFraction(maxVol > 0 ? (curVol / (float) maxVol) : 0f);
            updateLabels();
        }

        private void applyVolume(int vol) {
            curVol = Math.max(0, Math.min(maxVol, vol));
            if (curVol > 0) lastNonZeroVol = curVol;
            if (audioManager != null) {
                try {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, curVol, 0);
                } catch (Exception ignored) {
                }
            }
            updateLabels();
        }

        private void updateLabels() {
            int pct = maxVol > 0 ? Math.round(curVol * 100f / maxVol) : 0;
            boolean muted = curVol <= 0;
            view.setValueText(pct, muted);
        }
    }

    // ==================== Zero-clipPath Pure-Canvas Vertical Pill Slider ====================

    private static final class VerticalControlSliderView extends View {
        interface Callback {
            void onFractionChanged(float frac, boolean committed);
            void onIconClicked();
        }

        private static final int MODE_IDLE = 0;
        private static final int MODE_PENDING = 1;
        private static final int MODE_DRAGGING = 2;

        private final String label;
        private final Callback callback;
        private final int activeBadgeColor;
        private final int activeIconTint;
        private final float density;
        private final float cornerRadius;
        private final float dragSlopPx;
        private final float circleRadiusPx;

        private final GlassTouchEffect glassTouch;
        private final boolean isColorIcon;
        private final Bitmap primaryIconBmp;
        private final Bitmap altIconBmp;
        private final Bitmap primaryColorBmp;
        private final Bitmap mutedColorBmp;

        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edgeLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint colorIconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final TextPaint labelPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint pctPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

        private final RectF cardRect = new RectF();
        private final RectF borderRect = new RectF();
        private float cachedFillH = 0f;
        private float iconScale = 1f;
        private ValueAnimator popAnim;

        private float fillFrac = 0f;
        private boolean muted = false;
        private int lastPct = -1;
        private String cachedPctText = "0%";

        private int touchMode = MODE_IDLE;
        private float downY = 0f;
        private float dragAnchorY = 0f;
        private float startFrac = 0f;

        VerticalControlSliderView(Context ctx, String label, String iconName, String altIconName,
                                  int activeBadgeColor, int activeIconTint, int fillColor, int edgeColor,
                                  Callback callback) {
            super(ctx);
            this.label = label;
            this.callback = callback;
            this.activeBadgeColor = activeBadgeColor;
            this.activeIconTint = activeIconTint;
            this.density = ctx.getResources().getDisplayMetrics().density;
            this.cornerRadius = Theme.dpf(ctx, 20f);
            this.dragSlopPx = Theme.dpf(ctx, 6f);
            this.circleRadiusPx = Theme.dpf(ctx, 17f);
            this.glassTouch = new GlassTouchEffect(this);

            this.isColorIcon = MdiIcons.hasColorIcon(ctx, iconName);
            float iconPx = Theme.dpf(ctx, 20f);
            this.primaryIconBmp = MdiIcons.getAlphaBitmap(ctx, iconName, iconPx);
            this.altIconBmp = (altIconName != null) ? MdiIcons.getAlphaBitmap(ctx, altIconName, iconPx) : null;
            if (this.isColorIcon) {
                float colorPx = Theme.dpf(ctx, 25f);
                this.primaryColorBmp = MdiIcons.getColorBitmap(ctx, iconName, colorPx);
                this.mutedColorBmp = MdiIcons.getColorOffBitmap(ctx, iconName, colorPx);
            } else {
                this.primaryColorBmp = null;
                this.mutedColorBmp = null;
            }

            bgPaint.setStyle(Paint.Style.FILL);
            bgPaint.setColor(Theme.CARD_OFF);

            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, density));

            fillPaint.setStyle(Paint.Style.FILL);
            fillPaint.setColor(fillColor);
            edgeLinePaint.setStyle(Paint.Style.STROKE);
            edgeLinePaint.setStrokeWidth(1.5f * density);
            edgeLinePaint.setColor(edgeColor);
            circlePaint.setStyle(Paint.Style.FILL);

            labelPaint.setColor(Theme.TEXT_PRIMARY);
            labelPaint.setTextSize(11.5f * density);
            labelPaint.setTextAlign(Paint.Align.CENTER);
            labelPaint.setTypeface(Fonts.semibold(ctx));

            pctPaint.setColor(Theme.TEXT_PRIMARY);
            pctPaint.setTextSize(14f * density);
            pctPaint.setTextAlign(Paint.Align.CENTER);
            pctPaint.setTypeface(Fonts.bold(ctx));
            Fonts.numeric(pctPaint);

            setClickable(true);
            forceHasOverlappingRendering(false);
        }

        @Override
        public boolean hasOverlappingRendering() {
            return false;
        }

        private void updateFillMetrics() {
            cachedFillH = getHeight() * fillFrac;
        }

        void popIcon() {
            popAnim = MotionHelper.animatePop(popAnim, new MotionHelper.FloatConsumer() {
                @Override
                public void onValue(float val) {
                    iconScale = val;
                    invalidate();
                }
            });
        }

        void setProgressFraction(float frac) {
            float clamped = Math.max(0f, Math.min(1f, frac));
            if (Math.abs(clamped - fillFrac) > 0.001f) {
                fillFrac = clamped;
                updateFillMetrics();
                invalidate();
            }
        }

        void setValueText(int pct, boolean muted) {
            boolean dirty = false;
            if (pct != this.lastPct) {
                this.lastPct = pct;
                this.cachedPctText = pct + "%";
                dirty = true;
            }
            if (muted != this.muted) {
                this.muted = muted;
                dirty = true;
            }
            if (dirty) {
                invalidate();
            }
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            cardRect.set(0f, 0f, w, h);
            float inset = Math.max(0.5f, 0.5f * density);
            borderRect.set(inset, inset, Math.max(inset, w - inset), Math.max(inset, h - inset));
            if (h > 0) {
                borderPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, h,
                        Theme.RIM_OFF_TOP, Theme.RIM_OFF_BOTTOM,
                        Shader.TileMode.CLAMP));
            }
            updateFillMetrics();
        }

        @Override
        protected void onDetachedFromWindow() {
            if (popAnim != null) {
                popAnim.cancel();
                popAnim = null;
            }
            glassTouch.cancelImmediate();
            animate().cancel();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float r = Math.min(cornerRadius, w * 0.5f);
            canvas.drawRoundRect(cardRect, r, r, bgPaint);

            float fillH = cachedFillH;
            float fillTop = h - fillH;
            if (fillH > 1f) {
                if (fillH >= h - 1f) {
                    canvas.drawRoundRect(cardRect, r, r, fillPaint);
                } else {
                    int sFill = canvas.save();
                    canvas.clipRect(0f, fillTop, w, h);
                    canvas.drawRoundRect(cardRect, r, r, fillPaint);
                    canvas.restoreToCount(sFill);
                    if (fillTop > r && fillTop < h - r) {
                        canvas.drawLine(density, fillTop, w - density, fillTop, edgeLinePaint);
                    }
                }
            }

            float cx = w * 0.5f;
            float lY = 20f * density - (labelPaint.ascent() + labelPaint.descent()) * 0.5f;
            float pY = 39f * density - (pctPaint.ascent() + pctPaint.descent()) * 0.5f;

            if (fillH <= 1f) {
                drawSliderTexts(canvas, cx, lY, pY, false);
            } else if (fillH >= h - 1f) {
                drawSliderTexts(canvas, cx, lY, pY, true);
            } else {
                int sUnfilled = canvas.save();
                canvas.clipRect(0f, 0f, w, fillTop);
                drawSliderTexts(canvas, cx, lY, pY, false);
                canvas.restoreToCount(sUnfilled);

                int sFilled = canvas.save();
                canvas.clipRect(0f, fillTop, w, h);
                drawSliderTexts(canvas, cx, lY, pY, true);
                canvas.restoreToCount(sFilled);
            }

            float circleR = circleRadiusPx;
            float circleCy = h - 14f * density - circleR;
            boolean useColor = isColorIcon && primaryColorBmp != null;
            circlePaint.setColor(useColor
                    ? (muted ? Theme.ICON_SLOT_OFF : Theme.ICON_SLOT_ON)
                    : (muted ? Theme.ICON_CIRCLE_OFF : activeBadgeColor));
            Bitmap bmp = useColor
                    ? ((muted && mutedColorBmp != null) ? mutedColorBmp : primaryColorBmp)
                    : ((muted && altIconBmp != null) ? altIconBmp : primaryIconBmp);
            Paint icoP = useColor ? colorIconPaint : iconPaint;
            if (!useColor) {
                iconPaint.setColor(muted ? Theme.TEXT_SECONDARY : activeIconTint);
            }
            if (Math.abs(iconScale - 1f) > 0.002f) {
                int sIco = canvas.save();
                canvas.scale(iconScale, iconScale, cx, circleCy);
                canvas.drawCircle(cx, circleCy, circleR, circlePaint);
                MdiIcons.drawBitmapCentered(canvas, bmp, cx, circleCy, icoP);
                canvas.restoreToCount(sIco);
            } else {
                canvas.drawCircle(cx, circleCy, circleR, circlePaint);
                MdiIcons.drawBitmapCentered(canvas, bmp, cx, circleCy, icoP);
            }

            float borderR = Math.max(0f, r - 0.5f * density);
            canvas.drawRoundRect(borderRect, borderR, borderR, borderPaint);

            glassTouch.setLightSurface(fillFrac > 0.55f && !Theme.isNight());
            glassTouch.draw(canvas, cardRect, r);
        }

        private void drawSliderTexts(Canvas canvas, float cx, float lY, float pY, boolean darkOnFill) {
            labelPaint.setColor(darkOnFill ? Theme.TEXT_DARK_SECONDARY : Theme.TEXT_SECONDARY);
            pctPaint.setColor(darkOnFill ? Theme.TEXT_DARK_PRIMARY : Theme.TEXT_PRIMARY);
            canvas.drawText(label, cx, lY, labelPaint);
            canvas.drawText(cachedPctText, cx, pY, pctPaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            float x = ev.getX();
            float y = ev.getY();

            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    downY = y;
                    startFrac = fillFrac;
                    touchMode = MODE_PENDING;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    glassTouch.onDown(x, y);
                    animate().cancel();
                    animate().scaleX(0.985f).scaleY(0.985f).setDuration(75L).setInterpolator(MotionHelper.DECEL).start();
                    return true;

                case MotionEvent.ACTION_MOVE:
                    if (touchMode == MODE_PENDING) {
                        glassTouch.onMove(x, y);
                        float absDy = Math.abs(y - downY);
                        if (absDy > dragSlopPx) {
                            touchMode = MODE_DRAGGING;
                            dragAnchorY = y;
                            animate().cancel();
                            animate().scaleX(1.012f).scaleY(1.012f).setDuration(120L).setInterpolator(MotionHelper.DECEL).start();
                            return true;
                        }
                        return true;
                    }
                    if (touchMode == MODE_DRAGGING) {
                        glassTouch.onMove(x, y);
                        float effectiveH = Math.max(1f, getHeight() * 0.78f);
                        float nextFrac = Math.max(0f, Math.min(1f, startFrac + (dragAnchorY - y) / effectiveH));
                        if (Math.abs(nextFrac - fillFrac) > 0.002f) {
                            fillFrac = nextFrac;
                            updateFillMetrics();
                            invalidate();
                        }
                        callback.onFractionChanged(fillFrac, false);
                        return true;
                    }
                    return false;

                case MotionEvent.ACTION_UP:
                    glassTouch.onUp();
                    animate().cancel();
                    animate().scaleX(1f).scaleY(1f).setDuration(170L).setInterpolator(MotionHelper.DECEL).start();
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    if (touchMode == MODE_DRAGGING) {
                        touchMode = MODE_IDLE;
                        callback.onFractionChanged(fillFrac, true);
                        return true;
                    } else if (touchMode == MODE_PENDING) {
                        touchMode = MODE_IDLE;
                        float iconHitTop = getHeight() - (14f + 34f + 16f) * density;
                        if (downY >= iconHitTop) {
                            callback.onIconClicked();
                        }
                        return true;
                    }
                    touchMode = MODE_IDLE;
                    return false;

                case MotionEvent.ACTION_CANCEL:
                    glassTouch.onCancel();
                    animate().cancel();
                    animate().scaleX(1f).scaleY(1f).setDuration(150L).setInterpolator(MotionHelper.DECEL).start();
                    if (touchMode == MODE_DRAGGING) {
                        callback.onFractionChanged(fillFrac, true);
                    }
                    touchMode = MODE_IDLE;
                    if (getParent() != null) {
                        getParent().requestDisallowInterceptTouchEvent(false);
                    }
                    return true;
            }
            return super.onTouchEvent(ev);
        }
    }
}
