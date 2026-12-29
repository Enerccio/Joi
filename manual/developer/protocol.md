---
label: The protocol
icon: plug
order: 760
covers:
  - joi-core/protocol/src/main
  - joi-core/protocol/src/test/java/com/github/enerccio/joi/protocol/CoreSchemaContractTest.java
  - joi-protocol/src/main/resources/joi-protocol
  - joi-protocol/src/main/java/com/github/enerccio/joi/protocol
  - joi-protocol/src/test/java/com/github/enerccio/joi/protocol/OpenApiTest.java
  - joi-protocol/src/test/java/com/github/enerccio/joi/protocol/swift
  - joi-protocol/src/test/java/com/github/enerccio/joi/protocol/kotlin
  - joi-android/protocol
  - joi-ios/Packages/JoiProtocol
  - joi-core/src/main/java/com/github/enerccio/joi/api/JoiAdminApi.java
  - joi-core/src/main/java/com/github/enerccio/joi/api/JoiApi.java
  - joi-core/src/main/java/com/github/enerccio/joi/api/JoiApiRoute.java
  - joi-core/src/main/java/com/github/enerccio/joi/api/JoiApiOpenRoute.java
  - joi-core/src/main/java/com/github/enerccio/joi/api/JoiApiRoutes.java
  - joi-server/src/main/java/com/github/enerccio/joi/api/AssistantApi.java
verified: dbec7a8
---

# The protocol

The server's API is public and documented, and the reference node is only one client of it. Anyone can write a node in any language.

## The source of truth

The protocol is two modules. The core's has what [the core](core.md) answers in every application on it; Joi's extends it with what the assistant adds:

