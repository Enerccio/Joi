---
label: The UI
icon: browser
order: 700
covers:
  - joi-core/src/main/java/com/github/enerccio/joi/ui
  - joi-server/src/main/java/com/github/enerccio/joi/ui
  - joi-core/src/main/java/com/github/enerccio/joi/loc
  - joi-server/src/main/java/com/github/enerccio/joi/loc
  - joi-core/src/main/java/com/github/enerccio/joi/domain/persona/PromptField.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/persona/PromptFieldContributor.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/persona/PromptFields.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/settings
  - joi-server/src/main/java/com/github/enerccio/joi/domain/settings
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/JoiAppSettingsService.java
  - joi-core/src/main/java/com/github/enerccio/joi/defaults
  - joi-server/src/main/java/com/github/enerccio/joi/defaults
  - joi-core/src/main/resources/META-INF/frontend/styles
  - joi-core/src/main/resources/META-INF/frontend/joi-phone.js
  - joi-server/src/main/frontend/styles
verified: 1e50487
---

# The UI

The UI is Vaadin Flow in Java, calling services directly: there is no REST API behind it.

## The workspace

After the login `ui/workspace/JoiWorkspace` shows tabs of `WorkspacePart`s, with their state kept by `WorkspaceAutosave`. The parts are in
`ui/workspace/parts`: `JoisPart`, `BodiesPart`, `AnimationsPart` (Clips), `AnimationPacksPart` (Animations; both list a folder at a time
through `ui/animations/LibraryFolders`, Marginalia's folder row and actions for the library: the path above the table, the folders as
the first `FolderRow`s, New folder, rename, move, delete with the choice of the content, Move to a folder), `AIPart` (Models),
`TrashPart`, `UserSettingsPart` and `AdminPart` (tabs: users, GPUs, app settings (`ui/settings/AppSettingsPanel`: `JoiAppSettings`, local servers; `WorkspaceSettings`, the workspace limits; and the assistant's `AssistantAppSettings`, how long a file offer lasts; see [The settings of the installation](#the-settings-of-the-installation)), API access, tools, extensions (`ui/extensions/ExtensionsPanel`), update (the platform's `UpdatePanel` and `UpdateService`: the application asks by writing `data/update/request`, the watcher `tools/update-watcher/watch.sh` runs `rebuild.sh` and writes `status.properties`; the commit of the build is `git.properties` from the git-commit-id plugin of `joi-server/pom.xml`), jobs (the platform's
`JobsPanel`), database backups, cleanup, resource files). The tabs the loaded extensions add come after the settings (`ExtensionTabs`, `ExtensionTab`, see
[Extensions](extensions.md)). `/jobs` is `ui/main/JoiJobsView` with `ui/jobs/AssistantsRunsGrid` (see [Jobs](jobs.md)).

