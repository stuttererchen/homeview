package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import io.github.stuttererchen.homeview.PanelProfile;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Builds responsive HomeView room pages + bottom nav bar specs from Home Assistant Lovelace JSON.
 * Supports both Bubble Card configs and standard HA Lovelace cards (sections, grid, stacks,
 * tile, light, thermostat, media-control, button, entities, heading), and automatically adapts
 * column count (3 columns on landscape/wide screens, 2 columns on portrait/compact panels).
 */
public final class DashboardBuilder {
    public static final class BuiltDashboard {
        public final List<View> pages;
        public final List<BottomNavBarView.TabSpec> tabs;

        public BuiltDashboard(List<View> pages, List<BottomNavBarView.TabSpec> tabs) {
            this.pages = pages;
            this.tabs = tabs;
        }
    }

    public static BuiltDashboard build(Context ctx, JSONObject config, StateStore store, HaWebSocketClient ws) {
        return build(ctx, config, store, ws, null, null);
    }

    public static BuiltDashboard build(Context ctx, JSONObject config, StateStore store, HaWebSocketClient ws,
                                     final Runnable onPageScrolled) {
        return build(ctx, config, store, ws, onPageScrolled, null);
    }

    public static BuiltDashboard build(Context ctx, JSONObject config, StateStore store, HaWebSocketClient ws,
                                     final Runnable onPageScrolled,
                                     final DeviceDetailOverlay.DetailOpener detailOpener) {
        List<View> pages = new ArrayList<>();
        List<BottomNavBarView.TabSpec> tabs = new ArrayList<>();
        JSONObject footerNav = null;

        JSONArray views = config != null ? config.optJSONArray("views") : null;
        if (views == null) return new BuiltDashboard(pages, tabs);

        PanelProfile profile = PanelProfile.get(ctx);

        for (int i = 0; i < views.length() && footerNav == null; i++) {
            JSONObject v = views.optJSONObject(i);
            if (v == null) continue;
            List<JSONObject> flat = flattenViewCards(v);
            for (JSONObject card : flat) {
                if ("horizontal-buttons-stack".equals(card.optString("card_type"))) {
                    footerNav = card;
                    break;
                }
            }
        }

        for (int i = 0; i < views.length(); i++) {
            JSONObject viewObj = views.optJSONObject(i);
            if (viewObj == null) continue;
            String title = viewObj.optString("title", "视图 " + (i + 1));
            String icon = viewObj.optString("icon", i == 0 ? "mdi:home" : "mdi:sofa");
            String navEntity = footerNav != null ? footerNav.optString((i + 1) + "_entity", "") : "";
            List<JSONObject> cards = flattenViewCards(viewObj);
            List<String> activeEntities = collectRoomActiveEntities(cards, navEntity, profile);
            tabs.add(new BottomNavBarView.TabSpec(title, icon, activeEntities));
            pages.add(buildSinglePage(ctx, cards, i == 0, store, ws, onPageScrolled, detailOpener));
        }
        return new BuiltDashboard(pages, tabs);
    }

    private static boolean isLightEntity(String eid, PanelProfile profile) {
        if (eid == null || eid.isEmpty()) return false;
        return eid.startsWith("light.") || (profile != null && profile.isLightSwitchOverride(eid));
    }

    private static List<String> collectRoomActiveEntities(List<JSONObject> cards, String fallbackEntity, PanelProfile profile) {
        List<String> lights = new ArrayList<>();
        List<String> media = new ArrayList<>();
        for (JSONObject card : cards) {
            if (card == null) continue;
            String ct = card.optString("card_type", "");
            if ("separator".equals(ct) || "horizontal-buttons-stack".equals(ct)) continue;
            String eid = card.optString("entity", "");
            if (eid.isEmpty()) continue;
            if (isLightEntity(eid, profile)) {
                if (!lights.contains(eid)) lights.add(eid);
            } else if (eid.startsWith("media_player.")) {
                if (!media.contains(eid)) media.add(eid);
            }
        }
        if (!lights.isEmpty()) {
            if (isLightEntity(fallbackEntity, profile) && !lights.contains(fallbackEntity)) {
                lights.add(fallbackEntity);
            }
            return lights;
        }
        if (fallbackEntity != null && fallbackEntity.startsWith("media_player.")
                && !media.contains(fallbackEntity)) {
            media.add(fallbackEntity);
        }
        return media;
    }

