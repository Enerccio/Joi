---
label: The Android app
icon: device-mobile
order: 764
covers:
  - joi-android
verified: 1e50487
---

# The Android app

The Android app is a native Kotlin node (`joi-android/`), the same app as [the iOS app](ios-app.md) feature for feature, described in `DESIGN.md` →
*The Android app*. It is a client of the public protocol like any other node: the server does not change for it. It is a Gradle project of three modules,
built by Maven through the root POM's profile `android`.

| Module | What it is | Tests |
|---|---|---|
| `protocol` | The protocol's types, **generated from the JSON Schemas** (Kotlin, JVM) | the fixtures of `SchemaContractTest`, round trips |
| `client` | The HTTP API, the pairing, the node WebSocket, her `.joim` / `.joia` (Kotlin, JVM, OkHttp) | a fake server, and a real one when asked |
| `app` | The models (plain Kotlin), the Compose views, her body in a WebView, the voice, the phone's glue | the models on the JVM |

The Java records of the protocol are not used: they are compiled for Java 25, and Android reads class files up to Java 17 or 21. The schemas are the source of
truth, so the Kotlin types come from them as the Swift ones do.

## `protocol`

Written by `KotlinGenerator` (in `joi-protocol/src/test`, next to `SwiftGenerator`, sharing its reading of the schemas) and checked in, with a "generated, do not
edit" header: `mvn -Pkotlin process-test-classes -pl joi-core/protocol,joi-protocol` writes them, and `KotlinGeneratorTest` fails when the files in `joi-android/protocol` differ, so a
schema change without a regeneration breaks the build (see [The protocol](protocol.md)). What it writes into `io.github.enerccio.joi.protocol`:

- An `@Serializable` data class per object schema (kotlinx.serialization; the `description` is the KDoc; an absent or nullable property is nullable with a default;
  integers are `Long`, `date-time` is `java.time.Instant`, Base64 is `ByteArray`, a free object is `JsonObject`).
- A **value class per enum** (`ToolTier`, `AuthMethod`...: `@JvmInline value class X(val value: String)` with the constants and `known`): a value of a newer server is
  kept, not a decode failure.
- `Frame` and `NodeFrameData`, a sealed interface with a case per message type (`NodeFrameData.Say(data)`, `NodeFrameData.Ping`, `Unknown(type, data)`), with
  `Frame.typedData()` and the builders (`Frame.say(data, id, ref)`).
- `JoiProtocolInfo`: the versions and the paths (`VERSION`, `NODE_VERSION`, `API`, `NODE`); `AuthProtocolInfo` those of the platform's login of clients
  (`TOKEN`, `DEVICE_AUTHORIZATION`, `DEVICE_CODE_GRANT`, `REFRESH_TOKEN_GRANT`...), from its schemas and `AuthProtocol`.
- The tests' `FixtureTests` from `ProtocolSamples`: every valid sample is decoded and encoded again.

By hand: `JoiJson` (unknown keys ignored, nulls and defaults left out), `InstantSerializer` (an offset or a `Z`, with or without fractions) and `Base64Serializer`.

## `client`

The client of a server: the same as the iOS app's `JoiClient` package, call for call, and it follows the reference node's `ServerClient`. It has no Android in it.

- **`JoiClient`**: `info`, `me`, `jois`, `joi`, `history`, `body` (with `?node=`, so the body is that of the phone's profile), `chat`, `uploadImage` (streamed
  from the file), `tasks`, `approveTask`, `denyTask`, `download(file, cache)`, `offeredFile(offer, folder)` (a file she offered, 1.22, named by `safeName`), and the device grant (`startDeviceGrant(offer)`, `pollDeviceGrant`, `waitForApproval`). An
  access token about to end is made again before a call, and after a 401 once; **one refresh at a time** (a `Mutex` and the refresh in progress shared); a refused refresh
  clears the credentials. The network is behind `HttpTransport` (`OkHttpTransport`), so the tests have no network.
- **`Credentials`** / **`CredentialStore`**: `MemoryCredentialStore` here; the app's is `KeystoreCredentialStore`.
- **`NodeConnection`**: the node WebSocket as `NodeSocket` has it: `hello`, `welcome` within 15 s, the manifest, the heartbeat (a ping every half of
  `heartbeatSeconds`, 4008 after twice of silence), `tool_call` answered by the handler, the new tries after 1 s, 2 s, 4 s... up to 30 s with `resume`, and the close
  codes that end it for good (`FINAL_CODES`). It is an actor: everything runs on one thread (`Dispatchers.Default.limitedParallelism(1)`), and the events are a `Flow`
  (`Connecting`, `Disconnected`, `Retrying`, `Reconnected`, `Closed`, `Received(Incoming)`). `FrameChannel` is the WebSocket (`OkHttpWebSocketChannel`).
