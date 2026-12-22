package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;

public final class Theme {
    public static final int PALETTE_APRICOT = 0;
    public static final int PALETTE_PINE = 1;
    public static final int PALETTE_WINE = 2;
    public static final int PALETTE_FROST = 3;
    public static final int PALETTE_COUNT = 4;

    private static int activePalette = PALETTE_APRICOT;
    private static boolean nightMode = false;

    // Multi-palette Editorial Matte Tokens (Day / Night) synced with StandBy
    public static int BG_SCREEN;
    public static int BG_SCREEN_BOT;
    public static int TOP_SCRIM_TOP;
    public static int TOP_SCRIM_MID;
    public static int TOP_SCRIM_BOT;

    public static int HEADER_BG;
    public static int HEADER_PILL_BG;
    public static int HEADER_PILL_BORDER;
    public static int HEADER_PILL_ACTIVE_BG;
    public static int HEADER_PILL_ACTIVE_BORDER;
    public static int POPOVER_BG;
    public static int POPOVER_BORDER;

    public static int CARD_OFF;
    public static int CARD_OFF_PRESSED;
    public static int CARD_ON_WHITE;
    public static int CARD_LIGHT_ON;
    public static int CARD_LIGHT_BASE_ON;
    public static int CARD_LIGHT_FILL;
    public static int CARD_LIGHT_FILL_ON;
    public static int CARD_LIGHT_EDGE;
    public static int BADGE_LIGHT_ON;
    public static int CARD_COVER_FILL_ON;
    public static int CARD_COVER_EDGE;
    public static int BADGE_COVER_ON;
    public static int CARD_HEAT_FILL_ON;
    public static int CARD_COOL_FILL_ON;
    public static int CARD_MEDIA_FILL_ON;
    public static int CARD_APPLIANCE_FILL_ON;
    public static int MODAL_SCRIM_DARK;
    public static int OVERVIEW_SCRIM;
    public static int CARD_ACCENT_ON;
    public static int CARD_UNAVAILABLE;

    public static final float CARD_RADIUS_DP = 22f;
    public static final float POPOVER_RADIUS_DP = 28f;

    // Specular 1dp rim highlight stops (top bright -> bottom subtle)
    public static int RIM_OFF_TOP;
    public static int RIM_OFF_BOTTOM;
    public static int RIM_ON_TOP;
    public static int RIM_ON_BOTTOM;

    public static int ICON_CIRCLE_OFF;
    public static int ICON_CIRCLE_ON;
    public static int ICON_SLOT_OFF;
    public static int ICON_SLOT_ON;
    public static int ICON_ON_ACCENT;

    // Warm Editorial Earthing Category Accents
    public static int BADGE_LIGHT;
    public static int BADGE_COVER;
    public static int BADGE_CLIMATE;
    public static int BADGE_HEAT;
    public static int BADGE_APPLIANCE;
    public static int BADGE_PAUSED;
    public static int BADGE_SECURITY;
    public static int BADGE_MEDIA;
    public static int BADGE_NEUTRAL;
    public static int ALERT_RED;

    public static int PILL_OFF;
    public static int PILL_PRESSED;
    public static int PILL_ON;
    public static int PILL_LIGHT_ON;
    public static int PILL_ON_LIGHT_CARD;
    public static int PILL_BORDER;
    public static int PILL_BORDER_ACTIVE;

    public static int TEXT_PRIMARY;
    public static int TEXT_SECONDARY;
    public static int TEXT_ON_LIGHT;
    public static int TEXT_DARK_PRIMARY;
    public static int TEXT_DARK_SECONDARY;
    public static int TEXT_ON_ACCENT;
    public static int DIVIDER;

    public static int CLIMATE_HEAT_PILL_BG;
    public static int CLIMATE_HEAT_PILL_FG;
    public static int CLIMATE_COOL_PILL_BG;
    public static int CLIMATE_COOL_PILL_FG;

    public static int NAV_BG;
    public static int NAV_BG_TOP;
    public static int NAV_BG_BOT;
    public static int NAV_BORDER;
    public static int NAV_BORDER_TOP;
    public static int NAV_BORDER_BOT;
    public static int NAV_ACTIVE_BG;
    public static int NAV_ACTIVE_BG_TOP;
    public static int NAV_ACTIVE_BG_BOT;
    public static int NAV_ACTIVE_BORDER;
    public static int NAV_ACTIVE_BORDER_BOT;
    public static int NAV_TEXT_ACTIVE;
    public static int NAV_TEXT_INACTIVE;
    public static int NAV_COLLAPSED_ICON;
    public static int NAV_DOT_ACTIVE;
    public static int NAV_DOT_ON_ACTIVE_PILL;
    public static int NAV_HINT;
    public static int NAV_SHADOW;

    public static int CC_GRABBER;
    public static int OVERVIEW_RADAR_IDLE;
    public static int OVERVIEW_RADAR_ACTIVE;
    public static int TOUCH_LIGHT_INK;

    static {
        applyMode(false);
    }

    public static boolean isNight() {
        return nightMode;
    }

    public static int getPalette() {
        return activePalette;
    }

    public static int clampPalette(int p) {
        return (p >= 0 && p < PALETTE_COUNT) ? p : PALETTE_APRICOT;
    }

    public static void setPalette(int palette) {
        activePalette = clampPalette(palette);
        applyMode(nightMode);
    }

    public static void apply(int palette, boolean night) {
        activePalette = clampPalette(palette);
        applyMode(night);
    }

    public static String paletteShortName(int palette) {
        switch (clampPalette(palette)) {
            case PALETTE_PINE: return "冷杉";
            case PALETTE_WINE: return "红绒";
            case PALETTE_FROST: return "初雪";
            case PALETTE_APRICOT:
            default: return "暖杏";
        }
    }

    public static int palettePreviewColor(int palette) {
        switch (clampPalette(palette)) {
            case PALETTE_PINE: return 0xFF224234;
            case PALETTE_WINE: return 0xFF9E4B45;
            case PALETTE_FROST: return 0xFFBAC8D3;
            case PALETTE_APRICOT:
            default: return 0xFFDFAB73;
        }
    }

    public static int[] wallpaperColors(int palette, boolean night) {
        switch (clampPalette(palette)) {
            case PALETTE_PINE:
                return night
                        ? new int[]{0xFF0B1410, 0xFF070D0A, 0x1A264234, 0x00264234}
                        : new int[]{0xFF20392E, 0xFF172B22, 0x1DF6E0B2, 0x00F6E0B2};
            case PALETTE_WINE:
                return night
                        ? new int[]{0xFF170B0C, 0xFF100708, 0x1C4A1D1B, 0x004A1D1B}
                        : new int[]{0xFF9E4B45, 0xFF873C37, 0x22FFECD1, 0x00FFECD1};
            case PALETTE_FROST:
                return night
                        ? new int[]{0xFF0B111A, 0xFF070C12, 0x1E203652, 0x00203652}
                        : new int[]{0xFFC5D1DA, 0xFFB4C3CF, 0x38FFFFFF, 0x00FFFFFF};
            case PALETTE_APRICOT:
            default:
                return night
                        ? new int[]{0xFF150C08, 0xFF100906, 0x14331C0D, 0x00331C0D}
                        : new int[]{0xFFDFAB73, 0xFFD49B62, 0x18FFF2DE, 0x00FFF2DE};
        }
    }