    private static List<JSONObject> flattenViewCards(JSONObject viewObj) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray sections = viewObj.optJSONArray("sections");
        if (sections != null) {
            for (int s = 0; s < sections.length(); s++) {
                JSONObject sec = sections.optJSONObject(s);
                if (sec == null) continue;
                String secTitle = sec.optString("title", "").trim();
                if (!secTitle.isEmpty()) {
                    out.add(makeSeparatorJson(secTitle, "mdi:view-grid"));
                }
                appendNormalizedCards(out, sec.optJSONArray("cards"));
            }
        }
        JSONArray topCards = viewObj.optJSONArray("cards");
        if (topCards != null) {
            appendNormalizedCards(out, topCards);
        }
        return out;
    }

    private static void appendNormalizedCards(List<JSONObject> out, JSONArray cards) {
        if (cards == null) return;
        for (int i = 0; i < cards.length(); i++) {
            JSONObject c = cards.optJSONObject(i);
            if (c == null) continue;

            // Already normalized or Bubble Card
            if (c.has("card_type")) {
                out.add(c);
                continue;
            }

            String type = c.optString("type", "");
            if ("grid".equals(type) || "horizontal-stack".equals(type) || "vertical-stack".equals(type)) {
                String t = c.optString("title", "").trim();
                if (!t.isEmpty()) out.add(makeSeparatorJson(t, "mdi:view-grid"));
                appendNormalizedCards(out, c.optJSONArray("cards"));
            } else if ("heading".equals(type)) {
                String heading = c.optString("heading", c.optString("name", "")).trim();
                if (!heading.isEmpty()) {
                    out.add(makeSeparatorJson(heading, c.optString("icon", "mdi:view-grid")));
                }
            } else if ("entities".equals(type) || "glance".equals(type)) {
                String t = c.optString("title", "").trim();
                if (!t.isEmpty()) out.add(makeSeparatorJson(t, "mdi:view-list"));
                JSONArray ents = c.optJSONArray("entities");
                if (ents != null) {
                    for (int j = 0; j < ents.length(); j++) {
                        Object item = ents.opt(j);
                        if (item instanceof String) {
                            JSONObject norm = normalizeSingleEntity((String) item, "", "", null);
                            if (norm != null) out.add(norm);
                        } else if (item instanceof JSONObject) {
                            JSONObject obj = (JSONObject) item;
                            JSONObject norm = normalizeSingleEntity(
                                    obj.optString("entity", ""),
                                    obj.optString("name", ""),
                                    obj.optString("icon", ""),
                                    obj
                            );
                            if (norm != null) out.add(norm);
                        }
                    }
                }
            } else if (c.has("entity")) {
                JSONObject norm = normalizeSingleEntity(
                        c.optString("entity", ""),
                        c.optString("name", ""),
                        c.optString("icon", ""),
                        c
                );
                if (norm != null) out.add(norm);
            }
        }
    }

    private static JSONObject normalizeSingleEntity(String entityId, String name, String icon, JSONObject orig) {
        if (entityId == null || entityId.trim().isEmpty()) return null;
        entityId = entityId.trim();
        int dot = entityId.indexOf('.');
        String domain = dot > 0 ? entityId.substring(0, dot) : "";
        try {
            JSONObject obj = orig != null ? new JSONObject(orig.toString()) : new JSONObject();
            obj.put("entity", entityId);
            if (name != null && !name.isEmpty()) obj.put("name", name);
            if (icon != null && !icon.isEmpty()) obj.put("icon", icon);

            if ("climate".equals(domain) || "water_heater".equals(domain)) {
                obj.put("card_type", "climate");
            } else if ("cover".equals(domain)) {
                obj.put("card_type", "cover");
            } else if ("media_player".equals(domain)) {
                obj.put("card_type", "media-player");
            } else if ("light".equals(domain)) {
                obj.put("card_type", "button");
                obj.put("button_type", "slider");
            } else if ("sensor".equals(domain) || "binary_sensor".equals(domain) || "lock".equals(domain) || "vacuum".equals(domain)) {
                obj.put("card_type", "button");
                obj.put("button_type", "state");
            } else {
                obj.put("card_type", "button");
                obj.put("button_type", "switch");
            }
            return obj;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static JSONObject makeSeparatorJson(String name, String icon) {
        JSONObject sep = new JSONObject();
        try {
            sep.put("card_type", "separator");
            sep.put("name", name);
            sep.put("icon", icon);
        } catch (Exception ignored) {
        }
        return sep;
    }

    private static int computeColumns(Context ctx) {
        float density = ctx.getResources().getDisplayMetrics().density;
        float widthDp = ctx.getResources().getDisplayMetrics().widthPixels / Math.max(1f, density);
        if (widthDp >= 700f) return 3;
        if (widthDp >= 380f) return 2;
        return 1;
    }

    private static View buildSinglePage(Context ctx, List<JSONObject> cards, boolean isHome,
                                        StateStore store, HaWebSocketClient ws,
                                        final Runnable onPageScrolled,
                                        final DeviceDetailOverlay.DetailOpener detailOpener) {
        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setClipChildren(false);
        scroll.setClipToPadding(false);
        if (onPageScrolled != null) {
            scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
                @Override
                public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                    if (Math.abs(scrollY - oldScrollY) >= 2) {
                        onPageScrolled.run();
                    }
                }
            });
        }

        LinearLayout content = new LinearLayout(ctx);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        int padH = Theme.dp(ctx, 14);
        int padTop = Theme.dp(ctx, 50);
        int padBottom = Theme.dp(ctx, 64);
        content.setPadding(padH, padTop, padH, padBottom);
        scroll.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT
        ));

        if (isHome) {
            SceneBarView sceneBar = new SceneBarView(ctx, store, ws);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            slp.bottomMargin = Theme.dp(ctx, 8);
            content.addView(sceneBar, slp);
        }

        final int columns = computeColumns(ctx);
        int cardHeight = Theme.dp(ctx, 64);
        int colGap = Theme.dp(ctx, 10);
        int rowGap = Theme.dp(ctx, 10);
        int sepHeight = Theme.dp(ctx, 30);

        LinearLayout pendingRow = null;
        int colIdx = 0;

        for (int i = 0; i < cards.size(); i++) {
            JSONObject card = cards.get(i);
            if (card == null) continue;
            String cardType = card.optString("card_type", "");
            if ("horizontal-buttons-stack".equals(cardType)) continue;

            View cardView = createCardView(ctx, card, store, ws, detailOpener);
            if (cardView == null) continue;

            if ("separator".equals(cardType)) {
                flushRow(ctx, pendingRow, colIdx, columns, cardHeight, colGap);
                pendingRow = null;
                colIdx = 0;

                LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, sepHeight);
                if (content.getChildCount() > 0) {
                    sepLp.topMargin = Theme.dp(ctx, 10);
                }
                sepLp.bottomMargin = Theme.dp(ctx, 4);
                content.addView(cardView, sepLp);
            } else {
                if (pendingRow == null) {
                    pendingRow = new LinearLayout(ctx);
                    pendingRow.setOrientation(LinearLayout.HORIZONTAL);
                    pendingRow.setWeightSum((float) columns);
                    pendingRow.setGravity(Gravity.CENTER_VERTICAL);
                    pendingRow.setClipChildren(false);
                    pendingRow.setClipToPadding(false);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, cardHeight);
                    if (content.getChildCount() > 0) {
                        View lastChild = content.getChildAt(content.getChildCount() - 1);
                        if (!(lastChild instanceof SeparatorView)) {
                            rlp.topMargin = rowGap;
                        }
                    }
                    content.addView(pendingRow, rlp);
                    colIdx = 0;
                }

                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, cardHeight, 1f);
                if (colIdx > 0) clp.leftMargin = colGap;
                pendingRow.addView(cardView, clp);
                colIdx++;

                if (colIdx >= columns) {
                    pendingRow = null;
                    colIdx = 0;
                }
            }
        }

        flushRow(ctx, pendingRow, colIdx, columns, cardHeight, colGap);
        return scroll;
    }

    private static void flushRow(Context ctx, LinearLayout row, int colIdx, int columns, int cardHeight, int colGap) {
        if (row == null || colIdx <= 0 || colIdx >= columns) return;
        for (int k = colIdx; k < columns; k++) {
            View filler = new View(ctx);
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, cardHeight, 1f);
            flp.leftMargin = colGap;
            row.addView(filler, flp);
        }
    }

    private static View createCardView(Context ctx, JSONObject card, StateStore store, HaWebSocketClient ws,
                                       DeviceDetailOverlay.DetailOpener detailOpener) {
        String cardType = card.optString("card_type", "button");
        switch (cardType) {
            case "separator":
                return new SeparatorView(ctx, card, store, ws);
            case "climate":
                if (ApplianceHelper.isBlanketEntity(card.optString("entity", ""))) {
                    return new ElectricBlanketCardView(ctx, card, store, ws, detailOpener);
                }
                if (card.optBoolean("slider_mode", false)) {
                    return new TempSliderCardView(ctx, card, store, ws, detailOpener);
                }
                return new ClimateCardView(ctx, card, store, ws, detailOpener);
            case "cover":
                return new CoverCardView(ctx, card, store, ws, detailOpener);
            case "media-player":
                return new MediaCardView(ctx, card, store, ws, detailOpener);
            case "button":
            default: {
                if (ApplianceHelper.isApplianceCard(card)) {
                    return new ApplianceProgressCardView(ctx, card, store, ws, detailOpener);
                }
                String btnType = card.optString("button_type", "switch");
                if ("slider".equals(btnType)) {
                    return new LightSliderCardView(ctx, card, store, ws, detailOpener);
                }
                boolean isSwitch = !"state".equals(btnType);
                return new CapsuleCardView(ctx, card, isSwitch, store, ws, detailOpener);
            }
        }
    }
}
