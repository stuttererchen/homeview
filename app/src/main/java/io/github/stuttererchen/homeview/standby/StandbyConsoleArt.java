package io.github.stuttererchen.homeview.standby;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

import io.github.stuttererchen.homeview.ui.Theme;

/**
 * Minimalist editorial industrial-design vector artwork & cached bitmaps
 * for StandBy HDMI console Live Activities:
 * - HDMI 1 -> Nintendo Switch
 * - HDMI 2 -> Apple TV
 * - HDMI 3 -> Xbox Series X
 *
 * Pre-renders crisp bitmaps once per (device, size, night) key so StandbyView.onDraw()
 * performs zero allocations, zero BlurMaskFilter/ShadowLayer, and keeps Layers Total == 0.00 KB.
 */
public final class StandbyConsoleArt {
    private final Map<String, Bitmap> heroCache = new HashMap<>();

    public static int accentColor(int hdmiDevice, boolean isNight) {
        if (hdmiDevice == StandbyModel.HDMI_DEVICE_SWITCH) {
            return isNight ? 0xFFDF7E6C : 0xFFC44B3E;
        }
        if (hdmiDevice == StandbyModel.HDMI_DEVICE_APPLE_TV) {
            return isNight ? Theme.TEXT_PRIMARY : 0xFF4A3529;
        }
        if (hdmiDevice == StandbyModel.HDMI_DEVICE_XBOX) {
            return isNight ? 0xFF7BB37A : 0xFF3F7A47;
        }
        if (hdmiDevice == StandbyModel.HDMI_DEVICE_TV) {
            return isNight ? 0xFFE08C52 : 0xFFC86428;
        }
        return isNight ? Theme.BADGE_LIGHT : Theme.BADGE_MEDIA;
    }

