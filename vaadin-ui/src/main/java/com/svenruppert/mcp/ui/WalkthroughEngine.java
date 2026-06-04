package com.svenruppert.mcp.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svenruppert.dependencies.core.logger.HasLogger;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Owns the resumable phases of an MCP-enabled chat exchange. Each method runs
 * exactly one phase, mutates the supplied {@link WalkthroughState} and returns
 * the resulting phase record so the UI can render it. The engine is shared by
 * the comparison view (driving the phases in an auto loop) and the
 * walkthrough view (driving them one user click at a time); the protocol
 * logic therefore lives in a single place.
 */
public final class WalkthroughEngine implements HasLogger {

    public static final int MAX_ITERATIONS = 5;

    private final OllamaClient ollama;
    private final ToolBridge toolBridge;

    public WalkthroughEngine(OllamaClient ollama, ToolBridge toolBridge) {
        this.ollama = ollama;
        this.toolBridge = toolBridge;
    }

    /** Phase 1. Build a fresh state seeded with the system + user message. */
    public WalkthroughState startRun(String systemPrompt, String userMessage) {
        return new WalkthroughState(systemPrompt, userMessage);
    }

    /** Phase 2. Fetch the MCP tool catalogue and attach it to the state. */
    public WalkthroughPhase.ToolCatalog fetchToolCatalogue(WalkthroughState state) {
        ArrayNode tools = toolBridge.toolsForOllama();
        state.setToolsArray(tools);
        List<String> names = new ArrayList<>(tools.size());
        for (JsonNode tool : tools) {
            String name = tool.path("function").path("name").asText(null);
            if (name != null) names.add(name);
        }
        WalkthroughPhase.ToolCatalog phase = new WalkthroughPhase.ToolCatalog(names, tools);
        state.setCurrentPhase(phase);
        return phase;
    }

    /**
     * Phase 3. Send the accumulated conversation to the model. Streams the
     * assistant's tokens through {@code textChunk}. Returns the resulting
     * {@link WalkthroughPhase.ModelQuery} which either carries the final text
     * (no tool calls) or a list of pending tool calls.
     */
    public WalkthroughPhase.ModelQuery runModelQuery(WalkthroughState state,
                                                    Consumer<String> textChunk) {
        if (state.iteration() >= MAX_ITERATIONS) {
            throw new IllegalStateException(
                    "Maximum tool-call iteration limit (" + MAX_ITERATIONS + ") reached.");
        }
        int iter = state.incrementIteration();
        OllamaClient.StreamResult outcome = ollama.streamOnce(
                state.messages(), state.toolsArray(), textChunk);

        ObjectNode assistantMsg = OllamaClient.MAPPER.createObjectNode();
        assistantMsg.put("role", "assistant");
        assistantMsg.put("content", outcome.assistantText);
        if (!outcome.toolCalls.isEmpty()) {
            ArrayNode arr = assistantMsg.putArray("tool_calls");
            for (OllamaClient.ToolCallAccumulator tc : outcome.toolCalls) {
                arr.add(tc.toMessageJson());
            }
        }
        state.addMessage(assistantMsg);

        List<WalkthroughPhase.PendingToolCall> pending = new ArrayList<>(outcome.toolCalls.size());
        for (OllamaClient.ToolCallAccumulator tc : outcome.toolCalls) {
            pending.add(new WalkthroughPhase.PendingToolCall(
                    tc.id, tc.name, tc.argumentsBuffer.toString()));
        }
        WalkthroughPhase.ModelQuery phase =
                new WalkthroughPhase.ModelQuery(iter, outcome.assistantText, pending);
        state.setCurrentPhase(phase);
        return phase;
    }

    /**
     * Phase 4. Execute every tool requested by {@code query} concurrently on
     * virtual threads and append their results to the conversation. The
     * returned {@link WalkthroughPhase.ToolExecution} carries one outcome per
     * call in the original request order; errors are reported as outcomes
     * rather than thrown, so the model can react on the next turn.
     */
    public WalkthroughPhase.ToolExecution executeTools(WalkthroughState state,
                                                       WalkthroughPhase.ModelQuery query) {
        List<WalkthroughPhase.PendingToolCall> calls = query.toolCalls();
        if (calls.isEmpty()) {
            throw new IllegalStateException(
                    "executeTools requires a ModelQuery with at least one tool call.");
        }
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<CompletableFuture<WalkthroughPhase.ToolOutcome>> futures =
                    new ArrayList<>(calls.size());
            for (WalkthroughPhase.PendingToolCall call : calls) {
                futures.add(CompletableFuture.supplyAsync(
                        () -> invokeSafely(call), executor));
            }
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

            List<WalkthroughPhase.ToolOutcome> outcomes = new ArrayList<>(calls.size());
            for (CompletableFuture<WalkthroughPhase.ToolOutcome> f : futures) {
                outcomes.add(f.join());
            }
            for (WalkthroughPhase.ToolOutcome oc : outcomes) {
                ObjectNode toolMsg = OllamaClient.MAPPER.createObjectNode();
                toolMsg.put("role", "tool");
                toolMsg.put("tool_call_id", oc.id());
                toolMsg.put("name", oc.name());
                toolMsg.put("content", oc.resultText());
                state.addMessage(toolMsg);
            }
            WalkthroughPhase.ToolExecution phase =
                    new WalkthroughPhase.ToolExecution(state.iteration(), outcomes);
            state.setCurrentPhase(phase);
            return phase;
        }
    }

    private WalkthroughPhase.ToolOutcome invokeSafely(WalkthroughPhase.PendingToolCall call) {
        try {
            String result = toolBridge.invoke(call.name(), call.argumentsJson());
            boolean isError = result != null && result.startsWith("Tool error:");
            return new WalkthroughPhase.ToolOutcome(
                    call.id(), call.name(), call.argumentsJson(),
                    result == null ? "" : result, isError);
        } catch (RuntimeException e) {
            logger().warn("Tool {} failed: {}", call.name(), e.getMessage());
            return new WalkthroughPhase.ToolOutcome(
                    call.id(), call.name(), call.argumentsJson(),
                    "Tool error: " + e.getMessage(), true);
        }
    }

    /** Phase 5. Wrap the latest model reply as the terminal phase. */
    public WalkthroughPhase.FinalAnswer finalise(WalkthroughState state,
                                                 WalkthroughPhase.ModelQuery lastQuery) {
        WalkthroughPhase.FinalAnswer phase =
                new WalkthroughPhase.FinalAnswer(lastQuery.assistantText(), state.iteration());
        state.setCurrentPhase(phase);
        return phase;
    }
}
