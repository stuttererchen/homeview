package io.github.stuttererchen.homeview.standby;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.VelocityTracker;

import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.KioskRuntime;
import io.github.stuttererchen.homeview.ha.StateStore;
import io.github.stuttererchen.homeview.ui.Theme;

/**
 * Coordinates the same-window StandBy overlay inside MainActivity:
 * - Zero-latency lock/unlock frame choreography shared with HomePlay views
 * - Live HA StateStore listener & 1s housekeep tick active only while overlay is open
 * - Synchronized smooth backlight ramp (420ms lock dim, 280ms unlock restore)
 * - In-app idle lock timer honoring system SCREEN_OFF_TIMEOUT (fallback DreamService takes over when backgrounded)
 */
public final class InAppStandbyController implements StateStore.GlobalListener, StandbyView.TransitionListener {
    public interface HostCallback {
        void onLockStarted();
        void onLockBackdropOpaque();
        void onLockCompleted();
        void onUnlockStarted(String targetEntityId, String targetTitle, String targetIcon,
                             float sourceCenterX, float sourceCenterY, boolean wasInterruptedLock);
        void onUnlockCompleted();
        void onPullStarted();
        void onPullProgressChanged(float progress);
        void onPullCancelled();
    }

    private static final long TICK_INTERVAL_MS = 1000L;
    private static final long LOCK_BACKLIGHT_RAMP_MS = 420L;
    private static final long UNLOCK_BACKLIGHT_RAMP_MS = 280L;
    private static final long CANCEL_BACKLIGHT_RESTORE_MS = 160L;
    private static final float SPRING_OMEGA_COMMIT = 15.5f;
    private static final float SPRING_OMEGA_CANCEL = 17.5f;
    private static final float SPRING_OMEGA_MAX = 34.0f;
    private static final float SPRING_MAX_VEL = 7.5f;
    private static final float SPRING_MAX_SECONDS = 0.65f;
    private static final long MIN_IDLE_TIMEOUT_MS = 30_000L;
    private static final long MAX_IDLE_TIMEOUT_MS = 600_000L;
    private static final long DEFAULT_IDLE_TIMEOUT_MS = 120_000L;

    private final Context appContext;
    private final StateStore stateStore;
    private final HostCallback hostCallback;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final StandbyBrightnessController brightnessCtrl;
    private final StandbyModel model;
    private final StandbyView view;
    private final float flingVelPxPerSec;

    private boolean listeningState = false;
    private boolean activityResumed = false;
    private boolean hasWindowFocus = false;

    private boolean extPullActive = false;
    private boolean enterBrightnessTriggered = false;
    private float extDownY = 0f;
    private float pullProgress = 0f;
    private VelocityTracker velocityTracker;

    // Choreographer-driven critically-damped analytical spring (zero overshoot, C1 velocity continuity)
    private boolean springRunning = false;
    private boolean springCommit = false;
    private long springStartNanos = 0L;
    private float springTarget = 0f;
    private float springX0 = 0f;
    private float springV0 = 0f;
    private float springOmega = SPRING_OMEGA_COMMIT;
    private final Choreographer.FrameCallback springCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            if (!springRunning) {
                return;
            }
            if (springStartNanos <= 0L) {
                springStartNanos = frameTimeNanos;
            }
            float t = Math.max(0f, (frameTimeNanos - springStartNanos) * 1e-9f);
            float c2 = springV0 + springOmega * springX0;
            float decay = (float) Math.exp(-springOmega * t);
            float disp = (springX0 + c2 * t) * decay;
            float vel = (springV0 - springOmega * c2 * t) * decay;
            float pos = springTarget + disp;

            if ((Math.abs(disp) < 0.0015f && Math.abs(vel) < 0.025f) || t >= SPRING_MAX_SECONDS) {
                springRunning = false;
                springStartNanos = 0L;
                pullProgress = springTarget;
                view.setCurtainPullFraction(pullProgress);
                if (hostCallback != null) {
                    hostCallback.onPullProgressChanged(pullProgress);
                }
                finishPullSettle(springCommit);
                return;
            }

            pullProgress = Math.max(0f, Math.min(1f, pos));
            view.setCurtainPullFraction(pullProgress);
            if (hostCallback != null) {
                hostCallback.onPullProgressChanged(pullProgress);
            }
            Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private final Runnable housekeepTick = new Runnable() {
        @Override
        public void run() {
            if (!view.isLockingOrLocked()) {
                return;
            }
            if (model.evaluateLiveActivities(stateStore)) {
                view.notifyDataUpdated();
            }
            brightnessCtrl.refreshTimeOfDay();
            mainHandler.postDelayed(this, TICK_INTERVAL_MS);
        }
    };

