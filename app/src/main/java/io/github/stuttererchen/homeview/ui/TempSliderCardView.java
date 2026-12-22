package io.github.stuttererchen.homeview.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONObject;

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Pure-Canvas Apple HomeView temperature slider capsule (zero right-side buttons):
 * - Tap anywhere to toggle climate power (on / off).
 * - Horizontal drag from either OFF or ON state adjusts target temperature within [minTemp, maxTemp]
 *   (e.g. 21-26 C for the master bedroom water-heated electric blanket).
 * - Uses 15dp + 1.6x vertical scroll anti-mistouch guard and visionOS GlassTouchEffect.
 */
public final class TempSliderCardView extends View implements StateStore.EntityListener {
    private static final long OPTIMISTIC_LOCK_MS = 2500L;

    private final JSONObject cfg;
    private final String entityId;
    private final String title;
    private final String iconName;
    private final HaWebSocketClient ws;
    private final DeviceDetailOverlay.DetailOpener detailOpener;
    private final int minTemp;
    private final int maxTemp;
    private final int badgeColor = Theme.BADGE_HEAT;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint subPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint rightPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    private final RectF cardRect = new RectF();
    private final RectF rimRect = new RectF();
    private final Bitmap iconBitmap;
    private final Bitmap iconOffBitmap;
    private final boolean isColorIcon;
    private final GlassTouchEffect glassTouch;
    private int rimH = -1;
    private boolean rimOn = false;

    private final float density;
    private final float cornerRadius;
    private final float touchSlopPx;
    private final float iconHitRightPx;

    private int displayTemp;
    private int currentTemp = Integer.MIN_VALUE;
    private String rawState = "off";
    private boolean isOn = false;
    private boolean isUnavailable = false;

    private float animFillFrac = 0f;
    private float activeFrac = 0f;
    private float iconScale = 1f;
    private boolean visualInitialized = false;
    private ValueAnimator fillAnim;
    private ValueAnimator activeAnim;
    private ValueAnimator popAnim;

    private boolean touchPending = false;
    private float downX = 0f;
    private float downY = 0f;
    private long optimisticLockUntilMs = 0L;

    private CharSequence cachedDrawnTitle = null;
    private float cachedTitleMaxW = -1f;
    private boolean cachedShowRight = false;

