package com.svenruppert.mcp.ui;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svenruppert.mcp.common.Json;

import java.util.ArrayList;
import java.util.List;

/**
 * Mutable holder for an in-flight walkthrough run. Single source of truth
 * driving the step cards; not thread-safe by itself - callers must apply
 * mutations from the UI thread (via UI.access) or from a single virtual
 * thread.
 */
public final class WalkthroughState {

    private static final ObjectMapper MAPPER = Json.mapper();

    private final String systemPrompt;
    private final String userMessage;
    private final List<ObjectNode> messages = new ArrayList<>();
    private ArrayNode toolsArray;
    private int iteration;
    private WalkthroughPhase currentPhase;

    public WalkthroughState(String systemPrompt, String userMessage) {
        this.systemPrompt = systemPrompt;
        this.userMessage = userMessage;
        messages.add(message("system", systemPrompt));
        messages.add(message("user", userMessage));
        this.currentPhase = new WalkthroughPhase.Initial(systemPrompt, userMessage);
    }

    private static ObjectNode message(String role, String content) {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("role", role);
        node.put("content", content);
        return node;
    }

    public String systemPrompt() {
        return systemPrompt;
    }

    public String userMessage() {
        return userMessage;
    }

    public List<ObjectNode> messages() {
        return messages;
    }

    public void addMessage(ObjectNode msg) {
        messages.add(msg);
    }

    public ArrayNode toolsArray() {
        return toolsArray;
    }

    public void setToolsArray(ArrayNode toolsArray) {
        this.toolsArray = toolsArray;
    }

    public int iteration() {
        return iteration;
    }

    public int incrementIteration() {
        return ++iteration;
    }

    public WalkthroughPhase currentPhase() {
        return currentPhase;
    }

    public void setCurrentPhase(WalkthroughPhase currentPhase) {
        this.currentPhase = currentPhase;
    }
}
