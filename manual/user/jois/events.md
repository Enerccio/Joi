---
label: Events
icon: bell
order: 860
---

# Events

Whatever changes around her reaches her as an **event**: a line in the conversation, shown in the middle of the transcript with
its kind. She reads it as something that happened, and may answer in her own words.

## The kinds

| Kind | When |
|---|---|
| `persona.renamed`, `persona.user_renamed`, `persona.personality`, `persona.voice` | you changed her name, your name, her personality or her voice (after you have talked) |
| `body.switched` | she got her first body, was put into another, or lost hers |
| `body.part_switched` | a part of her body was switched |
| `body.outfit_changed` | you put an outfit on her |
| `body.added` | a new body or outfit exists (told once, when you close the body dialog) |
| `body.described` | you used a new description for a model of hers |
| `node.task_ended`, `task.ended` | a task she started ended: done, failed, denied or cancelled (`task.ended` while it waits for a node) |
| `node.first_boot` | she woke up for the first time on a node |
| `node.connected` | you came back to her on a node |
| `node.looking_glass_entered`, `node.looking_glass_exited` | you moved her onto the Looking Glass or back |
| `node.server_restarted` | a node connected again after the server was down |
| `mood.changed` | you chose her mood in the Joi dialog (her own `set_mood` is not told to her) |
| `node.part_switched` | you changed a part of her on a node |
| `alert.went_off` | an [alert](alerts.md) she set went off: her note and what her function answered |
| `extension.<extension>.<kind>` | an [extension](../extensions/index.md) told her something |

Changes in her setup are staged: you save, and she gets one event of what changed, not one per field.

## When no node is connected

An event that happens while she cannot take it (every node is shut down and you add an outfit in the browser) is kept. When a
node of hers connects, the waiting events go to her with her greeting, in the order they happened, in **one turn**, so she
can still react ("oh, a new outfit?") and greets you once. They are merged first:

- a part switched again and again is one event from the first state to the last; one that ended where it began is dropped;
- a name, her personality or her voice changed several times is the steps in a row, or nothing if the value came back;
- her mood changed several times is the steps in a row, or nothing if it came back;
- a body described again, an outfit put on again: the last one;
- an event about a body that is gone, and any older than a week, is dropped (a task's result is always told).

An event counts as told once her reply is in the chat. She finishes it also when the node goes away. When her reply
fails or you stop it, the events are listed in the Events tab again, and she is told after her next reply or when you choose **Greet me**.
When you turn [privacy mode](../privacy.md#privacy-mode) off while she is being told, she is told again outside it, as she does not know there what was private; the
results of tasks, alerts and extensions that came in privacy mode stay private: they wait until the mode is on.

### The Events tab

The **Events** tab of her dialog lists the events that wait for her, in the order she will be told them: the oldest first. Each
card shows the kind, the text she will read and when it happened. The trash button deletes an event after you confirm: she is never
told it. The list is read again each time you open the tab.

**Greet me** has her greet you now, on the connected device you used last, with the events that wait. The apps have it in their menu too.

## The texts

What she is told is made from templates you can change: see [Persona and personality](persona.md). The greeting when you come
back, her first waking up, the Looking Glass events and the server-restarted event each have one; so has what an extension tells her
(*Extension reports*: the extension's name and its report, marked as data). The greeting knows how
long you were away and the times: when you last talked and when you are back, so she can tell a night's sleep from a lunch break.
