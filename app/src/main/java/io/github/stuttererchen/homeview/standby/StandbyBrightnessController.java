package io.github.stuttererchen.homeview.standby;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.util.Calendar;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.stuttererchen.homeview.PanelProfile;

/**
 * Generic wall-panel StandBy brightness manager backed by PanelProfile bounds:
 * - Saves awake SCREEN_BRIGHTNESS on standby attach into SharedPreferences.
 * - Dynamically adjusts brightness by presence + lux + time-of-day (with 3s absence debounce).
 * - Restores awake brightness on detach and provides a resume safety-belt restore.
 */
public final class StandbyBrightnessController {
    public static final String PREF_NAME = "standby_brightness";
    public static final String KEY_AWAKE_BRIGHTNESS = "awake_brightness";
    public static final String KEY_USER_SET_BRIGHTNESS = "user_set_brightness";
    public static final String KEY_IN_STANDBY = "in_standby";
    public static final String KEY_ABSENCE_DIMMED = "absence_dimmed";

    // Fallback constants (runtime reads PanelProfile bounds via helper methods)
    public static final int DEFAULT_AWAKE_BRIGHTNESS = 135;
    public static final int ABSENT_AWAKE_BRIGHTNESS = 48;
    public static final int MIN_AWAKE_BRIGHTNESS = 10;
    public static final int MAX_AWAKE_BRIGHTNESS = 255;

    private static final long ABSENCE_DEBOUNCE_MS = 3000L;

    private static final ExecutorService IO_EXEC = Executors.newSingleThreadExecutor();
    private static final AtomicInteger PENDING_BRIGHTNESS = new AtomicInteger(-1);
    private static final AtomicBoolean WRITE_SCHEDULED = new AtomicBoolean(false);
    private static final AtomicInteger RAMP_GEN = new AtomicInteger(0);

    private final Context appContext;
    private final SharedPreferences prefs;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private volatile int savedAwakeBrightness;
    private volatile int lastBrightnessInt = -1;
    private boolean debouncedPresence = false;
    private boolean rawPresence = false;
    private double latestLux = Double.NaN;
    private boolean latestNight = false;
    private boolean pendingDim = false;
    private volatile boolean active = false;

    private final Runnable dimRunnable = new Runnable() {
        @Override
        public void run() {
            pendingDim = false;
            debouncedPresence = false;
            if (active) {
                applyComputedBrightness();
            }
        }
    };

    public StandbyBrightnessController(Context ctx) {
        this.appContext = ctx.getApplicationContext();
        this.prefs = appContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        this.savedAwakeBrightness = defaultAwake(this.appContext);
    }

    public static int minAwake(Context ctx) {
        return PanelProfile.get(ctx).minBrightness;
    }

    public static int maxAwake(Context ctx) {
        return PanelProfile.get(ctx).maxBrightness;
    }

    public static int defaultAwake(Context ctx) {
        return PanelProfile.get(ctx).defaultAwakeBrightness;
    }

    public static int absentAwake(Context ctx) {
        return PanelProfile.get(ctx).absentAwakeBrightness;
    }

    public static int standbyMax(Context ctx) {
        return PanelProfile.get(ctx).standbyMaxBrightness;
    }

    public static boolean isNightNow() {
        Calendar cal = Calendar.getInstance();
        int mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        return (mins >= 22 * 60 + 30 || mins < 7 * 60);
    }

    public static boolean isInvalidAwake(Context ctx, SharedPreferences prefs, int val) {
        int minB = minAwake(ctx);
        return val < minB || (!prefs.getBoolean(KEY_USER_SET_BRIGHTNESS, false) && val < Math.max(minB + 20, 55));
    }

    public static boolean isInvalidAwake(SharedPreferences prefs, int val) {
        return val < MIN_AWAKE_BRIGHTNESS
                || (!prefs.getBoolean(KEY_USER_SET_BRIGHTNESS, false) && val < 55);
    }

