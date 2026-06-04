package com.svenruppert.mcp.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.DietaryProfile;
import com.svenruppert.mcp.common.Json;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;

public final class ProfileClient implements HasLogger {

    private static final ObjectMapper MAPPER = Json.mapper();

    private final HttpClient http;
    private final String baseUrl;

    public ProfileClient(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .build();
    }

    public DietaryProfile get() {
        try {
            HttpResponse<String> resp = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/profile"))
                            .timeout(Duration.ofSeconds(5)).GET().build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            ensureSuccess(resp, "read profile");
            return MAPPER.readValue(resp.body(), DietaryProfile.class);
        } catch (Exception e) {
            throw new RuntimeException("Failed to read profile", e);
        }
    }

    public DietaryProfile replace(DietaryProfile next) {
        try {
            String body = MAPPER.writeValueAsString(next);
            HttpResponse<String> resp = http.send(
                    HttpRequest.newBuilder(URI.create(baseUrl + "/profile"))
                            .timeout(Duration.ofSeconds(5))
                            .header("Content-Type", "application/json")
                            .PUT(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                            .build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            ensureSuccess(resp, "replace profile");
            return MAPPER.readValue(resp.body(), DietaryProfile.class);
        } catch (Exception e) {
            throw new RuntimeException("Failed to replace profile", e);
        }
    }

    private static void ensureSuccess(HttpResponse<String> resp, String op) {
        if (!HttpStatuses.isSuccessful(resp.statusCode())) {
            throw new RuntimeException("REST " + op + " failed (HTTP " + resp.statusCode() + "): " + resp.body());
        }
    }
}
