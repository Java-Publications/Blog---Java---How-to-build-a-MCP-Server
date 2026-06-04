# vaadin-ui

The user-facing module of the Recipe Assistant demonstration. A Vaadin
Flow 25.1 application served by an embedded Jetty 12 on **port 8888**,
hosting two views that together expose the value an MCP server adds to a
plain language-model interaction:

| Route                 | Page title                          | Purpose                                                                                        |
|-----------------------|-------------------------------------|------------------------------------------------------------------------------------------------|
| `/`                   | *Comparison*                        | Side-by-side answers. Without MCP on the left, with MCP on the right. Both run in parallel.    |
| `/mcp-walkthrough`    | *MCP Server — Step by Step*         | Phase-by-phase observation of one MCP-enabled request. Initial situation, tool catalogue, model query, tool execution, run summary. |

The module embeds the MCP client, the Ollama client and the REST clients
in a single process; it is the **host** in the MCP terminology, the
container that wires the **client** to the rest of the topology.

## Maven coordinates

| Property       | Value                              |
|----------------|------------------------------------|
| Group ID       | `com.svenruppert.mcp`              |
| Artifact ID    | `vaadin-ui`                        |
| Version        | `1.0.0-SNAPSHOT`                   |
| Java release   | 26                                 |
| Packaging      | `jar`                              |
| Main class     | `com.svenruppert.mcp.ui.Main`      |
| `vaadin.productionMode` | `true`                    |

## Architecture at a glance

```
                  +-------------------------------------------+
                  |                MainLayout                 |
                  |  navbar: drawer toggle / logo /           |
                  |          model picker / MCP status pill   |
                  |  drawer: SideNav (Comparison + Walkthrough)|
                  +-------+----------------------+------------+
                          |                      |
                          v                      v
                +-------------------+   +-----------------------------+
                |     MainView      |   |       WalkthroughView       |
                |   ("Comparison")  |   |  ("MCP Server - Step ...")  |
                +-------------------+   +-----------------------------+
                          |                      |
                          +----+------------+----+
                               |            |
                               v            v
                       +---------------+   +-----------------+
                       | OllamaClient  |   | WalkthroughEngine|
                       | (chatPlain +  |   | resumable        |
                       |  streamOnce)  |   | phases           |
                       +-------+-------+   +--------+--------+
                               |                     |
                               |  +----------------+ |
                               |  |   ToolBridge   |<+
                               |  | (MCP <-> Ollama|
                               |  |  tool array)   |
                               |  +-------+--------+
                               |          |
                               v          v
                      +------------------+ +-----------------------+
                      | Ollama :11434    | | McpClient -> :8090    |
                      | OpenAI-compat,   | | (Streamable HTTP,     |
                      | stream:true SSE  | |  tools/list, tools/call)|
                      +------------------+ +-----------------------+
                                                       |
                                                       v
                                              +------------------+
                                              | mcp-server :8090 |
                                              +--------+---------+
                                                       |
                                                       v
                                              +------------------+
                                              | rest-server :8080|
                                              +------------------+
```

Both views share a session-scoped `SessionServices` instance that holds
the long-lived clients (`OllamaClient`, `McpClient`, `ToolBridge`,
`PantryClient`, `ProfileClient`, `WalkthroughEngine`). The drawer in
`MainLayout` switches between the two views without losing the selected
model, the MCP session ID or the cached tool catalogue.

## Source layout