- **`body/`**: `Cbor` (into `JsonElement`), `SectionStream`, `JoimFile.read`, `JoiaFile.read` and `FileHash`: the containers read as streams, a section copied to a file
  while it is hashed. `download` keeps a file as `<sha256>.<ext>`, checks the hash, and uses only the path of the address the server names.

## `app`

The models are plain Kotlin classes whose state is Compose's (`mutableStateOf`, `mutableStateListOf`) and which run on one `CoroutineScope` (the main thread in the
app): so they run in the JVM tests with `kotlinx-coroutines-test` and its virtual clock. The phone is behind small interfaces: `Platform`, `Settings`,
`SpeechPlaying`, `Dictating`, `ImagePreparing`, `AnimationPlayer`. Each model is a port of the iOS app's, with the same names and the same tests.

- **`core/AppModel`**: the phases (`Setup`, `Working`, `Pairing`, `Ready(chat, avatar)`), `connect`, `launch` (the server signed in to before), `open(link)` (a
  `joi://pair?server=...&offer=...` link: the server's screen approves the phone), `scanned(text)` (a code read by the app's scanner: a pairing link as `open`,
  a web address into the field, anything else an error), `cancel`, `signOut`. The credentials are kept with the address of the server that
  made them (`joi.credentialsServer`) and are sent to no other. The node id is a UUID in the settings; the hello's name is the device's (`AppModel.nodeName(Build.MODEL)`: `Pixel 9` → `pixel-9`, `phone` when nothing is left), `kind: phone`, with the parts
  `tools`, `audio-in`, `audio-out`.
- **`core/ChatModel`**: her history (500 messages, the line after the last summarized one), the user's words and images, her answer as it comes (her words wait for her
  voice), the parts and outfits (`switchPart`, `wearOutfit`), her tasks that wait (`questions`, `answer`), the files she offers (`handleTool` answers the node tool `offer_file`, the only one in
  the manifest, `ChatModel.FILE_OFFER_TOOL`; `fileOffers`, `download`, `dismiss`; `ChatScreen`'s `FileOfferCard` saves through
  `ActivityResultContracts.CreateDocument`, downloading into the cache and copying to the chosen place), the connection's status, the server's events. Images: at most
  four, each made ready by `ImagePreparing` (`AndroidImagePreparer`: decoded at a power of two, scaled to 1568 pixels (`ImageSizes`), turned upright by its EXIF,
  written as JPEG), uploaded, and the copy deleted. The images that wait are the chat's, not the screen's: `pendingImages` (`attach` adds one while fewer
  than four wait, `detach` takes one away and deletes it), and `sendWithPending` sends the words with them, for the Send button and for push-to-talk and the
  wake word alike (`VoiceInput`'s `send`). They leave the row at once, are deleted once sent and wait again when the message was not; the screen keeps the
  words in the field then. Privacy mode (1.19): `privacyOn` is the server's `privacy` frame, `setPrivacy` sends the switch, and
  an `error` with its id is shown in the chat; `ChatScreen` shows a lock over her body and **Privacy mode** in the menu. `stopHer` sends `stop` for the turn that
  runs and ends her voice (`canStop` shows the button in the compose row; the `error` `stopped` is a note) and `greetMe` sends `greet` (1.23). A turn cut off by a
  lost connection is read from the history when the connection is back or the `event` `history` says it is stored (`catchUpMissed`, `catchUpDelays`, `newestStored`, as in the iOS app).
- **`body/AvatarDirector`**: the same logic as the node's and the iOS app's (idle, talking, her first waking up with her words held back, gestures, her stance, falling
  asleep).
- **`body/AvatarModel`**, **`BodyFiles`**, **`RendererBridge`**: her body downloaded and unpacked (by hash, into `cacheDir/joi-body`), and the messages of the renderer
  page (`model`, `play`, `toggles`, `colors`, `offline`, `eyes`, `mood`, `expression`, `speech`...), kept for a page that opens later, with the watchdog for an animation the page
  does not tell about.
- **`android/AvatarWebView`**: the node's renderer page (`joi-node/src/main/renderer`, copied into `app/src/main/assets/renderer` by the build) in a `WebView`. The page
  and her files are served at `https://appassets.androidplatform.net/` by `shouldInterceptRequest`: the page from the assets, `body/model.vrm` and
  `body/clip/<uuid>.vrma` streamed from the unpacked files. The page's native mode (`main.js`) talks to `window.joiAndroid.postMessage(json)` (a
  `@JavascriptInterface`), and the app calls `window.joiReceive(...)`. The page's console goes to the log as `joi renderer` (`adb logcat -s 'joi renderer'`). A debug
  build allows Chrome's remote debugging of the page (`chrome://inspect`). Two things of Compose's `AndroidView` it works around: the view is laid out as
  `wrap_content`, which gives the page no height, so it sets `MATCH_PARENT` itself (and the page sizes itself by its own box, not `vh`); and when the screen turns,
  the body moves to another layout, so a new view is made **before** the old one is released: `detach()` clears the bridge's `send` only while it is still its own.
