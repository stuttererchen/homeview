package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

/**
 * Reusable zero-FBO Liquid Glass card Drawable for PowerVR GE8300:
 * - Draws translucent fill + 1dp vertical specular rim highlight via two drawRoundRect calls.
 * - Rebuilds rim LinearGradient shader ONLY when bounds change or on/off state flips.
 */
public final class GlassDrawable extends Drawable {
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF fillRect = new RectF();
    private final RectF rimRect = new RectF();

    private final float strokePx;
    private float cornerRadius;
    private boolean on;
    private int fillColor;

    private int shaderTop = Integer.MIN_VALUE;
    private int shaderBottom = Integer.MIN_VALUE;
    private boolean shaderOn = false;
    private LinearGradient rimShader;

    public GlassDrawable(Context ctx, boolean on, float cornerRadiusPx) {
        this(ctx, on, on ? Theme.CARD_ON_WHITE : Theme.CARD_OFF, cornerRadiusPx);
    }

    public GlassDrawable(Context ctx, boolean on, int fillColor, float cornerRadiusPx) {
        this.on = on;
        this.fillColor = fillColor;
        this.cornerRadius = cornerRadiusPx;
        this.strokePx = Math.max(1f, Theme.dpf(ctx, 1f));

        fillPaint.setStyle(Paint.Style.FILL);
        fillPaint.setColor(fillColor);

        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(strokePx);
    }

    public void setOn(boolean on) {
        if (this.on != on) {
            this.on = on;
            rebuildRimShader(getBounds());
            invalidateSelf();
        }
    }

    public void setFillColor(int color) {
        if (this.fillColor != color) {
            this.fillColor = color;
            fillPaint.setColor(color);
            invalidateSelf();
        }
    }

    public void setCornerRadius(float radiusPx) {
        if (Math.abs(this.cornerRadius - radiusPx) > 0.25f) {
            this.cornerRadius = radiusPx;
            invalidateSelf();
        }
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        fillRect.set(bounds);
        float inset = strokePx * 0.5f;
        rimRect.set(bounds.left + inset, bounds.top + inset, bounds.right - inset, bounds.bottom - inset);
        rebuildRimShader(bounds);
    }

    private void rebuildRimShader(Rect bounds) {
        if (bounds == null || bounds.isEmpty()) return;
        int top = bounds.top;
        int bot = bounds.bottom;
        if (rimShader != null && shaderTop == top && shaderBottom == bot && shaderOn == on) {
            return;
        }
        shaderTop = top;
        shaderBottom = bot;
        shaderOn = on;
        int cTop = on ? Theme.RIM_ON_TOP : Theme.RIM_OFF_TOP;
        int cBot = on ? Theme.RIM_ON_BOTTOM : Theme.RIM_OFF_BOTTOM;
        rimShader = new LinearGradient(0f, top, 0f, bot, cTop, cBot, Shader.TileMode.CLAMP);
        rimPaint.setShader(rimShader);
    }

    @Override
    public void draw(Canvas canvas) {
        if (fillRect.width() <= 0f || fillRect.height() <= 0f) return;
        float maxR = Math.min(fillRect.width(), fillRect.height()) * 0.5f;
        float r = Math.min(cornerRadius, maxR);
        canvas.drawRoundRect(fillRect, r, r, fillPaint);

        if (rimShader != null) {
            float inset = strokePx * 0.5f;
            float rr = Math.max(0f, r - inset);
            canvas.drawRoundRect(rimRect, rr, rr, rimPaint);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        fillPaint.setAlpha(alpha);
        rimPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        rimPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