    public static int bgForPalette(int palette, boolean night) {
        return wallpaperColors(palette, night)[0];
    }

    public static void applyMode(boolean night) {
        nightMode = night;
        switch (activePalette) {
            case PALETTE_PINE:
                applyPine(night);
                break;
            case PALETTE_WINE:
                applyWine(night);
                break;
            case PALETTE_FROST:
                applyFrost(night);
                break;
            case PALETTE_APRICOT:
            default:
                applyApricot(night);
                break;
        }
    }

    private static void applyApricot(boolean night) {
        if (!night) {
            BG_SCREEN = 0xFFDFAB73;
            BG_SCREEN_BOT = 0xFFD49B62;
            TOP_SCRIM_TOP = 0xEDDFAB73;
            TOP_SCRIM_MID = 0xBDDFAB73;
            TOP_SCRIM_BOT = 0x00DFAB73;

            HEADER_BG = 0xFFC08A54;
            HEADER_PILL_BG = 0xFFC08A54;
            HEADER_PILL_BORDER = 0x24421E0C;
            HEADER_PILL_ACTIVE_BG = 0xFFEFE5DC;
            HEADER_PILL_ACTIVE_BORDER = 0x4D421E0C;
            POPOVER_BG = 0xFADBA770;
            POPOVER_BORDER = 0x38421E0C;

            CARD_OFF = 0xFFC08A54;
            CARD_OFF_PRESSED = 0xFFB57F49;
            CARD_ON_WHITE = 0xFFEFE5DC;
            CARD_LIGHT_ON = 0xFFEFE5DC;
            CARD_LIGHT_BASE_ON = 0xFFE6D7C6;
            CARD_LIGHT_FILL = 0xFFF7E4C4;
            CARD_LIGHT_FILL_ON = 0xFFF5DFB8;
            CARD_LIGHT_EDGE = 0xFFC97834;
            BADGE_LIGHT_ON = 0xFFC97834;
            CARD_COVER_FILL_ON = 0xFFEAE1D6;
            CARD_COVER_EDGE = 0xFF6B7B6E;
            BADGE_COVER_ON = 0xFF6B7B6E;
            CARD_HEAT_FILL_ON = 0xFFF5D8C2;
            CARD_COOL_FILL_ON = 0xFFE2E8E3;
            CARD_MEDIA_FILL_ON = 0xFFEDE2DC;
            CARD_APPLIANCE_FILL_ON = 0xFFECE3D8;
            MODAL_SCRIM_DARK = 0x8A1E0E05;
            OVERVIEW_SCRIM = 0x661E0E05;
            CARD_ACCENT_ON = 0xFFEFE5DC;
            CARD_UNAVAILABLE = 0x80C08A54;

            RIM_OFF_TOP = 0x1AFFF4E6;
            RIM_OFF_BOTTOM = 0x12421E0C;
            RIM_ON_TOP = 0x66FFFDF9;
            RIM_ON_BOTTOM = 0x1A421E0C;

            ICON_CIRCLE_OFF = 0x1F421E0C;
            ICON_CIRCLE_ON = 0xFFC97834;
            ICON_SLOT_OFF = 0x18421E0C;
            ICON_SLOT_ON = 0xFFE6D7C6;
            ICON_ON_ACCENT = 0xFFFFF8F0;

            BADGE_LIGHT = 0xFFC97834;
            BADGE_COVER = 0xFF6B7B6E;
            BADGE_CLIMATE = 0xFF4F7A72;
            BADGE_HEAT = 0xFFB85A2A;
            BADGE_APPLIANCE = 0xFF8C5B32;
            BADGE_PAUSED = 0xFFB85A2A;
            BADGE_SECURITY = 0xFF4F7D42;
            BADGE_MEDIA = 0xFF7D5346;
            BADGE_NEUTRAL = 0xFF7A6352;
            ALERT_RED = 0xFFC23B2B;

            PILL_OFF = 0x1E421E0C;
            PILL_PRESSED = 0x33421E0C;
            PILL_ON = 0xFFC97834;
            PILL_LIGHT_ON = 0xFFC97834;
            PILL_ON_LIGHT_CARD = 0x17421E0C;
            PILL_BORDER = 0x26421E0C;
            PILL_BORDER_ACTIVE = 0x52421E0C;

            TEXT_PRIMARY = 0xFF421E0C;
            TEXT_SECONDARY = 0xBF5A2E14;
            TEXT_ON_LIGHT = 0xFF3E1C0B;
            TEXT_DARK_PRIMARY = 0xFF3E1C0B;
            TEXT_DARK_SECONDARY = 0xCC7A4E33;
            TEXT_ON_ACCENT = 0xFFFFF8F0;
            DIVIDER = 0x24421E0C;

            CLIMATE_HEAT_PILL_BG = 0x24B85A2A;
            CLIMATE_HEAT_PILL_FG = 0xFF8F3E16;
            CLIMATE_COOL_PILL_BG = 0x224F7A72;
            CLIMATE_COOL_PILL_FG = 0xFF2D554E;

            NAV_BG = 0xE0EFE5DC;
            NAV_BG_TOP = 0xE5F4ECE4;
            NAV_BG_BOT = 0xDCE8DACA;
            NAV_BORDER = 0x2B421E0C;
            NAV_BORDER_TOP = 0x70FFFDF9;
            NAV_BORDER_BOT = 0x24421E0C;
            NAV_ACTIVE_BG = 0xFF421E0C;
            NAV_ACTIVE_BG_TOP = 0xFF48220E;
            NAV_ACTIVE_BG_BOT = 0xFF351708;
            NAV_ACTIVE_BORDER = 0x33FBF2E8;
            NAV_ACTIVE_BORDER_BOT = 0x12FBF2E8;
            NAV_TEXT_ACTIVE = 0xFFFBF2E8;
            NAV_TEXT_INACTIVE = 0xCC5A2E14;
            NAV_COLLAPSED_ICON = 0xFF421E0C;
            NAV_DOT_ACTIVE = 0xFFC97834;
            NAV_DOT_ON_ACTIVE_PILL = 0xFFF5B76E;
            NAV_HINT = 0x73421E0C;
            NAV_SHADOW = 0x24421E0C;

            CC_GRABBER = 0x40421E0C;
            OVERVIEW_RADAR_IDLE = 0x45421E0C;
            OVERVIEW_RADAR_ACTIVE = 0xFFB85A2A;
            TOUCH_LIGHT_INK = 0x00421E0C;
        } else {
            BG_SCREEN = 0xFF130B07;
            BG_SCREEN_BOT = 0xFF0E0805;
            TOP_SCRIM_TOP = 0xF0130B07;
            TOP_SCRIM_MID = 0xC4130B07;
            TOP_SCRIM_BOT = 0x00130B07;

            HEADER_BG = 0xFF21150E;
            HEADER_PILL_BG = 0xFF21150E;
            HEADER_PILL_BORDER = 0x24D9A472;
            HEADER_PILL_ACTIVE_BG = 0xFF3A2518;
            HEADER_PILL_ACTIVE_BORDER = 0x66D9A472;
            POPOVER_BG = 0xF71A100A;
            POPOVER_BORDER = 0x2BD9A472;

            CARD_OFF = 0xFF21150E;
            CARD_OFF_PRESSED = 0xFF2B1B12;
            CARD_ON_WHITE = 0xFF3A2518;
            CARD_LIGHT_ON = 0xFF3A2518;
            CARD_LIGHT_BASE_ON = 0xFF2E1D13;
            CARD_LIGHT_FILL = 0xFF4A301C;
            CARD_LIGHT_FILL_ON = 0xFF52351F;
            CARD_LIGHT_EDGE = 0xFFD99352;
            BADGE_LIGHT_ON = 0xFFC47A35;
            CARD_COVER_FILL_ON = 0xFF362920;
            CARD_COVER_EDGE = 0xFFB59A7E;
            BADGE_COVER_ON = 0xFF6B7B6E;
            CARD_HEAT_FILL_ON = 0xFF4F2B1A;
            CARD_COOL_FILL_ON = 0xFF253631;
            CARD_MEDIA_FILL_ON = 0xFF3E2620;
            CARD_APPLIANCE_FILL_ON = 0xFF3D291A;
            MODAL_SCRIM_DARK = 0xBD080402;
            OVERVIEW_SCRIM = 0x8C080402;
            CARD_ACCENT_ON = 0xFF3A2518;
            CARD_UNAVAILABLE = 0x8021150E;

            RIM_OFF_TOP = 0x24D9A472;
            RIM_OFF_BOTTOM = 0x0AD9A472;
            RIM_ON_TOP = 0x45F2D2B3;
            RIM_ON_BOTTOM = 0x14D9A472;

            ICON_CIRCLE_OFF = 0x21D9A472;
            ICON_CIRCLE_ON = 0xFFC97834;
            ICON_SLOT_OFF = 0xFF2E1E14;
            ICON_SLOT_ON = 0xFF4F3524;
            ICON_ON_ACCENT = 0xFFFFF5EA;

            BADGE_LIGHT = 0xFFC47A35;
            BADGE_COVER = 0xFF6B7B6E;
            BADGE_CLIMATE = 0xFF4B756D;
            BADGE_HEAT = 0xFFB5592B;
            BADGE_APPLIANCE = 0xFF996638;
            BADGE_PAUSED = 0xFFB5592B;
            BADGE_SECURITY = 0xFF4F7D42;
            BADGE_MEDIA = 0xFF7D5346;
            BADGE_NEUTRAL = 0xFF6B5646;
            ALERT_RED = 0xFFC23B2B;

            PILL_OFF = 0xFF2B1C13;
            PILL_PRESSED = 0xFF3B271A;
            PILL_ON = 0xFFC47A35;
            PILL_LIGHT_ON = 0xFFC47A35;
            PILL_ON_LIGHT_CARD = 0x24F2D2B3;
            PILL_BORDER = 0x24D9A472;
            PILL_BORDER_ACTIVE = 0x59F2D2B3;

            TEXT_PRIMARY = 0xFFD9A472;
            TEXT_SECONDARY = 0x99D9A472;
            TEXT_ON_LIGHT = 0xFFF2D2B3;
            TEXT_DARK_PRIMARY = 0xFFF2D2B3;
            TEXT_DARK_SECONDARY = 0xB8D9A472;
            TEXT_ON_ACCENT = 0xFFFFF5EA;
            DIVIDER = 0x26D9A472;

            CLIMATE_HEAT_PILL_BG = 0x33D97B48;
            CLIMATE_HEAT_PILL_FG = 0xFFF2B384;
            CLIMATE_COOL_PILL_BG = 0x335FA396;
            CLIMATE_COOL_PILL_FG = 0xFFA3DDD1;

            NAV_BG = 0xDC21150E;
            NAV_BG_TOP = 0xE0281911;
            NAV_BG_BOT = 0xD61A100A;
            NAV_BORDER = 0x2BD9A472;
            NAV_BORDER_TOP = 0x38D9A472;
            NAV_BORDER_BOT = 0x12D9A472;
            NAV_ACTIVE_BG = 0xFF442C1D;
            NAV_ACTIVE_BG_TOP = 0xFF4A3020;
            NAV_ACTIVE_BG_BOT = 0xFF382316;
            NAV_ACTIVE_BORDER = 0x52F2D2B3;
            NAV_ACTIVE_BORDER_BOT = 0x1AD9A472;
            NAV_TEXT_ACTIVE = 0xFFF2D2B3;
            NAV_TEXT_INACTIVE = 0x99D9A472;
            NAV_COLLAPSED_ICON = 0xFFF2D2B3;
            NAV_DOT_ACTIVE = 0xFFD99352;
            NAV_DOT_ON_ACTIVE_PILL = 0xFFF2D2B3;
            NAV_HINT = 0x66D9A472;
            NAV_SHADOW = 0x42000000;

            CC_GRABBER = 0x40D9A472;
            OVERVIEW_RADAR_IDLE = 0x45D9A472;
            OVERVIEW_RADAR_ACTIVE = 0xFFD99352;
            TOUCH_LIGHT_INK = 0x00421E0C;
        }
    }

