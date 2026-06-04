package com.svenruppert.mcp.ui;

import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.Ports;

import java.util.Locale;

public final class Main implements HasLogger {

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ENGLISH);
        new Main().run();
    }

    private void run() throws Exception {
        logger().info("vaadin-ui starting on port {}", Ports.VAADIN_UI);
        new UiServer(Ports.VAADIN_UI).start();
    }
}
