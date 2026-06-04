package com.svenruppert.mcp.ui;

import com.fasterxml.jackson.databind.node.ArrayNode;

import java.util.List;

/**
 * Discrete, observable phases of an MCP-enabled chat request. Each phase
 * carries the partial result the walkthrough view should render and names the
 * action that advances to the following phase.
 */
public sealed interface WalkthroughPhase
        permits WalkthroughPhase.Initial,
                WalkthroughPhase.ToolCatalog,
                WalkthroughPhase.ModelQuery,
                WalkthroughPhase.ToolExecution,
                WalkthroughPhase.FinalAnswer {

    /** Short title of the phase, shown as the card heading. */
    String title();

    /** Plain-English description of what just happened. */
    String description();

    /** Label of the button that advances to the next phase. */
    String nextActionLabel();

    /** True when this phase is the last one; the run is complete. */
    default boolean terminal() {
        return false;
    }

    record Initial(String systemPrompt, String userMessage) implements WalkthroughPhase {
        public String title() {
            return "1. Initial situation";
        }

        public String description() {
            return "The user prompt and the system prompt have been assembled. "
                    + "Nothing has been sent to the model yet.";
        }

        public String nextActionLabel() {
            return "Fetch tool catalogue from MCP";
        }
    }

    record ToolCatalog(List<String> toolNames, ArrayNode toolsArray)
            implements WalkthroughPhase {
        public String title() {
            return "2. Tool catalogue";
        }

        public String description() {
            return "The MCP client performed the JSON-RPC handshake and called "
                    + "tools/list. The tools advertised by the MCP server are now "
                    + "available to the model.";
        }

        public String nextActionLabel() {
            return "Send initial model query";
        }
    }

    record ModelQuery(int iteration, String assistantText,
                      List<PendingToolCall> toolCalls) implements WalkthroughPhase {
        public String title() {
            return "3." + iteration + " Model query";
        }

        public String description() {
            if (toolCalls.isEmpty()) {
                return "The model replied with natural-language text. No tools "
                        + "were requested; this is the final answer.";
            }
            return "The model requested " + toolCalls.size() + " tool "
                    + (toolCalls.size() == 1 ? "call" : "calls")
                    + ". The arguments are below; the tools have not been "
                    + "executed yet.";
        }

        public String nextActionLabel() {
            if (toolCalls.isEmpty()) {
                return "Render final answer";
            }
            return toolCalls.size() == 1
                    ? "Execute the tool"
                    : "Execute " + toolCalls.size() + " tools in parallel";
        }
    }

    record ToolExecution(int iteration, List<ToolOutcome> outcomes)
            implements WalkthroughPhase {
        public String title() {
            return "4." + iteration + " Tool execution";
        }

        public String description() {
            int n = outcomes.size();
            if (n == 1) {
                return "The MCP server executed the requested tool and "
                        + "returned its result.";
            }
            return "The MCP server executed all " + n + " tools concurrently "
                    + "(parallel virtual threads). Each lane shows arguments "
                    + "and result independently.";
        }

        public String nextActionLabel() {
            return "Send follow-up model query";
        }
    }

    record FinalAnswer(String markdownText, int iterations) implements WalkthroughPhase {
        public String title() {
            return "5. Final answer";
        }

        public String description() {
            return "The model produced the final answer after " + iterations
                    + " model " + (iterations == 1 ? "query" : "queries")
                    + ". Streaming is complete and the text is rendered as "
                    + "Markdown.";
        }

        public String nextActionLabel() {
            return "Done";
        }

        public boolean terminal() {
            return true;
        }
    }

    /** A pending tool invocation requested by the model in a ModelQuery phase. */
    record PendingToolCall(String id, String name, String argumentsJson) {}

    /** The resolved outcome of a single tool call. */
    record ToolOutcome(String id, String name, String argumentsJson,
                       String resultText, boolean error) {}
}
