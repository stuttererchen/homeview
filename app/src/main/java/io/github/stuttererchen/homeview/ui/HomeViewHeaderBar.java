package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import io.github.stuttererchen.homeview.PanelProfile;
import io.github.stuttererchen.homeview.ha.EntityAutoDiscovery;
import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Compact single-row floating frosted-glass header bar (100% generic via EntityAutoDiscovery):
 * - Left: 4 category summary glass pills (Environment, Lights, Security, Appliances/Media)
 * - Middle: non-blocking transparent spacer
 * - Right: floating liquid-glass pill combining outdoor temperature and live clock
 */
public final class HomeViewHeaderBar extends LinearLayout implements StateStore.GlobalListener {
    public interface OnCategoryClickListener {
        void onCategorySelected(int tabIndex);
    }

    private final StateStore store;
    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clockFmt = new SimpleDateFormat("HH:mm", Locale.getDefault());

    private final MdiIcons.IconView weatherIcon;
    private final TextView outdoorTempView;
    private final View weatherSep;
    private final TextView clockView;
    private final LinearLayout timeTempPill;

    private final TextView envLabel;
    private final TextView lightLabel;
    private final TextView secLabel;
    private final View secPill;
    private MdiIcons.IconView secIconView;
    private final TextView appLabel;
    private final TextView[] catLabels = new TextView[4];
    private final GradientDrawable[] pillBgs = new GradientDrawable[4];
    private int activeCategory = -1;

