---
label: LingoLLM
icon: mortar-board
order: 905
---

# LingoLLM

With this extension she can see what you learn in LingoLLM, the language-learning application: which languages you learn and at what
level, and what you did on each day (lessons, reviews, new words and kanji, tests, stories, chats). She can also keep an eye on your
studying: ask her to, and she sets an **alert**. At the time you agreed on, the extension checks LingoLLM and tells her what you did that
day, or that you did nothing, so she can praise you or remind you. And she reads and writes your **notes**, the ones of LingoLLM's Notes tab.
Writing notes is the only thing she changes in LingoLLM, and only with a key that may write.

Joi and LingoLLM share nothing but a key: they can run on different servers. Joi talks to LingoLLM's HTTP API with a key you make there.

## 1. Make a key in LingoLLM

In LingoLLM, open **Settings → API keys** and click **New API key**:

- **Name**: something that tells you what uses it, for example *Joi*.
- **Access**: **Read**, and **Write** too if she may write your notes. With Read only, she sees everything and is told when she tries to
  write a note that the key may not.
- **Expires**: as you like. When the key expires, she cannot see your learning until you set a new one.

LingoLLM shows the key once. Copy it. Only administrators and users with the permission *API access* can make keys; ask your LingoLLM
administrator if the tab says you cannot.

## 2. Set it in Joi

The administrator loads the extension (the JAR `lingollm-usage`, see [Managing extensions](../administration/extensions.md)). Then, in
**User Settings → Tools**, the section **LingoLLM** has two fields:

| Field | |
|---|---|
| **LingoLLM's address** | The address you open LingoLLM at, for example `https://lingo.example.org`. `/api/v1` is added for you. |
| **API key** | The key from step 1. It is stored protected and never shown again: the field then says *Saved*. Leave it empty to keep it; type a new one to replace it. |

Click **Save**. An administrator can set both in **Administration → Tools** for everybody; each field you set yourself takes the place of
the administrator's. Until the address and a key are set, she is not offered the functions at all.

## What she can do

| Function | What it does | Permission by default |
|---|---|---|
| `lingollm_profiles` | Lists your language profiles: the name, the language, your level and your note. | Allow |
| `lingollm_usage` | What you did, all profiles or one, today or up to a year back (a week when she does not say): logins, lessons finished, answers graded (right and wrong), items learned for the first time, SRS levels up and down, tests, stories, chat messages, and your login streak. | Allow |
| `lingollm_alerts` | Sets, lists and removes her alerts. | Allow |
| `lingollm_notes` | Lists the notes of a language profile (all, or one category: grammar, words, other) and reads one whole. | Allow |
| `lingollm_write_note` | Writes a new note, changes one (its title, category, text, or whether LingoLLM's lesson planner gets it), or deletes one into LingoLLM's trash. Needs a key with Write. | Allow |

All of them run at once, in her reply. They are on the [permission](../tools/permissions.md) rows of the Tools tabs and her Tasks tab:
*LingoLLM: list the language profiles*, *LingoLLM: what was learned*, *LingoLLM: alerts*, *LingoLLM: read the notes* and *LingoLLM: write
the notes*. To let her read your notes but never change them, deny *LingoLLM: write the notes* (or give her a key with Read only). Deny one to take it away; *Ask* takes it away
too, as nobody can be asked during her reply.

## Alerts

Ask her, for example: *"Check every evening at nine whether I did my Japanese, and nag me if I didn't."* She sets an alert with a time and a
note of what it is for. At that time the extension asks LingoLLM what you did that day and tells her, with her note, as an
[event](../jois/events.md). She then says what she makes of it.

- The time is a cron expression, which she writes for you: `0 21 * * *` is every day at 21:00, `30 19 * * MON-FRI` workdays at 19:30. The
  times are the Joi server's clock (she is told its time zone). An alert goes off at most once an hour, and she has at most ten.
- "That day" is LingoLLM's day: today on LingoLLM's server.
- When a node of hers is connected, she is told at once and answers there. Otherwise the event waits in her dialog's **Events** tab and she is
  told when a node connects. You can delete it there, so she never hears it.
- Ask her which alerts she has, or to remove one; she lists them with their next times.
- The alerts are kept with her, so they go on after a restart of the server. An alert whose time came while the server was down is not made up
  for. While the extension is not loaded, nothing goes off; the alerts are there again when it is loaded.
- When LingoLLM cannot be reached at that time, she is told so, with the reason.

## Notes

Ask her, for example: *"Write a note in my German profile about the dative prepositions"*, or *"Add* seit *to that note"*. She writes it
in Markdown, as LingoLLM's note dialog does, picks the category and the profile, and tells you what she wrote. A change of the text
replaces it whole, so she reads the note first. Deleting a note moves it to LingoLLM's trash, where you can restore it.

## When it does not work

| What she says | Why |
|---|---|
| *LingoLLM is not set up* | The address or the key is missing in User Settings → Tools (or the administrator's). |
| *LingoLLM does not take the key (401)* | The key is wrong, revoked or expired, or its user lost *API access*. Make a new one. |
| *The key may not do that (403)* | The key has no *Read*, or, when she writes a note, no *Write*. |
| *LingoLLM has no such thing (404)* | LingoLLM is older than its usage API: update it. |
| *LingoLLM could not be reached* | The address is wrong, or LingoLLM is down, or the Joi server cannot reach it (a firewall, a container network). |
| *No profile "..."* | No profile has that name or language. She is told the names of your profiles. |

!!!warning What she reads goes to the model
What you learned (the names of your profiles and the counts) and the notes she reads go to her chat model. With a model of an outside provider, it goes to that
provider.
!!!
