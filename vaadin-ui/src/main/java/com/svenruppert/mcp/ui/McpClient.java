package com.svenruppert.mcp.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.Json;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

public final class McpClient implements HasLogger {

    private static final String SESSION_HEADER = "Mcp-Session-Id";
    private static final ObjectMapper MAPPER = Json.mapper();

    private final HttpClient http;
    private final URI endpoint;
    private final AtomicReference<String> sessionId = new AtomicReference<>();
    private final AtomicReference<JsonNode> cachedTools = new AtomicReference<>();

    public McpClient(String baseUrl) {
        this.endpoint = URI.create(baseUrl + "/mcp");
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .build();
    }

    public JsonNode listTools() {
        JsonNode cached = cachedTools.get();
        if (cached != null) return cached;
        synchronized (this) {
            if (cachedTools.get() != null) return cachedTools.get();
            initialize();
            sendNotification("notifications/initialized");
            JsonNode result = sendRequest("tools/list", MAPPER.createObjectNode());
            JsonNode tools = result.path("tools");
            cachedTools.set(tools);
            return tools;
        }
    }

    public JsonNode callTool(String name, JsonNode arguments) {
        ObjectNode params = MAPPER.createObjectNode();
        params.put("name", name);
        params.set("arguments", arguments);
        return sendRequest("tools/call", params);
    }

    public String currentSessionId() {
        return sessionId.get();
    }

    /**
     * Lightweight reachability check used by the UI status badge. Any HTTP
     * response from the server counts as reachable; only socket-level errors
     * (connection refused, timeout, DNS failure) report unreachable.
     */
    public boolean ping() {
        ObjectNode envelope = MAPPER.createObjectNode();
        envelope.put("jsonrpc", "2.0");
        envelope.put("id", "ping-" + UUID.randomUUID());
        envelope.put("method", "ping");
        envelope.set("params", MAPPER.createObjectNode());
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(2))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(envelope),
                            StandardCharsets.UTF_8));
            String session = sessionId.get();
            if (session != null) builder.header(SESSION_HEADER, session);
            HttpResponse<Void> response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.discarding());
            // Any HTTP response means the server process is up; reset cached
            // session/tools if the server rejects our state so the next real
            // request re-handshakes.
            if (!HttpStatuses.isSuccessful(response.statusCode())) {
                cachedTools.set(null);
                sessionId.set(null);
            }
            return true;
        } catch (Exception e) {
            cachedTools.set(null);
            sessionId.set(null);
            return false;
        }
    }

    // ----------------------------------------------------------------------

    private void initialize() {
        ObjectNode params = MAPPER.createObjectNode();
        params.put("protocolVersion", "2025-06-18");
        params.set("capabilities", MAPPER.createObjectNode());
        ObjectNode clientInfo = MAPPER.createObjectNode();
        clientInfo.put("name", "recipe-assistant-ui");
        clientInfo.put("version", "1.0.0");
        params.set("clientInfo", clientInfo);
        sendRequest("initialize", params);
    }

    private JsonNode sendRequest(String method, JsonNode params) {
        ObjectNode envelope = MAPPER.createObjectNode();
        envelope.put("jsonrpc", "2.0");
        envelope.put("id", UUID.randomUUID().toString());
        envelope.put("method", method);
        envelope.set("params", params);
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(envelope),
                            StandardCharsets.UTF_8));
            String session = sessionId.get();
            if (session != null) builder.header(SESSION_HEADER, session);
            HttpResponse<String> response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String returnedSession = response.headers().firstValue(SESSION_HEADER).orElse(null);
            if (returnedSession != null) sessionId.set(returnedSession);
            if (!HttpStatuses.isSuccessful(response.statusCode())) {
                throw new RuntimeException("MCP HTTP " + response.statusCode() + ": " + response.body());
            }
            JsonNode body = MAPPER.readTree(response.body());
            if (body.has("error")) {
                JsonNode err = body.get("error");
                throw new RuntimeException("MCP error " + err.path("code").asInt()
                        + ": " + err.path("message").asText());
            }
            return body.path("result");
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception e) {
            throw new RuntimeException("MCP request failed: " + method, e);
        }
    }

    private void sendNotification(String method) {
        ObjectNode envelope = MAPPER.createObjectNode();
        envelope.put("jsonrpc", "2.0");
        envelope.put("method", method);
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(5))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(envelope),
                            StandardCharsets.UTF_8));
            String session = sessionId.get();
            if (session != null) builder.header(SESSION_HEADER, session);
            HttpResponse<Void> response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.discarding());
            if (!HttpStatuses.isSuccessful(response.statusCode())) {
                logger().warn("MCP notification {} returned HTTP {}", method, response.statusCode());
            }
        } catch (Exception e) {
            logger().warn("MCP notification {} failed: {}", method, e.getMessage());
        }
    }
}
