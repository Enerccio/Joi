# Verification log

A log of which model verified which commits. The rules are in `CLAUDE.md`, the reason is in `DESIGN.md` → Code base and
style → Who wrote and who verified the code.

**Verified up to:** the commit after `efbbfd2` (the whole code in three passes up to `3dd8af1`, then each commit after it written by
another model or by nobody recorded; the commits written by the verifying model count as verified by their author).
Every commit after that line (`git log <hash>..HEAD`) is unverified, unless its row under Written by names the verifying model.

**The verifying model** is `claude-opus-5-5`, the strongest one. A commit it wrote itself needs no verification pass: reading it
again with the same model is a second look the user may ask for (before a release, say), not the check this log is for. The next
verification goes over the commits after "Verified up to" that were written by another model or have no row under Written by.

**Latest commit when the log started:** `6dad9e5`

## Verifications

A row says a model reviewed the commits, not that they are correct. The notes say how: what was read, whether the
tests were run, what was fixed. **Reasoning** is the reasoning (effort) level the verifying model ran at, as its
environment reports it (`CLAUDE_EFFORT`); a lower level reads less carefully, so a later verification may want to redo it. The commits the verifying model makes during a verification (fixes, docs, stamps) are part of
its row and verified with it: "Verified up to" moves to the newest of them. Do not rebase or squash verified history: the hashes here would point at nothing.

