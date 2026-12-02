---
label: Your first node
icon: device-desktop
order: 960
---

# Your first node

A node is the program on your machine where she appears and where you talk to her. The JavaFX node shows her body next to a
chat and plays her voice. See [The JavaFX node](../node/javafx.md) for all of it.

## Start it

With the [desktop app](desktop-app.md) the node starts with the server and joins it by itself: skip to *Choose her*.
Otherwise:

From the source tree (JDK 25 or newer; OpenJFX and the embedded Chromium are fetched by the build):

```bash
mvn -Pfx compile exec:exec@run -pl joi-node
```

The node keeps everything in one folder, its home: `~/.joi-client`. To keep it somewhere else, start the node with
`--joi-home-dir <folder>` or set `JOI_HOME_DIR` (the flag wins; `JOI_CLIENT` is the old name of the variable and still works). Each home has its own
login, cache and settings, so you can run a development node and your own side by side.

## Connect to the server

The first screen asks for the server's address, as `http://host:8080`. A server you connected to before is offered in the
list, the last one first. Press **Connect**.

![The first screen of the node](../../images/node-server.png)

How the node signs in depends on the server:

- On a development server (`mvn jetty:run`) with no authentication it needs nothing.
- Leave the token field empty and the node pairs by the **device grant**: it shows a code like `WDJB-MJHT` and a link. Open the link in the server's UI
  after you sign in, or open **User Settings → Access → Connect a device** and type the code, then press **Approve**. The
  node goes on by itself.
- Or type a **token** into the field: make one in **User Settings → Access → New API key** (with *Write*). See
  [Access tokens](../access.md).

The server and its pairing are remembered. The **Forget this server** button on the same screen removes them.

## Choose her

The node lists your assistants under *Who?*. Pick one and press **Open**. It remembers the last one and goes straight to her
next time.

While her body downloads the node shows what it is doing (downloading, unpacking, starting her renderer). The files are
kept by hash in the node's home (`~/.joi-client/cache`), so the next start is quick.

## The first greeting

When an assistant has never talked, she wakes up for the first time: the node shows her asleep (the animation you chose in her
Animations tab), the server starts her first turn, and when it is ready she plays her waking-up animation and speaks. She
says what she can do and what she thinks of her body. After that, whenever you come back she greets you in a way that fits how
long you were away.

Type in the chat to answer her. Her voice plays when she has a speech model.
