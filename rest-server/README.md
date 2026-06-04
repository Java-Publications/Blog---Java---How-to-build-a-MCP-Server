# rest-server

The downstream domain system for the Recipe Assistant demonstration. It
holds two in-memory data structures — a pantry inventory and a single
dietary profile — and exposes them as a small, opinionated REST API on
**port 8080**.

The REST server is the only persistent (per-process-lifetime) source of
truth in the topology. The MCP server proxies into it when the language
model invokes a tool, and the Vaadin sidebar talks to it directly so that
manual edits land in exactly the same place. There is no database, no
file system, no cache and no external dependency at run time beyond the
JDK and Jackson.

## Maven coordinates

| Property      | Value                          |
|---------------|--------------------------------|
| Group ID      | `com.svenruppert.mcp`          |
| Artifact ID   | `rest-server`                  |
| Version       | `1.0.0-SNAPSHOT`               |
| Java release  | 26                             |
| Main class    | `com.svenruppert.mcp.rest.Main`|

Runtime dependencies:

* `com.svenruppert.mcp:common` — shared records and Jackson configuration.
* `com.fasterxml.jackson.core:jackson-databind` — JSON I/O.
* `com.svenruppert:core` — `HasLogger` interface (SLF4J under the bonnet).
* `org.slf4j:slf4j-simple` — runtime SLF4J binding (scope `runtime`).

The HTTP server is `com.sun.net.httpserver.HttpServer` from the JDK. No
third-party HTTP framework is involved.

## Architecture

```
+--------------------------+
|         RestServer       |   bootstrap on port 8080
| HttpServer + virtual     |
| thread executor          |
+----+---------------------+
     |
     |  /pantry, /pantry/expiring, /pantry/{name}, /pantry/{name}/quantity
     v
+--------------------------+        +------------------------+
|     PantryHandler        |------> |   PantryRepository     |
| dispatch by method/path  |        |   ConcurrentHashMap    |
+--------------------------+        +------------------------+

+--------------------------+        +------------------------+
|     ProfileHandler       |------> |   ProfileRepository    |
| /profile                 |        |   AtomicReference      |
+--------------------------+        +------------------------+

+--------------------------+
|        SeedData          |   seeds 15 items + 1 profile on start-up
+--------------------------+
```

Each repository owns its own concurrency primitive (`ConcurrentHashMap`
for the pantry, `AtomicReference` for the single-instance dietary
profile). Both the parallel MCP-driven left/right chats in the Vaadin UI
and the synchronous sidebar edits hit the same in-memory state without
any locking ceremony in the handlers themselves.

The thread pool is one virtual thread per request via
`Executors.newVirtualThreadPerTaskExecutor()`, so the server scales to as
many concurrent requests as the JVM is willing to mount and never blocks
a platform thread on I/O.

## Source layout

```
rest-server/
├── pom.xml
└── src/main/java/com/svenruppert/mcp/rest/
    ├── Main.java                bootstrap; forces Locale.ENGLISH
    ├── RestServer.java          HttpServer wiring + shutdown hook
    ├── PantryHandler.java       routes /pantry/**
    ├── PantryRepository.java    pantry storage + adjustQuantity logic
    ├── ProfileHandler.java      routes /profile
    ├── ProfileRepository.java   single-profile storage
    ├── SeedData.java            initial 15 items + 1 profile
    └── Http.java                request/response helpers
```

## Building and running

From the project root:

```bash
./mvnw -pl rest-server -am clean install
./mvnw -pl rest-server exec:java
```

The server logs

```
INFO  RestServer - REST server listening on http://localhost:8080
INFO  RestServer - Seeded 15 pantry items and 1 dietary profile
```

once it is ready. Press `Ctrl-C` to stop; the shutdown hook closes the
`HttpServer` and unblocks the main thread.

The bind port is taken from `com.svenruppert.mcp.common.Ports.REST_SERVER`.
Change the constant in `common` (and rebuild) if you need a different
port; there is no `--port` flag on purpose, because every demonstration
scenario in the root README assumes `8080`.

