package com.svenruppert.mcp.mcp;

import com.sun.net.httpserver.HttpServer;
import com.svenruppert.dependencies.core.logger.HasLogger;

import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

public final class McpServer implements HasLogger {

    private final int port;
    private final String restBaseUrl;
    private HttpServer server;

    public McpServer(int port, String restBaseUrl) {
        this.port = port;
        this.restBaseUrl = restBaseUrl;
    }

    public void start() throws Exception {
        RestClient rest = new RestClient(restBaseUrl);
        ToolRegistry registry = new ToolRegistry();
        new Tools(rest).registerAll(registry);

        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/mcp", new McpHandler(registry));
        server.start();
        logger().info("MCP server listening on http://localhost:{}/mcp", port);
        logger().info("Registered {} tools, downstream REST = {}",
                registry.descriptors().size(), restBaseUrl);

        CountDownLatch shutdown = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            logger().info("Stopping MCP server");
            server.stop(0);
            shutdown.countDown();
        }, "mcp-shutdown"));
        shutdown.await();
    }

    public void stop() {
        if (server != null) server.stop(0);
    }
}
