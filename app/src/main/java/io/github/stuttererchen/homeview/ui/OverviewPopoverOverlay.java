package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import io.github.stuttererchen.homeview.PanelProfile;
import io.github.stuttererchen.homeview.ha.EntityAutoDiscovery;
import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Generic Apple Home-inspired anchored liquid-glass category popover for top-left overview pills:
 * - Categories: 0=Env, 1=Lights, 2=Security, 3=Appliances+Media
 * - Dynamically populated via EntityAutoDiscovery + PanelProfile with zero hardcoded personal IDs.
 */
public final class OverviewPopoverOverlay extends FrameLayout implements StateStore.GlobalListener {
    public static final int CAT_NONE = -1;
    public static final int CAT_ENV = 0;
    public static final int CAT_LIGHTS = 1;
    public static final int CAT_SECURITY = 2;
    public static final int CAT_APPLIANCES = 3;

    private static final long AUTO_DISMISS_MS = 15_000L;

    public interface OnStateChangeListener {
        void onCategoryVisibleChanged(int activeCategory);
    }

    private final StateStore store;
    private final HaWebSocketClient ws;
    private final OnStateChangeListener stateListener;
    private final DeviceDetailOverlay.DetailOpener detailOpener;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private final LinearLayout cardContainer;
    private final FrameLayout headerIconCircle;
    private final GradientDrawable headerIconBg;
    private final MdiIcons.IconView headerIcon;
    private final TextView headerTitle;
    private final TextView headerActionBtn;
    private final LinearLayout bodyContainer;

    private final List<StateStore.EntityListener> mountedListeners = new ArrayList<>();
    private int currentCategory = CAT_NONE;

    private final Runnable autoDismissTask = new Runnable() {
        @Override
        public void run() {
            dismiss();
        }
    };

