package io.github.stuttererchen.homeview.standby;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;

import io.github.stuttererchen.homeview.PanelProfile;
import io.github.stuttererchen.homeview.ha.EntityAutoDiscovery;
import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Generic presence-aware screen brightness manager:
 * - If a presence/occupancy binary_sensor is configured in PanelProfile or auto-discovered in HA,
 *   dims screen brightness to PanelProfile.absentAwakeBrightness when vacant for 5s (outside 15s touch grace).
 * - Immediately restores user awake brightness on presence return or screen touch.
 * - If no presence sensor exists in HA, stays completely passive and never dims unexpectedly.
 */
public final class AwakePresenceBrightnessController implements StateStore.GlobalListener {
    private static final String TAG = "HomeViewBright";
    private static final long ABSENCE_DEBOUNCE_MS = 5000L;
    private static final long TOUCH_GRACE_MS = 15000L;

    private final Context appContext;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private StateStore store;
    private boolean started = false;
    private boolean standbyActive = false;
    private boolean absenceDimmed;
    private boolean lastPresenceKnown = false;
    private boolean lastPresenceOn = true;
    private boolean pendingDim = false;
    private long graceUntilMs = 0L;

    private final Runnable dimRunnable = new Runnable() {
        @Override
        public void run() {
            pendingDim = false;
            if (standbyActive || !lastPresenceKnown || lastPresenceOn || absenceDimmed) return;
            long now = SystemClock.uptimeMillis();
            if (now < graceUntilMs) {
                scheduleDim(graceUntilMs - now);
                return;
            }
            applyDim();
        }
    };

    public AwakePresenceBrightnessController(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(StandbyBrightnessController.PREF_NAME, Context.MODE_PRIVATE);
        this.absenceDimmed = prefs.getBoolean(StandbyBrightnessController.KEY_ABSENCE_DIMMED, false);
    }

    public void start(StateStore store) {
        if (started || store == null) return;
        started = true;
        this.store = store;
        store.addGlobalListener(this);
        evaluateFromStore();
    }

    public void reloadProfile() {
        lastPresenceKnown = false;
        evaluateFromStore();
    }

    public void onStandbyStateChanged(boolean inStandby) {
        if (inStandby) {
            standbyActive = true;
            cancelPendingDim();
        } else {
            standbyActive = false;
            absenceDimmed = false;
            graceUntilMs = SystemClock.uptimeMillis() + TOUCH_GRACE_MS;
            if (lastPresenceKnown && !lastPresenceOn) {
                scheduleDim(TOUCH_GRACE_MS);
            }
        }
    }

    public void onUserInteraction() {
        long now = SystemClock.uptimeMillis();
        if (!absenceDimmed && !pendingDim && (graceUntilMs - now) > (TOUCH_GRACE_MS - 2000L)) {
            return;
        }
        graceUntilMs = now + TOUCH_GRACE_MS;
        cancelPendingDim();
        if (!standbyActive && absenceDimmed) {
            int awake = restoreAwakeBrightness();
            Log.i(TAG, "touch-wake restore -> " + awake);
        }
        if (!standbyActive && lastPresenceKnown && !lastPresenceOn) {
            scheduleDim(TOUCH_GRACE_MS);
        }
    }

    public void setUserAwakeBrightness(int hwBrightness, boolean persist) {
        int clamped = Math.max(StandbyBrightnessController.minAwake(appContext),
                Math.min(StandbyBrightnessController.maxAwake(appContext), hwBrightness));
        absenceDimmed = false;
        graceUntilMs = SystemClock.uptimeMillis() + TOUCH_GRACE_MS;
        cancelPendingDim();
        StandbyBrightnessController.writeBrightnessCoalesced(appContext, clamped);
        if (persist) {
            prefs.edit()
                    .putInt(StandbyBrightnessController.KEY_AWAKE_BRIGHTNESS, clamped)
                    .putBoolean(StandbyBrightnessController.KEY_USER_SET_BRIGHTNESS, true)
                    .putBoolean(StandbyBrightnessController.KEY_ABSENCE_DIMMED, false)
                    .apply();
        }
        if (!standbyActive && lastPresenceKnown && !lastPresenceOn) {
            scheduleDim(TOUCH_GRACE_MS);
        }
    }