    private static void applyPine(boolean night) {
        if (!night) {
            BG_SCREEN = 0xFF20392E;
            BG_SCREEN_BOT = 0xFF172B22;
            TOP_SCRIM_TOP = 0xED20392E;
            TOP_SCRIM_MID = 0xBD20392E;
            TOP_SCRIM_BOT = 0x0020392E;

            HEADER_BG = 0xFF2A473A;
            HEADER_PILL_BG = 0xFF2A473A;
            HEADER_PILL_BORDER = 0x22F0E8D8;
            HEADER_PILL_ACTIVE_BG = 0xFFF2ECE1;
            HEADER_PILL_ACTIVE_BORDER = 0x451B2E26;
            POPOVER_BG = 0xFA1B3127;
            POPOVER_BORDER = 0x2BF0E8D8;

            CARD_OFF = 0xFF2A473A;
            CARD_OFF_PRESSED = 0xFF325445;
            CARD_ON_WHITE = 0xFFF2ECE1;
            CARD_LIGHT_ON = 0xFFF2ECE1;
            CARD_LIGHT_BASE_ON = 0xFFE8DFCE;
            CARD_LIGHT_FILL = 0xFFF6E6C2;
            CARD_LIGHT_FILL_ON = 0xFFF5E2B8;
            CARD_LIGHT_EDGE = 0xFFC9923B;
            BADGE_LIGHT_ON = 0xFFC9923B;
            CARD_COVER_FILL_ON = 0xFFDCE9E2;
            CARD_COVER_EDGE = 0xFF4A826B;
            BADGE_COVER_ON = 0xFF4A826B;
            CARD_HEAT_FILL_ON = 0xFFF2D8CE;
            CARD_COOL_FILL_ON = 0xFFDBE7EA;
            CARD_MEDIA_FILL_ON = 0xFFEBE2DC;
            CARD_APPLIANCE_FILL_ON = 0xFFE5EAE5;
            MODAL_SCRIM_DARK = 0x9407110C;
            OVERVIEW_SCRIM = 0x7007110C;
            CARD_ACCENT_ON = 0xFFF2ECE1;
            CARD_UNAVAILABLE = 0x802A473A;

            RIM_OFF_TOP = 0x22F5EFE4;
            RIM_OFF_BOTTOM = 0x160A140F;
            RIM_ON_TOP = 0x70FFFDF8;
            RIM_ON_BOTTOM = 0x1C1B2E26;

            ICON_CIRCLE_OFF = 0x22F0E8D8;
            ICON_CIRCLE_ON = 0xFFC9923B;
            ICON_SLOT_OFF = 0xFF223B30;
            ICON_SLOT_ON = 0xFFE6DDD0;
            ICON_ON_ACCENT = 0xFFFFF9F0;

            BADGE_LIGHT = 0xFFC9923B;
            BADGE_COVER = 0xFF4A826B;
            BADGE_CLIMATE = 0xFF4B7C88;
            BADGE_HEAT = 0xFFB33A3A;
            BADGE_APPLIANCE = 0xFF5D7A6E;
            BADGE_PAUSED = 0xFFC47A35;
            BADGE_SECURITY = 0xFF488255;
            BADGE_MEDIA = 0xFF8A5E4B;
            BADGE_NEUTRAL = 0xFF6E7F75;
            ALERT_RED = 0xFFC8433E;

            PILL_OFF = 0x22F0E8D8;
            PILL_PRESSED = 0x36F0E8D8;
            PILL_ON = 0xFFC9923B;
            PILL_LIGHT_ON = 0xFFC9923B;
            PILL_ON_LIGHT_CARD = 0x181B2E26;
            PILL_BORDER = 0x24F0E8D8;
            PILL_BORDER_ACTIVE = 0x4D1B2E26;

            TEXT_PRIMARY = 0xFFF0E8D8;
            TEXT_SECONDARY = 0xB8DCE8E0;
            TEXT_ON_LIGHT = 0xFF1B2E26;
            TEXT_DARK_PRIMARY = 0xFF1B2E26;
            TEXT_DARK_SECONDARY = 0xC72F4A3E;
            TEXT_ON_ACCENT = 0xFFFFF9F0;
            DIVIDER = 0x22F0E8D8;

            CLIMATE_HEAT_PILL_BG = 0x24B33A3A;
            CLIMATE_HEAT_PILL_FG = 0xFF8C2626;
            CLIMATE_COOL_PILL_BG = 0x244B7C88;
            CLIMATE_COOL_PILL_FG = 0xFF285560;

            NAV_BG = 0xE6F2ECE1;
            NAV_BG_TOP = 0xEBF6F1E7;
            NAV_BG_BOT = 0xE0E9E1D3;
            NAV_BORDER = 0x281B2E26;
            NAV_BORDER_TOP = 0x75FFFDF8;
            NAV_BORDER_BOT = 0x201B2E26;
            NAV_ACTIVE_BG = 0xFF1E352B;
            NAV_ACTIVE_BG_TOP = 0xFF243F33;
            NAV_ACTIVE_BG_BOT = 0xFF172921;
            NAV_ACTIVE_BORDER = 0x33F5EFE4;
            NAV_ACTIVE_BORDER_BOT = 0x14F5EFE4;
            NAV_TEXT_ACTIVE = 0xFFF5EFE4;
            NAV_TEXT_INACTIVE = 0xBD1E352B;
            NAV_COLLAPSED_ICON = 0xFF1E352B;
            NAV_DOT_ACTIVE = 0xFFC9923B;
            NAV_DOT_ON_ACTIVE_PILL = 0xFFE6B966;
            NAV_HINT = 0x78F0E8D8;
            NAV_SHADOW = 0x3807110C;

            CC_GRABBER = 0x42F0E8D8;
            OVERVIEW_RADAR_IDLE = 0x45F0E8D8;
            OVERVIEW_RADAR_ACTIVE = 0xFFC9923B;
            TOUCH_LIGHT_INK = 0x001B2E26;
        } else {
            BG_SCREEN = 0xFF0B1410;
            BG_SCREEN_BOT = 0xFF070D0A;
            TOP_SCRIM_TOP = 0xF00B1410;
            TOP_SCRIM_MID = 0xC40B1410;
            TOP_SCRIM_BOT = 0x000B1410;

            HEADER_BG = 0xFF13211B;
            HEADER_PILL_BG = 0xFF13211B;
            HEADER_PILL_BORDER = 0x24D9C08C;
            HEADER_PILL_ACTIVE_BG = 0xFF22362D;
            HEADER_PILL_ACTIVE_BORDER = 0x60D9C08C;
            POPOVER_BG = 0xF70F1B16;
            POPOVER_BORDER = 0x2BD9C08C;

            CARD_OFF = 0xFF13211B;
            CARD_OFF_PRESSED = 0xFF1B2E26;
            CARD_ON_WHITE = 0xFF22362D;
            CARD_LIGHT_ON = 0xFF22362D;
            CARD_LIGHT_BASE_ON = 0xFF1A2B23;
            CARD_LIGHT_FILL = 0xFF362D1A;
            CARD_LIGHT_FILL_ON = 0xFF3E331D;
            CARD_LIGHT_EDGE = 0xFFD6A654;
            BADGE_LIGHT_ON = 0xFFCE9B46;
            CARD_COVER_FILL_ON = 0xFF1E332B;
            CARD_COVER_EDGE = 0xFF8AB5A1;
            BADGE_COVER_ON = 0xFF518771;
            CARD_HEAT_FILL_ON = 0xFF3B1E1E;
            CARD_COOL_FILL_ON = 0xFF1A2F36;
            CARD_MEDIA_FILL_ON = 0xFF2C231F;
            CARD_APPLIANCE_FILL_ON = 0xFF203029;
            MODAL_SCRIM_DARK = 0xBD030806;
            OVERVIEW_SCRIM = 0x8C030806;
            CARD_ACCENT_ON = 0xFF22362D;
            CARD_UNAVAILABLE = 0x8013211B;

            RIM_OFF_TOP = 0x22D9C08C;
            RIM_OFF_BOTTOM = 0x0AD9C08C;
            RIM_ON_TOP = 0x42F3E4C3;
            RIM_ON_BOTTOM = 0x14D9C08C;

            ICON_CIRCLE_OFF = 0x21D9C08C;
            ICON_CIRCLE_ON = 0xFFCE9B46;
            ICON_SLOT_OFF = 0xFF1B2C24;
            ICON_SLOT_ON = 0xFF2E473B;
            ICON_ON_ACCENT = 0xFFFFF8EB;

            BADGE_LIGHT = 0xFFCE9B46;
            BADGE_COVER = 0xFF518771;
            BADGE_CLIMATE = 0xFF51828E;
            BADGE_HEAT = 0xFFC04E49;
            BADGE_APPLIANCE = 0xFF6B8A7E;
            BADGE_PAUSED = 0xFFC78440;
            BADGE_SECURITY = 0xFF528E60;
            BADGE_MEDIA = 0xFF916653;
            BADGE_NEUTRAL = 0xFF697A70;
            ALERT_RED = 0xFFD96859;

            PILL_OFF = 0xFF1A2B23;
            PILL_PRESSED = 0xFF253C32;
            PILL_ON = 0xFFCE9B46;
            PILL_LIGHT_ON = 0xFFCE9B46;
            PILL_ON_LIGHT_CARD = 0x24F3E4C3;
            PILL_BORDER = 0x24D9C08C;
            PILL_BORDER_ACTIVE = 0x56F3E4C3;

            TEXT_PRIMARY = 0xFFD9C08C;
            TEXT_SECONDARY = 0xA8B8C8BC;
            TEXT_ON_LIGHT = 0xFFF3E4C3;
            TEXT_DARK_PRIMARY = 0xFFF3E4C3;
            TEXT_DARK_SECONDARY = 0xC2D9C08C;
            TEXT_ON_ACCENT = 0xFFFFF8EB;
            DIVIDER = 0x24D9C08C;

            CLIMATE_HEAT_PILL_BG = 0x33C04E49;
            CLIMATE_HEAT_PILL_FG = 0xFFF2A5A0;
            CLIMATE_COOL_PILL_BG = 0x3351828E;
            CLIMATE_COOL_PILL_FG = 0xFFA4D5E0;

            NAV_BG = 0xE013211B;
            NAV_BG_TOP = 0xE5182922;
            NAV_BG_BOT = 0xDA0E1A15;
            NAV_BORDER = 0x2BD9C08C;
            NAV_BORDER_TOP = 0x38D9C08C;
            NAV_BORDER_BOT = 0x12D9C08C;
            NAV_ACTIVE_BG = 0xFF2B4439;
            NAV_ACTIVE_BG_TOP = 0xFF314D40;
            NAV_ACTIVE_BG_BOT = 0xFF22372E;
            NAV_ACTIVE_BORDER = 0x4DF3E4C3;
            NAV_ACTIVE_BORDER_BOT = 0x1AD9C08C;
            NAV_TEXT_ACTIVE = 0xFFF3E4C3;
            NAV_TEXT_INACTIVE = 0x9ED9C08C;
            NAV_COLLAPSED_ICON = 0xFFF3E4C3;
            NAV_DOT_ACTIVE = 0xFFD6A654;
            NAV_DOT_ON_ACTIVE_PILL = 0xFFF3E4C3;
            NAV_HINT = 0x66D9C08C;
            NAV_SHADOW = 0x48000000;

            CC_GRABBER = 0x40D9C08C;
            OVERVIEW_RADAR_IDLE = 0x45D9C08C;
            OVERVIEW_RADAR_ACTIVE = 0xFFD6A654;
            TOUCH_LIGHT_INK = 0x001B2E26;
        }
    }

