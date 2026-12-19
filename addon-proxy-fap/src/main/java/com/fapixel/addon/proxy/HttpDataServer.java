package com.fapixel.addon.proxy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.easecation.bridge.core.BridgeLogger;
import com.fapixel.addon.protocol.AddonHttp;
import com.fapixel.addon.protocol.AddonJson;
import com.fapixel.addon.protocol.AddonSnapshot;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * HTTP 数据面：向 MOT addon-runtime 提供 revision/快照，接收注册结果 ack。
 * 使用 JDK 内置 HttpServer，零第三方依赖。
 */
public class HttpDataServer {

    private final BridgeLogger log;
    private final AddonRepository repository;
    private final String host;
    private final int port;
    private final String token;

    private HttpServer server;
    private ExecutorService executor;

    public HttpDataServer(BridgeLogger log, AddonRepository repository,
                          String host, int port, String token) {
        this.log = log;
        this.repository = repository;
        this.host = host;
        this.port = port;
        this.token = token != null ? token : "";
    }

    public void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(host, port), 0);
        executor = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "addon-proxy-http");
            t.setDaemon(true);
            return t;
        });
        server.setExecutor(executor);

        server.createContext(AddonHttp.PATH_REVISION, this::handleRevision);
        server.createContext(AddonHttp.PATH_SNAPSHOT, this::handleSnapshot);
        server.createContext(AddonHttp.PATH_ACK, this::handleAck);
        server.createContext(AddonHttp.PATH_PACKS, this::handlePacks);

        server.start();
        log.info("[AddonProxy] HTTP data plane listening on " + host + ":" + port);
        if (token.isEmpty() && !isLoopbackHost(host)) {
            log.warning("[AddonProxy] HTTP data plane is bound to non-loopback address ("
                    + host + ":" + port + ") with empty http.token. "
                    + "Configure http.token or restrict port access via firewall.");
        }
    }

    static boolean isLoopbackHost(String host) {
        if (host == null || host.isEmpty()) {
            return false;
        }
        String h = host.trim();
        return "127.0.0.1".equals(h) || "localhost".equalsIgnoreCase(h) || "::1".equals(h);
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
        if (executor != null) {
            executor.shutdown();
        }
    }

    private boolean authorized(HttpExchange exchange) {
        if (token.isEmpty()) {
            return true;
        }
        String header = exchange.getRequestHeaders().getFirst(AddonHttp.HEADER_TOKEN);
        return token.equals(header);
    }

    private void handleRevision(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            sendJson(exchange, 403, "{\"error\":\"unauthorized\"}");
            return;
        }
        AddonSnapshot snapshot = repository.snapshot();
        if (snapshot == null) {
            sendJson(exchange, 503, "{\"error\":\"snapshot not ready\"}");
            return;
        }
        AddonHttp.RevisionInfo info = new AddonHttp.RevisionInfo(
                snapshot.schemaVersion(), snapshot.revision());
        sendJson(exchange, 200, AddonJson.toJson(info));
    }

    private void handleSnapshot(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            sendJson(exchange, 403, "{\"error\":\"unauthorized\"}");
            return;
        }
        AddonSnapshot snapshot = repository.snapshot();
        if (snapshot == null) {
            sendJson(exchange, 503, "{\"error\":\"snapshot not ready\"}");
            return;
        }
        sendJson(exchange, 200, AddonJson.toJson(snapshot));
    }

    private void handleAck(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            sendJson(exchange, 403, "{\"error\":\"unauthorized\"}");
            return;
        }
        if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendJson(exchange, 405, "{\"error\":\"method not allowed\"}");
            return;
        }
        byte[] body = exchange.getRequestBody().readAllBytes();
        String json = new String(body, StandardCharsets.UTF_8);
        // 记录各子服注册结果（当前仅日志，未来可扩展状态面板）
        try {
            com.fasterxml.jackson.databind.JsonNode node =
                    new com.fasterxml.jackson.databind.ObjectMapper()
                            .enable(com.fasterxml.jackson.core.JsonParser.Feature.ALLOW_COMMENTS)
                            .readTree(json);
            log.info("[AddonProxy] Ack from server=" + node.path("serverId").asText("?")
                    + ", revision=" + node.path("revision").asText("")
                    + ", success=" + node.path("success").asBoolean(false)
                    + " (blocks=" + node.path("registeredBlocks").asInt(0)
                    + ", items=" + node.path("registeredItems").asInt(0)
                    + ", entities=" + node.path("registeredEntities").asInt(0) + ")");
        } catch (Exception e) {
            log.warning("[AddonProxy] Malformed ack: " + e.getMessage());
        }
        sendJson(exchange, 200, "{\"ok\":true}");
    }

    private void handlePacks(HttpExchange exchange) throws IOException {
        if (!authorized(exchange)) {
            sendJson(exchange, 403, "{\"error\":\"unauthorized\"}");
            return;
        }
        AddonSnapshot snapshot = repository.snapshot();
        if (snapshot == null) {
            sendJson(exchange, 503, "{\"error\":\"snapshot not ready\"}");
            return;
        }
        StringBuilder sb = new StringBuilder("[");
        for (var entry : snapshot.packs()) {
            if (sb.length() > 1) {
                sb.append(',');
            }
            sb.append("{\"packUuid\":\"").append(entry.packUuid())
                    .append("\",\"packName\":\"").append(entry.packName())
                    .append("\",\"packType\":\"").append(entry.packType())
                    .append("\"}");
        }
        sb.append(']');
        sendJson(exchange, 200, sb.toString());
    }

    private void sendJson(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