    public static Bitmap createSmallIconBitmap(String key, int dim) {
        if (key == null || dim <= 0) return null;
        Bitmap argb = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(argb);
        float s = dim / 24f;

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xFFFFFFFF);

        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(0xFFFFFFFF);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);

        Paint cut = new Paint(Paint.ANTI_ALIAS_FLAG);
        cut.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));

        if ("hp-switch".equals(key)) {
            // Iconic Nintendo Switch 2 emblem: compact twin Joy-Con + bold geometric '2'
            Path left = new Path();
            addSingleSideRoundRect(left, 1.8f * s, 4.4f * s, 6.7f * s, 19.6f * s, 2.8f * s, true);
            c.drawPath(left, fill);
            c.drawCircle(4.3f * s, 8.8f * s, 1.05f * s, cut);

            stroke.setStrokeWidth(1.65f * s);
            Path right = new Path();
            addSingleSideRoundRect(right, 8.3f * s, 5.2f * s, 12.6f * s, 18.8f * s, 2.3f * s, false);
            c.drawPath(right, stroke);
            c.drawCircle(10.45f * s, 14.3f * s, 1.05f * s, fill);

            // Bold geometric '2' on the right
            stroke.setStrokeWidth(2.15f * s);
            Path num2 = new Path();
            num2.moveTo(15.2f * s, 7.6f * s);
            num2.cubicTo(15.6f * s, 4.6f * s, 21.2f * s, 4.6f * s, 21.1f * s, 8.8f * s);
            num2.cubicTo(21.0f * s, 12.0f * s, 15.1f * s, 14.6f * s, 15.1f * s, 18.6f * s);
            num2.lineTo(21.4f * s, 18.6f * s);
            c.drawPath(num2, stroke);
        } else if ("hp-apple-tv".equals(key)) {
            // Rounded Apple TV box silhouette with crisp negative-space "tv" glyph
            RectF box = new RectF(2.4f * s, 3.2f * s, 21.6f * s, 20.8f * s);
            c.drawRoundRect(box, 5.2f * s, 5.2f * s, fill);

            // Cut out bold "tv" inside the box
            cut.setStyle(Paint.Style.STROKE);
            cut.setStrokeCap(Paint.Cap.ROUND);
            cut.setStrokeJoin(Paint.Join.ROUND);
            cut.setStrokeWidth(2.15f * s);
            // 't'
            c.drawLine(8.0f * s, 7.8f * s, 8.0f * s, 14.8f * s, cut);
            Path tHook = new Path();
            tHook.moveTo(8.0f * s, 14.5f * s);
            tHook.quadTo(8.0f * s, 16.3f * s, 9.8f * s, 16.2f * s);
            tHook.lineTo(10.8f * s, 16.1f * s);
            c.drawPath(tHook, cut);
            c.drawLine(6.1f * s, 10.3f * s, 10.2f * s, 10.3f * s, cut);
            // 'v'
            Path vPath = new Path();
            vPath.moveTo(12.3f * s, 10.3f * s);
            vPath.lineTo(14.7f * s, 16.0f * s);
            vPath.lineTo(17.1f * s, 10.3f * s);
            c.drawPath(vPath, cut);
        } else if ("hp-xbox".equals(key)) {
            // Iconic Xbox sphere with negative-space crossing diagonal X arcs
            c.drawCircle(12f * s, 12f * s, 9.5f * s, fill);

            cut.setStyle(Paint.Style.STROKE);
            cut.setStrokeCap(Paint.Cap.ROUND);
            cut.setStrokeWidth(2.4f * s);
            Path arc1 = new Path();
            arc1.moveTo(5.6f * s, 6.2f * s);
            arc1.quadTo(12.0f * s, 11.4f * s, 18.2f * s, 18.4f * s);
            c.drawPath(arc1, cut);

            Path arc2 = new Path();
            arc2.moveTo(18.4f * s, 6.2f * s);
            arc2.quadTo(12.0f * s, 11.4f * s, 5.8f * s, 18.4f * s);
            c.drawPath(arc2, cut);
        } else if ("hp-xiaomi-tv".equals(key)) {
            // Sleek ultra-thin widescreen Xiaomi TV silhouette + center HyperOS mi mark + twin feet
            RectF screen = new RectF(2.0f * s, 4.2f * s, 22.0f * s, 17.2f * s);
            c.drawRoundRect(screen, 2.0f * s, 2.0f * s, fill);

            // Cut out inner screen opening leaving a crisp frameless TV bezel, then draw a small mi squircle inside
            RectF inner = new RectF(3.7f * s, 5.9f * s, 20.3f * s, 15.5f * s);
            c.drawRoundRect(inner, 0.9f * s, 0.9f * s, cut);

            // Small Xiaomi 'mi' squircle emblem in center of screen
            RectF badge = new RectF(9.1f * s, 8.2f * s, 14.9f * s, 13.2f * s);
            c.drawRoundRect(badge, 1.5f * s, 1.5f * s, fill);

            // Twin angled metal feet
            stroke.setStrokeWidth(1.9f * s);
            c.drawLine(7.4f * s, 17.1f * s, 5.9f * s, 19.9f * s, stroke);
            c.drawLine(16.6f * s, 17.1f * s, 18.1f * s, 19.9f * s, stroke);
        } else {
            argb.recycle();
            return null;
        }

        Bitmap alpha = argb.extractAlpha();
        argb.recycle();
        return alpha;
    }

    public static String hdmiHeroAssetKey(int hdmiDevice) {
        if (hdmiDevice == StandbyModel.HDMI_DEVICE_SWITCH) return "hero-switch2";
        if (hdmiDevice == StandbyModel.HDMI_DEVICE_APPLE_TV) return "hero-apple-tv";
        if (hdmiDevice == StandbyModel.HDMI_DEVICE_XBOX) return "hero-xbox";
        if (hdmiDevice == StandbyModel.HDMI_DEVICE_TV) return "hero-xiaomi-tv";
        return null;
    }

    public Bitmap getAssetHeroBitmap(Context ctx, String assetKey, int maxW, int maxH) {
        if (ctx == null || assetKey == null || assetKey.isEmpty() || maxW <= 0 || maxH <= 0) {
            return null;
        }
        String cacheKey = "asset:" + assetKey + "@" + maxW + "x" + maxH;
        Bitmap cached = heroCache.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        try (InputStream in = ctx.getApplicationContext().getAssets().open("standby_art/" + assetKey + ".png")) {
            Bitmap raw = BitmapFactory.decodeStream(in);
            if (raw == null) return null;
            float scale = Math.min(maxW / (float) raw.getWidth(), maxH / (float) raw.getHeight());
            int tw = Math.max(1, Math.round(raw.getWidth() * scale));
            int th = Math.max(1, Math.round(raw.getHeight() * scale));
            Bitmap fitted = (tw == raw.getWidth() && th == raw.getHeight())
                    ? raw
                    : Bitmap.createScaledBitmap(raw, tw, th, true);
            if (fitted != raw) {
                raw.recycle();
            }
            heroCache.put(cacheKey, fitted);
            return fitted;
        } catch (Exception ignored) {
            return null;
        }
    }

    public Bitmap getHeroBitmap(Context ctx, int hdmiDevice, int widthPx, int heightPx, boolean isNight) {
        String assetKey = hdmiHeroAssetKey(hdmiDevice);
        if (assetKey != null && ctx != null) {
            Bitmap assetBmp = getAssetHeroBitmap(ctx, assetKey, widthPx, heightPx);
            if (assetBmp != null) return assetBmp;
        }
        return getHeroBitmap(hdmiDevice, widthPx, heightPx, isNight);
    }

    public Bitmap getHeroBitmap(int hdmiDevice, int widthPx, int heightPx, boolean isNight) {
        if (hdmiDevice == StandbyModel.HDMI_DEVICE_NONE || widthPx <= 0 || heightPx <= 0) {
            return null;
        }
        String cacheKey = hdmiDevice + "@" + widthPx + "x" + heightPx + ":" + Theme.getPalette() + ":" + (isNight ? "N" : "D");
        Bitmap cached = heroCache.get(cacheKey);
        if (cached != null && !cached.isRecycled()) {
            return cached;
        }
        Bitmap bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        if (hdmiDevice == StandbyModel.HDMI_DEVICE_SWITCH) {
            drawHeroSwitch(c, widthPx, heightPx, isNight);
        } else if (hdmiDevice == StandbyModel.HDMI_DEVICE_APPLE_TV) {
            drawHeroAppleTv(c, widthPx, heightPx, isNight);
        } else if (hdmiDevice == StandbyModel.HDMI_DEVICE_XBOX) {
            drawHeroXboxSeriesX(c, widthPx, heightPx, isNight);
        } else if (hdmiDevice == StandbyModel.HDMI_DEVICE_TV) {
            drawHeroXiaomiTv(c, widthPx, heightPx, isNight);
        }
        heroCache.put(cacheKey, bmp);
        return bmp;
    }

    public void clearCache() {
        heroCache.clear();
    }

    public void recycleAll() {
        for (Bitmap b : heroCache.values()) {
            if (b != null && !b.isRecycled()) {
                b.recycle();
            }
        }
        heroCache.clear();
    }

    private static void addSingleSideRoundRect(Path dst, float l, float t, float r, float b,
                                               float rad, boolean roundLeft) {
        dst.reset();
        float[] radii = roundLeft
                ? new float[]{rad, rad, 1.5f, 1.5f, 1.5f, 1.5f, rad, rad}
                : new float[]{1.5f, 1.5f, rad, rad, rad, rad, 1.5f, 1.5f};
        dst.addRoundRect(l, t, r, b, radii, Path.Direction.CW);
    }

    // ==================== 1. Nintendo Switch 2 (NS2) ====================

    private static void drawHeroSwitch(Canvas c, float w, float h, boolean isNight) {
        float unit = Math.min(w / 2.28f, h / 1.12f);
        float totalW = unit * 2.22f;
        float bodyH = unit * 0.96f;
        float l = (w - totalW) * 0.5f;
        float t = (h - bodyH) * 0.48f;
        float r = l + totalW;
        float b = t + bodyH;

        float joyW = totalW * 0.158f;
        float seamW = Math.max(1.8f, totalW * 0.015f);
        float capR = joyW * 0.90f;
        float tabL = l + joyW + seamW;
        float tabR = r - joyW - seamW;

        int ns2Cyan = isNight ? 0xFF458CA1 : 0xFF52A5BD;
        int ns2Coral = isNight ? 0xFFB85046 : 0xFFD95D50;

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);

        // Ground contact shadow
        fill.setColor(isNight ? 0x3A000000 : 0x1C421E0C);
        c.drawOval(l + totalW * 0.04f, b - bodyH * 0.02f, r - totalW * 0.04f, b + bodyH * 0.09f, fill);

        // Shoulder trigger peeks at top left & right
        int trigCol = isNight ? 0xFF140D09 : 0xFF281B14;
        fill.setColor(trigCol);
        c.drawRoundRect(l + joyW * 0.25f, t - bodyH * 0.032f, l + joyW * 0.88f, t + bodyH * 0.08f, capR * 0.35f, capR * 0.35f, fill);
        c.drawRoundRect(r - joyW * 0.88f, t - bodyH * 0.032f, r - joyW * 0.25f, t + bodyH * 0.08f, capR * 0.35f, capR * 0.35f, fill);

        // Signature Switch 2 magnetic inner seam color accents
        fill.setColor(ns2Cyan);
        c.drawRect(l + joyW * 0.72f, t + bodyH * 0.05f, tabL + seamW * 0.35f, b - bodyH * 0.05f, fill);
        fill.setColor(ns2Coral);
        c.drawRect(tabR - seamW * 0.35f, t + bodyH * 0.05f, r - joyW * 0.72f, b - bodyH * 0.05f, fill);

        // Matte Charcoal-Black Joy-Con 2 bodies
        int nightTintRgb = Theme.TEXT_PRIMARY & 0x00FFFFFF;
        int joyTop = isNight ? 0xFF3A281F : 0xFF3A2920;
        int joyBot = isNight ? 0xFF281B14 : 0xFF261A14;
        Path leftPath = new Path();
        addSingleSideRoundRect(leftPath, l, t, l + joyW, b, capR, true);
        fill.setShader(new LinearGradient(0f, t, 0f, b, joyTop, joyBot, Shader.TileMode.CLAMP));
        c.drawPath(leftPath, fill);

        Path rightPath = new Path();
        addSingleSideRoundRect(rightPath, r - joyW, t, r, b, capR, false);
        c.drawPath(rightPath, fill);
        fill.setShader(null);

        // Crisp hairline bevel stroke on matte charcoal Joy-Con 2s
        stroke.setStrokeWidth(Math.max(1f, unit * 0.012f));
        stroke.setColor(isNight ? (0x26000000 | nightTintRgb) : 0x24FFF6EC);
        c.drawPath(leftPath, stroke);
        c.drawPath(rightPath, stroke);

        // Slim-bezel larger Switch 2 main console body
        int bezelTop = isNight ? 0xFF211610 : 0xFF33231B;
        int bezelBot = isNight ? 0xFF160E0A : 0xFF231711;
        fill.setShader(new LinearGradient(0f, t, 0f, b, bezelTop, bezelBot, Shader.TileMode.CLAMP));
        c.drawRoundRect(tabL, t, tabR, b, unit * 0.036f, unit * 0.036f, fill);
        fill.setShader(null);

        // Larger edge-to-edge recessed LCD screen (NS2 slim bezel)
        float scrPadX = (tabR - tabL) * 0.044f;
        float scrPadY = bodyH * 0.072f;
        RectF scr = new RectF(tabL + scrPadX, t + scrPadY, tabR - scrPadX, b - scrPadY);
        fill.setColor(isNight ? 0xFF120B08 : 0xFF1C120D);
        c.drawRoundRect(scr, unit * 0.022f, unit * 0.022f, fill);

        // Subtle diagonal glass reflection on Switch 2 screen
        Path sheen = new Path();
        sheen.moveTo(scr.left, scr.top);
        sheen.lineTo(scr.left + scr.width() * 0.56f, scr.top);
        sheen.lineTo(scr.left + scr.width() * 0.24f, scr.bottom);
        sheen.lineTo(scr.left, scr.bottom);
        sheen.close();
        c.save();
        Path clip = new Path();
        clip.addRoundRect(scr, unit * 0.022f, unit * 0.022f, Path.Direction.CW);
        c.clipPath(clip);
        fill.setColor(isNight ? (0x10000000 | nightTintRgb) : 0x16FFF6EC);
        c.drawPath(sheen, fill);
        c.restore();

        // Subtle mini Switch 2 emblem watermark centered on screen
        float logoDim = Math.max(11f, scr.height() * 0.34f);
        Bitmap miniLogo = createSmallIconBitmap("hp-switch", Math.round(logoDim));
        if (miniLogo != null) {
            Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            lp.setColor(isNight ? (0x48000000 | nightTintRgb) : 0x42EFE5DC);
            c.drawBitmap(miniLogo, scr.centerX() - miniLogo.getWidth() * 0.5f,
                    scr.centerY() - miniLogo.getHeight() * 0.5f, lp);
            miniLogo.recycle();
        }

        // Joy-Con 2 physical controls + signature Cyan / Coral analog stick collar rings
        int btnDark = isNight ? 0xFF110A07 : 0xFF1D120D;
        int capHi = isNight ? (0x30000000 | nightTintRgb) : 0x26FFF6EC;
        float stickR = joyW * 0.23f;
        float joyLcx = l + joyW * 0.50f;
        float joyRcx = r - joyW * 0.50f;

        // '-' button on Left Joy-Con 2
        fill.setColor(btnDark);
        c.drawRoundRect(l + joyW * 0.62f, t + bodyH * 0.115f, l + joyW * 0.84f, t + bodyH * 0.152f,
                unit * 0.01f, unit * 0.01f, fill);

        // Left Analog Stick with NS2 Cyan collar ring
        drawSwitch2Stick(c, joyLcx, t + bodyH * 0.31f, stickR, ns2Cyan, btnDark, capHi, fill, stroke);

        // Left 4 Directional buttons (diamond)
        float dPadCy = t + bodyH * 0.60f;
        float dOff = joyW * 0.21f;
        float dRad = joyW * 0.086f;
        fill.setColor(btnDark);
        c.drawCircle(joyLcx, dPadCy - dOff, dRad, fill);
        c.drawCircle(joyLcx, dPadCy + dOff, dRad, fill);
        c.drawCircle(joyLcx - dOff, dPadCy, dRad, fill);
        c.drawCircle(joyLcx + dOff, dPadCy, dRad, fill);

        // Capture square button
        float capSz = joyW * 0.14f;
        c.drawRoundRect(joyLcx + joyW * 0.10f, t + bodyH * 0.79f,
                joyLcx + joyW * 0.10f + capSz, t + bodyH * 0.79f + capSz,
                unit * 0.01f, unit * 0.01f, fill);

        // '+' button on Right Joy-Con 2
        float plusCx = r - joyW * 0.72f;
        float plusCy = t + bodyH * 0.133f;
        float pArm = joyW * 0.10f;
        float pThick = joyW * 0.042f;
        c.drawRect(plusCx - pArm, plusCy - pThick, plusCx + pArm, plusCy + pThick, fill);
        c.drawRect(plusCx - pThick, plusCy - pArm, plusCx + pThick, plusCy + pArm, fill);

        // Right ABXY buttons (upper diamond)
        float abCy = t + bodyH * 0.31f;
        fill.setColor(btnDark);
        c.drawCircle(joyRcx, abCy - dOff, dRad, fill);
        c.drawCircle(joyRcx, abCy + dOff, dRad, fill);
        c.drawCircle(joyRcx - dOff, abCy, dRad, fill);
        c.drawCircle(joyRcx + dOff, abCy, dRad, fill);

        // Right Analog Stick with NS2 Coral-Red collar ring
        drawSwitch2Stick(c, joyRcx, t + bodyH * 0.58f, stickR, ns2Coral, btnDark, capHi, fill, stroke);

        // Home circle button & signature Switch 2 'C' square button below it
        float homeX = joyRcx - joyW * 0.16f;
        float homeY = t + bodyH * 0.77f;
        fill.setColor(btnDark);
        c.drawCircle(homeX, homeY, joyW * 0.082f, fill);
        stroke.setStrokeWidth(Math.max(1f, unit * 0.012f));
        stroke.setColor(isNight ? (0x45000000 | nightTintRgb) : 0x4DFFF6EC);
        c.drawCircle(homeX, homeY, joyW * 0.052f, stroke);

        float cBtnSz = joyW * 0.13f;
        float cBtnL = homeX - cBtnSz * 0.5f;
        float cBtnT = t + bodyH * 0.845f;
        fill.setColor(btnDark);
        c.drawRoundRect(cBtnL, cBtnT, cBtnL + cBtnSz, cBtnT + cBtnSz, unit * 0.012f, unit * 0.012f, fill);
        stroke.setColor(ns2Coral);
        c.drawRoundRect(cBtnL, cBtnT, cBtnL + cBtnSz, cBtnT + cBtnSz, unit * 0.012f, unit * 0.012f, stroke);
    }

    private static void drawSwitch2Stick(Canvas c, float cx, float cy, float r,
                                         int collarCol, int bodyCol, int ringCol, Paint fill, Paint stroke) {
        // Signature colored shaft collar peeking around the thumbstick base
        fill.setColor(collarCol);
        c.drawCircle(cx, cy, r * 1.15f, fill);
        fill.setColor(bodyCol);
        c.drawCircle(cx, cy, r * 0.94f, fill);
        stroke.setStrokeWidth(Math.max(1f, r * 0.14f));
        stroke.setColor(ringCol);
        c.drawCircle(cx, cy, r * 0.62f, stroke);
    }

    // ==================== 2. Apple TV 4K + Siri Remote ====================

    private static void drawHeroAppleTv(Canvas c, float w, float h, boolean isNight) {
        float boxSz = Math.min(w * 0.58f, h * 0.78f);
        float remW = boxSz * 0.27f;
        float remH = boxSz * 0.96f;
        float gap = boxSz * 0.12f;
        float groupW = boxSz + gap + remW;

        float boxL = (w - groupW) * 0.5f;
        float boxT = (h - boxSz) * 0.48f;
        float boxR = boxL + boxSz;
        float boxB = boxT + boxSz;
        float boxCorner = boxSz * 0.24f;

        float remL = boxR + gap;
        float remT = boxT + (boxSz - remH) * 0.5f;
        float remR = remL + remW;
        float remB = remT + remH;

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);

        // Contact shadows
        fill.setColor(isNight ? 0x3A000000 : 0x1D421E0C);
        c.drawOval(boxL + boxSz * 0.08f, boxB - boxSz * 0.03f, boxR - boxSz * 0.08f, boxB + boxSz * 0.09f, fill);
        c.drawOval(remL + remW * 0.05f, remB - remW * 0.12f, remR - remW * 0.05f, remB + remW * 0.25f, fill);

        int nightTintRgb = Theme.TEXT_PRIMARY & 0x00FFFFFF;
        // Apple TV 4K Squircle Box
        int boxTopCol = isNight ? 0xFF3A281F : 0xFF3E2D24;
        int boxBotCol = isNight ? 0xFF261A13 : 0xFF231812;
        fill.setAlpha(255);
        fill.setShader(new LinearGradient(boxL, boxT, boxR, boxB, boxTopCol, boxBotCol, Shader.TileMode.CLAMP));
        c.drawRoundRect(boxL, boxT, boxR, boxB, boxCorner, boxCorner, fill);
        fill.setShader(null);

        // Subtle beveled edge
        stroke.setStrokeWidth(Math.max(1f, boxSz * 0.018f));
        stroke.setColor(isNight ? (0x33000000 | nightTintRgb) : 0x2EFFF6EC);
        c.drawRoundRect(boxL, boxT, boxR, boxB, boxCorner, boxCorner, stroke);

        // Glossy top-left sheen highlight arc
        RectF innerBox = new RectF(boxL + boxSz * 0.06f, boxT + boxSz * 0.06f,
                boxR - boxSz * 0.06f, boxB - boxSz * 0.06f);
        stroke.setStrokeWidth(Math.max(1f, boxSz * 0.012f));
        stroke.setColor(isNight ? (0x18000000 | nightTintRgb) : 0x22FFF6EC);
        c.drawRoundRect(innerBox, boxCorner * 0.86f, boxCorner * 0.86f, stroke);

        // Center crisp vector Apple silhouette + "tv" glyph
        int markCol = isNight ? 0xFFE3C29F : 0xFFF2E7DC;
        drawVectorAppleTvLogo(c, boxL + boxSz * 0.5f, boxT + boxSz * 0.5f, boxSz * 0.44f, markCol);

        // Tiny warm status LED dot near bottom-right corner
        fill.setColor(isNight ? 0xCCDFAB73 : 0xE6FFF4E6);
        c.drawCircle(boxR - boxCorner * 0.52f, boxB - boxCorner * 0.46f, Math.max(1.5f, boxSz * 0.021f), fill);

        // Siri Remote (brushed warm aluminum capsule)
        int remTopCol = isNight ? 0xFF564033 : 0xFFD9C8B6;
        int remBotCol = isNight ? 0xFF3E2D23 : 0xFFB8A38F;
        float remRadius = remW * 0.28f;
        fill.setAlpha(255);
        fill.setShader(new LinearGradient(remL, remT, remR, remB, remTopCol, remBotCol, Shader.TileMode.CLAMP));
        c.drawRoundRect(remL, remT, remR, remB, remRadius, remRadius, fill);
        fill.setShader(null);

        stroke.setStrokeWidth(Math.max(1f, remW * 0.045f));
        stroke.setColor(isNight ? (0x36000000 | nightTintRgb) : 0x33421E0C);
        c.drawRoundRect(remL, remT, remR, remB, remRadius, remRadius, stroke);

        // Remote black circular touch clickpad + inner ring
        float padCx = (remL + remR) * 0.5f;
        float padCy = remT + remW * 0.56f;
        float padR = remW * 0.36f;
        fill.setColor(isNight ? 0xFF1A110C : 0xFF281D17);
        c.drawCircle(padCx, padCy, padR, fill);
        stroke.setStrokeWidth(Math.max(1f, remW * 0.035f));
        stroke.setColor(isNight ? (0x45000000 | nightTintRgb) : 0x38FFF6EC);
        c.drawCircle(padCx, padCy, padR * 0.62f, stroke);

        // Remote buttons (Back, TV, Play/Pause, Mute, Volume rocker)
        float colOff = remW * 0.18f;
        float btnR = Math.max(1.2f, remW * 0.085f);
        float row1Y = padCy + padR + remH * 0.095f;
        float row2Y = row1Y + remH * 0.105f;
        fill.setColor(isNight ? 0xFF1E140E : 0xFF34251E);
        c.drawCircle(padCx - colOff, row1Y, btnR, fill);
        c.drawCircle(padCx + colOff, row1Y, btnR, fill);
        c.drawCircle(padCx - colOff, row2Y, btnR, fill);
        c.drawCircle(padCx - colOff, row2Y + remH * 0.105f, btnR, fill);

        // Elongated Volume +/- rocker pill on lower right column
        c.drawRoundRect(padCx + colOff - btnR * 0.95f, row2Y - btnR,
                padCx + colOff + btnR * 0.95f, row2Y + remH * 0.105f + btnR,
                btnR, btnR, fill);
    }

    private static void drawVectorAppleTvLogo(Canvas c, float cx, float cy, float span, int color) {
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(color);

        // Left: vector Apple silhouette (classic silhouette with leaf & right bite)
        float ax = cx - span * 0.30f;
        float ay = cy + span * 0.06f;
        float ar = span * 0.23f;

        Path leaf = new Path();
        leaf.moveTo(ax + ar * 0.02f, ay - ar * 0.85f);
        leaf.quadTo(ax + ar * 0.04f, ay - ar * 1.48f, ax + ar * 0.56f, ay - ar * 1.52f);
        leaf.quadTo(ax + ar * 0.52f, ay - ar * 0.92f, ax + ar * 0.02f, ay - ar * 0.85f);
        leaf.close();
        c.drawPath(leaf, fill);

        Path apple = new Path();
        apple.moveTo(ax, ay - ar * 0.62f);
        apple.cubicTo(ax - ar * 0.45f, ay - ar * 0.86f, ax - ar * 1.05f, ay - ar * 0.38f, ax - ar * 0.96f, ay + ar * 0.25f);
        apple.cubicTo(ax - ar * 0.88f, ay + ar * 0.86f, ax - ar * 0.44f, ay + ar * 1.15f, ax - ar * 0.16f, ay + ar * 1.04f);
        apple.quadTo(ax, ay + ar * 0.98f, ax + ar * 0.18f, ay + ar * 1.04f);
        apple.cubicTo(ax + ar * 0.44f, ay + ar * 1.15f, ax + ar * 0.78f, ay + ar * 0.86f, ax + ar * 0.88f, ay + ar * 0.40f);
        // Right bite arc
        apple.cubicTo(ax + ar * 0.54f, ay + ar * 0.28f, ax + ar * 0.52f, ay - ar * 0.22f, ax + ar * 0.84f, ay - ar * 0.38f);
        apple.cubicTo(ax + ar * 0.66f, ay - ar * 0.80f, ax + ar * 0.26f, ay - ar * 0.80f, ax, ay - ar * 0.62f);
        apple.close();
        c.drawPath(apple, fill);

        // Right: bold rounded geometric "tv" letters
        Paint letter = new Paint(Paint.ANTI_ALIAS_FLAG);
        letter.setStyle(Paint.Style.STROKE);
        letter.setStrokeCap(Paint.Cap.ROUND);
        letter.setStrokeJoin(Paint.Join.ROUND);
        letter.setColor(color);
        letter.setStrokeWidth(Math.max(1.8f, span * 0.105f));

        float tx = cx + span * 0.06f;
        float topY = cy - span * 0.19f;
        float midY = cy - span * 0.05f;
        float botY = cy + span * 0.29f;

        // 't'
        c.drawLine(tx + span * 0.08f, topY, tx + span * 0.08f, botY - span * 0.07f, letter);
        Path tHook = new Path();
        tHook.moveTo(tx + span * 0.08f, botY - span * 0.07f);
        tHook.quadTo(tx + span * 0.08f, botY, tx + span * 0.18f, botY);
        c.drawPath(tHook, letter);
        c.drawLine(tx - span * 0.02f, midY, tx + span * 0.19f, midY, letter);

        // 'v'
        float vxL = cx + span * 0.30f;
        float vxM = cx + span * 0.42f;
        float vxR = cx + span * 0.54f;
        Path vPath = new Path();
        vPath.moveTo(vxL, midY);
        vPath.lineTo(vxM, botY);
        vPath.lineTo(vxR, midY);
        c.drawPath(vPath, letter);
    }

    // ==================== 3. Xbox Series X Monolith Tower ====================

    private static void drawHeroXboxSeriesX(Canvas c, float w, float h, boolean isNight) {
        float frontW = Math.min(w * 0.37f, h * 0.48f);
        float frontH = frontW * 1.72f;
        float sideDx = frontW * 0.24f;
        float topDy = frontW * 0.22f;

        float totalW = frontW + sideDx;
        float totalH = frontH + topDy;
        float frontL = (w - totalW) * 0.5f;
        float frontT = (h - totalH) * 0.50f + topDy;
        float frontR = frontL + frontW;
        float frontB = frontT + frontH;
        float backT = frontT - topDy;
        float backR = frontR + sideDx;
        float backB = frontB - topDy * 0.65f;

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);

        // Ground shadow
        fill.setColor(isNight ? 0x3D000000 : 0x1F421E0C);
        c.drawOval(frontL - frontW * 0.06f, frontB - frontH * 0.03f,
                backR + frontW * 0.04f, frontB + frontH * 0.06f, fill);

        // Subtle circular pedestal foot peeking beneath front face
        fill.setColor(isNight ? 0xFF140D09 : 0xFF211610);
        c.drawRoundRect(frontL + frontW * 0.14f, frontB - frontH * 0.01f,
                frontR - frontW * 0.06f, frontB + frontH * 0.025f,
                frontW * 0.04f, frontW * 0.04f, fill);

        // Right depth side plane (subtle matte perspective)
        Path rightSide = new Path();
        rightSide.moveTo(frontR, frontT);
        rightSide.lineTo(backR, backT);
        rightSide.lineTo(backR, backB);
        rightSide.lineTo(frontR, frontB);
        rightSide.close();
        fill.setColor(isNight ? 0xFF170F0A : 0xFF231812);
        c.drawPath(rightSide, fill);

        // Top angled concave vent face
        Path topPlane = new Path();
        topPlane.moveTo(frontL, frontT);
        topPlane.lineTo(frontL + sideDx, backT);
        topPlane.lineTo(backR, backT);
        topPlane.lineTo(frontR, frontT);
        topPlane.close();
        fill.setColor(isNight ? 0xFF2D2018 : 0xFF3E2E25);
        c.drawPath(topPlane, fill);

        // Iconic dot-matrix top vent holes + soft green internal glow
        float ventCenterX = (frontL + sideDx * 0.5f + frontR + backR) * 0.5f;
        float ventCenterY = (frontT + backT) * 0.5f;
        float holeBaseR = Math.max(1.2f, frontW * 0.032f);
        int greenCore = isNight ? 0xCC62AA6C : 0xD94AA858;
        int darkHole = isNight ? 0xFF140C08 : 0xFF1F1510;
        for (int row = -1; row <= 1; row++) {
            float vFrac = 0.5f + row * 0.25f;
            float rowLeft = lerp(frontL + sideDx, frontL, vFrac);
            float rowRight = lerp(backR, frontR, vFrac);
            float rowY = lerp(backT, frontT, vFrac);
            for (int col = 0; col < 5; col++) {
                float uFrac = 0.18f + col * 0.16f;
                float hx = lerp(rowLeft, rowRight, uFrac);
                float hy = rowY;
                float dist = (float) Math.hypot((hx - ventCenterX) / (frontW * 0.42f),
                        (hy - ventCenterY) / (topDy * 0.45f));
                boolean isInner = (row == 0 && col >= 1 && col <= 3) || (dist < 0.72f);
                fill.setColor(isInner ? greenCore : darkHole);
                c.save();
                c.scale(1.0f, 0.56f, hx, hy);
                c.drawCircle(hx, hy, holeBaseR, fill);
                c.restore();
            }
        }

        int nightTintRgb = Theme.TEXT_PRIMARY & 0x00FFFFFF;
        // Front main monolith face
        int frontTopCol = isNight ? 0xFF241812 : 0xFF33251D;
        int frontBotCol = isNight ? 0xFF1A100B : 0xFF241913;
        fill.setShader(new LinearGradient(frontL, frontT, frontR, frontB, frontTopCol, frontBotCol, Shader.TileMode.CLAMP));
        c.drawRect(frontL, frontT, frontR, frontB, fill);
        fill.setShader(null);

        // Crisp hairline bevel edge lines
        stroke.setStrokeWidth(Math.max(1f, frontW * 0.018f));
        stroke.setColor(isNight ? (0x2B000000 | nightTintRgb) : 0x24FFF6EC);
        c.drawLine(frontL, frontT, frontR, frontT, stroke);
        c.drawLine(frontR, frontT, frontR, frontB, stroke);
        stroke.setColor(isNight ? (0x1F000000 | nightTintRgb) : 0x1A421E0C);
        c.drawPath(topPlane, stroke);

        // Xbox sphere power emblem at top-left of front face
        int badgeDim = Math.max(8, Math.round(frontW * 0.22f));
        Bitmap xboxSphere = createSmallIconBitmap("hp-xbox", badgeDim);
        if (xboxSphere != null) {
            Paint xp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            xp.setColor(isNight ? 0xFFE6C59E : 0xFFF3ECE4);
            c.drawBitmap(xboxSphere, frontL + frontW * 0.14f, frontT + frontW * 0.14f, xp);
            xboxSphere.recycle();
        }

        // Subtle optical disc slot + eject dot at lower-left, USB + sync dot at lower-right
        fill.setColor(isNight ? 0xFF110A07 : 0xFF170F0B);
        float slotW = Math.max(1.5f, frontW * 0.042f);
        float slotL = frontL + frontW * 0.17f;
        float slotT = frontB - frontH * 0.30f;
        float slotB = frontB - frontH * 0.09f;
        c.drawRoundRect(slotL, slotT, slotL + slotW, slotB, slotW * 0.5f, slotW * 0.5f, fill);
        c.drawCircle(slotL + slotW * 0.5f, slotT - frontW * 0.06f, Math.max(1.0f, frontW * 0.022f), fill);

        float usbW = Math.max(1.5f, frontW * 0.036f);
        float usbH = frontH * 0.065f;
        c.drawRoundRect(frontR - frontW * 0.21f, frontB - frontH * 0.16f,
                frontR - frontW * 0.21f + usbW, frontB - frontH * 0.16f + usbH,
                usbW * 0.3f, usbW * 0.3f, fill);
    }

    // ==================== 4. Xiaomi TV S Pro / HyperOS ====================

    private static void drawHeroXiaomiTv(Canvas c, float w, float h, boolean isNight) {
        float tvW = Math.min(w * 0.90f, h * 1.42f);
        float tvH = tvW * 0.575f;
        float footH = tvH * 0.135f;
        float totalH = tvH + footH;

        float l = (w - tvW) * 0.5f;
        float t = (h - totalH) * 0.48f;
        float r = l + tvW;
        float b = t + tvH;
        float footBot = b + footH;

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        stroke.setStyle(Paint.Style.STROKE);

        // Soft contact shadow under twin metal feet
        fill.setColor(isNight ? 0x38000000 : 0x1A421E0C);
        c.drawOval(l + tvW * 0.08f, footBot - footH * 0.18f,
                l + tvW * 0.36f, footBot + footH * 0.28f, fill);
        c.drawOval(r - tvW * 0.36f, footBot - footH * 0.18f,
                r - tvW * 0.08f, footBot + footH * 0.28f, fill);

        // Minimalist brushed metal twin stand feet
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeWidth(Math.max(2f, tvW * 0.024f));
        stroke.setColor(isNight ? 0xFF5D4638 : 0xFF6B5548);
        c.drawLine(l + tvW * 0.23f, b - tvH * 0.02f, l + tvW * 0.16f, footBot, stroke);
        c.drawLine(r - tvW * 0.23f, b - tvH * 0.02f, r - tvW * 0.16f, footBot, stroke);

        // Ultra-slim anodized metal TV chassis
        float frameR = tvW * 0.032f;
        int bezelTop = isNight ? 0xFF3E2C22 : 0xFF3A2920;
        int bezelBot = isNight ? 0xFF261A13 : 0xFF231812;
        fill.setAlpha(255);
        fill.setShader(new LinearGradient(l, t, r, b, bezelTop, bezelBot, Shader.TileMode.CLAMP));
        c.drawRoundRect(l, t, r, b, frameR, frameR, fill);
        fill.setShader(null);

        int nightTintRgb = Theme.TEXT_PRIMARY & 0x00FFFFFF;
        // Subtle metallic chin accent strip & centered warm power LED dot
        float chinY = b - Math.max(1.5f, tvH * 0.026f);
        stroke.setStrokeWidth(Math.max(1f, tvH * 0.018f));
        stroke.setColor(isNight ? (0x55000000 | nightTintRgb) : 0x66B8A08C);
        c.drawLine(l + frameR, chinY, r - frameR, chinY, stroke);
        fill.setAlpha(255);
        fill.setColor(isNight ? 0xE6E0A870 : 0xF0FFF4E6);
        c.drawCircle((l + r) * 0.5f, chinY, Math.max(1.4f, tvH * 0.018f), fill);

        // Slim-bezel recessed Mini LED display panel
        float bzSide = tvW * 0.026f;
        float bzTop = tvH * 0.042f;
        float bzBot = tvH * 0.068f;
        RectF scr = new RectF(l + bzSide, t + bzTop, r - bzSide, b - bzBot);
        float scrR = tvW * 0.018f;

        fill.setAlpha(255);
        fill.setColor(isNight ? 0xFF130C08 : 0xFF1D130E);
        c.drawRoundRect(scr, scrR, scrR, fill);

        // HyperOS editorial ambient wallpaper glow inside the screen (clipped safely)
        Path scrClip = new Path();
        scrClip.addRoundRect(scr, scrR, scrR, Path.Direction.CW);
        c.save();
        c.clipPath(scrClip);

        fill.setAlpha(255);
        float r1 = scr.width() * 0.72f;
        fill.setShader(new RadialGradient(
                scr.left + scr.width() * 0.24f, scr.top + scr.height() * 0.26f, r1,
                new int[]{isNight ? 0x42E08A4E : 0x60E67E3E, 0x00E67E3E},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(scr, fill);

        float r2 = scr.width() * 0.64f;
        fill.setShader(new RadialGradient(
                scr.right - scr.width() * 0.20f, scr.bottom - scr.height() * 0.18f, r2,
                new int[]{isNight ? 0x264B787C : 0x3858959A, 0x0058959A},
                new float[]{0f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(scr, fill);
        fill.setShader(null);

        // Delicate diagonal glass sheen
        Path sheen = new Path();
        sheen.moveTo(scr.left, scr.top);
        sheen.lineTo(scr.left + scr.width() * 0.48f, scr.top);
        sheen.lineTo(scr.left + scr.width() * 0.18f, scr.bottom);
        sheen.lineTo(scr.left, scr.bottom);
        sheen.close();
        fill.setColor(isNight ? (0x0E000000 | nightTintRgb) : 0x16FFF6EC);
        c.drawPath(sheen, fill);
        c.restore();

        // Crisp hairline outer rim bevel
        stroke.setStrokeWidth(Math.max(1f, tvW * 0.008f));
        stroke.setColor(isNight ? (0x2B000000 | nightTintRgb) : 0x26FFF6EC);
        c.drawRoundRect(l, t, r, b, frameR, frameR, stroke);

        // Centered iconic Xiaomi squircle badge with geometric 'mi' mark
        float badgeSz = Math.min(scr.width(), scr.height()) * 0.40f;
        float bx = scr.centerX() - badgeSz * 0.5f;
        float by = scr.centerY() - badgeSz * 0.5f;
        fill.setAlpha(255);
        fill.setColor(isNight ? 0xFFD97E46 : 0xFFE36B2C);
        c.drawRoundRect(bx, by, bx + badgeSz, by + badgeSz, badgeSz * 0.28f, badgeSz * 0.28f, fill);

        // Geometric 'm' + 'i' strokes inside the orange squircle
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStrokeWidth(Math.max(1.5f, badgeSz * 0.115f));
        stroke.setColor(isNight ? 0xFFF5DFC8 : 0xFFFFF8F0);
        float mL = bx + badgeSz * 0.22f;
        float mMid = bx + badgeSz * 0.42f;
        float mR = bx + badgeSz * 0.62f;
        float mTop = by + badgeSz * 0.34f;
        float mBot = by + badgeSz * 0.67f;
        Path mPath = new Path();
        mPath.moveTo(mL, mBot);
        mPath.lineTo(mL, mTop + badgeSz * 0.06f);
        mPath.quadTo(mL, mTop, mL + badgeSz * 0.08f, mTop);
        mPath.lineTo(mMid - badgeSz * 0.04f, mTop);
        mPath.quadTo(mR, mTop, mR, mTop + badgeSz * 0.11f);
        mPath.lineTo(mR, mBot);
        c.drawPath(mPath, stroke);
        c.drawLine(mMid, mTop + badgeSz * 0.12f, mMid, mBot, stroke);

        float iX = bx + badgeSz * 0.78f;
        c.drawLine(iX, mTop, iX, mBot, stroke);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
