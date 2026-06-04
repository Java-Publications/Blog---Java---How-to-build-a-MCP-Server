package com.svenruppert.mcp.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.dependencies.core.net.HttpStatus;
import com.svenruppert.mcp.common.Json;

import java.net.http.HttpResponse;

public final class Tools implements HasLogger {

    private static final ObjectMapper MAPPER = Json.mapper();

    private final RestClient rest;

    public Tools(RestClient rest) {
        this.rest = rest;
    }

    public void registerAll(ToolRegistry registry) {
        registry.register(listPantryItems());
        registry.register(getPantryItem());
        registry.register(addPantryItem());
        registry.register(consumePantryItem());
        registry.register(removePantryItem());
        registry.register(listExpiringItems());
        registry.register(getDietaryProfile());
        registry.register(updateDietaryProfile());
    }

    // ---------------------------------------------------------------- tools

    private RegisteredTool listPantryItems() {
        return new RegisteredTool(
                "list_pantry_items",
                """
                Returns a complete inventory of every pantry item, including its name, quantity, unit, \
                category and best-before date. Use this tool whenever the user wants to know what is \
                currently in stock, or whenever a recipe must be suggested from the available ingredients.""",
                schema("""
                        {"type":"object","properties":{},"additionalProperties":false}"""),
                args -> proxyGet("/pantry", "Failed to list pantry items")
        );
    }

    private RegisteredTool getPantryItem() {
        return new RegisteredTool(
                "get_pantry_item",
                """
                Retrieves a single pantry item by name. Use this tool when a specific item has been \
                mentioned by name and only its current quantity or best-before date needs to be checked.""",
                schema("""
                        {"type":"object",
                         "properties":{"name":{"type":"string","description":"Exact name of the pantry item."}},
                         "required":["name"],
                         "additionalProperties":false}"""),
                args -> {
                    String name = requiredString(args, "name");
                    return proxyGet("/pantry/" + RestClient.encodePathSegment(name),
                            "Failed to fetch pantry item " + name);
                }
        );
    }

    private RegisteredTool addPantryItem() {
        return new RegisteredTool(
                "add_pantry_item",
                """
                Creates a new pantry item. Use this tool when the user reports that a new item has been \
                bought or stored. If an item with the given name already exists, use the consumption tool \
                to adjust its quantity instead.""",
                schema("""
                        {"type":"object",
                         "properties":{
                           "name":{"type":"string"},
                           "quantity":{"type":"number"},
                           "unit":{"type":"string"},
                           "category":{"type":"string"},
                           "bestBefore":{"type":"string","description":"ISO-8601 date in the format YYYY-MM-DD; may be omitted."}
                         },
                         "required":["name","quantity","unit","category"],
                         "additionalProperties":false}"""),
                args -> {
                    requiredString(args, "name");
                    requiredString(args, "unit");
                    requiredString(args, "category");
                    requiredNumber(args, "quantity");
                    try {
                        String body = MAPPER.writeValueAsString(args);
                        HttpResponse<String> resp = rest.post("/pantry", body);
                        return interpretRest(resp, "Failed to add pantry item");
                    } catch (Exception e) {
                        return ToolResult.error("Failed to add pantry item: " + e.getMessage());
                    }
                }
        );
    }

    private RegisteredTool consumePantryItem() {
        return new RegisteredTool(
                "consume_pantry_item",
                """
                Reduces the quantity of an existing pantry item by the reported consumption. Use this tool \
                whenever the user states that an ingredient has actually been used. The unit follows from \
                the item itself and must not be repeated. The call is rejected if the resulting quantity \
                would fall below zero.""",
                schema("""
                        {"type":"object",
                         "properties":{
                           "name":{"type":"string"},
                           "quantity":{"type":"number","description":"Consumed quantity in the item's unit."}
                         },
                         "required":["name","quantity"],
                         "additionalProperties":false}"""),
                args -> {
                    String name = requiredString(args, "name");
                    double qty = requiredNumber(args, "quantity");
                    try {
                        ObjectNode body = MAPPER.createObjectNode();
                        body.put("delta", -qty);
                        HttpResponse<String> resp = rest.patch(
                                "/pantry/" + RestClient.encodePathSegment(name) + "/quantity",
                                MAPPER.writeValueAsString(body));
                        return interpretRest(resp, "Failed to consume pantry item " + name);
                    } catch (Exception e) {
                        return ToolResult.error("Failed to consume pantry item " + name + ": " + e.getMessage());
                    }
                }
        );
    }