    private static void applyWine(boolean night) {
        if (!night) {
            BG_SCREEN = 0xFF9E4B45;
            BG_SCREEN_BOT = 0xFF873C37;
            TOP_SCRIM_TOP = 0xED9E4B45;
            TOP_SCRIM_MID = 0xBD9E4B45;
            TOP_SCRIM_BOT = 0x009E4B45;

            HEADER_BG = 0xFF813934;
            HEADER_PILL_BG = 0xFF813934;
            HEADER_PILL_BORDER = 0x29FDF4EB;
            HEADER_PILL_ACTIVE_BG = 0xFFF6EDE4;
            HEADER_PILL_ACTIVE_BORDER = 0x474A1D1B;
            POPOVER_BG = 0xFA8B3F3A;
            POPOVER_BORDER = 0x33FDF4EB;

            CARD_OFF = 0xFF813934;
            CARD_OFF_PRESSED = 0xFF74322D;
            CARD_ON_WHITE = 0xFFF6EDE4;
            CARD_LIGHT_ON = 0xFFF6EDE4;
            CARD_LIGHT_BASE_ON = 0xFFEDE0D3;
            CARD_LIGHT_FILL = 0xFFF9E6C4;
            CARD_LIGHT_FILL_ON = 0xFFF8E3BE;
            CARD_LIGHT_EDGE = 0xFFC88730;
            BADGE_LIGHT_ON = 0xFFC88730;
            CARD_COVER_FILL_ON = 0xFFE2EAE3;
            CARD_COVER_EDGE = 0xFF3E6B53;
            BADGE_COVER_ON = 0xFF3E6B53;
            CARD_HEAT_FILL_ON = 0xFFF4D5CC;
            CARD_COOL_FILL_ON = 0xFFE2ECE8;
            CARD_MEDIA_FILL_ON = 0xFFEDE1DC;
            CARD_APPLIANCE_FILL_ON = 0xFFEFE4DA;
            MODAL_SCRIM_DARK = 0x8F210A09;
            OVERVIEW_SCRIM = 0x6B210A09;
            CARD_ACCENT_ON = 0xFFF6EDE4;
            CARD_UNAVAILABLE = 0x80813934;

            RIM_OFF_TOP = 0x24FFF4EA;
            RIM_OFF_BOTTOM = 0x18381311;
            RIM_ON_TOP = 0x70FFFDFA;
            RIM_ON_BOTTOM = 0x1A4A1D1B;

            ICON_CIRCLE_OFF = 0x26FDF4EB;
            ICON_CIRCLE_ON = 0xFFC88730;
            ICON_SLOT_OFF = 0xFF71302B;
            ICON_SLOT_ON = 0xFFEADCD0;
            ICON_ON_ACCENT = 0xFFFFF9F2;

            BADGE_LIGHT = 0xFFC88730;
            BADGE_COVER = 0xFF3E6B53;
            BADGE_CLIMATE = 0xFF4A756A;
            BADGE_HEAT = 0xFFB53D2E;
            BADGE_APPLIANCE = 0xFF8C5A44;
            BADGE_PAUSED = 0xFFC97834;
            BADGE_SECURITY = 0xFF3E6B53;
            BADGE_MEDIA = 0xFF6E443E;
            BADGE_NEUTRAL = 0xFF7D5A54;
            ALERT_RED = 0xFF6B1818;

            PILL_OFF = 0x24FDF4EB;
            PILL_PRESSED = 0x38FDF4EB;
            PILL_ON = 0xFFC88730;
            PILL_LIGHT_ON = 0xFFC88730;
            PILL_ON_LIGHT_CARD = 0x184A1D1B;
            PILL_BORDER = 0x2AFDF4EB;
            PILL_BORDER_ACTIVE = 0x4D4A1D1B;

            TEXT_PRIMARY = 0xFFFDF4EB;
            TEXT_SECONDARY = 0xC7FDEADA;
            TEXT_ON_LIGHT = 0xFF4A1D1B;
            TEXT_DARK_PRIMARY = 0xFF4A1D1B;
            TEXT_DARK_SECONDARY = 0xCC703834;
            TEXT_ON_ACCENT = 0xFFFFF9F2;
            DIVIDER = 0x28FDF4EB;

            CLIMATE_HEAT_PILL_BG = 0x24B53D2E;
            CLIMATE_HEAT_PILL_FG = 0xFF8C281C;
            CLIMATE_COOL_PILL_BG = 0x224A756A;
            CLIMATE_COOL_PILL_FG = 0xFF2A5248;

            NAV_BG = 0xE6F6EDE4;
            NAV_BG_TOP = 0xEBFAF3EC;
            NAV_BG_BOT = 0xE0EDE0D4;
            NAV_BORDER = 0x2A4A1D1B;
            NAV_BORDER_TOP = 0x75FFFDFA;
            NAV_BORDER_BOT = 0x224A1D1B;
            NAV_ACTIVE_BG = 0xFF4A1D1B;
            NAV_ACTIVE_BG_TOP = 0xFF562320;
            NAV_ACTIVE_BG_BOT = 0xFF3D1614;
            NAV_ACTIVE_BORDER = 0x33FDF4EB;
            NAV_ACTIVE_BORDER_BOT = 0x14FDF4EB;
            NAV_TEXT_ACTIVE = 0xFFFDF4EB;
            NAV_TEXT_INACTIVE = 0xBD4A1D1B;
            NAV_COLLAPSED_ICON = 0xFF4A1D1B;
            NAV_DOT_ACTIVE = 0xFFC88730;
            NAV_DOT_ON_ACTIVE_PILL = 0xFFE8B96A;
            NAV_HINT = 0x80FDF4EB;
            NAV_SHADOW = 0x32210A09;

            CC_GRABBER = 0x45FDF4EB;
            OVERVIEW_RADAR_IDLE = 0x4DFDF4EB;
            OVERVIEW_RADAR_ACTIVE = 0xFFE8BE72;
            TOUCH_LIGHT_INK = 0x004A1D1B;
        } else {
            BG_SCREEN = 0xFF170B0C;
            BG_SCREEN_BOT = 0xFF100708;
            TOP_SCRIM_TOP = 0xF0170B0C;
            TOP_SCRIM_MID = 0xC4170B0C;
            TOP_SCRIM_BOT = 0x00170B0C;

            HEADER_BG = 0xFF261315;
            HEADER_PILL_BG = 0xFF261315;
            HEADER_PILL_BORDER = 0x24E5B596;
            HEADER_PILL_ACTIVE_BG = 0xFF3E2023;
            HEADER_PILL_ACTIVE_BORDER = 0x62E5B596;
            POPOVER_BG = 0xF71E0F11;
            POPOVER_BORDER = 0x2BE5B596;

            CARD_OFF = 0xFF261315;
            CARD_OFF_PRESSED = 0xFF321A1D;
            CARD_ON_WHITE = 0xFF3E2023;
            CARD_LIGHT_ON = 0xFF3E2023;
            CARD_LIGHT_BASE_ON = 0xFF31191C;
            CARD_LIGHT_FILL = 0xFF472E1D;
            CARD_LIGHT_FILL_ON = 0xFF4F3420;
            CARD_LIGHT_EDGE = 0xFFDF9D5B;
            BADGE_LIGHT_ON = 0xFFD69747;
            CARD_COVER_FILL_ON = 0xFF24342D;
            CARD_COVER_EDGE = 0xFF8EB5A1;
            BADGE_COVER_ON = 0xFF4C7D64;
            CARD_HEAT_FILL_ON = 0xFF4F2122;
            CARD_COOL_FILL_ON = 0xFF233632;
            CARD_MEDIA_FILL_ON = 0xFF422625;
            CARD_APPLIANCE_FILL_ON = 0xFF3F2722;
            MODAL_SCRIM_DARK = 0xBD090304;
            OVERVIEW_SCRIM = 0x8C090304;
            CARD_ACCENT_ON = 0xFF3E2023;
            CARD_UNAVAILABLE = 0x80261315;

            RIM_OFF_TOP = 0x24E5B596;
            RIM_OFF_BOTTOM = 0x0AE5B596;
            RIM_ON_TOP = 0x44F7DFCC;
            RIM_ON_BOTTOM = 0x14E5B596;

            ICON_CIRCLE_OFF = 0x21E5B596;
            ICON_CIRCLE_ON = 0xFFD69747;
            ICON_SLOT_OFF = 0xFF321A1D;
            ICON_SLOT_ON = 0xFF522D31;
            ICON_ON_ACCENT = 0xFFFFF7F0;

            BADGE_LIGHT = 0xFFD69747;
            BADGE_COVER = 0xFF4C7D64;
            BADGE_CLIMATE = 0xFF558277;
            BADGE_HEAT = 0xFFC75447;
            BADGE_APPLIANCE = 0xFFA16E57;
            BADGE_PAUSED = 0xFFD68B49;
            BADGE_SECURITY = 0xFF4C7D64;
            BADGE_MEDIA = 0xFF8A5B54;
            BADGE_NEUTRAL = 0xFF7A5B5A;
            ALERT_RED = 0xFFFF7B73;

            PILL_OFF = 0xFF30191C;
            PILL_PRESSED = 0xFF412327;
            PILL_ON = 0xFFD69747;
            PILL_LIGHT_ON = 0xFFD69747;
            PILL_ON_LIGHT_CARD = 0x24F7DFCC;
            PILL_BORDER = 0x24E5B596;
            PILL_BORDER_ACTIVE = 0x58F7DFCC;

            TEXT_PRIMARY = 0xFFE5B596;
            TEXT_SECONDARY = 0xA3E5B596;
            TEXT_ON_LIGHT = 0xFFF7DFCC;
            TEXT_DARK_PRIMARY = 0xFFF7DFCC;
            TEXT_DARK_SECONDARY = 0xC2E5B596;
            TEXT_ON_ACCENT = 0xFFFFF7F0;
            DIVIDER = 0x26E5B596;

            CLIMATE_HEAT_PILL_BG = 0x33C75447;
            CLIMATE_HEAT_PILL_FG = 0xFFF5ABA3;
            CLIMATE_COOL_PILL_BG = 0x33558277;
            CLIMATE_COOL_PILL_FG = 0xFFA5D9CC;

            NAV_BG = 0xE0261315;
            NAV_BG_TOP = 0xE52E171A;
            NAV_BG_BOT = 0xDA1D0E10;
            NAV_BORDER = 0x2BE5B596;
            NAV_BORDER_TOP = 0x38E5B596;
            NAV_BORDER_BOT = 0x12E5B596;
            NAV_ACTIVE_BG = 0xFF4F292D;
            NAV_ACTIVE_BG_TOP = 0xFF582E33;
            NAV_ACTIVE_BG_BOT = 0xFF412124;
            NAV_ACTIVE_BORDER = 0x50F7DFCC;
            NAV_ACTIVE_BORDER_BOT = 0x1AE5B596;
            NAV_TEXT_ACTIVE = 0xFFF7DFCC;
            NAV_TEXT_INACTIVE = 0x9EE5B596;
            NAV_COLLAPSED_ICON = 0xFFF7DFCC;
            NAV_DOT_ACTIVE = 0xFFDF9D5B;
            NAV_DOT_ON_ACTIVE_PILL = 0xFFF7DFCC;
            NAV_HINT = 0x66E5B596;
            NAV_SHADOW = 0x45000000;

            CC_GRABBER = 0x40E5B596;
            OVERVIEW_RADAR_IDLE = 0x45E5B596;
            OVERVIEW_RADAR_ACTIVE = 0xFFDF9D5B;
            TOUCH_LIGHT_INK = 0x004A1D1B;
        }
    }

