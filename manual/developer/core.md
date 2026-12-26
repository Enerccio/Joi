---
label: The core
icon: stack
order: 768
covers:
  - joi-core
  - joi-server/pom.xml
  - joi-server/src/main/webapp/config/persistence.xml
  - joi-server/src/test/java/com/github/enerccio/joi/CoreSchemaTest.java
verified: dbec7a8
---

# The core and the assistant

The server is two modules, `joi-core` and `joi-server`, and the core has a small one beside it for its wire format. `joi-core` is a JAR with everything a character needs; `joi-server` is the WAR that makes her a personal assistant. Another
application, a roleplay chat for example, is a second WAR on `joi-core`. The decisions are in `DESIGN.md` (*Core and assistant*).

The core is a repository of its own, [joi-core](https://github.com/Enerccio/joi-core), and a git submodule of Joi in the folder `joi-core/`, pinned at a commit like the platform. Its POM has no
parent and its version is its own (`joi-core.version` in Joi's root POM); in Joi's reactor it is a module like the others.

| Module | What is in it |
|---|---|
| `joi-core/protocol` | the wire format of the core (`joi-core-protocol`, plain Java and Gson): the HTTP API's schemas, records and `openapi-core.yaml`, the `.joim` and `.joia` files. Joi's `joi-protocol` extends it (see [The protocol](protocol.md#the-source-of-truth)) |
| `joi-core` | the character (`Joi`), the messages and the chat turn, personas and prompt templates, memories, summaries, privacy mode, profiles, bodies, models, animations, speech, her workspace (the file functions, the PDF reader, the limits, the Files tab), the Vaadin UI of those with their scripts and styles, the HTTP API of the chat and of the body's files, the page of the platform's extensions |
| `joi-server` | nodes, alerts, the web, tasks, the offers of her files to a node, the events told to her, server tools and their permissions, the API of Joi's extensions, and the application: `JoiApplicationInitializer`, `JoiServlet`, `JoiAppShell`, `Main`, the database |

**The core never names a class of the assistant.** The compiler sees to it: `joi-core` does not have `joi-server` on its class path. Both use the packages
`com.github.enerccio.joi.*`, and a package can have classes in both (`domain.service` for example), so look for a class in both source folders. Both are on one class
path, so a package-private member of the core is visible to the assistant's classes of its package; make public what the assistant is meant to use.

## Working on it

A change of the core is a commit in the submodule, on its `master`, and then a commit in Joi that moves the pointer. Start from the newest commit, and push the submodule before Joi, or a clone of
Joi names a commit nobody has:

```bash
git submodule update --init                                   # when Joi was cloned without --recurse-submodules
git -C joi-core switch master && git -C joi-core pull         # a fresh submodule is on no branch
git -C joi-core commit ...                                    # the change, with its tests
git add joi-core && git commit                                # the pointer, in Joi
```

`joi-server` takes `joi-core` from the local Maven repository when it is built alone, so install the core after each change of it:

```bash
mvn test -pl joi-core -Dtest=ChatTurnTest                     # the core's tests, without the assistant
mvn install -DskipTests -pl joi-core                          # after a change in the core: seconds
mvn install -pl joi-core/protocol,joi-protocol                # after a change of its protocol, with the tests of both
mvn test -pl joi-server -Dtest=NodeServiceTest                # the assistant's tests, and Joi's as a whole
mvn jetty:run -pl joi-server                                  # restart it to see a change of the core
```

`mvn test -pl joi-core,joi-server` does both in one run. The install also gives `joi-server` the core's test-jar, with the fixtures its tests share. How the core is tested, on which database and with which application, is in
[Testing](testing.md#the-core-and-the-assistant).

- **The versions in the core's POM:** the platform's, Vaadin's and Spring's are the ones of Joi's root POM: change both. The core's protocol has the core's version, in `protocol/pom.xml`: the two are raised together, with `joi-core.version` in Joi's root POM.
- **Alone:** in a clone of its own the core builds and runs its tests with only the platform in `~/.m2`: `mvn install -f protocol/pom.xml`, then `mvn test`, as its README and its workflow (`build.yml`) do. Nothing of Joi's is needed.
- **Weaving:** the build of each module weaves its own `@Configurable` classes with AspectJ (`spring-aspects`). The core's are ready in its JAR.
- **Frontend:** the core's files are in `joi-core/src/main/resources/META-INF/frontend` (`joi-model-viewer.js`, `joi-lipsync.js`, `styles/joi-styles.css`). Vaadin copies that folder of every
  JAR to `generated/jar-resources` of the application, in development mode and for the production bundle, and finds `@JsModule("./...")` and `@CssImport("./...")` there. The platform's files are in
  the same folder, so `joi-styles.css` imports `./platform-styles.css`. The renderer page of the node and of the phone apps copies the viewer from this folder too, so their builds need the submodule.
- **Styles:** the application's `AppShellConfigurator` names the core's sheet and then its own, each with a `@CssImport`: the later one wins. A sheet that is only imported by another one is not in the list
  Vaadin compares, so the development bundle would not be built again when it changes.
- **Spring:** `META-INF/spring/joi-core-platform.xml` (the platform's services the core uses) and `joi-core-services.xml` (its own), imported with `classpath:`.

## The extension points

A bean of the application that implements one of these interfaces is found by its type. All but `DefaultsProvider` are optional. There is one `DefaultsProvider` and at most one
`EventSink`, `FeaturesProvider`, `ConversationContext` and `DocumentLimit`; of the others there can be several. What has a place (a function source, a tab, a template) says it with a number, and the application does not start when two have the same one.

| Interface | What it adds |
|---|---|
| `defaults.DefaultsProvider` | the built-in texts and values: the master template, the prompts, the personalities and moods. Every application has one |
| `domain.chat.turn.TurnToolProvider` | functions offered in a turn, at a place among the others (see [A chat turn](chat-turn.md#who-offers-her-functions)) |
| `domain.chat.WorkspaceFunctions` | functions for the files of her workspace, after the core's file functions and before the ones for images; several beans in the order of Spring's `@Order`. Joi's is `FileOfferFunctions` (see [Server tools](tools.md#the-workspace-and-the-clipboard)) |
| `domain.documents.DocumentLimit` | how much of a document's text (a PDF of her workspace) is kept; 2 000 000 characters without one. Joi's is `PageDocumentLimit`, the option of the page reader |
| `domain.settings.FeaturesProvider` | which features of the core the application has: privacy mode, one model for every role, tabs it hides, sent messages kept as they were in later prompts. Joi has none: the defaults are Joi's |
| `domain.conversation.ConversationContext` | what the application knows of a conversation: the user's name and profile, whether she has a body in it, its scope of memories and files, messages before the history, the start of her story. Joi has none (see below) |
| `domain.events.EventSink` | takes what happened around her and decides when she is told (see [Events](events.md#reporting-an-event)) |
| `domain.bodies.CharacterStage` | shows her: animations, expressions, a body that changed, mood, stance, privacy (see [Bodies and models](bodies.md#where-she-is-shown)) |
| `domain.summary.ConversationHold` | says that something in a conversation is still open, so a pause is not summarized yet (see [Summaries](summaries.md#the-rules-of-summaryplan)) |
| `domain.persona.PromptFieldContributor` | more prompt templates, in both Templates tabs (see [The UI](ui.md#prompts)) |
| `ui.tabs.JoiDialogContributor` | tabs of her dialog (see [The UI](ui.md#the-tabs-an-application-adds), for the next three too) |
| `ui.tabs.WorkspaceContributor` | tabs of the workspace |
| `ui.tabs.SettingsTabContributor` | tabs of the administration and of User Settings |
| `ui.tabs.SettingsFieldsContributor` | fields among the core's in App settings and in User Settings |
| `ui.jobs.RunsContributor` | what else she does now, in the list of `/jobs` (see [Jobs](jobs.md)) |
| `api.JoiApiRoute` | more calls of the HTTP API, after the authentication (see [The protocol](protocol.md#authentication)) |
| `api.JoiApiOpenRoute` | calls that need no credentials |

## Several conversations

A character has one conversation, or several. A `Conversation` (table `conversations`) is a row an application makes for each of several; its messages and summaries point to it, and the history, the summaries, the watchers and the
cache session of the model are kept apart by it. **Joi has one for each assistant and makes no row**: the conversation of its messages and summaries is null, and the calls without a `Conversation` parameter mean that one. The table is still in Joi's database
(migration V6), since the core's entities name it.

What an application can call for its chat, beside `ChatService.chat`:

- `TurnInput.in(conversation)` says something in one of the conversations, `TurnInput.withFiles(paths)` sends files with the words, and `ChatMessage.madeFilePaths()` are the files she made or changed in the turn
  (see [Server tools](tools.md#the-workspace-and-the-clipboard));
- `ChatService.stop(joi, conversation)` stops the turns of a conversation and keeps what she had already shown as her reply;
- `SummarizerService.takeBack(joi, first)` takes a message and all after it back, with the memories, the summaries and the files that came of them.

Joi's UI and API use none of these.

## A new application

An application on the core is a WAR that depends on `joi-core` (which brings the platform and `joi-core-protocol`) and brings:

- **its shell:** a `WebApplicationInitializer`, a `VaadinServlet`, an `AppShellConfigurator` with `@Push` and the style sheets, and the login route that shows `JoiWorkspace`. The initializer installs the
  `BuildInfo`, starts the Spring context, adds Spring's `RequestContextListener` (the session beans need it) and the platform's `SessionTrackingListener`, and maps `JoiApiServlet` to `/api/*` and the platform's
  `OAuthServlet` (the login of clients) and `HealthServlet`. The list on `/jobs` is a route of the application too, with `AssistantsRunsGrid` in it. Joi's are in `ui/main`;
- **its Spring files:** they import the two of the core and add
  - `annotation-config`, `spring-configured` (without it the `@Configurable` UI classes get no beans), `task:annotation-driven`, `aspectj-autoproxy` with `proxy-target-class` and a property placeholder (the core reads `joi.blender`);
  - the database: the data source, Flyway, the entity manager with the id `em`, and the transaction manager with the qualifier `common` (`datasources-config.xml` is Joi's);
  - the localization, with `JoiLocalizationBundleEN` among its `texts` and its own bundle after it;
  - the platform's `Configuration` with its `databaseSchema` (Joi's is `JoiDatabase.SCHEMA`), `ApiConfiguration`, `ApplicationPoint`, `SessionManager`, `ApplicationInitializer`, and the session scoped `SessionPoint` and `User`;
  - `OsgiServiceImpl`, when it loads extensions (the model providers): Administration → Extensions is empty without it.

  The smallest set, without extensions, is `core-application-config.xml` in the test resources of `joi-core`;
- **its persistence unit and its migrations:** `config/persistence.xml` lists the platform's and the core's entities (`Conversation` too, also when the application has one conversation), and the application's own Flyway history makes their tables, the ones
  `V1__platform.sql` and its followers make in Joi (without the assistant's tables). The core has no migrations: when an entity of the core changes, every application on it adds one. The tables without the assistant's, in one file, are the
  database of the core's tests (`core-test-migration/V1__core.sql` in its test resources), which `CoreSchemaTest` of `joi-server` keeps equal to Joi's;
- **a `DefaultsProvider`:** it gives a subclass of `JoiDefaults` with the application's own texts, since Joi's speak of a personal assistant;
- **its name:** `META-INF/build-info/build-info.properties` (the name and the id, from which the data folder and the prefix of the settings come);
- **the build:** the AspectJ, Vaadin and WAR plugins as in `joi-server/pom.xml`.

`CoreApplicationTest` of `joi-core` runs such an application, without a WAR (see [Testing](testing.md#the-core-and-the-assistant)).
