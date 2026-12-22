package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import io.github.stuttererchen.homeview.KioskConfig;
import io.github.stuttererchen.homeview.ha.HaAuthHelper;

/**
 * Pure-native Apple-style Home Assistant & Panel Setup Overlay.
 * Shown on first launch (when HA URL/Token not configured) and accessible anytime
 * from Control Center -> "HA 配置". Also hints ADB broadcast configuration for
 * panels where typing a long token on screen is inconvenient.
 */
public final class SetupOverlay extends FrameLayout {

    public interface SetupListener {
        void onConfigSaved(boolean orientationChanged);
        void onOpenAppPicker();
    }

    private final SetupListener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final EditText urlInput;
    private final EditText tokenInput;
    private final EditText dashInput;
    private final TextView statusText;
    private final TextView[] orientBtns = new TextView[3];
    private final String[] orientValues = {"landscape", "portrait", "auto"};
    private final String[] orientLabels = {"横屏", "竖屏", "自动"};
    private String selectedOrientation = "landscape";
    private String initialOrientation = "landscape";

    public SetupOverlay(final Context ctx, final SetupListener listener) {
        super(ctx);
        this.listener = listener;
        setVisibility(GONE);
        setClickable(true);
        setFocusable(true);
        setBackgroundColor(0xA6000000);

        int dp12 = Theme.dp(ctx, 12);
        int dp16 = Theme.dp(ctx, 16);
        int dp20 = Theme.dp(ctx, 20);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                Math.min(Theme.dp(ctx, 620), ctx.getResources().getDisplayMetrics().widthPixels - Theme.dp(ctx, 48)),
                LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
        );
        scroll.setLayoutParams(slp);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp20, dp20, dp20, dp20);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dpf(ctx, 24f));
        bg.setColor(0xF21E242B);
        bg.setStroke(Theme.dp(ctx, 1), 0x33FFFFFF);
        card.setBackground(bg);

        // Title Row
        LinearLayout titleRow = new LinearLayout(ctx);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText("连接 Home Assistant");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        title.setTypeface(Fonts.bold(ctx));
        titleRow.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView closeBtn = new TextView(ctx);
        closeBtn.setText("✕");
        closeBtn.setTextColor(0xB3FFFFFF);
        closeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        closeBtn.setPadding(dp12, Theme.dp(ctx, 4), dp12, Theme.dp(ctx, 4));
        closeBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        titleRow.addView(closeBtn);
        card.addView(titleRow);

        TextView subtitle = new TextView(ctx);
        subtitle.setText("输入局域网地址与长期访问令牌（在 HA 个人资料 → 安全中创建）。也可通过电脑 ADB 一键写入。");
        subtitle.setTextColor(0xB3FFFFFF);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        subtitle.setPadding(0, Theme.dp(ctx, 6), 0, dp12);
        card.addView(subtitle);

        // HA URL
        card.addView(makeLabel(ctx, "Home Assistant 地址"));
        urlInput = makeInput(ctx, "http://192.168.1.10:8123", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        card.addView(urlInput, makeFieldLp(ctx));

        // Token
        card.addView(makeLabel(ctx, "长期访问令牌 (Long-Lived Access Token)"));
        tokenInput = makeInput(ctx, "eyJhbGciOiJIUzI1NiIsInR5cCI6...", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        card.addView(tokenInput, makeFieldLp(ctx));

        // Dashboard path
        card.addView(makeLabel(ctx, "仪表盘路径（可选，留空自动使用默认仪表盘或自动发现设备）"));
        dashInput = makeInput(ctx, "例如 lovelace-panel（留空即可）", InputType.TYPE_CLASS_TEXT);
        card.addView(dashInput, makeFieldLp(ctx));

        // Orientation row
        card.addView(makeLabel(ctx, "屏幕方向"));
        LinearLayout orientRow = new LinearLayout(ctx);
        orientRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView b = new TextView(ctx);
            b.setText(orientLabels[i]);
            b.setGravity(Gravity.CENTER);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            b.setTypeface(Fonts.semibold(ctx));
            b.setPadding(dp12, Theme.dp(ctx, 9), dp12, Theme.dp(ctx, 9));
            b.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectedOrientation = orientValues[idx];
                    refreshOrientButtons();
                }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) blp.leftMargin = Theme.dp(ctx, 8);
            orientRow.addView(b, blp);
            orientBtns[i] = b;
        }
        LinearLayout.LayoutParams orLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        orLp.topMargin = Theme.dp(ctx, 4);
        orLp.bottomMargin = dp12;
        card.addView(orientRow, orLp);

        // Status feedback
        statusText = new TextView(ctx);
        statusText.setTextColor(0xFF8BE9FD);
        statusText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        statusText.setPadding(0, Theme.dp(ctx, 2), 0, Theme.dp(ctx, 10));
        statusText.setVisibility(GONE);
        card.addView(statusText);

        // Action Buttons Row
        LinearLayout btnRow = new LinearLayout(ctx);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView intercomBtn = makeActionBtn(ctx, "原厂门禁/应用", 0x33FFFFFF, Color.WHITE);
        intercomBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
                if (listener != null) listener.onOpenAppPicker();
            }
        });
        LinearLayout.LayoutParams b0 = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        btnRow.addView(intercomBtn, b0);

        TextView testBtn = makeActionBtn(ctx, "测试连接", 0x4438BDF8, Color.WHITE);
        testBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                runConnectionTest(ctx);
            }
        });
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        b1.leftMargin = Theme.dp(ctx, 8);
        btnRow.addView(testBtn, b1);

        TextView saveBtn = makeActionBtn(ctx, "保存并连接", 0xFF2997FF, Color.WHITE);
        saveBtn.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                saveAndClose(ctx);
            }
        });
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.2f);
        b2.leftMargin = Theme.dp(ctx, 8);
        btnRow.addView(saveBtn, b2);

        card.addView(btnRow);

        // ADB hint footer
        TextView adbHint = new TextView(ctx);
        adbHint.setText("ADB 快捷配置：adb shell am broadcast -a io.github.stuttererchen.homeview.CONFIG --es ha_url <地址> --es ha_token <令牌>");
        adbHint.setTextColor(0x80FFFFFF);
        adbHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        adbHint.setTypeface(Typeface.MONOSPACE);
        adbHint.setPadding(0, dp12, 0, 0);
        card.addView(adbHint);

        scroll.addView(card);
        addView(scroll);
    }

    public void show() {
        Context ctx = getContext();
        KioskConfig.init(ctx);
        urlInput.setText(KioskConfig.getHaUrl(ctx));
        tokenInput.setText(KioskConfig.getHaToken(ctx));
        dashInput.setText(KioskConfig.getDashboardPath(ctx));
        selectedOrientation = KioskConfig.getOrientation(ctx);
        initialOrientation = selectedOrientation;
        refreshOrientButtons();
        statusText.setVisibility(GONE);
        setVisibility(VISIBLE);
        bringToFront();
    }

    public void dismiss() {
        setVisibility(GONE);
    }

    public boolean isShowing() {
        return getVisibility() == VISIBLE;
    }

    private void refreshOrientButtons() {
        Context ctx = getContext();
        for (int i = 0; i < orientBtns.length; i++) {
            boolean active = orientValues[i].equalsIgnoreCase(selectedOrientation);
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(Theme.dpf(ctx, 12f));
            d.setColor(active ? 0xFF2997FF : 0x26FFFFFF);
            orientBtns[i].setBackground(d);
            orientBtns[i].setTextColor(active ? Color.WHITE : 0xCCFFFFFF);
        }
    }

    private void runConnectionTest(final Context ctx) {
        final String url = urlInput.getText().toString().trim();
        final String tok = tokenInput.getText().toString().trim();
        statusText.setVisibility(VISIBLE);
        statusText.setTextColor(0xFF8BE9FD);
        statusText.setText("正在测试连接到 " + url + " ...");

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    HaAuthHelper helper = new HaAuthHelper(ctx);
                    helper.testConnection(url, tok);
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            statusText.setTextColor(0xFF4ADE80);
                            statusText.setText("✓ 连接成功！可以点击「保存并连接」。");
                        }
                    });
                } catch (final Exception e) {
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            statusText.setTextColor(0xFFF87171);
                            statusText.setText("✗ " + (e.getMessage() != null ? e.getMessage() : "无法连接"));
                        }
                    });
                }
            }
        }, "ha-test-conn").start();
    }

    private void saveAndClose(Context ctx) {
        String url = urlInput.getText().toString().trim();
        String tok = tokenInput.getText().toString().trim();
        String dash = dashInput.getText().toString().trim();
        if (url.isEmpty() || tok.isEmpty()) {
            statusText.setVisibility(VISIBLE);
            statusText.setTextColor(0xFFF87171);
            statusText.setText("请填写 Home Assistant 地址和长期访问令牌");
            return;
        }
        KioskConfig.saveConnection(ctx, url, tok, dash);
        boolean orientChanged = !selectedOrientation.equalsIgnoreCase(initialOrientation);
        KioskConfig.saveOrientation(ctx, selectedOrientation);
        Toast.makeText(ctx, "已保存 Home Assistant 配置", Toast.LENGTH_SHORT).show();
        dismiss();
        if (listener != null) {
            listener.onConfigSaved(orientChanged);
        }
    }

    private TextView makeLabel(Context ctx, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(0xCCFFFFFF);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setTypeface(Fonts.semibold(ctx));
        tv.setPadding(Theme.dp(ctx, 2), Theme.dp(ctx, 6), 0, Theme.dp(ctx, 4));
        return tv;
    }

    private EditText makeInput(Context ctx, String hint, int inputType) {
        EditText et = new EditText(ctx);
        et.setHint(hint);
        et.setHintTextColor(0x66FFFFFF);
        et.setTextColor(Color.WHITE);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        et.setSingleLine(true);
        et.setInputType(inputType);
        et.setPadding(Theme.dp(ctx, 12), Theme.dp(ctx, 10), Theme.dp(ctx, 12), Theme.dp(ctx, 10));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dpf(ctx, 12f));
        bg.setColor(0x22FFFFFF);
        bg.setStroke(Theme.dp(ctx, 1), 0x33FFFFFF);
        et.setBackground(bg);
        return et;
    }

    private LinearLayout.LayoutParams makeFieldLp(Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Theme.dp(ctx, 6);
        return lp;
    }

    private TextView makeActionBtn(Context ctx, String label, int bgColor, int textColor) {
        TextView btn = new TextView(ctx);
        btn.setText(label);
        btn.setTextColor(textColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        btn.setTypeface(Fonts.semibold(ctx));
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 11), Theme.dp(ctx, 10), Theme.dp(ctx, 11));
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dpf(ctx, 14f));
        bg.setColor(bgColor);
        btn.setBackground(bg);
        return btn;
    }
}