## API reference

All endpoints accept and return JSON unless stated otherwise. Errors are
returned as `{"error": "human-readable description"}`.

### Pantry

| Method   | Path                          | Body                            | Description                                                              | Status codes                                  |
|----------|-------------------------------|---------------------------------|--------------------------------------------------------------------------|-----------------------------------------------|
| `GET`    | `/pantry`                     | —                               | List every pantry item, sorted by name (case-insensitive).               | `200`                                         |
| `GET`    | `/pantry/{name}`              | —                               | Fetch a single item by name.                                             | `200`, `404`                                  |
| `POST`   | `/pantry`                     | `PantryItem`                    | Create a new item. The `name` field is the primary key.                  | `201`, `400`, `409` (already exists)          |
| `PUT`    | `/pantry/{name}`              | `PantryItem`                    | Replace the entire item; if the body's `name` differs from the path, the path wins. | `200`, `400`, `404`                  |
| `DELETE` | `/pantry/{name}`              | —                               | Remove an item entirely.                                                 | `204`, `404`                                  |
| `PATCH`  | `/pantry/{name}/quantity`     | `{"delta": <number>}`           | Atomically adjust the quantity. Refuses to drop below zero.              | `200`, `400`, `404`, `409` (insufficient)     |
| `GET`    | `/pantry/expiring?days=N`     | —                               | Items whose best-before date is on or before `today + N days`. `N` defaults to `7` and must be `>= 0`. | `200`, `400`             |

Adjusting the quantity is the only mutation guaranteed to be atomic
under parallel writers; it uses `ConcurrentHashMap.computeIfPresent`
internally so a simultaneous `PATCH ... -100` and `PATCH ... -100` on the
same item can never go negative without raising `409`.

### Profile

| Method   | Path                          | Body                            | Description                                                              | Status codes |
|----------|-------------------------------|---------------------------------|--------------------------------------------------------------------------|--------------|
| `GET`    | `/profile`                    | —                               | Read the dietary profile.                                                | `200`        |
| `PUT`    | `/profile`                    | `DietaryProfile`                | Replace the dietary profile in its entirety. There is no `PATCH`.        | `200`, `400` |

The profile is a single-instance resource. There is no list or pagination
because there is only ever one profile per running process.

### Domain types

The full record definitions live in the `common` module; the relevant
JSON projections look like this:

```json
{
  "name": "Tomatoes",
  "quantity": 600,
  "unit": "g",
  "bestBefore": "2026-06-09",
  "category": "Refrigerator"
}
```

```json
{
  "diet": "vegetarian",
  "allergies": [],
  "medicalConstraints": ["low-sodium"],
  "dislikes": ["nuts"]
}
```

`bestBefore` may be absent; Jackson is configured to omit `Optional.empty()`
entirely rather than emit `null`.

### Seed data

`SeedData` populates the repositories with fifteen pantry items and one
dietary profile on every start. The best-before dates are computed
relative to `today` so the *Which foods are about to expire?* scenario
remains demonstrative regardless of when you run the project.

| Item       | Quantity | Unit  | Category     | Best-before (relative to today) |
|------------|---------:|-------|--------------|---------------------------------|
| Flour      | 500      | g     | Pantry       | +180 days                       |
| Eggs       | 10       | piece | Refrigerator | +21 days                        |
| Tomatoes   | 600      | g     | Refrigerator | +5 days                         |
| Mozzarella | 250      | g     | Refrigerator | +10 days                        |
| Basil      | 1        | bunch | Refrigerator | +3 days                         |
| Olive oil  | 750      | ml    | Pantry       | +365 days                       |
| Spaghetti  | 500      | g     | Pantry       | +500 days                       |
| Garlic     | 5        | piece | Pantry       | +30 days                        |
| Onions     | 1000     | g     | Pantry       | +60 days                        |
| Rice       | 1000     | g     | Pantry       | +500 days                       |
| Lentils    | 500      | g     | Pantry       | +500 days                       |
| Yogurt     | 500      | g     | Refrigerator | +14 days                        |
| Carrots    | 800      | g     | Refrigerator | +20 days                        |
| Lemons     | 4        | piece | Refrigerator | +14 days                        |
| Parmesan   | 200      | g     | Refrigerator | +60 days                        |

