---
label: Privacy mode
icon: lock
order: 746
covers:
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/PrivacyService.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/impl/PrivacyServiceImpl.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/chat/PrivacyNotes.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/chat/PrivacyTools.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/components/PrivateModel.java
  - joi-core/src/main/java/com/github/enerccio/joi/ui/widgets/RoleModels.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/templates/PrivacyTemplateData.java
  - joi-core/src/test/java/com/github/enerccio/joi/domain/service/PrivacyTest.java
  - joi-server/src/test/java/com/github/enerccio/joi/domain/service/PrivateFilesTurnTest.java
verified: 1f85fdc
---

# Privacy mode

Privacy mode keeps a talk in the house while she otherwise uses an external model (see `DESIGN.md` → Privacy mode, and the user's page
[Privacy](../user/privacy.md#privacy-mode)). This page is about how it is built.

## The pieces

| Piece | What |
|---|---|
| `Joi.privacySince` | the switch: when it was turned on, null while off (an extended attribute; `isPrivacyMode()`) |
| `PrivateModel` | the mark of a text model on the user's own network, in the AI's `joi` attributes (`{"joi": {"private": true}}`), set in `JoiAIDialog` |
| `PrivacyService` | `set` (the switch, its note and the nodes), `privateRole` (the private model of a role), `turnModel` / `privateChatModel` (the model of a private turn), `privateModel` (the model of a full text), `privateDescriber` (the private model that describes an image), `prompt` (her system prompt's section), `watch` |
| `privateChatModel`, `privateReasoningModel`, `privateAuxiliaryModel`, `privateSummaryModel` | the model of each role in privacy mode, extended attributes of `Joi` and `JoiUserSetting` (`PersonaAttributes`), edited with `RoleModels.fillPrivate` / `setPrivate` in `UserSettingsPart`, `JoiAboutPart` and `SummaryFields` |
| `PrivacyNotes` | the public view of a list of messages: each run of private ones becomes a `Hidden` piece, rendered as the notes `PRIVACY_ENTERED` and `PRIVACY_LEFT` |
| `PrivacyTemplateData` | `{{at}}`, when the mode was turned on or off, for `PRIVACY_PROMPT` and the notes; not `{{time}}`, the platform's macro of the current time, which would change the prompt every turn |
| `PrivacyTools` | her function `set_privacy_mode(on)`, offered in every turn |
| private tools | a tool offered only in a private turn, and its tasks only in privacy mode: `ToolPermissionService.offered`, a node's `privateOnly` (see [Server tools → Private tools](tools.md#private-tools)) |
| `ChatMessage.privateMode`, `Memory.privateMode`, `Summary.privateMode` | columns from V1 (no migration); `Summary.fullSummary` and `fullModelUsed` are extended attributes |

## The switch

`PrivacyService.set(joi, on, by, node)` reads her again, does nothing when the mode is already so, refuses to turn it on without a private
chat model (`IllegalStateException`), writes `privacySince` through `JoiService.update` (so a change of anything else meanwhile is kept),
writes a note (`ChatService.log`, kinds `privacy.entered` and `privacy.left`), sends the `privacy` frame to her nodes
(`CharacterStages.privacy`), asks the summarizer to look at her now (`SummarizerService.check`: her turns run on another chat model from now
on, and when her history no longer fits it, an `AUTO` job is queued at once instead of at the minute's look or in the user's next turn) and
calls the watchers. The callers are the Chats tab's switch (`JoiChatsPart`, `By.USER`), a node's `privacy`
frame (`NodeServiceImpl.privacySwitch`, `By.NODE`; a refusal is `error` `conflict` with the frame's id, then the mode as it is) and her
function (`By.HER`). The Chats tab follows a switch made elsewhere through the note of the `logged` feed.

## The model of a role

`PrivacyService.privateRole(joi, role)` reads her again (the caller's copy may be old) and walks the role and the roles it falls back to
(summary → auxiliary → deep reasoning → chat, as outside privacy mode). For each: the model chosen for privacy mode (hers, then the user's)
when it is still marked private and not deleted (`usable`); else the role's own model when it is private (Chat: `ChatService.chatModel`);
else the first private model marked for the role. Null for none: the caller refuses the work. `privateChatModel` is the Chat role (no
fallback, Chat is the last). `privateModel(joi, preferred)` takes the summary model chosen for privacy mode first, then `preferred` when
private, then `privateRole` of Summary. `privateDescriber` takes the private deep reasoning, then chat model when multimodal, else the
first private multimodal model.

Her tasks: `WebTaskServiceImpl.execute` runs a task on `privateRole` of deep reasoning when privacy mode is on or the message that started
it was private (`privateOrigin`, read by id: `JoiTask.originMessage` is lazy), and fails it with "no private model" when there is none.

## A turn

`PrepareStep` reads the mode when the turn begins and puts it in `TurnProperties.PRIVATE`. A private turn moves to
`PrivacyService.privateChatModel` with `TurnController.setAi` when its model is not private, and fails with `NoModelException` when there
is none. Whether the turn is private (`TurnProperties.PRIVATE` and `PrivateModel.is(controller.getAi())`) decides what it reads; a private model with
the mode off reads what an external one does, since its reply is public and would reach an external model later:

- `memoryService.important` and `recalled` with `withPrivate`, `MemoryTools.recall` too;
- `summarizerService.prompt(joi, full)`: `Summary.text(full)`, the full text when there is one;
- `PayloadStep`: an external model gets `PrivacyNotes.publicView` of the history; the notes of a run go before the next words of the user
  (`join`), the words of this turn too when the run is at the end. A private model gets the messages as they are.

`StoreStep` stores `privateMode` from the property and `externalModel` from the model. `MemoryTools.remember` writes a private memory in a
private turn; events told in a private turn are told again when the mode is left while it runs (see [Events](events.md#when-the-turn-does-not-tell-her)); `MemoryServiceImpl.create` makes a memory the user adds private while the mode is on. `PrivacyService.prompt` is
`ChatTemplateData.privacy` (`{{#privacy}}` in the master template).

Images: in privacy mode `ChatImageService.canSee` counts only the private chat model (when multimodal) and
`PrivacyService.privateDescriber`, so `ChatService.checkImages` refuses an image (`NoVisionException`) when no private model takes
images, and the Chats tab's attach button follows the mode (`refreshVision`). In a private turn `PayloadStep` and `CallToolsStep`
call `describe(..., privately = true)`, which uses only the private describer and fails without one.

Her workspace: `WorkspaceTools` opens it with `JoiWorkspaceService.Access.of(turn model, PRIVATE)`, so only a
private turn sees the private files and what she writes in it is marked (see [Server tools](tools.md#private-files)).

Her body: `PrepareStep` passes the same flag to `BodyService.prompt(joi, profile, from, secret)` and `BodyService.state`, and `BodyTools` reads
`TurnProperties.privateTurn` in `collect` and passes it to `changePart`, `wearOutfit`, `switchBody` and `bodyInfos`. With it, the
private versions of the descriptions are read where the user wrote them (`Model.appearance(secret)`, `DescribedPart.sentence(model,
state, secret)`, `Appearance.of(model, state, secret)`, `Body.privateDescription`); a blank one falls back to the public text. The
overloads without the flag, the API and every queued event (`doSwitch` with `false` for the user's switch) read the public texts. Outfits
the same: `Outfit.description(secret)` in `appearance`, `bodyInfos` and `list_outfits`.

A private animation (`AnimationPack.privateOnly`, `offered(secret)`) is a filter: `AnimationTools` drops it from `play_animation` and
`set_stance` outside a private turn, and `BodyService.state` from the stance and the ledger (`packName(uuid, secret)`). `PrivacyServiceImpl.set`
ends a private stance when the mode goes off.

Not checked in a private turn: the search sources and page readers of the web tools, and speech, run where they always do (see
`DESIGN.md` → Privacy mode, Not built yet).

## Summaries

`SummarizerServiceImpl.Work` writes the two texts (see [Summaries](summaries.md#two-texts)):

- `summarizeMessages`: with a private message among them, `completePrivate` asks `PrivacyService.privateModel` (the summary model chosen for
  privacy mode, else her summary model when private, else `privateRole` of Summary) for the full text from the whole transcript, in its own `InferenceSession`; the summary model gets
  the transcript of `PrivacyNotes.publicView`. With nothing public left, the notes are the public text and no model is asked.
- `rollDay` and `rollPeriod`: when a source has a full text (`PeriodData.secret`), the private model reads `PeriodData.entries(true)`
  and the summary model `entries(false)`, each through `rollUp` with its own budget (half its context), so a roll-up too long for a small
  private model is put together in parts. One source alone passes both texts on.
- `parts`: a day with private messages is cut to the smaller budget of the summary model and the private model (`privateAi`), since the
  private model reads every part whole. `config` takes the limit of the history from `PrivacyService.turnModel`: in privacy mode the
  private chat model, so `AUTO` and a turn's `makeRoom` leave a history that fits it.
- `keep(summary, result, full)` stores both; without a private model `full` is null and only the public text is written.

`SummaryService.edit(joi, id, public, full)` is the user's edit (the Summaries tab): a blank full text, or the same as the public one, is
none, and `privateMode` follows whether there is a full text.

## The clients

The `privacy` frame (`PrivacyState`, protocol 1.19, see [The protocol](protocol.md)) goes both ways. `NodeSocket.privacy(on)` sends it and
`Listener.privacy` gets the server's state. The JavaFX node's `ChatPane` has a `ToggleButton` that shows the server's word (a click sends
and puts the button back until the answer comes), `JoiNodeCli` takes `/private on|off`, and the apps' `ChatModel` keep `privacyOn` and send
with `setPrivacy` (an error with the frame's id is shown in the chat).

## Tests

`PrivacyTest` runs it with the fake model: the switch without and with a private model, a private turn on the private model, what an
external model, a private one with the mode off and a private turn read, her function and private memories, the two passes of a summary and of a roll-up, a private model with a shorter context (the day's parts, a roll-up in parts, the history
summarized for the private chat model in privacy mode, and at once when the mode is turned on), the edit, and an image in privacy mode (seen or
described only by a private model), the private model of each role along the chain (`eachRoleHasAPrivateModelChosenOrFoundAlongTheChain`), and her private files (hidden outside a private turn, also from her private chat model with the mode off; marked when written in privacy mode). Two tests keep the model server's cache: the next turn's prompt starts as the last one's did (privacy
mode on, and a private model with it off), and the notes give the time of the switch, not of the turn.
`ModelAppearanceTest.aPrivateTurnReadsThePrivateVersionsAndEverythingElseThePublicOnes` checks the private versions of her body's descriptions
(the fallback, her prompt, her functions, the events, the panel) and `JoimServiceTest` that the `.joim` carries them; `BodyOutfitsTest.anOutfitsPrivateDescriptionIsReadOnlyByAPrivateTurn` the outfits;
`PrivacyTest.aPrivateAnimationIsHersOnlyInPrivacyModeAndItsStanceEndsWithIt` the animations, and `JoiaTest` the mark in the `.joia`.
`WebTasksTest` runs a task in privacy mode on the private deep reasoning model and fails one without a private model;
`PersonaAndSettingsTest.eachRoleHasItsModelInPrivacyModeListingOnlyPrivateModels` the boxes.
`NodeServiceTest.aNodeSwitchesPrivacyModeAndEveryNodeOfHersIsTold` checks the frame, `JoiSummariesTest` and `JoiMemoriesPartTest` the tabs,
and the apps' `ChatModelTests` / `ChatModelTest` the switch on the phone.
