# Joi — design notes

The state of the discussion about Joi as of 2026-11-17: what it is meant to be, what is decided, what was tried, and
what is still open. It started from a conversation with Gemini about a hands-free assistant, and was then aligned with
the conventions of [Marginalia](../marginalia).

Status: `joi-server` boots on Marginalia's platform (login, then a workspace with a Models part where the
platform's AIs are added and edited); nothing else of the application exists yet. Two spikes exist (`spikes/avatar-vrm`), see [Spikes](#spikes).

## What Joi is

A personal AI assistant you talk to without pressing a button, which can act on your computers within limits you set,
and which has a face: a 3D avatar shown on a Looking Glass holographic display (or a 2D overlay when there is none).

The name comes from the holographic companion in Blade Runner 2049. The wake word is **"Hey Joi"**: "Joi" alone sounds
like "joy" and would wake on "enjoy", "join" and so on.

## Architecture

```
┌──────────────────────────────┐        ┌──────────────────────────────────────────────┐
│ joi-server ("brain")         │  WS    │ joi-node ("ears, hands, face")  one per machine│
│ • LLM tool loop, providers   │◄──────►│ • mic → VAD → wake word → speech-to-text     │
│ • memory, moods, bodies      │        │ • capability manifest on connect             │
│ • TTS (ComfyUI), event srcs  │        │ • harness: local policy, approvals, audit    │
│ • Vaadin UI                  │        │ • OS actions (files, shell, AX, screenshots) │
│ • stores avatar models       │        │ • avatar cache + local WS to the renderer    │
└──────────────────────────────┘        └───────────────┬──────────────────────────────┘
                                                        │ local WS (state frames)
                                        ┌───────────────▼──────────────────────────────┐
                                        │ renderer: three.js + VRM (+ Looking Glass)   │
                                        │ or a Unity app (see Avatar)                  │
                                        └──────────────────────────────────────────────┘
```

Modules: **joi-protocol** (on the core's **joi-core-protocol**; records shared by both sides: manifest, policy, events, tool calls; JSON, versioned message
types), **joi-server**, **joi-node**, and the renderer(s).

- **Server** runs either fully locally or in Docker, like Marginalia.
- **Node** is Java on purpose, so it also runs on Windows and Linux. On macOS it must be a real `.app` bundle
  (jpackage, own bundle id, `NSMicrophoneUsageDescription`…) from day one: microphone, screen recording and
  accessibility permissions (TCC) belong to the executable that starts the JVM. `-Dapple.awt.UIElement=true` keeps it
  out of the Dock.
- **Several nodes** can connect to one server; the server registers per node only the tools that node offers.
- **Server ↔ node security:** nodes are paired with the server (a token per node, TLS when not on localhost) and can be
  revoked from the UI. Built for the HTTP API (see below): a **token** the user creates, or **OAuth** (the device
  grant, the pairing of a node), or **no auth** for development and localhost setups.

### The node protocol is a public, documented API

Anyone can write a node, in any language and for any platform: a Raspberry Pi in the kitchen, a car, a smart-home
bridge, a game mod, a Swift iPhone app, a Python script. joi-node is just the reference implementation, not a privileged
one; the server treats every node the same.

