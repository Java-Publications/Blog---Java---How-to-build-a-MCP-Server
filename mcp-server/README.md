# mcp-server

A fully spec-compliant **Model Context Protocol** server on **port 8090**.
It speaks the *Streamable HTTP* transport from MCP specification version
`2025-06-18` over JSON-RPC 2.0 and exposes **eight tools** that allow a
language model — or any other MCP client — to inspect and mutate the
in-memory pantry inventory and dietary profile held by the `rest-server`
module.

The MCP server itself owns no domain state. It is a thin, well-described
**façade in front of the REST API**: tools translate into REST calls,
REST responses are returned as MCP `content` blocks, and HTTP failures
surface as `isError: true` outcomes rather than JSON-RPC errors, exactly
as the MCP specification prescribes.

## Maven coordinates

| Property      | Value                          |
|---------------|--------------------------------|
| Group ID      | `com.svenruppert.mcp`          |
| Artifact ID   | `mcp-server`                   |
| Version       | `1.0.0-SNAPSHOT`               |
| Java release  | 26                             |
| Main class    | `com.svenruppert.mcp.mcp.Main` |

Runtime dependencies:

* `com.svenruppert.mcp:common` — shared records, Jackson configuration,
  port constants.
* `com.fasterxml.jackson.core:jackson-databind` — JSON I/O.
* `com.svenruppert:core` — `HasLogger` interface.
* `org.slf4j:slf4j-simple` — runtime SLF4J binding (`runtime` scope).

The HTTP server is `com.sun.net.httpserver.HttpServer` from the JDK; the
HTTP client used to talk to the REST server is `java.net.http.HttpClient`.
No additional framework is involved.

## Architecture

```
                                +----------------+
   POST /mcp                    |   McpHandler   |
   JSON-RPC envelope ---------> |  (dispatcher)  |
                                +-------+--------+
                                        | initialize / ping / tools/list / tools/call
                                        v
                  +-------------------------------------------+
                  |               ToolRegistry                |
                  | name -> RegisteredTool                    |
                  +---+-------+-------+-------+--------+------+
                      |       |       |       |        |
                      v       v       v       v        v   ... eight tools
                  +-----+ +-----+ +-----+ +-----+  +-----+
                  | T_1 | | T_2 | | T_3 | | ... |  | T_8 |
                  +--+--+ +--+--+ +--+--+ +--+--+  +--+--+
                     |       |       |       |        |
                     +---+---+-------+-------+--------+
                         |
                         v
                    +----------+      HTTP/JSON     +-------------+
                    | RestClient |  ------------->  |  rest-server |
                    +----------+                    +-------------+
```

* `McpHandler` is the single entry point under `POST /mcp`. It performs
  JSON-RPC envelope validation, dispatches by `method`, manages session
  IDs and writes responses.
* `ToolRegistry` is a name-indexed map of `RegisteredTool` records.
  Tool descriptors are returned verbatim by `tools/list`; the registry
  is mutable only at start-up.
* `Tools` builds and registers the eight tools and provides the
  REST-proxying helpers that every tool reuses.
* `RestClient` is a thin wrapper around `java.net.http.HttpClient` that
  exposes `get`, `post`, `put`, `patch` and `delete` methods plus a
  static URL-segment encoder.

The server pool is `Executors.newVirtualThreadPerTaskExecutor()` so each
incoming MCP request runs on its own virtual thread; the downstream
REST call is fully blocking on that thread without occupying a platform
worker.

## Source layout

```
mcp-server/
├── pom.xml
└── src/main/java/com/svenruppert/mcp/mcp/
    ├── Main.java               bootstrap; forces Locale.ENGLISH
    ├── McpServer.java          HttpServer wiring + shutdown hook
    ├── McpHandler.java         JSON-RPC dispatcher (POST /mcp)
    ├── JsonRpc.java            sealed Success / Error response records
    ├── ToolRegistry.java       name -> RegisteredTool registry
    ├── RegisteredTool.java     descriptor + handler function record
    ├── ToolResult.java         (text, isError) record produced by tools
    ├── Tools.java              the eight tools, declared in one place
    └── RestClient.java         JDK HttpClient wrapper for the REST server
```

## Building and running

From the project root:

```bash
./mvnw -pl mcp-server -am clean install
./mvnw -pl mcp-server exec:java
```

