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
 * Pure-Canvas Apple HomeView Cover capsule optimized for M10 PowerVR GE8300:
 * - No right-side action buttons: tap capsule to open/stop/close, drag horizontally to adjust 0-100%
 * - Zero clipPath stencil passes; uses hardware roundRect + clipRect fill + ALPHA_8 icon quad
 * - Strict anti-mis-touch state machine (15dp threshold + 1.6x ratio + relative drag from any state)
 */
public final class CoverCardView extends View implements StateStore.EntityListener {
    private static final long LOCAL_MOVING_WINDOW_MS = 12000L;
    private static final long PAUSED_BADGE_WINDOW_MS = 2200L;

    private static final int MOVE_NONE = 0;
    private static final int MOVE_OPENING = 1;
    private static final int MOVE_CLOSING = 2;

    private final JSONObject cfg;
    private final String entityId;
    private final String title;
    private final String iconName;
    private final HaWebSocketClient ws;
    private final DeviceDetailOverlay.DetailOpener detailOpener;

    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint circlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pctPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF cardRect = new RectF();
    private final RectF rimRect = new RectF();
    private int rimH = -1;
    private boolean rimOn = false;
    private final boolean isColorIcon;
    private final Bitmap iconOpenBitmap;
    private final Bitmap iconCloseBitmap;

    private final float density;
    private final float cornerRadius;
    private final float touchSlopPx;
    private final float iconHitRightPx;

    private int displayPos = 0;
    private float animFillPos = 0f;
    private float activeFrac = 0f;
    private float iconScale = 1f;
    private boolean visualInitialized = false;
    private ValueAnimator fillAnim;
    private ValueAnimator activeAnim;
    private ValueAnimator popAnim;

    private String rawState = "closed";
    private boolean isUnavailable = false;
    private boolean touchPending = false;
    private float downX = 0f;
    private float downY = 0f;

    private long optimisticLockUntilMs = 0L;
    private long localMovingUntilMs = 0L;
    private int localMoveDir = MOVE_NONE;
    private int targetPos = -1;
    private long pausedUntilMs = 0L;

    private CharSequence cachedDrawnTitle = null;
    private float cachedTitleMaxW = -1f;
    private boolean cachedShowRightPct = false;
    private final GlassTouchEffect glassTouch;

