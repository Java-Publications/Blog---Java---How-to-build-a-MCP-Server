# common

Shared library used by every other module in this project. The `common`
module deliberately contains no behaviour beyond what is structurally
required to keep the three runtime processes — the REST server, the MCP
server and the Vaadin UI — agreeing on the same domain vocabulary, the same
JSON serialisation rules and the same well-known network ports.

It is the smallest module in the build and the only one that does not
expose an executable `Main` class.

## Maven coordinates

| Property      | Value                          |
|---------------|--------------------------------|
| Group ID      | `com.svenruppert.mcp`          |
| Artifact ID   | `common`                       |
| Version       | `1.0.0-SNAPSHOT`               |
| Java release  | 26                             |
| Packaging     | `jar`                          |

Other modules depend on it directly:

```xml
<dependency>
    <groupId>com.svenruppert.mcp</groupId>
    <artifactId>common</artifactId>
</dependency>
```

## Contents

```
common/
├── pom.xml
└── src/main/java/com/svenruppert/mcp/common/
    ├── DietaryProfile.java   shared record - diet, allergies, constraints, dislikes
    ├── PantryItem.java       shared record - one pantry entry
    ├── Json.java             central Jackson ObjectMapper configuration
    └── Ports.java            port + base-URL constants for every process
```

Every type in the module is final, immutable and free of framework
dependencies beyond Jackson Databind and the project's `HasLogger`
contract (the latter is not used in `common` today but every consumer
module relies on it being available transitively, so the dependency is
declared at the parent level).

## Domain records

### `PantryItem`

```java
public record PantryItem(
        String name,
        double quantity,
        String unit,
        Optional<LocalDate> bestBefore,
        String category
) {

    public PantryItem {
        if (bestBefore == null) bestBefore = Optional.empty();
    }

    public PantryItem withQuantity(double newQuantity) {
        return new PantryItem(name, newQuantity, unit, bestBefore, category);
    }
}
```

`name` is treated as the primary key by both the REST repository and the
MCP tool handlers. The compact constructor normalises a `null`
`bestBefore` to `Optional.empty()` so that callers can interchangeably
hand in `null` or an explicit `Optional` without producing inconsistent
records.

`withQuantity` is the only mutating helper. It is used by the REST
quantity-adjustment endpoint to produce a new record with the same
identity but a different stock level, preserving the immutability of the
original instance.

### `DietaryProfile`

```java
public record DietaryProfile(
        String diet,
        List<String> allergies,
        List<String> medicalConstraints,
        List<String> dislikes
) {

    public DietaryProfile {
        allergies          = allergies          == null ? List.of() : List.copyOf(allergies);
        medicalConstraints = medicalConstraints == null ? List.of() : List.copyOf(medicalConstraints);
        dislikes           = dislikes           == null ? List.of() : List.copyOf(dislikes);
    }
}
```

The compact constructor defensively copies the three list fields and
substitutes empty immutable lists for `null` inputs. Consumers therefore
never have to worry about external code mutating the lists they hold a
reference to, and serialisation/deserialisation through Jackson is
symmetrical without any custom logic.

`diet` is a free-form string in the demonstration (`"omnivore"`,
`"vegetarian"`, `"vegan"`, `"pescatarian"` and any custom value the user
types in the sidebar). The Vaadin UI supplies a curated drop-down of the
standard options, but the record itself imposes no enumeration.

## JSON helper — `Json`

A single static accessor returns a process-wide, thread-safe Jackson
`ObjectMapper` configured exactly the same way in every module:

```java
ObjectMapper mapper = Json.mapper();
```

The configuration is fixed and intentionally narrow:

| Setting                                             | Reason                                                       |
|-----------------------------------------------------|--------------------------------------------------------------|
| `JavaTimeModule` registered                         | Enables `LocalDate`/`Instant` support out of the box.        |
| `Jdk8Module` registered                             | Allows `Optional<T>` to be serialised correctly.             |
| `WRITE_DATES_AS_TIMESTAMPS` disabled                | Produces ISO-8601 strings (`"2026-06-04"`) rather than epoch numbers, which is what every MCP tool description states. |
| `FAIL_ON_UNKNOWN_PROPERTIES` disabled               | Allows the Vaadin UI to evolve its DTOs without breaking the REST contract for older clients. |
| `JsonInclude.Include.NON_ABSENT` as default         | An empty `Optional<T>` produces no JSON property at all, which keeps responses compact and avoids `"bestBefore": null` noise. |

