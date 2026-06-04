package com.svenruppert.mcp.ui;

import com.svenruppert.mcp.common.Ports;
import com.vaadin.flow.server.VaadinSession;

/**
 * Per-session holder for the long-lived clients. Anchored to the current
 * {@link VaadinSession} so both views share the same Ollama, MCP and REST
 * clients (and thereby the same MCP session state and selected model).
 */
public final class SessionServices {

    private final OllamaClient ollama;
    private final McpClient mcp;
    private final ToolBridge toolBridge;
    private final PantryClient pantry;
    private final ProfileClient profile;
    private final WalkthroughEngine engine;

    private SessionServices() {
        this.ollama = new OllamaClient(Ports.OLLAMA_BASE_URL, Ports.OLLAMA_MODEL);
        this.mcp = new McpClient(Ports.MCP_BASE_URL);
        this.toolBridge = new ToolBridge(mcp);
        this.pantry = new PantryClient(Ports.REST_BASE_URL);
        this.profile = new ProfileClient(Ports.REST_BASE_URL);
        this.engine = new WalkthroughEngine(ollama, toolBridge);
    }

    public static SessionServices get() {
        VaadinSession session = VaadinSession.getCurrent();
        SessionServices existing = session.getAttribute(SessionServices.class);
        if (existing != null) return existing;
        SessionServices fresh = new SessionServices();
        session.setAttribute(SessionServices.class, fresh);
        return fresh;
    }

    public OllamaClient ollama() {
        return ollama;
    }

    public McpClient mcp() {
        return mcp;
    }

    public ToolBridge toolBridge() {
        return toolBridge;
    }

    public PantryClient pantry() {
        return pantry;
    }

    public ProfileClient profile() {
        return profile;
    }

    public WalkthroughEngine engine() {
        return engine;
    }
}
