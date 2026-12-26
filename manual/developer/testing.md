---
label: Testing
icon: beaker
order: 690
covers:
  - joi-core/src/test
  - joi-server/src/test
  - joi-node/src/test
verified: 474d461
---

# Testing

Tests boot the real Spring configuration on SQLite with a fake model server: no network and no API key. Run the classes you touched, not the whole
suite.

The build sets the platform's `StaleSaves` to fail in tests (the system property `joi.staleSaves`; the platform's settings start with the application's id, `joi`, and its test folder is `joi.test.home`; in
`joi-core`'s tests the id is `coretest`): a save of an entity from a copy read before the row was saved again
throws there (in production it only logs). Change such a copy through its service's `update(entity, change)`.

```bash
mvn test -pl joi-core -Dtest=ChatTurnTest                     # the core alone
mvn install -DskipTests -pl joi-core                          # after a change in joi-core or its tests, before joi-server's
mvn test -pl joi-server -Dtest=NodeServiceTest                # the assistant, and Joi as a whole
mvn test -pl joi-node
mvn -Pfx test -pl joi-node -Dtest=LineOutputTest
```

The tests in `joi-node`'s `fx` package compile and run only with `-Pfx`, as the JavaFX app they test (the pom excludes them
otherwise, `testExcludes`). CI runs `mvn test` without the profile, so they do not run there.

The test classes of a module share one application in each of the two test JVMs (the same database and the same in-memory state), so a test that looks at everything (the administrator's list of what the
assistants do, a count of all animations) can fail depending on which classes ran before it: on CI the order is the file system's, here it is another. Run the whole suite
in alphabetical order to find such tests (`mvn test -pl joi-server -Dsurefire.runOrder=alphabetical`, the same for `joi-core`), and let a test look only at what its own user created.

## The base class

Tests extend the platform's `PlatformTestBase` (from llm-vaadin-commons' test-jar, so install it after each submodule bump) and start
`META-INF/spring/test-application-config.xml` of the module's test resources: Joi's wiring in `joi-server`, the smallest application on the core in `joi-core`. It gives `login()`, `loginAdmin()`, `createUser()`, `loginAs(user)`, `createAI()`, and
`llm`, a `MockLLMScenario`: queue the replies the fake model sends with `MockLLMResponse` (text, reasoning, tool calls) and read what it was sent with
`MockLLMRequest`.

A test of a chat turn creates an assistant (`joiService.create`), gives her a chat model from `createAI()`, queues replies and calls `chatService.chat`. Listeners
registered on the turn must be unregistered after the test: the chat service is shared.

## The core and the assistant

Each module of the server has its own tests (see [The core](core.md)). `joi-core`'s run without the assistant on the class path; `joi-server`'s test the assistant and what the two do together. What a test needs of the
assistant decides where it goes: one that names a task, a node, an alert, a file she offers, a queued event or an extension of Joi's is `joi-server`'s, as is one that starts all of Joi; any other is `joi-core`'s. A test class is in one module
only; where both have something to check about the same thing there are two (`JoiCleanupTest` and `AssistantCleanupTest`, `AssistantsRunsTest` and `TaskRunsTest`). After a change that touches the border, run
`CoreApplicationTest`, `ToolsGoldenTest` and `CoreSchemaTest`. The core's tests are in its repository (the submodule `joi-core`) and run from Joi's root with `-pl joi-core`, or there alone.

**The application of the core's tests** is `core-application-config.xml` (see `CoreApplicationTest` below) with three beans of the tests:

- `CoreDefaultsProvider`: the core's built-in texts, `JoiDefaults`, as they are;
- `RecordingEventSink`: keeps what the core reports. `eventSink.of(joi)` gives it, oldest first, with the kind, the text, the payload and the key; what a transaction that was rolled back reported is not in it;
- `RecordingStage`: what a character is asked to do and told of. It is empty for a test that says nothing; `stage.show(joi, count)` puts her on that many places, and `stage.of(joi)` lists the calls.

