package io.github.stuttererchen.homeview;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.service.dreams.DreamService;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.KioskRuntime;
import io.github.stuttererchen.homeview.ha.StateStore;
import io.github.stuttererchen.homeview.standby.StandbyBrightnessController;
import io.github.stuttererchen.homeview.standby.StandbyModel;
import io.github.stuttererchen.homeview.standby.StandbyView;
import io.github.stuttererchen.homeview.ui.Theme;

/**
 * Pure Android Native iOS 27 StandBy DreamService:
 * - Zero WebView, shares live process-wide StateStore & HaWebSocketClient via KioskRuntime.
 * - Non-interactive (setInteractive(false)): any touch anywhere wakes immediately into HomePlay.
 * - Dynamically tunes M10 Judian ROM brightness via presence + lux + night schedule.
 */
public final class StandbyDreamService extends DreamService implements StateStore.GlobalListener {
    private static final long TICK_INTERVAL_MS = 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private StateStore stateStore;
    private StandbyBrightnessController brightnessCtrl;
    private StandbyModel model;
    private StandbyView standbyView;

    private final Runnable housekeepTick = new Runnable() {
        @Override
        public void run() {
            if (standbyView == null || stateStore == null) return;
            if (model.evaluateLiveActivities(stateStore)) {
                standbyView.notifyDataUpdated();
            }
            if (brightnessCtrl != null) {
                brightnessCtrl.refreshTimeOfDay();
            }
            handler.postDelayed(this, TICK_INTERVAL_MS);
        }
    };

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(true);
        setFullscreen(true);
        setScreenBright(true);

        SharedPreferences prefs = getSharedPreferences("homeplay_prefs", MODE_PRIVATE);
        int savedPalette = Theme.clampPalette(prefs.getInt("theme_palette", Theme.PALETTE_APRICOT));
        int savedThemeMode = prefs.getInt("theme_mode_override", 0);
        if (savedThemeMode < 0 || savedThemeMode > 2) savedThemeMode = 0;
        boolean effectiveNight = savedThemeMode == 1 ? false
                : (savedThemeMode == 2 ? true : StandbyBrightnessController.isNightNow());
        Theme.apply(savedPalette, effectiveNight);

        Window win = getWindow();
        if (win != null) {
            int bgColor = Theme.bgForPalette(savedPalette, effectiveNight);
            win.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(bgColor));
            win.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED);
            WindowManager.LayoutParams lp = win.getAttributes();
            lp.windowAnimations = 0;
            win.setAttributes(lp);
            View decor = win.getDecorView();
            if (decor != null) {
                decor.setSystemUiVisibility(0x1706);
            }
        }

        KioskRuntime runtime = KioskRuntime.get(this);
        runtime.ensureStarted();
        runtime.setPendingDetailTarget(null, null, null);
        runtime.notifyStandbyAttached();
        runtime.onStandbyStateChanged(true);
        stateStore = runtime.getStateStore();

        model = new StandbyModel(this);
        model.updateFromStore(stateStore);

        brightnessCtrl = new StandbyBrightnessController(this);
        brightnessCtrl.onEnterStandby(350L, model.presenceOn, model.luxVal);

        standbyView = new StandbyView(this, model);
        standbyView.setPalette(savedPalette);
        standbyView.setDebugNightOverride(savedThemeMode);
        standbyView.setEmbeddedOverlayMode(false);
        standbyView.setOnWakeRequestedListener(new StandbyView.OnWakeRequestedListener() {
            @Override
            public void onWakeRequested(String targetEntityId, String targetTitle, String targetIcon,
                                        float sourceCenterX, float sourceCenterY) {
                KioskRuntime.get(StandbyDreamService.this)
                        .setPendingDetailTarget(targetEntityId, targetTitle, targetIcon, sourceCenterX, sourceCenterY);
                finish();
            }
        });
        setContentView(standbyView);

        stateStore.addGlobalListener(this);
        handler.postDelayed(housekeepTick, TICK_INTERVAL_MS);
    }

    @Override
    public void onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null);
        if (stateStore != null) {
            stateStore.removeGlobalListener(this);
        }
        if (brightnessCtrl != null) {
            brightnessCtrl.onExitStandby(260L);
            brightnessCtrl = null;
        }
        standbyView = null;
        KioskRuntime rt = KioskRuntime.get(this);
        rt.onStandbyStateChanged(false);
        rt.markStandbyExited();
        super.onDetachedFromWindow();
    }

    @Override
    public void onStatesReplaced() {
        syncFromStore();
    }

    @Override
    public void onStateUpdated(String entityId, EntityState state) {
        syncFromStore();
    }

    private void syncFromStore() {
        if (stateStore == null || model == null || standbyView == null) return;
        model.updateFromStore(stateStore);
        standbyView.notifyDataUpdated();
        if (brightnessCtrl != null) {
            brightnessCtrl.updateFromSensors(model.presenceOn, model.luxVal, StandbyBrightnessController.isNightNow());
        }
    }
}