The assistant's dialog is `ui/dialogs/JoiDialog`, with a `JoiDialogPart` for each tab: `JoiAboutPart`, `JoiBodiesPart`,
`JoiAnimationsPart`, `JoiProfilesPart` (her profiles and the nodes assigned to them, see *Profiles* in [Bodies and models](bodies.md)), `JoiTemplatesPart`, `JoiMemoriesPart` (a Private switch per memory, a lock on a private one), `JoiChatsPart` (with the Summarize button and the privacy mode switch, `PrivacyService.set`; a lock on a private message), `JoiSummariesPart` (the public text with the full one under it, both edited with the pen, `SummaryService.edit`), `JoiTasksPart` (with her own permissions of the tools and, when an extension asks for settings, her own *Extension settings*: an `ExtensionSettingsPanel` of `ToolScope.JOI` with the addresses of the extensions' hooks), `JoiEventsPart` (her alerts, then her upcoming events, the waiting `QueuedEvent`s, each deleted by its button: see [Alerts](alerts.md) and [Events](events.md)) and `JoiFilesPart` (her workspace in the platform's `WorkspaceBrowser`, a lock per row that marks a file or folder private). The private
versions of descriptions (`AppearancePanel`'s Private versions, `BodyDialog`, `OutfitDialog`) and the boxes of each role's model in privacy mode carry the `private-version` class (`border-box`, so a box fits its column of a `FormLayout`); the role boxes, filled by `ui/widgets/RoleModels` (`fill`, `fillPrivate`), stand in pairs in `JoiAboutPart` and `UserSettingsPart`, the role's model beside its model in privacy mode; a private
animation has a lock in `AnimationPacksPart` and its box in `AnimationPackDialog`. `JoiBodiesPart` shows a Profile choice when she has more than the default profile: the body made active and the
`BodyDialog` it opens (with the profile) change that profile; `profilesChanged()` follows the Profiles tab. A part stores
its change with `JoiDialog.save(change)` (or `saveAbout(before, change)`), which applies it to her as stored now: her turns save her
mood while the dialog is open. The About tab's Mood today box is no part of the persona: it calls `ChatService.changeMood(joi, key, true)`. The Animations tab shows her stance; its End button calls `StanceService.end(joi, true)` (its test fires the click with `ComponentUtil.fireEvent`, as `Button.click()` did not reach it in the dialog of the test). The settings of the
summaries are one widget, `ui/widgets/SummaryFields`, shared by the assistant's About tab and the user's settings (the chain assistant → user → default): the summary model and its model in privacy mode, and the two shares of the context (`autoSummaryPercent`, `historySummaryPercent`) with their tokens for the chat model. `JoiAIDialog` (a text model) extends the platform's `AIDialog` and moves Joi's fields (the roles, the Private mark, the guard of calls written as text) into a first tab, **Joi**. Other dialogs: `ModelDialog`, `BodyDialog`,
`OutfitDialog`, `AnimationDialog`, `AnimationPackDialog`, `TtsModelDialog`, `JoiAIDialog`, `PersonalityDialog`, `MoodDialog` (with the mood's face: expression, strength and eyes).
Panels: `ui/bodies` (`AppearancePanel`, `SpringBonesPanel`, `ToggleGroupsPanel`, `ModelViewer`, `ClipPreview`), `ui/tools` (the permission rows of the server's and the extensions' tools, the web options, `ExtensionSettingsPanel`: the administrator's, the user's or, after `load(joi)`, hers). User Settings → Access and Administration → API access are the platform's `ApiKeysView` and `ApiAccessView` (its *Pair a device* is `PairDeviceDialog`, the QR code of `joi://pair?server=...&offer=...`), and `Main` opens its `DeviceApprovalDialog` for the link `/?device=<code>` once the user is signed in.

## The tabs an application adds

The core names no tab of the assistant. Four interfaces in `ui/tabs` add them, and fields among the core's settings; every bean of a type is found when the dialog or the page is built (`TabContributors`):

| Interface | Adds to | Joi's |
|---|---|---|
| `JoiDialogContributor` | her dialog: a `JoiDialogPart`, made for the dialog that opens | `ui/main/AssistantTabs`: Profiles, Tasks, Events, Files |
| `WorkspaceContributor` | the workspace: a `WorkspacePart` under a key of the stored state, with an icon and a caption; asked again for every workspace | `ui/workspace/ExtensionTabs`: the tabs of the extensions |
| `SettingsTabContributor` | the administration or User Settings (`TabPlace`): a `Panel` that stores its changes at once; refreshed with the administration, in User Settings each time its tab is selected | `AssistantTabs`: Tools in both |
| `SettingsFieldsContributor` | fields in Administration → App settings (after the core's, stored by its Save) and in User Settings → General (after the day, stored with the page) | `AssistantTabs`: `ui/settings/FileOfferFields` and `PhoneReturnField` |

Every tab has a number, the core's in `CoreTab`, 100 apart, so an added tab can stand between two of the core. Two tabs with one number in a place stop the start of the server. All the tabs of a
`WorkspaceContributor` share its number, since they come and go with the extensions. A part of an added tab is `JoiDialog.part(Class)`. `TabOrderTest` has the captions of the four places in their order,
`TabContributorsTest` the numbers.

## The settings of the installation

What the administrator decides in App settings is one JSON object in the platform's `AppSettings`, under `joi_app`. The core's parts are the records `JoiAppSettings` and `WorkspaceSettings`, the
assistant's is `AssistantAppSettings`; each names values of its own. `JoiAppSettingsService.part(type, fallback)` reads the values a record names and `savePart(record)`
writes only those, so one part never erases another's. `AppSettingsPartsTest` covers them.

## Rules

- UI classes are created with `new` and are `@Configurable`, with compile-time AspectJ weaving. Plain `javac` leaves the injected fields
  `null`.
- UI changes from other threads go through `ui.access(...)`. A refresh from another thread that calls services (they find the user in the session) runs in a copy of the page's request: `ThreadCopyRequestAttributes.create()` on the page's thread when the watch starts, then `InRequestScope` inside `ui.access`, as the Summaries and Tasks tabs of the Joi dialog do.
- Texts are in localization enums: the core's in `loc/J_L` with `JoiLocalizationBundleEN`, the assistant's in `loc/A_L` with `AssistantLocalizationBundleEN`. Every key has an
  English text. A key both sides use is the core's. Never put a user-visible string in a class. The platform's own texts (`L`) name no application ("this application", "the application"); `loc/JoiLocalizationOverride`, a
  `LocalizationOverride` bean of the platform, puts Joi there in English and gives a few texts Joi's own wording; a text of the platform changes there,
  not in a subclass of its bundles. The platform's texts come in the languages of its bundles, each registered in `container-config.xml`
  (Czech and Slovak since llm-vaadin-commons 1.1.0); Joi's own texts are English only, so a page in another language mixes the two.
- The login: the dialog's footer and the version Joi shows are `BuildInfo` of Joi (`JoiApplicationInitializer` installs it; the name `Joi`,
  the id `joi` and the version are in `META-INF/build-info/build-info.properties`). Each login route (`Main`, `JoiJobsView`) gives the line
  under the form, `getAppAdditionalInformation()`, its name and version; the saved-login cookies start with `joi` (`joi.cookie-namespace`) and the session cookie is
  `JOISESSIONID`, so Joi and Marginalia on one host do not log each other out.
- Styles are CSS classes: the core's in `frontend/styles/joi-styles.css` with `JoiCssStyles`, the assistant's in `frontend/styles/assistant-styles.css` with `AssistantCssStyles`.
  The core's sheet imports the platform's, and the assistant's is loaded after it. No inline styles. Where the core's scripts and styles are, and how a change of them is seen, is in
  [The core](core.md#working-on-it).
- Scripts are in one JavaScript library class, `ui/JoiJavascriptLibrary`.
- Dialogs have focus and keyboard submit. Text areas for prompts expand (`ui/widgets/PromptAreas`, the platform's `ResizableTextArea`).
- **Every screen works at 375 pixels.** The narrow layout is one breakpoint, `@media (max-width: 767px)` in `joi-styles.css`; look at a new screen at that
  width. What it does by itself: `ui/widgets/SideMenu` (the button that opens the tabs of an `HTabSheet` over the content), dialogs over the whole screen, a
  `HorizontalLayout` in the content or a dialog that wraps, fields no wider than the window, `EditorSplit` with its preview above the fields.
- A `Grid` is a list of cards there. `joi-phone.js` (`SideMenu` and `JoiJobsView` bring it) marks the cells of every grid of the page with parts and puts the
  header of the column into `data-label`; the stylesheet draws them. So give a column of values a header and leave the header of the buttons empty. The title of
  a card is the first column with a header; name another with `JoiJavascriptLibrary.phoneTitle(grid, header)`. No column has to be hidden or left out in Java.
- A button that acts on chosen rows gets `JoiCssStyles.SELECTION_BUTTON`: disabled, it is not shown on a phone.
- The model and body dialogs split the editing side and a 3D preview with `ui/widgets/EditorSplit`; where the divider is left is kept in the
  browser per dialog.

## The viewer

`frontend/joi-model-viewer.js` is the `<joi-model-viewer>` element: three.js and `@pixiv/three-vrm`, with orbit controls, expressions,
toggles, animations (`playSequence`), snapshots (`takeSnapshots`) and the spring-bone preview. The node's renderer page uses the same
file. The camera (`_show`) looks at her hips' depth, not at the middle of her bounds, which a tail or wings move behind her; a zoom
stops at 15 % of her height from that point, so the camera never goes into her; and her meshes are never culled, since three.js culls
a skinned mesh by its rest pose and a part that moved would vanish up close. The animation dialog also sets the face an animation forces (`Eyes`, `Expression`; its preview passes them with the sequence: `ClipPreview.setFace`, `ModelViewer.setAnimationFace`), and the
viewer's face layer (`setFace`) and mouth (`setMouth`) are off until a page calls them: see [Writing a node](nodes.md).

## Prompt info and history

`ui/dialogs/joi/MessagePromptViewer` shows what was sent for her messages in the platform's `PromptViewerDialog`, described by a
`PromptDescriptor<ChatMessage>`: `openInfo(message)` (the (i) button of a card, one item, no list) and `openHistory(joi)` (the toolbar's
*Prompt history*: `ChatMessageService.findLatest(joi, HISTORY)` without the `LOG` notes, newest first; columns sent, input, model, tokens). The
sections are Request (`MessagePrompt.getBuiltPrompt`, the JSON array `StoreStep.promptText` writes, formatted by `formatPrompt` under the roles;
a `stableSection`, so it is read and inflated once per message shown), Reasoning, Response (with `originalResponse` when the user edited it),
Tools used (`ToolUsage.fromJson`) and Details (model, protocol, tokens, the times from `request` to `ttft`, `reasoningEnd`, `responseEnd`, how
many memories and summaries the `MessagePrompt` names). Tests: `MessagePromptViewerTest`.

User Settings → Extensions (`UserSettingsPart.createExtensions`) is the platform's `UserExtensionAccordion`: the panels extensions register in
`UserExtensionContainer` (see [Extensions](extensions.md#places-in-the-ui)). Test: `PersonaAndSettingsTest`.

## The chat input

`JoiChatsPart` (the Chats tab) has the compose row: a text area (Enter sends: `Shortcuts`; its value change mode is `EAGER`, or the Enter would send the value of the last blur and lose the words), a `Upload` as the attach button (`image/*`, at most 4, 20 MB, `UploadHandler.toFile`), paste and drop
(`JoiJavascriptLibrary.takeImages` hands the files of a paste or drop to the `vaadin-upload`), the waiting images as thumbnails with a remove button, and Send. `send()` checks the images
(`ChatService.checkImages`: a `no_vision` is the notification `MSG_CHAT_NO_VISION`, nothing is lost), then runs the turn in a virtual thread with `ApiRequestAttributes` and `InRequestScope`, as
the API's chat does, with `speak` on and `pieces` off: `SpeechStep` speaks the whole reply when she has a voice, keeps the clip on the message and `ChatService.Feed.voiced` gives the card its play button (nothing plays on its own); the tab shows the waiting message when the turn is asked for and the exchange when it is stored. The card's Stop button calls `ChatService.stop(joi, turn)`, and the words of a message sent there come back into the empty field when she wrote nothing. Meanwhile the waiting card is live:
`ChatService.Feed` also tells `started` (the turn left the line), `reasoning` and `text` (each piece, on the model's thread: the
engine wraps the caller's listener, `TurnEngine.Watched`) and `tool` (a function about to run). The tab keeps the pieces per
turn (`Pieces`, guarded by itself) and draws what came every 100 ms (`LIVE_MS`) in one `ui.access`, appended to two `Markdown`
components (`appendContent`): the reasoning in an open `Details`, then the reply. The state line says "waiting for her turn",
"*name* is thinking", "is using *function*" or "is writing" (`MSG_CHAT_*`, class `chat-state`, which pulses unless the user
asked for reduced motion). The pieces are kept, so a reload of the tab draws them again. Attach is disabled when `ChatImageService.canSee` is false. The cards show the
images as `Anchor` + `Image` on a `StreamResource` of the stored file (`ChatImageService.file`); her reply shows the pictures her tools brought (`ChatMessage.toolImageUuids`, alt text
`LABEL_CHAT_TOOL_IMAGE`) the same way, after the tools list; the styles are `.chat-images`, `.chat-image`, `.chat-compose*`. A card sent before
`SummarizerService.coveredUpTo` (read at each load, and again when a turn or note comes in: `fadeSummarized`) has `.chat-message-summarized`
(faded, clearer on hover) and the title `LABEL_CHAT_SUMMARIZED`.

## Prompts

Every prompt sent to a model is a template, so the user can change it: a `PromptField`. Its `Definition` has the attribute on `Joi`, `JoiUserSetting` and
`PersonaAttributes` it is stored in, the default in `JoiDefaults` (the assistant's in `AssistantDefaults`), its variables in a `*TemplateData` with `@JoiTemplateDescription` (a key of `J_L`) or
`@AssistantTemplateDescription` (one of `A_L`), its label and its number, the place in the tabs. It is
shown in both Templates tabs and rendered with `PersonaService.render(joi, field, data)`. Never build a prompt from hard-coded strings in a
service. Template data extends `JoiTemplateData` (`{{char}}`, `{{user}}`); do not name a variable after a SillyTavern macro (`personality`,
`persona`, `description`, `scenario`...): the platform swallows it.

The core's templates are the enum `JoiPromptField`, the assistant's are `AssistantPromptField` (`domain/tools`), which a bean of the type `PromptFieldContributor` adds. `PromptFields.all()` gives both by their numbers (100
apart, so one can stand between two of the core), and the server does not start when two have one number or one name. The texts are stored under the names of the attributes, never under the
names of the enums' constants. `PromptTemplatesTest` has the attributes with their labels in the order of the tabs, `PromptFieldsTest` the numbers.

The built-in texts and values come from the application's `DefaultsProvider`, a bean that `PersonaService.defaults()` asks for those of the user's prompt language. Joi's is
`JoiDefaultsProvider`, which gives `JoiDefaults` as they are.

`PromptAreas.showDefault(loc, area, dataClass, parent)` is given what an empty area stands for (the parent in the chain: for
User Settings `TemplateOverride.parentOfUser`, the default; for her Templates tab `PersonaService.resolve(field)`, the
user's else the default, `TemplateOverride.parentOfAssistant`; for a personality or mood its built-in text). Beside the
placeholder and the platform's `TemplateHints`, it keeps the parent on the area (`ComponentUtil` data) with a value
listener that puts `JoiCssStyles.TEMPLATE_OVERRIDDEN` on the (i) while `TemplateOverride.differs` (both set, different
once line ends and the outer white space are ignored), and adds to the popover a red note and **Compare**. That opens
`ui/dialogs/TemplateCompareDialog`, the pattern of Marginalia's merge dialog: the parent read only, this text to edit,
the platform's `WordDiffView` under them following the edit; Save calls `setValue` on the area, so the form stores it
as its own listener or Save does. Tests: `TemplateOverrideTest`, `TemplateCompareTest`.