    private final Runnable idleLockRunnable = new Runnable() {
        @Override
        public void run() {
            if (activityResumed && hasWindowFocus && !view.isOverlayActive()) {
                lockNow();
            }
        }
    };

    public InAppStandbyController(Context uiContext, StateStore stateStore, HostCallback hostCallback) {
        this.appContext = uiContext.getApplicationContext();
        this.stateStore = stateStore;
        this.hostCallback = hostCallback;
        this.brightnessCtrl = new StandbyBrightnessController(appContext);
        this.model = new StandbyModel(appContext);
        this.view = new StandbyView(uiContext, model);
        this.view.setEmbeddedOverlayMode(true);
        this.view.setTransitionListener(this);
        this.flingVelPxPerSec = Theme.dpf(uiContext, 520f);
    }

    public StandbyView getView() {
        return view;
    }

    public boolean isOverlayActive() {
        return view.isOverlayActive();
    }

    public boolean isFullyLocked() {
        return view.isFullyLocked();
    }

    public boolean isLockingOrLocked() {
        return view.isLockingOrLocked();
    }

    public boolean isPulling() {
        return extPullActive || springRunning;
    }

    public boolean isPullSettling() {
        return springRunning && !extPullActive;
    }

    public void prewarm() {
        view.prewarmAssets();
    }

    public void setDebugNightOverride(int override) {
        view.setDebugNightOverride(override);
    }

    public void setPalette(int palette) {
        view.setPalette(palette);
    }

    public void refreshLiveData() {
        model.updateFromStore(stateStore);
        view.notifyDataUpdated();
    }

    public void beginExternalPull(float anchorY, float currentY, VelocityTracker incomingTracker) {
        if (view.isLockingOrLocked()) {
            if (incomingTracker != null) {
                incomingTracker.recycle();
            }
            return;
        }
        cancelPullSettleAnim();
        if (view.isOverlayActive()) {
            view.hideImmediate();
        }
        cancelIdleTimer();
        model.updateFromStore(stateStore);
        // Defer startStateListening() until lock completes so WS updates don't invalidate mid-drag

        extPullActive = true;
        enterBrightnessTriggered = false;
        extDownY = anchorY;
        recycleVelocityTracker();
        velocityTracker = (incomingTracker != null) ? incomingTracker : VelocityTracker.obtain();

        if (hostCallback != null) {
            hostCallback.onPullStarted();
        }
        view.beginCurtainPull();
        pullProgress = computePullProgress(currentY);
        view.setCurtainPullFraction(pullProgress);
        if (hostCallback != null) {
            hostCallback.onPullProgressChanged(pullProgress);
        }
    }

    public void resumePullFromSettle(float touchY, VelocityTracker incomingTracker) {
        if (!springRunning) {
            if (incomingTracker != null) {
                incomingTracker.recycle();
            }
            return;
        }
        cancelPullSettleAnim();
        extPullActive = true;
        float dragRange = getDragRangePx();
        extDownY = touchY - pullProgress * dragRange;
        recycleVelocityTracker();
        velocityTracker = (incomingTracker != null) ? incomingTracker : VelocityTracker.obtain();
        if (hostCallback != null) {
            hostCallback.onPullStarted();
            hostCallback.onPullProgressChanged(pullProgress);
        }
    }

    public void handleExternalPullEvent(MotionEvent ev) {
        if (!extPullActive) return;
        if (velocityTracker != null) {
            velocityTracker.addMovement(ev);
        }
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_MOVE) {
            pullProgress = computePullProgress(ev.getY());
            view.setCurtainPullFraction(pullProgress);
            if (hostCallback != null) {
                hostCallback.onPullProgressChanged(pullProgress);
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            extPullActive = false;
            float vy = 0f;
            if (velocityTracker != null) {
                velocityTracker.computeCurrentVelocity(1000);
                vy = velocityTracker.getYVelocity();
            }
            recycleVelocityTracker();

            final boolean commit = action != MotionEvent.ACTION_CANCEL
                    && (vy > flingVelPxPerSec || (vy >= -flingVelPxPerSec && pullProgress >= 0.28f));
            if (commit && !enterBrightnessTriggered) {
                enterBrightnessTriggered = true;
                KioskRuntime.get(appContext).onStandbyStateChanged(true);
                brightnessCtrl.onEnterStandby(LOCK_BACKLIGHT_RAMP_MS, model.presenceOn, model.luxVal);
            } else if (!commit && enterBrightnessTriggered) {
                enterBrightnessTriggered = false;
                brightnessCtrl.onExitStandby(CANCEL_BACKLIGHT_RESTORE_MS);
                KioskRuntime.get(appContext).onStandbyStateChanged(false);
            }
            animatePullSettle(commit, vy);
        }
    }