```
vaadin-ui/
├── pom.xml
├── tsconfig.json, types.d.ts, vite.config.ts, vite.generated.ts
└── src/main/
    ├── frontend/
    │   ├── index.html
    │   └── themes/recipe/
    │       ├── theme.json
    │       └── styles.css                 entire visual layer (~1100 lines)
    ├── resources/
    │   └── simplelogger.properties        SLF4J runtime configuration
    ├── webapp/WEB-INF/web.xml             minimal Jakarta web.xml
    └── java/com/svenruppert/mcp/ui/
        ├── AppShell.java                  @Push + @Theme("recipe", LUMO_LIGHT)
        ├── Main.java                      bootstrap; forces Locale.ENGLISH
        ├── UiServer.java                  embedded Jetty + Vaadin SCIs
        ├── MainLayout.java                AppLayout (drawer + navbar)
        ├── MainView.java                  Comparison view (@Route(""))
        ├── WalkthroughView.java           Step-by-step view (@Route("mcp-walkthrough"))
        ├── WalkthroughPhase.java          Sealed phase records
        ├── WalkthroughState.java          Mutable state holder per run
        ├── WalkthroughEngine.java         Resumable phase implementations
        ├── ChatProgress.java              Structured progress event record
        ├── ChatProgressView.java          Vertical timeline component
        ├── OllamaClient.java              Streaming OpenAI-compat client
        ├── McpClient.java                 JSON-RPC over HTTP, with ping()
        ├── ToolBridge.java                MCP tools <-> Ollama tools converter
        ├── PantryClient.java              REST client for the sidebar
        ├── ProfileClient.java             REST client for the sidebar
        ├── HttpStatuses.java              defensive HttpStatus.fromCode wrapper
        ├── Prompts.java                   the two system prompts
        ├── Sidebar.java                   maintenance panel (grid + multi-select)
        └── SessionServices.java           per-session client holder
```

## Building and running

The Vaadin Maven plugin produces a production-mode frontend bundle as
part of `compile`, so a clean install must run before the first launch:

```bash
./mvnw -pl vaadin-ui -am clean install
```

On the first invocation, the Vaadin plugin downloads Node packages into
`vaadin-ui/node_modules/` and runs Vite to bundle the frontend. The
output lands in `vaadin-ui/target/`; subsequent builds reuse the cache
and complete in a few seconds.

Start the UI:

```bash
./mvnw -pl vaadin-ui exec:java
```

The REST and MCP servers must already be running on ports 8080 and
8090, and Ollama must be listening on `localhost:11434` with at least
one chat-capable model pulled. See the project root `README.md` for the
recommended start-up order.

Once you see

```
INFO  UiServer - Vaadin UI listening on http://localhost:8888/
```

open <http://localhost:8888/> in a browser.

## The Comparison view (`/`)

The original demonstration view. Layout:

```
+--------+-------------------------------------+---------------------+
| drawer | navbar (logo / title / model / MCP) |                     |
+--------+-------------------------------------+                     |
|        | Question card                       |                     |
|        |   text area + Enable MCP + Ask      |                     |
|        +-------------------------------------+   Maintenance       |
|        | Without MCP card   |  With MCP card |   sidebar           |
|        |  chip              |   chip         |                     |
|        |  subtitle          |   subtitle     |   Pantry            |
|        |  ChatProgressView  |   ChatProgress.|   - Grid            |
|        |  Markdown body     |   Markdown body|   - Form            |
|        |                    |                |                     |
|        |                    |                |   Dietary profile   |
|        |                    |                |   - diet ComboBox   |
|        |                    |                |   - 3 MultiSelect  |
+--------+--------------------+----------------+---------------------+
```

When the user clicks **Ask** the view dispatches two requests in parallel:

* **Left column (Without MCP):** `OllamaClient.chatPlain` streams an
  answer using the *plain* system prompt that explicitly tells the model
  it has no access to user data.
* **Right column (With MCP):** the shared `WalkthroughEngine` drives the
  five-phase loop automatically — fetch the tool catalogue, send a
  model query, execute any requested tools in parallel virtual threads,
  send the follow-up query, render the final Markdown answer.

Both columns stream their tokens through `UI.access` and render the
final text as Markdown via Vaadin's `com.vaadin.flow.component.markdown.Markdown`
component. Each column also hosts a `ChatProgressView` timeline that
emits structured events (info / stream / tool call / tool result /
success / error) so the user sees what is happening at each step.

The right column refreshes the pantry grid and the profile form after
every MCP run so that mutating tools (`consume_pantry_item`,
`update_dietary_profile`, ...) are immediately visible in the
maintenance sidebar.

### Maintenance sidebar

Reused by both views. Built once from `SessionServices.pantry()` and
`SessionServices.profile()`. Contents:

* **Pantry** section: a `Grid<PantryItem>` (sorted by name) plus a
  form (name, quantity, unit, category as `ComboBox` with curated
  presets, best-before `DatePicker`) and four action buttons —
  *Add / Save*, *Delete*, *Clear*, *Refresh*.
* **Dietary profile** section: a `ComboBox<String>` for diet plus three
  `MultiSelectComboBox<String>` for allergies, medical constraints and
  dislikes. Each multi-select renders each entry as a removable chip
  and accepts custom values via `setAllowCustomValue(true)`. Three
  dedicated *Clear* buttons wipe a list completely.