A second factory method, `Json.newMapper()`, returns a fresh mapper with
the same configuration. The Vaadin walkthrough view uses it to attach
`SerializationFeature.INDENT_OUTPUT` without mutating the shared instance.

> The shared mapper is intentionally process-wide. Jackson's
> `ObjectMapper` is documented as thread-safe **after** configuration is
> complete; mutating the global instance at run time would violate that
> contract.

## Network configuration — `Ports`

```java
public final class Ports {
    public static final int REST_SERVER = 8080;
    public static final int MCP_SERVER  = 8090;
    public static final int VAADIN_UI   = 8888;

    public static final String REST_BASE_URL = "http://localhost:" + REST_SERVER;
    public static final String MCP_BASE_URL  = "http://localhost:" + MCP_SERVER;

    public static final String OLLAMA_BASE_URL = "http://localhost:11434";
    public static final String OLLAMA_MODEL    = "llama3.2";
}
```

Centralising the constants here means:

* No magic numbers in any other module; should a port move, a single
  change in `common` propagates everywhere.
* The README of the root project, the troubleshooting tables, the
  smoke-test `curl` invocations and the actual server bootstraps all
  read from the same place. There is no risk of documentation drifting
  out of sync with code.
* The Vaadin UI's `OllamaClient` is preconfigured against
  `http://localhost:11434` because that is the default Ollama bind
  address; `OLLAMA_MODEL` is the initial selection that the model
  drop-down presents until the live `/v1/models` response replaces it.

## Conventions exemplified

The `common` module is also the smallest piece of code that demonstrates
all of the project-wide conventions:

* **Immutable records** for every data carrier — see `PantryItem`,
  `DietaryProfile`.
* **No Spring, no Jakarta EE.** Only Jackson Databind is on the classpath
  (plus the JSR-310 and JDK 8 modules that come with it).
* **English everywhere** — identifiers, field names, JSON property
  names, log messages, comments.
* **No magic numbers** — ports live as constants in this module
  (`Ports.REST_SERVER`, `Ports.MCP_SERVER`, ...). HTTP status codes
  live as constants in
  `com.svenruppert.dependencies.core.net.HttpStatus`, sourced from the
  `com.svenruppert:core` artefact (same library that provides
  `HasLogger`). Neither `200` nor `404` may appear as a literal in
  handler or client code; the typed enum carries name, RFC reason
  phrase and family predicates (`isSuccessful()`, `isClientError()`,
  `isServerError()`).
* **Optional, not null** for absent values; the Jackson configuration
  keeps these out of serialised JSON entirely so absent fields never
  appear in responses.

## Building

The module is built as part of the multi-module reactor. From the project
root:

```bash
./mvnw -pl common -am clean install
```

`install` puts the resulting JAR into the local Maven repository, which
is what the downstream modules expect when they declare a
`<dependency>` on `common`.

There are no tests; the records and constants are exercised through the
downstream modules whose integration tests cover them indirectly.

## Things that intentionally do not live here

* No HTTP server code, no client code — `common` must depend on
  Jackson only, so that consumers can pick their own HTTP transport.
* No Vaadin code — `common` must not pull a UI framework into the REST
  and MCP servers.
* No `Main` class — `common` is a pure library module.
* No logging — `common` does not emit log output itself; it leaves that
  to consumers. The shared `HasLogger` interface lives in
  `com.svenruppert:core`, not in this module.

## Versioning

The module is versioned in lock-step with the rest of the project
(`1.0.0-SNAPSHOT` at the time of writing). A bump here implies a
rebuild and republish of every other module, because the records'
binary layout is part of the public API of the REST and MCP servers.
