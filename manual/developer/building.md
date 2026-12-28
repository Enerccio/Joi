---
label: Building
icon: tools
order: 780
covers:
  - joi-core/protocol/pom.xml
  - pom.xml
  - joi-node/pom.xml
  - joi-desktop/pom.xml
  - joi-protocol/pom.xml
  - joi-sherpa/pom.xml
  - joi-ios/pom.xml
  - joi-android/pom.xml
  - .github/workflows/android.yml
  - .github/workflows/desktop.yml
  - CLAUDE.md
  - Dockerfile
  - docker-compose.yml
  - docker-entrypoint.sh
  - joi-server/src/main/jetty/joi-converter.xml
  - tools/version_from_tag.sh
  - .github/workflows/server.yml
  - .github/workflows/test.yml
  - .github/workflows/browser.yml
  - tools/sign_firefox_extension.sh
  - joi-browser/package.json
  - .github/dependabot.yml
verified: 45ec37b
---

# Building

JDK 25 or newer and Maven 3.9. Clone with `git clone --recurse-submodules` (or `git submodule update --init`). Where `mvn` runs on an older
JDK, set `JAVA_HOME` to a 25+ one. Maven downloads the dependencies on the first build; `-o` (offline) works once they are in `~/.m2`.

## The reactor

The root is `joi-parent`: `llm-vaadin-commons/protocol` (the platform's wire format of the login of clients, plain Java and Gson), `llm-vaadin-commons` (the platform, from the submodule), `joi-core/protocol` (the core's wire format, from its submodule), `joi-protocol`, `joi-sherpa`, `joi-core` (the core of the server, a JAR, from the submodule), `joi-server` (the WAR), `joi-node` and `joi-extensions`.

```bash
git submodule update --init                                   # the submodules (the platform, its extensions and joi-core), if not cloned with them
mvn -N install                                                # Joi's parent POM into ~/.m2
mvn install -DskipTests -pl llm-vaadin-commons/protocol,llm-vaadin-commons,joi-core/protocol,joi-protocol,joi-sherpa,joi-core   # the platform (and its test-jar), the core's protocol, Joi's, sherpa-onnx and the core, after each submodule bump
mvn install -DskipTests -pl joi-core                          # after each change in the core (and its tests) or a bump of its submodule, before jetty:run and the server's tests
mvn jetty:run -pl joi-server                                  # dev mode on http://localhost:8080, data in ~/.joi (JOI_DATA)
mvn package -pl joi-server -Pproduction                       # the WAR with the production frontend bundle
mvn test -pl joi-core -Dtest=ChatTurnTest                     # the core's tests, which are in the submodule: the classes you touched
mvn test -pl joi-server -Dtest=JoiContextTest                 # the server's
mvn test -pl joi-node                                         # the node's core and its terminal client
```

`joi-sherpa` is sherpa-onnx for the node's voice in ([Voice in](voice.md)). The project's Java API and natives are not on Maven Central, only on its GitHub
release, so this module downloads the two jars of the release (the SHA-256 of each is in the POM and checked, the downloads are kept in `~/.m2`), unpacks them
into its own jar and nothing is checked into Git. The natives of the machine come with a profile of the OS and architecture (macOS arm64 is the default);
the node depends on the module like on any other, so after a change of the version `mvn install -pl joi-sherpa` comes before a build of `joi-node` alone.

On a new machine Joi's parent POM comes first (`mvn -N install`): the installed modules refer to it. The platform and the core have no parent POM. The
workflows do the same.

