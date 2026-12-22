package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import io.github.stuttererchen.homeview.PanelProfile;

public final class MdiIcons {
    private static final Map<String, String> RAW_PATHS = new HashMap<>();
    private static final Map<String, Path> PARSED_PATHS = new HashMap<>();
    private static final Map<String, Bitmap> BITMAP_CACHE = new HashMap<>();
    private static final Set<String> COLOR_ICON_KEYS = new HashSet<>();
    private static final Map<String, Bitmap> COLOR_BITMAP_CACHE = new HashMap<>();
    private static final Map<String, Bitmap> COLOR_OFF_BITMAP_CACHE = new HashMap<>();
    private static final Map<String, String> ENTITY_ICON_OVERRIDES = new HashMap<>();
    private static final Map<String, String> ICON_ALIASES = new HashMap<>();
    private static boolean loaded = false;

    public static synchronized void applyProfileOverrides(PanelProfile profile) {
        ENTITY_ICON_OVERRIDES.clear();
        if (profile != null && profile.iconOverrides != null) {
            ENTITY_ICON_OVERRIDES.putAll(profile.iconOverrides);
        }
    }

    static {
        // Raw MDI -> HomeView icon aliases for popovers, overlays & generic fallbacks
        ICON_ALIASES.put("ceiling-light", "hp-ceiling-round");
        ICON_ALIASES.put("ceiling-light-multiple", "hp-downlight-multi");
        ICON_ALIASES.put("ceiling-light-outline", "hp-ceiling-rect");
        ICON_ALIASES.put("chandelier", "hp-pendant-triple");
        ICON_ALIASES.put("coach-lamp", "hp-sensor-light");
        ICON_ALIASES.put("lamp", "hp-bedside-lamp");
        ICON_ALIASES.put("led-strip-variant", "hp-led-strip");
        ICON_ALIASES.put("spotlight-beam", "hp-spotlight");
        ICON_ALIASES.put("track-light", "hp-spotlight-group");
        ICON_ALIASES.put("air-conditioner", "hp-ac-tower");
        ICON_ALIASES.put("sofa-outline", "sofa");
        ICON_ALIASES.put("bed-king-outline", "bed-king");
        ICON_ALIASES.put("bed-single-outline", "bed-king");
        ICON_ALIASES.put("television-ambient-light", "television");
        ICON_ALIASES.put("fan-chevron-up", "hp-range-hood");
        ICON_ALIASES.put("lightbulb-group", "hp-spotlight-group");
        ICON_ALIASES.put("lightbulb-off-outline", "lightbulb");
        ICON_ALIASES.put("thermostat", "thermometer");
        ICON_ALIASES.put("brightness-4", "brightness-6");
        ICON_ALIASES.put("volume-off", "volume-high");
    }

    public static String resolveForEntity(String entityId, String fallbackIcon) {
        if (entityId != null && !entityId.isEmpty()) {
            String custom = ENTITY_ICON_OVERRIDES.get(entityId);
            if (custom != null && !custom.isEmpty()) {
                return custom;
            }
        }
        return fallbackIcon;
    }

