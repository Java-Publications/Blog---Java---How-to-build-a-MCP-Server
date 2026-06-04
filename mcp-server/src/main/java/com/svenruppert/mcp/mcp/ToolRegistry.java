package com.svenruppert.mcp.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svenruppert.mcp.common.Json;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

public final class ToolRegistry {

    private static final ObjectMapper MAPPER = Json.mapper();

    private final Map<String, RegisteredTool> tools = new LinkedHashMap<>();

    public void register(RegisteredTool tool) {
        tools.put(tool.name(), tool);
    }

    public Optional<RegisteredTool> get(String name) {
        return Optional.ofNullable(tools.get(name));
    }

    public ArrayNode descriptors() {
        ArrayNode array = MAPPER.createArrayNode();
        for (RegisteredTool tool : tools.values()) {
            ObjectNode node = MAPPER.createObjectNode();
            node.put("name", tool.name());
            node.put("description", tool.description());
            node.set("inputSchema", tool.inputSchema());
            array.add(node);
        }
        return array;
    }

    public JsonNode parseSchema(String json) {
        try {
            return MAPPER.readTree(json);
        } catch (Exception e) {
            throw new IllegalStateException("Invalid tool schema literal: " + json, e);
        }
    }
}
