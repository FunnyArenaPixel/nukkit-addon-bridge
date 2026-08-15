package com.fapixel.addon.runtime;

import net.easecation.bridge.core.BridgeLogger;
import net.easecation.bridge.protocol.AddonAck;
import net.easecation.bridge.protocol.AddonHttp;
import net.easecation.bridge.protocol.AddonJson;
import net.easecation.bridge.protocol.AddonSnapshot;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/**
 * HTTP 数据面客户端：从 WDPE addon-proxy 拉取 revision/快照，上报注册结果。
 */
public class AddonSnapshotClient {

    private final BridgeLogger log;
    private final String baseUrl;
    private final String token;
    private volatile String lastError = "";

    public AddonSnapshotClient(BridgeLogger log, String baseUrl, String token) {
        this.log = log;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.token = token;
    }

    /** 最近一次请求失败的原因（用于启动诊断）。 */
    public String lastError() {
        return lastError;
    }

    /** 拉取当前 revision（轻量）。失败返回 null。 */
    public AddonHttp.RevisionInfo fetchRevision() {
        try {
            String json = get(AddonHttp.PATH_REVISION);
            return json != null ? AddonJson.readRevision(json) : null;
        } catch (Throwable e) {
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            log.debug("Failed to fetch revision from " + baseUrl + ": " + lastError);
            return null;
        }
    }

    /** 拉取完整快照。失败返回 null。 */
    public AddonSnapshot fetchSnapshot() {
        try {
            String json = get(AddonHttp.PATH_SNAPSHOT);
            if (json == null) {
                return null;
            }
            return AddonJson.readSnapshot(json, message -> log.warning("[AddonRuntime] " + message));
        } catch (Throwable e) {
            lastError = e.getClass().getSimpleName() + ": " + e.getMessage();
            log.debug("Failed to fetch snapshot from " + baseUrl + ": " + lastError);
            return null;
        }
    }

    /** 上报注册结果。返回是否送达。 */
    public boolean postAck(AddonAck ack) {
        try {
            String body = AddonJson.toJson(ack);
            HttpURLConnection conn = open(AddonHttp.PATH_ACK);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            conn.disconnect();
            return code >= 200 && code < 300;
        } catch (Exception e) {
            log.debug("Failed to post ack to " + baseUrl + ": " + e.getMessage());
            return false;
        }
    }

    private String get(String path) throws IOException {
        HttpURLConnection conn = open(path);
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(15000);
        int code = conn.getResponseCode();
        if (code != 200) {
            conn.disconnect();
            log.debug("GET " + path + " returned HTTP " + code);
            return null;
        }
        try (InputStream is = conn.getInputStream()) {
            byte[] bytes = is.readAllBytes();
            return new String(bytes, StandardCharsets.UTF_8);
        } finally {
            conn.disconnect();
        }
    }

    private HttpURLConnection open(String path) throws IOException {
        // 强制直连：避免系统/JVM 代理（http.proxyHost 等）劫持 127.0.0.1 请求导致超时
        HttpURLConnection conn = (HttpURLConnection) URI.create(baseUrl + path).toURL()
                .openConnection(Proxy.NO_PROXY);
        conn.setConnectTimeout(3000);
        conn.setReadTimeout(10000);
        if (token != null && !token.isEmpty()) {
            conn.setRequestProperty(AddonHttp.HEADER_TOKEN, token);
        }
        return conn;
    }
}
