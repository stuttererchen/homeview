package io.github.stuttererchen.homeview.standby;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.stuttererchen.homeview.ui.AuroraWallpaper;
import io.github.stuttererchen.homeview.ui.Fonts;
import io.github.stuttererchen.homeview.ui.MdiIcons;
import io.github.stuttererchen.homeview.ui.SvgPathParser;
import io.github.stuttererchen.homeview.ui.Theme;

/**
 * Minimalist Warm-Apricot Editorial StandBy Canvas (v5.48):
 * - Full-bleed matte warm-apricot backdrop (#DFAB73 -> #D49B62) by day,
 *   deep cozy espresso-amber dark (#130B07) at night (22:30-07:00).
 * - Left column: 3 vertically swipeable clocks (Editorial Hero, Giant Stacked Poster,
 *   Braun Minimalist Analog Dial) with zero outer box and calm climate footer.
 * - Right column: 416u x 416u seamless 2x2 matte squircle tiles that dynamically
 *   incorporate Live Activities (Appliances + Media) and Multi-Room/AQI via vertical swipe.
 * - Zero fullscreen FBO / BlurMaskFilter / ShadowLayer (Layers Total == 0.00 KB on M10).
 */
public final class StandbyView extends View {
    public interface OnWakeRequestedListener {
        void onWakeRequested(String targetEntityId, String targetTitle, String targetIcon,
                             float sourceCenterX, float sourceCenterY);
    }

    public interface TransitionListener {
        void onLockBackdropOpaque();
        void onLockCompleted();
        void onUnlockStarted(String targetEntityId, String targetTitle, String targetIcon,
                             float sourceCenterX, float sourceCenterY, boolean wasInterruptedLock);
        void onUnlockCompleted();
    }

    private static final long ENTRANCE_MS = 420L;
    private static final long LOCK_ANIM_MS = 460L;
    private static final long UNLOCK_ANIM_MS = 320L;
    private static final long WAKE_RIPPLE_MS = 180L;
    private static final long STACK_ANIM_MS = 520L;
    private static final long SETTLE_MS = 280L;
    private static final long FLING_SETTLE_MS = 210L;
    private static final float RIGHT_FLIP_MAX_TILT_RAD = (float) Math.toRadians(32.0);
    private static final float RIGHT_SPRING_OMEGA = 16.5f;
    private static final float RIGHT_SPRING_OMEGA_MAX = 32.0f;
    private static final float RIGHT_SPRING_MAX_VEL = 7.5f;
    private static final float RIGHT_SPRING_MAX_SEC = 0.72f;
    private static final long PRESS_GLOW_MS = 85L;
    private static final long PRESS_DEPTH_IN_MS = 90L;
    private static final long PRESS_DEPTH_OUT_MS = 140L;
    private static final long LIVE_ROTATE_MS = 10_000L;
    private static final long OCCUPIED_SWEEP_MS = 50L;
    private static final long LIVE_ACTIVE_MS = 33L;

    private static final int TRANS_HIDDEN = 0;
    private static final int TRANS_LOCKING = 1;
    private static final int TRANS_LOCKED = 2;
    private static final int TRANS_UNLOCKING = 3;
    private static final int TRANS_PULLING = 4;

    private static final int TOUCH_NONE = 0;
    private static final int TOUCH_PRESSED_RIGHT = 1;
    private static final int TOUCH_DRAG_RIGHT = 2;
    private static final int TOUCH_CANCELLED = 3;
    private static final int TOUCH_PRESSED_LEFT = 4;
    private static final int TOUCH_DRAG_LEFT = 5;

    private static final String PREF_STANDBY = "standby_prefs";
    private static final String KEY_CLOCK_STYLE = "clock_style_v3";
    private static final int CLOCK_STYLE_COUNT = 3;

    // Virtual design grid matching M10 1440x720 @ 1.5x (960 x 480)
    private static final float REF_W = 960f;
    private static final float REF_H = 480f;

    // Multi-palette Daytime / Night tokens (initialized via applyPaletteColors)
    private int activePalette = Theme.PALETTE_APRICOT;
    private int DAY_BG_TOP;
    private int DAY_BG_BOT;
    private int DAY_INK_PRIMARY;
    private int DAY_INK_IVORY;
    private int DAY_INK_SECONDARY;
    private int DAY_INK_IVORY_SEC;
    private int DAY_INK_CREAM;
    private int DAY_TILE_CALM;
    private int DAY_TILE_ACTIVE;
    private int DAY_TILE_ALERT;
    private int DAY_INK_ALERT_ON_TILE;
    private int DAY_INK_ALERT_TEXT;
    private int DAY_DIAL_BG;
    private int DAY_SEC_HAND;
    private int DAY_LIVE_TRACK;
    private int DAY_ACCENT_ACTIVE;
    private int DAY_ACCENT_PAUSED;
    private int DAY_ACCENT_DONE;
    private int DAY_ACCENT_MEDIA;

    private int NIGHT_BG;
    private int NIGHT_INK_PRIMARY;
    private int NIGHT_INK_IVORY;
    private int NIGHT_INK_SECONDARY;
    private int NIGHT_INK_CREAM;
    private int NIGHT_TILE_CALM;
    private int NIGHT_TILE_ACTIVE;
    private int NIGHT_TILE_LIVE;
    private int NIGHT_TILE_ALERT;
    private int NIGHT_INK_ALERT;
    private int NIGHT_DIAL_BG;
    private int NIGHT_SEC_HAND;
    private int NIGHT_LIVE_TRACK;
    private int NIGHT_ACCENT;
    private int NIGHT_BORDER_SUBTLE;

    private int dayInkRgb;
    private int nightInkRgb;
    private int daySlotOn;
    private int nightSlotOn;

    private int[] AQI_WARM_COLORS = {
            0xFF5B7A3B, 0xFFB8862D, 0xFFC76728, 0xFFB83628
    };
    private static final float[] AQI_WARM_POS = {0f, 0.34f, 0.68f, 1f};

    private int[] AQI_NIGHT_COLORS = {
            0xFF3E2918, 0xFF7A4B28, 0xFFD99352
    };
    private static final float[] AQI_NIGHT_POS = {0f, 0.55f, 1f};

    private static final String[] TWO_DIGITS = new String[60];
    static {
        for (int i = 0; i < 60; i++) {
            TWO_DIGITS[i] = (i < 10 ? "0" : "") + i;
        }
    }

    // Embedded crisp 24x24 Material paths
    private static final String PATH_LOCK =
            "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1s3.1 1.39 3.1 3.1v2z";
    private static final String PATH_LOCK_OPEN =
            "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6h2c0-1.66 1.34-3 3-3s3 1.34 3 3v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z";
    private static final String PATH_LIGHTBULB =
            "M9 21c0 .55.45 1 1 1h4c.55 0 1-.45 1-1v-1H9v1zm3-19C8.14 2 5 5.14 5 9c0 2.38 1.19 4.47 3 5.74V17c0 .55.45 1 1 1h6c.55 0 1-.45 1-1v-2.26c1.81-1.27 3-3.36 3-5.74 0-3.86-3.14-7-7-7z";
    private static final String PATH_CURTAINS =
            "M20 19V3H4v16H2v2h20v-2h-2zM11 5v14H6V5h5zm2 0h5v14h-5V5z";
    private static final String PATH_SNOWFLAKE =
            "M22 11h-4.17l3.24-3.24-1.41-1.42L15 11h-2V9l4.66-4.66-1.42-1.41L13 6.17V2h-2v4.17L7.76 2.93 6.34 4.34 11 9v2H9L4.34 6.34 2.93 7.76 6.17 11H2v2h4.17l-3.24 3.24 1.41 1.42L9 13h2v2l-4.66 4.66 1.42 1.41L11 17.83V22h2v-4.17l3.24 3.24 1.42-1.41L13 15v-2h2l4.66 4.66 1.41-1.42L17.83 13H22z";
    private static final String PATH_WASHER =
            "M18 2.01L6 2c-1.11 0-2 .89-2 2v16c0 1.11.89 2 2 2h12c1.11 0 2-.89 2-2V4c0-1.11-.89-1.99-2-1.99zM10 4c.55 0 1 .45 1 1s-.45 1-1 1-1-.45-1-1 .45-1 1-1zM7 4c.55 0 1 .45 1 1s-.45 1-1 1-1-.45-1-1 .45-1 1-1zm5 16c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zm0-8c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z";
    private static final String PATH_DISHWASHER =
            "M18 2H6c-1.1 0-2 .9-2 2v16c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm-6 15c-2.21 0-4-1.79-4-4s1.79-4 4-4 4 1.79 4 4-1.79 4-4 4zm5-10H7V4h10v3z";
    private static final String PATH_VACUUM =
            "M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 4c1.93 0 3.5 1.57 3.5 3.5S13.93 13 12 13s-3.5-1.57-3.5-3.5S10.07 6 12 6zm0 13c-3.31 0-6-1.79-6-4h12c0 2.21-2.69 4-6 4z";
    private static final String PATH_PURIFIER =
            "M14.5 17c0 1.65-1.35 3-3 3s-3-1.35-3-3h2c0 .55.45 1 1 1s1-.45 1-1-.45-1-1-1H2v-2h9.5c1.65 0 3 1.35 3 3zM19 6.5C19 4.57 17.43 3 15.5 3S12 4.57 12 6.5h2c0-.83.67-1.5 1.5-1.5s1.5.67 1.5 1.5S16.33 8 15.5 8H2v2h13.5c1.93 0 3.5-1.57 3.5-3.5zm-.5 4.5H2v2h16.5c.83 0 1.5.67 1.5 1.5s-.67 1.5-1.5 1.5v2c1.93 0 3.5-1.57 3.5-3.5S20.43 11 18.5 11z";
    private static final String PATH_RICE_COOKER =
            "M8 1.5C6.15 1.5 4.65 3 4.65 4.85C4.65 6.7 6.15 8.2 8 8.2H9.53C9.92 8.2 10.29 8.3 10.61 8.5H12.63C12.05 7.45 10.86 6.75 9.53 6.75H8C7 6.75 6.15 5.77 6.15 4.75C6.15 3.73 7 3 8 3V1.5M12.85 2C12.85 3 12 3.85 11 3.85V5.35C12.92 5.35 14.5 6.7 14.89 8.5H16.42C16.12 6.67 14.96 5.15 13.35 4.38C13.97 3.77 14.35 2.93 14.35 2H12.85M3 10V12H5V19C5 20.11 5.9 21 7 21H17C18.11 21 19 20.11 19 19V12H21V10H3Z";

    private final StandbyModel model;
    private final Typeface numTypeface;
    private final Typeface textTypeface;
    private final Typeface textBoldTypeface;
    private final Typeface roundedBoldTypeface;
    private final Typeface roundedHeavyTypeface;

    // Scale unit & layout bounds
    private float u = 1.5f;
    private float offX = 0f;
    private float offY = 0f;
    private int viewW = 0;
    private int viewH = 0;

    // Left / Right Editorial Geometry
    private final RectF leftAreaRect = new RectF();
    private final RectF rightAreaRect = new RectF();
    private final RectF rowTopRect = new RectF();
    private final RectF rowBotRect = new RectF();
    private final RectF tileTLRect = new RectF();
    private final RectF tileTRRect = new RectF();
    private final RectF tileBLRect = new RectF();
    private final RectF tileBRRect = new RectF();
    private final RectF dialRect = new RectF();
    private float dialCx, dialCy, dialR;
    private float sunCx, sunCy, sunR;

    private final RectF scratchRect = new RectF();
    private final RectF barRect = new RectF();
    private final RectF iconBoxRect = new RectF();
    private final RectF secTrackRect = new RectF();
    private final RectF secFillRect = new RectF();

    // Analog clock ticks & numerals
    private final float[] tickX1 = new float[60];
    private final float[] tickY1 = new float[60];
    private final float[] tickX2 = new float[60];
    private final float[] tickY2 = new float[60];
    private final float[] numX = new float[12];
    private final float[] numY = new float[12];
    private final String[] numLabels = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12"};

    // Pre-rasterized GPU ALPHA_8 icon bitmaps, Nano Banana color bitmaps & hero art
    private final Map<String, Bitmap> iconBitmaps = new HashMap<>();
    private final Map<String, Bitmap> colorIconBitmaps = new HashMap<>();
    private final StandbyConsoleArt consoleArt = new StandbyConsoleArt();
    private final Path crescentPath = new Path();
    private int tileIconDim = 51;
    private int liveIconDim = 36;
    private int liveHeroIconDim = 48;
    private int envHeaderIconDim = 36;
    private int roomCellIconDim = 39;
    private int weatherIconDim = 54;

    // Analog dial static cache (only cache needed; all editorial rects render directly on GPU)
    private Bitmap dialFaceBmp;
    private Canvas dialFaceCanvas;
    private float dialBmpLeft, dialBmpTop;
    private boolean dirtyDial = true;
    private int dialBuiltNightState = -1;

    // Reusable combined Live Activities list (Appliances + Media)
    private final List<StandbyModel.LiveActivityItem> combinedLive = new ArrayList<>(8);

    // Preallocated paints (zero allocations in onDraw)
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint bgPaint = new Paint();
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint capPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rippleFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rippleRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint aqiPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint numPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint clockPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    // Prebuilt shaders
    private Shader aqiBarWarmShader;
    private Shader aqiBarNightShader;
    private Shader liveSheenShader;
    private Bitmap dayBgBmp;
    private final RectF fullViewRect = new RectF();
    private final RadialGradient wakeGlowDayShader;
    private RadialGradient wakeGlowNightShader;
    private final RadialGradient wakeRimDayShader;
    private RadialGradient wakeRimNightShader;
    private final Matrix wakeGlowMatrix = new Matrix();
    private final Matrix wakeRimMatrix = new Matrix();
    private final Matrix rightCardMatrix = new Matrix();
    private final float[] rightCardVals = new float[9];

    // Cached minute/date & OLED shift state
    private final Calendar cal = Calendar.getInstance();
    private int lastMinute = -1;
    private int lastDateKey = -1;
    private int lastShiftSlot = -1;
    private String dateHeaderStr = "";
    private float burnInDx = 0f;
    private float burnInDy = 0f;
    private boolean isNight = false;

    // Animation & Paging State
    private boolean attached = false;
    private boolean framePending = false;
    private boolean delayedFramePending = false;
    private long attachTimeMs = 0L;
    private long lastFrameMs = 0L;
    private float entranceFrac = 0f;

    private float aqiMarkerAnim = 0.08f;
    private float liveFillTopAnim = 0.35f;
    private float liveFillBotAnim = 0.35f;

    private int lastLiveCount = 0;
    private int rightCurPage = 0;
    private float rightPos = 0f;
    private float dragStartRightPos = 0f;
    private boolean rightDragCaughtMidFlip = false;
    private boolean rightManualPinned = false;
    private boolean rightSettling = false;
    private int rightSpringTargetSlot = 0;
    private float rightSpringX0 = 0f;
    private float rightSpringV0 = 0f;
    private float rightSpringOmega = RIGHT_SPRING_OMEGA;
    private long rightSpringStartNanos = 0L;
    private boolean rightSpringUpdatePin = false;
    private boolean rightAutoCycling = false;
    private int rightAutoFromPage = 0;
    private int rightAutoToPage = 0;
    private float rightAutoProg = 0f;
    private long rightAutoStartMs = 0L;
    private long liveCycleStartMs = 0L;

    // Left clock style: 0 = Editorial Hero (Default), 1 = Giant Stacked Poster, 2 = Braun Analog Dial
    private int clockTargetStyle = 0;
    private float clockPos = 0f;
    private float dragStartClockPos = 0f;
    private boolean clockSettling = false;
    private float clockSettleFrom = 0f;
    private long clockSettleStartMs = 0L;
    private long clockSettleDurMs = SETTLE_MS;

    // Touch & Wake state
    private final float dragSlopPx;
    private final float flingVelPxPerSec;
    private VelocityTracker velocityTracker;
    private int touchMode = TOUCH_NONE;
    private float downRawX = 0f;
    private float downRawY = 0f;
    private float pressGlowAlpha = 0f;

    private static final int WAKE_TARGET_NONE = -1;
    private static final int WAKE_TARGET_LEFT = 0;
    private static final int WAKE_TARGET_TOP_ROW = 1;
    private static final int WAKE_TARGET_BOT_ROW = 2;
    private static final int WAKE_TARGET_FULL_RIGHT = 3;
    private static final int WAKE_TARGET_TILE_TL = 4;
    private static final int WAKE_TARGET_TILE_TR = 5;
    private static final int WAKE_TARGET_TILE_BL = 6;
    private static final int WAKE_TARGET_TILE_BR = 7;

    private OnWakeRequestedListener wakeListener;
    private TransitionListener transitionListener;
    private boolean embeddedOverlayMode = false;
    private int debugNightOverride = 0; // 0=auto, 1=day, 2=night
    private int transState = TRANS_LOCKED;
    private float lockProgress = 1f;
    private float transFromProgress = 0f;
    private long transStartMs = 0L;
    private long transDurMs = LOCK_ANIM_MS;
    private boolean lockOpaqueNotified = false;
    private boolean unlockFromInterrupt = false;
    private float unlockRawFrac = 0f;

    private boolean wakeTriggered = false;
    private boolean wakeDispatched = false;
    private long wakeStartMs = 0L;
    private int wakeTarget = WAKE_TARGET_NONE;
    private float wakeGlowX = 0f;
    private float wakeGlowY = 0f;
    private String pressedLiveEntityId = null;
    private String pressedLiveTitle = null;
    private String pressedLiveIcon = null;
    private String pendingWakeEntityId = null;
    private String pendingWakeTitle = null;
    private String pendingWakeIcon = null;
    private float pendingWakeSourceX = Float.NaN;
    private float pendingWakeSourceY = Float.NaN;

