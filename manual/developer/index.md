---
label: Developer guide
icon: code
order: 800
expanded: true
covers:
  - DESIGN.md
verified: be08c65
---

# Developer guide

For people who build Joi from source, change it, write a node, or call its API. The pages are written against the code and
carry the commit they were last checked against (`tools/check_dev_docs.py` lists the pages whose code changed since).

`DESIGN.md` at the root of the repository is the design and the source of truth for decisions; these pages describe what the
code does.

## The modules

| Module | What it is |
|---|---|
| `joi-core/protocol` | the core's part of the public API, in the core's submodule: JSON Schemas, `openapi-core.yaml`, the `.joim` and `.joia` containers, and the Java records that follow them. It needs only Gson and the platform's wire format of the login |
| `joi-protocol` | the public API: the core's protocol and what the assistant adds to it, `openapi.yaml` (the whole HTTP API), `asyncapi.yaml` (the node WebSocket), their JSON Schemas and records |
| `joi-sherpa` | sherpa-onnx (its Java API and the natives of one machine) as one JAR, for the voice input of the node |
| `joi-core` | the core of the server (a JAR), a git submodule with a repository of its own: the character, the LLM tool loop, memory, moods, bodies, speech, the API of the chat and the Vaadin UI |
| `joi-server` | the server (the WAR): the core, and what makes her an assistant: nodes, events, alerts, the web, tasks, tools, extensions |
| `joi-node` | the reference node: server client, node socket, avatar director, the terminal node and the JavaFX app with its renderer |
| `joi-desktop` | the desktop app: the server with a tray icon and the node in one installation (jlink, jpackage), behind the root POM's profile `desktop` |
| `joi-client` | the client app: the node alone as a native app, for a computer whose server runs elsewhere, behind the profile `client` |
| `joi-ios` | the iOS app: the protocol in Swift generated from the schemas, the client, and the app with her body in a web view; in the reactor with the profile `ios` |
| `joi-android` | the Android app: the protocol in Kotlin generated from the schemas, the client, and the app with her body in a web view; in the reactor with the profile `android` |
| `joi-browser` | the browser companion, a Firefox extension that talks to the node; built with `web-ext`, not in the reactor |
| `llm-vaadin-commons/` | a git submodule of the platform, the layer Joi shares with Marginalia |
| `llm-vaadin-commons-extensions/`, `joi-extensions/` | the platform's extensions as a git submodule (the model providers, the prompt history) and Joi's own (`marginalia-books`, `lingollm-usage`, `nomd`), OSGi bundles |
| `manual/`, `screenshots/` | this manual and the scripted environment that takes its pictures |

## Where to start

| You want to | Read |
|---|---|
| build and run it | [Building](building.md) |
| package it for one computer | [The desktop app](desktop.md) |
| see how the pieces fit | [Architecture](architecture.md) and [Project structure](project-structure.md) |
| know which module a class belongs to, or build another application on the core | [The core](core.md) |
| change the UI | [The UI](ui.md) |
| change how she answers | [A chat turn](chat-turn.md) |
| add a server tool | [Server tools](tools.md) |
| touch models, outfits, profiles or animations | [Bodies and models](bodies.md) |
| change what she is told | [Events](events.md) |
| change what stays private | [Privacy mode](privacy.md) and [Summaries](summaries.md) |
| see what the server does and for whom | [Jobs](jobs.md) |
| add features without changing the server | [Extensions](extensions.md) |
| call the API or write a node | [The protocol](protocol.md) and [Writing a node](nodes.md) |
| work on the voice input of the node | [Voice in](voice.md) |
| work on the iPhone app | [The iOS app](ios-app.md) |
| work on the Android app | [The Android app](android-app.md) |
| write tests | [Testing](testing.md) |
| retake the pictures of the manual | [Screenshots and the manual](screenshots-and-manual.md) |
