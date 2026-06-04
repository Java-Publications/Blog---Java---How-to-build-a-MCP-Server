package com.svenruppert.mcp.common;

public final class Ports {

    public static final int REST_SERVER = 8080;
    public static final int MCP_SERVER  = 8090;
    public static final int VAADIN_UI   = 8888;

    public static final String REST_BASE_URL = "http://localhost:" + REST_SERVER;
    public static final String MCP_BASE_URL  = "http://localhost:" + MCP_SERVER;

    public static final String OLLAMA_BASE_URL = "http://localhost:11434";
    public static final String OLLAMA_MODEL    = "llama3.2";

    private Ports() {
    }
}