**The fixtures** both modules use are in `joi-core`'s test-jar, a dependency of `joi-server`'s tests: `ApiFixtures` (a call of the API and its answer, the answers to a list of calls, the schema check), `TestCharacter` (a body for her), `UnityFixtures`, `VrmaTestFiles`,
`SpringBonesTestFiles`, `AIPartAccess`, `PromptTemplatesTestBase`. The test-jar has no `test-application-config.xml` and no `build-info.properties`: those are each module's own. Install `joi-core` after a change of a fixture, too.

**The database of the core's tests** is made by one Flyway migration of the test resources, `core-test-migration/V1__core.sql`, with the entities in `core-test/persistence.xml`: the tables of the platform and the core, none of the
assistant's. It is written from Joi's database after all its migrations. **`CoreSchemaTest`** in `joi-server` migrates both and compares every table (columns with their types and defaults, keys, references,
indexes, the start of the sequences) and the lists of entities, so the core is always tested on the tables Joi has. The tables of the assistant are listed in the test; a new table that is not listed there is taken as the core's.
After a migration that changes a table of the platform or the core, write the file again and read its diff:

```bash
mvn test -pl joi-server -Dtest=CoreSchemaTest -Djoi.core-schema.write=true   # fails on purpose
mvn install -DskipTests -pl joi-core
mvn test -pl joi-server -Dtest=CoreSchemaTest
```

The file is in the submodule `joi-core`, so it is committed there. A new entity of the platform or the core goes into both persistence units by hand.

The extension points of the core are tested with an application that has something on them and with one that has nothing: `TurnToolProvidersTest`, `EventSinksTest`,
`CharacterStagesTest`, `TabContributorsTest`, `JoiApiRoutesTest`, `PromptFieldsTest`, and the hold and the contributor in `SummarizerTest` and `AssistantsRunsTest`. What Joi has on them is tested in `joi-server` (`QueuedEventSinkTest`, `TaskHoldsSummaryTest`, `TaskRunsTest`, `TabOrderTest`, `ToolsGoldenTest`).