    private float getDragRangePx() {
        int h = view.getHeight() > 0 ? view.getHeight() : appContext.getResources().getDisplayMetrics().heightPixels;
        return Math.max(Theme.dpf(appContext, 200f), h * 0.72f);
    }

    private float computePullProgress(float currentY) {
        return Math.max(0f, Math.min(1f, (currentY - extDownY) / getDragRangePx()));
    }

    private void animatePullSettle(final boolean commit, float vyPxPerSec) {
        cancelPullSettleAnim();
        final float target = commit ? 1f : 0f;
        if (Math.abs(pullProgress - target) < 0.005f) {
            pullProgress = target;
            view.setCurtainPullFraction(target);
            if (hostCallback != null) {
                hostCallback.onPullProgressChanged(target);
            }
            finishPullSettle(commit);
            return;
        }
        float dragRange = getDragRangePx();
        float x0 = pullProgress - target;
        float v0 = Math.max(-SPRING_MAX_VEL, Math.min(SPRING_MAX_VEL, vyPxPerSec / dragRange));
        float omegaBase = commit ? SPRING_OMEGA_COMMIT : SPRING_OMEGA_CANCEL;
        float omega = omegaBase;
        if (Math.abs(x0) > 1e-4f) {
            float needed = -v0 / x0;
            if (needed > omegaBase) {
                omega = Math.min(SPRING_OMEGA_MAX, needed);
            }
        }
        springCommit = commit;
        springTarget = target;
        springX0 = x0;
        springV0 = v0;
        springOmega = omega;
        springStartNanos = 0L;
        springRunning = true;
        Choreographer.getInstance().postFrameCallback(springCallback);
    }

    private void finishPullSettle(boolean commit) {
        if (commit) {
            enterBrightnessTriggered = false;
            view.completeCurtainLock();
            startStateListening();
        } else {
            if (enterBrightnessTriggered) {
                enterBrightnessTriggered = false;
                brightnessCtrl.onExitStandby(CANCEL_BACKLIGHT_RESTORE_MS);
                KioskRuntime.get(appContext).onStandbyStateChanged(false);
            }
            view.cancelCurtainPull();
            stopStateListening();
            resetIdleTimer();
            if (hostCallback != null) {
                hostCallback.onPullCancelled();
            }
        }
    }

    private void cancelPullSettleAnim() {
        if (springRunning) {
            springRunning = false;
            springStartNanos = 0L;
            Choreographer.getInstance().removeFrameCallback(springCallback);
        }
    }

    private void recycleVelocityTracker() {
        if (velocityTracker != null) {
            velocityTracker.recycle();
            velocityTracker = null;
        }
    }

    public void lockNow() {
        cancelIdleTimer();
        if (view.isLockingOrLocked()) {
            return;
        }
        model.updateFromStore(stateStore);
        startStateListening();

        KioskRuntime.get(appContext).onStandbyStateChanged(true);
        brightnessCtrl.onEnterStandby(LOCK_BACKLIGHT_RAMP_MS, model.presenceOn, model.luxVal);

        if (hostCallback != null) {
            hostCallback.onLockStarted();
        }
        view.startLockAnimation();
    }

    public void unlockNow() {
        if (!view.isLockingOrLocked()) {
            return;
        }
        boolean interruptedLock = !view.isFullyLocked();
        view.startUnlockAnimation(null, null, null, Float.NaN, Float.NaN, interruptedLock);
    }

    public void resetIdleTimer() {
        mainHandler.removeCallbacks(idleLockRunnable);
        if (activityResumed && hasWindowFocus && !view.isOverlayActive()) {
            mainHandler.postDelayed(idleLockRunnable, resolveIdleTimeoutMs());
        }
    }

    public void cancelIdleTimer() {
        mainHandler.removeCallbacks(idleLockRunnable);
    }

