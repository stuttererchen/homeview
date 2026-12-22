package io.github.stuttererchen.homeview.ui;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.MotionEvent;
import android.view.View;

/**
 * Reusable Apple visionOS-inspired glass press illumination + directional specular rim:
 * - Renders strictly within the target's circle/rounded-rect bounds using DrawCircle / DrawRoundRect
 *   with pre-scaled unit RadialGradients (zero clipPath, zero saveLayer FBO, zero per-frame allocations).
 * - Automatically adapts between dark glass surfaces (luminous white highlight) and bright white
 *   active surfaces (subtle slate press depression + etched bevel rim).
 * - Tracks finger coordinates continuously in real time during drags and dissolves smoothly on release
 *   or scroll cancel.
 */
public final class GlassTouchEffect {
    private static final int[] DARK_GLOW_COLORS = {
            0x33FFF4E6, 0x1CFFF4E6, 0x07FFF4E6, 0x00FFF4E6
    };
    private static final int[] DARK_RIM_COLORS = {
            0x88FFF4E6, 0x44FFF4E6, 0x14FFF4E6, 0x00FFF4E6
    };
    private static final int[] LIGHT_GLOW_COLORS = {
            0x20421E0C, 0x10421E0C, 0x04421E0C, 0x00421E0C
    };
    private static final int[] LIGHT_RIM_COLORS = {
            0x3B421E0C, 0x1C421E0C, 0x07421E0C, 0x00421E0C
    };
    private static final float[] GLOW_STOPS = {0f, 0.35f, 0.72f, 1f};
    private static final float[] RIM_STOPS = {0f, 0.40f, 0.78f, 1f};

    private static final long PRESS_IN_MS = 60L;
    private static final long RELEASE_OUT_MS = 180L;
    private static final long CANCEL_OUT_MS = 100L;

    private final View host;
    private final float density;
    private Drawable foregroundDrawable;

    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix glowMatrix = new Matrix();
    private final Matrix rimMatrix = new Matrix();
    private final RectF rimRect = new RectF();

    private RadialGradient darkGlowShader;
    private RadialGradient darkRimShader;
    private RadialGradient lightGlowShader;
    private RadialGradient lightRimShader;
    private int builtLightInk = -1;

    private ValueAnimator animator;
    private float intensity = 0f;
    private float glowX = 0f;
    private float glowY = 0f;
    private boolean lightSurface = false;

    public GlassTouchEffect(View host) {
        this.host = host;
        this.density = host.getResources().getDisplayMetrics().density;
        glowPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
    }

