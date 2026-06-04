package com.svenruppert.mcp.ui;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svenruppert.dependencies.core.logger.HasLogger;
import com.svenruppert.mcp.common.Json;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class OllamaClient
    implements HasLogger {

  static final ObjectMapper MAPPER = Json.mapper();

  private final URI endpoint;
  private final URI modelsEndpoint;
  private final HttpClient http;
  private volatile String model;

  public OllamaClient(String baseUrl, String model) {
    this.endpoint = URI.create(baseUrl + "/v1/chat/completions");
    this.modelsEndpoint = URI.create(baseUrl + "/v1/models");
    this.model = model;
    this.http = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(10))
        .executor(Executors.newVirtualThreadPerTaskExecutor())
        .build();
  }

  public String model() {
    return model;
  }

  public void setModel(String model) {
    if (model == null || model.isBlank()) return;
    this.model = model;
    logger().info("Ollama model switched to {}", model);
  }

  /**
   * Fetches the list of models advertised by the Ollama OpenAI-compatible
   * endpoint. Returns an empty list when the server is unreachable so the
   * UI can fall back to the configured default.
   */
  public List<String> listModels() {
    HttpRequest request = HttpRequest.newBuilder(modelsEndpoint)
        .header("Accept", "application/json")
        .timeout(Duration.ofSeconds(5))
        .GET()
        .build();
    try {
      HttpResponse<String> response = http.send(request,
                                                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      if (!HttpStatuses.isSuccessful(response.statusCode())) {
        logger().warn("Ollama /v1/models returned HTTP {}", response.statusCode());
        return List.of();
      }
      JsonNode tree = MAPPER.readTree(response.body());
      JsonNode data = tree.path("data");
      if (!data.isArray()) return List.of();
      List<String> ids = new ArrayList<>(data.size());
      for (JsonNode entry : data) {
        String id = entry.path("id").asText(null);
        if (id != null && !id.isBlank()) ids.add(id);
      }
      return ids;
    } catch (Exception e) {
      logger().warn("Could not list Ollama models: {}", e.getMessage());
      return List.of();
    }
  }

  /**
   * Plain (no tools) chat. Streams text and emits structured progress events.
   */
  public void chatPlain(String systemPrompt, String userMessage,
                        Consumer<String> textChunk,
                        Consumer<ChatProgress> progress) {
    Instant start = Instant.now();
    progress.accept(ChatProgress.info("Sending request to Ollama",
                                      "model: " + model));
    List<ObjectNode> messages = new ArrayList<>();
    messages.add(message("system", systemPrompt));
    messages.add(message("user", userMessage));
    try {
      progress.accept(ChatProgress.stream("Streaming reply..."));
      StreamResult outcome = streamOnce(messages, null, textChunk);
      progress.accept(ChatProgress.success(
          "Reply complete (" + outcome.assistantText.length() + " chars)",
          Duration.between(start, Instant.now())));
    } catch (RuntimeException e) {
      progress.accept(ChatProgress.error(e.getMessage()));
      throw e;
    }
  }

  // ---------------------------------------------------------------- internals

  /**
   * Performs exactly one streaming chat-completion request. Used by
   * {@link WalkthroughEngine} (and by {@link #chatPlain}) to keep the
   * model-protocol logic in a single place.
   */
  StreamResult streamOnce(List<ObjectNode> messages, ArrayNode toolsArray,
                          Consumer<String> textChunk) {
    ObjectNode body = MAPPER.createObjectNode();
    body.put("model", model);
    body.put("stream", true);
    ArrayNode msgs = body.putArray("messages");
    messages.forEach(msgs::add);
    if (toolsArray != null && !toolsArray.isEmpty()) {
      body.set("tools", toolsArray);
      body.put("tool_choice", "auto");
    }

    HttpRequest request;
    try {
      request = HttpRequest.newBuilder(endpoint)
          .header("Content-Type", "application/json")
          .header("Accept", "text/event-stream")
          .POST(HttpRequest.BodyPublishers.ofString(MAPPER.writeValueAsString(body),
                                                    StandardCharsets.UTF_8))
          .build();
    } catch (Exception e) {
      throw new RuntimeException("Failed to serialize Ollama request", e);
    }

    StreamResult outcome = new StreamResult();
    StringBuilder assistantText = new StringBuilder();
    Map<Integer, ToolCallAccumulator> calls = new LinkedHashMap<>();
    try {
      HttpResponse<java.io.InputStream> response = http.send(request,
                                                             HttpResponse.BodyHandlers.ofInputStream());
      if (!HttpStatuses.isSuccessful(response.statusCode())) {
        String error = new String(response.body().readAllBytes(), StandardCharsets.UTF_8);
        throw new RuntimeException("Ollama HTTP " + response.statusCode() + ": " + error);
      }
      try (BufferedReader reader = new BufferedReader(
          new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {
        String line;
        while ((line = reader.readLine()) != null) {
          if (line.isEmpty()) continue;
          if (!line.startsWith("data:")) continue;
          String data = line.substring(5).trim();
          if ("[DONE]".equals(data)) break;
          JsonNode event;
          try {
            event = MAPPER.readTree(data);
          } catch (Exception parseError) {
            logger().warn("Skipping malformed SSE chunk: {}", data);
            continue;
          }
          JsonNode choice = event.path("choices").path(0);
          JsonNode delta = choice.path("delta");
          if (delta.hasNonNull("content")) {
            String piece = delta.get("content").asText();
            if (!piece.isEmpty()) {
              assistantText.append(piece);
              if (textChunk != null) textChunk.accept(piece);
            }
          }
          if (delta.hasNonNull("tool_calls")) {
            for (JsonNode tc : delta.get("tool_calls")) {
              int idx = tc.path("index").asInt(0);
              ToolCallAccumulator acc = calls.computeIfAbsent(idx,
                                                              k -> new ToolCallAccumulator());
              if (tc.hasNonNull("id")) acc.id = tc.get("id").asText();
              JsonNode fn = tc.path("function");
              if (fn.hasNonNull("name")) acc.name = fn.get("name").asText();
              if (fn.hasNonNull("arguments")) {
                acc.argumentsBuffer.append(fn.get("arguments").asText());
              }
            }
          }
          String finish = choice.path("finish_reason").asText(null);
          if (finish != null && !finish.isBlank()) {
            break;
          }
        }
      }
    } catch (RuntimeException re) {
      throw re;
    } catch (Exception e) {
      throw new RuntimeException("Ollama streaming failed", e);
    }

    outcome.assistantText = assistantText.toString();
    outcome.toolCalls = new ArrayList<>(calls.values());
    return outcome;
  }

  private ObjectNode message(String role, String content) {
    ObjectNode node = MAPPER.createObjectNode();
    node.put("role", role);
    node.put("content", content);
    return node;
  }

  // ---------------------------------------------------------------- nested

  public interface ToolResolver {
    String invoke(String name, String argumentsJson);
  }

  /**
   * Result of a single streamed chat-completion request.
   */
  static final class StreamResult {
    String assistantText = "";
    List<ToolCallAccumulator> toolCalls = List.of();
  }

  static final class ToolCallAccumulator {
    String id = "";
    String name = "";
    StringBuilder argumentsBuffer = new StringBuilder();

    ObjectNode toMessageJson() {
      ObjectNode root = MAPPER.createObjectNode();
      root.put("id", id);
      root.put("type", "function");
      ObjectNode fn = root.putObject("function");
      fn.put("name", name);
      fn.put("arguments", argumentsBuffer.toString());
      return root;
    }
  }
}