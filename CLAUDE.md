# spring-notes

Spring Boot 4.0.5 application targeting Kubernetes deployment via FluxCD HelmRelease.

## Tech Stack

- **Java 25** (toolchain) — temporarily on 25; upgrade to 26 when `native-image-svm 26` is available in the Paketo BellSoft Liberica buildpack ([track here](https://github.com/paketo-buildpacks/bellsoft-liberica/releases))
- **Spring Boot 4.0.5** with GraalVM native image (`org.graalvm.buildtools.native`)
- **Spring Data JDBC** + **Liquibase** (PostgreSQL)
- **Spring Modulith 2.2** — application modules (`notes`, `chat`, `configuration`), verified module boundaries, and the event publication registry that carries events between them
- **Spring MVC** (webmvc)
- **Observability**: OpenTelemetry, Micrometer tracing (Brave bridge), Prometheus, datasource-micrometer
- **Testcontainers**: PostgreSQL + Grafana LGTM stack

## Local Development

### Prerequisites

This project uses **Podman** (not Docker). Before running tests or the app locally:

```bash
# Enable Podman socket (once)
systemctl --user enable --now podman.socket

# Set DOCKER_HOST (add to ~/.bashrc)
export DOCKER_HOST=unix:///run/user/$(id -u)/podman/podman.sock

# Install podman-compose (once)
sudo apt install podman-compose
```

### Running Tests

```bash
./gradlew test
```

`./gradlew test` runs `processTestAot` first, which starts the Testcontainers beans - so without a working container runtime even the container-free tests (unit tests, `ArchitectureTest`, `ModularityTests`, `ModuleDataOwnershipTest`) won't start. To run just those:
`./gradlew test -x processTestAot -x compileAotTestJava -x processAotTestResources -x aotTestClasses --tests '*architecture*'`
(delete `build/generated/aotTestSources` first if a previous AOT run left stale generated sources behind).

Testcontainers is configured with Ryuk disabled (`src/test/resources/testcontainers.properties`) for compatibility with rootless Podman.

### Running the App

```bash
SPRING_PROFILES_ACTIVE=local ./gradlew bootRun
```

The `local` profile (`application-local.yaml`) enables Spring Boot Docker Compose with `podman-compose`. Without it, Docker Compose is disabled (required for CI/AOT). Service definitions live in `compose.yaml` at the project root.

## Architecture

This application follows **Hexagonal Architecture** (Ports and Adapters). Features are the primary unit of organisation — each feature is a self-contained module under the base package `com.broadcom.springconsulting.spring_notes`.

### Package Structure

```
com.broadcom.springconsulting.spring_notes
├── configuration/                        ← cross-cutting Spring configuration
└── <feature>/                            ← e.g. notes
    ├── adapter/
    │   ├── in/
    │   │   └── endpoint/                 ← REST controllers (other types: messaging, graphql, …)
    │   └── out/
    │       └── persistence/              ← DB adapters (other types: messaging, external APIs, …)
    ├── application/
    │   ├── domain/
    │   │   ├── model/                    ← domain model (Java Records; may evolve)
    │   │   └── service/                  ← one service class per use case
    │   └── port/
    │       ├── in/                       ← input port interfaces (UseCase + inner Command record)
    │       └── out/                      ← output port interfaces
    └── configuration/                    ← feature-scoped Spring configuration
```

### Conventions

**Input Ports** (`application/port/in/`):
- One interface per use case, named `<Verb><Feature>UseCase` (e.g., `CreateNoteUseCase`)
- Single method: `execute(Command command)`
- `Command` is an inner record on the interface itself

```java
public interface CreateNoteUseCase {
    Note execute(CreateNoteCommand command);

    record CreateNoteCommand(String title, String content) {}
}
```

The verb-prefixed `Command` name (e.g., `CreateNoteCommand`) keeps commands identifiable when they cross boundaries — important if the system evolves toward event-driven messaging.

**Output Ports** (`application/port/out/`):
- One interface per operation, verb-first, ending with `Port` (e.g., `LoadNotePort`, `SaveNotePort`)

**Domain Services** (`application/domain/service/`):
- One service class per use case, implementing the corresponding interface (e.g., `CreateNoteService implements CreateNoteUseCase`)

**Domain Model** (`application/domain/model/`):
- Java Records to start; may gain behaviour as requirements evolve
- Named after the real-world concept, singular, no suffix (e.g., `Note` not `NoteModel`)

**Input Adapters** (`adapter/in/`):
- Thin — delegate all work to input port interfaces; contain no business logic
- Current types: `endpoint` (REST via Spring MVC) and, in chat, `event` (reacting to another module's published events - see "Modules and the seams between them")

**Output Adapters** (`adapter/out/`):
- Implement output port interfaces; encapsulate the output technology
- Current type: `persistence` (Spring Data JDBC)

**Feature Configuration** (`<feature>/configuration/`):
- Feature-scoped `@Configuration` only
- `@ComponentScan` scoped to the feature's root package — picks up `@Service`, `@Repository`, etc. within this feature only
- `@EnableJdbcRepositories` scoped to the feature's persistence package — limits Spring Data JDBC repository scanning to this feature

**Root Configuration** (`com.broadcom.springconsulting.spring_notes.configuration/`):
- Cross-cutting concerns only (security, observability config, etc.)

### Modules and the seams between them (Spring Modulith)

The hexagon above describes the inside of one feature. **Between** features the rules are Spring Modulith's: every direct sub-package of the root package is an *application module* - `notes`, `chat`, and the cross-cutting `configuration`. By default only a module's base package is visible to other modules; this codebase keeps the hexagon's packages (`adapter`, `application.port`, `application.domain`) as module internals and publishes a deliberate surface through **named interfaces**:

| Module | Depends on | Publishes |
|---|---|---|
| `notes` | nothing (`allowedDependencies = {}`) | `events` - the `NoteEvent` family (`NoteCreated`, `NoteUpdated`, `NoteDeleted`, `ChecklistUpdated`); `api` - `LoadNoteDetailsUseCase`, `LoadAllNoteDetailsUseCase`, `NoteDetails` |
| `chat` | `notes :: events`, `notes :: api` | nothing |
| `configuration` | nothing | nothing (cross-cutting plumbing, e.g. `EventPublicationConfiguration`) |

Each module's `package-info.java` carries the `@ApplicationModule` declaration and a Javadoc describing its surface - read those before changing a boundary. `ModularityTests` runs `ApplicationModules.verify()` (cycles, undeclared dependencies, use of unpublished types), pins the module graph, and writes the generated component diagram and per-module canvases to `build/spring-modulith-docs/`.

**How modules talk**

- **Events (write side).** `NoteEventStoreAdapter.append()` publishes every appended `NoteEvent` in-process, inside the transaction that wrote it. Consumers use `@ApplicationModuleListener` (async, own transaction, after commit). Spring Modulith's event publication registry (`event_publication`, Liquibase `platform-001`) records each delivery durably; a failed one is resubmitted by `EventPublicationConfiguration` (and abandoned after 10 attempts - see `AbandonedEventPublications`) and publications interrupted by a restart are redelivered at startup (`spring.modulith.events.*` in `application.yml`). The registry is restricted to `@ApplicationModuleListener` (`registry-trigger-annotation`); left unset it also records, retries and serialises every plain `@TransactionalEventListener`, such as notes' own `NoteProjectionListener`. Delivery is therefore **at-least-once, asynchronous and not ordered** - listeners must be idempotent and must not assume event order.
- **Read API (read side).** A consumer that needs a note's state calls notes' `api` use cases - never its tables. `ModuleDataOwnershipTest` is a tripwire for SQL in the sources that names another module's tables, because neither Modulith nor ArchUnit can see SQL (it cannot see names assembled at runtime or SQL in resource files). Chat's `adapter.out.notes.NotesModuleAdapter` is the anti-corruption layer: the only place chat's read side touches a notes type, translating `NoteDetails` into chat's own `NoteSource`.
- **Events as notifications.** Chat's listener uses an event only for the note id and then re-reads the note (`SyncNoteIndexUseCase`), so late, duplicate or reordered events converge on the current state. Three things make that safe and must be kept: `NoteIndexLocks` serialises each note's read-then-write (without it a slow earlier handler overwrites a newer index entry - found when running the smoke test locally); the listener runs with `@Transactional(NOT_SUPPORTED)` so each index write has committed before that lock is released (inside a transaction a concurrent delete could miss the uncommitted row); and `NoteProjectionListener` writes notes' read projection `BEFORE_COMMIT`, i.e. atomically with the event, so it is visible by the time any other module is handed a `NoteUpdated`.
- **RabbitMQ is no longer the notes->chat path.** Notes still writes `note_events` and the outbox poller still publishes to the `notes.events` exchange for consumers outside this application, but chat no longer declares a queue or listens to it. **Operational, on deploying this change:** (1) delete the orphaned `chat.note-index` queue and its binding - it is durable and still bound to `notes.events`, so it would otherwise accumulate every note event forever; (2) events still queued in it at cutover are dropped, so a note edited around then can keep a stale index entry - to repair, `TRUNCATE vector_store` once before or at the first start of the new version and the startup backfill re-indexes every note. Rollback is safe: the previous release re-declares the queue and ignores `event_publication`.

**Which test enforces what**

| Rule | Enforced by |
|---|---|
| Inside a module: domain/ports never depend on adapters; adapters don't depend on each other; naming and visibility conventions | `ArchitectureTest` (ArchUnit) |
| Between modules: no cycles, only declared dependencies, only published types | `ModularityTests` (`verify()` + pinned graph) |
| Within chat, only `adapter.in.event` and `adapter.out.notes` may name a notes type | `ArchitectureTest` |
| No SQL against another module's tables | `ModuleDataOwnershipTest` |
| A module's events/api contract, from the producer's side | `NotesModuleEventsTest` (`@ApplicationModuleTest`) |
| Delivery, failure and resubmission, from the consumer's side | `ChatModuleEventsTest` (`@ApplicationModuleTest`) |
| The whole seam through the full context and Ollama | `NotesToChatEventFlowIntegrationTest` |
| The same seam in the native image | `.github/scripts/smoke-test.sh` |

ArchUnit package patterns must be anchored on the full root package (`com.broadcom.springconsulting.springnotes.notes..`), not `..notes..`: chat has a package literally named `adapter.out.notes`.

**Adding a cross-module interaction**: if module A needs something from B, first ask whether it is an *event* (B tells the world something happened - publish it, add it to B's `events` interface) or a *query* (A asks B for state - add a use case to B's `api`). Declare it in A's `allowedDependencies`, never reach into B's internals or tables, and keep the translation to A's own types in an adapter.

### Adding a New Feature

1. Create the package tree under `com.broadcom.springconsulting.spring_notes.<feature>`
2. Define domain model records in `application/domain/model/`
3. Define input port interfaces (with inner `Command` records) in `application/port/in/`
4. Define output port interfaces in `application/port/out/`
5. Implement one service per use case in `application/domain/service/`
6. Implement input adapter(s) in `adapter/in/endpoint/` (thin — call the port)
7. Implement output adapter(s) in `adapter/out/persistence/` (implement the port)
8. Wire everything in `<feature>/configuration/`
9. Add Liquibase changeset(s) in `src/main/resources/db/changelog/`

## Database Migrations

Liquibase changelogs live in `src/main/resources/db/changelog/`. The master changelog is `db.changelog-master.yaml`. Add new changesets as separate files and include them from the master. Per-feature changesets live in `notes/` and `chat/`; `platform/` holds schema that belongs to no single module (currently Spring Modulith's `event_publication` registry table, which mirrors the script bundled in `spring-modulith-events-jdbc` - re-diff on every Modulith upgrade).

## Build

### Native Image (CI)

The CI workflow builds a native container image via Cloud Native Buildpacks:

```bash
./gradlew bootBuildImage
```

Registry credentials are passed as Gradle properties (`-PregistryUrl`, `-PregistryUsername`, `-PregistryPassword`).

### GraalVM reflection gaps (known issue class)

This app has hit GraalVM's native-image reflection gap three times: once for protobuf/OTLP
(`MetricsConfiguration.ProtobufRuntimeHints`), once for Liquibase
(`LiquibaseConfiguration.ChangeRuntimeHints`, added 2026-08-06 to fix a production outage), and
once for the notes event records (`NotesConfiguration.NoteEventRuntimeHints`, added 2026-08-08,
also a production outage). The pattern: something reflectively invokes a method or accessor
GraalVM's default reachability metadata doesn't cover, and the native image throws an
`UnsupportedFeatureError`/`Cannot reflectively invoke method '...'` at *runtime* instead of
failing to build — CI's `test` job never catches this, since it runs on the JVM, not the native
image. Fix by adding a `RuntimeHintsRegistrar` (`@ImportRuntimeHints`) registering the missing
type/method; see any of the three classes for the pattern.

**The general lesson from both outages: verifying a reflection-hint fix means booting the real
native image *and exercising the specific code path* that performs the reflective call** — a
successful app boot proves nothing on its own if the reflective call only happens later, in
response to a request. Both production incidents passed a boot-only smoke test before shipping;
neither would have passed a test that also exercised the actual behavior (a second boot against
an already-migrated database, or an actual note creation through the API).

**Liquibase specifically**: it reflectively calls each `Change`/config class's bean-property
getters to compute a changeset's checksum, and does this on *every* startup to re-validate
already-applied changesets against `DATABASECHANGELOG` — not just when a changeset first runs.
A missing reflection hint can therefore pass a first deploy cleanly (fresh migration takes a
different code path) and then crash-loop on every restart afterward. This is exactly how the
2026-08-06 incident slipped past both CI and the first production deploy.

**Related but distinct failure mode: AOT bean-instantiation defaults, not reflection.** Adding
Spring AI's `MessageChatMemoryAdvisor` (chat feature, 2026-08-11) hit a variant of the same
"works on the JVM, breaks under native image" pattern that isn't a missing reflection hint:
`MessageChatMemoryAdvisor.Builder.build()` throws `IllegalArgumentException: scheduler cannot be
null` when built during AOT-generated bean instantiation in a native image — its default
scheduler resolution (normally falling back to `Schedulers.boundedElastic()`) simply doesn't
survive the native-image build, even though it works every time on the JVM. Worse than a clean
crash: the resulting `BeanCreationException` during context refresh sent this app's shutdown
path into a permanent deadlock instead of exiting, so the native image just hung forever on
every boot with no log output and no crash — `podman ps` showed it as perpetually "Up" while
health checks never responded. It was misdiagnosed as environment/resource-pressure flakiness for
some time before extracting the compiled binary and running it directly under `strace` outside
any container revealed the real (fast, deterministic) stack trace. Fixed in
`chat/adapter/out/ai/OllamaChatAdapter` by passing `.scheduler(Schedulers.boundedElastic())`
explicitly rather than relying on the builder's default. **Lesson: when a native image boots but
never becomes healthy and produces no log output, don't assume it's slow — extract the binary
(`podman cp <container>:/workspace/<AppClassName> ./app`) and run it directly under `strace -f`
to get a real stack trace**, since GraalVM's own SIGQUIT-triggered thread dump support did not
produce visible output in this environment.

(Update 2026-12: chat memory moved from the deprecated `ChatMemory`/`MessageChatMemoryAdvisor` to
Spring AI 2.1 session memory — `SessionAdvisors` + `spring-ai-starter-model-session-jdbc`, tables
`AI_SESSION*` created by Liquibase `chat-004`, conversation id still the owner's JWT subject.
`SessionAdvisors.Builder` also takes an explicit `.scheduler(Schedulers.boundedElastic())` for the
same AOT reason. History is capped by a `TurnCountTrigger(20)` + `WindowCompactionStrategy.lastTurns(10)`
compaction. The old `SPRING_AI_CHAT_MEMORY` table is intentionally left in place for rollback; drop it
in a later changeset. `.github/scripts/smoke-test.sh` runs a real `/chat` round-trip against a fake
Ollama and checks memory survives a restart — that is what verifies this path in the native image.)

(Update 2026-12, Modulith: notes -> chat events are Spring Modulith publications now, serialised to `event_publication` by Jackson and delivered on another thread - the same "works on the JVM, can fail only in the native image, only on first use" shape as the incidents above. `NoteEventRuntimeHints` already registers the four event records, and with the registry restricted to `@ApplicationModuleListener` those are the only types it serialises; `.github/scripts/smoke-test.sh` proves it by creating, updating and deleting a note and checking the change reaches chat's index and the chat prompt. A new `NoteEvent` subtype needs a hint *and* a case in `NoteIndexEventListener`'s switch - the sealed switch makes forgetting the second a compile error.)

(Update 2026-12, Modulith, found by the CI native smoke test: Spring Modulith reflectively calls `ApplicationListenerMethodAdapter.getTargetMethod()` for every published event (`EventListenerMethodMetadata`), which GraalVM does not cover - the first `POST /notes` in the native image returned 500 with `MissingReflectionRegistrationError`. Registered in `EventPublicationConfiguration.ModulithRuntimeHints`; the JVM tests could never see this.)

**When testing a Liquibase reflection fix, you must restart the app at least twice against the
same already-migrated database** — testing only a fresh/first boot will not catch this class of
bug:

```bash
./gradlew bootBuildImage          # builds a local image, no push (omit -Pregistry* / --publishImage)
podman compose up -d postgres     # or your local Postgres, from compose.yaml
podman run --rm --network host --env SPRING_DATASOURCE_URL=... spring-notes:<tag>   # first boot: applies migrations
# stop it, then run the exact same command again
podman run --rm --network host --env SPRING_DATASOURCE_URL=... spring-notes:<tag>   # second boot: re-validates checksums - this is the one that actually exercises the bug
```

`LiquibaseConfiguration.ChangeRuntimeHints` currently covers every `Change`/config class this
app's changelogs use (`CreateTableChange`, `AddColumnChange`, `AddUniqueConstraintChange`,
`CreateIndexChange`, `ColumnConfig`, `AddColumnConfig`, `ConstraintsConfig`). A new changeset
using a different Liquibase `Change` type not in that list may need a new entry.

**NoteEvent records specifically**: `NoteCreated`/`NoteUpdated`/`NoteDeleted` are serialized by
Jackson via a plain `ObjectMapper` call inside `NoteEventStoreAdapter` (event store persistence)
and `NoteEventPublisherAdapter` (RabbitMQ publish) — not an MVC controller signature. Spring
AOT's binding-hint inference only traces JSON types reachable from `@RequestMapping`/
`@ResponseBody` signatures, so it never discovers these, and GraalVM's default reachability
metadata doesn't cover record component accessors for arbitrary application records. The crash
(`Record components not available ... must be included in the reflection configuration`) only
happens the first time one of these records is actually serialized — a boot-only test never
creates a note, so it never hits this path, which is exactly how the 2026-08-08 incident slipped
past verification of the *previous* (Liquibase) fix.

`NotesConfiguration.NoteEventRuntimeHints` uses `BindingReflectionHintsRegistrar` to cover
`NoteCreated`, `NoteUpdated`, and `NoteDeleted`. A new `NoteEvent` subtype, or any other record
serialized via a raw `ObjectMapper` call outside an MVC signature, needs the same treatment.
Verify by booting the real native image and actually creating (or updating/deleting) a note
through the REST API — not just checking that the app starts.

### CI/CD

GitHub Actions (`.github/workflows/build.yml`):
- **test** job: runs on every push and PR against `main`
- **dependency-check** job (in-cluster runner, report-only): OWASP dependency-check against the in-cluster NVD mirror. Mirror settings are loaded from 1Password with `1password/load-secrets-action` (same pattern as dmfrey/home-gitops; only `OP_SERVICE_ACCOUNT_TOKEN` is a GitHub secret): item `spring-notes-gh` in vault `GitHub`, fields `NVD_DATAFEED_URL` (vulnz feed template, `.../nvdcve-{0}.json.gz`), `MAVEN_MIRROR_URL` (Reposilite `/maven`, which also proxies the Spring repos and the Plugin Portal), and `MAVEN_MIRROR_USERNAME`/`MAVEN_MIRROR_PASSWORD` (a Reposilite token: the repo is private). In-cluster jobs resolve dependencies through `.github/gradle/cluster-mirror.init.gradle`; locally, leave both unset and set `NVD_API_KEY` to run `./gradlew dependencyCheckAnalyze` against the public NVD.
- **build-native-image** job: runs on push to `main` only; builds and pushes to GHCR as both `:<git-sha>` and `:latest`

Images are published to `ghcr.io/dmfrey/spring-notes`.

## Deployment

Planned deployment to a Kubernetes cluster via FluxCD HelmRelease. FluxCD configuration lives in a separate repository.