**`CoreApplicationTest`** starts an application on the core with none of the optional extension points, and checks that every bean of it comes from `joi-core`: `META-INF/spring/core-application-config.xml` (in the core's test resources) has the core's two Spring files and
what every application brings (the database, the localization, the configuration), and `roleplay-application-config.xml` adds defaults of its own. A character with a body
answers a turn with exactly the core's functions, and her dialog, the workspace, the administration and User Settings open with the core's tabs. Its context lives beside the one
of the other tests, so the test puts back what a context keeps for the whole JVM (the `@Configurable` aspect, the recorder of the jobs, the extension service) when it is done.

**`ToolsGoldenTest`** keeps the functions the model is given as they are, since they stand first in the prompt the model server caches. It runs a turn with
every source of functions on (a node, the workspace, an extension's function and task, her body, the web, ...) and compares their order and their full
definitions with `domain/chat/tools-golden.json`; a second turn at another time has to give the same. After a change that is meant, write the
file again and read its diff:

```bash
mvn test -pl joi-server -Dtest=ToolsGoldenTest -Djoi.golden.write=true
```

That run fails on purpose, so the test never passes by writing. Run it again without the property. `CoreToolsGoldenTest` does the same for the core's functions alone (`core-tools-golden.json`, written with
`mvn test -pl joi-core -Dtest=CoreToolsGoldenTest -Djoi.golden.write=true`). `ToolsGoldenTest` sets the zone of the alerts to
Europe/Prague, because `set_alert` names the server's zone. A new source of functions (a `TurnToolProvider`) is switched on in the test's `setUp`.

**`AssistantApiTest.everyCallIsAnsweredByItsRouteOrIsNotFound`** has what the API says to every call of the core and the assistant and to calls that do not exist (`api/api-routes.txt`),
with a key that writes, one that only reads and without credentials. `JoiApiTest.everyCallOfTheCoreIsAnsweredByItsRouteOrIsNotFound` has the core's calls alone, where the assistant's are not found (`api/core-api-routes.txt`).

**`PromptTemplatesTest`** has every prompt template with the attribute it is stored in, its label and its place in both Templates tabs, `CorePromptTemplatesTest` the core's alone.

**`TabOrderTest`** has the captions of the tabs of her dialog, the workspace (with an extension's), the administration and User Settings, in their order, `CoreTabOrderTest` the core's alone.

## What is tested where

Most folders are in both modules; `git ls-files '*/PrivacyTest.java'` says where a class is. Only `joi-server` has `domain/node`, `domain/alerts`, `domain/extensions`, `domain/web` and `ui/tools`, only `joi-core` has
`domain/animations`, `domain/bodies`, `domain/persona`, `domain/summary` and `domain/workspace`.

| Folder | What |
|---|---|
| `crud` | every entity's repository and ownership |
| `api` | the HTTP API (`JoiApiTest` and `BodyApiTest` in `joi-core`; her tasks and the tools approved ahead of time in `AssistantApiTest` of `joi-server`), every answer checked against the schemas (with the platform's json-schema-validator 3: a `SchemaRegistry` that maps the schemas' ids to the classpath); the auth (keys, scopes, no auth) is in `JoiApiTest` (the OAuth endpoints and pairing offers are the platform's and tested there), also the version it reports, the history's `summarized` and `toolImages` and its limit, and the cache key `X-Session-ID` per user, model, assistant and action (also checked for a summary in `SummarizerTest`); the administration calls and the administration scopes of a key in `JoiAdminApiTest` (OSGi is a `Proxy` stand-in put into `JoiAdminApi` with `ReflectionTestUtils`) |
| `domain` | services, privacy mode (`PrivacyTest`: the switch, a private turn, what an external model and a private one with the mode off see, her function, private memories, the two passes of a summary and a roll-up, a private model with a shorter context (a day cut for it, a roll-up in parts, the history summarized for the private chat model in privacy mode, and at once when the mode is turned on), the edit, an image seen only by a private model, her private animations and the end of a private stance; her private files kept from an external model and marked when she writes in the mode in `PrivateFilesTurnTest`; the private versions of her body's descriptions in `ModelAppearanceTest` and `BodyOutfitsTest`, the private texts in the `.joim` in `JoimServiceTest` and the mark in the `.joia` in `JoiaTest`; private tools: the chain of the mark in `ToolPermissionTest`, a private web tool offered and named only in privacy mode in `DirectWebToolsTest`, a private tool's task failing outside it in `WebTasksTest`, also a task in privacy mode on the private deep reasoning model and one failing without a private model; the private model of each role along the chain in `PrivacyTest`, a node's `privateOnly` tool in `NodeServiceTest`, the Privacy select in `ToolsUiTest`, and the node's marks in `joi-node`'s `PrivateToolsTest`, the next turn's prompt starting as the last one's did so the model server's cache holds), the turn (`ChatTurnTest`, also a turn that fails after some rounds, a round skipped after a gesture, and a kept tool replayed in the next prompts while one that only did something is not; the node's `keepResult` in `NodeServiceTest`, an extension's `keepResults` in `ExtensionPointsTest`), the web tools (against fake servers: `FakeWeb`; her own search in her turn in `DirectWebToolsTest`, also a page in full in its turn and a note later, read again from the store and with `recall_web_result`, and the cache by words and its minutes; the blocks and notes alone in `WebResultsTest`), what her stage is told in a turn (`CharacterOnStageTest`), events (a new outfit that joins the waiting event in `NewOutfitsEventTest`), the administrator's purge of an assistant and her rows (`service/JoiCleanupTest`, with an event that waits in `AssistantCleanupTest`), conversion (`ModelConversionTest` and `AnimationConversionTest` need Blender), the speech call's one more try (`service/impl/TtsLeaseRetryTest`: which failures of a lock step are tried again) |
| `domain/node` | `NodeServiceTest` drives the node WebSocket through a fake transport, checking every frame against the schemas (also a phone that starts again within its window: not greeted, what it had gathered told on the new connection, and its tools kept in her prompt in the same place while it is away, a call meanwhile answered that it is away; after the window, a desktop node and the window off: greeted; also two nodes in two profiles: the part and the outfit frame change the node's profile only and only its nodes get the `body` event, and a turn the server starts goes to the node used last; also the `mood` frame after the manifest, a mood change by the user and `set_mood`; the `stance` frame through her turns, a gesture refused while she holds it, to a node that connects later, ended by her and by the user; the greeting as one turn with the summary due and what waited, and with a Looking Glass frame that came while it waited; her turn on a node offers the functions of her workspace; the pictures of a tool result shown to a multimodal model (kept with her message and deleted with it), and described for one that is not; `set_expression` sending the `expression` frame) |
| `domain/animations` | `StanceLogTest`: the ledger of her stances (the last first, at most five, said with fixed times and reasons) |
| `ui/dialogs/joi` | the parts of the Joi dialog (`JoiMemoriesPartTest`, `JoiChatsPartTest` (also the live card of a turn held by the mock model: "is thinking", then the reasoning and reply as they stream, through a `UI` that runs `access` at once; a message sent from the tab spoken on a fake `/tts` server: its clip kept, the card's play button; the speech server on this machine needs an administrator's login), `JoiAnimationsPartTest`, `JoiSummariesTest`, `JoiFilesPartTest`: the dialog opens with no error, `JoiEventsPartTest`: her upcoming events oldest first, one deleted, another assistant's refused); `MessagePromptViewerTest`: a turn's stored prompt under its roles (her functions first), her history newest first without the notes, the prompt info and history dialogs open |
| `ui/workspace/parts` | `PersonaAndSettingsTest` also checks the boxes of each role's model in privacy mode (only private models of the role), shows a panel an extension registers in `UserExtensionContainer` in User Settings → Extensions, and takes it away when it is unregistered |
| `ui/jobs` | `AssistantsRunsTest`: what the assistants do now (the second list of `/jobs`), her tasks in it in `TaskRunsTest`; the job log is checked in `ChatTurnTest` and `SummarizerTest` with `Jobs.addSink` (never `Jobs.reset()`) |
| `domain/workspace` | `WorkspaceTest`: a workspace per assistant and per scope, the file functions, the administrator's limits, ownership, the admin panel, private files (what a public view and the functions show and refuse, the access of a model, the marks following moves, copies and deletes; the lock of the Files tab in `JoiFilesPartTest`), the name a sent file gets, the files a turn made; the task writing a file is in `WebTasksTest`, the clipboard offer through a fake node in `NodeServiceTest` |
| `domain/alerts` | `AlertTimeTest` (pure: when, the JSON, the arguments against a schema) and `AlertsTest` (her alerts end to end: the `tools` of two turns at different times are the same, for the model server's cache, and the stored prompt keeps them first; set, listed and removed in her turns, refused, going off with an extension's function and leaving an event, denied meanwhile, a reminder once, the real timer, one missed while the server was down, an extension's `setAlert`, the Events tab); see [Alerts](alerts.md) |
| `domain/extensions` | `JoiExtensionsTest`: an extension of Joi (a proxy) through the loader; `ExtensionPointsTest`: its settings, its tools under the chain, a function that runs as a task, its data on her, `asUserOf` and an event it tells her (queued without a node), its hooks called through `JoiApi.handle` without credentials and her dialog's panel of her own settings with her hook addresses; the plugins test themselves against fake servers (`MarginaliaBooksExtensionTest`, `LingoUsageExtensionTest` with its alerts, `NomdExtensionTest` with nomd's signed webhooks); no OSGi framework in tests (profile `test`) |
| `domain/summary` | the pure logic of the summaries (`SummaryDaysTest`, `SummaryPlanTest`, `SummaryQueueTest`): no database, no clock. `SummarizerTest` in `domain/service` runs the whole thing with the fake model (also: a summary is a job; the context bounds the history with auto summaries off; the shares of the context are settings, so a huge context is not filled; a turn that would overfill the context summarizes first and tells her with its words, one that fits is not held up); the minute tick is off in tests (`joi.summary.tick-seconds` 0), so a test calls `check(joi)` |
| `ui` | dialogs and parts, driven without a browser |
| images | `ChatImagesTest` (pure: formats, EXIF, scaling, limits), `ChatImageApiTest` (the upload, a multimodal model gets the same data URLs in later prompts, the describer's note once, her own deep reasoning model as the describer when the user's settings have none, `no_vision`, limits, deleting), the say with an image in `NodeServiceTest`, the compose row, the pictures of her tools with her reply and the summarized messages faded in `JoiChatsPartTest`; the node's `NodeSocketTest`, `ServerClientTasksTest` (also the chat's images cached and the history's window) and `UnixSocketTest`; the app's `ImagePreparerTests` and `ChatModelTests` |

`joi-node`'s tests: `browser/BrowserCompanionTest` runs the native host between a fake Firefox and the node's socket, `harness/BrowserToolsTest` the browser tools through it (their tiers, the choices of `setBrowserTier`, Allow for session across sites, `read_page` and `page_screenshot` with the stricter turn after them; both skipped on Windows), `harness/HarnessTest` runs the harness on a home and a node home in a temporary folder (the tiers, `..` and links, denied paths and the node's home, the session, the audit, a policy that cannot be read, real commands with their timeout and cancel; skipped on Windows where it needs links or `sh`), `renderer/RendererServerTest` runs the renderer's server against a fake page (the play message with its face, her eyes and mood, an expression she shows, her voice for the mouth), `fx/LineOutputTest` runs her voice's output line on fake lines (a healthy one, one on a device that is gone, a stop while it is stuck), `fx/BrowserInputTest` checks how her pane's mouse, scroll and pinch become the events Chromium takes (a drag, the buttons and keys held, a scroll's pixels and their rest, a pinch as a wheel with Control), `voice/` tests the voice input: `UtteranceDetectorTest`, `VoiceInputTest` and `VoiceModelsTest` (a download against an HTTP server of the test) with no model or microphone, and `SherpaVoiceTest` with the real models on a recording, skipped unless `JOI_VOICE_TEST_HOME` and `JOI_VOICE_TEST_WAV` are set (see [Voice in](voice.md)), `local/UnixSocketTest` runs `UnixHttp` and `UnixWebSocket` against a server of its own on a Unix socket, `ServerClientLocalTest` the local sign-in against a fake one,
`LocalModeTest` and `NodeInstanceTest` (with a second JVM that holds the lock). `joi-desktop`'s `DesktopLauncherTest` (the launcher's options, places and Jetty base) runs with
`mvn test -Pfx,desktop -pl joi-desktop`, which needs `joi-server` (the WAR) and `joi-node` installed in `~/.m2` (it is part of `package` in the reactor, and `-DskipTests` there skips it).

`CoreSchemaContractTest` in `joi-core/protocol` checks the core's records and `openapi-core.yaml` against the schemas, and the `.joim` and `.joia` containers have their tests there. `SchemaContractTest` in
`joi-protocol` checks the records of both modules, the enums and the AsyncAPI document against each other, `OpenApiTest` that Joi's `openapi.yaml` has every call of the core (see [The protocol](protocol.md#the-source-of-truth)).

The platform's own tests belong to llm-vaadin-commons: do not run them from here.
