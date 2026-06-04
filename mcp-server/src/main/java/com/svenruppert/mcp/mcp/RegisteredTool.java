package com.svenruppert.mcp.mcp;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.function.Function;

public record RegisteredTool(
        String name,
        String description,
        JsonNode inputSchema,
        Function<JsonNode, ToolResult> handler
) {}
