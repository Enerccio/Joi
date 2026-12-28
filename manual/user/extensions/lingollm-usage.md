---
label: LingoLLM
icon: mortar-board
order: 905
---

# LingoLLM

With this extension she can see what you learn in LingoLLM, the language-learning application: which languages you learn and at what
level, and what you did on each day (lessons, reviews, new words and kanji, tests, stories, chats). She can also keep an eye on your
studying: ask her to, and she sets an [alert](../jois/alerts.md) that reads at the time you agreed on what you did that day, or that you
did nothing, so she can praise you or remind you. And she reads and writes your **notes**, the ones of LingoLLM's Notes tab.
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
| `lingollm_notes` | Lists the notes of a language profile (all, or one category: grammar, words, other) and reads one whole. | Allow |
| `lingollm_write_note` | Writes a new note, changes one (its title, category, text, or whether LingoLLM's lesson planner gets it), or deletes one into LingoLLM's trash. Needs a key with Write. | Allow |

All of them run at once, in her reply. They are on the [permission](../tools/permissions.md) rows of the Tools tabs and her Tasks tab:
*LingoLLM: list the language profiles*, *LingoLLM: what was learned*, *LingoLLM: read the notes* and *LingoLLM: write the notes*. To let her read your notes but never change them, deny *LingoLLM: write the notes* (or give her a key with Read only). Deny one to take it away; *Ask* takes it away
too, as nobody can be asked during her reply.

## Alerts

Ask her, for example: *"Check every evening at nine whether I did my Japanese, and nag me if I didn't."* She sets one of her
[alerts](../jois/alerts.md): every day at 21:00 her function `lingollm_usage` reads what you did that day, and she is told it with her
note. The time is the Joi server's clock; "that day" is LingoLLM's day. When LingoLLM cannot be reached then, she is told why.

Alerts set by an older version of this extension (it kept them itself) become her own alerts when the extension is loaded, with the
same times and notes.

## LingoLLM tells her

So far she reads LingoLLM when she is asked or at the time of an alert. LingoLLM can also **tell her** what you do as you do it: a study
session, a lesson finished, a test, a translation graded, the reviews waiting in the morning, a streak at risk in the evening. LingoLLM sends
each event to Joi (a *webhook*) and she hears of it as of her other events: what happened, for her to bring up or not.

1. **In Joi**, open her dialog → **Tasks** → **Extension settings** → **LingoLLM**. **LingoLLM's webhook address** is her address: copy it
   (it is hers alone; each assistant has her own).
2. **In LingoLLM**, open **Settings → Webhooks** and add a webhook: paste the address, pick the events, save. LingoLLM shows a **secret** once:
   copy it.
3. **Back in Joi**, in the same section, paste it into **Webhook secret** and click **Save**.
4. In LingoLLM, send the test. LingoLLM shows the delivery as delivered (Joi answers it and tells her nothing).

The webhook needs only the secret: it works without the address and key above, though she then cannot look anything up herself.

| Field | |
|---|---|
| **Webhook secret** | The secret LingoLLM showed. Calls not signed with it are refused. Stored protected, never shown again. |
| **Webhook events she hears of** | Which events become events for her, separated by commas, for example `lesson.finished, streak.at_risk`; `summary.*` for all that start so. Empty: all of them. |

What LingoLLM can send, and what she hears:

| Event | She hears |
|---|---|
| `study.answered` | your study session: per language, how many answers and how many right, the words you got wrong, and how many items started, went up or down a level or were burned. LingoLLM sends one per card; she hears them as one event once no answer came for 3 minutes (at most 30 minutes after the first) |
| `lesson.finished` | the lesson, its items and how many exercises were right |
| `test.finished` | the test's score, the questions right, and the level a grade test gives |
| `translation.graded` | the score of a translation exercise, how its sentences were judged and LingoLLM's summary |
| `practice.synced` | that WaniKani or Bunpro was synchronized: the answers there and the items whose level moved |
| `reviews.due` | the reviews and new items waiting per language (at the hour set in LingoLLM, 9 by default) |
| `streak.at_risk` | which languages have a streak and nothing done today (at the hour set in LingoLLM, 20 by default) |
| `summary.weekly` | last week per language: days active, lessons, answers and how many right, the streak |
| `ping` | nothing: it is LingoLLM's test |

Each event she gets is a fact, not an order. With her node connected she hears it at once; otherwise it waits in her **Events** tab for the
next time one connects.

!!!info What LingoLLM needs
In LingoLLM, webhooks need the permission for notifications (**NOTIFICATIONS**); an administrator of LingoLLM gives it. When Joi runs on the
same machine as LingoLLM or in the same network (an address like `localhost`, `192.168.…`, a container's name), LingoLLM also has to allow
local addresses for you (**notificationsAllowLocal**). And LingoLLM must reach Joi: the address must work from LingoLLM's server.
!!!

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
