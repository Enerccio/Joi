---
label: Extensions
icon: plug
order: 743
covers:
  - joi-server/src/main/java/com/github/enerccio/joi/extensions
  - joi-server/src/main/java/com/github/enerccio/joi/domain/extensions
  - joi-core/src/main/java/com/github/enerccio/joi/ui/extensions
  - joi-server/src/main/java/com/github/enerccio/joi/ui/extensions
  - joi-server/src/main/java/com/github/enerccio/joi/ui/workspace/ExtensionTab.java
  - joi-server/src/main/java/com/github/enerccio/joi/ui/workspace/ExtensionTabs.java
  - joi-server/src/main/java/com/github/enerccio/joi/ui/tools/ExtensionSettingsPanel.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/tools/ApprovableTool.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/templates/ExtensionTaskTemplateData.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/templates/ExtensionEventTemplateData.java
  - joi-server/src/main/resources/META-INF/spring/extensions-config.xml
  - joi-extensions
  - llm-vaadin-commons-extensions
verified: d14f979
---

# Extensions

The user side is in [Extensions](../user/extensions/index.md) and [Managing extensions](../user/administration/extensions.md). The mechanism is the
platform's, as in Marginalia: OSGi (Felix) bundles from the `extensions` folder of the data folder, loaded at the start and at runtime. Joi wires
it and adds an API of its own.

## What the platform does