    private static void applyFrost(boolean night) {
        if (!night) {
            BG_SCREEN = 0xFFC5D1DA;
            BG_SCREEN_BOT = 0xFFB4C3CF;
            TOP_SCRIM_TOP = 0xEDC5D1DA;
            TOP_SCRIM_MID = 0xBDC5D1DA;
            TOP_SCRIM_BOT = 0x00C5D1DA;

            HEADER_BG = 0xFFACBCCB;
            HEADER_PILL_BG = 0xFFACBCCB;
            HEADER_PILL_BORDER = 0x221D2C3A;
            HEADER_PILL_ACTIVE_BG = 0xFFF7F9FB;
            HEADER_PILL_ACTIVE_BORDER = 0x3D1D2C3A;
            POPOVER_BG = 0xFAC1CED8;
            POPOVER_BORDER = 0x301D2C3A;

            CARD_OFF = 0xFFACBCCB;
            CARD_OFF_PRESSED = 0xFF9EB0C1;
            CARD_ON_WHITE = 0xFFF7F9FB;
            CARD_LIGHT_ON = 0xFFF7F9FB;
            CARD_LIGHT_BASE_ON = 0xFFEBF0F4;
            CARD_LIGHT_FILL = 0xFFF6EBD5;
            CARD_LIGHT_FILL_ON = 0xFFF5E8CE;
            CARD_LIGHT_EDGE = 0xFFC4842D;
            BADGE_LIGHT_ON = 0xFFC4842D;
            CARD_COVER_FILL_ON = 0xFFDCEBE6;
            CARD_COVER_EDGE = 0xFF3D7061;
            BADGE_COVER_ON = 0xFF3D7061;
            CARD_HEAT_FILL_ON = 0xFFF3DFDA;
            CARD_COOL_FILL_ON = 0xFFDFECF4;
            CARD_MEDIA_FILL_ON = 0xFFE8ECF2;
            CARD_APPLIANCE_FILL_ON = 0xFFE6EDF2;
            MODAL_SCRIM_DARK = 0x850F1A24;
            OVERVIEW_SCRIM = 0x620F1A24;
            CARD_ACCENT_ON = 0xFFF7F9FB;
            CARD_UNAVAILABLE = 0x80ACBCCB;

            RIM_OFF_TOP = 0x3DFFFFFF;
            RIM_OFF_BOTTOM = 0x161D2C3A;
            RIM_ON_TOP = 0x88FFFFFF;
            RIM_ON_BOTTOM = 0x1A1D2C3A;

            ICON_CIRCLE_OFF = 0x1C1D2C3A;
            ICON_CIRCLE_ON = 0xFFC4842D;
            ICON_SLOT_OFF = 0x181D2C3A;
            ICON_SLOT_ON = 0xFFE4ECF2;
            ICON_ON_ACCENT = 0xFFFFFFFF;

            BADGE_LIGHT = 0xFFC4842D;
            BADGE_COVER = 0xFF3D7061;
            BADGE_CLIMATE = 0xFF3B7696;
            BADGE_HEAT = 0xFFB83E3A;
            BADGE_APPLIANCE = 0xFF4D6A82;
            BADGE_PAUSED = 0xFFC47A2E;
            BADGE_SECURITY = 0xFF3D7856;
            BADGE_MEDIA = 0xFF5C677D;
            BADGE_NEUTRAL = 0xFF5D7082;
            ALERT_RED = 0xFFB83E3A;

            PILL_OFF = 0x1C1D2C3A;
            PILL_PRESSED = 0x301D2C3A;
            PILL_ON = 0xFFC4842D;
            PILL_LIGHT_ON = 0xFFC4842D;
            PILL_ON_LIGHT_CARD = 0x15192633;
            PILL_BORDER = 0x221D2C3A;
            PILL_BORDER_ACTIVE = 0x451D2C3A;

            TEXT_PRIMARY = 0xFF1D2C3A;
            TEXT_SECONDARY = 0xBD26394A;
            TEXT_ON_LIGHT = 0xFF192633;
            TEXT_DARK_PRIMARY = 0xFF192633;
            TEXT_DARK_SECONDARY = 0xCC445A6E;
            TEXT_ON_ACCENT = 0xFFFFFFFF;
            DIVIDER = 0x201D2C3A;

            CLIMATE_HEAT_PILL_BG = 0x22B83E3A;
            CLIMATE_HEAT_PILL_FG = 0xFF8F2724;
            CLIMATE_COOL_PILL_BG = 0x223B7696;
            CLIMATE_COOL_PILL_FG = 0xFF23526B;

            NAV_BG = 0xE6F7F9FB;
            NAV_BG_TOP = 0xEBFAFCFE;
            NAV_BG_BOT = 0xE0EBF0F5;
            NAV_BORDER = 0x261D2C3A;
            NAV_BORDER_TOP = 0x85FFFFFF;
            NAV_BORDER_BOT = 0x201D2C3A;
            NAV_ACTIVE_BG = 0xFF1D2C3A;
            NAV_ACTIVE_BG_TOP = 0xFF243647;
            NAV_ACTIVE_BG_BOT = 0xFF16222E;
            NAV_ACTIVE_BORDER = 0x36F7F9FB;
            NAV_ACTIVE_BORDER_BOT = 0x14F7F9FB;
            NAV_TEXT_ACTIVE = 0xFFF7F9FB;
            NAV_TEXT_INACTIVE = 0xB81D2C3A;
            NAV_COLLAPSED_ICON = 0xFF1D2C3A;
            NAV_DOT_ACTIVE = 0xFFC4842D;
            NAV_DOT_ON_ACTIVE_PILL = 0xFFE3A74F;
            NAV_HINT = 0x731D2C3A;
            NAV_SHADOW = 0x221D2C3A;

            CC_GRABBER = 0x401D2C3A;
            OVERVIEW_RADAR_IDLE = 0x451D2C3A;
            OVERVIEW_RADAR_ACTIVE = 0xFFC4842D;
            TOUCH_LIGHT_INK = 0x00192633;
        } else {
            BG_SCREEN = 0xFF0B111A;
            BG_SCREEN_BOT = 0xFF070C12;
            TOP_SCRIM_TOP = 0xF00B111A;
            TOP_SCRIM_MID = 0xC40B111A;
            TOP_SCRIM_BOT = 0x000B111A;

            HEADER_BG = 0xFF141F2D;
            HEADER_PILL_BG = 0xFF141F2D;
            HEADER_PILL_BORDER = 0x24C8D8E8;
            HEADER_PILL_ACTIVE_BG = 0xFF223347;
            HEADER_PILL_ACTIVE_BORDER = 0x5CC8D8E8;
            POPOVER_BG = 0xF7101926;
            POPOVER_BORDER = 0x2BC8D8E8;

            CARD_OFF = 0xFF141F2D;
            CARD_OFF_PRESSED = 0xFF1D2C3E;
            CARD_ON_WHITE = 0xFF223347;
            CARD_LIGHT_ON = 0xFF223347;
            CARD_LIGHT_BASE_ON = 0xFF1A2838;
            CARD_LIGHT_FILL = 0xFF382E1E;
            CARD_LIGHT_FILL_ON = 0xFF3E3321;
            CARD_LIGHT_EDGE = 0xFFE2AC5C;
            BADGE_LIGHT_ON = 0xFFDCA34B;
            CARD_COVER_FILL_ON = 0xFF1C3536;
            CARD_COVER_EDGE = 0xFF8BC4B4;
            BADGE_COVER_ON = 0xFF4C8A78;
            CARD_HEAT_FILL_ON = 0xFF3D2124;
            CARD_COOL_FILL_ON = 0xFF1B3347;
            CARD_MEDIA_FILL_ON = 0xFF252E3F;
            CARD_APPLIANCE_FILL_ON = 0xFF1E2F42;
            MODAL_SCRIM_DARK = 0xBD04080E;
            OVERVIEW_SCRIM = 0x8C04080E;
            CARD_ACCENT_ON = 0xFF223347;
            CARD_UNAVAILABLE = 0x80141F2D;

            RIM_OFF_TOP = 0x24C8D8E8;
            RIM_OFF_BOTTOM = 0x0AC8D8E8;
            RIM_ON_TOP = 0x42EBF2F8;
            RIM_ON_BOTTOM = 0x14C8D8E8;

            ICON_CIRCLE_OFF = 0x21C8D8E8;
            ICON_CIRCLE_ON = 0xFFDCA34B;
            ICON_SLOT_OFF = 0xFF1B293A;
            ICON_SLOT_ON = 0xFF2E435C;
            ICON_ON_ACCENT = 0xFFFFFFFF;

            BADGE_LIGHT = 0xFFDCA34B;
            BADGE_COVER = 0xFF4C8A78;
            BADGE_CLIMATE = 0xFF4E8FB3;
            BADGE_HEAT = 0xFFCC5A54;
            BADGE_APPLIANCE = 0xFF6385A3;
            BADGE_PAUSED = 0xFFD49246;
            BADGE_SECURITY = 0xFF4D8E69;
            BADGE_MEDIA = 0xFF7886A1;
            BADGE_NEUTRAL = 0xFF64798F;
            ALERT_RED = 0xFFDF6860;

            PILL_OFF = 0xFF1A2839;
            PILL_PRESSED = 0xFF25384F;
            PILL_ON = 0xFFDCA34B;
            PILL_LIGHT_ON = 0xFFDCA34B;
            PILL_ON_LIGHT_CARD = 0x24EBF2F8;
            PILL_BORDER = 0x24C8D8E8;
            PILL_BORDER_ACTIVE = 0x54EBF2F8;

            TEXT_PRIMARY = 0xFFC8D8E8;
            TEXT_SECONDARY = 0xA8B0C6DC;
            TEXT_ON_LIGHT = 0xFFEBF2F8;
            TEXT_DARK_PRIMARY = 0xFFEBF2F8;
            TEXT_DARK_SECONDARY = 0xC2C4D6E8;
            TEXT_ON_ACCENT = 0xFFFFFFFF;
            DIVIDER = 0x24C8D8E8;

            CLIMATE_HEAT_PILL_BG = 0x33CC5A54;
            CLIMATE_HEAT_PILL_FG = 0xFFF5ABA6;
            CLIMATE_COOL_PILL_BG = 0x334E8FB3;
            CLIMATE_COOL_PILL_FG = 0xFFA6D9F2;

            NAV_BG = 0xE0141F2D;
            NAV_BG_TOP = 0xE51A2738;
            NAV_BG_BOT = 0xDA0F1824;
            NAV_BORDER = 0x2BC8D8E8;
            NAV_BORDER_TOP = 0x38C8D8E8;
            NAV_BORDER_BOT = 0x12C8D8E8;
            NAV_ACTIVE_BG = 0xFF2C4159;
            NAV_ACTIVE_BG_TOP = 0xFF334B66;
            NAV_ACTIVE_BG_BOT = 0xFF23354A;
            NAV_ACTIVE_BORDER = 0x4DEBF2F8;
            NAV_ACTIVE_BORDER_BOT = 0x1AC8D8E8;
            NAV_TEXT_ACTIVE = 0xFFEBF2F8;
            NAV_TEXT_INACTIVE = 0x9EC8D8E8;
            NAV_COLLAPSED_ICON = 0xFFEBF2F8;
            NAV_DOT_ACTIVE = 0xFFE2AC5C;
            NAV_DOT_ON_ACTIVE_PILL = 0xFFEBF2F8;
            NAV_HINT = 0x66C8D8E8;
            NAV_SHADOW = 0x48000000;

            CC_GRABBER = 0x40C8D8E8;
            OVERVIEW_RADAR_IDLE = 0x45C8D8E8;
            OVERVIEW_RADAR_ACTIVE = 0xFFE2AC5C;
            TOUCH_LIGHT_INK = 0x00192633;
        }
    }

