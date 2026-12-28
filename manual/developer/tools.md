---
label: Server tools
icon: tools
order: 740
covers:
  - joi-server/src/main/java/com/github/enerccio/joi/domain/tools
  - joi-server/src/main/java/com/github/enerccio/joi/domain/web
  - joi-core/src/main/java/com/github/enerccio/joi/domain/documents
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/impl/JoiWorkspaceServiceImpl.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/JoiWorkspaceService.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/impl/PrivateFiles.java
  - joi-core/src/main/java/com/github/enerccio/joi/ui/dialogs/joi/JoiFilesPart.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/chat/WorkspaceTools.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/chat/WorkspaceFunctions.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/chat/MadeFiles.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/settings/WorkspaceSettings.java
  - joi-core/src/main/java/com/github/enerccio/joi/ui/settings/WorkspaceLimitFields.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/chat/FileOfferFunctions.java
  - joi-server/src/main/java/com/github/enerccio/joi/ui/settings/FileOfferFields.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/chat/WebTools.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/chat/DirectWebTools.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/chat/WebResearch.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/chat/TaskLoop.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/chat/WebLookup.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/chat/ResultBlocks.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/chat/WebResults.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/chat/WebResultTools.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/model/impl/WebResult.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/service/impl/WebResultServiceImpl.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/service/impl/WebTaskServiceImpl.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/service/impl/WebToolSettingsServiceImpl.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/service/ToolPermissionService.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/service/impl/ToolPermissionServiceImpl.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/model/impl/ToolMetadata.java
  - joi-server/src/main/java/com/github/enerccio/joi/ui/tools/ToolPermissionsPanel.java
verified: 342d5e0
---

# Server tools

A server tool is a function the server itself offers her. `ServerTool` lists them: `web_search`, `fetch_page` and `search_web_now` (`WEB_DIRECT`), each with a built-in default
permission (`ASK`) and a description a client can show. What the chain decides on is an `ApprovableTool` (`function`, `fallback`, `description`):
`ServerTool` is one, and so is an extension's `ExtensionTool` (see [Extensions](extensions.md)), with the same rows, settings, tasks and standing
approvals. `WebTaskService.tool(function)` finds either.

## The permission chain

`ToolPermission` is `ALLOW`, `ASK` or `DENY`. It is resolved along a chain: the assistant's own, then the user's, then the administrator's, then the
built-in default. The first one set wins. The administrator's value is also a **ceiling**: what is set below it can only be as strict or stricter
(`DENY` over `ASK` over `ALLOW`). The permission is read when she calls the tool, not when the turn starts. `ToolPermissionService.chain` answers the
three values, the effective one and where it came from, so the UI can say "Ask (from the administrator)".

## Private tools

A tool can be **private**: she gets it only in a **private turn** (privacy mode on, so a model marked private and a private message; see
[Privacy mode](privacy.md)). The rule is privacy mode's, not the model's: outside privacy mode her reply is public, so what the tool read
would reach an external model later, as a private memory or file would. The mark is `ToolMetadata.private` and follows the chain as the
permission does: the first one set wins, else not private, and the administrator's *private* is a ceiling (its *not private* is only a
default). `ToolPermissionService.privacy` answers the three marks, the one in force and where it came from (`Privacy`, with `capped()`);
`isPrivate(joi, tool)` the one in force; `offered(joi, privateTurn, tool)` whether the tool goes into the turn at all: not denied, and not
private or the turn is private.

Every place that offers an approvable tool asks `offered` with `TurnProperties.privateTurn(event.getProperties(), event.getAi())`:
`WebTools` (and its prompt section, which names only what is offered), `DirectWebTools`, `WebResultTools`, `ExtensionTasks` and the
declared functions of `JoiExtensions`. A task of a private tool runs only in privacy mode on a private model (`WebTaskServiceImpl`): the
mode is read again before it starts, before its result is kept and when it ends, and a `PrivacyOff` fails it with no result kept or told.
A node's tools carry their own mark (`privateOnly`, see [Writing a node](nodes.md#a-tool-the-user-switches-on)).

## Where it is stored

`ToolMetadata` (`tool_metadata`, an `ExtendableEntity`) is the settings of one tool in one place of the chain. The real columns only find it: `scope`
(`ToolScope`: `JOI`, `USER`, `APP`), `joi` (for `JOI`) and `tool_key`. Everything else is dynamic JSON, so a new option needs no migration:

| Attribute | Meaning |
|---|---|
| `permission` | absent means inherit |
| `private` | `true` / `false`, absent means inherit (see Private tools) |
| `config` | the tool's options, a JSON object |
| `secrets` | keys and tokens by name, protected with `InferenceServices.protectSecret` (AES-GCM with `secret.key`) and read with `revealSecret`. The service does it, never the caller. A secret is never printed, logged, returned by the API or filled into a field again |
| `autoApprove` | the standing approval `{name, description}` (assistant scope only) |

An administrator saves the administrator's only (`AdminGuard.requireAdmin`), a user their own, and a Joi's only of an assistant of that user.

## Writing a tool

1. Add it to `ServerTool` with its key, default permission and description.
2. Offer the function in a turn: a bean that is a `TurnToolProvider`, with its place in `AssistantToolOrder` (see
   [A chat turn](chat-turn.md#who-offers-her-functions)), whose `collect` adds a `FunctionDefinition` when
   `ToolPermissionService.offered(joi, TurnProperties.privateTurn(event.getProperties(), event.getAi()), tool)` says so (not denied, and not
   private outside a private turn).
   Refuse a forced call of a denied tool. Say in `readOnly` when the function changes nothing.
3. A tool that takes long makes a `JoiTask` and answers at once. The task runs after the reply (see [A chat turn](chat-turn.md)).
4. Put its options in `config`, its keys in `secrets`; add a panel to `ui/tools` beside `ToolPermissionsPanel` (its rows have the permission and the privacy of each tool).
5. Write a note in the conversation for every approval, denial, cancel or standing approval (`ChatService.log`).

## Tasks, approvals and standing approvals

With `ASK` a task is `WAITING` until the user answers in the Tasks tab (Approve, Approve all of this tool, Deny with a reason, Cancel) or through the HTTP
API. `DENY` makes no task. A standing approval is the server's: a task of that tool still goes through `approve`, so the answer is the same and only
automatic; it is marked `autoApproved` and a note says so. A `DENY` at any level still wins. States: `QUEUED`, `RUNNING`, `WAITING`, `DONE`, `FAILED`,
`CANCELLED`. Tasks left `RUNNING` by a restart become `FAILED`.

The task's result comes back as one event; with no node connected it waits as a `QueuedEvent` of the kind `task.ended` (its payload has the `status`).

## Web search and pages

`WebTaskService` and `WebResearch` run the task: the model gets the question and the internal functions `search`, `read_page` and `download_file` (with the workspace, `withDownloads`), and loops (at most 10
rounds; the loop itself is `TaskLoop`, which an extension's task uses too). `WebSearchClient` calls the sources (`DDGS`, `SEARXNG`, `GOOGLE`, `BRAVE`, `TAVILY`, `PERPLEXITY`) in order; each answers a list of
`SearchHit`. `PageFetcher` reads a page: `DIRECT` (a plain GET stripped with jsoup), `CRAWL4AI` (`POST /crawl`) or `CRAWL4AI_PROXY` (the user's wrapper:
`POST {url}` with `{"url": url}`, answer `{"content": markdown}`). `WebSearchConfig` and `PageConfig` are the `config` of the two tools.

- **PDFs and downloads.** `PageFetcher.direct` streams the answer to a temporary file; a PDF (by type or its `%PDF-` start) becomes text
  through the core's `documents/PdfText` (PDFBox with a temp-file cache, one page at a time into a file, cut at `maxChars`), any other type that is
  not text is refused. `PageFetcher.download` and `WebHttp.download` stream a file (redirects, `Content-Length` and the running size
  checked against `PageConfig.downloadMaxBytes()`, the name from `Content-Disposition` or the address); `WebLookup.download` checks the
  name against `PageConfig.downloads` (`downloadTypes`) and copies it into her workspace with `VirtualFileSystem.writeFile`. `download_file`
  counts against `maxPages`. `PageConfig` has `downloadMaxMb`, `downloadTypes` and `documentMaxChars` (edited in `WebSearchPanel`).
- **Documents in her workspace.** `JoiWorkspaceServiceImpl.open` gives the workspace a `documents/PdfDocuments` (the platform's
  `VirtualFileSystem.DocumentReader`): `read_file` and `grep_files` read a `.pdf` as its text. The text is converted once, into
  `<data>/joi-documents/<assistant>/<path>/<size>-<modified>-<limit>.txt` (one conversion of a path at a time), and dropped by the
  workspace's listener when the file is written, moved, copied or deleted. The limit is asked of the application's `DocumentLimit` (2 000 000 characters without one):
  Joi's is `PageDocumentLimit` (`domain/web`), the `documentMaxChars` of the page reader in force for her.
- One `HttpClient` per source, from the common proxy (HTTP(S) only: the JDK client has no SOCKS) or the source's own.
- A status that is not 2xx is a failure of that source with its status and a trimmed message.
- In local-only mode only the sources and readers marked `local` run; nothing is guessed from the URL.
- A user's or an assistant's source may be on the server's own network (localhost, private addresses) only when Administration →
  App settings allows local servers to users (`JoiAppSettingsService.localServersAllowed`); the administrator's may always.
  `WebToolSettingsService.Search.allowPrivate` carries it to `WebSearchClient`. Without leave, `WebHttp` is built `publicOnly`: with a proxy,
  a proxy on that network is refused; without one, the client pins every connection (redirects included) to an address it checked
  (`OutboundAddressGuard.publicOnly`), so a DNS answer that changes after the check does not get through. `PageFetcher` reads directly the same
  way when it has no proxy.
- Fetched content is data, not instructions. Direct reads refuse addresses of the server's own network unless the option allows them (`PageFetcher.checkReachable`, checked again at each redirect). A user's or an assistant's
  own options allow them only when the administrator's do (`WebToolSettingsService.privateAllowed`; their `allowPrivate` is ignored when saved,
  read and tested otherwise).

The prompt of the task and the three event texts are templates (`AssistantPromptField`s).

### In her own turn

`DirectWebTools` offers `search_web_now(query)` and `read_web_page_now(url)` in her turn, with no task and no other model: one search or page through
`WebLookup` (the search over the sources in order and the page reader, which `WebResearch` uses too), and its text is the result of her call. Both are
one `ApprovableTool`, `ServerTool.WEB_DIRECT` (key `search_web_now`), apart from `web_search` and `fetch_page`, and use their options. The caps
`maxSearches` and `maxPages` count per turn (a `Turn` made in `collect`). The permission is read at the call:

- `ALLOW`, or `ASK` with the standing approval: it runs in the turn; the descriptions say "comes back to you now";
- `ASK`: `WebTaskService.submit` makes a `WAITING` task of `search_web_now` (the query as instructions, or the url). Approved, `WebTaskServiceImpl.execute`
  runs it with no model (`direct`): the one search or page is the result, told as the usual event;
- `DENY`: neither is offered (`collect`), and a call is refused.

Both are `readOnly`. Unlike an extension's tool that runs during the reply (where `ASK` leaves it out), `ASK` has the task to wait in.
Tests: `DirectWebToolsTest`.

### Kept results, the cache and `recall_web_result`

What a search, a page or a research brings back is a `WebResult` (table `web_results`, migration V3: looked up by assistant, `kind`
`SEARCH` / `PAGE` / `TASK`, `cache_key` and time; the label and the text are extended attributes), kept `WebResultService.KEPT_DAYS` (30)
and removed when a newer one is kept. `WebLookup` takes a store (`WebLookup.Kept.of(service, joi, minutes)`): it answers a search or a page
from a fresh one (`WebResults.searchKey`: the source and the words, case and spaces aside; `pageKey`: the address without the fragment;
fresh for `WebSearchConfig.cacheMinutes`, default 60, 0 never) and keeps what it fetched; "no results" is not kept. `DirectWebTools`, the
task's `WebResearch` (`withKept`) and the approved direct task use it. A research's answer is kept as a `TASK` result by
`WebTaskServiceImpl.keptResearch`, and the event is told the block (the task's own `result` stays the plain answer).

She is given a result as its block (`WebResults.block`): `[Web result r12: the page …]`, the text, `[End of web result r12]`. The format of the blocks and
their notes is the core's (`ResultBlocks`, with the name of `recall_web_result`), since they are in the stored history; its words never change (`ResultBlocksTest` has them letter by letter). It is shown
in full once: as the result of her call (`search_web_now` and `read_web_page_now` are kept, `TurnProperties.keep`), or as the event's
text. Later, `ResultBlocks.brief` makes every block longer than `BRIEF_CHARS` (1500) a note naming it and `recall_web_result`, in
`PayloadStep` (the kept calls' results and the earlier messages' input), in `MessageTokens` (so the history's count is what the prompt
holds) and in the summarizer's text. The note is a function of the text alone, so it is the same in every prompt and the model
server's cache holds; nothing about it is stored. `WebResultTools` offers `recall_web_result(reference)` when any of the three web
tools is not denied: the block again from her store (an unknown reference lists her latest eight), kept like the others and
`readOnly`. Tests: `WebResultsTest`, `ResultBlocksTest`, `DirectWebToolsTest`.

**The reminder.** `WebTools` fills `ChatTemplateData.web` at `AFTER_TEMPLATE_DATA` with `AssistantPromptField.WEB_PROMPT` (`WebPromptTemplateData`:
`searchNow`, `searchNowAsks`, `research`), using the rules `collect` uses (not denied, a usable source), since the prompt is written
before the tools are collected. Null (no section) when she has neither way to search. The master template shows it in `{{#web}}`.

## The workspace and the clipboard

The workspace is the core's (`joi-core`): the service, her file functions, the PDF reader, the limits and the Files tab. Joi adds what hands a file to a node, how much of a document is read, and what a task writes.

`JoiWorkspaceService` (`domain/service`, `JoiWorkspaceServiceImpl`) opens the workspace of an assistant: a platform `VirtualFileSystem.ofWorkspace` on
`<data>/joi-workspaces/<uuid of the assistant>`, with the limits of the administrator and one `ReentrantLock` per assistant (her functions, her tasks and the
Files tab share it). `open(joi)` checks the owner with `JoiService.findForUser`, so a Joi of another user is refused. The limits are
`WorkspaceSettings.limits()` (`domain/settings`; the platform's `WorkspaceLimits`: file, whole, files, image, archive; a value that is not positive is the platform's default), edited in
Administration → App settings (`WorkspaceLimitFields`, kilobytes in the fields) and read on every open, so a change holds at once. `clear(joi)` empties it. The folder of a purged assistant is not removed.
How long a file offer lasts is Joi's own field there (`FileOfferFields`, `AssistantAppSettings.fileOfferHours`).

A **scope** (`open(joi, scope, access)`) has a workspace of its own, for an application whose conversations have scopes of memories (`ConversationContext.memoryScope`): its folder is her uuid with a name made from the scope
behind it. Joi has no scopes, so the scope is null and the folder is her uuid alone.

Every view but the user's is opened with an `Access` (see [Private files](#private-files)). `fileTools(joi, access)` binds the platform's `AgentFileToolsImpl` through the function registry and keeps all of its functions but `list_command_results` and
`save_command_result` (Joi has no command runner). `imageTools(joi, access, shown)` binds the platform's `ImageTools` (`view_image`) over the workspace and `shownImages(joi, access, shown)` makes the message with the pictures a round asked for (read from the workspace, scaled down by the platform, a path that is gone told in the text).

`WorkspaceTools` is hers: `collect` opens the workspace once for the turn (the access of `event.getAi()` and `TurnProperties.PRIVATE`) and adds the file functions on it, then the functions of the application's `WorkspaceFunctions` beans, then `list_chat_images` and `save_chat_image(path, image?)`.
Joi's bean is `FileOfferFunctions` (`domain/chat`): `offer_file(path, note?, node?)` (a file of any kind: an offer in `FileOffers` and a call of the
node tool `offer_file` with a `FileOffer`, see [Nodes](nodes.md)) and `offer_file_to_clipboard(path, node?)`, which reads the file from the workspace and calls
the node's `offer_to_clipboard` (`NodeService.callTool`) with the text, so the text does not pass through her turn. All are offered in every turn (a tool that
comes and goes moves the server's cache of the prompt, see [A chat turn](chat-turn.md#who-offers-her-functions)); with no node that has `offer_to_clipboard` the offer fails and says so. None is a
`ServerTool`: they touch only her own files, so the chain has nothing to decide; the user's decision is on the node. `WorkspaceTools.readOnly` is true for
`WorkspaceTools.READ_ONLY` (`list_files`, `read_file`, `grep_files`, `list_chat_images`, `view_image`); the others change the workspace or the user's machine, so a turn that did one is finished.

**The files of a message.** The view of a turn has a listener, `MadeFiles` (`TurnProperties.FILES_MADE`). `StoreStep` keeps with the message the paths she wrote or changed in the turn (`ChatMessage.madeFilePaths()`, at most 20, those still there)
and which of them are new. `TurnInput.withFiles(paths)` sends files with a message: `JoiWorkspaceService.receive(joi, scope, name, file)` first copies one into `/inbox` under a free name. She is told of them after the words, in every prompt that holds the message
(`SENT_FILES_NOTE`, `SentFilesTemplateData`, `{{ '{{files}}' }}`). `SummarizerService.takeBack(joi, first)` takes a message and all after it back and deletes the files sent with them and the new ones made in them (`ChatMessage.ownFilePaths()`); a file she only changed stays as it is.
These are calls for an application: Joi's UI and HTTP API send no files with a message and take none back, and deleting messages in the Chats tab leaves the files.

A task writes through the same functions: `WebResearch.withFiles(fileTools)` adds them to the model's own (at most `MAX_FILE_CALLS`, 8, calls, and the rounds of
the loop grow by that), and `WebTaskServiceImpl` takes a snapshot of the workspace before the task and adds the paths that are new or changed to its result, so
she is told where they are. `web_search` and `fetch_page` say in their descriptions that a file is asked for in the question.

**Images.** `list_chat_images` and `save_chat_image` work on the images of the user's messages (`ChatImageService`): the ones of the message being answered (`TurnInput.images`, not linked to a message until `STORE`), then those of the latest 200
messages (`ChatMessageService.findLatest`), newest first, at most 12, none that are gone and, outside a private turn, none of a private message; a number is a place in that list, so it holds for the turn that listed it. The list is `WorkspaceTools.sentImages`, public: the extensions get the same images with the same numbers (`ExtensionTurn.images()`, see [Extensions](extensions.md)), so she names a picture the same to `save_chat_image` and to an extension's function. `save_chat_image` writes the kept JPEG with `VirtualFileSystem.writeImage`, so the limits
of the workspace (the image size too) hold. `view_image` is added only when `event.getAi().isMultimodal()`; `WorkspaceTools` keeps the turn's `ShownImages` in a property of the turn, and its `afterRound` gives the message from `shownImages`, which `CallToolsStep` adds to the payload before the
next round. A task does the same in `WebResearch.run` (`withImages`, only when the task's model is multimodal; `MAX_IMAGE_CALLS` more rounds). `list_chat_images` and `view_image` are read-only; `save_chat_image` is not.

The user's view is the **Files** tab of the Joi dialog (`ui/dialogs/joi/JoiFilesPart`), the platform's `WorkspaceBrowser` over a `Source` that goes through the service. Its content is built in `load`, once the part has her: the browser lists the
files as it is built (`JoiFilesPartTest`). Its `Source.actions` adds a lock to each row (`lockButton`): closed when the file or folder is marked, closed and off when a
folder above it is, and a click calls `setPrivate`.

### Private files

A file or folder can be marked private; only a private turn (privacy mode on, a `PrivateModel`) sees it. Any other look of a model does
not see it, nor what is below a private folder: outside privacy mode her reply is public, so a private model there is no exception
(`DESIGN.md` → Privacy mode, Files). The pieces:

- **The marks** are `PrivateFiles`: a sorted set of virtual paths in lower case (names that differ in case are one name in the workspace),
  kept in `<data>/joi-workspaces/<uuid>.private.json`, next to the workspace and outside anything a model can name, written whole through a
  temporary file. One instance per assistant, cached by the service and shared by its views. `isMarked` is the path itself, `isPrivate` the
  path or a folder above it.
- **The access.** `JoiWorkspaceService.Access.of(model, privacyMode)`: `PRIVATE_TURN` for a private model in privacy mode, else `PUBLIC`.
  `open(joi)` is `ALL`, the user's view only. `open(joi, PUBLIC)` is the platform's
  `VirtualFileSystem.hiding(privateFiles::isMarked)`: the platform asks for the path and each folder above it, and a hidden path is not
  listed, walked, read (`@file:` too, it reads through the file system), written over, nor a folder with one in it deleted, moved or
  copied whole. Every view is `listening(privateFiles.listener(access == PRIVATE_TURN))`: under the workspace's lock a move or copy carries
  the marks at and below its source (a copy keeps the old ones; something private through a folder above it is marked where it lands), a
  delete drops them, a clear drops all, and in a private turn what is written, created, moved or copied is marked.
- **Who gets which.** `WorkspaceTools` (her file functions, `view_image`, `save_chat_image`), `FileOfferFunctions`, `CallToolsStep`
  (the pictures of `view_image`) and `WebTaskServiceImpl` (a task: the access of the task's model, with the mode as it is) pass the access;
  the Files tab uses `open(joi)`.
- `setPrivate(joi, path, on)` refuses to mark what is not there; `clear` drops the marks with the files. The marks of a purged assistant
  stay on the disk with her folder.

`WorkspaceTest` of `joi-core` checks what a public view and the functions show and refuse, the access of a model, that the marks follow moves,
copies and deletes, and the marking of a private turn; `PrivateFilesTurnTest.herPrivateFilesAreKeptFromAnExternalModelAndWhatSheWritesInPrivacyModeIsPrivate`
and `aPrivateChatModelDoesNotSeeHerPrivateFilesWithPrivacyModeOff` run it through her turns, `JoiFilesPartTest` the lock.