    public int getCurrentTargetBrightness() {
        int minB = StandbyBrightnessController.minAwake(appContext);
        int maxB = StandbyBrightnessController.maxAwake(appContext);
        try {
            int cur = Settings.System.getInt(appContext.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1);
            if (cur >= minB && cur <= maxB) return cur;
        } catch (Exception ignored) {
        }
        int saved = prefs.getInt(StandbyBrightnessController.KEY_AWAKE_BRIGHTNESS,
                StandbyBrightnessController.defaultAwake(appContext));
        return Math.max(minB, Math.min(maxB, saved));
    }

    public boolean isAbsenceDimmed() {
        return absenceDimmed;
    }

    public boolean isPresenceKnownAndAbsent() {
        return lastPresenceKnown && !lastPresenceOn;
    }

    @Override
    public void onStatesReplaced() {
        evaluateFromStore();
    }

    @Override
    public void onStateUpdated(String entityId, EntityState state) {
        if (store == null || entityId == null) return;
        PanelProfile prof = PanelProfile.get(appContext);
        if (!prof.presenceEntity.isEmpty()) {
            if (prof.presenceEntity.equals(entityId)) {
                evaluateState(state);
            }
        } else if (entityId.startsWith("binary_sensor.")) {
            EntityState primary = EntityAutoDiscovery.findPresenceSensor(store, prof);
            if (primary != null && entityId.equals(primary.entityId)) {
                evaluateState(primary);
            }
        }
    }

    private void evaluateFromStore() {
        if (store == null) return;
        EntityState cur = EntityAutoDiscovery.findPresenceSensor(store, PanelProfile.get(appContext));
        if (cur != null) {
            evaluateState(cur);
        }
    }

    private void evaluateState(EntityState state) {
        if (state == null || state.isUnavailable()) return;
        boolean present = state.isOn();
        lastPresenceKnown = true;
        lastPresenceOn = present;

        if (present) {
            cancelPendingDim();
            if (!standbyActive && absenceDimmed) {
                int awake = restoreAwakeBrightness();
                Log.i(TAG, "presence ON -> restore " + awake);
            }
        } else {
            if (standbyActive || absenceDimmed) return;
            long now = SystemClock.uptimeMillis();
            long delay = Math.max(ABSENCE_DEBOUNCE_MS, graceUntilMs - now);
            if (!pendingDim) scheduleDim(delay);
        }
    }

    private void scheduleDim(long delayMs) {
        handler.removeCallbacks(dimRunnable);
        pendingDim = true;
        handler.postDelayed(dimRunnable, Math.max(100L, delayMs));
    }

    private void cancelPendingDim() {
        if (pendingDim) {
            handler.removeCallbacks(dimRunnable);
            pendingDim = false;
        }
    }

    private void applyDim() {
        int defAwake = StandbyBrightnessController.defaultAwake(appContext);
        int absentB = StandbyBrightnessController.absentAwake(appContext);
        int saved = prefs.getInt(StandbyBrightnessController.KEY_AWAKE_BRIGHTNESS, defAwake);
        try {
            int cur = Settings.System.getInt(appContext.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, saved);
            if (cur > absentB && !StandbyBrightnessController.isInvalidAwake(appContext, prefs, cur)) {
                saved = cur;
                prefs.edit().putInt(StandbyBrightnessController.KEY_AWAKE_BRIGHTNESS, cur).apply();
            }
        } catch (Exception ignored) {
        }
        if (StandbyBrightnessController.isInvalidAwake(appContext, prefs, saved)) {
            saved = defAwake;
        }
        int target = Math.min(saved, absentB);
        absenceDimmed = true;
        prefs.edit().putBoolean(StandbyBrightnessController.KEY_ABSENCE_DIMMED, true).apply();
        StandbyBrightnessController.writeBrightnessCoalesced(appContext, target);
    }

    private int restoreAwakeBrightness() {
        int defAwake = StandbyBrightnessController.defaultAwake(appContext);
        int awake = prefs.getInt(StandbyBrightnessController.KEY_AWAKE_BRIGHTNESS, defAwake);
        if (StandbyBrightnessController.isInvalidAwake(appContext, prefs, awake)) {
            awake = defAwake;
        }
        absenceDimmed = false;
        prefs.edit().putBoolean(StandbyBrightnessController.KEY_ABSENCE_DIMMED, false).apply();
        StandbyBrightnessController.writeBrightnessCoalesced(appContext, awake);
        return awake;
    }
}
