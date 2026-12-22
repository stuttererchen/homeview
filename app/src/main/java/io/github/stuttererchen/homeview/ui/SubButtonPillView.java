package io.github.stuttererchen.homeview.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.List;

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Reusable HomeView sub_button pill (reuses GradientDrawable & skips unchanged text updates).
 */
public final class SubButtonPillView extends LinearLayout implements StateStore.EntityListener {
    private final JSONObject cfg;
    private final String entityId;
    private final String parentEntityId;
    private final String selectAttr;
    private final boolean showBg;
    private final boolean showState;
    private final boolean showName;
    private final String staticName;
    private final String staticIcon;
    private final HaWebSocketClient ws;
    private final StateStore store;
    private final DeviceDetailOverlay.DetailOpener detailOpener;
    private final String parentTitle;
    private final String parentIcon;
    private final JSONObject parentCfg;

    private final GradientDrawable pillBg;
    private final MdiIcons.IconView iconView;
    private final TextView labelView;
    private GlassTouchEffect glassTouch;
    private boolean onLightSurface = false;
    private int lastBgColor = Theme.PILL_OFF;
    private String lastLabelText = null;
    private int lastLabelVis = VISIBLE;

    public SubButtonPillView(Context ctx, JSONObject subCfg, String parentEntityId,
                             StateStore store, HaWebSocketClient ws, boolean compact) {
        this(ctx, subCfg, parentEntityId, store, ws, compact, null, null, null, null);
    }

    public SubButtonPillView(Context ctx, JSONObject subCfg, String parentEntityId,
                             StateStore store, HaWebSocketClient ws, boolean compact,
                             DeviceDetailOverlay.DetailOpener detailOpener,
                             String parentTitle, String parentIcon, JSONObject parentCfg) {
        super(ctx);
        this.cfg = subCfg;
        this.store = store;
        this.ws = ws;
        this.parentEntityId = parentEntityId != null ? parentEntityId : "";
        this.detailOpener = detailOpener;
        this.parentTitle = parentTitle;
        this.parentIcon = parentIcon;
        this.parentCfg = parentCfg;
        this.selectAttr = subCfg.optString("select_attribute", "");
        String ent = subCfg.optString("entity", "");
        if (ent.isEmpty()) ent = this.parentEntityId;
        this.entityId = ent;
        this.showBg = subCfg.optBoolean("show_background", true);
        this.showState = subCfg.optBoolean("show_state", false);
        this.showName = subCfg.optBoolean("show_name", false);
        this.staticName = subCfg.optString("name", "");
        this.staticIcon = subCfg.optString("icon", "");

        final JSONObject tapAction = subCfg.optJSONObject("tap_action");
        boolean interactive = tapAction != null || !selectAttr.isEmpty();

        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER);

        int padH;
        int padV;
        int iconDp;
        float textSp;
        float radiusDp;
        if (interactive && showBg) {
            setMinimumHeight(Theme.dp(ctx, 36));
            radiusDp = 18f;
            if (compact) {
                setMinimumWidth(Theme.dp(ctx, 28));
                padH = Theme.dp(ctx, 5);
                padV = Theme.dp(ctx, 7);
                iconDp = 15;
                textSp = 10.8f;
            } else {
                boolean hasText = !staticName.isEmpty() || showState;
                setMinimumWidth(Theme.dp(ctx, 36));
                padH = Theme.dp(ctx, hasText ? 10 : 7);
                padV = Theme.dp(ctx, 7);
                iconDp = 17;
                textSp = 12.0f;
            }
        } else {
            radiusDp = 14f;
            padH = Theme.dp(ctx, showBg ? (compact ? 6 : 7) : 3);
            padV = Theme.dp(ctx, compact ? 3 : 4);
            iconDp = compact ? 15 : 16;
            textSp = compact ? 10.5f : 11.0f;
        }
        setPadding(padH, padV, padH, padV);

