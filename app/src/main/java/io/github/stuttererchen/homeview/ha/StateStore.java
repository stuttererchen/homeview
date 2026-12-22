package io.github.stuttererchen.homeview.ha;

import android.os.Handler;
import android.os.Looper;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class StateStore {
    public interface EntityListener {
        void onEntityChanged(String entityId, EntityState state);
    }

    public interface ConnectionListener {
        void onConnectionChanged(boolean connected, String statusText);
    }

    public interface GlobalListener {
        void onStatesReplaced();
        void onStateUpdated(String entityId, EntityState state);
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ConcurrentHashMap<String, EntityState> states = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<EntityListener>> listeners = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<ConnectionListener> connListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<GlobalListener> globalListeners = new CopyOnWriteArrayList<>();

    private volatile boolean connected = false;
    private volatile String statusText = "连接中...";

    public EntityState get(String entityId) {
        if (entityId == null || entityId.isEmpty()) return null;
        return states.get(entityId);
    }

    public int size() {
        return states.size();
    }

    public java.util.Collection<EntityState> allStates() {
        return states.values();
    }

    public boolean isConnected() {
        return connected;
    }

    public String getStatusText() {
        return statusText;
    }

    public void subscribe(String entityId, EntityListener listener) {
        if (entityId == null || entityId.isEmpty() || listener == null) return;
        CopyOnWriteArrayList<EntityListener> list = listeners.get(entityId);
        if (list == null) {
            CopyOnWriteArrayList<EntityListener> fresh = new CopyOnWriteArrayList<>();
            CopyOnWriteArrayList<EntityListener> existing = listeners.putIfAbsent(entityId, fresh);
            list = existing != null ? existing : fresh;
        }
        list.addIfAbsent(listener);
        EntityState current = states.get(entityId);
        if (current != null) {
            listener.onEntityChanged(entityId, current);
        }
    }

    public void clearEntityListeners() {
        listeners.clear();
    }

    public void unsubscribe(EntityListener listener) {
        if (listener == null) return;
        for (CopyOnWriteArrayList<EntityListener> list : listeners.values()) {
            list.remove(listener);
        }
    }

    public void addConnectionListener(ConnectionListener listener) {
        if (listener == null) return;
        connListeners.addIfAbsent(listener);
        listener.onConnectionChanged(connected, statusText);
    }

    public void removeConnectionListener(ConnectionListener listener) {
        if (listener != null) connListeners.remove(listener);
    }

    public void addGlobalListener(GlobalListener listener) {
        if (listener != null) {
            globalListeners.addIfAbsent(listener);
        }
    }

    public void removeGlobalListener(GlobalListener listener) {
        if (listener != null) {
            globalListeners.remove(listener);
        }
    }

    public void setConnectionState(final boolean isConn, final String text) {
        this.connected = isConn;
        this.statusText = text;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (ConnectionListener l : connListeners) {
                    l.onConnectionChanged(isConn, text);
                }
            }
        });
    }

    public void replaceAll(final List<EntityState> allStates) {
        for (EntityState st : allStates) {
            states.put(st.entityId, st);
        }
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (Map.Entry<String, CopyOnWriteArrayList<EntityListener>> entry : listeners.entrySet()) {
                    EntityState st = states.get(entry.getKey());
                    if (st == null) continue;
                    for (EntityListener l : entry.getValue()) {
                        l.onEntityChanged(entry.getKey(), st);
                    }
                }
                for (GlobalListener gl : globalListeners) {
                    gl.onStatesReplaced();
                }
            }
        });
    }

    public void updateOne(final EntityState st) {
        if (st == null) return;
        states.put(st.entityId, st);
        final CopyOnWriteArrayList<EntityListener> list = listeners.get(st.entityId);
        final boolean hasEntityListeners = (list != null && !list.isEmpty());
        final boolean hasGlobalListeners = !globalListeners.isEmpty();
        if (!hasEntityListeners && !hasGlobalListeners) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                if (list != null) {
                    for (EntityListener l : list) {
                        l.onEntityChanged(st.entityId, st);
                    }
                }
                for (GlobalListener gl : globalListeners) {
                    gl.onStateUpdated(st.entityId, st);
                }
            }
        });
    }
}
