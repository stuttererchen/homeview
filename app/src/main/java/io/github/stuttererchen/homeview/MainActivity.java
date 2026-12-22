package io.github.stuttererchen.homeview;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.WallpaperManager;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.io.FileDescriptor;
import java.io.PrintWriter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import io.github.stuttererchen.homeview.ha.ConfigManager;
import io.github.stuttererchen.homeview.ha.EntityAutoDiscovery;
import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.KioskRuntime;
import io.github.stuttererchen.homeview.ha.StateStore;
import io.github.stuttererchen.homeview.standby.InAppStandbyController;
import io.github.stuttererchen.homeview.standby.StandbyBrightnessController;
import io.github.stuttererchen.homeview.standby.StandbyModel;
import io.github.stuttererchen.homeview.ui.AppSwitcherOverlay;
import io.github.stuttererchen.homeview.ui.AuroraWallpaper;
import io.github.stuttererchen.homeview.ui.BottomNavBarView;
import io.github.stuttererchen.homeview.ui.ControlCenterOverlay;
import io.github.stuttererchen.homeview.ui.DashboardBuilder;
import io.github.stuttererchen.homeview.ui.DeviceDetailOverlay;
import io.github.stuttererchen.homeview.ui.Fonts;
import io.github.stuttererchen.homeview.ui.GlassDrawable;
import io.github.stuttererchen.homeview.ui.HomeViewHeaderBar;
import io.github.stuttererchen.homeview.ui.MdiIcons;
import io.github.stuttererchen.homeview.ui.MotionHelper;
import io.github.stuttererchen.homeview.ui.OverviewPopoverOverlay;
import io.github.stuttererchen.homeview.ui.SceneBarView;
import io.github.stuttererchen.homeview.ui.SeparatorView;
import io.github.stuttererchen.homeview.ui.SetupOverlay;
import io.github.stuttererchen.homeview.ui.Theme;

/**
 * Pure Android Native Kiosk Activity (v4.0):
 * - True IMMERSIVE_STICKY fullscreen (no browser, no URL bar, no fullscreen toast, no AccessibilityService)
 * - Keeps all 4 room pages attached in memory for instant <16ms tab switching
 * - Connects directly to Home Assistant WebSocket API with automatic config & state sync
 */
public class MainActivity extends Activity implements HaWebSocketClient.ConfigCallback, StateStore.ConnectionListener {
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private StateStore stateStore;
    private ConfigManager configManager;
    private HaWebSocketClient wsClient;

    private static final String PREF_KIOSK_OPS = "homeplay_prefs";
    private static final String KEY_DPM_STATUS_BAR_DISABLED = "dpm_status_bar_disabled";
    private static final String KEY_THEME_MODE = "theme_mode_override";
    private static final String KEY_THEME_PALETTE = "theme_palette";
    private static final String PROP_JD_SWIP_TOP = "persist.sys.jd.swipTop";
    private int currentThemePalette = Theme.PALETTE_APRICOT;

    private GestureRootLayout rootLayout;
    private FrameLayout contentStage;
    private FrameLayout pagesContainer;
    private HomeViewHeaderBar headerBar;
    private OverviewPopoverOverlay overviewPopover;
    private DeviceDetailOverlay deviceDetailOverlay;
    private ControlCenterOverlay controlCenter;
    private SetupOverlay setupOverlay;
    private AppSwitcherOverlay appSwitcherOverlay;
    private BottomNavBarView navBar;
    private boolean usingAutoDashboard = false;
    private boolean configReceiverRegistered = false;