        String initIcon = !staticIcon.isEmpty() ? staticIcon : defaultIconFor(selectAttr, entityId);
        if (!initIcon.isEmpty()) {
            iconView = new MdiIcons.IconView(ctx, initIcon, iconDp, Theme.TEXT_PRIMARY);
            LayoutParams ilp = new LayoutParams(Theme.dp(ctx, iconDp + 2), Theme.dp(ctx, iconDp + 2));
            addView(iconView, ilp);
        } else {
            iconView = null;
        }

        labelView = new TextView(ctx);
        labelView.setTextColor(Theme.TEXT_PRIMARY);
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp);
        if (interactive && showBg) {
            labelView.setTypeface(Fonts.semibold(ctx));
        } else {
            labelView.setTypeface(Fonts.medium(ctx));
        }
        if (showState) {
            Fonts.numeric(labelView);
        }
        labelView.setSingleLine(true);
        LayoutParams tlp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        if (iconView != null) tlp.leftMargin = Theme.dp(ctx, 3);
        addView(labelView, tlp);

        if (showBg) {
            pillBg = Theme.pill(Theme.PILL_OFF, Theme.dpf(ctx, radiusDp));
            setBackground(pillBg);
        } else {
            pillBg = null;
        }

        if (interactive) {
            setClickable(true);
            glassTouch = MotionHelper.attachGlassPress(this, -1f, 0.93f);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    handleClick(tapAction);
                }
            });
        }

        updateVisual(store.get(entityId));
        store.subscribe(entityId, this);
    }

    public void applySpaciousPillStyle() {
        Context ctx = getContext();
        setMinimumHeight(Theme.dp(ctx, 34));
        setGravity(Gravity.CENTER);
        setPadding(Theme.dp(ctx, 9), Theme.dp(ctx, 7), Theme.dp(ctx, 9), Theme.dp(ctx, 7));
        if (pillBg != null) {
            pillBg.setCornerRadius(Theme.dpf(ctx, 17));
        }
        labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.8f);
        labelView.setTypeface(Fonts.semibold(ctx));
    }

    public void setOnLightSurface(boolean onLight) {
        if (this.onLightSurface == onLight) return;
        this.onLightSurface = onLight;
        updateVisual(store.get(entityId));
    }

    @Override
    protected void onDetachedFromWindow() {
        if (glassTouch != null) {
            glassTouch.cancelImmediate();
        }
        animate().cancel();
        super.onDetachedFromWindow();
    }

    private static String defaultIconFor(String selectAttr, String eid) {
        if ("hvac_modes".equals(selectAttr)) return "mdi:power";
        if (eid != null && eid.startsWith("climate.")) return "mdi:thermostat";
        return "";
    }

    private void handleClick(JSONObject tapAction) {
        if (!selectAttr.isEmpty() && "hvac_modes".equals(selectAttr)) {
            if (detailOpener != null && !parentEntityId.isEmpty()) {
                detailOpener.openDeviceDetail(parentEntityId, parentTitle, parentIcon, parentCfg);
                return;
            }
            showHvacModeDialog();
            return;
        }
        if (tapAction == null) return;
        String action = tapAction.optString("action", "");
        if ("toggle".equals(action)) {
            ws.toggleEntity(entityId);
        } else if ("call-service".equals(action) || "perform-action".equals(action)) {
            String svc = tapAction.optString("service", tapAction.optString("perform_action", ""));
            int dot = svc.indexOf('.');
            if (dot > 0) {
                String dom = svc.substring(0, dot);
                String name = svc.substring(dot + 1);
                JSONObject data = tapAction.optJSONObject("service_data");
                if (data == null) data = tapAction.optJSONObject("data");
                JSONObject target = tapAction.optJSONObject("target");
                ws.callService(dom, name, data, target);
            }
        }
    }

    private void showHvacModeDialog() {
        EntityState st = store.get(entityId);
        if (st == null) return;
        final List<String> modes = st.hvacModes();
        if (modes.isEmpty()) {
            ws.toggleEntity(entityId);
            return;
        }
        String[] labels = new String[modes.size()];
        for (int i = 0; i < modes.size(); i++) {
            labels[i] = EntityState.translateHvacMode(modes.get(i));
        }
        AlertDialog dialog = new AlertDialog.Builder(getContext(), android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("选择运行模式")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        try {
                            JSONObject extra = new JSONObject();
                            extra.put("hvac_mode", modes.get(which));
                            ws.callEntityService("climate", "set_hvac_mode", entityId, extra);
                        } catch (Exception ignored) {
                        }
                    }
                })
                .create();
        dialog.show();
        if (dialog.getWindow() != null) {
            Context ctx = getContext();
            dialog.getWindow().setBackgroundDrawable(Theme.borderedPill(
                    Theme.POPOVER_BG, Theme.POPOVER_BORDER, Math.max(1, Theme.dp(ctx, 1f)),
                    Theme.dpf(ctx, Theme.POPOVER_RADIUS_DP)));
        }
    }

    @Override
    public void onEntityChanged(String eid, EntityState state) {
        updateVisual(state);
    }

    private void updateVisual(EntityState st) {
        String text = "";
        boolean isActive = st != null && st.isOn();

        if ("hvac_modes".equals(selectAttr)) {
            text = "";
            if (iconView != null) {
                iconView.setActive(isActive);
                iconView.setColor(isActive ? Theme.ICON_ON_ACCENT : (onLightSurface ? Theme.TEXT_DARK_PRIMARY : Theme.TEXT_SECONDARY));
            }
            if (pillBg != null) {
                int bg = isActive ? Theme.PILL_ON : (onLightSurface ? Theme.PILL_ON_LIGHT_CARD : Theme.PILL_OFF);
                if (bg != lastBgColor) {
                    lastBgColor = bg;
                    pillBg.setColor(bg);
                }
            }
        } else {
            if (showName && showState && st != null) {
                text = staticName + " " + st.formattedValueWithUnit();
            } else if (showState) {
                text = st != null ? st.formattedValueWithUnit() : "--";
            } else if (showName || (!staticName.isEmpty() && iconView == null)) {
                text = staticName;
            } else if (!staticName.isEmpty() && cfg.optJSONObject("tap_action") != null) {
                text = staticName;
            }

            boolean highlightedBg = false;
            if (pillBg != null) {
                boolean isSensorBadge = entityId.startsWith("sensor.") && st != null && !st.isUnavailable();
                boolean isLight = entityId.startsWith("light.");
                int bg = onLightSurface ? Theme.PILL_ON_LIGHT_CARD : Theme.PILL_OFF;
                if (isActive) {
                    bg = isLight ? Theme.BADGE_HEAT : Theme.PILL_ON;
                    highlightedBg = true;
                } else if (isSensorBadge && (entityId.contains("pm25") || entityId.contains("temp")
                        || entityId.contains("tds") || entityId.contains("battery") || entityId.contains("power"))) {
                    bg = Theme.PILL_ON;
                    highlightedBg = true;
                }
                if (bg != lastBgColor) {
                    lastBgColor = bg;
                    pillBg.setColor(bg);
                }
            }
            int fgColor = highlightedBg
                    ? Theme.TEXT_ON_ACCENT
                    : (!showBg ? Theme.TEXT_PRIMARY : (onLightSurface ? Theme.TEXT_DARK_PRIMARY : Theme.TEXT_PRIMARY));
            labelView.setTextColor(fgColor);
            if (iconView != null) {
                if (iconView.isColorMode()) {
                    if (entityId.startsWith("binary_sensor.") || entityId.startsWith("light.") || entityId.startsWith("switch.")) {
                        iconView.setActive(isActive);
                    } else {
                        iconView.setActive(true);
                    }
                }
                if (!showBg && entityId.startsWith("binary_sensor.")) {
                    iconView.setColor(isActive ? Theme.BADGE_LIGHT : Theme.TEXT_SECONDARY);
                } else {
                    iconView.setColor(fgColor);
                }
            }
        }

        if (text.isEmpty()) {
            if (lastLabelVis != GONE) {
                lastLabelVis = GONE;
                labelView.setVisibility(GONE);
            }
        } else {
            if (lastLabelVis != VISIBLE) {
                lastLabelVis = VISIBLE;
                labelView.setVisibility(VISIBLE);
            }
            if (!text.equals(lastLabelText)) {
                lastLabelText = text;
                labelView.setText(text);
            }
        }
    }
}
