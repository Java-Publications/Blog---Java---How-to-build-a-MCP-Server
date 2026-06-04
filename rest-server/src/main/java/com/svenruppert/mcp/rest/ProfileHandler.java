package com.svenruppert.mcp.rest;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.dependencies.core.net.HttpStatus;
import com.svenruppert.mcp.common.DietaryProfile;

import java.io.IOException;

public final class ProfileHandler implements HttpHandler, HasLogger {

    private final ProfileRepository repository;

    public ProfileHandler(ProfileRepository repository) {
        this.repository = repository;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try {
            dispatch(exchange);
        } catch (com.fasterxml.jackson.core.JsonProcessingException jpe) {
            logger().warn("Malformed JSON: {}", jpe.getMessage());
            Http.sendError(exchange, HttpStatus.BAD_REQUEST, "Malformed JSON: " + jpe.getOriginalMessage());
        } catch (IllegalArgumentException iae) {
            logger().warn("Bad request: {}", iae.getMessage());
            Http.sendError(exchange, HttpStatus.BAD_REQUEST, iae.getMessage());
        } catch (Exception ex) {
            logger().error("Unhandled error in ProfileHandler", ex);
            Http.sendError(exchange, HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error");
        }
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        String[] segments = Http.segments(exchange);
        if (segments.length != 1) {
            Http.sendError(exchange, HttpStatus.NOT_FOUND, "Unknown profile path: " + Http.path(exchange));
            return;
        }
        String method = Http.method(exchange);
        switch (method) {
            case "GET" -> Http.sendJson(exchange, HttpStatus.OK, repository.get());
            case "PUT" -> {
                DietaryProfile incoming = Http.readJson(exchange, DietaryProfile.class);
                if (incoming.diet() == null || incoming.diet().isBlank()) {
                    Http.sendError(exchange, HttpStatus.BAD_REQUEST, "Field 'diet' is required");
                    return;
                }
                Http.sendJson(exchange, HttpStatus.OK, repository.replace(incoming));
            }
            default -> {
                exchange.getResponseHeaders().set("Allow", "GET, PUT");
                Http.sendError(exchange, HttpStatus.METHOD_NOT_ALLOWED,
                        "Method not allowed; allowed methods: GET, PUT");
            }
        }
    }
}