`OsgiServiceImpl` starts the framework when the root context is refreshed, installs every JAR of the folder, verifies it (`ExtensionVerifier`,
a report `<jar>.valid` or `.invalid` next to it), starts the bundle and looks for the `ApplicationExtension` it registered as an OSGi service. It
gives each extension its own log (`createLogger`), a `.STOPPED` flag, a SHA-256 of the JAR, and calls the beans that implement
`ExtensionRegistrations` to remove what the extension registered when it is unloaded. The bundle sees every class of the server (the framework is
started with boot delegation `*` and the web application's class loader as parent), so it imports nothing and embeds only the libraries it alone
needs.

Joi's part: `extensions-config.xml` (the `OsgiServiceImpl` bean, in the profile `!test`: the pom sets `spring.profiles.active=test` for the tests,
which have no framework), `ExtensionServiceImpl` (in `joi-core-platform.xml`) and the tab `ui/extensions/ExtensionsPanel` (Administration →
Extensions, after Marginalia's).

## The extensions that come with Joi

The model providers (`anthropic`, `google-genai`, `grok`) and the prompt history (`prompt-history`) are the extensions of the platform,
**llm-vaadin-commons-extensions**, a submodule of Joi (`llm-vaadin-commons-extensions/`, packages `com.github.enerccio.llmc.extensions.*`, version 2.0.0).
They use the platform only, never Joi's classes, so one JAR works in any application on the same platform. Each is a Maven module of packaging
`bundle` (`maven-bundle-plugin`: the activator, `Embed-Dependency` for the provider's SDK); `joi-extensions/pom.xml` lists the ones Joi ships as
modules. Their symbolic names and extension ids are those of the copies Joi had (0.1.0), so an installation keeps its AIs and the 2.0.0 JARs
replace the old ones. Never edit them from here: bump the submodule. `mvn package -pl llm-vaadin-commons-extensions/anthropic` builds one (and runs
its tests); the submodule has more (`gemma4toolsfix`, `name-generator`, `name-provider`, `place-provider`, `chinese-localization`), which Joi does
not ship but can load. An extension is compiled against the platform of its submodule: after a bump that changes the platform's API (in
the audit of November 2026 `ExtensionService` moved from `domain.service` to `extensions`), the JARs already in an installation's
extensions folder no longer load and are installed again from the new build. The Docker build makes the ones Joi ships (`docker compose -f joi-extensions/docker-compose.yml run --rm extensions`, see [Building](building.md)).

A provider is an `ApplicationExtension` that registers an `ExtensionAIFactory` with `InferenceServices.registerExtensionFactory`: the AI dialog then
offers the type *Extension* (`ExtensionAI`), see the platform's `extensions` package.

### Places in the UI

An extension of the platform names no class of Joi: it puts what it shows into the platform's registries of places, two beans of
`joi-core-platform.xml`:

- `UserExtensionContainer`: panels of the user's settings. Joi shows them in User Settings → **Extensions** (`UserSettingsPart.createExtensions`,
  the platform's `UserExtensionAccordion`, which follows the registry while it is shown). The prompt history's panel is one.
- `InferenceScopeActions`: buttons next to a run of a kind of inference (`InferenceSession.AGENT`...). Joi has no runs of agents, so it shows no
  `InferenceScopeActionBar`: an action for another kind would need one where that work is shown.

The prompt history keeps the requests of a browser session in memory (`SessionPoint.getPluginData`), found on the thread that starts a request.
Her turns, summaries and tasks are not in it, even a turn started in the Chats tab: they run in the background with `ApiRequestAttributes`,
as the API's turns do, which have no browser session (the extension then logs "The request has no session" at debug and skips it). Only the
requests the page makes on its own thread are listed. What was sent for each of her messages is stored with it anyway
(`MessagePrompt`) and shown by Joi itself: see [the Chats tab](ui.md).

The fourth, `marginalia-books`, is an extension of Joi (see [below](#marginalias-books)). It compiles against the server: `joi-core`, a JAR, and `joi-server`, which attaches its
classes as `joi-server-<version>-classes.jar` (`attachClasses` of the WAR plugin), which `mvn install -pl joi-server` puts into the local
repository, and the module takes both as `provided` dependencies (the second with the classifier `classes`). So build it after installing them:
`mvn install -DskipTests -pl joi-core,joi-server && mvn package -pl joi-extensions/marginalia-books`. The Docker build and `server.yml` do that order.

## The API of Joi's extensions

`com.github.enerccio.joi.extensions` (in `joi-server`; the bundle sees it and the core's classes by boot delegation, whichever module they are in, so there is no API JAR yet):

| Type | What it is |
|---|---|
| `JoiExtension` | extends `ApplicationExtension`; the bundle registers an instance as that service. `onJoiLoad(bundle, context)` registers what it adds, `onJoiUnload` lets go of what it holds |
| `JoiExtensionContext` | `owner()`, `log()`, `bean(Class)` (any bean of the server), `offerTools`, `keepResults(String...)` (the functions whose calls and results stay in her history), `addWorkspacePart`, `onTurnEvent`, `declareTool`, `offerTask`, `declareSettings`, `settings(Joi)`, `addHook(ExtensionHook)`, `hookPath(Joi, name)`; for an extension that acts by itself: `asUserOf(Joi, Callable)`, `data(Joi)` / `saveData(Joi, JsonObject)`, `assistantsWithData()`, `tell(Joi, kind, text, payload)`, `setAlert(Joi, when, note, function, arguments)` |
| `ToolProvider` | `tools(Joi)` returns `FunctionDefinition`s (`FunctionDefinition.dynamic`), asked at the start of every turn; Joi calls `tools(Joi, ExtensionTurn)`, which gives `tools(Joi)` unless the provider was made with `ToolProvider.withTurn((joi, turn) -> ...)`. Offer the same functions, descriptions and schemas every turn (the model server's prompt cache): one with nothing to work on fails with a message |
| `ExtensionTurn` | the turn a provider offers to: `privateTurn()`, and `images()`, the images the user sent her (`Image(number, sentAt, words, file)`: the JPEG as `ChatImageService` keeps it), numbered as her `list_chat_images` numbers them, so she names a picture the same to every function. Read it in a function's handler, never to change what is offered. `ExtensionTurn.NONE` outside a turn |
| `ExtensionPart` | a tab of the workspace: `key`, `caption`, `create`, `shown` |
| `ExtensionTool` | a tool under the chain of permissions: `function` (`[a-z][a-z0-9_]*`, the key of its settings), `label`, `description`, `fallback` (its built-in default). An `ApprovableTool`, as `ServerTool` is |
| `ExtensionTask` | a function that runs as a task: `tool()`, `description()`, `parameters()` (the JSON Schema of her call), `offered(joi)`, `check(arguments)`, `question` / `title`, and `prepare(joi, arguments)`, which gives the `Work`: the guidance for the template, the functions of the stronger model, how many rounds of calls it has |
| `ExtensionSettings`, `ExtensionSetting` | the settings an extension asks for: a caption, a description, fields (`text` or `secret`, by key) |
| `ExtensionHook` | an address another application calls (a webhook), one per assistant: `name()` (`[a-z0-9_-]{1,40}`), `label()`, `description()`, `handle(joi, Call)` → `Answer(status, text)`; `Call(method, headers, query, body)` with the raw body. See [Hooks](#hooks-webhooks) |
| `ExtensionConfig` | the settings in force for an assistant: `value(key)`, `has(key)`, `from()` (whose place each value came from); secrets in the clear, never in `toString` |

`domain/extensions/JoiExtensions` keeps what was registered, by owner (the symbolic name of the bundle): it is the `ExtensionRegistrations` bean, so
`unregisterAll(owner)` removes the providers, the tabs and the turn listeners when the extension is unloaded, stopped, replaced or fails in
`onJoiLoad`. It is one `TurnToolProvider` of her turns (see [A chat turn](chat-turn.md#who-offers-her-functions)): its `collect` adds the functions of every `ToolProvider` (one that throws is left out, a name already taken
is not offered) and gives each the turn: `JoiExtensions.turn(event)` asks `WorkspaceTools.sentImages(joi, access, now)` (the images of the message being answered, then those of the last 200 messages, at most 12, no private message's outside a private turn) only when a function reads `images()`. `JoiExtensionLoader` is the `OsgiService.ExtensionListener` that calls `onJoiLoad` / `onJoiUnload` for an extension that is a
`JoiExtension`, with a context bound to the owner. `JoiWorkspace.create` adds the tabs of the loaded extensions after the user's settings
(`ExtensionTabs`, a `WorkspaceContributor`, each an `ExtensionTab`, key `ext:<owner>:<key>`); one loaded later shows in the next workspace. The services check their user as usual: call them in
a request scope (a turn, a page).

### Tools under the chain of permissions

`ApprovableTool` (`domain/tools`) is what the chain decides on: `function()`, `fallback()`, `description()`. `ServerTool` is one, `ExtensionTool`
is one; `ToolPermissionService` (`chain`, `effective`, `config`), `ToolMetadataService` (`find` / `edit`, also by a plain key) and
`WebTaskService` (`submit`, `autoApprove`, `autoApproved`, `tool(function)`) take it. Its settings are a `ToolMetadata` under its function name,
as a server tool's, so the permission rows (`ToolPermissionsPanel`: the server's tools, then `JoiExtensions.declaredTools()`), the standing
approval ("approve all", `AutoApprovedDialog`, the API's `auto-approved`) and the task's `TaskInfo.description` (kept on the task as
`toolDescription`, so it is there after the extension is gone) work for both. `declareTool` refuses a name a server tool or another extension has.

In `JoiExtensions.collect` a function of a `ToolProvider` whose name is declared is offered only when `effective` is `ALLOW`: a function of her
turn cannot wait for the user, so Ask leaves it out as Deny does. A function that should ask is a task. A declared tool marked private (see [Server tools → Private tools](tools.md#private-tools)) is offered only in a
private turn (`ToolPermissionService.offered`).

### Functions that run as tasks

`offerTask` declares the task's tool and keeps the task. `ExtensionTasks` (a `TurnToolProvider`, as `WebTools`) offers each one that is not
denied, not private outside a private turn (`ToolPermissionService.offered`), and is `offered(joi)`; the description gets the sentence that it runs in the background. Her call is checked (`check`), a call with the same
arguments that is still on its way is answered as such, else `WebTaskService.submit(joi, tool, question, null, title, argumentsJson, null)` makes
the `JoiTask` (`arguments`, `toolDescription`: extended attributes, no migration): `QUEUED` when allowed, `WAITING` when it asks, approved at once
by a standing approval. All of the task's life is the web tasks' (approve, deny, cancel, the transcript, the notes, one event when it ends).

`WebTaskServiceImpl.execute` runs a task whose tool is not a `ServerTool` through `ExtensionTaskRunner`: the extension's `prepare` on the task's
thread (the user's request scope, so `settings(joi)` works), the template `AssistantPromptField.EXTENSION_TASK_PROMPT` (`ExtensionTaskTemplateData`:
`today`, `question`, `tool`, `guidance`; a field of `Joi`, `JoiUserSetting` and `AssistantDefaults.extensionTaskPrompt`, in both Templates tabs), and the
loop `TaskLoop` (`domain/chat`, shared with `WebResearch`: rounds of the model and its calls, the last round without functions) with
`work.maxCalls() + 1` rounds. Its answer is the result. A task whose extension is not loaded when it runs fails with "not loaded".

### Settings

`declareSettings` keeps the extension's `ExtensionSettings`; `ExtensionSettingsService` (`domain/extensions`) keeps the values as a `ToolMetadata`
under `ext:<symbolic name>` in each place (APP, USER, JOI): the texts in its `config`, the secrets protected in its `secrets`
(`ToolMetadataService.setSecret`), only declared keys. `resolve(joi, owner)` takes each field from the first place that sets it, the assistant's,
the user's, the administrator's (a secret that cannot be revealed, of another installation's key, counts as not set). `save` with a secret of null
keeps it, blank removes it; `clear` empties the place. The checks are a tool's: administrators write APP, a user their USER, an owner her JOI.
`ExtensionSettingsPanel` (in `ToolsPanel`, Administration → Tools and User Settings → Tools) shows a section per extension that was loaded when the
page was made. Her dialog's Tasks tab (`JoiTasksPart`, *Extension settings*, shown when an extension asks for settings) has one of `ToolScope.JOI`,
`load(joi)`: it writes her own place, and under each section the addresses of the extension's hooks for her (read only, selected on focus).
A field not set in the panel's place shows what is in force from the places after it (`resolve`, its `from`): a text field the value
as its placeholder, every field the helper `HELP_EXTENSION_SETTING_FROM_USER` / `_APP`; a secret only that one is there, never its value.
Secret fields have `autocomplete="new-password"`: the browser fills a saved password into a field marked `off`, and Save would store it.

### Hooks (webhooks)

`addHook(hook)` gives the extension an address that another application calls, one per assistant:
`<server>/api/v1/hooks/<symbolic name>/<hook name>/<her uuid>` (`JoiExtensions.hookPath`; `context.hookPath(joi, name)` gives the path). The
server's address in her dialog is the API's public address (`joi.api.public-url`, Administration → API), else the one the browser used.
`JoiApi.handle` hands `/api/v1/hooks/...` to `AssistantApi`, a `JoiApiOpenRoute`, before the authentication: no credentials, the hook checks the call itself (a signature with a secret
of its settings). `JoiExtensionLoader.callHook` finds the hook (`JoiExtensions.hook(owner, name)`) and the assistant (`JoiService.find(uuid)`, not
deleted; any user's), and runs `handle` in the scope of her user (`asUserOf`), so `settings(joi)`, `data` and `tell` work there. No hook, no
assistant, a path of other than three parts, her user gone: 404 alike. A hook that throws: logged in the extension's log, answered 500 with no
detail. Its answer is `text/plain`. The servlet reads at most 1 MB of body (`JoiApiServlet.MAX_BODY_BYTES`). A name used twice by the same
extension, or not `[a-z0-9_-]{1,40}`, is refused; `unregisterAll` removes the hooks.

A hook answers quickly (the sender waits and may retry): slow work, such as telling her, goes to a thread of the extension.

### Acting by itself: data, the user's scope and events

An extension that does something on its own (a timer, a watcher) has no turn and no page, so no request scope. `asUserOf(joi, work)` runs the
work in the scope of the user the assistant belongs to (an `ApiRequestAttributes` of her owner, the scope before it current again
afterwards), as the summarizer's and the web tasks' workers do.

`data(joi)` / `saveData(joi, json)` keep the extension's own data on the assistant: a `JsonObject` under the extension's symbolic name in
`Joi.attributes` (the dynamic extended attributes: no table, no migration, in her backups), written through `JoiService.update` so what was
saved since is not put back; null or empty removes the key. `assistantsWithData()` lists every assistant, of every user, that has data of the
extension (`JoiService.findAll`, not in a scope): what an extension times again when it is loaded.

`tell(joi, kind, text, payload)` tells her something: the text goes into the template `AssistantPromptField.EXTENSION_EVENT`
(`ExtensionEventTemplateData`: `source`, the caption of the extension's settings or its symbolic name, and `report`; `AssistantDefaults.extensionEvent`
marks it as data, in both Templates tabs as *Extension reports*). Then as the server's own events (`WebTaskServiceImpl.report`): `NodeService.tell`
with the cause `events_waited` (with a null cause the gathered turn would be `part_switched`), else a `QueuedEvent` of the kind
`AssistantEvents.extension(owner, kind)`, `extension.<symbolic name>.<kind>` (the kind `[a-z0-9_]{1,40}`), with the payload. `QueuedEventPlan` tells
such events as they came (dropped after a week, as any). Call it in her user's scope: rendering reads the user's settings.

`setAlert(joi, when, note, function, arguments)` sets one of her [alerts](alerts.md) (`AlertService.add` without the check that the function
is offered now): an extension times nothing itself. In her user's scope.

An extension that needs more (tabs of the assistant's dialog, prompt sections) is not served yet: those extension points are added when
one is needed, and are additions to the context.

## Marginalia's books

`joi-extensions/marginalia-books` (`com.github.enerccio.joi.extensions.marginalia`, symbolic name `marginalia-books`; user side in
[Marginalia's books](../user/extensions/marginalia-books.md)). It embeds nothing: the JDK's `HttpClient`, the server's Gson and Jackson.

- `MarginaliaBooksExtension.onJoiLoad`: the settings (`url`, the secret `apiKey`), the tools `marginalia_books` and `marginalia_read_part`
  (both Allow) with a `ToolProvider` that offers them only when both settings are set, and the task `ReadBookTask` (`marginalia_read_book`, Ask).
- `ReadPart`: `marginalia_read_part(book, part?, offset?, length?)` in her turn: without a part `list-parts`, with one `get-part`; an offset or a
  length takes the paged form, which names the branch too (blank: the active one); the length is clamped to 6 000 (Marginalia's page). 90 s at most.
- `MarginaliaClient`: Marginalia's API (`<url>/api/v1`, `/api/v1` added when missing, http or https only), the key in the `Authorization` header
  only. `books()` (`GET books`, without `all`: Marginalia leaves out the books marked *Only in the extended API*), `books(true)` (`?all=true`);
  the folder is `folderPath`, else `folderName`, else `folder` (older Marginalia); `book(nameOrUuid)` (uuid, else the name ignoring case, else
  the one name that contains it, in the default list, then in all of them; otherwise an error with the names);
  `readOnlyCommands()` (`GET commands`, only `readOnly`; the arguments' schema from `openapi.json` with the key, `paths["/books/{book}/commands/<name>"]
  .post.requestBody...properties.arguments`, else made from the forms, a `oneOf` for several); `run(book, command, arguments)` (`wait` 30 s, a `202` run followed every
  second with `GET runs/<id>`, stopped with `DELETE` when cancelled or after 5 minutes; the result cut at 40 000 characters). Errors are
  `MarginaliaException` with what Marginalia said (401: a new key, 403: the scope READ).
- `ReadBookTask.prepare`: the book, the read-only commands as functions named after them (`[A-Za-z0-9_-]`, unique, at most 64; a command with
  several forms (`oneOf`, as `get-part` has) gets one object with the properties of all its forms, required only what every form requires, and
  its forms named in the description: with "any arguments" a model guessed the names and wasted calls), each running on that book, and the guidance (the book, the list of commands, "find your way first").
  16 rounds of calls.

Writing (`WRITE`) is not built: the plugin never runs a command that is not `readOnly`.

## LingoLLM's usage

`joi-extensions/lingollm-usage` (`com.github.enerccio.joi.extensions.lingollm`, symbolic name `lingollm-usage`; user side in
[LingoLLM](../user/extensions/lingollm-usage.md)). It reads LingoLLM's HTTP API (its manual → HTTP API: `GET languages`, `GET usage?days=`,
`GET languages/<uuid>/usage?days=`, the notes under `languages/<uuid>/notes`) with a key of scope `READ`, and `WRITE` for writing notes;
it embeds nothing: the JDK's `HttpClient`, the server's Gson and Jackson, the
nothing of Spring.

- `LingoUsageExtension.onJoiLoad`: the settings (`url`, the secret `apiKey`, caption *LingoLLM*), the tools `lingollm_profiles`,
  `lingollm_usage`, `lingollm_notes` and `lingollm_write_note` (all Allow) with a `ToolProvider` that offers them only when both settings are set,
  then `moveAlerts`: the alerts an older version kept itself in its data on her (`{"alerts": [{"id", "cron", "note"}]}`) become hers
  (`context.setAlert(joi, cron, note, "lingollm_usage", {"days": 1})`, see [Alerts](alerts.md)) and the key is dropped from its data.
- `lingollm_usage(days?, profile?)`: `days` 1 to 366, 7 by default; a profile is found by uuid, name or language (`LingoClient.profile`, as
  Marginalia's books are). `UsageText` writes the JSON as short lines: the counts that are not zero, the login streak, for more than a day the
  days that had anything.
- `lingollm_notes(action, profile, category?, id?)`: `list` (`GET notes`, `?category=`; title, category, id, changed, the first 200 characters
  of the text) and `read` (`GET notes/<id>`, the text whole). `lingollm_write_note(action, profile, id?, title?, category?, text?,
  forLessonPlanner?)`: `write` (`POST`, a title required), `change` (`PATCH` of the fields given; an empty text is sent as `null`, which clears
  it) and `delete` (`DELETE`, LingoLLM's trash; the note is read first for its title). The category is checked against `GRAMMAR`, `WORDS`,
  `OTHER` before LingoLLM is called. `LingoClient.send` makes every call; a 403 of a write says the key needs `WRITE`.

**LingoLLM's webhooks.** LingoLLM POSTs events to a user's webhooks (LingoLLM's developer manual → Webhooks; the platform's
`WebhookSender` signs and retries them). The extension adds the hook `webhook` (`LingoWebhook`) and two settings: the secret `webhookSecret`
(LingoLLM shows it once) and the text `webhookEvents` (the types she hears of, commas or spaces, `summary.*` for a prefix; all when empty).
The webhook needs only its secret: no address or key, and her functions do not change with it.

- `LingoWebhook.handle`: 405 for anything but POST, 403 without a secret, 401 when `X-Lingollm-Signature` is not
  `sha256=<hex HMAC-SHA256(secret, X-Lingollm-Timestamp + "." + raw body)>` or the timestamp is more than 5 minutes off, 400 for a body that is
  not an event with an id and a type. An id seen before (the newest 5000, per assistant) is answered 200 and dropped, as are `ping`, a type it
  does not know, an envelope of another `version` and a type she is not set to hear of. The others go to one thread (`lingollm-webhook`).
- `study.answered` comes once per card. The answers wait until none came for 3 minutes (`ANSWERS_QUIET`, at most 30 minutes from the first,
  `ANSWERS_LONGEST`) and are told as one event of kind `studied`, the study session; any other event tells the waiting answers first, and the
  unload tells them too. The other types are told one by one, kind = the type with `_` (`lesson_finished`, `summary_weekly`...).
- `WebhookText` writes the texts, facts only. A session: per profile, the answers and how many right, where they were given when not all in
  the Study tab, the items answered wrong (10 named), and the SRS moves counted from `levelBefore` / `levelAfter` (`LEVELS`, LingoLLM's order):
  started, up, down, burned. A lesson: its title, kind, items and exercises right; a test: score, questions, the level of a grade test; a
  translation: score, the sentences' verdicts, LingoLLM's summary (1500 characters); a synchronization; the reviews due and new items per
  profile; the streaks at risk; the week per profile. A profile is its name and its language, or the language alone.

## nomd

`joi-extensions/nomd` (`com.github.enerccio.joi.extensions.nomd`, symbolic name `nomd`; user side in [nomd](../user/extensions/nomd.md)). It talks to
nomd's HTTP API (`/api/v1`, nomd's `nomd-protocol/openapi.yaml` and schemas) with a key of the scope `read`, and `write` for everything that
changes; it embeds nothing (the JDK's `HttpClient`, the server's Gson and Jackson). nomd needed no change: its API for the phone apps has all of it.

- `NomdExtension.onJoiLoad`: the settings (`url`, the secret `apiKey`, caption *nomd*), the tools below (all Allow), and one
  `ToolProvider.withTurn` that offers all six in every turn, set up or not: `client(joi)` fails the call with where to set it up.
- `nomd_foods(action, query?, kind?, id?, barcode?, limit?)`: `search` (`GET foods/search?q=&limit=`, 10 by default, 25 at most), `list`
  (`GET foods?kind=`, the user's own, 100 shown), `read` (`GET foods/<id>` with `GET catalog` for the nutrients' names and units), `barcode`
  (`GET foods/barcode/<code>`), `catalog`. Every food line carries its id, energy and macronutrients per 100 g (per unit of a supplement), its
  portions with their keys, what was logged last, and whether it is a database's (`own` false).
- `nomd_write_food(action, id?, name?, kind?, brand?, category?, notes?, barcodes?, unitName?, portions?, defaultPortion?, nutrients?)`:
  `create` (`POST foods`), `change` (`PUT foods/<id>`, the fields given), `delete` (`DELETE foods/<id>`, nomd's trash, read first for its name).
  `nutrients` is an object of codes and values (`{"energy": 120}`), sent as nomd's `[{code, value}]`. The description tells her never to invent
  values (nomd's own principle).
- `nomd_write_recipe(action, id?, name?, category?, notes?, ingredients?, finalWeight?, servings?)`: `POST recipes` / `PUT recipes/<id>`;
  `servings` becomes a portion *1 serving* by count. The answer is the recipe whole as nomd computed it.
- `nomd_diary(day?, allNutrients?)`: `GET days/<day>`: entries by meal group with entry and food ids (`[planned]` before a planned one), the
  count and energy of the planned entries (nomd's totals and budget include them as the plan, so the energy reads *eaten and planned*), the
  country of the day when not the user's, exercise, the budget, the totals (the main nutrients, all with `allNutrients`), the water against its
  goal as nomd's water bar counts it (`NomdText.water`: `water.amount` drunk, plus the water in food, `water.food` or else the totals' `water`
  nutrient, plus `water.estimated` when nomd sends it). A day is `today`, `yesterday`, `tomorrow` or a date; today is nomd's (`NomdClient.today`: the `today` of a day, as nomd's day may start
  after midnight). The day's `cheat` (`DayCheat`) is told by `NomdText.cheat`: its own cheat meal (going over is intended, `over` so far, the
  7 days after pay it, `until`), or the one before that lowers it (`deficit`, `repay`, `remaining`; `budget.budget` is already lowered), and
  `blockedBy`.
- `nomd_log(action, day?, mealGroup?, planned?, entries?, entry?, amount?, portion?, time?, water?, cheat?, repay?)`: `add` (`POST days/<day>/entries` per
  entry, with `planned` when asked; nomd plans whatever is on a day after the user's today, and the answer says *Planned* by what came back;
  when one fails after another was logged the answer says which), `change` (`PUT entries/<id>`; `planned: false` is eaten, `true` planned
  again), `eaten` (`POST entries/<id>/eaten`: eaten at the time now; an entry of a later day stays planned and the answer says so),
  `remove` (`DELETE entries/<id>`), `water` (`PUT days/<day>` with `waterAdd`, millilitres, negative to take off), `cheat` (`PUT days/<day>` with `cheat`), `repay`
  (`PUT days/<day>` with `cheatRepay`, kcal, 0 clears it); nomd's 409 (another cheat meal in the way, nothing to repay, a finished day) is
  told to her as it is. Its description tells her to set a cheat meal or repay only when the user asks, and to
  mark a planned entry eaten rather than log it again.
- `nomd_analyze(action, text?, images?, day?, mealGroup?)`: `meal` posts one user message with the words and photos to `assistant/log` (the
  answer's proposal is shown with food ids, amounts and portion keys; nothing is logged, she logs it with `nomd_log` once the user agrees);
  `label` posts to `assistant/foods`, which creates the foods. `images` are numbers of `ExtensionTurn.images()` (the label takes 1 when none
  is named), at most 4. `NomdClient.sendMessage` writes the body to a temporary file, the JPEGs streamed through `Base64.getEncoder().wrap`,
  and sends it with `BodyPublishers.ofFile`: a photo is never held whole in memory. Calls of `assistant/` wait 300 seconds, the others 60.
- `NomdText` writes nomd's JSON as short lines (a food read whole also with the user's `aiDescription`, `basedOn` of the user's own version
  of a database's food, and `carbsWithoutFiber`); `NomdClient.exchange` makes every call and words the errors (401 a new key, 403 the scope
  `write` or a database's food, 404, 409 nomd's model missing or blind).

Not built: exercise, measurements (weight), targets, statistics, reviews, the recipe assistant and the day's evaluation of nomd's model; each
is a call of nomd's API already.

**nomd's webhooks.** nomd POSTs events to a user's webhooks (nomd's `openapi.yaml` → `webhooks`, the schemas `WebhookEvent`, `WebhookData` and
the rest). The extension adds the hook `webhook` (`NomdWebhook`) and two settings: the secret `webhookSecret` (nomd shows it once) and the text
`webhookEvents` (the types she hears of, commas or spaces, `diary.entry.*` for a prefix; all when empty). Set per assistant in her dialog, the
user's or the administrator's for what she leaves empty.

- `handle`: POST only (405); no secret: 403; `verify` checks `X-Nomd-Signature: sha256=<hex HMAC-SHA256(secret's UTF-8, X-Nomd-Timestamp + "." +
  raw body)>` (compared with `MessageDigest.isEqual`, hex in any case) and a timestamp at most 5 minutes from now: 401 with the reason (logged at
  info, never the secret). Not JSON, no id or type: 400. Then 200 at once, for: an id seen before (`<her id>/<event id>`, the newest 5 000 kept in
  memory; nomd sends the same id at each retry, with a new timestamp and signature), a version other than 1, `ping`, a type not known, a type
  she is not set to hear of. The others are handed to a single thread (`nomd-webhook`) and answered 200.
- On that thread, first, the **actor**: nomd gives a change made by a call of its API or MCP server the credential that made it (`actor.key`, a uuid).
  For `diary.entry.*`, `hers` (as her user, `asUserOf`: her settings are read on the worker) compares it with her own key's uuid, which `NomdClient.keyId` reads from `GET /me` (`key.uuid`) once per address and
  key of her settings (kept in memory under a SHA-256 of both, so a new key asks again) and drops the event: she logged it herself, through
  `nomd_log`. No actor (the web app), another key (a phone's login too), an unset extension, or a `/me` that fails: told. Other
  types are never dropped: what follows from her change (the budget passed) she did not see happen. Needs nomd with `WebhookActor` (nomd's
  `openapi.yaml`); an older nomd sends no actor and she hears of everything. A device's token changes at each refresh, so it is only her
  key (made in nomd's settings) that is recognised.
- Then: entries (`diary.entry.added` / `changed` / `deleted`) wait for the next of the same assistant: 45 seconds after the last, 3
  minutes after the first at most (`ENTRIES_QUIET`, `ENTRIES_LONGEST`), then one event of the kind `diary_entries`. Any other event first tells
  the waiting entries, then itself, of the kind of its type with `_` (`diary_day_finished`, `budget_exceeded`...). `tell` runs in `asUserOf`; the
  payload is `{"events": [the envelopes]}`. `onJoiUnload` tells what waits (`drain`) and stops the thread.
- `WebhookText` writes the texts: facts only (what was logged or planned, an entry event with `planned` told as planned, not eaten; the
  day's totals against the budget and the macros' targets, the water against its goal (`diary.day.finished`, `targets.short`: `water` drunk, plus `waterFood` and `waterEstimated` when nomd sends them, as its water bar counts it), the evaluation
  (Markdown, 4 000 characters at most; `diary.evaluation.ready` of a finished day, `diary.evaluation.unfinished` of a day still open, told as so far), the cheat meal (`diary.cheat.changed`, `NomdText.cheat`; the
  `cheat` of `diary.day.finished` and `budget.exceeded`, where going over on the cheat day is told as intended; `cheatMeal` of an entry,
  `cheatMeals` of the week), the measurement, the week's averages and weight), kcal and grams as nomd sends them, a value nomd left
  out left out. Her functions are the same with or without the webhook (the prompt cache).

## Tests

`ExtensionPointsTest` loads a proxy extension through the loader for the new points: settings along the chain with a protected secret (kept,
removed, refused for an unknown key or a user writing the administrator's, kept over an unload), the Tools pages' panels, a declared function
offered only on Allow (the user's Deny and Ask, the administrator's ceiling, a name taken), and a task end to end with the fake model (waits,
approved, the stronger model gets the template, the guidance and the extension's function, she is told once without the chapter; bad arguments,
denied, its extension gone). `marginalia-books` has its own tests against `FakeMarginalia` (a `com.sun.net.httpserver` server on localhost):
`MarginaliaClientTest` and `MarginaliaBooksExtensionTest` (a proxy of `JoiExtensionContext`), no Spring. `ExtensionPointsTest` also checks the
data on an assistant, `assistantsWithData`, `asUserOf` and `tell` queuing an event while no node is connected, and the hooks: called through
`JoiApi.handle` with nobody logged in, in her user's scope with her settings, 404 for another hook, assistant, extension, path or a deleted
assistant, 500 without detail for one that throws, gone after an unload; a name taken or bad refused; her dialog's panel showing her address
(the user's none) and keeping her own settings before the user's. `lingollm-usage` has
`LingoUsageExtensionTest` against `FakeLingo` (the JSON of LingoLLM's manual): the functions, the notes (write, list by category, read, change and clear the text, delete, a missing title, a wrong category, an
unknown note; a key of `READ` only reads them and is refused a write), and the alerts of an older version moved to hers once; `LingoWebhookTest`
signs its calls with the platform's own `WebhookSender.sign`: no secret, another secret, a stale timestamp and a GET refused; an id sent again
told once; ping and an unknown type tell nothing; answers in a row told as one session before a lesson; only the chosen types; the texts of each type. `nomd` has `NomdExtensionTest` against `FakeNomd` (an in-memory nomd with its JSON): the same definitions in every turn, set up or not and with or without images; foods searched, listed, read, by barcode; foods and recipes written (a read-only key refused, a database's food refused); a day logged, read, changed; photos sent by number and compared byte for byte with what nomd decoded; and the webhook: `FakeNomd.delivery` signs an envelope as nomd's
`WebhookSender` does, the hook refuses another secret, a changed body, a timestamp 10 minutes off either way, no signature, a GET and a missing
secret; an id sent again is told once; ping, an unknown type and an unknown field tell nothing; entries in a row become one event, told before a
day finished; only the chosen types are told; the texts of each type.

`JoiExtensionsTest` runs an extension (a proxy of `JoiExtension` with a proxy bundle) through the loader: a function she calls, a tab, a turn
listener, removal on unregister, an extension that fails to load, one that breaks another's functions, and a `ToolProvider.withTurn` whose function reads the images of this message and an earlier one, numbered as `list_chat_images`. The framework itself is not started in the
tests; the three providers have their own tests in their modules (fake servers). Loading a JAR into a running server is checked by hand: see the
Docker guide.