    private boolean refreshPending = false;
    private String lastClockText = null;
    private String lastOutdoorText = null;
    private int lastOutdoorVis = GONE;
    private String lastEnvText = null;
    private String lastLightText = null;
    private String lastSecText = null;
    private String lastAppText = null;

    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            clockHandler.postDelayed(this, 15000L);
        }
    };

    private final Runnable refreshRunnable = new Runnable() {
        @Override
        public void run() {
            refreshPending = false;
            refresh();
        }
    };

    public HomeViewHeaderBar(Context ctx, StateStore store, final OnCategoryClickListener listener) {
        super(ctx);
        this.store = store;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Theme.dp(ctx, 14), Theme.dp(ctx, 10), Theme.dp(ctx, 14), Theme.dp(ctx, 4));
        setBackground(null);

        LinearLayout pillRow = new LinearLayout(ctx);
        pillRow.setOrientation(HORIZONTAL);
        pillRow.setGravity(Gravity.CENTER_VERTICAL);

        envLabel = addCategoryPill(ctx, pillRow, 0, "mdi:fan", Theme.BADGE_CLIMATE, "--", false, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onCategorySelected(0);
            }
        });
        lightLabel = addCategoryPill(ctx, pillRow, 1, "mdi:lightbulb", Theme.BADGE_LIGHT, "0 开", true, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onCategorySelected(1);
            }
        });
        secLabel = addCategoryPill(ctx, pillRow, 2, "mdi:shield-lock", Theme.BADGE_SECURITY, "安防", true, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onCategorySelected(2);
            }
        });
        secPill = pillRow.getChildAt(2);
        appLabel = addCategoryPill(ctx, pillRow, 3, "mdi:devices", Theme.BADGE_MEDIA, "待机", true, new OnClickListener() {
            @Override
            public void onClick(View v) {
                if (listener != null) listener.onCategorySelected(3);
            }
        });
        addView(pillRow, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        View spacer = new View(ctx);
        addView(spacer, new LayoutParams(0, Theme.dp(ctx, 1), 1f));

        timeTempPill = new LinearLayout(ctx);
        timeTempPill.setOrientation(HORIZONTAL);
        timeTempPill.setGravity(Gravity.CENTER_VERTICAL);
        timeTempPill.setPadding(Theme.dp(ctx, 12), Theme.dp(ctx, 5), Theme.dp(ctx, 13), Theme.dp(ctx, 5));
        timeTempPill.setBackground(makeFloatingGlassPillBg(ctx, false));
        timeTempPill.setElevation(Theme.dpf(ctx, 1.5f));
        timeTempPill.setClickable(true);
        MotionHelper.attachGlassPress(timeTempPill, -1f, 0.96f);

        weatherIcon = new MdiIcons.IconView(ctx, "mdi:weather-partly-cloudy", 16, Theme.TEXT_SECONDARY);
        LayoutParams wilp = new LayoutParams(Theme.dp(ctx, 17), Theme.dp(ctx, 17));
        wilp.rightMargin = Theme.dp(ctx, 5);
        timeTempPill.addView(weatherIcon, wilp);

        outdoorTempView = new TextView(ctx);
        outdoorTempView.setTextColor(Theme.TEXT_PRIMARY);
        outdoorTempView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        outdoorTempView.setTypeface(Fonts.semibold(ctx));
        outdoorTempView.setSingleLine(true);
        timeTempPill.addView(outdoorTempView);

        weatherSep = new View(ctx);
        weatherSep.setBackgroundColor(Theme.isNight() ? 0x26FFFFFF : 0x241B2430);
        LayoutParams seplp = new LayoutParams(Theme.dp(ctx, 1), Theme.dp(ctx, 13));
        seplp.leftMargin = Theme.dp(ctx, 9);
        seplp.rightMargin = Theme.dp(ctx, 9);
        timeTempPill.addView(weatherSep, seplp);

        clockView = new TextView(ctx);
        clockView.setTextColor(Theme.TEXT_PRIMARY);
        clockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        clockView.setTypeface(Fonts.bold(ctx));
        clockView.setFontFeatureSettings("tnum");
        clockView.setSingleLine(true);
        timeTempPill.addView(clockView);

        addView(timeTempPill, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        weatherIcon.setVisibility(GONE);
        outdoorTempView.setVisibility(GONE);
        weatherSep.setVisibility(GONE);

        if (store != null) {
            store.addGlobalListener(this);
        }
        updateClock();
        refresh();
        clockHandler.postDelayed(clockTick, 15000L);
    }

    public void setOnClockClickListener(OnClickListener l) {
        if (timeTempPill != null) {
            timeTempPill.setOnClickListener(l);
        }
    }

    public void setClockActions(final Runnable onTap, final Runnable onLongPress) {
        if (timeTempPill == null) return;
        timeTempPill.setOnClickListener(onTap != null ? new OnClickListener() {
            @Override
            public void onClick(View v) {
                onTap.run();
            }
        } : null);
        timeTempPill.setOnLongClickListener(onLongPress != null ? new OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                onLongPress.run();
                return true;
            }
        } : null);
    }

    public void setRoomTitle(String title) {
        // Reserved for compact header layouts
    }

    public void setActiveCategory(int activeIdx) {
        if (activeCategory == activeIdx) return;
        activeCategory = activeIdx;
        Context ctx = getContext();
        for (int i = 0; i < pillBgs.length; i++) {
            if (pillBgs[i] == null) continue;
            boolean active = (i == activeCategory);
            styleFloatingPill(ctx, pillBgs[i], active);
            if (catLabels[i] != null) {
                catLabels[i].setTextColor(active ? Theme.TEXT_DARK_PRIMARY : Theme.TEXT_PRIMARY);
            }
        }
    }

    private static GradientDrawable makeFloatingGlassPillBg(Context ctx, boolean active) {
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Theme.dpf(ctx, 999f));
        styleFloatingPill(ctx, bg, active);
        return bg;
    }

    private static void styleFloatingPill(Context ctx, GradientDrawable bg, boolean active) {
        if (active) {
            bg.setColor(Theme.CARD_ON_WHITE);
            bg.setStroke(Theme.dp(ctx, 1), Theme.isNight() ? 0x66FFFFFF : 0xB8FFFFFF);
        } else {
            bg.setColor(Theme.HEADER_PILL_BG);
            bg.setStroke(Theme.dp(ctx, 1), Theme.HEADER_PILL_BORDER);
        }
    }

    private TextView addCategoryPill(Context ctx, LinearLayout parent, int idx, String icon, int color,
                                     String initText, boolean marginLeft, OnClickListener onClick) {
        LinearLayout pill = new LinearLayout(ctx);
        pill.setOrientation(HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 5), Theme.dp(ctx, 11), Theme.dp(ctx, 5));
        GradientDrawable bg = makeFloatingGlassPillBg(ctx, false);
        pillBgs[idx] = bg;
        pill.setBackground(bg);
        pill.setElevation(Theme.dpf(ctx, 1.5f));
        pill.setClickable(true);
        MotionHelper.attachGlassPress(pill, -1f, 0.95f);
        pill.setOnClickListener(onClick);

        MdiIcons.IconView iv = new MdiIcons.IconView(ctx, icon, 14, color);
        if (idx == 2) secIconView = iv;
        LayoutParams ilp = new LayoutParams(Theme.dp(ctx, 15), Theme.dp(ctx, 15));
        ilp.rightMargin = Theme.dp(ctx, 5);
        pill.addView(iv, ilp);

        TextView tv = new TextView(ctx);
        tv.setText(initText);
        tv.setTextColor(Theme.TEXT_PRIMARY);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Fonts.semibold(ctx));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        catLabels[idx] = tv;
        pill.addView(tv);

        LayoutParams plp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        if (marginLeft) plp.leftMargin = Theme.dp(ctx, 7);
        parent.addView(pill, plp);
        return tv;
    }

    @Override
    protected void onDetachedFromWindow() {
        clockHandler.removeCallbacks(clockTick);
        clockHandler.removeCallbacks(refreshRunnable);
        if (store != null) {
            store.removeGlobalListener(this);
        }
        super.onDetachedFromWindow();
    }

    @Override
    public void onStatesReplaced() {
        scheduleRefresh();
    }

    @Override
    public void onStateUpdated(String entityId, EntityState state) {
        scheduleRefresh();
    }

    private void scheduleRefresh() {
        if (!refreshPending) {
            refreshPending = true;
            clockHandler.postDelayed(refreshRunnable, 120L);
        }
    }

    private void updateClock() {
        String txt = clockFmt.format(new Date());
        if (!txt.equals(lastClockText)) {
            lastClockText = txt;
            clockView.setText(txt);
        }
    }

    private void refresh() {
        if (store == null) return;
        PanelProfile profile = PanelProfile.get(getContext());

        // 1. Outdoor temperature (sensor or weather.*)
        double outT = EntityAutoDiscovery.readOutdoorTemp(store, profile);
        if (!Double.isNaN(outT)) {
            String tStr = String.format(Locale.US, "%.1f °C", outT);
            if (!tStr.equals(lastOutdoorText)) {
                lastOutdoorText = tStr;
                outdoorTempView.setText(tStr);
            }
            if (lastOutdoorVis != VISIBLE) {
                lastOutdoorVis = VISIBLE;
                weatherIcon.setVisibility(VISIBLE);
                outdoorTempView.setVisibility(VISIBLE);
                weatherSep.setVisibility(VISIBLE);
            }
        } else if (lastOutdoorVis != GONE) {
            lastOutdoorVis = GONE;
            weatherIcon.setVisibility(GONE);
            outdoorTempView.setVisibility(GONE);
            weatherSep.setVisibility(GONE);
        }

        // 2. Indoor temperature range
        double minT = Double.POSITIVE_INFINITY;
        double maxT = Double.NEGATIVE_INFINITY;
        List<EntityState> temps = EntityAutoDiscovery.findTemperatureSensors(store, profile);
        for (EntityState st : temps) {
            if (st == null || st.isUnavailable()) continue;
            double v = st.numericState();
            if (!Double.isNaN(v)) {
                if (v < minT) minT = v;
                if (v > maxT) maxT = v;
            }
        }
        String envTxt;
        if (minT <= maxT) {
            envTxt = Math.abs(maxT - minT) < 0.2
                    ? String.format(Locale.US, "%.1f°", minT)
                    : String.format(Locale.US, "%.1f°–%.1f°", minT, maxT);
        } else {
            envTxt = "环境";
        }
        if (!envTxt.equals(lastEnvText)) {
            lastEnvText = envTxt;
            envLabel.setText(envTxt);
        }

        // 3. Active lights count
        int lightsOn = 0;
        List<EntityState> lights = EntityAutoDiscovery.findAllLights(store, profile);
        for (EntityState st : lights) {
            if (st != null && st.isOn()) lightsOn++;
        }
        String lTxt = lightsOn > 0 ? (lightsOn + " 开") : "全关";
        if (!lTxt.equals(lastLightText)) {
            lastLightText = lTxt;
            lightLabel.setText(lTxt);
        }

        // 4. Security / Lock pill
        EntityState lock = EntityAutoDiscovery.findPrimaryLock(store, profile);
        if (lock != null && !lock.isUnavailable()) {
            if (secPill != null) secPill.setVisibility(VISIBLE);
            boolean unlocked = lock.isOn();
            EntityState bat = EntityAutoDiscovery.findLockBattery(store, profile, lock);
            String batTxt = "";
            if (bat != null && !bat.isUnavailable()) {
                double b = bat.numericState();
                if (!Double.isNaN(b)) batTxt = " · " + Math.round(b) + "%";
            }
            String sTxt = (unlocked ? "已开锁" : "已锁") + batTxt;
            if (!sTxt.equals(lastSecText)) {
                lastSecText = sTxt;
                secLabel.setText(sTxt);
                if (secIconView != null) {
                    secIconView.setIcon(unlocked ? "mdi:lock-open" : "mdi:shield-lock");
                    secIconView.setColor(unlocked ? 0xFFFF6B57 : Theme.BADGE_SECURITY);
                }
            }
        } else {
            List<EntityState> radars = EntityAutoDiscovery.findAllPresenceSensors(store);
            int activeRadars = 0;
            for (EntityState r : radars) if (r.isOn()) activeRadars++;
            String sTxt = radars.isEmpty() ? "安防" : (activeRadars > 0 ? ("有人 · " + activeRadars) : "无人");
            if (!sTxt.equals(lastSecText)) {
                lastSecText = sTxt;
                secLabel.setText(sTxt);
            }
        }

        // 5. Appliances & Media pill
        String appTxt = "待机";
        for (EntityState vac : EntityAutoDiscovery.findByDomain(store, "vacuum")) {
            if (ApplianceHelper.isVacuumActive(vac.state, "", false)) {
                appTxt = vac.friendlyName() + " 清扫中";
                break;
            }
        }
        if ("待机".equals(appTxt)) {
            for (EntityState mp : EntityAutoDiscovery.findByDomain(store, "media_player")) {
                if (mp.isOn() && ("playing".equalsIgnoreCase(mp.state) || "on".equalsIgnoreCase(mp.state))) {
                    appTxt = mp.friendlyName() + " 播放中";
                    break;
                }
            }
        }
        if ("待机".equals(appTxt)) {
            int acOn = 0;
            for (EntityState ac : EntityAutoDiscovery.findByDomain(store, "climate")) {
                if (ac.isOn()) acOn++;
            }
            if (acOn > 0) appTxt = "空调 " + acOn + " 开";
        }
        if (!appTxt.equals(lastAppText)) {
            lastAppText = appTxt;
            appLabel.setText(appTxt);
        }
    }
}