    public static float innerRadius(float padDp) {
        return Math.max(4f, CARD_RADIUS_DP - padDp);
    }

    public static int lightFillFor(int badgeColor) {
        if (badgeColor == BADGE_LIGHT || badgeColor == BADGE_LIGHT_ON) {
            return CARD_LIGHT_FILL_ON;
        }
        if (badgeColor == BADGE_COVER || badgeColor == BADGE_COVER_ON) {
            return CARD_COVER_FILL_ON;
        }
        if (badgeColor == BADGE_CLIMATE) {
            return CARD_COOL_FILL_ON;
        }
        if (badgeColor == BADGE_HEAT) {
            return CARD_HEAT_FILL_ON;
        }
        if (badgeColor == BADGE_MEDIA) {
            return CARD_MEDIA_FILL_ON;
        }
        return CARD_APPLIANCE_FILL_ON;
    }

    public static int brightEdgeFor(int badgeColor) {
        if (badgeColor == BADGE_LIGHT || badgeColor == BADGE_LIGHT_ON || badgeColor == BADGE_HEAT) {
            return CARD_LIGHT_EDGE;
        }
        if (badgeColor == BADGE_COVER || badgeColor == BADGE_COVER_ON || badgeColor == BADGE_CLIMATE) {
            return CARD_COVER_EDGE;
        }
        if (badgeColor == BADGE_MEDIA) {
            return BADGE_MEDIA;
        }
        return BADGE_APPLIANCE;
    }