| Module | In `src/main/resources/joi-protocol` | Records |
|---|---|---|
| `joi-core/protocol` (`joi-core-protocol`, in the core's submodule) | `openapi-core.yaml`: the calls of the chat, the body, the administration and the login; `schemas/`: a JSON Schema for each of their messages; `joim.md` and `joia.md`: the two file formats | `http`, `joim`, `joia`, `CoreProtocol` |
| `joi-protocol`, which depends on it | `openapi.yaml`: Joi's whole HTTP API; `asyncapi.yaml`: the node WebSocket (channels, messages, order, errors); `schemas/`: the messages of the node, the tasks, the tools approved ahead of time and the log | `node`, `http` (tasks, approvals, the log), `JoiProtocol` |

- **One API for a client.** Both have the same `$id` base (`https://github.com/Enerccio/joi/protocol/v1/`), the same packages (`com.github.enerccio.joi.protocol`) and the same folder on the class
  path (`joi-protocol/`), so a schema of Joi's refers to one of the core's by its name (`Welcome` to `JoiSummary`) and `classpath:joi-protocol/schemas/` finds both. A file is in one of the JARs only.
- **`openapi.yaml` extends `openapi-core.yaml`.** A call of the core is a path that is only a `$ref` (`openapi-core.yaml#/paths/~1api~1v1~1me`), and the shared parameters and responses are taken the same way;
  Joi's own calls are written out. Nothing is copied or merged by the build. A tool that reads the documents needs both JARs' `joi-protocol/` in one folder, with the platform's `llm-commons-protocol/` next to it, as on the class path.
- **Which module:** what `joi-core` serves goes into the core's protocol (a commit in the submodule, see [The core](core.md#working-on-it)); what needs a node, a task or another part of the assistant goes into `joi-protocol`.

The records use Gson only. **A change of the API changes the schema, the record and the docs together with the code.** What holds them together:

- `CoreSchemaContractTest` (core): the core's records against their schemas, the order of their JSON fields, the references of `openapi-core.yaml`;
- `SchemaContractTest` (Joi): the records of both, the enums and the AsyncAPI document against each other;
- `OpenApiTest` (Joi): every call of the core is in `openapi.yaml`, every reference of the two descriptions leads somewhere, the versions are the same, and no file is in both JARs;
- the tests of `joi-core` and `joi-server`, which check every answer against the schemas.

## Versioning

`CoreProtocol.VERSION` is `major.minor` (now 1.24), one for the HTTP API and the node WebSocket: the core says it in `GET /api/v1`, the node socket in the handshake, and `JoiProtocol.VERSION` is it. So an
addition of the assistant raises it in the core too, with the `version` of both OpenAPI documents. A minor version only adds things; both sides ignore fields and message types they
do not know. The server supports at least the previous major version and says so when a node is too old.

## The HTTP API

| Call | What |
|---|---|
| `GET /api/v1`, `GET /api/v1/me` | the version and how to authenticate (no auth needed for the first); who you are |
| `GET /api/v1/jois`, `GET /api/v1/jois/{id}` | her assistants; one with names, personality, today's mood, chat model, voice and her animations |
| `POST /api/v1/jois/{id}/chat` | `{"text": ...}`: she answers in text and speech. Whole, or streamed as server-sent events with `"stream": true` or `Accept: text/event-stream` (text pieces, `reply`, `audio` pieces, `done`, `error`, keep-alives every 15 s) |
| `POST /api/v1/jois/{id}/images`, `GET /api/v1/images/{id}` | an image for her: the raw body, streamed to a file; answer `ImageUpload` (id, size, width, height). The id goes in `ChatRequest.images` / `Say.images`; `GET` gives the image back (ETag = id) |
| `GET /api/v1/jois/{id}/chat` | her history, the latest 500 exchanges (`limit` up to 1000) oldest first; `more` and `before` slide the window back; `summarized` and `toolImages` since 1.16 |
| `GET /api/v1/jois/{id}/body` | the body she is in: models with their `.joim`, the parts that can be switched, how she looks, the animations with their `.joia`, her outfits (`outfits`, the worn one marked; 1.12), the colours of her materials (`colors`; 1.24); `?node=<nodeId>` (1.12) gives the body of the profile that node is in; 404 `no_body` for none |
| `GET /api/v1/models/{id}/joim`, `GET /api/v1/bodies/{id}/joia` | stream the files from disk, with the hash as the ETag (304 to `If-None-Match`) |
| `GET .../tasks`, `.../tasks/{task}`, `POST .../approve`, `.../deny`, `.../cancel` | her tasks; answer one (`approve` with `{always: true}` is the standing approval) |
| `GET/PUT/DELETE .../auto-approved[/{tool}]` | the standing approvals |
| `GET .../offers/{offer}` | a file she offered (1.22, see below) |
| `GET/POST /api/v1/admin/update`, `GET .../update/log` | the update of the installation (1.13, scope `update`) |
| `GET /api/v1/admin/extensions[/{jar}]`, `PUT/DELETE .../{jar}`, `POST .../{jar}/stop`, `.../start`, `GET .../{jar}/log` | the extensions (1.13, scope `extensions`): list, install or replace (the JAR as the body), remove, stop, start, the log |
| `* /api/v1/hooks/{extension}/{hook}/{id}` | an extension's hook for an assistant, called by another application (a webhook, nomd's): no credentials, the extension checks the call; not a client call, so added without a new version. See [Extensions → Hooks](extensions.md#hooks-webhooks) |

A file to download is its URL, SHA-256, size, time and whether it is **current** (it holds what is set up now; else it is written again on the Exit of its
dialog). A task or file of another user is 404; a call that does not fit the status is 409 `conflict`.

### Authentication

The login of clients is the platform's (llm-vaadin-commons, since protocol 1.21): its keys, the OAuth device login, the local socket, and its
wire format, the module `llm-vaadin-commons-protocol` (records and schemas in `com.github.enerccio.llm.commons.protocol.auth`, schemas at
`llm-commons-protocol/schemas/` with the `$id` base `https://github.com/Enerccio/llm-vaadin-commons/protocol/v1/`, paths and grants in
`AuthProtocol`, the QR link in `PairingLink`). The core's schemas refer to them by that absolute `$id` (`ServerInfo.auth`, `Me.method`), and the
generators read both folders (`AuthProtocolInfo` is the Kotlin and Swift form of `AuthProtocol`). The platform's `OAuthServlet` serves
`/oauth/*` and the metadata (mapped by `JoiApplicationInitializer`); `JoiApi` authenticates with `ApiKeyService.authenticateHeader` and
builds `ServerInfo.auth` with `OAuthEndpoint.authInfo`. Its `version` (and the one in `welcome`) is the application's, from the platform's `BuildInfo`, as the login page shows it. `/api/v1` itself and the extensions' hooks (`/api/v1/hooks/...`, routed first) need no
credentials. See the platform's manual, *The HTTP API*.

**Who answers a call.** `JoiApi` reads the credentials, opens the request scope of the user, checks the scope of the key and then asks `JoiApiRoutes` for the
endpoint of the method and the path. An endpoint comes from a bean of the type `JoiApiRoute`: `endpoints()` gives each as a method, a path after `/api/v1/` where `*` is any one
segment, and its handler. `JoiApi` has the core's own (`me`, the assistants, chat, images, her body and its files), `AssistantApi` the assistant's (tasks, tools approved ahead of time,
offered files). A handler finds the assistant with `JoiApi.joi(uuid)` (404 for somebody else's), answers with `JoiApi.json` and refuses with a `JoiApi.ApiException`. Calls without
credentials come from a `JoiApiOpenRoute`, which has everything below one first segment and is asked before the credentials are read: `AssistantApi` with `hooks`. The server does not start when two endpoints could
answer the same call, or when a route takes `admin` (`JoiAdminApi`) or the segment of an open route. `JoiApiRoutesTest` has these rules, `AssistantApiTest` with `api-routes.txt` the
calls there are and what the others are told, `JoiApiTest` with `core-api-routes.txt` those of the core alone.

The administrator chooses (Administration → API access, the platform's `ApiAccessView`) whether keys and the device login are offered and
whether every user may use the API (Joi's defaults: both on, everyone; `ApiAccessServiceImpl` in `joi-core-platform.xml`). A **key** (`joi_...`) is made in User Settings → Access (`ApiKeysView`), shown once. **OAuth**
is the device grant (RFC 8628): the device asks `/oauth/device_authorization` for a code like `WDJB-MJHT`, the user approves it in the UI, the device polls
`/oauth/token` and gets an access token (`joia_...`, an hour by default) and a refresh token (`joir_...`, 90 days; each refresh gives a new pair). **No auth** is the
configuration's (`joi.api.no-auth`): a call without credentials acts as `joi.api.no-auth-user`, else the first administrator; a credential that is sent must
still be valid. Credentials are the platform's `ApiKey` rows (prefix and SHA-256; the kind, client and partner are extended attributes).
A key has scopes: `READ` for the `GET` calls, `WRITE` for the others and the node WebSocket (`JoiApi.route` answers 403 `forbidden`, the
socket closes with 4001); devices, the local node and no auth have `READ` and `WRITE` (`ApiScopes.deviceScopes`).

**Privacy mode (1.19).** The node frame `privacy` (`PrivacyState`: `on`, and `since` from the server, ISO 8601) goes both ways
(`Direction.BOTH`). The server sends it after the manifest (`NodeServiceImpl.sendPrivacy`) and when the mode changes (`NodeServiceImpl.privacy`,
to every node of hers). A node sends `{"on": true}` or `false` to switch it (`privacySwitch`): when nothing changed the sender gets the state
back, and without a private chat model it gets `error` `conflict` with the frame's id and then the state. See [Privacy mode](privacy.md).

**Private tools (1.20).** A tool of the manifest may have `privateOnly` (`ToolDefinition.privateOnly`, `isPrivateOnly()`; leave it out for
no): the user marked it private on the node. `NodeServiceImpl` offers it only in a private turn (privacy mode on, `TurnProperties.privateTurn`). A
node older than 1.20 sends none. See [Server tools → Private tools](tools.md#private-tools).

**Colours (1.24).** `BodyInfo.colors` lists the materials of the full model that are coloured (`BodyColor`: material, hue, saturation, brightness, tint, glow), as the body and what she
wears have them now. Set them with the toggles, each time her body is read: a material that is not in the list is as it comes. The model's file does not change with them. Null from an older server.

**Greet me, and turns that outlive a connection (1.23).** The node frame `greet` (no data) asks her to greet the user with every event that waits; the
answer is a `turn` (cause `connected` or `first_boot`), or `error` `conflict` while a turn of the node runs, `no_model` without a chat model. A server older than 1.23
does not know the frame. The `event` `history` tells a node that is back that the turn it left running is stored: read `GET .../messages` again.

**A file for the user (1.22).** The well-known node tool `offer_file` takes a `FileOffer` (`protocol/node/FileOffer`, `FileOffer.TOOL`):
the server calls it for her function `offer_file` and the node answers at once. The node downloads `FileOffer.path`
(`GET /api/v1/jois/{id}/offers/{offer}`, `AssistantApi.offeredFile`) with its own credentials when the user saves the file; the server
copies the workspace file to a temporary file and streams it with `Content-Disposition`. An unknown or expired offer is 404 `not_found`.

**Kept tool results (1.18).** A tool of the manifest may have `keepResult` (`ToolDefinition.keepResult`, `isKeepResult()`; leave it out for
no). `NodeServiceImpl` marks its function (`<node>__<tool>`) as kept while the tools of a turn are collected (`TurnProperties.keep`), so her
calls of it that worked and what they answered stay in her history (see [A chat turn](chat-turn.md)). The reference node keeps `read_file` and `read_page`.

**Her stance (1.17).** The node frame `stance` (`StanceState`: the `animation` uuid and its `name`, both null for none) is the animation she
holds: sent after the manifest (`NodeServiceImpl.sendStance`) and each time it changes (`NodeServiceImpl.stance`, called by `StanceServiceImpl` through `CharacterStages`
when she calls `set_stance` or `end_stance`, or the user ends it in her dialog). It is stored on her (`Joi.stance`), so a node that connects
or reconnects, and a restarted server, show it again. The node loops it in place of idle and talking (`AvatarDirector.stance`) until it
changes, ignores an `animation` frame meanwhile (the server refuses `play_animation` then and sends none), and plays as with none when its
body lacks the animation. A node older than 1.17 ignores the frame.

**Her expressions (1.15).** The node frame `expression` (`ShowExpression`: the name of an expression of her model, `weight` 0 to 1, `seconds` at most 60;
null for the node's defaults, 0.8 and 4) goes to her nodes when she calls `set_expression` (`ExpressionTools`, `NodeServiceImpl.express`). A null
`expression` ends the one shown. A node older than 1.15 ignores the frame.

**Pictures in a tool result (1.14).** `ToolResult.images` (up to four ids of images uploaded with `POST .../images`) carries pictures with a
node tool's result, as the node's `view_image` does. A result is text for the model, so `NodeServiceImpl.result` puts the ids into
`ToolImages` (per assistant: her turns run one at a time), and `CallToolsStep` takes them after the round's calls and adds one message:
the pictures as attachments for a multimodal chat model, else the describing model's notes (`ChatImageService.describe`), in the
template `TOOL_IMAGES` (`ToolImagesTemplateData`: `tools`, `shows`). The message stays in that turn only. The ids shown go into the
turn's `TurnProperties.TOOL_IMAGES`; `StoreStep` writes them into her message (`ChatMessage.toolImages`) and links them to it
(`ChatImageService.attach`), `ChatImageService.deleteOf` deletes them with it, and `JoiChatsPart` shows them with her reply. The history gives
them as `ChatEntry.toolImages` (1.16). An id that is not the
user's image is skipped. A node older than 1.14 sends no `images`.

**The history window and what is summarized (1.16).** `JoiApi.history` gives the latest 500 messages by default (`DEFAULT_HISTORY`;
`limit` 1 to 1000, `MAX_HISTORY`), and `before` (the first id given) slides the window back. Each entry has `summarized` when it was sent
before `SummarizerService.coveredUpTo` (the prompt's history starts there, see [A chat turn](chat-turn.md)), null otherwise, and
`toolImages` from `ChatMessage.toolImageUuids`. The JavaFX node (`ChatPane.drawPast`) draws a line after the last summarized entry and
pictures with `ServerClient.image` (cached in `<home>/cache/images`), "Show earlier messages" when `more`, and a Copy menu on every
line; the app (`ChatModel.messages(of:)`) adds a `.summaryBreak` row and counts the pictures.

**Administration (1.13).** Marginalia's `/admin` calls of its `ApiDispatcher`, in Joi's API: `JoiAdminApi`, called by `JoiApi.route` for a path that
starts with `admin`. A key has the platform's administration scopes (`ApiScope.UPDATE`, `ApiScope.EXTENSIONS`). Only an administrator gives
them (`ApiKeyService.create(name, scopes, expires)`), and `authenticate` keeps them in the `Principal` only while the key's owner is an
administrator: an OAuth device, the local node and no auth have none. A call without its scope is 403 `forbidden`; `GET /api/v1/me` lists the
scopes by name (`Me.scopes`, since 1.21 `READ`, `WRITE`, `UPDATE`, `EXTENSIONS`; before, only `update` and `extensions`). The update calls are the platform's `UpdateService`
(409 `conflict` when `canRequest` is false); the extension calls are `OsgiService` (503 `unavailable` without it, as in the tests). `PUT .../{jar}` is
streamed like an image: `JoiAdminApi.isExtensionUpload` tells `JoiApiServlet` to pass the stream on (256 MB, by `Content-Length` and again while it
copies), the call checks the credentials, copies the body to a temporary file and hands its bytes to `OsgiService.installPackage` (the platform takes
bytes); an `ExtensionVerificationException` is 422 `extension_rejected` with the report in the message. A `DELETE` answers 204. `JoiAdminApiTest` runs
the calls on a stand-in for OSGi.

**Profiles and outfits (1.12).** `GET .../body?node=<nodeId>` answers the body of the node's profile (see [Bodies and models](bodies.md)), `BodyInfo.outfits` lists the outfits (`BodyOutfit`), and the
node frame `outfit` (`OutfitSwitch`, node to server) puts one on in the node's profile; `NodeServiceImpl.outfitSwitch` wears it, tells her as for a part and the `body` event goes to the nodes of that profile.
The Swift types are generated from the schemas as for every other message.

**Images (1.11).** `POST /api/v1/jois/{id}/images` is the one call whose body `JoiApiServlet` does not read: for it (`JoiApi.isImageUpload`) the servlet passes the request's stream on
(`ApiCall.stream`, `bodyStream()`) and refuses by `Content-Length` over 20 MB (413 `bad_image`) before anything is read; `JoiApi.upload` checks the credentials first, streams the body to a
file in the user's uploads (capped again while it copies), and `ChatImageService.store` has `ChatImages.normalize` make the kept JPEG. Then `ChatRequest.images` (at most `MAX_IMAGES`, 4) or
`Say.images` names the uploads, and `text` may be empty when there is an image. `JoiInfo.images` is whether she can look at images (her chat model sees, or a multimodal deep reasoning model, else chat model, describes for it: hers, or else the user's);
without it a chat or `say` with images is 409 `no_vision` (an `error` frame on the node socket) before anything is stored. `bad_image`: no readable image, too large (413) or an id that is not the
user's. A client that has no way to know (an older server: the field is absent) does not offer images. See [A chat turn](chat-turn.md).

**Her mood (1.10).** The node frame `mood` (`MoodState`: `mood`, `name`, and the face the user has set for it: `expression`, `weight`, `eyes`; empty before her first mood) goes to a node
after its manifest (`NodeServiceImpl.sendMood`) and again each time her mood changes (`ChatService.watchMoods`, which `NodeService` listens to: no dependency the other way). The
node shows it on her face; the schema is `MoodState.schema.json`, the Swift type is generated.

**Pairing offers (1.9).** `POST /oauth/device_authorization` takes the optional form field `pairing_offer`: the secret of the QR code the server's *Pair a phone* dialog shows
(`joi://pair?server=...&offer=...`, the platform's `PairingLink` built by `PairDeviceDialog`, *Pair a device*; the scheme is the application id).
The platform's `DeviceAuthorizationService.createOffer` makes it (in memory, ten minutes), the device gives it with its request for
codes, and the dialog, polling `waitingForOffer`, approves that device as the user of the screen (the approval needs the user's session). An unknown, expired or closed offer is a
400 `invalid_request`. The app's side is `JoiClient.startDeviceGrant(offer:)` and `AppModel.open(_:)`.

**The local door (1.8).** `POST /oauth/local` (`{client_id, client_name}`, answer `LocalToken`: `access_token` `joil_...`, `token_type`, `expires_in`; one token per
`client_id` is reused, kind `LOCAL`) gives a token with no credentials, but only on the server's **Unix domain socket** (`joi.api.local-socket`, a path):
the platform's `OAuthServlet` asks `ApiConfiguration.isLocalSocket(request.getLocalAddr(), request.getLocalPort())` (on a socket the local address is the path and the port -1; the
remote address is empty), so what a caller sends cannot change it. On TCP the call is 404 `invalid_request`; before the first account
409 `no_user`. The token acts as the user `joi.api.no-auth-user`, else the first administrator (`ApiAccessService.localUser`), and is not subject to the switches of keys and OAuth in Administration.
A client that wants to use the socket needs HTTP/1.1 and WebSocket over it: see [Writing a node](nodes.md) and [The desktop app](desktop.md).

## The Swift package

The [iOS app](ios-app.md) does not copy the protocol by hand: `joi-ios/Packages/JoiProtocol` is a Swift package whose types are
**generated from the schemas** (the core's, Joi's and the platform's), not from the Java records, so it cannot drift from the source of truth.

- `SwiftGenerator` (`joi-protocol/src/test`, plain Java and Gson, Jackson YAML for `asyncapi.yaml`) writes into the package's two `Generated` folders:
  a `Codable`, `Hashable`, `Sendable` struct per object schema (a nullable or not required property is an `Optional`, `date-time` is `Date`, Base64 is
  `Data`, a free-form object is `[String: JSONValue]`, a property that is not a plain Swift name gets a coding key); a string enum per enum schema with an
  `unknown(String)` case, so a value of a newer server does not fail a decode (a value named `unknown` becomes `unknownValue`, a Swift keyword gets backticks); `Frames.swift` (the `NodeFrameData` of each type of frame, taken from
  `asyncapi.yaml`, `Frame.typedData()` and a constructor per type, `Frame.say(...)`); `JoiProtocolInfo` (the constants of `JoiProtocol`); and
  `FixtureTests.swift`, a decode and an encode of each sample of `ProtocolSamples` (the same samples `SchemaContractTest` validates).
- A schema feature the generator does not know is an error, not a guess; the types of `NodeMessage.schema.json` and of `asyncapi.yaml` must agree.
- By hand: `Package.swift`, `JSONValue.swift` (`JSONValue`, the coders `JoiJSON.makeDecoder()` / `makeEncoder()` with ISO 8601 dates with or without
  fractions, `JoiProtocolError`) and the tests of what the samples do not show (`HandWrittenTests`). The tests use Swift Testing and keep Foundation out
  of the files that import it (the Command Line Tools lack its cross-import module).
- **The generated files are in Git**, because an Xcode build does not run Maven. `SwiftGeneratorTest` generates in memory and fails, with the command to
  run, when a file differs or is left over; it skips itself when there is no `joi-ios` folder (a build of the server alone).
- Regenerate and test: `mvn -Pswift process-test-classes -pl joi-core/protocol,joi-protocol` (generate only) or `mvn -Pswift test -pl joi-core/protocol,joi-protocol` (generate, the Java
  tests, then `swift test`). With `-pl joi-protocol` alone the core's schemas are the ones installed in `~/.m2`. Not in the normal build, which must not write into the source tree. With only the Command Line Tools, pass the Testing
  framework to `swift`: `-Dswift.test.flags="-Xswiftc -F$F -Xlinker -F$F -Xlinker -rpath -Xlinker $F"` with
  `F=/Library/Developer/CommandLineTools/Library/Developer/Frameworks` and `DEVELOPER_DIR` set to the tools' folder; with Xcode (its licence accepted) plain
  `swift test` works.

## The Kotlin module

The Android app ([The Android app](android-app.md)) gets its protocol the same way: `joi-android/protocol` is a Kotlin module whose types are written from the
schemas by `KotlinGenerator` (`joi-protocol/src/test`, next to `SwiftGenerator`, with the same reading of the schemas). The Java records cannot be used there:
they are compiled for Java 25, and Android reads class files up to Java 21.

- It writes `@Serializable` data classes (kotlinx.serialization), a value class per enum that keeps a value it does not know, `Frame` with a sealed
  `NodeFrameData` per type of frame, `JoiProtocolInfo` (the versions and paths) and the tests' `FixtureTests` from `ProtocolSamples`.
- By hand: `JoiJson`, `InstantSerializer` and `Base64Serializer`.
- **The generated files are in Git**, as the Swift ones are. `KotlinGeneratorTest` generates in memory and fails when the checked-in files differ.
- Regenerate: `mvn -Pkotlin process-test-classes -pl joi-core/protocol,joi-protocol`. The module's own tests run in the Gradle build (`./gradlew :protocol:test` in `joi-android`).

## The containers

`.joim` and `.joia` start with a magic number (`0x1DEA1A10` and `0x1DEA1AC7`), a header with the format version (a reader refuses a newer major version),
and sections, each with its kind, length and SHA-256: the metadata as CBOR (RFC 8949) and the payload (the VRM, one VRMA per clip) as raw bytes.
Sections are read and written as streams. A reader skips kinds it does not know. An animation of a `.joia` may carry `eyes` and `expression` (the face it forces, see `joia.md`), and `privateOnly` (the assistant gets it only in privacy mode; a renderer ignores it). The `.joim`'s metadata may carry the private versions of the descriptions (`privateAppearance` and the private sentences, see `joim.md`). A step may carry `rotation` and `translation` (an offset `[x, y, z]` in metres, after the rotation); a file without them reads as none. The containers are in `protocol/joim/JoimFile` and
`protocol/joia/JoiaFile` of `joi-core/protocol`, documented in `joim.md` and `joia.md` there, so a node reads them with the same code; the mapping to a model stays in the server.
