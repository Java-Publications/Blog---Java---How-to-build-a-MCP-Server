package com.svenruppert.mcp.rest;

import com.sun.net.httpserver.HttpServer;
import com.svenruppert.dependencies.core.logger.HasLogger;

import java.net.InetSocketAddress;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

public final class RestServer implements HasLogger {

    private final int port;
    private final PantryRepository pantry = new PantryRepository();
    private final ProfileRepository profile = new ProfileRepository();
    private HttpServer server;

    public RestServer(int port) {
        this.port = port;
    }

    public PantryRepository pantry()  { return pantry; }
    public ProfileRepository profile() { return profile; }

    public void start() throws Exception {
        SeedData.seed(pantry, profile);

        server = HttpServer.create(new InetSocketAddress(port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/pantry", new PantryHandler(pantry));
        server.createContext("/profile", new ProfileHandler(profile));
        server.start();
        logger().info("REST server listening on http://localhost:{}", port);
        logger().info("Seeded {} pantry items and 1 dietary profile", pantry.list().size());

        CountDownLatch shutdown = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            logger().info("Stopping REST server");
            server.stop(0);
            shutdown.countDown();
        }, "rest-shutdown"));
        shutdown.await();
    }

    public void stop() {
        if (server != null) server.stop(0);
    }
}
