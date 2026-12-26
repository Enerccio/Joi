---
label: A chat turn
icon: sync
order: 750
covers:
  - joi-core/src/main/java/com/github/enerccio/joi/domain/chat
  - joi-server/src/main/java/com/github/enerccio/joi/domain/chat
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/impl/ChatImageServiceImpl.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/tools/AssistantToolOrder.java
verified: 1e50487
---

# A chat turn

A turn follows the design of Marginalia's story generation, simplified and without its UI.

A turn is in a **profile** (`TurnInput.profile`, see [Bodies and models](bodies.md)): a node's turn gets the profile of its node, `ChatServiceImpl.chat` gives the one of her last turn to a turn
from no node, and `PrepareStep` renders her body section for that profile (`BodyService.prompt(joi, profile, last)`, with `{{profile}}`) and the state of her body
(`BodyService.state`, with `{{profileFrom}}` when she moved; `TurnProperties.BODY_STATE`) and remembers it. Her
body functions (`BodyTools`, `AnimationTools`) read the profile from the turn's input. A private turn gets the private versions of her body's
descriptions and her private animations (`BodyService.prompt(..., secret)` and `state(..., secret)`; see [Privacy mode](privacy.md#a-turn)). It is in `domain/chat/turn`, run by `ChatServiceImpl`.

## The steps

Each step (`TurnStepType`) is a bean listed under the chat service in `joi-core-services.xml`:

| Step | What it does |
|---|---|
| `PREPARE` | today's mood (a new one is written with `JoiService.saveMood`, never by saving the turn's copy of her), privacy mode (a private turn moves to a private model, `setAi`), the data of her system prompt |
| `PAYLOAD` | the prompt and the latest messages (for an external model, notes in place of the private ones) |
| `TOOLS` | what she may call |
| `INFERENCE` | one round of the model |
| `CALL_TOOLS` | the calls of that round |
| `STORE` | the `ChatMessage` and its prompt |
| `SPEECH` | the speech of the reply |
| `CLEANUP` | closes the turn |

`INFERENCE` and `CALL_TOOLS` loop until a round has no calls. After the platform's `MAX_FUNCTION_ROUNDS` the model must answer in text. The exception is a round that has said its words and made only calls whose result says nothing (`ToolEffects.needsNoAnswer`: `play_animation`, `set_stance`, `end_stance`, `set_expression`, `set_mood`, a node's
`notify`, all succeeded): `CALL_TOOLS` ends the turn at `STORE` for it, since the next round would have nothing to add (a small model fills it with nothing until its
token budget is gone).

## Everything is asynchronous

A step hands over through callbacks and never waits on a thread. A listener holds the turn until it calls `chain.next()`, and a function
answers through its continuation, so a node's tool or an approval can answer minutes later. `ChatService.chat` returns a future; the turns of
one assistant still run one at a time. The work runs on virtual threads in the caller's request scope, so it acts as the caller.

A turn is also one **job** in the administrator's log (`TurnJob`, kind `chat`): opened on the thread of the first step, entered by every other
thread of the turn next to its request scope, so every request to the model and her speech is a call of it; it ends completed, failed or
cancelled with the turn. `ChatService.running()` lists the turns that wait or run (`RunningTurn`), for the page `/jobs`. See [Jobs](jobs.md).

## Events

`TurnEvents` has two kinds of hooks:

- **Listeners** (`addEventListener`) change the turn: the template data, the payload, the functions (`COLLECT_TOOLS`, after the
  [providers](#who-offers-her-functions) added theirs), a call before it runs (a
  listener may answer instead: a refusal, the user's answer), its result, the reply before it is stored, the text she speaks. They can stop the
  turn through its cancellation token.
- **Observers** (`addEventObserver`) only watch, synchronously. The pieces of the reply are for observers only.

The watchers of her conversation (`ChatService.watch`, a `Feed`: the Chats tab) are told when a turn is asked for (`queued`), when it
leaves the line (`started`), each piece of reasoning and reply (`reasoning`, `text`), each function about to run (`tool`) and its end
(`finished`). The engine wraps the caller's listener (`TurnEngine.Watched`) to tell them the pieces.

The caller's listener (`onReply`, `onAudio`) may fail, for example a stream whose client left. Its error is logged and the turn goes on: her
speech and the steps after the store still run.

`AFTER_CLEANUP` comes for every turn with its outcome (`TurnOutcome`).

Who hooks in: `WebTools` writes her section about the web at `AFTER_TEMPLATE_DATA` (only when she can search), an extension listens to the events it names (`onTurnEvent`, see
[Extensions](extensions.md)), and the summarizer and the tasks watch `AFTER_CLEANUP`. Her functions come from the [providers](#who-offers-her-functions), not from listeners.

## A turn that fails after some rounds

A round can fail (the model's server answers an error, a round uses its whole token budget without a word) after earlier rounds answered and called functions. Those
words had streamed to the clients and the functions had run, so the engine does not drop them: before the cleanup, `TurnEngine.keepWhatHappened` sends a failed turn that has
words or calls to `STORE` once (never one that was cancelled, or failed before it did anything). The message is stored with the reply and tool calls so far,
`TurnProperties.PARTIAL` is set, the speech is skipped (`StoreStep` goes to `CLEANUP`), and a note of the type `LOG` and the kind `turn.failed` carries the reason into the
conversation: the web chat and the nodes (as a `log` frame) show it and the model never sees it. The turn still ends as a failure: the caller's future fails, the node gets `error`,
the job and the outcome are `FAILED`. `ChatTurnTest` has the case (the second round uses its budget after a call).

`ChatService.stop(joi, conversation)`, which Joi does not call, is the exception for a stopped turn: what she had shown, the words of the round that ran included, is stored as her reply with `PARTIAL` set, and
the outcome is `STOPPED`. A turn that has shown nothing stores nothing.

## Who offers her functions

A source of functions is a bean that implements `TurnToolProvider` (`domain/chat/turn`), with its entry in `joi-core-services.xml` (the core's) or `services-config.xml` (the assistant's):

| Method | What it says |
|---|---|
| `order()` | its place among the others, the lowest first |
| `collect(event)` | adds its functions: `event.setFunctions(event.getFunctions().and(mine))`, and `TurnProperties.keep` for the results that stay in her history |
| `readOnly(function)` | the function is its own and changes nothing (default: no) |
| `noAnswer(function)` | the function is its own and its result says nothing the model could use (default: no) |
| `afterRound(controller)` | a message that follows the results of a round, null for none (the default) |

`TurnToolProviders` finds them by type (an `ObjectProvider`, looked up at each use, since most providers use services that use the chat), so
the turn names none of them. `ChatServiceImpl` makes its `collect` the first listener of `COLLECT_TOOLS`: the providers come in their order, then the
listeners anyone added (an extension's `onTurnEvent`), which see all of the functions. A provider that throws is logged and left out, one that `needsBody` is left out of a conversation where she has no body (`ConversationContext.body`; Joi has her body in all), and a stopped turn asks no more
of them. `ChatService.alertFunctions(joi, kind)` runs the same listeners outside a turn, for an alert of hers (a `Collector` in place of the turn,
`TurnProperties.ALERT` set: the nodes' tools and the alert functions stay out; see [Alerts](alerts.md)).

The order is part of the prompt the model server caches, so the numbers are constants that never change. The core's are in `CoreToolOrder`, the
assistant's in `AssistantToolOrder` (`domain/tools`); they are 100 apart, so a new source fits between two. Two providers with one number stop the start of the server.

| Order | Provider | Side |
|---|---|---|
| 100 | `NodeServiceImpl`: the nodes' tools, `decide_part_change` | assistant |
| 200 | `WorkspaceTools`: `list_files` and the other file functions, `view_image`, `list_chat_images`, `save_chat_image`; between them what the application adds (`WorkspaceFunctions`), Joi's `offer_file_to_clipboard` and `offer_file` (`FileOfferFunctions`) | core |
| 300 | `JoiExtensions`: the functions of the extensions | assistant |
| 400 | `ExtensionTasks`: their functions that run as tasks | assistant |
| 500 | `BodyTools`: `change_body_part`, `list_outfits`, `set_outfit`, `list_bodies`, `switch_body` | core |
| 600 | `AnimationTools`: `play_animation`, `set_stance`, `end_stance` | core |
| 700 | `MoodTools`: `set_mood` | core |
| 800 | `ExpressionTools`: `set_expression` | core |
| 900 | `MemoryTools`: `remember`, `recall` | core |
| 1000 | `AlertTools`: `set_alert`, `list_alerts`, `remove_alert` | assistant |
| 1100 | `PrivacyTools`: `set_privacy_mode` | core |
| 1200 | `WebTools`: `web_search`, `fetch_page` | assistant |
| 1300 | `DirectWebTools`: `search_web_now`, `read_web_page_now` | assistant |
| 1400 | `WebResultTools`: `recall_web_result` | assistant |

`ToolEffects` (a bean) asks every provider: `changesState(function)` is true unless one says `readOnly` (a node whose connection is lost lets a turn finish that has
changed something), `needsNoAnswer(function)` when one says `noAnswer`. Both take any name, also one that is not offered now. `ToolsGoldenTest` records the functions and their order (see [Testing](testing.md)),
`TurnToolProvidersTest` has the ordering itself.

**The tools are the same every turn.** The model renders the functions into the prompt before the history, so a function that comes and goes makes the server's cache of the prompt start over (a part
request that opens, a body with no outfit, a file in the workspace, a node that connects). Joi's own functions (`decide_part_change`, `change_body_part`, `play_animation`, `set_mood`, the outfit and
body functions, `list_files` and the other file functions, `offer_file_to_clipboard`) are therefore offered in every turn and fail with a message when there is nothing to work on; a schema carries an `enum` of names only
when it has a name (an empty `enum` is no schema). What the user or a node decides stays conditional, and so does `view_image`, which depends on the model (it is there when her chat model is multimodal; the pictures it asks for come in a message after the results of the round, from `WorkspaceTools.afterRound`; `CallToolsStep` adds that message and then the pictures of the nodes' tool results the same way, from `ToolImages`, described for a model that cannot see them: see *Pictures in a tool result* in [The protocol](protocol.md)): a denied server tool, a search with no source, the tools of a node's manifest. Their texts are the same too: a description or schema never holds the time now or anything else that changes between turns (`set_alert` names the server's zone, not its clock; the time now is in the results of `set_alert` and `list_alerts`). `StoreStep.promptText` keeps the definitions in the stored prompt as its first entry (role `functions`: name, description, schema), so Prompt info (`MessagePromptViewer.formatPrompt`) and the diff of two prompts show such a change. `AlertsTest` compares the `tools` of two turns at different times and checks the stored entry.
`NodeServiceTest.theToolsAreTheSameWhetherARequestIsOpenOrNot` has the case.

## Privacy mode

`PrepareStep` reads privacy mode when the turn begins (`TurnProperties.PRIVATE`) and puts a private turn on a private model. Whether the
turn is private (the mode on, so a private model) decides what the prompt holds: the full or the public texts of the summaries, private memories or not, and the
private messages or the notes that stand for them (`PrivacyNotes`), and whether her workspace functions see her private files
(`JoiWorkspaceService.Access`, in `WorkspaceTools`), and whether the tools marked private are offered at all
(`TurnProperties.privateTurn`, see [Server tools → Private tools](tools.md#private-tools)). `StoreStep` stores the message's `privateMode` and `externalModel`.
See [Privacy mode](privacy.md).

## Her mood

A mood changes in one place, `ChatService.changeMood(joi, key, byUser)`: it saves the mood (`JoiService.saveMood`), writes a note (`log`, never given to the model), tells
the watchers (`watchMoods`: `NodeService` sends the `mood` frame to her nodes, a watcher as for `watchLogs` so that no service needs the other), and, when the user
changed it and she has chatted, queues `mood.changed`. The day's roll tells the watchers too. `MoodTools` offers `set_mood` to every turn: her
own choice, so no event. The face of a mood is `Mood.face` (`MoodFace`, the built-in value changed by the user's `MoodSetting`), sent with the frame.
`ExpressionTools` offers `set_expression` the same way: the expressions of the active body's model (`BodyService.expressions`: its mood presets but
`neutral`, and its own ones, with something bound) as an enum, `strength` (0.1 to 1) and `seconds` (1 to 60), clamped; `CharacterStages.express` shows it (see
*Where she is shown* in [Bodies and models](bodies.md)): the `expression` frame (`ShowExpression`, protocol 1.15) to her nodes. Nothing is stored and there is no event. It is `readOnly` and
`noAnswer`, like `play_animation`.

## The prompt is built for the model's cache

Every request to a model carries a cache key, the header `X-Session-ID`, as in Marginalia: `JoiInference.open(action, joi, ai)` opens the
platform's `InferenceSession` (kind: the action; scope: `joi:<uuid>/model:<uuid>`) around the call that starts the request, and the inference
service sends `InferenceServices.currentSessionId()`, an HMAC of the user and of both. The actions are `CHAT` (`InferenceStep`), `SUMMARIZE`
(`SummarizerServiceImpl.execute`, around the whole job), `TASK` (`WebTaskServiceImpl`, around `WebResearch.run` and an extension's task), `DESCRIBE_IMAGE`
(`ChatImageServiceImpl.describe`) and `APPEARANCE` (`AppearanceServiceImpl.ask`, no assistant). The scope must be open on the thread that
starts the request, and the user is the one of that thread's request scope; without one the request goes without the header. A server with a
prompt cache per key (a proxy in front of llama.cpp saving a slot per key) keeps her conversation apart from her summaries and tasks.

A model reuses the work it did on a prompt only up to the first token that differs from the last one. So the prompt changes as late and as
seldom as it can:

- The **system prompt** is the same from turn to turn: no clock, and of her memories only the important ones, oldest first. Her
  summaries (`SummarizerService.prompt`, the section `{{#summaries}}`) are in it too and change only when a summary is made; the history
  of the prompt is **every message no summary covers** (`ChatMessageService.findLatestExchangesSince` the end of the last summary), with no
  count: a count would slide by one message a turn and the model server would process the whole history again every turn.
- **Kept tool results.** An exchange whose calls are kept (`ToolUsage.kept`: the function was marked with `TurnProperties.keep` while the
  tools were collected, and the call worked; `CallToolsStep` decides it once) is replayed by `PayloadStep.keptCalls`: after the user's message,
  her call with the kept ones only (`LLMChatMessage.ofToolCalls`, ids `kept_<message id>_<n>`), their results, then her reply. Calls that were
  not kept leave no trace. The same stored usages make the same messages in every prompt, so the cache keeps them.
- **Web results once.** A long web result (a block `[Web result r12: …]`, longer than 1500 characters) in a kept call's result or in an earlier
  message's input (a task's event) is a note in the later prompts (`ResultBlocks.brief` in `PayloadStep`); it was shown in full in its own turn,
  and `recall_web_result` brings it back. The note is made from the text alone, so it is the same in every prompt (see [Server tools](tools.md)).
- **A reply cut off.** A reply a device lost its connection while receiving (`ChatMessage.deliveryLost`, set by `NodeServiceImpl.closed`:
  a turn that goes on without the node, or a `done` sent at most `DELIVERY_LOST_MILLIS` (3 s) before; `ChatMessageService.markDeliveryLost`)
  gets the note `DELIVERY_LOST_NOTE` (`DeliveryLostTemplateData`, `{{node}}`) before the next user message, in `PayloadStep`. It is stored with the
  message, so the note stands in the same place in every prompt after.
- **A turn that would overfill the context.** `PayloadStep.overfills` estimates the prompt (the system prompt and the words by characters / 4,
  the history by `MessageTokens`, the turn's images by their pixels). Past `JoiDefaults.HISTORY_PROMPT_PERCENT` (80) of the chat model's
  `maxContext`, it calls `SummarizerService.makeRoom` once (`TurnProperties.ROOM_ASKED`) and returns; when the future completes, the turn goes
  on with `jumpTo(PAYLOAD)`, so the system prompt with the new summaries and the shorter history are made again. What she is told of the
  summaries is `TurnProperties.SUMMARY_EVENTS`: `PayloadStep.inputText` puts it before the words, and `StoreStep` stores the message with it.
  A failed summary is logged and the turn goes on with the whole history. A model with no `maxContext` is never checked.
- When a message was said is **in the message**: a line from the template `MESSAGE_STAMP` (made by `MessageStamps`, put only in the prompt, never
  stored) comes before a message of the user or an event for the first message of the prompt, after a pause of 10 minutes or more, and when
  the day changes.
- The state of her body (`BODY_STATE`: what she wears, the state of her parts, how she looks, her stance) comes **after the newest message**, in that
  prompt only and never stored, so a part, an outfit or a stance changed leaves the system prompt and the history to the cache. Her body section in the
  system prompt (`BODY_PROMPT`) has only what stays the same while she is in a body. `NodeServiceTest` (the stance) checks that the system prompt is the
  same before and after and that no earlier message carries the state.
- The memories that fit a message (`MemoryService.recalled`) come **after the message**, from `RECALLED_MEMORIES`.

## Images

A message may carry images (`TurnInput.images`, the uuids of uploads: see *Images* in [The protocol](protocol.md)). `ChatServiceImpl.chat` checks them first (`checkImages`: the user's own, at most 4, and
`ChatImageService.canSee`, else `NoVisionException`) and lets the words be empty when there is an image; an event never has images. `StoreStep` writes their uuids into the message's
extended attribute `images` and `ChatImageService.attach` ties the uploads to it (they are no longer swept); its prompt record keeps the attachments' name, type and size, never the bytes.
`ChatImageService.store` keeps the size of the scaled image in pixels in its resource's attributes (key `joi.chatImage`, `width`, `height`;
`Resource` is an `ExtendableEntity` since Marginalia's V33, Joi's `V2__resource_extended.sql`), so `find` reads no file; an image stored before
reads its size from the file's header on its first `find`, which then keeps it on the resource. `StoreStep` also keeps the images' estimate of tokens on the message (`imageTokens`, `ChatImageService.tokens`)
for the summaries' count (see Summaries).

`PayloadStep.withImages` gives every message of the history and the current one the same form **in every turn**, because the form is part of the cached prompt: a multimodal chat model
(`AI.isMultimodal`) gets each image as an `LLMAttachment` (the stored JPEG, so the same data URL every time) after the words; any other model gets the template `IMAGE_NOTE` once for each image,
with the text the describer wrote. The describer is her deep reasoning model, else her chat model, when it is multimodal (each role hers, else the user's: `ChatImageService.describer(joi)` = `AppearanceService.model(joi)`; in a private turn only a private one, `PrivacyService.privateDescriber`, through `describe(..., privately)`); for the current message of a chat model that cannot see, `PayloadStep` has it
describe the images (`describe`: one blocking round of `IMAGE_DESCRIPTION_PROMPT` with the image and the user's words, five minutes at most) and keeps the notes in the turn's properties
(`TurnProperties.IMAGE_NOTES`); `StoreStep` stores them as the message's `imageNotes`, so the next prompts read the note and never ask the describer again. A message of the history that has
images and no words is in the history like any other. The summarizer's transcript has "[attached an image: note]"; deleting a message deletes its files (`ChatMessageServiceImpl.deleteMessages`
→ `ChatImageService.deleteOf`). `ChatImages` is the pure part (decoding, EXIF orientation, scaling to 1568 pixels, JPEG) and has its own test.

The pictures of a node's tools (`tool_result.images`: the node's `view_image`, a page's screenshot; not the server's `view_image`,
whose chat images are already the user's messages') are given to the model in their turn only. `CallToolsStep` collects the uuids it showed in `TurnProperties.TOOL_IMAGES`; `StoreStep` writes them into her message's extended
attribute `toolImages` and links them with `ChatImageService.attach`, and `deleteOf` deletes them with the message. A turn that stops before
`StoreStep` leaves them unlinked, and the sweep deletes them. Later prompts do not give them again. The API's history carries them as `ChatEntry.toolImages` (1.16).

## Inference

`InferenceStep` runs a round. The guard against a call written as text (`CallTextGuard`, a setting of the AI in `joi` attributes) holds back the
first words of a round until they are known to be words; a round that opens with a call is cancelled and asked again, twice at most. The
placement of the function-call rule, images and function definitions are settings of the AI, written into the request by the platform.

## Tasks after the reply

A tool call can start a **task** (`JoiTask`, `WebTaskService`): a call to inference of its own that does not start during the reply. It waits
(`QUEUED`) until the message that started it is finished, spoken included, and then runs on the deep reasoning model, one at a time per
assistant. Its result comes back to the conversation as an event message that the server starts as a turn, so she tells it in her own voice. The event also carries what she asked for (the whole question, when the title is cut short) and the
message of the user she started the task for (`WebTaskServiceImpl.origin`: the latest message of the user before the task was made), so what
that message asked besides the answer (the result on the clipboard, say) is still in front of her when the task is done.
This matters with one GPU that swaps models: the reply holds the conversation and TTS models, and only after she has said "I'm on it" does the GPU
switch.

## Streaming

The HTTP chat returns the whole reply or a server-sent stream; the node WebSocket streams the same turn as frames that refer to the `say`: `reasoning`,
`text`, `tool`, `reply`, `audio`, `done`. See [The protocol](protocol.md). Speech is cut into pieces and sent as one TTS job per piece: the first piece
alone, each next one at most twice the one before up to the model's chunk size, so piece 2 renders while piece 1 plays. When a reply was spoken,
`ClipWriter` joins the pieces into one clip while they are rendered (wav pieces under one header, mp3 one after another; never all in memory), stored as a
resource of the user and kept on the message (`ChatMessage.clipResourceId`).

## Notes

A `ChatMessage` of the type `LOG` is a note for the user (`ChatService.log`). The prompt reads `findLatestExchanges`, which leaves notes out;
`hasAny`, `findLastSentAt` and `findBetween` leave them out too.
