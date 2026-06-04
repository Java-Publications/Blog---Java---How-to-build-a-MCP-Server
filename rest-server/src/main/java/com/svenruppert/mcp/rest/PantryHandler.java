package com.svenruppert.mcp.rest;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.dependencies.core.net.HttpStatus;
import com.svenruppert.mcp.common.PantryItem;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

public final class PantryHandler implements HttpHandler, HasLogger {

    private final PantryRepository repository;

    public PantryHandler(PantryRepository repository) {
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
            logger().error("Unhandled error in PantryHandler", ex);
            Http.sendError(exchange, HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error");
        }
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        String method = Http.method(exchange);
        String[] segments = Http.segments(exchange);
        // segments[0] is always "pantry" because of the context binding

        if (segments.length == 1) {
            switch (method) {
                case "GET"  -> Http.sendJson(exchange, HttpStatus.OK, repository.list());
                case "POST" -> handleCreate(exchange);
                default     -> methodNotAllowed(exchange, "GET, POST");
            }
            return;
        }

        if (segments.length == 2 && "expiring".equals(segments[1])) {
            if (!"GET".equals(method)) { methodNotAllowed(exchange, "GET"); return; }
            int days = parseDays(Http.query(exchange));
            Http.sendJson(exchange, HttpStatus.OK, repository.findExpiringWithin(days));
            return;
        }

        if (segments.length == 2) {
            String name = segments[1];
            switch (method) {
                case "GET"    -> handleGetOne(exchange, name);
                case "PUT"    -> handleReplace(exchange, name);
                case "DELETE" -> handleDelete(exchange, name);
                default       -> methodNotAllowed(exchange, "GET, PUT, DELETE");
            }
            return;
        }

        if (segments.length == 3 && "quantity".equals(segments[2])) {
            if (!"PATCH".equals(method)) { methodNotAllowed(exchange, "PATCH"); return; }
            handleAdjustQuantity(exchange, segments[1]);
            return;
        }

        Http.sendError(exchange, HttpStatus.NOT_FOUND, "Unknown pantry path: " + Http.path(exchange));
    }

    private void handleCreate(HttpExchange exchange) throws IOException {
        PantryItem incoming = Http.readJson(exchange, PantryItem.class);
        if (incoming.name() == null || incoming.name().isBlank()) {
            Http.sendError(exchange, HttpStatus.BAD_REQUEST, "Field 'name' is required");
            return;
        }
        Optional<PantryItem> created = repository.create(incoming);
        if (created.isEmpty()) {
            Http.sendError(exchange, HttpStatus.CONFLICT, "Pantry item already exists: " + incoming.name());
            return;
        }
        Http.sendJson(exchange, HttpStatus.CREATED, created.get());
    }

    private void handleGetOne(HttpExchange exchange, String name) throws IOException {
        Optional<PantryItem> found = repository.find(name);
        if (found.isEmpty()) {
            Http.sendError(exchange, HttpStatus.NOT_FOUND, "Unknown pantry item: " + name);
            return;
        }
        Http.sendJson(exchange, HttpStatus.OK, found.get());
    }

    private void handleReplace(HttpExchange exchange, String name) throws IOException {
        PantryItem incoming = Http.readJson(exchange, PantryItem.class);
        Optional<PantryItem> updated = repository.replace(name, incoming);
        if (updated.isEmpty()) {
            Http.sendError(exchange, HttpStatus.NOT_FOUND, "Unknown pantry item: " + name);
            return;
        }
        Http.sendJson(exchange, HttpStatus.OK, updated.get());
    }

    private void handleDelete(HttpExchange exchange, String name) throws IOException {
        boolean removed = repository.delete(name);
        if (!removed) {
            Http.sendError(exchange, HttpStatus.NOT_FOUND, "Unknown pantry item: " + name);
            return;
        }
        Http.sendNoContent(exchange);
    }

    private void handleAdjustQuantity(HttpExchange exchange, String name) throws IOException {
        @SuppressWarnings("unchecked")
        Map<String, Object> body = Http.readJson(exchange, Map.class);
        Object deltaObj = body.get("delta");
        if (!(deltaObj instanceof Number n)) {
            Http.sendError(exchange, HttpStatus.BAD_REQUEST, "Field 'delta' must be a number");
            return;
        }
        double delta = n.doubleValue();
        var result = repository.adjustQuantity(name, delta);
        switch (result.outcome()) {
            case OK           -> Http.sendJson(exchange, HttpStatus.OK, result.item().orElseThrow());
            case NOT_FOUND    -> Http.sendError(exchange, HttpStatus.NOT_FOUND, "Unknown pantry item: " + name);
            case INSUFFICIENT -> Http.sendError(exchange, HttpStatus.CONFLICT,
                    "Resulting quantity would be below zero for " + name);
        }
    }

    private int parseDays(Map<String, String> query) {
        String raw = query.get("days");
        if (raw == null) return 7;
        try {
            int parsed = Integer.parseInt(raw);
            if (parsed < 0) throw new IllegalArgumentException("Parameter 'days' must be >= 0");
            return parsed;
        } catch (NumberFormatException nfe) {
            throw new IllegalArgumentException("Parameter 'days' is not an integer: " + raw);
        }
    }

    private void methodNotAllowed(HttpExchange exchange, String allowed) throws IOException {
        exchange.getResponseHeaders().set("Allow", allowed);
        Http.sendError(exchange, HttpStatus.METHOD_NOT_ALLOWED,
                "Method not allowed; allowed methods: " + allowed);
    }
}
