---
label: Persona and personality
icon: person
order: 890
---

# Persona and personality

## About

The **About** tab of her dialog sets who she is:

| Field | Meaning |
|---|---|
| **Assistant name** | what she is called; empty is *Joi*. Her prompt uses it as `{{char}}` |
| **Your name** | what she calls you; empty is the name of your account. Used as `{{user}}` |
| **Personality** | who she is, see below |
| **Chat model**, **Deep reasoning model**, **Auxiliary model** | the [model roles](../models/index.md) |
| **... in privacy mode** | beside each role, the model it uses while [privacy mode](../privacy.md#privacy-mode) is on: only models marked Private and for the role are listed; empty takes your choice, then the role's model when it is private, then the first private model for the role |
| **TTS model**, **Voice actor** | her [voice](../models/speech.md) |

Empty fields use your [User Settings](../settings.md), shown greyed out. After you have talked, a change of her name, your name
or her personality is an [event](events.md): she is told, and can react in her own words.

## Personality and mood

**Personality** is who she is, and stays. **Mood** is how she is today.

![The Personalities tab of User Settings](../../images/settings-personalities.png)

![The Moods tab of User Settings](../../images/settings-moods.png)

The built-in personalities are *Neutral assistant*, *Warm companion*, *Cheerful*, *Sarcastic*, *Kuudere*, *Dandere*, *Tsundere* and
*Yandere*. A personality changes her tone and banter, never what she does: it does not make her refuse an approval or hold
back help.

The built-in moods are calm, happy, playful, curious, affectionate, focused, sleepy, grumpy, melancholic and excited. At the
first chat after the day starts (**New day starts at** in User Settings, 04:00 by default) one is rolled by weights, and it
stays for the day. The mood's text comes into her prompt as it sounds in her personality, and her voice picks the actor's voice
for that mood.

You can also change it yourself during the day: in the Joi dialog (**About → Mood today**). She is told about it in her next
turn, and her face follows at once. She can change it herself too, when the conversation moves her (a joke makes her playful):
that stays a note in the conversation, and she is not told about it again.

You manage both in **User Settings → Personalities** and **Moods**:

- Change a built-in one, or add your own (**Add personality**, **Add mood**). An empty field keeps the default. **Reset to the
  default** brings the built-in text back.
- **Clone** copies a personality (built-in or yours) under a new key and opens it, so you can vary one without losing it.
- For a mood: its **Roll weight** (0 never rolls it), its **Voice delivery** and its **Expression**: the soft expression her
  face shows in it (with its **strength**), and whether her **eyes** are half closed or wide. A mood of your own has none until you
  choose one; **None** turns off the face of a built-in mood. A personality can say how each mood sounds
  in it (**How the moods sound in this personality**); a mood it says nothing about uses the mood's own text.
- A personality can have a text under **When she is asked to change a part of her body**. Empty: the change is made and she
  only reacts. With a text she decides whether to allow it, and says why if she refuses ("If the user begs, consider
  allowing it."). It covers the look of her body only, never a tool, an approval, a task or help.

![The dialog of a mood, with its face](../../images/mood-dialog.png)

## Templates: every prompt can be changed

![The Templates tab of her dialog](../../images/joi-templates.png)

Every prompt sent to a model is a template you can edit: her **master system template**, the memory prompts, the body section and
*Her body now* (what she wears, how she looks and her stance, added to your newest message only: a change of them does not make the model
read her whole history again),
the appearance, outfit and part prompts, the web section of her system prompt, the web task prompt, and the texts of the events she is told. They are in two
places: **User Settings → Prompts** (yours, for all assistants) and her **Templates** tab (hers alone). Empty falls back to
the next one in the chain.

- Templates are Handlebars. Sections such as `{{ '{{#memories}}' }}...{{ '{{/memories}}' }}` are left out when there is nothing to put in
  them. The variables of each template are described next to it.
- A template whose text differs from the one it inherits (yours from the built-in text; hers from yours, else the built-in
  text) has its **(i)** in red. The (i) then has **Compare with the inherited text**: the inherited text on the left, this
  one on the right to edit, and the words that change under them. **Use the inherited text** and **Undo the changes** fill
  the right side; **Save** (or Ctrl+Enter) puts it into the field, which is then stored as if you had typed it (her tab at
  once, User Settings with its Save). The same works for the texts of a personality or a mood.
- **Preview the system prompt** shows what her system prompt is now.
- An invalid template is reported and not stored.
- The server adds what she needs around your text (tools, approvals, her body state), so editing the persona cannot break them.