Each section is wrapped in a `Details` so the user can collapse what
they are not editing.

## The Walkthrough view (`/mcp-walkthrough`)

The didactic view. It drives the **same** `WalkthroughEngine` as the
Comparison view, but pauses between phases and renders one card per
phase, growing downward as the run proceeds.

### Phases

```java
public sealed interface WalkthroughPhase
        permits Initial, ToolCatalog, ModelQuery, ToolExecution, FinalAnswer
```

* **Initial** — system prompt and user message assembled; nothing has
  hit the model yet.
* **ToolCatalog** — `tools/list` performed; one card lists every tool
  with a clickable badge, an English description and the full JSON
  descriptor. Clicking a badge smoothly scrolls to the matching block
  and flashes it for 1.5 s.
* **ModelQuery** (`3.N`) — one Ollama call. Streams tokens live into a
  `Div`; when the stream ends, either the tokens are replaced by a
  rendered Markdown block (no tool calls — the final answer is the
  card content) or a "Requested N tool calls" panel is appended below
  with each tool's pretty-printed arguments.
  The card also shows the **request payload** that was sent — every
  message in the conversation (system / user / assistant / tool
  results from previous iterations) so the viewer can see exactly
  what the model received.
* **ToolExecution** (`4.N`) — one or more lanes inside a single card.
  Multiple lanes are arranged side by side under a *parallel* marker
  to make concurrent execution visible. Each lane shows tool name,
  arguments and pretty-printed result JSON; errors paint the lane in
  red. The data panel is refreshed after this phase so that mutating
  tools are visible immediately.
* **FinalAnswer** (`5.`) — rendered automatically a few hundred
  milliseconds after the final ModelQuery, as a **run summary**:
  - Four headline tiles: Total time, Model iterations, Tool calls,
    ≈ Output tokens (estimated as streamed chars / 4).
  - A per-phase horizontal bar chart (Catalogue / ModelQuery /
    ToolExecution), each row showing label, proportional bar,
    duration and a size figure (tools / chars). Bar colours match
    the phase chips.

The Markdown answer itself was already rendered inside the last
ModelQuery card, so the summary card never repeats it.

### Controls

The view offers two ways to advance through the phases:

* **Per-card next-step button.** Every resolved card carries a button
  whose label names the next phase: *Fetch tool catalogue*, *Send
  initial model query*, *Execute the tool*, *Send follow-up model
  query*, and so on.
* **Run to End.** A button below the track drives the remaining
  phases automatically. Per-card next-step buttons are suppressed
  during an automatic run; cards still render as their phase resolves
  and a brief pause (350 ms) is inserted between phases so the
  progression remains legible.

A **Reset** button next to the prompt input clears the track and the
recorded stats so a new prompt can be entered.

### Sequential vs parallel rendering

* Cards stacked vertically denote a **sequential** dependency. A pure
  CSS connector (`::before` line + `::after` arrowhead) is drawn
  between consecutive cards so the flow is visible at a glance.
* When the model requests several tools at once, those calls are not
  shown as separate stacked cards. They are shown as **side-by-side
  lanes** inside a single tool-execution card, under a *parallel*
  marker that names how many concurrent virtual threads are running.

This encoding matches the engineering reality of the engine: tools
within one model response are dispatched on
`Executors.newVirtualThreadPerTaskExecutor()` and joined via
`CompletableFuture.allOf`, while the transition between phases is
single-threaded.

## The engine

`WalkthroughEngine` is the single place where the MCP-protocol loop
lives. The Comparison view's "with MCP" path and the Walkthrough view
share the **same** phase implementations; only the driver differs.

```java
public WalkthroughState startRun(String systemPrompt, String userMessage);
public WalkthroughPhase.ToolCatalog   fetchToolCatalogue(WalkthroughState state);
public WalkthroughPhase.ModelQuery    runModelQuery(WalkthroughState state, Consumer<String> textChunk);
public WalkthroughPhase.ToolExecution executeTools(WalkthroughState state, WalkthroughPhase.ModelQuery query);
public WalkthroughPhase.FinalAnswer   finalise(WalkthroughState state, WalkthroughPhase.ModelQuery lastQuery);
```