    public static void writeBrightnessCoalesced(Context app, int brightness) {
        RAMP_GEN.incrementAndGet();
        final Context appCtx = app.getApplicationContext();
        int clamped = Math.max(minAwake(appCtx), Math.min(maxAwake(appCtx), brightness));
        PENDING_BRIGHTNESS.set(clamped);
        if (WRITE_SCHEDULED.compareAndSet(false, true)) {
            IO_EXEC.execute(new Runnable() {
                @Override
                public void run() {
                    while (true) {
                        WRITE_SCHEDULED.set(false);
                        int val = PENDING_BRIGHTNESS.getAndSet(-1);
                        if (val >= 0) {
                            try {
                                Settings.System.putInt(appCtx.getContentResolver(),
                                        Settings.System.SCREEN_BRIGHTNESS, val);
                            } catch (Exception ignored) {
                            }
                        }
                        if (PENDING_BRIGHTNESS.get() < 0 || !WRITE_SCHEDULED.compareAndSet(false, true)) {
                            break;
                        }
                    }
                }
            });
        }
    }

    public static void rampBrightnessAsync(final Context app, int fromBrightness, int toBrightness, final long durationMs) {
        final Context appCtx = app.getApplicationContext();
        final int minB = minAwake(appCtx);
        final int maxB = maxAwake(appCtx);
        final int from = Math.max(minB, Math.min(maxB, fromBrightness));
        final int to = Math.max(minB, Math.min(maxB, toBrightness));
        if (durationMs <= 40L || Math.abs(to - from) <= 2) {
            writeBrightnessCoalesced(app, to);
            return;
        }
        final int gen = RAMP_GEN.incrementAndGet();
        PENDING_BRIGHTNESS.set(-1);
        IO_EXEC.execute(new Runnable() {
            @Override
            public void run() {
                int steps = Math.max(6, Math.min(12, (int) (durationMs / 32L)));
                long stepSleepMs = Math.max(18L, durationMs / steps);
                int lastWritten = -1;
                for (int i = 1; i <= steps; i++) {
                    if (RAMP_GEN.get() != gen) return;
                    float t = i / (float) steps;
                    float inv = 1f - t;
                    float eased = 1f - inv * inv * inv;
                    int val = (i == steps) ? to : Math.round(from + (to - from) * eased);
                    val = Math.max(minB, Math.min(maxB, val));
                    if (val != lastWritten) {
                        lastWritten = val;
                        try {
                            Settings.System.putInt(appCtx.getContentResolver(),
                                    Settings.System.SCREEN_BRIGHTNESS, val);
                        } catch (Exception ignored) {
                        }
                    }
                    if (i < steps) {
                        try {
                            Thread.sleep(stepSleepMs);
                        } catch (InterruptedException ignored) {
                            return;
                        }
                    }
                }
            }
        });
    }

    public static void writeBrightnessAsync(final Context app, final int brightness) {
        writeBrightnessCoalesced(app, brightness);
    }

    public static void restoreIfStuck(Context ctx) {
        Context app = ctx.getApplicationContext();
        SharedPreferences p = app.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        if (!p.getBoolean(KEY_IN_STANDBY, false)) return;
        int defAwake = defaultAwake(app);
        int awake = p.getInt(KEY_AWAKE_BRIGHTNESS, defAwake);
        if (isInvalidAwake(app, p, awake)) {
            awake = defAwake;
            p.edit().putInt(KEY_AWAKE_BRIGHTNESS, awake).apply();
        }
        writeBrightnessCoalesced(app, awake);
        p.edit().putBoolean(KEY_IN_STANDBY, false)
                .putBoolean(KEY_ABSENCE_DIMMED, false)
                .apply();
    }

