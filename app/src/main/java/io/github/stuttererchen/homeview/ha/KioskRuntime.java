package io.github.stuttererchen.homeview.ha;

import android.content.Context;
import android.os.SystemClock;

import io.github.stuttererchen.homeview.KioskConfig;
import io.github.stuttererchen.homeview.PanelProfile;
import io.github.stuttererchen.homeview.PhysicalKeyController;
import io.github.stuttererchen.homeview.standby.AwakePresenceBrightnessController;
import io.github.stuttererchen.homeview.ui.MdiIcons;

/**
 * Process-wide Home Assistant runtime shared by MainActivity, WakeGuardService,
 * and StandbyDreamService so StandBy attaches with instant live state and zero duplicate WS sockets.
 */
public final class KioskRuntime {
    private static volatile KioskRuntime instance;

    public static final class PendingDetailTarget {
        public final String entityId;
        public final String title;
        public final String iconName;
        public final float sourceCenterX;
        public final float sourceCenterY;

        public PendingDetailTarget(String entityId, String title, String iconName) {
            this(entityId, title, iconName, Float.NaN, Float.NaN);
        }

        public PendingDetailTarget(String entityId, String title, String iconName,
                                   float sourceCenterX, float sourceCenterY) {
            this.entityId = entityId;
            this.title = title;
            this.iconName = iconName;
            this.sourceCenterX = sourceCenterX;
            this.sourceCenterY = sourceCenterY;
        }
    }

    private final Context appContext;
    private final StateStore stateStore;
    private final ConfigManager configManager;
    private final HaWebSocketClient wsClient;
    private final AwakePresenceBrightnessController presenceBrightness;
    private final PhysicalKeyController physicalKeyController;
    private volatile long lastStandbyExitUptimeMs = 0L;
    private volatile Runnable standbyAttachedListener;
    private volatile PendingDetailTarget pendingDetailTarget;
    private volatile long pendingDetailUptimeMs = 0L;

    private KioskRuntime(Context appContext) {
        this.appContext = appContext;
        KioskConfig.init(appContext);
        this.stateStore = new StateStore();
        this.configManager = new ConfigManager(appContext);
        this.wsClient = new HaWebSocketClient(appContext, stateStore, null);
        this.presenceBrightness = new AwakePresenceBrightnessController(appContext);
        this.physicalKeyController = new PhysicalKeyController(appContext, stateStore, wsClient);
    }

    public static KioskRuntime get(Context ctx) {
        KioskRuntime cur = instance;
        if (cur == null) {
            synchronized (KioskRuntime.class) {
                cur = instance;
                if (cur == null) {
                    cur = new KioskRuntime(ctx.getApplicationContext());
                    instance = cur;
                }
            }
        }
        return cur;
    }

    public void ensureStarted() {
        MdiIcons.ensureLoaded(appContext);
        MdiIcons.applyProfileOverrides(PanelProfile.get(appContext));
        presenceBrightness.start(stateStore);
        physicalKeyController.start();
        wsClient.start();
    }

    public void reloadProfile() {
        PanelProfile prof = PanelProfile.reload(appContext);
        MdiIcons.applyProfileOverrides(prof);
        physicalKeyController.reloadBindings();
        presenceBrightness.reloadProfile();
    }

    public void onStandbyStateChanged(boolean inStandby) {
        presenceBrightness.onStandbyStateChanged(inStandby);
    }

    public void onUserInteraction() {
        presenceBrightness.onUserInteraction();
    }

    public AwakePresenceBrightnessController getPresenceBrightnessController() {
        return presenceBrightness;
    }

    public void setUserAwakeBrightness(int hwBrightness, boolean persist) {
        presenceBrightness.setUserAwakeBrightness(hwBrightness, persist);
    }

    public StateStore getStateStore() {
        return stateStore;
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public HaWebSocketClient getWsClient() {
        return wsClient;
    }

    public void setConfigCallback(HaWebSocketClient.ConfigCallback cb) {
        wsClient.setConfigCallback(cb);
    }

    public void setStandbyAttachedListener(Runnable listener) {
        standbyAttachedListener = listener;
    }

    public void notifyStandbyAttached() {
        Runnable l = standbyAttachedListener;
        if (l != null) {
            l.run();
        }
    }

    public void markStandbyExited() {
        lastStandbyExitUptimeMs = SystemClock.uptimeMillis();
    }

    public boolean consumeRecentStandbyExit(long maxAgeMs) {
        long t = lastStandbyExitUptimeMs;
        if (t > 0L && (SystemClock.uptimeMillis() - t) <= maxAgeMs) {
            lastStandbyExitUptimeMs = 0L;
            return true;
        }
        return false;
    }

    public void setPendingDetailTarget(String entityId, String title, String iconName) {
        setPendingDetailTarget(entityId, title, iconName, Float.NaN, Float.NaN);
    }

    public void setPendingDetailTarget(String entityId, String title, String iconName,
                                       float sourceCenterX, float sourceCenterY) {
        if (entityId == null || entityId.isEmpty()) {
            pendingDetailTarget = null;
            pendingDetailUptimeMs = 0L;
        } else {
            pendingDetailTarget = new PendingDetailTarget(entityId, title, iconName, sourceCenterX, sourceCenterY);
            pendingDetailUptimeMs = SystemClock.uptimeMillis();
        }
    }

    public PendingDetailTarget consumePendingDetailTarget(long maxAgeMs) {
        PendingDetailTarget target = pendingDetailTarget;
        long t = pendingDetailUptimeMs;
        pendingDetailTarget = null;
        pendingDetailUptimeMs = 0L;
        if (target != null && t > 0L && (SystemClock.uptimeMillis() - t) <= maxAgeMs) {
            return target;
        }
        return null;
    }
}
