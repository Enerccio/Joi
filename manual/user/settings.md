---
label: User settings
icon: gear
order: 440
---

# User settings

The **User Settings** tab is your defaults for every assistant. It has a **Save** button and **Discard changes**; while changes
are unsaved the other parts of the page wait.

![The General tab](../../images/settings-general.png)

## General

The same fields as an assistant's About tab: **Assistant name**, **Your name**, **Personality**, **Chat model**, **Deep reasoning
model**, **Auxiliary model**, **Summary model**, each with its model **in privacy mode** beside it (see [Privacy](privacy.md#privacy-mode)), **TTS model**, **Voice actor**, plus:

- **New day starts at**: when the day changes for her (04:00 by default). The daily mood is rolled at the first chat after it,
  so a late night still counts as the same day.
- **Summary model**, **Summarize after a pause (minutes)**, **Summarize on her own when the conversation grows**, **Summarize after (share of the context)**,
  **Always summarize after (share of the context)** and
  **Week / Month / Year summary at**: how and when the conversation is written down as summaries. See [Summaries](jois/summaries.md).
- **A phone may be away unnoticed (minutes)**: the phone closes the Joi app when it sits idle, and the app connects again when you
  open it. Back within these minutes (10 by default), she does not greet you for it, as if it never left. Meanwhile she keeps
  the phone's tools (she is told it is away if she uses one), so a local model does not have to read her whole conversation
  again because the phone went and came back. Later, she greets you as usual. 0 turns it off. Only phones count: a desktop node that starts again is greeted. This one is yours only, not in her
  About tab.

A field she leaves empty uses these; her dialog shows them greyed out.

## Prompts

Every prompt sent to a model is a template: the master system template, the conversation, day, week, month and year summary prompts, the memory prompt, the
appearance, outfit and part prompts, the web section of her system prompt, the web task and task event prompts, and the texts of the events she is told. An empty
field uses the built-in text. A field whose text differs from the built-in one has its (i) in red, and the (i)'s **Compare
with the inherited text** shows the two side by side to edit; see [Persona and personality](jois/persona.md).

![The Prompts tab](../images/settings-prompts.png)

## Personalities and Moods

The lists of built-in and your own personalities and moods, with **Add personality** and **Add mood**, edit, **Clone** and **Reset to
the default**. A row says whether it is built-in, changed or your own. See [Persona and personality](jois/persona.md).

![The Personalities tab](../images/settings-personalities.png)

## Access

Your tokens and devices. See [Access tokens](access.md).

## Tools

Your permission for every [server tool](tools/index.md) and your web search setup.

## Extensions

What the installed [extensions](extensions/index.md) offer you, a panel each, folded. A panel shows up when an administrator loads the
extension and goes when it is unloaded, without reloading the page. The **Prompt history** extension's panel has **Show prompt history**: the
last 20 requests the pages of your browser session sent to the models while you waited, newest first,
each with what was sent, the reasoning and the response. Her turns, summaries and tasks run in the background and are not in it, not even
the ones you started in the Chats tab. It is kept in memory for your session only and is gone when you log out or the
server restarts. What was sent for each of her messages is kept with the message anyway: see [Chats](jois/chats.md#what-was-sent-to-the-model).