    private RegisteredTool removePantryItem() {
        return new RegisteredTool(
                "remove_pantry_item",
                """
                Removes a pantry item from the inventory entirely. Use this tool when an item has been \
                depleted or discarded and should no longer be tracked.""",
                schema("""
                        {"type":"object",
                         "properties":{"name":{"type":"string"}},
                         "required":["name"],
                         "additionalProperties":false}"""),
                args -> {
                    String name = requiredString(args, "name");
                    try {
                        HttpResponse<String> resp = rest.delete("/pantry/" + RestClient.encodePathSegment(name));
                        if (resp.statusCode() == HttpStatus.NO_CONTENT.code()) {
                            return ToolResult.ok("{\"removed\":\"" + name + "\"}");
                        }
                        return interpretRest(resp, "Failed to remove pantry item " + name);
                    } catch (Exception e) {
                        return ToolResult.error("Failed to remove pantry item " + name + ": " + e.getMessage());
                    }
                }
        );
    }

    private RegisteredTool listExpiringItems() {
        return new RegisteredTool(
                "list_expiring_items",
                """
                Returns every pantry item whose best-before date falls within the given number of days. \
                Use this tool to warn the user about soon-expiring food and to bias recipe suggestions \
                accordingly.""",
                schema("""
                        {"type":"object",
                         "properties":{"days":{"type":"integer","minimum":0,"default":7}},
                         "additionalProperties":false}"""),
                args -> {
                    int days = 7;
                    if (args != null && args.hasNonNull("days")) {
                        days = args.get("days").asInt(7);
                    }
                    return proxyGet("/pantry/expiring?days=" + days,
                            "Failed to list expiring items");
                }
        );
    }

    private RegisteredTool getDietaryProfile() {
        return new RegisteredTool(
                "get_dietary_profile",
                """
                Returns the user's dietary profile, including diet, allergies, medical constraints and \
                personal dislikes. Consult this tool before every recipe suggestion so that the \
                recommendation respects the user's requirements.""",
                schema("""
                        {"type":"object","properties":{},"additionalProperties":false}"""),
                args -> proxyGet("/profile", "Failed to fetch dietary profile")
        );
    }

    private RegisteredTool updateDietaryProfile() {
        return new RegisteredTool(
                "update_dietary_profile",
                """
                Replaces the complete dietary profile. Use this tool when the user reports a new diet, \
                an additional allergy or a changed medical constraint.""",
                schema("""
                        {"type":"object",
                         "properties":{
                           "diet":{"type":"string"},
                           "allergies":{"type":"array","items":{"type":"string"}},
                           "medicalConstraints":{"type":"array","items":{"type":"string"}},
                           "dislikes":{"type":"array","items":{"type":"string"}}
                         },
                         "required":["diet","allergies","medicalConstraints","dislikes"],
                         "additionalProperties":false}"""),
                args -> {
                    requiredString(args, "diet");
                    try {
                        HttpResponse<String> resp = rest.put("/profile", MAPPER.writeValueAsString(args));
                        return interpretRest(resp, "Failed to update dietary profile");
                    } catch (Exception e) {
                        return ToolResult.error("Failed to update dietary profile: " + e.getMessage());
                    }
                }
        );
    }

    // -------------------------------------------------------------- helpers

    private ToolResult proxyGet(String path, String errorPrefix) {
        try {
            HttpResponse<String> resp = rest.get(path);
            return interpretRest(resp, errorPrefix);
        } catch (Exception e) {
            return ToolResult.error(errorPrefix + ": " + e.getMessage());
        }
    }

    private ToolResult interpretRest(HttpResponse<String> resp, String errorPrefix) {
        HttpStatus status;
        try {
            status = HttpStatus.fromCode(resp.statusCode());
        } catch (IllegalArgumentException unknown) {
            logger().warn("Non-standard HTTP status from REST: {}", resp.statusCode());
            return ToolResult.error(errorPrefix + " (HTTP " + resp.statusCode() + "): " + resp.body());
        }
        if (status.isSuccessful()) {
            return ToolResult.ok(resp.body() == null || resp.body().isEmpty()
                    ? "{}" : resp.body());
        }
        return ToolResult.error(errorPrefix + " (" + status + "): " + resp.body());
    }

    private JsonNode schema(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException("Bad inline schema literal", e);
        }
    }

    private static String requiredString(JsonNode args, String field) {
        if (args == null || !args.hasNonNull(field) || !args.get(field).isTextual()) {
            throw new IllegalArgumentException("Argument '" + field + "' must be a string");
        }
        return args.get(field).asText();
    }

    private static double requiredNumber(JsonNode args, String field) {
        if (args == null || !args.hasNonNull(field) || !args.get(field).isNumber()) {
            throw new IllegalArgumentException("Argument '" + field + "' must be a number");
        }
        return args.get(field).asDouble();
    }
}