The `rest-server` module must already be running on port 8080, or the
tool calls will return `isError: true` with HTTP error bodies attached.
The MCP server itself starts even without the REST server present — it
discovers the failure only when a tool is invoked.

On start-up the server logs:

```
INFO  McpServer - MCP server listening on http://localhost:8090/mcp
INFO  McpServer - Registered 8 tools, downstream REST = http://localhost:8080
```

`Ctrl-C` triggers the shutdown hook in `McpServer.start`, which calls
`HttpServer.stop(0)` and releases the main thread.

## Protocol surface

The handler exposes exactly **one HTTP endpoint**:

```
POST /mcp
Content-Type: application/json
```

Each call carries a JSON-RPC 2.0 envelope and produces a single JSON
response. Server-Sent Events are **not** used on this transport — the
streaming SSE channel in this stack belongs to Ollama (consumed by the
Vaadin UI), not to MCP.

### Supported methods

| Method                          | Direction        | Purpose                                       |
|---------------------------------|------------------|-----------------------------------------------|
| `initialize`                    | request          | Negotiate protocol version + capabilities.    |
| `notifications/initialized`     | notification     | Confirm initialisation; the server replies with HTTP `202` and no body. |
| `tools/list`                    | request          | Enumerate every registered tool.              |
| `tools/call`                    | request          | Invoke one tool by name with named arguments. |
| `ping`                          | request          | Health check; always responds with `{}`.      |

Any other method receives a JSON-RPC `Error` with code `-32601`
(*Method not found*).

### Constants

```java
public static final String PROTOCOL_VERSION = "2025-06-18";
public static final String SERVER_NAME      = "recipe-assistant-mcp";
public static final String SERVER_VERSION   = "1.0.0";
```

The `initialize` response advertises these together with a single tool
capability (`"tools": {"listChanged": false}`).

### Session header

On `initialize` the server returns a fresh UUID in the `Mcp-Session-Id`
response header. Clients are expected to echo it on every subsequent
request via the same header. The server **does not enforce session
isolation** in this demonstration: an unknown or missing ID is accepted
because the server is single-tenant by construction. Sessions are
useful as a diagnostic aid only.

### JSON-RPC error codes

| Code     | Constant                | Where it is raised                                  |
|----------|-------------------------|-----------------------------------------------------|
| `-32700` | `PARSE_ERROR`           | Body is not valid JSON.                             |
| `-32600` | `INVALID_REQUEST`       | Envelope is missing, null or has no `method` field. |
| `-32601` | `METHOD_NOT_FOUND`      | Unknown JSON-RPC method, or unknown tool name on `tools/call`. |
| `-32602` | `INVALID_PARAMS`        | `tools/call` without a `name` parameter.            |
| `-32603` | `INTERNAL_ERROR`        | Unhandled exception in the handler itself.         |

> **Tool-level failures are not JSON-RPC errors.** A failing REST call,
> a constraint violation in `consume_pantry_item`, an unknown pantry
> name and so on are returned as a *successful* `tools/call` response
> whose `isError` field is `true`. This matches the MCP specification:
> JSON-RPC errors are reserved for protocol-level problems, while tool
> outcomes — including failures — are part of the model's regular
> conversation.

### Sealed response types

The handler returns a `JsonRpc.Response` which is a sealed interface
permitting exactly `Success` or `Error`:

```java
public sealed interface Response permits Success, Error {
    JsonNode id();
    default String jsonrpc() { return "2.0"; }
}
```

Both shapes carry the `jsonrpc` and `id` fields; `Success.result` and
`Error.error` are mutually exclusive. Jackson serialises both with
`@JsonInclude(NON_NULL)` so the on-wire envelope never carries a stray
`null`.

## Tool catalogue

The eight tools are declared centrally in `Tools.java`. Each tool ships
with a verbose English description string and a JSON-Schema
`inputSchema`. The description matters: it is the primary signal that
the language model uses to decide *whether* and *how* to call the tool,
so it pays to be generous and unambiguous.

| Tool                     | Purpose                                                       | Downstream REST call                                |
|--------------------------|---------------------------------------------------------------|-----------------------------------------------------|
| `list_pantry_items`      | Full inventory of every pantry entry.                         | `GET /pantry`                                       |
| `get_pantry_item`        | Single item by exact name.                                    | `GET /pantry/{name}`                                |
| `add_pantry_item`        | Create a new item.                                            | `POST /pantry`                                      |
| `consume_pantry_item`    | Reduce the quantity of an item by a reported consumption.     | `PATCH /pantry/{name}/quantity` (negative delta)    |
| `remove_pantry_item`     | Delete an item entirely.                                      | `DELETE /pantry/{name}`                             |
| `list_expiring_items`    | Items whose best-before date is within `N` days (default 7).  | `GET /pantry/expiring?days=N`                       |
| `get_dietary_profile`    | Read the user's dietary profile.                              | `GET /profile`                                      |
| `update_dietary_profile` | Replace the entire dietary profile.                           | `PUT /profile`                                      |