| Date | Verified by | Reasoning | Commits | Notes |
|------|-------------|-----------|---------|-------|
| 2026-11-21 | `claude-opus-5-5` | `medium` | everything up to `af4ccb0` (whole code) | Read in full: the API and node endpoint, the node protocol records in use, the chat turn and its steps, NodeService/NodeSession, all domain services and repositories, entities, summaries, web tools, bodies and animations (SpringBones, ModelCapabilities, conversion, Blender, joim/joia containers), extensions, jobs, workspace tasks, and the node core (ServerClient, NodeSocket, settings, tools, clipboard, notifications, PartStaging, renderer server). The tts package was diffed against Marginalia's audiobook plugin it was copied from and its Joi parts read. Swept, not read line by line: the Vaadin UI (HTML/JS injection, uploads, raw-id lookups, admin gating, threads; the chat deletion and summarize paths read), the JavaFX app (threads, processes), the converter scripts, the frontend and renderer JS, the YAML/JSON schemas (SchemaContractTest), the SQL and Spring XML (booted by the tests). Fixed: duplicate node tool names; NodeSession.markClosed never called; StoreStep/SpeechStep listener errors skipping later listeners and leaking clips; web task drain race; distinct switch_body names; Summarizer get(-1) on an empty list; Blender timeout that never applied (hung Blender held the lock); FBX path from an archive not confined to the work folder; node cache file named by an unchecked server sha256; node socket stopped reading after a frame error; cycles in a VRM node tree (loops, stack overflow); VrmaFiles/UnityMaterial throwing on malformed input; a lost part batch in the node never told; a doc naming a missing class. Open, for the user: readers other than direct and the web/TTS "local" options let a non-admin reach the server's network (F6, F10, F10b); same-named bodies; a deleted assistant with a connected node. Tests run: 10 server classes (121 tests) and joi-node (58), all pass. |
| 2026-11-22 | `claude-opus-5-5` | `medium` | the parts of everything up to `af4ccb0` that the first pass only swept, and `2e5a0da` (its fixes); with it its own commits `cd7efe8` (the fixes below and the App settings and gate) and `1f8fe47` (docs and stamps) | Second pass. Read in full: the SQL (V1) and Spring XML, persistence and logback, the converter scripts, the protocol records, most of the Vaadin UI (main, widgets, workspace, access, jobs, tools, tts, Joi dialog and its tabs, body, outfit and model dialogs, ModelViewer, AppearancePanel, the parts for Jois, bodies, AIs, admin and trash, the personality, mood, preview and AI dialogs, the animation upload, import and export paths), the node's AvatarDirector, LookingGlassBridge, renderer tuning and preview, JoiNodeApp's threads and part staging, JoiNodeCli's questions, the renderer page's main.js, and the `2e5a0da` diff. Only scanned (async, files, saves, HTML injection): AnimationDialog, AnimationPackDialog, ClipPreview, SpringBonesPanel, ToggleGroupsPanel, the rest of JoiAboutPart and UserSettingsPart, the other JavaFX panes, joi-model-viewer.js and looking-glass.js (the rendering math was not reviewed). Fixed: the Joi dialog saved its older copy of her and a turn saved its copy when rolling the mood, each putting back what the other saved (her mood of the day, the user's edit), now `JoiService.update`/`saveMood`; the voice clip upload had no size limit (20 MB, enforced on the server); the outfit snapshots went into an unsynchronized map; an inline style. Also reviewed, uncommitted from the same session: the administrator's gate on private addresses for page readers and TTS servers (Administration → App settings). Open: same-named bodies; a deleted assistant with a connected node; search source URLs (SearXNG) are not kept off the LAN. Tests run: JoiApiTest, TtsAndAdminTest, BodyDialogTest, JoisPartTest, JoiAnimationsPartTest, JoiSummariesTest, BodyOutfitsTest, JoiMemoriesPartTest, ChatTurnTest, WebToolSettingsTest, WebTasksTest, JoiChatsPartTest, NodeServiceTest: all pass. |
| 2026-11-22 | `claude-opus-5-5` | `medium` | `61104d2`, `230a8e9` | Read the whole diff of `61104d2` and the code around it (WebSearchClient, WebHttp, PageFetcher, WebToolSettingsServiceImpl, WebTaskServiceImpl's scope of the owner, NodeServiceImpl.receive and hello, BodyServiceImpl, BodyDialog.store) and the stamps of `230a8e9`. Fixed (in `3dd8af1`): the search sources were checked by one DNS lookup and then looked up again by the client (DNS rebinding), and a proxy on the server's network was not checked (`WebHttp` gets `publicOnly`: the proxy is refused, or without one every connection is pinned to the address checked); the same pinning for direct page reads without a proxy; the redirect check that looked up hosts the proxy should resolve was dropped. Node and body changes: no findings (a check-then-create race of two dialogs naming a body at once is left: `create` checks again). Tests run: WebSearchClientTest (a new test), WebToolSettingsTest, WebTasksTest, PageFetcherTest, ToolsUiTest, BodyDialogTest, NodeServiceTest: all pass. |
| 2026-11-22 | `claude-opus-5-5` | `medium` | what the second pass only scanned, up to `230a8e9`; with it its own commit `3dd8af1` (the fixes of this pass and of the review of `61104d2`) and the stamps that follow it | Third pass. Read in full: AnimationDialog, AnimationPackDialog, ClipPreview, SpringBonesPanel, ToggleGroupsPanel, JoiAboutPart, UserSettingsPart, the JavaFX panes (AvatarPane, Chromium, ChromiumPane, ControlsPane, LookingGlassTuningPane, LookingGlassWindow, SpeechPlayer), Launcher, RendererPreviewApp, NodeShots and ShotCommands, `joi-model-viewer.js` and the renderer's `looking-glass.js` (the shaders and the camera math of the views read, not measured on the display). Fixed (in `3dd8af1`): a toggle taken by one group was still offered to the others (ToggleGroupsPanel); the node's screenshot command server took any request (a page in the browser could post a command) and wrote a picture under any name, also outside the out folder (now POST with a JSON content type, names checked); the viewer's download put the decoded bytes into a buffer of Content-Length, so a compressed or cut response threw or left zeros. Left: the Looking Glass quilt size is not capped by the GPU's largest texture (the user's own tuning). Tests run: ModelAppearanceTest (a new test), joi-node compiled with `-Pfx`, the viewer's download checked under node with a stream longer than its Content-Length. |
| 2026-11-22 | `claude-opus-5-5` | `medium` | `ddf8533`, `920e6fb`, `7236ba1`, `fed6fd5`; with it its own commit `0f75532` (the fixes below) and the stamps that follow it | The desktop app. Read in full: the server's local door (`ApiConfiguration.isLocalSocket`, `JoiApiServlet`, `JoiApi.local`, `AccessTokenServiceImpl.issueLocal` and `authenticate`, `AccessPanel`), the protocol 1.8 (`LocalToken`, its schema, `openapi.yaml`), `DesktopLauncher`, the node's `UnixHttp`, `UnixWebSocket`, `LocalMode`, `NodeInstance`, `ServerClient`, `NodeSocket` and the `JoiNodeApp` / `JoiNodeCli` / `Launcher` changes, the root and node POMs, the workflows (permissions, secrets, publishing off pull requests), and the docs and stamps of `7236ba1`, `fed6fd5` and `ddf8533`. The socket is safe as built: it sits in a folder of mode 700, and a TCP call can't pass as local (Jetty gives it a port). Fixed (in `0f75532`): two refreshes at once in the node (a call and the WebSocket, or two calls after a 401) made each other's token useless, the local token being replaced and a used OAuth refresh token ending the pairing; now one lock of the process, and a 401 refreshes only when nobody did meanwhile (`ServerClient.refreshAfter`); the fallback socket folder in a shared `/tmp` could be made first by another user, or be a link (now refused unless it is a real folder of this user); a chunk of negative size in `UnixHttp`; `ApiConfiguration` said the web UI is not served on the socket, while Jetty serves it there too (harmless: only the same user can open it). Left, for the user: the desktop's node shares `~/.joi-client` with a node paired to another server, and signing in locally replaces that pairing's credentials; the actions in the workflows are pinned by tag, not by hash. Tests run: joi-node (80, all pass, the local-socket ones included), JoiApiTest (25, pass), the launcher's socket folder checked by hand (fallback, private mode, a link refused); `DesktopLauncherTest` not run (it needs the WAR in `~/.m2`). |
| 2026-11-22 | `claude-opus-5-5` | `medium` | `5bb00a3`, `233b1b7`, `49ab65d`, `cfa8451`, `7768ec3`, `b489423`, `020429b`, `203475b`, `923bb1a`, `b0d2890`, `6c61caa`, `6318316`; with it its own commit `020b39c` (the fixes below) and the stamps that follow it | The desktop app's own home folder and the iOS app. Read in full: the `233b1b7` diff (`DesktopLauncher`, the `joi-node` scripts; it also settles the shared `~/.joi-client` left open in the last row), `SwiftGenerator`, `ProtocolSamples`, the `SchemaContractTest` change, the joi-protocol, root and `joi-ios` POMs, the renderer page's native mode (`main.js`), and the hand-written Swift: `JoiClient` (one refresh at a time, as the Java node now has it), `Credentials` and the Keychain store, `HTTP`, `FrameChannel`, `NodeConnection` (fresh credentials on each reconnect, final close codes), `CBOR`, `Containers` (bounds, hashes, streamed copies), `FileHash`, `AppModel`, `ChatModel`, `AvatarDirector`, `AvatarModel`, `BodyFiles`, `RendererBridge`, `AvatarView` and its scheme handler (`..` refused, body files by a map, not by path), `SpeechPlayer`, `Views`, `project.yml` (ATS opened for the local network only). The generated Swift was not read line by line: it is checked by `SwiftGeneratorTest` and its own tests. Fixed (in `020b39c`): the app kept one set of credentials whatever the server, so an app pointed at another server (after an error, or by the user) skipped the pairing and sent the first server's token to it (now the credentials are tied to the server that made them, `AppModelTests`); the web view was inspectable in release builds (now in debug builds only); the generator did not escape an enum value that is a Swift keyword, and a value `unknown` would clash with the case of unknown values (none is in the schemas yet). Left: the scheme handler reads her files on the main actor in 1 MB blocks (fine so far, a model of hundreds of megabytes takes many blocks); the app target itself (xcodebuild, the Simulator) was not built. Tests run: joi-protocol (19, `SwiftGeneratorTest` included: the generated files are unchanged), `swift test` of JoiProtocol (76), JoiClient (40) and JoiApp (49, three new): all pass. |
| 2026-11-22 | `claude-opus-5-5` | `medium` | `9b563d8`, `77d8718`, `cd82d3e`; with it its own commit `b34ee9c` (the fixes below) and the stamps that follow it | Pairing a phone by camera. Read in full: `DeviceAuthorizationServiceImpl` (offers: random, capped, ten minutes, one device each, forgotten when the dialog closes), the `JoiApi` change (an unknown offer is a 400 `invalid_request`), `PairPhoneDialog`, `AccessPanel`, the localization, `openapi.yaml` and the protocol 1.9, and the Swift: `AppModel.open` and `pairing(from:)` (only `joi://pair` with an http(s) server and an offer of URL-safe characters), `JoiClient` (the offer, the first poll at once, credentials the Keychain refused are an error), `Credentials`, `ChatModel.switchPart` (one at a time, a 20 s limit, answered on a lost connection), `AvatarModel` (the same files are not shown again), `Views` (Her look), `project.yml` and the ad hoc signing in the POM; the tests and docs of the commit. Fixed (in `b34ee9c`): the QR code was styled inline (now the class `pair-qr`); the build docs (CLAUDE.md, the developer and user build pages) did not install Marginalia's parent POM, so on a new machine the platform did not resolve (now `mvn -N install -f marginalia/pom.xml`, as the workflows do). Left: scanning a pairing link drops the current pairing before the new one works (it is the user's own scan); a failing approval warns on each poll. Tests run: PairPhoneDialogTest (3), JoiApiTest (27), `swift test` of JoiClient (42) and JoiApp (58): all pass; the app target was not built. |
| 2026-11-22 | `claude-opus-5-5` | `medium` | `69fb3b8`, `4eae084`, `0051157`, `1420cb9`, `532f872`, `714077a`, `e8faf68`, `3701cea`, `a4abc50`, `a86e400`, `f5b00b7`; with it its own commit `703ca40` (the fixes below) | Approval cards in the iOS app, lip sync, her face, moods. Read in full: the app's task questions (`ChatModel.answer` and `take`, `TaskQuestionCard`, `HistorySource`; the server resends the waiting tasks on each connect, `NodeServiceImpl.sendWaitingTasks`), `joi-lipsync.js` (the analysis: loudness, the consonant test, linear prediction and the formants, the FFT; `MouthPlayer`), the speech players of the node and the app and their numbering, `RendererServer` (speech, eyes, mood; pages in a copy-on-write list), the renderer page, the viewer's mouth and face layer, `AnimationFace`, `AnimationPack`, the `.joia` change and `joia.md`, `AnimationPackDialog`, `ModelViewer`, `ClipPreview`, `MoodFace`, `MoodSetting`, `PersonaServiceImpl.moods`, `ChatServiceImpl.changeMood` and `watchMoods`, `MoodTools`, `NodeServiceImpl.mood`, the protocol 1.10 (`MoodState`, its schema, asyncapi), `MoodDialog`, `JoiAboutPart`, `UserSettingsPart`, the node and app sides of the `mood` frame, the moods screenshot flow, and the docs of each commit. Fixed (in `703ca40`): the face layer left the point she looks at in the scene each time it was turned off; an animation with a face turned the layer on in the server's dialogs for good, so a later animation without a face, or the expressions the model dialog tries, still had her blinking and her expression overwritten (now the layer an animation turned on goes off with the next animation without one). Left: a new piece numbered 1 after the node loads her again could meet a stale track of the same number if no stop came between (harmless, the mouth only). Tests run: joi-protocol and joi-node (101), NodeServiceTest (34), ChatTurnTest (14), PersonaAndSettingsTest (12), JoisPartTest (7), AnimationsTest (7), JoiaTest (3), `swift test` of JoiProtocol (79), JoiClient (42) and JoiApp (66): all pass; the viewer change checked for syntax only, not in a browser. |
| 2026-11-23 | `claude-opus-5-5` | `medium` | `78260ee`, `e94d19a`, `889be06`, `1a543df`, `7bc4056`, `75c5946`, `da3bc3c`, `ce566dc`, `7026311`, `3c67cdc`, `63dc07b`, `fa86bea`, `2339dcf`, `05fd497`, `5fbb610`, `f84c852`, `13054e1`, `9f6433e`, `d150187`, `93c6450`, `446f8b5`, `1562731`; with it its own commit `c09c2f2` (the fixes below) | The voice line, the retried TTS lease, failed turns kept, CI, images in chat, the assistant workspace. Read in full: `LineOutput`, the `SpeechPlayer` and renderer changes (the `at` of a piece), `TtsServiceImpl.connectionDropped`, `ChatServiceImpl.keepWhatHappened` with `StoreStep` and `CleanupStep`, `CallToolsStep.afterCalls` (no round after a gesture), `AnimationConversionServiceImpl`, the Dockerfile and workflows, `AnimationPacksPart.checkForTest`, the `no_model` error of `NodeServiceImpl.greet`, `WebTaskServiceImpl.origin`, the always-offered tools and `decidePartChange`; for the images `ChatImages`, `ChatImageServiceImpl`, the API's upload and image calls, `PayloadStep`, `StoreStep`, `ChatMessage`, `ChatMessageServiceImpl`, `JoiChatsPart`, the node's upload (`ServerClient`, `UnixHttp`, `JoiNodeApp`, `JoiNodeCli`), the iOS side (`ImageInput`, `ImagePreparer`, `JoiClient`, `ChatModel`, `Views`) and the protocol 1.11; for the workspace `JoiWorkspaceServiceImpl`, `WorkspaceTools`, `WebResearch`, `WebTaskServiceImpl`, `JoiAppSettings`, `JoiFilesPart`; the docs and stamps. Fixed (in `c09c2f2`): `mvn test -pl joi-node`, which CI runs, did not compile, because `fx/LineOutputTest` was compiled without the JavaFX classes it tests (the pom now leaves the `fx` tests to `-Pfx`, `testExcludes`; `testing.md` says so); the iOS history dropped a message that had only images when its text came back null. Left: two nodes with open requests to change her parts can share a request number (the numbers are per session; the first session wins); `WebTaskServiceImpl.origin` says it is null for a task the user made, which it does not check; each `SpeechPlayer` has its own `LineOutput` that is never closed (harmless now: the node loads one assistant per run). Tests run: joi-protocol (19), joi-node (84) and `LineOutputTest` with `-Pfx` (3), ChatImageApiTest, ChatImagesTest, JoiChatsPartTest, NodeServiceTest, ChatTurnTest, WebTasksTest, AssistantWorkspaceTest, JoiaTest, AssistantsRunsTest, TtsLeaseRetryTest, ModelConversionTest, ModelCleanupTest, JoimServiceTest (120), `swift test` of JoiProtocol (83), JoiClient (44) and JoiApp (76): all pass. The app target and the web UI were not run by hand. |
| 2026-11-23 | `claude-opus-5-5` | `medium` | `5c24f17`, `aa2a6f7`, `211d7e1`, `6cd1275`, `b338033`, `9ff36e8`, `84e38b9`, `7df1caf`, `cac37c9`; with it its own commits `626058b` (the fixes below), `01d3230` (docs) and `0e2eef3` (stamps) | The mood's face without the eyes, the greeting as one reaction, the cleanup's nullable owner columns. Read in full: `_withoutEyes`, `_shapeName` and the face layer's loop in `joi-model-viewer.js` against three-vrm 3.5.5 (`VRMExpression.binds`, `addBind`, the manager's clear-then-apply update, so shared binds are safe); `NodeSession.hold` / `release` / `takePending`; `NodeServiceImpl.manifest`, `greet`, `greeting`, `greetNow`, `released`, `tell`, `say`, `display`; `SummarizerServiceImpl.settle`, `check`, `execute` and `SummaryQueue.run` (the change fires in `finally` after the job leaves running, so a failed or skipped job also ends the wait); the V1 columns against the entities and `JoiCleanupTest`; `JoiFilesPart`; the docs of all of it. Ran `NodeServiceTest`, `JoiCleanupTest`, `JoiFilesPartTest`, `JoisPartTest` and the summary tests (121, all pass); the viewer change was read, not run in a browser. Fixed: a `display` frame while the greeting was held started a turn of its own beside the greeting (now pended into it; test `theLookingGlassWhileHerGreetingWaitsGoesWithTheGreeting`); the eye-less copy of the mood's expression lost the model's `isBinary` and mouth and look-at overrides (copied now). |
| 2026-11-23 | `claude-opus-5-5` | `medium` | `7632d7d`, `4e14d61`, `143fdff`, `2c6daf5`, `9f3317a`, `0ace86e`, `60112d8`, `88c58dd`; with it its own commit `47509ca` (the fix below) and the stamps that follow it | The Docker rebuild scripts, the login and cookies on the platform's hooks, the words of a toggle's states, the icon and the Mac upgrade script, the V1 freeze docs. Read in full: `rebuild.sh` and `rebuild.bat` (git as the checkout's owner under root, the deployed marker, the order build-then-stop), the extensions stage of the Dockerfile and its compose file; `JoiApplicationInitializer`, `JoiLocalizationOverride`, `container-config.xml` and the platform's `SessionCookie`, `LocalizationOverride`, `LocalizationImpl.setOverrides`, `BuildInfo.load` at the bumped submodule (Joi's build-info in `WEB-INF/classes` wins over the platform jar's, the platform has no git.properties, so no wrong commit is shown); the `9f3317a` diff with `DescribedPart`, `BodyServiceImpl.changePart` and `partRequest`, `JoiApi`'s part states, `AppearancePanel`, `BodyDialog` and the node's `ControlsPane` (it matches the state ids, not the names, so the new names do not break it, nor the iOS app); `MakeIcons.java` against `joi.svg` (the arc goes the same way), `JoiAppShell`, `upgrade_mac_client.sh`; the docs of all of it and the pages `check_dev_docs.py` lists. Fixed: the schemas did not say that a toggle state's `name` (and the part's `stateName`) are now the user's words, so a client could match on them (`BodyPartState`, `BodyPart` descriptions, the Swift regenerated). Left: `rebuild.sh --stop-first` leaves Joi down when the build fails; JARs of an older version in `data/extensions` stay beside the new ones when the version changes (it does only with a tag); the favicon was not loaded in a browser (the dev server on 8090 is older than the commit; it follows Marginalia's own `icons/` favicon). Tests run: joi-protocol (19), BodyOutfitsTest, JoimServiceTest, TtsAndAdminTest, BodyDialogTest, ModelAppearanceTest, JoiApiTest (62), `swift test` of JoiProtocol (83): all pass. |
| 2026-11-23 | `claude-opus-5-5` | `medium` | `574e379`, `b3e3876`, `49c4bf7`, `d0d5e73`, `0834edb`, `d8d44d5`, `d276400`, `529e9d2`, `901e536`, `a02dc3a`, `7e1e355`; with it its own commit `8a79b10` (the fixes below) and the stamps that follow it | The Update tab, the client app, voice in on the node, profiles, push-to-talk and the wake word on iOS. Read in full: `watch.sh` and `install.sh` (diffed against Marginalia's, the same but the names), the `AdminPart` and Dockerfile changes and the git-commit-id plugin; `joi-client/pom.xml`, the root POM and `upgrade_mac_client.sh`; the node's `voice/` package (`UtteranceDetector`, `VoiceInput`, `Microphone`, `SileroGate`, `SherpaTranscriber`, `VoiceModels`, `SpeechModel`) and `JoiNodeApp.wireVoice` and the chat's Talk button; `Profiles`, `ProfileServiceImpl`, the `BodyServiceImpl`, `NodeServiceImpl`, `JoiApi`, `BodyTools`, `AnimationTools`, `PrepareStep`, `ChatServiceImpl` and `TurnInput` diffs, `JoiBodiesPart`, scanned `JoiProfilesPart`; the node's outfit choice (`ControlsPane`, `NodeSocket`, `ServerClient`); the Swift `VoiceInput`, `AppleDictation`, `WakeWord`, `WakeWordController`, `VoiceTrigger`, `JoiIntents` and the `ChatModel` / `AppModel` changes; the docs of each. Not read line by line: `joi-sherpa/pom.xml` (its SHA-256 checks seen), `VoicePanel`, the regenerated Swift, the profile tests. Fixed (in `8a79b10`): the watcher, run as root, opened `data/update/.lock` and `update.log` by name in a folder the container's user owns, so a link put there let the container truncate or overwrite a file of the host (the lock is the script itself, the log is created with noclobber and written through its descriptor, a folder that is a link is refused; tried in a scratch checkout with a planted link); `VoiceInput.close()` on the node freed the native models under a running recording (now the recording frees them when it ends; test); a voice download was not bounded by its size; on iOS *Talk to Joi* called `start()`, which did nothing while the wake word listened (test); `AppleDictation` deactivated the audio session when the microphone closed, which stops her voice playing in it (the wake word's listening closes as she starts to talk); CLAUDE.md said the Mac upgrade script installs Joi.app. Left: Marginalia's own `watch.sh` has the same link problem (to fix there); a part or outfit switched on a node of another profile moves her there before her next turn, so that turn does not say she moved (`{{profileFrom}}`); the profiles are read, changed and written per call (two changes at the same moment can lose one, as elsewhere with `JoiService.update`); `Profiles` remembers every node id that said hello. Tests run: joi-node (110, `VoiceInputTest` 8 with the new one), joi-protocol (`SchemaContractTest`, `SwiftGeneratorTest`), BodyProfilesTest, JoiProfilesPartTest, NodeServiceTest, BodyApiTest, TtsAndAdminTest, JoisPartTest, BodyOutfitsTest, ChatTurnTest (102), `swift test` of JoiApp (117; one `AppModelTests` failure on the first run that did not come back in nine more): all pass. Not run: the app on a phone (the audio session change is from Apple's documentation, not tried), the update watcher under systemd, the JavaFX node by hand. |
| 2026-11-27 | `claude-opus-5-5` | `medium` | `3bd65a4`, `af9a890`; with it its own commit `76fe576` (this row) and the commit after `76fe576` (the new rule of "Written by", asked for by the user) | The refresh of the Summaries and Tasks tabs from another thread. Read in full: the `af9a890` diff, the platform's `ThreadCopyRequestAttributes` and `InRequestScope` (the copy of the session's attributes is taken on the page's thread in `watch`, which runs from `load` and the attach listener, both in a request; `JoiDialog.create` loads the parts before they are attached), the watch and unwatch of `JoiSummariesPart` and `JoiTasksPart` (unwatched on detach, so the copy does not outlive the page), and `JoiChatsPart`'s feed for the same problem: its callbacks only build cards and call no service that needs the session's user, so it needs no copy. `3bd65a4` is stamps and the last row. No findings, nothing fixed. Tests run: JoiSummariesTest and ToolsUiTest (8): all pass, after reinstalling `marginalia-platform` 1.9.0 from the submodule (the one in `~/.m2` had been built from a later Marginalia commit with json-schema-validator 3.x, so joi-server's tests did not compile). The tabs were not tried by hand in the browser. |
| 2026-12-02 | `claude-opus-5-5` | `medium` | the commits after `76fe576` that `claude-opus-5-5` did not write or that have no row under Written by: `49e75e9`, `efb300c`, `f70fd04`, `4e54b10`, `71054c9`, `0e78482`, `0e9395a`; with it its own commit, the commit after `8819336` (the rule that the verifying model's own commits are verified by their author) | The other 126 commits since `76fe576` were written by `claude-opus-5-5` and count as verified by their author under the new rule; they were not read again. Read in full: the doc commits (`49e75e9`, `efb300c`, `0e78482`, `0e9395a`) against the code they name; `rebuild.sh` and `rebuild.bat` of `f70fd04` (bash keeps reading the replaced file through its open descriptor, so the restart by `exec` is needed and right; cmd reads a parenthesized block whole, and a batch file started without `call` does not return; the restarted run builds again because the deployed marker still names the old commit); the pointer of `4e54b10` and the Anthropic prompt caching it brings (`AnthropicSettings.PromptCache`, the automatic `cache_control` of the request, the settings combo); the `71054c9` diff on Joi's side (`JoiApi`: the platform's `authenticateHeader`, READ for GET and WRITE for the rest, `me` and `admin` apart; `JoiAdminApi`'s scopes; the node WebSocket closing with 4001 without WRITE; `JoiApiServlet`, the `OAuthServlet` mapping, `Main`'s device link, the Spring beans and defaults, migration V5 dropping `access_tokens` with `api_keys` already in V1) and, in the platform, how `ApiKeyServiceImpl` gives scopes (a key's own, administration scopes only for an administrator, devices and no auth `deviceScopes`). The platform's login code itself is the library's and was not reviewed line by line. No findings. Tests run: JoiApiTest (23), JoiAdminApiTest (7), BodyApiTest (3), NodeServiceTest (57): all pass. |
| 2026-12-07 | `claude-opus-5-5` | `medium` | the commits after the commit after `93affe3` that `claude-opus-5-5` did not write or that have no row under Written by: `a4296ed` (`claude-sonnet-5-5`), `0e995f2` (no row); with it its own commit `6d6edb0` and its own commit, the commit after `6d6edb0` (the fix below and this row) | `a4296ed` (nomd: she does not hear of her own diary changes): read the whole diff and `NomdWebhook` around it (`handle`, `accept`, `flush`, `tell`), `NomdClient.keyId`, `FakeNomd`, the test, DESIGN and both manual pages. Found: `hers` read her settings on the webhook's worker thread without `asUserOf`, so on the server `ExtensionSettingsService.resolve` (the user's place of the settings needs the session's user) threw "Scope 'session' is not active", the catch logged it at INFO and every own change was told to her: the feature never worked outside the tests, whose fake context ignored the scope. Fixed: `hers` runs in `context.asUserOf`; the test's fake context now refuses `settings` off the test's thread outside `asUserOf`, and its function calls run as a turn's do (on another thread, in her user's scope); the test failed before the fix and passes after. The developer page says `hers` runs as her user, and lost an "as before". Left: a nomd whose `/me` gives no key uuid is asked again for each entry event (not cached when null); harmless. `0e995f2` (custom reasoning effort, platform `64afd5e`..`1d5b127`, extensions `a32314e`..`f216f34`): the library is verified in its own projects; checked here that the range has no SQL, Spring XML or entity column changes (no Joi migration or wiring needed; the MCP endpoint and the authorization code grant are opt-in beans Joi does not declare), that Joi does not switch over `ReasoningEffort`, and the manual's line. Tests: `NomdExtensionTest` (13), `AlertsTest` (8), `JoisPartTest`, `JoiSummariesTest`, `JoiAnimationsPartTest`, all on platform `6c43e42`. |

## Written by

A commit that has no row here is not recorded, and so is verified like a commit of another model. A row of the verifying model
marks the commit verified by its author: when every commit before it is verified, that commit also moves "Verified up to" to
itself ("the commit after `<parent>`"). A commit holds its own row: it cannot contain its own
hash, so the Commit cell is empty and Parent names the commit it went on (on `master`, the one commit whose first parent
that is). Older rows name the commit itself.

| Commit | Parent | Written by |
|--------|--------|------------|
| `0bc9d69` | | `claude-sonnet-5-5` |
| `4168ede` | | `claude-sonnet-5-5` |
| `031106c` | | `claude-sonnet-5-5` |
| `ed86d8f` | | `claude-sonnet-5-5` |
| `0e3d77c` | | `claude-sonnet-5-5` |
| `64a2196` | | `claude-sonnet-5-5` |
| `ee73ef6` | | `claude-sonnet-5-5` |
| `7084150` | | `claude-sonnet-5-5` |
| `7d8ce47` | | `claude-sonnet-5-5` |
| `a44a5aa` | | `claude-sonnet-5-5` |
| `7c29655` | | `claude-sonnet-5-5` |
| `7a46652` | | `claude-sonnet-5-5` |
| `2e5a0da` | | `claude-opus-5-5` |
| `cd7efe8` | | `claude-opus-5-5` |
| `1f8fe47` | | `claude-opus-5-5` |
| `61104d2` | | `claude-opus-5-5` |
| `230a8e9` | | `claude-opus-5-5` |
| `3dd8af1` | | `claude-opus-5-5` |
| `ddf8533` | | `claude-opus-5-5` |
| `920e6fb` | | `claude-sonnet-5-5` |
| `7236ba1` | | `claude-sonnet-5-5` |
| `0f75532` | | `claude-opus-5-5` |
| `5bb00a3` | | `claude-opus-5-5` |
| `cfa8451` | | `claude-sonnet-5-5` |
| `7768ec3` | | `claude-sonnet-5-5` |
| `b489423` | | `claude-sonnet-5-5` |
| `020429b` | | `claude-sonnet-5-5` |
| `203475b` | | `claude-sonnet-5-5` |
| `923bb1a` | | `claude-sonnet-5-5` |
| `b0d2890` | | `claude-sonnet-5-5` |
| `6c61caa` | | `claude-sonnet-5-5` |
| `6318316` | | `claude-sonnet-5-5` |
| `77d8718` | | `claude-sonnet-5-5` |
| `cd82d3e` | | `claude-sonnet-5-5` |
| `4eae084` | | `claude-sonnet-5-5` |
| `0051157` | | `claude-sonnet-5-5` |
| `1420cb9` | | `claude-sonnet-5-5` |
| `532f872` | | `claude-sonnet-5-5` |
| `714077a` | | `claude-sonnet-5-5` |
| `e8faf68` | | `claude-sonnet-5-5` |
| `3701cea` | | `claude-sonnet-5-5` |
| `a4abc50` | | `claude-sonnet-5-5` |
| `a86e400` | | `claude-sonnet-5-5` |
| `f5b00b7` | | `claude-sonnet-5-5` |
| `78260ee` | | `claude-sonnet-5-5` |
| `e94d19a` | | `claude-sonnet-5-5` |
| `889be06` | | `claude-sonnet-5-5` |
| `1a543df` | | `claude-sonnet-5-5` |
| `7bc4056` | | `claude-sonnet-5-5` |
| `75c5946` | | `claude-sonnet-5-5` |
| `da3bc3c` | | `claude-sonnet-5-5` |
| `ce566dc` | | `claude-sonnet-5-5` |
| `7026311` | | `claude-sonnet-5-5` |
| `3c67cdc` | | `claude-sonnet-5-5` |
| `63dc07b` | | `claude-sonnet-5-5` |
| `fa86bea` | | `claude-sonnet-5-5` |
| `2339dcf` | | `claude-sonnet-5-5` |
| `05fd497` | | `claude-sonnet-5-5` |
| `5fbb610` | | `claude-sonnet-5-5` |
| `7768ec3` | | `claude-sonnet-5-5` |
| `b489423` | | `claude-sonnet-5-5` |
| `020429b` | | `claude-sonnet-5-5` |
| `203475b` | | `claude-sonnet-5-5` |
| `923bb1a` | | `claude-sonnet-5-5` |
| `b0d2890` | | `claude-sonnet-5-5` |
| `6c61caa` | | `claude-sonnet-5-5` |
| `020b39c` | | `claude-opus-5-5` |
| `6318316` | | `claude-sonnet-5-5` |
| `9b563d8` | | `claude-opus-5-5` |
| `b34ee9c` | | `claude-opus-5-5` |
| `77d8718` | | `claude-sonnet-5-5` |
| `cd82d3e` | | `claude-sonnet-5-5` |
| `4eae084` | | `claude-sonnet-5-5` |
| `0051157` | | `claude-sonnet-5-5` |
| `1420cb9` | | `claude-sonnet-5-5` |
| `532f872` | | `claude-sonnet-5-5` |
| `714077a` | | `claude-sonnet-5-5` |
| `e8faf68` | | `claude-sonnet-5-5` |
| `3701cea` | | `claude-sonnet-5-5` |
| `a4abc50` | | `claude-sonnet-5-5` |
| `69fb3b8` | | `claude-opus-5-5` |
| `703ca40` | | `claude-opus-5-5` |
| `13054e1` | | `claude-sonnet-5-5` |
| `9f6433e` | | `claude-sonnet-5-5` |
| `d150187` | | `claude-sonnet-5-5` |
| `93c6450` | | `claude-sonnet-5-5` |
| `446f8b5` | | `claude-sonnet-5-5` |
| `c09c2f2` | | `claude-opus-5-5` |
| `aa2a6f7` | | `claude-opus-5-5` |
| `211d7e1` | | `claude-opus-5-5` |
| `6cd1275` | | `claude-opus-5-5` |
| `b338033` | | `claude-opus-5-5` |
| `9ff36e8` | | `claude-opus-5-5` |
| `84e38b9` | | `claude-opus-5-5` |
| `7df1caf` | | `claude-opus-5-5` |
| `626058b` | | `claude-opus-5-5` |
| `01d3230` | | `claude-opus-5-5` |
| `0e2eef3` | | `claude-opus-5-5` |
| `47509ca` | | `claude-opus-5-5` |
| `d0d5e73` | | `claude-sonnet-5-5` |
| `0834edb` | | `claude-sonnet-5-5` |
| `901e536` | | `claude-sonnet-5-5` |
| `8a79b10` | | `claude-opus-5-5` |
| `76fe576` | | `claude-opus-5-5` |
| | `76fe576` | `claude-opus-5-5` |
| | `be88c65` | `claude-opus-5-5` |
| | `e9c559a` | `claude-opus-5-5` |
| | `05d889a` | `claude-opus-5-5` |
| | `a720dd6` | `claude-opus-5-5` |
| | `b44da5a` | `claude-opus-5-5` |
| | `b2f601d` | `claude-opus-5-5` |
| | `88455e1` | `claude-opus-5-5` |
| | `c0521a2` | `claude-opus-5-5` |
| | `49e75e9` | `claude-opus-5-5` |
| | `b4a5f47` | `claude-opus-5-5` |
| | `8534b96` | `claude-opus-5-5` |
| | `efb300c` | `claude-opus-5-5` |
| | `72147b4` | `claude-opus-5-5` |
| | `197abef` | `claude-opus-5-5` |
| | `c7fea3f` | `claude-opus-5-5` |
| | `505f64b` | `claude-opus-5-5` |
| | `9a51c03` | `claude-opus-5-5` |
| | `7197441` | `claude-opus-5-5` |
| | `230f2d2` | `claude-opus-5-5` |
| | `ad300a4` | `claude-opus-5-5` |
| | `32f4a2d` | `claude-opus-5-5` |
| | `895a003` | `claude-opus-5-5` |
| | `b07555a` | `claude-opus-5-5` |
| | `1bc7a07` | `claude-opus-5-5` |
| | `b53316b` | `claude-opus-5-5` |
| | `a48bf19` | `claude-opus-5-5` |
| | `c201814` | `claude-opus-5-5` |
| | `6533970` | `claude-opus-5-5` |
| | `2ea9d74` | `claude-opus-5-5` |
| | `fc97768` | `claude-opus-5-5` |
| | `4b3d99c` | `claude-opus-5-5` |
| | `282f8d9` | `claude-opus-5-5` |
| | `7664595` | `claude-opus-5-5` |
| | `56e3b90` | `claude-opus-5-5` |
| | `8d52666` | `claude-opus-5-5` |
| | `06865c7` | `claude-opus-5-5` |
| | `d3c7863` | `claude-opus-5-5` |
| | `f8119ef` | `claude-opus-5-5` |
| | `8fac0c2` | `claude-opus-5-5` |
| | `30f3734` | `claude-opus-5-5` |
| | `5dd6efa` | `claude-opus-5-5` |
| | `00b6a95` | `claude-opus-5-5` |
| | `08981e6` | `claude-opus-5-5` |
| | `c4d71a0` | `claude-opus-5-5` |
| | `ad275e2` | `claude-opus-5-5` |
| | `8e80194` | `claude-opus-5-5` |
| | `dce9fc6` | `claude-opus-5-5` |
| | `1859273` | `claude-opus-5-5` |
| | `0fc31b4` | `claude-opus-5-5` |
| | `38dfa86` | `claude-opus-5-5` |
| | `1a48918` | `claude-opus-5-5` |
| | `623061a` | `claude-opus-5-5` |
| | `d99cc59` | `claude-opus-5-5` |
| | `e2be362` | `claude-opus-5-5` |
| | `440f533` | `claude-opus-5-5` |
| | `e55657c` | `claude-opus-5-5` |
| | `9762625` | `claude-opus-5-5` |
| | `63ec3b4` | `claude-opus-5-5` |
| | `9da0905` | `claude-opus-5-5` |
| | `58a0604` | `claude-opus-5-5` |
| | `d89f19e` | `claude-opus-5-5` |
| | `ce68259` | `claude-opus-5-5` |
| | `221a3f7` | `claude-opus-5-5` |
| | `bd3c544` | `claude-opus-5-5` |
| | `5360701` | `claude-opus-5-5` |
| | `5116094` | `claude-opus-5-5` |
| | `3c30d18` | `claude-opus-5-5` |
| | `639629e` | `claude-opus-5-5` |
| | `5663d7e` | `claude-opus-5-5` |
| | `e280847` | `claude-opus-5-5` |
| | `5ca6a21` | `claude-opus-5-5` |
| | `596179f` | `claude-opus-5-5` |
| | `e3a81bd` | `claude-opus-5-5` |
| | `119d67c` | `claude-opus-5-5` |
| | `e4c9a02` | `claude-opus-5-5` |
| | `08bfa20` | `claude-opus-5-5` |
| | `6d0180d` | `claude-opus-5-5` |
| | `bb9bc3c` | `claude-opus-5-5` |
| | `983fa15` | `claude-opus-5-5` |
| | `3ab456a` | `claude-opus-5-5` |
| | `bcad4a8` | `claude-opus-5-5` |
| | `1662902` | `claude-opus-5-5` |
| | `d1b9944` | `claude-opus-5-5` |
| | `d264468` | `claude-opus-5-5` |
| | `7cfa7c1` | `claude-opus-5-5` |
| | `2bdcb00` | `claude-opus-5-5` |
| | `921cf3b` | `claude-opus-5-5` |
| | `55c2343` | `claude-opus-5-5` |
| | `c93e619` | `claude-opus-5-5` |
| | `2ba5abf` | `claude-opus-5-5` |
| | `ffb2ff6` | `claude-opus-5-5` |
| | `14e44a3` | `claude-opus-5-5` |
| | `844f557` | `claude-opus-5-5` |
| | `54e3123` | `claude-opus-5-5` |
| | `0882b07` | `claude-opus-5-5` |
| | `aa31285` | `claude-opus-5-5` |
| | `ed4c9ff` | `claude-opus-5-5` |
| | `9816d9f` | `claude-opus-5-5` |
| | `9fd7ac0` | `claude-opus-5-5` |
| | `75c78fa` | `claude-opus-5-5` |
| | `0e88852` | `claude-opus-5-5` |
| | `f7ad1b7` | `claude-opus-5-5` |
| | `1db7a39` | `claude-opus-5-5` |
| | `b70a377` | `claude-opus-5-5` |
| | `2ca87df` | `claude-opus-5-5` |
| | `00cc82a` | `claude-opus-5-5` |
| | `1c6c9c8` | `claude-opus-5-5` |
| | `49977d4` | `claude-opus-5-5` |
| | `6739869` | `claude-opus-5-5` |
| | `25000a2` | `claude-opus-5-5` |
| | `30eb23c` | `claude-opus-5-5` |
| | `53d7fe4` | `claude-opus-5-5` |
| | `846cf64` | `claude-opus-5-5` |
| | `f70fd04` | `claude-opus-5-5` |
| | `fd79729` | `claude-opus-5-5` |
| | `2ac34be` | `claude-opus-5-5` |
| | `63ea722` | `claude-opus-5-5` |
| | `7806e87` | `claude-opus-5-5` |
| | `4e54b10` | `claude-opus-5-5` |
| | `eb359ec` | `claude-opus-5-5` |
| | `0e9395a` | `claude-opus-5-5` |
| | `5095460` | `claude-opus-5-5` |
| | `93ecb9f` | `claude-opus-5-5` |
| | `f5062e0` | `claude-opus-5-5` |
| | `9301117` | `claude-opus-5-5` |
| | `8819336` | `claude-opus-5-5` |
| | `d8b6cca` | `claude-opus-5-5` |
| | `6004ed6` | `claude-opus-5-5` |
| | `5b39ce9` | `claude-opus-5-5` |
| | `2eecf8c` | `claude-opus-5-5` |
| | `ae95724` | `claude-opus-5-5` |
| | `751a347` | `claude-opus-5-5` |
| | `fc50ef0` | `claude-opus-5-5` |
| | `e25481b` | `claude-opus-5-5` |
| | `41eb32b` | `claude-opus-5-5` |
| | `75719bb` | `claude-opus-5-5` |
| | `3f9e593` | `claude-opus-5-5` |
| | `b35e144` | `claude-opus-5-5` |
| | `0a5be89` | `claude-opus-5-5` |
| | `6b5eacf` | `claude-opus-5-5` |
| | `282f986` | `claude-opus-5-5` |
| | `c03ce0b` | `claude-opus-5-5` |
| | `f28ddab` | `claude-opus-5-5` |
| | `93affe3` | `claude-opus-5-5` |
| | `10f1f24` | `claude-opus-5-5` |
| | `62a69cd` | `claude-opus-5-5` |
| | `b6a772e` | `claude-opus-5-5` |
| | `337fa6e` | `claude-opus-5-5` |
| | `f1778bb` | `claude-opus-5-5` |
| | `98be35d` | `claude-opus-5-5` |
| | `af83a17` | `claude-opus-5-5` |
| | `1a232fb` | `claude-opus-5-5` |
| | `2c9d6b2` | `claude-opus-5-5` |
| | `d6e7730` | `claude-opus-5-5` |
| | `163d6f5` | `claude-opus-5-5` |
| | `c3b5e53` | `claude-opus-5-5` |
| | `688554c` | `claude-opus-5-5` |
| | `12ba2ab` | `claude-opus-5-5` |
| | `be7a99b` | `claude-opus-5-5` |
| | `d14f979` | `claude-opus-5-5` |
| | `d47d266` | `claude-opus-5-5` |
| | `aa000d1` | `claude-opus-5-5` |
| | `e94e53e` | `claude-opus-5-5` |
| | `ab917ff` | `claude-opus-5-5` |
| | `68d24e4` | `claude-opus-5-5` |
| | `45ec37b` | `claude-opus-5-5` |
| | `0495837` | `claude-opus-5-5` |
| | `594f515` | `claude-sonnet-5-5` |
| | `0e995f2` | `claude-opus-5-5` |
| | `6d6edb0` | `claude-opus-5-5` |
| | `dfc9aa1` | `claude-opus-5-5` |
| | `297d174` | `claude-opus-5-5` |
| | `cb4e0c0` | `claude-opus-5-5` |
| | `fdf2121` | `claude-opus-5-5` |
| | `8136773` | `claude-opus-5-5` |
| | `b87530e` | `claude-opus-5-5` |
| | `d2fc2de` | `claude-opus-5-5` |
| | `e65f43d` | `claude-opus-5-5` |
| | `e638140` | `claude-opus-5-5` |
| | `1961650` | `claude-opus-5-5` |
| | `fc17de6` | `claude-opus-5-5` |
| | `ade6419` | `claude-opus-5-5` |
| | `ecd08e4` | `claude-opus-5-5` |
| | `29fa8ef` | `claude-opus-5-5` |
| | `d1facb8` | `claude-opus-5-5` |
| | `e93f68b` | `claude-opus-5-5` |
| | `c6d5654` | `claude-opus-5-5` |
| | `8c50c3e` | `claude-opus-5-5` |
| | `f9b6957` | `claude-opus-5-5` |
| | `aad274e` | `claude-opus-5-5` |
| | `efbbfd2` | `claude-opus-5-5` |
| | `3d08fad` | `claude-fable-5-2` |
| | `e53aee5` | `claude-opus-5-6` |
| | `e92d4d7` | `claude-opus-5-6` |
| | `dcd2c67` | `claude-opus-5-6` |
| | `8f4cafe` | `claude-opus-5-6` |
| | `ce27227` | `claude-opus-5-6` |
| | `1fc5037` | `claude-opus-5-6` |
| | `53e0699` | `claude-opus-5-6` |
| | `4adf52b` | `claude-opus-5-6` |
| | `6baf8ca` | `claude-opus-5-6` |
| | `80962cf` | `claude-opus-5-6` |
| | `d7f38fe` | `claude-opus-5-6` |
| | `f8d6707` | `claude-opus-5-6` |
| | `1e70af5` | `claude-opus-5-6` |
| | `1e50487` | `claude-opus-5-6` |
| | `b08f6fb` | `claude-fable-5-2` |
| | `354f367` | `claude-opus-5-6` |
| | `a8f0d29` | `claude-opus-5-6` |
| | `1f85fdc` | `claude-opus-5-6` |
| | `5b6584b` | `claude-opus-5-6` |
| | `40f5c9c` | `claude-opus-5-6` |
| | `1f8a57c` | `claude-opus-5-6` |
| | `5f7dc78` | `claude-opus-5-6` |
| | `474d461` | `claude-opus-5-6` |
| | `13f91b3` | `claude-opus-5-6` |
| | `05ee43b` | `claude-opus-5-6` |
| | `08cdb61` | `claude-opus-5-6` |
| | `be08c65` | `claude-opus-5-6` |
| | `a02b924` | `claude-opus-5-6` |
| | `e32a653` | `claude-opus-5-6` |
| | `dbec7a8` | `claude-opus-5-6` |
| | `844e8ac` | `claude-fable-5-2` |
| | `276cb79` | `claude-opus-5-6` |
| | `342d5e0` | `claude-opus-5-6` |
| | `7cd977b` | `claude-opus-5-6` |
| | `9822979` | `claude-opus-5-6` |
| | `6404e98` | `claude-opus-5-6` |
| | `c8f4c03` | `claude-opus-5-6` |
| | `0e80ab2` | `claude-opus-5-6` |
| | `1bd783f` | `claude-opus-5-6` |
| | `0e8c5c6` | `claude-opus-5-6` |
| | `d64719a` | `claude-opus-5-6` |
| | `cc67d91` | `claude-fable-5-2` |
| | `de04a08` | `claude-fable-5-2` |
| | `bacb0d1` | `claude-opus-5-6` |
| | `105744f` | `claude-fable-5-2` |
| | `3eb0a69` | `claude-opus-5-6` |
| | `3d3e5e3` | `claude-opus-5-6` |
| | `0a5ce93` | `claude-opus-5-6` |
| | `86c38b3` | `claude-opus-5-6` |
| | `44bd58d` | `claude-opus-5-6` |
| | `2ed1b50` | `claude-opus-5-6` |
