package io.github.stuttererchen.homeview.ha;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

import io.github.stuttererchen.homeview.KioskConfig;

/**
 * Lightweight zero-dependency RFC6455 WebSocket client (ws:// and wss://) for Home Assistant.
 * Handles Long-Lived Access Token auth, state subscriptions, dynamic Lovelace config sync
 * (supporting both custom dashboard url_path and default dashboard), ping keepalive, and reconnect.
 */
public final class HaWebSocketClient {
    private static final String TAG = "HomeViewHaWS";

    public interface ConfigCallback {
        void onDashboardConfigReceived(JSONObject config);
        void onDashboardConfigUnavailable();
    }

    public interface ServiceResultCallback {
        void onResult(boolean success, String errorMessage);
    }

    private final Context appContext;
    private final HaAuthHelper authHelper;
    private final StateStore stateStore;
    private volatile ConfigCallback configCallback;
    private final SecureRandom random = new SecureRandom();
    private final AtomicInteger msgIdGen = new AtomicInteger(1);
    private final Object writeLock = new Object();
    private final ExecutorService sendPool = Executors.newSingleThreadExecutor();
    private final ConcurrentHashMap<Integer, ServiceResultCallback> pendingServiceCallbacks =
            new ConcurrentHashMap<>();

    private volatile boolean running = false;
    private volatile Socket socket;
    private volatile OutputStream outStream;
    private volatile boolean authed = false;
    private Thread ioThread;
    private Thread pingThread;

    private int idGetStates = -1;
    private int idGetConfig = -1;

    public HaWebSocketClient(Context ctx, StateStore stateStore, ConfigCallback configCallback) {
        this.appContext = ctx.getApplicationContext();
        this.authHelper = new HaAuthHelper(this.appContext);
        this.stateStore = stateStore;
        this.configCallback = configCallback;
    }

    public void setConfigCallback(ConfigCallback cb) {
        this.configCallback = cb;
    }

    public boolean isConnected() {
        return authed;
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        ioThread = new Thread(new Runnable() {
            @Override
            public void run() {
                connectionLoop();
            }
        }, "ha-ws-io");
        ioThread.start();

        pingThread = new Thread(new Runnable() {
            @Override
            public void run() {
                pingLoop();
            }
        }, "ha-ws-ping");
        pingThread.start();
    }

    public synchronized void stop() {
        running = false;
        closeSocketQuietly();
    }

    public void forceReconnect() {
        sendPool.execute(new Runnable() {
            @Override
            public void run() {
                closeSocketQuietly();
            }
        });
    }

    public void requestDashboardConfig() {
        if (!authed) return;
        final int id = msgIdGen.getAndIncrement();
        idGetConfig = id;
        sendAsync(buildLovelaceConfigRequest(id));
    }

    private JSONObject buildLovelaceConfigRequest(int id) {
        String path = KioskConfig.getDashboardPath(appContext);
        if (path != null && !path.isEmpty()) {
            return makeObj("id", id, "type", "lovelace/config", "url_path", path);
        }
        return makeObj("id", id, "type", "lovelace/config");
    }

    public void callService(final String domain, final String service, final JSONObject serviceData, final JSONObject target) {
        callService(domain, service, serviceData, target, null);
    }

    public void callService(final String domain, final String service, final JSONObject serviceData,
                            final JSONObject target, final ServiceResultCallback callback) {
        if (domain == null || service == null) {
            if (callback != null) {
                callback.onResult(false, "无效服务参数");
            }
            return;
        }
        sendPool.execute(new Runnable() {
            @Override
            public void run() {
                if (!authed) {
                    if (callback != null) {
                        callback.onResult(false, "Home Assistant 未连接");
                    }
                    return;
                }
                int id = msgIdGen.getAndIncrement();
                if (callback != null) {
                    pendingServiceCallbacks.put(id, callback);
                }
                try {
                    JSONObject msg = new JSONObject();
                    msg.put("id", id);
                    msg.put("type", "call_service");
                    msg.put("domain", domain);
                    msg.put("service", service);
                    if (serviceData != null) {
                        msg.put("service_data", serviceData);
                    }
                    if (target != null) {
                        msg.put("target", target);
                    }
                    sendTextNow(msg.toString());
                } catch (Exception e) {
                    Log.w(TAG, "callService error: " + e.getMessage());
                    ServiceResultCallback removed = pendingServiceCallbacks.remove(id);
                    if (removed != null) {
                        removed.onResult(false, e.getMessage());
                    }
                }
            }
        });
    }

