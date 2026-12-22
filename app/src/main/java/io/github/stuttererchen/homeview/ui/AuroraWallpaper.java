package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.util.DisplayMetrics;

/**
 * Generates and caches half-resolution dithered editorial matte wallpaper bitmaps
 * matching StandBy across all palettes and day/night modes.
 */
public final class AuroraWallpaper {
    private static Bitmap cachedDayBitmap;
    private static Bitmap cachedNightBitmap;
    private static int cachedDayPalette = -1;
    private static int cachedNightPalette = -1;

    private AuroraWallpaper() {}

    public static Bitmap get(Context ctx) {
        return getForMode(ctx, Theme.isNight());
    }

    public static Bitmap getDayBitmap(Context ctx) {
        return getForMode(ctx, false);
    }

    private static Bitmap getForMode(Context ctx, boolean night) {
        int pal = Theme.getPalette();
        Bitmap existing = night ? cachedNightBitmap : cachedDayBitmap;
        int cachedPal = night ? cachedNightPalette : cachedDayPalette;
        if (existing != null && !existing.isRecycled() && cachedPal == pal) {
            return existing;
        }
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        int w = Math.max(360, dm.widthPixels / 2);
        int h = Math.max(180, dm.heightPixels / 2);

        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);

        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        int[] cols = Theme.wallpaperColors(pal, night);
        p.setShader(new LinearGradient(0f, 0f, 0f, h, cols[0], cols[1], Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, w, h, p);
        p.setShader(null);
        if (!night) {
            drawBlob(c, p, 0.14f * w, 0.12f * h, 0.58f * w, cols[2], cols[3]);
        } else {
            drawBlob(c, p, 0.18f * w, 0.16f * h, 0.52f * w, cols[2], cols[3]);
        }

        // One-shot +/-2 dithering noise prevents 8-bit gradient banding on A133 display
        int len = w * h;
        int[] px = new int[len];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        int seed = 0x5A17C391;
        for (int i = 0; i < len; i++) {
            seed ^= seed << 13;
            seed ^= seed >>> 17;
            seed ^= seed << 5;
            int d = (seed & 3) - 2; // [-2..+1]
            int col = px[i];
            int r = clamp(((col >>> 16) & 0xFF) + d);
            int g = clamp(((col >>> 8) & 0xFF) + d);
            int b = clamp((col & 0xFF) + d);
            px[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        bmp.setPixels(px, 0, w, 0, 0, w, h);

        if (night) {
            cachedNightBitmap = bmp;
            cachedNightPalette = pal;
        } else {
            cachedDayBitmap = bmp;
            cachedDayPalette = pal;
        }
        return bmp;
    }

    public static BitmapDrawable createDrawable(Context ctx, Resources res) {
        BitmapDrawable d = new BitmapDrawable(res, get(ctx));
        d.setFilterBitmap(true);
        d.setDither(true);
        return d;
    }

    private static void drawBlob(Canvas c, Paint p, float cx, float cy, float radius, int centerColor, int edgeColor) {
        p.setShader(new RadialGradient(cx, cy, Math.max(1f, radius), centerColor, edgeColor, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, radius, p);
    }

    private static int clamp(int v) {
        return v < 0 ? 0 : (v > 255 ? 255 : v);
    }
}