    public void onActivityResumed() {
        activityResumed = true;
        if (!view.isOverlayActive()) {
            resetIdleTimer();
        }
    }

    public void onWindowFocusChanged(boolean focus) {
        hasWindowFocus = focus;
        if (focus) {
            if (activityResumed && !view.isOverlayActive()) {
                resetIdleTimer();
            }
        } else {
            cancelIdleTimer();
        }
    }

    public void onActivityPaused() {
        activityResumed = false;
        cancelIdleTimer();
        if (view.isOverlayActive()) {
            forceExitImmediate();
        }
    }

    public void forceExitImmediate() {
        cancelPullSettleAnim();
        recycleVelocityTracker();
        boolean wasPulling = extPullActive || pullProgress > 0f;
        extPullActive = false;
        enterBrightnessTriggered = false;
        pullProgress = 0f;
        cancelIdleTimer();
        stopStateListening();
        brightnessCtrl.onExitStandby(0L);
        KioskRuntime.get(appContext).onStandbyStateChanged(false);
        view.hideImmediate();
        if (wasPulling && hostCallback != null) {
            hostCallback.onPullCancelled();
        }
    }

    public void destroy() {
        cancelPullSettleAnim();
        recycleVelocityTracker();
        extPullActive = false;
        enterBrightnessTriggered = false;
        pullProgress = 0f;
        mainHandler.removeCallbacksAndMessages(null);
        stopStateListening();
        if (view.isOverlayActive()) {
            brightnessCtrl.onExitStandby(0L);
            KioskRuntime.get(appContext).onStandbyStateChanged(false);
        }
        view.hideImmediate();
    }

    private void startStateListening() {
        if (!listeningState) {
            stateStore.addGlobalListener(this);
            listeningState = true;
        }
        mainHandler.removeCallbacks(housekeepTick);
        mainHandler.postDelayed(housekeepTick, TICK_INTERVAL_MS);
    }

    private void stopStateListening() {
        mainHandler.removeCallbacks(housekeepTick);
        if (listeningState) {
            stateStore.removeGlobalListener(this);
            listeningState = false;
        }
    }

    private long resolveIdleTimeoutMs() {
        try {
            long raw = Settings.System.getLong(appContext.getContentResolver(),
                    Settings.System.SCREEN_OFF_TIMEOUT, DEFAULT_IDLE_TIMEOUT_MS);
            return Math.max(MIN_IDLE_TIMEOUT_MS, Math.min(MAX_IDLE_TIMEOUT_MS, raw));
        } catch (Exception ignored) {
            return DEFAULT_IDLE_TIMEOUT_MS;
        }
    }

    @Override
    public void onStatesReplaced() {
        if (view.isLockingOrLocked()) {
            model.updateFromStore(stateStore);
            view.notifyDataUpdated();
            brightnessCtrl.updateFromSensors(model.presenceOn, model.luxVal, StandbyBrightnessController.isNightNow());
        }
    }

    @Override
    public void onStateUpdated(String entityId, EntityState state) {
        if (view.isLockingOrLocked()) {
            model.updateFromStore(stateStore);
            view.notifyDataUpdated();
            brightnessCtrl.updateFromSensors(model.presenceOn, model.luxVal, StandbyBrightnessController.isNightNow());
        }
    }

    @Override
    public void onLockBackdropOpaque() {
        if (hostCallback != null) {
            hostCallback.onLockBackdropOpaque();
        }
    }

    @Override
    public void onLockCompleted() {
        if (hostCallback != null) {
            hostCallback.onLockCompleted();
        }
    }

    @Override
    public void onUnlockStarted(String targetEntityId, String targetTitle, String targetIcon,
                                float sourceCenterX, float sourceCenterY, boolean wasInterruptedLock) {
        stopStateListening();
        brightnessCtrl.onExitStandby(UNLOCK_BACKLIGHT_RAMP_MS);
        KioskRuntime.get(appContext).onStandbyStateChanged(false);
        KioskRuntime.get(appContext).markStandbyExited();
        resetIdleTimer();
        if (hostCallback != null) {
            hostCallback.onUnlockStarted(targetEntityId, targetTitle, targetIcon,
                    sourceCenterX, sourceCenterY, wasInterruptedLock);
        }
    }

    @Override
    public void onUnlockCompleted() {
        resetIdleTimer();
        if (hostCallback != null) {
            hostCallback.onUnlockCompleted();
        }
    }
}
