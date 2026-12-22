package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.StateStore;

public final class SeparatorView extends LinearLayout {
    public SeparatorView(Context ctx, JSONObject cfg, StateStore store, HaWebSocketClient ws) {
        super(ctx);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(Theme.dp(ctx, 2), Theme.dp(ctx, 4), Theme.dp(ctx, 2), Theme.dp(ctx, 2));

        TextView title = new TextView(ctx);
        title.setText(cfg.optString("name", "") + " ›");
        title.setTextColor(Theme.TEXT_SECONDARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.0f);
        title.setTypeface(Fonts.semibold(ctx));
        title.setSingleLine(true);
        addView(title, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT));

        View spacer = new View(ctx);
        addView(spacer, new LayoutParams(0, 1, 1f));

        JSONArray subs = cfg.optJSONArray("sub_button");
        if (subs != null) {
            for (int i = 0; i < subs.length(); i++) {
                JSONObject sb = subs.optJSONObject(i);
                if (sb == null) continue;
                SubButtonPillView pill = new SubButtonPillView(ctx, sb, null, store, ws, true);
                LayoutParams plp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
                if (i > 0) plp.leftMargin = Theme.dp(ctx, 6);
                addView(pill, plp);
            }
        }
    }
}