- **`voice/VoiceInput`**, **`WakeWord`**, **`WakeWordController`**, **`VoiceTrigger`**: push-to-talk and the wake word, the iOS app's state machine (the times in
  milliseconds). `android/AndroidDictation` is the real `Dictating`: Android's **on-device** recognizer only (`SpeechRecognizer.createOnDeviceSpeechRecognizer`, API 31,
  so no sound leaves the phone; Android 11 (API 30) has none, and a phone without one gets an error that says so, not a quiet fall back to the network), with her name as a biasing string. The wake word
  keeps the microphone open in the background through `ListeningService`, a foreground service of the type `microphone` with its notification; it runs only while the
  wake word is listened for.
- **`android/MediaSpeechPlayer`**: her voice, one `MediaPlayer` per piece (written to a file of the cache), the pieces numbered for her mouth. While she
  speaks it holds the audio focus `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK` (`USAGE_ASSISTANT`, `CONTENT_TYPE_SPEECH`): the system ducks music, a speech app pauses.
  It gives the focus back `releaseDelayMs` (1.5 s) after her last piece unless another comes, so the music does not swell between sentences.
- **`android/KeystoreCredentialStore`**: the credentials encrypted with AES-GCM by a key of the Android Keystore (`joi-credentials`), in `noBackupFilesDir`, so they
  are not in a backup and are of this phone only.
- **`android/JoiApplication`**, **`MainActivity`**: the app's `AppModel` (it outlives the activity), the battery's broadcasts for *Only while charging*, the
  permissions (microphone, notifications), and the links `joi://pair` and `joi://talk`. The launcher's shortcut *Talk* (`res/xml/shortcuts.xml`) opens `joi://talk`.
- **`ui/`**: `Screens.kt` (the theme, setup, the pairing code with its QR code, drawn by zxing), `QrScanner.kt` (the setup's *Scan the server's code*: CameraX's
  preview and image analysis, zxing's `QRCodeReader` on the luminance plane; some camera apps, realme's, skip a `joi://` link. Declaring `CAMERA` makes Android
  refuse the camera app's `ACTION_IMAGE_CAPTURE` until it is granted, so *Take a photo* asks for it first) and `ChatScreen.kt` (her body above the chat, half of the height, a
  quarter while the keyboard is up, side by side when the phone lies down; *Chat over her*, upright only: `AppModel.chatOverHer`, kept in the settings, gives her the whole
  screen under the system bars and lays `ChatColumn` over her (`overHer`: the list at most 45 % of the height and at the bottom, faded at the top by `fadeAtTop`, see-through
  bubbles with white words, the input on a surface down under the navigation bar, light status bar icons by `LightStatusBar`); both upright layouts are one tree in which only
  sizes change, so her `AvatarWebView` is kept when the switch changes. The chat screen keeps clear of the system bars itself (`RootScreen` does not pad it);
  *Her look*, *Hands-free*, *Chat over her* and *Sign out* over her body; the task card; the microphone, the
  strip of what is heard, the image button: *Take a photo* through the camera app (`TakePicture` into `cache/photos`, shared by the `FileProvider`) or *Choose from the
  photos* (the Photo Picker, no permission)).