Each method runs exactly one phase, mutates the `WalkthroughState`
(message list, tools array, iteration counter, current phase) and
returns the resulting phase record. The phase loop is bounded by
`WalkthroughEngine.MAX_ITERATIONS = 5`.

### Resumable phases

Because each phase is a method, the Walkthrough view can call them one
at a time from user clicks; the Comparison view drives them inside a
single virtual-thread loop. The protocol logic exists only here.

### Parallel tool execution

`executeTools` opens a virtual-thread executor, submits one
`CompletableFuture` per tool call, joins via `CompletableFuture.allOf`
and collects the outcomes in request order:

```java
try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
    List<CompletableFuture<WalkthroughPhase.ToolOutcome>> futures = ...;
    CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
    ...
}
```

Tool errors are returned as `ToolOutcome(error=true)` rather than
thrown, so the next model query sees them as plain `role: "tool"`
messages and can react.

## Theme

A custom Lumo-based theme lives in
`src/main/frontend/themes/recipe/`. The application enables it with
`@Theme(value = "recipe", variant = Lumo.LIGHT)` on `AppShell`. The
CSS file defines:

* A warm culinary palette built on top of Lumo variables.
* Card, chip and section styles for the Comparison view.
* Step-card, lane and connector styles for the Walkthrough view.
* A timeline style for `ChatProgressView`.
* Tiles + bar-chart styles for the run summary.
* AppLayout integration (`vaadin-app-layout::part(navbar)` and
  `::part(drawer)`) so the drawer/navbar inherit the same visual
  language as the views themselves.
* A responsive layer: the answer columns collapse to a single column
  below 1024 px, the sidebar shrinks at 1280 px and stacks below the
  main area at 760 px.

## Embedded server: `UiServer`

The Vaadin servlet is mounted manually on a plain Jakarta
`ServletContextHandler` from Jetty's `ee11` environment. Two
non-obvious decisions matter:

1. **`ServletContextHandler`, not `WebAppContext`.** Vaadin uses
   classes from `org.eclipse.jetty.*` itself during initialisation, but
   `WebAppContext` installs a class loader whose *server-class*
   isolation hides those classes from the webapp.
2. **Manual SCI registration.** Vaadin 25 no longer auto-registers
   `VaadinServlet`. The bootstrap registers the servlet explicitly and
   adds the seven Vaadin `ServletContainerInitializer` implementations
   via `ServletContainerInitializerHolder`, passing the relevant
   `@HandlesTypes` classes inline. `MainView`, `WalkthroughView` and
   `MainLayout` are all listed so the `RouteRegistryInitializer`
   discovers them.

Static resources from JAR-packaged web fragments (Vaadin's
`vaadinPush-min.js`, the prebuilt production bundle in
`vaadin-prod-bundle.jar`, …) are exposed by combining every
`META-INF/resources/` directory on the classpath through
`ResourceFactory.combine(...)`.

Jakarta WebSocket support is wired through
`JakartaWebSocketServletContainerInitializer.configure(context, null)`
so that Vaadin `@Push` can use the WebSocket transport in production
mode.

## Configuration

| Concern                  | Source                                                           |
|--------------------------|------------------------------------------------------------------|
| Port                     | `Ports.VAADIN_UI` (default `8888`)                               |
| Ollama base URL          | `Ports.OLLAMA_BASE_URL` (`http://localhost:11434`)               |
| Default Ollama model     | `Ports.OLLAMA_MODEL` (`llama3.2`)                                |
| MCP base URL             | `Ports.MCP_BASE_URL` (`http://localhost:8090`)                   |
| REST base URL            | `Ports.REST_BASE_URL` (`http://localhost:8080`)                  |
| Theme                    | `@Theme("recipe", Lumo.LIGHT)` on `AppShell`                     |
| Push                     | `@Push` on `AppShell`, WebSocket transport                       |
| Locale                   | Forced to `Locale.ENGLISH` in `Main.main`                        |

The model dropdown in the navbar populates itself on attach by calling
`OllamaClient.listModels()`, which hits Ollama's OpenAI-compatible
`/v1/models` endpoint. Selecting a different model rebinds it via
`OllamaClient.setModel(name)`; subsequent chats in either view use the
chosen model.

The MCP status pill polls `McpClient.ping()` every three seconds via a
virtual thread. The badge changes between three visual states —
*Checking* (amber), *MCP server connected* (green) and *MCP server
offline* (red, pulsing) — depending on whether the JSON-RPC `ping`
request succeeds.