    public static synchronized void ensureLoaded(Context ctx) {
        if (loaded) return;
        loaded = true;
        try (InputStream in = ctx.getApplicationContext().getAssets().open("mdi_paths.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(16384);
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            JSONObject obj = new JSONObject(out.toString("UTF-8"));
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                RAW_PATHS.put(k, obj.optString(k, ""));
            }
        } catch (Exception ignored) {
        }
        try {
            String[] files = ctx.getApplicationContext().getAssets().list("icons");
            if (files != null) {
                for (String fn : files) {
                    if (fn.endsWith(".png")) {
                        COLOR_ICON_KEYS.add(fn.substring(0, fn.length() - 4));
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static String resolveColorKey(String iconName) {
        String norm = normalize(iconName);
        if (COLOR_ICON_KEYS.contains(norm)) return norm;
        String alias = ICON_ALIASES.get(norm);
        if (alias != null && COLOR_ICON_KEYS.contains(alias)) return alias;
        return null;
    }

    public static synchronized boolean hasColorIcon(Context ctx, String iconName) {
        ensureLoaded(ctx);
        return resolveColorKey(iconName) != null;
    }

    public static String normalize(String iconName) {
        if (iconName == null || iconName.isEmpty()) return "lightbulb";
        return iconName.startsWith("mdi:") ? iconName.substring(4) : iconName;
    }

    public static synchronized Path getPath(Context ctx, String iconName) {
        ensureLoaded(ctx);
        String key = normalize(iconName);
        Path p = PARSED_PATHS.get(key);
        if (p != null) return p;
        String d = RAW_PATHS.get(key);
        if (d == null || d.isEmpty()) {
            d = RAW_PATHS.get("circle-outline");
        }
        p = SvgPathParser.parse(d);
        PARSED_PATHS.put(key, p);
        return p;
    }

    /**
     * Pre-rasterizes the 24x24 MDI vector path once into a tiny GPU-friendly ALPHA_8 bitmap
     * so repeated draws become single textured quads with zero SW Path Mask uploads.
     */
    public static synchronized Bitmap getAlphaBitmap(Context ctx, String iconName, float sizePx) {
        int dim = Math.max(1, Math.round(sizePx));
        String norm = normalize(iconName);
        String cacheKey = norm + "@" + dim;
        Bitmap cached = BITMAP_CACHE.get(cacheKey);
        if (cached != null) return cached;

        Path src = getPath(ctx, norm);
        Bitmap bmp = Bitmap.createBitmap(dim, dim, Bitmap.Config.ALPHA_8);
        if (src != null) {
            Canvas c = new Canvas(bmp);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            Matrix m = new Matrix();
            float scale = dim / 24.0f;
            m.setScale(scale, scale);
            Path scaled = new Path();
            src.transform(m, scaled);
            c.drawPath(scaled, p);
        }
        BITMAP_CACHE.put(cacheKey, bmp);
        return bmp;
    }

    /**
     * Decodes a pre-rendered full-color ARGB_8888 capsule icon from assets/icons/<key>.png.
     */
    public static synchronized Bitmap getColorBitmap(Context ctx, String iconName, float sizePx) {
        ensureLoaded(ctx);
        String key = resolveColorKey(iconName);
        if (key == null) return null;
        int dim = Math.max(1, Math.round(sizePx));
        String cacheKey = key + "@" + dim;
        Bitmap cached = COLOR_BITMAP_CACHE.get(cacheKey);
        if (cached != null) return cached;

        try (InputStream in = ctx.getApplicationContext().getAssets().open("icons/" + key + ".png")) {
            Bitmap raw = BitmapFactory.decodeStream(in);
            if (raw == null) return null;
            Bitmap out;
            if (raw.getWidth() == dim && raw.getHeight() == dim) {
                out = raw;
            } else {
                out = Bitmap.createScaledBitmap(raw, dim, dim, true);
                raw.recycle();
            }
            COLOR_BITMAP_CACHE.put(cacheKey, out);
            return out;
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Returns a pre-baked desaturated + 52% alpha variant of the color icon for OFF states.
     */
    public static synchronized Bitmap getColorOffBitmap(Context ctx, String iconName, float sizePx) {
        ensureLoaded(ctx);
        String key = resolveColorKey(iconName);
        if (key == null) return null;
        int dim = Math.max(1, Math.round(sizePx));
        String cacheKey = key + "@" + dim;
        Bitmap cached = COLOR_OFF_BITMAP_CACHE.get(cacheKey);
        if (cached != null) return cached;

        Bitmap onBmp = getColorBitmap(ctx, key, sizePx);
        if (onBmp == null) return null;
        int w = onBmp.getWidth();
        int h = onBmp.getHeight();
        int[] px = new int[w * h];
        onBmp.getPixels(px, 0, w, 0, 0, w, h);
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            int a = (c >>> 24) & 0xFF;
            if (a == 0) continue;
            int r = (c >> 16) & 0xFF;
            int g = (c >> 8) & 0xFF;
            int b = c & 0xFF;
            float lum = 0.299f * r + 0.587f * g + 0.114f * b;
            int nr = clamp255(Math.round(lum * 0.74f + r * 0.18f + 168f * 0.08f));
            int ng = clamp255(Math.round(lum * 0.74f + g * 0.18f + 136f * 0.08f));
            int nb = clamp255(Math.round(lum * 0.74f + b * 0.18f + 104f * 0.08f));
            int na = clamp255(Math.round(a * 0.52f));
            px[i] = (na << 24) | (nr << 16) | (ng << 8) | nb;
        }
        Bitmap offBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        offBmp.setPixels(px, 0, w, 0, 0, w, h);
        COLOR_OFF_BITMAP_CACHE.put(cacheKey, offBmp);
        return offBmp;
    }

    private static int clamp255(int v) {
        return Math.max(0, Math.min(255, v));
    }

    public static void drawBitmapCentered(Canvas canvas, Bitmap bmp, float cx, float cy, Paint paint) {
        if (bmp == null) return;
        canvas.drawBitmap(bmp, cx - bmp.getWidth() * 0.5f, cy - bmp.getHeight() * 0.5f, paint);
    }

    public static void drawTransitionIcon(Canvas canvas, boolean isColorIcon,
                                          Bitmap onBmp, Bitmap offBmp,
                                          float cx, float cy, float t, Paint paint) {
        if (!isColorIcon || offBmp == null) {
            drawBitmapCentered(canvas, onBmp, cx, cy, paint);
            return;
        }
        int savedAlpha = paint.getAlpha();
        if (t <= 0.02f) {
            paint.setAlpha(255);
            drawBitmapCentered(canvas, offBmp, cx, cy, paint);
        } else if (t >= 0.98f) {
            paint.setAlpha(255);
            drawBitmapCentered(canvas, onBmp, cx, cy, paint);
        } else {
            paint.setAlpha(Math.round(255f * (1f - t)));
            drawBitmapCentered(canvas, offBmp, cx, cy, paint);
            paint.setAlpha(Math.round(255f * t));
            drawBitmapCentered(canvas, onBmp, cx, cy, paint);
        }
        paint.setAlpha(savedAlpha);
    }

    public static void drawAlphaBitmap(Canvas canvas, Bitmap bmp, float cx, float cy, Paint paint) {
        drawBitmapCentered(canvas, bmp, cx, cy, paint);
    }

    public static void drawIconBitmap(Canvas canvas, Context ctx, String iconName,
                                      float cx, float cy, float sizePx, Paint paint) {
        drawAlphaBitmap(canvas, getAlphaBitmap(ctx, iconName, sizePx), cx, cy, paint);
    }

    public static void drawIcon(Canvas canvas, Path iconPath24, float cx, float cy, float sizePx,
                                Paint paint, Matrix scratchMatrix, Path scratchPath) {
        if (iconPath24 == null) return;
        float scale = sizePx / 24.0f;
        scratchMatrix.reset();
        scratchMatrix.setScale(scale, scale);
        scratchMatrix.postTranslate(cx - sizePx * 0.5f, cy - sizePx * 0.5f);
        scratchPath.reset();
        iconPath24.transform(scratchMatrix, scratchPath);
        canvas.drawPath(scratchPath, paint);
    }

    public static final class IconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint colorPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final float iconSizePx;
        private String currentIcon;
        private boolean active = true;
        private boolean isColorMode = false;
        private Bitmap iconBitmap;

        public IconView(Context ctx, String mdiIcon, int sizeDp, int color) {
            super(ctx);
            paint.setColor(color);
            this.iconSizePx = Theme.dpf(ctx, sizeDp);
            this.currentIcon = mdiIcon;
            refreshBitmap();
        }

        private void refreshBitmap() {
            Context ctx = getContext();
            this.isColorMode = MdiIcons.hasColorIcon(ctx, currentIcon);
            if (this.isColorMode) {
                this.iconBitmap = active
                        ? MdiIcons.getColorBitmap(ctx, currentIcon, iconSizePx)
                        : MdiIcons.getColorOffBitmap(ctx, currentIcon, iconSizePx);
            } else {
                this.iconBitmap = MdiIcons.getAlphaBitmap(ctx, currentIcon, iconSizePx);
            }
        }

        public boolean isColorMode() {
            return isColorMode;
        }

        public void setActive(boolean active) {
            if (this.active == active) return;
            this.active = active;
            if (isColorMode) {
                refreshBitmap();
                invalidate();
            }
        }

        public void setIcon(String mdiIcon) {
            String nextNorm = normalize(mdiIcon);
            if (nextNorm.equals(normalize(currentIcon))) return;
            this.currentIcon = mdiIcon;
            refreshBitmap();
            invalidate();
        }

        public void setColor(int color) {
            if (isColorMode) return;
            if (paint.getColor() != color) {
                paint.setColor(color);
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            MdiIcons.drawBitmapCentered(
                    canvas, iconBitmap, getWidth() * 0.5f, getHeight() * 0.5f,
                    isColorMode ? colorPaint : paint);
        }
    }
}
