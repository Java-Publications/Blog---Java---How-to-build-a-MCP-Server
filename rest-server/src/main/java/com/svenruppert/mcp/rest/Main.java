package com.svenruppert.mcp.rest;

import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.Ports;

import java.util.Locale;

public final class Main implements HasLogger {

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ENGLISH);
        new Main().run();
    }

    private void run() throws Exception {
        logger().info("rest-server starting on port {}", Ports.REST_SERVER);
        // implementation lives in RestServer (Phase 2)
        new RestServer(Ports.REST_SERVER).start();
    }
}
