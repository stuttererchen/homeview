package io.github.stuttererchen.homeview.ui;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Generic Now Playing metadata resolver & Chinese TV/Media app name translator
 * for any Home Assistant media_player entity.
 */
public final class MediaNowPlayingHelper {

    public static final class NowPlayingInfo {
        public boolean activePlaying;
        public boolean activePaused;
        public String stateLabel = "--";
        public String contentSummary = "";
        public String detailBanner = "当前无播放媒体";
    }

    private static final Map<String, String> APP_NAME_CN = new HashMap<>();
    static {
        APP_NAME_CN.put("blbl.cat3399", "哔哩哔哩 (BBLL)");
        APP_NAME_CN.put("com.xiaodianshi.tv.yst", "云视听小电视");
        APP_NAME_CN.put("com.zentraedi.zspace.tv", "极空间");
        APP_NAME_CN.put("com.newtv.cboxtv", "央视频 TV");
        APP_NAME_CN.put("com.ktcp.video", "极光 TV");
        APP_NAME_CN.put("com.tencent.qqlivetv", "极光 TV");
        APP_NAME_CN.put("com.gitvdemo.video", "银河奇异果");
        APP_NAME_CN.put("com.cibn.tv", "酷喵影视");
        APP_NAME_CN.put("com.hunantv.license", "芒果 TV");
        APP_NAME_CN.put("app.orchard.tv", "Aerial 桌面");
        APP_NAME_CN.put("com.ktcp.launcher", "主页桌面");
        APP_NAME_CN.put("com.mitv.tvhome", "小米电视桌面");
        APP_NAME_CN.put("com.xiaomi.mitv.tvhome", "小米电视桌面");
        APP_NAME_CN.put("com.netflix.ninja", "Netflix");
        APP_NAME_CN.put("com.netflix.mediaclient", "Netflix");
        APP_NAME_CN.put("com.google.android.youtube.tv", "YouTube");
        APP_NAME_CN.put("com.liskovsoft.smarttubetv", "YouTube");
        APP_NAME_CN.put("org.xbmc.kodi", "Kodi");
        APP_NAME_CN.put("tv.emby.embyatv", "Emby");
        APP_NAME_CN.put("com.plexapp.android", "Plex");
        APP_NAME_CN.put("com.apple.tv", "Apple TV");
        APP_NAME_CN.put("apple tv", "Apple TV");
        APP_NAME_CN.put("spotify", "Spotify");
        APP_NAME_CN.put("apple music", "Apple Music");
    }

    private MediaNowPlayingHelper() {}

    public static List<String> companionEntitiesFor(String entityId) {
        return Collections.emptyList();
    }

    public static String translateAppName(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.isEmpty()) return "";
        int slash = s.indexOf('/');
        if (slash > 0) {
            s = s.substring(0, slash).trim();
        }
        String low = s.toLowerCase(Locale.US);
        if ("android".equals(low)
                || "com.android.systemui".equals(low)
                || "com.xiaomi.mitv.tvplayer".equals(low)
                || "com.android.tv.settings".equals(low)
                || "other".equals(low)
                || "unknown".equals(low)
                || "unavailable".equals(low)
                || "null".equals(low)) {
            return "";
        }
        String mapped = APP_NAME_CN.get(low);
        if (mapped != null) return mapped;
        if (s.contains("Activity") || s.contains("ExternalSourceActivity")) return "";
        return s;
    }

    private static String joinTitleArtist(EntityState st) {
        if (st == null) return "";
        String title = st.mediaTitle().trim();
        if (title.isEmpty() || "null".equalsIgnoreCase(title)) return "";
        String artist = st.mediaArtist().trim();
        if ("null".equalsIgnoreCase(artist)) artist = "";
        return artist.isEmpty() ? title : (title + " · " + artist);
    }

    private static boolean isPlaying(EntityState st) {
        return st != null && "playing".equalsIgnoreCase(st.state);
    }

    private static boolean isPaused(EntityState st) {
        return st != null && "paused".equalsIgnoreCase(st.state);
    }

    public static NowPlayingInfo resolve(StateStore store, String entityId) {
        NowPlayingInfo info = new NowPlayingInfo();
        EntityState st = store != null ? store.get(entityId) : null;
        if (st == null) return info;

        boolean unavail = st.isUnavailable();
        boolean on = !unavail && st.isOn();
        info.stateLabel = st.displayStateCn();

        if (!on) {
            info.activePlaying = false;
            info.activePaused = false;
            info.detailBanner = unavail ? "设备离线" : ("设备" + info.stateLabel);
            return info;
        }

        info.activePlaying = isPlaying(st);
        info.activePaused = isPaused(st);

        String ta = joinTitleArtist(st);
        if (!ta.isEmpty()) {
            info.contentSummary = ta;
            info.detailBanner = (info.activePlaying ? "正在播放：" : "当前媒体：") + ta;
            return info;
        }
        String app = translateAppName(st.appName());
        if (app.isEmpty()) app = translateAppName(st.appId());
        if (app.isEmpty()) app = translateAppName(st.attributes.optString("foreground_focus", ""));
        if (!app.isEmpty()) {
            info.contentSummary = app;
            info.detailBanner = (info.activePlaying ? "正在播放：" : "当前应用：") + app;
            return info;
        }
        String src = st.currentSource().trim();
        if (!src.isEmpty() && !"other".equalsIgnoreCase(src) && !"null".equalsIgnoreCase(src)) {
            info.contentSummary = src;
            info.detailBanner = "信号源：" + src;
            return info;
        }
        info.detailBanner = info.activePlaying ? "正在播放" : "当前无播放媒体";
        return info;
    }
}
