---
label: Privacy
icon: lock
order: 410
---

# Privacy

Joi runs on your machine, and what it sends out is what you set up.

## Where the data lives

- **The data folder** (`~/.joi`, or `JOI_DATA`) holds everything the server keeps: the database with her conversation, memories,
  tasks and settings, and your uploaded files. Nothing is stored anywhere else.
- **Secrets** (model keys, search keys, tokens of page readers, proxy passwords) are stored encrypted with the key in
  `secret.key` in that folder. A secret is never shown again, logged, or returned by the API; a field says it is saved and an
  empty field keeps it.
- **A node** keeps its settings and its cache of her body in its home folder (`~/.joi-client`, or the one you name with `--joi-home-dir`), its credentials
  readable by you alone.

## What leaves the machine

- **What you say and what she remembers** go to the text models you configured. Point her at a local model server and it stays
  on your network.
- **Speech** is made by the speech server you configured.
- **Web search and reading pages** go to the sources you configured. In the web search options, **Only sources and readers on my
  own network** allows only the sources and page readers you marked **On my own network**; others are refused.
- **Pictures for descriptions** (snapshots of a body, your images) go to your multimodal model.

## Privacy mode

Privacy mode is for a talk that should not leave the house while she otherwise uses a model outside it. It is a switch per
assistant.

**What you need.** At least one text model that runs on your own network, marked **Private (runs on my own network)** in its dialog
(Models tab) and used for **Chat**. Without one, privacy mode can't be turned on. A model without the mark is *external*: it only
ever gets what is public.

**Which model does what.** Each role has a second box beside it, its model **in privacy mode**: **Chat**, **Deep reasoning** and
**Auxiliary** in [User Settings](settings.md) (General) and her [About](jois/persona.md#about) tab, **Summary** with the summary settings.
Each lists only the models marked Private and used for that role. Her choice wins over yours; empty takes, in order, the role's
normal model when it is private, the first private model used for the role, and then the role the work falls back to (summary →
auxiliary → deep reasoning → chat). A role with no private model at all does not run in privacy mode: its work is refused, never sent
out.

**How to switch it.**

- In the web UI: **Privacy mode** at the top of her [Chats](jois/chats.md) tab.
- On the JavaFX node: the **Private** button under the chat.
- On the terminal node: `/private on` and `/private off`.
- On the phone (iOS, Android): **Privacy mode** in the menu over her body; a lock shows while it is on.
- Ask her: "let's go private", "privacy mode off". She switches it with her function `set_privacy_mode`, from her next reply on:
  the message that asks her still goes to the model she is on, and the reply in which she turns it off is still private. So say the
  private thing once she has turned it on.

Every client shows the mode as the server has it, so switching it on one shows it on all. A note in the chat says when it was turned on
or off, and by whom.

When she starts to greet you while the mode is on, **Stop** her and turn it off: she greets you then outside it, with the events that wait.
The results of tasks, alerts and extensions that came in privacy mode are told only in it.

**While it is on:**

- Every role runs on its model in privacy mode (see above): her turns on the chat one, her tasks on the deep reasoning one, the full
  texts of summaries on the summary one.
- A task (a web search, reading a page) that a private message started runs on a private model even when privacy mode is off by the
  time it runs. Without a private deep reasoning model (or one it falls back to) it fails and says so.
- What is said is private. Each message shows a lock in the Chats tab.
- What she writes down is a private memory. So is a memory you add in the Memories tab.
- A file she writes, makes, copies or moves in [her workspace](tools/workspace.md#private-files) is private.
- Her system prompt says that privacy mode is on.
- She reads the **private versions** of her body's descriptions where you wrote them (see [Appearance](bodies/appearance.md#private-versions)):
  how she looks, the sentences of her parts, the descriptions of her bodies and of her outfits. Where a private version is blank, the public
  text is used.
- She can play and hold her **private animations** (see [Animations](animations/animations.md#private-animations)). Outside privacy mode she
  does not know them, and a stance of one ends when privacy mode is turned off.
- An image you send is seen only by a private model: the private model of the turn when it takes images, else a private model that
  takes images describes it. Without one she can't take images in privacy mode (the attach button is off), so an image never goes out.

**Afterwards, with privacy mode off,** on any model, including one marked private (what she says then is not private, so it
would reach an external model later):

- Her history leaves the private messages out. In their place there are two notes, that privacy mode was turned on and that it
  was turned off, with their times.
- Private memories are not recalled.
- Her [private files](tools/workspace.md#private-files) are not there for it.
- Summaries give their **public text** only (see below).

**Summaries.** A summary of a time with private messages in it has two texts. The **full text** is written by a private model from
all the messages. The **public text** is written by the summary model from the messages with the private ones left out and the two
notes in their place. The same goes for a day, a week, a month and a year made from such summaries. Her turns in privacy mode read the full
texts, all the others the public texts. You can read and edit both in the [Summaries](jois/summaries.md) tab. Without any private
model only the public text is written, and what was private is in no summary.

A private model on your own computer often reads much less at once than an external one. Joi sizes the work for the model that does it:
the private model gets the conversation in smaller parts, a long week or month is summarized in pieces first, and in privacy mode the
conversation is summarized early enough for your private chat model's context. This is checked the moment you turn privacy mode on or
off: if the conversation is too long for the model she now answers on, its oldest part is summarized right away, so her first reply does
not wait for it. A conversation that fits is left as it is.

## Private tools

A tool can be marked **private**. She then gets it **only in privacy mode**: outside it she does not get the tool at all, even when her
chat model runs on your own network. So what she asks a private tool and what it finds stay private, as everything else in privacy mode
does: her reply is private, and an external model later sees only that privacy mode was on.

- **The server's tools** (web search, reading pages, her own search) and the tools of extensions: the **Privacy** select next to the
  permission in **User Settings → Tools**, the **Tasks** tab of her dialog (for her alone) or **Administration → Tools** (for everybody).
  *Inherit* takes the next level, as the permission does; the administrator's *Private* holds for everybody below it. A task of a private
  tool (a web search, an extension's task) runs only while privacy mode is on, on a private model. If you turn privacy mode off before it
  ends, it fails and she is told nothing of what it found.
- **The tools of a node** (files, shell, browser, clipboard, notifications) are marked on the node: **Joi → Private tools** on the
  JavaFX node, `/tools private <tool>` and `/tools public <tool>` on the terminal node (`/tools` lists them).

To use a private tool, turn privacy mode on first, then ask her.

**Not covered yet:** in privacy mode, the search sources and page readers of her web tools and speech are not kept local by it. Use
local ones (**Only sources and readers on my own network**), or switch the web tools off, if that matters.

## What she may do

Her tools are under a permission chain. A server tool asks you before it runs unless you allowed it, and an administrator can
forbid it altogether. A page she fetches is treated as data, not as instructions to her. See [Server tools](tools/index.md).

## Access

The API takes tokens and device pairings that you make and can revoke at any time. See [Access tokens](access.md).
