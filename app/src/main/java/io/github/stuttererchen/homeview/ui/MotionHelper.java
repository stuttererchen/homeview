package io.github.stuttererchen.homeview.ui;

import android.animation.ValueAnimator;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;

/**
 * GPU-lightweight Apple HomeView motion helpers (no offscreen FBO layers;
 * purely ViewPropertyAnimator / GradientDrawable color + value interpolators).
 */
public final class MotionHelper {
    public static final Interpolator APPLE_EASE = new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f);
    public static final Interpolator DECEL = APPLE_EASE;
    public static final Interpolator OVERSHOOT = new OvershootInterpolator(1.25f);

    private MotionHelper() {}

    public static GlassTouchEffect attachGlassPress(View target, float cornerRadiusPx, float pressedScale) {
        if (target == null) return null;
        return GlassTouchEffect.attachToView(target, cornerRadiusPx, pressedScale);
    }

    public static void attachPressBounce(View target, final float pressedScale) {
        attachGlassPress(target, -1f, pressedScale);
    }

    public static void popView(final View target, float peakScale) {
        if (target == null) return;
        target.animate().cancel();
        target.animate().scaleX(peakScale).scaleY(peakScale)
                .setDuration(60L).setInterpolator(DECEL)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        target.animate().scaleX(1f).scaleY(1f)
                                .setDuration(160L).setInterpolator(OVERSHOOT).start();
                    }
                }).start();
    }

    public static int lerpArgb(int c0, int c1, float t) {
        if (t <= 0f) return c0;
        if (t >= 1f) return c1;
        int a0 = (c0 >>> 24) & 0xFF, r0 = (c0 >>> 16) & 0xFF, g0 = (c0 >>> 8) & 0xFF, b0 = c0 & 0xFF;
        int a1 = (c1 >>> 24) & 0xFF, r1 = (c1 >>> 16) & 0xFF, g1 = (c1 >>> 8) & 0xFF, b1 = c1 & 0xFF;
        int a = Math.round(a0 + (a1 - a0) * t);
        int r = Math.round(r0 + (r1 - r0) * t);
        int g = Math.round(g0 + (g1 - g0) * t);
        int b = Math.round(b0 + (b1 - b0) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public static final class ColorTransition {
        private ValueAnimator animator;

        public void animate(final GradientDrawable bg, final int fromBg, final int toBg,
                            final GradientDrawable circle, final int fromCircle, final int toCircle,
                            long durationMs) {
            cancel();
            if (fromBg == toBg && fromCircle == toCircle) {
                if (bg != null) bg.setColor(toBg);
                if (circle != null) circle.setColor(toCircle);
                return;
            }
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(durationMs);
            animator.setInterpolator(DECEL);
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator va) {
                    float f = va.getAnimatedFraction();
                    if (bg != null) {
                        bg.setColor(lerpArgb(fromBg, toBg, f));
                    }
                    if (circle != null) {
                        circle.setColor(lerpArgb(fromCircle, toCircle, f));
                    }
                }
            });
            animator.start();
        }

        public void animate(final GlassDrawable bg, final int fromBg, final int toBg,
                            final GradientDrawable circle, final int fromCircle, final int toCircle,
                            long durationMs) {
            cancel();
            if (fromBg == toBg && fromCircle == toCircle) {
                if (bg != null) bg.setFillColor(toBg);
                if (circle != null) circle.setColor(toCircle);
                return;
            }
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(durationMs);
            animator.setInterpolator(DECEL);
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator va) {
                    float f = va.getAnimatedFraction();
                    if (bg != null) {
                        bg.setFillColor(lerpArgb(fromBg, toBg, f));
                    }
                    if (circle != null) {
                        circle.setColor(lerpArgb(fromCircle, toCircle, f));
                    }
                }
            });
            animator.start();
        }

        public void cancel() {
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
        }
    }

    public interface FloatConsumer {
        void onValue(float val);
    }

    public static ValueAnimator animateFloat(ValueAnimator prev, float from, float to,
                                             long durationMs, final FloatConsumer consumer) {
        if (prev != null) prev.cancel();
        if (Math.abs(from - to) < 0.002f) {
            consumer.onValue(to);
            return null;
        }
        ValueAnimator va = ValueAnimator.ofFloat(from, to);
        va.setDuration(durationMs);
        va.setInterpolator(APPLE_EASE);
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator anim) {
                consumer.onValue((Float) anim.getAnimatedValue());
            }
        });
        va.start();
        return va;
    }

    public static ValueAnimator animatePop(ValueAnimator prev, final FloatConsumer consumer) {
        if (prev != null) prev.cancel();
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(210L);
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator anim) {
                float t = anim.getAnimatedFraction();
                float s = (t < 0.36f)
                        ? (1.0f + 0.12f * (t / 0.36f))
                        : (1.12f - 0.12f * ((t - 0.36f) / 0.64f));
                consumer.onValue(s);
            }
        });
        va.start();
        return va;
    }
}