Each tool's schema is an inline JSON literal that gets parsed at
registration time. `additionalProperties: false` is set everywhere so
the model cannot smuggle in unrecognised fields.

Example descriptor (`list_pantry_items`):

```json
{
  "name": "list_pantry_items",
  "description": "Returns a complete inventory of every pantry item, including its name, quantity, unit, category and best-before date. Use this tool whenever the user wants to know what is currently in stock, or whenever a recipe must be suggested from the available ingredients.",
  "inputSchema": {
    "type": "object",
    "properties": {},
    "additionalProperties": false
  }
}
```

### How a tool call is serialised

A `tools/call` response wraps the tool's textual result in an MCP
`content` array:

```json
{
  "jsonrpc": "2.0",
  "id": 3,
  "result": {
    "content": [
      { "type": "text", "text": "[{\"name\":\"Tomatoes\",\"quantity\":600,\"unit\":\"g\", ...}]" }
    ],
    "isError": false
  }
}
```

The body of every successful tool is JSON pasted into a `text` block.
That matches what most MCP clients expect; the Vaadin UI in turn parses
that JSON-as-text back into an object before showing it.

If a downstream REST call returns a non-2xx status, the same envelope is
produced but with `isError: true` and a human-readable description in
the text block.

## Smoke tests

```bash
# initialize
curl -s -i -X POST http://localhost:8090/mcp \
     -H 'Content-Type: application/json' \
     -d '{"jsonrpc":"2.0","id":1,"method":"initialize",
          "params":{"protocolVersion":"2025-06-18","capabilities":{},
                    "clientInfo":{"name":"smoke","version":"0"}}}'

# tools/list
curl -s -X POST http://localhost:8090/mcp \
     -H 'Content-Type: application/json' \
     -d '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' \
     | python3 -m json.tool | head -40

# tools/call list_pantry_items
curl -s -X POST http://localhost:8090/mcp \
     -H 'Content-Type: application/json' \
     -d '{"jsonrpc":"2.0","id":3,"method":"tools/call",
          "params":{"name":"list_pantry_items","arguments":{}}}' \
     | python3 -m json.tool

# tools/call consume_pantry_item
curl -s -X POST http://localhost:8090/mcp \
     -H 'Content-Type: application/json' \
     -d '{"jsonrpc":"2.0","id":4,"method":"tools/call",
          "params":{"name":"consume_pantry_item",
                    "arguments":{"name":"Tomatoes","quantity":50}}}' \
     | python3 -m json.tool

# ping
curl -s -X POST http://localhost:8090/mcp \
     -H 'Content-Type: application/json' \
     -d '{"jsonrpc":"2.0","id":5,"method":"ping"}' \
     | python3 -m json.tool
```

## Implementation notes

### Dispatcher

`McpHandler.dispatch` is a switch expression:

```java
return switch (method) {
    case "initialize"      -> initialize(id);
    case "ping"            -> JsonRpc.Success.of(id, MAPPER.createObjectNode());
    case "tools/list"      -> toolsList(id);
    case "tools/call"      -> toolsCall(id, params);
    default                -> JsonRpc.Error.of(id, JsonRpc.METHOD_NOT_FOUND,
                                "Unknown method: " + method);
};
```

Notifications (a request without an `id`) take a different path: the
server logs the notification and returns HTTP `202 Accepted` with no
body, never a JSON envelope.

### Tool registration

Each tool is constructed once at start-up:

```java
new Tools(rest).registerAll(registry);
```

`Tools.registerAll` does nothing but call eight `register(...)` methods.
The handler functions are `Function<JsonNode, ToolResult>`; they pull
the typed arguments from the JSON node, dispatch through the
`RestClient`, and translate the HTTP response into a `ToolResult` via
the private `interpretRest` helper.

### Argument validation

Two small helpers enforce the schema contract one more time at runtime:

```java
private static String requiredString(JsonNode args, String field) { ... }
private static double requiredNumber(JsonNode args, String field) { ... }
```

