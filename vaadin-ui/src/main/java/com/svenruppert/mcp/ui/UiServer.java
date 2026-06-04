package com.svenruppert.mcp.ui;

import com.svenruppert.dependencies.core.logger.HasLogger;
import com.vaadin.flow.di.LookupInitializer;
import com.vaadin.flow.router.DefaultRoutePathProvider;
import com.vaadin.flow.server.VaadinServlet;
import com.vaadin.flow.server.startup.AnnotationValidator;
import com.vaadin.flow.server.startup.DefaultApplicationConfigurationFactory;
import com.vaadin.flow.server.startup.ErrorNavigationTargetInitializer;
import com.vaadin.flow.server.startup.LookupServletContainerInitializer;
import com.vaadin.flow.server.startup.RouteRegistryInitializer;
import com.vaadin.flow.server.startup.ServletDeployer;
import com.vaadin.flow.server.startup.VaadinAppShellInitializer;
import com.vaadin.flow.server.startup.WebComponentConfigurationRegistryInitializer;
import com.vaadin.flow.server.startup.WebComponentExporterAwareValidator;
import org.eclipse.jetty.ee11.servlet.ServletContainerInitializerHolder;
import org.eclipse.jetty.ee11.servlet.ServletContextHandler;
import org.eclipse.jetty.ee11.servlet.ServletHolder;
import org.eclipse.jetty.ee11.servlet.SessionHandler;
import org.eclipse.jetty.ee11.websocket.jakarta.server.config.JakartaWebSocketServletContainerInitializer;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.util.resource.Resource;
import org.eclipse.jetty.util.resource.ResourceFactory;

import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.CountDownLatch;

public final class UiServer implements HasLogger {

    private final int port;
    private Server server;

    public UiServer(int port) {
        this.port = port;
    }

    public void start() throws Exception {
        server = new Server(port);

        ServletContextHandler context = new ServletContextHandler();
        context.setContextPath("/");
        context.setSessionHandler(new SessionHandler());
        // Sharing the parent classloader avoids the server/system class isolation
        // that a WebAppContext would impose.
        context.setClassLoader(Thread.currentThread().getContextClassLoader());

        // Expose every META-INF/resources/ directory from the classpath as a
        // virtual webapp root. Servlet 3.0 lets JARs ship static assets there
        // (Vaadin's flow-push delivers vaadinPush-min.js under
        // META-INF/resources/VAADIN/static/push/), but ServletContextHandler
        // does not auto-mount them the way WebAppContext does.
        context.setBaseResource(metaInfResources(context));

        // Register VaadinServlet at "/*". Async + WebSocket support is needed for @Push.
        ServletHolder vaadinHolder = new ServletHolder("vaadin", new VaadinServlet());
        vaadinHolder.setInitParameter("productionMode", "true");
        vaadinHolder.setAsyncSupported(true);
        vaadinHolder.setInitOrder(1);
        context.addServlet(vaadinHolder, "/*");

        // ServletDeployer is a context listener. With VaadinServlet already registered,
        // it logs and skips creation.
        context.addEventListener(new ServletDeployer());

        // Vaadin SCIs in correct order. LookupServletContainerInitializer must run first.
        context.addServletContainerInitializer(new ServletContainerInitializerHolder(
                LookupServletContainerInitializer.class,
                LookupInitializer.class,
                loadVaadinClass("com.vaadin.flow.di.LookupInitializer$ResourceProviderImpl"),
                loadVaadinClass("com.vaadin.flow.di.LookupInitializer$StaticFileHandlerFactoryImpl"),
                loadVaadinClass("com.vaadin.flow.di.LookupInitializer$AppShellPredicateImpl"),
                DefaultApplicationConfigurationFactory.class,
                DefaultRoutePathProvider.class
        ));
        context.addServletContainerInitializer(new ServletContainerInitializerHolder(
                RouteRegistryInitializer.class,
                MainView.class,
                WalkthroughView.class,
                MainLayout.class
        ));
        context.addServletContainerInitializer(new ServletContainerInitializerHolder(
                VaadinAppShellInitializer.class,
                AppShell.class
        ));
        context.addServletContainerInitializer(new ServletContainerInitializerHolder(
                AnnotationValidator.class,
                AppShell.class
        ));
        context.addServletContainerInitializer(new ServletContainerInitializerHolder(
                ErrorNavigationTargetInitializer.class
        ));
        context.addServletContainerInitializer(new ServletContainerInitializerHolder(
                WebComponentExporterAwareValidator.class
        ));
        context.addServletContainerInitializer(new ServletContainerInitializerHolder(
                WebComponentConfigurationRegistryInitializer.class
        ));

        // Jakarta WebSocket support so @Push can use the websocket transport.
        JakartaWebSocketServletContainerInitializer.configure(context, null);

        server.setHandler(context);
        Runtime.getRuntime().addShutdownHook(new Thread(this::safeStop, "ui-shutdown"));

        server.start();
        logger().info("Vaadin UI listening on http://localhost:{}/", port);

        CountDownLatch latch = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(latch::countDown, "ui-latch"));
        latch.await();
    }

    private static Resource metaInfResources(ServletContextHandler context) throws Exception {
        ClassLoader cl = Thread.currentThread().getContextClassLoader();
        ResourceFactory factory = ResourceFactory.of(context);
        // Servlet 3 convention: each JAR may carry static files under META-INF/resources/.
        // flow-push delivers vaadinPush-min.js under META-INF/resources/VAADIN/static/push/,
        // and Vaadin's prebuilt production bundle ships under
        // META-INF/resources/VAADIN/build/ in vaadin-prod-bundle.jar — both are
        // exposed by combining every classpath entry's META-INF/resources tree.
        List<Resource> resources = new ArrayList<>();
        for (URL u : Collections.list(cl.getResources("META-INF/resources"))) {
            resources.add(factory.newResource(u));
        }
        if (resources.isEmpty()) {
            return factory.newResource(".");
        }
        return resources.size() == 1 ? resources.get(0) : ResourceFactory.combine(resources);
    }

    private static Class<?> loadVaadinClass(String name) {
        try {
            return Class.forName(name, false,
                    Thread.currentThread().getContextClassLoader());
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("Vaadin runtime class not found: " + name, e);
        }
    }

    private void safeStop() {
        try {
            logger().info("Stopping Vaadin UI server");
            if (server != null) server.stop();
        } catch (Exception e) {
            logger().warn("Error while stopping Jetty: {}", e.getMessage());
        }
    }
}