`joi-server` built alone takes `joi-core` from `~/.m2`, and its tests take the core's fixtures from the core's test-jar there: see [The core](core.md#working-on-it), also for a change of the core, which is a
commit in its submodule and then one of the pointer. Neither of the core's modules needs one of Joi's.

`-pl joi-server -am` also builds the platform first; its tests are skipped by `-Dtest=...` with
`-Dsurefire.failIfNoSpecifiedTests=false`. The platform's own tests belong to Marginalia: do not run them from here.

In `jetty:run` the API accepts calls without credentials (`joi.api.no-auth`, set in the pom) and the frontend is built in development mode. The
production profile builds the Vite bundle (npm install, Vite).

## Compile-time weaving

The UI classes are created with `new` and are `@Configurable`: the build uses AspectJ compile-time weaving, so injected fields are
filled. Compiling with plain `javac` leaves them `null`.

## The image

The `Dockerfile` in the root builds the server, nothing else (the node runs on the user's machines). Its first stage, `poms`, copies the
root POM and the module folders the root POM lists (the platform and its protocol, `joi-core` with its protocol, `joi-protocol`, `joi-sherpa`, `joi-server`, `joi-node`,
`joi-extensions` and the submodule `llm-vaadin-commons-extensions`) and deletes everything in them but the POMs. The builder copies that
tree and runs `mvn dependency:go-offline` over the root reactor (without `joi-sherpa` and `joi-node`, which are not built there) before it
copies any source, so the libraries are downloaded again only when a POM changes; a source change starts at the build itself. A new
module of the reactor needs its folder in the `poms` stage, or the image fails with *Child module ... does not exist*. The builder copies
the sources and `.git` (for the commit that Administration shows) and runs one build of the root reactor, `mvn install -Pproduction -pl
joi-server -am`: the parent POM, the platform's protocol, the platform, the core's protocol, `joi-protocol`, `joi-core` and `joi-server`. The WAR has the production frontend bundle; a Jetty 12
stage runs it, started by `docker-entrypoint.sh` (it hands the data folder to the `jetty` user, opens the port of the converter page when `JOI_CONVERTER_PORT` is set, then drops root). The data folder is `JOI_DATA`
(`/var/joi/data`, the volume of `docker-compose.yml`), the health check is `/health`. The image has ffmpeg and headless Blender 5.2.1 with the VRM add-on (the official x86-64 build, checked against its sha256, in
`/opt/blender`, the add-on in `BLENDER_USER_RESOURCES` (the name Blender reads; the build checks, as `jetty`, that Blender uses that folder and loads the add-on); on another architecture it is left out with a warning, since blender.org has no ARM Linux build;
`--build-arg WITH_FFMPEG=false` / `WITH_BLENDER=false` leave them out). The user's guide is [Server (Docker)](../user/getting-started/docker-server.md).

```bash
docker compose up -d --build
```

The version the login footer and `GET /api/v1` show is `joi-version` in `joi-server/src/main/resources/META-INF/build-info/build-info.properties`,
which the pom filters to `${project.version}` (the one file filtered); `JoiApplicationInitializer` installs it as the platform's `BuildInfo`. A bump of
the `llm-vaadin-commons` submodule is a commit of its own pointer: build the platform again (`mvn install -DskipTests -pl llm-vaadin-commons/protocol,llm-vaadin-commons,joi-core/protocol,joi-protocol,joi-sherpa,joi-core`).
The same file names Joi to the platform: `application-name=Joi`, `application-id=joi` (the prefix of the platform's settings, data folder,
cookies and backups) and `application-manual` (the published manual).

## The extensions

The extensions that come with Joi are the model providers (`anthropic`, `google-genai`, `grok`) and the prompt history (`prompt-history`) of the
submodule `llm-vaadin-commons-extensions/` (OSGi bundles built against the platform only, version 2.0.0 of their own; `joi-extensions/pom.xml` lists
them as modules), and `marginalia-books`, `lingollm-usage` and `nomd` in `joi-extensions/`, extensions of Joi built against `joi-core` and the server's classes JAR, so `mvn install -DskipTests -pl joi-core,joi-server` comes first
(see [Extensions](extensions.md)). They are in the reactor but not in the server's image: build them with Maven, or in Docker (needs the Dockerfile's
`extensions` stage, the platform comes from the server's build; one Maven run builds all of them, tests not compiled, never with `-T`:
it saves no time and the AspectJ weaving of a thread per CPU runs out of heap):

```bash
mvn package -pl llm-vaadin-commons-extensions/anthropic,llm-vaadin-commons-extensions/google-genai,llm-vaadin-commons-extensions/grok,llm-vaadin-commons-extensions/prompt-history,joi-extensions/marginalia-books,joi-extensions/lingollm-usage,joi-extensions/nomd   # target/<name>-<version>.jar
docker compose -f joi-extensions/docker-compose.yml build
docker compose -f joi-extensions/docker-compose.yml run --rm extensions                       # the JARs in joi-extensions/build
```

Then copy the JARs into the `extensions` folder of the data folder (`./data/extensions` with the compose file) and restart the server, or load them
in Administration → Extensions.

## GitHub builds

Five workflows in `.github/workflows` (as Marginalia's) and Dependabot, besides `browser.yml` (below). All check out with `submodules: recursive`.

| Workflow | When | What |
|---|---|---|
| `test.yml` | every push and pull request | Builds the platform (no tests of its own), the protocols, `joi-sherpa` and `joi-core`, then runs the tests of `joi-core/protocol`, `joi-protocol`, `joi-core`, `joi-server` and `joi-node` (not the JavaFX part: without `-Pfx` the pom leaves its main and test classes out). Reports are an artifact when it fails. |
| `server.yml` | master, `v*` tags, pull requests that touch the core, server, protocol, extensions or Docker files | The WAR (`-Pproduction`) and the seven extension JARs as the artifact `joi-server`; the Docker image for `linux/amd64` and `linux/arm64`, each built on a native runner and smoke-tested (`/health` answers 200) before it is pushed. |
| `desktop.yml` | master, `v*` tags, pull requests that touch the desktop app, node, core, server or protocol | The desktop app (`-Pfx,production,desktop`, see [The desktop app](desktop.md)) on Linux x64 and arm64, Windows x64 and macOS arm64 and x64, with its installers, smoke-tested (the server starts, the API socket answers `POST /oauth/local` with 409 while the port answers 404, both programs and the `.deb` are there). The files are an artifact per platform and, for a `v*` tag, attached to the release. |
| `android.yml` | master, `v*` tags, pull requests that touch the Android app, the protocol or the renderer page | `mvn -Pandroid verify -pl joi-android -am` with JDK 21 and 25, the Android SDK and Node: `KotlinGeneratorTest`, Gradle's tests of the three modules and the debug APK as the artifact `joi-android-debug` (see [The Android app](android-app.md)). |
| `manual.yml` | master, pull requests that touch the manual | The manual to GitHub Pages. |

The image goes to `ghcr.io/<owner>/joi`: `edge` from master, and `<version>`, `<major>.<minor>` and `latest` from a `v*` tag. Pull requests only
build. A `v*` tag also attaches `joi-server-<version>.war` and `joi-extension-<name>-<version>.jar` to its GitHub release. The image holds no
extensions, as above: they are loaded from the data folder. The `linux/arm64` image has no Blender.

The release version is the tag: `tools/version_from_tag.sh` rewrites Joi's own POMs (not the POMs of the platform and the core, whose versions are their own) to
`1.2.3` for `v1.2.3` before every build. Other builds keep the version of `pom.xml`. To try it on a copy of the POMs:
`JOI_ROOT=<copy> GITHUB_REF=refs/tags/v1.2.3 tools/version_from_tag.sh`. `.github/dependabot.yml` opens grouped weekly pull requests for Maven,
the actions and the Docker base images. `test.yml` and `server.yml` do not build the node's JavaFX app; `desktop.yml` does, on each platform, with the natives of that platform
(`jcef.platform`, set by the profiles of the root POM).

## The node

The JavaFX node is behind the `fx` profile (OpenJFX 25, the embedded Chromium from `jcefmaven`, and the renderer page built by Vite):

```bash
mvn -Pfx compile exec:exec@run -pl joi-node                           # the JavaFX node
mvn -Pfx compile exec:exec@run -pl joi-node -Dnode.args=preview       # her cached body in Chromium, with no server
mvn -Pfx compile exec:exec@run -pl joi-node -Dnode.args="--joi-home-dir ~/.joi-dev"   # a node with a home of its own (or JOI_HOME_DIR)
```

Run it with `exec:exec@run` (`fx/Launcher`), not `javafx:run`, which leaves the Chromium jars off the class path. The renderer page is
`joi-node/src/main/renderer`; the server's `joi-model-viewer.js` is copied in at build time.

## The Firefox extension

`joi-browser/` is not in the Maven reactor. It is built with Mozilla's `web-ext` (`package.json`, run from `joi-browser/`):

```bash
npm run lint      # web-ext lint
npm run run       # a Firefox with the extension loaded, in a temporary profile
npm run build     # the zip, into joi-browser/target
npm run sign      # signed by Mozilla as an unlisted add-on: needs WEB_EXT_API_KEY and WEB_EXT_API_SECRET from AMO
```

`npm run sign` uploads the extension to addons.mozilla.org only to be signed: an unlisted add-on is not in the catalogue, and the signed
`.xpi` comes back into `joi-browser/target` to be installed from the file. AMO signs each version once, so a new signing needs a new
`version` in `src/manifest.json`. The manifest declares `data_collection_permissions: none` (AMO requires the key of every new extension;
what the extension sees goes only to the node on the same machine). web-ext is 10.x: 8.3 lost the file name of the upload on Node 26 and
AMO refused it as an unsupported file type.

`tools/sign_firefox_extension.sh [version]` does it in one step on a developer's machine: it sets the version when one is given, reads
the keys from `joi-browser/firefox.jwt.issuer` and `firefox.jwt.secret` (kept out of Git by `.git/info/exclude`), lints, signs, and names
the result `joi-browser/target/joi-browser-<version>.xpi`.

The workflow `browser.yml` lints and builds the extension on every change of `joi-browser/`, and for a `v*` tag sets the tag's version in
the manifest, signs it with the repository secrets `AMO_JWT_ISSUER` and `AMO_JWT_SECRET` and attaches `joi-browser-<version>.xpi` to the
release. A tag with a suffix, or a repository without the secrets, is built but not signed.

The keys come from the environment or those two files, never from Git. The node registers itself as the extension's native host with **Connect
Firefox** (see [Writing a node](nodes.md#the-browser-companion)).

## The desktop app

`mvn -Pfx,production,desktop package -pl joi-desktop -am` builds the server and the node into one installation, with a tray icon and a socket for the node: see
[The desktop app](desktop.md). The `fx` profile's npm step uses npm's cache first and the network for what is missing (`npm.mode`, default `--prefer-offline`; `--offline` there stops it from downloading, which fails with `ENOTCACHED` on a machine whose cache is empty), the natives of Chromium follow the machine (`jcef.platform`).

## Schema changes

Every entity change has a Flyway migration in `joi-server/src/main/resources/migration` (Hibernate only validates), including the
platform's tables. The first migration, `V1__platform.sql`, is frozen since 2026-11-23: it is never edited again, not even a comment, because Flyway
checks its checksum in every existing database. A schema change is a new migration next to it (`V2__<what>.sql`, `V3__...`), written
so that it runs on a database that already holds data (a default for a new `NOT NULL` column, a backfill; SQLite rebuilds a table to
drop or retype a column). `tools/upgrade_dev_db.py` belongs to the time before the freeze and is no longer used. A platform entity change
comes with Marginalia's own migration, and Joi adds the same columns in its own (`V2__resource_extended.sql` follows Marginalia's
`V33__resource_extended.sql`, when `Resource` became an `ExtendableEntity`; `V4__gpu_card_arbiter.sql` adds the columns of the platform's
card arbiter in 1.1.0, as Marginalia's `V34`). The platform's CHANGELOG says when an application needs such a migration.

A migration that changes a table of the platform or the core changes the database of the core's tests too: write it again with
`mvn test -pl joi-server -Dtest=CoreSchemaTest -Djoi.core-schema.write=true` (that run fails on purpose), read its diff, commit it in the submodule and install `joi-core`
(see [Testing](testing.md#the-core-and-the-assistant)).

A column that refers to another entity (an owner such as `joi_id`, too) stays nullable in SQL, even when the entity says
`nullable = false`: the administrator's cleanup sets the references of the purged rows to null before it removes them, and a `NOT NULL`
there fails the purge (`JoiCleanupTest`).

Classes that `FunctionCompiler` turns into her functions need their parameter names, so they are compiled with `-parameters`. Maven does
that; an IDE build of the platform must too (IntelliJ's ajc: *Command line parameters* `-parameters -g`), or the functions of her workspace
fail to compile and she is offered none (`WorkspaceTools` logs "The functions of the workspace could not be offered").

## The iOS app

`mvn -Pswift,ios verify -pl joi-ios -am` builds the app for the Simulator (Xcode and XcodeGen, macOS only; the profile `ios` adds the module, `swift` writes the
protocol's Swift package); it also builds the node's renderer page with npm (like the node) into `joi-ios/App/Renderer`. The Simulator build is signed ad hoc (the Keychain needs a signature's entitlements). See [The iOS app](ios-app.md#building-with-maven).
A device archive (`-Dios.skipArchive=false -Dios.team=<team id> -Dios.marketingVersion=x.y.z -Dios.buildNumber=n`) is what goes to TestFlight, uploaded by hand for now: see [The iOS app](ios-app.md#building-with-maven).
`tools/install_ios_device.sh` builds it for the iPhone plugged into the Mac, with automatic signing, and installs and launches it: see [The iOS app](ios-app.md#on-a-phone).

## The protocol in Swift

A change of a JSON Schema (or of `asyncapi.yaml`) also changes the generated Swift package of the iOS app, which is in Git: run
`mvn -Pswift process-test-classes -pl joi-core/protocol,joi-protocol` and commit what it writes, else `SwiftGeneratorTest` fails. See
[The protocol](protocol.md#the-swift-package).

The same goes for the Android app's Kotlin module: run `mvn -Pkotlin process-test-classes -pl joi-core/protocol,joi-protocol`, else `KotlinGeneratorTest` fails.

## The Android app

`mvn -Pandroid verify -pl joi-android -am` builds the renderer page, copies it into the app, and runs Gradle's tests and `assembleDebug` (the Android SDK in
`ANDROID_HOME`, a JDK 21 for Gradle). See [The Android app](android-app.md#building).

## Blender and ffmpeg

Conversion needs Blender with the VRM add-on (`joi.blender` / `JOI_BLENDER`, else Blender.app on macOS, else `blender` on the path); speech
needs ffmpeg (`JOI_FFMPEG`, else the path). Tests do not need either.

## The manual

`tools/retype_build.sh` builds this manual into `docs/` (needs `retype`). It runs Retype on one processor (`DOTNET_PROCESSOR_COUNT=1`)
and tries a failed build again, up to 3 times: Retype 4.6.0 writes pages in parallel into a collection that is not thread-safe, and a
build now and then fails with *Failed to deploy* for random pages. See
[Screenshots and the manual](screenshots-and-manual.md).
