package com.svenruppert.mcp.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.NullNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.dependencies.core.net.HttpStatus;
import com.svenruppert.mcp.common.Json;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

public final class McpHandler implements HttpHandler, HasLogger {

    public static final String PROTOCOL_VERSION = "2025-06-18";
    public static final String SERVER_NAME = "recipe-assistant-mcp";
    public static final String SERVER_VERSION = "1.0.0";

    private static final ObjectMapper MAPPER = Json.mapper();
    private static final String SESSION_HEADER = "Mcp-Session-Id";

    private final ToolRegistry registry;

    public McpHandler(ToolRegistry registry) {
        this.registry = registry;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.getResponseHeaders().set("Allow", "POST");
                sendStatus(exchange, HttpStatus.METHOD_NOT_ALLOWED,
                        "{\"error\":\"Method not allowed; allowed methods: POST\"}");
                return;
            }
            byte[] body = exchange.getRequestBody().readAllBytes();
            JsonNode envelope;
            try {
                envelope = MAPPER.readTree(body);
            } catch (Exception parseError) {
                writeResponse(exchange, JsonRpc.Error.of(NullNode.instance,
                        JsonRpc.PARSE_ERROR, "Parse error: " + parseError.getMessage()));
                return;
            }
            if (envelope == null || envelope.isNull() || envelope.isMissingNode()) {
                writeResponse(exchange, JsonRpc.Error.of(NullNode.instance,
                        JsonRpc.INVALID_REQUEST, "Empty or null JSON-RPC envelope"));
                return;
            }

            String method = envelope.path("method").asText(null);
            JsonNode id = envelope.has("id") ? envelope.get("id") : null;
            JsonNode params = envelope.has("params") ? envelope.get("params") : MAPPER.createObjectNode();

            if (method == null || method.isBlank()) {
                writeResponse(exchange, JsonRpc.Error.of(id,
                        JsonRpc.INVALID_REQUEST, "Missing 'method' field"));
                return;
            }

            if (id == null) {
                handleNotification(method);
                exchange.sendResponseHeaders(HttpStatus.ACCEPTED.code(), -1);
                exchange.close();
                return;
            }

            JsonRpc.Response response = dispatch(method, params, id);
            String sessionId = exchange.getRequestHeaders().getFirst(SESSION_HEADER);
            if ("initialize".equals(method)) {
                sessionId = UUID.randomUUID().toString();
            }
            if (sessionId != null) {
                exchange.getResponseHeaders().set(SESSION_HEADER, sessionId);
            }
            writeResponse(exchange, response);
        } catch (Exception ex) {
            logger().error("Unhandled error in McpHandler", ex);
            writeResponse(exchange, JsonRpc.Error.of(NullNode.instance,
                    JsonRpc.INTERNAL_ERROR, "Internal server error: " + ex.getMessage()));
        }
    }

    private void handleNotification(String method) {
        logger().info("Received notification: {}", method);
    }

    private JsonRpc.Response dispatch(String method, JsonNode params, JsonNode id) {
        return switch (method) {
            case "initialize"      -> initialize(id);
            case "ping"            -> JsonRpc.Success.of(id, MAPPER.createObjectNode());
            case "tools/list"      -> toolsList(id);
            case "tools/call"      -> toolsCall(id, params);
            default -> JsonRpc.Error.of(id, JsonRpc.METHOD_NOT_FOUND, "Unknown method: " + method);
        };
    }

    private JsonRpc.Response initialize(JsonNode id) {
        ObjectNode result = MAPPER.createObjectNode();
        result.put("protocolVersion", PROTOCOL_VERSION);
        ObjectNode capabilities = MAPPER.createObjectNode();
        ObjectNode tools = MAPPER.createObjectNode();
        tools.put("listChanged", false);
        capabilities.set("tools", tools);
        result.set("capabilities", capabilities);
        ObjectNode info = MAPPER.createObjectNode();
        info.put("name", SERVER_NAME);
        info.put("version", SERVER_VERSION);
        result.set("serverInfo", info);
        return JsonRpc.Success.of(id, result);
    }

    private JsonRpc.Response toolsList(JsonNode id) {
        ObjectNode result = MAPPER.createObjectNode();
        ArrayNode arr = registry.descriptors();
        result.set("tools", arr);
        return JsonRpc.Success.of(id, result);
    }

    private JsonRpc.Response toolsCall(JsonNode id, JsonNode params) {
        if (!params.hasNonNull("name") || !params.get("name").isTextual()) {
            return JsonRpc.Error.of(id, JsonRpc.INVALID_PARAMS, "Missing 'name' in tools/call params");
        }
        String name = params.get("name").asText();
        JsonNode arguments = params.has("arguments") && !params.get("arguments").isNull()
                ? params.get("arguments")
                : MAPPER.createObjectNode();

        Optional<RegisteredTool> toolOpt = registry.get(name);
        if (toolOpt.isEmpty()) {
            return JsonRpc.Error.of(id, JsonRpc.METHOD_NOT_FOUND, "Unknown tool: " + name);
        }
        RegisteredTool tool = toolOpt.get();
        ToolResult outcome;
        try {
            outcome = tool.handler().apply(arguments);
        } catch (IllegalArgumentException iae) {
            outcome = ToolResult.error(iae.getMessage());
        } catch (Exception e) {
            logger().warn("Tool '{}' threw", name, e);
            outcome = ToolResult.error("Tool '" + name + "' threw: " + e.getMessage());
        }

        ObjectNode result = MAPPER.createObjectNode();
        ArrayNode content = result.putArray("content");
        ObjectNode block = MAPPER.createObjectNode();
        block.put("type", "text");
        block.put("text", outcome.text());
        content.add(block);
        result.put("isError", outcome.isError());
        return JsonRpc.Success.of(id, result);
    }

    private void writeResponse(HttpExchange exchange, JsonRpc.Response response) throws IOException {
        byte[] bytes = MAPPER.writeValueAsBytes(response);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(HttpStatus.OK.code(), bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void sendStatus(HttpExchange exchange, HttpStatus status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status.code(), bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
