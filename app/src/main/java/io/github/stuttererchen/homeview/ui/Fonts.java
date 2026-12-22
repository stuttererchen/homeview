package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.fonts.Font;
import android.graphics.fonts.FontFamily;
import android.graphics.fonts.FontStyle;
import android.os.Build;
import android.widget.TextView;

/**
 * Bundled Inter font family loader (OFL) with clean system sans-serif fallback for CJK glyphs.
 * Static cached Typeface instances prevent repeat font-file parsing or SkStrikeCache thrashing.
 */
public final class Fonts {
    private static Typeface sRegular;
    private static Typeface sMedium;
    private static Typeface sSemiBold;
    private static Typeface sBold;
    private static Typeface sRoundedBold;
    private static Typeface sRoundedHeavy;

    private Fonts() {}

    public static Typeface regular(Context ctx) {
        if (sRegular == null) {
            sRegular = load(ctx, "fonts/Inter-Regular.ttf", FontStyle.FONT_WEIGHT_NORMAL, "sans-serif", Typeface.NORMAL);
        }
        return sRegular;
    }

    public static Typeface medium(Context ctx) {
        if (sMedium == null) {
            sMedium = load(ctx, "fonts/Inter-Medium.ttf", FontStyle.FONT_WEIGHT_MEDIUM, "sans-serif-medium", Typeface.NORMAL);
        }
        return sMedium;
    }

    public static Typeface semibold(Context ctx) {
        if (sSemiBold == null) {
            sSemiBold = load(ctx, "fonts/Inter-SemiBold.ttf", FontStyle.FONT_WEIGHT_SEMI_BOLD, "sans-serif", Typeface.BOLD);
        }
        return sSemiBold;
    }

    public static Typeface bold(Context ctx) {
        if (sBold == null) {
            sBold = load(ctx, "fonts/Inter-Bold.ttf", FontStyle.FONT_WEIGHT_BOLD, null, "sans-serif", Typeface.BOLD, null);
        }
        return sBold;
    }

    /** Rounded bold typeface for analog dial numerals and StandBy badges. */
    public static Typeface roundedBold(Context ctx) {
        if (sRoundedBold == null) {
            sRoundedBold = load(ctx, "fonts/Nunito-Variable.ttf", 760, "'wght' 760",
                    "sans-serif-rounded", Typeface.BOLD, bold(ctx));
        }
        return sRoundedBold;
    }

    /** Ultra-heavy rounded typeface for Liquid Glass hero clock numerals. */
    public static Typeface roundedHeavy(Context ctx) {
        if (sRoundedHeavy == null) {
            sRoundedHeavy = load(ctx, "fonts/Nunito-Variable.ttf", 880, "'wght' 880",
                    "sans-serif-rounded", Typeface.BOLD, bold(ctx));
        }
        return sRoundedHeavy;
    }

    public static void apply(TextView tv, Typeface tf) {
        if (tv != null && tf != null) {
            tv.setTypeface(tf);
        }
    }

    public static void numeric(TextView tv) {
        if (tv != null) {
            tv.setFontFeatureSettings("tnum");
            tv.setLetterSpacing(-0.02f);
        }
    }

    public static void numeric(Paint p) {
        if (p != null) {
            p.setFontFeatureSettings("tnum");
            p.setLetterSpacing(-0.02f);
        }
    }

    private static Typeface load(Context ctx, String assetPath, int weight, String fallbackFamily, int fallbackStyle) {
        return load(ctx, assetPath, weight, null, fallbackFamily, fallbackStyle, null);
    }

    private static Typeface load(Context ctx, String assetPath, int weight, String variationSettings,
            String fallbackFamily, int fallbackStyle, Typeface fallbackTypeface) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                Font.Builder builder = new Font.Builder(ctx.getAssets(), assetPath)
                        .setWeight(weight)
                        .setSlant(FontStyle.FONT_SLANT_UPRIGHT);
                if (variationSettings != null) {
                    builder.setFontVariationSettings(variationSettings);
                }
                Font font = builder.build();
                FontFamily family = new FontFamily.Builder(font).build();
                return new Typeface.CustomFallbackBuilder(family)
                        .setSystemFallback("sans-serif")
                        .setStyle(new FontStyle(weight, FontStyle.FONT_SLANT_UPRIGHT))
                        .build();
            } catch (Exception ignored) {
            }
        }
        if (fallbackTypeface != null) {
            return fallbackTypeface;
        }
        try {
            return Typeface.createFromAsset(ctx.getAssets(), assetPath);
        } catch (Exception ignored) {
        }
        return Typeface.create(fallbackFamily, fallbackStyle);
    }
}
