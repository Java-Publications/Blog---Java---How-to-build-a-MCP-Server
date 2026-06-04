package com.svenruppert.mcp.mcp;

import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.Ports;

import java.util.Locale;

public final class Main implements HasLogger {

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ENGLISH);
        new Main().run();
    }

    private void run() throws Exception {
        logger().info("mcp-server starting on port {}", Ports.MCP_SERVER);
        new McpServer(Ports.MCP_SERVER, Ports.REST_BASE_URL).start();
    }
}
