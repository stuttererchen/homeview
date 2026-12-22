package io.github.stuttererchen.homeview;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;

import io.github.stuttererchen.homeview.ha.KioskRuntime;
import io.github.stuttererchen.homeview.ha.StateStore;
import io.github.stuttererchen.homeview.ui.MdiIcons;

/**
 * ADB-friendly configuration & diagnostics receiver inspired by Aerial's ConfigReceiver:
 *   adb shell am broadcast -a io.github.stuttererchen.homeview.CONFIG \
 *       -n io.github.stuttererchen.homeview/.ConfigReceiver \
 *       --es ha_url http://192.168.1.10:8123 \
 *       --es ha_token <LONG_LIVED_TOKEN> \
 *       --es dashboard_path "" \
 *       --es panel_profile '{"minBrightness":10,"maxBrightness":255}'
 */
public final class ConfigReceiver extends BroadcastReceiver {
    private static final String TAG = "HomeViewConfig";
    public static final String ACTION_CONFIG = "io.github.stuttererchen.homeview.CONFIG";
    public static final String ACTION_CONFIG_CHANGED = "io.github.stuttererchen.homeview.ACTION_CONFIG_CHANGED";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        KioskConfig.init(context);

        boolean changedConn = false;
        boolean changedProfile = false;
        boolean changedUi = false;
        StringBuilder reply = new StringBuilder();

        if (intent.hasExtra("ha_url")) {
            String url = intent.getStringExtra("ha_url");
            KioskConfig.saveHaUrl(context, url);
            changedConn = true;
            reply.append("ha_url=").append(KioskConfig.getHaUrl(context)).append("; ");
        }
        if (intent.hasExtra("ha_token")) {
            String token = intent.getStringExtra("ha_token");
            KioskConfig.saveHaToken(context, token);
            changedConn = true;
            reply.append("ha_token=").append(token != null && !token.trim().isEmpty() ? "<set>" : "<cleared>").append("; ");
        }
        if (intent.hasExtra("dashboard_path")) {
            String dp = intent.getStringExtra("dashboard_path");
            KioskConfig.saveDashboardPath(context, dp);
            changedConn = true;
            reply.append("dashboard_path=").append(KioskConfig.getDashboardPath(context)).append("; ");
        }
        if (intent.hasExtra("home_title")) {
            KioskConfig.saveHomeTitle(context, intent.getStringExtra("home_title"));
            changedUi = true;
            reply.append("home_title=").append(KioskConfig.getHomeTitle(context)).append("; ");
        }
        if (intent.hasExtra("orientation")) {
            KioskConfig.saveOrientation(context, intent.getStringExtra("orientation"));
            changedUi = true;
            reply.append("orientation=").append(KioskConfig.getOrientation(context)).append("; ");
        }
        if (intent.hasExtra("intercom_package")) {
            KioskConfig.saveIntercomPackage(context, intent.getStringExtra("intercom_package"));
            changedUi = true;
            reply.append("intercom_package=").append(KioskConfig.getIntercomPackage(context)).append("; ");
        }
        if (intent.hasExtra("standby_idle_sec")) {
            KioskConfig.saveStandbyIdleSeconds(context, intent.getIntExtra("standby_idle_sec", 90));
            changedUi = true;
            reply.append("standby_idle_sec=").append(KioskConfig.getStandbyIdleSeconds(context)).append("; ");
        }
        if (intent.hasExtra("panel_profile")) {
            String json = intent.getStringExtra("panel_profile");
            boolean ok = PanelProfile.saveCustomJson(context, json);
            if (ok) {
                changedProfile = true;
                MdiIcons.applyProfileOverrides(PanelProfile.get(context));
                reply.append("panel_profile=").append(PanelProfile.get(context).rawJson).append("; ");
            } else {
                reply.append("panel_profile=ERROR(not valid JSON); ");
            }
        }

        if (intent.getBooleanExtra("list_launchers", false)) {
            JSONArray arr = new JSONArray();
            try {
                PackageManager pm = context.getPackageManager();
                Intent homeIntent = new Intent(Intent.ACTION_MAIN);
                homeIntent.addCategory(Intent.CATEGORY_HOME);
                List<ResolveInfo> list = pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY);
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo == null) continue;
                    JSONObject item = new JSONObject();
                    item.put("package", ri.activityInfo.packageName);
                    item.put("activity", ri.activityInfo.name);
                    item.put("label", String.valueOf(ri.loadLabel(pm)));
                    arr.put(item);
                }
            } catch (Exception ignored) {
            }
            reply.append("launchers=").append(arr.toString()).append("; ");
        }

        if (intent.getBooleanExtra("dump_status", false) || reply.length() == 0) {
            try {
                KioskRuntime rt = KioskRuntime.get(context);
                StateStore store = rt.getStateStore();
                PanelProfile prof = PanelProfile.get(context);
                JSONObject st = new JSONObject();
                st.put("version", KioskConfig.VERSION_NAME);
                st.put("model", Build.MODEL);
                st.put("sdk", Build.VERSION.SDK_INT);
                st.put("configured", KioskConfig.isConfigured(context));
                st.put("ha_connected", store.isConnected());
                st.put("ha_status", store.getStatusText());
                st.put("entity_count", store.size());
                st.put("dashboard_path", KioskConfig.getDashboardPath(context));
                st.put("orientation", KioskConfig.getOrientation(context));
                st.put("intercom_package", KioskConfig.getIntercomPackage(context));
                st.put("profile_source", prof.source);
                st.put("brightness_range", prof.minBrightness + ".." + prof.maxBrightness);
                reply.append(st.toString());
            } catch (Exception e) {
                reply.append("status_error=").append(e.getMessage());
            }
        }

        if (changedConn || changedProfile) {
            try {
                KioskRuntime rt = KioskRuntime.get(context);
                if (changedProfile) {
                    rt.reloadProfile();
                }
                if (changedConn) {
                    rt.getWsClient().forceReconnect();
                }
            } catch (Exception ignored) {
            }
        }
        if (changedConn || changedProfile || changedUi) {
            Intent notify = new Intent(ACTION_CONFIG_CHANGED);
            notify.setPackage(context.getPackageName());
            context.sendBroadcast(notify);
        }

        String out = reply.toString().trim();
        Log.i(TAG, out);
        if (isOrderedBroadcast()) {
            setResultData(out);
        }
    }
}
