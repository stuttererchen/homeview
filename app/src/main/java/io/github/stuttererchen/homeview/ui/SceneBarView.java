package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import io.github.stuttererchen.homeview.PanelProfile;
import io.github.stuttererchen.homeview.ha.EntityAutoDiscovery;
import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Generic Apple HomeView "场景 ›" strip for the home page:
 * - Renders up to 4 scenes from PanelProfile.scenes if configured, or auto-discovers
 *   Home Assistant scene.* (or script.*) entities directly from StateStore.
 * - Hides cleanly when no scenes exist in Home Assistant.
 */
public final class SceneBarView extends LinearLayout implements StateStore.GlobalListener {
    private static final int MAX_SCENES = 4;
    private static final long OPTIMISTIC_FLASH_MS = 2200L;

    private static final class SceneItem {
        final String entityId;
        final String name;
        final String icon;
        final int accentColor;

        SceneItem(String entityId, String name, String icon, int accentColor) {
            this.entityId = entityId;
            this.name = name;
            this.icon = icon;
            this.accentColor = accentColor;
        }
    }

    private static final class SceneHolder {
        final SceneItem item;
        final GlassDrawable cardBg;
        final GradientDrawable iconCircleBg;
        final View iconBox;
        final MdiIcons.IconView iconView;
        final TextView titleView;
        final GlassTouchEffect glassTouch;
        final MotionHelper.ColorTransition colorAnim = new MotionHelper.ColorTransition();
        int lastBgColor = Theme.CARD_OFF;
        int lastCircleColor = Theme.ICON_CIRCLE_OFF;
        long flashUntilMs = 0L;

        SceneHolder(SceneItem item, GlassDrawable cardBg, GradientDrawable iconCircleBg,
                    View iconBox, MdiIcons.IconView iconView, TextView titleView,
                    GlassTouchEffect glassTouch) {
            this.item = item;
            this.cardBg = cardBg;
            this.iconCircleBg = iconCircleBg;
            this.iconBox = iconBox;
            this.iconView = iconView;
            this.titleView = titleView;
            this.glassTouch = glassTouch;
        }
    }

    private final StateStore store;
    private final HaWebSocketClient ws;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final LinearLayout row;
    private final List<SceneHolder> holders = new ArrayList<>();
    private String lastSignature = "";

    private final Runnable settleRunnable = new Runnable() {
        @Override
        public void run() {
            refreshVisuals();
        }
    };

    public SceneBarView(final Context ctx, final StateStore store, final HaWebSocketClient ws) {
        super(ctx);
        this.store = store;
        this.ws = ws;
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);

        TextView hdr = new TextView(ctx);
        hdr.setText("场景 ›");
        hdr.setTextColor(Theme.TEXT_SECONDARY);
        hdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        hdr.setTypeface(Fonts.semibold(ctx));
        hdr.setPadding(Theme.dp(ctx, 2), Theme.dp(ctx, 2), 0, Theme.dp(ctx, 6));
        addView(hdr, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        row = new LinearLayout(ctx);
        row.setOrientation(HORIZONTAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, Theme.dp(ctx, 56)));

