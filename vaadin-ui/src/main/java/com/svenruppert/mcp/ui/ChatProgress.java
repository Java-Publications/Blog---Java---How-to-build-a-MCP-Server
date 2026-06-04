package com.svenruppert.mcp.ui;

import java.time.Duration;
import java.time.Instant;

/**
 * Structured status event surfaced from the LLM/MCP pipeline to the UI so
 * the user can follow each processing step in real time.
 */
public record ChatProgress(Kind kind, String label, String detail, Instant at) {

    public enum Kind {
        INFO,
        STREAM,
        TOOL_CALL,
        TOOL_RESULT,
        SUCCESS,
        ERROR
    }

    public static ChatProgress info(String label) {
        return new ChatProgress(Kind.INFO, label, null, Instant.now());
    }

    public static ChatProgress info(String label, String detail) {
        return new ChatProgress(Kind.INFO, label, detail, Instant.now());
    }

    public static ChatProgress stream(String label) {
        return new ChatProgress(Kind.STREAM, label, null, Instant.now());
    }

    public static ChatProgress toolCall(String label, String detail) {
        return new ChatProgress(Kind.TOOL_CALL, label, detail, Instant.now());
    }

    public static ChatProgress toolResult(String label, String detail) {
        return new ChatProgress(Kind.TOOL_RESULT, label, detail, Instant.now());
    }

    public static ChatProgress success(String label, Duration elapsed) {
        String d = "%.1fs".formatted(elapsed.toMillis() / 1000.0);
        return new ChatProgress(Kind.SUCCESS, label, d, Instant.now());
    }

    public static ChatProgress error(String message) {
        return new ChatProgress(Kind.ERROR, "Error", message, Instant.now());
    }
}