The default dietary profile is `vegetarian`, low-sodium, no allergies,
dislikes nuts.

## Smoke tests

A handful of `curl` invocations exercise the surface end to end:

```bash
# List everything
curl -s http://localhost:8080/pantry | python3 -m json.tool

# Read a single item
curl -s http://localhost:8080/pantry/Tomatoes

# Items expiring in the next 7 days
curl -s "http://localhost:8080/pantry/expiring?days=7"

# Consume 100 g of tomatoes (atomic)
curl -s -X PATCH http://localhost:8080/pantry/Tomatoes/quantity \
     -H 'Content-Type: application/json' \
     -d '{"delta": -100}'

# Add a new item
curl -s -X POST http://localhost:8080/pantry \
     -H 'Content-Type: application/json' \
     -d '{"name":"Chickpeas","quantity":400,"unit":"g","category":"Pantry","bestBefore":"2026-12-31"}'

# Delete an item
curl -s -X DELETE http://localhost:8080/pantry/Lentils -i

# Read the dietary profile
curl -s http://localhost:8080/profile

# Replace the dietary profile
curl -s -X PUT http://localhost:8080/profile \
     -H 'Content-Type: application/json' \
     -d '{"diet":"vegan","allergies":["soy"],"medicalConstraints":[],"dislikes":["cilantro"]}'
```

Every response is plain JSON with a `Content-Type: application/json;
charset=utf-8` header.

## Implementation notes

### Repositories

`PantryRepository` exposes the usual CRUD methods plus a typed result
record for the quantity adjustment:

```java
public enum AdjustOutcome { OK, NOT_FOUND, INSUFFICIENT }

public record AdjustResult(AdjustOutcome outcome, Optional<PantryItem> item) {}

public AdjustResult adjustQuantity(String name, double delta);
```

The handler maps these outcomes to HTTP status codes (`200`, `404`,
`409`) without ever throwing; this keeps the error path uniform and
removes one common source of accidental 500s.

`ProfileRepository` wraps a single `AtomicReference<DietaryProfile>`.
Reads are wait-free and writes go through `set`, which is sufficient for
the demonstration because there is no concept of partial updates.

### Routing

Each handler dispatches on `method + segments[]`:

```
GET    /pantry                      -> repository.list()
POST   /pantry                      -> repository.create(body)
GET    /pantry/expiring             -> repository.findExpiringWithin(days)
GET    /pantry/{name}               -> repository.find(name)
PUT    /pantry/{name}               -> repository.replace(name, body)
DELETE /pantry/{name}               -> repository.delete(name)
PATCH  /pantry/{name}/quantity      -> repository.adjustQuantity(name, delta)
```

There is no router framework; the handlers parse segments by hand. The
trade-off is deliberate: the file is one screen of code, no annotations,
no reflection, easy to read alongside the corresponding `curl` example.

### Status codes via `HttpStatus`

Every status-bearing call in this module goes through the typed enum
`com.svenruppert.dependencies.core.net.HttpStatus` (from the
`com.svenruppert:core` artefact, same library as `HasLogger`). No raw
integer literal such as `200`, `404` or `409` appears in the handler
code. The three `Http` helpers carry the typed parameter:

```java
public static void sendJson(HttpExchange exchange, HttpStatus status, Object value);
public static void sendNoContent(HttpExchange exchange);                       // HttpStatus.NO_CONTENT
public static void sendError(HttpExchange exchange, HttpStatus status, String message);
```

Call sites read as their intent rather than as RFC trivia:

```java
Http.sendJson(exchange, HttpStatus.OK,        repository.list());
Http.sendJson(exchange, HttpStatus.CREATED,   created.get());
Http.sendError(exchange, HttpStatus.BAD_REQUEST, "Field 'name' is required");
Http.sendError(exchange, HttpStatus.NOT_FOUND,   "Unknown pantry item: " + name);
Http.sendError(exchange, HttpStatus.CONFLICT,    "Pantry item already exists: " + name);
Http.sendError(exchange, HttpStatus.METHOD_NOT_ALLOWED,
        "Method not allowed; allowed methods: " + allowed);
```

`HttpStatus.toString()` returns `"<code> <reason>"` (e.g. `"404 Not
Found"`), which is exactly what shows up in log lines and error
messages — operators never have to look up what a number means.

### Error handling

`PantryHandler` catches three categories of exception explicitly:

* `JsonProcessingException` from Jackson → `HttpStatus.BAD_REQUEST`
  with the original Jackson message.
* `IllegalArgumentException` from the parsing helpers →
  `HttpStatus.BAD_REQUEST` with the argument-validation message.
* Everything else → `HttpStatus.INTERNAL_SERVER_ERROR` with the
  generic `"Internal server error"` message; the stack trace is
  logged through `HasLogger.error(...)` so that the terminal running
  the REST server contains the diagnostic.

`Http.sendError` always serialises an `{"error": "..."}` body and sets
the `Content-Type` header. `HttpStatus.METHOD_NOT_ALLOWED` additionally
sets `Allow:` to the methods the handler accepts for the offending
path.

### Logging

Every emit goes through SLF4J via the `HasLogger` interface from
`com.svenruppert:core`. There is no `static Logger` field anywhere in
the module; the placeholder syntax (`logger().info("Created {}", name)`)
is used consistently. The runtime backend is `slf4j-simple`, configured
through the simplelogger defaults — log level `INFO`, output on
`System.err`, ISO-8601 timestamps.

## What is intentionally not here

* **No database, no persistence.** Every restart re-seeds from
  `SeedData`. Demonstrations are reproducible by construction.
* **No authentication.** The server binds to `localhost`; access
  control is out of scope for a teaching project.
* **No CORS, no TLS.** Adding either would force the demonstration to
  ship a certificate; it does not.
* **No OpenAPI / Swagger artefact.** The API surface is documented in
  this README; a generated spec would not buy anything beyond what is
  written here.
* **No Spring, no Jakarta CDI, no DI framework at all.** All wiring is
  explicit in `RestServer.start()`.

## Where this fits in the bigger picture

```
                       +----------------+
                       |  vaadin-ui     |
                       |  (sidebar)     | -----.
                       +-------+--------+      |
                               |               |  direct REST writes
   tools/call                  |               |  (Pantry + Profile)
+----------------+    JSON-RPC |               v
|  mcp-server    |-------------+        +-------------+
|                |                      | rest-server |  <- you are here
+----------------+   downstream REST    |   :8080     |
                                        +-------------+
```

The Vaadin UI talks to the REST server twice: once directly from the
maintenance sidebar (`PantryClient` and `ProfileClient` in the
`vaadin-ui` module), and once indirectly via the MCP server when the
language model decides to invoke one of the eight tools. Edits in either
path land in the same `ConcurrentHashMap`, which is what makes the
side-by-side comparison view in the UI meaningful: change the pantry,
ask another question, and the right-hand panel reflects the change on
the next turn because `list_pantry_items` reads the same in-memory
store.

## Stopping the server

Press `Ctrl-C` in the terminal running `./mvnw exec:java -pl
rest-server`. The shutdown hook in `RestServer.start` calls
`HttpServer.stop(0)` and the main thread returns from the
`CountDownLatch.await()`.

If the JVM is still alive after `Ctrl-C` (for example, because
`mvn` is wrapping the process), find the listener with
`lsof -i :8080 -t` and send `kill -9 <pid>`.