    public TempSliderCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws) {
        this(ctx, cfg, store, ws, null);
    }

    public TempSliderCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws,
                              DeviceDetailOverlay.DetailOpener detailOpener) {
        super(ctx);
        this.cfg = cfg;
        this.entityId = cfg.optString("entity", "");
        this.title = cfg.optString("name", entityId);
        this.iconName = MdiIcons.resolveForEntity(this.entityId, cfg.optString("icon", "mdi:radiator"));
        this.ws = ws;
        this.detailOpener = detailOpener;
        this.minTemp = cfg.optInt("min_temp", 21);
        this.maxTemp = Math.max(this.minTemp + 1, cfg.optInt("max_temp", 26));
        this.displayTemp = Math.round((this.minTemp + this.maxTemp) * 0.5f);

        this.density = ctx.getResources().getDisplayMetrics().density;
        this.cornerRadius = Theme.dpf(ctx, Theme.CARD_RADIUS_DP);
        this.touchSlopPx = 12f * density;
        this.iconHitRightPx = 58f * density;
        this.isColorIcon = MdiIcons.hasColorIcon(ctx, this.iconName);
        if (this.isColorIcon) {
            this.iconBitmap = MdiIcons.getColorBitmap(ctx, this.iconName, 29f * density);
            this.iconOffBitmap = MdiIcons.getColorOffBitmap(ctx, this.iconName, 29f * density);
        } else {
            this.iconBitmap = MdiIcons.getAlphaBitmap(ctx, this.iconName, 19f * density);
            this.iconOffBitmap = null;
        }
        this.glassTouch = new GlassTouchEffect(this);

        bgPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(1.5f * density);
        edgePaint.setColor(badgeColor);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(Math.max(1f, density));
        circlePaint.setStyle(Paint.Style.FILL);

        titlePaint.setColor(Theme.TEXT_PRIMARY);
        titlePaint.setTextSize(13.0f * density);
        titlePaint.setTypeface(Fonts.semibold(ctx));

        subPaint.setColor(Theme.TEXT_SECONDARY);
        subPaint.setTextSize(11.0f * density);
        subPaint.setTypeface(Fonts.medium(ctx));

        rightPaint.setColor(Theme.TEXT_DARK_PRIMARY);
        rightPaint.setTextSize(12.5f * density);
        rightPaint.setTextAlign(Paint.Align.RIGHT);
        rightPaint.setTypeface(Fonts.bold(ctx));
        Fonts.numeric(rightPaint);

        setClickable(true);
        applyEntity(store.get(entityId));
        store.subscribe(entityId, this);
    }

    @Override
    protected void onDetachedFromWindow() {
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

    private void setActiveAnimated(boolean targetActive, boolean popOnActivate) {
        activeAnim = MotionHelper.animateFloat(activeAnim, activeFrac, targetActive ? 1f : 0f, 190L,
                new MotionHelper.FloatConsumer() {
                    @Override
                    public void onValue(float val) {
                        activeFrac = val;
                        invalidate();
                    }
                });
        if (popOnActivate) {
            popAnim = MotionHelper.animatePop(popAnim, new MotionHelper.FloatConsumer() {
                @Override
                public void onValue(float val) {
                    iconScale = val;
                    invalidate();
                }
            });
        }
    }

    private float tempToFrac(int temp) {
        int clamped = Math.max(minTemp, Math.min(maxTemp, temp));
        float norm = (clamped - minTemp) / (float) (maxTemp - minTemp);
        return 0.18f + 0.82f * norm;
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
        fillAnim.setDuration(180L);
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

    @Override
    public void onEntityChanged(String eid, EntityState state) {
        if (SystemClock.uptimeMillis() < optimisticLockUntilMs && state != null) {
            double tt = state.targetTemperature();
            int remoteTemp = !Double.isNaN(tt) ? clampTemp((int) Math.round(tt)) : displayTemp;
            if (state.isOn() == isOn && remoteTemp == displayTemp) {
                optimisticLockUntilMs = 0L;
            } else {
                return;
            }
        }
        optimisticLockUntilMs = 0L;
        applyEntity(state);
    }

    private int clampTemp(int t) {
        return Math.max(minTemp, Math.min(maxTemp, t));
    }

    private void applyEntity(EntityState st) {
        boolean prevActive = !isUnavailable && isOn;
        if (st == null) {
            isUnavailable = false;
            isOn = false;
            rawState = "off";
            currentTemp = Integer.MIN_VALUE;
        } else {
            isUnavailable = st.isUnavailable();
            isOn = st.isOn();
            rawState = st.state != null ? st.state : "off";
            double tt = st.targetTemperature();
            if (!Double.isNaN(tt)) {
                displayTemp = clampTemp((int) Math.round(tt));
            }
            double ct = st.currentTemperature();
            currentTemp = Double.isNaN(ct) ? Integer.MIN_VALUE : (int) Math.round(ct);
        }
        boolean nextActive = !isUnavailable && isOn;
        float targetFrac = nextActive ? tempToFrac(displayTemp) : 0f;
        if (!visualInitialized) {
            visualInitialized = true;
            animFillFrac = targetFrac;
            activeFrac = nextActive ? 1f : 0f;
            invalidate();
        } else {
            animateFillTo(targetFrac);
            if (prevActive != nextActive) {
                setActiveAnimated(nextActive, !prevActive && nextActive);
            }
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cardRect.set(0, 0, w, h);
        float rimInset = Math.max(0.5f, 0.5f * density);
        rimRect.set(rimInset, rimInset, Math.max(rimInset, w - rimInset), Math.max(rimInset, h - rimInset));
        cachedTitleMaxW = -1f;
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
        boolean active = !isUnavailable && isOn;
        float t = isUnavailable ? 0f : activeFrac;
        bgPaint.setColor(isUnavailable ? Theme.CARD_UNAVAILABLE
                : MotionHelper.lerpArgb(Theme.CARD_OFF, Theme.CARD_LIGHT_BASE_ON, t));
        canvas.drawRoundRect(cardRect, r, r, bgPaint);

        if (animFillFrac > 0.01f && !isUnavailable && t > 0.01f) {
            fillPaint.setColor(Theme.lightFillFor(badgeColor));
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
                    edgePaint.setColor(Theme.brightEdgeFor(badgeColor));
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
        circlePaint.setColor(isColorIcon
                ? MotionHelper.lerpArgb(Theme.ICON_SLOT_OFF, Theme.ICON_SLOT_ON, t)
                : MotionHelper.lerpArgb(Theme.ICON_CIRCLE_OFF, badgeColor, t));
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

        float textX = circleCx + circleR + 8f * density;
        boolean showRight = !isUnavailable && isOn && w > 120 * density;
        float maxTitleW = Math.max(20f, w - textX - (showRight ? 54f * density : 12f * density));
        if (cachedDrawnTitle == null || showRight != cachedShowRight || Math.abs(maxTitleW - cachedTitleMaxW) > 1f) {
            cachedShowRight = showRight;
            cachedTitleMaxW = maxTitleW;
            cachedDrawnTitle = TextUtils.ellipsize(title, titlePaint, maxTitleW, TextUtils.TruncateAt.END);
        }

        titlePaint.setColor(MotionHelper.lerpArgb(Theme.TEXT_PRIMARY, Theme.TEXT_DARK_PRIMARY, t));
        float tY = h * 0.38f - (titlePaint.ascent() + titlePaint.descent()) * 0.5f;
        canvas.drawText(cachedDrawnTitle, 0, cachedDrawnTitle.length(), textX, tY, titlePaint);

        String sub = buildSubtitle();
        subPaint.setColor(MotionHelper.lerpArgb(Theme.TEXT_SECONDARY, Theme.TEXT_DARK_SECONDARY, t));
        float sY = h * 0.69f - (subPaint.ascent() + subPaint.descent()) * 0.5f;
        canvas.drawText(sub, textX, sY, subPaint);

        if (showRight) {
            rightPaint.setColor(MotionHelper.lerpArgb(Theme.TEXT_SECONDARY, Theme.TEXT_DARK_PRIMARY, t));
            float pY = h * 0.5f - (rightPaint.ascent() + rightPaint.descent()) * 0.5f;
            canvas.drawText(displayTemp + "°C", w - 14f * density, pY, rightPaint);
        }

        updateRimShader(h, active);
        float rimR = Math.max(0f, r - 0.5f * density);
        canvas.drawRoundRect(rimRect, rimR, rimR, rimPaint);

        glassTouch.setLightSurface(active && !Theme.isNight());
        glassTouch.draw(canvas, cardRect, r);
    }

    private String buildSubtitle() {
        if (isUnavailable) return "离线";
        String mode = isOn ? EntityState.translateHvacMode(rawState) : "关闭";
        if (currentTemp != Integer.MIN_VALUE) {
            return mode + " · " + currentTemp + "°C";
        }
        return mode;
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (isUnavailable) return false;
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
                        boolean nextOn = !isOn;
                        isOn = nextOn;
                        rawState = nextOn ? "heat" : "off";
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        animateFillTo(nextOn ? tempToFrac(displayTemp) : 0f);
                        setActiveAnimated(nextOn, nextOn);
                        ws.callEntityService("climate", nextOn ? "turn_on" : "turn_off", entityId, null);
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
}