## Streaming

`OllamaClient.streamOnce` performs exactly one chat-completion request
against Ollama's OpenAI-compatible endpoint with `stream: true`. The
response is consumed line by line via
`HttpResponse.BodyHandlers.ofInputStream()`. Each `data: { ... }` line
is decoded and either appended to the answer panel through
`UI.access(...)` (text deltas) or accumulated into a pending tool call
(`tool_calls` deltas). On `finish_reason == "tool_calls"` the
accumulated calls are returned in a `StreamResult` and the engine
takes over for the tool-execution phase.

## HTTP status handling

All four HTTP clients in this module (`OllamaClient`, `McpClient`,
`PantryClient`, `ProfileClient`) route status-code checks through the
typed enum `com.svenruppert.dependencies.core.net.HttpStatus` from the
`com.svenruppert:core` artefact. No raw integer status literal such
as `200` or `409` appears in client code; the only place a raw int
shows up is in the final error message where the original code is
included for diagnostic purposes.

For point comparisons against a known constant the call uses
`HttpStatus.<NAME>.code()`:

```java
if (resp.statusCode() == HttpStatus.CONFLICT.code()) {
    throw new RuntimeException("Pantry item already exists: " + item.name());
}
```

For the family check (`is this a 2xx?`), the module ships a small
defensive wrapper, `HttpStatuses.isSuccessful(int)`:

```java
final class HttpStatuses {
    static boolean isSuccessful(int statusCode) {
        try {
            return HttpStatus.fromCode(statusCode).isSuccessful();
        } catch (IllegalArgumentException unknown) {
            return false;
        }
    }
}
```

`HttpStatus.fromCode(int)` throws on unknown codes by design; the
wrapper downgrades that to a *not-successful* outcome. The motivation
is real: Ollama in particular has been observed returning the odd
non-standard 5xx code that the enum does not enumerate, and the demo
should treat such a response as a failure without crashing the
streaming loop. Every client calls the wrapper:

```java
if (!HttpStatuses.isSuccessful(response.statusCode())) {
    throw new RuntimeException("Ollama HTTP " + response.statusCode() + ": " + error);
}
```

If you ever want to switch on individual codes for richer behaviour,
prefer `switch (HttpStatus.fromCode(code))` over an `int` switch — the
enum gives you exhaustive checks and "expected `OK` but was
`CONFLICT`" failure messages in tests.

## Logging

Every class that emits log output implements
`com.svenruppert.dependencies.core.logger.HasLogger` and calls
`logger().info("...{}...", arg)`. There is no `static Logger` field
anywhere in the module. The runtime backend is `slf4j-simple`,
configured through `src/main/resources/simplelogger.properties`.

## Testing

There are no automated tests in this module today. End-to-end
verification is manual:

1. Run all three servers and Ollama.
2. Open <http://localhost:8888/>.
3. Walk the demonstration scenarios from the root `README.md`
   (*What could I cook tonight?*, *Which foods are about to expire?*,
   pantry mutation, dietary-profile change …).
4. Switch to the *MCP Server — Step by Step* view, enter the same
   prompt and inspect the per-phase cards. Stepping through one phase
   at a time and using *Run to End* should both reach the same summary.

Adding tests would naturally go through the Vaadin Browserless test
library — see the user-level skill `vaadin-mutation-browserless` for a
documented methodology.

## What is intentionally not implemented

* **No authentication.** Anyone reaching `http://localhost:8888/` is
  let in.
* **No persistence.** Reloading the page recovers the visual state by
  re-running the engine; restarting the JVM reseeds the REST domain.
* **No internationalisation beyond English.** A pattern is documented
  in the `vaadin-i18n` user-level skill if it ever becomes a goal.
* **No production observability.** Metrics, distributed tracing and
  structured-event logging are out of scope. The `ChatProgressView`
  timeline is intended for the demonstration audience, not as an
  operational signal.

## Stopping the server

`Ctrl-C` in the terminal running `./mvnw exec:java -pl vaadin-ui`
triggers the shutdown hook in `UiServer.start` which stops Jetty
cleanly. If a wrapping process is still holding port 8888, locate it
with `lsof -i :8888 -t` and send `kill -9 <pid>`.