    public CoverCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws) {
        this(ctx, cfg, store, ws, null);
    }

    public CoverCardView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws,
                         DeviceDetailOverlay.DetailOpener detailOpener) {
        super(ctx);
        this.glassTouch = new GlassTouchEffect(this);
        this.cfg = cfg;
        this.entityId = cfg.optString("entity", "");
        this.title = cfg.optString("name", entityId);
        this.ws = ws;
        this.detailOpener = detailOpener;
        this.density = ctx.getResources().getDisplayMetrics().density;
        this.cornerRadius = Theme.dpf(ctx, Theme.CARD_RADIUS_DP);
        this.touchSlopPx = 12f * density;
        this.iconHitRightPx = 58f * density;
        String iconOpen = cfg.optString("icon_open", "mdi:curtains");
        String iconClose = cfg.optString("icon_close", "mdi:curtains-closed");
        this.iconName = iconOpen;
        this.isColorIcon = MdiIcons.hasColorIcon(ctx, iconOpen) && MdiIcons.hasColorIcon(ctx, iconClose);
        if (this.isColorIcon) {
            this.iconOpenBitmap = MdiIcons.getColorBitmap(ctx, iconOpen, 29f * density);
            this.iconCloseBitmap = MdiIcons.getColorOffBitmap(ctx, iconClose, 29f * density);
        } else {
            this.iconOpenBitmap = MdiIcons.getAlphaBitmap(ctx, iconOpen, 19f * density);
            this.iconCloseBitmap = MdiIcons.getAlphaBitmap(ctx, iconClose, 19f * density);
        }

        bgPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        edgePaint.setStyle(Paint.Style.STROKE);
        edgePaint.setStrokeWidth(1.5f * density);
        edgePaint.setColor(Theme.CARD_COVER_EDGE);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(Math.max(1f, density));
        circlePaint.setStyle(Paint.Style.FILL);

        titlePaint.setColor(Theme.TEXT_PRIMARY);
        titlePaint.setTextSize(13.0f * density);
        titlePaint.setTypeface(Fonts.semibold(ctx));

        subPaint.setColor(Theme.TEXT_SECONDARY);
        subPaint.setTextSize(11.0f * density);
        subPaint.setTypeface(Fonts.medium(ctx));

        pctPaint.setColor(Theme.TEXT_DARK_SECONDARY);
        pctPaint.setTextSize(11.5f * density);
        pctPaint.setTextAlign(Paint.Align.RIGHT);
        pctPaint.setTypeface(Fonts.bold(ctx));
        Fonts.numeric(pctPaint);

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

    private boolean isMoving() {
        return "opening".equalsIgnoreCase(rawState)
                || "closing".equalsIgnoreCase(rawState)
                || SystemClock.uptimeMillis() < localMovingUntilMs;
    }

    private void animateFillTo(float target) {
        if (fillAnim != null) {
            fillAnim.cancel();
            fillAnim = null;
        }
        if (Math.abs(animFillPos - target) < 0.5f) {
            animFillPos = target;
            invalidate();
            return;
        }
        fillAnim = ValueAnimator.ofFloat(animFillPos, target);
        fillAnim.setDuration(220L);
        fillAnim.setInterpolator(MotionHelper.DECEL);
        fillAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator va) {
                animFillPos = (Float) va.getAnimatedValue();
                invalidate();
            }
        });
        fillAnim.start();
    }

    @Override
    public void onEntityChanged(String eid, EntityState state) {
        if (state == null) {
            applyEntity(null);
            return;
        }
        long now = SystemClock.uptimeMillis();
        rawState = state.state != null ? state.state : "unknown";
        isUnavailable = state.isUnavailable();
        int stPos = state.coverPosition();

        boolean haMoving = "opening".equalsIgnoreCase(rawState) || "closing".equalsIgnoreCase(rawState);
        if (!haMoving) {
            if (targetPos >= 0 && Math.abs(stPos - targetPos) <= 2) {
                clearLocalMove();
                optimisticLockUntilMs = 0L;
            } else if (localMoveDir == MOVE_OPENING && "open".equalsIgnoreCase(rawState) && stPos >= 98) {
                clearLocalMove();
            } else if (localMoveDir == MOVE_CLOSING && "closed".equalsIgnoreCase(rawState) && stPos <= 2) {
                clearLocalMove();
            }
        }

        if (now < optimisticLockUntilMs) {
            return;
        }
        applyEntity(state);
    }

    private void clearLocalMove() {
        localMovingUntilMs = 0L;
        localMoveDir = MOVE_NONE;
        targetPos = -1;
    }

    private void applyEntity(EntityState st) {
        boolean prevActive = !isUnavailable && (displayPos > 0 || isMoving());
        if (st == null) {
            rawState = "closed";
            isUnavailable = false;
            displayPos = 0;
        } else {
            rawState = st.state != null ? st.state : "unknown";
            isUnavailable = st.isUnavailable();
            displayPos = st.coverPosition();
        }
        boolean nextActive = !isUnavailable && (displayPos > 0 || isMoving());
        if (!visualInitialized) {
            visualInitialized = true;
            animFillPos = displayPos;
            activeFrac = nextActive ? 1f : 0f;
            invalidate();
        } else {
            animateFillTo(displayPos);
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

        long now = SystemClock.uptimeMillis();
        boolean haOpening = "opening".equalsIgnoreCase(rawState);
        boolean haClosing = "closing".equalsIgnoreCase(rawState);
        boolean localMoving = now < localMovingUntilMs;
        boolean movingNow = !isUnavailable && (haOpening || haClosing || localMoving);
        boolean active = !isUnavailable && (displayPos > 0 || movingNow);

        float r = Math.min(cornerRadius, h * 0.5f);
        float t = isUnavailable ? 0f : activeFrac;
        bgPaint.setColor(isUnavailable ? Theme.CARD_UNAVAILABLE
                : MotionHelper.lerpArgb(Theme.CARD_OFF, Theme.CARD_LIGHT_BASE_ON, t));
        canvas.drawRoundRect(cardRect, r, r, bgPaint);

        if (animFillPos > 0.5f && !isUnavailable && t > 0.01f) {
            fillPaint.setColor(Theme.CARD_COVER_FILL_ON);
            fillPaint.setAlpha(Math.round(255 * t));
            if (animFillPos >= 99f) {
                canvas.drawRoundRect(cardRect, r, r, fillPaint);
            } else {
                float fillW = w * (animFillPos / 100.0f);
                int save = canvas.save();
                canvas.clipRect(0f, 0f, fillW, h);
                canvas.drawRoundRect(cardRect, r, r, fillPaint);
                canvas.restoreToCount(save);
                if (fillW > r && fillW < w - r) {
                    edgePaint.setColor(Theme.CARD_COVER_EDGE);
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
                : MotionHelper.lerpArgb(Theme.ICON_CIRCLE_OFF, Theme.BADGE_COVER_ON, t));
        iconPaint.setColor(isColorIcon
                ? 0xFFFFFFFF
                : MotionHelper.lerpArgb(Theme.TEXT_SECONDARY, Theme.ICON_ON_ACCENT, t));
        Bitmap bmp = (displayPos > 0 || movingNow) ? iconOpenBitmap : iconCloseBitmap;
        if (Math.abs(iconScale - 1f) > 0.002f) {
            int sIcon = canvas.save();
            canvas.scale(iconScale, iconScale, circleCx, circleCy);
            canvas.drawCircle(circleCx, circleCy, circleR, circlePaint);
            if (isColorIcon) {
                MdiIcons.drawTransitionIcon(canvas, true, iconOpenBitmap, iconCloseBitmap, circleCx, circleCy, t, iconPaint);
            } else {
                MdiIcons.drawAlphaBitmap(canvas, bmp, circleCx, circleCy, iconPaint);
            }
            canvas.restoreToCount(sIcon);
        } else {
            canvas.drawCircle(circleCx, circleCy, circleR, circlePaint);
            if (isColorIcon) {
                MdiIcons.drawTransitionIcon(canvas, true, iconOpenBitmap, iconCloseBitmap, circleCx, circleCy, t, iconPaint);
            } else {
                MdiIcons.drawAlphaBitmap(canvas, bmp, circleCx, circleCy, iconPaint);
            }
        }

        float textX = circleCx + circleR + 8f * density;
        boolean showRightPct = displayPos > 0 && w > 120 * density;
        float maxTitleW = Math.max(20f, w - textX - (showRightPct ? 48f * density : 12f * density));
        if (cachedDrawnTitle == null || showRightPct != cachedShowRightPct || Math.abs(maxTitleW - cachedTitleMaxW) > 1f) {
            cachedShowRightPct = showRightPct;
            cachedTitleMaxW = maxTitleW;
            cachedDrawnTitle = TextUtils.ellipsize(title, titlePaint, maxTitleW, TextUtils.TruncateAt.END);
        }

        titlePaint.setColor(MotionHelper.lerpArgb(Theme.TEXT_PRIMARY, Theme.TEXT_DARK_PRIMARY, t));
        float tY = h * 0.38f - (titlePaint.ascent() + titlePaint.descent()) * 0.5f;
        canvas.drawText(cachedDrawnTitle, 0, cachedDrawnTitle.length(), textX, tY, titlePaint);

        String sub = buildSubtitle(now, haOpening, haClosing, localMoving);
        subPaint.setColor(MotionHelper.lerpArgb(Theme.TEXT_SECONDARY, Theme.TEXT_DARK_SECONDARY, t));
        float sY = h * 0.69f - (subPaint.ascent() + subPaint.descent()) * 0.5f;
        canvas.drawText(sub, textX, sY, subPaint);

        if (showRightPct) {
            pctPaint.setColor(MotionHelper.lerpArgb(Theme.TEXT_SECONDARY, Theme.TEXT_DARK_PRIMARY, t));
            float pY = h * 0.5f - (pctPaint.ascent() + pctPaint.descent()) * 0.5f;
            canvas.drawText(displayPos + "%", w - 12f * density, pY, pctPaint);
        }

        updateRimShader(h, active);
        float rimR = Math.max(0f, r - 0.5f * density);
        canvas.drawRoundRect(rimRect, rimR, rimR, rimPaint);

        glassTouch.setLightSurface(active && !Theme.isNight());
        glassTouch.draw(canvas, cardRect, r);
    }

    private String buildSubtitle(long now, boolean haOpening, boolean haClosing, boolean localMoving) {
        if (isUnavailable) return "离线";
        if (haOpening || (localMoving && localMoveDir == MOVE_OPENING)) return "打开中 · 点击停止";
        if (haClosing || (localMoving && localMoveDir == MOVE_CLOSING)) return "关闭中 · 点击停止";
        if (now < pausedUntilMs) return "已暂停";
        if (displayPos >= 100) return "已全开";
        if (displayPos > 0) return "已打开";
        return "已关闭";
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

            case MotionEvent.ACTION_UP: {
                long now = SystemClock.uptimeMillis();
                glassTouch.onUp();
                animate().cancel();
                animate().scaleX(1.0f).scaleY(1.0f).setDuration(180L).setInterpolator(MotionHelper.DECEL).start();
                if (touchPending) {
                    touchPending = false;
                    if (downX <= iconHitRightPx || detailOpener == null) {
                        handleCapsuleTap(now);
                    } else {
                        detailOpener.openDeviceDetail(entityId, title, iconName, cfg);
                    }
                    return true;
                }
                return false;
            }

            case MotionEvent.ACTION_CANCEL:
                touchPending = false;
                glassTouch.onCancel();
                animate().cancel();
                animate().scaleX(1.0f).scaleY(1.0f).setDuration(150L).setInterpolator(MotionHelper.DECEL).start();
                return true;
        }
        return super.onTouchEvent(ev);
    }

    private void handleCapsuleTap(long now) {
        if (isMoving()) {
            ws.callEntityService("cover", "stop_cover", entityId, null);
            clearLocalMove();
            pausedUntilMs = now + PAUSED_BADGE_WINDOW_MS;
            optimisticLockUntilMs = now + 1200L;
            invalidate();
            return;
        }
        pausedUntilMs = 0L;
        if (displayPos > 0 || "open".equalsIgnoreCase(rawState)) {
            ws.callEntityService("cover", "close_cover", entityId, null);
            localMovingUntilMs = now + LOCAL_MOVING_WINDOW_MS;
            localMoveDir = MOVE_CLOSING;
            targetPos = 0;
            optimisticLockUntilMs = now + 1500L;
        } else {
            ws.callEntityService("cover", "open_cover", entityId, null);
            localMovingUntilMs = now + LOCAL_MOVING_WINDOW_MS;
            localMoveDir = MOVE_OPENING;
            targetPos = 100;
            optimisticLockUntilMs = now + 1500L;
            setActiveAnimated(true, true);
        }
        invalidate();
    }
}