The JSON-Schema attached to each tool is a soft contract for the
language model; these helpers are a hard contract for the handler. They
throw `IllegalArgumentException` if a required field is missing or has
the wrong type, which the dispatcher converts into a tool-level error
result (not a JSON-RPC error).

### URL encoding

`RestClient.encodePathSegment` is the single place where path components
are URL-encoded before being concatenated into a REST URL. Pantry item
names contain spaces (`"Olive oil"`, `"Best of …"`, etc.) so the
encoding step is non-optional.

### Status codes via `HttpStatus`

Both the JSON-RPC dispatcher and the REST proxy in `Tools.java` route
every status reference through the typed enum
`com.svenruppert.dependencies.core.net.HttpStatus` (sourced from the
`com.svenruppert:core` artefact, same library as `HasLogger`). No raw
HTTP integer literal appears in this module.

Outbound responses use `HttpStatus.<NAME>.code()`:

```java
exchange.sendResponseHeaders(HttpStatus.ACCEPTED.code(), -1);   // notification
exchange.sendResponseHeaders(HttpStatus.OK.code(),       bytes.length);
sendStatus(exchange, HttpStatus.METHOD_NOT_ALLOWED, ...);       // non-POST request
```

Inbound REST responses are interpreted via `HttpStatus.fromCode(int)`
plus the family predicates, with a defensive fallback for the rare case
of a non-standard code coming back from the downstream REST server:

```java
private ToolResult interpretRest(HttpResponse<String> resp, String errorPrefix) {
    HttpStatus status;
    try {
        status = HttpStatus.fromCode(resp.statusCode());
    } catch (IllegalArgumentException unknown) {
        logger().warn("Non-standard HTTP status from REST: {}", resp.statusCode());
        return ToolResult.error(errorPrefix + " (HTTP " + resp.statusCode() + "): " + resp.body());
    }
    if (status.isSuccessful()) {
        return ToolResult.ok(resp.body() == null || resp.body().isEmpty()
                ? "{}" : resp.body());
    }
    return ToolResult.error(errorPrefix + " (" + status + "): " + resp.body());
}
```

`HttpStatus.toString()` returns `"<code> <reason>"`, so the error
message inside a failing `tools/call` outcome reads `"Failed to remove
pantry item Foo (404 Not Found): {...}"` and never just `"... (404):
..."`.

> JSON-RPC error codes (`-32700`, `-32600`, ...) are **not** HTTP codes
> and continue to live as `int` constants in `JsonRpc.java`; they
> describe the protocol-level error, not the transport.

### Logging

`McpHandler` and `Tools` log every notable event through the
`HasLogger` interface — incoming notifications, tool exceptions,
malformed bodies. No `static Logger` field exists anywhere in the module.
The runtime backend is `slf4j-simple`.

## What is intentionally not implemented

The MCP specification covers several optional capabilities the
demonstration leaves out, on purpose:

* **Resources, prompts, sampling.** The server advertises only the
  `tools` capability. No resource catalogue, no prompt templates and
  no LLM sampling are exposed.
* **`tools/listChanged` notifications.** The catalogue is static, so
  `listChanged: false` is reported and notifications are never sent.
* **Cancellation.** A `notifications/cancelled` frame is ignored; the
  downstream REST request is short and does not need explicit
  cancellation in this stack.
* **Progress reporting.** Same reason — tool calls are typically a few
  milliseconds.
* **Server-to-client requests** (the `roots` and `sampling` directions).
  The transport is half-duplex on this implementation; the server only
  responds to client requests.

These are all reachable extensions for a follow-up, but they would only
clutter the demonstration.

## Compatibility

The server has been validated against:

* The MCP client embedded in the `vaadin-ui` module (this project).
* Hand-crafted `curl` invocations, see the smoke-test section above.

It should also work with any third-party MCP client that speaks
*Streamable HTTP* — for example, Claude Code's MCP support or a generic
MCP CLI — provided that the client tolerates a single-tenant server
that does not enforce session isolation.

## Stopping the server

`Ctrl-C` triggers `McpServer`'s shutdown hook. `HttpServer.stop(0)`
unblocks the listener, the latch in `start()` releases, and the JVM
exits cleanly.

If the Maven Exec plugin is still wrapping the JVM after `Ctrl-C`, find
the listener with `lsof -i :8090 -t` and send `kill -9 <pid>`.