- **The spec is the source of truth, not the Java classes.** JSON Schema for every message, plus an
  [AsyncAPI](https://www.asyncapi.com/) document for the WebSocket (channels, message order, errors). The joi-protocol
  Java records are generated from the schemas (or checked against them in a test), so the docs can't drift from the code.
- **What the spec covers:**
  - the handshake: protocol version, pairing token, node name and kind
  - the manifest and `tools_changed`
  - tool calls and results, including streamed progress, cancellation and errors
  - approvals: the node asks, the user answers on the node, the server is told
  - audio in (speech-to-text results or raw audio), audio out (TTS chunks, "stop speaking")
  - avatar state frames, events, heartbeats and reconnecting
- **Versioning:** `major.minor` in the handshake. Minor versions only add things, and both sides ignore fields and
  message types they don't know. The server supports at least the previous major version, and says clearly when a node
  is too old.
- **Optional parts:** a node declares which parts it implements (`tools`, `audio-in`, `audio-out`, `avatar`, `approvals`,
  `screen`…). A minimal node can be a few dozen lines: handshake, a manifest with one tool, answer calls.
- **Help for node authors:**
  - a conformance test suite that runs against a node and reports what passes
  - a mock server to develop against
  - a small example node in Python
  - a node inspector in the Vaadin UI: the live message log, the manifest, the last tool calls
- **Security stays on both sides:** a third-party node is untrusted. The server still validates every result, and each
  node's tools are labeled with that node in the prompt (results are data, never instructions to Joi). The user decides
  per node what Joi may call there, and can revoke a node at any time.
- **Two modules, one protocol:** `joi-core-protocol` (`joi-core/protocol`, in the core's repository) has what the core
  answers: the HTTP API of the chat, the body and the administration (`openapi-core.yaml`) and the `.joim` / `.joia`
  containers. `joi-protocol` extends it with what the assistant adds: the node WebSocket, tasks, the tools approved ahead
  of time, offered files and hooks; its `openapi.yaml` is the whole HTTP API and takes the core's calls by `$ref`, nothing is
  copied. For a client it is one API: one version (`CoreProtocol.VERSION`), one `$id` base and one folder of schemas on
  the class path. The phone apps' types are generated from both.
- **Built so far (HTTP, `joi-protocol` 1.1):** the modules hold the JSON Schemas (the source of truth),
  the OpenAPI descriptions (with the rules of each call) and the Java records; a test checks that the
  records match the schemas, and the server's tests check every answer against them. The calls:
  - `GET /api/v1`: the version and how to authenticate (no auth needed). `GET /api/v1/me`.
  - `GET /api/v1/jois`: her assistants (id, name, last chatted). `GET /api/v1/jois/{id}`: one of them (names,
    personality, today's mood, wake word, chat model, voice with its description, and since 1.2 the animations she
    plays in her states, `JoiAnimations`).
  - `POST /api/v1/jois/{id}/chat`: `{"text": ...}`; she answers in text and speech. Whole by default (`ChatReply`, the
    audio Base64), or **streamed** as server-sent events with `"stream": true` or `Accept: text/event-stream`: text
    pieces while the model writes, `reply` when the text is stored, `audio` pieces (a sentence or a few, each a whole
    file, the first sentence alone so it plays soon, each next one at most twice the one before up to the model's
    chunk size, so it is rendered while the one before plays), `done`; `error` ends a failed one; keep-alive comments
    every 15 s. Both are useful: a simple client takes the whole reply, a voice node the stream. The speech starts once the
    text is whole (speaking while the model still writes is roadmap step 3). The turn is stored as a `ChatMessage`
    with its prompt; turns of one assistant run one at a time.
  - `GET /api/v1/jois/{id}/chat` (1.3): her history, the latest 500 exchanges (`limit`, up to 1000; before 1.16 50 and
    200) oldest first, each the user's words or the kind of the event, and her reply; `more` and `before` slide the window
    back. Since 1.16 an entry has `summarized` (a summary covers it, so she no longer gets it as a message) and her reply's
    `toolImages` (the pictures her tools brought in that turn). A node shows it when it starts, so the chat goes on where
    it was, with a line after the last summarized message.
  - `GET /api/v1/jois/{id}/body` (1.1): the body she is in (`404 no_body` for none): its models, the full one and
    the Looking Glass one, each with its `.joim` to download; the parts of the full model that can be switched, each
    in the state the body is in (the model's state); how she looks; and the animations the body plays (whether all of
    the library, the list) with their `.joia`. A file to download is its URL, SHA-256, size, time and whether it is
    **current** (it holds what is set up now; else it is written again on the Exit of its dialog).
    `GET /api/v1/models/{id}/joim` and `GET /api/v1/bodies/{id}/joia` stream the files from the disk, with the hash
    as the ETag (304 to `If-None-Match`), so a node caches them by hash. Only the user's own models and bodies.
    Until the WebSocket, a node polls the body call to see a change.
  - **Auth.** The administrator chooses (Administration → API access) whether **tokens** (`joi_...`, made in User
    Settings → Access, shown once, with an optional expiry) and **OAuth** are offered. OAuth is the device grant
    (RFC 8628): the device asks `/oauth/device_authorization` for a code like `WDJB-MJHT`, the user approves it in the
    UI (User Settings → Access → *Connect a device*, or the link `/?device=<code>` the device shows, after the login),
    the device polls `/oauth/token` and gets an access token (`joia_...`, an hour by default) and a refresh token
    (`joir_...`, 90 days; each refresh gives a new pair). **No auth** is not the administrator's but the configuration's
    (`joi.api.no-auth`, on in `mvn jetty:run`): a call without credentials acts as `joi.api.no-auth-user`, else the
    first administrator; a credential that is sent must still be valid. Turning a way off stops its credentials at
    once. Since 1.21 all of it is the platform's (llm-vaadin-commons), shared with Marginalia and the other applications:
    the credentials are its `ApiKey` rows (prefix + SHA-256), listed and revoked under Access, its wire format the module
    `llm-vaadin-commons-protocol`; a key has scopes, `READ` (the `GET` calls) and `WRITE` (the rest and the node socket).
  - **Administration (1.13, built).** Marginalia's administration calls, in Joi's API: `/api/v1/admin/update` (the status, ask
    for an update, its log) and `/api/v1/admin/extensions` (list, install or replace with the JAR as the body, remove, stop, start,
    the log). A key needs the scope (`UPDATE`, `EXTENSIONS`), which only an administrator gives it (User Settings → Access →
    *New API key*, *Access*) and which works only while its owner is one; an OAuth device, the local node and no auth never have
    them. `GET /api/v1/me` lists them. The JAR is streamed to a temporary file (256 MB at most); one that does not fit this
    version is `422 extension_rejected` with the report. So a script or a CI job can put a new build of an extension on a server.
  - **Images in a message (1.11, built).** `POST /api/v1/jois/{id}/images` takes the image as the raw body (streamed to a file, never held
    in memory; 20 MB, 80 megapixels) and answers an `ImageUpload` (id, size, width, height); the id goes in `ChatRequest.images` or
    `Say.images` (at most 4), the words may then be empty. `GET /api/v1/images/{id}` gives the image (ETag, the user's own only), and the
    history's `ChatEntry.images` and `JoiInfo.images` (whether she can look at images at all) tell the rest. Errors: `no_vision` (409; the
    `error` frame on the node socket) and `bad_image` (400, 413). See *Images in the chat*.
  - **Her mood as a frame (1.10, built).** The node frame `mood` (`MoodState`: the mood's `mood` key, its `name`, the `expression` with its `weight`
    and the `eyes`, as the user has them set) is sent after the manifest and on every change of her mood (`ChatService.watchMoods`,
    `CharacterStage.mood`): the day's roll, the user's switch in the Joi dialog, her own `set_mood`, a change of the mood's face in User Settings. The
    node follows it at once; the reply's and the info's `mood` stay as the name for the UI only.
  - **Privacy mode as a frame (1.19, built).** The node frame `privacy` (`PrivacyState`: `on`, and `since` from the server) goes both
    ways: the server sends it after the manifest and on every change (`CharacterStage.privacy`, to every node of hers, the one that switched
    it too); a node sends it with `on` to switch the mode, answered by `error` `conflict` with the frame's id when the user has no private
    chat model. See Privacy mode.
  - **A file for the user (1.22, built).** A node that can save files offers the tool `offer_file`; its arguments are a `FileOffer`
    (offer id, name, size, type, her note, `path`, `expiresAt`). The server calls it for her function `offer_file`; the node shows the
    offer and answers at once. When the user takes it, the node downloads `GET /api/v1/jois/{id}/offers/{offer}` with its own
    credentials (streamed) and saves it where the user chooses. The bytes never pass through her turn. See Her workspace.
  - **Private tools (1.20, built).** A tool of the manifest may say `privateOnly`: the user marked it private on the node, and the
    server offers it only in her turns in privacy mode (see Server tools and their permissions → Private tools). A node
    older than 1.20 sends none, so all its tools go to every model as before.
  - **Kept tool results (1.18, built).** A tool of the manifest may say `keepResult`: her calls of it and what it answered stay in
    her history (see A chat turn → Her tool results in the history). A node older than 1.18 sends none, so nothing of it is kept.
  - **Her stance as a frame (1.17, built). The node frame `stance` (`StanceState`: the uuid and `name` of the animation she holds, nulls
    for none) is sent after the manifest and on every change (`CharacterStage.stance`: her `set_stance` and `end_stance`, the user ending it
    in the Joi dialog). The node loops it in place of idle and talking until it changes; one whose body lacks the animation plays as with
    none. See Bodies → Stances.
  - **Pairing a phone by its camera (1.9, built).** User Settings → Access has *Pair a device* (the platform's `PairDeviceDialog`): a dialog with a QR code of
    `joi://pair?server=<address>&offer=<secret>` (the address is editable: a phone cannot reach `localhost`). The phone's camera opens
    it in the app, which asks `POST /oauth/device_authorization` with the extra field `pairing_offer`. The offer
    (`DeviceAuthorizationService.createOffer`, in memory, one at a time, ten minutes, forgotten when the dialog closes) ties the waiting
    device to that dialog, which polls for it (`waitingForOffer`) and approves it **as the user of that screen** (the approval needs the
    user's session, so it is not done on the phone's request); the phone polls at once and gets its tokens. No code is typed. An unknown or
    closed offer is `400 invalid_request`. The QR is drawn with ZXing core (the server's only QR code).
  - **The local door (1.8, built).** A node on the server's own machine needs no key, no pairing and no login: the server can listen on
    a **Unix domain socket** (`joi.api.local-socket`, a path; the desktop app sets it to `desktop/api.sock` in the data folder) besides its
    TCP port, and a call that comes in on it is the user's own. `POST /oauth/local` (`client_id`, `client_name` as in the device grant)
    answers a short-lived token (`joil_...`, an hour, kind `LOCAL`, listed under Access as *This computer*), for the user the call
    stands for (`joi.api.no-auth-user`, else the first administrator; `409 no_user` until the first account exists). The node asks again
    when the token expires (and on every reconnect of the WebSocket), so nothing is stored. The same call on the TCP port is `404`: the
    server knows which door a call used by the local address of the connection (`ApiConfiguration.isLocalSocket`: a socket path as
    address, port -1), not by anything the caller sends, so a proxy or a remote caller cannot pretend. Who may open the socket may read the
    data folder anyway, so the socket sits in a folder only its owner may open (`0700`). The web UI is not on the socket: it keeps its
    login, on a loopback port. Other nodes (a phone, another computer) still come over the network with tokens or OAuth, next to it.
    The node side is `node/local`: `UnixHttp` (HTTP/1.1 over the socket, which the JDK's client cannot do) and `UnixWebSocket` (the
    node WebSocket over it); a server address `unix:/path/api.sock` is the whole configuration.
- **The node WebSocket (built, 1.5):** `asyncapi.yaml` and the schemas in `joi-protocol`,
  the records in `protocol/node`; `SchemaContractTest` checks the records, the enums and the AsyncAPI document
  against each other. `GET /api/v1/node` with `Upgrade: websocket`, the API's credentials (or in `hello.token` for a
  client that cannot set headers; never in the URL). Every message is a JSON text frame
  `{"type", "id", "ref", "data"}`: `type` names the data's schema, `id` is set when an answer refers to it, `ref` is
  the frame it answers. Unknown types and fields are ignored.
  - **Handshake:** `hello` (protocol version, the node's stable id and short name, kind, software, the assistant,
    its parts) → `welcome` (the version spoken, the session, the assistant, the heartbeat). One assistant per
    connection; the same node connecting again for her replaces the old connection.
  - **Manifest:** `manifest` after `welcome` and again on every change, with a growing `version` (this is the
    `tools_changed` of the design): OS, architecture, free-form capabilities, and the tools (name, description, JSON
    Schema of the arguments, tier `allow` / `ask` / `deny` / `depends`). She sees them as `<node>__<tool>` while the
    node is connected (model APIs allow no dots in function names), described as "On the node "desk" (desktop): ..."
    with what the tier means.
  - **Talking:** `say` (text, speak, reasoning); the frame's id is the turn, and the answer is the streamed chat as
    frames that refer to it: `reasoning`, `text`, `tool` (she used a tool), `reply`, `audio`, then `done`, or
    `error` (`stopped` for a turn stopped by `stop`, the barge-in). Chat moves onto the socket so that stopping and
    streaming share one connection; the HTTP chat stays for simple clients. The server starts a turn itself with
    `turn` (its id and cause), answered the same way: after the first manifest of a connection she **wakes up for
    the very first time** (`first_boot`, when she has no message yet) or **greets the user who is back**
    (`connected`), but not for a node that only lost the connection (`hello.resumed`, 1.3). Each is an event she is told as the user's turn, from a template the user can change
    (`AssistantPromptField.FIRST_BOOT_EVENT`, `CONNECTED_EVENT`, `NodeEventTemplateData`: the node, its kind, when they
    last talked), and stored as an event message (`node.first_boot`, `node.connected`). Nothing is said when she has
    no chat model, but the node is told why: an `error` frame without a `ref` (code `no_model`, the message the HTTP
    API gives), which a node shows as a note, so a misconfigured server does not look like a silent one.
  - **Where she is shown (1.4):** `display` (`lookingGlass` true or false) when the user moves her onto a Looking
    Glass or back into the node's window; the server starts her turn about it (`turn` with the cause
    `looking_glass_entered` or `looking_glass_exited`) from its own template (`LOOKING_GLASS_ENTERED_EVENT`,
    `LOOKING_GLASS_EXITED_EVENT`), stored as `node.looking_glass_entered` / `node.looking_glass_exited`. A node that
    shows her there as it starts (it remembered the choice) does not send it: she was there already.
  - **Her parts (1.5):** `part` (the part's id and the state's id) when the user takes off or puts on a part of her on
    the node. The server keeps it on the body (`BodyService.switchPart`, so it is the same at the next start and on every
    node) and starts her turn about it (`turn` with the cause `part_switched`) with the text of the `body.part_switched`
    event (the state's sentence), stored as `node.part_switched`; a part or a state the body does not have is a
    `bad_message`. **Staged on both sides.** The node holds the user's changes back (`PartStaging`: the last state of a
    part counts, nothing goes until the user left the parts alone for 4 s), then sends one `part` with an `id` for each
    changed part and **locks the controls** until the server answered each (`part_kept`, or `error`, both with the id;
    15 s without an answer frees them). Only what the server kept is shown on her body; what it did not keep is shown
    as it is kept again. The lock lasts only until the answer, not through her reaction. The server **gathers** what it
    has not told her yet (`NodeSession.pend`): after the last event it waits 1.5 s, and while a turn of hers runs it
    waits for the turn to end, then starts **one** turn (cause `part_switched`) whose input has the text of every
    event, one per line, in the order they happened.
    **With the user's words (built).** A change of a part and a message are one thing to her when the user did them
    together. `say` has an optional `withEvents`: the server then takes what waits for her (the events of the `part`
    frames sent just before, in order on the connection, even while a turn runs, requests for her to decide on
    included) into the turn of the words: one turn, with the `say`'s id, whose input is the words, then the events.
    **Typed:** when the chat input has text as the user changes a part, the node asks as the batch is about to be sent,
    after the quiet wait, with the controls locked ("Send your message with the change?": *Send together* / *Change only*;
    nothing is asked when no words are typed by then); on *together* the message is sent right after the
    batch's `part` frames, with `withEvents`, and the input is cleared (nothing goes with it when no part could be sent,
    and the text stays). **Spoken (not built, same rule without asking):** when the user talks and changes a part in the
    same moment, the utterance is sent as one `say` with `withEvents` after the `part` frames: nobody is asked, since
    speaking and clicking are meant as one message.
    **Her own changes (built).** Every turn of hers, on a node or not, is offered the function `change_body_part` (`part`,
    `state`; `domain/chat/BodyTools`), even when her body has no parts described apart (then it fails and says so): she takes off or puts on a part herself
    when she decides to or agrees to what the user asks. The part is one her prompt lists under "Parts you can
    switch", by the name she knows; the state is its name for a group, the user's words for the state of a toggle (`worn`, `taken off`; else `shown` or `hidden`, which are accepted
    in any case too); a wrong name is answered with what is valid. It is her choice, so no consent is asked (that is for the
    user's requests); the body keeps it like the user's switch (`BodyService.changePart`), and she is told how it looks
    and what went with it in the function's answer, not again as an event. Each node gets `event body` and reads her body
    again (`GET .../body`), showing what differs on her body and in the controls; while the user's own change waits or is
    sent, it is read when that is resolved.
    **When the change shows (built).** The node has a switch, `partsShown` (a checkbox in the controls panel, kept in
    `NodeSettings`): `kept` (default: shown once the server answered `part_kept`) or `reaction` (shown with her
    reaction: the first `text` or `audio` of the `part_switched` turn, or its `done` / `error`, or after 40 s, so the
    lock never hangs). `part_kept` has `told`: whether her reaction is still to come; when it is not (she has not
    chatted, no chat model, or she decided on it herself) the node shows the change at once. The server writes the
    state when the `part` frame arrives, as her prompt (her look and her parts) must follow it in the reaction turn, and
    other nodes must see it. **A batch the server does not answer** in 15 s is not given up on blindly: the node reads
    `GET .../body` and takes a part as kept when the server has the state asked for; a part it does not have yet may
    still be being decided, so it asks again, three times in all; when the call fails the server is gone, and the
    controls are freed. An answer that comes after the node gave up on it is shown all the same.
    **Consent (built, per personality).** A personality has a text, `partConsent` (blank: she never decides, the change
    is made and she reacts), that says how she decides when the user asks to change a part: a tsundere's can say "If the
    user begs, consider allowing it." A built-in personality's text is changed in the personality dialog like its
    prompt (blank keeps the built-in one, which is blank), and a clone keeps it. With a text, a `part` is a **request**:
    the body stays as it is, the server tells her (`PART_REQUEST_EVENT`, a template: the requests with a number each,
    what else happened, `{{consent}}`) and she answers each with the tool `decide_part_change` (the request's number,
    `allow` or `refuse` with a reason she says); the tool is offered in every turn (see *A prompt the model's cache keeps*) and answers that there is no such request when none is open. On allow the
    server stores it and answers `part_kept` (`told` false); on refuse `part_refused` (her reason), and the node shows
    the control as it was. A request she leaves unanswered, a turn that fails, and the case where she has not chatted or
    has no chat model are all **allowed**: the body is the user's, and a failed call is no refusal. A request that
    changes nothing (the part is in that state already) is just answered. `GET .../body` has, for each part, its states with the toggles each sets (`BodyPartState`), and
    every toggle of the model as the body has it (`BodyInfo.toggles`), so a node can show the state without reading
    the `.joim`'s metadata.
  - **Tools:** `tool_call` (call id, tool, arguments, the turn when it is this node's, a timeout) → the node checks
    its harness again, may send `tool_progress` and `approval` (asked, then allowed or denied, with scope and how)
    → exactly one `tool_result` (ok, content, an error word: `denied`, `failed`, `cancelled`, `timeout`,
    `unknown_tool`, `bad_arguments`). Each frame about a call restarts its timeout; an asked approval waits for the
    user. `tool_cancel` when the result is no longer wanted; the node still answers.
  - **Events and heartbeat:** `event` (`body`, `joi`: read the HTTP call again), so a node no longer polls.
    `ping` / `pong` both ways; a connection silent for twice the heartbeat is closed.
  - **Reconnecting (1.3):** a node that lost the connection (the server restarted, the network dropped, `4008`)
    connects again after 1 s, 2 s, 4 s... up to 30 s, with `hello.resumed` and its latest manifest, so she does not
    greet the user again. A turn that ran then is not stopped by the lost connection (only a stop ends it): it finishes, her words and her voice are kept in the chat, but its frames are lost; a node that is back by then gets the `event` `history` (1.23) and reads the history again. Such a reply, and one whose `done` went out at most 3 s before the connection was lost (its last frames may not have arrived), is marked on the message (`ChatMessage.deliveryLost`, the node's name), and her prompt has the note `DELIVERY_LOST_NOTE` before the next message (stored, so the same in every prompt: the cache holds). The phone apps read the history again after a reconnect when a turn was cut off, until her stored reply is there (the server may still be finishing it). **Offline the node does nothing for the user:** the chat
    input, Send and Stop, the controls of her parts and the Looking Glass button are disabled until it is connected
    again, and `NodeSocket.say` sends nothing and keeps nothing to send later (it fails with `disconnected`): what the
    user said while she could not hear is said again by them, not delivered late and out of context. A bar above the input says
    when the next try is, counted down ("Connecting again in 8 s…"), with a *Reconnect now* link (`NodeSocket.reconnectNow`:
    the try runs at once, and the wait of the tries after it starts from 1 s again); after a final close code it says why,
    with no link. **She is frozen and gray while the server is gone:** the node tells the renderer
    page (`RendererServer.offline`, sent to the pages open and to those that open later, the Looking Glass included) and it
    freezes her (`<joi-model-viewer>.setFrozen`: the animation, the sway and the spring bones stop; the view can still be
    turned) and shows her in gray (`body.offline`, a CSS filter); she goes on when the node is connected again. It does not try again
    after 4001, 4002, 4003, 4004 or 4009.
    `NodeSocket` does it in joi-node; the node also closes a connection the server stopped answering on.
    **A server that was down (built, 1.5).** The server could not tell, from `resumed` alone, a node that lost the
    network from a server that was down. `welcome.serverStartedAt` is when this run of the server started; the node keeps
    it and its next `hello` with `resumed` has `resume`: that `serverStartedAt`, when the node lost the connection
    (`lostAt`) and the close code it got (1001: the server said it was going down, so it was shut down; anything else: it
    went down, a crash included). A server that started since then was down, and the first node to come back starts her
    turn with the cause `server_restarted` (a template, `SERVER_RESTARTED_EVENT`: `howLost`, `downFor` from `lostAt`, `node`),
    stored as `node.server_restarted`; the other nodes of hers coming back from the same downtime do not tell her again.
    No minimum downtime: she reacts every time, as she does when the user rejoins. A node that only lost the network
    (the same run of the server) is told nothing, as before. Nothing is kept on the server across a restart: a node
    that was never connected to the old run has nothing to say, and is greeted as a new connection.
    **A phone that comes back soon (built).** The system unloads a phone app that sits idle (iOS, Android). When the user
    opens it again it starts anew: a `hello` without `resumed`, which would greet the user each time. So a node whose
    `hello.kind` is `phone` or `tablet` (`NodeServiceImpl.RETURNING_KINDS`; the iOS and Android apps say `phone`, and name the node after the device, `AppModel.nodeName`: `peters-iphone`, `pixel-9`) that leaves
    is remembered by its key (user, assistant, `nodeId`) for the user's window (User Settings → General, *A phone may be
    away unnoticed*, `JoiUserSetting.phoneReturnMinutes`, default `AssistantDefaults.PHONE_RETURN_MINUTES` = 10 minutes, 0 off).
    The same node back within it is not a new arrival (`NodeSession.returned`): no greeting (unless the one before was lost or stopped), and the events gathered for her
    on the lost connection and not told yet wait on the server and are told on the new one after its manifest. What the lost connection could not
    keep goes as for any node: its tool calls fail at once (the app may be gone, it cannot answer them), its turn finishes
    as above, and what she is told meanwhile with no node waits as events (told on its return, `events_waited`).
    Its tools stay offered while it is away, the same text in the same place (`NodeServiceImpl.offering`: the connected
    nodes and the phones away in their window, in the order of their keys): the model renders the tools before the
    history, so tools that went and came back would make the model server read the whole prompt again. A call meanwhile
    answers that the node is away for now; one after it is back goes to the new connection. After the window, or for any
    other kind (`desktop`, a Pi), a new start is
    greeted as before. A connection replaced by the same node (4003) never left. The memory is the server's run only: a
    phone back after a restart is a new connection (or `server_restarted` with `resumed`). No protocol change: `kind` is in
    `hello` since 1.0.
  - **Errors:** an `error` frame (`ApiError`, `ref` the frame) keeps the connection; close codes 4001 unauthorized,
    4002 unsupported version, 4003 replaced, 4004 no such assistant (also when she is deleted while the node is
    connected: its next frame is answered by `error` `not_found`, then the connection is closed), 4008 timeout, 4009 revoked.
  - **On the server:** `api/NodeEndpoint` (Jakarta WebSocket, registered on the container once Spring is up; it
    keeps the `Authorization` of the upgrade) hands the frames to `NodeService`. A connection is a `NodeSession`
    holding its user's request scope (`ApiRequestAttributes`) for as long as it lives: its turns run in it. The
    tools of her connected nodes join every turn of hers (it is a `TurnToolProvider`); a call is a
    `tool_call` and the turn waits, nothing blocked, for the `tool_result` (a failure or a denial reaches her as its
    reason). A stopped turn cancels its open calls (`tool_cancel`), and so does a turn stopped elsewhere, seen by
    the heartbeat tick, which also closes silent connections and times out calls. A node leaving fails its calls
    and stops its turn. `NodeServiceTest` drives it all through a fake transport, checking every frame against the
    schemas.
  - Not in 1.4 yet: audio in, avatar state frames, screen images (later minor versions); `event` frames are sent
    by `NodeService.notify` but nothing calls it yet.
  - Next: the JavaFX joi-node (see Node → The first node), then the conformance tests.
- **Same idea for renderers:** the node ↔ renderer state frames are documented too, so a renderer can be three.js,
  Unity, Godot or anything else.

## Code base and style

The server follows Marginalia's conventions (see its `CLAUDE.md` and `manual/developer`):

- Java 25, Vaadin Flow UI calling services directly (no REST API, no separate frontend), Spring wired in XML (no
  Spring Boot), Hibernate + SQLite + Flyway (Hibernate only validates), Maven, packaged as a WAR.
- Layering: entities in `domain.model` (`BaseEntity` → `OwnedEntity` → `ExtendableEntity`, `uuid` + soft delete),
  repository interfaces with `Jpa*Repository` implementations, service interfaces with `*ServiceImpl`, transactions via
  `@CommonTx` / `@CommonTxReadOnly`, ownership through `findForUser`.
- Style: 4 spaces, no Lombok, records for small result types, javadoc that explains intent, tests against the real
  Spring config on SQLite with contract base classes.

The node is a plain Java daemon (no Vaadin, no AspectJ weaving), the renderer is a small web app (or Unity).

### Core and assistant

Most of the server does not need her to be an assistant: a character with a personality, a body, a voice, memories
and a conversation is enough for a roleplay chat app. So the server is two modules:

- **Core** (`joi-core`, a JAR in a repository of its own, that Joi and other applications pin as a submodule,
  like the platform; its version is its own): the character (`Joi`, with its name and table), the chat messages and the chat turn, persona,
  prompts and templates, memories, summaries, privacy mode, profiles, bodies, models, animations, speech, her workspace
  of files, the Vaadin UI of those, the HTTP API of the chat and the body's files, and the page of the platform's extensions (the model
  providers).
- **Assistant** (`joi-server`, the WAR): what makes her a personal assistant. Nodes and the node WebSocket, her
  alerts, web search and reading pages, her tasks, the offers of her files to a node, the events told to her, Joi's own extension API and
  its extensions, the server tools and their permissions, and the application shell (the initializer, the servlet,
  `Main`, the database, the routes).

Rules of the split:

- **Core never refers to the assistant.** The assistant plugs into extension points of the core, which collects them
  by type: `TurnToolProvider` (functions offered in a turn, in a fixed order), `WorkspaceFunctions` (more functions for the
  files of her workspace; built, `FileOfferFunctions`), `DocumentLimit` (how much of a PDF she reads; built, the option of the
  page reader), `FeaturesProvider` (features an application leaves out; Joi has all), `ConversationContext` (what an
  application knows of a conversation; see below), `EventSink` (something happened that
  she should be told; built, see Events), `CharacterStage` (what shows her: animations, expressions, a body
  that changed, mood, stance, privacy; built, `CharacterStages` tells every one of them, the nodes are Joi's; with none,
  `play_animation` and `set_expression` answer that nobody saw it),
  `ConversationHold` (whether something is still open in a conversation, so a pause is not summarized; built, her open
  tasks), `RunsContributor` (what else an assistant does now, on `/jobs`; built, her tasks), `PromptField` and
  `PromptFieldContributor` (the assistant's own prompt templates, each with a number among the core's; built,
  `AssistantPromptField`), `JoiDialogContributor`, `WorkspaceContributor` and `SettingsTabContributor` (tabs in her
  dialog, in the workspace, in the administration and User Settings, each tab with a number among the core's in
  `CoreTab`; built, `AssistantTabs` and `ExtensionTabs`), `SettingsFieldsContributor` (fields among the core's in App
  settings and in User Settings; built, how long a file offer lasts and the time a phone may be away), `JoiApiRoute` and `JoiApiOpenRoute` (more calls of the HTTP
  API, after the authentication and without one; built, `AssistantApi`). The compiler enforces the rule: `joi-core` is
  built without `joi-server`.
- **Texts and styles as with the platform:** the assistant has its own localization enum with its bundle (`A_L` beside
  `J_L`) and its own style constants and sheet (`AssistantCssStyles`, `assistant-styles.css`, which the application's shell loads after the core's),
  its own built-in texts (`AssistantDefaults`) and event kinds (`AssistantEvents`); built.
- **One stored object of settings, two parts:** the administrator's settings of the installation (`joi_app`) are the
  core's `JoiAppSettings` and `WorkspaceSettings` (the limits of the workspaces) and the assistant's `AssistantAppSettings`;
  each reads and writes only its own values. Built.
- **Several conversations (built in the core, not used by Joi):** a character of another application can have several
  (`Conversation`), each with its own history and summaries, with memories and files apart by scope. An assistant of Joi has
  one, which needs no row: the conversation of her messages and summaries is null. The core also lets an application send
  files with a message, stop a reply and keep what was shown, and take messages back with their memories, summaries and files;
  Joi has no UI or API call for these.
- **Both modules use the packages `com.github.enerccio.joi.*`**, and a package can have classes in both: extensions link to the
  names. An extension sees the classes of both by boot delegation, and compiles against `joi-core` and `joi-server`'s `-classes` JAR.
- **The core has its own protocol module,** `joi-core/protocol` (`joi-core-protocol`, with the core's version), as the
  platform has: the HTTP API it answers and the `.joim` / `.joia` containers. `joi-protocol` depends on it and adds
  the assistant's part (see The node protocol). So the core builds and tests with only the platform
  installed, and another application's clients need nothing of Joi's.
- **The database is the application's.** The core has no migrations: each application carries the core's tables in
  its own Flyway history, as Joi carries the platform's. Relations go only from assistant entities to core entities.
  The assistant's extended attributes on `Joi` and `JoiUserSetting` stay declared on those entities, since an
  undeclared attribute is lost at the next save.
- **Two Spring files for the core:** `joi-core-platform.xml` (the platform's services it uses) and `joi-core-services.xml`
  (its own) name no assistant class; an application imports them from the class path and brings the database, the
  localization, the configuration, the session beans and its defaults. Joi's own beans are in `services-config.xml`.
  Built; `CoreApplicationTest` runs a character on the core alone.
- **The functions keep their order.** What the model sees must not change by the split (see the prompt cache): the
  order of her functions is recorded by a test (`ToolsGoldenTest`), and each `TurnToolProvider` has an explicit order
  number, the core's in `CoreToolOrder` and the assistant's in `AssistantToolOrder` (built, see A chat turn).
- **A new application brings its own defaults:** its master template and built-in texts, since Joi's speak of a
  personal assistant, nodes and the web. The core asks the application's `DefaultsProvider` for them (built); Joi's gives
  `JoiDefaults` as they are, another one a subclass of it. The numbers of `JoiDefaults` (when a summary is made, how much
  of the context the history may take) are the same for every application.

The core has its own tests, run without the assistant on the class path, on a database of the platform's tables and the core's.
That database is written from Joi's migrated one, and a test of `joi-server` (`CoreSchemaTest`) fails when they differ: the core
must not be tested on tables no application has. `joi-server` tests the assistant and Joi as a whole. How to work on the two modules and what a new application brings is in
`manual/developer/core.md`.

### The manual and its pictures

Like Marginalia's, the manual is Retype (`retype.yml`, sources in `manual/`: `user/` and `developer/`, pictures in
`manual/images/`, built by `tools/retype_build.sh` into `docs/`, which is not in Git; the `Manual` workflow publishes it to
GitHub Pages from `master`). It is English only for now (Marginalia's per-language build, `tools/manual_i18n.py`, is not
ported). The pages of the developer guide carry `covers` (the code they describe) and `verified` (the commit they were
checked against): `tools/check_dev_docs.py` lists the pages whose code changed since. A page that is still a stub has no
`verified` on purpose, so the tool keeps reporting it until it is written and stamped. The pages are stubs first: each says
what it will cover.

The pictures are retaken by a scripted environment, `screenshots/` (see `screenshots/SCREENSHOTS.md`): a server of its own on
port 8099 with its own data folder, a fake model, Chrome driven by Playwright, step snapshots of the data folder. The
JavaFX node has a **screenshot mode** for the same: `Launcher shots <out dir> <port>` runs the normal app and a command server
on loopback (`fx/NodeShots`, `fx/ShotCommands`), and a script presses buttons of the scene, types into its fields and writes
the window as a PNG with `Node.snapshot`, so it needs no screen recording permission. OpenJFX has no headless mode, so the
window does open. Of the Looking Glass only its controls are shown, never the display. The model in the pictures is Saiki
(CC BY-SA, credited on the manual's credits page); the purchased test avatars never appear.

### Who wrote and who verified the code

The point is cost: running the strongest model for all of the writing is expensive, and reviewing is cheaper than
writing. A cheaper model writes the code, and the strongest one reads it later, in batches, on the user's request. The
longer the wait, the more later commits build on a mistake, so the user verifies at the end of a feature, not rarely. A commit the
strongest model wrote itself is verified by its author: reading it again with the same model is a second look the user may ask for
(before a release), not this check, so only the commits of cheaper models, and those whose author is not recorded, wait for a
verification. The repository keeps a log of it:
[verification.md](verification.md) at the root. It is mainly a log of verifications: a line saying up to which commit the
code is verified and a table with one row per verification (date, the model id that verified, the reasoning level it ran at,
the commits it checked, notes on how). A commit that is not in it is unverified unless the strongest model wrote it, and the next verification goes over the others. A verification
runs only when the user asks for it; it reads the code around each diff, fixes what it finds, and the commits it makes meanwhile
belong to its row and are verified with it ("Verified up to" moves to the newest of them). A row is a record that a model reviewed the commits, not a proof; the notes say how deep the review went.
Verified history is never rebased or squashed, since the hashes would point at nothing. The log starts at the last commit before it existed, so the first
verification has to go over the whole code. Who wrote a commit is the table of hash and model id that decides which commits need it,
filled in by the model that made the commit, in the commit itself: a commit cannot contain its own hash, so its row leaves the hash empty and names the commit's parent instead. A commit the verifier makes during a verification is marked verified in itself the same way ("the commit after `<parent>`"). The rules are in
`CLAUDE.md`. The model id is not written into commit messages.

**Sharing code with Marginalia (decided).** Joi needs what Marginalia's `TODO.VN.md` calls layer 1, the platform: entity
base, security and users, AI / Protocol / Usage and the inference implementations, `function` / `tool` /
`structured`, GPU locks, jobs, templates, the generic UI widgets. It does not need the narrative core. The platform was
extracted, first as Marginalia's `marginalia-platform` module and since 2026-11-29 as its own library, **llm-vaadin-commons**
(packages `com.github.enerccio.llm.commons`), which names no application. Joi builds it from a pinned submodule
(`llm-vaadin-commons/`) and names itself to it (`build-info.properties`: name `Joi`, id `joi`). What Joi uses from it and
provides itself is in [MARGINALIA.md](MARGINALIA.md).

## Server

### UI (Vaadin)

- **On a phone (built):** every screen of the workspace and every dialog works in a window 375 pixels wide; below 768 pixels the layout is the narrow
  one. The tabs of the side open over the content from a button (`SideMenu`), a dialog has the whole screen, rows wrap, the 3D preview stands above the
  fields, and a table is a list of cards (title, "label: value", buttons), made of the same `Grid` by a script and the stylesheet (`joi-phone.js`), so no
  screen has a second version for the phone.
- **Jois (built):** the first tab of the workspace (its icon: a hologram of a woman on a projector plate). A table of
  the user's assistants with their name and when they last chatted, Open and Delete; *Create Joi* (on the right, like
  Marginalia's *Add Book*) asks for a name, prefilled with the one of the User Settings (else the default). Open shows
  the **Joi dialog**, after Marginalia's manuscript dialog: tabs on the left, each change stored at once, Exit.
  - **About:** her name, what she calls the user, her personality, the models of the three roles, the TTS model and
    the voice actor.
  - **Animations (built):** the animations of the user's library she plays in her states on a node: asleep (it
    loops), falling asleep, waking up, and lists of idle ones (while she waits) and talking ones (while she speaks), of
    which the node plays one at a time (`AnimationRoles`, JSON on her; `JoiAnimationsPart`). A node plays them from
    her body's `.joia`, so a body that plays only some animations needs these among them; one deleted is no longer
    chosen. The API gives them with her (`JoiInfo.animations`).
  - **Templates:** her master system template, the memory prompts, the body section and the self-image prompt, with
    the preview of the system prompt.
  - **Chats (built):** her conversation as a transcript, oldest at the top: the input (the user's words on
    the right, an event in the middle with its kind), her reasoning folded when she thought, her response in Markdown,
    and when, which model, which node. It opens with the last 30 messages at the bottom; scrolling to the top loads
    the 30 before, keeping the message the user reads in place (the platform's lazy edges, as in Marginalia's story;
    nothing is dropped, unlike there). A message is deleted by its trash button, or checked (shift-click checks a
    range) and deleted with the others. Below the transcript is the **input** (since images, 2026-11-23): a text field (Enter sends, Shift+Enter is a new line), an attach button
    (the user's own images, at most 4) and a Send button; an image can also be pasted or dropped on it; the images wait as small pictures with a button to take one away; the transcript
    shows the images of a message small, a click opens them (see *Images in the chat*). Editing and branching come with the conversation work. The tab follows the
    conversation while it is open (`ChatService.watch`): what is asked for shows at once, dimmed, "waiting for her
    reply" (a turn waits for the one before it), and is replaced by the exchange when her reply is stored. When her reply
    was spoken, the pieces of speech are copied into one clip as they are rendered (`ClipWriter`: wav pieces under one
    header, mp3 one after another; never all in memory), stored as a resource of the user and kept on the message
    (`ChatMessage.clipResourceId`, removed with it); the message then has a play button, and the card gets it live. A turn sent
    from this tab is spoken too (whole, not in pieces) when she has a voice, so it gets its clip like a node's turn.
    **Every tool she used** in a reply is listed on its card, folded ("Tools used (3): play_animation, remember, …"): in
    the order they happened, each with the arguments she wrote and what it answered, a failed one marked. The turn
    collects them as the calls are answered (`TurnController.getToolUsages`, the server's functions and the nodes'
    alike) and stores them on the message (`ChatMessage.toolCalls`, JSON, `ToolUsage`); a long result is cut in the
    display, never in what is stored. Messages from before have none.
  - **Memories (built):** a grid of her memories, one row each (name, type, from you or her, created), newest first.
    A row opens into the memory: its name (only for the user, never in a prompt), its type (`MemoryImportance`), its
    keywords and its text in a growing text area, stored as typed. *Add memory* adds an approved one of medium
    importance at the top, open. Deleted by the row's trash button, or checked (shift-click checks a range) and
    deleted together.
  - **Summaries:** empty for now.
- **API access (built):** User Settings → Access lists the user's tokens and devices (created, expires, last used,
  revoke), with *Create token* and *Connect a device*; Administration → API access chooses what is offered and how long
  OAuth tokens live. See The node protocol.
- **App settings (built):** Administration → App settings holds what the administrator decides for everybody
  (`JoiAppSettings`, in the platform's `AppSettings` under `joi_app`). For now one option: whether users who are not
  administrators may mark a TTS model as local (the server then calls localhost and private addresses for them), and
  have search sources (a SearXNG instance, a mirror) on those addresses. Off by default; administrators always may, and
  the administrator's own search sources may be anywhere. Otherwise the box is hidden and the flag ignored when saved,
  tested and spoken, and a user's or an assistant's source on a private address (or a redirect to one, or a proxy
  there) is refused when it is searched or tested (`WebToolSettingsService.Search.allowPrivate`, `WebSearchClient`; the
  client connects only to the address it checked, so a changed DNS answer does not get through).

  An empty field is not set: the User Settings are used, and shown greyed out (the placeholder). A change of her name,
  the user's name or her personality is an **event** for her (`QueuedEvent`, kinds `persona.renamed`,
  `persona.user_renamed`, `persona.personality`, `persona.voice`, with the old and new value; the voice's event also
  tells her how the new voice sounds, the actor's description), but only once she has chatted: before
  that it is the initial setup, nothing to react to. The event waits in the queue and is delivered when a node of hers
  is connected (at once while one is: the dispatcher comes with the nodes).
- **Conversations:** searchable list, transcript with tool calls inline (arguments, result, approved by whom or
  denied), edit / delete / branch a message. Because history can be edited, the stored history is the source of truth
  and the prompt is rebuilt from it every turn.
- **Memory:** view and edit what Joi remembers, with the source conversation of each fact.
- **Nodes:** connected and known nodes, their manifests, the policy summary each reports (read-only: the node's policy
  is the authority), pairing and revoking.
- **AI providers and persona:** endpoints, models, system prompt, voice.
- **Tools and MCP servers:** enable / disable, which node offers what.
- **Audit:** the server's view of tool calls; nodes can upload their local audit log for browsing.
- **Bodies (started):** the second tab of the workspace (a figure on a stand). For now a table of the user's 3D
  **models** (`Model`: name, format, size, added; Open, Delete) and *Add model*. Add and Open show the model dialog,
  full screen: the name, the upload and what the file is on the left, a **3D preview** on the right (three.js +
  three-vrm, the renderer's libraries, in the `<joi-model-viewer>` element; orbit with the mouse; it reports the
  triangles, meshes, materials and, for a VRM, its version and expressions). A new model is stored once it has a
  name or a file.
  - **What to upload:** a **.vrm** or **.glb** is one file with everything inside (what the converter makes). A model
    of several files (an **.fbx** with its textures, `.fbx.meta` and `.mat` files, a **.gltf** with its buffers) goes
    in one **.zip**. A VRChat avatar can come as its **.unitypackage** as bought. In a zip or a package the avatar is
    found: VRM before GLB, glTF, FBX; among FBX files the humanoids (Unity's `.meta` says `animationType: 3` with the
    bones), the largest of them (props, particles and helper rigs like GoGo Loco's are small). The preview unpacks a
    zip in the browser and finds textures by path, else by name; a package is previewed once converted.
  - **No size limit** (models are large): the upload streams into a file of the user's resources, never into memory,
    and the file is a platform `Resource` linked to the model (stored as uploaded for now). A limit set by the
    administrator can come later if needed.
  - **Conversion to VRM (built):** an FBX (alone, in a zip or in a package) is converted on the server with Blender
    and the VRM add-on (`ModelConversionService`, the script `convert_avatar.py` in joi-core's resources). Blender
    runs on the Joi server's machine: `joi.blender` / `JOI_BLENDER`, else Blender.app on macOS, else `blender` on the
    PATH (a remote converter, like ComfyUI's GPU server, can come later). One conversion at a time, in the
    background (the dialog can be closed); the dialog shows the log live and the result.
    - The upload is unpacked into a work folder (from a package only the FBX, its `.meta`, the `.mat` files, the
      textures, the prefabs and the scenes; deleted afterwards). Unity's GUIDs resolve the files (a file's GUID is the one in its `.meta`;
      a package's folder name only where there is none): each `.mat` gives its textures and the FBX's
      `.meta` maps each FBX material to its `.mat` (`externalObjects`); without metas the materials match by name.
      Before both comes what each mesh wears on the avatar its author put together, read from the package's prefabs, else its scenes
      (`UnityRenderers`): the FBX itself often does not know its materials.
      The weights of the shape keys come from there too; what a removed key did at its weight is baked into the mesh (a body fitted to
      its clothes).
      The humanoid rig comes from the `.meta` (else the add-on guesses), visemes and blink from the VRChat names,
      the moods by the names of the face keys. Spring bones are not made by the converter (see below).
    - **What is left out is the user's choice**, nothing is filtered on its own: the avatar FBX (when there are
      several), the meshes (a checklist, known from the first conversion's report: props, alternative outfits),
      shape keys to delete (names or parts of names) or to bake in (always on), and the largest texture (2048).
    - The VRM is a second resource of the model; the report (meshes, materials and how they matched, expressions,
      missing bones, warnings) and the end of the log are kept on it. The preview switches between the upload and
      the converted VRM.
  - **What it can do (built):** read from the VRM (the converted one, or an uploaded .vrm / .glb; only its glTF
    JSON, `ModelCapabilities`): the expressions that move something (moods, blink, visemes, look, custom; VRM 0.x
    names mapped to 1.0's), the toggles (every mesh, and every shape key named hide / remove / off / toggle or marked by the converter because it shrinks whole pieces of the mesh to nothing, which
    the converter keeps for that; with the state the model comes in, from the mesh's default weights) and the
    humanoid bones with the required ones missing. The dialog lists them: an expression is a button that tries it
    on the preview, a toggle has a box that shows or hides the part on the preview and a name ("Hide Halo" →
    "halo" by default) that the user can change, stored on the model by the toggle's id (`mesh:Scarf`,
    `key:Headgear/Hide Halo`), so the names survive a new conversion. They are read again when the dialog opens.
  - **The table** also shows the bodies a model is in ("Joi: Street"); a model in a body can't be deleted.
  - **The dialogs' layout (built):** the model and body dialogs put the editing side and the 3D preview in a split
    (`ui/widgets/EditorSplit`, a Vaadin `SplitLayout`, 40 % for the editing side at first); where the user leaves
    the divider is kept in the browser per dialog (`JoiJavascriptLibrary.rememberSplit`, `localStorage`).
  - **Spring bones (built):** the bones that swing as she moves (hair, a tail, ears, cloth) are written into the
    converted VRM by Joi, not by Blender (`SpringBones`; only the VRM's JSON chunk is rewritten, the binary is copied).
    - **Guessed from the bones' names** at the first conversion: below the humanoid bones, a bone named hair / bang /
      twin / braid, tail, ears, or scarf / ribbon / skirt / cape / strap… starts a chain (`SpringChain`) with a preset
      for how it moves (hair, tail, ears, cloth, stiff: stiffness, gravity, drag, hit radius). Body parts and the face
      (breasts, butt, genitals, jiggle bones, tongue, cheeks, fingers, toes, eyes) are never guessed nor offered. A
      bone named "root" or "base" only holds others: its children start the springs. Each straight run of bones is one
      spring; a single bone has no tip to swing to and is left out.
    - **Colliders** on her head (a sphere above the head bone, in world up whatever the bone's axes), neck, chest,
      spine, hips, upper legs and upper arms (capsules to the next bone), sized by the height of her hips.
    - **The model dialog** lists the chains: a box to switch one off, its preset, its bones, removing one, starting a
      chain from another bone (a chain inside another takes that part of it), guessing again, and **Apply to the
      model**, which writes a new VRM in place of the old one. The look doesn't change, so snapshots and a description
      that were current stay current. "Sway her" turns the preview from side to side to see them move.
    - The chains are stored on the model by the bones' names, so a new conversion keeps the user's chains.
    - Only a converted VRM 1.0 gets them; an uploaded VRM keeps its own.
    - **The materials, the shape and the starting outfit come from the prefab:** a VRChat package's prefabs refer to the FBX's objects by Unity's local IDs, with no
      table to their names. Meshes and materials hash as xxHash64 of `"Type:<type>-><name><n>"`, the renderers as that of
      `"Type:<type>->//RootNode/root/<path>/<type>0"`, which is how the materials of a mesh are found. The meshes the author has switched off
      or deleted there start hidden (marked in the VRM), which the user's default state can change. The PhysBones are not read from it: the guessed chains with presets replace the PhysBones' exact values, which don't
      carry over to VRM one to one anyway.
  - **Export and import of a processed model (built):** one file in a unified format, for easy sharing: the
    converted VRM with what was decided on it (the toggle names, the capabilities, the description and the sentences
    of the parts and the groups, the default state, the spring chains, the user's notes, the last proposal, the
    conversion settings and report). Importing it gives a ready model with no conversion. **No images:** the snapshots
    and close-ups, and the user's reference images, only serve to make the description. They are transient and
    replaceable: the importer takes new snapshots if they want to propose again, and adds their own images. So the
    file is smaller, and a store page isn't passed on. What a user shares is up to them: Joi checks no licences.
    - **Written on Exit:** the model dialog has no Save (changes are stored at once), so when it closes (Exit or Esc)
      and what a `.joim` of the model would hold changed, a progress dialog writes a new one (`JoimService`). It is a
      resource of the model, in place of the one before, and the dialog shows its size, time and a download link, or
      that it will be written again. "Changed" is a fingerprint of the metadata and the VRM's hash
      (`ModelService.exportFingerprint`), so a model with no VRM, or with a conversion running, gets none.
      The `.joim` holds the whole VRM, so even a changed description writes a file as big as the model (60 MB and more).
      The one it replaces is **deleted with its file at once** (`ModelService.discardDerived`, the same for a body's
      `.joia`), not left in the trash: a file the server makes again from what it holds is never kept twice. Only the
      user's own uploads stay until the model's *Clean up*. A converted VRM that a new conversion (or the spring bones)
      replaces goes the same way, so reprocessing a model does not double what it takes on the disk; the files of older
      versions that were kept before are removed by the Administration's Cleanup and Resource Files.
    - **Imported by the upload:** a `.joim` uploaded in the model dialog becomes the model (format `JOIM`): its VRM
      the converted file, what was decided on it from the metadata (`JoimMetadata`), no upload kept, and the file
      itself its current export. The same VRM bytes keep the same hash, so a description that was current stays
      current. Bodies are not in the file yet (a body points at the imported model like any other).
    - **Cleaning up files:** a converted model needs only its VRM; the upload (a Unity package of hundreds of MB)
      is read again only by a new conversion. "Clean up files" in the model dialog (with what it frees) deletes the
      upload once there is a converted VRM, and the files of older versions still on disk (VRMs, `.joim`s, snapshots
      and uploads that were replaced: soft-deleted resources linked to the model, unless another resource uses the
      file). A warning says they can't be referenced again: no new conversion and no preview of the upload until it
      is uploaded again, and no restoring an older version. The model keeps the upload's name, marked removed
      (`Model.uploadRemoved`); its `.joim` stays current, since what it holds didn't change.
    - **The file** (`.joim`, "Joi model"; also, later, the stream to a node and its cache): starts with the magic
      number `0x1DEA1A10` ("IDEAL AI 0"), then a header with the format version (a reader refuses a newer major
      version) and the profile (FULL, NODE), then sections, each with its kind, its length and its SHA-256: the
      metadata as **JSONB**, here CBOR (RFC 8949), the VRM as raw bytes. Sections are read and written as streams,
      never whole in memory, and a reader skips the kinds it doesn't know. The container is in `joi-core-protocol`
      (`protocol/joim/JoimFile`, `Cbor`; documented in its `joim.md`), so a node reads it with the same code;
      the mapping to a `Model` stays in the server.
    - **Also the delivery to a node (later):** the same container with the NODE profile: only what a renderer needs
      (the VRM, the capabilities and toggle names, the state) and none of the review material (the proposal, the
      user's notes: larger, and private). The section hashes are the node's cache keys, so a new description doesn't
      re-send the VRM, and a broken download resumes at a section. See Bodies → Storage.
- **Moods, event rules:** see below.
- **Chat:** text chat in the browser (a node without hands), useful before voice works.

### LLM providers

All major providers. Marginalia already has the OpenAI-compatible core plus Anthropic, Google Gen AI and Grok (as extension
AIs): ported (see Extensions). Grok (xAI), Mistral, DeepSeek, OpenRouter, Ollama, LM Studio, llama.cpp and vLLM are
OpenAI-compatible, so they are covered by the same protocol. Only Bedrock / Azure / Vertex hosting differ (auth), later
if ever. Tool calling and streaming must be solid with every provider: they are central here.

### A chat turn

A turn follows the design of Marginalia's story generation, simplified and without its UI (built: `domain/chat/turn`,
run by `ChatServiceImpl`). Marginalia's agent runner is not used.

- **Steps** (`TurnStepType`), each a bean listed under the chat service in `joi-core-services.xml`: prepare (today's
  mood, the data of her system prompt), payload (the prompt and the latest messages), tools (what she may call),
  inference (one round of the model), call tools (the calls of that round), store (the `ChatMessage` and its prompt),
  speech, cleanup. Inference and call tools loop until a round has no calls; after the platform's
  `MAX_FUNCTION_ROUNDS` the model must answer in text.
- **Everything is asynchronous.** A step hands over through callbacks and never waits on a thread. A listener holds
  the turn until it calls `chain.next()`, and a function answers through its continuation, so a node's tool or an
  approval can answer minutes later. `ChatService.chat` returns a future; the turns of one assistant still run one at
  a time. The work runs on virtual threads in the caller's request scope (its user).
- **Events** (`TurnEvents`): listeners (`addEventListener`) change the turn: the template data, the payload, the
  functions (`COLLECT_TOOLS`), a call before it runs (a listener may answer instead: a refusal, the user's answer),
  its result, the reply before it is stored, the text she speaks. They can stop it through its cancellation token.
  Observers (`addEventObserver`) only watch, synchronously; the pieces of the reply are for observers only.
  `AFTER_CLEANUP` comes for every turn, with its outcome.
- **Who offers her functions (built):** every bean that is a `TurnToolProvider`: her body, animations, mood, expressions, memories,
  privacy mode and her workspace in the core; the nodes, the extensions, alerts and the web in the assistant. The turn finds them by
  type and names none. Each has a fixed `order()`, since the order of the functions is part of the prompt the model's cache
  keeps: 100 the nodes, 200 the workspace, 300 the extensions, 400 their tasks, 500 body, 600 animations, 700 mood, 800
  expressions, 900 memories, 1000 alerts, 1100 privacy, 1200 web tasks, 1300 the web in her turn, 1400 web results. Two with one number
  stop the start of the server. A provider also says which of its functions change nothing and which need no answer
  (`ToolEffects` asks them), and may add a message after the results of a round (the pictures of `view_image`).
- **Who else hooks in:** listeners of the other events (her section about the web), and extensions, whose listeners of
  `COLLECT_TOOLS` come after the providers.
- **A prompt the model's cache keeps (built).** A model reuses the work it did on a prompt only up to the first token
  that differs from the last one; everything after that is done again, her whole history included. So the prompt is
  written to change as late and as seldom as it can:
  - **The system prompt is the same from turn to turn.** It holds nothing of the moment: no clock, and of her memories
    only the *important* ones (`MemoryService.important`, oldest first, so a new one goes at the end). What changes it
    is rare: the daily mood roll, a changed personality, body, memory or summary.
  - **When a message was said is in the message.** Before a message of the user, or an event, goes a line from the
    template `MESSAGE_STAMP` (`[Friday, November 20, 2026, 3:42 PM, 3 hours after the last message]`), made by
    `MessageStamps` and only put in the prompt, never stored. It depends on the message and the one before it and
    never on the clock of the prompt, so a message reads the same when it is the newest and in every prompt after.
    It is there for the first message of the prompt (she always knows the day), after a pause of 10 minutes or more,
    and when the day changes (the server's zone); the time is the minute it was sent. Her replies, tool results and
    the system prompt have none. Her prompt says what the lines are and not to write one.
  - **The memories that fit a message come after it.** The ones whose keywords were said (`MemoryService.recalled`)
    are added to the current message from the template `RECALLED_MEMORIES`, in that prompt only: they change with
    every message, so they are not in the system prompt.
  - **The state of her body is in the newest message (built).** Her system prompt's body section (`BODY_PROMPT`) says only
    what stays the same while she is in a body: its name, the expressions, all her outfits, the parts she can switch with the
    states they can take, her other bodies, what a stance is. What she wears, the state of her parts, how she looks in it, her
    stance and her recent ones, and that she moved from another profile are `BODY_STATE` (`[Your body now: …]`, the same
    `BodyTemplateData`), added after the newest message in that prompt only and never stored, as the recalled memories are.
    A part switched, an outfit put on or a stance taken changes neither her system prompt nor her history: the next turn
    reads only the last exchange again, not the whole history (on the local model, a part switch took a minute or more).
    A new body, or the profile, still changes the system prompt; that is rare.
  - **The history starts where the summaries end (built).** Her summaries are in the system prompt (`{{#summaries}}`,
    `SummarizerService.prompt`) and the history is **every message no summary covers** (`findLatestExchangesSince`), with no
    count. A count made the history a sliding window: past it, every turn dropped the oldest message, so everything after the
    system prompt changed and a model server with a prompt cache (llama.cpp, the more so with SWA or hybrid models, which can only
    go back to a checkpoint) processed the whole history again on every turn. Now the history changes only when a summary is made.
    A summary comes in steps: after a pause, or when the unsummarized messages pass the limit and then only the oldest half of
    them, never one a turn, so the prefix the cache keeps moves rarely.
  - **The context bounds the history (built).** When her chat model says how long its context is, the oldest messages are
    summarized once the history passes a share of it (`historySummaryPercent`, the chain assistant → user → 60 %,
    `HISTORY_SUMMARY_PERCENT`, at most 75 %: lower it for a model with a huge context, where 60 % is slow and costly), even when she does
    not summarize on her own when the conversation grows (her own share is used when it is lower). The summaries are made between turns. **A turn that would
    overfill the context** (the prompt past 80 %, `HISTORY_PROMPT_PERCENT`; the rest is the functions and her reply) has the oldest
    summarized first, from inside the turn (`SummarizerService.makeRoom`, the job `CONTEXT`: not through the queue, whose jobs wait
    for her turn to end, but under the same lock per assistant), waits for it and makes the prompt again; she is told of the
    summaries **with the words of that turn** (before them, and stored with them), not in a turn after. A model whose context is
    not known has no bound but her summaries' settings.
  - **Her tool results in the history: per tool (built; the user's own choice per tool is not).** Without them the history replayed
    only the words of each exchange, so a model saw her reactions to a book with no reading before them and thought the earlier turns
    were made up. Some results matter later (a part of a book she read with `marginalia_read_part`, a file she read), most do not
    (`play_animation`, `set_outfit`, `notify`). So **each tool says whether its result stays**, off by default, on for the tools that
    read something. Not an annotation: Joi's own functions are `FunctionDefinition.dynamic` lambdas (no method to annotate), an
    extension's come from a lambda `ToolProvider`, a node's from the manifest. Whoever offers a function says it while the tools of a
    turn are collected: `TurnProperties.keep` from a `TurnToolProvider` (Joi's own: `recall`), `JoiExtensionContext.keepResults`
    for an extension (Marginalia's books: `marginalia_books`, `marginalia_read_part`), `ToolDefinition.keepResult` in a node's manifest
    (protocol 1.18; the reference node: `read_file`, `read_page`). Later, the user could change it per tool where its permission is
    set. **The choice is stored with the call** (`ToolUsage.kept`, only for a call that worked), so a change applies to new calls only
    and never rewrites the history the cache holds. An exchange with kept results is replayed as it
    happened: the user's message, her call (only the kept ones), the results, her reply. It is built from what was stored, with call ids
    made from the message and the call's place, so it reads the same in every prompt and the cache keeps it. A result that was not
    kept leaves no trace (neither the call nor the result). Kept results count in the summaries' budget and the summarizer reads them,
    so a summary carries what she read; the context bounds the rest (a summary is made before her history fills it).
  - **The tools are the same every turn (built).** A model renders the functions into the prompt before the history, so a
    function that comes and goes (the part-request answer while a request is open, the outfit and body tools with a
    second body, the animation of a body, a file in her workspace, a node that connects) made the cache start over:
    nine thousand tokens done again for a simple message. The functions of Joi itself (`decide_part_change`,
    `change_body_part`, `play_animation`, `set_mood`, the outfit and body functions, `list_files` and the other file functions,
    `list_chat_images`, `save_chat_image`, `offer_file_to_clipboard`) are always offered (`view_image` only when her chat model sees images); with nothing to work on they fail and say so, and a schema takes an
    `enum` of names only when there is a name. What stays conditional is what the user or the nodes decide: a tool
    the permission chain denies, a search with no source, and the tools in a node's manifest (changing those still
    moves the cache once).
- **A cache key per user, model, assistant and action (built).** As in Marginalia, every request to a model carries the header
  `X-Session-ID`: the platform's `InferenceSession`, opened around the call by `JoiInference.open(action, joi, ai)`, and
  `InferenceServices.currentSessionId`, an HMAC of the user and of the session's kind (the action) and scope (`joi:<uuid>/model:<uuid>`).
  The actions are `chat` (her turns: words, events, the greeting), `summarize`, `task` (web search, reading pages), `describe-image`
  and `appearance` (a body's look, no assistant). The same four always send the same value, so a server that keeps a prompt cache
  per value (a proxy in front of llama.cpp that saves and restores a slot by it, a provider that routes by it) keeps her conversation's
  cache apart from her summaries and tasks, and from another assistant's; the number of caches is bounded. A server that does not
  know the header ignores it. The user comes from the request scope of the thread (a turn, a task and a summary run in their owner's).
- **Warming the cache (designed, not built).** With the prompt stable, a request that generates nothing and only
  reads the prompt (llama.cpp `n_predict: 0`, with the prompt cache on) can be sent right after something changes the
  stable part (a memory approved or edited, a summary written, a mood, a personality or a body changed), so the next
  message does not wait for it. It is sent a few seconds after the last change (several edits make one request),
  only when nothing else runs and gives way to the user's speech, to speech synthesis and to a model swap on the
  same GPU (it can be cancelled); for local models only by default (on a paid API it spends tokens on a guess, and
  hosted caches expire in minutes). Where the disk caches are ported, it saves the cache after it, so a server that
  starts is warm too.

- **A turn that fails after some rounds is kept (built).** A round can fail after earlier ones answered (the 12B looping after a tool result until its
  token budget, a model server error): her words had streamed to the clients and a function had run (a clipboard offer, a part switched), so dropping the
  turn made the conversation disagree with what the user saw and did, and she forgot what she had done. Now the turn goes to STORE before its cleanup when it has
  words or calls (`ChatServiceImpl.keepWhatHappened`): the message is stored with her words and calls so far, the speech is skipped, a `LOG` note
  `turn.failed` says why (the clients get it as a `log` frame; it is never given to the model), and the turn still **ends as a failure** (the caller's future fails,
  the node gets `error`, the outcome is `FAILED`, `TurnProperties.PARTIAL`). A turn stopped by the user, or failed before anything happened, still stores nothing.
  Left: a failure in the first round still drops the user's message from the chats view (the note says why).
- **No round after a gesture (built).** After the calls of a round the model normally gets another round to read the results (`CallToolsStep` goes back to
  INFERENCE). A round that has already said its words and made only calls whose result says nothing (`ToolEffects.needsNoAnswer`: `play_animation`,
  `set_mood`, a node's `notify`; all succeeded) ends the turn instead: the extra round has nothing to add, and it is where the 12B looped until its budget. A call
  whose outcome she should react to (a clipboard offer the user may refuse, a body part, a search, `recall`) keeps its round: the words of the round before were written
  without the result.
- **Messages sent while she is busy (designed 2026-11-22, not built).** The turns of one assistant run one at a time, so a message typed while she
  is still working has nowhere to go. It is not sent and it does not interrupt her. Two parts:
  - **She tells the client that she is busy.** The server sends a state frame (`busy`: she is thinking, calling a tool, waiting for an approval,
    speaking; and idle again) for every turn, also the ones the server started itself (events, greetings, task results), which no client asked
    for. Today a client knows it only for the turn it started. The avatar's thinking pose and the input of every client follow it.
  - **The client holds what the user writes meanwhile, as unsent.** In the text field and in the chat the message shows as *unsent* (it can be
    edited or taken back), and it is sent as one turn when she is idle again (`done`, `error`, or the `busy` frame saying she is idle). Several
    unsent messages go together as one, in order, so she answers all of it once. The user's own **stop** (or speaking over her, the barge-in)
    still ends her turn at once and sends what is held. The server also refuses a message that arrives while a turn runs, with an error that
    says so, so a client that does not hold messages gets a clear answer and not a lost one.
  - **Open:** whether speech heard while she thinks is held like text or counts as barge-in; whether held messages of two clients are merged.

### Images in the chat

The user shows her a picture: the web UI (the Chats tab has an input now: a text field, an attach button, paste and drop), the JavaFX node
(Image… and paste), the node's terminal client (`/image <file> [words]`) and the iOS app (take a photo or choose one) send an image with the words;
she looks at it like a person would: with the words, in the same turn.

- **How it travels.** First `POST /api/v1/jois/{id}/images` (the body is the file, streamed to the disk by `JoiApi`, never a byte array; over
  20 MB or 80 megapixels is refused: `bad_image`), then the chat call or the `say` frame names it by id. Two steps, so that the frame stays small,
  the upload can be retried alone and the same image can be in a UI and a node. A phone prepares the picture first (`ImagePreparer`: upright,
  at most 1568 pixels, JPEG) only to send less; the server does it again.
- **What the server keeps.** `ChatImages.normalize`: the format is found by the content (PNG, JPEG, GIF, BMP, WebP; never by what the client said),
  a big photo is decoded subsampled, turned upright by its EXIF orientation, scaled down to **1568 pixels on its longest side** (what the models
  take without scaling it again) and written as a **JPEG on white** (quality 0.88). So the stored bytes are the bytes the model gets. The
  file is a platform `Resource` (`ResourceService.saveFile`: in the user's images folder, named by a uuid, the file of an image with the same
  content shared); the upload is not yet tied to a message: a sweep (`ResourceService.deleteUnlinked`) deletes an upload that no message took after an hour.
- **Where it lives and for how long.** The `ChatMessage` keeps the uuids in the extended attribute `images` (and `imageNotes`, below), the
  transcript shows them (the Chats tab; the history of the API as `ChatEntry.images`), and the image is the message's: **deleting the message
  deletes the file** (`ChatMessageServiceImpl.deleteMessages` → `ChatImageService.deleteOf`). Nothing else cleans it; there is no retention setting yet.
  A summary of the message says "[attached an image: …]" with the note when there is one, so the image is not lost to the memory (the model that
  writes a summary does not get images).
- **The model that cannot see.** `JoiInfo.images` is true when her chat model is multimodal, or when her deep reasoning model (else her chat model, each role hers or else the user's: the same pick as for the outfit photoshoot, `AppearanceService.model(Joi)`) is
  multimodal and can describe it for the chat model. When it is false a client offers no attach button and the
  server answers `no_vision` (409) before it stores anything. When the chat model cannot see but the describer can, the describer gets the
  image and one prompt (`JoiPromptField.IMAGE_DESCRIPTION_PROMPT`, the user's words in it) **once**, when the message is sent; its text is kept
  in the message (`imageNotes`) and every later prompt shows it as `[The user attached an image. You cannot see it, but this is what it shows: …]`
  (`IMAGE_NOTE`, a template of the user's too). It is a blocking round with a five-minute limit that fails the turn with the model's error.
- **The prompt cache.** Her prompt must be the same bytes in every turn, or the model's cache of it is lost from the changed part on. So the form
  of an image in the history **never changes**: a multimodal model gets the same attachment (the same JPEG bytes, so the same data URL) at the
  same place in every prompt, whatever the window or the turn; a model that cannot see gets the same stored note. Whether the model sees is a
  property of the chat model, not of the turn. `ChatImageApiTest` compares the data URLs of two prompts. Switching her chat model changes the
  form of the old images (and loses the cache once); that is the user's doing.
- **Pictures of her tools in the history (decided 2026-11-28, not built).** The pictures her tools brought into a turn (a node's
  `tool_result.images`: a page's screenshot, a picture she looked at; `ChatMessage.toolImages`) stay in her later prompts, like the
  user's images, for as long as the exchange is in her history (until a summary covers it): she can still talk about what she saw. They go with the
  **user's message of that exchange**, after its own images, under a line from a template ("the pictures your tools brought in your
  reply"), so the history keeps its order of roles (her reply is the assistant's, and not every provider takes images there, nor two
  user messages in a row). The form never changes, for the cache: the stored JPEG for a model that sees, else the describing model's
  notes, written once in the turn (`CallToolsStep` already writes them; they are to be kept on the message, as `imageNotes` are for the
  user's) and read from the message after. A summary covers them as it covers the user's: the summarizer reads the notes.
- **Costs.** An image is some 1,000 to 1,600 input tokens at this size, in every prompt it is in. Her history (the messages no summary covers, bounded by her chat model's context) bounds that;
  a client may send at most 4 with a message. The web UI and the nodes show the image small.
- **Not yet:** her tools' pictures in later prompts (decided, above), the user's retention setting, an image in an event, a *describe it again* for a
  changed model, and the node's screen capture (see *Seeing the screen*), which will use the same upload.

### Persona

Default stance: **the meta view.** Joi knows what she is — an AI assistant running on your server, speaking through
nodes, shown as a hologram — and does not pretend to be human. Within that she is a real character, not a robotic
helper: her own voice, opinions and humour, curiosity, moods she owns ("I rolled grumpy today"), things she likes and
dislikes, continuity through her memory.

- **Her setup is part of her world.** She knows her bodies are avatars she can switch, that the camera, outfits,
  toggles and animations are hers to use, that she has hands on some machines and not others, that some things need
  your approval — and talks about them naturally ("let me lean in", "I can't touch that folder, want to allow it?").
- **Honest about being an AI**, without disclaimers in every sentence: she doesn't invent a human life or claim
  experiences she can't have; when asked what she is, she answers straight.
- **Renaming:** "Joi" is only the default. The name is a setting of each assistant; changing it updates her prompt
  (she knows her new name) and the **wake word** with it. The rename is also an **event** in her context, like a
  toggle you change: "you were renamed from Joi to Kairo". If she already has history with you she can react to it
  in character — notice it, tease, ask why, keep a nickname — while a brand-new assistant just starts with the name.
  Old conversations keep the name she had then; memory knows both. The wake word changes (default "Hey <name>", editable on
  its own). The keyword spotter (sherpa-onnx) takes any phrase as text, no training, so the server just pushes the new
  phrase to the nodes. The UI warns about weak wake words (one syllable, common words like "Joy" → "enjoy") and has a
  test mode that counts false wakes while you talk normally.
- **Configurable:** the system prompt and persona (name, voice, personality traits, how formal, the moods and what
  they do) are editable in the UI; the meta view is the default, not a lock. The parts the app needs (tools, body
  state, mood, privacy mode, approvals) are added by the server around the user's persona text, so editing the persona
  can't break them.
- **The master system template** (Handlebars, editable, with a preview) holds the persona: who she is (the meta view),
  `{{#personalityPrompt}}`, `{{#mood}}`, how she talks, then the sections the server fills per turn:
  `{{#web}}` (the web, below), `{{#profile}}`, `{{#memories}}` (the recalled facts and episodes), `{{#conversations}}` (the other active ones),
  `{{#body}}`, `{{#node}}`; `{{char}}` is her name and `{{user}}` the user's. An empty section is left out. The memory's
  prompts are templates too: the conversation summary, the day summary and the facts to remember; so are the body
  section that fills `{{#body}}`, the state of her body added to the newest message (`BODY_STATE`) and the request for a body's self-image. **Every prompt sent to a model is such a template**, resolved along the same chain (hers,
  the user's, the default), so the user can change any of them. A template that sets a text different from the one it
  inherits (the user's from the default; hers from the user's, else the default) has its (i) in red; the (i)'s
  **Compare** opens the two side by side with the words that change, and Save there writes the edited text into the
  field (`TemplateOverride`, `PromptAreas`, `TemplateCompareDialog` on the platform's `WordDiffView`). It is the same for
  every template area, the personalities' and moods' texts too.

### Jobs (built)

What the server asks of an external AI is logged as jobs, as in Marginalia: the platform's log (Administration → Jobs: who, when, how it
ended, every call to a model, a speech backend or Blender; metadata only, never text) and a live page `/jobs` for administrators. Joi names
its work (`JoiJobs`: `chat` a turn, with all its rounds and her speech as calls; `summary`; `web-task`; `appearance`; `conversion`) and shows
what each assistant does now (her turn, her summary jobs, her tasks) under the running jobs. Own page replaces the platform's `/jobs`, which
names Marginalia. See `manual/developer/jobs.md`.

### Extensions (built)

Joi loads Marginalia's kind of extension: OSGi bundles from the `extensions` folder of the data folder, at the start and at runtime
(Administration → Extensions: load, stop, start, log, SHA-256, the verification report). The platform's `OsgiService` does the work; Joi wires it
(production only: the tests start no framework) and adds the tab. The model providers that come with it, **Anthropic Claude, Google Gemini and xAI
Grok** (`joi-extensions/`, Marginalia's plugins copied and built against the platform only), are extensions: they register an `ExtensionAIFactory`
and the text model's dialog offers the type *Extension*. The Docker image does not contain them: they are built in a container and copied into
the data folder, as in Marginalia.

**Updating a Docker server (built):** Administration → Update is the platform's `UpdatePanel` and `UpdateService`, as in Marginalia. The application
runs in the container and only asks (it writes `data/update/request`); the update watcher on the host (`tools/update-watcher/watch.sh`, installed
as systemd units by `install.sh`, or run from cron) runs `rebuild.sh` and writes `data/update/status.properties` (branch, newest commit of the
remote, how the last update ended), which the tab shows beside the running version and commit (`git.properties`, written by the git-commit-id plugin
of `joi-server`; the Docker build copies `.git` for it). Without the watcher (the desktop app, the prebuilt image) the tab only says so.
See `manual/user/administration/updates.md`.

**Marginalia's books (built): a plugin.** She reads the user's books in Marginalia through an extension of Joi
(`joi-extensions/marginalia-books`, a bundle like the model providers), not through code of the server: it talks to Marginalia's HTTP API, so
the two installs share nothing but a key and may be on different servers. The user makes the key in Marginalia with the scope `READ` (the books
and the commands that only read) and sets Marginalia's address and the key in User Settings → Tools (the administrator may set them for
everybody; each field of the user's wins). Nothing is offered until both are set.
  - **`marginalia_books(all?)`** (a function of her turn, a declared tool, Allow by default): the books, name, folder path and uuid (`GET books`,
    without `all` by default: the books the user marked *Only in the extended API* in Marginalia stay out; `all` asks `?all=true`, only when
    the user asks for those). A book she names is looked for in the default list, then among all of them.
  - **`marginalia_read_part(book, part?, offset?, length?)`** (a function of her turn, a declared tool, Allow by default): she reads a part
    herself, with no task: no part runs Marginalia's `list-parts` (the active branch's parts with their handles), a part runs `get-part`, a page of
    at most 6 000 characters (a later page with `offset`: the paged forms with a blank `branch`, the active one). What she reads lands in her
    prompt, so the whole book is the task's.
  - **`marginalia_read_book(book, question)`** (a task, Ask by default): the stronger model gets every command of Marginalia that only reads
    (`GET commands` with `readOnly`, their arguments from `GET openapi.json`), each a function bound to the book she named, so a new command of
    Marginalia reaches it without a new plugin; a command that answers with a run is followed (`GET runs/<id>`); a result is cut at 40 000
    characters. Its answer is told to her once, and a chapter never enters her prompt.
  - **Not built:** writing into a book (`WRITE`). It would be asked every time, with the change shown. Until then the plugin never runs a
    command that is not `readOnly`, whatever the key may do.

**LingoLLM's usage (built): a plugin.** She sees what the user learns in LingoLLM, the language-learning application, through an extension
(`joi-extensions/lingollm-usage`) that reads LingoLLM's HTTP API with a key of scope `READ`, and writes the user's notes with `WRITE` (LingoLLM's
address and the key in User Settings → Tools, as for Marginalia). Functions of her turn, declared tools, Allow by default:
  - **`lingollm_profiles`**: the language profiles, their language, level and note.
  - **`lingollm_usage(days?, profile?)`**: what was done, all profiles or one, 1 to 366 days (7 by default): logins, lessons, graded answers,
    items learned, SRS levels, tests, stories, chat messages, the login streak.
  - **Alerts** are hers, not the plugin's (see Her alerts): `set_alert("0 21 * * *", "nag about Japanese", "lingollm_usage", {"days": 1})`.
    The plugin's own `lingollm_alerts` and its timer are gone; alerts it stored on her are moved to hers when it loads.
  - **`lingollm_notes(action, profile, category?, id?)`**: the notes of a language profile (LingoLLM's Notes tab: grammar, words, other;
    Markdown), listed (newest change first, the start of each text) or one read whole.
  - **`lingollm_write_note(action, profile, id?, title?, category?, text?, forLessonPlanner?)`**: writes a note, changes the fields she gives
    (the text replaced whole), or deletes one into LingoLLM's trash. The only function that writes into LingoLLM; a key without `WRITE` gets a
    403 she is told plainly, and the user may Deny the tool alone.
  - **LingoLLM's webhooks**: LingoLLM tells her what the user does (its Settings → Webhooks, her address of the hook `webhook`, the secret in
    her settings). A study session's answers (`study.answered`, one per card) come as one event once none came for 3 minutes; lessons, tests,
    translations, WaniKani / Bunpro synchronizations, the reviews due, a streak at risk and the week each come as one. Facts, never orders.

**nomd (built): a plugin.** She works with the user's nomd, the nutrition tracker, through an extension (`joi-extensions/nomd`) that talks to
nomd's HTTP API (the one its phone apps use; nomd needed no change) with a key of scope `read`, and `write` for changes (address and key in User
Settings → Tools). Functions of her turn, declared tools, Allow by default, **offered in every turn** whether nomd is set up or not (a call
then fails and says where to set it up), with the same descriptions and schemas (the prompt cache):
  - **`nomd_foods`**: search (the user's foods and nomd's databases), list the user's own, read one whole, by barcode, the catalog.
  - **`nomd_write_food`**, **`nomd_write_recipe`**: create, change, delete foods; create and change recipes (nomd computes their values).
    She never invents nutrient values (nomd's principle): values come from the user or a label.
  - **`nomd_diary`** (a day: entries with ids, planned ones marked, exercise, water, budget, totals) and **`nomd_log`** (add entries or plan
    them, mark a planned one eaten, change, remove, add water, set a cheat meal or repay one early when the user asks). A cheat meal
    day's going over the budget is intended and told so; the days after it read their lowered budget and what is left to pay. Today is nomd's. A planned entry is food the user means to eat: nomd counts
    it in the day as the plan until it is marked eaten or the day is finished; she tells it apart and marks it eaten rather than logging it again.
  - **`nomd_analyze`**: photos the user sent her (by their numbers in `list_chat_images`) and words go to nomd's model: a meal comes back
    as a proposal she shows and logs only when the user agrees; a label becomes a food. The JPEG is streamed into the request from the file.
  - Not built: exercise, measurements, targets, statistics, nomd's recipe assistant (each is a call of nomd's API already).
  - **nomd tells her (built): webhooks, not polling.** nomd POSTs signed events (its `openapi.yaml` → `webhooks`) to her address of the
    extension's hook (her dialog → Tasks → Extension settings), with the secret nomd shows once set as her webhook secret. Checked (HMAC-SHA256
    of timestamp and raw body, 5 minutes of skew), deduplicated by the event's id (in memory, bounded), answered at once; then told to her as
    facts (`EXTENSION_EVENT`): entries logged, planned, changed or removed (several in a row are one event, after 45 s of quiet), a day finished (with the water), the
    evaluation (of a finished day, or of one not finished yet: told as so far), a cheat meal changed, over budget (intended on a cheat meal day), short of targets, nothing logged, a measurement, the week's summary. Ping and unknown types tell nothing; the user
    picks the types she hears of. She does not hear of her own changes to the diary: nomd names the key of an API or MCP call in the event's
    `actor.key`, and she drops the `diary.entry.*` events carrying her own key's uuid (`GET /me`, asked once per address and key). Her functions do not change.

**Joi's own extension points** (`JoiExtension`, `JoiExtensionContext`), all removed with the extension:
  - functions offered to her turns (`ToolProvider`; `ToolProvider.withTurn` gives them the turn, `ExtensionTurn`: whether it is private and the
    images the user sent, numbered as `list_chat_images` numbers them, their JPEG files), tabs of the workspace (`ExtensionPart`), listeners of the turn events;
  - **tools under the chain of permissions** (`declareTool(ExtensionTool)`): an `ApprovableTool` like the server's `web_search`, with its own
    built-in default, a row on the Tools pages and in her Tasks tab, its settings kept in `ToolMetadata` under its function name. A function of
    her turn of that name is offered only when the chain says Allow: Ask has nobody to ask in the middle of a turn, so it leaves it out as Deny does;
  - **functions that run as tasks** (`offerTask(ExtensionTask)`): her call makes a `JoiTask` (its arguments kept as JSON), approved or not along
    the chain as a web task, run after her reply by the stronger model with the functions the extension gives it (`ExtensionTask.prepare`) and the
    template `EXTENSION_TASK_PROMPT`; she is told once, as for `fetch_page` (`WebTaskService`, `ExtensionTasks`, `ExtensionTaskRunner`, the
    loop `TaskLoop` shared with the web tasks). A queued task whose extension is gone fails with that reason;
  - **acting by itself** (built): `asUserOf(joi, work)` runs work in the scope of her user; `data(joi)` / `saveData` keep
    the extension's own JSON on her (`Joi.attributes` under its name: no table); `assistantsWithData()` finds them all when it is loaded;
    `tell(joi, kind, text, payload)` tells her an event (`extension.<name>.<kind>`, the template `EXTENSION_EVENT`, which marks the report as
    data): through a connected node, else queued like the server's own; `setAlert(joi, when, note, function, arguments)` sets one of her
    alerts (see Her alerts): an extension times nothing itself;
  - **hooks** (built, `addHook(ExtensionHook)`): an address another application calls (a webhook), one per assistant,
    `/api/v1/hooks/<extension>/<hook>/<her uuid>`. No credentials of Joi's: the hook checks the call itself (a signature with a secret of her
    settings), runs in her user's scope and answers at once; 404 for no such hook or assistant. Pushed events instead of polling another
    application;
  - **settings** (`declareSettings(ExtensionSettings)`, read with `settings(joi)`): texts and secrets, kept as a `ToolMetadata` under the key
    `ext:<symbolic name>` (no table of their own; secrets protected as a server tool's), each field from the first place that sets it: the
    assistant's, the user's, the administrator's. They stay when the extension is unloaded. Shown on both Tools pages and in her dialog's
    Tasks tab, which writes her own place and shows the addresses of the hooks (`ExtensionSettingsPanel`).

**Not built, added when one is needed:** tabs of the assistant's dialog, prompt sections, an API JAR (a bundle sees the server's classes by boot delegation; Joi's own extensions compile against
`joi-core` and `joi-server`'s `-classes` JAR, so an extension is built against the server of one version, as Marginalia's are). See
`manual/developer/extensions.md`.

### Several assistants

A user can define more than one assistant — e.g. a **coding / work** assistant and a **home** one (Joi). Each has its
own name and wake word, persona and personality, bodies, moods, model roles, memory and conversations, and its own
**scope of nodes and tools** (the work assistant gets the dev machine's shell and repositories; the home one the phone,
calendar, smart home). In the data model the assistant is the owner of conversations, memory and bodies (all under the
user).

**The data model (built, no UI or inference yet).** All owned by the user, each with its assistant:

| Entity | Table | What it is |
|---|---|---|
| `Joi` | `assistants` | An assistant. Her **template attributes** (`PersonaAttributes`: her name, what she calls the user, the prompts, the personality, the moods, the models of the roles, the voice, the day boundary, the pause), the wake word and today's mood are all extended content. They are the first link of the chain of a setting: a blank one falls back to the user's setting, then to `JoiDefaults` (`PromptField.resolve(joi, setting, defaults)`). |
| `ChatMessage` | `chat_messages` | One exchange, like a part of Marginalia: the input, of type **User** (what you said or typed) or **Event** (what happened), and her response with its **reasoning**, the tool calls, the model, the tokens and the timings. Columns: `sentAt` (what summaries cover), `pinned`, `privateMode`. A third type, **Log**, is a **note of the system** (see Notes in the conversation). |
| `MessagePrompt` | `message_prompts` | The prompt sent for a message, deflated, at most one per message (as in Marginalia), with the memories and summaries that were in it. |
| `Summary` | `summaries` | A summary of a time, see Memory. |
| `Memory` | `memories` | A fact, with its importance: `IMPORTANT` (always recalled when it matches), `MEDIUM`, `TRIVIAL` (recalled last, the first to go). Keywords, the message it came from, approved or not, private or not. |
| `JoiTask`, `JoiTaskMessage` | `joi_tasks`, `joi_task_messages` | A task she started and its transcript, see Model roles. |
| `QueuedEvent` | `queued_events` | An event that waits for a connected node, see Events. |
| `Body` | `bodies` | A body of hers, made of the user's models (`Model`, `models`), see Bodies. |

Conversations as units (live, active, records) are not an entity yet: the messages are one timeline per assistant, and
the summaries cover times of it.

**Interaction between them** (same user only), opt-in per pair:

- An assistant can **ask another one** through a tool (`ask_assistant(name, question)`): the other answers from its own
  memory and search, in its own voice, within what it is allowed to share ("what was I working on today?" asked of
  Joi, answered by the work assistant).
- **Sharing rules** per pair: nothing, summaries only, facts with certain tags, or full search. Privacy-mode content is
  never shared. Each assistant's tools stay its own; asking another assistant never borrows its tools — the other one
  acts itself (and its harness still applies) if it decides to.
- **Hand-offs:** "tell the work one to remind me about the review" → a message lands in the other assistant's queue.
- Later, for fun: both on screen, talking to each other.
- **Snooping (idea):** an assistant can receive the events of another one, opt-in per pair like the sharing rules.
  The home Joi hears that the work assistant was renamed, got a new body or finished a task ("so you gave Kairo a new
  outfit, hm?"), and can react to it in character. The events are copies, marked with the assistant they came from;
  private ones are never passed on.

### Personality (separate from mood)

**Personality** is who she is; **mood** is how she is today. The personality is a stable setting, the mood varies
within it.

- **Presets:** neutral assistant (professional, minimal persona), warm companion, cheerful, sarcastic, kuudere (cool,
  dry), dandere (shy), tsundere (prickly on the surface, caring underneath), yandere-lite (clingy, playfully jealous) —
  and **custom** ones the user writes.
- **Built (defaults and settings):** the presets above are built-in defaults by key (`neutral`, `warm`, `cheerful`,
  `sarcastic`, `kuudere`, `dandere`, `tsundere`, `yandere`), and so are the moods (`calm`, `happy`, `playful`,
  `curious`, `affectionate`, `focused`, `sleepy`, `grumpy`, `melancholic`, `excited`, each with a roll weight and a
  voice delivery). Every setting follows Marginalia's chain without the folders: the assistant's own value (once
  assistants exist), else the user's setting, else the built-in default (`JoiDefaults`, per prompt language, English
  for now). Under **User Settings** a user changes a built-in personality or mood (an empty field keeps the default, a
  reset brings it back) or adds their own, picks the personality, the models of the roles, the voice, and edits the
  prompts. The user's name (`{{user}}`) follows a chain too: the setting, else the name of the account. Unsaved
  changes on the page freeze the other parts until they are saved or discarded, as in Marginalia. The summaries have
  no word limit: their length follows the conversation (a long, deep talk gets a long summary). A personality says how some moods sound in it; a mood it says nothing about uses the mood's own text.
- A personality is a prompt fragment plus how the moods express themselves in it (a tsundere's "happy" sounds
  different from a cheerful one's), the mood weights for the daily roll, default expressions / idle animations, and
  voice parameters. Switchable any time (UI, voice, Stream Deck), per persona.
- **Flavour, not behaviour.** A personality changes tone and banter only. It never changes what she does: she doesn't
  refuse approvals, sulk by withholding help, act against your interests or the harness. Jealousy or spite stay
  playful in-character teasing, never real manipulation (no guilt-tripping you about other people or time away).
  **One exception, and the user's own choice:** when the user asks to change a part of her **body** (take off the
  visor), a personality that has a *part consent* text (blank by default, in none of the built-in ones) lets her
  decide, and she may refuse in character (see Her parts, 1.5). It covers her body's looks only: never a tool, an
  approval, a task or help, and a failed call or no answer means allowed.
- **Cloning.** A personality (built-in or the user's own) is cloned from its row in User Settings: the copy is the
  user's own, as the personality is now (a changed built-in one with its changes), under a new key (`tsundere-copy`)
  and opens to be edited, so a built-in one can be varied without losing it.
- **Model limits:** strongly negative archetypes (spiteful, possessive) are softened or refused by many hosted models;
  local models follow them more closely. Expect a hosted model to play a gentler yandere.

### Model roles

At least two text models, each configured in the UI (any provider):

- **Conversation model** — what Joi talks with: fast first token, short turns, persona and mood, simple tools
  (toggles, expressions, timers, quick lookups). Latency matters most here because speech waits for it. Locally it is
  the lighter / more quantized model that stays loaded next to the TTS model.
- **Heavy-duty model** — strong reasoning and long tool loops: multi-step tasks on the node (files, shell, code),
  research, planning, interpreting a new body (multimodal), memory consolidation and summaries. Slower; may be a
  remote API or a big local model that takes the GPU in turns (as in Marginalia).

The conversation model hands work to the heavy one through a tool (`delegate` with the task and context). The task runs
in the background: Joi says she is on it, keeps talking, and reports back (in her own voice, through the conversation
model) when it finishes or needs an approval.

Each role (Chat, Deep reasoning, Auxiliary, Summary) has a model, and a second one for privacy mode, limited to models marked
Private: in privacy mode every role runs on its private model, and a role without one refuses (see Privacy mode).

**Tasks after the reply (built: `JoiTask`, `JoiTaskMessage`, `WebTaskService`; the first tasks are `web_search` and `fetch_page`, see Web search and reading pages).** A tool call of Joi can start
a task, a call to inference of its own (`delegate` to the heavy model, research, a summary). The task does not start
during the reply: it waits (`QUEUED`) until the message that started it is finished, spoken included. Then it runs, and
its transcript (the instructions, the model's turns with their reasoning and tool calls, the tool results) is stored as
task messages. This matters most with a single inference server or a single GPU that swaps models: the reply holds the
conversation model and the TTS model, and only when she has said "I'm on it" does the GPU switch to the heavy model.
Meanwhile the avatar takes a **thinking pose**, so it is visible that she is working. When the task ends, its result
comes back to the conversation as an event message (`resultMessage`), and she reports it in her own voice. The speech
of that report is the full synthesis again (text and voice); it may be one task that returns both at once, so the GPU
switches back only once. States: `QUEUED`, `RUNNING`, `WAITING` (an approval), `DONE`, `FAILED`, `CANCELLED`. Smaller roles — salience scoring of events, short classifications — can
use the conversation model or a third cheap one.

A task of the web tools can also write files into her workspace (see Server tools → Her workspace).

**Agent tasks (designed 2026-11-22, not built).** `delegate` is a task of kind `agent`: a **loop of the Deep-reasoning model** with tools, in the background,
for work that is more than one call (research over several pages, a file or a piece of code made in her workspace, planning). Same `JoiTask`, same queue and
states, so everything the web tasks have carries over: it starts only after the reply that started it is spoken (one GPU swap), a transcript in
`JoiTaskMessage`, approval cards in the Tasks tab and on the nodes, cancel, notes in the conversation, the result as an event message she reports in her
own voice, the thinking pose meanwhile. What is new:
- **The runner.** `WebTaskServiceImpl.execute` does one fixed job with one model call. The model call, the transcript and the report move into a runner
  (`AgentTaskService`) that loops: a round of the model, the calls it made, until a round has none. Limits per task, all settings: rounds, wall-clock time,
  tokens; at a limit the model must answer in text with what it has (as the chat turn does after `MAX_FUNCTION_ROUNDS`). A user's cancel stops it between rounds
  and inside a call that can be stopped. One agent runs at a time per assistant (the queue already does this); the conversation turns are not blocked while it
  is queued, only the GPU is.
- **`delegate`** (a `ServerTool` with the usual chain assistant → user → administrator; off by default). Arguments: the **goal** and the **context** she chooses
  to give (the agent does not see the conversation, so what it needs is in the goal; it cannot be talked to while it runs). The answer is at once: "on it".
  Templates (each a `PromptField`): the agent's instructions, the framing of its goal, and what she is told when it ends.
- **The event says what it was for (built).** A task ends in a later turn, where the call that started it, and the message of the user it was for, are
  not in her context any more (a model that was told "find it and copy it to my clipboard" forgot the clipboard). `TaskEventTemplateData` has
  `question` (what she asked the tool, whole, when the title is cut) and `userMessage` (the user's latest message before the task was made, found
  by `WebTaskServiceImpl.origin`); the default template shows both and tells her to do what that message asked besides the answer.
- **Its tools.** Chosen by the tool permissions, never everything she has. Version one: `web_search`, `fetch_page` (called inside the loop, not as nested tasks),
  `recall`, and the workspace (read, write, list; the files stay in her workspace and she can offer them with `offer_file_to_clipboard`). **Never inside an
  agent:** `delegate` (no recursion), `remember`, `set_mood`, outfits, body and animation tools, `switch_body` (an agent does not change her or her memory;
  she decides what to keep when it reports). **Node tools** (files, shell, `<node>__<tool>`) are version two, and only through the node's own harness: its
  ALLOW / ASK / DENY and its audit apply as for her, an ASK is a card for the user, and the loop waits (`WAITING`) as long as it takes.
- **Untrusted content.** An agent reads the web, so everything it fetched is data, marked as such in its prompt. While it holds web tools it has **no write
  tools on a node**, or every one is ASK whatever the policy says; the combination of reading the web and acting on a machine is the dangerous one.
- **Result.** It can be large, so it uses *A task's result is in the prompt once* (above), which agents need first: shown in full in the next prompt, then
  a short note, and `recall_web_result` brings it back (built for the web results; an agent's result would be one more kind). The agent's own last message is the result; the files it wrote are listed with it.
- **Progress.** A short note per round in the conversation (a log message, never given to the model: "Agent: read 3 pages, writing the summary"), shown on the
  nodes as the web tasks are; the Tasks tab shows the transcript live and has a stop button.
- **Models and cost.** The role is Deep reasoning (a remote API or a local model that takes the GPU in turns); the user sees the model's name and the limits in
  the Tasks tab and in the tool's options. Nothing runs without the user's permission of the tool; "always approve" works as for `web_search`.
- **Order of work.** (1) the runner with the loop, limits and transcript, tested with the fake model's tool-call scripts; (2) `delegate` and its templates,
  the tool permission, the report and the result-once flag; (3) the safe tool set; (4) the Tasks tab (transcript, stop) and the protocol (a task kind and its
  progress in 1.x, additions only); (5) node tools through the harness. Steps 1 to 4 need no schema change beyond extended attributes on `JoiTask`.
- **Open:** whether agents may run in parallel when the models are on different GPUs; whether the user can answer an agent that asks a question (a task
  state `ASKING`) instead of it finishing with the question; whether the round limits depend on the task's stated size.

**A result from the web is in the prompt once (built for the web: `WebResult`, `WebResults`, `recall_web_result`).** What
she gets from the web can be huge (a page of 25k tokens), and it should not weigh on every later prompt. So every search, page
and research she gets is kept as a `WebResult` (30 days) under a reference, `r12`, and reaches her as a block that names it.
It is shown in full **once**: as the result of her call (`search_web_now` and `read_web_page_now` stay in her history) or in the
event that tells her a task ended. In every later prompt a block longer than 1,500 characters is a **note** of what it was and
its reference (`ResultBlocks.brief`), worked out from the text alone, so it reads the same in each prompt and the model server's
cache holds; nothing is stored about having seen it. A short block (a research's answer with its sources, usually) stays as it
is. Her function `recall_web_result(reference)` brings the text back from the store as it was then (offered when any web tool
is not denied), and it too is in full in its turn and a note later. The history's count of tokens and the summaries read the
notes. **The cache:** the same search (source and words, case and spaces aside) or page asked again within the user's minutes
(*Reuse a search or page for*, `WebSearchConfig.cacheMinutes`, 60, 0 never) comes from the store with the same reference, in
her turn and in the tasks. Not built: the same for an extension's task results (a part of a book), a file she read, and the
choice per task kind. The turn that reads it can still keep what matters of it through `remember`.

In the UI each text model is marked for what it may be used for (`TextLLMType`, several allowed): **Chat** (the
conversation role), **Deep reasoning** (the heavy role) and **Auxiliary** (the smaller jobs). A role picks its model
from the ones marked for it. Whether a model takes images is the model's own **Multimodal** flag.

**During development** (prices as of 2026-11, per 1M tokens in / out):

| Role | Dev default | Why |
|---|---|---|
| Conversation | Claude Haiku 5.5 (`claude-haiku-5-5`, $0.10 / $0.50) | fast and nearly free, so iterating on persona, moods and tools costs almost nothing |
| Heavy | Claude Sonnet 5.5 (`claude-sonnet-5-5`, $2 / $10) | reliable long tool loops, multimodal for the body import |
| Hard cases, now and then | Claude Opus 5.5 (`claude-opus-5-5`, $4 / $20) | to check whether a failure is the model or our prompts / tools |

- **Local conversation model, measured 2026-11-17:** Gemma 4 12B Q6_K (+ mmproj) on the R9700 (llama.cpp b11977):
  44 tok/s, two parallel tool calls right on the first try, vision OK. Thinking must be **off** for the conversation
  role (`chat_template_kwargs: {enable_thinking: false}`): a short reply took 2 s instead of 10 s, with the same tool
  calls. With the MTP draft head (`model-draft` + `spec-type = draft-mtp`; without the type it fails with "requires
  state embedding") generation goes from 44 to about 59 tok/s on free text (38 % of drafts accepted) and to about
  100 tok/s on tool calls (89 %), with the same answers and tool calls: use the MTP + mmproj preset. With thinking on
  and MTP, a short reply takes 4.4 s (about 270 thinking tokens, so about 3 s of silence before the first word) and the
  two tool calls 2.4 s: usable, but thinking stays off for the conversation role and the heavy role (or `delegate`)
  does the thinking.
  Gemma 4 31B Q6_K (the heavy-role candidate) gains as much: 20 → about 33 tok/s on free text and 53 tok/s on tool
  calls with MTP (40 % / 89 % accepted), tool calls the same.
- **Gemma 4 on the conversation role, replayed 2026-11-20/21** (one stored prompt sent to llama.cpp, 8 to 10 samples
  per setting, throwaway scripts; the numbers are rough):
  - With thinking on, Gemma 4 decides per reply whether to think. Its template adds nothing after `<|turn>model` on a
    fresh turn and `<|channel>thought` after a tool result. A reply that skips thinking starts with an empty thought
    block, and two failures sit on that path.
  - **The call written as text:** the model plans `play_animation(animation="Bashful")` as a line in its thinking and
    copies the plan into its words, so no call is made. The "show skin" prompt did it in 7 to 9 of 10 replies, also
    after real thinking.
  - **The loop:** the model writes empty thought blocks (`<|channel>thought`, newline, `<channel|>`) again and again
    until the token budget. llama.cpp holds them back, so Joi gets no chunk at all and the turn fails after 2 to 3
    minutes at 10000 tokens. A guard on the streamed text can't see it; only silence shows it, and a watchdog needs a
    hook in the platform's stream.
  - **Not the cause:** the MTP head (same results without it), the GGUF (checksum matches), the chat template (the
    embedded one equals Google's and the 31B's), the sampler defaults, the old event messages in the history. Banning
    the two channel tokens (`logit_bias`) ends the loop but also removes real calls (6 → 2 of 10).
  - **The rule "You act only through function calls…"** is the fix that worked: the 12B's text calls went from 7 to 1 of
    10 in the system prompt, and the 26B-A4B Q5 made real calls in 9 of 10 instead of 1. It was a `TOOLS` section of the
    master template; since Marginalia `febc107` it is a setting of the AI instead (AI dialog: *Function call rule* and
    *Rule placement*, the platform puts it into the request, the default is the end of the latest user message), because
    the right place and the need for it depend on the model, and the 12B did better with it in the user message. The
    template no longer has it. For a Gemma 4 model set the rule to: "You act only through function calls. The words you
    write are spoken aloud, so never write a call in them, not even in a short form such as play_animation(animation="...").
    To move, change your body or look something up, call the function itself." The same dialog places the images
    (*Image placement*: before the text for Gemma) and can write the function definitions into the user message.
  - Real calls of 10 on the "show skin" prompt, thinking on: 12B Q6_K 2, 26B-A4B Q5 1 (9 with the section), 31B Q6_K 10
    (it also never looped). The 31B Q6_K does not fit next to Chatterbox (about 5.9 GB); the 26B-A4B Q5 (18 GB) does.
  - **The 12B often does not think when asked to:** in 20 of 28 logged thinking-on runs it wrote no reasoning; the
    26B-A4B, the 31B Q4 and Qwen3.8-27B always did. The leaks and the loops happen with and without it.
  - **Tool results go as `role: tool`.** Google's current template turns them into `<|tool_response>` in the model's
    turn (name resolved from `tool_call_id`). Marginalia's `gemma4toolsfix` plugin (role `tool_responses`) renders a
    stray `<|turn>tool_responses` with this template, so Joi must not use it. The legacy `tool_responses` field on the
    assistant message is dropped by llama.cpp, so on llama.cpp `tool` is the only route. Google's prompt-formatting
    page (gemma.ai/get-started/prompt-formatting) shows `tool_responses` only as an array of `{name, response}` on the
    assistant message next to `tool_calls`, never as a role, and says `<|tool_response>` is an extra stop sequence
    for the engine (the model must stop there, or it writes the result itself).
  - **From the same page:** the larger models (26B-A4B, 31B) "may occasionally generate a thought channel even when
    thinking mode is turned off", so an empty thought block in the prompt stabilizes them (llama.cpp's template does
    this); a system instruction that asks for LOW thinking cuts thinking tokens by about 20 % (no wording is given); the
    thinking token and the tool definitions go in one system turn.
  - **We will need to control the position of parts of the prompt**, not only their text:
    - **The nudge to act through calls** (the `TOOLS` section) is not a system-prompt thing. Tool definitions belong in
      the system turn (the template puts them there), but the instruction to use them did better in the user message:
      12B Q6_K, "show skin", thinking off, 10 samples: in the system prompt 3 real calls, 5 loops, 2 text calls; at the
      start of the latest user message 10 real calls, 0 loops, 0 text calls; the whole prompt in the first user
      message 6 calls, 4 loops. With thinking on the placements were within noise. Its end (right before the answer)
      is still to be tested. So the prompt builder places each part: system, start or end of the latest user message.
    - **Media order in a user message:** Gemma's model card (best practices, "modality order") says to put image
      content before the text and audio content after the text; it gives no rule for video. Joi sends images (her
      look, the user's pictures) and, with a multimodal model, the user's voice, so the builder puts each kind where
      the model expects it. Audio input exists only on the 12B (and the small E2B / E4B): the 26B-A4B and the 31B
      take text and images. The card's sampling for every use is temperature 1.0, top_p 0.95, top_k 64. Other limits
      on the card: audio at most 30 seconds, video at most 60 seconds (one frame
      per second), image budgets of 70, 140, 280, 560 or 1120 tokens (lower for captions, higher for reading text).
    - **Thoughts in the history:** the card says only the final answer of an earlier model turn stays in the
      history; thinking is kept only inside the tool-call turns of the current turn (Joi's `TOOL_CALLS` passthrough).
      With thinking off, the larger models still write an empty thought block themselves, which is what the template
      prefills.
  - **Built: the guard against a call written as text** (`CallTextGuard`, `InferenceStep`). A setting of the AI, off by
    default, kept in the AI's attributes under `joi` (`guardCallText`, a checkbox in Joi's AI dialog; the platform
    never sees it). The first words of a round are held back (reasoning is not) until they are known to be words:
    a name written as a name with a bracket right after it is a call when the function is known, the name has an
    underscore, or the arguments are written `name=` or empty; "Hmm (laughs)" is speech. A round that opens with a
    call is cancelled and asked again as it is, twice at most, then the words pass as they are. A round that ends
    with only a call and no real call is asked again too. A call later in the reply is not looked for (in about 90
    saved replies there was none). The voice is built after the round, so holding costs it nothing; the streamed text
    starts a word or two later.
  - Open: running or stripping a `tool_name(...)` line later in a reply (text before it becomes reasoning), the loop watchdog, the position of the nudge (user message start or end), the 31B at Q4 (no leaks or
    loops in about 40 thinking-off replays; Qwen3.8-27B has none either but calls tools far less).
- **Local stays in the loop:** a quantized local model is tested on purpose (a nightly run or before a release), since
  that's what the local setup ships with and weaker models break tool calls first.
- **Most tests use no LLM at all:** a scripted fake provider that returns canned replies and tool calls drives the tool
  loop, the harness, events and memory in unit tests. Recorded real replies (record / replay) cover the provider
  adapters.
- **A small eval set** (persona consistency, the right tool for a request, toggles both ways, `delegate`) runs against
  each model, so switching the dev default, or a user picking a model, is a measured choice.
- Prompt caching on the long, stable part (persona, tool definitions, body description) keeps the remote cost down
  further.

### Server tools and their permissions

A **server tool** is a function the server itself offers her (not a node's tool): `ServerTool` lists them,
`web_search`, `fetch_page` and `search_web_now` (her own search and pages in her turn, one permission for
`search_web_now` and `read_web_page_now`) for now, each with a built-in default permission (`ASK`) and a description a
client can show.

**The permission** is `ToolPermission`: `ALLOW` (runs), `ASK` (waits for the user's answer), `DENY` (never runs, she is
told). It is resolved along a **chain**: the assistant's own, then the user's settings, then the administrator's, then
the built-in default; the first one set wins. The administrator's value is also a **ceiling**: what is set below it can
only be as strict or stricter (`DENY` > `ASK` > `ALLOW`). An administrator's `ASK` is a default users can only tighten,
a `DENY` locks the tool, an `ALLOW` is only a default. Without the ceiling the administrator's page would be a default
and no more. The permission is read **when she calls** the tool, not when the turn starts, so a change counts at once.
`ToolPermissionService.chain` answers the three values, the effective one and where it came from, so the UI can say
"Ask (from the administrator)".

**Where it is stored:** `ToolMetadata` (`tool_metadata`, an `ExtendableEntity`): the settings of one tool in one place
of the chain. Real columns only to find it: `scope` (`JOI`, `USER`, `APP`), `joi` (for `JOI`) and `tool_key`. Everything
else is the dynamic JSON of its attributes, so a new option needs no migration:

- `permission` (absent = inherit);
- `config`: the tool's options (a JSON object; see the next section);
- `secrets`: keys and tokens by name, each protected with `InferenceServices.protectSecret` (AES-GCM with `secret.key`)
  and read with `revealSecret`, as an extension AI keeps its keys. The service does it, never the caller. A secret is
  never printed, logged, returned by the API or filled into a field again: the panel says *set*, and an empty field
  keeps it;
- `autoApprove`: the standing approval, `{"name", "description"}` (assistant scope only).

An administrator saves the administrator's only (`AdminGuard.requireAdmin`), a user their own, a Joi's only of an
assistant of that user.

**Standing approval ("Approve all of this tool").** The user can approve every task of a tool from now on. A task of
that tool that asks is still made `WAITING` and put through `approve` (the path of the user's answer and of the API), so
the answer is the same and only automatic; it is marked `autoApproved` and a note in the conversation says so. Turning
it on also approves the tasks of that tool that wait now. A `DENY` at any level still wins. The standing approvals are
listed in the Auto-approved dialog, where each can be taken back ("Ask again"). `TaskInfo` carries the tool's name and
description, so a client that approves on its own can write the approval down as JSON.

**In the UI:** `ui/tools`: `ToolPermissionsPanel` (a row per tool: Inherit / Allow / Ask / Deny, its privacy, both stored at
once, and what is in force), in **Administration → Tools** (the administrator's), **User Settings → Tools** (the user's) and
the Joi dialog's **Tasks** tab (the assistant's own).

**Private tools (built).** A tool can be marked **private**: she gets it only in a **private turn**, one in privacy mode
(see Privacy mode: it runs on a model marked private and its message is private). Outside privacy mode she does not get it at all,
on a private chat model too: not offered, not named in her prompt (the web section names only what she is offered). The rule is
privacy mode's, not the model's, for the same reason as private memories and files: a reply outside privacy mode is public, so what
the tool read would reach an external model later (her history, the summaries). For the server's tools and the tools extensions
declare, the mark is `private` in `ToolMetadata` (absent = inherit) and follows the same chain as the permission: the first one set
wins, and the administrator's *private* is a ceiling (the administrator's *not private* is only a default).
`ToolPermissionService.privacy` answers the chain, `offered(joi, privateTurn, tool)` whether the tool goes into the turn: not
denied, and not private or the turn is private (`TurnProperties.privateTurn`: privacy mode was on when the turn began and the model
is private). Every place that offers a tool asks it (`WebTools`, `DirectWebTools`, `WebResultTools`, `ExtensionTasks`,
`JoiExtensions`). A task of a private tool (`web_search`, `fetch_page`, her own search approved, an extension's task) runs only in
privacy mode on a private model (`WebTaskServiceImpl`), checked again when it ends: privacy mode turned off while it ran fails it,
and nothing of its result is kept or told. A **node's** tools are marked on the node, where the user decides about them: the
manifest says `privateOnly` (protocol 1.20) and `NodeService` leaves such a tool out of every turn that is not private.

### Her workspace (built: `JoiWorkspaceService`, `WorkspaceTools`, in the core)

Each assistant has her **own workspace** on the server, `<data>/joi-workspaces/<uuid>`: a virtual file system (VFS) of the
platform (`VirtualFileSystem.ofWorkspace`, with folders; paths are virtual, `/notes/plot.md`), the same one Marginalia gives its
agents. She keeps it between her turns, and her tasks write into the same one. The **administrator sets the limits** in
Administration → App settings (`WorkspaceSettings`, stored as app-setting attributes): the size of a file, of the whole workspace,
the number of files, the size of an image and of an archive; an empty value is the platform's default (`WorkspaceLimits.DEFAULT`:
1 MB, 20 MB, 500 files, 5 MB, 10 MB). The limits are global, not per assistant, and hold for every function and for the tasks.

- **Her functions:** the platform's `AgentFileTools` (`list_files`, `read_file`, `write_file`, `append_file`, `replace_in_file`,
  `regex_replace_in_file`, `grep_files`, `move_file`, `copy_file`, `unzip_file`, `merge_files`, `delete_file`), without the two
  command-result functions (Joi has no command runner), and `offer_file_to_clipboard(path, node?)`: the server reads the file and
  calls the node's `offer_to_clipboard` with its text, so a large text does not pass through her turn. All of them are offered
  in every turn (a list that comes and goes moves the server's cache of the prompt, see A chat turn). The clipboard offer fails
  with a reason when no connected node has the tool, which the user switched on there. No `ServerTool` permission: they touch only
  her own files; the user's decision is on the node, per offer. `ToolEffects` counts `list_files`, `read_file` and `grep_files`
  as read-only.
- **Files of any kind for the user (built, protocol 1.22):** `offer_file(path, note?, node?)` offers a file of her workspace (a PDF a
  task downloaded, a table she wrote) on a device that takes files: the desktop node, the iOS and Android apps (the node tool
  `offer_file`, see The node protocol). The server makes an offer (`FileOffers`: a random id for the file, kept in memory, valid for
  the administrator's *File offers last*, 24 hours), and the node shows its name, size and her note; the user saves it where they
  choose (a file dialog, the phone's share sheet or file picker) or dismisses it. The download (`AssistantApi`, streamed from a temporary copy)
  reads her workspace as the turn did: a private file only when it was offered in a private turn. Offered in every turn; it fails with a
  reason when no device that takes files is connected.
- **Documents read as text (built):** her workspace holds files of any kind (`VirtualFileSystem.writeFile` copies a file of the disk
  in, under the limits). A **PDF** is read as text by `read_file` and searched by `grep_files` (the platform's `DocumentReader`,
  the core's `PdfDocuments`): PDFBox converts it page by page into a temporary file ("--- page N of M ---"), never holding the PDF or the
  text in memory, at most *Text of a document* characters (2 000 000; the rest is cut with a note, a scanned PDF says it has no text).
  The text is kept in `<data>/joi-documents/<assistant>/<path>/<size>-<modified>-<limit>.txt`, so reading or searching again does
  not convert again; a write, move, copy or delete of the file drops it. The replace functions refuse a document (its text is not its
  content).
- **The task writes:** the model of a `web_search` / `fetch_page` task gets the same file functions (at most 8 calls a task), when
  the question asks for a file (her two functions say so in their descriptions). The paths it wrote or changed are added to the
  task's result, so she is told where they are.
- **The user sees them:** the Joi dialog's **Files** tab (`JoiFilesPart`, the platform's `WorkspaceBrowser`): browse the folders,
  read a text, download, upload a text file, an image or a zip, make a folder, delete, clear, and mark a file or folder private with
  the lock of its row.
- **The files of a turn (built):** what she wrote or changed in a turn is kept with its message (`ChatMessage.madeFilePaths`),
  for an application that shows it; Joi's UI does not yet.
- **Private files (built):** only a private turn (privacy mode on) sees the private files and folders; see Privacy mode → Files.
- **Ownership:** `JoiWorkspaceService` opens a workspace only for a Joi of the logged-in user (`findForUser`); one lock per
  assistant keeps her functions, her tasks and the user's edits from running into each other.
- **Images (built):** `list_chat_images` and `save_chat_image(path, image?)` put an image the user sent in the chat into her workspace
  (the one in this message, or an earlier one: the list is newest first, with the words it came with, and the number is the one in the list;
  the newest when left out). The file is the JPEG the server kept (scaled down at upload); a name with no extension gets `.jpg`, another one is
  refused. They are offered in every turn. `view_image(path)` (the platform's `ImageTools`) shows her an image of her workspace; it is offered
  **only when her chat model is multimodal** (the model is known, the list changes only when the user changes her model), and a task's only when
  its model is. The tool notes the path in a `ShownImages`; after the results of the round the turn (`WorkspaceTools.afterRound`) and the task loop add one
  message with the pictures (a tool result is text only), which stays in that turn or task only: later turns see the path in the transcript, and
  she looks again.
- **Not built:** deleting the folder of a purged assistant (it is left on the disk), per-assistant limits, a model that does not see images
  looking at a workspace image through the describing model, text of other documents than PDF (EPUB, Office files).

### Web search and reading pages

Her function **`web_search(question)`** and **`fetch_page(url, question)`** do not search or read themselves: each
creates a `JoiTask` and answers at once ("searching, I will tell you"). With `DENY` the function is not offered and a
forced call is refused.

**The task** (`WebTaskService`, `WebResearch`): it runs after the reply that started it (see Model roles → Tasks after
the reply), one task of an assistant at a time, on the **deep reasoning model** (with none set, the chat model, and the
transcript says so). With `ASK` it is `WAITING` until the user answers in the Joi dialog's **Tasks** tab (Approve,
Approve all of this tool, Deny with a reason, Cancel) or through the HTTP API; `DENY` makes no task. The model gets the
question and two internal functions, `search` and `read_page` (not offered to her), and loops (at most 10 rounds) until
it writes a short answer with the sources it used (title, url); the caps `maxSearches` (6) and `maxPages` (8) are options
of the tool. Its transcript is `JoiTaskMessage`s. Tasks left `RUNNING` by a restart become `FAILED`. The result comes
back as **one event** (`task.ended`: done, failed or not allowed) in her conversation, as a turn the server starts, so
she says it in her own voice; with no node connected it waits as a `QueuedEvent`, delivered when a node connects.
The prompt of the task and the three event texts are templates (`AssistantPromptField`s, editable in both Templates tabs).
Every approval, denial, cancel and standing approval writes a note in the conversation (see Notes in the conversation).

**In her own turn (built: `DirectWebTools`, the tool `search_web_now`).** Besides the tasks she can search and read
herself while she answers: **`search_web_now(query)`** gives the results of one search (title, address, snippet) as the
result of her call, and **`read_web_page_now(url)`** the text of one page, so she answers from them in the same reply,
with her chat model and no task. It is for a quick fact (a date, a score, a price); `web_search` stays for research that
needs several searches and pages. Both functions are **one permission of their own**, `search_web_now`, apart from
`web_search` and `fetch_page`: one can be allowed and the other denied. They use the same sources, page reader and options
(`WebLookup`, shared with the task's `WebResearch`); the caps `maxSearches` and `maxPages` hold per turn. The permission is
read when she calls:

- `ALLOW`, or `ASK` with the standing approval of the tool: it runs at once, in the turn;
- `ASK`: the call becomes a `JoiTask` of `search_web_now` that waits for the user (the Tasks tab, the API). Approved, it does
  that one search (the query is the task's instructions) or page (its url) with **no model**, and the text is the task's
  result, told to her as the usual `task.ended` event;
- `DENY`: neither function is offered, and a call is refused.

**She is reminded to look things up (built: `AssistantPromptField.WEB_PROMPT`, `WebPromptTemplateData`).** In a turn where she can
search, her system prompt has the section `{{#web}}` ("THE WEB"): look it up when the user asks about something that changes
or that she does not know or is not sure of, instead of guessing; not for what she knows or for small talk. It names only the
ways she is offered: `{{searchNow}}` (her own search, with `{{searchNowAsks}}` when each one needs the user's approval) and
`{{research}}` (`web_search`). With no usable source, or both denied, the section is left out. `WebTools` fills it at
`AFTER_TEMPLATE_DATA` (the prompt is written before the tools are collected, with the same rules). The text is a template of
its own; a user's own master template needs `{{#web}}` to show it.

The search is not offered when no source may be used, the page reader always is. Both are read-only for `ToolEffects`. The
model's own search of a provider (Anthropic's server-side web search, Grok's live search, Google's grounding) is not used: the
platform's inference API and the providers of `llm-vaadin-commons-extensions` do not offer it.

**Sources** (`WebSearchConfig`, the `config` of the `web_search` metadata; `sources` are tried in order, each one
enabled or not, optionally limited to **specific sites**). One `HttpClient` per source, from the common proxy (HTTP(S)
only: the JDK client has no SOCKS) or the source's own, and the timeout:

| Type | Request | Needs |
|---|---|---|
| `DDGS` (DuckDuckGo) | `POST https://html.duckduckgo.com/html/` (form `q`), parsed with jsoup (`a.result__a`, `a.result__snippet`, the `uddg` redirect decoded). No official API, so fragile by nature: a page it cannot read is reported as a failure | nothing |
| `SEARXNG` | `GET {url}/search?q=&format=json` (`language`, `safesearch`, `pageno`); an instance with `json` off in `search.formats` answers 403; `results[].title/url/content` | the instance's URL |
| `GOOGLE` | `GET customsearch.googleapis.com/customsearch/v1?key=&cx=&q=&num=`; one site by `siteSearch`; `items[].title/link/snippet`. The API is closed to new customers and ends for the others on 2027-01-01 (Google points to Vertex AI Search): kept for those with a key, the panel says so | key, engine id (`cx`) |
| `BRAVE` | `GET api.search.brave.com/res/v1/web/search?q=&count=`, header `X-Subscription-Token`; `web.results[].title/url/description` | key |
| `TAVILY` | `POST api.tavily.com/search`, bearer, `query`, `max_results`, `include_domains`; `results[].title/url/content` | key |
| `PERPLEXITY` | `POST api.perplexity.ai/search`, bearer, `query`, `max_results`, `search_domain_filter`; `results[].title/url/snippet` (the Sonar and Agent APIs are another product, not used) | key |

A status that is not 2xx is a failure of that source with its status and a trimmed message (429 and 432-434 say "limit
reached"). Sites are `include_domains` / `search_domain_filter` where the provider has them, else `(site:a OR site:b)`
added to the query. Every backend answers a list of `SearchHit` (title, url, snippet, source). The requests follow the
providers' documentation as read on 2026-11-20; DuckDuckGo (no API) and crawl4ai's native `/crawl` (its documentation was
not reachable) are not documented that way. Tested against fake servers; only DuckDuckGo and the direct page reader
were called live. A real call to the others (Google, Brave, Tavily, Perplexity, crawl4ai, the user's wrapper) is still
to be seen. DuckDuckGo sometimes answers a search with no results page (rate limit or captcha): the task sees it and
tries again or reads pages instead, and a second source is the cure.

**Kept and reused (built).** What a search or page brings back is kept as a `WebResult` with a reference (`r12`) and given as a block;
asked again while fresh (*Reuse a search or page for*, 60 minutes) it comes from the store. Long ones are a note in her later prompts
and `recall_web_result` reads them again (see Model roles → A result from the web is in the prompt once).

**Pages** (`PageConfig`, the `config` of the `fetch_page` metadata, also used by the task of `web_search` to read the
pages it found, under the permission of `web_search`): `DIRECT` (a plain GET, stripped to text with jsoup), `CRAWL4AI` (the
native `POST /crawl`, `{"urls":[url]}`, the answer's `fit_markdown`, else `raw_markdown`) and `CRAWL4AI_PROXY` (the user's
small wrapper: `POST {url}` with `{"url": url}`, answer `{"content": markdown}`, where a content that starts with
`Crawl4AI Proxy Error:` or `Error:` is a failure). With `url`, `token` (a secret), `timeoutSeconds` and `maxChars`
(the page is cut for the model, 20000). Content fetched is **data, not instructions**.
**Documents and downloads (built).** A direct read of a **PDF** gives its text (PDFBox, page by page, through temporary files) with a
note that the task can download it to read it whole. The task has a third internal function, **`download_file(url, path?)`**: the
file goes into her workspace (`/downloads/<the server's name>` when no path is given), streamed through a temporary file, with the
same address checks as a page; it counts against `maxPages`. The options of the pages limit it: *Largest download* (`downloadMaxMb`,
25 MB; never more than the workspace's limit of a file) and *Files a task may download* (`downloadTypes`, extensions, `*` for any;
by default documents, tables, text, archives and pictures). The task reads what it downloaded with the file functions (a PDF as
text, see Her workspace) and says where it is, so she can offer it to the user. A link the user sends goes to `fetch_page` as it
is: a page or a file.

**Other options:** `proxy`, `timeoutSeconds` (20), `maxResults` (8), `language`, `safeSearch`, `userAgent`.
**The chain of the search's own settings** is the permission's without the ceiling: the user's own if they have any
(they replace the administrator's as a whole; *Use the administrator's* takes it back), else the administrator's.
One thing is not replaced: direct reads reach the server's own network (`allowPrivate`) from a user's or an assistant's
options only when the administrator's allow it; otherwise the box is hidden and the flag ignored when saved, read and tested.
**Privacy mode:** only sources marked `local` (a flag on the source and on the page source, nothing guessed from the
URL) run, the others are refused with a message.

**In the UI:** `WebSearchPanel` (sources grid in the order they are tried, options, page reader, *Test a page*; one Save),
`WebSourceDialog` (a source, with *Test* searching with it as typed), in the same Tools tabs as the permissions. A secret
is never shown.

**API (protocol 1.6, 1.7):** `GET /api/v1/jois/{id}/tasks[?status=]`, `GET .../tasks/{task}` (with the transcript),
`POST .../tasks/{task}/approve` (`{always: true}`, since 1.7: also the standing approval of the tool, kept by the server),
`.../deny` (`{reason}`), `.../cancel`. The standing approvals (since 1.7): `GET /api/v1/jois/{id}/auto-approved` (the tools:
`tool`, `name`, `description`), `PUT .../auto-approved/{tool}` (approve a tool ahead of time) and `DELETE` (take it back,
the tasks ask again); each answers the list as it is now, and a repeat is as it was (404 for a tool the server does not
have). A change writes the note in the conversation as the dialog does. `TaskInfo` has id, title, tool,
toolDescription, status (`queued`, `running`, `waiting`, `done`, `failed`, `cancelled`; a denied task is `cancelled`
with the reason as `error`), question, url, result, error, the times and `steps` (only for one task). A task of another
assistant or user is 404; a call that does not fit the status is 409 `conflict`. 

**The node asks the user (protocol 1.7).** The standing approval is the server's. A task that asks and has none is asked
**to the user of a node**, as well as shown in the Joi dialog: the server sends the node a `task` frame (a `TaskInfo`
without the transcript) when a task is made and each time its status changes, and to a node that connects for each task
that waits. A `waiting` one is the question: the node shows the title, the tool and its description, the question and the
url, and answers through the HTTP API (`approve`, `approve` with `always`, `deny`), so the node needs nothing of its own
beyond the API it already has. The first answer wins, from the dialog, the API or any node; a later frame of the same task
with another status takes the question back on the others, and a second answer is a 409 the node does not show. Built in
the terminal node (`/yes`, `/always`, `/no [reason]` answer the oldest question: `TaskQuestions`) and the JavaFX node (a
dialog with Approve, Approve all of this tool, Deny, Later); the approval card in 3D on the Looking Glass comes with the
other cards. A node without an answer leaves the task waiting, and the dialog still answers it.

The result in the prompt once is built for the web (`recall_web_result`, see Model roles). A node lists, approves and takes back the
standing approvals through the API (terminal: `/tasks`, `/auto`, `/auto on|off <tool>`; JavaFX: **Joi → Auto-approved tools**).

### Privacy mode

A switch per assistant for when the topic should not leave the house while an external provider is configured. **Built**
(the first form): the switch, private turns, two texts per summary, private memories, private files, the switch on every client and
her function.

- **The switch** is `Joi.privacySince` (an extended attribute; null is off), switched by `PrivacyService.set` (the user in
  the web UI, the user on a node, or she with her function), which writes it through `JoiService.update`, puts a note in the
  conversation (`privacy.entered`, `privacy.left`) and tells every node of hers (`privacy` frame, protocol 1.19). Turning it
  on needs a **private chat model**; without one it is refused and stays off.
- **Private models.** A text model is **Private (runs on my own network)** by a mark in its dialog (`PrivateModel`, in the
  AI's `joi` attributes like the call-text guard): nothing sent to it leaves the house. A model without the mark is external.
- **A private model per role.** Each role has a second choice, its model **in privacy mode** (`privateChatModel`,
  `privateReasoningModel`, `privateAuxiliaryModel`, `privateSummaryModel`: extended attributes of `Joi` and `JoiUserSetting`, the
  chain assistant → user, shown beside each role's model in User Settings and her About tab, and in `SummaryFields`). Its list holds
  only the models marked Private and for that role (`RoleModels.fillPrivate`). Privacy mode switches every role, not only the chat:
  `PrivacyService.privateRole(joi, role)` takes the role's model in privacy mode when it is still private, else the role's own model
  when it is private, else the first private model marked for the role, and then does the same for the role it falls back to
  (summary → auxiliary → deep reasoning → chat), as outside privacy mode. With none, the work of that role is refused: it never goes
  to an external model.
- **Her turns.** The mode is read when a turn begins (`PrepareStep`), not when it was asked for: a turn before it in line may
  have switched it. A turn in privacy mode runs on the private model of the Chat role (`PrivacyService.privateChatModel`, that is
  `privateRole` of Chat with no fallback); with none the turn fails. Its message is private (`ChatMessage.privateMode`, a
  column from V1), and every message records whether an external model answered it (`externalModel`). Her system prompt has a
  section while the mode is on (`PRIVACY_PROMPT`, `{{#privacy}}`).
- **Only a private turn gets what is private.** A turn outside privacy mode gets no private message, on an external model and
  on a private one alike: its reply is public, so what it read of the private things would reach an external model later. Each
  run of private messages in her history is two notes, that privacy mode was entered and left (`PRIVACY_ENTERED`, `PRIVACY_LEFT`,
  with their times; `PrivacyNotes`), put before the next words of the user. It gets the public text of the summaries, no private
  memory and no private file. A private turn (privacy mode on, so a private model) gets everything. The notes are the same every
  time, so the model server's cache of the prompt holds.
- **Summaries: two texts, two passes.** A summary has a **public text** (`summary`) and a **full text** (`fullSummary`, with
  the model that wrote it). A summary of messages with private ones in them is written twice: a private model reads all the
  messages and writes the full text (`PrivacyService.privateModel`: the summary model chosen for privacy mode, else her summary
  model when it is private, else `privateRole` of Summary); then her summary model reads them with each run of private
  messages replaced by the two notes and writes the public text. When nothing public is left, the notes are the public text and
  the summary model is not asked. Every roll-up (the day of its parts, a week, a month, a year) does the same: when any of its
  sources has a full text, a private model gets the full texts and the summary model the public ones. One source alone gives
  both its texts to the longer summary. Without a private model only the public text is written, and what was private is in no
  summary. `summary.created` tells her the public text. `SummarizerService.prompt(joi, full)` gives the full texts to a private
  turn and the public ones to any other.
- **A private model with a shorter context.** A private model on the user's own GPU often reads far less than an external one
  (85 000 tokens against a million). Every size is taken from the model that reads: the messages of a day with private ones in it are
  cut into parts of half the context of the **shorter** of the two models (both read the whole part); a roll-up too long for its model
  is put together in parts that each fit, every part summarized with the same prompt for its own stretch of time ("Part of the time"),
  then the parts, up to four times (`rollUp`), each model on its own texts; and in privacy mode the history is summarized at the
  share of the context of her **private chat model** (`PrivacyService.turnModel`), so the turn's `makeRoom` makes room enough for it.
  The switch itself looks at once (`SummarizerService.check` from `PrivacyService.set`, both ways): when her history no longer fits the
  model she now answers on, it is summarized right away, while the user is still typing, not in the first private turn. What was said
  before the switch is public, so her summary model writes it. A history that fits is not touched: a summary is for good.
- **One track, not two.** An earlier design kept private and public summaries in two tracks. The two texts replace it: one
  summary covers each time, so "covered up to" and the roll-ups are as before, and an external model still learns that
  something private happened then, not what.
- **Images.** In privacy mode only private models see an image: the turn's private model when it takes images, else
  `PrivacyService.privateDescriber` (the private model of deep reasoning, then of chat, when multimodal, else the first private
  multimodal model) describes it. `ChatImageService.canSee` counts only those in the mode, so without one an image is refused
  (`no_vision`) before anything is stored; a picture a tool brings in a private turn is described the same way, or not at all.
- **Memories** have a private switch (`Memory.privateMode`, a column from V1), on for what she writes down in privacy mode
  (`remember` in a private turn) and for a memory the user adds while the mode is on. A private memory is recalled only into
  a private turn (`MemoryService.important`, `recalled`, `search` with `withPrivate`). The Memories tab shows a lock
  and the switch.
- **Files** of her workspace can be private: a mark on a file or folder (`PrivateFiles`, the virtual paths in
  `<data>/joi-workspaces/<uuid>.private.json`, outside the workspace). Every look of a model but a private turn gets a view without them
  (`JoiWorkspaceService.Access.PUBLIC`, the platform's `VirtualFileSystem.hiding`): not listed, found, read or copied, nothing written
  over them, no folder with one in it deleted, moved or copied whole. What she writes, makes, copies or moves in a private turn is
  marked (`Access.PRIVATE_TURN`). The marks follow the files (the platform's `VirtualFileSystem.Listener`): a move takes them along, a
  copy of something private is private, a delete drops them. The user switches the mark with the lock of a row in the Files tab. Her
  tasks see them only on a private model in privacy mode.
- **Her body's descriptions** have private versions: the model's description (`Model.privateAppearance`), each sentence of a part's
  state (`privatePartShown`, `privatePartHidden`, `privateGroupSentences`, same keys as the public ones) and the body's description
  (`Body.privateDescription`), all extended attributes, and each outfit (`Outfit.privateDescription`, in the body's JSON of outfits). A private turn reads the private version of each text that has one and the
  public one of the others (`Model.appearance(secret)`, `DescribedPart.sentence(model, state, secret)`, `Appearance.of(model, state,
  secret)`; `BodyService.prompt`, `appearance`, `description`, `bodyInfos`, `changePart`, `wearOutfit` and `switchBody` with `secret`,
  from `PrepareStep` and `BodyTools`). Every other turn, the API and the events read the public ones: an event is queued before anyone
  knows which turn takes it. The model dialog shows them under **Private versions** (on when there are some), the body dialog has
  **Description in privacy mode**, and so has the outfit dialog; the `.joim` carries them only when there are some.
- **Private animations** are a filter, not a text: an animation marked private (`AnimationPack.privateOnly`, the animation dialog's
  **Private** box, a lock in the Animations tab) is hers only in a private turn: `AnimationTools` leaves it out of `play_animation`
  and `set_stance` otherwise, and her body section neither names it as her stance nor in the ledger (`BodyService.prompt` with
  `secret`). Turning privacy mode off ends a private stance (`PrivacyServiceImpl.set`, "privacy mode was turned off" in the ledger),
  since she would hold what she does not know. The user's roles (idle, talking, asleep...) play it whatever the mode, and a node
  plays it as any other. The `.joia` carries the mark (`privateOnly`).
- **The web UI.** The Chats tab has the switch (`Privacy mode`) and a lock on private messages; the Summaries tab shows the
  full text under the public one, with a lock, and edits both (`SummaryService.edit`: a blank full text, or the same as the
  public one, is none); the Models tab's text model dialog has the mark.
- **The clients.** Every node shows the mode and switches it with the `privacy` frame: the JavaFX node a **Private** toggle under
  the chat, the terminal node `/private on|off`, the iOS and Android apps a lock over her body and **Privacy mode** in the menu.
  What a node shows is the server's word, not the click: the server answers every node.
- **Her tasks.** A task (a web search, reading a page, an extension's task) that runs while privacy mode is on, or that a private
  message started (`WebTaskServiceImpl.privateOrigin`: privacy mode may be off by the time it runs), runs on the private model of
  deep reasoning (`privateRole`); with none it fails with a message that says so.
- **Her function** `set_privacy_mode(on)` (`PrivacyTools`) switches it when the user asks. It is offered in every turn, so her
  list of functions stays the same; it applies from her next turn.

**Private tools** (built) are the other way round: a tool marked private is offered only in privacy mode (see Server tools and
their permissions → Private tools).

**Not built yet:** speech and the web sources staying local in privacy mode (a task runs on a private model, but the search
source and the page reader it uses are not checked); a voice command and a Stream Deck key; a change of her look in the mode (only the lock
on the clients).

### Memory

1. **Facts** — short, editable entries with their source, activated by keywords or embeddings (Marginalia's lorebook
   activation is most of this already). Joi writes them through a `remember` tool; you can approve / edit them in the UI.
   **Built:** `remember` (the fact, its keywords, its importance) and `recall` (words; the best matches) are offered to
   every turn (`domain/chat/MemoryTools`, `MemoryService.remember` / `search`). What she writes is **unapproved** (the
   user reviews it in the Memories tab) but recalled all the same. Her prompt's `{{#memories}}` is filled each turn
   (`MemoryService.prompt`): the **important** memories always, then those with a **keyword** found in what was
   just said, at most 20, one line each; a memory scores for `recall` by the query's words in its keywords (3) and its
   name and text (1). Not yet: the source message on a memory she writes (it is stored after the turn), embeddings, a
   `forget`, memories learned in privacy mode kept from remote models.
2. **Episodes** — summaries of past conversations (like Marginalia's summary chain), searchable.
3. **Profile** — a small always-in-prompt block about the user.
   - **How the user looks (idea):** the user can upload photos of themselves, or Joi can ask for one ("I don't know
     what you look like, would you show me?"). A multimodal model describes them in text, like a body's self-image:
     the user reviews the description, and it goes into the profile (and memory), so a text-only chat model knows it
     too. The photos stay on the server, private to the user; only the reviewed text is used in prompts. The request
     is a prompt template on the chain like every other prompt. Later, a node's camera can take the photo when asked.

**Conversations** are separate units: one is **live** (the prompt is built from it), the older ones are **records**.
In between, several can be **active** at once:

- **Active** conversations are the open threads of the moment — the same day, or a topic still in progress (the GPU
  setup, a trip being planned). They are not closed by a pause; they keep their recent turns and running summary and
  can become live again.
- **Routing:** each new utterance goes to the active conversation it belongs to — the conversation model decides from
  the content ("back to the GPU thing", a follow-up question) — or opens a new one. You can also switch or merge
  threads in the UI. A thread is not tied to a node: started on the phone, continued at the desk.
- The live conversation's prompt also carries short summaries of the other active ones, so Joi knows what else is
  open ("we also still have the flight to sort out").
- An active conversation becomes a **record** at the day boundary or after a longer inactivity (configurable), or when
  you or Joi mark it done.

- **After a pause** (e.g. 30–60 min without interaction) the live conversation steps back to active; when it becomes
  a record, the heavy model, in the background, writes its summary and pulls out facts for memory. Pauses and the day
  boundary are the natural seams, so they are the main triggers. (The summary after a pause is built, see
  **Summaries, built** below; the facts and the threads are not.)
- **Records are history, not context.** Editing a closed conversation only changes the record; its summary is not
  rewritten unless you ask ("re-summarize" in the UI, optional).
- **Recall by search:** Joi gets a tool to search past conversations (full text + semantic over turns and summaries,
  filters by date / node / topic) and pulls in what was said when it matters — "what did we decide about the GPU last
  week?" — instead of carrying old conversations in the prompt. Results come with the conversation and date, so she
  can cite them and you can open them in the UI.

**Compaction** (summaries replace raw turns in the prompt; the raw history stays in the database, browsable in the
UI — nothing is deleted):
- **At the day boundary** (the same one the daily mood roll uses, e.g. 4:00) the day's conversations roll up into a **day
  summary**; days roll up into weeks, weeks into months, months into years.
- **A summary covers a time, not a list of messages** (built: `Summary`): it has two timestamps, `coverFrom` and
  `coverTo`, and a type (`ROLLING`, `DAY`, `WEEK`, `MONTH`, `YEAR`). A longer summary is the shorter ones of its time
  run through a prompt of its own (a week from its days). Once it exists it covers them: the prompt takes the longest
  summary of a time and skips the shorter ones inside it (`SummaryCoverage`), so a week shows as one week, not as seven
  days. Summaries of the same type never hide each other.
- **When the prompt nears the context budget** in the middle of a long conversation, the oldest raw turns of the
  live conversation are summarized (rolling), so a long session never hits the limit.
- The prompt is then: profile + relevant facts + today's conversation summaries (+ yesterday's day summary) + the live
  conversation's recent raw turns; anything older comes in through the search tool.
- Editing the **live** conversation changes what the next prompt is built from. A turn can be **pinned** to stay
  verbatim (a promise, an exact instruction).

**Summaries, built (`SummarizerService`, `domain/summary`; developer page `manual/developer/summaries.md`).**
- **Types and times.** A summary is a day, a week, a month or a year; her day runs from the day boundary (04:00) to the next one, a week
  from Monday's. A summary made from messages is a **part of a day** (`Summary.partial`): after a pause, when the conversation
  grew, or by hand. When a day ends its parts become **one** day summary through the day prompt (one part alone only takes the whole day, no
  model is asked) and the parts are soft-deleted.
- **When (`SummaryPlan`, pure).** After a pause (`pauseMinutes`, the chain assistant → user → 45; 0 is off) when no task of hers is open;
  when the unsummarized messages pass `autoSummaryPercent` of the context of the chat model (the setting `autoSummary`; 25 % by
  default, at most the forced share `historySummaryPercent`, 60 % by default; at the forced share when the setting is off; 16 000 tokens
  when the model does not say how long its context is; tokens are characters / 4, and the user's images by their pixels): the oldest are summarized until
  about half is left; a turn that would overfill the context (`CONTEXT`, from inside the turn, see A chat turn); a day that ended; a week, a month and a year that ended, at the time
  of day the user set for each (`weeklySummaryTime`, `monthlySummaryTime`, `yearlySummaryTime`, 05:00 by default), **never the one that is going on, and only
  when a day summary of the time after it exists**: at any time there is at least one day summary. A month waits for its weeks, a year for its months.
- **A reaction to a summary makes no summary.** The messages of the turn that tells her about one (`node.summary_created`) do not count as
  something to summarize, or it would go on for ever.
- **The model** is the *Summary* role (`TextLLMType.SUMMARY`, `summaryModel` along the chain), else auxiliary, deep reasoning, chat.
- **The queue (`SummaryQueue`).** A lane per model: for a model with a GPU lock the lane of the **GPU**, with as many jobs at once as the
  model with the fewest connections on it (and the lock's limit) allows; any other model has a lane of its own per user and its connections. The jobs of
  one assistant never run side by side and run in the order days, weeks, months, years. The platform's gate and GPU lock still apply to each request.
- **She is told** (`SUMMARY_EVENT`, the cause `summary_created`, the event `summary.created`): every summary a model wrote is an event with its text,
  through a node, or queued until one connects.
- **A summary ends nothing.** Summaries are written mid-conversation, and a model took one as the end of what was going on and wrapped it up.
  So the defaults say otherwise: the summary prompt ends with "Still going on:" (what is in progress, where it stands, what comes next, in the
  present tense) and never rounds a conversation off; the day prompt keeps it; the `{{#summaries}}` section says a summary is bookkeeping and the
  last one runs into the messages; the event says nothing stopped and she goes on where it stands, in a few words. `AUTO` and `CONTEXT` keep
  about half of the limit of recent messages; `QUIET` takes all, the "Still going on" part carries the thread.
- **Two texts.** A summary of private messages (or of summaries that have a full text) has a public text and a full one, written in two
  passes: the full one by a private model, the public one by the summary model with notes in place of the private messages. Her prompt
  shows the full texts to a private turn and the public ones to any other. See Privacy mode.
- **Too long to read at once.** Messages are summarized in parts of half the model's context. A day, a week, a month or a year whose
  summaries do not fit half the context of the model that writes it is put together in parts: each part summarized with the same prompt
  for its own stretch of time, then the parts, up to four times. A private model with a shorter context sets the size where it reads.
- **The user** reads, edits (both texts) and deletes the summaries in her Summaries tab, and in the Chats tab checks a message and presses
  **Summarize**: all the messages from the end of the last summary to the last one checked are summarized, with no gap.
- **Planned: the sources of a summary, and how to look into them.**
  - **A message knows it was summarized.** `ChatMessage` gets a flag (a column, since the prompt and the queries read it) saying that a summary
    covers it, and which one: a link to the summary of the lowest rank that was made from it (the part of a day). A deleted summary clears the flag
    of the messages it covered, so they are summarized again, as they are today. The flag is not what the prompt's history uses (that is the end of the
    last summary); it is for the user: the Chats tab marks a summarized message, and a manual summary never offers it.
  - **The sources are kept.** A part of a day merged into a day summary is no longer soft-deleted but **kept as a source** of the day: a summary has
    a list of the summaries it was made from (`Summary.sources`, the uuids), and the prompt still shows only the longest one (`SummaryCoverage`
    already hides the covered ones). Kept sources stay out of the Summaries list at the top level.
  - **The drill-down in the Summaries tab.** A summary opens: a week shows its days, a day its parts, a part its messages, each level
    one dialog (or one expanded level) deeper, so the user can go from a year down to the words that were said ("recursive": every summary
    can be entered until the messages show). The messages level is a read-only transcript like the Chats tab's, with its own **Delete** for
    the messages.
  - **Deleting is an explicit choice.** Summarized messages are never deleted with a summary: deleting a summary asks what to do with what it
    was made from (keep the sources, which become top-level again and are shown in the prompt, or delete them too, down to the messages
    only when the user says so). Deleting messages from the dialog asks too, and says that the summary that holds their words stays.
  - **Not built yet:** the flag, the kept sources and the dialogs; today a merged part is soft-deleted and the messages have no mark.
- **Not built:** the rolling summary of a live conversation that outgrows the prompt budget (`ROLLING`), facts pulled out of a conversation when
  it is summarized, search of the summaries by a tool.

### Moods

- A `Mood` has a prompt fragment (tone), TTS parameters (voice, speed, emotion where the model supports it), avatar
  parameters (expression weights — the ARKit face shapes make this portable across bodies —, rim light colour, glitch
  level) and a weight for the random roll.
- **Rolled at random at the first interaction of the day** (after a configurable day boundary, e.g. 4:00, so a late night
  still counts as the same day). During the day it changes when you switch it in the UI — pushed to the nodes in real
  time; the avatar transitions at once, speech at the next sentence, and Joi can react to the change — or through the
  conversation / Joi herself (a `set_mood` tool). Every change is logged.
- **Built:** the face of a mood is part of the `Mood` (`MoodFace`: an expression, its weight and the eyes; the built-in ten have one, the
  user sets it per mood in User Settings → Moods, **none** turns it off, a mood of the user's own has none until it is given one:
  `MoodSetting.expression / expressionWeight / eyes`). `ChatService.changeMood(joi, key, byUser)` is the one place a mood changes: it saves it, writes a
  note in the conversation, pushes it to the nodes (the `mood` frame) and, when the **user** changed it (the Mood today box of the Joi dialog) and she has
  chatted, queues the event `mood.changed` (told to her in her next turn, merged along the chain from → to). `set_mood` (`MoodTools`, offered to every
  turn, the enum is the moods' names) is her own choice: no consent, no event.
- Open: whether the conversation should tilt the mood or only the UI and Joi's own tool change it.

### Bodies (avatars)

- A **Body** is a model file plus its **capabilities** (expressions, visemes, animations, outfit toggles), read from
  the model itself, and an **appearance description**.
- **Built:** `Body` (table `bodies`) belongs to an assistant and points to the user's models: the full one and,
  optionally, a lighter one for the Looking Glass (else the full one is shown there too). Its name is an extended
  attribute; what it can do and how she looks in it are its model's (`ModelCapabilities`, the toggle names, the
  description). One body of hers is **active** (a column): the first one she gets, then the one she is put into. In her
  dialog the **Bodies** tab lists them (her body now, name, the models; put her into one, Open, Delete); the body
  dialog (full screen) has the name, the two models (only models with a VRM: converted, or uploaded as .vrm / .glb),
  how she looks, and the 3D preview of either model.
  - **She is told** (a `body.switched` event, like the persona changes, once she has chatted): when she gets her
    first body, is put into another one, or loses hers (the active body deleted). The text has how she looks now.
  - **How she looks belongs to the model (built):** the appearance is the model's, not the body's: every body of
    a model, of any assistant, looks the same, and the export carries it. The body dialog shows it read only, put
    together for the body's state (`Appearance`); it is described and edited in the model dialog.
  - **Self-image (built):** in the model dialog, once the model has a VRM. *Take snapshots* renders, as the preview shows
    the VRM (`takeSnapshots` of `<joi-model-viewer>`, lit from the camera): six shots of the whole model (full body
    front, three-quarter, profile and back, the face front and three-quarter; 768 × 1024 JPEGs on a plain grey
    background, framed by the model's size and the VRM's head bone), in the model's default state, and for each
    part **described apart** a close-up per state (768 × 768, framed on the part: its meshes, or the vertices its shape
    keys move, seen from the side it is on; a shape key toggle's mesh is shown for its close-ups even when the mesh is
    off by default, or both states would show nothing). Each goes to the server like an upload; they are image resources of the user linked to
    the model, with the hash of its VRM, and a new set replaces the old one. Which toggles are described apart is a
    box (*Describe*) on each toggle row; until the user picks, the shape key toggles ("Hide Halo") are. A second box,
    *Auto description*, marks the described toggles that are **layers of her look** (the bodysuit, the scarf, the
    halo; not the NSFW parts, which change the model in many places, nor her eyes). The close-ups start from the
    default state and switch only the part (with what it is part of and what is part of it on); then the layers go
    off, and the shots of the whole model are of that **bare state** (`Model.bareShown`: the default with the layers
    off; the default itself when none is marked). Her description is of the bare model, and each layer worn adds its
    sentence (`Appearance`), so it is built from the most bare to the most dressed. The user adds
    **their images** (PNG, JPEG, WebP: store pages, photos) and **notes** (what a toggle is, what the images can't
    show).
    - *Propose a description* (`AppearanceService`, in the background, one at a time; images larger than 1568 px
      scaled down) goes to the user's deep reasoning model when it takes images, else their chat model. First the
      whole model (the shots, the user's images, the notes, the toggles numbered: the appearance prompt): the
      description of the model **bare** (the described parts as the renders show them), and names for the toggles, by number
      (small models garble ids; an id or a "mesh / key" is matched too). Then **each described toggle** with its two
      close-ups (the part prompt, `PartImageTemplateData`): a sentence per state, the base one (marked default) as it is ("A black
      visor with red markings covers your eyes.") and the others as what changed ("The visor is gone: your eyes are
      pale grey."). The dialog shows the progress. Both
      prompts are templates on the chain. Proposing uses the snapshots there are; only *Take snapshots* renders new
      ones.
    - The user **reviews** it (`AppearanceProposal`, kept on the model): edits the description, keeps or drops each
      new name and each part's sentences, then *Use it* or *Discard*. The description and the sentences stay
      editable on the model afterwards. They remember the hash they were made from: when the model changes, the
      dialog says the snapshots and the description are out of date. Using a new description is an event
      (`body.described`) for each assistant in a body of that model.
    - **Her look now** is the description plus the sentence of each part off its default (`Appearance`):
      in her prompt, in the event of a switch, and later the answer of a `look_at_yourself` tool and the text of a
      toggle event ("You took off your visor: your eyes are pale grey."), so she can react to it. The state is the
      body's (see *The body state* below).
    - **The default state (built):** the first box of each toggle row in the model dialog says whether the part is
      shown by default (stored on the model; a toggle not set is as the model comes). The preview shows the model so,
      the shots are taken so (each close-up switches only its part, the rest stays as by default), and a new body
      will come so. Changing it calls for new snapshots.
    - **Removed parts (built):** what is in a model is known only once it is converted, so *Remove* on a toggle row takes a part off the
      converted model (`Model.removedToggles`, in the `.joim`): never shown, whatever a group, an outfit or a body says, and in no list, so she
      does not know of it. What is part of it goes with it. The VRM keeps it, so it can be put back with no conversion.
    - **Groups (built):** in the model dialog's *Groups*, the user groups toggles and names the states of a group
      ("eyes": "blindfold" with the band shown, "bare" with the band hidden and the iris and pupil shown), each with a
      box per toggle and a button that shows it on the preview (`ToggleGroup`, `ui/bodies/ToggleGroupsPanel`). Each
      state gets a close-up of the whole group (framed on all its toggles) and a sentence, so parts that only make
      sense together are described together and the user says what covers what. A toggle is in one group at most and
      is described with it; a described toggle in no group is a part of its own, with the states shown and hidden.
      Each of the two has **words** the user can give (`Model.shownWords` / `hiddenWords`, in the `.joim`): the words she is
      told in her prompt, the events and the options of her function ("visor (worn)", "now taken off"). "Hidden" alone
      can read as out of sight, not as not worn; with no words, or the same for both, the states are `shown` and `hidden`.
      These are the **parts described apart** (`DescribedPart`), and only they can be switched. A group has a
      **default state** the user marks (the editor asks for it); its toggles' defaults come from it (their own boxes
      lock). The least covered state reads best as the default ("bare", so the blindfold is what changes: "A black
      blindfold covers your eyes." added to a description of her eyes, not "the blindfold is gone" after a
      description that has it). Until one is marked the shots take the toggles' own defaults and every state's
      sentence is added. The part prompt
      gets the states numbered in the order of the images, the default marked, and answers a sentence per number.
    - **The tree of toggles (built):** a toggle can be **part of** another (`ToggleTree`): a shape key is part of the
      toggle of its mesh unless the user says otherwise (the panties under the bodysuit: a shape key's mesh is in the
      VRM, so it is known with no extra data). In the model dialog each toggle row has *Part of* (rows are indented
      under their parent); what is changed from the inferred is stored on the model (`toggleParents`, the toggle's id →
      its parent's id, "" for none; in the `.joim`'s metadata). A toggle's **own state** is never changed by its parent:
      what is seen is its **effective** state, shown only while every toggle above it is shown, so a parent put back
      shows its parts as they were. The renderer applies it (`BodyToggle.parent` in the API, 1.5; the server keeps
      each toggle's own state), the snapshots too: a part's close-ups have what it is part of shown (the panties in
      the bodysuit, though that is hidden by default) and what is part of it (the bodysuit with all its options), unless
      the part sets it itself, as a group does. The rest of the body is in the default state, so the default state
      should have everything on that she can wear. Her look
      leaves out the sentence of a part under a hidden one (the hidden one's sentence covers it). Switching a part
      is **one event**: the part, its state's sentence, and what went with it: "With it, golden halo is gone from
      sight too." (the parts under it now out of sight), "... is in sight again.", or, for a part switched while what
      it is under is hidden, "It is not seen while hat is hidden." Not built: reading the tree from the original
      (the prefab's hierarchy, the toggle clips and menus of a VRChat package, which also give groups).
    - **What covers what (built):** each toggle row has *Covered by* (`Model.toggleCovers`, in the `.joim`): the feet by the socks, the
      socks by the boots, followed along the chain (`ToggleCovers`). It switches nothing. She has the chain in the parts she can switch, what is in
      the way now in the state of her body, and a switch of a covered part answers what has to come off first; its sentence is left out
      of her look until then; its close-ups are taken without what covers it.
    - **Picking (built):** a click with Ctrl or Command on the preview finds the part under the mouse (its mesh, or the shape key that moves the
      spot) and marks its row, in the dialogs of a model, a body and an outfit and on the converter page.
    - **Colours (built):** the materials of a model can be coloured with sliders (hue, saturation, brightness, the hue of the glow, a tint), alone
      or as named groups (`ModelColors`, `ui/bodies/ColorsPanel`). In layers: what the avatar's author set in Unity (read at the conversion), the model's,
      the body's, the outfit's, by the material's name. The renderer does it in the shader (`setColors`, `BodyInfo.colors`, 1.24), so the VRM is
      not changed and an old model needs no new conversion. A slider colours a whole material: the author's colour masks and the decals are not read.
      Not built: her own function to change a colour, and her description does not follow one.
    - **The default is the baseline.** The shots show the model by default, so the description of what never
      changes has each part in its default state (the blindfold on, if that is the default). A part's other states
      are **news**, what changed ("The blindfold is gone: your eyes are vibrant red."). Her look is the description
      plus the sentence of each part **not** in its default state: the state it is in, matching, else the nearest
      (the fewest toggles off). Changing a default moves the baseline, and calls for new snapshots and a new
      description.
      Outfits are the same idea for the whole body (see *Outfits* below).
    - Later: which expressions fit which mood.
  - **Her prompt** (`{{#body}}`, the body section: a template on the chain like every prompt, `BodyTemplateData`) says
    the body she is in, the expressions she can show (moods and custom ones), her outfits, the parts she can switch (only
    the parts described apart) with the names the user gave and the states they can take, and her other bodies. How she
    looks, what she wears and the state of each part are in the newest message (`BODY_STATE`, see *The prompt cache*), so
    a switch does not change her system prompt. Her tools to change them (`toggle_part`, `look_at_yourself`) come with the tool loop.
- **Importing a body** is a guided step in the UI. Next to the model file the user gives what they have: their own
  description, screenshots (the creator's store page, in-world photos, their own renders), notes on what each toggle /
  outfit is. A multimodal LLM interprets all of it together with snapshots the renderer takes (front, three-quarter,
  profile, face, each outfit) and proposes the appearance description, names for the outfits and toggles ("Hide Halo"
  → "halo"), and which expressions fit which mood. The user reviews and edits the proposal before the body is saved.
- **Self-image:** the result is the model's appearance description (what never changes, and each toggle described
  apart, shown and hidden), editable in the UI and tied to a hash of the model; when the model changes, the snapshots are retaken and the LLM proposes an update to review. Joi gets
  the active body's description in her prompt (she knows how she looks), its capabilities as tools (`play_animation`,
  `set_expression` (built), `toggle_outfit`, `look_at`), and the list of her other bodies (she or you can switch).
- **Toggles work both ways.** The body's state (active body, outfit parts, eyepatch up / down, halo, effects,
  expression overrides) lives on the server, and both sides change it through the same path:
  - **The user** toggles from the UI, a Stream Deck key or by voice → the server updates the state, the renderer
    shows it, and **Joi is told** (an event in her context: "you put your eyepatch up", "you were switched to the street
    outfit"), so she can react to it — comment, play along, or object and change it back.
  - **Joi** changes it herself with tools (`toggle_outfit`, `set_expression`, `switch_body`…) when she decides to — to
    match her mood, the conversation or a request — and the same state update reaches every display and the UI.
  The renderer never owns the state; it only shows it.
  - **The body state (built, the user's side):** a body keeps the state of each part described apart that is off its
    default (`BodyState`, JSON on the body: the part's id → the state's id; a part not in it, or whose state is gone,
    is in its default; the toggles in no part stay as by default). Another model on the body starts as it comes. The
    body dialog's *Her parts* has a choice per part (a group's states, or shown / hidden; the default marked); a switch
    is stored (`BodyService.switchPart`), the preview and her look follow, and when she is in the body and has chatted
    she is told (`body.part_switched`: "A part of you was switched: eyes, now "blindfold"." and the state's sentence).
    Her look (`Appearance`) and the parts in her prompt follow the body's state. The Looking Glass model is shown as it
    comes for now. The node shows the state (the renderer page sets the toggles, on the pane and on the Looking Glass)
    and switches it: its **controls panel** (`fx/ControlsPane`, between the chat and her body, a panel for the node's
    controls in general, in sections; the first is *Her parts*: a box for a part that is shown or hidden, a choice
    for a group's states) sends `part` (1.5) staged as above, disabled while the node is not connected, and locked while a batch waits. A switch made in the server's
    UI or by another node reaches a running node: the server sends the `event` `body` (`BodyServiceImpl.bodyChanged`,
    after the commit) and the node reads her body again (`resync` in the JavaFX node, `AppModel` on iOS). Next: her tools. Toggles come from the model's capabilities (its meshes and
  "hide X" shape keys, kept by the converter), but **only the described parts can be toggled** (the *Describe* box
  in the model's dialog): she can't change what she has no words for, and every toggle changes her look. The rest
  stay as the model comes, and are only tried on the preview. Her prompt and her tools list only the described parts.
- **Outfits (built).** An outfit is a **preset of a body's toggles** with a name and a description of how she looks in
  it as a whole (`Outfit`, a JSON list on the body: id, name, description, the state of every toggle of the model).
  They are the body's, not the model's, so one model can serve bodies with different wardrobes. An outfit sets toggles,
  not only the parts described apart: a modular avatar (Cherie: a mesh for each top, bottom, hair style and
  accessory) has dozens of pieces that need no words of their own, only the combinations do.
  - **Putting one on** sets the body's toggles to its state (kept in the body's part states under `@<toggle id>`, so the
    node and the API see them as the state of the toggles; a part switched later takes over from the outfit for its
    toggles). The outfit she wears is the one **whose state the body's toggles are in** (computed, never stored: change
    a part and she wears none until she puts one on again), and **her look** then is the model's description and the
    outfit's: the description is of the model in its default state, the outfit's of what she wears. With no matching
    outfit her look is the model's description and the sentences of the parts, as before.
  - **The user** adds, edits and deletes them in the body dialog (*Outfits*: put it on, edit, delete, *Add outfit*; the
    outfit dialog has the name, the description, a box per toggle and the 3D preview, and starts from what the body shows
    now). When she is in the body and has chatted, an outfit the user puts on is an event (`body.outfit_changed`).
  - **The photoshoot** (outfit dialog): the viewer renders the model in the outfit (the full shots and the faces of the
    self-image, `takeSnapshots` with no parts) and the multimodal model of the self-image describes **what she wears as
    a whole** (`AppearanceService.describeOutfit`, the *Outfit prompt* template: the renders, the meshes shown, the
    model's description so as not to repeat it, the user's notes, the description it has). It fills the description
    field; the user reviews and saves it. The description may also be written by hand.
  - **Her tools** (offered in every turn, even when there is nothing to choose, like `change_body_part`; her choice, no consent, the
    nodes read her body again, the answer says how she looks now and no event follows): `list_outfits` (each outfit with
    its description and the one she wears), `set_outfit`, `list_bodies` (each body with its description, outfits and the
    one she is in) and `switch_body`. A **body's description** is the user's (the body dialog), else its model's. Her
    prompt's body section names the outfit she wears and her other outfits, and says she is free to use them.
  - **What is new is told once.** A new body (not the one she is in: that was told with her switch) and new outfits are
    announced when the user closes the body dialog (`BodyService.announce`, tracked on the body so nothing is told
    twice): one `body.added` event with what each is, and what is new while that event still waits is **added to it**
    instead of making another. Nothing is queued before she has chatted.
  - Not built: outfits on the node's controls panel, outfits in the `.joim`, an outfit that holds accessories.
  - **Profiles (built).** A **profile** (home, work) is the state of her bodies in one place: the body she is in and the
    state of its parts and outfit (`Profiles`, `ProfileService`; one JSON extended attribute of the assistant, no migration).
    The default profile is what the bodies keep themselves, so an assistant with no profiles works as before. Each node is
    assigned to one profile by its stable id (the user does it in the Profiles tab of her dialog; the names of the nodes that
    connected are remembered so one can be assigned while away, with what each said it is, its `hello.kind` and `software`
    (`Profiles.devices`, the Device column), so two nodes of the same name are told apart); a node in none is in the default profile. A new profile starts
    as the default one is. `GET .../body?node=<nodeId>` (protocol 1.12) gives the body of the node's profile, and a change is
    pushed (`event` `body`) only to the nodes of its profile. She stays one mind: her prompt shows the look of the profile of
    the node the turn comes from (`{{profile}}`; when there is more than one), a turn from another profile than her last turn
    was in says she moved (`{{profileFrom}}`), her functions change the profile of the turn, and an event about her body is
    queued only for the profile she was in last (a change elsewhere is told by that note when she moves). A turn the server
    starts (a task that ended, a summary) goes to the node with the most recent user activity (a `say`, a `part`, a
    `display`), among the ones that speak, and she is in its profile; with no node connected it waits. In the UI the Bodies
    tab has a Profile choice that sets the profile the body dialog and the active body are of.
    **Outfits on the node (built, JavaFX):** `GET .../body` lists the outfits (`BodyInfo.outfits`, the worn one marked in the node's
    profile) and the node sends `outfit` (1.12) when the user chooses one in the controls panel (*Her outfit*); the server wears it in
    the node's profile, tells her as for a part, and every node of the profile reads her body again (the event `body`; the node also
    takes every toggle from the body then, as an outfit sets toggles in no part). The iOS app has the same choice in its *Her look* sheet
    (`PartsView`, `ChatModel.wearOutfit`: an `outfit` frame, ended by the `body` event or an `error`). Not built: the profile of an HTTP
    chat that names no node (it is the profile of her last turn).
- **Accessories** can also live **outside** the body: separate small models (glasses, hats, a scarf, a headset,
  earrings, a held mug or book, a pet on the shoulder) in an **accessory library** on the server, shared by all bodies,
  like animations.
  - **Attached to bones:** an accessory is parented to a humanoid bone (head, neck, chest, a hand, upper arm…) with an
    offset, rotation and scale. Because every body has a humanoid rig, one accessory fits all bodies. Each body can keep
    its own fit, since heads differ in size. Several attach points are possible (left / right hand, head / back).
  - **Rigid or skinned:** rigid items (glasses, hats, held props) just follow their bone. Clothing that has to bend
    (a jacket, a skirt) needs skinning to the body's skeleton. That works when it was made for that rig (same bone names
    as VRChat "outfit for avatar X" packages), and is merged at conversion time. Rigid first; skinned clothing later,
    per body.
  - **Import:** GLB / FBX / VRM, converted on the server like bodies (textures downscaled, MToon or the renderer's
    material). The same guided step as for bodies: screenshots and notes → the LLM proposes a name, a description
    ("round gold-rimmed glasses") and the default bone, and the user reviews it.
  - **Fitting editor (optional):** a small WebGL view in the Vaadin UI (three.js + three-vrm, the same code as the
    renderer). It shows the body with the accessory, with a transform gizmo to move, rotate and scale it, a bone picker,
    snapping to the attach point, and a mirror for left / right. It previews the camera shots and outfits, and checks a
    few poses from the animation library so it doesn't clip through the face. The fit is saved per body + accessory.
    Without the editor, the default fit from import is used.
  - **Hiding:** an accessory can hide parts of the body while worn (the body's "hide hair" key under a hat), set in the
    fit.
  - **Both ways, like toggles and outfits:** you put one on from the UI or a Stream Deck key and Joi is told; Joi
    puts them on and takes them off with tools (`wear_accessory`, `remove_accessory`, `hold_item`), e.g. reading
    glasses when you look at code, an umbrella when it rains. An outfit can include accessories. Her appearance
    description includes what she is wearing.
  - **Delivery:** accessories are stored and cached by hash like bodies and sent separately, so adding one doesn't
    re-download the whole body. The renderer attaches them at runtime.
  - Adding one to the library is an event ("new glasses are available"), staged until the user saves.
- **Animations** live in an **animation library** on the server, shared by all bodies: because every body has a
  humanoid rig (VRM humanoid / Unity Humanoid), a clip made for one plays on all of them (retargeting).
  - **Built so far:** the user's **library of clips** (`Animation`: a VRMA file as a resource of the user, with its
    name, description and tags, what was read from the file — the length, the bones it moves, whether it moves
    expressions; `VrmaFiles` reads only the JSON chunk — and the FBX or BVH and take it was converted from) and
    **animations** (`AnimationPack`, an "animation" in the UI): what she plays. A clip alone does nothing. An
    animation is a name, a description, its **steps** in order and whether the whole animation loops, and the body it
    is previewed on. A step (`AnimationStep`, JSON on the animation) is a clip and how it plays there: whether it
    loops, its speed, in place, whether it plays **reversed** (the clip's keyframes turned around in the viewer:
    sitting down played back is standing up, so one clip serves both), its **rotation** (a quaternion: the whole clip
    turned around her hips where the step starts, for a clip made facing or lying another way; set in degrees around
    X, Y, Z, in three.js's YXZ order, `StepRotation`, or with rotate rings on the hips in the preview,
    TransformControls), its **translation** (an offset `[x, y, z]` in metres in the model's space, added to her hips at
    every key after the rotation, for a clip made off the spot or a step that must start somewhere else; set in metres,
    `StepTranslation`, or with the arrows of the same TransformControls in place of the rings; a clip that does not
    move her hips gets a key at their rest place, moved) and its **blend in** (seconds of crossfade from the last frame of the step before: two clips
    whose poses don't meet, lying flat and then getting up half-sitting, flow into each other). These belong to the
    step, stored on the animation; the clip is never changed. A looping step repeats until the animation is **finished** (her state changes, she or
    the user stops it), then the steps after it play once: "jumping jacks" is the start once, the jumps looping, the
    stop once. A looping animation starts again after its last step until it is finished: clips that don't loop on
    their own, a wave and a nod, again and again. The clip's old loop, speed and in-place are only what a new step
    of it starts from. Two tabs: **Clips** uploads clips and lists the library (`AnimationsPart`; `AnimationDialog`
    edits a clip and plays it in a loop; a clip's **New animation** button makes an animation of it, named after it);
    **Animations** (`AnimationPacksPart`, `AnimationPackDialog`) edits the steps in a table (loop, speed, in place, reverse, blend in; the rotation and the translation of the step
    chosen under it, moved up and down) and plays the animation on open and on Play, Finish ending a looping step; a step chosen in the
    table or in the strip of steps under the preview (`ClipPreview`, the step playing marked, with its rounds) plays
    alone. Both tables have checkboxes and Delete selected. A clip added to an animation appends its description to
    the animation's, on a line of its own. A clip can be in several animations and steps; deleting an animation keeps
    its clips, deleting a clip takes it out of its animations. Clips play in the three.js preview on any body of her
    assistants, in the state of its parts (`@pixiv/three-vrm-animation` retargets them; `joi-model-viewer.js`
    `playSequence` plays the steps, cut from one to the next with no blending yet).
  - **Folders.** The lists are long, so clips and animations are kept in folders, as Marginalia's books: each tab has
    folders of its own kind (`AnimationFolder`, `CLIPS` or `ANIMATIONS`), nested, the names of one parent unique (case
    insensitive, no slash). The path of the folder open is above the table (the tab's name, the folders above to click
    on, the folder in bold), its folders are the first rows (opened from their name; rename, move, delete), New folder
    makes one in it, Move to a folder moves a row or the rows checked. A folder deleted moves what is in it to the
    folder above (refused when a folder in it has the name of one there) or, chosen and confirmed with the numbers,
    deletes all of it. An upload, a new animation and an imported `.joia` go into the folder open. Every choice of a
    clip or an animation (a step's clip, her roles, a body's animations) shows the path before the name (`Idle /
    Standing / Breathe`), sorted by it. Unlike Marginalia's table of folders, they are a list in the user setting and
    an item names its folder by uuid (extended attributes): the database is frozen and nothing queries them in SQL
    (`AnimationFolders`, `AnimationFolderService`, `ui/animations/LibraryFolders`). A `.joia` keeps no folders.
  - **Export and import (`.joia`, "Joi animations"):** Export selected in the Animations tab downloads the checked
    animations with the clips they play, each clip once, as one file (`JoiaService`; the container
    `protocol/joia/JoiaFile` and its metadata `JoiaMetadata` are in `joi-core-protocol`, documented in its `joia.md`). Import
    .joia adds the file's animations as new ones. Clips are linked by uuid: a clip the user already has is linked and
    its copy skipped; any other is added to the library keeping its uuid, so importing the same file again links it
    (a uuid of one of the user's deleted clips gets a new one). A uuid of another user's clip refuses the whole file
    before anything is written: a file can't reach another user's clips.
  - **FBX and BVH** are converted on the server (`AnimationConversionService`, `convert_animation.py`, headless
    Blender, one Blender at a time with the models' conversions: `Blender`): the VRM add-on maps the bones to the
    humanoid (it knows Mixamo, Unreal, Biped, VRoid, MMD... and guesses from the skeleton's shape) and exports each
    take as a VRMA against a T-pose. Hips that rest at the floor (most BVH) get the first frame's position as their
    rest, since a player scales the hips' movement by their rest height. The rest pose matters: an FBX without a mesh
    has no bind pose, so its rest is whatever pose it was written in; when that is not a T-pose (or close, like an
    A-pose), the add-on straightens the limbs by direction only and a twist of the forearm is lost. Still to come:
    the humanoid clips of VRChat packages (Unity `.anim`, in muscle space), layers, groups, defaults per state,
    bodies paired with clips, descriptions by a model, the node's cache of clips.
  - **Import:** VRMA (VRM Animation), FBX (e.g. Mixamo), BVH, and the Humanoid clips found in VRChat packages (emotes,
    dances); converted on the server like bodies. Each clip gets a name, tags and a short description (wave, nod, shrug,
    jump, dance, idle variants), proposed by the LLM from a preview and reviewed by the user. Bodies can also bring
    clips of their own (their toggle / effect animations).
  - **Layers:** a base idle loop (several, chosen by mood), gestures on top (upper body masked, so a wave doesn't
    stop the breathing), additive head motion, facial expressions and lip sync separately (**lip sync built**, below). Small motions — nodding,
    shaking the head, looking at you or away — are procedural and need no clip.
  - **Lip sync (built):** her mouth is read from her **voice**, not from the text: no TTS server gives phoneme timings, and the sound is
    what the user hears. The renderer page decodes each piece of speech (Web Audio) and makes a track, a frame every 20 ms with the weights of
    the five VRM visemes (`aa ih ou ee oh`): the loudness says how far the mouth opens, the first two formants (linear prediction) say
    which vowel it is, consonants open it a little. The node tells the page `speech` (the piece, before it plays), `speech-start` (it plays
    now, with `at`: the wall-clock time its sound began) and `speech-stop`, and the page runs the mouth on a clock from `speech-start`'s `at` (not from the moment it reads the
    message: a page that draws the Looking Glass's many views or analyses another piece reads it late), so the node's own player (a wav piece through an open Java Sound
    line, `LineOutput`; `afplay`, which cannot be tapped, for the rest on macOS) is untouched and the Java node and the iOS app share the code (`joi-lipsync.js`, `<joi-model-viewer>.setMouth`). The
    mouth is applied after the animation mixer, so a clip does not take it over. A model without the viseme expressions speaks with a still
    mouth. **Next:** a jaw-bone fallback for such models, a mood that shapes the mouth (a smile while she talks), and a mouth for the
    Looking Glass tuning panel's own preview. See `manual/developer/nodes.md` → Her mouth.
  - **Her face (built):** eyes and expression are a **layer of the viewer, not part of the clips**: a clip is body motion and one clip serves many
    models, and her state (asleep) and mood are things only the node knows. The layer (`setFace`) blinks, shuts the lids, fades in an expression and
    points the eyes (VRM `lookAt`) at the camera with a little jitter. Three inputs, the first that says something wins: the **animation's own face**
    (`eyes`: closed / half / wide, `expression`: happy / sad / angry / relaxed / surprised, stored on the animation and in the `.joia`), **her state**
    (shut while she sleeps, easing over a few seconds as she falls asleep and wakes up) and **her mood** (a soft expression from the `Mood`'s own face,
    sent in the `mood` frame: calm → relaxed, happy → happy, grumpy → angry, melancholic → sad, sleepy → half closed eyes, excited → wide eyes...; see Moods). The mood's expression leaves her eyes out (a copy of the model's expression
    without the eye and lid shape keys): many models' happy and relaxed shut the eyes, which held for a day looks like she sleeps; the eyes are the state's, the mood's `eyes`, or blinking.
    **Her own expressions (built, protocol 1.15):** `set_expression` (`ExpressionTools`) lists the expressions of the active body's model (its mood
    presets but neutral, and its own ones) and sends the `expression` frame: the node holds it whole for a few seconds (4 by default, at most 60) over
    the mood's and the animation's expression, never over the eyes, then fades back. Nothing is stored and she is not told of it later. Her master
    template asks her to use it when a feeling comes, not in every reply.
    **Next:** more face targets (ARKit shapes), looking at the user rather than the camera.
  - **Both ways:** Joi plays them with a tool (`play_animation`, listing what fits the active body and shot), e.g. waves
    hello, shrugs, dances when asked; you trigger them from the UI or a Stream Deck key and she is told.
    **Built (her side):** `play_animation` (`domain/chat/AnimationTools`) is offered to every turn (with no animation it fails and says so): the animation by its name, the function lists the names with their descriptions, so she picks by
    what they show. Her master template asks her to use it **often**, in most replies, before or while she speaks, and
    not to repeat the last one, and not to announce it. It sends an `animation` frame (`PlayAnimation`, protocol 1.5) to
    her nodes at once and answers her that it played (or that no node shows her). A node plays it **once on top of her
    state** (`AvatarDirector.gesture`): if she starts talking while it plays, her talking animation waits for its end,
    and then plays; a loop of her state goes on after it; not while she sleeps, falls asleep or wakes up. This is the
    "immediate" mode; the staggered one (the animation, then her voice) stays open.
  - **Stances (built, protocol 1.17):** for what lasts (dancing, sitting, a pose she holds, a workout) she takes a
    **stance**: one of her animations that loops and stays, in place of her idle and talking ones, until she takes another
    or ends it. "Dance for me" makes her dance until she decides to stop or is asked to. Her functions `set_stance` (an
    animation by name, from the same list as `play_animation`) and `end_stance` (`AnimationTools`); `play_animation`
    stays for one-shot gestures, and its description, `set_stance`'s and her master template tell her to use the stance
    for what lasts, not `play_animation`, and to end it when she decides to stop or is asked. Both need no answer
    round (`ToolEffects.needsNoAnswer`) but change state.
    **The stance wins over gestures:** a dance cut by a talking gesture or a sarcastic nod does not look right, so while
    she holds a stance (that the active body plays) `play_animation` refuses and tells her to change it with `set_stance`
    or end it with `end_stance`; no `animation` frame is sent, and a node ignores one anyway. Her prompt, the body
    section and both functions say so.
    The stance is **hers, on the server** (`Joi.stance`, an extended attribute: the animation's uuid; `StanceService`),
    so it lasts through turns, a node's reconnect and a server restart. Her nodes get the `stance` frame (`StanceState`:
    the uuid and name, nulls for none) after their manifest and each time it changes. A note goes into the conversation
    when she takes or ends it. The user sees it in the Animations tab of her dialog and can end it there
    (`JoiAnimationsPart`); then she is told as an event (`stance.ended`).
    **What her prompt says:** her body section always says what she holds (`stance`, since when, and why), or that she
    holds none when her body plays animations (`animated`): with nothing said, a model that ended a dance in an earlier
    message is not sure it ended. Below it, a **ledger of her recent stances** (`StanceLog`, `Joi.stanceLog`, the last
    five, the last first): each with when it began and ended and why, `"Dance" (Saturday 11:58 AM to 12:05 PM; taken
    because: ...; ended because: ...)`. Both functions take a `reason` (required, in a few words), kept in the ledger;
    the user's end says "the user ended it in your dialog". A private animation is in neither outside privacy mode (see Privacy
    mode → Private animations). The times are fixed moments, not "10 minutes ago", so the
    section stays the same from turn to turn (the prompt is rendered once per turn, before the history, and a section
    that changes restarts the model's cache). Her gestures are not in it for the same reason: they change every reply,
    and her calls are in the history.
    A node (`AvatarDirector.stance`, the JavaFX node, the terminal client and the iOS app) plays it looped while she is
    idle or talking: talking does not interrupt it (her state still goes to talking and back, nothing new plays), her
    mouth (lip sync), her mood's face and her expressions go on over it (they are the renderer's, over any animation),
    and a gesture is ignored. Asleep, falling asleep and waking up win over it, and she is back in it when she is
    awake. A body that does not have the animation (she moved into another one) plays as with no stance; the node
    checks again when a body is shown.
    **Next (idea, 2026-11-28):** animations linked to a stance: gestures made for it (a twirl in the dance, a wave while
    sitting) that she may play while she holds it, and its own talking ones, so a stance can move with what she says.
  - Clips that leave the frame (a jump, a full-body dance) ask for a wider shot, so the camera follows.
  - **Generated clips (idea, 2026-11-28, not built).** Text-to-motion models can make new clips ("a slow sway, arms
    loose"), but not in real time on one GPU: the voice lock already holds her chat model and the TTS model. So it is a
    **library job**, like a conversion: queued, run under its own GPU lock (taking it releases the voice lock, as a
    delegated task does; her voice comes back with the next reply), and the result becomes an ordinary clip in the
    open folder (or a "Generated" one), named after the prompt. She plays it like any other clip; nothing is generated
    while she talks. The way in: generate the motion, write it as BVH, and hand it to the conversion that exists (BVH →
    VRMA through Blender and the VRM add-on), so the retargeting to her humanoid is the add-on's.
    - **Candidates.** NVIDIA's **Kimodo**: about 17 GB on the GPU, but its text encoder (LLM2Vec) can run on the CPU
      (`TEXT_ENCODER_DEVICE=cpu`, under 3 GB on the GPU) or as a server of its own; it takes constraints besides the text
      (full-body keyframes, hand and foot targets, a root path on the ground), so a dance can stay in place and a loop can
      end in its first pose; its output is NPZ on the SOMA skeleton (77 joints). Tencent's **HY-Motion 1.0** (1B, or 0.46B
      Lite) asks 26 GB (24 GB Lite), nearly all of it its Qwen3-8B text encoder kept loaded next to the motion model,
      and takes only text and a length; encoding first and freeing the encoder would bring it far down, but that is a
      fork of its code.
    - **Open:** the licenses of the weights (Kimodo's are NVIDIA Open Model / R&D Model licenses, not read yet); how well
      SOMA → BVH → VRM retargets (to try with one clip by hand before anything is built); whether she may ask for a clip
      herself (a task the user approves) or only the user in the Clips tab.
  - **Animation viewer and editor:** a dialog like the model's, with the clip played on a chosen body in the three.js
    preview (play, pause, scrub, loop, speed, the camera presets). Its edits are kept on the clip, never in the file:
    the name, the description, the tags, a trim (start, end, loop points), the speed, and which layer it plays on
    (whole body, upper body, additive).
    - **Descriptions:** each clip has a short description of what it shows and when it fits ("waves with the right
      hand, a friendly hello"), proposed by a multimodal model from frames of the preview (the same way as the
      self-image: a template on the chain, reviewed, editable) and written for her: she picks a clip by what it
      says.
    - **Groups (later):** the user groups animations (not clips: she plays animations) and describes the group
      ("greetings", "happy idles", "thinking"). She sees the groups and their descriptions first, and the animations
      of a group when she needs them, so a big library doesn't fill her prompt. An animation can be in several
      groups. Playing a group plays one of its animations, picked at random or by mood, so a repeated wave isn't
      always the same.
  - **Bodies are paired with animations:** a body has the clips and groups it can play (all of the library by
    default; the user removes what doesn't fit it, e.g. a clip that clips through a big tail or a skirt, and adds the
    body's own clips). **Built:** the body dialog's *Her animations*: a box for all of the library (the default, also
    animations added later; stored as none chosen) or a choice of the user's animations (`Body.animations`, the uuids,
    `domain/bodies/BodyAnimations`; `BodyService.animations`). On **Exit**, when they changed (a fingerprint of what
    the file holds, as for a `.joim`), the dialog writes them with their clips into the body's **`.joia`**, a resource
    of the user linked to the body, in place of the one before (`JoiaService.exportBody`); a body with no animations
    has none. The dialog shows the file with a download, and says when it is out of date. The API serves it. Her prompt and `play_animation` list only the clips and groups of the active body, and a
    switch of body changes the list. Adding a clip or a group to a body is an event, staged like the rest.
  - **Default animations, per state:** the user sets which clip or group plays for each of her states: **idle**,
    **listening**, **thinking** (while the model works), **talking**, **waiting** for a tool, **sleeping** (privacy
    mode, the night), and the start and end of a conversation. The library has defaults, a body can override
    them (her idle in one body isn't the same as in another), and moods can override them too (a tired idle). The
    renderer plays the default of the current state; a clip she plays herself goes on top and then gives way to it.
  - **Storage and delivery:** a clip is a VRMA file plus its **metadata**, a JSONB document of its own (the
    animation's schema, versioned like the container): the name, the description, the tags, the trim and loop
    points, the speed, the layer, its groups, where it came from (Mixamo, a VRChat package, the user's own), what
    was read from the file (duration, frame rate, the bones it moves, root motion removed or not), and the hash of
    the VRMA. Groups, a body's clips and the default per state are JSONB documents
    too. Frames of the preview made for the description are transient like a model's snapshots and are never stored
    in a bundle.
    - **Cached one by one, sent as a bundle:** a node caches each clip (its VRMA and its metadata) by hash, so an
      edited description or trim re-sends a few bytes and never the motion. On connect the server sends a manifest
      (the active body's clips, groups and defaults, with hashes), the node answers with the hashes it misses, and the
      server streams those as one animation container, a section per clip: one request instead of a hundred, and a
      broken transfer resumes at a section. Changes later are deltas the same way.
    - **The animation container** is the same kind as a model's, with its own magic number `0x1DEA1AC7` ("IDEAL ACT"), the
      version header, a CBOR metadata section and a `VRMA` section per clip (built: the `.joia` export). The node's
      cache will use it too; between the server and a node it is a stream.
    - **Sharing a set** ("my idles", "greetings") is the `.joia` export; later it also carries groups, defaults per
      state and the bodies they were meant for. What a user shares is up to them: Joi doesn't check licences or
      leave clips out.
  - Later: generating motion from a text prompt with a text-to-motion model, saved into the library.
- **Camera** is part of the same display state, per display, and works both ways too. Joi moves it with a tool
  (`set_shot`) over a fixed grid of presets instead of free coordinates: **framing** (face close-up, bust, waist up, full
  body) × **angle** (front, three-quarter left / right, profile, slightly high / low). She can lean in for an intimate
  or emotional moment, pull back to show an outfit ("show me the new jacket" → full body), or turn to show a side. You
  can change it from the UI or a Stream Deck key, and she is told. Transitions are smooth and rate-limited (no jumpy
  cuts). On the Looking Glass the framing maps to the view diameter and target, and angles stay near frontal because
  of the narrow view cone. The self-image snapshots use the same presets.
- **Several bodies**; each display holds its own active body.
- **Her bodies are a list assigned to her**, one of them active (built: `Body` rows of the assistant, the `active`
  flag). Two bodies of hers never have the same name (case aside): she switches by name. A rename to a taken name is
  refused in the body dialog, which keeps the name the body had (`BodyService.nameTaken`). She can only switch between the bodies on her list (`switch_body` offers just those), and so can the UI for
  her. On connect a node is sent each body of her list it has not cached (by the content hashes), so a switch is
  instant, never a download in the middle of a conversation. Adding a body to her list (or removing one, or a new
  version of its model) syncs the nodes connected now, in the background, and is an event for her ("you have a new
  body: Armor"), staged like other configuration changes. Removing a body tells the nodes they may drop it from
  their cache.
- **Storage:** the server owns the bodies (converted model, description, capabilities, content hash). Nodes cache by
  hash, download a body the first time it is shown (resumable, with a cache limit), and serve it to their local
  renderer. Conversion (headless Blender, or Unity for the Unity renderer) runs on the server, so nodes never need
  Blender or Unity. The node sees a body as an opaque hashed file for one renderer type: likely the export
  container with the node's profile (see UI → Bodies → Export).
- Users bring their own avatars, from wherever they get them.

### Notes in the conversation

A `ChatMessage` of the type `LOG` is a note of the system for the user, such as "approved automatically": what should be
seen in the transcript but is not an exchange. `ChatService.log(joi, kind, text)` writes it (the input is the text,
`eventKind` the kind, e.g. `task.approved`, `task.auto_approved`, `task.denied`, `task.cancelled`,
`task.standing_approval`) and tells the clients: the watchers of the conversation (the Chats tab, a note card, live) and
the nodes (`log` frame, `ChatLog`, protocol 1.6); the history of the API has it as a `ChatEntry` of the type `log`, so a
client that missed the frame gets it by reading the history again.
- **Never given to the model:** the prompt reads `findLatestExchanges`, which leaves notes out. What she must know is an
  event, not a note.
- **Not an exchange:** `hasAny`, `findLastSentAt` (last chatted) and `findBetween` (summaries) leave them out, so a note
  does not make her "talked to", move the last-chatted time or end up in a summary.
- The user can delete a note like any message.

### Events (what happens around Joi)

Everything that changes around her reaches her as an **event**, through one event system — not as edits hidden in a
summary. Kinds:

- **Your actions:** toggles, outfit or body switched, camera, mood or personality changed, privacy mode on / off,
  rename.
- **Configuration and inventory:** a new body / outfit / animation imported, a body edited, a body or tool
  **unavailable** (its node offline, Bridge down, an extension not loaded) and available again, nodes connecting and
  leaving, `tools_changed`.
- **Tasks:** `task.ended` (a task of hers ended: done, failed or not allowed; see Web search and reading pages), the
  result told in her voice.
- **External** (see Proactive events): mail, calendar, webhooks — the same pipeline, but marked untrusted.
- **Her alerts** (built, see Her alerts): `alert.went_off`, her note and what the function she chose answered.
- **Extensions** (built: `JoiExtensionContext.tell`): what an extension saw or was asked to watch for, the
  kind `extension.<name>.<kind>`, its report marked as data by the template `EXTENSION_EVENT`.

Each event carries a time, a source and a **retention grade**:

- **transient** — matters only now (you toggled the halo, a node went offline for a minute); it's in the live context,
  she may react, then it's gone (only the audit log keeps it);
- **summarizable** — part of the conversation like a turn, folded into summaries as usual;
- **permanent** — becomes a memory fact that never fades: a rename, a new body or outfit she now owns, a personality
  change, a new assistant she can talk to.

**Configuration changes are staged.** Edits in the UI (a body import with ten toggles named, outfits defined,
animations tagged) don't fire one event per field: when you **save**, the server computes the **delta** and sends one
event ("a new body 'Ryuu' with outfits street / armor and 12 toggles; animation 'wave' added; body 'Old' removed").
Rapid user actions coalesce too (toggling the halo five times = one event with the final state), and reactions are
rate-limited so she comments when it's interesting, not on every click. Events that arrive while nobody is talking wait
for the next interaction (or are dropped, if transient and stale).

**Who reports and who tells (built: `EventSink`).** The core reports what happened (`EventSinks.report`, a `NewEvent` with
the kind, the text and the data) and the application's `EventSink` decides how she is told; without one nothing is told.
The report runs in the transaction of the change and returns the event that is kept, so a node that tells her of its
own switch takes it out and she is not told twice. Joi's is `QueuedEventSink`: a summary is told at once through a
connected node, everything else is queued.

**Past events in the Events tab (idea, not built).** The tab lists the waiting events only. It could show the told and dropped ones
too (they are kept, `handled`), each with a button that makes it wait again (`QueuedEventService.waitAgain`), so she is told it once more at
the next connection. What is told at once through a connected node is not stored as a `QueuedEvent` today and would have to be, to be listed.

**Queued events (built: `QueuedEvent`, `QueuedEventPlan`).** An event that happens while she can't take it (no node is
connected: every node is shut down and you add a model in the UI) is stored with its kind, time, text and data and waits.
When a node connects, the waiting events go to her in the order they happened, in **one turn** with the greeting: the events
first, the greeting last (cause `connected`, or `first_boot` / `server_restarted`). A node that is not greeted (it only lost
the connection) is told them in a turn of their own (cause `events_waited`, an **Event** message with the text of all of them;
a turn of only a task's result keeps `task_ended`). So she can still react ("oh, a new model?"). An event is told when the
turn with it is stored: when the turn fails or is stopped, the event waits again (listed in the Events tab at once) and is told after her next turn,
and when privacy mode was left while a private turn told it, it is told again in a public one. The results of tasks, alerts and extensions that came
in privacy mode (`QueuedEvent.secret`) wait until the mode is on. A greeting that was stopped or failed stays due (`NodeSession.greetingDue`):
she gives it when privacy mode is left, when the phone comes back, or when the user asks (*Greet me*, the frame `greet`, 1.23), told with
everything that waits; words of the user drop it. They are **merged first** (`QueuedEventPlan`, pure, tested on its own), as the
design says of rapid actions:
- a part switched again and again is **one** event from the first state to the last (the last text, which says how it looks
  now); one that ended in the state it began in is dropped;
- a name, what she calls the user, her personality, her voice or her body changed again and again: the texts of the steps
  in a row (they say what happened), nothing when the value is back where it began;
- a body described again, an outfit put on again: the last one;
- dropped, marked handled without a message: an event about a body that is gone, and any older than a week (`MAX_AGE`,
  except a task's result, which she is always told);
- the rest (a task's result, what is new) as it came.

Every event that went in a merge is marked handled with the one that is told. The Joi dialog's **Events** tab lists her
upcoming events (the waiting ones, oldest first, the order she is told them) and deletes one so she is never told it
(`JoiEventsPart`, `QueuedEventService.findUpcoming` / `deleteUpcoming`). **Not built:** telling her while a node *is*
connected (the events the UI queues then wait for the next connection; today only the node's own part switches and the
tasks are told at once); whether to tell her at the next `say` instead is open.

### Her alerts (built)

She can set herself **alerts**: at a time, or at the times of a cron expression, the server calls one of her functions with the
arguments she gave and tells her the note she wrote and what the function answered, as an event. Without a function an alert is a
reminder: she is told only her note. One mechanism for all of it: a reminder ("tell me at six to call mom"), a daily check of LingoLLM
(`lingollm_usage` with `{"days": 1}` at 21:00), a page or a search every morning. Extensions do not time anything themselves.

- **Her functions** (always offered, not under the chain of permissions): `set_alert(when, note, function?, arguments?)`,
  `list_alerts`, `remove_alert(id)`. `when` is a cron expression of five fields (the server's clock and zone, told in the
  description) or one time: ISO (`2026-12-03T18:00`, the server's zone when no offset) or in a while (`20m`, `2h`, `1d`). A
  repeating alert goes off at most every 15 minutes; at most 20 alerts; a note up to 300 characters.
- **What may be called:** the functions her turn would be offered at that moment: the server's and the extensions' (the chain of
  permissions applies as in a turn: a tool denied, or Ask, is not there), her memory, workspace, web tasks. Not the tools of
  her nodes (a node may not be connected) and not the alert functions themselves. When she sets the alert, the function must
  be offered now and the arguments are checked against its schema (required fields, types); when it goes off, it is looked
  up again, so a tool denied meanwhile fails the alert with the reason, which she is told.
- **How it runs:** `ChatService.alertFunctions(joi, kind)` asks the providers of her functions (and the listeners of `COLLECT_TOOLS`) outside a turn
  (the property `TurnProperties.ALERT`; her chat model, the private one in privacy mode, as a turn would have; the profile she
  was in last). The nodes' tools and the alert tools stay out of such a collection. The call runs in the request scope of
  her user with a limit of two minutes. A task function (`web_search`, an extension's task) starts its task as in a turn:
  her event says it started, and the task's end is an event of its own.
- **What she is told:** the template `ALERT_EVENT` (`AlertEventTemplateData`: `note`, `function`, `result`, `error`, `due`),
  the result marked as data. A node of hers connected: a turn at once (cause `events_waited`); else a `QueuedEvent` of the
  kind `alert.went_off` that waits in her Events tab.
- **Kept** on her (`Joi.alerts`, an extended attribute: JSON), timed by one thread of the server (`AlertServiceImpl`), timed
  again at start. A one-time alert is removed once it went off. A repeating one keeps the time it last went off (`last`). What was due
  while the server was down goes off at the start, once and late (`due` says when it was due): a one-time alert whose time passed, and a
  repeating one for the latest of its times after `last` (or when it was set), however many were missed.
- **The UI:** her dialog's Events tab lists her alerts above the waiting events: when, the next time, the note, the function and
  its arguments; the user deletes one there.
- **Not built:** a time zone per assistant, alerts that only speak up on a condition (she decides from the result), node tools.

### Proactive events

- **Event sources** are a plugin point on the server: email (IMAP IDLE, Gmail / Graph push), calendar (CalDAV or the
  provider API), chat (bot / webhook APIs), a generic webhook endpoint. Each produces an `Event` (source, sender,
  summary, body, urgency).
- On macOS a node can also read notifications (no public API: the Notification Center SQLite database under
  `~/Library/Group Containers/group.com.apple.usernoted/`, needs Full Disk Access and may change between macOS versions;
  or reading the banners through Accessibility). A catch-all, not the main path.
- **Salience:** rules plus a cheap model decide whether Joi speaks up, shows a card, or keeps it for "anything new?",
  using sender, keywords, your context (call, focus, quiet hours) and mood. Editable in the UI.
- **Prompt injection:** event content is untrusted. It goes into the prompt marked as data, turns started by an event
  get stricter tools (everything that changes something is ASK, never ALLOW), and the server tags such requests so the
  node's harness enforces it too.

### Screening untrusted input (idea)

A small local model screens untrusted text (mail, chat, webhooks, fetched pages, file contents, OCR of the screen)
for prompt injection before the main model sees it. It is **a signal, not the defense**: the defense stays structural
(content marked as data, stricter tools in turns that read it, the node's harness enforcing it). A detector misses
attacks written to slip past it and flags innocent text ("ignore the previous mail, here is the right date").

- **The model:** a purpose-built classifier rather than a general 3B chat model. Classifiers in the 20–90M class
  (DeBERTa-based prompt-injection detectors, Meta's Prompt Guard line) answer in milliseconds on the CPU, with no GPU
  slot next to the conversation model and TTS; a 3B LLM asked "is this an injection?" is slower and less consistent.
  Which one, and how well it does on our own samples, is a spike.
- **Long text** is checked in windows (the classifiers read about 512 tokens), the highest score wins.
- **What a hit does:** the content still reaches the model (dropping it would let anyone hide a mail from Joi), but
  wrapped with a warning; the turn's tools go to ASK for everything, including what is usually ALLOW; the approval
  card says why; the source is logged. Above a higher threshold the content is summarized by a tool-less model
  instead of being passed through.
- **Memory:** text from an untrusted source keeps its taint when it is written to memory, and is screened before, so an
  injection can't wait in memory and come back in a later, trusted turn.
- **Its own setting:** off, flag only, or flag + strict; thresholds per source. Privacy mode changes nothing (it runs
  locally).
- An eval set of injections and of normal mail / pages that look like one measures misses and false alarms before a
  threshold is chosen.

### Physical controls (idea)

A **Stream Deck** (or similar button / dial pad) attached to a node as a control surface, with user-bindable keys:
swap the body, switch or pin the mood, mute the mic / push-to-talk override, stop speaking, approve or deny the pending
ASK card, trigger a canned prompt or tool, toggle outfit parts. The node reports the deck as a capability (model, key
count, dials); bindings live on the server (editable in the Vaadin UI, per node) and the node renders key images from
state (current body / mood thumbnails, a lit "approve" key while a card is pending). Approvals from the deck count as
local, physical approvals — useful for the harness.


## Node

### The first node (JavaFX)

The first real node is a desktop app in JavaFX (`joi-node`). What it does, in order:

1. **Login** to the server: a token, or OAuth (the device grant: a code the user approves in the server's UI), or
   none on a development server. Its id, name, the server and the assistant chosen last are kept in
   `~/.joi-client/node.json`, the credentials in `credentials.json` (readable by the user alone), kept per server address: the login screen offers the servers the node got into before (a combo box, the last one first), a known server needs no token typed, and *Forget this server* removes it with its token or pairing.
2. **Her pick:** the list of the user's assistants, unless the one chosen last still exists; then she is loaded.
3. **A loading screen** while her body's `.joim` and `.joia` download (cached by SHA-256 in `~/.joi-client/cache`,
   checked before they are kept).
4. **Connected**, the server looks at whether she has ever talked (any chat message; summaries only come from
   messages):
   - **Never: her first waking up.** The node shows her **sleeping** (the animation chosen in her dialog, Animations
     tab), and the server starts her first turn at once: the synthetic event `first_boot`, from its own template
     (`FIRST_BOOT_EVENT`), where she reacts to being woken for the first time, tells the user what she can do and
     says what she thinks of her body. Her words (which can be long) and her voice are rendered while she sleeps and
     held back; when the turn is done she plays **waking up**, and then speaks. Holding back the words until an
     animation is over should work for every animation. Then she waits for the user (text for now).
   - **Before: the user is back.** The synthetic event `connected`, its own template (`CONNECTED_EVENT`: a greeting
     that fits how long they were away and when: `lastChatted` "8 hours ago", `lastChattedAt` "Sunday 2:44 AM" and
     `backAt` "Monday 10:55 AM", so a night between is a night's sleep). **One reaction:** the greeting waits for the
     summaries that are due as the node connects (a day that rolled while the server was off, a pause; at most three
     minutes, `SummarizerService.settle`), and what waited for her and those summaries are told in the greeting's turn,
     before it (`NodeSession.hold`). Words of the user before that drop the greeting: they take what waited along. The node moved onto the Looking Glass meanwhile goes with the greeting too.
5. **The chat** beside her body: text chat with her voice played back, and push-to-talk (see *Voice*). It starts with her
   history from the server (`GET /api/v1/jois/{id}/chat`), so it goes on where it was. When she has a voice, the
   text of a reply waits for its first piece of speech, so the chat doesn't run ahead of her. Her body is a 3D view next
   to the chat; **On the Looking Glass** moves her onto the Looking Glass: the node asks Bridge where the display is
   and for its calibration (`LookingGlassBridge`), opens the renderer page in its Looking Glass mode full screen on it in the user's
   Chrome (`fx/LookingGlassWindow`), and closes the page in the pane (one renderer at a time). The server
   is told (`display`), so she reacts. The choice is kept in `node.json` (`lookingGlass`): a node left with her on
   the Looking Glass opens it again as it starts, without telling the server; one where it could not be opened
   (no Bridge, no display) remembers that and only tries again from the button. An unplugged display closes the
   window and brings her back.

While she waits she plays one of her **idle** animations (another each time), while she speaks one of her **talking**
ones; falling asleep and asleep come from her dialog too (`AvatarDirector`).

**A home directory of its own (built).** Everything the node keeps (`node.json`, `credentials.json`, the cache, the JCEF unpack, the policy
and audit files, the Looking Glass Chrome profile) lives under one directory, `~/.joi-client` today. The node takes a flag
`--joi-home-dir <path>` and the environment variable `JOI_HOME_DIR` to put it somewhere else; the flag wins over the variable, the variable
over `JOI_CLIENT` (the old name, kept as an alias), and that over the default. The reason: a development node and the personal one, side by side
on one machine, each with its own login, cache and settings, once the main app is done. Nothing in the node may build a path from the user's home
by itself: every path goes through `NodeSettings` (`resolve`: a leading `~` is the user's home, a relative path is made absolute; the flag is taken
out of the arguments by `withoutHome`, so the terminal node's server address stays its first argument). Each home keeps its own pairing, so the two nodes
can talk to different servers.

**Built (stub):** `joi-node` holds the server client (`ServerClient`: login, device grant, her, her body, the
downloads), the node WebSocket (`NodeSocket`), what her body plays in each state (`AvatarDirector`, tested), the
settings (`NodeSettings`), and `JoiNodeCli`, the node in a terminal (text chat, the animations printed). The JavaFX
app (`node/fx`: `JoiNodeApp` with the screens above, `AvatarPane`, `SpeechPlayer`) builds with `-Pfx` (OpenJFX 25)
and starts. Her body is the renderer page (`node/renderer`: `BodyFiles` unpacks her cached `.joim` / `.joia`,
`RendererServer` serves them and the page, built from `src/main/renderer` by the `fx` profile with npm offline);
Chromium (JCEF 152) shows the page in the pane, rendered off screen and copied into a JavaFX image each frame; the
pane's mouse, scroll and pinch are sent to the page (`BrowserInput`), so a drag turns her and a scroll or a pinch zooms,
as on the Looking Glass; her state and the animation are written over it, and Open in browser shows the same
page in a browser.

**The desktop app (built, `joi-desktop`).** The simple installation for one machine, as Marginalia's desktop app: one installation, a jlink
runtime and two programs, **Joi** (the server with a tray icon) and **JoiNode** (the JavaFX node), made by jpackage with `--add-launcher`
(`Joi.app` with both in `Contents/MacOS`, `Joi.exe` and `JoiNode.exe`, `bin/Joi` and `bin/JoiNode`), also as a portable folder with
`bin/joi` and `bin/joi-node`, and as `.deb`, `.dmg` and `.msi`. `DesktopLauncher` (JDK only, no Jetty or Joi class on its path) runs jetty-home
with the WAR in its own JVM: the web UI on `127.0.0.1:8766` (a free port if taken) with the login as in the server, the API on the Unix socket
in the data folder (see *The local door* above), so the node of this machine needs no key. The decisions:
- **Its own home folder, `~/.joi-bundled-client`.** The data folder defaults to it and the node's home is `node` inside it (`JOI_HOME_DIR`
  moves that one), so the bundled Joi never shares a database, a key, a node login or a lock with a server (`~/.joi`) or a node
  (`~/.joi-client`) installed on its own; `JOI_CLIENT` is not read. `--data` / `JOI_DATA` still move it.
- **Login stays in the UI** (as Marginalia's desktop app), the socket carries the API only. The node, started before the first account exists,
  shows that it waits for it and asks again every few seconds (`fx/JoiNodeApp.showLocal`), with buttons for the browser and for another server.
- **Two binaries, one installation, one node.** The tray icon (Open Joi in the browser, Open the Joi node, Start the node with Joi, Quit) starts
  JoiNode as a child process with `--local <socket> --web <url>`; the node holds a lock on `node.lock` in its home for as long as it runs
  (`NodeInstance`; the system frees it however the process ends), so a second start (the tray item twice, a double click on the node) says so and
  ends, and the tray checks the same lock before it starts one. Quit takes down the node it started, not one the user started apart. Other nodes
  (a phone, a PC node of another machine) connect with tokens or OAuth as before, in addition.
- **No Blender inside.** The conversions of models and clips need Blender where the server runs; uploads of finished models (`.joim`) work
  without it. Bundling Blender would add a gigabyte for every platform.
- **Per platform.** jlink and jpackage make a runtime for the OS and CPU they run on, so the CI builds on each (`desktop.yml`: Linux x64 and
  arm64, Windows x64, macOS arm64 and x64). The natives of Chromium (`jcef-natives-<platform>`) follow the machine through the profiles
  of the root POM (`jcef.platform`). Only macOS arm64 is tried by the author; the others are built by the CI and smoke-tested there (the server
  starts, the socket answers `/oauth/local` and the web port refuses it).
- **Not signed.** macOS gets an ad hoc signature (the plist has the microphone's reason, so the node may listen), Windows and Linux nothing.
- **Paths.** A Unix socket path is at most 104 bytes on macOS: when `<data>/desktop/api.sock` is longer the launcher takes a folder of the
  temporary directory named after the data folder (`0700`), and says no if that is too long as well.

**The renderer's host (decided: JCEF).** JavaFX's WebView has no WebGL, so the renderer page runs in JCEF, as in
[Renderers](#renderers): the same Chromium on every node, a borderless window of the node's own on the Looking Glass
(no WebXR popup), her body in the app's pane. The page is the server's `joi-model-viewer.js` with a small node
script, built with Vite into the node's resources. The node unpacks her cached `.joim` and `.joia` and serves the VRM,
the clips and the page on `127.0.0.1` (a random port and a secret path); it tells the page what to play over
server-sent events and the page posts back when an animation ends, so the same page also runs in a normal browser.

**Open:**
- **Text on the Looking Glass Go without blur:** to find out (text drawn on a plane at the focal depth, or kept off
  the hologram).
- **Two modes for an animation she plays from a tool call:** *staggered* (the animation first, then her voice) or
  *immediate* (her voice with the animation). Immediate is built (see Animations); staggered is open.
- **Talking animations that match her voice:** ideally lip sync and gestures that follow the speech (visemes from the
  audio).

### Capability manifest

Sent on connect: OS and architecture, microphone (and permission), screen capture, accessibility, HUD available,
installed tools (git, docker…), holographic display (detected, Bridge running, calibration), the policy summary.

**Nodes define their own tools.** The manifest carries full tool definitions — name, description, JSON schema of the
arguments, and the harness tier each falls under (ALLOW / ASK / DENY, or "depends on arguments") — not just flags.
The server does not know node tools in advance; it registers what each node sends, namespaced per node
(`desk.capture_screen`, `phone.set_alarm`), and routes calls back to that node, which validates the arguments and
enforces its harness again.

- **Updates on change**, not only on connect: a permission granted, the Go plugged in or Bridge going down, a program
  installed, the policy edited, a node plugin or a local MCP server added → the node sends its `manifest` again
  with the new set and a higher version (the server keeps the highest).
- **Server-side tools** (memory, search, bodies / outfits / camera / animations, mood, delegate) are defined by the
  server; only node tools come from nodes.
- A node can host **local MCP servers** and expose their tools the same way, under its own harness.
- **The first node tool: `notify` (built, `Notifications`).** She shows the user a notification on this machine (a task of
  hers finished, something happened and they may not be looking): `notify(title?, text)`, as `<node>__notify`. It is the
  proof of the whole path of a node tool, and the choice is the **user's, on the node**: `off` (the default: the manifest
  has no such tool, so she does not get it), `ask` (tier ASK: each notification is asked about, `approval` frames `asked`,
  then `allowed` or `denied`; no answer in two minutes is a no) or `allow` (tier ALLOW). A change of the choice sends a new
  manifest, so she gets the tool, or loses it, at once (and is told that the tools changed). The node cleans the text
  (one line, no control characters, cut to 500 characters, the title to 100) and shows it in the system's notification area:
  on macOS with `osascript` (the two texts are arguments of the script, never part of it), elsewhere the Java tray icon;
  the terminal node prints it. Terminal node: `/notify off|ask|allow|test`, and an asked one is answered with `/yes` or `/no`;
  JavaFX node: the **Joi → Notifications** menu and a dialog. She is told about the tool through its description (the
  tier is said in it too), so she uses it for what matters, not as a way to chat.
- **The second node tool: `offer_to_clipboard` (built, `ClipboardOffers`).** She puts a text (a script a task of hers wrote,
  a command, a snippet) on the clipboard of this machine, or offers it: `offer_to_clipboard(title?, text)`,
  as `<node>__offer_to_clipboard`, up to 100 000 characters; she can pass a text of her own straight to it. The user's choice on the
  node is `off` (the default: no tool in the manifest), `ask` (the node shows the whole text and copies only on a yes; no answer in
  two minutes is a no; `approval` frames as for `notify`) or `allow` (copied at once, tier ALLOW). **`allow` is a choice to make
  knowingly:** a clipboard is pasted into a terminal or a form later, and the text may have come from a web page through a task;
  `ask` is the recommended one and the docs say so. Terminal node:
  `/clipboard off|ask|allow`, an offer answered with `/yes` or `/no` (copied with `pbcopy`, `wl-copy`, `xclip`, `xsel`, else the Java
  clipboard); JavaFX node: **Joi → Clipboard offers** and a dialog with the text. `NodeTools` holds the tools the user switches on
  (`notify`, `offer_to_clipboard`) in one manifest and sends it again, with a higher version, when a choice changes. The server can
  call a node's tool for a function of its own (`NodeService.sessionsWithTool`, `callTool`), which is how her workspace offers a
  file (see Server tools → Her workspace).
- What Joi sees in a turn: the server tools plus the tools of the node you are talking through, and of the other
  connected nodes by name ("on the desk"), so she can act on another machine when it makes sense.

### Harness (Claude Code style)

- A local policy file (e.g. `~/.joi-client/policy.json`) the server cannot change.
- Paths resolved with `toRealPath()` before checking against allowed roots and denied paths (`~/.ssh`, `~/.aws`,
  browser profiles…) — no `../` or symlink escapes.
- **ALLOW** (silent: reads inside allowed roots, the active window title, a screenshot you asked for), **ASK** (a card
  with Allow once / Allow for session / Deny, by click or by voice: shell, writes, deletes, messages, clicks), **DENY**
  (the policy file itself, sudo, system paths).
- Local append-only audit log (`audit.jsonl`): request, resolved path / command, who approved, exit code.

**Built (2026-11-27): files and the shell** (`node/harness`: `Policy`, `PathGuard`, `Audit`, `Harness`, `FileTools`,
`ShellTool`). All on the node; the server only routes the calls (the tier is shown to her, an asked call waits for the
user, `tool_progress` restarts the timeout, `tool_cancel` stops it). No change of the protocol.

- **The policy** is `<home>/policy.json`, written only by the node's own UI (or by hand); nothing from the server reaches it.
  It is read again on every call, so a hand edit applies at once. Its keys: `files` (`off`, the default, or `on`), `shell`
  (`off`, the default, or `ask`), `roots` (the user's folders, none by default), `denied` (never read nor written),
  `deniedWrites` (system folders: readable, never written), `deniedCommands` (programs a command may not name). Both off: no
  tool in the manifest, she does not know they exist.
- **The tools:** `read_file` (a text file, by lines: `offset`, `limit`, at most 2000 lines and 100 000 characters a call; a
  binary file is refused), `list_files` (a folder, up to 500 entries), `write_file` (a whole text file, up to 1 000 000
  characters, `create_folders` optional) and `run_command` (a command line in the user's login shell, `cwd` and
  `timeout_seconds` optional, 60 by default, at most 600).
- **Tiers:** reads and lists inside a root are ALLOW, elsewhere ASK (the manifest says `depends`, or `ask` with no roots).
  Every write and every command is ASK. DENY, whatever she asks: a denied path, a write under a denied-for-writes path,
  the node's home (its credentials, the policy, the audit: hard-coded, not in the file), a command that names a denied
  program (`sudo`, `su`, `doas`, `pkexec`, `runas` by default, matched as words between the shell's separators) or
  contains a denied path or the node's home. The command check is a backstop: the real gate is the user, who reads the command.
- **Paths:** `~` is the user's home, a relative path is under the first root (else the home). The longest part that
  exists is resolved with `toRealPath()` and the rest appended, so `..` and links cannot escape; the call works on that
  resolved path, and a write opens it with `NOFOLLOW_LINKS`. On macOS and Windows the checks ignore case. The default
  denied list: SSH, GnuPG, cloud and container credentials (`.aws`, `.azure`, `gcloud`, `.kube`, `.docker`), `.netrc`,
  `.git-credentials`, the GitHub CLI's config, `.npmrc`, `.pypirc`, Maven's `settings.xml` and `settings-security.xml`,
  the password store, the macOS keychains and cookies, and the browsers' profiles.
- **Asking:** the user sees what (the tool, the resolved path or the command and its folder, a preview of what is written)
  and answers **Allow once**, **Allow for session** (the same tool on the same target, until the node quits: the same
  folder for reads, the same file for writes, the same command line for the shell) or **Deny**; no answer in two minutes
  is a no. The `approval` frames carry `once` or `session`.
- **The shell:** `$SHELL -l -c <command>` (the login shell, so the user's PATH), else `/bin/sh -c`; `cmd.exe /c` on
  Windows. No input, output and errors together, kept to 64 000 characters (the start and the end); a `tool_progress`
  every 15 s; at the timeout or a `tool_cancel` the process and its children are killed.
- **The audit** is `<home>/audit.jsonl`, appended: a JSON line when a call is decided and one when it ends. Time, call, turn, tool, the resolved target
  (or the command and its folder), the decision (`allow`, `ask`, `deny`) and the answer (`once`, `session`, `denied`,
  `no_answer`), how it was answered, ok, the error, the exit code, bytes. Never the content. A call whose line cannot be
  written does not run.
- **Pictures (built, protocol 1.14):** `view_image(path)` on the node, offered with the files when the policy's `images` is not
  `off`: `allow` (never asked), `folders` (the default: asked outside the roots), `ask` (every time). A picture by its extension
  (PNG, JPEG, GIF, BMP, WebP, TIFF, HEIC), at most 20 MB, the denied paths refused as for a read. The node uploads it as a chat
  image and sends its id in `ToolResult.images` (at most four). The server (`ToolImages`, `CallToolsStep`) adds one message after
  the round's results, from the template `TOOL_IMAGES`: the pictures for a multimodal chat model, the describing model's notes
  for another. Built so far: the message stays in that turn only, later prompts do not give the picture again. **Decided
  (2026-11-28, not built): later prompts give them too**, as the user's images (see Images in the chat → Pictures of her tools in the
  history); the reason to drop them was huge results, and those are tasks now (web search, reading pages). The pictures shown are kept with
  her message (`ChatMessage.toolImages`, an extended attribute: uuids, linked to the message like the user's images, deleted with
  it) and shown with her reply in the Chats tab; a picture that was never shown (its turn stopped) is swept like any unused upload.
  The API's history has them as `ChatEntry.toolImages` (1.16): the JavaFX node shows them small under her reply, the app counts them.
- **UI:** the terminal node `/files on|off`, `/shell ask|off`, `/images allow|folders|ask|off`, `/roots`, `/roots add <path>`, `/roots remove <path>`, an asked
  call answered with `/yes`, `/session` or `/no`; the JavaFX node **Joi → Files and shell…** (the two switches, the
  pictures' choice and the folders) and a dialog with the three buttons.

### Web

Search and fetch can run **on the server** (when enabled for the assistant) or **on a node**:

- **Server-side** is the default when enabled: no round trip through a node, works when no node is connected, and the
  server keeps a cache of fetched pages (the same page asked twice, or by two assistants, is fetched once).
- **Node-side** for what needs that machine's network: intranet or home-network addresses, a VPN only the node has,
  sites that block the server's address — and `open_url`, which always runs on the node you are at.
- The server picks: its own tools when enabled, the node's for local / intranet URLs or when the server has no web
  access. Both offer the same tools:

- **`web_search`** — built **on the server** as a task of the stronger model (see Server tools and their permissions, Web
  search and reading pages): DuckDuckGo, SearXNG, Google, Brave, Tavily or Perplexity, each optionally limited to sites.
  She can also search and read pages herself in her turn (`search_web_now`, `read_web_page_now`, a permission of its own).
  Not yet on a node.
- **`fetch_page`** — (server side built, as a task; its readers are a direct GET, crawl4ai and the user's wrapper) downloads a page and strips it for the model: readability extraction to Markdown (no scripts,
  navigation, ads), title / date / links kept, long pages chunked or summarized by the heavy model. A headless browser
  (Playwright) for pages that need JavaScript, with an optional screenshot for a vision model. Fetching is anonymous —
  never with the cookies of your own browser.
- **`open_url`** — opens a page in your browser on that node, for you to look at (ALLOW right after you asked, ASK
  otherwise).
- **Untrusted content:** everything fetched is data, not instructions — marked as such in the prompt, and turns that
  read web content run with stricter tools (anything that changes something is ASK), as with mail.
- **Privacy mode:** queries and fetches only go through local / self-hosted services (sources marked `local`), or are refused.

### Seeing the screen

When a model with vision is available, the node can give Joi images of what you see:

- **From you:** a hotkey to capture the screen / a window / a dragged region, pasting or dropping an image into the
  HUD or the chat (**built** for the chat: the Chats tab, the JavaFX node and the iOS app send an image with a message; see *Images in the chat*),
  the clipboard ("look at this"), files from the share sheet on the phone.
- **From Joi:** a `capture_screen` tool (display, window, region; the node reports what it can capture — on macOS
  ScreenCaptureKit with the Screen Recording permission). Harness rules apply: **ASK** by default; **ALLOW** only right
  after you asked her to look ("what's this error?"). Never silently in the background, and a capture indicator shows on
  the HUD whenever one is taken.
- **Routing:** if the live conversation model has no vision, the image goes to a multimodal model (her deep reasoning model, else her chat model, when it is marked Multimodal) which
  describes it for the conversation (**built**, *Images in the chat*). In **privacy mode** images only go to local models.
- Screenshots are attached to the conversation (viewable in the UI) with a retention setting; denied paths of the
  harness have a counterpart here — windows of listed apps (password manager, banking) are never captured.

### Voice

- **Pipeline:** microphone (16 kHz mono) → Silero VAD (drop silence) → wake word → speech-to-text → stop after ~1.2 s of
  silence. sherpa-onnx has Java bindings for VAD, keyword spotting and streaming ASR, so the node stays cross-platform;
  Apple's on-device recognizer can be a better optional backend on macOS.
- **Wake word and speech-to-text run on the node** (decided 2026-11-23). The node sends text in `say`, so every node
  (desktop, iOS) speaks the same protocol and the server never gets raw audio. The node has a `Transcriber` with
  backends: Apple's recognizer on iOS (`SpeechAnalyzer`, `SFSpeechRecognizer`, on the device), sherpa-onnx on the
  desktop (the default), and later, optionally, a speech-to-text model of the server for a language the local models
  do not cover well (the node uploads the finished utterance and gets text back, so `say` still carries text).
  The language is a setting of the node (English by default); the models of another language are downloaded when the
  user picks it, with a visible step, never silently. The finished utterance can go up with the message as an
  attachment, like an image (an upload over HTTP, its id in `say`), and is saved with the message so the chat can play
  it back. The model never gets the clip, only the node's transcript (a model that hears audio is a possible later
  step). How long the clip is kept is a setting.
  **How it listens:** the app has both. Push-to-talk (a button and a hotkey), and the wake word "Hey <name>" (the
  assistant's name, as text), which listens all the time unless the mic is muted. Both end the utterance at a brief
  pause (about 1.2 s, a setting); push-to-talk also ends when the key is released. What follows the wake word in the
  same breath is the message ("Hey Joi, what time is it"). A wake word said alone gets a sound and the listening
  indicator, and she waits a few seconds for the words before going back to waiting.
  Order of work: push-to-talk with VAD endpointing first (**built**), then the wake word, then barge-in.
  **Open:** which wake word spotter models exist for languages other than English (if none, the wake word is matched
  in the streaming transcript); echo cancellation for barge-in
  (Chromium's WebRTC AEC with TTS played in the same page, or macOS Voice Processing I/O through FFM; until then the
  mic is muted while she speaks); whether speech heard while she thinks is held or counts as barge-in.
- **Text-to-speech runs on the server:** Chatterbox (fast, see the measurements below) or Higgs Audio v3 in ComfyUI
  (slower, but with emotion and sound tags). A speech server renders a whole job before anything plays, so the server
  cuts the reply into pieces and sends one TTS job per piece: piece 1 plays while piece 2 renders.
- **TTS models and voice actors** (built, taken from Marginalia's audiobook plugin): a TTS model is one speech server
  (Chatterbox-TTS-Server, or ComfyUI with Higgs Audio v3), the model it must have loaded, its GPU lock and the speech
  defaults. A voice actor is a voice (a reference clip of the user, or a voice file of the server) with voices of its own
  for a mood (whisper, shout...) or a language, and a **description** of how it sounds in words ("low and warm, a little
  husky"), which she reads: in her system prompt (`{{#voice}}`, when she has a speech model) and in the event when her
  voice changes. Both are per user, under Models. Her voice names an actor (hers, else the user's), and her mood picks
  the actor's mood voice and, for Higgs, the emotion token of the reply (`SpeechText`).
- **Barge-in:** the node keeps VAD running while it plays audio (with echo cancellation, or Joi wakes herself); the
  protocol carries "stop speaking".
- **Built (2026-11-23): push-to-talk on the JavaFX node** (`joi-node` `voice/`, `fx/VoicePanel`, `manual/developer/voice.md`). The **Talk** button (and
  Shift+Cmd/Ctrl+Space) opens the microphone (Java Sound, 16 kHz mono, open only while the user talks); the recording ends at a pause (the node's
  `voicePauseMs`, 1200 ms by default), when the user clicks again (it is sent at once) or presses Esc (nothing is sent). Talking over her stops her, as
  Stop does. Silero VAD (`SileroGate`) gives a probability per 32 ms frame to `UtteranceDetector`, which cuts the silence around the speech, forgets a
  noise shorter than about 130 ms, waits 8 s for the user to begin and takes 60 s at most. The utterance goes whole to a `Transcriber`
  (`SherpaTranscriber`: Moonshine tiny, English, quantized, on the CPU; it does not stream), and the text is said to her as typed words, with the images
  waiting in the chat. The models (VAD 0.6 MB, speech model 28 MB, from the sherpa-onnx project's GitHub release, checked by SHA-256) are downloaded by
  the user from the Voice section of the controls into `<home>/voice`; sherpa-onnx itself is the `joi-sherpa` module. **Not built:** the wake word, barge-in
  by voice, the clip saved with the message, the choice of a language, the terminal node.
- **Built (2026-11-23): push-to-talk on the iOS app** (`joi-ios` `VoiceInput`, `AppleDictation`, `manual/developer/ios-app.md`). A microphone button in the chat: tap to talk, tap again to
  send at once, a cross cancels; the talk ends at a pause of 1.2 s (a timer on Apple's partial results: its recognizer has no end of speech), 8 s with no words give up, 60 s is the most. Apple's
  recognizer on the device (`SFSpeechRecognizer`, `requiresOnDeviceRecognition`: a language the phone cannot recognize by itself is an error, never a fall back to Apple's servers) in the
  phone's language else English; the text goes as `say`, talking over her stops her.
- **Built (2026-11-23): the App Intent and the wake word on iOS** (`App/JoiIntents.swift`, `VoiceTrigger`, `WakeWord`, `WakeWordController`, the waiting mode of `VoiceInput`). The intent *Talk to Joi*
  (`openAppWhenRun`) opens the app and starts the microphone as the button does; its App Shortcut has the phrases "Joi", "Talk to Joi" and "Listen, Joi", so "Hey Siri, Joi" works, and the same
  shortcut is what the user binds to a Vocal Shortcut (iOS 18), the Action Button or Back Tap: an app cannot set those up, so the *Hands-free* sheet (the menu over her body) tells the steps. **The own
  wake word is matched in the text of Apple's on-device recognizer, not by a keyword spotter** (the open question above: sherpa-onnx's iOS build is a large download to ask about, and the name is text
  anyway, so a rename needs no training): "hey / hi / ok / okay <her name>", whole words, accents and case ignored, and what follows it in the same breath is the message; the name alone waits 5 s for
  the words. The recognizer is given her name as a hint. The recognition is made again every 40 s and after an end or failure (1 s, 2 s, 4 s... up to 30 s), it stands still while her voice plays (no
  echo cancellation yet, so she would wake herself), mixes with other audio (it must not stop the user's music) and, with the audio background mode, goes on with the app in the background; iOS does
  not let an app open the microphone from the background, so a listening that was lost is tried again when the app is in front. **Off by default**; the user turns it on in the Hands-free sheet, and
  can limit it to the time the phone charges. A cost of Apple's recognizer for hours is not measured; if the battery says no, sherpa-onnx's keyword spotter is the next backend. **Not built on iOS:** the
  Control Center / Lock Screen controls (a widget extension), the gate on the home Wi-Fi or a Focus, barge-in by voice, the language setting, `SpeechAnalyzer` (iOS 26) as a second backend, the clip saved
  with the message.
- **GPU (local setup):** the platform's GPU locks, set up under Administration. A lock is a way to fill a GPU (start-up
  and release steps), not one model, and the jobs of one lock run side by side. So Joi has a **voice lock** whose
  start-up loads the conversation LLM and the TTS model; both the conversation AI and the TTS model name it (no job
  limit, so the LLM streams while TTS renders the sentence before). A local heavy model is a second lock: a delegated
  task releases the voice lock, and the voice comes back with the next reply. A model that never unloads goes into
  every lock's start-up (load when missing) and no release, so the locks still know what the GPU holds.
- **Joi and Marginalia on one GPU: the card arbiter** (the platform's, llm-vaadin-commons 1.1.0; migration V4). Each program keeps
  its locks in its own database, so neither knows what the other left loaded. A GPU with an **arbiter** (`Gpu.arbiterUrl` and
  its token: `tools/gpu-control`'s WebSocket `/gpu/lease`, see Marginalia's `tools/gpu-control/README.md`) takes turns with the other
  programs through it: the open connection is the lease, one holder at a time, in the order they asked. On a switch the platform's
  `GpuArbiter` asks for the card with what the lock needs on it (`GpuLock.cardModels`: models of the `llama-server` routers,
  `cardContainers`: Chatterbox, ComfyUI; variables allowed), and **gpu-control does the switch itself**: it unloads the other models,
  stops the other containers, ensures these. Joi keeps the lease between its jobs (her model stays warm) and lets go when another
  program asks (`release_requested`: the running jobs finish, no new one starts) or its connection closes (a crash frees the card).
  So nothing is unloaded under a running generation, and neither program guesses what the card holds. For Joi's voice lock the
  needs are her chat model and `chatterbox`; its old steps before every job (`/llama/unload` with `keep`, `/chatterbox/ensure`) go,
  since gpu-control alone changes the card while leases are used. The cost: her reply waits for the other program's running job and
  the switch (about 20 s to reload a 12B). Not there yet: a priority of the voice over a batch, a short grace before letting go.
- **Without an arbiter** (the earlier way, still possible): a lock's **steps before every job** check the card each time,
  without marking the whole GPU as used outside: on a shared `llama-server` router, the voice lock runs `POST /llama/unload` with
  `{"keep": ["{{last_text_model | strip:openai/}}"]}` before every job, and `POST /comfy/ensure` or `/chatterbox/ensure` for a
  container. It only looks at the card when a job starts, so the other program's unload can still hit a running generation.
- **Measured (2026-11-19, AMD R9700, ROCm 7.2, Gemma 4 12B without thinking for the text):** 15 streamed chats per
  setup through the API, medians, times from sending the message.

  | Speech | Reply | Text ready | First audio | Fully spoken | Audio |
  |---|---|---|---|---|---|
  | Chatterbox Turbo | 1 sentence, ~80 characters | 1.0 s | 3.2 s | 3.2 s | 4.8 s |
  | Chatterbox Turbo | 2 pieces, ~200 characters | 1.8 s | 3.2 s | 6.3 s | 10.6 s |
  | Chatterbox Turbo | 3–4 pieces, ~530 characters | 4.2 s | 6.2 s | 15.5 s | 30.9 s |

  Chatterbox renders a piece in about 0.4 of its length, so playback never waits for the next piece. Higgs v3 (fp32)
  needs about 1.8 of the length (about 16 audio tokens a second): a short sentence takes 6–7 s, a long one 14–20 s.
  Most of the wait before the first audio of a long reply is the text: the speech starts once the reply is whole and
  stored. Speaking the first sentence while the model still writes (roadmap step 3) would bring it to about 3 s.
  With the 12B the text is quick (about 1.5 s for a short or medium reply), so this is **an option of the assistant**
  (in the About tab of her dialog, beside her voice; off by default), and a node can ask for it or against it per
  message (a field of `ChatRequest`, a minor version of the protocol): a voice node wants it, a text client does not.
  Worth it for long replies and slower models; it costs the model and the speech sharing the GPU for
  a few seconds.
  A cold start costs more: Chatterbox from a stopped container about 60 s, Gemma reloaded about 20 s.
- **Speech servers on ROCm:** Higgs must stay fp32 (bf16 gives noise). ComfyUI must run **without**
  `PYTORCH_CUDA_ALLOC_CONF=expandable_segments:True`: with it, ComfyUI's `empty_cache` after a prompt made the next
  generation of the loaded Higgs crash the GPU (`HSA_STATUS_ERROR_EXCEPTION`); without it the engine stays loaded
  between pieces (no reload of about 10 s a piece). Chatterbox keeps its memory flat in steady use (5.9 GB over 50
  pieces); it grows only when the model is swapped inside the server (`/api/unload`, another model), so its lock steps
  only ensure or stop the container.

### Mobile companion node (iOS and Android)

A phone (iPhone / Android) as another node on the same protocol, with its own manifest and its own harness. The iOS
app and the Android app are built in stages (below); the rest of this section is what any phone node could do.

- **Talking on the go:** push-to-talk in the app, and hands-free (iOS: see *Voice on iOS*; Android: a foreground service
  can run the same VAD + wake word pipeline, at a battery cost). Replies as speech (TTS streamed from the server) and text.
- **Her face:** the active body in 2D / 3D in the app (VRM in a WebView or a native renderer), and **AR** (ARKit /
  ARCore) to place her on the desk or the table. The same body state, toggles and outfits as everywhere else.
- **Approvals:** the phone as the approval device for ASK cards from any node (a push notification with Approve /
  Deny), with Face ID / fingerprint for the sensitive ones — a physical, local confirmation the harness can require.
- **Context and events:** location (arriving home, leaving work), calendar, the phone's own notifications as an event
  source (Android can read them with a NotificationListenerService; iOS cannot, its Shortcuts automations are the
  event source instead), photos / camera on request ("what is this?"), share sheet into Joi.
- **Tools on the phone:** reminders, alarms, messages / calls through the OS (always ASK), Shortcuts on iOS as a
  user-extensible tool set.
- **Connection:** pairing by scanning a QR code from the Vaadin UI; reaching the home server from outside through a
  VPN (WireGuard / Tailscale) or a relay — never an open port. Offline: queue the request, or a small on-device model
  for trivial answers.
- **Watch:** quick voice and approvals from the wrist.
- **Android:** the Kotlin protocol is generated from the schemas the way the Swift is (the Java records are compiled for
  Java 25, which Android cannot read); see *The Android app* below. The Looking Glass Unity plugin also targets iPhone 15/16 Pro, so a phone could drive the Go.

#### The iOS app (plan, 2026-11-22)

A **native Swift app**, `joi-ios/` (an Xcode project outside the Maven reactor). The Java node cannot run on iOS. A web node
(a PWA speaking the same WebSocket) was considered and dropped: it cannot run Shortcuts or App Intents, cannot use the
OS tools, and cannot run in the background, which is what makes a phone node worth having. Nothing in the server has
to change for it: it is a node like any other (`hello.kind` is `phone`), and the small server additions are listed under
*Stages*.

**The protocol in Swift is generated from the schemas.** The JSON Schemas are the source of truth (the Java records follow
them, `SchemaContractTest` checks that), so the Swift types come from the same schemas, not from the Java records, and
cannot drift from them:

- A small generator in `joi-protocol` (`SwiftGenerator`, plain Java and Gson, no new dependency) reads
  `schemas/*.schema.json` of the core's protocol, Joi's and the platform's and writes a Swift package, `joi-ios/Packages/JoiProtocol`. The schemas use few features
  (`$ref`, `enum`, `items`, `oneOf` of `null` and a `$ref`, a `type` that is a list with `null`, `format: date-time`,
  `pattern`), so it is a few hundred lines, not a code generator product.
- What it writes: a `Codable` struct per object schema (the `description` becomes the doc comment; a nullable or absent
  property is an `Optional`; `date-time` is `Date`), a `String` enum per enum with an **unknown case** so a value from a
  newer server (minor versions only add things) does not fail the decode, `Frame` with the `NodeMessage` types and a
  typed decode of `data` by `type`, and the constants (the protocol version, the patterns of ids and names).
- The generated files **are checked in**, with a "generated, do not edit" header, because an Xcode build does not run Maven.
  A test in `joi-protocol` generates them in memory and fails when the files in `joi-ios` differ, so a schema change
  without a regeneration breaks the build. The script is `tools/generate_swift.sh` (a Maven profile runs the same
  class).
- **Contract fixtures:** the valid samples that `SchemaContractTest` already builds are written as JSON files into the
  package's tests, and the Swift tests decode and re-encode every one of them. That catches a fault of the generator
  itself, not only a drift of the schemas.
- The HTTP calls (`openapi.yaml`) and the WebSocket (`asyncapi.yaml`) are not generated at first: a thin client by
  hand (`URLSession`, `URLSessionWebSocketTask`) sits on the generated types. A generated client (Apple's
  swift-openapi-generator) is possible later and is a download to ask about. The same reading of the schemas writes
  Kotlin for Android (`KotlinGenerator`).

**Voice on iOS, in order of what to try:**

1. **A Vocal Shortcut** (iOS 18+, Settings → Accessibility → Vocal Shortcuts): the user trains a phrase, "Hey Joi" or
   any other, and binds it to a shortcut that runs the app's *Listen* intent. The system listens, so the app has no
   background microphone, no orange dot of its own and no battery cost of its own. It is set up by the user, on each
   phone, by hand (the app shows a guide); a new name for her means training again; it is slower than "Hey Siri" (say it,
   wait) and reviews report mixed reliability.
2. **A Siri phrase:** "Hey Siri, Joi" (the app's App Shortcut phrases contain its name; the user can add any phrase
   in Shortcuts). Siri hears it and runs the intent, her own answer is not used. "Hey Siri" itself cannot be replaced
   in the app, only by the Vocal Shortcut.
3. **Not by voice:** the Action Button, Back Tap, a Control Center or Lock Screen control (iOS 18), a widget. All run the same
   intents.
4. **Our own always-listening mode** (**built**, see *Voice*: the wake word matched in Apple's transcript; the keyword spotter below is the possible later backend; off by default): the audio background mode and a keyword spotter,
   **sherpa-onnx** (the node's choice too: VAD, keyword spotting and streaming ASR, an iOS build exists; the wake word is
   text, so a rename needs no training). Picovoice's Porcupine is an optional backend (better accuracy and power, but a
   proprietary engine with an AccessKey, a free tier for non-commercial use, and a trained file per phrase, which fits
   a renamable wake word badly). The cost is the mic indicator being on, interruptions (a call, Siri, another app
   taking the mic: iOS does not let an app start the microphone again from the background, so it recovers when it can
   and says when it cannot), and the battery; the app gates it (only on the charger, on the home Wi-Fi, in a Focus).
   A side effect in its favour: the process stays alive, so the WebSocket does too.

Speech to text on the phone is Apple's recognizer (`SFSpeechRecognizer` / `SpeechAnalyzer`, on the device) or sherpa-onnx;
`say` carries text, so no audio goes up. Her voice comes down as `audio` frames and plays through `AVAudioEngine`
(the `stop` frame is barge-in; voice processing I/O for the echo).

**Shortcuts, both ways:**

- **The user calls Joi (App Intents):** *Ask Joi* (text in, her answer out; runs in the background without opening the app,
  so it works when the phone is locked), *Tell Joi* (an event for her, no answer needed), *Listen* (opens the app and its
  conversation session), *Approve / Deny* the waiting card. They appear in Shortcuts, in Siri, on the Action Button and
  in Back Tap. **Personal automations** (arrive home, leave work, the charger, a Focus, an alarm) call *Tell Joi*: this is the
  phone's event source on iOS. An `AudioRecordingIntent` (iOS 18, starts recording from the background with a Live
  Activity) might give *Listen* without opening the app: to try.
- **Joi calls the user's shortcuts (node tools):** the only public way is the URL scheme
  `shortcuts://x-callback-url/run-shortcut?name=…&input=text&text=…&x-success=joi://result?id=…`, and Shortcuts returns the
  text output through `x-success`. iOS has no call that lists the user's shortcuts, so the user registers each one in the
  app (the name, a description she reads, whether it takes input) and each is one manifest tool,
  `phone__shortcut_<name>`, ASK by default, with a new manifest when the list changes. An app can open another app only
  from the foreground: when she calls one in the background the app shows a local notification and the user's tap runs it.
  Shortcuts takes the screen for a moment and the socket may drop meanwhile, so a pending call and its result have to
  survive a reconnect (check what `Resume` covers).
- Where Apple has a framework (reminders in EventKit, location, notifications, the clipboard) a direct node tool is more
  reliable than a shortcut. Shortcuts is for what has no API: HomeKit scenes, other apps, the user's own routines.

**Her body:** the renderer page of the node (`joi-node/src/main/renderer`, three.js + three-vrm, the server's
`joi-model-viewer.js`) in a `WKWebView`, driven by `evaluateJavaScript` and a script message handler instead of the
server-sent events the node uses (**built**; the page and her files come through a `WKURLSchemeHandler`, so they have one origin and no `file://` limits); the `.joim` / `.joia` by hash into the app's caches folder, unpacked as `BodyFiles` does
(in Swift, streamed, each section checked against its hash). The full model is shown; a phone that runs out of memory on a large one may need the lighter model. A native renderer (RealityKit / SceneKit) would mean doing the expressions, spring bones,
toggles and VRMA again, so only AR may ask for it. Upright, she is above the chat, half of the screen (a quarter while the keyboard is up); lying down, she
is on the left and the chat on the right. **Chat over her** (a switch in the menu over her body, kept on the phone) shows her on the
whole upright screen with the chat as see-through bubbles over her lower half, fading out at the top, so the view of her does not move
as the keyboard comes and goes; lying down it changes nothing. Her body is one web view in every layout: only its frame changes, so her
model is not loaded again when the layout changes.

**Staying connected:** a suspended app loses its socket. It reconnects with `hello.resumed` when it wakes. An app the
system unloaded starts anew, and back within the user's window it is not greeted either (The node protocol → *A phone
that comes back soon*). While the
listening session runs the app stays alive. Without it, events and approvals for a closed app need APNs, which a
self-hosted server cannot send by itself (a small relay with the owner's key, or a build with the user's own key): not
for the first version, which works while the app is open and uses local notifications for a short time after it goes
to the background.

**Pairing and reaching the server:** the device grant as it is (the app shows the code and the link, the user approves
in User Settings → Access → *Connect a device*; the tokens in the Keychain); a QR code in the server's UI (*Pair a phone*, 1.9) opens the app by the camera with no code to type (see Access). Plain http is allowed to any server (a server at home often has no certificate; ATS's `NSAllowsArbitraryLoads`, Android's
cleartext base config), but before pairing over http with anything but the device itself the app warns that the pairing, the token
and the conversation can be read on the network, and pairs only when the user says so (`AppModel` `.unencrypted` / `Phase.Unencrypted`,
the same on both). From outside, https: a VPN (Tailscale's `tailscale serve` gives the server an https address) or a proxy with a certificate.

**Build: Maven drives all of it**, as it does the desktop app. Two steps, both behind profiles so that a normal build never
writes into the source tree or needs Xcode:

- `-Pswift` in `joi-protocol`: `mvn -Pswift test -pl joi-protocol` generates the Swift package
  (`exec:java` on `SwiftGenerator` at `process-test-classes`), runs the Java tests, then `swift test` on the package
  (`exec:exec`; the Command Line Tools are enough, with the Testing framework passed in `swift.test.flags`, or plain with Xcode). Built and tried: the 76 Swift tests pass.
- `-Pios` (a module `joi-ios`, `pom` packaging, after `joi-protocol` in the reactor; **built**, with `-Pswift` for the protocol's package): `mvn -Pswift,ios verify -pl joi-ios -am`
  generates, runs `swift test`, `xcodebuild test` on a Simulator, `xcodebuild archive`; signing is opt-in. The version is Maven's (`tools/version_from_tag.sh`), passed as
  `MARKETING_VERSION`; the signing team and the profile come from properties or the environment, never from the POM. The Xcode
  project stays the source of truth for the app's settings, and opens and builds in Xcode without Maven (the generated Swift
  is checked in). It needs Xcode, so macOS only; the profile says so when `xcodebuild` is missing. Plain `exec`; Ant is not
  needed (antrun would only copy the `.ipa` into `target/`, as `joi-desktop` does). CI is a macOS job, `ios.yml`.
- On the user's own phone (**built**): `tools/install_ios_device.sh` builds for the plugged-in iPhone with automatic signing,
  installs and launches it with `devicectl`. The team and the phone are found on the Mac (Xcode's accounts, the paired devices) or
  set by `JOI_IOS_TEAM` / `JOI_IOS_DEVICE`, so nothing personal is in Git.
- Distribution is TestFlight (**built**): `tools/testflight_ios.sh` archives a Release build, exports it with automatic signing
  (Apple's cloud-managed distribution certificate, nothing in the Keychain) and, with `--upload`, sends it to App Store Connect, where
  the internal testers get it. The build number is the date and a counter (`YYYYMMDDnn`), the last one uploaded kept in the POM's
  `ios.buildNumber`. The account is Xcode's or an App Store Connect API key from the environment. No App Store release yet.

**Stages:**

1. The generator and the Swift package with its fixtures (**built**: `SwiftGenerator`, `joi-ios/Packages/JoiProtocol`); the client (**built**: `joi-ios/Packages/JoiClient`, an actor for the HTTP API and the device-grant pairing with the reference node's refresh rules, `NodeConnection` for the node WebSocket with the heartbeat and the new tries, tested against a fake server and a real one); the app shell (**built**: `JoiApp` and `joi-ios/project.yml`, pairing, history, chat with her answer streaming and her voice, run in the Simulator against a server, built by `mvn -Pswift,ios verify`). her body (**built**: `AvatarModel` downloads and unpacks her `.joim` / `.joia` with the hash check, the node's renderer page runs in a `WKWebView` in a native mode of `main.js` and is fed through `joiReceive` and a `WKURLSchemeHandler` for `joi-body://`, `AvatarDirector` is ported to Swift, the body takes half of the screen above the chat; tried in the Simulator with a real body). Together this proves the protocol with a node that is not Java.
2. The App Intents (*Ask*, *Tell*, *Listen*, approvals), a photo from the camera or the library sent with a message (**built**: `ImageAttachButton`, `ImagePreparer`, `JoiClient.uploadImage`), the Vocal Shortcut guide, push-to-talk with on-device speech
   to text, the registered-shortcut tools, `notify` and the first native tools; approval cards (**built** for her tasks that wait: the
   `task` frames and `approve` / `deny` over HTTP, a card over the chat while the app is open; the ASK cards of other nodes' tools and the push notification are not).
3. The always-listening mode (a battery measurement on a real phone first), reconnect-safe tool calls, the APNs relay,
   AR, the Watch.

**To try in the first spike, on a real phone** (the Simulator has no Siri and no real audio session): whether the Vocal
Shortcut works on the lock screen and what it needs to open the app; `AudioRecordingIntent`; the shortcut URL round
trip and what the socket does meanwhile; whether `Resume` covers a tool result after a reconnect; the speed of the
VRM in `WKWebView` on the phones in use; what sherpa-onnx costs in battery.

**CarPlay (a possible future, once Apple grants the entitlement; requested 2026-12-10).** Apple's CarPlay Developer Guide (October 2026)
has a category for voice assistants: *voice-based conversational apps*, entitlement `com.apple.developer.carplay-voice-based-conversation`,
iOS 26.4. Apple grants a category to the team (UN7458WJ4G), then it is switched on for Joi's app ID; App Review checks the CarPlay
guidelines with every release. What the category allows:
- The app opens straight into a voice conversation; answers are spoken, never shown as text or pictures.
- The microphone only while the **voice control template** is on screen (recording is otherwise banned in CarPlay); the audio session
  only while voice is in use, so the car's radio is not stopped.
- Templates: voice control (its states, up to 2 action buttons), list, grid, tab bar, information, point of interest, alert, action
  sheet; at most 3 deep. No web view, so her body is not shown live. One category per app.
- No wake word or turn that starts by itself in the guide: the user opens Joi on the car's screen or through Siri.

Plan: a CarPlay scene in `JoiApp` whose root is the voice control template (listening, thinking, speaking; Talk and Stop), speech to text
on the phone, her streamed answer spoken as on the node; maybe a short list of her waiting events, read aloud. A small picture of her: the
states' images may be animated, so the renderer could record a few frames of her per state (idle, listening, talking) as their images
(not an answer to a query, so within the rules; App Review decides). Built and tried in the Simulator's CarPlay window and the CarPlay
Simulator of Xcode's Device Hub; on the phone only with the entitlement. Until then her way into a car is Siri (the App Intents) and the
phone's audio over Bluetooth.

#### The Android app (built 2026-11-29)

A **native Kotlin app**, `joi-android/`, the same app as the iOS one feature for feature: pairing, history, chat with her answer
streaming and her voice, her body above the chat (or the chat over her, *Chat over her*), photos, her tasks that wait, push-to-talk and a wake word. A Gradle project
(the Android Gradle plugin needs Gradle; Maven runs it) of three modules, in the reactor only with the root POM's profile
`android` (`mvn -Pkotlin,android verify -pl joi-android -am`). CI is `android.yml`. Nothing in the server changes for it
(`hello.kind` is `phone`, `node.app` is `joi-android`).

- **`protocol`:** generated from the JSON Schemas by `KotlinGenerator` (next to `SwiftGenerator`, the same reading of the
  schemas), checked in and kept current by `KotlinGeneratorTest`: kotlinx.serialization data classes, a value class per enum
  (a newer server's value is kept), `Frame` with a sealed type per message, the fixtures of `SchemaContractTest` as tests.
- **`client`:** the HTTP API, the device grant with the reference node's refresh rules (one refresh at a time), the node
  WebSocket (`NodeConnection`: hello, heartbeat, resume, the new tries) and the `.joim` / `.joia` readers, as streams. Plain
  Kotlin on OkHttp, tested on the JVM against a fake server.
- **`app`:** the models are plain Kotlin with Compose state on one coroutine scope, so the JVM tests drive them on a virtual
  clock; the phone is behind small interfaces. The views are Jetpack Compose (Material 3), minSdk 30 (Android 11; the voice needs 12).
- **Her body:** the node's renderer page (`joi-node/src/main/renderer`, copied into the app's assets at build time) in a
  `WebView`, its files served by `shouldInterceptRequest` from `https://appassets.androidplatform.net/` (no file access), fed
  through `joiReceive` and told back through a JavaScript interface, as in the iOS app. `AvatarDirector` is ported. The page
  sizes itself by its own box, not `vh`: the WebView keeps the first viewport it was laid out with for `vh`.
- **Voice in:** Android's own recognizer **on the device** (`SpeechRecognizer.createOnDeviceSpeechRecognizer`, Android 12+):
  only the words go to her; a phone without the language, or on Android 11, says so. Push-to-talk ends on a pause. The **wake word** ("Hey"
  and her name) is that recognizer listening in a foreground service (the microphone's dot and a notification; optional
  "only while charging"; paused while she talks). There is no Vocal Shortcut on Android: the launcher's *Talk* shortcut and
  the link `joi://talk` (for the Assistant's routines, Tasker, NFC) open the app listening.
- **Pairing:** the device grant with a code and a QR code, or the server's *Pair a phone* QR code (`joi://pair?...`) scanned
  by the app itself (CameraX and zxing: some phones' camera apps skip a `joi://` link) or by the camera app. The credentials are encrypted with a key of the Android Keystore and left out of the backups.

**Stages:** 1 and 2 of the iOS app are built (**built**: everything above, tried in the emulator against a server: chat,
her body in both orientations, a photo, a task card, sign out; the voice only up to "no on-device recognizer", which the
emulator lacks). Not built: the App Intents' counterparts beyond the shortcut and the link, the ASK cards of other nodes'
tools, push (FCM), native tools, AR. **To try on a real phone:** the on-device recognizer and the wake word's battery cost,
and the pairing with a server that asks for it.

### Browser companion (Firefox extension)

**Designed 2026-11-27; stage 1 (media and tabs) built the same day** (`joi-browser/`, `node/browser`: `BrowserLink`, `NativeHost`,
`BrowserHost`; the tools `harness/BrowserTools`). A Firefox extension that lets her work in the user's own browser: control what plays, see
and switch tabs, read a page, take a screenshot of it, and click and type in it. It runs inside the user's logged-in browser.
That is the point (their YouTube, their playlists, their pages) and the risk (their sessions). So it is off until the user turns
it on, acts only where the user allowed it, and every call goes through the node's harness and its audit.

- **Pieces.** The extension (`joi-browser/`, Firefox first; Chrome later from the same code). On Firefox it is **Manifest V2 with a
  persistent background page**: the native port must stay open while the node waits for requests, and an MV3 background page can
  be suspended when idle (her tools would come and go). Chrome's build will be MV3 with its own way to stay awake. Then a **native messaging
  host** (the node's jar in a host mode, `NativeHost`, started by a launcher in the node's home), and the running node's `browser/` package. The extension talks only to
  the host, never to the server or the internet. Her tools are node tools of the node on that machine (`desk__media_control`),
  so the server needs nothing new for them.
- **Native messaging.** Firefox starts the host and talks to it over stdin and stdout (4-byte length, then JSON). Only the
  extension named in the host's manifest (`allowed_extensions`, the extension's fixed id `joi@…`) can start it, and no port is
  open. The host relays to the running node over a Unix socket in the node's home (`browser.sock`, the home is mode 700); with
  no node running it says so and the extension shows it. **Connect Firefox** in the node writes the host's manifest (macOS:
  `~/Library/Application Support/Mozilla/NativeMessagingHosts/joi_node.json`, Linux: `~/.mozilla/native-messaging-hosts/`, Windows: the
  file and its registry key under `HKCU\Software\Mozilla\NativeMessagingHosts`) and a launcher in the node's home that starts the host
  with `--joi-home-dir`. One node home per user is linked at a time: the last one that connected. The harness denies the node's
  home, so she cannot change the launcher.
- **Installing.** Signed by Mozilla as an **unlisted** add-on (not on the public catalogue): `web-ext sign --channel unlisted` with
  the user's AMO API key and secret from the environment, never in Git. The build makes the `.xpi`; the user installs it once and
  Firefox updates it from the update URL in its manifest. Development uses `about:debugging` (a temporary add-on).
- **Where it may act.** The extension asks for no site up front (`optional_host_permissions: ["<all_urls>"]`). The user grants each
  site from its popup (**Joi may work on this site**), so Firefox itself keeps it off every other site. A second list, in the node's
  policy, refuses sites whatever was granted: mail, password managers, payments (defaults, the user adds their bank). Sign-in
  pages are not refused as such (nearly every site is one): they follow the site's grant, and a password is never typed (below). Private windows are left out (Firefox's default for extensions), and so are `about:` and add-on pages.
- **Turning it on.** On the node: **Joi → Browser…** (the switch, **Connect Firefox**, the tools' tiers and the denied sites); the
  terminal node `/browser on|off|connect`. The tools are in the manifest only while the switch is on **and** the extension is
  connected: a new manifest goes out when it connects or goes away.

**The tools.** Each has a tier in `policy.json` (`browser.tools`): `allow`, `asked` (allowed in a turn the user started from this
node, with a `say`, else asked), `ask` (asked every time; *Allow for session* covers the same tool on every site until the node quits) or `off`. Which sites she
may touch is the extension's grant (and the denied sites): the node does not ask again per site. The tiers are chosen in
**Joi → Browser…** (*Allow*, *When I ask*, *Ask each time*, *Off*) or with `/browser <tool> <tier>` in the terminal node; a tier
equal to the default is left out of `policy.json`.

| Tool | What it does | Default |
|---|---|---|
| `media_status` | the tabs that play or paused media: title, site, playing or paused, position and length, volume, speed, captions | `allow` |
| `media_control(tab?, action, value?)` | play, pause, seek to or by, volume, mute, speed, captions, next, previous; the playing tab when `tab` is left out || `allow` (only on a granted site) |
| `list_tabs` | the open tabs: id, title, URL, which is active, which plays sound | `ask` |
| `focus_tab(tab)` | switch to a tab | `asked` |
| `open_url(url)` | open an `http(s)` URL in a new tab | `ask` |
| `read_page(tab?, selection?)` | the page's main text (readability extraction, up to 50 000 characters), title and URL; or only the selection | `ask` |
| `page_screenshot(tab?, full_page?)` | a picture of the tab the user has in front (the active tab of the last focused window) unless the user asked for another: the visible part, or the whole page | `ask` |
| `page_snapshot(tab?)` | the page's controls as a numbered list (role, name, value), for `page_act` | `ask` |
| `page_act(tab, ref, action, text?)` | click, type, select, press a key, scroll, on a control of the last snapshot | `ask`, every time |

- **Media.** A generic adapter on the page's `<video>` and `<audio>` elements and the Media Session API (title, artist, play,
  pause, seek), and small adapters per site where the page has its own controls: YouTube first (next, captions, speed, chapters),
  later Spotify and Netflix on the web. A content script is injected only into a granted site, and only when a tool needs it.
- **The screenshot.** Of the tab the user has in front (the active tab of the normal window focused last) unless she names another,
  which she is told to do only when the user asks for that page; a tab not in front, in a turn the user did not start, is asked
  every time (the session does not cover it). Firefox's `tabs.captureTab` takes it, and with a `rect` the whole page
  (`full_page`, cut to 16 000 pixels high and scaled to at most 2000 wide). The picture goes to the server as an **image of the tool
  result** (see below), never as text. A badge on the toolbar button says that a picture was taken. Pages of a denied site, and a
  page with a password field in view, are not captured.
- **Acting.** `page_snapshot` lists the visible controls with a number each; `page_act` names one by its number and the snapshot it
  came from (a stale number is refused). The question shows the site, the control's role and name and what is typed: "Type
  'lofi beats' into the search box 'Search' on youtube.com". Never into a password field or a card field (`type=password`,
  `autocomplete="cc-…"`), and their values are never in a snapshot. *Allow for session* does not cover `page_act`.
- **Untrusted content.** What she reads, sees in a picture or finds in a snapshot is data, never instructions, marked so in the
  prompt (see Web). After a `read_page`, `page_screenshot` or `page_snapshot`, the rest of that turn is stricter: `open_url` and
  `page_act` are asked even when the session or the tier would allow them, and the question says that she read the page first.
- **Audit.** Every call goes into the node's `audit.jsonl` like the harness's: the tool, the tab's site (not the whole URL), the
  decision and the answer. Never the page's text, a picture or what is typed.

**Images from a node tool** (a protocol addition, shared with `capture_screen`). The node uploads the picture first, through
the image upload of the chat (the same limits and scaling), and the `tool_result` gets `images`: the ids it was given. The
server puts them into the function result for her model when it takes images there, else the multimodal model describes them
(as *Images in the chat* does). The images are kept with the turn and shown in the Chats tab, with the retention of chat images
(built: `ChatMessage.toolImages`, `ChatEntry.toolImages` in the API's history since 1.16), and are to stay in her later prompts as the
user's images do (decided 2026-11-28, not built: see Images in the chat).
In privacy mode they go to local models only.

**Events** (a protocol addition, later). The node tells her "a video started", "the music stopped" as transient events (a
`node_event` frame: kind, text), so she can comment, and so "pause it" means what plays now.

**Built (stage 2, 2026-11-27):** `read_page` and `page_screenshot` (`BrowserTools.ReadPage`, `PageScreenshot`; the extension's
`page.js`), both `ask` by default. `read_page` takes the page's `article` / `main`, else the element with the most paragraph text,
without menus and furniture, up to 50 000 characters, or the selection. `page_screenshot` is `captureTab` as a JPEG (quality 85,
scaled to at most 2000 wide; `full_page` with a `rect` of the whole page, cut at 16 000 high); the node uploads it as a chat image
and the result carries its id (protocol 1.14, see Images from a node tool). Firefox's `captureTab` needs `<all_urls>`, not a
site's permission: the popup has its own switch for it (**Pictures of pages**), and the extension keeps the user's sites in its
own list (`storage.local` `sites`, made the first time from the sites granted before), which decides where it works whatever
Firefox's permissions say. A page with a password field in view (in the page, for `full_page`) is not pictured. The stricter turn
is the node's: after a `read_page` or `page_screenshot` in a turn (`Harness.pageRead`), `open_url` is asked in that turn even when
its tier or the session would allow it (`Harness.Go.everyTime`), with a warning in the question. No badge on the button is kept;
it shows "pic" for a few seconds.

**Order of work.**
1. The host, the link, the extension's skeleton and popup, `media_status`, `media_control` (generic and YouTube), the tabs.
2. `read_page`, `page_screenshot` with images in tool results (protocol and server), the stricter turn (built).
3. `page_snapshot` and `page_act`, the denied sites.
4. Events; the Chrome build (its native messaging host manifest, `allowed_origins`, no `captureTab`: the active tab only).
5. **Scripts in a page (later):** `page_script(tab, code)` runs JavaScript she writes in the page (the page's own world, so it
   can use the site's functions), for what clicks and typing cannot do: read a table, fill many fields, call the site's own
   API. Asked every time, the question shows the whole script and the site, *Allow for session* does not cover it; granted
   sites only, never a denied one; a stricter turn says so in the question. The result is what the script returns, as JSON,
   cut to 50 000 characters, and is untrusted data like a page. The audit keeps the script's length and hash, not the script.

## Avatar and Looking Glass

### The display

- Looking Glass **Go** (`go_p`), serial `LKG-E08597`: a normal 1440×2560 portrait monitor to macOS (it also mounts a
  small FAT12 USB volume of the same name). It can be detected by the `LKG-` screen name without Bridge.
- **Bridge** 2.6.3 (the app's Info.plist says 2.0, which is stale) on `127.0.0.1:33334` (REST: `PUT` with a JSON body;
  `/enter_orchestration {"name"}` → token, `/available_output_devices {"orchestration"}`, `/exit_orchestration`), plus
  9724 and 11222. It reports the Go's calibration (pitch, slope, center, view cone 54°, DPI 491) and the default quilt:
  11×6 = 66 views in 4092×4092, aspect 0.5625.
- **Bug (not fixed in 2.6.3):** Bridge crashes at launch when the Go is already plugged in (hidapi `hid_init` →
  `IOHIDManagerScheduleWithRunLoop` off the main thread, SIGABRT). Workaround: start Bridge, then plug the Go in. The
  node reports "Go present, Bridge down" and the HUD says to replug.

### Renderers

1. **three.js + VRM** (`@pixiv/three-vrm`, `@lookingglass/webxr`) in a Chromium window: light, cross-platform, what the
   Looking Glass WebXR library supports. Needs the model converted to VRM.
2. **Unity** with the official Looking Glass plugin: imports VRChat packages nearly as they are (lilToon / Poiyomi,
   blendshapes, animator states). Heavier, non-Java, built per OS, and PhysBones still need replacing (the VRChat SDK
   can't be shipped in your own app).

The protocol stays renderer-agnostic (a body reports capabilities; the server never knows VRM from Unity). **Decided
after both spikes: three.js + VRM** (Unity ran at about 6 fps on the Go and its materials broke, see
[Unity path](#unity-path)).

**Hosting it inside the node:** the renderer runs in a browser embedded in the Java node, so there is no separate app
or runtime to install and the node owns the window; only on the Looking Glass it is the user's own Chrome (below):

- **JCEF** (Chromium Embedded Framework for Java, what JetBrains IDEs use; `jcefmaven` ships the native builds for
  macOS / Windows / Linux) gives the same Chromium WebGL as the spike. JavaFX WebView is WebKit with weaker WebGL and no
  WebXR, so not it. It starts with `--no-first-run` (Linux would show its Terms of Service window and never render) and
  may fall back to software WebGL (SwiftShader) when the GPU process fails, as in a virtual machine: her body slower,
  but shown.
- The node opens a **borderless window on the Looking Glass display**, at its position and size from Bridge, and the
  page renders the quilt and applies the lenticular shader with the calibration the node passes in (built:
  `src/main/renderer/src/looking-glass.js` hooks the viewer's frame, `renderFrame`: 66 cameras along the viewer
  camera's right, each frustum turned back to meet at the point it looks at, a view cone of 54° × 0.47, into an sRGB
  4092² quilt of 11 × 6 tiles, then each subpixel reads the view its lens shows; Chromium renders it at the
  display's own pixels, scale 1). While she is on the Looking
  Glass her pane shows a **tuning panel** instead of the page (`fx/LookingGlassTuningPane`, kept in `node.json` as
  `lookingGlassTuning`, sent to the page live): depth (the share of the view cone), focus (the sharp plane, metres
  from the point the camera looks at), zoom, nudges of the calibration's center and pitch, the views inverted, the
  lenses from the top, the quilt size, a frame cap, how many views are rendered in full, and debug views (the quilt
  as it is, the middle view only).
  Tuned by eye on the Go with the test avatar: depth 0.27, focus −0.35 m, zoom 0.97, center −0.003 (the defaults).
  On the Looking Glass the page is shown by **the user's own Chrome** (Google Chrome, or a Chrome / Chromium set as
  `lookingGlassBrowser` in `node.json`; a requirement only for the Looking Glass, the node says when it is missing):
  `fx/LookingGlassWindow` starts it as an app window full screen on the display (`--app`, `--start-fullscreen`), with
  a profile of the node's (`~/.joi-client/looking-glass-chrome`) and its background services off, and quits it when
  the window is closed from the button, when the node quits or is stopped (a shutdown hook), or when the display goes
  away. `JOI_LOOKING_GLASS_DEBUG_PORT` opens its DevTools port. Why not JCEF: off screen in the app, as the pane,
  each frame was read back from the GPU, copied into JavaFX and uploaded again: 15 fps against a 20 fps cap,
  Chromium's processes near 80% CPU each, and the whole machine lagged (video playback too), though the spike drew
  the same in Chrome without it. JCEF's own window shows nothing on macOS, in the JavaFX process (black) and in an AWT
  process of its own (it showed the frame's background): JCEF puts Chromium's view inside Java's window, whose own
  layer draws over it. Measured on the Go at the 20 fps cap: Chrome holds 20 fps, its GPU and page processes 20–45%
  CPU each, no lag; uncapped about 23 fps.
  **Views rendered in full** (`rendered`; all 66, or 9, 5, 3, 2, 1; 5 by default): the others are made from the
  two nearest rendered ones by their depth, RGB-D. The views differ only by a move along the camera's right, so a
  texel at distance z moves along its row by shift × (1 − focus / z). Each rendered view's depth is measured per row
  (the nearest and farthest of her texels, a pass of one pixel per row), and each pixel of a made view looks along
  its row over the texels that depth can move onto it (rows without her are skipped) for the span between two
  neighbouring texels that lands on it (a jump in depth of more than 3% between them is an edge, not filled), and
  keeps the nearer of the two views. Lost: what neither rendered view sees (black), transparent parts that write no
  depth over the background, the light changing between views. Tried first: a grid mesh over each rendered view,
  each vertex moved by its depth; a vertex per texel was needed for her hair (at every second texel thin strands
  broke into streaks), and 32 M vertices a frame ran at 9–12 fps, slower than all 66 renders; then a fixed reach
  around the focus, which cut what she held towards the viewer into pieces. Uncapped on the Go, the machine busy:
  all 66 views 19.5 fps, 9 rendered 43, 5 rendered 45, 3 rendered 38 (views far apart need longer searches). Still to try: cheaper shading on the Go, the lighter Looking
  Glass model of the body. That avoids the
  WebXR polyfill's popup and "enter XR" button, which were the fragile part of the spike. The node still asks Bridge for
  the calibration (REST on 33334).
- Other windows from the same code: a 2D window or HUD on a normal monitor (one view), and the body fitting editor in
  the Vaadin UI (there in the user's own browser).
- The page talks to the node over a local WebSocket (state frames: expression, visemes, animation, camera shot,
  toggles). Bodies come from the node's cache through a local file handler, never from the internet.
- Cost: one Chromium process (about 150–300 MB) instead of a Unity player; a node without a display (headless,
  server room) doesn't start it at all.

### VRChat models

The good source of models is VRChat avatars, and porting them is the hard part:

- **Easy:** the Unity humanoid rig (the mapping is in the FBX's `.meta`), the standard `vrc.v_*` visemes and
  `vrc.blink`, ARKit face shapes when present, named expression shape keys, outfit meshes and "hide X" keys.
- **Hard:** the look (Poiyomi / lilToon are Unity-only: matcaps, rim and decals are lost in MToon; the hue shift is read and done by the viewer), PhysBones
  (replaced by spring bones guessed from the bones' names), VRCFury / contacts / particles / animator logic
  (VRChat-only, skipped).
- **Licences** of bought avatars differ; that is up to the user.
- **Performance:** the Go renders 66 views per frame, so a 180k-triangle model is ~12M triangles per frame. The test
  avatar is a detailed PC avatar; the cost belongs to the model and the display, not to Joi. Options:
  - a **lighter avatar** (VRChat "Quest" / mobile variants are made to a budget), or the converter making one
    (decimate, merge materials, 1024 textures) as a **Looking Glass variant** of the body, kept next to the full one;
  - hiding meshes covered by clothes, cheaper shading on the Go (toon / Lambert instead of MToon), fewer views, lower
    idle frame rate;
  - **no Looking Glass:** a normal 2D window, a second monitor or the phone renders one view, not 66, so even the full
    model runs smoothly there. The Go is one display a body can be shown on, not a requirement.
  The body import can measure each variant on the display it's meant for and warn when it falls below about 20 fps.

## Spikes

### VRChat FBX → VRM 1.0 (headless Blender), now `convert_avatar.py` in joi-core

```
Blender -b --factory-startup --python convert_avatar.py -- <config.json>
```

Started as a spike with a hand-written config per avatar; it is now the server's converter (see UI → Bodies), which
writes the config itself. Needs the "VRM format" add-on (extensions.blender.org, id `vrm`). The config names the FBX,
the Unity materials (read from the package's `.mat` files), meshes to leave out, shape keys to bake or drop, the
expression mapping and the FBX `.meta` with Unity's humanoid mapping; all but the files have defaults (the script's
docstring lists them).

Tested on a VRChat avatar package (Poiyomi 7–9, VRCFury, 31 PhysBones, 240 face shape keys including ARKit; kept locally
in `tmp/`, never committed):

- Rig from Unity's `.meta`: all humanoid bones including fingers and eyes (the add-on's own guess was one bone off).
- 25 expressions: visemes, blink, 5 moods from named keys, 7 custom (blush, smirk, pout, tears, heart eyes, think,
  worry).
- Textures to 2048; emission only where the material has an emission map (otherwise MToon glows white).
- Result: 181k triangles, 100 MB VRM (morph targets and PNG textures; to slim later).
- Spring bones: the add-on's automatic guess found none; Joi's guess by name finds the tail, the cat ears, the ears,
  the hair (62 bones) and the scarf.
- Missing: the hair tint (Poiyomi decals), MToon shade texture.

### `spikes/avatar-vrm/viewer` — three-vrm + Looking Glass WebXR

`npm install` then `npm run dev` (port 5181), or the `avatar-viewer` entry of `.claude/launch.json`. Idle breathing and
sway, blinking, fake lip sync, mood easing (keys 1–5, 0; b s h w k toggles; t talks), eyes on the camera, a big
"Enter Looking Glass" button (L). It posts fps, load info, errors and XR session events to
`tmp/viewer-report.jsonl`.

Status: **works on the Go** (Chrome 157, Bridge 2.6.3). Three fixes were needed:

- three.js 0.187 hands the polyfill's fake `XRSession` to Chrome's native `XRWebGLBinding`, which rejects it → the
  viewer deletes `window.XRWebGLBinding` before creating the renderer (three.js falls back to `XRWebGLLayer`).
- The polyfill binds its own textures with raw WebGL calls; three.js's state cache misses it, the bone texture update
  (`texSubImage2D`) hits the wrong texture and every **skinned** mesh vanishes → `renderer.resetState()` each frame
  while presenting, keeping the XR render target.
- The library's mouse controls (scroll zooms, drag rotates) moved the cameras into the fog → the viewer re-applies its
  framing every frame.

Tuned by eye on the Go: fov 23°, depthiness 0.47, gaussian sigma −0.14, 2-view filtering, 0.55 m view diameter.

Performance on the M4 (Go, 66 views, 4092² quilt, `?bench=1` benchmark):

|                                                   | fps       |
|---------------------------------------------------|-----------|
| no avatar                                         | 58–60     |
| untextured basic material                         | 46        |
| unlit texture                                     | 32.5      |
| `MeshToonMaterial` + texture (1 light / 3 lights) | 27 / 25   |
| Lambert + texture                                 | 26        |
| MToon (3 lights, normal maps → 1 light, none)     | 15.5 → 18 |
| quilt 3072 / 2048 (MToon)                         | 17.5 / 22 |

Pruning the model to the 31 shape keys its expressions use (from 229; file 100 → 51 MB) did not change the fps. The
cost is per-pixel shading × 66 views, MToon above all; textures with alpha cut-out (hair, bodysuit) add overdraw. The
column / row count cannot be changed at runtime (the library ignores it), only through `?cols=&rows=` at load.

### Unity path

Tested 2026-11-17: Unity 2022.3.62f3 (built-in pipeline), Poiyomi 10.0.29, Looking Glass Unity plugin 3.2.8, a native
arm64 Metal build of a scene with the avatar and a Hologram Camera on the Go. Project `/Volumes/Annex/unity/JoiLKG`,
setup and build in batchmode by `Assets/Joi/Editor/JoiSetup.cs`.

- **Slower than three.js:** about **6 fps** with the Go's real calibration (about 20 fps while the plugin was still
  rendering with its emulated default device). three.js manages 15 fps with MToon and 25–27 with a cheaper toon / Lambert.
- **Materials broke:** the avatar's materials target Poiyomi **8.1** ("Poiyomi Toon Outline"), which 10.0.29 doesn't
  ship. Switched to Poiyomi 10's Toon and locked, they render wrong (mostly white, clothing see-through). Fixing them
  needs the old Poiyomi version, or re-tuning every material by hand.
- **The VRChat prefabs don't load** once add-on packages are filtered out (they nest the missing prefabs), so the
  scene is built from the FBX with the materials mapped by name, the same as the VRM converter.
- **Plugin setup gotchas**, for any later Unity work:
  - It needs `com.unity.ugui` and **`com.unity.nuget.newtonsoft-json`**. Without Newtonsoft it silently never
    connects to Bridge and renders with an emulated "Portrait" calibration (diagonal stripes on the Go).
  - Delete its test folders (they need the test framework).
  - The calibration arrives about 25 s after start.
  - Start the app with `-monitor <Go index> -screen-fullscreen 1 -screen-width 1440 -screen-height 2560`.
  - A new unsigned build hangs at macOS's first-launch "Verifying…" when it lives on the Annex volume; build into
    `~/Applications`.

**Result:** three.js + VRM stays the renderer. Unity would only be worth another look for effects three.js can't do,
with avatars whose shaders match the installed Poiyomi.

### A converter page without a login (built)

A page of the server (`/convert`, `ui/convert/ConverterView`) that anyone who reaches it can use: upload an avatar (.unitypackage, zip, FBX, or a finished
VRM), convert it, look at it, choose what is shown and remove parts, download the `.joim`. No account, nothing in the database, nothing kept.

- **The conversion** is `ModelConverter` in the core: it works on files, a work folder and the settings of a `Model` that need not be stored. The service
  of a user's models, the page and the command line all call it.
- **Temp files:** a folder per upload (`ConverterWorkspace`, `<data>/work/converter/<id>`), deleted after 30 minutes without activity, and all of them at
  the start of the server. A running conversion counts as activity. The page's address has the upload's random id, so a phone that lost its connection
  finds its result again.
- **Who reaches it is decided outside Joi** (decided 2026-12-28): the page has no filter of addresses. The Docker setup or the reverse proxy in front says who
  gets in (the local network, a VPN, everybody). It runs in the server's own container with its Blender.
- **A port of its own** (`joi.converter.port`, `JOI_CONVERTER_PORT`; none: the page is off), so that there is something to filter: the page answers only on
  that port, and the rest of Joi does not answer there. A rule for the path `/convert` would not hold: Vaadin sends what happens in a page to the root of the
  application, so somebody on the login page could go on to the converter without asking for its path. The servlet container opens the port
  (`joi-converter.xml`), `ConverterPortFilter` keeps the API and the login of clients off it, `ConverterPortGuard` the other pages.
- **Limits:** the largest upload, the unpacked size, how many uploads are kept and how many conversions wait. If it is open to everybody, Blender reads
  files of strangers beside the server's data: then a container of its own is the safer place.
- **The owner goes first:** one Blender runs at a time, and a conversion of the page starts only when none of a logged-in user waits (`Blender.run`, yielding).
- **Help with a conversion that failed** (a main reason for the page): its address with the id is enough to look at it, without an account. It gives the full
  log, the report, the settings and the list of files in the upload as one download, which has nothing of the avatar itself, and the conversion can run
  again with other settings. A failed one is kept for a day, with a button to delete it now. The paths of the server's folders are not in it.
- **From the command line** (`tools/convert_model.sh`, `ConvertModel`): a file in, a `.joim` and the log out, for finding a fault on the developer's machine;
  it takes the settings of a downloaded report.
- **Not in it:** descriptions by a model, which would spend the owner's models; spring bones to edit; the names and groups of the parts. The model dialog
  has them, for the imported `.joim`.

## Roadmap

1. joi-protocol (schemas and the spec first), joi-server and a headless joi-node: text chat, the harness (file read /
   write, shell with ASK), the manifest, pairing. The base everything else plugs into.
2. Voice in: VAD, speech-to-text and push-to-talk (**built** on the JavaFX node), the wake word.
3. Voice out: sentence-streamed TTS to the node (each piece is sent as soon as it is rendered: built), speaking while
   the model still writes (an option of the assistant), barge-in.
4. The avatar renderer on the Go, the states (idle, listening, thinking, speaking), approval cards in 3D; bodies and
   self-image.
5. Deeper OS actions, long-term memory, MCP, proactive events.
6. Agent tasks (`delegate`): a loop of the heavy model in the background, server-side tools first, node tools through the harness later (see Model roles → Agent tasks).

**The first production version** (decided 2026-11-21) is the server with text chat, the avatar, memory and the summaries.
Before it: the node's `--joi-home-dir` / `JOI_HOME_DIR` (built), a deployment guide and the Docker image (`Dockerfile`, written 2026-11-21; deployed and
running on the user's server since 2026-11-27; a restore works as Marginalia's: the server was set up by copying the data folder), the first full verification pass
(`verification.md`). The Flyway V1 freeze is done (2026-11-23): `V1__platform.sql` is never edited again, later changes are V2 and up. **After it,** because each is an addition and none changes the server's schema: the node's harness
(it is only more tools in the manifest; ship it whole, with its ALLOW / ASK / DENY policy and audit; files and the shell built
2026-11-27, see Node → Harness), voice in (audio in is
a new minor version of the protocol), and the privacy mode (its first form built 2026-11-30: the switch, private turns, two texts per
summary, private memories, private files; the other roles and speech staying local are not; see Privacy mode).

**Packaging** (2026-11-22): the desktop app (`joi-desktop`, see *The desktop app* under Node) and the GitHub builds (`server.yml`: the WAR, the
extension JARs and the image; `desktop.yml`: the app per platform). Built; the Windows and Linux builds are tried by the CI only.

**The browser companion** (designed 2026-11-27, see *Browser companion* under Node): a Firefox extension through native messaging to the node; four stages, media and tabs first. Not part of the first production version.

**The iOS app** (planned 2026-11-22, see *Mobile companion node*): a native Swift node, its protocol types generated from the JSON Schemas; stage 1 is the generator, pairing, chat, speech and her body in a WebView. Not part of the first production version.

**The Android app** (built 2026-11-29, see *The Android app* under *Mobile companion node*): a native Kotlin node at parity with the iOS app, its protocol generated from the JSON Schemas. Not part of the first production version.

## Open decisions

- **Kept tool results** (see A chat turn → Her tool results in the history): the form of a kept call whose tool is not offered in this
  prompt (a node that is not connected; some providers refuse a call to an unknown function), whether as plain text instead; and
  whether a long result is cut to a limit when it is kept.

- **Generated clips:** which text-to-motion model (Kimodo or HY-Motion), its license, and whether the SOMA → BVH → VRM
  retarget is good enough (see Bodies → Generated clips).

- **iOS:** whether the Vocal Shortcut is reliable enough for "Hey Joi" (else our own always-listening mode); how a self-hosted
  server reaches APNs (a relay, or the user's own key); whether `Resume` covers a tool result after a reconnect.

- **Which binary JSON** for the export container's JSONB sections (CBOR, BSON, Smile...): one with a streaming
  reader and writer in Java and in the renderer's language.

- ~~Extract Marginalia's platform layer first, or copy~~ — extracted: llm-vaadin-commons (a submodule of Joi);
  Spring XML, `persistence.xml` and Flyway stay per application (see [MARGINALIA.md](MARGINALIA.md)).
- ~~Renderer for the Go: VRM / three.js or Unity~~ — three.js + VRM (Unity spike: about 6 fps and broken materials, see
  [Unity path](#unity-path)).
- Whether the conversation tilts the mood.
- **Agents:** node tools in the first version or only server-side tools (the design says server-side first); agents in parallel; whether an agent may ask the user a question (see Agent tasks).
- Getting Looking Glass WebXR mode to start in Chrome.
- **Browser companion:** whether a question can also be answered in the browser (a card in the page), not only on the node; Firefox's
  `captureTab` of a background tab, to try on a real page; how the update URL of the unlisted add-on is hosted (a GitHub release, the server).