    private int activePressTarget = WAKE_TARGET_NONE;
    private float pressDepth = 0f;
    private float unlockStartPressDepth = 0f;
    private boolean unlockHasModuleTarget = false;
    private float unlockTargetShiftX = 0f;
    private float unlockTargetShiftY = 0f;

    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            framePending = false;
            if (attached) {
                invalidate();
            }
        }
    };

    private final Runnable delayedFrameRunnable = new Runnable() {
        @Override
        public void run() {
            delayedFramePending = false;
            if (attached) {
                invalidate();
            }
        }
    };

    public StandbyView(Context ctx, StandbyModel model) {
        super(ctx);
        this.model = model;
        this.numTypeface = Fonts.bold(ctx);
        this.textTypeface = Fonts.regular(ctx);
        this.textBoldTypeface = Fonts.semibold(ctx);
        this.roundedBoldTypeface = Fonts.roundedBold(ctx);
        this.roundedHeavyTypeface = Fonts.roundedHeavy(ctx);

        float density = ctx.getResources().getDisplayMetrics().density;
        this.dragSlopPx = Math.max(ViewConfiguration.get(ctx).getScaledTouchSlop(), 14f * density);
        this.flingVelPxPerSec = 450f * density;

        int savedStyle = ctx.getSharedPreferences(PREF_STANDBY, Context.MODE_PRIVATE)
                .getInt(KEY_CLOCK_STYLE, 0);
        this.clockTargetStyle = Math.max(0, Math.min(CLOCK_STYLE_COUNT - 1, savedStyle));
        this.clockPos = this.clockTargetStyle;

        strokePaint.setStyle(Paint.Style.STROKE);
        tickPaint.setStrokeCap(Paint.Cap.ROUND);
        handPaint.setStrokeCap(Paint.Cap.ROUND);
        rippleFillPaint.setStyle(Paint.Style.FILL);
        rippleRingPaint.setStyle(Paint.Style.STROKE);

        numPaint.setTypeface(numTypeface);
        numPaint.setFontFeatureSettings("tnum");

        clockPaint.setTypeface(roundedHeavyTypeface);
        clockPaint.setFontFeatureSettings("tnum");
        clockPaint.setLetterSpacing(-0.03f);

        wakeGlowDayShader = new RadialGradient(
                0f, 0f, 1f,
                new int[]{0x34FFF6EC, 0x1AFFF6EC, 0x06FFF6EC, 0x00FFF6EC},
                new float[]{0f, 0.35f, 0.72f, 1f},
                Shader.TileMode.CLAMP);
        wakeRimDayShader = new RadialGradient(
                0f, 0f, 1f,
                new int[]{0xA6FFF6EC, 0x55FFF6EC, 0x16FFF6EC, 0x00FFF6EC},
                new float[]{0f, 0.40f, 0.78f, 1f},
                Shader.TileMode.CLAMP);
        applyPaletteColors(Theme.getPalette());

        dateHeaderStr = StandbyModel.formatDateHeader(System.currentTimeMillis());
        long nowUp = SystemClock.uptimeMillis();
        liveCycleStartMs = nowUp;
    }

    private void applyPaletteColors(int palette) {
        int pal = Theme.clampPalette(palette);
        this.activePalette = pal;
        switch (pal) {
            case Theme.PALETTE_PINE:
                DAY_BG_TOP = 0xFF20392E;
                DAY_BG_BOT = 0xFF172B22;
                DAY_INK_PRIMARY = 0xFFF0E8D8;
                DAY_INK_IVORY = 0xFF1B2E26;
                DAY_INK_SECONDARY = 0xB8DCE8E0;
                DAY_INK_IVORY_SEC = 0xC72F4A3E;
                DAY_INK_CREAM = 0xFFE6C88A;
                DAY_TILE_CALM = 0xFF2A473A;
                DAY_TILE_ACTIVE = 0xFFF2ECE1;
                DAY_TILE_ALERT = 0xFFB83A3A;
                DAY_INK_ALERT_ON_TILE = 0xFFFFF6EE;
                DAY_INK_ALERT_TEXT = 0xFFFFB2A8;
                DAY_DIAL_BG = 0xFF264135;
                DAY_SEC_HAND = 0xFFC8433E;
                DAY_LIVE_TRACK = 0xFFDDD5C5;
                DAY_ACCENT_ACTIVE = 0xFFC9923B;
                DAY_ACCENT_PAUSED = 0xFFC47A35;
                DAY_ACCENT_DONE = 0xFF488255;
                DAY_ACCENT_MEDIA = 0xFF8A5E4B;

                NIGHT_BG = 0xFF0B1410;
                NIGHT_INK_PRIMARY = 0xFFD9C08C;
                NIGHT_INK_IVORY = 0xFFF3E4C3;
                NIGHT_INK_SECONDARY = 0xA8B8C8BC;
                NIGHT_INK_CREAM = 0xCCD9C08C;
                NIGHT_TILE_CALM = 0xFF13211B;
                NIGHT_TILE_ACTIVE = 0xFF22362D;
                NIGHT_TILE_LIVE = 0xFF16261F;
                NIGHT_TILE_ALERT = 0xFF4A1A1A;
                NIGHT_INK_ALERT = 0xFFFF8A80;
                NIGHT_DIAL_BG = 0xFF111E18;
                NIGHT_SEC_HAND = 0xFFD96859;
                NIGHT_LIVE_TRACK = 0xFF21362D;
                NIGHT_ACCENT = 0xFFD6A654;
                NIGHT_BORDER_SUBTLE = 0x1FD9C08C;

                daySlotOn = 0xFFE6DDD0;
                nightSlotOn = 0xFF2E473B;
                AQI_WARM_COLORS = new int[]{0xFF5C946E, 0xFFD4A64A, 0xFFCC6B42, 0xFFB83A3A};
                AQI_NIGHT_COLORS = new int[]{0xFF2C4A3B, 0xFF7D6938, 0xFFD6A654};
                break;
            case Theme.PALETTE_WINE:
                DAY_BG_TOP = 0xFF9E4B45;
                DAY_BG_BOT = 0xFF873C37;
                DAY_INK_PRIMARY = 0xFFFDF4EB;
                DAY_INK_IVORY = 0xFF4A1D1B;
                DAY_INK_SECONDARY = 0xC7FDEADA;
                DAY_INK_IVORY_SEC = 0xCC703834;
                DAY_INK_CREAM = 0xFFF7E2C2;
                DAY_TILE_CALM = 0xFF813934;
                DAY_TILE_ACTIVE = 0xFFF6EDE4;
                DAY_TILE_ALERT = 0xFF6B1818;
                DAY_INK_ALERT_ON_TILE = 0xFFFFF6EE;
                DAY_INK_ALERT_TEXT = 0xFFFFD8A8;
                DAY_DIAL_BG = 0xFF8B3F3A;
                DAY_SEC_HAND = 0xFFE8BE72;
                DAY_LIVE_TRACK = 0xFFE3D5C8;
                DAY_ACCENT_ACTIVE = 0xFFC88730;
                DAY_ACCENT_PAUSED = 0xFFC97834;
                DAY_ACCENT_DONE = 0xFF3E6B53;
                DAY_ACCENT_MEDIA = 0xFF6E443E;

                NIGHT_BG = 0xFF170B0C;
                NIGHT_INK_PRIMARY = 0xFFE5B596;
                NIGHT_INK_IVORY = 0xFFF7DFCC;
                NIGHT_INK_SECONDARY = 0xA3E5B596;
                NIGHT_INK_CREAM = 0xCCE5B596;
                NIGHT_TILE_CALM = 0xFF261315;
                NIGHT_TILE_ACTIVE = 0xFF3E2023;
                NIGHT_TILE_LIVE = 0xFF2B1618;
                NIGHT_TILE_ALERT = 0xFF54181C;
                NIGHT_INK_ALERT = 0xFFFF8880;
                NIGHT_DIAL_BG = 0xFF211012;
                NIGHT_SEC_HAND = 0xFFE8C27A;
                NIGHT_LIVE_TRACK = 0xFF3D2023;
                NIGHT_ACCENT = 0xFFDF9D5B;
                NIGHT_BORDER_SUBTLE = 0x1FE5B596;

                daySlotOn = 0xFFEADCD0;
                nightSlotOn = 0xFF522D31;
                AQI_WARM_COLORS = new int[]{0xFF5A8A68, 0xFFD9A64C, 0xFFD16B3E, 0xFFB83830};
                AQI_NIGHT_COLORS = new int[]{0xFF4D2A24, 0xFF9E6240, 0xFFDF9D5B};
                break;
            case Theme.PALETTE_FROST:
                DAY_BG_TOP = 0xFFC5D1DA;
                DAY_BG_BOT = 0xFFB4C3CF;
                DAY_INK_PRIMARY = 0xFF1D2C3A;
                DAY_INK_IVORY = 0xFF192633;
                DAY_INK_SECONDARY = 0xBD26394A;
                DAY_INK_IVORY_SEC = 0xCC445A6E;
                DAY_INK_CREAM = 0xFF33495E;
                DAY_TILE_CALM = 0xFFACBCCB;
                DAY_TILE_ACTIVE = 0xFFF7F9FB;
                DAY_TILE_ALERT = 0xFFB83E3A;
                DAY_INK_ALERT_ON_TILE = 0xFFFFFFFF;
                DAY_INK_ALERT_TEXT = 0xFF9E2622;
                DAY_DIAL_BG = 0xFFB1C0CE;
                DAY_SEC_HAND = 0xFFB83E3A;
                DAY_LIVE_TRACK = 0xFFDCE4EC;
                DAY_ACCENT_ACTIVE = 0xFFC4842D;
                DAY_ACCENT_PAUSED = 0xFFC47A2E;
                DAY_ACCENT_DONE = 0xFF3D7856;
                DAY_ACCENT_MEDIA = 0xFF5C677D;

                NIGHT_BG = 0xFF0B111A;
                NIGHT_INK_PRIMARY = 0xFFC8D8E8;
                NIGHT_INK_IVORY = 0xFFEBF2F8;
                NIGHT_INK_SECONDARY = 0xA8B0C6DC;
                NIGHT_INK_CREAM = 0xCCC8D8E8;
                NIGHT_TILE_CALM = 0xFF141F2D;
                NIGHT_TILE_ACTIVE = 0xFF223347;
                NIGHT_TILE_LIVE = 0xFF182434;
                NIGHT_TILE_ALERT = 0xFF4A1B20;
                NIGHT_INK_ALERT = 0xFFFF8882;
                NIGHT_DIAL_BG = 0xFF121C29;
                NIGHT_SEC_HAND = 0xFFDF6860;
                NIGHT_LIVE_TRACK = 0xFF223347;
                NIGHT_ACCENT = 0xFFE2AC5C;
                NIGHT_BORDER_SUBTLE = 0x1FC8D8E8;

                daySlotOn = 0xFFE4ECF2;
                nightSlotOn = 0xFF2E435C;
                AQI_WARM_COLORS = new int[]{0xFF4B8265, 0xFFC99438, 0xFFC7663C, 0xFFB83E3A};
                AQI_NIGHT_COLORS = new int[]{0xFF2A4A5C, 0xFF6B7D6A, 0xFFE2AC5C};
                break;
            case Theme.PALETTE_APRICOT:
            default:
                DAY_BG_TOP = 0xFFDFAB73;
                DAY_BG_BOT = 0xFFD49B62;
                DAY_INK_PRIMARY = 0xFF421E0C;
                DAY_INK_IVORY = 0xFF3E1C0B;
                DAY_INK_SECONDARY = 0xBF5A2E14;
                DAY_INK_IVORY_SEC = 0xCC7A4E33;
                DAY_INK_CREAM = 0xFFFBF2E8;
                DAY_TILE_CALM = 0xFFC08A54;
                DAY_TILE_ACTIVE = 0xFFEFE5DC;
                DAY_TILE_ALERT = 0xFFC23B2B;
                DAY_INK_ALERT_ON_TILE = 0xFFFFF6EE;
                DAY_INK_ALERT_TEXT = 0xFF9E1F14;
                DAY_DIAL_BG = 0xFFC68F59;
                DAY_SEC_HAND = 0xFFB84A24;
                DAY_LIVE_TRACK = 0xFFD9C5B2;
                DAY_ACCENT_ACTIVE = 0xFFC97834;
                DAY_ACCENT_PAUSED = 0xFFB85A2A;
                DAY_ACCENT_DONE = 0xFF4F7D42;
                DAY_ACCENT_MEDIA = 0xFF7D5346;

                NIGHT_BG = 0xFF130B07;
                NIGHT_INK_PRIMARY = 0xFFD9A472;
                NIGHT_INK_IVORY = 0xFFF2D2B3;
                NIGHT_INK_SECONDARY = 0x99D9A472;
                NIGHT_INK_CREAM = 0xCCD9A472;
                NIGHT_TILE_CALM = 0xFF21150E;
                NIGHT_TILE_ACTIVE = 0xFF352216;
                NIGHT_TILE_LIVE = 0xFF241710;
                NIGHT_TILE_ALERT = 0xFF4A1A15;
                NIGHT_INK_ALERT = 0xFFFF7B6B;
                NIGHT_DIAL_BG = 0xFF1D120B;
                NIGHT_SEC_HAND = 0xFFE8A668;
                NIGHT_LIVE_TRACK = 0xFF3A2619;
                NIGHT_ACCENT = 0xFFD99352;
                NIGHT_BORDER_SUBTLE = 0x1FD9A472;

                daySlotOn = 0xFFE6D7C6;
                nightSlotOn = 0xFF4F3524;
                AQI_WARM_COLORS = new int[]{0xFF5B7A3B, 0xFFB8862D, 0xFFC76728, 0xFFB83628};
                AQI_NIGHT_COLORS = new int[]{0xFF3E2918, 0xFF7A4B28, 0xFFD99352};
                break;
        }
        dayInkRgb = DAY_INK_PRIMARY & 0x00FFFFFF;
        nightInkRgb = NIGHT_INK_PRIMARY & 0x00FFFFFF;

        wakeGlowNightShader = new RadialGradient(
                0f, 0f, 1f,
                new int[]{0x30000000 | nightInkRgb, 0x18000000 | nightInkRgb, 0x06000000 | nightInkRgb, nightInkRgb},
                new float[]{0f, 0.35f, 0.72f, 1f},
                Shader.TileMode.CLAMP);
        wakeRimNightShader = new RadialGradient(
                0f, 0f, 1f,
                new int[]{0x9C000000 | nightInkRgb, 0x4A000000 | nightInkRgb, 0x14000000 | nightInkRgb, nightInkRgb},
                new float[]{0f, 0.40f, 0.78f, 1f},
                Shader.TileMode.CLAMP);
    }

    public void setPalette(int palette) {
        int pal = Theme.clampPalette(palette);
        if (pal == this.activePalette) return;
        applyPaletteColors(pal);
        consoleArt.clearCache();
        dialBuiltNightState = -1;
        dirtyDial = true;
        if (viewW > 0 && viewH > 0) {
            rebuildShaders();
        }
        if (!embeddedOverlayMode || transState != TRANS_HIDDEN) {
            wakeToImmediateFrame();
        }
    }

    public void setOnWakeRequestedListener(OnWakeRequestedListener listener) {
        this.wakeListener = listener;
    }

    public void setTransitionListener(TransitionListener listener) {
        this.transitionListener = listener;
    }

    public void setEmbeddedOverlayMode(boolean embedded) {
        this.embeddedOverlayMode = embedded;
        if (embedded) {
            stopFrameCallbacks();
            transState = TRANS_HIDDEN;
            lockProgress = 0f;
            setVisibility(View.INVISIBLE);
        } else {
            transState = TRANS_LOCKED;
            lockProgress = 1f;
            setVisibility(View.VISIBLE);
        }
    }

    public void setDebugNightOverride(int override) {
        if (this.debugNightOverride == override) return;
        this.debugNightOverride = override;
        this.lastMinute = -1;
        updateTimeState(System.currentTimeMillis());
        if (!embeddedOverlayMode || transState != TRANS_HIDDEN) {
            wakeToImmediateFrame();
        }
    }

    public boolean isOverlayActive() {
        return embeddedOverlayMode ? (transState != TRANS_HIDDEN) : attached;
    }

    public boolean isFullyLocked() {
        return transState == TRANS_LOCKED;
    }

    public boolean isLockingOrLocked() {
        return transState == TRANS_LOCKING || transState == TRANS_LOCKED;
    }

    private float getEffectiveHeight() {
        if (getHeight() > 0) return getHeight();
        if (viewH > 0) return viewH;
        return getResources().getDisplayMetrics().heightPixels;
    }

    private void resetTransientStatesForLockEntry() {
        touchMode = TOUCH_NONE;
        wakeTriggered = false;
        wakeDispatched = false;
        wakeTarget = WAKE_TARGET_NONE;
        pressGlowAlpha = 0f;
        pressedLiveEntityId = null;
        pressedLiveTitle = null;
        pressedLiveIcon = null;
        pendingWakeEntityId = null;
        pendingWakeTitle = null;
        pendingWakeIcon = null;
        pendingWakeSourceX = Float.NaN;
        pendingWakeSourceY = Float.NaN;
        activePressTarget = WAKE_TARGET_NONE;
        pressDepth = 0f;
        unlockStartPressDepth = 0f;
        unlockHasModuleTarget = false;
        unlockTargetShiftX = 0f;
        unlockTargetShiftY = 0f;

        rebuildCombinedLive();
        lastLiveCount = combinedLive.size();
        resetRightPagingState();
        lastMinute = -1;
        updateTimeState(System.currentTimeMillis());
        rebuildDialCacheIfNeeded();
    }

    private void setPullHardwareLayer(boolean enable) {
        int want = enable ? View.LAYER_TYPE_HARDWARE : View.LAYER_TYPE_NONE;
        if (getLayerType() != want) {
            setLayerType(want, null);
        }
    }

    public void prewarmAssets() {
        if (dayBgBmp == null || dayBgBmp.isRecycled()) {
            dayBgBmp = AuroraWallpaper.getDayBitmap(getContext());
        }
        updateTimeState(System.currentTimeMillis());
        rebuildDialCacheIfNeeded();
    }

    public void beginCurtainPull() {
        if (!embeddedOverlayMode || transState != TRANS_HIDDEN) return;
        long nowUp = SystemClock.uptimeMillis();
        stopFrameCallbacks();
        resetTransientStatesForLockEntry();
        // Snap animated indicators so the static curtain frame matches target state immediately
        aqiMarkerAnim = model.aqiFraction;
        int liveCount = combinedLive.size();
        int livePages = (liveCount + 1) / 2;
        float targetTopPct = 0.35f;
        float targetBotPct = 0.35f;
        if (rightCurPage < livePages) {
            int topIdx = rightCurPage * 2;
            int botIdx = topIdx + 1;
            if (topIdx < liveCount) {
                targetTopPct = combinedLive.get(topIdx).pct / 100f;
            }
            if (botIdx < liveCount) {
                targetBotPct = combinedLive.get(botIdx).pct / 100f;
            }
        }
        liveFillTopAnim = targetTopPct;
        liveFillBotAnim = targetBotPct;

        lockProgress = 1f;
        entranceFrac = 1f;
        lockOpaqueNotified = false;
        unlockFromInterrupt = false;
        unlockRawFrac = 0f;
        transState = TRANS_PULLING;
        lastFrameMs = nowUp;
        liveCycleStartMs = nowUp;
        setTranslationY(-getEffectiveHeight());
        if (getVisibility() != View.VISIBLE) {
            setVisibility(View.VISIBLE);
        }
        setPullHardwareLayer(true);
        invalidate();
    }

    public void setCurtainPullFraction(float frac) {
        if (!embeddedOverlayMode || transState != TRANS_PULLING) return;
        float c = clamp01(frac);
        setTranslationY(-(1f - c) * getEffectiveHeight());
    }

    public void completeCurtainLock() {
        if (!embeddedOverlayMode || transState != TRANS_PULLING) return;
        long nowUp = SystemClock.uptimeMillis();
        setPullHardwareLayer(false);
        setTranslationY(0f);
        lockProgress = 1f;
        transState = TRANS_LOCKED;
        lastFrameMs = nowUp;
        liveCycleStartMs = nowUp;
        if (!lockOpaqueNotified) {
            lockOpaqueNotified = true;
            if (transitionListener != null) {
                transitionListener.onLockBackdropOpaque();
            }
        }
        if (transitionListener != null) {
            transitionListener.onLockCompleted();
        }
        wakeToImmediateFrame();
    }

    public void cancelCurtainPull() {
        if (!embeddedOverlayMode || transState != TRANS_PULLING) return;
        setPullHardwareLayer(false);
        setTranslationY(0f);
        lockProgress = 0f;
        transState = TRANS_HIDDEN;
        stopFrameCallbacks();
        if (getVisibility() != View.INVISIBLE) {
            setVisibility(View.INVISIBLE);
        }
    }

    public void startLockAnimation() {
        if (!embeddedOverlayMode) return;
        if (transState == TRANS_LOCKING || transState == TRANS_LOCKED) return;

        long nowUp = SystemClock.uptimeMillis();
        setPullHardwareLayer(false);
        setTranslationY(0f);
        resetTransientStatesForLockEntry();

        if (getVisibility() != View.VISIBLE) {
            setVisibility(View.VISIBLE);
        }
        transFromProgress = clamp01(lockProgress);
        transStartMs = nowUp;
        transDurMs = Math.max(120L, Math.round(LOCK_ANIM_MS * (1f - transFromProgress)));
        lockOpaqueNotified = (transFromProgress >= 0.56f);
        unlockFromInterrupt = false;
        unlockRawFrac = 0f;
        transState = TRANS_LOCKING;
        lastFrameMs = nowUp;
        liveCycleStartMs = nowUp;
        wakeToImmediateFrame();
    }

    public void startUnlockAnimation(String targetEntityId, String targetTitle, String targetIcon, boolean interruptedLock) {
        startUnlockAnimation(targetEntityId, targetTitle, targetIcon, Float.NaN, Float.NaN, interruptedLock);
    }

    public void startUnlockAnimation(String targetEntityId, String targetTitle, String targetIcon,
                                     float sourceCenterX, float sourceCenterY, boolean interruptedLock) {
        if (!embeddedOverlayMode) return;
        if (transState == TRANS_HIDDEN || transState == TRANS_UNLOCKING) return;

        long nowUp = SystemClock.uptimeMillis();
        setPullHardwareLayer(false);
        setTranslationY(0f);
        touchMode = TOUCH_NONE;
        wakeTriggered = false;
        wakeDispatched = false;
        pressGlowAlpha = 0f;
        prepareUnlockHandoff(targetEntityId, interruptedLock);
        unlockFromInterrupt = interruptedLock;
        unlockRawFrac = 0f;
        transFromProgress = Math.max(0.01f, lockProgress);
        transStartMs = nowUp;
        transDurMs = Math.max(120L, Math.round(UNLOCK_ANIM_MS * Math.max(0.35f, transFromProgress)));
        transState = TRANS_UNLOCKING;
        lastFrameMs = nowUp;

        if (transitionListener != null) {
            transitionListener.onUnlockStarted(targetEntityId, targetTitle, targetIcon,
                    sourceCenterX, sourceCenterY, interruptedLock);
        }
        wakeToImmediateFrame();
    }

    private void prepareUnlockHandoff(String targetEntityId, boolean interruptedLock) {
        boolean hasTarget = !interruptedLock
                && targetEntityId != null && !targetEntityId.isEmpty()
                && activePressTarget != WAKE_TARGET_NONE
                && activePressTarget != WAKE_TARGET_LEFT;
        if (!hasTarget) {
            unlockHasModuleTarget = false;
            unlockStartPressDepth = 0f;
            unlockTargetShiftX = 0f;
            unlockTargetShiftY = 0f;
            activePressTarget = WAKE_TARGET_NONE;
            pressDepth = 0f;
            return;
        }
        unlockHasModuleTarget = true;
        unlockStartPressDepth = pressDepth;
        RectF rect = getTargetRect(activePressTarget);
        if (rect != null && viewW > 0 && viewH > 0) {
            boolean isOverview = targetEntityId.startsWith(StandbyModel.ROUTE_OVERVIEW_PREFIX);
            float destX = isOverview ? (viewW * 0.30f) : (viewW * 0.50f);
            float destY = isOverview ? (viewH * 0.44f) : (viewH * 0.50f);
            float rawDx = destX - (rect.centerX() + burnInDx);
            float rawDy = destY - (rect.centerY() + burnInDy);
            unlockTargetShiftX = Math.max(-28f * u, Math.min(28f * u, rawDx * 0.08f));
            unlockTargetShiftY = Math.max(-18f * u, Math.min(18f * u, rawDy * 0.08f));
        } else {
            unlockTargetShiftX = 0f;
            unlockTargetShiftY = 0f;
        }
    }

    public void hideImmediate() {
        stopFrameCallbacks();
        setPullHardwareLayer(false);
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
        touchMode = TOUCH_NONE;
        wakeTriggered = false;
        wakeDispatched = false;
        wakeTarget = WAKE_TARGET_NONE;
        pressGlowAlpha = 0f;
        pressedLiveEntityId = null;
        pressedLiveTitle = null;
        pressedLiveIcon = null;
        pendingWakeEntityId = null;
        pendingWakeTitle = null;
        pendingWakeIcon = null;
        pendingWakeSourceX = Float.NaN;
        pendingWakeSourceY = Float.NaN;
        activePressTarget = WAKE_TARGET_NONE;
        pressDepth = 0f;
        unlockStartPressDepth = 0f;
        unlockHasModuleTarget = false;
        unlockTargetShiftX = 0f;
        unlockTargetShiftY = 0f;
        unlockFromInterrupt = false;
        unlockRawFrac = 0f;
        lockOpaqueNotified = false;
        if (embeddedOverlayMode) {
            setTranslationY(0f);
            transState = TRANS_HIDDEN;
            lockProgress = 0f;
            if (getVisibility() != View.INVISIBLE) {
                setVisibility(View.INVISIBLE);
            }
        }
    }

    public void notifyDataUpdated() {
        if (embeddedOverlayMode && (transState == TRANS_HIDDEN || transState == TRANS_PULLING)) return;
        wakeToImmediateFrame();
    }

    private void stopFrameCallbacks() {
        if (framePending) {
            Choreographer.getInstance().removeFrameCallback(frameCallback);
            framePending = false;
        }
        if (delayedFramePending) {
            removeCallbacks(delayedFrameRunnable);
            delayedFramePending = false;
        }
    }

    private void wakeToImmediateFrame() {
        if (!attached) return;
        if (embeddedOverlayMode && transState == TRANS_HIDDEN) return;
        if (delayedFramePending) {
            removeCallbacks(delayedFrameRunnable);
            delayedFramePending = false;
        }
        if (!framePending) {
            framePending = true;
            Choreographer.getInstance().postFrameCallback(frameCallback);
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (embeddedOverlayMode) {
            if (transState != TRANS_HIDDEN) {
                lastFrameMs = SystemClock.uptimeMillis();
                wakeToImmediateFrame();
            }
            return;
        }
        attachTimeMs = SystemClock.uptimeMillis();
        lastFrameMs = attachTimeMs;
        liveCycleStartMs = attachTimeMs;
        entranceFrac = 0f;
        wakeTriggered = false;
        wakeDispatched = false;
        wakeTarget = WAKE_TARGET_NONE;
        touchMode = TOUCH_NONE;
        pressedLiveEntityId = null;
        pressedLiveTitle = null;
        pressedLiveIcon = null;
        pendingWakeEntityId = null;
        pendingWakeTitle = null;
        pendingWakeIcon = null;
        pendingWakeSourceX = Float.NaN;
        pendingWakeSourceY = Float.NaN;
        pressGlowAlpha = 0f;
        activePressTarget = WAKE_TARGET_NONE;
        pressDepth = 0f;
        unlockStartPressDepth = 0f;
        unlockHasModuleTarget = false;
        unlockTargetShiftX = 0f;
        unlockTargetShiftY = 0f;

        rebuildCombinedLive();
        lastLiveCount = combinedLive.size();
        resetRightPagingState();
        lastMinute = -1;
        dirtyDial = true;
        wakeToImmediateFrame();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        setPullHardwareLayer(false);
        if (framePending) {
            Choreographer.getInstance().removeFrameCallback(frameCallback);
            framePending = false;
        }
        if (delayedFramePending) {
            removeCallbacks(delayedFrameRunnable);
            delayedFramePending = false;
        }
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
        pressedLiveEntityId = null;
        pressedLiveTitle = null;
        pressedLiveIcon = null;
        pendingWakeEntityId = null;
        pendingWakeTitle = null;
        pendingWakeIcon = null;
        pendingWakeSourceX = Float.NaN;
        pendingWakeSourceY = Float.NaN;
        activePressTarget = WAKE_TARGET_NONE;
        pressDepth = 0f;
        unlockStartPressDepth = 0f;
        unlockHasModuleTarget = false;
        dialFaceBmp = safeRecycle(dialFaceBmp);
        dialFaceCanvas = null;
        consoleArt.recycleAll();
        super.onDetachedFromWindow();
    }

    private static Bitmap safeRecycle(Bitmap b) {
        if (b != null && !b.isRecycled()) {
            b.recycle();
        }
        return null;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w <= 0 || h <= 0) return;
        viewW = w;
        viewH = h;

        float sx = w / REF_W;
        float sy = h / REF_H;
        u = Math.min(sx, sy);
        offX = (w - REF_W * u) * 0.5f;
        offY = (h - REF_H * u) * 0.5f;

        // Left editorial area
        leftAreaRect.set(offX + 36f * u, offY + 28f * u, offX + 472f * u, offY + 452f * u);

        // Right 416u x 416u grid matching the reference photo proportions
        float rightL = offX + 504f * u;
        float rightT = offY + 32f * u;
        float rightR = offX + 920f * u;
        float rightB = offY + 448f * u;
        float gap = 18f * u;
        float tileSz = 199f * u;

        rightAreaRect.set(rightL, rightT, rightR, rightB);
        rowTopRect.set(rightL, rightT, rightR, rightT + tileSz);
        rowBotRect.set(rightL, rightT + tileSz + gap, rightR, rightB);

        tileTLRect.set(rightL, rightT, rightL + tileSz, rightT + tileSz);
        tileTRRect.set(rightL + tileSz + gap, rightT, rightR, rightT + tileSz);
        tileBLRect.set(rightL, rowBotRect.top, rightL + tileSz, rightB);
        tileBRRect.set(rightL + tileSz + gap, rowBotRect.top, rightR, rightB);

        // Minimalist Analog Dial (Style 2) centered in left area
        float dialSize = 372f * u;
        dialCx = offX + 254f * u;
        dialCy = offY + 240f * u;
        dialR = dialSize * 0.5f;
        dialRect.set(dialCx - dialR, dialCy - dialR, dialCx + dialR, dialCy + dialR);

        float dScale = dialSize / 240f;
        for (int i = 0; i < 60; i++) {
            double ang = Math.toRadians(i * 6.0);
            boolean major = (i % 5 == 0);
            float r1 = (major ? 102f : 107f) * dScale;
            float r2 = 113f * dScale;
            float sinA = (float) Math.sin(ang);
            float cosA = (float) Math.cos(ang);
            tickX1[i] = dialCx + r1 * sinA;
            tickY1[i] = dialCy - r1 * cosA;
            tickX2[i] = dialCx + r2 * sinA;
            tickY2[i] = dialCy - r2 * cosA;
        }
        float nr = 82f * dScale;
        for (int i = 0; i < 12; i++) {
            double ang = Math.toRadians((i + 1) * 30.0);
            numX[i] = dialCx + nr * (float) Math.sin(ang);
            numY[i] = dialCy - nr * (float) Math.cos(ang);
        }

        // Sun / Moon icon anchor inside left editorial footer
        sunCx = offX + 57f * u;
        sunCy = offY + 336f * u;
        sunR = 13f * u;

        buildCrescentPath(sunCx, sunCy, sunR);
        rasterizeAllIcons();
        rebuildShaders();
        allocateDialCache();

        lastMinute = -1;
        updateTimeState(System.currentTimeMillis());
        dirtyDial = true;
        dialBuiltNightState = -1;
        rebuildDialCacheIfNeeded();
    }

    private void allocateDialCache() {
        dialFaceBmp = safeRecycle(dialFaceBmp);
        dialFaceCanvas = null;
        int pad = (int) Math.ceil(10f * u);
        int dw = (int) Math.ceil(dialRect.width() + pad * 2f);
        int dh = (int) Math.ceil(dialRect.height() + pad * 2f);
        dialBmpLeft = dialRect.left - pad;
        dialBmpTop = dialRect.top - pad;
        dialFaceBmp = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888);
        dialFaceCanvas = new Canvas(dialFaceBmp);
    }

    private void buildCrescentPath(float cx, float cy, float r) {
        crescentPath.reset();
        Path outer = new Path();
        outer.addCircle(cx - r * 0.08f, cy + r * 0.05f, r * 0.68f, Path.Direction.CW);
        Path cutout = new Path();
        cutout.addCircle(cx + r * 0.34f, cy - r * 0.24f, r * 0.56f, Path.Direction.CW);
        outer.op(cutout, Path.Op.DIFFERENCE);
        crescentPath.set(outer);
    }

    private void rasterizeAllIcons() {
        iconBitmaps.clear();
        colorIconBitmaps.clear();
        tileIconDim = Math.max(24, Math.round(54f * u));
        putRasterIcon("door-closed-lock", PATH_LOCK, tileIconDim);
        putRasterIcon("lock-open", PATH_LOCK_OPEN, tileIconDim);
        putRasterIcon("air-purifier", PATH_PURIFIER, tileIconDim);
        putRasterIcon("lightbulb", PATH_LIGHTBULB, tileIconDim);
        putRasterIcon("curtains", PATH_CURTAINS, tileIconDim);
        putRasterIcon("snowflake", PATH_SNOWFLAKE, tileIconDim);
        putMdiIcon("movie-open-star-outline", "mdi:movie-open-star-outline", tileIconDim);
        putMdiIcon("sofa", "mdi:sofa", tileIconDim);
        putMdiIcon("silverware-fork-knife", "mdi:silverware-fork-knife", tileIconDim);
        putMdiIcon("tune-variant", "mdi:tune-variant", tileIconDim);

        String[] tileColorKeys = {
                "door-closed-lock", "lock-open", "air-purifier", "lightbulb",
                "curtains", "curtains-closed", "hp-ac-tower", "hp-ac-wall",
                "movie-open-star-outline", "sofa", "silverware-fork-knife", "tune-variant"
        };
        for (String k : tileColorKeys) {
            putColorIcon(k, tileIconDim);
        }

        liveIconDim = Math.max(20, Math.round(34f * u));
        liveHeroIconDim = Math.max(26, Math.round(44f * u));
        rasterizeLiveIcons(liveIconDim);
        rasterizeLiveIcons(liveHeroIconDim);

        envHeaderIconDim = Math.max(16, Math.round(24f * u));
        roomCellIconDim = Math.max(18, Math.round(26f * u));
        weatherIconDim = Math.max(24, Math.round(36f * u));
        putColorIcon("thermometer", envHeaderIconDim);
        putColorIcon("blur", envHeaderIconDim);
        putColorIcon("bed-king", roomCellIconDim);
        putColorIcon("hp-bedside-lamp", roomCellIconDim);
        putColorIcon("shower", roomCellIconDim);
        putColorIcon("white-balance-sunny", weatherIconDim);
        putColorIcon("weather-night", weatherIconDim);
    }

    private void rasterizeLiveIcons(int dim) {
        putRasterIcon("washing-machine", PATH_WASHER, dim);
        putRasterIcon("dishwasher", PATH_DISHWASHER, dim);
        putRasterIcon("vacuum", PATH_VACUUM, dim);
        putRasterIcon("air-purifier", PATH_PURIFIER, dim);
        putRasterIcon("rice-cooker", PATH_RICE_COOKER, dim);

        putMdiIcon("television", "mdi:television", dim);
        putMdiIcon("speaker-wireless", "mdi:speaker-wireless", dim);
        putMdiIcon("projector", "mdi:projector", dim);
        putMdiIcon("hp-range-hood", "hp-range-hood", dim);
        putConsoleSmallIcon("hp-switch", dim);
        putConsoleSmallIcon("hp-apple-tv", dim);
        putConsoleSmallIcon("hp-xbox", dim);
        putConsoleSmallIcon("hp-xiaomi-tv", dim);

        String[] liveColorKeys = {
                "washing-machine", "dishwasher", "robot-vacuum", "air-purifier",
                "pot-steam-outline", "television", "speaker-wireless", "projector",
                "hp-range-hood", "hp-speaker-fabriq", "hp-speaker-stanmore", "hp-speaker-homepod"
        };
        for (String k : liveColorKeys) {
            putColorIcon(k, dim);
        }
    }

    private void putColorIcon(String key, int dim) {
        Bitmap bmp = MdiIcons.getColorBitmap(getContext(), key, dim);
        if (bmp != null) {
            colorIconBitmaps.put(key + "@" + dim, bmp);
        }
    }

    private static String resolveColorIconKey(String key) {
        if ("vacuum".equals(key)) return "robot-vacuum";
        if ("rice-cooker".equals(key)) return "pot-steam-outline";
        if ("snowflake".equals(key)) return "hp-ac-tower";
        if ("speaker-wireless".equals(key)) return "hp-speaker-stanmore";
        return key;
    }

    private String resolveCurtainIconKey() {
        return (model.curtainTone != StandbyModel.TONE_CALM) ? "curtains" : "curtains-closed";
    }

    private String resolveAcIconKey() {
        return (!model.acLivingActive && model.acMasterActive) ? "hp-ac-wall" : "hp-ac-tower";
    }

    private void putConsoleSmallIcon(String key, int dim) {
        Bitmap bmp = StandbyConsoleArt.createSmallIconBitmap(key, dim);
        if (bmp != null) {
            iconBitmaps.put(key + "@" + dim, bmp);
        }
    }

    private void putMdiIcon(String key, String mdiName, int dim) {
        Bitmap bmp = MdiIcons.getAlphaBitmap(getContext(), mdiName, dim);
        if (bmp != null) {
            iconBitmaps.put(key + "@" + dim, bmp);
        }
    }

    private void putRasterIcon(String key, String pathData, int dim) {
        Path src = SvgPathParser.parse(pathData);
        Bitmap bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ALPHA_8);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        Matrix m = new Matrix();
        m.setScale(dim / 24f, dim / 24f);
        Path scaled = new Path();
        src.transform(m, scaled);
        c.drawPath(scaled, p);
        iconBitmaps.put(key + "@" + dim, bmp);
    }

    private void rebuildShaders() {
        if (viewW <= 0 || viewH <= 0) return;

        fullViewRect.set(0f, 0f, viewW, viewH);
        dayBgBmp = AuroraWallpaper.getDayBitmap(getContext());

        float barL = rowBotRect.left + 24f * u;
        float barR = rowBotRect.right - 24f * u;
        aqiBarWarmShader = new LinearGradient(barL, 0f, barR, 0f, AQI_WARM_COLORS, AQI_WARM_POS, Shader.TileMode.CLAMP);
        aqiBarNightShader = new LinearGradient(barL, 0f, barR, 0f, AQI_NIGHT_COLORS, AQI_NIGHT_POS, Shader.TileMode.CLAMP);

        liveSheenShader = new LinearGradient(
                0f, 0f, 80f * u, 0f,
                new int[]{0x00FFF8F0, 0x66FFF8F0, 0x00FFF8F0},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP);
    }

    private void updateTimeState(long nowMs) {
        cal.setTimeInMillis(nowMs);
        int h = cal.get(Calendar.HOUR_OF_DAY);
        int m = cal.get(Calendar.MINUTE);
        if (m == lastMinute) return;
        lastMinute = m;

        int dateKey = cal.get(Calendar.YEAR) * 400 + cal.get(Calendar.DAY_OF_YEAR);
        if (dateKey != lastDateKey) {
            lastDateKey = dateKey;
            dateHeaderStr = StandbyModel.formatDateHeader(nowMs);
        }

        int mins = h * 60 + m;
        boolean nextNight;
        if (debugNightOverride == 1) {
            nextNight = false;
        } else if (debugNightOverride == 2) {
            nextNight = true;
        } else {
            nextNight = (mins >= 22 * 60 + 30 || mins < 7 * 60);
        }
        if (nextNight != isNight) {
            isNight = nextNight;
            dirtyDial = true;
        }

        int slot = mins / 10;
        if (slot != lastShiftSlot) {
            lastShiftSlot = slot;
            burnInDx = ((slot * 7) % 5) - 2;
            burnInDy = ((slot * 3) % 5) - 2;
        }
    }

    private void rebuildDialCacheIfNeeded() {
        int nightFlag = isNight ? 1 : 0;
        if ((!dirtyDial && dialBuiltNightState == nightFlag) || dialFaceCanvas == null) {
            dirtyDial = false;
            return;
        }
        dirtyDial = false;
        dialBuiltNightState = nightFlag;

        dialFaceBmp.eraseColor(0);
        dialFaceCanvas.save();
        dialFaceCanvas.translate(-dialBmpLeft, -dialBmpTop);

        fillPaint.setShader(null);
        fillPaint.setColor(isNight ? NIGHT_DIAL_BG : DAY_DIAL_BG);
        dialFaceCanvas.drawCircle(dialCx, dialCy, dialR, fillPaint);

        if (isNight) {
            strokePaint.setStrokeWidth(Math.max(1f, u));
            strokePaint.setColor(NIGHT_BORDER_SUBTLE);
            dialFaceCanvas.drawCircle(dialCx, dialCy, dialR, strokePaint);
        }

        float dScale = (dialR * 2f) / 240f;
        int majorCol = isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY;
        int minorCol = isNight ? (0x4D000000 | nightInkRgb) : (0x52000000 | dayInkRgb);
        for (int i = 0; i < 60; i++) {
            boolean major = (i % 5 == 0);
            tickPaint.setColor(major ? majorCol : minorCol);
            tickPaint.setStrokeWidth((major ? 2.6f : 1.15f) * dScale);
            dialFaceCanvas.drawLine(tickX1[i], tickY1[i], tickX2[i], tickY2[i], tickPaint);
        }

        numPaint.setTypeface(roundedBoldTypeface);
        numPaint.setTextSize(20.5f * dScale);
        numPaint.setColor(majorCol);
        numPaint.setTextAlign(Paint.Align.CENTER);
        Paint.FontMetrics fm = numPaint.getFontMetrics();
        float numVertOffset = -(fm.ascent + fm.descent) * 0.5f;
        for (int i = 0; i < 12; i++) {
            dialFaceCanvas.drawText(numLabels[i], numX[i], numY[i] + numVertOffset, numPaint);
        }
        numPaint.setTypeface(numTypeface);
        numPaint.setTextAlign(Paint.Align.LEFT);

        dialFaceCanvas.restore();
    }

    private void rebuildCombinedLive() {
        combinedLive.clear();
        combinedLive.addAll(model.liveActivities);
        combinedLive.addAll(model.mediaLiveActivities);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (viewW <= 0 || viewH <= 0) return;
        if (embeddedOverlayMode && transState == TRANS_HIDDEN) return;

        long nowWall = System.currentTimeMillis();
        long nowUp = SystemClock.uptimeMillis();
        float dt = (lastFrameMs > 0L) ? Math.min(0.05f, Math.max(0.001f, (nowUp - lastFrameMs) / 1000f)) : 0.016f;
        lastFrameMs = nowUp;

        updateTimeState(nowWall);
        rebuildCombinedLive();

        if (embeddedOverlayMode) {
            if (transState == TRANS_LOCKING) {
                float raw = clamp01((nowUp - transStartMs) / (float) Math.max(1L, transDurMs));
                lockProgress = transFromProgress + (1f - transFromProgress) * raw;
                if (!lockOpaqueNotified && lockProgress >= 0.56f) {
                    lockOpaqueNotified = true;
                    if (transitionListener != null) {
                        transitionListener.onLockBackdropOpaque();
                    }
                }
                if (raw >= 1f) {
                    lockProgress = 1f;
                    transState = TRANS_LOCKED;
                    if (!lockOpaqueNotified) {
                        lockOpaqueNotified = true;
                        if (transitionListener != null) {
                            transitionListener.onLockBackdropOpaque();
                        }
                    }
                    if (transitionListener != null) {
                        transitionListener.onLockCompleted();
                    }
                }
            } else if (transState == TRANS_UNLOCKING) {
                unlockRawFrac = clamp01((nowUp - transStartMs) / (float) Math.max(1L, transDurMs));
                lockProgress = transFromProgress * (1f - unlockRawFrac);
                if (unlockRawFrac >= 1f) {
                    lockProgress = 0f;
                    transState = TRANS_HIDDEN;
                    activePressTarget = WAKE_TARGET_NONE;
                    pressDepth = 0f;
                    unlockStartPressDepth = 0f;
                    unlockHasModuleTarget = false;
                    setVisibility(View.INVISIBLE);
                    stopFrameCallbacks();
                    if (transitionListener != null) {
                        transitionListener.onUnlockCompleted();
                    }
                    return;
                }
            }
            entranceFrac = 1f;
        } else {
            // Standalone DreamService entrance reveal (420ms)
            entranceFrac = Math.min(1f, (nowUp - attachTimeMs) / (float) ENTRANCE_MS);
        }

        if (!wakeTriggered && (!embeddedOverlayMode || transState == TRANS_LOCKED)) {
            if (touchMode == TOUCH_PRESSED_RIGHT || touchMode == TOUCH_PRESSED_LEFT) {
                pressGlowAlpha = Math.min(1f, pressGlowAlpha + dt * (1000f / PRESS_GLOW_MS));
            } else if (pressGlowAlpha > 0f) {
                pressGlowAlpha = Math.max(0f, pressGlowAlpha - dt * 9f);
            }
            if (touchMode == TOUCH_PRESSED_RIGHT && wakeTarget != WAKE_TARGET_NONE && activePressTarget == wakeTarget) {
                pressDepth = Math.min(1f, pressDepth + dt * (1000f / PRESS_DEPTH_IN_MS));
            } else if (pressDepth > 0f) {
                pressDepth = Math.max(0f, pressDepth - dt * (1000f / PRESS_DEPTH_OUT_MS));
                if (pressDepth <= 0.001f) {
                    pressDepth = 0f;
                    if (touchMode != TOUCH_PRESSED_RIGHT || wakeTarget == WAKE_TARGET_NONE) {
                        activePressTarget = WAKE_TARGET_NONE;
                    }
                }
            } else if (touchMode != TOUCH_PRESSED_RIGHT && activePressTarget != WAKE_TARGET_NONE) {
                activePressTarget = WAKE_TARGET_NONE;
            }
        }

        int liveCount = combinedLive.size();
        int livePages = (liveCount + 1) / 2;
        int totalRightPages = livePages + 2;

        if (liveCount != lastLiveCount) {
            if (lastLiveCount == 0 && liveCount > 0) {
                resetRightPagingState();
                liveCycleStartMs = nowUp;
            } else if (liveCount == 0) {
                resetRightPagingState();
                if (touchMode == TOUCH_DRAG_RIGHT) {
                    touchMode = TOUCH_CANCELLED;
                }
            } else {
                if (rightCurPage >= totalRightPages) rightCurPage = 0;
                if (rightAutoCycling) {
                    rightAutoCycling = false;
                    rightAutoProg = 0f;
                }
                if (touchMode != TOUCH_DRAG_RIGHT && !rightSettling) {
                    rightPos = rightCurPage;
                }
                liveCycleStartMs = nowUp;
            }
            lastLiveCount = liveCount;
        }

        // Auto-cycle only when >2 live activities span multiple live pages
        if (livePages > 1 && !rightManualPinned && touchMode != TOUCH_DRAG_RIGHT && !rightSettling && !rightAutoCycling) {
            if (nowUp - liveCycleStartMs >= LIVE_ROTATE_MS) {
                liveCycleStartMs = nowUp;
                rightAutoFromPage = rightCurPage % livePages;
                rightAutoToPage = (rightAutoFromPage + 1) % livePages;
                rightAutoProg = 0f;
                rightAutoStartMs = nowUp;
                rightAutoCycling = true;
            }
        } else if (livePages <= 1) {
            liveCycleStartMs = nowUp;
        }

        if (rightAutoCycling) {
            float f = clamp01((nowUp - rightAutoStartMs) / (float) STACK_ANIM_MS);
            rightAutoProg = easeInOutCubic(f);
            if (f >= 1f) {
                rightCurPage = rightAutoToPage;
                rightPos = rightCurPage;
                rightAutoCycling = false;
                rightAutoProg = 0f;
                liveCycleStartMs = nowUp;
            }
        } else if (rightSettling) {
            float t = Math.max(0f, (System.nanoTime() - rightSpringStartNanos) * 1e-9f);
            float c2 = rightSpringV0 + rightSpringOmega * rightSpringX0;
            float decay = (float) Math.exp(-rightSpringOmega * t);
            float disp = (rightSpringX0 + c2 * t) * decay;
            float vel = (rightSpringV0 - rightSpringOmega * c2 * t) * decay;
            if ((Math.abs(disp) < 0.0012f && Math.abs(vel) < 0.02f) || t >= RIGHT_SPRING_MAX_SEC) {
                finishRightSpring(rightSpringTargetSlot, totalRightPages, rightSpringUpdatePin, nowUp);
            } else {
                rightPos = rightSpringTargetSlot + disp;
                rightCurPage = positiveMod(Math.round(rightPos), totalRightPages);
            }
        }

        // Smooth left clock style transition
        if (touchMode != TOUCH_DRAG_LEFT) {
            if (clockSettling) {
                float f = clamp01((nowUp - clockSettleStartMs) / (float) Math.max(1L, clockSettleDurMs));
                clockPos = clockSettleFrom + (clockTargetStyle - clockSettleFrom) * easeOutCubic(f);
                if (f >= 1f) {
                    clockPos = clockTargetStyle;
                    clockSettling = false;
                }
            } else {
                clockPos = clockTargetStyle;
            }
        }

        // Exponential damped glides for AQI marker & live bars
        float dampFast = 1f - (float) Math.exp(-8.0 * dt);
        float dampMed = 1f - (float) Math.exp(-6.5 * dt);
        aqiMarkerAnim = dampApproach(aqiMarkerAnim, model.aqiFraction, dampFast);

        float targetTopPct = 0.35f;
        float targetBotPct = 0.35f;
        if (rightCurPage < livePages) {
            int topIdx = rightCurPage * 2;
            int botIdx = topIdx + 1;
            if (topIdx < liveCount) {
                targetTopPct = combinedLive.get(topIdx).pct / 100f;
            }
            if (botIdx < liveCount) {
                targetBotPct = combinedLive.get(botIdx).pct / 100f;
            }
        }
        liveFillTopAnim = dampApproach(liveFillTopAnim, targetTopPct, dampMed);
        liveFillBotAnim = dampApproach(liveFillBotAnim, targetBotPct, dampMed);

        float backdropAlpha = 1f;
        float leftAlpha = 1f;
        float leftScale = 1f;
        float leftDy = 0f;
        float rightTopAlpha = 1f;
        float rightTopScale = 1f;
        float rightTopDy = 0f;
        float rightBotAlpha = 1f;
        float rightBotScale = 1f;
        float rightBotDy = 0f;

        float wakeFrac = 0f;
        float glowIntensity = 0f;
        float glowExpand = 0f;
        int focusTarget = WAKE_TARGET_NONE;
        float focusAlpha = 1f;
        float focusScale = 1f;
        float focusDx = 0f;
        float focusDy = 0f;
        float focusHighlight = 0f;

        if (embeddedOverlayMode) {
            if (transState == TRANS_LOCKING || (transState == TRANS_UNLOCKING && unlockFromInterrupt)) {
                float p = clamp01(lockProgress);
                backdropAlpha = easeOutCubic(clamp01(p / 0.56f));
                float leftE = easeOutCubic(clamp01((p - 0.24f) / 0.67f));
                leftAlpha = leftE;
                leftScale = 0.94f + 0.06f * leftE;
                leftDy = (1f - leftE) * 16f * u;

                float topE = easeOutCubic(clamp01((p - 0.34f) / 0.60f));
                rightTopAlpha = topE;
                rightTopScale = 0.93f + 0.07f * topE;
                rightTopDy = (1f - topE) * 18f * u;

                float botE = easeOutCubic(clamp01((p - 0.42f) / 0.58f));
                rightBotAlpha = botE;
                rightBotScale = 0.93f + 0.07f * botE;
                rightBotDy = (1f - botE) * 20f * u;
            } else if (transState == TRANS_UNLOCKING && unlockHasModuleTarget && activePressTarget != WAKE_TARGET_NONE) {
                float uProg = unlockRawFrac;
                float otherOut = easeOutCubic(clamp01(uProg / 0.40f));
                float oAlpha = 1f - otherOut;
                float oScale = 1f - 0.055f * otherOut;
                float oDy = -8f * u * otherOut;
                leftAlpha = oAlpha;
                leftScale = oScale;
                leftDy = oDy;
                rightTopAlpha = oAlpha;
                rightTopScale = oScale;
                rightTopDy = oDy;
                rightBotAlpha = oAlpha;
                rightBotScale = oScale;
                rightBotDy = oDy;

                float heroExpand = easeOutCubic(clamp01(uProg / 0.62f));
                float startS = 1f - 0.045f * easeOutCubic(unlockStartPressDepth);
                focusTarget = activePressTarget;
                focusScale = startS + (1.055f - startS) * heroExpand;
                focusDx = unlockTargetShiftX * heroExpand;
                focusDy = unlockTargetShiftY * heroExpand;
                focusAlpha = 1f - easeOutCubic(clamp01((uProg - 0.18f) / 0.48f));
                glowExpand = uProg;
                focusHighlight = (uProg < 0.20f)
                        ? (0.65f + 0.35f * easeOutCubic(uProg / 0.20f))
                        : clamp01(1f - (uProg - 0.20f) / 0.35f);
                glowIntensity = 0f;

                backdropAlpha = 1f - easeOutCubic(clamp01((uProg - 0.12f) / 0.64f));
            } else if (transState == TRANS_UNLOCKING) {
                float uProg = unlockRawFrac;
                glowExpand = uProg;
                glowIntensity = (uProg < 0.24f)
                        ? easeOutCubic(uProg / 0.24f)
                        : clamp01(1f - (uProg - 0.24f) / 0.32f);
                float contentOut = easeOutCubic(clamp01(uProg / 0.58f));
                float cAlpha = 1f - contentOut;
                float cScale = 1f - 0.045f * contentOut;
                float cDy = -10f * u * contentOut;

                leftAlpha = cAlpha;
                leftScale = cScale;
                leftDy = cDy;
                rightTopAlpha = cAlpha;
                rightTopScale = cScale;
                rightTopDy = cDy;
                rightBotAlpha = cAlpha;
                rightBotScale = cScale;
                rightBotDy = cDy;

                backdropAlpha = 1f - easeOutCubic(clamp01((uProg - 0.14f) / 0.68f));
            }
        } else {
            // Standalone DreamService choreography (same warm editorial backdrop, zero black flash)
            if (wakeTriggered && unlockHasModuleTarget && activePressTarget != WAKE_TARGET_NONE) {
                wakeFrac = clamp01((nowUp - wakeStartMs) / (float) WAKE_RIPPLE_MS);
                glowExpand = wakeFrac;
                float otherOut = easeOutCubic(clamp01(wakeFrac / 0.55f));
                float oAlpha = 1f - otherOut;
                float oScale = 1f - 0.05f * otherOut;
                float oDy = -8f * u * otherOut;
                leftAlpha = oAlpha;
                leftScale = oScale;
                leftDy = oDy;
                rightTopAlpha = oAlpha;
                rightTopScale = oScale;
                rightTopDy = oDy;
                rightBotAlpha = oAlpha;
                rightBotScale = oScale;
                rightBotDy = oDy;

                float heroExpand = easeOutCubic(wakeFrac);
                float startS = 1f - 0.045f * easeOutCubic(unlockStartPressDepth);
                focusTarget = activePressTarget;
                focusScale = startS + (1.055f - startS) * heroExpand;
                focusDx = unlockTargetShiftX * heroExpand;
                focusDy = unlockTargetShiftY * heroExpand;
                focusAlpha = 1f - easeInOutCubic(clamp01((wakeFrac - 0.35f) / 0.65f));
                focusHighlight = (wakeFrac < 0.35f)
                        ? (0.65f + 0.35f * easeOutCubic(wakeFrac / 0.35f))
                        : clamp01(1f - (wakeFrac - 0.35f) / 0.65f);
                glowIntensity = 0f;
            } else if (wakeTriggered) {
                wakeFrac = clamp01((nowUp - wakeStartMs) / (float) WAKE_RIPPLE_MS);
                glowExpand = wakeFrac;
                if (wakeFrac <= 0.367f) {
                    glowIntensity = easeOutCubic(wakeFrac / 0.367f);
                } else {
                    float fadeFrac = clamp01((wakeFrac - 0.367f) / 0.633f);
                    float outEase = easeInOutCubic(fadeFrac);
                    glowIntensity = 1f - 0.35f * fadeFrac;
                    float cAlpha = 1f - outEase;
                    float cScale = 1f - 0.04f * outEase;
                    float cDy = -8f * u * outEase;
                    leftAlpha = cAlpha;
                    leftScale = cScale;
                    leftDy = cDy;
                    rightTopAlpha = cAlpha;
                    rightTopScale = cScale;
                    rightTopDy = cDy;
                    rightBotAlpha = cAlpha;
                    rightBotScale = cScale;
                    rightBotDy = cDy;
                }
            } else if (entranceFrac < 0.999f) {
                float p = entranceFrac;
                float leftE = easeOutCubic(clamp01((p - 0.06f) / 0.72f));
                leftAlpha = leftE;
                leftScale = 0.945f + 0.055f * leftE;
                leftDy = (1f - leftE) * 14f * u;

                float topE = easeOutCubic(clamp01((p - 0.16f) / 0.68f));
                rightTopAlpha = topE;
                rightTopScale = 0.935f + 0.065f * topE;
                rightTopDy = (1f - topE) * 16f * u;

                float botE = easeOutCubic(clamp01((p - 0.24f) / 0.68f));
                rightBotAlpha = botE;
                rightBotScale = 0.935f + 0.065f * botE;
                rightBotDy = (1f - botE) * 18f * u;
            }
        }

        if (!wakeTriggered && (!embeddedOverlayMode || transState == TRANS_LOCKED)
                && activePressTarget != WAKE_TARGET_NONE && pressDepth > 0.001f) {
            focusTarget = activePressTarget;
            float pEase = easeOutCubic(pressDepth);
            focusScale = 1f - 0.045f * pEase;
            focusAlpha = 1f;
            focusDx = 0f;
            focusDy = 0f;
            focusHighlight = pEase * 0.85f;
            glowExpand = pEase * 0.35f;
        }

        boolean hasLive = liveCount > 0;
        boolean transitioning = isAnyTransitionActive(hasLive, targetTopPct, targetBotPct)
                || (wakeTriggered && wakeFrac < 1f);

        rebuildDialCacheIfNeeded();

        // 1. Full-bleed background with choreographed backdropAlpha (zero FBO layer, cached bitmap blit)
        if (backdropAlpha > 0.004f) {
            if (isNight) {
                fillPaint.setShader(null);
                fillPaint.setColor(applyAlpha(NIGHT_BG, backdropAlpha));
                canvas.drawRect(0f, 0f, viewW, viewH, fillPaint);
            } else if (dayBgBmp != null && !dayBgBmp.isRecycled()) {
                bmpPaint.setAlpha(clampByte(Math.round(backdropAlpha * 255f)));
                canvas.drawBitmap(dayBgBmp, null, fullViewRect, bmpPaint);
                bmpPaint.setAlpha(255);
            } else {
                fillPaint.setShader(null);
                fillPaint.setColor(applyAlpha(DAY_BG_TOP, backdropAlpha));
                canvas.drawRect(0f, 0f, viewW, viewH, fillPaint);
            }
        }

        float nightRightMul = isNight ? 0.88f : 1f;
        boolean smoothClock = transitioning || (!isNight && model.presenceOn && clockPos > 1.5f) || hasLive;

        canvas.save();
        canvas.translate(burnInDx, burnInDy);

        if (leftAlpha > 0.01f) {
            canvas.save();
            if (Math.abs(leftDy) > 0.1f) {
                canvas.translate(0f, leftDy);
            }
            if (Math.abs(leftScale - 1f) > 0.001f) {
                canvas.scale(leftScale, leftScale, leftAreaRect.centerX(), leftAreaRect.centerY());
            }
            drawLeftClockArea(canvas, nowWall, nowUp, leftAlpha, smoothClock);
            canvas.restore();
        }

        if (rightTopAlpha > 0.01f || rightBotAlpha > 0.01f
                || (focusTarget != WAKE_TARGET_NONE && focusAlpha > 0.01f)) {
            drawRightColumnArea(canvas, nowUp, liveCount, livePages, totalRightPages,
                    rightTopAlpha * nightRightMul, rightTopScale, rightTopDy,
                    rightBotAlpha * nightRightMul, rightBotScale, rightBotDy,
                    focusTarget, focusAlpha * nightRightMul, focusScale,
                    focusDx, focusDy, focusHighlight, glowExpand);
        }

        if ((wakeTriggered || (embeddedOverlayMode && transState == TRANS_UNLOCKING && !unlockFromInterrupt))
                && glowIntensity > 0.01f) {
            drawWakeGlassIllumination(canvas, glowExpand, glowIntensity);
        } else if (!wakeTriggered && (!embeddedOverlayMode || transState == TRANS_LOCKED)
                && focusTarget == WAKE_TARGET_NONE && pressGlowAlpha > 0.01f) {
            drawWakeGlassIllumination(canvas, pressGlowAlpha * 0.35f, pressGlowAlpha * 0.70f);
        }

        canvas.restore();

        if (!embeddedOverlayMode && wakeTriggered && wakeFrac >= 1f && !wakeDispatched) {
            wakeDispatched = true;
            final String targetEid = pendingWakeEntityId;
            final String targetTitle = pendingWakeTitle;
            final String targetIcon = pendingWakeIcon;
            final float srcX = pendingWakeSourceX;
            final float srcY = pendingWakeSourceY;
            pendingWakeEntityId = null;
            pendingWakeTitle = null;
            pendingWakeIcon = null;
            pendingWakeSourceX = Float.NaN;
            pendingWakeSourceY = Float.NaN;
            if (wakeListener != null) {
                post(new Runnable() {
                    @Override
                    public void run() {
                        if (wakeListener != null) {
                            wakeListener.onWakeRequested(targetEid, targetTitle, targetIcon, srcX, srcY);
                        }
                    }
                });
            }
            return;
        }

        scheduleNextFrame(nowWall, hasLive, transitioning);
    }

    // ==================== Left Editorial Clock Column ====================

    private void drawLeftClockArea(Canvas canvas, long nowWall, long nowUp, float sceneAlpha, boolean smoothClock) {
        float maxIdx = CLOCK_STYLE_COUNT - 1f;
        for (int idx = 0; idx < CLOCK_STYLE_COUNT; idx++) {
            float alpha;
            float yShift;
            float s;
            if (clockPos < 0f) {
                if (idx != 0) continue;
                alpha = sceneAlpha;
                yShift = -clockPos * 22f * u;
                s = 1f;
            } else if (clockPos > maxIdx) {
                if (idx != CLOCK_STYLE_COUNT - 1) continue;
                alpha = sceneAlpha;
                yShift = -(clockPos - maxIdx) * 22f * u;
                s = 1f;
            } else {
                float diff = clockPos - idx;
                float absDiff = Math.abs(diff);
                if (absDiff >= 0.99f) continue;
                alpha = (1f - absDiff) * sceneAlpha;
                yShift = -diff * 20f * u;
                s = 1f - 0.04f * absDiff;
            }

            if (alpha <= 0.01f) continue;
            canvas.save();
            if (Math.abs(yShift) > 0.1f) canvas.translate(0f, yShift);
            if (s < 0.999f) canvas.scale(s, s, dialCx, dialCy);
            if (idx == 0) {
                drawEditorialHeroClock(canvas, nowWall, nowUp, alpha, smoothClock);
            } else if (idx == 1) {
                drawStackedPosterClock(canvas, nowWall, alpha);
            } else {
                drawAnalogDialClock(canvas, nowWall, alpha, smoothClock);
            }
            canvas.restore();
        }

        if (touchMode == TOUCH_DRAG_LEFT || clockSettling) {
            float dotX = offX + 18f * u;
            float dotMidY = dialCy;
            float sep = 12f * u;
            float p = Math.max(0f, Math.min(maxIdx, clockPos));
            int idleCol = isNight ? (0x44000000 | nightInkRgb) : (0x44000000 | dayInkRgb);
            int actCol = isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY;
            for (int i = 0; i < CLOCK_STYLE_COUNT; i++) {
                float activeW = clamp01(1f - Math.abs(p - i));
                dotPaint.setColor(applyAlpha(lerpColor(idleCol, actCol, activeW), sceneAlpha));
                float dotR = (2.4f + 1.4f * activeW) * u;
                canvas.drawCircle(dotX, dotMidY + (i - 1f) * sep, dotR, dotPaint);
            }
        }
    }

    private void drawEditorialHeroClock(Canvas canvas, long nowWall, long nowUp, float alpha, boolean smoothClock) {
        cal.setTimeInMillis(nowWall);
        int h = cal.get(Calendar.HOUR_OF_DAY);
        int m = cal.get(Calendar.MINUTE);
        int s = cal.get(Calendar.SECOND);
        float sec = smoothClock ? (s + cal.get(Calendar.MILLISECOND) / 1000f) : (float) s;

        float textL = offX + 44f * u;

        // 1. Top Date + Lunar header (warm cream ink matching reference location label)
        textPaint.setTypeface(textBoldTypeface);
        textPaint.setTextSize(18.5f * u);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(applyAlpha(isNight ? NIGHT_INK_CREAM : DAY_INK_CREAM, alpha));
        String dateClipped = TextUtils.ellipsize(dateHeaderStr, textPaint, 408f * u, TextUtils.TruncateAt.END).toString();
        canvas.drawText(dateClipped, textL, offY + 68f * u, textPaint);

        // 2. Giant Rounded Hero Clock (HH : MM)
        String hh = TWO_DIGITS[h % 24];
        String mm = TWO_DIGITS[m % 60];
        clockPaint.setTextSize(118f * u);
        clockPaint.setTextAlign(Paint.Align.LEFT);
        clockPaint.setColor(applyAlpha(isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY, alpha));

        float clockBaseY = offY + 210f * u;
        float clockL = offX + 40f * u;
        canvas.drawText(hh, clockL, clockBaseY, clockPaint);
        float hhW = clockPaint.measureText(hh);
        float colonSpace = 28f * u;

        float colonPulse = smoothClock
                ? (0.58f + 0.42f * (float) Math.cos((cal.get(Calendar.MILLISECOND) / 1000.0) * Math.PI * 2.0))
                : ((s % 2 == 0) ? 0.96f : 0.42f);
        float colonCx = clockL + hhW + colonSpace * 0.5f;
        float colonCy = clockBaseY - 40f * u;
        float dotGap = 17f * u;
        float dotR = 5.8f * u;
        dotPaint.setColor(applyAlpha(isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY, alpha * colonPulse));
        canvas.drawCircle(colonCx, colonCy - dotGap, dotR, dotPaint);
        canvas.drawCircle(colonCx, colonCy + dotGap, dotR, dotPaint);

        canvas.drawText(mm, clockL + hhW + colonSpace, clockBaseY, clockPaint);
        float totalClockW = hhW + colonSpace + clockPaint.measureText(mm);

        // 3. Subtle hairline seconds bar below clock
        float barL = textL;
        float barW = Math.max(160f * u, Math.min(260f * u, totalClockW * 0.68f));
        float barTop = offY + 244f * u;
        float barH = 3.2f * u;
        secTrackRect.set(barL, barTop, barL + barW, barTop + barH);
        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(isNight ? (0x2A000000 | nightInkRgb) : (0x26000000 | dayInkRgb), alpha));
        canvas.drawRoundRect(secTrackRect, barH * 0.5f, barH * 0.5f, fillPaint);

        float frac = Math.max(0.03f, Math.min(1f, sec / 60f));
        secFillRect.set(barL, barTop, barL + barW * frac, barTop + barH);
        fillPaint.setColor(applyAlpha(isNight ? NIGHT_INK_PRIMARY : (0x99000000 | dayInkRgb), alpha));
        canvas.drawRoundRect(secFillRect, barH * 0.5f, barH * 0.5f, fillPaint);

        // 4. Bottom Weather & Environment Summary
        drawWeatherIconEditorial(canvas, sunCx, sunCy, sunR, model.sunBelowHorizon, alpha, nowUp);

        textPaint.setTypeface(textBoldTypeface);
        textPaint.setFontFeatureSettings("tnum");
        textPaint.setTextSize(22f * u);
        textPaint.setColor(applyAlpha(isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY, alpha));
        String line1 = model.primaryRoomLabel + " " + model.livingTempStr + " · 湿度 " + model.livingHumStr;
        canvas.drawText(line1, textL, offY + 382f * u, textPaint);

        textPaint.setTypeface(textTypeface);
        textPaint.setTextSize(18.5f * u);
        int line2Col = model.pmAlert
                ? (isNight ? NIGHT_INK_ALERT : DAY_INK_ALERT_TEXT)
                : (isNight ? NIGHT_INK_SECONDARY : DAY_INK_SECONDARY);
        textPaint.setColor(applyAlpha(line2Col, alpha));
        String line2 = "室外 " + model.outdoorTempStr + " · PM2.5 " + model.pm25Str + " " + model.aqiLabel;
        canvas.drawText(line2, textL, offY + 416f * u, textPaint);
        textPaint.setFontFeatureSettings(null);
    }

    private void drawStackedPosterClock(Canvas canvas, long nowWall, float alpha) {
        cal.setTimeInMillis(nowWall);
        String hh = TWO_DIGITS[cal.get(Calendar.HOUR_OF_DAY) % 24];
        String mm = TWO_DIGITS[cal.get(Calendar.MINUTE) % 60];

        clockPaint.setTextSize(144f * u);
        clockPaint.setTextAlign(Paint.Align.CENTER);
        clockPaint.setColor(applyAlpha(isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY, alpha));

        float cx = offX + 254f * u;
        canvas.drawText(hh, cx, offY + 194f * u, clockPaint);
        canvas.drawText(mm, cx, offY + 332f * u, clockPaint);
        clockPaint.setTextAlign(Paint.Align.LEFT);

        textPaint.setTypeface(textBoldTypeface);
        textPaint.setFontFeatureSettings("tnum");
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(16.5f * u);
        textPaint.setColor(applyAlpha(isNight ? NIGHT_INK_SECONDARY : DAY_INK_SECONDARY, alpha));
        String cap = (cal.get(Calendar.MONTH) + 1) + "月" + cal.get(Calendar.DAY_OF_MONTH) + "日 · 客厅 "
                + model.livingTempStr + " · 室外 " + model.outdoorTempStr;
        canvas.drawText(cap, cx, offY + 410f * u, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setFontFeatureSettings(null);
    }

    private void drawAnalogDialClock(Canvas canvas, long nowWall, float alphaMul, boolean smoothHands) {
        if (dialFaceBmp != null && !dialFaceBmp.isRecycled()) {
            bmpPaint.setAlpha(clampByte(Math.round(alphaMul * 255f)));
            canvas.drawBitmap(dialFaceBmp, dialBmpLeft, dialBmpTop, bmpPaint);
            bmpPaint.setAlpha(255);
        }

        float dScale = (dialR * 2f) / 240f;
        cal.setTimeInMillis(nowWall);
        int h = cal.get(Calendar.HOUR_OF_DAY);
        int m = cal.get(Calendar.MINUTE);
        float sec = smoothHands
                ? (cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f)
                : (float) cal.get(Calendar.SECOND);

        float secDeg = sec * 6f;
        float minDeg = (m + sec / 60f) * 6f;
        float hourDeg = ((h % 12) + m / 60f + sec / 3600f) * 30f;

        int handMainCol = applyAlpha(isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY, alphaMul);
        int secHandCol = applyAlpha(isNight ? NIGHT_SEC_HAND : DAY_SEC_HAND, alphaMul);

        // Hour hand
        canvas.save();
        canvas.rotate(hourDeg, dialCx, dialCy);
        handPaint.setColor(handMainCol);
        handPaint.setStrokeWidth(3.2f * dScale);
        canvas.drawLine(dialCx, dialCy, dialCx, dialCy - 18f * dScale, handPaint);
        handPaint.setStrokeWidth(7.6f * dScale);
        canvas.drawLine(dialCx, dialCy - 18f * dScale, dialCx, dialCy - 56f * dScale, handPaint);
        canvas.restore();

        // Minute hand
        canvas.save();
        canvas.rotate(minDeg, dialCx, dialCy);
        handPaint.setColor(handMainCol);
        handPaint.setStrokeWidth(2.8f * dScale);
        canvas.drawLine(dialCx, dialCy, dialCx, dialCy - 22f * dScale, handPaint);
        handPaint.setStrokeWidth(6.0f * dScale);
        canvas.drawLine(dialCx, dialCy - 22f * dScale, dialCx, dialCy - 86f * dScale, handPaint);
        canvas.restore();

        // Second hand
        canvas.save();
        canvas.rotate(secDeg, dialCx, dialCy);
        handPaint.setColor(secHandCol);
        handPaint.setStrokeWidth(2.2f * dScale);
        canvas.drawLine(dialCx, dialCy + 16f * dScale, dialCx, dialCy - 95f * dScale, handPaint);
        canvas.restore();

        capPaint.setColor(applyAlpha(isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY, alphaMul));
        canvas.drawCircle(dialCx, dialCy, 5.4f * dScale, capPaint);
        capPaint.setColor(secHandCol);
        canvas.drawCircle(dialCx, dialCy, 2.8f * dScale, capPaint);
    }

    private void drawWeatherIconEditorial(Canvas canvas, float cx, float cy, float r,
                                          boolean isMoon, float alpha, long nowUp) {
        String weatherKey = isMoon ? "weather-night" : "white-balance-sunny";
        Bitmap wBmp = colorIconBitmaps.get(weatherKey + "@" + weatherIconDim);
        if (wBmp != null) {
            bmpPaint.setAlpha(clampByte(Math.round(alpha * 255f)));
            canvas.drawBitmap(wBmp, cx - wBmp.getWidth() * 0.5f, cy - wBmp.getHeight() * 0.5f, bmpPaint);
            bmpPaint.setAlpha(255);
            return;
        }

        int col = isNight ? NIGHT_INK_PRIMARY : DAY_INK_CREAM;
        if (isMoon) {
            fillPaint.setShader(null);
            fillPaint.setColor(applyAlpha(col, alpha));
            canvas.drawPath(crescentPath, fillPaint);

            double tw1 = 0.55 + 0.45 * Math.sin((nowUp % 3600L) / 3600.0 * Math.PI * 2.0);
            dotPaint.setColor(applyAlpha(col, alpha * (float) tw1));
            canvas.drawCircle(cx + r * 0.52f, cy - r * 0.42f, 1.5f * u, dotPaint);
            return;
        }

        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(col, alpha));
        canvas.drawCircle(cx, cy, r * 0.42f, fillPaint);

        float rayRot = (nowUp % 60_000L) * 0.004f;
        canvas.save();
        canvas.rotate(rayRot, cx, cy);
        tickPaint.setColor(applyAlpha(col, alpha * 0.92f));
        tickPaint.setStrokeWidth(2.0f * u);
        float inner = r * 0.60f;
        float outer = r * 0.85f;
        for (int i = 0; i < 8; i++) {
            double ang = i * (Math.PI / 4.0);
            float cosA = (float) Math.cos(ang);
            float sinA = (float) Math.sin(ang);
            canvas.drawLine(cx + inner * cosA, cy + inner * sinA,
                    cx + outer * cosA, cy + outer * sinA, tickPaint);
        }
        canvas.restore();
    }

    // ==================== Right 416u x 416u Editorial Grid & Live Column ====================

    private void resetRightPagingState() {
        rightCurPage = 0;
        rightPos = 0f;
        dragStartRightPos = 0f;
        rightDragCaughtMidFlip = false;
        rightManualPinned = false;
        rightSettling = false;
        rightSpringTargetSlot = 0;
        rightSpringX0 = 0f;
        rightSpringV0 = 0f;
        rightSpringOmega = RIGHT_SPRING_OMEGA;
        rightSpringStartNanos = 0L;
        rightSpringUpdatePin = false;
        rightAutoCycling = false;
        rightAutoFromPage = 0;
        rightAutoToPage = 0;
        rightAutoProg = 0f;
        rightAutoStartMs = 0L;
    }

    private float getRightPageStridePx() {
        float h = rightAreaRect.height();
        if (h <= 1f) {
            h = 416f * Math.max(1f, u);
        }
        return h + 26f * u;
    }

    private static int positiveMod(int a, int m) {
        if (m <= 0) return 0;
        int r = a % m;
        return r < 0 ? (r + m) : r;
    }

    private void startRightSpring(int targetSlot, float v0, int totalPages, boolean updateManualPin, long nowUp) {
        float x0 = rightPos - targetSlot;
        if (Math.abs(x0) < 0.002f && Math.abs(v0) < 0.05f) {
            finishRightSpring(targetSlot, totalPages, updateManualPin, nowUp);
            return;
        }
        float omega = RIGHT_SPRING_OMEGA;
        if (Math.abs(x0) > 1e-4f) {
            float needed = -v0 / x0;
            if (needed > omega) {
                omega = Math.min(RIGHT_SPRING_OMEGA_MAX, needed);
            }
        }
        rightSettling = true;
        rightAutoCycling = false;
        rightAutoProg = 0f;
        rightSpringTargetSlot = targetSlot;
        rightSpringX0 = x0;
        rightSpringV0 = v0;
        rightSpringOmega = omega;
        rightSpringStartNanos = System.nanoTime();
        rightSpringUpdatePin = updateManualPin;
    }

    private void finishRightSpring(int targetSlot, int totalPages, boolean updateManualPin, long nowUp) {
        int settledPage = positiveMod(targetSlot, totalPages);
        rightCurPage = settledPage;
        rightPos = settledPage;
        rightSettling = false;
        rightSpringTargetSlot = settledPage;
        rightSpringX0 = 0f;
        rightSpringV0 = 0f;
        rightSpringStartNanos = 0L;
        if (updateManualPin) {
            rightManualPinned = (settledPage != 0);
        }
        liveCycleStartMs = nowUp;
    }

    private void drawRightColumnArea(Canvas canvas, long nowUp, int liveCount, int livePages,
                                     int totalPages, float topAlpha, float topScale, float topDy,
                                     float botAlpha, float botScale, float botDy,
                                     int focusTarget, float focusAlpha, float focusScale,
                                     float focusDx, float focusDy, float focusHighlight, float focusGlowExpand) {
        float avgAlpha = (topAlpha + botAlpha) * 0.5f;
        if (rightAutoCycling && rightAutoProg > 0.0008f && rightAutoProg < 0.9992f) {
            float dFrom = -rightAutoProg;
            float dTo = 1f - rightAutoProg;
            if (Math.abs(dFrom) >= Math.abs(dTo)) {
                drawRightPageWithFlip(canvas, rightAutoFromPage, dFrom, liveCount, livePages,
                        topAlpha, topScale, topDy, botAlpha, botScale, botDy, nowUp, true,
                        WAKE_TARGET_NONE, 1f, 1f, 0f, 0f, 0f, 0f);
                drawRightPageWithFlip(canvas, rightAutoToPage, dTo, liveCount, livePages,
                        topAlpha, topScale, topDy, botAlpha, botScale, botDy, nowUp, false,
                        WAKE_TARGET_NONE, 1f, 1f, 0f, 0f, 0f, 0f);
            } else {
                drawRightPageWithFlip(canvas, rightAutoToPage, dTo, liveCount, livePages,
                        topAlpha, topScale, topDy, botAlpha, botScale, botDy, nowUp, false,
                        WAKE_TARGET_NONE, 1f, 1f, 0f, 0f, 0f, 0f);
                drawRightPageWithFlip(canvas, rightAutoFromPage, dFrom, liveCount, livePages,
                        topAlpha, topScale, topDy, botAlpha, botScale, botDy, nowUp, true,
                        WAKE_TARGET_NONE, 1f, 1f, 0f, 0f, 0f, 0f);
            }
            drawRightPaginationDots(canvas, totalPages, rightAutoFromPage, rightAutoToPage, rightAutoProg, avgAlpha);
            return;
        }

        int baseSlot = (int) Math.floor(rightPos);
        float frac = rightPos - baseSlot;
        int pageA = positiveMod(baseSlot, totalPages);
        int pageB = positiveMod(baseSlot + 1, totalPages);

        if (frac <= 0.0008f || frac >= 0.9992f) {
            int settledPage = (frac >= 0.5f) ? pageB : pageA;
            renderRightPage(canvas, settledPage, liveCount, livePages,
                    topAlpha, topScale, topDy, botAlpha, botScale, botDy, 0f, 1f, nowUp, true,
                    focusTarget, focusAlpha, focusScale, focusDx, focusDy, focusHighlight, focusGlowExpand);
            drawRightPaginationDots(canvas, totalPages, settledPage, settledPage, 0f, avgAlpha);
            return;
        }

        float dA = -frac;
        float dB = 1f - frac;
        boolean primaryA = (pageA == rightCurPage);
        boolean primaryB = (pageB == rightCurPage);
        if (Math.abs(dA) >= Math.abs(dB)) {
            drawRightPageWithFlip(canvas, pageA, dA, liveCount, livePages,
                    topAlpha, topScale, topDy, botAlpha, botScale, botDy, nowUp, primaryA,
                    focusTarget, focusAlpha, focusScale, focusDx, focusDy, focusHighlight, focusGlowExpand);
            drawRightPageWithFlip(canvas, pageB, dB, liveCount, livePages,
                    topAlpha, topScale, topDy, botAlpha, botScale, botDy, nowUp, primaryB,
                    focusTarget, focusAlpha, focusScale, focusDx, focusDy, focusHighlight, focusGlowExpand);
        } else {
            drawRightPageWithFlip(canvas, pageB, dB, liveCount, livePages,
                    topAlpha, topScale, topDy, botAlpha, botScale, botDy, nowUp, primaryB,
                    focusTarget, focusAlpha, focusScale, focusDx, focusDy, focusHighlight, focusGlowExpand);
            drawRightPageWithFlip(canvas, pageA, dA, liveCount, livePages,
                    topAlpha, topScale, topDy, botAlpha, botScale, botDy, nowUp, primaryA,
                    focusTarget, focusAlpha, focusScale, focusDx, focusDy, focusHighlight, focusGlowExpand);
        }
        drawRightPaginationDots(canvas, totalPages, pageA, pageB, frac, avgAlpha);
    }

    private void drawRightPageWithFlip(Canvas canvas, int page, float d, int liveCount, int livePages,
                                       float topAlpha, float topScale, float topDy,
                                       float botAlpha, float botScale, float botDy,
                                       long nowUp, boolean primarySlot,
                                       int focusTarget, float focusAlpha, float focusScale,
                                       float focusDx, float focusDy, float focusHighlight, float focusGlowExpand) {
        float absD = Math.abs(d);
        if (absD >= 0.995f) return;

        float alphaMul = clamp01(1f - absD * absD * (0.35f + 0.65f * absD));
        if (alphaMul <= 0.01f) return;

        float stride = getRightPageStridePx();
        float ty = d * stride;
        float cardScale = 1f - 0.12f * absD;
        float tiltRad = -d * RIGHT_FLIP_MAX_TILT_RAD;
        float cosT = (float) Math.cos(tiltRad);
        float sinT = (float) Math.sin(tiltRad);
        float focal = Math.max(1f, rightAreaRect.height() * 2.6f);
        float cx = rightAreaRect.centerX();
        float cy = rightAreaRect.centerY();

        rightCardVals[0] = 1f;
        rightCardVals[1] = 0f;
        rightCardVals[2] = 0f;
        rightCardVals[3] = 0f;
        rightCardVals[4] = cosT;
        rightCardVals[5] = 0f;
        rightCardVals[6] = 0f;
        rightCardVals[7] = -sinT / focal;
        rightCardVals[8] = 1f;
        rightCardMatrix.setValues(rightCardVals);
        rightCardMatrix.preScale(cardScale, cardScale);
        rightCardMatrix.preTranslate(-cx, -cy);
        rightCardMatrix.postTranslate(cx, cy + ty);

        int dragFocus = (absD < 0.05f) ? focusTarget : WAKE_TARGET_NONE;
        canvas.save();
        canvas.concat(rightCardMatrix);
        renderRightPage(canvas, page, liveCount, livePages,
                topAlpha * alphaMul, topScale, topDy,
                botAlpha * alphaMul, botScale, botDy,
                0f, 1f, nowUp, primarySlot,
                dragFocus, focusAlpha * alphaMul, focusScale,
                focusDx, focusDy, focusHighlight, focusGlowExpand);
        canvas.restore();
    }

    private void renderRightPage(Canvas canvas, int page, int liveCount, int livePages,
                                 float topAlpha, float topScale, float topDy,
                                 float botAlpha, float botScale, float botDy,
                                 float yShift, float scale, long nowUp, boolean primarySlot,
                                 int focusTarget, float focusAlpha, float focusScale,
                                 float focusDx, float focusDy, float focusHighlight, float focusGlowExpand) {
        canvas.save();
        if (Math.abs(yShift) > 0.1f) canvas.translate(0f, yShift);
        if (scale < 0.999f) canvas.scale(scale, scale, rightAreaRect.centerX(), rightAreaRect.centerY());

        int effFocus = (primarySlot && isFocusTargetOnPage(page, liveCount, livePages, focusTarget))
                ? focusTarget : WAKE_TARGET_NONE;
        boolean isSoloLive = (page < livePages) && (page * 2 + 1 >= liveCount);

        if (isSoloLive) {
            int topIdx = page * 2;
            if (topAlpha > 0.01f && topIdx < liveCount && effFocus != WAKE_TARGET_FULL_RIGHT) {
                canvas.save();
                if (Math.abs(topDy) > 0.1f) canvas.translate(0f, topDy);
                if (Math.abs(topScale - 1f) > 0.001f) {
                    canvas.scale(topScale, topScale, rightAreaRect.centerX(), rightAreaRect.centerY());
                }
                float fillT = primarySlot ? liveFillTopAnim : (combinedLive.get(topIdx).pct / 100f);
                drawEditorialSoloLiveCard(canvas, rightAreaRect, combinedLive.get(topIdx), topAlpha, nowUp, fillT);
                canvas.restore();
            }
        } else {
            if (topAlpha > 0.01f) {
                canvas.save();
                if (Math.abs(topDy) > 0.1f) canvas.translate(0f, topDy);
                if (Math.abs(topScale - 1f) > 0.001f) canvas.scale(topScale, topScale, rowTopRect.centerX(), rowTopRect.centerY());
                if (page < livePages) {
                    int topIdx = page * 2;
                    if (topIdx < liveCount && effFocus != WAKE_TARGET_TOP_ROW) {
                        float fillT = primarySlot ? liveFillTopAnim : (combinedLive.get(topIdx).pct / 100f);
                        drawEditorialLiveCard(canvas, rowTopRect, combinedLive.get(topIdx), topAlpha, nowUp, fillT);
                    }
                } else if (page == livePages) {
                    if (effFocus != WAKE_TARGET_TILE_TL) {
                        drawEditorialTile(canvas, tileTLRect, model.sceneIcon, model.sceneLabel, model.sceneTone, topAlpha);
                    }
                    if (effFocus != WAKE_TARGET_TILE_TR) {
                        drawEditorialTile(canvas, tileTRRect, "lightbulb", model.lightsLabel, model.lightsTone, topAlpha);
                    }
                } else {
                    if (effFocus != WAKE_TARGET_TOP_ROW) {
                        drawRoomsCard(canvas, rowTopRect, topAlpha);
                    }
                }
                canvas.restore();
            }

            if (botAlpha > 0.01f) {
                canvas.save();
                if (Math.abs(botDy) > 0.1f) canvas.translate(0f, botDy);
                if (Math.abs(botScale - 1f) > 0.001f) canvas.scale(botScale, botScale, rowBotRect.centerX(), rowBotRect.centerY());
                if (page < livePages) {
                    int botIdx = page * 2 + 1;
                    if (botIdx < liveCount && effFocus != WAKE_TARGET_BOT_ROW) {
                        float fillB = primarySlot ? liveFillBotAnim : (combinedLive.get(botIdx).pct / 100f);
                        drawEditorialLiveCard(canvas, rowBotRect, combinedLive.get(botIdx), botAlpha, nowUp, fillB);
                    }
                } else if (page == livePages) {
                    if (effFocus != WAKE_TARGET_TILE_BL) {
                        drawEditorialTile(canvas, tileBLRect, resolveCurtainIconKey(), model.curtainLabel, model.curtainTone, botAlpha);
                    }
                    if (effFocus != WAKE_TARGET_TILE_BR) {
                        drawEditorialTile(canvas, tileBRRect, resolveAcIconKey(), model.acLabel, model.acTone, botAlpha);
                    }
                } else {
                    if (effFocus != WAKE_TARGET_BOT_ROW) {
                        drawAqiCard(canvas, rowBotRect, botAlpha);
                    }
                }
                canvas.restore();
            }
        }

        if (effFocus != WAKE_TARGET_NONE && focusAlpha > 0.01f) {
            RectF focusRect = getTargetRect(effFocus);
            if (focusRect != null) {
                canvas.save();
                if (Math.abs(focusDx) > 0.1f || Math.abs(focusDy) > 0.1f) {
                    canvas.translate(focusDx, focusDy);
                }
                if (Math.abs(focusScale - 1f) > 0.0005f) {
                    canvas.scale(focusScale, focusScale, focusRect.centerX(), focusRect.centerY());
                }
                drawFocusedRightItem(canvas, page, liveCount, livePages, effFocus, focusAlpha, nowUp, primarySlot);
                if (focusHighlight > 0.005f) {
                    drawFocusTileHighlight(canvas, focusRect, 32f * u, focusHighlight * focusAlpha, focusGlowExpand);
                }
                canvas.restore();
            }
        }

        canvas.restore();
    }

    private boolean isFocusTargetOnPage(int page, int liveCount, int livePages, int target) {
        if (target == WAKE_TARGET_NONE) return false;
        if (page < livePages) {
            int topIdx = page * 2;
            int botIdx = topIdx + 1;
            if (botIdx >= liveCount) {
                return target == WAKE_TARGET_FULL_RIGHT && topIdx < liveCount;
            }
            return (target == WAKE_TARGET_TOP_ROW && topIdx < liveCount)
                    || target == WAKE_TARGET_BOT_ROW;
        } else if (page == livePages) {
            return target == WAKE_TARGET_TILE_TL || target == WAKE_TARGET_TILE_TR
                    || target == WAKE_TARGET_TILE_BL || target == WAKE_TARGET_TILE_BR;
        } else {
            return target == WAKE_TARGET_TOP_ROW || target == WAKE_TARGET_BOT_ROW;
        }
    }

    private void drawFocusedRightItem(Canvas canvas, int page, int liveCount, int livePages,
                                      int target, float alpha, long nowUp, boolean primarySlot) {
        if (page < livePages) {
            int topIdx = page * 2;
            int botIdx = topIdx + 1;
            if (botIdx >= liveCount) {
                if (target == WAKE_TARGET_FULL_RIGHT && topIdx < liveCount) {
                    float fillT = primarySlot ? liveFillTopAnim : (combinedLive.get(topIdx).pct / 100f);
                    drawEditorialSoloLiveCard(canvas, rightAreaRect, combinedLive.get(topIdx), alpha, nowUp, fillT);
                }
            } else if (target == WAKE_TARGET_TOP_ROW && topIdx < liveCount) {
                float fillT = primarySlot ? liveFillTopAnim : (combinedLive.get(topIdx).pct / 100f);
                drawEditorialLiveCard(canvas, rowTopRect, combinedLive.get(topIdx), alpha, nowUp, fillT);
            } else if (target == WAKE_TARGET_BOT_ROW) {
                float fillB = primarySlot ? liveFillBotAnim : (combinedLive.get(botIdx).pct / 100f);
                drawEditorialLiveCard(canvas, rowBotRect, combinedLive.get(botIdx), alpha, nowUp, fillB);
            }
        } else if (page == livePages) {
            if (target == WAKE_TARGET_TILE_TL) {
                drawEditorialTile(canvas, tileTLRect, model.sceneIcon, model.sceneLabel, model.sceneTone, alpha);
            } else if (target == WAKE_TARGET_TILE_TR) {
                drawEditorialTile(canvas, tileTRRect, "lightbulb", model.lightsLabel, model.lightsTone, alpha);
            } else if (target == WAKE_TARGET_TILE_BL) {
                drawEditorialTile(canvas, tileBLRect, resolveCurtainIconKey(), model.curtainLabel, model.curtainTone, alpha);
            } else if (target == WAKE_TARGET_TILE_BR) {
                drawEditorialTile(canvas, tileBRRect, resolveAcIconKey(), model.acLabel, model.acTone, alpha);
            }
        } else {
            if (target == WAKE_TARGET_TOP_ROW) {
                drawRoomsCard(canvas, rowTopRect, alpha);
            } else if (target == WAKE_TARGET_BOT_ROW) {
                drawAqiCard(canvas, rowBotRect, alpha);
            }
        }
    }

    private void drawEditorialTile(Canvas canvas, RectF rect, String iconKey, String label, int tone, float alpha) {
        float tileR = 32f * u;
        int bgCol;
        int fgCol;
        boolean drawNightRim = isNight;

        if (isNight) {
            if (tone == StandbyModel.TONE_ALERT) {
                bgCol = NIGHT_TILE_ALERT;
                fgCol = NIGHT_INK_ALERT;
            } else if (tone == StandbyModel.TONE_CALM || tone == StandbyModel.TONE_LOCK) {
                bgCol = NIGHT_TILE_CALM;
                fgCol = NIGHT_INK_PRIMARY;
            } else {
                bgCol = NIGHT_TILE_ACTIVE;
                fgCol = NIGHT_INK_IVORY;
            }
        } else {
            if (tone == StandbyModel.TONE_ALERT) {
                bgCol = DAY_TILE_ALERT;
                fgCol = DAY_INK_ALERT_ON_TILE;
            } else if (tone == StandbyModel.TONE_CALM || tone == StandbyModel.TONE_LOCK) {
                bgCol = DAY_TILE_CALM;
                fgCol = DAY_INK_PRIMARY;
            } else {
                bgCol = DAY_TILE_ACTIVE;
                fgCol = DAY_INK_IVORY;
            }
        }

        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(bgCol, alpha));
        canvas.drawRoundRect(rect, tileR, tileR, fillPaint);

        if (drawNightRim) {
            strokePaint.setStrokeWidth(Math.max(1f, u));
            strokePaint.setColor(applyAlpha(NIGHT_BORDER_SUBTLE, alpha));
            canvas.drawRoundRect(rect, tileR, tileR, strokePaint);
        }

        Bitmap colorBmp = colorIconBitmaps.get(resolveColorIconKey(iconKey) + "@" + tileIconDim);
        if (colorBmp != null) {
            float iconAlpha = alpha * ((tone == StandbyModel.TONE_CALM || tone == StandbyModel.TONE_LOCK) ? 0.90f : 1.0f);
            bmpPaint.setAlpha(clampByte(Math.round(iconAlpha * 255f)));
            canvas.drawBitmap(colorBmp, rect.left + 22f * u, rect.top + 18f * u, bmpPaint);
            bmpPaint.setAlpha(255);
        } else {
            Bitmap bmp = iconBitmaps.get(iconKey + "@" + tileIconDim);
            if (bmp != null) {
                iconPaint.setColor(applyAlpha(fgCol, alpha));
                canvas.drawBitmap(bmp, rect.left + 24f * u, rect.top + 22f * u, iconPaint);
            }
        }

        textPaint.setTypeface(textBoldTypeface);
        textPaint.setFontFeatureSettings("tnum");
        textPaint.setTextSize(23f * u);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(applyAlpha(fgCol, alpha));
        String clipped = TextUtils.ellipsize(label, textPaint, rect.width() - 48f * u, TextUtils.TruncateAt.END).toString();
        canvas.drawText(clipped, rect.left + 24f * u, rect.bottom - 28f * u, textPaint);
        textPaint.setFontFeatureSettings(null);
    }

    private void drawEditorialLiveCard(Canvas canvas, RectF rect, StandbyModel.LiveActivityItem item,
                                       float alpha, long nowUp, float rawFill) {
        float cardR = 32f * u;
        int bgCol = isNight ? NIGHT_TILE_LIVE : DAY_TILE_ACTIVE;
        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(bgCol, alpha));
        canvas.drawRoundRect(rect, cardR, cardR, fillPaint);

        if (isNight) {
            strokePaint.setStrokeWidth(Math.max(1f, u));
            strokePaint.setColor(applyAlpha(NIGHT_BORDER_SUBTLE, alpha));
            canvas.drawRoundRect(rect, cardR, cardR, strokePaint);
        }

        int accentCol = resolveItemAccent(item);
        int inkPrimary = isNight ? NIGHT_INK_IVORY : DAY_INK_IVORY;
        int inkSecondary = isNight ? NIGHT_INK_SECONDARY : DAY_INK_IVORY_SEC;

        float padL = rect.left + 22f * u;
        float padR = rect.right - 22f * u;
        float topPad = rect.top + 20f * u;

        boolean hasConsoleArt = (item.hdmiDevice != StandbyModel.HDMI_DEVICE_NONE);
        String colorKey = resolveColorIconKey(item.mdiIcon);
        Bitmap colorIcon = !hasConsoleArt ? colorIconBitmaps.get(colorKey + "@" + liveIconDim) : null;

        // Tonal icon box
        float boxSz = 44f * u;
        float boxR = 14f * u;
        iconBoxRect.set(padL, topPad, padL + boxSz, topPad + boxSz);
        int iconBoxBg = (colorIcon != null)
                ? (isNight ? nightSlotOn : daySlotOn)
                : ((accentCol & 0x00FFFFFF) | (isNight ? 0x33000000 : 0x24000000));
        fillPaint.setColor(applyAlpha(iconBoxBg, alpha));
        canvas.drawRoundRect(iconBoxRect, boxR, boxR, fillPaint);

        if (colorIcon != null) {
            bmpPaint.setAlpha(clampByte(Math.round(alpha * 255f)));
            canvas.drawBitmap(colorIcon, iconBoxRect.centerX() - colorIcon.getWidth() * 0.5f,
                    iconBoxRect.centerY() - colorIcon.getHeight() * 0.5f, bmpPaint);
            bmpPaint.setAlpha(255);
        } else {
            Bitmap bmp = iconBitmaps.get(item.mdiIcon + "@" + liveIconDim);
            if (bmp != null) {
                iconPaint.setColor(applyAlpha(accentCol, alpha));
                canvas.drawBitmap(bmp, iconBoxRect.centerX() - bmp.getWidth() * 0.5f,
                        iconBoxRect.centerY() - bmp.getHeight() * 0.5f, iconPaint);
            }
        }

        // Badge pill at top right
        int pillBg = (accentCol & 0x00FFFFFF) | (isNight ? 0x38000000 : 0x26000000);
        float pillW = drawEditorialPill(canvas, item.badge, padR, topPad + 20f * u, accentCol, pillBg, alpha);

        // Title & Subtitle
        float txtL = padL + boxSz + 14f * u;
        float maxTxtW = Math.max(60f * u, padR - pillW - 10f * u - txtL);
        textPaint.setTypeface(textBoldTypeface);
        textPaint.setTextSize(20f * u);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(applyAlpha(inkPrimary, alpha));
        String titleClipped = TextUtils.ellipsize(item.name, textPaint, maxTxtW, TextUtils.TruncateAt.END).toString();
        canvas.drawText(titleClipped, txtL, topPad + 18f * u, textPaint);

        textPaint.setTypeface(textTypeface);
        textPaint.setTextSize(14.5f * u);
        textPaint.setColor(applyAlpha(inkSecondary, alpha));
        String subClipped = TextUtils.ellipsize(item.sub, textPaint, maxTxtW, TextUtils.TruncateAt.END).toString();
        canvas.drawText(subClipped, txtL, topPad + 40f * u, textPaint);

        // Hero numeric value + unit + meta (or Nano Banana product hero on right)
        float midBaseline = rect.bottom - 40f * u;
        numPaint.setTypeface(numTypeface);
        numPaint.setTextAlign(Paint.Align.LEFT);
        numPaint.setTextSize(44f * u);
        numPaint.setColor(applyAlpha(inkPrimary, alpha));
        canvas.drawText(item.big, padL, midBaseline, numPaint);
        float bigW = numPaint.measureText(item.big);

        if (item.unit != null && !item.unit.isEmpty()) {
            textPaint.setTypeface(textTypeface);
            textPaint.setTextSize(15.5f * u);
            textPaint.setColor(applyAlpha(inkSecondary, alpha));
            canvas.drawText(item.unit, padL + bigW + 6f * u, midBaseline, textPaint);
        }

        float trackH = 6f * u;
        float trackBot = rect.bottom - 18f * u;

        int artW = Math.max(24, Math.round(108f * u));
        int artH = Math.max(18, Math.round(74f * u));
        Bitmap artBmp = hasConsoleArt
                ? consoleArt.getHeroBitmap(getContext(), item.hdmiDevice, artW, artH, isNight)
                : consoleArt.getAssetHeroBitmap(getContext(), "hero-" + colorKey, artW, artH);
        if (artBmp != null) {
            float topLim = topPad + boxSz + 2f * u;
            float botLim = trackBot - trackH - 6f * u;
            float artLeft = padR - artW + (artW - artBmp.getWidth()) * 0.5f;
            float artTop = (topLim + botLim - artBmp.getHeight()) * 0.5f;
            bmpPaint.setAlpha(clampByte(Math.round(alpha * 255f)));
            canvas.drawBitmap(artBmp, artLeft, artTop, bmpPaint);
            bmpPaint.setAlpha(255);
        } else if (item.meta != null && !item.meta.isEmpty()) {
            textPaint.setTypeface(textBoldTypeface);
            textPaint.setFontFeatureSettings("tnum");
            textPaint.setTextSize(15f * u);
            textPaint.setTextAlign(Paint.Align.RIGHT);
            textPaint.setColor(applyAlpha(inkSecondary, alpha));
            canvas.drawText(item.meta, padR, midBaseline, textPaint);
            textPaint.setTextAlign(Paint.Align.LEFT);
            textPaint.setFontFeatureSettings(null);
        }

        // Progress track & animated fill
        barRect.set(padL, trackBot - trackH, padR, trackBot);
        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(isNight ? NIGHT_LIVE_TRACK : DAY_LIVE_TRACK, alpha));
        canvas.drawRoundRect(barRect, trackH * 0.5f, trackH * 0.5f, fillPaint);

        float fillFrac = (item.tone == StandbyModel.LIVE_TONE_DONE) ? 1f : clamp01(rawFill);
        float fullW = padR - padL;
        float fillW = Math.max(trackH, fullW * fillFrac);
        scratchRect.set(padL, trackBot - trackH, Math.min(padR, padL + fillW), trackBot);
        fillPaint.setColor(applyAlpha(accentCol, alpha));
        canvas.drawRoundRect(scratchRect, trackH * 0.5f, trackH * 0.5f, fillPaint);

        if (!isNight && item.tone != StandbyModel.LIVE_TONE_DONE && liveSheenShader != null && fillW > 20f * u) {
            float cycle = (nowUp % 2400L) / 2400f;
            float sx = padL - 80f * u + (fillW + 160f * u) * cycle;
            canvas.save();
            canvas.clipRect(scratchRect);
            canvas.translate(sx, 0f);
            sheenPaint.setShader(liveSheenShader);
            sheenPaint.setAlpha(clampByte(Math.round(alpha * 200f)));
            canvas.drawRect(0f, scratchRect.top, 80f * u, scratchRect.bottom, sheenPaint);
            sheenPaint.setShader(null);
            canvas.restore();
        }
    }

    private void drawEditorialSoloLiveCard(Canvas canvas, RectF rect, StandbyModel.LiveActivityItem item,
                                           float alpha, long nowUp, float rawFill) {
        float cardR = 32f * u;
        int bgCol = isNight ? NIGHT_TILE_LIVE : DAY_TILE_ACTIVE;
        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(bgCol, alpha));
        canvas.drawRoundRect(rect, cardR, cardR, fillPaint);

        if (isNight) {
            strokePaint.setStrokeWidth(Math.max(1f, u));
            strokePaint.setColor(applyAlpha(NIGHT_BORDER_SUBTLE, alpha));
            canvas.drawRoundRect(rect, cardR, cardR, strokePaint);
        }

        int accentCol = resolveItemAccent(item);
        int inkPrimary = isNight ? NIGHT_INK_IVORY : DAY_INK_IVORY;
        int inkSecondary = isNight ? NIGHT_INK_SECONDARY : DAY_INK_IVORY_SEC;

        float padL = rect.left + 28f * u;
        float padR = rect.right - 28f * u;
        float topPad = rect.top + 28f * u;

        boolean hasConsoleArt = (item.hdmiDevice != StandbyModel.HDMI_DEVICE_NONE);
        String colorKey = resolveColorIconKey(item.mdiIcon);
        Bitmap colorIcon = !hasConsoleArt ? colorIconBitmaps.get(colorKey + "@" + liveHeroIconDim) : null;

        // Larger tonal icon box
        float boxSz = 58f * u;
        float boxR = 18f * u;
        iconBoxRect.set(padL, topPad, padL + boxSz, topPad + boxSz);
        int iconBoxBg = (colorIcon != null)
                ? (isNight ? nightSlotOn : daySlotOn)
                : ((accentCol & 0x00FFFFFF) | (isNight ? 0x33000000 : 0x24000000));
        fillPaint.setColor(applyAlpha(iconBoxBg, alpha));
        canvas.drawRoundRect(iconBoxRect, boxR, boxR, fillPaint);

        if (colorIcon != null) {
            bmpPaint.setAlpha(clampByte(Math.round(alpha * 255f)));
            canvas.drawBitmap(colorIcon, iconBoxRect.centerX() - colorIcon.getWidth() * 0.5f,
                    iconBoxRect.centerY() - colorIcon.getHeight() * 0.5f, bmpPaint);
            bmpPaint.setAlpha(255);
        } else {
            Bitmap bmp = iconBitmaps.get(item.mdiIcon + "@" + liveHeroIconDim);
            if (bmp == null) {
                bmp = iconBitmaps.get(item.mdiIcon + "@" + liveIconDim);
            }
            if (bmp != null) {
                iconPaint.setColor(applyAlpha(accentCol, alpha));
                canvas.drawBitmap(bmp, iconBoxRect.centerX() - bmp.getWidth() * 0.5f,
                        iconBoxRect.centerY() - bmp.getHeight() * 0.5f, iconPaint);
            }
        }

        // Badge pill at top right
        int pillBg = (accentCol & 0x00FFFFFF) | (isNight ? 0x38000000 : 0x26000000);
        float pillW = drawEditorialPill(canvas, item.badge, padR, topPad + 28f * u, accentCol, pillBg, alpha);

        // Title & Subtitle
        float txtL = padL + boxSz + 16f * u;
        float maxTxtW = Math.max(80f * u, padR - pillW - 12f * u - txtL);
        textPaint.setTypeface(textBoldTypeface);
        textPaint.setTextSize(24f * u);
        if (textPaint.measureText(item.name) > maxTxtW) {
            textPaint.setTextSize(20.5f * u);
        }
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(applyAlpha(inkPrimary, alpha));
        String titleClipped = TextUtils.ellipsize(item.name, textPaint, maxTxtW, TextUtils.TruncateAt.END).toString();
        canvas.drawText(titleClipped, txtL, topPad + 24f * u, textPaint);

        textPaint.setTypeface(textTypeface);
        textPaint.setTextSize(16.5f * u);
        textPaint.setColor(applyAlpha(inkSecondary, alpha));
        String subClipped = TextUtils.ellipsize(item.sub, textPaint, maxTxtW, TextUtils.TruncateAt.END).toString();
        canvas.drawText(subClipped, txtL, topPad + 52f * u, textPaint);

        // Subtle horizontal divider
        float divY = topPad + 86f * u;
        strokePaint.setStrokeWidth(Math.max(1f, u));
        strokePaint.setColor(applyAlpha(isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY, alpha * 0.14f));
        canvas.drawLine(padL, divY, padR, divY, strokePaint);

        // Center hero numeric value + unit (+ right-side Nano Banana product hero when available)
        int artW = Math.max(32, Math.round(182f * u));
        int artH = Math.max(24, Math.round(142f * u));
        Bitmap artBmp = hasConsoleArt
                ? consoleArt.getHeroBitmap(getContext(), item.hdmiDevice, artW, artH, isNight)
                : consoleArt.getAssetHeroBitmap(getContext(), "hero-" + colorKey, artW, artH);
        if (artBmp != null) {
            float midTop = divY + 8f * u;
            float midBot = rect.bottom - 64f * u;
            float heroBaseline = rect.centerY() + 20f * u;
            numPaint.setTypeface(numTypeface);
            numPaint.setTextAlign(Paint.Align.LEFT);
            numPaint.setTextSize(68f * u);
            numPaint.setColor(applyAlpha(inkPrimary, alpha));
            canvas.drawText(item.big, padL, heroBaseline, numPaint);

            if (item.unit != null && !item.unit.isEmpty()) {
                textPaint.setTypeface(textTypeface);
                textPaint.setTextSize(17f * u);
                textPaint.setTextAlign(Paint.Align.LEFT);
                textPaint.setColor(applyAlpha(inkSecondary, alpha));
                canvas.drawText(item.unit, padL + 2f * u, heroBaseline + 30f * u, textPaint);
            }

            float artLeft = padR - artW + (artW - artBmp.getWidth()) * 0.5f;
            float artTop = (midTop + midBot - artBmp.getHeight()) * 0.5f;
            bmpPaint.setAlpha(clampByte(Math.round(alpha * 255f)));
            canvas.drawBitmap(artBmp, artLeft, artTop, bmpPaint);
            bmpPaint.setAlpha(255);

            if (item.meta != null && !item.meta.isEmpty() && !item.meta.equals(item.badge)) {
                textPaint.setTypeface(textBoldTypeface);
                textPaint.setFontFeatureSettings("tnum");
                textPaint.setTextSize(16.5f * u);
                textPaint.setTextAlign(Paint.Align.RIGHT);
                textPaint.setColor(applyAlpha(inkSecondary, alpha));
                canvas.drawText(item.meta, padR, rect.bottom - 44f * u, textPaint);
                textPaint.setTextAlign(Paint.Align.LEFT);
                textPaint.setFontFeatureSettings(null);
            }
        } else {
            float heroBaseline = rect.centerY() + 36f * u;
            numPaint.setTypeface(numTypeface);
            numPaint.setTextAlign(Paint.Align.LEFT);
            numPaint.setTextSize(76f * u);
            numPaint.setColor(applyAlpha(inkPrimary, alpha));
            canvas.drawText(item.big, padL, heroBaseline, numPaint);
            float bigW = numPaint.measureText(item.big);

            if (item.unit != null && !item.unit.isEmpty()) {
                textPaint.setTypeface(textTypeface);
                textPaint.setTextSize(19f * u);
                textPaint.setTextAlign(Paint.Align.LEFT);
                textPaint.setColor(applyAlpha(inkSecondary, alpha));
                canvas.drawText(item.unit, padL + bigW + 10f * u, heroBaseline, textPaint);
            }

            // Meta label right-aligned above progress track
            if (item.meta != null && !item.meta.isEmpty()) {
                textPaint.setTypeface(textBoldTypeface);
                textPaint.setFontFeatureSettings("tnum");
                textPaint.setTextSize(17f * u);
                textPaint.setTextAlign(Paint.Align.RIGHT);
                textPaint.setColor(applyAlpha(inkSecondary, alpha));
                canvas.drawText(item.meta, padR, rect.bottom - 56f * u, textPaint);
                textPaint.setTextAlign(Paint.Align.LEFT);
                textPaint.setFontFeatureSettings(null);
            }
        }

        // Spacious bottom progress track & animated fill
        float trackH = 10f * u;
        float trackBot = rect.bottom - 30f * u;
        barRect.set(padL, trackBot - trackH, padR, trackBot);
        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(isNight ? NIGHT_LIVE_TRACK : DAY_LIVE_TRACK, alpha));
        canvas.drawRoundRect(barRect, trackH * 0.5f, trackH * 0.5f, fillPaint);

        float fillFrac = (item.tone == StandbyModel.LIVE_TONE_DONE) ? 1f : clamp01(rawFill);
        float fullW = padR - padL;
        float fillW = Math.max(trackH, fullW * fillFrac);
        scratchRect.set(padL, trackBot - trackH, Math.min(padR, padL + fillW), trackBot);
        fillPaint.setColor(applyAlpha(accentCol, alpha));
        canvas.drawRoundRect(scratchRect, trackH * 0.5f, trackH * 0.5f, fillPaint);

        if (!isNight && item.tone != StandbyModel.LIVE_TONE_DONE && liveSheenShader != null && fillW > 20f * u) {
            float cycle = (nowUp % 2400L) / 2400f;
            float sx = padL - 80f * u + (fillW + 160f * u) * cycle;
            canvas.save();
            canvas.clipRect(scratchRect);
            canvas.translate(sx, 0f);
            sheenPaint.setShader(liveSheenShader);
            sheenPaint.setAlpha(clampByte(Math.round(alpha * 200f)));
            canvas.drawRect(0f, scratchRect.top, 80f * u, scratchRect.bottom, sheenPaint);
            sheenPaint.setShader(null);
            canvas.restore();
        }
    }

    private void drawRoomsCard(Canvas canvas, RectF rect, float alpha) {
        float cardR = 32f * u;
        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(isNight ? NIGHT_TILE_CALM : DAY_TILE_CALM, alpha));
        canvas.drawRoundRect(rect, cardR, cardR, fillPaint);
        if (isNight) {
            strokePaint.setStrokeWidth(Math.max(1f, u));
            strokePaint.setColor(applyAlpha(NIGHT_BORDER_SUBTLE, alpha));
            canvas.drawRoundRect(rect, cardR, cardR, strokePaint);
        }

        float padL = rect.left + 24f * u;
        float padR = rect.right - 24f * u;
        Bitmap thermBmp = colorIconBitmaps.get("thermometer@" + envHeaderIconDim);
        float titleL = padL;
        if (thermBmp != null) {
            bmpPaint.setAlpha(clampByte(Math.round(alpha * 255f)));
            canvas.drawBitmap(thermBmp, padL, rect.top + 17f * u, bmpPaint);
            bmpPaint.setAlpha(255);
            titleL += thermBmp.getWidth() + 8f * u;
        }
        textPaint.setTypeface(textBoldTypeface);
        textPaint.setTextSize(17f * u);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(applyAlpha(isNight ? NIGHT_INK_SECONDARY : DAY_INK_SECONDARY, alpha));
        canvas.drawText("各房间温湿度", titleL, rect.top + 35f * u, textPaint);

        float colW = (padR - padL) / 3f;
        strokePaint.setStrokeWidth(Math.max(1f, u));
        strokePaint.setColor(applyAlpha(isNight ? (0x26000000 | nightInkRgb) : (0x22000000 | dayInkRgb), alpha));
        canvas.drawLine(padL + colW, rect.top + 56f * u, padL + colW, rect.bottom - 20f * u, strokePaint);
        canvas.drawLine(padL + colW * 2f, rect.top + 56f * u, padL + colW * 2f, rect.bottom - 20f * u, strokePaint);

        drawRoomCell(canvas, rect, padL + colW * 0.5f, model.roomLabels[0], "bed-king", model.masterTempStr, model.masterHumStr, alpha);
        drawRoomCell(canvas, rect, padL + colW * 1.5f, model.roomLabels[1], "hp-bedside-lamp", model.secondTempStr, model.secondHumStr, alpha);
        drawRoomCell(canvas, rect, padL + colW * 2.5f, model.roomLabels[2], "shower", model.bathTempStr, model.bathHumStr, alpha);
    }

    private void drawRoomCell(Canvas canvas, RectF rect, float cx, String name, String iconKey,
                              String temp, String hum, float alpha) {
        int inkPrimary = isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY;
        int inkSec = isNight ? NIGHT_INK_SECONDARY : DAY_INK_SECONDARY;

        Bitmap roomBmp = colorIconBitmaps.get(iconKey + "@" + roomCellIconDim);
        if (roomBmp != null) {
            bmpPaint.setAlpha(clampByte(Math.round(alpha * 255f)));
            canvas.drawBitmap(roomBmp, cx - roomBmp.getWidth() * 0.5f, rect.top + 52f * u, bmpPaint);
            bmpPaint.setAlpha(255);
        }

        textPaint.setTypeface(textBoldTypeface);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(14.5f * u);
        textPaint.setColor(applyAlpha(inkSec, alpha));
        canvas.drawText(name, cx, rect.top + 96f * u, textPaint);

        numPaint.setTypeface(numTypeface);
        numPaint.setTextAlign(Paint.Align.CENTER);
        numPaint.setTextSize(31f * u);
        numPaint.setColor(applyAlpha(inkPrimary, alpha));
        canvas.drawText(temp, cx, rect.top + 136f * u, numPaint);

        numPaint.setTextSize(16.5f * u);
        numPaint.setColor(applyAlpha(inkSec, alpha));
        canvas.drawText(hum, cx, rect.top + 166f * u, numPaint);
        numPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawAqiCard(Canvas canvas, RectF rect, float alpha) {
        float cardR = 32f * u;
        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(isNight ? NIGHT_TILE_LIVE : DAY_TILE_ACTIVE, alpha));
        canvas.drawRoundRect(rect, cardR, cardR, fillPaint);
        if (isNight) {
            strokePaint.setStrokeWidth(Math.max(1f, u));
            strokePaint.setColor(applyAlpha(NIGHT_BORDER_SUBTLE, alpha));
            canvas.drawRoundRect(rect, cardR, cardR, strokePaint);
        }

        float padL = rect.left + 24f * u;
        float padR = rect.right - 24f * u;
        int inkPrimary = isNight ? NIGHT_INK_IVORY : DAY_INK_IVORY;
        int inkSec = isNight ? NIGHT_INK_SECONDARY : DAY_INK_IVORY_SEC;

        Bitmap blurBmp = colorIconBitmaps.get("blur@" + envHeaderIconDim);
        float titleL = padL;
        if (blurBmp != null) {
            bmpPaint.setAlpha(clampByte(Math.round(alpha * 255f)));
            canvas.drawBitmap(blurBmp, padL, rect.top + 17f * u, bmpPaint);
            bmpPaint.setAlpha(255);
            titleL += blurBmp.getWidth() + 8f * u;
        }
        textPaint.setTypeface(textBoldTypeface);
        textPaint.setTextSize(17f * u);
        textPaint.setTextAlign(Paint.Align.LEFT);
        textPaint.setColor(applyAlpha(inkSec, alpha));
        canvas.drawText("客厅空气质量", titleL, rect.top + 35f * u, textPaint);

        int badgeFg = isNight
                ? (model.pmAlert ? NIGHT_INK_ALERT : NIGHT_INK_PRIMARY)
                : (model.pmAlert ? DAY_TILE_ALERT : DAY_ACCENT_DONE);
        int badgeBg = (badgeFg & 0x00FFFFFF) | (isNight ? 0x33000000 : 0x24000000);
        drawEditorialPill(canvas, model.aqiLabel, padR, rect.top + 31f * u, badgeFg, badgeBg, alpha);

        float trackY = rect.bottom - 24f * u;
        float trackH = 7f * u;
        Bitmap aqiArt = consoleArt.getAssetHeroBitmap(getContext(), "hero-aqi",
                Math.max(24, Math.round(98f * u)), Math.max(20, Math.round(80f * u)));
        if (aqiArt != null) {
            float topLim = rect.top + 48f * u;
            float botLim = trackY - trackH - 8f * u;
            float artLeft = padR - aqiArt.getWidth() - 4f * u;
            float artTop = (topLim + botLim - aqiArt.getHeight()) * 0.5f;
            bmpPaint.setAlpha(clampByte(Math.round(alpha * 255f)));
            canvas.drawBitmap(aqiArt, artLeft, artTop, bmpPaint);
            bmpPaint.setAlpha(255);
        }

        float valBaseline = rect.bottom - 52f * u;
        numPaint.setTypeface(numTypeface);
        numPaint.setTextAlign(Paint.Align.LEFT);
        numPaint.setTextSize(48f * u);
        numPaint.setColor(applyAlpha(inkPrimary, alpha));
        canvas.drawText(model.pm25Str, padL, valBaseline, numPaint);
        float numW = numPaint.measureText(model.pm25Str);

        textPaint.setTypeface(textTypeface);
        textPaint.setTextSize(16f * u);
        textPaint.setColor(applyAlpha(inkSec, alpha));
        canvas.drawText("µg/m³", padL + numW + 8f * u, valBaseline, textPaint);

        // Warm-toned AQI spectrum track + gliding marker dot
        barRect.set(padL, trackY - trackH * 0.5f, padR, trackY + trackH * 0.5f);
        aqiPaint.setShader(isNight ? aqiBarNightShader : aqiBarWarmShader);
        aqiPaint.setAlpha(clampByte(Math.round(alpha * 240f)));
        canvas.drawRoundRect(barRect, trackH * 0.5f, trackH * 0.5f, aqiPaint);
        aqiPaint.setShader(null);
        aqiPaint.setAlpha(255);

        float mx = padL + (padR - padL) * aqiMarkerAnim;
        float mr = 6.2f * u;
        dotPaint.setColor(applyAlpha(isNight ? NIGHT_INK_IVORY : DAY_TILE_ACTIVE, alpha));
        canvas.drawCircle(mx, trackY, mr, dotPaint);
        strokePaint.setStrokeWidth(2.4f * u);
        strokePaint.setColor(applyAlpha(isNight ? NIGHT_INK_PRIMARY : DAY_INK_PRIMARY, alpha));
        canvas.drawCircle(mx, trackY, mr, strokePaint);
    }

    private float drawEditorialPill(Canvas canvas, String label, float rightEdge, float centerY,
                                    int fgCol, int bgCol, float alpha) {
        if (label == null || label.isEmpty()) return 0f;
        textPaint.setTypeface(textBoldTypeface);
        textPaint.setTextSize(13.5f * u);
        textPaint.setTextAlign(Paint.Align.CENTER);
        float tw = textPaint.measureText(label);
        float pw = tw + 20f * u;
        float ph = 24f * u;
        scratchRect.set(rightEdge - pw, centerY - ph * 0.5f, rightEdge, centerY + ph * 0.5f);

        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(bgCol, alpha));
        canvas.drawRoundRect(scratchRect, ph * 0.5f, ph * 0.5f, fillPaint);

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = centerY - (fm.ascent + fm.descent) * 0.5f;
        textPaint.setColor(applyAlpha(fgCol, alpha));
        canvas.drawText(label, scratchRect.centerX(), textY, textPaint);
        textPaint.setTextAlign(Paint.Align.LEFT);
        return pw;
    }

    private void drawRightPaginationDots(Canvas canvas, int totalP, int fromPage, int toPage, float prog, float alpha) {
        if (totalP <= 1 || alpha <= 0.01f) return;
        float dotCx = rightAreaRect.right + 16f * u;
        float dotW = 4.8f * u;
        float dotSpacing = 11.5f * u;
        float startY = rightAreaRect.centerY() - (totalP - 1) * dotSpacing * 0.5f;
        int dotInactiveCol = isNight ? (0x40000000 | nightInkRgb) : (0x38000000 | dayInkRgb);
        int dotActiveCol = isNight ? NIGHT_INK_PRIMARY : (0xCC000000 | dayInkRgb);

        float pClamped = clamp01(prog);
        boolean blending = (pClamped > 0.001f && fromPage != toPage);
        for (int p = 0; p < totalP; p++) {
            float act = 0f;
            if (!blending) {
                if (p == fromPage) act = 1f;
            } else if (p == fromPage) {
                act = 1f - pClamped;
            } else if (p == toPage) {
                act = pClamped;
            }
            float h = dotW + 6.0f * u * act;
            float cy = startY + p * dotSpacing;
            scratchRect.set(dotCx - dotW * 0.5f, cy - h * 0.5f, dotCx + dotW * 0.5f, cy + h * 0.5f);
            dotPaint.setColor(applyAlpha(lerpColor(dotInactiveCol, dotActiveCol, act), alpha));
            canvas.drawRoundRect(scratchRect, dotW * 0.5f, dotW * 0.5f, dotPaint);
        }
    }

    private int resolveItemAccent(StandbyModel.LiveActivityItem item) {
        if (item != null && item.hdmiDevice != StandbyModel.HDMI_DEVICE_NONE) {
            return StandbyConsoleArt.accentColor(item.hdmiDevice, isNight);
        }
        return resolveLiveAccent(item != null ? item.tone : StandbyModel.LIVE_TONE_ACTIVE);
    }

    private int resolveLiveAccent(int tone) {
        if (isNight) {
            return NIGHT_ACCENT;
        }
        switch (tone) {
            case StandbyModel.LIVE_TONE_DONE:
                return DAY_ACCENT_DONE;
            case StandbyModel.LIVE_TONE_DRY_PAUSED:
                return DAY_ACCENT_PAUSED;
            case StandbyModel.LIVE_TONE_MEDIA:
                return DAY_ACCENT_MEDIA;
            default:
                return DAY_ACCENT_ACTIVE;
        }
    }

    // ==================== Touch & Wake Illumination ====================

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (embeddedOverlayMode) {
            if (transState == TRANS_HIDDEN || transState == TRANS_PULLING) {
                return false;
            }
            if (transState == TRANS_UNLOCKING) {
                return unlockRawFrac < 0.50f;
            }
            if (transState == TRANS_LOCKING) {
                if (action == MotionEvent.ACTION_DOWN) {
                    if (velocityTracker != null) {
                        velocityTracker.recycle();
                        velocityTracker = null;
                    }
                    wakeGlowX = ev.getX() - burnInDx;
                    wakeGlowY = ev.getY() - burnInDy;
                    startUnlockAnimation(null, null, null, true);
                }
                return true;
            }
        } else if (wakeTriggered) {
            return true;
        }
        long nowUp = SystemClock.uptimeMillis();

        if (action == MotionEvent.ACTION_DOWN) {
            if (velocityTracker == null) {
                velocityTracker = VelocityTracker.obtain();
            } else {
                velocityTracker.clear();
            }
            velocityTracker.addMovement(ev);

            float tx = ev.getX() - burnInDx;
            float ty = ev.getY() - burnInDy;
            pressedLiveEntityId = null;
            pressedLiveTitle = null;
            pressedLiveIcon = null;

            float dividerX = offX + 486f * u;
            if (tx >= dividerX) {
                int totalP = ((combinedLive.size() + 1) / 2) + 2;
                boolean caughtMidFlip = false;
                if (rightAutoCycling) {
                    if (rightAutoProg > 0.06f && rightAutoProg < 0.94f) {
                        if (rightAutoToPage == positiveMod(rightAutoFromPage + 1, totalP)) {
                            rightPos = rightAutoFromPage + rightAutoProg;
                        } else {
                            rightPos = (rightAutoProg >= 0.5f) ? rightAutoToPage : rightAutoFromPage;
                        }
                        rightCurPage = positiveMod(Math.round(rightPos), totalP);
                        caughtMidFlip = true;
                    } else {
                        rightCurPage = (rightAutoProg >= 0.5f) ? rightAutoToPage : rightAutoFromPage;
                        rightPos = rightCurPage;
                    }
                    rightAutoCycling = false;
                    rightAutoProg = 0f;
                } else if (rightSettling) {
                    if (Math.abs(rightPos - Math.round(rightPos)) > 0.06f) {
                        rightSettling = false;
                        caughtMidFlip = true;
                    } else {
                        finishRightSpring(rightSpringTargetSlot, totalP, rightSpringUpdatePin, nowUp);
                    }
                }

                if (caughtMidFlip) {
                    wakeTarget = WAKE_TARGET_NONE;
                    activePressTarget = WAKE_TARGET_NONE;
                    rightDragCaughtMidFlip = true;
                    dragStartRightPos = rightPos;
                    touchMode = TOUCH_DRAG_RIGHT;
                    downRawX = ev.getX();
                    downRawY = ev.getY();
                    wakeGlowX = tx;
                    wakeGlowY = ty;
                    wakeToImmediateFrame();
                    return true;
                }

                wakeTarget = WAKE_TARGET_NONE;
                rightDragCaughtMidFlip = false;
                resolveRightHit(tx, ty);
                if (wakeTarget != WAKE_TARGET_NONE) {
                    activePressTarget = wakeTarget;
                }
                touchMode = TOUCH_PRESSED_RIGHT;
                downRawX = ev.getX();
                downRawY = ev.getY();
                wakeGlowX = tx;
                wakeGlowY = ty;
                wakeToImmediateFrame();
                return true;
            }

            touchMode = TOUCH_PRESSED_LEFT;
            wakeTarget = WAKE_TARGET_LEFT;
            downRawX = ev.getX();
            downRawY = ev.getY();
            wakeGlowX = tx;
            wakeGlowY = ty;
            wakeToImmediateFrame();
            return true;
        }

        if (velocityTracker != null) {
            velocityTracker.addMovement(ev);
        }

        if (action == MotionEvent.ACTION_MOVE) {
            if (touchMode == TOUCH_PRESSED_LEFT) {
                float dx = ev.getX() - downRawX;
                float dy = ev.getY() - downRawY;
                if (Math.hypot(dx, dy) > dragSlopPx) {
                    if (Math.abs(dy) >= Math.abs(dx) * 0.75f) {
                        touchMode = TOUCH_DRAG_LEFT;
                        clockSettling = false;
                        dragStartClockPos = clockPos;
                        downRawY = ev.getY();
                    } else {
                        touchMode = TOUCH_CANCELLED;
                    }
                    wakeToImmediateFrame();
                }
            } else if (touchMode == TOUCH_DRAG_LEFT) {
                float dragDy = ev.getY() - downRawY;
                float span = Math.max(80f * u, 210f * u);
                float rawPos = dragStartClockPos - dragDy / span;
                float maxIdx = CLOCK_STYLE_COUNT - 1f;
                if (rawPos < 0f) {
                    clockPos = -rubberBand(-rawPos, 0.14f);
                } else if (rawPos > maxIdx) {
                    clockPos = maxIdx + rubberBand(rawPos - maxIdx, 0.14f);
                } else {
                    clockPos = rawPos;
                }
                wakeToImmediateFrame();
            } else if (touchMode == TOUCH_PRESSED_RIGHT) {
                float dx = ev.getX() - downRawX;
                float dy = ev.getY() - downRawY;
                if (Math.hypot(dx, dy) > dragSlopPx) {
                    pressedLiveEntityId = null;
                    pressedLiveTitle = null;
                    pressedLiveIcon = null;
                    wakeTarget = WAKE_TARGET_NONE;
                    if (Math.abs(dy) >= Math.abs(dx) * 0.75f) {
                        touchMode = TOUCH_DRAG_RIGHT;
                        rightSettling = false;
                        rightAutoCycling = false;
                        rightAutoProg = 0f;
                        rightDragCaughtMidFlip = false;
                        dragStartRightPos = rightPos;
                        activePressTarget = WAKE_TARGET_NONE;
                        downRawY = ev.getY();
                    } else {
                        touchMode = TOUCH_CANCELLED;
                    }
                    wakeToImmediateFrame();
                } else if (wakeTarget != WAKE_TARGET_NONE) {
                    RectF tr = getTargetRect(wakeTarget);
                    float curTx = ev.getX() - burnInDx;
                    if (tr != null && (curTx < tr.left - 16f * u || curTx > tr.right + 16f * u)) {
                        pressedLiveEntityId = null;
                        pressedLiveTitle = null;
                        pressedLiveIcon = null;
                        wakeTarget = WAKE_TARGET_NONE;
                        touchMode = TOUCH_CANCELLED;
                        wakeToImmediateFrame();
                    }
                }
            } else if (touchMode == TOUCH_DRAG_RIGHT) {
                float dragDy = ev.getY() - downRawY;
                float stride = getRightPageStridePx();
                rightPos = dragStartRightPos - dragDy / stride;
                int totalP = ((combinedLive.size() + 1) / 2) + 2;
                rightCurPage = positiveMod(Math.round(rightPos), totalP);
                wakeToImmediateFrame();
            }
            return true;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            float vy = 0f;
            if (velocityTracker != null) {
                velocityTracker.computeCurrentVelocity(1000);
                vy = velocityTracker.getYVelocity();
                velocityTracker.recycle();
                velocityTracker = null;
            }
            boolean isUp = (action == MotionEvent.ACTION_UP);
            if (touchMode == TOUCH_PRESSED_LEFT && isUp) {
                pendingWakeEntityId = null;
                pendingWakeTitle = null;
                pendingWakeIcon = null;
                pendingWakeSourceX = Float.NaN;
                pendingWakeSourceY = Float.NaN;
                activePressTarget = WAKE_TARGET_NONE;
                pressDepth = 0f;
                unlockHasModuleTarget = false;
                if (embeddedOverlayMode) {
                    startUnlockAnimation(null, null, null, Float.NaN, Float.NaN, false);
                } else {
                    wakeTriggered = true;
                    wakeDispatched = false;
                    wakeStartMs = nowUp - Math.round(WAKE_RIPPLE_MS * 0.20f * pressGlowAlpha);
                    pressGlowAlpha = 0f;
                }
            } else if (touchMode == TOUCH_DRAG_LEFT) {
                int startStyle = Math.max(0, Math.min(CLOCK_STYLE_COUNT - 1, Math.round(dragStartClockPos)));
                int newStyle;
                if (vy < -flingVelPxPerSec) {
                    newStyle = Math.min(CLOCK_STYLE_COUNT - 1, startStyle + 1);
                } else if (vy > flingVelPxPerSec) {
                    newStyle = Math.max(0, startStyle - 1);
                } else if (Math.abs(clockPos - startStyle) >= 0.75f) {
                    newStyle = Math.max(0, Math.min(CLOCK_STYLE_COUNT - 1, Math.round(clockPos)));
                } else if (clockPos > startStyle + 0.25f) {
                    newStyle = Math.min(CLOCK_STYLE_COUNT - 1, startStyle + 1);
                } else if (clockPos < startStyle - 0.25f) {
                    newStyle = Math.max(0, startStyle - 1);
                } else {
                    newStyle = startStyle;
                }
                if (newStyle != clockTargetStyle) {
                    clockTargetStyle = newStyle;
                    getContext().getSharedPreferences(PREF_STANDBY, Context.MODE_PRIVATE)
                            .edit().putInt(KEY_CLOCK_STYLE, newStyle).apply();
                }
                clockSettling = true;
                clockSettleFrom = clockPos;
                clockSettleStartMs = nowUp;
                clockSettleDurMs = (Math.abs(vy) > flingVelPxPerSec) ? FLING_SETTLE_MS : SETTLE_MS;
            } else if (touchMode == TOUCH_PRESSED_RIGHT && isUp) {
                String eid = (pressedLiveEntityId != null && !pressedLiveEntityId.isEmpty()
                        && wakeTarget != WAKE_TARGET_NONE) ? pressedLiveEntityId : null;
                String title = eid != null ? pressedLiveTitle : null;
                String icon = eid != null ? pressedLiveIcon : null;
                float srcX = Float.NaN;
                float srcY = Float.NaN;
                if (eid != null) {
                    RectF tr = getTargetRect(wakeTarget);
                    if (tr != null) {
                        srcX = tr.centerX() + burnInDx;
                        srcY = tr.centerY() + burnInDy;
                    }
                } else {
                    wakeTarget = WAKE_TARGET_NONE;
                }
                if (embeddedOverlayMode) {
                    startUnlockAnimation(eid, title, icon, srcX, srcY, false);
                } else {
                    pendingWakeEntityId = eid;
                    pendingWakeTitle = title;
                    pendingWakeIcon = icon;
                    pendingWakeSourceX = srcX;
                    pendingWakeSourceY = srcY;
                    prepareUnlockHandoff(eid, false);
                    wakeTriggered = true;
                    wakeDispatched = false;
                    wakeStartMs = nowUp - Math.round(WAKE_RIPPLE_MS * 0.22f * pressGlowAlpha);
                    pressGlowAlpha = 0f;
                }
            } else if (touchMode == TOUCH_DRAG_RIGHT) {
                int liveCount = combinedLive.size();
                int livePages = (liveCount + 1) / 2;
                int totalP = livePages + 2;
                float stride = getRightPageStridePx();
                float vPos = Math.max(-RIGHT_SPRING_MAX_VEL, Math.min(RIGHT_SPRING_MAX_VEL, -vy / stride));
                int targetSlot;
                if (!isUp) {
                    targetSlot = Math.round(rightPos);
                } else if (rightDragCaughtMidFlip) {
                    if (vy < -flingVelPxPerSec) {
                        targetSlot = (int) Math.floor(rightPos) + 1;
                    } else if (vy > flingVelPxPerSec) {
                        targetSlot = (int) Math.ceil(rightPos) - 1;
                    } else {
                        targetSlot = Math.round(rightPos);
                    }
                } else {
                    int startSlot = Math.round(dragStartRightPos);
                    float delta = rightPos - startSlot;
                    if (Math.abs(delta) >= 0.75f) {
                        if (vy < -flingVelPxPerSec) {
                            targetSlot = (int) Math.floor(rightPos) + 1;
                        } else if (vy > flingVelPxPerSec) {
                            targetSlot = (int) Math.ceil(rightPos) - 1;
                        } else {
                            targetSlot = Math.round(rightPos);
                        }
                    } else if (vy < -flingVelPxPerSec) {
                        targetSlot = (delta < -0.35f) ? startSlot : (startSlot + 1);
                    } else if (vy > flingVelPxPerSec) {
                        targetSlot = (delta > 0.35f) ? startSlot : (startSlot - 1);
                    } else if (delta > 0.22f) {
                        targetSlot = startSlot + 1;
                    } else if (delta < -0.22f) {
                        targetSlot = startSlot - 1;
                    } else {
                        targetSlot = startSlot;
                    }
                }
                rightDragCaughtMidFlip = false;
                startRightSpring(targetSlot, vPos, totalP, isUp, nowUp);
            }
            if (!isUp) {
                wakeTarget = WAKE_TARGET_NONE;
            }
            pressedLiveEntityId = null;
            pressedLiveTitle = null;
            pressedLiveIcon = null;
            touchMode = TOUCH_NONE;
            wakeToImmediateFrame();
            return true;
        }
        return super.onTouchEvent(ev);
    }

    private void resolveRightHit(float tx, float ty) {
        int liveCount = combinedLive.size();
        int livePages = (liveCount + 1) / 2;
        float hitSlop = 5f * u;

        if (rightCurPage < livePages) {
            int topIdx = rightCurPage * 2;
            int botIdx = topIdx + 1;
            if (botIdx >= liveCount) {
                if (topIdx < liveCount && containsWithSlop(rightAreaRect, tx, ty, hitSlop)) {
                    selectLiveItem(WAKE_TARGET_FULL_RIGHT, combinedLive.get(topIdx));
                }
            } else {
                if (topIdx < liveCount && containsWithSlop(rowTopRect, tx, ty, hitSlop)) {
                    selectLiveItem(WAKE_TARGET_TOP_ROW, combinedLive.get(topIdx));
                } else if (containsWithSlop(rowBotRect, tx, ty, hitSlop)) {
                    selectLiveItem(WAKE_TARGET_BOT_ROW, combinedLive.get(botIdx));
                }
            }
        } else if (rightCurPage == livePages) {
            if (containsWithSlop(tileTLRect, tx, ty, hitSlop)) {
                selectPressedTile(WAKE_TARGET_TILE_TL, StandbyModel.ROUTE_HOME_SCENES,
                        model.sceneLabel, "mdi:" + model.sceneIcon);
            } else if (containsWithSlop(tileTRRect, tx, ty, hitSlop)) {
                selectPressedTile(WAKE_TARGET_TILE_TR, StandbyModel.ROUTE_OVERVIEW_LIGHTS,
                        "全屋照明", "mdi:lightbulb");
            } else if (containsWithSlop(tileBLRect, tx, ty, hitSlop)) {
                selectPressedTile(WAKE_TARGET_TILE_BL, model.primaryCurtainId,
                        model.primaryCurtainName, "mdi:curtains");
            } else if (containsWithSlop(tileBRRect, tx, ty, hitSlop)) {
                if (model.activeAcCount >= 2) {
                    selectPressedTile(WAKE_TARGET_TILE_BR, StandbyModel.ROUTE_OVERVIEW_ENV,
                            "全屋环境与温控", "mdi:air-conditioner");
                } else {
                    selectPressedTile(WAKE_TARGET_TILE_BR, model.primaryAcId,
                            model.primaryAcName, "mdi:air-conditioner");
                }
            }
        } else {
            if (containsWithSlop(rowTopRect, tx, ty, hitSlop)) {
                selectPressedTile(WAKE_TARGET_TOP_ROW, StandbyModel.ROUTE_OVERVIEW_ENV,
                        "全屋环境与温控", "mdi:thermometer");
            } else if (containsWithSlop(rowBotRect, tx, ty, hitSlop)) {
                selectPressedTile(WAKE_TARGET_BOT_ROW, model.primaryPurifierId,
                        model.primaryPurifierName, "mdi:air-purifier");
            }
        }
    }

    private void selectLiveItem(int target, StandbyModel.LiveActivityItem item) {
        if (item == null) return;
        String title = item.name;
        String icon = null;
        if (item.hdmiDevice != StandbyModel.HDMI_DEVICE_NONE) {
            icon = "mdi:television";
        } else if (item.mdiIcon != null && !item.mdiIcon.isEmpty()) {
            icon = (item.mdiIcon.startsWith("hp-") || item.mdiIcon.startsWith("mdi:"))
                    ? item.mdiIcon
                    : ("mdi:" + item.mdiIcon);
        }
        selectPressedTile(target, item.entityId, title, icon);
    }

    private static boolean containsWithSlop(RectF r, float x, float y, float slop) {
        return x >= r.left - slop && x <= r.right + slop
                && y >= r.top - slop && y <= r.bottom + slop;
    }

    private RectF getTargetRect(int target) {
        if (target == WAKE_TARGET_TILE_TL) return tileTLRect;
        if (target == WAKE_TARGET_TILE_TR) return tileTRRect;
        if (target == WAKE_TARGET_TILE_BL) return tileBLRect;
        if (target == WAKE_TARGET_TILE_BR) return tileBRRect;
        if (target == WAKE_TARGET_TOP_ROW) return rowTopRect;
        if (target == WAKE_TARGET_BOT_ROW) return rowBotRect;
        if (target == WAKE_TARGET_FULL_RIGHT) return rightAreaRect;
        if (target == WAKE_TARGET_LEFT) return leftAreaRect;
        return null;
    }

    private void selectPressedTile(int target, String entityOrRoute, String title, String icon) {
        wakeTarget = target;
        pressedLiveEntityId = entityOrRoute;
        pressedLiveTitle = title;
        pressedLiveIcon = icon;
    }

    private void drawFocusTileHighlight(Canvas canvas, RectF rect, float cornerR, float intensity, float expandFrac) {
        if (rect == null || intensity <= 0.005f) return;

        int washCol = isNight ? (0x1A000000 | nightInkRgb) : 0x24FFF8F0;
        fillPaint.setShader(null);
        fillPaint.setColor(applyAlpha(washCol, intensity));
        canvas.drawRoundRect(rect, cornerR, cornerR, fillPaint);

        float glowStrength = isNight ? (intensity * 0.68f) : intensity;
        int alpha255 = clampByte(Math.round(glowStrength * 255f));
        if (alpha255 > 0) {
            float expandEase = easeOutCubic(expandFrac);
            float innerR = (135f + 45f * expandEase) * u;
            float rimR = (115f + 35f * expandEase) * u;

            RadialGradient glowShader = isNight ? wakeGlowNightShader : wakeGlowDayShader;
            RadialGradient rimShader = isNight ? wakeRimNightShader : wakeRimDayShader;

            wakeGlowMatrix.setScale(innerR, innerR);
            wakeGlowMatrix.postTranslate(wakeGlowX, wakeGlowY);
            glowShader.setLocalMatrix(wakeGlowMatrix);

            wakeRimMatrix.setScale(rimR, rimR);
            wakeRimMatrix.postTranslate(wakeGlowX, wakeGlowY);
            rimShader.setLocalMatrix(wakeRimMatrix);

            rippleFillPaint.setShader(glowShader);
            rippleFillPaint.setAlpha(alpha255);
            canvas.drawRoundRect(rect, cornerR, cornerR, rippleFillPaint);

            rippleRingPaint.setShader(rimShader);
            rippleRingPaint.setStrokeWidth(Math.max(1f, (isNight ? 1.2f : 1.6f) * u));
            rippleRingPaint.setAlpha(alpha255);
            scratchRect.set(rect);
            float inset = 0.8f * u;
            scratchRect.inset(inset, inset);
            canvas.drawRoundRect(scratchRect, Math.max(1f, cornerR - inset), Math.max(1f, cornerR - inset), rippleRingPaint);

            rippleFillPaint.setShader(null);
            rippleRingPaint.setShader(null);
        }
    }

    private void drawWakeGlassIllumination(Canvas canvas, float wakeFrac, float glowIntensity) {
        if (wakeTarget == WAKE_TARGET_NONE) return;
        int alpha255 = clampByte(Math.round(glowIntensity * 255f));
        if (alpha255 <= 0) return;

        float expandEase = easeOutCubic(wakeFrac);
        float innerR = (135f + 45f * expandEase) * u;
        float rimR = (115f + 35f * expandEase) * u;

        RadialGradient glowShader = isNight ? wakeGlowNightShader : wakeGlowDayShader;
        RadialGradient rimShader = isNight ? wakeRimNightShader : wakeRimDayShader;

        wakeGlowMatrix.setScale(innerR, innerR);
        wakeGlowMatrix.postTranslate(wakeGlowX, wakeGlowY);
        glowShader.setLocalMatrix(wakeGlowMatrix);

        wakeRimMatrix.setScale(rimR, rimR);
        wakeRimMatrix.postTranslate(wakeGlowX, wakeGlowY);
        rimShader.setLocalMatrix(wakeRimMatrix);

        rippleFillPaint.setShader(glowShader);
        rippleFillPaint.setAlpha(alpha255);
        rippleRingPaint.setShader(rimShader);
        rippleRingPaint.setStrokeWidth(Math.max(1f, 1.6f * u));
        rippleRingPaint.setAlpha(alpha255);

        RectF targetRect = getTargetRect(wakeTarget);
        if (targetRect == null) {
            rippleFillPaint.setShader(null);
            rippleRingPaint.setShader(null);
            return;
        }
        float cornerR = (wakeTarget == WAKE_TARGET_LEFT) ? 24f * u : 32f * u;

        canvas.drawRoundRect(targetRect, cornerR, cornerR, rippleFillPaint);
        scratchRect.set(targetRect);
        scratchRect.inset(0.8f * u, 0.8f * u);
        canvas.drawRoundRect(scratchRect, Math.max(1f, cornerR - 0.8f * u), Math.max(1f, cornerR - 0.8f * u), rippleRingPaint);

        rippleFillPaint.setShader(null);
        rippleRingPaint.setShader(null);
    }

    private boolean isAnyTransitionActive(boolean hasLive, float targetTopPct, float targetBotPct) {
        return (embeddedOverlayMode && (transState == TRANS_LOCKING || transState == TRANS_UNLOCKING))
                || (!embeddedOverlayMode && entranceFrac < 0.999f)
                || touchMode == TOUCH_DRAG_LEFT
                || touchMode == TOUCH_DRAG_RIGHT
                || ((touchMode == TOUCH_PRESSED_LEFT || touchMode == TOUCH_PRESSED_RIGHT) && pressGlowAlpha < 0.999f)
                || (pressGlowAlpha > 0.001f && pressGlowAlpha < 0.999f)
                || (touchMode == TOUCH_PRESSED_RIGHT && wakeTarget != WAKE_TARGET_NONE && pressDepth < 0.999f)
                || (pressDepth > 0.001f && pressDepth < 0.999f)
                || rightSettling
                || rightAutoCycling
                || clockSettling
                || Math.abs(aqiMarkerAnim - model.aqiFraction) > 0.002f
                || (hasLive && (Math.abs(liveFillTopAnim - targetTopPct) > 0.002f
                        || Math.abs(liveFillBotAnim - targetBotPct) > 0.002f));
    }

    private void scheduleNextFrame(long nowWall, boolean hasLive, boolean transitioning) {
        if (!attached) return;
        if (embeddedOverlayMode && (transState == TRANS_HIDDEN || transState == TRANS_PULLING)) return;
        if (transitioning) {
            if (delayedFramePending) {
                removeCallbacks(delayedFrameRunnable);
                delayedFramePending = false;
            }
            if (!framePending) {
                framePending = true;
                Choreographer.getInstance().postFrameCallback(frameCallback);
            }
            return;
        }

        long delayMs;
        if (hasLive) {
            delayMs = LIVE_ACTIVE_MS;
        } else if (model.presenceOn && !isNight && clockPos > 1.5f) {
            delayMs = OCCUPIED_SWEEP_MS;
        } else {
            delayMs = (1000L - (nowWall % 1000L)) + 6L;
        }
        if (!delayedFramePending) {
            delayedFramePending = true;
            postDelayed(delayedFrameRunnable, delayMs);
        }
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    private static float rubberBand(float x, float maxVal) {
        return maxVal * (1f - 1f / (1f + Math.max(0f, x)));
    }

    private static int clampByte(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static float dampApproach(float cur, float tgt, float factor) {
        float next = cur + (tgt - cur) * factor;
        return Math.abs(tgt - next) < 0.0005f ? tgt : next;
    }

    private static float easeOutCubic(float t) {
        t = clamp01(t);
        float inv = 1f - t;
        return 1f - inv * inv * inv;
    }

    private static float easeInOutCubic(float t) {
        t = clamp01(t);
        return t < 0.5f ? (4f * t * t * t) : (1f - (float) Math.pow(-2f * t + 2f, 3) * 0.5f);
    }

    private static int applyAlpha(int argb, float mul) {
        int a = clampByte(Math.round(((argb >>> 24) & 0xFF) * mul));
        return (a << 24) | (argb & 0x00FFFFFF);
    }

    private static int lerpColor(int c0, int c1, float t) {
        t = clamp01(t);
        int a0 = (c0 >>> 24) & 0xFF, r0 = (c0 >>> 16) & 0xFF, g0 = (c0 >>> 8) & 0xFF, b0 = c0 & 0xFF;
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int a = Math.round(a0 + (a1 - a0) * t);
        int r = Math.round(r0 + (r1 - r0) * t);
        int g = Math.round(g0 + (g1 - g0) * t);
        int b = Math.round(b0 + (b1 - b0) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