    private int readCurrentBrightnessOr(int fallback) {
        try {
            int cur = Settings.System.getInt(appContext.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS, fallback);
            if (cur >= minAwake(appContext) && cur <= maxAwake(appContext)) {
                return cur;
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    private int scaledPct(float pct) {
        int lo = minAwake(appContext);
        int hi = maxAwake(appContext);
        return Math.round(lo + (hi - lo) * pct);
    }

    public void onEnterStandby() {
        onEnterStandby(0L, false, Double.NaN);
    }

    public void onEnterStandby(final long rampMs, final boolean presenceOn, final double lux) {
        active = true;
        lastBrightnessInt = -1;
        final boolean nightNow = isNightNow();
        latestNight = nightNow;
        rawPresence = presenceOn;
        debouncedPresence = presenceOn;
        if (!Double.isNaN(lux)) latestLux = lux;
        final double luxSnap = latestLux;
        final int gen = RAMP_GEN.incrementAndGet();
        PENDING_BRIGHTNESS.set(-1);

        IO_EXEC.execute(new Runnable() {
            @Override
            public void run() {
                if (!active || RAMP_GEN.get() != gen) return;
                int defAwake = defaultAwake(appContext);
                int absentB = absentAwake(appContext);
                int minB = minAwake(appContext);
                int maxB = maxAwake(appContext);
                int sbMax = standbyMax(appContext);

                boolean wasAbsenceDimmed = prefs.getBoolean(KEY_ABSENCE_DIMMED, false);
                int currentScreenBright = readCurrentBrightnessOr(defAwake);
                int resolvedAwake;
                if (!prefs.getBoolean(KEY_IN_STANDBY, false)) {
                    int cur = wasAbsenceDimmed
                            ? prefs.getInt(KEY_AWAKE_BRIGHTNESS, defAwake)
                            : currentScreenBright;
                    if (!wasAbsenceDimmed && cur > absentB) {
                        resolvedAwake = cur;
                        prefs.edit().putInt(KEY_AWAKE_BRIGHTNESS, cur).apply();
                    } else {
                        resolvedAwake = prefs.getInt(KEY_AWAKE_BRIGHTNESS, defAwake);
                        if (isInvalidAwake(appContext, prefs, resolvedAwake)) {
                            resolvedAwake = defAwake;
                            prefs.edit().putInt(KEY_AWAKE_BRIGHTNESS, defAwake).apply();
                        }
                    }
                    if (!active || RAMP_GEN.get() != gen) return;
                    prefs.edit().putBoolean(KEY_IN_STANDBY, true).apply();
                } else {
                    resolvedAwake = prefs.getInt(KEY_AWAKE_BRIGHTNESS, defAwake);
                    if (isInvalidAwake(appContext, prefs, resolvedAwake)) {
                        resolvedAwake = defAwake;
                        prefs.edit().putInt(KEY_AWAKE_BRIGHTNESS, defAwake).apply();
                    }
                }
                savedAwakeBrightness = resolvedAwake;

                int rawTarget = computeRawTarget(nightNow, presenceOn, luxSnap);
                int cap = Math.min(sbMax, Math.max(resolvedAwake, scaledPct(0.36f)));
                int target = Math.max(minB, Math.min(cap, rawTarget));
                if (!active || RAMP_GEN.get() != gen) return;
                lastBrightnessInt = target;
                int startBright = (currentScreenBright >= minB) ? currentScreenBright : resolvedAwake;
                if (rampMs <= 40L || Math.abs(target - startBright) <= 2) {
                    try {
                        Settings.System.putInt(appContext.getContentResolver(),
                                Settings.System.SCREEN_BRIGHTNESS, target);
                    } catch (Exception ignored) {
                    }
                    return;
                }
                int steps = Math.max(6, Math.min(12, (int) (rampMs / 32L)));
                long stepSleepMs = Math.max(18L, rampMs / steps);
                int lastWritten = -1;
                for (int i = 1; i <= steps; i++) {
                    if (!active || RAMP_GEN.get() != gen) return;
                    float t = i / (float) steps;
                    float inv = 1f - t;
                    float eased = 1f - inv * inv * inv;
                    int val = (i == steps) ? target : Math.round(startBright + (target - startBright) * eased);
                    val = Math.max(minB, Math.min(maxB, val));
                    if (val != lastWritten) {
                        lastWritten = val;
                        try {
                            Settings.System.putInt(appContext.getContentResolver(),
                                    Settings.System.SCREEN_BRIGHTNESS, val);
                        } catch (Exception ignored) {
                        }
                    }
                    if (i < steps) {
                        try {
                            Thread.sleep(stepSleepMs);
                        } catch (InterruptedException ignored) {
                            return;
                        }
                    }
                }
            }
        });
    }

    private int computeRawTarget(boolean night, boolean presence, double lux) {
        if (night) {
            return presence ? scaledPct(0.11f) : scaledPct(0.02f);
        } else if (presence) {
            return (!Double.isNaN(lux) && lux >= 30.0) ? scaledPct(0.36f) : scaledPct(0.26f);
        } else {
            return scaledPct(0.08f);
        }
    }

    public void updateFromSensors(boolean presenceOn, double lux, boolean isNight) {
        if (!active) return;
        rawPresence = presenceOn;
        if (!Double.isNaN(lux)) latestLux = lux;
        latestNight = isNight;

        if (presenceOn) {
            if (pendingDim) {
                handler.removeCallbacks(dimRunnable);
                pendingDim = false;
            }
            debouncedPresence = true;
            applyComputedBrightness();
        } else {
            if (debouncedPresence) {
                if (!pendingDim) {
                    pendingDim = true;
                    handler.postDelayed(dimRunnable, ABSENCE_DEBOUNCE_MS);
                }
            } else {
                applyComputedBrightness();
            }
        }
    }

    public void refreshTimeOfDay() {
        if (!active) return;
        boolean night = isNightNow();
        if (night != latestNight) {
            latestNight = night;
            applyComputedBrightness();
        }
    }

    private int computeTargetBrightness() {
        int target = computeRawTarget(latestNight, debouncedPresence, latestLux);
        int cap = Math.min(standbyMax(appContext), Math.max(savedAwakeBrightness, scaledPct(0.36f)));
        return Math.max(minAwake(appContext), Math.min(cap, target));
    }

    private void applyComputedBrightness() {
        applySystemBrightness(computeTargetBrightness());
    }

    private void applySystemBrightness(int target) {
        int cap = Math.min(standbyMax(appContext), Math.max(savedAwakeBrightness, scaledPct(0.36f)));
        int clamped = Math.max(minAwake(appContext), Math.min(cap, target));
        if (clamped == lastBrightnessInt) return;
        lastBrightnessInt = clamped;
        writeBrightnessAsync(appContext, clamped);
    }

    public void onExitStandby() {
        onExitStandby(0L);
    }

    public void onExitStandby(long rampMs) {
        active = false;
        pendingDim = false;
        RAMP_GEN.incrementAndGet();
        handler.removeCallbacksAndMessages(null);
        int defAwake = defaultAwake(appContext);
        int awake = prefs.getInt(KEY_AWAKE_BRIGHTNESS, savedAwakeBrightness);
        if (isInvalidAwake(appContext, prefs, awake)) awake = defAwake;
        int startBright = (lastBrightnessInt >= minAwake(appContext))
                ? lastBrightnessInt
                : readCurrentBrightnessOr(scaledPct(0.08f));
        lastBrightnessInt = -1;
        if (rampMs > 0L) {
            rampBrightnessAsync(appContext, startBright, awake, rampMs);
        } else {
            writeBrightnessCoalesced(appContext, awake);
        }
        prefs.edit().putBoolean(KEY_IN_STANDBY, false)
                .putBoolean(KEY_ABSENCE_DIMMED, false)
                .apply();
    }
}
