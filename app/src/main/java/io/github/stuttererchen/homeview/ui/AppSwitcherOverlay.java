package io.github.stuttererchen.homeview.ui;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.stuttererchen.homeview.KioskConfig;

/**
 * Stock intercom / OEM launcher / installed app quick-switcher.
 * Follows Aerial's core principle: never disable or uninstall stock system/intercom apps —
 * users can always switch back to their vendor doorphone/intercom or any Android app in one tap,
 * and long-press to pin their preferred intercom app for instant launch.
 */
public final class AppSwitcherOverlay extends FrameLayout {

    private static final class AppEntry {
        final String packageName;
        final String activityName;
        final String label;
        final Drawable icon;
        final boolean isLauncherOrIntercom;

        AppEntry(String packageName, String activityName, String label, Drawable icon, boolean isLauncherOrIntercom) {
            this.packageName = packageName;
            this.activityName = activityName;
            this.label = label;
            this.icon = icon;
            this.isLauncherOrIntercom = isLauncherOrIntercom;
        }
    }

    private final LinearLayout listContainer;
    private final TextView subtitleView;

    public AppSwitcherOverlay(Context ctx) {
        super(ctx);
        setVisibility(GONE);
        setClickable(true);
        setFocusable(true);
        setBackgroundColor(0x99000000);
        setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });

        int dp16 = Theme.dp(ctx, 16);
        int dp20 = Theme.dp(ctx, 20);

        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp20, dp16, dp20, dp16);
        card.setClickable(true);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(Theme.dpf(ctx, 24f));
        bg.setColor(0xF21E242B);
        bg.setStroke(Theme.dp(ctx, 1), 0x33FFFFFF);
        card.setBackground(bg);

        int maxW = Math.min(Theme.dp(ctx, 520), ctx.getResources().getDisplayMetrics().widthPixels - Theme.dp(ctx, 48));
        int maxH = Math.min(Theme.dp(ctx, 540), ctx.getResources().getDisplayMetrics().heightPixels - Theme.dp(ctx, 64));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(maxW, maxH, Gravity.CENTER);
        card.setLayoutParams(clp);

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(ctx);
        title.setText("原厂门禁与应用");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f);
        title.setTypeface(Fonts.bold(ctx));
        header.addView(title, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView close = new TextView(ctx);
        close.setText("✕");
        close.setTextColor(0xB3FFFFFF);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        close.setPadding(Theme.dp(ctx, 10), Theme.dp(ctx, 4), Theme.dp(ctx, 6), Theme.dp(ctx, 4));
        close.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });
        header.addView(close);
        card.addView(header);

        subtitleView = new TextView(ctx);
        subtitleView.setText("点击打开对应应用；长按可设为「默认原厂门禁/桌面」快捷入口。");
        subtitleView.setTextColor(0x99FFFFFF);
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        subtitleView.setPadding(0, Theme.dp(ctx, 4), 0, Theme.dp(ctx, 10));
        card.addView(subtitleView);

        ScrollView scroll = new ScrollView(ctx);
        scroll.setVerticalScrollBarEnabled(false);
        listContainer = new LinearLayout(ctx);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listContainer);
        card.addView(scroll, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));

        addView(card);
    }

    public void show() {
        populateApps();
        setVisibility(VISIBLE);
        bringToFront();
    }

    public void dismiss() {
        setVisibility(GONE);
    }

    public boolean isShowing() {
        return getVisibility() == VISIBLE;
    }

    public static boolean launchPinnedIntercomOrFallback(Context ctx) {
        String pinned = KioskConfig.getIntercomPackage(ctx);
        if (pinned != null && !pinned.isEmpty()) {
            if (launchPackage(ctx, pinned)) {
                return true;
            }
        }
        return false;
    }

    public static boolean launchPackage(Context ctx, String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            if (launch == null) {
                Intent home = new Intent(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
                home.setPackage(pkg);
                List<ResolveInfo> ris = pm.queryIntentActivities(home, 0);
                if (ris != null && !ris.isEmpty() && ris.get(0).activityInfo != null) {
                    launch = new Intent(Intent.ACTION_MAIN);
                    launch.setClassName(pkg, ris.get(0).activityInfo.name);
                }
            }
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(launch);
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private void populateApps() {
        Context ctx = getContext();
        listContainer.removeAllViews();
        PackageManager pm = ctx.getPackageManager();
        String selfPkg = ctx.getPackageName();
        String pinnedPkg = KioskConfig.getIntercomPackage(ctx);

        Set<String> seen = new HashSet<>();
        List<AppEntry> entries = new ArrayList<>();

        // 1. Collect other HOME launchers (stock panel/intercom UIs often register as HOME)
        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> homes = pm.queryIntentActivities(homeIntent, 0);
        if (homes != null) {
            for (ResolveInfo ri : homes) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (selfPkg.equals(pkg) || seen.contains(pkg)) continue;
                seen.add(pkg);
                entries.add(new AppEntry(
                        pkg,
                        ri.activityInfo.name,
                        String.valueOf(ri.loadLabel(pm)),
                        ri.loadIcon(pm),
                        true
                ));
            }
        }

        // 2. Collect normal launchable apps
        Intent mainIntent = new Intent(Intent.ACTION_MAIN);
        mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> apps = pm.queryIntentActivities(mainIntent, 0);
        if (apps != null) {
            for (ResolveInfo ri : apps) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (selfPkg.equals(pkg) || seen.contains(pkg)) continue;
                seen.add(pkg);
                String lbl = String.valueOf(ri.loadLabel(pm));
                boolean likelyIntercom = isLikelyIntercom(pkg, lbl);
                entries.add(new AppEntry(pkg, ri.activityInfo.name, lbl, ri.loadIcon(pm), likelyIntercom));
            }
        }

        Collections.sort(entries, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                boolean aPin = a.packageName.equals(pinnedPkg);
                boolean bPin = b.packageName.equals(pinnedPkg);
                if (aPin != bPin) return aPin ? -1 : 1;
                if (a.isLauncherOrIntercom != b.isLauncherOrIntercom) {
                    return a.isLauncherOrIntercom ? -1 : 1;
                }
                return a.label.compareToIgnoreCase(b.label);
            }
        });

        if (entries.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText("未找到其他可启动应用");
            empty.setTextColor(0x99FFFFFF);
            empty.setPadding(0, Theme.dp(ctx, 20), 0, Theme.dp(ctx, 20));
            empty.setGravity(Gravity.CENTER);
            listContainer.addView(empty);
            return;
        }

        for (final AppEntry entry : entries) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(Theme.dp(ctx, 12), Theme.dp(ctx, 10), Theme.dp(ctx, 12), Theme.dp(ctx, 10));

            boolean isPinned = entry.packageName.equals(pinnedPkg);
            GradientDrawable rbg = new GradientDrawable();
            rbg.setCornerRadius(Theme.dpf(ctx, 14f));
            rbg.setColor(isPinned ? 0x332997FF : 0x1AFFFFFF);
            if (isPinned) rbg.setStroke(Theme.dp(ctx, 1), 0x802997FF);
            row.setBackground(rbg);

            ImageView iv = new ImageView(ctx);
            iv.setImageDrawable(entry.icon);
            int iconSz = Theme.dp(ctx, 34);
            row.addView(iv, new LinearLayout.LayoutParams(iconSz, iconSz));

            LinearLayout textCol = new LinearLayout(ctx);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = Theme.dp(ctx, 12);

            TextView name = new TextView(ctx);
            String badge = isPinned ? "  ★ 默认入口" : (entry.isLauncherOrIntercom ? "  · 原厂/门禁" : "");
            name.setText(entry.label + badge);
            name.setTextColor(Color.WHITE);
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
            name.setTypeface(Fonts.semibold(ctx));
            textCol.addView(name);

            TextView pkgView = new TextView(ctx);
            pkgView.setText(entry.packageName);
            pkgView.setTextColor(0x80FFFFFF);
            pkgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
            textCol.addView(pkgView);

            row.addView(textCol, tlp);

            row.setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    dismiss();
                    try {
                        Intent intent = new Intent(Intent.ACTION_MAIN);
                        intent.setClassName(entry.packageName, entry.activityName);
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        getContext().startActivity(intent);
                    } catch (Exception e) {
                        if (!launchPackage(getContext(), entry.packageName)) {
                            Toast.makeText(getContext(), "无法启动 " + entry.label, Toast.LENGTH_SHORT).show();
                        }
                    }
                }
            });
            row.setOnLongClickListener(new OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    KioskConfig.saveIntercomPackage(getContext(), entry.packageName);
                    Toast.makeText(getContext(), "已设「" + entry.label + "」为默认原厂门禁入口", Toast.LENGTH_SHORT).show();
                    populateApps();
                    return true;
                }
            });

            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            rowLp.bottomMargin = Theme.dp(ctx, 8);
            listContainer.addView(row, rowLp);
        }
    }

    private static boolean isLikelyIntercom(String pkg, String label) {
        String s = (pkg + " " + label).toLowerCase(Locale.US);
        return s.contains("intercom") || s.contains("door") || s.contains("sip")
                || s.contains("talk") || s.contains("launcher") || s.contains("judian")
                || s.contains("dnake") || s.contains("leelen") || s.contains("aurine")
                || s.contains("门禁") || s.contains("对讲") || s.contains("呼叫") || s.contains("可视");
    }
}
