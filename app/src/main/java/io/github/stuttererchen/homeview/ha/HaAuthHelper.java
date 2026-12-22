package io.github.stuttererchen.homeview.ha;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import io.github.stuttererchen.homeview.KioskConfig;

/**
 * Home Assistant authentication helper.
 * Primary flow: Long-Lived Access Token stored in KioskConfig (configured via UI or ADB).
 * Optional flow: interactive username/password login helper to mint a token without leaving credentials stored.
 */
public final class HaAuthHelper {
    private final Context appCtx;

    public HaAuthHelper(Context ctx) {
        this.appCtx = ctx.getApplicationContext();
        KioskConfig.init(this.appCtx);
    }

    public String getSavedLongLivedToken() {
        String tok = KioskConfig.getHaToken(appCtx);
        return (tok != null && !tok.isEmpty()) ? tok : null;
    }

    public void saveLongLivedToken(String token) {
        if (token != null && !token.trim().isEmpty()) {
            KioskConfig.saveHaToken(appCtx, token.trim());
        }
    }

    public void clearSavedToken() {
        KioskConfig.clearToken(appCtx);
    }

    /**
     * Tests connectivity + token validity against /api/ (returns HA message or throws).
     */
    public String testConnection(String haUrl, String token) throws Exception {
        String base = KioskConfig.normalizeUrl(haUrl);
        if (base.isEmpty()) throw new IllegalArgumentException("请输入 Home Assistant 地址");
        if (token == null || token.trim().isEmpty()) throw new IllegalArgumentException("请输入长期访问令牌 (Token)");

        URL url = new URL(base + "/api/");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(8000);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("Authorization", "Bearer " + token.trim());
        conn.setRequestProperty("Content-Type", "application/json");
        int code = conn.getResponseCode();
        String body = readResponse(conn, code);
        conn.disconnect();
        if (code == 401) {
            throw new IllegalStateException("Token 无效或已过期 (HTTP 401)");
        }
        if (code < 200 || code >= 300) {
            throw new IllegalStateException("连接失败 (HTTP " + code + ")");
        }
        return body;
    }

    /**
     * Optional interactive login flow (user-supplied credentials, never persisted) to mint a short token.
     */
    public String loginForShortToken(String haUrl, String username, String password) throws Exception {
        String base = KioskConfig.normalizeUrl(haUrl);
        String clientId = base + "/";
        String redirectUri = base + "/?auth_callback=1";

        JSONObject req1 = new JSONObject();
        req1.put("client_id", clientId);
        JSONArray handler = new JSONArray();
        handler.put("homeassistant");
        handler.put(JSONObject.NULL);
        req1.put("handler", handler);
        req1.put("redirect_uri", redirectUri);

        JSONObject step1 = post(base + "/auth/login_flow", req1.toString(), "application/json");
        String flowId = step1.getString("flow_id");

        JSONObject req2 = new JSONObject();
        req2.put("client_id", clientId);
        req2.put("username", username);
        req2.put("password", password);

        JSONObject step2 = post(base + "/auth/login_flow/" + flowId, req2.toString(), "application/json");
        if (!"create_entry".equals(step2.optString("type"))) {
            throw new IllegalStateException("登录失败，请检查账号密码");
        }
        String code = step2.getString("result");

        String form = "grant_type=authorization_code"
                + "&code=" + URLEncoder.encode(code, "UTF-8")
                + "&client_id=" + URLEncoder.encode(clientId, "UTF-8");
        JSONObject tok = post(base + "/auth/token", form, "application/x-www-form-urlencoded");
        return tok.getString("access_token");
    }

    private JSONObject post(String fullUrl, String body, String contentType) throws Exception {
        URL url = new URL(fullUrl);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(10000);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", contentType);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bytes);
        }
        int code = conn.getResponseCode();
        String resp = readResponse(conn, code);
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new IllegalStateException("HTTP " + code + ": " + resp);
        }
        return new JSONObject(resp);
    }

    private static String readResponse(HttpURLConnection conn, int code) throws Exception {
        InputStream is = (code >= 200 && code < 400) ? conn.getInputStream() : conn.getErrorStream();
        StringBuilder sb = new StringBuilder();
        if (is != null) {
            try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    sb.append(line);
                }
            }
        }
        return sb.toString();
    }
}