    public OverviewPopoverOverlay(Context ctx, StateStore store, HaWebSocketClient ws,
                                  OnStateChangeListener listener,
                                  DeviceDetailOverlay.DetailOpener detailOpener) {
        super(ctx);
        this.store = store;
        this.ws = ws;
        this.stateListener = listener;
        this.detailOpener = detailOpener;

        setVisibility(GONE);
        setClickable(true);
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });

        cardContainer = new LinearLayout(ctx);
        cardContainer.setOrientation(LinearLayout.VERTICAL);
        cardContainer.setClickable(true);
        cardContainer.setPadding(Theme.dp(ctx, 16), Theme.dp(ctx, 14), Theme.dp(ctx, 16), Theme.dp(ctx, 14));
        cardContainer.setBackground(new GlassDrawable(ctx, false, Theme.POPOVER_BG, Theme.dpf(ctx, 24f)));
        cardContainer.setElevation(Theme.dpf(ctx, 10f));

        int maxW = Math.min(Theme.dp(ctx, 430), ctx.getResources().getDisplayMetrics().widthPixels - Theme.dp(ctx, 28));
        int maxH = Math.min(Theme.dp(ctx, 560), ctx.getResources().getDisplayMetrics().heightPixels - Theme.dp(ctx, 90));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(maxW, maxH, Gravity.TOP | Gravity.START);
        clp.leftMargin = Theme.dp(ctx, 14);
        clp.topMargin = Theme.dp(ctx, 52);
        cardContainer.setLayoutParams(clp);

        // Header
        LinearLayout hdr = new LinearLayout(ctx);
        hdr.setOrientation(LinearLayout.HORIZONTAL);
        hdr.setGravity(Gravity.CENTER_VERTICAL);
        hdr.setPadding(0, 0, 0, Theme.dp(ctx, 10));

        int icSz = Theme.dp(ctx, 30);
        headerIconCircle = new FrameLayout(ctx);
        headerIconBg = Theme.pill(Theme.BADGE_CLIMATE, icSz * 0.5f);
        headerIconCircle.setBackground(headerIconBg);
        headerIcon = new MdiIcons.IconView(ctx, "mdi:fan", 17, Color.WHITE);
        FrameLayout.LayoutParams hilp = new FrameLayout.LayoutParams(icSz, icSz, Gravity.CENTER);
        headerIconCircle.addView(headerIcon, hilp);
        LinearLayout.LayoutParams hclp = new LinearLayout.LayoutParams(icSz, icSz);
        hclp.rightMargin = Theme.dp(ctx, 10);
        hdr.addView(headerIconCircle, hclp);

        headerTitle = new TextView(ctx);
        headerTitle.setTextColor(Theme.TEXT_PRIMARY);
        headerTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        headerTitle.setTypeface(Fonts.bold(ctx));
        hdr.addView(headerTitle, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        headerActionBtn = new TextView(ctx);
        headerActionBtn.setTextColor(Color.WHITE);
        headerActionBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        headerActionBtn.setTypeface(Fonts.semibold(ctx));
        headerActionBtn.setPadding(Theme.dp(ctx, 12), Theme.dp(ctx, 5), Theme.dp(ctx, 12), Theme.dp(ctx, 5));
        headerActionBtn.setBackground(Theme.pill(0xFFEF4444, Theme.dpf(ctx, 999f)));
        headerActionBtn.setVisibility(GONE);
        hdr.addView(headerActionBtn);

        cardContainer.addView(hdr);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        bodyContainer = new LinearLayout(ctx);
        bodyContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(bodyContainer);
        cardContainer.addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        addView(cardContainer);
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (isShowing()) resetAutoDismiss();
        return super.dispatchTouchEvent(ev);
    }

    public boolean isShowing() {
        return getVisibility() == VISIBLE && currentCategory != CAT_NONE;
    }

    public void toggleCategory(int cat) {
        if (isShowing() && currentCategory == cat) {
            dismiss();
        } else {
            showCategory(cat, Float.NaN, Float.NaN);
        }
    }

    public void showCategory(int cat, float originX, float originY) {
        currentCategory = cat;
        rebuildContent(cat);
        setVisibility(VISIBLE);
        bringToFront();
        if (store != null) store.addGlobalListener(this);
        if (stateListener != null) stateListener.onCategoryVisibleChanged(cat);
        resetAutoDismiss();
    }

    public void dismiss() {
        handler.removeCallbacks(autoDismissTask);
        clearMounted();
        if (store != null) store.removeGlobalListener(this);
        currentCategory = CAT_NONE;
        setVisibility(GONE);
        if (stateListener != null) stateListener.onCategoryVisibleChanged(CAT_NONE);
    }

    private void resetAutoDismiss() {
        handler.removeCallbacks(autoDismissTask);
        handler.postDelayed(autoDismissTask, AUTO_DISMISS_MS);
    }

    private void clearMounted() {
        if (store != null) {
            for (StateStore.EntityListener l : mountedListeners) {
                store.unsubscribe(l);
            }
        }
        mountedListeners.clear();
        bodyContainer.removeAllViews();
    }

    @Override
    public void onStatesReplaced() {
        if (isShowing()) rebuildContent(currentCategory);
    }

    @Override
    public void onStateUpdated(String entityId, EntityState state) {
        // Live child views update themselves via EntityListener
    }

    private void rebuildContent(int cat) {
        clearMounted();
        Context ctx = getContext();
        PanelProfile profile = PanelProfile.get(ctx);
        headerActionBtn.setVisibility(GONE);

        if (cat == CAT_ENV) {
            headerIconBg.setColor(Theme.BADGE_CLIMATE);
            headerIcon.setIcon("mdi:fan");
            headerTitle.setText("环境与温控");
            buildEnvBody(ctx, profile);
        } else if (cat == CAT_LIGHTS) {
            headerIconBg.setColor(Theme.BADGE_LIGHT);
            headerIcon.setIcon("mdi:lightbulb");
            headerTitle.setText("全屋照明");
            buildLightsBody(ctx, profile);
        } else if (cat == CAT_SECURITY) {
            headerIconBg.setColor(Theme.BADGE_SECURITY);
            headerIcon.setIcon("mdi:shield-lock");
            headerTitle.setText("安防与门锁");
            buildSecurityBody(ctx, profile);
        } else if (cat == CAT_APPLIANCES) {
            headerIconBg.setColor(Theme.BADGE_MEDIA);
            headerIcon.setIcon("mdi:devices");
            headerTitle.setText("家电与影音");
            buildAppliancesBody(ctx);
        }
    }

    private void buildEnvBody(Context ctx, PanelProfile profile) {
        List<EntityState> temps = EntityAutoDiscovery.findTemperatureSensors(store, profile);
        if (!temps.isEmpty()) {
            addSectionLabel(ctx, "室内温度");
            for (EntityState t : temps) {
                addInfoRow(ctx, t.friendlyName(), t.isUnavailable() ? "--" : (t.state + " " + t.unit()));
            }
        }
        List<EntityState> climates = EntityAutoDiscovery.findByDomain(store, "climate");
        if (!climates.isEmpty()) {
            addSectionLabel(ctx, "空调与温控");
            for (EntityState c : climates) {
                addCard(ctx, new ClimateCardView(ctx, makeSimpleCfg(c, "mdi:air-conditioner"), store, ws, detailOpener));
            }
        }
        List<EntityState> covers = EntityAutoDiscovery.findByDomain(store, "cover");
        if (!covers.isEmpty()) {
            addSectionLabel(ctx, "窗帘");
            for (EntityState c : covers) {
                addCard(ctx, new CoverCardView(ctx, makeSimpleCfg(c, "mdi:curtains"), store, ws, detailOpener));
            }
        }
        List<EntityState> fans = EntityAutoDiscovery.findByDomain(store, "fan");
        if (!fans.isEmpty()) {
            addSectionLabel(ctx, "风扇与空净");
            for (EntityState f : fans) {
                addCard(ctx, new CapsuleCardView(ctx, makeSimpleCfg(f, "mdi:fan"), true, store, ws, detailOpener));
            }
        }
        if (bodyContainer.getChildCount() == 0) addEmptyHint(ctx, "未发现温控或环境传感器");
    }

    private void buildLightsBody(final Context ctx, PanelProfile profile) {
        final List<EntityState> lights = EntityAutoDiscovery.findAllLights(store, profile);
        final List<String> onIds = new ArrayList<>();
        for (EntityState l : lights) {
            if (l.isOn()) onIds.add(l.entityId);
        }
        if (!onIds.isEmpty()) {
            headerActionBtn.setText("全部关闭 (" + onIds.size() + ")");
            headerActionBtn.setVisibility(VISIBLE);
            headerActionBtn.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (String eid : onIds) {
                        int dot = eid.indexOf('.');
                        String dom = dot > 0 ? eid.substring(0, dot) : "homeassistant";
                        ws.callEntityService(dom, "turn_off", eid, null);
                    }
                    Toast.makeText(ctx, "已发送全关灯光指令", Toast.LENGTH_SHORT).show();
                }
            });
        }
        // Show ON lights first, then OFF lights
        for (EntityState l : lights) {
            if (l.isOn()) addLightItem(ctx, l);
        }
        for (EntityState l : lights) {
            if (!l.isOn()) addLightItem(ctx, l);
        }
        if (lights.isEmpty()) addEmptyHint(ctx, "未发现灯光实体");
    }

    private void addLightItem(Context ctx, EntityState l) {
        boolean slider = "light".equals(l.domain) && (l.attributes.has("brightness") || l.attributes.has("supported_color_modes"));
        if (slider) {
            addCard(ctx, new LightSliderCardView(ctx, makeSimpleCfg(l, "mdi:lightbulb"), store, ws, detailOpener));
        } else {
            addCard(ctx, new CapsuleCardView(ctx, makeSimpleCfg(l, "mdi:lightbulb"), true, store, ws, detailOpener));
        }
    }

    private void buildSecurityBody(Context ctx, PanelProfile profile) {
        List<EntityState> locks = EntityAutoDiscovery.findByDomain(store, "lock");
        if (!locks.isEmpty()) {
            addSectionLabel(ctx, "智能门锁");
            for (EntityState lk : locks) {
                addCard(ctx, new CapsuleCardView(ctx, makeSimpleCfg(lk, "mdi:shield-lock"), false, store, ws, detailOpener));
            }
        }
        List<EntityState> radars = EntityAutoDiscovery.findAllPresenceSensors(store);
        if (!radars.isEmpty()) {
            addSectionLabel(ctx, "人体与存在传感");
            for (EntityState r : radars) {
                addInfoRow(ctx, r.friendlyName(), r.isOn() ? "有人" : "无人");
            }
        }
        if (bodyContainer.getChildCount() == 0) addEmptyHint(ctx, "未发现门锁或人体传感器");
    }

    private void buildAppliancesBody(Context ctx) {
        List<EntityState> vacs = EntityAutoDiscovery.findByDomain(store, "vacuum");
        if (!vacs.isEmpty()) {
            addSectionLabel(ctx, "扫地机器人");
            for (EntityState v : vacs) {
                addCard(ctx, new CapsuleCardView(ctx, makeSimpleCfg(v, "mdi:robot-vacuum"), false, store, ws, detailOpener));
            }
        }
        List<EntityState> whs = EntityAutoDiscovery.findByDomain(store, "water_heater");
        if (!whs.isEmpty()) {
            addSectionLabel(ctx, "热水器");
            for (EntityState w : whs) {
                addCard(ctx, new ClimateCardView(ctx, makeSimpleCfg(w, "mdi:water-boiler"), store, ws, detailOpener));
            }
        }
        List<EntityState> media = EntityAutoDiscovery.findByDomain(store, "media_player");
        if (!media.isEmpty()) {
            addSectionLabel(ctx, "影音媒体");
            for (EntityState mp : media) {
                addCard(ctx, new MediaCardView(ctx, makeSimpleCfg(mp, "mdi:speaker-wireless"), store, ws, detailOpener));
            }
        }
        if (bodyContainer.getChildCount() == 0) addEmptyHint(ctx, "未发现家电或媒体播放器");
    }

    private void addCard(Context ctx, View card) {
        if (card instanceof StateStore.EntityListener) {
            mountedListeners.add((StateStore.EntityListener) card);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Theme.dp(ctx, 60));
        lp.bottomMargin = Theme.dp(ctx, 8);
        bodyContainer.addView(card, lp);
    }

    private void addSectionLabel(Context ctx, String title) {
        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextColor(Theme.TEXT_SECONDARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Fonts.semibold(ctx));
        tv.setPadding(Theme.dp(ctx, 4), Theme.dp(ctx, 6), 0, Theme.dp(ctx, 6));
        bodyContainer.addView(tv);
    }

    private void addInfoRow(Context ctx, String label, String value) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Theme.dp(ctx, 12), Theme.dp(ctx, 9), Theme.dp(ctx, 12), Theme.dp(ctx, 9));
        row.setBackground(new GlassDrawable(ctx, false, Theme.CARD_OFF, Theme.dpf(ctx, 14f)));

        TextView l = new TextView(ctx);
        l.setText(label);
        l.setTextColor(Theme.TEXT_PRIMARY);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(l, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView v = new TextView(ctx);
        v.setText(value);
        v.setTextColor(Theme.TEXT_SECONDARY);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        v.setTypeface(Fonts.semibold(ctx));
        row.addView(v);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(ctx, 6);
        bodyContainer.addView(row, lp);
    }

    private void addEmptyHint(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(Theme.TEXT_SECONDARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, Theme.dp(ctx, 28), 0, Theme.dp(ctx, 28));
        bodyContainer.addView(tv);
    }

    private static JSONObject makeSimpleCfg(EntityState st, String fallbackIcon) {
        JSONObject o = new JSONObject();
        try {
            o.put("entity", st.entityId);
            o.put("name", st.friendlyName().isEmpty() ? st.entityId : st.friendlyName());
            String ico = st.attributes.optString("icon", "");
            o.put("icon", !ico.isEmpty() ? ico : fallbackIcon);
            o.put("show_state", true);
        } catch (Exception ignored) {
        }
        return o;
    }
}