Cleartext HTTP is allowed to every server (`res/xml/network_security_config.xml`), as on iOS. Before pairing over `http` with a server other than
`localhost`, `127.0.0.1`, `::1` or the emulator's `10.0.2.2` (`AppModel.unencrypted`), `run` stops at `Phase.Unencrypted`: the screen says what can be read
on the way, **Pair anyway** completes the `CompletableDeferred` (`pairUnencrypted`) and **Cancel** ends the job. A server signed in to before is
not asked about again. `AppModelTest.plainHttpIsWarnedOfBeforePairingAndCancelAsksNothing` covers it.

## Building

The Android SDK (`ANDROID_HOME`, or `sdk.dir` in `joi-android/local.properties`) and a JDK 21 (Gradle runs on it, and the modules' toolchain is 21: Gradle finds an
installed one, it does not download one). Gradle comes from the wrapper.

```bash
mvn -Pandroid verify -pl joi-android -am            # the protocol check, the renderer page, the tests, the debug APK
mvn -Pkotlin process-test-classes -pl joi-core/protocol,joi-protocol  # write the Kotlin protocol again after a schema change
cd joi-android && ./gradlew test assembleDebug       # the same without Maven (after the renderer page was copied once)
```

`joi-android/pom.xml` builds the renderer page (`npm install`, `npm run build` in `joi-node/src/main/renderer`, then `rsync` into
`app/src/main/assets/renderer`, which is not in Git), runs `./gradlew test` and `./gradlew assembleDebug`. The version is `-Dandroid.versionName=x.y.z
-Dandroid.versionCode=n` (passed to Gradle as `joi.versionName` / `joi.versionCode`). A release build is signed only when the Gradle properties `joi.signing.storeFile`,
`joi.signing.storePassword`, `joi.signing.keyAlias` and `joi.signing.keyPassword` are given; they never go into a file of the repository. The app compiles against API 37
(Compose 1.12 asks for it), targets 36, and runs on Android 11 (API 30) and later (lint's `NewApi` check guards the calls of newer APIs; the voice needs 12). CI is `.github/workflows/android.yml`.

## Running in the emulator

Make an AVD, start it, and install the APK:

```bash
avdmanager create avd -n joi-pixel -k 'system-images;android-36.1;google_apis_playstore;arm64-v8a' -d pixel_8
emulator -avd joi-pixel -gpu host
adb install -r joi-android/app/build/outputs/apk/debug/joi-*-debug.apk
```

The APK is named after the version (`base.archivesName` in `app/build.gradle.kts`): `joi-0.1.0-debug.apk`, `joi-<version>-release.apk`.

The emulator reaches the Mac at `10.0.2.2`: a development server on 8091 (see `CLAUDE.md`'s notes on a test instance) is `http://10.0.2.2:8091`. A pairing link can be
opened with `adb shell am start -a android.intent.action.VIEW -d 'joi://pair?server=...&offer=...'`, and *Talk* with `-d joi://talk`. Her body needs the emulator's
WebGL: `-gpu host`, or `-gpu swiftshader_indirect` (slower) when the host GPU hangs the boot.

What the emulator cannot show: the voice. Its image (`google_apis_playstore`, API 36.1) has no on-device recognizer for English, so the microphone ends with *The phone
cannot recognize English on the device* (which is how the app should answer there). Opening the microphone with the host's audio can crash the emulator on macOS;
`-no-audio` avoids that. The voice is tried by the JVM tests and on a real phone.

## Tests

`./gradlew test`: `protocol` (the fixtures and round trips), `client` (`JoiClientTest`, `NodeConnectionTest` with `FakeHttp` and `FakeServer`, `BodyTest`) and `app`
(`ChatModelTest`, `TaskQuestionTest`, `FileOfferTest`, `AvatarDirectorTest`, `BodyTest`, `VoiceInputTest`, `WakeWordTest`, `AppModelTest`), the iOS app's tests ported one by one. The
app's tests run the models on `runTest`'s virtual clock (`until`, `sleep` in `VoiceInputTest.kt`), so a timer of 30 s takes no time. Test methods return `Unit`
(`= runBlocking<Unit> { }` in the client: JUnit 5 skips a test method that returns a value, silently).

`IntegrationTest` in `client` runs against a real server when `JOI_TEST_SERVER` is set (`JOI_TEST_TOKEN` when it needs one):
`JOI_TEST_SERVER=http://127.0.0.1:8091 ./gradlew :client:test`. Use a copy of the data, not the real one.

The views, the WebView, the recognizer, the camera and the foreground service are not in the JVM tests: they are tried in the emulator.