    public static GlassTouchEffect attachToView(final View target, final float cornerRadiusPx, final float pressedScale) {
        final GlassTouchEffect effect = new GlassTouchEffect(target);
        final HighlightDrawable fg = new HighlightDrawable(effect, cornerRadiusPx);
        effect.foregroundDrawable = fg;
        target.setForeground(fg);
        target.setHapticFeedbackEnabled(true);
        target.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent ev) {
                switch (ev.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        effect.onDown(ev.getX(), ev.getY());
                        if (pressedScale < 0.999f) {
                            v.animate().cancel();
                            v.animate().scaleX(pressedScale).scaleY(pressedScale)
                                    .setDuration(75L).setInterpolator(MotionHelper.DECEL).start();
                        }
                        break;
                    case MotionEvent.ACTION_MOVE:
                        effect.onMove(ev.getX(), ev.getY());
                        break;
                    case MotionEvent.ACTION_UP:
                        effect.onUp();
                        if (pressedScale < 0.999f) {
                            v.animate().cancel();
                            v.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(180L).setInterpolator(MotionHelper.DECEL).start();
                        }
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        effect.onCancel();
                        if (pressedScale < 0.999f) {
                            v.animate().cancel();
                            v.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(150L).setInterpolator(MotionHelper.DECEL).start();
                        }
                        break;
                }
                return false;
            }
        });
        return effect;
    }

    public void setLightSurface(boolean lightSurface) {
        if (this.lightSurface != lightSurface) {
            this.lightSurface = lightSurface;
            if (intensity > 0.005f) {
                invalidateHost();
            }
        }
    }

    public void onDown(float x, float y) {
        glowX = x;
        glowY = y;
        animateTo(1f, PRESS_IN_MS);
    }

    public void onMove(float x, float y) {
        float dx = x - glowX;
        float dy = y - glowY;
        if ((dx * dx + dy * dy) < 0.25f) {
            return;
        }
        glowX = x;
        glowY = y;
        if (intensity > 0.005f) {
            invalidateHost();
        }
    }

    public void onUp() {
        animateTo(0f, RELEASE_OUT_MS);
    }

    public void onCancel() {
        animateTo(0f, CANCEL_OUT_MS);
    }

    public void cancelImmediate() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (intensity != 0f) {
            intensity = 0f;
            invalidateHost();
        }
    }

    public boolean isActive() {
        return intensity > 0.005f;
    }

    public void draw(Canvas canvas, RectF bounds, float cornerRadiusPx) {
        if (intensity <= 0.005f || bounds == null) return;
        float w = bounds.width();
        float h = bounds.height();
        if (w <= 1f || h <= 1f) return;

        ensureShaders(lightSurface);
        RadialGradient glowShader = lightSurface ? lightGlowShader : darkGlowShader;
        RadialGradient rimShader = lightSurface ? lightRimShader : darkRimShader;

        float cx = Math.max(bounds.left, Math.min(bounds.right, glowX));
        float cy = Math.max(bounds.top, Math.min(bounds.bottom, glowY));

        float baseDim = Math.max(w, h);
        float minInner = 28f * density;
        float maxInner = 180f * density;
        float minRim = 24f * density;
        float maxRim = 155f * density;
        float innerR = Math.max(minInner, Math.min(maxInner, baseDim * (0.48f + 0.14f * intensity)));
        float rimR = Math.max(minRim, Math.min(maxRim, baseDim * (0.42f + 0.10f * intensity)));

        glowMatrix.setScale(innerR, innerR);
        glowMatrix.postTranslate(cx, cy);
        glowShader.setLocalMatrix(glowMatrix);

        rimMatrix.setScale(rimR, rimR);
        rimMatrix.postTranslate(cx, cy);
        rimShader.setLocalMatrix(rimMatrix);

        int alpha255 = Math.max(0, Math.min(255, Math.round(intensity * 255f)));
        float strokePx = Math.max(1f, 1.5f * density);
        float halfStroke = strokePx * 0.5f;
        float r = cornerRadiusPx >= 0f ? Math.min(cornerRadiusPx, h * 0.5f) : Math.min(w, h) * 0.5f;

        glowPaint.setShader(glowShader);
        glowPaint.setAlpha(alpha255);
        rimPaint.setShader(rimShader);
        rimPaint.setStrokeWidth(strokePx);
        rimPaint.setAlpha(alpha255);

        canvas.drawRoundRect(bounds, r, r, glowPaint);

        rimRect.set(bounds);
        rimRect.inset(halfStroke, halfStroke);
        float rimCorner = Math.max(1f, r - halfStroke);
        canvas.drawRoundRect(rimRect, rimCorner, rimCorner, rimPaint);

        glowPaint.setShader(null);
        rimPaint.setShader(null);
    }

    private void ensureShaders(boolean light) {
        if (light) {
            int ink = Theme.TOUCH_LIGHT_INK & 0x00FFFFFF;
            if (lightGlowShader == null || builtLightInk != ink) {
                int[] glowCols = {0x20000000 | ink, 0x10000000 | ink, 0x04000000 | ink, ink};
                int[] rimCols = {0x3B000000 | ink, 0x1C000000 | ink, 0x07000000 | ink, ink};
                lightGlowShader = new RadialGradient(0f, 0f, 1f, glowCols, GLOW_STOPS, Shader.TileMode.CLAMP);
                lightRimShader = new RadialGradient(0f, 0f, 1f, rimCols, RIM_STOPS, Shader.TileMode.CLAMP);
                builtLightInk = ink;
            }
        } else {
            if (darkGlowShader == null) {
                darkGlowShader = new RadialGradient(0f, 0f, 1f, DARK_GLOW_COLORS, GLOW_STOPS, Shader.TileMode.CLAMP);
                darkRimShader = new RadialGradient(0f, 0f, 1f, DARK_RIM_COLORS, RIM_STOPS, Shader.TileMode.CLAMP);
            }
        }
    }

    private void animateTo(final float target, long durationMs) {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        final float start = intensity;
        if (Math.abs(target - start) < 0.005f) {
            intensity = target;
            invalidateHost();
            return;
        }
        animator = ValueAnimator.ofFloat(start, target);
        animator.setDuration(durationMs);
        animator.setInterpolator(MotionHelper.DECEL);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator va) {
                if (!host.isAttachedToWindow()) {
                    va.cancel();
                    return;
                }
                intensity = (Float) va.getAnimatedValue();
                invalidateHost();
            }
        });
        animator.start();
    }

    private void invalidateHost() {
        if (foregroundDrawable != null) {
            foregroundDrawable.invalidateSelf();
        } else {
            host.invalidate();
        }
    }

    private static final class HighlightDrawable extends Drawable {
        private final GlassTouchEffect effect;
        private final float cornerRadiusPx;
        private final RectF boundsF = new RectF();

        HighlightDrawable(GlassTouchEffect effect, float cornerRadiusPx) {
            this.effect = effect;
            this.cornerRadiusPx = cornerRadiusPx;
        }

        @Override
        public void draw(Canvas canvas) {
            if (!effect.isActive()) return;
            Rect b = getBounds();
            if (b.isEmpty()) return;
            boundsF.set(b);
            effect.draw(canvas, boundsF, cornerRadiusPx);
        }

        @Override
        public void setAlpha(int alpha) {
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