        rebuildIfNeeded();
        if (store != null) {
            store.addGlobalListener(this);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        handler.removeCallbacks(settleRunnable);
        if (store != null) {
            store.removeGlobalListener(this);
        }
        for (SceneHolder h : holders) {
            h.colorAnim.cancel();
            if (h.glassTouch != null) h.glassTouch.cancelImmediate();
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void onStatesReplaced() {
        rebuildIfNeeded();
    }

    @Override
    public void onStateUpdated(String entityId, EntityState state) {
        if (entityId != null && (entityId.startsWith("scene.") || entityId.startsWith("script."))) {
            rebuildIfNeeded();
        }
    }

    private void rebuildIfNeeded() {
        Context ctx = getContext();
        List<SceneItem> items = resolveScenes(ctx, store);
        StringBuilder sig = new StringBuilder();
        for (SceneItem it : items) {
            sig.append(it.entityId).append('|').append(it.name).append(';');
        }
        String newSig = sig.toString();
        if (newSig.equals(lastSignature)) {
            refreshVisuals();
            return;
        }
        lastSignature = newSig;

        for (SceneHolder h : holders) {
            h.colorAnim.cancel();
            if (h.glassTouch != null) h.glassTouch.cancelImmediate();
        }
        holders.clear();
        row.removeAllViews();

        if (items.isEmpty()) {
            setVisibility(GONE);
            return;
        }
        setVisibility(VISIBLE);
        row.setWeightSum((float) items.size());

        int gap = Theme.dp(ctx, 10);
        for (int i = 0; i < items.size(); i++) {
            addSceneTile(ctx, items.get(i), i > 0 ? gap : 0);
        }
        refreshVisuals();
    }

    private static List<SceneItem> resolveScenes(Context ctx, StateStore store) {
        List<SceneItem> out = new ArrayList<>();
        PanelProfile profile = PanelProfile.get(ctx);
        int[] defaultAccents = {
                Theme.BADGE_MEDIA,
                Theme.BADGE_LIGHT,
                0xFFE09F42,
                Theme.BADGE_SECURITY
        };

        if (profile != null && !profile.scenes.isEmpty()) {
            for (int i = 0; i < profile.scenes.size() && out.size() < MAX_SCENES; i++) {
                PanelProfile.SceneBinding sb = profile.scenes.get(i);
                EntityState st = store != null ? store.get(sb.entityId) : null;
                String name = !sb.name.isEmpty() ? sb.name
                        : (st != null && !st.friendlyName().isEmpty() ? st.friendlyName() : sb.entityId);
                String icon = !sb.icon.isEmpty() ? sb.icon : guessSceneIcon(name, st);
                int accent = accentForKey(sb.accent, defaultAccents[i % defaultAccents.length]);
                out.add(new SceneItem(sb.entityId, name, icon, accent));
            }
            return out;
        }

        List<EntityState> discovered = EntityAutoDiscovery.findScenes(store);
        for (int i = 0; i < discovered.size() && out.size() < MAX_SCENES; i++) {
            EntityState st = discovered.get(i);
            String name = st.friendlyName();
            if (name.isEmpty()) name = st.entityId;
            out.add(new SceneItem(st.entityId, name, guessSceneIcon(name, st), defaultAccents[i % defaultAccents.length]));
        }
        return out;
    }

    private static String guessSceneIcon(String name, EntityState st) {
        if (st != null) {
            String attrIcon = st.attributes.optString("icon", "").trim();
            if (!attrIcon.isEmpty()) return attrIcon;
        }
        String n = name != null ? name.toLowerCase() : "";
        if (n.contains("影") || n.contains("movie") || n.contains("cinema")) return "mdi:movie-open-star-outline";
        if (n.contains("餐") || n.contains("饭") || n.contains("din")) return "mdi:silverware-fork-knife";
        if (n.contains("睡") || n.contains("晚") || n.contains("night") || n.contains("sleep")) return "mdi:weather-night";
        if (n.contains("出门") || n.contains("离家") || n.contains("away")) return "mdi:door-open";
        if (n.contains("回家") || n.contains("home") || n.contains("arrive")) return "mdi:home-heart";
        if (n.contains("客厅") || n.contains("living")) return "mdi:sofa";
        return "mdi:palette-outline";
    }

    private static int accentForKey(String key, int fallback) {
        if (key == null || key.isEmpty()) return fallback;
        switch (key.toLowerCase()) {
            case "media": return Theme.BADGE_MEDIA;
            case "warm":
            case "light": return Theme.BADGE_LIGHT;
            case "dining": return 0xFFE09F42;
            case "away":
            case "security": return Theme.BADGE_SECURITY;
            case "sky":
            case "climate": return Theme.BADGE_CLIMATE;
            default: return fallback;
        }
    }

    private void addSceneTile(final Context ctx, final SceneItem item, int leftMarginPx) {
        LinearLayout tile = new LinearLayout(ctx);
        tile.setOrientation(HORIZONTAL);
        tile.setGravity(Gravity.CENTER_VERTICAL);
        tile.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 6), Theme.dp(ctx, 12), Theme.dp(ctx, 6));
        GlassDrawable cardBg = new GlassDrawable(ctx, false, Theme.CARD_OFF, Theme.dpf(ctx, Theme.CARD_RADIUS_DP));
        tile.setBackground(cardBg);

        int iconSize = Theme.dp(ctx, 34);
        FrameLayout iconBox = new FrameLayout(ctx);
        GradientDrawable iconBg = Theme.pill(Theme.ICON_CIRCLE_OFF, iconSize * 0.5f);
        iconBox.setBackground(iconBg);
        MdiIcons.IconView iv = new MdiIcons.IconView(ctx, item.icon, 24, Theme.TEXT_SECONDARY);
        iv.setActive(false);
        if (iv.isColorMode()) {
            iconBg.setColor(Theme.ICON_SLOT_OFF);
        }
        FrameLayout.LayoutParams ivlp = new FrameLayout.LayoutParams(iconSize, iconSize);
        ivlp.gravity = Gravity.CENTER;
        iconBox.addView(iv, ivlp);

        LayoutParams blp = new LayoutParams(iconSize, iconSize);
        blp.rightMargin = Theme.dp(ctx, 9);
        tile.addView(iconBox, blp);

        TextView tv = new TextView(ctx);
        tv.setText(item.name);
        tv.setTextColor(Theme.TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        tv.setTypeface(Fonts.semibold(ctx));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(tv, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        tile.setClickable(true);
        GlassTouchEffect glassTouch = MotionHelper.attachGlassPress(tile, Theme.dpf(ctx, Theme.CARD_RADIUS_DP), 0.965f);

        final SceneHolder holder = new SceneHolder(item, cardBg, iconBg, iconBox, iv, tv, glassTouch);
        if (iv.isColorMode()) {
            holder.lastCircleColor = Theme.ICON_SLOT_OFF;
        }
        holders.add(holder);

        tile.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ws == null || !ws.isConnected()) {
                    Toast.makeText(ctx, "Home Assistant 未连接", Toast.LENGTH_SHORT).show();
                    return;
                }
                holder.flashUntilMs = SystemClock.uptimeMillis() + OPTIMISTIC_FLASH_MS;
                refreshVisuals();
                MotionHelper.popView(holder.iconBox, 1.12f);
                ws.toggleEntity(item.entityId);
                Toast.makeText(ctx, "已执行：" + item.name, Toast.LENGTH_SHORT).show();
                handler.removeCallbacks(settleRunnable);
                handler.postDelayed(settleRunnable, OPTIMISTIC_FLASH_MS + 100L);
            }
        });

        LayoutParams lp = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f);
        lp.leftMargin = leftMarginPx;
        row.addView(tile, lp);
    }

    private void refreshVisuals() {
        long now = SystemClock.uptimeMillis();
        for (SceneHolder h : holders) {
            boolean lit = now < h.flashUntilMs;
            int targetBg = lit ? Theme.CARD_ON_WHITE : Theme.CARD_OFF;
            int targetCircle = h.iconView.isColorMode()
                    ? (lit ? Theme.ICON_SLOT_ON : Theme.ICON_SLOT_OFF)
                    : (lit ? h.item.accentColor : Theme.ICON_CIRCLE_OFF);
            h.iconView.setActive(lit);
            h.cardBg.setOn(lit);
            if (targetBg != h.lastBgColor || targetCircle != h.lastCircleColor) {
                h.colorAnim.animate(h.cardBg, h.lastBgColor, targetBg, h.iconCircleBg, h.lastCircleColor, targetCircle, 190L);
                h.lastBgColor = targetBg;
                h.lastCircleColor = targetCircle;
            }
            h.iconView.setColor(lit ? Theme.ICON_ON_ACCENT : Theme.TEXT_SECONDARY);
            h.titleView.setTextColor(lit ? Theme.TEXT_DARK_PRIMARY : Theme.TEXT_PRIMARY);
            if (h.glassTouch != null) {
                h.glassTouch.setLightSurface(lit && !Theme.isNight());
            }
        }
    }
}
