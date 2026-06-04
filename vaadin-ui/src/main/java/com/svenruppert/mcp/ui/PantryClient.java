package com.svenruppert.mcp.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.dependencies.core.net.HttpStatus;
import com.svenruppert.mcp.common.Json;
import com.svenruppert.mcp.common.PantryItem;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;

public final class PantryClient implements HasLogger {

    private static final ObjectMapper MAPPER = Json.mapper();

    private final HttpClient http;
    private final String baseUrl;

    public PantryClient(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .build();
    }

    public List<PantryItem> list() {
        try {
            HttpResponse<String> resp = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/pantry"))
                            .timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            ensureSuccess(resp, "list pantry");
            return MAPPER.readValue(resp.body(),
                    MAPPER.getTypeFactory().constructCollectionType(List.class, PantryItem.class));
        } catch (Exception e) {
            throw new RuntimeException("Failed to list pantry items", e);
        }
    }

    public PantryItem create(PantryItem item) {
        try {
            String body = MAPPER.writeValueAsString(item);
            HttpResponse<String> resp = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/pantry"))
                            .timeout(Duration.ofSeconds(5))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() == HttpStatus.CONFLICT.code()) {
                throw new RuntimeException("Pantry item already exists: " + item.name());
            }
            ensureSuccess(resp, "create pantry item");
            return MAPPER.readValue(resp.body(), PantryItem.class);
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception e) {
            throw new RuntimeException("Failed to create pantry item " + item.name(), e);
        }
    }

    public PantryItem replace(PantryItem item) {
        try {
            String body = MAPPER.writeValueAsString(item);
            HttpResponse<String> resp = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/pantry/" + encode(item.name())))
                            .timeout(Duration.ofSeconds(5))
                            .header("Content-Type", "application/json")
                            .PUT(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            ensureSuccess(resp, "replace pantry item");
            return MAPPER.readValue(resp.body(), PantryItem.class);
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception e) {
            throw new RuntimeException("Failed to replace pantry item " + item.name(), e);
        }
    }

    public void delete(String name) {
        try {
            HttpResponse<String> resp = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/pantry/" + encode(name)))
                            .timeout(Duration.ofSeconds(5))
                            .DELETE()
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            ensureSuccess(resp, "delete pantry item");
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception e) {
            throw new RuntimeException("Failed to delete pantry item " + name, e);
        }
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static void ensureSuccess(HttpResponse<String> resp, String op) {
        if (!HttpStatuses.isSuccessful(resp.statusCode())) {
            throw new RuntimeException("REST " + op + " failed (HTTP " + resp.statusCode() + "): " + resp.body());
        }
    }
}
