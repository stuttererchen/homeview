package io.github.stuttererchen.homeview;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.widget.Toast;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.stuttererchen.homeview.audio.PanelChimePlayer;
import io.github.stuttererchen.homeview.ha.EntityState;
import io.github.stuttererchen.homeview.ha.HaWebSocketClient;
import io.github.stuttererchen.homeview.ha.KioskRuntime;
import io.github.stuttererchen.homeview.ha.StateStore;

/**
 * Generic, profile-driven physical panel button controller.
 * Listens for vendor broadcast actions configured in PanelProfile.physicalKeys
 * (e.g., Judian M10's judian.intent.action.key1/2/3 or any wall panel / intercom hardware button)
 * and executes the mapped Home Assistant entity toggle or service call with AudioTrack chime feedback.
 */
public final class PhysicalKeyController {
    private static final String TAG = "HomeViewPhysKey";

    public static final String ACTION_TEST_CHIME = "io.github.stuttererchen.homeview.ACTION_TEST_CHIME";

    private static final long DEBOUNCE_MS = 400L;
    private static final long RESULT_TIMEOUT_MS = 4000L;

    private final Context appContext;
    private final StateStore stateStore;
    private final HaWebSocketClient wsClient;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, Long> lastHandledMs = new HashMap<>();
    private boolean registered = false;

    private final BroadcastReceiver keyReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            String action = intent.getAction();
            if (action == null) return;

            if (ACTION_TEST_CHIME.equals(action)) {
                String kind = intent.getStringExtra("kind");
                if ("off".equals(kind)) {
                    PanelChimePlayer.playOff();
                } else if ("error".equals(kind)) {
                    PanelChimePlayer.playError();
                } else {
                    PanelChimePlayer.playOn();
                }
                return;
            }

            // Ignore key-down event when vendor sends both down=true and down=false
            if (intent.hasExtra("down") && intent.getBooleanExtra("down", false)) {
                return;
            }

            long now = SystemClock.uptimeMillis();
            Long prev = lastHandledMs.get(action);
            if (prev != null && (now - prev) < DEBOUNCE_MS) {
                return;
            }
            lastHandledMs.put(action, now);

            PanelProfile.PhysicalKeyBinding binding = PanelProfile.get(appContext).physicalKeys.get(action);
            if (binding != null) {
                handleBinding(binding);
            }
        }
    };

    public PhysicalKeyController(Context appContext, StateStore stateStore, HaWebSocketClient wsClient) {
        this.appContext = appContext.getApplicationContext();
        this.stateStore = stateStore;
        this.wsClient = wsClient;
    }

    public synchronized void start() {
        if (registered) return;
        registerForCurrentProfile();
    }

    public synchronized void reloadBindings() {
        if (registered) {
            try {
                appContext.unregisterReceiver(keyReceiver);
            } catch (Exception ignored) {
            }
            registered = false;
        }
        registerForCurrentProfile();
    }

    private void registerForCurrentProfile() {
        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_TEST_CHIME);
        Map<String, PanelProfile.PhysicalKeyBinding> bindings = PanelProfile.get(appContext).physicalKeys;
        for (String action : bindings.keySet()) {
            filter.addAction(action);
        }
        filter.setPriority(IntentFilter.SYSTEM_HIGH_PRIORITY);
        appContext.registerReceiver(keyReceiver, filter);
        registered = true;
        Log.i(TAG, "Registered physical key actions: " + bindings.size());
    }

    private void handleBinding(final PanelProfile.PhysicalKeyBinding binding) {
        try {
            KioskRuntime.get(appContext).onUserInteraction();
        } catch (Exception ignored) {
        }

        if (!wsClient.isConnected()) {
            PanelChimePlayer.playError();
            Toast.makeText(appContext, "Home Assistant 未连接", Toast.LENGTH_SHORT).show();
            return;
        }

        EntityState cur = !binding.entityId.isEmpty() ? stateStore.get(binding.entityId) : null;
        final boolean willTurnOn = (cur == null) || !cur.isOn();
        final String displayLabel = !binding.label.isEmpty()
                ? binding.label
                : (cur != null && !cur.friendlyName().isEmpty() ? cur.friendlyName() : binding.entityId);

        final AtomicBoolean settled = new AtomicBoolean(false);
        final Runnable[] timeoutHolder = new Runnable[1];

        final HaWebSocketClient.ServiceResultCallback finishCb = new HaWebSocketClient.ServiceResultCallback() {
            @Override
            public void onResult(final boolean success, final String errorMessage) {
                if (!settled.compareAndSet(false, true)) return;
                Runnable timeoutTask = timeoutHolder[0];
                if (timeoutTask != null) mainHandler.removeCallbacks(timeoutTask);

                if (success) {
                    if (willTurnOn) PanelChimePlayer.playOn();
                    else PanelChimePlayer.playOff();
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(appContext, "已执行 " + displayLabel, Toast.LENGTH_SHORT).show();
                        }
                    });
                } else {
                    PanelChimePlayer.playError();
                    final String msg = "执行失败：" + (errorMessage != null && !errorMessage.isEmpty() ? errorMessage : "请检查网络");
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(appContext, msg, Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        };

        Runnable timeoutTask = new Runnable() {
            @Override
            public void run() {
                finishCb.onResult(false, "响应超时");
            }
        };
        timeoutHolder[0] = timeoutTask;
        mainHandler.postDelayed(timeoutTask, RESULT_TIMEOUT_MS);

        if (!binding.domain.isEmpty() && !binding.service.isEmpty()) {
            wsClient.callEntityService(binding.domain, binding.service, binding.entityId, null, finishCb);
        } else if (!binding.entityId.isEmpty()) {
            int dot = binding.entityId.indexOf('.');
            String domain = dot > 0 ? binding.entityId.substring(0, dot) : "homeassistant";
            if ("scene".equals(domain) || "script".equals(domain)) {
                wsClient.callEntityService(domain, "turn_on", binding.entityId, null, finishCb);
            } else if ("button".equals(domain)) {
                wsClient.callEntityService("button", "press", binding.entityId, null, finishCb);
            } else {
                wsClient.callEntityService("homeassistant", "toggle", binding.entityId, null, finishCb);
            }
        }
    }
}