    public void callEntityService(String domain, String service, String entityId, JSONObject extraData) {
        callEntityService(domain, service, entityId, extraData, null);
    }

    public void callEntityService(String domain, String service, String entityId, JSONObject extraData,
                                  ServiceResultCallback callback) {
        try {
            JSONObject data = extraData != null ? new JSONObject(extraData.toString()) : new JSONObject();
            if (entityId != null && !entityId.isEmpty()) {
                data.put("entity_id", entityId);
            }
            callService(domain, service, data, null, callback);
        } catch (Exception e) {
            Log.w(TAG, "callEntityService error: " + e.getMessage());
            if (callback != null) {
                callback.onResult(false, e.getMessage());
            }
        }
    }

    public void toggleEntity(String entityId) {
        if (entityId == null || entityId.isEmpty()) return;
        int dot = entityId.indexOf('.');
        String domain = dot > 0 ? entityId.substring(0, dot) : "homeassistant";
        if ("button".equals(domain)) {
            callEntityService("button", "press", entityId, null);
        } else if ("scene".equals(domain) || "script".equals(domain)) {
            callEntityService(domain, "turn_on", entityId, null);
        } else {
            callEntityService("homeassistant", "toggle", entityId, null);
        }
    }

    private void connectionLoop() {
        long backoffMs = 1000L;
        while (running) {
            KioskConfig.ParsedEndpoint ep = KioskConfig.parseEndpoint(appContext);
            String token = authHelper.getSavedLongLivedToken();
            if (ep == null || token == null) {
                stateStore.setConnectionState(false, "未配置 Home Assistant");
                try {
                    Thread.sleep(1500L);
                } catch (InterruptedException ignored) {
                    break;
                }
                continue;
            }

            try {
                stateStore.setConnectionState(false, "正在连接 Home Assistant...");

                Socket s = openSocket(ep);
                socket = s;
                InputStream in = new BufferedInputStream(s.getInputStream(), 65536);
                outStream = s.getOutputStream();

                performHandshake(ep, in, outStream);

                backoffMs = 1000L;

                while (running) {
                    String text = readTextMessage(in);
                    if (text == null) break;
                    JSONObject msg = new JSONObject(text);
                    String type = msg.optString("type", "");
                    if ("auth_required".equals(type)) {
                        JSONObject auth = new JSONObject();
                        auth.put("type", "auth");
                        auth.put("access_token", token);
                        sendTextNow(auth.toString());
                    } else if ("auth_invalid".equals(type)) {
                        Log.w(TAG, "HA auth_invalid");
                        stateStore.setConnectionState(false, "Token 无效，请在控制中心重新配置");
                        backoffMs = 8000L;
                        break;
                    } else if ("auth_ok".equals(type)) {
                        authed = true;
                        stateStore.setConnectionState(true, "已连接 HA " + msg.optString("ha_version", ""));

                        int sid = msgIdGen.getAndIncrement();
                        idGetStates = sid;
                        sendTextNow(makeObj("id", sid, "type", "get_states").toString());

                        int subId = msgIdGen.getAndIncrement();
                        sendTextNow(makeObj("id", subId, "type", "subscribe_events", "event_type", "state_changed").toString());

                        int cid = msgIdGen.getAndIncrement();
                        idGetConfig = cid;
                        sendTextNow(buildLovelaceConfigRequest(cid).toString());
                    } else if ("event".equals(type)) {
                        JSONObject ev = msg.optJSONObject("event");
                        if (ev != null) {
                            JSONObject data = ev.optJSONObject("data");
                            if (data != null) {
                                EntityState st = EntityState.fromJson(data.optJSONObject("new_state"));
                                if (st != null) {
                                    stateStore.updateOne(st);
                                }
                            }
                        }
                    } else if ("result".equals(type)) {
                        int rid = msg.optInt("id", -1);
                        boolean ok = msg.optBoolean("success", false);
                        ServiceResultCallback scb = pendingServiceCallbacks.remove(rid);
                        if (scb != null) {
                            String errMsg = null;
                            if (!ok) {
                                JSONObject errObj = msg.optJSONObject("error");
                                errMsg = errObj != null ? errObj.optString("message", "服务执行失败") : "服务执行失败";
                            }
                            try {
                                scb.onResult(ok, errMsg);
                            } catch (Exception cbErr) {
                                Log.w(TAG, "service callback error: " + cbErr.getMessage());
                            }
                        }
                        if (ok && rid == idGetStates) {
                            JSONArray arr = msg.optJSONArray("result");
                            if (arr != null) {
                                List<EntityState> list = new ArrayList<>(arr.length());
                                for (int i = 0; i < arr.length(); i++) {
                                    EntityState st = EntityState.fromJson(arr.optJSONObject(i));
                                    if (st != null) list.add(st);
                                }
                                stateStore.replaceAll(list);
                            }
                        } else if (rid == idGetConfig) {
                            ConfigCallback cb = this.configCallback;
                            if (cb != null) {
                                JSONObject cfg = ok ? msg.optJSONObject("result") : null;
                                if (cfg != null && cfg.has("views") && cfg.optJSONArray("views") != null
                                        && cfg.optJSONArray("views").length() > 0) {
                                    cb.onDashboardConfigReceived(cfg);
                                } else {
                                    cb.onDashboardConfigUnavailable();
                                }
                            }
                        }
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "WS disconnected: " + e.getMessage());
            } finally {
                authed = false;
                closeSocketQuietly();
                if (!pendingServiceCallbacks.isEmpty()) {
                    List<Integer> keys = new ArrayList<>(pendingServiceCallbacks.keySet());
                    for (Integer k : keys) {
                        ServiceResultCallback scb = pendingServiceCallbacks.remove(k);
                        if (scb != null) {
                            try {
                                scb.onResult(false, "Home Assistant 连接已断开");
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
                if (KioskConfig.isConfigured(appContext)) {
                    stateStore.setConnectionState(false, "已断开，正在重连...");
                } else {
                    stateStore.setConnectionState(false, "未配置 Home Assistant");
                }
            }

            if (!running) break;
            try {
                Thread.sleep(backoffMs);
            } catch (InterruptedException ignored) {
                break;
            }
            backoffMs = Math.min(8000L, backoffMs * 2L);
        }
    }

    private Socket openSocket(KioskConfig.ParsedEndpoint ep) throws IOException {
        if (ep.tls) {
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket ssl = (SSLSocket) factory.createSocket();
            ssl.setTcpNoDelay(true);
            ssl.setSoTimeout(45000);
            ssl.connect(new InetSocketAddress(ep.host, ep.port), 6000);
            ssl.startHandshake();
            return ssl;
        }
        Socket s = new Socket();
        s.setTcpNoDelay(true);
        s.setSoTimeout(45000);
        s.connect(new InetSocketAddress(ep.host, ep.port), 6000);
        return s;
    }

    private void pingLoop() {
        while (running) {
            try {
                Thread.sleep(25000L);
                if (authed) {
                    sendTextNow(makeObj("id", msgIdGen.getAndIncrement(), "type", "ping").toString());
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void performHandshake(KioskConfig.ParsedEndpoint ep, InputStream in, OutputStream out) throws IOException {
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String wsKey = Base64.encodeToString(nonce, Base64.NO_WRAP);
        String req = "GET " + ep.wsPath() + " HTTP/1.1\r\n"
                + "Host: " + ep.hostHeader() + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + wsKey + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n\r\n";
        out.write(req.getBytes(StandardCharsets.US_ASCII));
        out.flush();

        int state = 0;
        ByteArrayOutputStream hdr = new ByteArrayOutputStream(256);
        while (state < 4) {
            int b = in.read();
            if (b < 0) throw new EOFException("WS handshake EOF");
            hdr.write(b);
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = (b == '\r') ? 1 : 0;
        }
        String hdrStr = hdr.toString("US-ASCII");
        if (!hdrStr.contains(" 101 ")) {
            throw new IOException("WS handshake rejected: " + hdrStr.split("\r\n")[0]);
        }
    }

    private String readTextMessage(InputStream in) throws IOException {
        ByteArrayOutputStream assembled = null;
        while (true) {
            int b0 = in.read();
            if (b0 < 0) return null;
            int b1 = in.read();
            if (b1 < 0) return null;

            boolean fin = (b0 & 0x80) != 0;
            int opcode = b0 & 0x0F;
            boolean masked = (b1 & 0x80) != 0;
            long len = b1 & 0x7F;
            if (len == 126) {
                int h = readByteOrThrow(in);
                int l = readByteOrThrow(in);
                len = ((h & 0xFF) << 8) | (l & 0xFF);
            } else if (len == 127) {
                len = 0;
                for (int i = 0; i < 8; i++) {
                    len = (len << 8) | (readByteOrThrow(in) & 0xFFL);
                }
            }
            byte[] mask = null;
            if (masked) {
                mask = new byte[4];
                readFully(in, mask, 4);
            }
            if (len > 16 * 1024 * 1024) {
                throw new IOException("Frame too large: " + len);
            }
            byte[] payload = new byte[(int) len];
            if (len > 0) {
                readFully(in, payload, (int) len);
                if (masked) {
                    for (int i = 0; i < payload.length; i++) {
                        payload[i] ^= mask[i & 3];
                    }
                }
            }

            if (opcode == 0x8) {
                return null;
            } else if (opcode == 0x9) {
                sendFrameNow(0xA, payload);
                continue;
            } else if (opcode == 0xA) {
                continue;
            } else if (opcode == 0x1 || opcode == 0x0) {
                if (fin && assembled == null) {
                    return new String(payload, StandardCharsets.UTF_8);
                }
                if (assembled == null) assembled = new ByteArrayOutputStream(payload.length * 2);
                assembled.write(payload);
                if (fin) {
                    return new String(assembled.toByteArray(), StandardCharsets.UTF_8);
                }
            }
        }
    }

    private static int readByteOrThrow(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException("WS EOF");
        return b;
    }

    private static void readFully(InputStream in, byte[] buf, int len) throws IOException {
        int off = 0;
        while (off < len) {
            int r = in.read(buf, off, len - off);
            if (r < 0) throw new EOFException("WS EOF");
            off += r;
        }
    }

    private void sendAsync(final JSONObject obj) {
        sendPool.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    sendTextNow(obj.toString());
                } catch (Exception ignored) {
                }
            }
        });
    }

    private void sendTextNow(String text) throws IOException {
        sendFrameNow(0x1, text.getBytes(StandardCharsets.UTF_8));
    }

    private void sendFrameNow(int opcode, byte[] payload) throws IOException {
        OutputStream out = outStream;
        if (out == null) throw new IOException("No WS stream");
        byte[] mask = new byte[4];
        random.nextBytes(mask);
        int len = payload.length;
        ByteArrayOutputStream frame = new ByteArrayOutputStream(len + 14);
        frame.write(0x80 | opcode);
        if (len < 126) {
            frame.write(0x80 | len);
        } else if (len < 65536) {
            frame.write(0x80 | 126);
            frame.write((len >> 8) & 0xFF);
            frame.write(len & 0xFF);
        } else {
            frame.write(0x80 | 127);
            for (int i = 7; i >= 0; i--) {
                frame.write((int) ((len >>> (8 * i)) & 0xFF));
            }
        }
        frame.write(mask);
        byte[] masked = new byte[len];
        for (int i = 0; i < len; i++) {
            masked[i] = (byte) (payload[i] ^ mask[i & 3]);
        }
        frame.write(masked);
        synchronized (writeLock) {
            out.write(frame.toByteArray());
            out.flush();
        }
    }

    private void closeSocketQuietly() {
        Socket s = socket;
        socket = null;
        outStream = null;
        if (s != null) {
            try {
                s.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static JSONObject makeObj(Object... kv) {
        JSONObject obj = new JSONObject();
        try {
            for (int i = 0; i + 1 < kv.length; i += 2) {
                obj.put(String.valueOf(kv[i]), kv[i + 1]);
            }
        } catch (Exception ignored) {
        }
        return obj;
    }
}
