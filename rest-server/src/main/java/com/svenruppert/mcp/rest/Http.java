package com.svenruppert.mcp.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.svenruppert.dependencies.core.net.HttpStatus;
import com.svenruppert.mcp.common.Json;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Http {

    public static final String JSON_CONTENT_TYPE = "application/json; charset=utf-8";

    private static final ObjectMapper MAPPER = Json.mapper();

    private Http() {
    }

    public static String path(HttpExchange exchange) {
        return exchange.getRequestURI().getPath();
    }

    public static String method(HttpExchange exchange) {
        return exchange.getRequestMethod().toUpperCase();
    }

    public static String[] segments(HttpExchange exchange) {
        String path = path(exchange);
        if (path.startsWith("/")) path = path.substring(1);
        if (path.isEmpty()) return new String[0];
        String[] raw = path.split("/");
        String[] decoded = new String[raw.length];
        for (int i = 0; i < raw.length; i++) {
            decoded[i] = URLDecoder.decode(raw[i], StandardCharsets.UTF_8);
        }
        return decoded;
    }

    public static Map<String, String> query(HttpExchange exchange) {
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null || raw.isEmpty()) return Map.of();
        Map<String, String> result = new LinkedHashMap<>();
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            if (eq < 0) {
                result.put(URLDecoder.decode(part, StandardCharsets.UTF_8), "");
            } else {
                String k = URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8);
                result.put(k, v);
            }
        }
        return result;
    }

    public static byte[] readBody(HttpExchange exchange) throws IOException {
        try (InputStream in = exchange.getRequestBody()) {
            return in.readAllBytes();
        }
    }

    public static <T> T readJson(HttpExchange exchange, Class<T> type) throws IOException {
        byte[] body = readBody(exchange);
        if (body.length == 0) {
            throw new IOException("Empty request body");
        }
        return MAPPER.readValue(body, type);
    }

    public static void sendJson(HttpExchange exchange, HttpStatus status, Object value) throws IOException {
        byte[] bytes = MAPPER.writeValueAsBytes(value);
        exchange.getResponseHeaders().set("Content-Type", JSON_CONTENT_TYPE);
        exchange.sendResponseHeaders(status.code(), bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    public static void sendNoContent(HttpExchange exchange) throws IOException {
        exchange.sendResponseHeaders(HttpStatus.NO_CONTENT.code(), -1);
        exchange.close();
    }

    public static void sendError(HttpExchange exchange, HttpStatus status, String message) throws IOException {
        Map<String, String> body = new HashMap<>();
        body.put("error", message);
        sendJson(exchange, status, body);
    }
}
