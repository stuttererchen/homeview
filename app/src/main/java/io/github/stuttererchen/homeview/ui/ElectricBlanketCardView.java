package io.github.stuttererchen.homeview.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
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
 * Pure-Canvas Xiaomi MJ1 Dual-Zone (A/B) Electric Blanket card:
 * - Zero LAYER_TYPE_HARDWARE, zero clipPath, zero per-frame allocations in onDraw
 * - Left icon tap (<= 58dp) toggles blanket main power; body tap opens dual-zone A/B detail overlay
 * - Displays active mode ("普通模式"/"除螨模式") and right-side A/B gears ("A6·B6") with warm fill
 */
public final class ElectricBlanketCardView extends View implements StateStore.EntityListener {
    private static final long OPTIMISTIC_LOCK_MS = 2500L;

    private final JSONObject cfg;
    private final StateStore store;
    private final HaWebSocketClient ws;
    private final DeviceDetailOverlay.DetailOpener detailOpener;
    private final String title;
    private final String iconName;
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

    private int zoneA = 0;
    private int zoneB = 0;
    private String mode = "普通";
    private String faultText = "";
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

    public ElectricBlanketCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws,
                                   DeviceDetailOverlay.DetailOpener detailOpener) {
        super(ctx);
        this.cfg = cfg != null ? cfg : new JSONObject();
        this.store = store;
        this.ws = ws;
        this.detailOpener = detailOpener;
        this.title = ApplianceHelper.normalizeBlanketTitle(this.cfg.optString("name", "智能电热毯"));
        this.iconName = MdiIcons.resolveForEntity(ApplianceHelper.BLANKET_CLIMATE,
                this.cfg.optString("icon", "hp-heated-blanket"));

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
        forceHasOverlappingRendering(false);
        refreshFromStore();

        store.subscribe(ApplianceHelper.BLANKET_CLIMATE, this);
        store.subscribe(ApplianceHelper.BLANKET_POWER, this);
        store.subscribe(ApplianceHelper.BLANKET_AB_GEARS, this);
        store.subscribe(ApplianceHelper.BLANKET_MODE, this);
        store.subscribe(ApplianceHelper.BLANKET_FAULT, this);
    }

    @Override
    public boolean hasOverlappingRendering() {
        return false;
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

    private float gearsToFrac(int a, int b) {
        int maxGear = Math.max(a, b);
        if (maxGear <= 0) return 0.18f;
        return 0.18f + 0.82f * (Math.min(6, maxGear) / 6f);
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
        if (SystemClock.uptimeMillis() < optimisticLockUntilMs) {
            boolean remoteOn = ApplianceHelper.isBlanketPoweredOn(store);
            if (remoteOn == isOn) {
                optimisticLockUntilMs = 0L;
            } else {
                return;
            }
        }
        optimisticLockUntilMs = 0L;
        refreshFromStore();
    }

    private void refreshFromStore() {
        boolean prevActive = !isUnavailable && isOn;
        EntityState sw = store.get(ApplianceHelper.BLANKET_POWER);
        EntityState cl = store.get(ApplianceHelper.BLANKET_CLIMATE);
        isUnavailable = (sw == null || sw.isUnavailable()) && (cl == null || cl.isUnavailable());
        isOn = !isUnavailable && ApplianceHelper.isBlanketPoweredOn(store);
        int[] ab = ApplianceHelper.parseBlanketAbGears(store);
        zoneA = ab[0];
        zoneB = ab[1];
        mode = ApplianceHelper.getBlanketMode(store);

        EntityState f = store.get(ApplianceHelper.BLANKET_FAULT);
        String rawFault = (f != null && !f.isUnavailable() && f.state != null) ? f.state.trim() : "";
        if ("正常".equals(rawFault) || "No Faults".equalsIgnoreCase(rawFault)) {
            rawFault = "";
        }
        faultText = rawFault;

        boolean nextActive = !isUnavailable && isOn;
        float targetFrac = nextActive ? gearsToFrac(zoneA, zoneB) : 0f;
        if (!visualInitialized) {
            visualInitialized = true;
            animFillFrac = targetFrac;
            activeFrac = nextActive ? 1f : 0f;
            invalidate();
        } else {
            animateFillTo(targetFrac);
            if (prevActive != nextActive) {
                setActiveAnimated(nextActive, !prevActive && nextActive);
            } else {
                invalidate();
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
        float maxTitleW = Math.max(20f, w - textX - (showRight ? 64f * density : 12f * density));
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
            canvas.drawText(ApplianceHelper.formatBlanketAbBadge(zoneA, zoneB), w - 14f * density, pY, rightPaint);
        }

        updateRimShader(h, active);
        float rimR = Math.max(0f, r - 0.5f * density);
        canvas.drawRoundRect(rimRect, rimR, rimR, rimPaint);

        glassTouch.setLightSurface(active && !Theme.isNight());
        glassTouch.draw(canvas, cardRect, r);
    }

    private String buildSubtitle() {
        if (isUnavailable) return "离线";
        if (!faultText.isEmpty()) return "异常 · " + faultText;
        if (!isOn) return "关闭";
        return mode + "模式";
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
                        optimisticLockUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_LOCK_MS;
                        animateFillTo(nextOn ? gearsToFrac(zoneA, zoneB) : 0f);
                        setActiveAnimated(nextOn, nextOn);
                        ws.callEntityService("switch", nextOn ? "turn_on" : "turn_off", ApplianceHelper.BLANKET_POWER, null);
                    } else {
                        detailOpener.openDeviceDetail(ApplianceHelper.BLANKET_CLIMATE, title, iconName, cfg);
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
