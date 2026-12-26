---
label: Architecture
icon: versions
order: 790
covers:
  - DESIGN.md
  - pom.xml
verified: be08c65
---

# Architecture

```
joi-server ("brain")                                joi-node ("ears, hands, face")  one per machine
 - LLM tool loop, model roles                WS     - her body's files, cached by hash
 - memory, moods, events            <------------>  - the chat, talking to her, her voice
 - TTS through speech servers                       - tools of the machine, with their tier
 - bodies, animations, conversion                   - answers to the questions of her tasks
 - Vaadin UI, HTTP API                                       |
                                                              | local HTTP + server-sent events
                                                     renderer page (three.js + VRM)
                                                     in Chromium (JCEF), or in the user's Chrome
                                                     for the Looking Glass
```

## The server

A Java 25 WAR on the platform llm-vaadin-commons (see [below](#the-platform-underneath)): Spring wired in XML with no Spring Boot, Hibernate on SQLite with Flyway,
and Vaadin Flow for the UI with no separate REST API for it. It owns everything: the conversation, her memories and summaries, her bodies, the
converted models, animations, speech, and the permission to use tools. It runs the model calls, so the same server serves any
number of nodes.

Its code is two modules: `joi-core`, the character with her conversation, body, voice and their UI, and `joi-server`, the WAR, which adds what makes her
an assistant. The core is a repository of its own and a git submodule of Joi. See [The core](core.md).

A turn of hers is a chain of asynchronous steps (see [A chat turn](chat-turn.md)). Server-side tools (memory, web, bodies, animations)
are functions the turn offers; the nodes' tools join each turn (`NodeServiceImpl` is one of its `TurnToolProvider`s) while the node is connected (a phone's also while it is away within its window, so the start of the prompt stays the same).

## The nodes

A node is any client of the node WebSocket (`/api/v1/node`). The reference node is Java, so it runs on macOS, Windows and Linux. It
holds no brain: it downloads her body (`.joim` and `.joia`) by hash, draws it, plays her speech, offers its tools, and asks the user
about the tasks that wait. Its harness (files and the shell of its machine) is decided on the node alone, under a policy the server cannot change. A Firefox extension (`joi-browser/`) reaches the node on its machine through native messaging, so her tools can work in the user's browser. See [Writing a node](nodes.md). The phone apps are nodes too: a native Swift app
([The iOS app](ios-app.md)) and a native Kotlin app ([The Android app](android-app.md)), whose protocol types are generated from the schemas (see [The protocol](protocol.md#the-swift-package)).

## The renderer

Her body is drawn by a web page, `joi-model-viewer.js` (three.js and `@pixiv/three-vrm`, `@pixiv/three-vrm-animation`), the same code the
server's UI uses for its previews. In the node the page is served on `127.0.0.1` (a random port and a secret path), driven over
server-sent events, and shown by Chromium (JCEF) in the JavaFX pane. On a Looking Glass the page runs in its Looking Glass mode in the
user's own Chrome, full screen on the display. The iOS app shows the same page in a `WKWebView`, with no server: it calls the page and the page tells it back (see [The iOS app](ios-app.md)); the Android app does the same in a `WebView` (see [The Android app](android-app.md)). Her mouth is read from her voice by the page itself (`joi-lipsync.js`; see *Her mouth* in [Writing a node](nodes.md)).

## The protocol

The node protocol is a public API: JSON Schemas and an AsyncAPI document are the source of truth, and the Java records follow
them (see [The protocol](protocol.md)). The server treats every node the same.

## The platform underneath

Joi is built on llm-vaadin-commons, the platform layer it shares with Marginalia: entity base classes, users and permissions, the AI / inference layer and its OpenAI
compatible implementation, function and tool definitions, templates, GPU locks, jobs, trash, backups, the login of clients of the HTTP API
(keys, the OAuth device login, the local socket; its wire format the module `llm-vaadin-commons/protocol`) and the generic UI widgets.
It is the submodule `llm-vaadin-commons/`, pinned at a commit (packages `com.github.enerccio.llm.commons`). Bump it on purpose and
never edit it from this repository. Joi names itself to it in `build-info.properties`: the name `Joi` and the id `joi`, the prefix
of the platform's settings (`joi.*`, `JOI_*`), the data folder `~/.joi`, the browser keys, the saved-login cookies and the
backups (`joi-*.sqlite`). The label of the derived secret keys is `marginalia` (`secretLabel` on the `configuration` bean) and never
changes: what an installation has stored was derived with it.
`MARGINALIA.md` lists what Joi uses and what it provides itself.

## Data

One data folder (`JOI_DATA`, default `~/.joi`) holds the SQLite database, `secret.key` (AES-GCM for stored secrets) and the files of the
users as platform `Resource`s. Files go through the disk, never through memory: uploads stream into a file, downloads stream
from a file, exports and imports are streams through temp files. A file that is on the disk becomes a `Resource` with `ResourceService.saveFile`
(the platform hashes it, shares the file of an equal one and picks the folder); a service never builds a `Resource` by hand, and an upload handler writes into
`ResourceService.newUploadFile()`.