    private final BroadcastReceiver configChangedReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            applyConfiguredOrientation();
            if (setupOverlay != null && setupOverlay.isShowing() && KioskConfig.isConfigured(MainActivity.this)) {
                setupOverlay.dismiss();
            }
        }
    };

    private final StateStore.GlobalListener autoDashboardListener = new StateStore.GlobalListener() {
        @Override
        public void onStatesReplaced() {
            if (usingAutoDashboard && stateStore != null && stateStore.size() > 0) {
                final JSONObject autoCfg = EntityAutoDiscovery.buildAutoDashboard(
                        stateStore, PanelProfile.get(MainActivity.this));
                if (autoCfg.optJSONArray("views") != null && autoCfg.optJSONArray("views").length() > 0) {
                    rebuildDashboardUi(autoCfg);
                }
            }
        }

        @Override
        public void onStateUpdated(String entityId, EntityState state) {
        }
    };

    private final DeviceDetailOverlay.DetailOpener detailOpener = new DeviceDetailOverlay.DetailOpener() {
        @Override
        public void openDeviceDetail(String entityId, String title, String iconName, JSONObject cardCfg) {
            openDeviceDetailFromOrigin(entityId, title, iconName, cardCfg, Float.NaN, Float.NaN);
        }
    };

    private void openDeviceDetailFromOrigin(String entityId, String title, String iconName, JSONObject cardCfg,
                                            float sourceCenterX, float sourceCenterY) {
        if (overviewPopover != null && overviewPopover.isShowing()) {
            overviewPopover.dismiss();
        }
        if (controlCenter != null && controlCenter.isOpenOrAnimating()) {
            controlCenter.dismissImmediate();
        }
        if (deviceDetailOverlay != null) {
            deviceDetailOverlay.show(entityId, title, iconName, cardCfg, sourceCenterX, sourceCenterY);
        }
    }
    private View connDot;
    private View standbyPullScrim;
    private View standbyVeil;
    private View topHeaderScrim;
    private InAppStandbyController inAppStandby;
    private Runnable pendingUnlockRouteRunnable;
    private float pullHeaderTravelPx = 0f;
    private float pullNavTravelPx = 0f;
    private boolean pullStageLayerActive = false;
    private final Runnable standbyPrewarmRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isFinishing() && !isDestroyed() && inAppStandby != null) {
                inAppStandby.prewarm();
            }
        }
    };
    private boolean currentThemeNight = false;
    private int debugThemeOverride = 0; // 0=auto, 1=day, 2=night
    private final Runnable themeCheckRunnable = new Runnable() {
        @Override
        public void run() {
            syncThemeWithClock();
            mainHandler.postDelayed(this, 60_000L);
        }
    };

    private boolean standbyTransitioning = false;
    private boolean pendingWakeReveal = false;
    private long standbyLaunchAtMs = 0L;
    private final Runnable standbyFallbackRunnable = new Runnable() {
        @Override
        public void run() {
            standbyTransitioning = false;
            pendingWakeReveal = false;
            standbyLaunchAtMs = 0L;
            playWakeReveal();
        }
    };

    private JSONObject currentDashboardCfg;
    private final List<View> pageViews = new ArrayList<>();
    private final List<String> tabTitles = new ArrayList<>();
    private int currentTabIndex = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        KioskConfig.init(this);
        applyConfiguredOrientation();
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        applyImmersiveFullscreen();
        getWindow().setBackgroundDrawable(null);

        // Start foreground wake-guard service (production package only; preview ignores missing service safely)
        try {
            Intent svc = new Intent(this, WakeGuardService.class);
            startForegroundService(svc);
        } catch (Exception ignored) {
        }

        KioskRuntime runtime = KioskRuntime.get(this);
        stateStore = runtime.getStateStore();
        configManager = runtime.getConfigManager();
        wsClient = runtime.getWsClient();
        runtime.setConfigCallback(this);
        runtime.ensureStarted();

        int savedTheme = getSharedPreferences(PREF_KIOSK_OPS, MODE_PRIVATE).getInt(KEY_THEME_MODE, 0);
        debugThemeOverride = (savedTheme >= 0 && savedTheme <= 2) ? savedTheme : 0;
        int savedPalette = getSharedPreferences(PREF_KIOSK_OPS, MODE_PRIVATE)
                .getInt(KEY_THEME_PALETTE, Theme.PALETTE_APRICOT);
        currentThemePalette = Theme.clampPalette(savedPalette);
        parseDebugThemeExtra(getIntent());
        currentThemeNight = resolveEffectiveNight();
        Theme.apply(currentThemePalette, currentThemeNight);
        pullHeaderTravelPx = Theme.dpf(this, 24f);
        pullNavTravelPx = Theme.dpf(this, 28f);

        rootLayout = new GestureRootLayout(this);
        rootLayout.setBackground(AuroraWallpaper.createDrawable(this, getResources()));

        contentStage = new FrameLayout(this);
        rootLayout.addView(contentStage, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        pagesContainer = new FrameLayout(this);
        contentStage.addView(pagesContainer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        topHeaderScrim = new View(this) {
            @Override
            public boolean hasOverlappingRendering() {
                return false;
            }
        };
        topHeaderScrim.forceHasOverlappingRendering(false);
        topHeaderScrim.setClickable(false);
        topHeaderScrim.setBackground(makeTopScrimDrawable());
        FrameLayout.LayoutParams tslp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                Theme.dp(this, 64f)
        );
        tslp.gravity = Gravity.TOP;
        contentStage.addView(topHeaderScrim, tslp);

        // Tiny subtle top-right status indicator (only visible when disconnected)
        connDot = new View(this);
        int dotSize = Theme.dp(this, 8);
        connDot.setBackground(Theme.pill(Theme.BADGE_HEAT, dotSize * 0.5f));
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dotSize, dotSize);
        dlp.gravity = Gravity.TOP | Gravity.END;
        dlp.topMargin = Theme.dp(this, 6);
        dlp.rightMargin = Theme.dp(this, 8);
        contentStage.addView(connDot, dlp);

        deviceDetailOverlay = new DeviceDetailOverlay(this, stateStore, wsClient);
        contentStage.addView(deviceDetailOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        controlCenter = createControlCenterOverlay();
        rootLayout.addView(controlCenter, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        standbyPullScrim = new View(this) {
            @Override
            public boolean hasOverlappingRendering() {
                return false;
            }
        };
        standbyPullScrim.forceHasOverlappingRendering(false);
        standbyPullScrim.setBackgroundColor(Theme.MODAL_SCRIM_DARK);
        standbyPullScrim.setAlpha(0f);
        standbyPullScrim.setVisibility(View.GONE);
        rootLayout.addView(standbyPullScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        inAppStandby = new InAppStandbyController(this, stateStore, new InAppStandbyController.HostCallback() {
            @Override
            public void onLockStarted() {
                handleInAppLockStarted();
            }

            @Override
            public void onLockBackdropOpaque() {
                handleInAppLockBackdropOpaque();
            }

            @Override
            public void onLockCompleted() {
            }

            @Override
            public void onUnlockStarted(String targetEntityId, String targetTitle, String targetIcon,
                                        float sourceCenterX, float sourceCenterY, boolean wasInterruptedLock) {
                handleInAppUnlockStarted(targetEntityId, targetTitle, targetIcon,
                        sourceCenterX, sourceCenterY, wasInterruptedLock);
            }

            @Override
            public void onUnlockCompleted() {
            }

            @Override
            public void onPullStarted() {
                handleInAppPullStarted();
            }

            @Override
            public void onPullProgressChanged(float progress) {
                handleInAppPullProgressChanged(progress);
            }

            @Override
            public void onPullCancelled() {
                handleInAppPullCancelled();
            }
        });
        inAppStandby.setPalette(currentThemePalette);
        inAppStandby.setDebugNightOverride(debugThemeOverride);
        rootLayout.addView(inAppStandby.getView(), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        standbyVeil = new View(this) {
            @Override
            public boolean hasOverlappingRendering() {
                return false;
            }
        };
        standbyVeil.forceHasOverlappingRendering(false);
        standbyVeil.setBackgroundColor(Theme.BG_SCREEN);
        standbyVeil.setAlpha(0f);
        standbyVeil.setVisibility(View.GONE);
        rootLayout.addView(standbyVeil, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        appSwitcherOverlay = new AppSwitcherOverlay(this);
        rootLayout.addView(appSwitcherOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        setupOverlay = new SetupOverlay(this, new SetupOverlay.SetupListener() {
            @Override
            public void onConfigSaved(boolean orientationChanged) {
                if (orientationChanged) {
                    applyConfiguredOrientation();
                }
                usingAutoDashboard = false;
                wsClient.forceReconnect();
            }

            @Override
            public void onOpenAppPicker() {
                if (appSwitcherOverlay != null) {
                    appSwitcherOverlay.show();
                }
            }
        });
        rootLayout.addView(setupOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        setContentView(rootLayout);

        // Instant first paint from cached/embedded dashboard JSON (<100ms)
        JSONObject initialCfg = configManager.loadInitialConfig();
        rebuildDashboardUi(initialCfg);
        mainHandler.postDelayed(standbyPrewarmRunnable, 1500L);

        stateStore.addConnectionListener(this);
        stateStore.addGlobalListener(autoDashboardListener);
        try {
            registerReceiver(configChangedReceiver, new IntentFilter(ConfigReceiver.ACTION_CONFIG_CHANGED));
            configReceiverRegistered = true;
        } catch (Exception ignored) {
        }
        if (!KioskConfig.isConfigured(this)) {
            mainHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing() && !isDestroyed() && setupOverlay != null
                            && !KioskConfig.isConfigured(MainActivity.this)) {
                        setupOverlay.show();
                    }
                }
            }, 350L);
        }
        KioskRuntime.get(this).setStandbyAttachedListener(new Runnable() {
            @Override
            public void run() {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (controlCenter != null) {
                            controlCenter.dismissImmediate();
                        }
                        if (deviceDetailOverlay != null) {
                            deviceDetailOverlay.dismissImmediate();
                        }
                        if (overviewPopover != null && overviewPopover.isShowing()) {
                            overviewPopover.dismiss();
                        }
                        if (standbyVeil != null && !isFinishing() && !isDestroyed()) {
                            standbyVeil.animate().cancel();
                            standbyVeil.setAlpha(1f);
                            standbyVeil.setVisibility(View.VISIBLE);
                        }
                    }
                });
            }
        });
        ensureBlackWallpaperAsync();
    }

    private void ensureBlackWallpaperAsync() {
        final SharedPreferences sp = getSharedPreferences("homeplay_prefs", MODE_PRIVATE);
        if (sp.getBoolean("black_wallpaper_applied_v1", false)) {
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.RGB_565);
                    bmp.eraseColor(Color.BLACK);
                    WallpaperManager wm = WallpaperManager.getInstance(getApplicationContext());
                    wm.setBitmap(bmp);
                    sp.edit().putBoolean("black_wallpaper_applied_v1", true).apply();
                } catch (Exception ignored) {
                } finally {
                    if (bmp != null && !bmp.isRecycled()) {
                        bmp.recycle();
                    }
                }
            }
        }, "set-black-wallpaper").start();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (parseDebugThemeExtra(intent)) {
            boolean wantNight = resolveEffectiveNight();
            if (wantNight != currentThemeNight || Theme.getPalette() != currentThemePalette) {
                applyThemeMode(wantNight, false);
            }
            if (inAppStandby != null) {
                inAppStandby.setPalette(currentThemePalette);
                inAppStandby.setDebugNightOverride(debugThemeOverride);
            }
        }
        if (intent != null && intent.hasExtra("debug_tv_hdmi")) {
            String src = intent.getStringExtra("debug_tv_hdmi");
            int mode = 0;
            if ("switch".equalsIgnoreCase(src) || "ns2".equalsIgnoreCase(src) || "hdmi1".equalsIgnoreCase(src)) {
                mode = 1;
            } else if ("appletv".equalsIgnoreCase(src) || "atv".equalsIgnoreCase(src) || "hdmi2".equalsIgnoreCase(src)) {
                mode = 2;
            } else if ("xbox".equalsIgnoreCase(src) || "hdmi3".equalsIgnoreCase(src)) {
                mode = 3;
            } else if ("stacked".equalsIgnoreCase(src)) {
                mode = 4;
            } else if ("tv".equalsIgnoreCase(src) || "hyperos".equalsIgnoreCase(src)) {
                mode = 5;
            }
            StandbyModel.setDebugTvHdmiOverride(mode);
            if (inAppStandby != null) {
                inAppStandby.refreshLiveData();
            }
        }
        if (intent != null && intent.hasExtra("debug_standby")) {
            String cmd = intent.getStringExtra("debug_standby");
            if ("lock".equalsIgnoreCase(cmd)) {
                enterStandbyNow();
            } else if ("unlock".equalsIgnoreCase(cmd) && inAppStandby != null) {
                inAppStandby.unlockNow();
            }
        }
    }

    @Override
    protected void onPause() {
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        mainHandler.removeCallbacks(themeCheckRunnable);
        if (pendingUnlockRouteRunnable != null) {
            mainHandler.removeCallbacks(pendingUnlockRouteRunnable);
            pendingUnlockRouteRunnable = null;
        }
        if (inAppStandby != null) {
            inAppStandby.onActivityPaused();
        }
        resetStageTransformsImmediate();
        if (standbyTransitioning) {
            pendingWakeReveal = true;
            standbyTransitioning = false;
        } else if (standbyLaunchAtMs <= 0L) {
            mainHandler.removeCallbacks(standbyFallbackRunnable);
        }
        super.onPause();
    }

    @Override
    protected void onStop() {
        mainHandler.removeCallbacks(standbyFallbackRunnable);
        standbyLaunchAtMs = 0L;
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        applyImmersiveFullscreen();
        if (inAppStandby == null || !inAppStandby.isLockingOrLocked()) {
            StandbyBrightnessController.restoreIfStuck(this);
        }
        if (inAppStandby != null) {
            inAppStandby.onActivityResumed();
        }
        boolean recentExit = KioskRuntime.get(this).consumeRecentStandbyExit(2500L);
        boolean awaitingDream = !recentExit && standbyLaunchAtMs > 0L
                && (SystemClock.uptimeMillis() - standbyLaunchAtMs) < 1200L;
        if (awaitingDream) {
            // Somnambulator finishes before Dream attaches; keep standbyVeil solid black.
            if (standbyVeil != null) {
                standbyVeil.animate().cancel();
                standbyVeil.setAlpha(1f);
                standbyVeil.setVisibility(View.VISIBLE);
            }
            return;
        }
        mainHandler.removeCallbacks(standbyFallbackRunnable);
        standbyLaunchAtMs = 0L;
        standbyTransitioning = false;
        pendingWakeReveal = false;
        syncThemeWithClock();
        mainHandler.removeCallbacks(themeCheckRunnable);
        mainHandler.postDelayed(themeCheckRunnable, 60_000L);
        KioskRuntime.PendingDetailTarget pendingDetail =
                KioskRuntime.get(this).consumePendingDetailTarget(3000L);
        int pendingOverviewCat = OverviewPopoverOverlay.CAT_NONE;
        boolean isHomeScenes = false;
        boolean isDirectEntity = false;
        if (pendingDetail != null
                && pendingDetail.entityId != null
                && !pendingDetail.entityId.isEmpty()) {
            if (StandbyModel.ROUTE_HOME_SCENES.equals(pendingDetail.entityId)) {
                isHomeScenes = true;
            } else if (pendingDetail.entityId.startsWith(StandbyModel.ROUTE_OVERVIEW_PREFIX)) {
                try {
                    pendingOverviewCat = Integer.parseInt(
                            pendingDetail.entityId.substring(StandbyModel.ROUTE_OVERVIEW_PREFIX.length()));
                } catch (NumberFormatException ignored) {
                    pendingOverviewCat = OverviewPopoverOverlay.CAT_NONE;
                }
            } else {
                isDirectEntity = true;
            }
        }
        CardMatch pendingMatch = isDirectEntity
                ? findCardConfigForEntity(pendingDetail.entityId)
                : null;
        if (pendingMatch != null && pendingMatch.tabIndex >= 0 && pendingMatch.tabIndex < pageViews.size()) {
            selectTab(pendingMatch.tabIndex, false);
            if (navBar != null) {
                navBar.setActiveIndex(pendingMatch.tabIndex);
            }
        }
        boolean veilVisible = standbyVeil != null
                && standbyVeil.getVisibility() == View.VISIBLE
                && standbyVeil.getAlpha() > 0.05f;
        if (veilVisible) {
            playWakeReveal();
        } else {
            if (standbyVeil != null) {
                standbyVeil.animate().cancel();
                standbyVeil.setClickable(false);
                standbyVeil.setAlpha(0f);
                standbyVeil.setVisibility(View.GONE);
            }
            if (contentStage != null) {
                contentStage.animate().cancel();
                contentStage.setScaleX(1f);
                contentStage.setScaleY(1f);
            }
        }
        if (isHomeScenes) {
            routeToLivingRoomScenes();
        } else if (pendingOverviewCat >= OverviewPopoverOverlay.CAT_ENV
                && pendingOverviewCat <= OverviewPopoverOverlay.CAT_APPLIANCES) {
            if (deviceDetailOverlay != null && deviceDetailOverlay.isShowing()) {
                deviceDetailOverlay.dismissImmediate();
            }
            if (overviewPopover != null) {
                overviewPopover.showCategory(pendingOverviewCat,
                        pendingDetail.sourceCenterX, pendingDetail.sourceCenterY);
            }
        } else if (isDirectEntity) {
            if (overviewPopover != null && overviewPopover.isShowing()) {
                overviewPopover.dismiss();
            }
            String title = (pendingMatch != null && !pendingMatch.name.isEmpty())
                    ? pendingMatch.name : pendingDetail.title;
            String icon = (pendingMatch != null && !pendingMatch.icon.isEmpty())
                    ? pendingMatch.icon : pendingDetail.iconName;
            JSONObject cardCfg = (pendingMatch != null && pendingMatch.cardCfg != null)
                    ? pendingMatch.cardCfg : new JSONObject();
            openDeviceDetailFromOrigin(pendingDetail.entityId, title, icon, cardCfg,
                    pendingDetail.sourceCenterX, pendingDetail.sourceCenterY);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            applyImmersiveFullscreen();
        }
        if (inAppStandby != null) {
            inAppStandby.onWindowFocusChanged(hasFocus);
        }
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacks(standbyFallbackRunnable);
        mainHandler.removeCallbacks(themeCheckRunnable);
        mainHandler.removeCallbacks(standbyPrewarmRunnable);
        if (pendingUnlockRouteRunnable != null) {
            mainHandler.removeCallbacks(pendingUnlockRouteRunnable);
            pendingUnlockRouteRunnable = null;
        }
        if (inAppStandby != null) {
            inAppStandby.destroy();
        }
        if (contentStage != null) contentStage.animate().cancel();
        if (standbyVeil != null) standbyVeil.animate().cancel();
        stateStore.removeConnectionListener(this);
        stateStore.removeGlobalListener(autoDashboardListener);
        if (configReceiverRegistered) {
            try {
                unregisterReceiver(configChangedReceiver);
            } catch (Exception ignored) {
            }
            configReceiverRegistered = false;
        }
        KioskRuntime.get(this).setConfigCallback(null);
        KioskRuntime.get(this).setStandbyAttachedListener(null);
        super.onDestroy();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            KioskRuntime.get(this).onUserInteraction();
            if (inAppStandby != null && !inAppStandby.isLockingOrLocked()) {
                inAppStandby.resetIdleTimer();
            }
        }
        return super.dispatchTouchEvent(ev);
    }

    @Override
    public void onBackPressed() {
        if (inAppStandby != null && inAppStandby.isLockingOrLocked()) {
            inAppStandby.unlockNow();
            return;
        }
        if (controlCenter != null && controlCenter.isOpenOrAnimating()) {
            controlCenter.animateClosed();
            return;
        }
        if (deviceDetailOverlay != null && deviceDetailOverlay.isShowing()) {
            deviceDetailOverlay.dismiss();
            return;
        }
        if (overviewPopover != null && overviewPopover.isShowing()) {
            overviewPopover.dismiss();
            return;
        }
        // Kiosk home screen: return to first tab instead of exiting
        if (currentTabIndex != 0 && !pageViews.isEmpty()) {
            selectTab(0);
            if (navBar != null) navBar.setActiveIndex(0);
        }
    }

    private void applyImmersiveFullscreen() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
        );
    }

    private static final class CardMatch {
        final int tabIndex;
        final JSONObject cardCfg;
        final String name;
        final String icon;

        CardMatch(int tabIndex, JSONObject cardCfg, String name, String icon) {
            this.tabIndex = tabIndex;
            this.cardCfg = cardCfg;
            this.name = name != null ? name : "";
            this.icon = icon != null ? icon : "";
        }
    }

    private CardMatch findCardConfigForEntity(String entityId) {
        if (currentDashboardCfg == null || entityId == null || entityId.isEmpty()) return null;
        JSONArray views = currentDashboardCfg.optJSONArray("views");
        if (views == null) return null;
        for (int i = 0; i < views.length(); i++) {
            JSONObject viewObj = views.optJSONObject(i);
            if (viewObj == null) continue;
            JSONObject found = findCardInJson(viewObj, entityId);
            if (found != null) {
                return new CardMatch(i, found, found.optString("name", ""), found.optString("icon", ""));
            }
        }
        return null;
    }

    private static JSONObject findCardInJson(Object node, String entityId) {
        if (node instanceof JSONObject) {
            JSONObject obj = (JSONObject) node;
            if (entityId.equals(obj.optString("entity", ""))
                    && (obj.has("type") || obj.has("card_type"))) {
                return obj;
            }
            java.util.Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                Object child = obj.opt(k);
                if (child instanceof JSONObject || child instanceof JSONArray) {
                    JSONObject hit = findCardInJson(child, entityId);
                    if (hit != null) return hit;
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                Object child = arr.opt(i);
                if (child instanceof JSONObject || child instanceof JSONArray) {
                    JSONObject hit = findCardInJson(child, entityId);
                    if (hit != null) return hit;
                }
            }
        }
        return null;
    }

    private GradientDrawable makeTopScrimDrawable() {
        return new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Theme.TOP_SCRIM_TOP, Theme.TOP_SCRIM_MID, Theme.TOP_SCRIM_BOT}
        );
    }

    private ControlCenterOverlay createControlCenterOverlay() {
        ControlCenterOverlay cc = new ControlCenterOverlay(this, stateStore, debugThemeOverride,
                currentThemePalette,
                new ControlCenterOverlay.ActionListener() {
                    @Override
                    public void onCycleThemeMode() {
                        cycleThemeMode();
                    }

                    @Override
                    public void onReloadDashboard() {
                        wsClient.forceReconnect();
                    }

                    @Override
                    public void onSelectPalette(int palette) {
                        selectThemePalette(palette);
                    }

                    @Override
                    public void onOpenSetup() {
                        if (setupOverlay != null) {
                            setupOverlay.show();
                        }
                    }

                    @Override
                    public void onOpenApps() {
                        if (appSwitcherOverlay != null) {
                            appSwitcherOverlay.show();
                        }
                    }
                });
        cc.updateConnectionState(stateStore.isConnected());
        return cc;
    }

    private void selectThemePalette(int palette) {
        int next = Theme.clampPalette(palette);
        if (next == currentThemePalette) {
            return;
        }
        currentThemePalette = next;
        getSharedPreferences(PREF_KIOSK_OPS, MODE_PRIVATE).edit()
                .putInt(KEY_THEME_PALETTE, next)
                .apply();
        applyThemeMode(currentThemeNight, true);
    }

    private void cycleThemeMode() {
        int next = (debugThemeOverride + 1) % 3;
        debugThemeOverride = next;
        getSharedPreferences(PREF_KIOSK_OPS, MODE_PRIVATE).edit()
                .putInt(KEY_THEME_MODE, next)
                .apply();
        if (inAppStandby != null) {
            inAppStandby.setDebugNightOverride(next);
        }
        boolean wantNight = resolveEffectiveNight();
        if (wantNight != currentThemeNight) {
            applyThemeMode(wantNight, true);
        } else if (controlCenter != null) {
            controlCenter.updateThemeMode(next);
        }
    }

    private boolean parseDebugThemeExtra(Intent intent) {
        if (intent == null) {
            return false;
        }
        boolean changed = false;
        if (intent.hasExtra("debug_theme")) {
            String mode = intent.getStringExtra("debug_theme");
            int next;
            if ("night".equalsIgnoreCase(mode)) {
                next = 2;
            } else if ("day".equalsIgnoreCase(mode)) {
                next = 1;
            } else {
                next = 0;
            }
            if (next != debugThemeOverride) {
                debugThemeOverride = next;
                changed = true;
            }
        }
        if (intent.hasExtra("debug_palette")) {
            String pal = intent.getStringExtra("debug_palette");
            int nextPal;
            if ("pine".equalsIgnoreCase(pal) || "1".equals(pal)) {
                nextPal = Theme.PALETTE_PINE;
            } else if ("wine".equalsIgnoreCase(pal) || "2".equals(pal)) {
                nextPal = Theme.PALETTE_WINE;
            } else if ("frost".equalsIgnoreCase(pal) || "3".equals(pal)) {
                nextPal = Theme.PALETTE_FROST;
            } else {
                nextPal = Theme.PALETTE_APRICOT;
            }
            if (nextPal != currentThemePalette) {
                currentThemePalette = nextPal;
                changed = true;
            }
        }
        return changed;
    }

    private boolean resolveEffectiveNight() {
        if (debugThemeOverride == 1) return false;
        if (debugThemeOverride == 2) return true;
        return StandbyBrightnessController.isNightNow();
    }

    private void syncThemeWithClock() {
        boolean wantNight = resolveEffectiveNight();
        if (wantNight == currentThemeNight) return;
        boolean lockedBehindStandby = inAppStandby != null && inAppStandby.isFullyLocked();
        if (!lockedBehindStandby && ((deviceDetailOverlay != null && deviceDetailOverlay.isShowing())
                || (controlCenter != null && controlCenter.isOpenOrAnimating()))) {
            return;
        }
        applyThemeMode(wantNight);
    }

    private void applyThemeMode(boolean night) {
        applyThemeMode(night, false);
    }

    private void applyThemeMode(boolean night, boolean keepControlCenterOpen) {
        currentThemeNight = night;
        Theme.apply(currentThemePalette, night);
        if (rootLayout != null) {
            rootLayout.setBackground(AuroraWallpaper.createDrawable(this, getResources()));
        }
        if (standbyPullScrim != null) {
            standbyPullScrim.setBackgroundColor(Theme.MODAL_SCRIM_DARK);
        }
        if (standbyVeil != null) {
            standbyVeil.setBackgroundColor(Theme.BG_SCREEN);
        }
        if (inAppStandby != null) {
            inAppStandby.setPalette(currentThemePalette);
            inAppStandby.setDebugNightOverride(debugThemeOverride);
        }
        if (topHeaderScrim != null) {
            topHeaderScrim.setBackground(makeTopScrimDrawable());
        }
        if (connDot != null) {
            int dotSize = Theme.dp(this, 8);
            connDot.setBackground(Theme.pill(Theme.BADGE_HEAT, dotSize * 0.5f));
        }
        if (contentStage != null && deviceDetailOverlay != null) {
            deviceDetailOverlay.dismissImmediate();
            int idx = contentStage.indexOfChild(deviceDetailOverlay);
            contentStage.removeView(deviceDetailOverlay);
            deviceDetailOverlay = new DeviceDetailOverlay(this, stateStore, wsClient);
            FrameLayout.LayoutParams ddlp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            if (idx >= 0 && idx <= contentStage.getChildCount()) {
                contentStage.addView(deviceDetailOverlay, idx, ddlp);
            } else {
                contentStage.addView(deviceDetailOverlay, ddlp);
            }
        }
        if (rootLayout != null && controlCenter != null) {
            controlCenter.dismissImmediate();
            int idx = rootLayout.indexOfChild(controlCenter);
            rootLayout.removeView(controlCenter);
            controlCenter = createControlCenterOverlay();
            FrameLayout.LayoutParams cclp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
            if (idx >= 0 && idx <= rootLayout.getChildCount()) {
                rootLayout.addView(controlCenter, idx, cclp);
            } else {
                rootLayout.addView(controlCenter, cclp);
            }
            if (keepControlCenterOpen) {
                controlCenter.showImmediateOpen();
            }
        }
        if (currentDashboardCfg != null) {
            rebuildDashboardUi(currentDashboardCfg);
        }
    }

    private void rebuildDashboardUi(JSONObject cfg) {
        this.currentDashboardCfg = cfg;
        stateStore.clearEntityListeners();
        pagesContainer.removeAllViews();
        pageViews.clear();
        tabTitles.clear();
        if (headerBar != null) {
            contentStage.removeView(headerBar);
            headerBar = null;
        }
        if (overviewPopover != null) {
            contentStage.removeView(overviewPopover);
            overviewPopover = null;
        }
        if (navBar != null) {
            contentStage.removeView(navBar);
            navBar = null;
        }

        DashboardBuilder.BuiltDashboard built = DashboardBuilder.build(this, cfg, stateStore, wsClient, new Runnable() {
            @Override
            public void run() {
                if (navBar != null) {
                    navBar.onHostPageScrolled();
                }
            }
        }, detailOpener);
        for (int i = 0; i < built.pages.size(); i++) {
            View p = built.pages.get(i);
            p.setVisibility(i == currentTabIndex ? View.VISIBLE : View.GONE);
            pagesContainer.addView(p, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
            ));
            pageViews.add(p);
        }
        for (int i = 0; i < built.tabs.size(); i++) {
            tabTitles.add(built.tabs.get(i).title);
        }

        if (currentTabIndex >= pageViews.size()) {
            currentTabIndex = 0;
        }

        if (!built.tabs.isEmpty()) {
            navBar = new BottomNavBarView(this, built.tabs, stateStore, new BottomNavBarView.OnTabSelectedListener() {
                @Override
                public void onTabSelected(int index) {
                    selectTab(index);
                }

                @Override
                public void onTabReselected(int index) {
                    if (index >= 0 && index < pageViews.size()) {
                        View page = pageViews.get(index);
                        if (page instanceof ScrollView) {
                            ((ScrollView) page).smoothScrollTo(0, 0);
                        }
                    }
                }
            });
            navBar.setActiveIndex(currentTabIndex);
            FrameLayout.LayoutParams nlp = new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
            );
            // Centered ultra-compact liquid glass capsule sits ~10dp above bottom edge
            nlp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            nlp.bottomMargin = Theme.dp(this, 2);
            int navInsertIdx = contentStage.indexOfChild(connDot);
            if (navInsertIdx < 0) navInsertIdx = contentStage.getChildCount();
            contentStage.addView(navBar, navInsertIdx, nlp);
        }

        overviewPopover = new OverviewPopoverOverlay(this, stateStore, wsClient,
                new OverviewPopoverOverlay.OnStateChangeListener() {
                    @Override
                    public void onCategoryVisibleChanged(int activeCategory) {
                        if (headerBar != null) {
                            headerBar.setActiveCategory(activeCategory);
                        }
                    }
                }, detailOpener);
        int popInsertIdx = contentStage.indexOfChild(connDot);
        if (popInsertIdx < 0) popInsertIdx = contentStage.getChildCount();
        contentStage.addView(overviewPopover, popInsertIdx, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        headerBar = new HomeViewHeaderBar(this, stateStore, new HomeViewHeaderBar.OnCategoryClickListener() {
            @Override
            public void onCategorySelected(int categoryIndex) {
                if (overviewPopover != null) {
                    overviewPopover.toggleCategory(categoryIndex);
                }
            }
        });
        headerBar.setClockActions(
                null,
                new Runnable() {
                    @Override
                    public void run() {
                        showStatusDialog();
                    }
                }
        );
        FrameLayout.LayoutParams hbp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
        );
        hbp.gravity = Gravity.TOP;
        // Keep headerBar above overviewPopover (so top pills stay clickable) and below connDot
        int hdrInsertIdx = contentStage.indexOfChild(connDot);
        if (hdrInsertIdx < 0) hdrInsertIdx = contentStage.getChildCount();
        contentStage.addView(headerBar, hdrInsertIdx, hbp);

        selectTab(currentTabIndex, false);
    }

    private void selectTab(int index) {
        selectTab(index, true);
    }

    private void selectTab(final int index, boolean animate) {
        if (index < 0 || index >= pageViews.size()) return;
        final int prevIndex = currentTabIndex;
        currentTabIndex = index;

        final boolean crossfade = animate && prevIndex != index && prevIndex >= 0 && prevIndex < pageViews.size();
        final float dir = (index > prevIndex) ? 1f : -1f;

        for (int i = 0; i < pageViews.size(); i++) {
            final View v = pageViews.get(i);
            v.animate().cancel();
            if (i != index) {
                if (crossfade && i == prevIndex && v.getVisibility() == View.VISIBLE) {
                    final int outIdx = i;
                    v.animate()
                            .alpha(0f)
                            .translationX(-dir * Theme.dpf(this, 14f))
                            .setDuration(130L)
                            .setInterpolator(MotionHelper.APPLE_EASE)
                            .withEndAction(new Runnable() {
                                @Override
                                public void run() {
                                    if (currentTabIndex != outIdx) {
                                        v.setVisibility(View.GONE);
                                    }
                                    v.setAlpha(1f);
                                    v.setTranslationX(0f);
                                }
                            }).start();
                } else {
                    v.setAlpha(1f);
                    v.setTranslationX(0f);
                    if (v.getVisibility() != View.GONE) {
                        v.setVisibility(View.GONE);
                    }
                }
            }
        }

        View incoming = pageViews.get(index);
        if (animate && prevIndex != index) {
            incoming.setAlpha(0f);
            incoming.setTranslationX(dir * Theme.dpf(this, 18f));
            incoming.setVisibility(View.VISIBLE);
            incoming.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(210L)
                    .setInterpolator(MotionHelper.APPLE_EASE)
                    .withEndAction(null)
                    .start();
        } else {
            incoming.setAlpha(1f);
            incoming.setTranslationX(0f);
            if (incoming.getVisibility() != View.VISIBLE) {
                incoming.setVisibility(View.VISIBLE);
            }
        }

        if (headerBar != null && index < tabTitles.size()) {
            headerBar.setRoomTitle(tabTitles.get(index));
        }
    }

    @Override
    public void onDashboardConfigReceived(final JSONObject config) {
        usingAutoDashboard = false;
        if (configManager.saveIfChanged(config)) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    rebuildDashboardUi(config);
                }
            });
        }
    }

    @Override
    public void onDashboardConfigUnavailable() {
        usingAutoDashboard = true;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (stateStore != null && stateStore.size() > 0) {
                    JSONObject autoCfg = EntityAutoDiscovery.buildAutoDashboard(
                            stateStore, PanelProfile.get(MainActivity.this));
                    if (autoCfg.optJSONArray("views") != null && autoCfg.optJSONArray("views").length() > 0) {
                        rebuildDashboardUi(autoCfg);
                    }
                }
            }
        });
    }

    private void applyConfiguredOrientation() {
        String orient = KioskConfig.getOrientation(this);
        if ("portrait".equalsIgnoreCase(orient)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        } else if ("auto".equalsIgnoreCase(orient)) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
        }
    }

    @Override
    public void dump(String prefix, FileDescriptor fd, PrintWriter writer, String[] args) {
        super.dump(prefix, fd, writer, args);
        writer.println(prefix + "HomeView Report:");
        writer.println(prefix + "  version=" + KioskConfig.VERSION_NAME);
        writer.println(prefix + "  model=" + Build.MODEL + " brand=" + Build.BRAND + " sdk=" + Build.VERSION.SDK_INT);
        writer.println(prefix + "  configured=" + KioskConfig.isConfigured(this));
        writer.println(prefix + "  ha_connected=" + (stateStore != null && stateStore.isConnected()));
        writer.println(prefix + "  ha_status=" + (stateStore != null ? stateStore.getStatusText() : "n/a"));
        writer.println(prefix + "  entity_count=" + (stateStore != null ? stateStore.size() : 0));
        writer.println(prefix + "  dashboard_path=" + KioskConfig.getDashboardPath(this));
        writer.println(prefix + "  auto_dashboard=" + usingAutoDashboard);
        writer.println(prefix + "  orientation=" + KioskConfig.getOrientation(this));
        writer.println(prefix + "  intercom_package=" + KioskConfig.getIntercomPackage(this));
        PanelProfile prof = PanelProfile.get(this);
        writer.println(prefix + "  PanelProfile (" + prof.source + "): " + prof.rawJson);
    }

    @Override
    public void onConnectionChanged(boolean connected, String statusText) {
        if (connDot != null) {
            connDot.setVisibility(connected ? View.GONE : View.VISIBLE);
        }
        if (controlCenter != null) {
            controlCenter.updateConnectionState(connected);
        }
    }

    private void enterStandbyNow() {
        if (inAppStandby != null) {
            inAppStandby.lockNow();
            return;
        }
        launchDreamActivity();
    }

    private void handleInAppLockStarted() {
        if (pendingUnlockRouteRunnable != null) {
            mainHandler.removeCallbacks(pendingUnlockRouteRunnable);
            pendingUnlockRouteRunnable = null;
        }
        setPullStageHardwareLayer(false);
        if (contentStage != null) {
            contentStage.setVisibility(View.VISIBLE);
        }
        if (pagesContainer != null) {
            if (pagesContainer.getWidth() > 0 && pagesContainer.getHeight() > 0) {
                pagesContainer.setPivotX(pagesContainer.getWidth() * 0.5f);
                pagesContainer.setPivotY(pagesContainer.getHeight() * 0.5f);
            }
            pagesContainer.animate().cancel();
            pagesContainer.animate()
                    .scaleX(0.955f)
                    .scaleY(0.955f)
                    .setDuration(250L)
                    .setInterpolator(MotionHelper.APPLE_EASE)
                    .start();
        }
        if (headerBar != null) {
            headerBar.animate().cancel();
            headerBar.animate()
                    .translationY(-Theme.dpf(this, 24f))
                    .setDuration(240L)
                    .setInterpolator(MotionHelper.APPLE_EASE)
                    .start();
        }
        if (navBar != null) {
            navBar.animate().cancel();
            navBar.animate()
                    .translationY(Theme.dpf(this, 28f))
                    .setDuration(240L)
                    .setInterpolator(MotionHelper.APPLE_EASE)
                    .start();
        }
    }

    private void setPullStageHardwareLayer(boolean enable) {
        if (pagesContainer == null) {
            pullStageLayerActive = false;
            return;
        }
        int want = enable ? View.LAYER_TYPE_HARDWARE : View.LAYER_TYPE_NONE;
        if (pagesContainer.getLayerType() != want || pullStageLayerActive != enable) {
            pagesContainer.setLayerType(want, null);
            pullStageLayerActive = enable;
        }
    }

    private void handleInAppPullStarted() {
        if (contentStage != null && contentStage.getVisibility() != View.VISIBLE) {
            contentStage.setVisibility(View.VISIBLE);
        }
        if (pagesContainer != null) {
            if (pagesContainer.getWidth() > 0 && pagesContainer.getHeight() > 0) {
                pagesContainer.setPivotX(pagesContainer.getWidth() * 0.5f);
                pagesContainer.setPivotY(pagesContainer.getHeight() * 0.5f);
            }
            pagesContainer.animate().cancel();
        }
        if (headerBar != null) {
            headerBar.animate().cancel();
        }
        if (navBar != null) {
            navBar.animate().cancel();
        }
        setPullStageHardwareLayer(true);
    }

    private void handleInAppPullProgressChanged(float progress) {
        float p = Math.max(0f, Math.min(1f, progress));
        if (standbyPullScrim != null) {
            standbyPullScrim.setAlpha(0.55f * p);
            int wantVis = p > 0.005f ? View.VISIBLE : View.GONE;
            if (standbyPullScrim.getVisibility() != wantVis) {
                standbyPullScrim.setVisibility(wantVis);
            }
        }
        if (pagesContainer != null) {
            float s = 1f - 0.045f * p;
            pagesContainer.setScaleX(s);
            pagesContainer.setScaleY(s);
        }
        if (headerBar != null) {
            headerBar.setTranslationY(-pullHeaderTravelPx * p);
        }
        if (navBar != null) {
            navBar.setTranslationY(pullNavTravelPx * p);
        }
    }

    private void handleInAppPullCancelled() {
        setPullStageHardwareLayer(false);
        if (standbyPullScrim != null) {
            standbyPullScrim.setAlpha(0f);
            standbyPullScrim.setVisibility(View.GONE);
        }
        resetStageTransformsImmediate();
    }

    private void handleInAppLockBackdropOpaque() {
        setPullStageHardwareLayer(false);
        if (standbyPullScrim != null) {
            standbyPullScrim.setAlpha(0f);
            standbyPullScrim.setVisibility(View.GONE);
        }
        if (pagesContainer != null) {
            pagesContainer.animate().cancel();
            pagesContainer.setScaleX(1f);
            pagesContainer.setScaleY(1f);
        }
        if (controlCenter != null && controlCenter.isOpenOrAnimating()) {
            controlCenter.dismissImmediate();
        }
        if (deviceDetailOverlay != null && deviceDetailOverlay.isShowing()) {
            deviceDetailOverlay.dismissImmediate();
        }
        if (overviewPopover != null && overviewPopover.isShowing()) {
            overviewPopover.dismiss();
        }
        if (contentStage != null) {
            contentStage.setVisibility(View.INVISIBLE);
        }
    }

    private void handleInAppUnlockStarted(final String targetEntityId, final String targetTitle,
                                          final String targetIcon, final float sourceCenterX,
                                          final float sourceCenterY, boolean wasInterruptedLock) {
        if (pendingUnlockRouteRunnable != null) {
            mainHandler.removeCallbacks(pendingUnlockRouteRunnable);
            pendingUnlockRouteRunnable = null;
        }
        setPullStageHardwareLayer(false);
        if (contentStage != null) {
            contentStage.setVisibility(View.VISIBLE);
        }
        if (wasInterruptedLock) {
            if (pagesContainer != null) {
                pagesContainer.animate().cancel();
                pagesContainer.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(240L)
                        .setInterpolator(MotionHelper.APPLE_EASE)
                        .start();
            }
            if (headerBar != null) {
                headerBar.animate().cancel();
                headerBar.animate()
                        .translationY(0f)
                        .setDuration(220L)
                        .setInterpolator(MotionHelper.APPLE_EASE)
                        .start();
            }
            if (navBar != null) {
                navBar.animate().cancel();
                navBar.animate()
                        .translationY(0f)
                        .setDuration(220L)
                        .setInterpolator(MotionHelper.APPLE_EASE)
                        .start();
            }
            return;
        }

        if (pagesContainer != null) {
            if (pagesContainer.getWidth() > 0 && pagesContainer.getHeight() > 0) {
                pagesContainer.setPivotX(pagesContainer.getWidth() * 0.5f);
                pagesContainer.setPivotY(pagesContainer.getHeight() * 0.5f);
            }
            pagesContainer.animate().cancel();
            pagesContainer.setScaleX(0.96f);
            pagesContainer.setScaleY(0.96f);
            pagesContainer.animate()
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(30L)
                    .setDuration(280L)
                    .setInterpolator(MotionHelper.APPLE_EASE)
                    .start();
        }
        if (headerBar != null) {
            headerBar.animate().cancel();
            headerBar.animate()
                    .translationY(0f)
                    .setStartDelay(30L)
                    .setDuration(270L)
                    .setInterpolator(MotionHelper.APPLE_EASE)
                    .start();
        }
        if (navBar != null) {
            navBar.animate().cancel();
            navBar.animate()
                    .translationY(0f)
                    .setStartDelay(40L)
                    .setDuration(280L)
                    .setInterpolator(MotionHelper.APPLE_EASE)
                    .start();
        }

        int overviewCat = OverviewPopoverOverlay.CAT_NONE;
        boolean isHomeScenes = false;
        boolean isDirectEntity = false;
        if (targetEntityId != null && !targetEntityId.isEmpty()) {
            if (StandbyModel.ROUTE_HOME_SCENES.equals(targetEntityId)) {
                isHomeScenes = true;
            } else if (targetEntityId.startsWith(StandbyModel.ROUTE_OVERVIEW_PREFIX)) {
                try {
                    overviewCat = Integer.parseInt(
                            targetEntityId.substring(StandbyModel.ROUTE_OVERVIEW_PREFIX.length()));
                } catch (NumberFormatException ignored) {
                    overviewCat = OverviewPopoverOverlay.CAT_NONE;
                }
            } else {
                isDirectEntity = true;
            }
        }

        final boolean hasOverview = (overviewCat >= OverviewPopoverOverlay.CAT_ENV
                && overviewCat <= OverviewPopoverOverlay.CAT_APPLIANCES);
        final int finalOverviewCat = overviewCat;
        final CardMatch match = isDirectEntity ? findCardConfigForEntity(targetEntityId) : null;

        if (isHomeScenes) {
            routeToLivingRoomScenes();
            playIconFlyInOnCurrentPage(35L);
        } else if (hasOverview || isDirectEntity) {
            if (match != null && match.tabIndex >= 0 && match.tabIndex < pageViews.size()) {
                final int targetTab = match.tabIndex;
                mainHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        selectTab(targetTab, false);
                        if (navBar != null) {
                            navBar.setActiveIndex(targetTab);
                        }
                    }
                }, 30L);
            }
            pendingUnlockRouteRunnable = new Runnable() {
                @Override
                public void run() {
                    pendingUnlockRouteRunnable = null;
                    if (isFinishing() || isDestroyed()) return;
                    if (hasOverview) {
                        if (deviceDetailOverlay != null && deviceDetailOverlay.isShowing()) {
                            deviceDetailOverlay.dismissImmediate();
                        }
                        if (overviewPopover != null) {
                            overviewPopover.showCategory(finalOverviewCat, sourceCenterX, sourceCenterY);
                        }
                    } else {
                        if (overviewPopover != null && overviewPopover.isShowing()) {
                            overviewPopover.dismiss();
                        }
                        String title = (match != null && !match.name.isEmpty())
                                ? match.name : (targetTitle != null ? targetTitle : "");
                        String icon = (match != null && !match.icon.isEmpty())
                                ? match.icon : (targetIcon != null ? targetIcon : "");
                        JSONObject cardCfg = (match != null && match.cardCfg != null)
                                ? match.cardCfg : new JSONObject();
                        openDeviceDetailFromOrigin(targetEntityId, title, icon, cardCfg,
                                sourceCenterX, sourceCenterY);
                    }
                }
            };
            mainHandler.postDelayed(pendingUnlockRouteRunnable, 65L);
        } else {
            playIconFlyInOnCurrentPage(35L);
        }
    }

    private void routeToLivingRoomScenes() {
        if (deviceDetailOverlay != null && deviceDetailOverlay.isShowing()) {
            deviceDetailOverlay.dismissImmediate();
        }
        if (overviewPopover != null && overviewPopover.isShowing()) {
            overviewPopover.dismiss();
        }
        if (!pageViews.isEmpty()) {
            selectTab(0, false);
            if (navBar != null) {
                navBar.setActiveIndex(0);
            }
            View homePage = pageViews.get(0);
            if (homePage instanceof ScrollView) {
                ((ScrollView) homePage).scrollTo(0, 0);
            }
        }
    }

    private void resetStageTransformsImmediate() {
        setPullStageHardwareLayer(false);
        if (standbyPullScrim != null) {
            standbyPullScrim.setAlpha(0f);
            standbyPullScrim.setVisibility(View.GONE);
        }
        if (contentStage != null) {
            contentStage.setVisibility(View.VISIBLE);
            contentStage.animate().cancel();
            contentStage.setScaleX(1f);
            contentStage.setScaleY(1f);
        }
        if (pagesContainer != null) {
            pagesContainer.animate().cancel();
            pagesContainer.setScaleX(1f);
            pagesContainer.setScaleY(1f);
        }
        if (headerBar != null) {
            headerBar.animate().cancel();
            headerBar.setTranslationY(0f);
        }
        if (navBar != null) {
            navBar.animate().cancel();
            navBar.setTranslationY(0f);
        }
    }

    private void launchDreamActivity() {
        try {
            standbyLaunchAtMs = SystemClock.uptimeMillis();
            Intent dream = new Intent(Intent.ACTION_MAIN);
            dream.setClassName("com.android.systemui", "com.android.systemui.Somnambulator");
            dream.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(dream);
            overridePendingTransition(0, 0);
            mainHandler.postDelayed(standbyFallbackRunnable, 1500L);
        } catch (Exception e) {
            standbyLaunchAtMs = 0L;
            standbyTransitioning = false;
            pendingWakeReveal = false;
            playWakeReveal();
            android.widget.Toast.makeText(this, "无法启动屏保", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void playWakeReveal() {
        if (contentStage == null || standbyVeil == null) return;
        contentStage.animate().cancel();
        standbyVeil.animate().cancel();
        contentStage.setScaleX(1f);
        contentStage.setScaleY(1f);
        standbyVeil.setClickable(false);

        if (headerBar != null) {
            headerBar.animate().cancel();
            headerBar.setTranslationY(-Theme.dpf(this, 20f));
            headerBar.setAlpha(1f);
            headerBar.animate()
                    .translationY(0f)
                    .setDuration(290L)
                    .setInterpolator(MotionHelper.DECEL)
                    .start();
        }
        if (navBar != null) {
            navBar.animate().cancel();
            navBar.setTranslationY(Theme.dpf(this, 24f));
            navBar.setAlpha(1f);
            navBar.animate()
                    .translationY(0f)
                    .setStartDelay(20L)
                    .setDuration(310L)
                    .setInterpolator(MotionHelper.DECEL)
                    .start();
        }

        playIconFlyInOnCurrentPage(0L);

        if (standbyVeil.getVisibility() == View.VISIBLE && standbyVeil.getAlpha() > 0.01f) {
            standbyVeil.animate()
                    .alpha(0f)
                    .setDuration(160L)
                    .setInterpolator(MotionHelper.DECEL)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            standbyVeil.setVisibility(View.GONE);
                        }
                    })
                    .start();
        } else {
            standbyVeil.setAlpha(0f);
            standbyVeil.setVisibility(View.GONE);
        }
    }

    private void playIconFlyInOnCurrentPage(long baseDelayMs) {
        if (currentTabIndex < 0 || currentTabIndex >= pageViews.size()) return;
        View page = pageViews.get(currentTabIndex);
        if (!(page instanceof ScrollView)) return;
        final ScrollView sv = (ScrollView) page;
        if (sv.getChildCount() == 0 || !(sv.getChildAt(0) instanceof ViewGroup)) return;
        final ViewGroup content = (ViewGroup) sv.getChildAt(0);

        final int vpW = sv.getWidth() > 0 ? sv.getWidth() : getResources().getDisplayMetrics().widthPixels;
        final int vpH = sv.getHeight() > 0 ? sv.getHeight() : getResources().getDisplayMetrics().heightPixels;
        final int scrollY = sv.getScrollY();
        final float midX = vpW * 0.5f;
        final float midY = vpH * 0.5f;
        final float maxRadius = (float) Math.hypot(midX, midY);
        final float marginPx = Theme.dpf(this, 24f);
        final float maxShiftX = Theme.dpf(this, 32f);
        final float maxShiftY = Theme.dpf(this, 24f);

        for (int i = 0; i < content.getChildCount(); i++) {
            View block = content.getChildAt(i);
            if (block.getVisibility() == View.GONE) continue;
            int top = block.getTop();
            int bottom = block.getBottom();
            if (bottom < scrollY - marginPx || top > scrollY + vpH + marginPx) {
                continue;
            }

            if (block instanceof SceneBarView) {
                ViewGroup sb = (ViewGroup) block;
                if (sb.getChildCount() > 0) {
                    View lbl = sb.getChildAt(0);
                    lbl.animate().cancel();
                    lbl.setTranslationY(-Theme.dpf(this, 8f));
                    lbl.setAlpha(1f);
                    lbl.animate().translationY(0f).setStartDelay(baseDelayMs).setDuration(240L)
                            .setInterpolator(MotionHelper.DECEL).start();
                }
                if (sb.getChildCount() > 1 && sb.getChildAt(1) instanceof ViewGroup) {
                    ViewGroup sceneRow = (ViewGroup) sb.getChildAt(1);
                    for (int c = 0; c < sceneRow.getChildCount(); c++) {
                        View cap = sceneRow.getChildAt(c);
                        float cx = sb.getLeft() + sceneRow.getLeft() + cap.getLeft() + cap.getWidth() * 0.5f;
                        float cy = sb.getTop() + sceneRow.getTop() + cap.getTop() - scrollY + cap.getHeight() * 0.5f;
                        animateRadialFlyInCard(cap, cx, cy, midX, midY, maxRadius, maxShiftX, maxShiftY, baseDelayMs);
                    }
                }
            } else if (block instanceof SeparatorView) {
                block.animate().cancel();
                block.setTranslationY(-Theme.dpf(this, 8f));
                block.setAlpha(1f);
                block.animate().translationY(0f).setStartDelay(baseDelayMs).setDuration(240L)
                        .setInterpolator(MotionHelper.DECEL).start();
            } else if (block instanceof ViewGroup) {
                ViewGroup row = (ViewGroup) block;
                for (int c = 0; c < row.getChildCount(); c++) {
                    View card = row.getChildAt(c);
                    if (card.getClass() == View.class || card.getVisibility() == View.GONE) {
                        continue;
                    }
                    float cx = row.getLeft() + card.getLeft() + card.getWidth() * 0.5f;
                    float cy = row.getTop() + card.getTop() - scrollY + card.getHeight() * 0.5f;
                    animateRadialFlyInCard(card, cx, cy, midX, midY, maxRadius, maxShiftX, maxShiftY, baseDelayMs);
                }
            }
        }
    }

    private static void animateRadialFlyInCard(View card, float cx, float cy,
                                               float midX, float midY, float maxRadius,
                                               float maxShiftX, float maxShiftY, long baseDelayMs) {
        float dx = cx - midX;
        float dy = cy - midY;
        float r = (float) Math.hypot(dx, dy);
        float distNorm = maxRadius > 1f ? Math.min(1.2f, r / (maxRadius * 0.85f)) : 0f;
        float clampedDist = Math.min(1f, distNorm);
        float nx = (r > 1f) ? (dx / r) : 0f;
        float ny = (r > 1f) ? (dy / r) : -0.35f;

        float amp = 0.35f + 0.65f * clampedDist;
        float tx = nx * maxShiftX * amp;
        float ty = ny * maxShiftY * amp;

        card.animate().cancel();
        card.setTranslationX(tx);
        card.setTranslationY(ty);
        card.setScaleX(1f);
        card.setScaleY(1f);
        card.setAlpha(1f);

        long delay = baseDelayMs + Math.round(clampedDist * 35f);
        long dur = 250L + Math.round(clampedDist * 45f);
        card.animate()
                .translationX(0f)
                .translationY(0f)
                .setStartDelay(delay)
                .setDuration(dur)
                .setInterpolator(MotionHelper.DECEL)
                .start();
    }

    private void showStatusDialog() {
        final String pkg = getPackageName();
        final ComponentName origHome = findOriginalLauncherComponent();
        final String currentHome = getCurrentDefaultHomePackage();
        final DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
        final boolean isDevOwner = dpm != null && dpm.isDeviceOwnerApp(pkg);
        final SharedPreferences sp = getSharedPreferences(PREF_KIOSK_OPS, MODE_PRIVATE);

        boolean topBlockedNow;
        String modeDesc;
        if (isDevOwner) {
            topBlockedNow = sp.getBoolean(KEY_DPM_STATUS_BAR_DISABLED, true);
            modeDesc = topBlockedNow ? "已屏蔽 (DeviceOwner)" : "已放行 (DeviceOwner)";
        } else {
            String propVal = getSystemProperty(PROP_JD_SWIP_TOP, "1");
            topBlockedNow = "0".equals(propVal);
            modeDesc = topBlockedNow ? "已屏蔽 (persist.sys.jd.swipTop=0)" : "未屏蔽 (persist.sys.jd.swipTop=" + propVal + ")";
        }

        String info = "版本：HomeView v" + KioskConfig.VERSION_NAME
                + "\n服务器：" + (KioskConfig.getHaUrl(this).isEmpty() ? "未配置" : KioskConfig.getHaUrl(this))
                + "\n连接状态：" + stateStore.getStatusText()
                + "\n已同步实体数：" + stateStore.size()
                + "\n顶部系统下拉：" + modeDesc
                + "\n当前默认桌面：" + (pkg.equals(currentHome) ? "HomeView (已接管)" : currentHome)
                + "\n原系统桌面：" + (origHome != null ? origHome.flattenToShortString() : "系统默认选择器");

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        int padH = Theme.dp(this, 20f);
        int padV = Theme.dp(this, 10f);
        content.setPadding(padH, padV, padH, Theme.dp(this, 4f));

        TextView msgTv = new TextView(this);
        msgTv.setText(info);
        msgTv.setTextColor(Theme.TEXT_SECONDARY);
        msgTv.setTypeface(Fonts.regular(this));
        msgTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        msgTv.setLineSpacing(Theme.dpf(this, 3f), 1f);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.bottomMargin = Theme.dp(this, 12f);
        content.addView(msgTv, mlp);

        final AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("HomeView 诊断与系统逃生")
                .setNegativeButton("关闭", null)
                .create();

        // Row 1: Escape & System Pull-down Toggle
        LinearLayout row1 = makeDialogButtonRow();
        addDialogActionButton(row1, "返回原桌面", 0xFF2563EB, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                returnToOriginalLauncher(origHome);
            }
        });
        final boolean targetRestore = topBlockedNow;
        addDialogActionButton(row1, targetRestore ? "恢复系统下拉" : "禁用系统下拉", 0xFF334155, true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                toggleSystemPullDown(dpm, isDevOwner, targetRestore);
            }
        });
        content.addView(row1, makeDialogRowParams(8f));

        // Row 2: Refresh Config, Reconnect, Wi-Fi
        LinearLayout row2 = makeDialogButtonRow();
        addDialogActionButton(row2, "刷新配置", 0xFF0F766E, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                wsClient.requestDashboardConfig();
            }
        });
        addDialogActionButton(row2, "重新连接", 0xFF334155, true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                wsClient.forceReconnect();
            }
        });
        addDialogActionButton(row2, "Wi-Fi 设置", 0xFF0284C7, true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                try {
                    startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "无法打开 Wi-Fi 设置", Toast.LENGTH_SHORT).show();
                }
            }
        });
        content.addView(row2, makeDialogRowParams(8f));

        // Row 3: Stock Judian Settings & Relay Settings (keeps hardware keys & relay config reachable)
        LinearLayout rowJudian = makeDialogButtonRow();
        addDialogActionButton(rowJudian, "聚电设置", 0xFF334155, false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                launchJudianAction("com.judian.bmlauncher.setting", "无法打开聚电设置");
            }
        });
        addDialogActionButton(rowJudian, "继电器设置", 0xFF334155, true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
                launchJudianAction("com.judian.bmlauncher.activity.RelaySettingActivity", "无法打开继电器设置");
            }
        });
        content.addView(rowJudian, makeDialogRowParams(isDevOwner ? 8f : 0f));

        // Optional Row 4: Clear Device Owner (only shown when Device Owner is active)
        if (isDevOwner) {
            LinearLayout row3 = makeDialogButtonRow();
            addDialogActionButton(row3, "解除设备管理员", 0xFFB91C1C, false, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    confirmClearDeviceOwner(dpm);
                }
            });
            content.addView(row3, makeDialogRowParams(0f));
        }

        ScrollView scroller = new ScrollView(this);
        scroller.addView(content);
        dialog.setView(scroller);
        dialog.show();
        stylePopoverDialog(dialog);
    }

    private void stylePopoverDialog(AlertDialog dialog) {
        if (dialog != null && dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(Theme.borderedPill(
                    Theme.POPOVER_BG, Theme.POPOVER_BORDER,
                    Math.max(1, Theme.dp(this, 1f)),
                    Theme.dpf(this, Theme.POPOVER_RADIUS_DP)));
        }
    }

    private LinearLayout makeDialogButtonRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private LinearLayout.LayoutParams makeDialogRowParams(float bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        if (bottomDp > 0f) lp.bottomMargin = Theme.dp(this, bottomDp);
        return lp;
    }

    private void addDialogActionButton(LinearLayout row, String label, int bgColor, boolean addLeftMargin,
                                       View.OnClickListener listener) {
        TextView btn = new TextView(this);
        btn.setText(label);
        btn.setTextColor(Theme.TEXT_PRIMARY);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        btn.setTypeface(Fonts.semibold(this));
        btn.setGravity(Gravity.CENTER);
        btn.setSingleLine(true);
        btn.setBackground(new GlassDrawable(this, false, Theme.PILL_OFF, Theme.dpf(this, 24f)));
        btn.setPadding(Theme.dp(this, 10f), Theme.dp(this, 10f), Theme.dp(this, 10f), Theme.dp(this, 10f));
        btn.setClickable(true);
        MotionHelper.attachGlassPress(btn, -1f, 0.94f);
        btn.setOnClickListener(listener);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (addLeftMargin) lp.leftMargin = Theme.dp(this, 8f);
        row.addView(btn, lp);
    }

    private String getCurrentDefaultHomePackage() {
        try {
            PackageManager pm = getPackageManager();
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY);
            if (ri != null && ri.activityInfo != null && ri.activityInfo.packageName != null) {
                return ri.activityInfo.packageName;
            }
        } catch (Exception ignored) {
        }
        return "未设定";
    }

    private void launchJudianAction(String action, String errorMsg) {
        try {
            Intent intent = new Intent(action);
            intent.setPackage("com.judian.bmlauncher");
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(this, errorMsg, Toast.LENGTH_SHORT).show();
        }
    }

    private ComponentName findOriginalLauncherComponent() {
        PackageManager pm = getPackageManager();
        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> list = pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY);
        ComponentName fallbackOther = null;
        String myPkg = getPackageName();
        for (ResolveInfo ri : list) {
            if (ri.activityInfo == null) continue;
            String p = ri.activityInfo.packageName;
            String cls = ri.activityInfo.name;
            if (myPkg.equals(p)) continue;
            if ("com.android.settings".equals(p) && cls.contains("FallbackHome")) continue;
            ComponentName cn = new ComponentName(p, cls);
            if ("com.judian.bmlauncher".equals(p)) {
                return cn;
            }
            if (fallbackOther == null) {
                fallbackOther = cn;
            }
        }
        return fallbackOther;
    }

    private void returnToOriginalLauncher(ComponentName origHome) {
        if (origHome != null) {
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_HOME);
                intent.setComponent(origHome);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(intent);
                return;
            } catch (Exception ignored) {
            }
        }
        try {
            startActivity(new Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            Toast.makeText(this, "无法跳转原桌面或默认桌面设置", Toast.LENGTH_SHORT).show();
        }
    }

    private void toggleSystemPullDown(DevicePolicyManager dpm, boolean isDevOwner, boolean restore) {
        if (isDevOwner && dpm != null) {
            List<ComponentName> admins = dpm.getActiveAdmins();
            ComponentName myAdmin = null;
            if (admins != null) {
                String myPkg = getPackageName();
                for (ComponentName cn : admins) {
                    if (myPkg.equals(cn.getPackageName())) {
                        myAdmin = cn;
                        break;
                    }
                }
            }
            if (myAdmin != null) {
                try {
                    boolean disableNext = !restore;
                    dpm.setStatusBarDisabled(myAdmin, disableNext);
                    getSharedPreferences(PREF_KIOSK_OPS, MODE_PRIVATE).edit()
                            .putBoolean(KEY_DPM_STATUS_BAR_DISABLED, disableNext).apply();
                    Toast.makeText(this, disableNext ? "已禁用系统下拉" : "已恢复系统下拉", Toast.LENGTH_SHORT).show();
                    return;
                } catch (Exception ignored) {
                }
            }
        }

        final String targetVal = restore ? "1" : "0";
        boolean ok = setSystemProperty(PROP_JD_SWIP_TOP, targetVal)
                && targetVal.equals(getSystemProperty(PROP_JD_SWIP_TOP, ""));
        if (ok) {
            Toast.makeText(this, restore ? "已恢复系统顶部下拉" : "已禁用系统顶部下拉", Toast.LENGTH_SHORT).show();
            return;
        }
        String adbCmd = "adb shell setprop " + PROP_JD_SWIP_TOP + " " + targetVal;
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("需要 ADB 权限修改系统属性")
                .setMessage("普通应用 UID 无权直接写入 " + PROP_JD_SWIP_TOP + "。\n\n请在电脑端执行：\n" + adbCmd)
                .setPositiveButton("确定", null)
                .create();
        d.show();
        stylePopoverDialog(d);
    }

    @SuppressWarnings("deprecation")
    private void confirmClearDeviceOwner(final DevicePolicyManager dpm) {
        AlertDialog d = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("确认解除设备管理员？")
                .setMessage("解除前将先恢复系统状态栏与下拉面板，随后移除 HomeView 的 Device Owner 授权。")
                .setPositiveButton("确认解除", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (dpm == null) return;
                        try {
                            List<ComponentName> admins = dpm.getActiveAdmins();
                            if (admins != null) {
                                String myPkg = getPackageName();
                                for (ComponentName cn : admins) {
                                    if (myPkg.equals(cn.getPackageName())) {
                                        dpm.setStatusBarDisabled(cn, false);
                                    }
                                }
                            }
                            dpm.clearDeviceOwnerApp(getPackageName());
                            Toast.makeText(MainActivity.this, "已恢复系统栏并解除设备管理员", Toast.LENGTH_LONG).show();
                        } catch (Exception e) {
                            Toast.makeText(MainActivity.this, "解除失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .create();
        d.show();
        stylePopoverDialog(d);
    }

    private static String getSystemProperty(String key, String defVal) {
        try {
            Class<?> spClass = Class.forName("android.os.SystemProperties");
            Method get = spClass.getMethod("get", String.class, String.class);
            String val = (String) get.invoke(null, key, defVal);
            return val != null ? val : defVal;
        } catch (Exception e) {
            return defVal;
        }
    }

    private static boolean setSystemProperty(String key, String value) {
        try {
            Class<?> spClass = Class.forName("android.os.SystemProperties");
            Method set = spClass.getMethod("set", String.class, String.class);
            set.invoke(null, key, value);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private final class GestureRootLayout extends FrameLayout {
        private static final float TOP_SPLIT_RATIO = 0.60f;
        private static final int PULL_NONE = 0;
        private static final int PULL_STANDBY = 1;
        private static final int PULL_CONTROL_CENTER = 2;

        private final float topHotZonePx;
        private final float triggerSlopPx;
        private float downX = 0f;
        private float downY = 0f;
        private boolean trackingTopEdge = false;
        private boolean interceptingTopPull = false;
        private int activePullTarget = PULL_NONE;
        private VelocityTracker edgeVelocityTracker = null;

        GestureRootLayout(Context ctx) {
            super(ctx);
            this.topHotZonePx = Theme.dpf(ctx, 28f);
            this.triggerSlopPx = Theme.dpf(ctx, 14f);
        }

        private void recycleEdgeVelocityTracker() {
            if (edgeVelocityTracker != null) {
                edgeVelocityTracker.recycle();
                edgeVelocityTracker = null;
            }
        }

        @Override
        public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
            if ((trackingTopEdge || interceptingTopPull) && disallowIntercept) {
                return;
            }
            super.requestDisallowInterceptTouchEvent(disallowIntercept);
        }

        private boolean tryBeginTopPull(float x, float y) {
            float dx = x - downX;
            float dy = y - downY;
            if (dy > triggerSlopPx && dy > 1.5f * Math.abs(dx)) {
                trackingTopEdge = false;
                interceptingTopPull = true;
                if (overviewPopover != null && overviewPopover.isShowing()) {
                    overviewPopover.dismiss();
                }
                int w = getWidth() > 0 ? getWidth() : getResources().getDisplayMetrics().widthPixels;
                if (downX < w * TOP_SPLIT_RATIO && inAppStandby != null) {
                    activePullTarget = PULL_STANDBY;
                    float anchorY = Math.min(y, downY + triggerSlopPx);
                    VelocityTracker handoff = edgeVelocityTracker;
                    edgeVelocityTracker = null;
                    inAppStandby.beginExternalPull(anchorY, y, handoff);
                } else {
                    recycleEdgeVelocityTracker();
                    activePullTarget = PULL_CONTROL_CENTER;
                    controlCenter.beginExternalPull(downY, y);
                }
                return true;
            }
            if (Math.abs(dx) > triggerSlopPx || dy < -triggerSlopPx) {
                trackingTopEdge = false;
                recycleEdgeVelocityTracker();
            }
            return false;
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN
                    && !standbyTransitioning
                    && inAppStandby != null
                    && inAppStandby.isPullSettling()) {
                recycleEdgeVelocityTracker();
                trackingTopEdge = false;
                interceptingTopPull = true;
                activePullTarget = PULL_STANDBY;
                VelocityTracker catchVt = VelocityTracker.obtain();
                catchVt.addMovement(ev);
                inAppStandby.resumePullFromSettle(ev.getY(), catchVt);
                return true;
            }
            if (standbyTransitioning
                    || (inAppStandby != null && inAppStandby.isOverlayActive())
                    || controlCenter == null
                    || controlCenter.isOpenOrAnimating()) {
                trackingTopEdge = false;
                interceptingTopPull = false;
                activePullTarget = PULL_NONE;
                recycleEdgeVelocityTracker();
                return super.onInterceptTouchEvent(ev);
            }
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    if (ev.getY() <= topHotZonePx) {
                        downX = ev.getX();
                        downY = ev.getY();
                        trackingTopEdge = true;
                        interceptingTopPull = false;
                        activePullTarget = PULL_NONE;
                        recycleEdgeVelocityTracker();
                        edgeVelocityTracker = VelocityTracker.obtain();
                        edgeVelocityTracker.addMovement(ev);
                    } else {
                        trackingTopEdge = false;
                        interceptingTopPull = false;
                        activePullTarget = PULL_NONE;
                        recycleEdgeVelocityTracker();
                    }
                    return false;

                case MotionEvent.ACTION_MOVE:
                    if (trackingTopEdge) {
                        if (edgeVelocityTracker != null) {
                            edgeVelocityTracker.addMovement(ev);
                        }
                        if (tryBeginTopPull(ev.getX(), ev.getY())) {
                            return true;
                        }
                    }
                    return false;

                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    trackingTopEdge = false;
                    interceptingTopPull = false;
                    activePullTarget = PULL_NONE;
                    recycleEdgeVelocityTracker();
                    return false;
            }
            return super.onInterceptTouchEvent(ev);
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (interceptingTopPull) {
                if (activePullTarget == PULL_STANDBY && inAppStandby != null) {
                    inAppStandby.handleExternalPullEvent(ev);
                } else if (activePullTarget == PULL_CONTROL_CENTER && controlCenter != null) {
                    controlCenter.handleExternalPullEvent(ev);
                }
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    interceptingTopPull = false;
                    activePullTarget = PULL_NONE;
                    recycleEdgeVelocityTracker();
                }
                return true;
            }
            if (trackingTopEdge && controlCenter != null) {
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    return true;
                }
                if (action == MotionEvent.ACTION_MOVE) {
                    if (edgeVelocityTracker != null) {
                        edgeVelocityTracker.addMovement(ev);
                    }
                    tryBeginTopPull(ev.getX(), ev.getY());
                    return true;
                }
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    trackingTopEdge = false;
                    activePullTarget = PULL_NONE;
                    recycleEdgeVelocityTracker();
                    return true;
                }
            }
            return super.onTouchEvent(ev);
        }
    }
}
