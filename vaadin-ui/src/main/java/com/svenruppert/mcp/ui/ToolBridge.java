package com.svenruppert.mcp.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.Json;

public final class ToolBridge implements HasLogger {

    private static final ObjectMapper MAPPER = Json.mapper();

    private final McpClient mcp;

    public ToolBridge(McpClient mcp) {
        this.mcp = mcp;
    }

    /** Convert the MCP tool descriptors into the Ollama (OpenAI) tools array. */
    public ArrayNode toolsForOllama() {
        JsonNode mcpTools = mcp.listTools();
        ArrayNode array = MAPPER.createArrayNode();
        for (JsonNode t : mcpTools) {
            ObjectNode wrapper = MAPPER.createObjectNode();
            wrapper.put("type", "function");
            ObjectNode fn = wrapper.putObject("function");
            fn.put("name", t.path("name").asText());
            fn.put("description", t.path("description").asText());
            fn.set("parameters", t.path("inputSchema"));
            array.add(wrapper);
        }
        return array;
    }

    /** Invoke an MCP tool from a model-emitted JSON arguments string; return a text result. */
    public String invoke(String name, String argumentsJson) {
        try {
            JsonNode args = (argumentsJson == null || argumentsJson.isBlank())
                    ? MAPPER.createObjectNode()
                    : MAPPER.readTree(argumentsJson);
            JsonNode result = mcp.callTool(name, args);
            JsonNode contentArr = result.path("content");
            if (contentArr.isArray() && contentArr.size() > 0) {
                StringBuilder out = new StringBuilder();
                for (JsonNode block : contentArr) {
                    if ("text".equals(block.path("type").asText())) {
                        if (out.length() > 0) out.append('\n');
                        out.append(block.path("text").asText());
                    }
                }
                if (result.path("isError").asBoolean(false)) {
                    return "Tool error: " + out;
                }
                return out.toString();
            }
            return result.toString();
        } catch (Exception e) {
            logger().warn("Tool invocation failed: {}({}) -> {}", name, argumentsJson, e.getMessage());
            return "Tool '" + name + "' failed: " + e.getMessage();
        }
    }
}