    public static int textOnColor(int bgColor) {
        int r = (bgColor >>> 16) & 0xFF;
        int g = (bgColor >>> 8) & 0xFF;
        int b = bgColor & 0xFF;
        double lum = 0.299 * r + 0.587 * g + 0.114 * b;
        return lum > 165.0 ? TEXT_DARK_PRIMARY : TEXT_ON_ACCENT;
    }

    public static int sliderFillFor(int badgeColor) {
        return (badgeColor & 0x00FFFFFF) | 0x42000000;
    }

    public static int badgeColorFor(String entityId, String title) {
        String eid = entityId != null ? entityId : "";
        String nm = title != null ? title : "";
        if (eid.startsWith("light.") || nm.contains("灯") || nm.contains("照明")) {
            return BADGE_LIGHT;
        }
        if (eid.startsWith("cover.") || nm.contains("窗帘")) {
            return BADGE_COVER;
        }
        if (eid.startsWith("lock.") || nm.contains("门锁")) {
            return BADGE_SECURITY;
        }
        if (eid.startsWith("climate.") || nm.contains("空调") || nm.contains("电热毯")) {
            return nm.contains("电热毯") ? BADGE_HEAT : BADGE_CLIMATE;
        }
        if (eid.startsWith("water_heater.") || nm.contains("热水器")) {
            return BADGE_HEAT;
        }
        if (eid.startsWith("fan.") || nm.contains("净化器") || nm.contains("净烟机") || nm.contains("风扇")) {
            return BADGE_CLIMATE;
        }
        if (eid.startsWith("media_player.") || nm.contains("电视") || nm.contains("音箱") || nm.contains("投影")) {
            return BADGE_MEDIA;
        }
        return BADGE_APPLIANCE;
    }

    public static int dp(Context ctx, float dp) {
        return Math.round(dp * ctx.getResources().getDisplayMetrics().density);
    }

    public static float dpf(Context ctx, float dp) {
        return dp * ctx.getResources().getDisplayMetrics().density;
    }

    public static GradientDrawable pill(int fillColor, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fillColor);
        d.setCornerRadius(radiusPx);
        return d;
    }

    public static GradientDrawable borderedPill(int fillColor, int strokeColor, int strokePx, float radiusPx) {
        GradientDrawable d = pill(fillColor, radiusPx);
        d.setStroke(strokePx, strokeColor);
        return d;
    }

    private Theme() {}
}
