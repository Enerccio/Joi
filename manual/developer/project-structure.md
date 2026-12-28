---
label: Project structure
icon: file-directory
order: 770
covers:
  - joi-core/src/main/java/com/github/enerccio/joi/domain
  - joi-server/src/main/java/com/github/enerccio/joi/domain
  - joi-core/src/main/resources/META-INF/spring
  - joi-server/src/main/resources/META-INF/spring
  - joi-server/src/main/webapp/config/persistence.xml
verified: 1e50487
---

# Project structure

## Modules

See the [Developer guide](index.md). The server's Java is under `com.github.enerccio.joi`, in two modules: the core in `joi-core` (a git submodule), the assistant in `joi-server`
(see [The core](core.md)). A package can have classes in both.

## Packages of the server

| Package | What is in it |
|---|---|
| `api` | `JoiApiServlet` and `JoiApi` (the HTTP API with the core's calls), `JoiApiRoutes` (every `JoiApiRoute` and `JoiApiOpenRoute`), `AssistantApi` (the assistant's calls), `JoiAdminApi` (the administration calls), `NodeEndpoint` (the node WebSocket); the credentials, `ApiConfiguration` and `ApiAccess` are the platform's |
| `defaults` | built-in texts and values: `JoiDefaults` (the core's prompts, `PersonalityDefault`, `MoodDefault`), given by the application's `DefaultsProvider` (`JoiDefaultsProvider`), and `AssistantDefaults` (the assistant's prompts) |
| `domain.model.impl` | the entities (below) |
| `domain.repository`, `.impl` | repository interfaces and their `Jpa*Repository` classes |
| `domain.service`, `.impl` | service interfaces and `*ServiceImpl` (`PrivacyService`: privacy mode, see [Privacy mode](privacy.md); `JoiWorkspaceService` and `PrivateFiles`: her workspace and its private marks, see [Server tools](tools.md#private-files)) |
| `domain.chat`, `.turn` | the chat service, `ChatImages` (an image of the user made ready; `ChatImageService` keeps them), the steps and events of a turn, her functions (`MemoryTools`, `BodyTools`, `AnimationTools`, `ExpressionTools`, `MoodTools`, `WebTools`, `DirectWebTools` (her own search and pages in her turn), `WebResultTools` (`recall_web_result`; `WebResults` writes them as blocks, `ResultBlocks` is the format of the blocks and their notes, `WebResult` keeps them), `WorkspaceTools` with `WorkspaceFunctions` (what an application adds; Joi's is `FileOfferFunctions`) and `MadeFiles`, `PrivacyTools` (`set_privacy_mode`), `AlertTools` (`set_alert`, `list_alerts`, `remove_alert`)), `PrivacyNotes` (what an external model sees of private messages), the loop of a task of the stronger model (`TaskLoop`, `WebResearch`), one search or page (`WebLookup`), `JoiInference` (the cache key `X-Session-ID` of a model call: user, model, assistant, action) |
| `domain.persona` | the prompt templates: `PromptField`, the core's in `JoiPromptField`, all of them in `PromptFields` (the assistant's are `AssistantPromptField` in `domain.tools`), `TemplateOverride` (a template against its parent in the chain); personalities, moods (`Mood` with its `MoodFace`, the user's `MoodSetting`) and the attributes of an assistant |
| `domain.templates` | the data of every prompt template (`*TemplateData`) |
| `domain.components` | small helpers kept on platform entities, e.g. `TextModelTypes` and `PrivateModel` (the Private mark of a text model) in the AI's attributes |
| `domain.bodies`, `.animations` | models, capabilities, appearance, outfits, profiles (`Profiles`, kept by `ProfileService`), where she is shown (`CharacterStage`, `CharacterStages`), spring bones, animation steps (`StepRotation`, `StepTranslation`), the folders of the library (`AnimationFolder`, `AnimationFolders`), the ledger of her recent stances (`StanceLog`) |
| `domain.tools`, `domain.web`, `domain.documents` | server tools and their permissions (`ApprovableTool`: a server's or an extension's); web search and page reading; the text of a PDF |
| `domain.settings` | the settings of the installation: `JoiAppSettings` and `WorkspaceSettings` (the core's parts) and `AssistantAppSettings` (see [The UI](ui.md#the-settings-of-the-installation)) |
| `domain.events`, `domain.node` | what the core reports (`EventSinks`, `EventSink`), queued events and their merge (see [Events](events.md)); a node's session |
| `domain.alerts` | her alerts: `Alert`, `Alerts` (the JSON on her), `AlertTime` (when); timed by `AlertServiceImpl` (see [Alerts](alerts.md)) |
| `extensions`, `domain.extensions` | the API of Joi's extensions, what they registered, their settings, their tasks and their hooks (webhooks; see [Extensions](extensions.md)) |
| `domain.conversation` | what the core asks the application about a conversation (`ConversationContext`, `Conversations`; see [The core](core.md#several-conversations)) |
| `domain.workspace` | tests only; her workspace is `JoiWorkspaceService` in `domain.service` (see [Server tools](tools.md)) |
| `domain.jobs` | the names of the work logged as jobs (see [Jobs](jobs.md)) |
| `domain.summary` | the pure logic of the summaries: her days, what is due, the queue, the tokens of a message (`MessageTokens`; see [Summaries](summaries.md)) |
| `tts` | speech backends (Chatterbox, Higgs in ComfyUI), TTS models, voice actors, audio |
| `ui` | the Vaadin UI (see [The UI](ui.md)) |
| `loc` | the texts: the core's `J_L` and `JoiLocalizationBundleEN`, the assistant's `A_L` and `AssistantLocalizationBundleEN` |

## The entities

All are owned by the user, and each belongs to an assistant where it makes sense. They follow the platform's `BaseEntity`,
`OwnedEntity` and `ExtendableEntity`: an `id`, a stable `uuid`, soft deletes, and `@ExtendedAttribute` for fields nobody queries in SQL.

| Entity | What it is |
|---|---|
| `Joi` | an assistant; her settings (`PersonaAttributes`), wake word, today's mood and her stance (the animation she holds, `StanceService`) |
| `ChatMessage` | one exchange: an input of type User, Event or Log, and her response with reasoning, tool calls, model, tokens and timings |
| `Conversation` | one of several conversations of a character; Joi makes none (see [The core](core.md#several-conversations)) |
| `MessagePrompt` | the prompt sent for a message, deflated |
| `Summary` | a summary of a time: a day, a week, a month or a year, or a part of a day (see [Summaries](summaries.md)) |
| `Memory` | a fact with importance, keywords, approval and the message it came from |
| `JoiTask`, `JoiTaskMessage` | a task she started and its transcript |
| `QueuedEvent` | an event that waits for a connected node (`QueuedEventSink` makes it of what the core reports) |
| `Model`, `Body` | a 3D model and a body made of models |
| `Animation`, `AnimationPack` | a clip and an animation (steps of clips) |
| `ToolMetadata` | the settings of one tool in one place of the chain |
| `WebResult` | what a search, a page or a research brought back, kept for 30 days (see [Server tools](tools.md#kept-results-the-cache-and-recall_web_result)) |
| `JoiUserSetting` | the settings of a user: the defaults of their assistants, prompts, personalities, moods, voices |

## Wiring

Spring XML in `src/main/resources/META-INF/spring`. In `joi-server`: `application-config.xml`, `container-config.xml` (the localization with `JoiLocalizationOverride`, the configuration with its cookie namespace and the secret label `marginalia`, the API),
`datasources-config.xml`, `extensions-config.xml` (the OSGi framework) and the services in three files:

| File | What is in it |
|---|---|
| `joi-core-platform.xml` (in `joi-core`) | the platform's services the core uses, with its places in the UI for extensions, `UserExtensionContainer` and `InferenceScopeActions` |
| `joi-core-services.xml` (in `joi-core`) | the core's services and repositories |
| `services-config.xml` | the assistant's services, and what it adds to the core's extension points |

The two core files name no class of the assistant and are imported from the class path; what another application on them brings is in [The core](core.md#a-new-application). In `config/persistence.xml` the core's entities stand together, before the assistant's.
A new service or repository needs its bean in the file of its side. Transactions are `@CommonTx` and
`@CommonTxReadOnly`. Ownership is checked through `findForUser`, never by raw ids.

A save writes the whole row. An entity held from earlier (a dialog's copy, the assistant a turn read at its start) is changed through
its service's `update(entity, change)`, which reads it fresh and applies the change in one write transaction: `JoiService.update`, and
`JoiService.saveMood` for her mood of the day. Saving the old copy would put back what was saved since. The platform's `StaleSaves` logs
such a save in production and fails it in the tests.

## Style

Follow Marginalia (see its `CLAUDE.md` and `manual/developer`): 4 spaces, no Lombok, records for small result types, javadoc that explains
intent. The UI strings are in an enum plus bundles, styles are CSS classes, scripts are in one JavaScript library class.
