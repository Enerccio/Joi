---
label: nomd
icon: flame
order: 904
---

# nomd

With this extension she works with your **nomd**, the nutrition tracker: she finds your foods and recipes and reads their values, creates
foods and recipes, logs what you ate and plans what you mean to eat in your diary, adds the water you drank and tells you what is in a day, and she sends photos you send her (a meal, a nutrition
label) to nomd's own model, which knows nomd's foods. Say *"I had two eggs and a slice of rye bread for breakfast"*, or send a photo of
your lunch, or of a label, and she does the rest in nomd.

Joi and nomd share nothing but a key: they can run on different servers. Joi talks to nomd's HTTP API with a key you make there.

## 1. Make a key in nomd

In nomd, open the settings and make an **API key**:

- **Name**: something that tells you what uses it, for example *Joi*.
- **Scope**: **read**, and **write** too if she may log food and create foods and recipes. With read only she can look things up, and is
  told when she tries to change something that the key may not.

nomd shows the key once. Copy it.

## 2. Set it in Joi

The administrator loads the extension (the JAR `nomd`, see [Managing extensions](../administration/extensions.md)). Then, in
**User Settings → Tools**, the section **nomd** has two fields:

| Field | |
|---|---|
| **nomd's address** | The address you open nomd at, for example `https://nomd.example.org`. `/api/v1` is added for you. |
| **API key** | The key from step 1. It is stored protected and never shown again: the field then says *Saved*. Leave it empty to keep it; type a new one to replace it. |

Click **Save**. An administrator can set both in **Administration → Tools** for everybody; each field you set yourself takes the place of
the administrator's. Until the address and a key are set, her functions are there but tell her that nomd is not set up, and where you set it.

## 3. Let nomd tell her what happens

So far she reads nomd when she is asked. nomd can also **tell her** when something happens: a meal logged on the phone, the day finished,
the evaluation of the day, the budget passed. nomd sends each event to Joi (a *webhook*) and she hears of it as of her other events: what
happened, for her to bring up or not.

1. **In Joi**, open her dialog → **Tasks** → **Extension settings** → **nomd**. **nomd's webhook address** is her address: copy it (it is
   hers alone; each assistant has her own).
2. **In nomd**, open **Settings → Webhooks** and add a webhook: paste the address, pick the events, save. nomd shows a **secret** once:
   copy it.
3. **Back in Joi**, in the same section, paste it into **Webhook secret** and click **Save**.
4. In nomd, click **Send test**. nomd shows the delivery as delivered (Joi answers it and tells her nothing).

| Field | |
|---|---|
| **Webhook secret** | The secret nomd showed. Calls not signed with it are refused. Stored protected, never shown again. |
| **Webhook events she hears of** | Which events become events for her, separated by commas, for example `diary.day.finished, budget.exceeded`; `diary.entry.*` for all the entries. Empty: all of them. |

What nomd can send, and what she hears:

| Event | She hears |
|---|---|
| `diary.entry.added`, `.changed`, `.deleted` | what was logged, planned, changed or removed, with its amount, meal, time and values; a planned entry is told as planned, not eaten. Several in a row (a whole meal) come as one event, once nothing more came for 45 seconds |
| `diary.day.finished` | the day's energy against the budget, the macronutrients against their targets and the water against its goal (what you drank and the water in what you ate) |
| `diary.evaluation.ready` | nomd's evaluation of a finished day |
| `diary.cheat.changed` | a cheat meal set or taken back, or a repayment changed: the debt, what it takes off the day, what is left |
| `diary.evaluation.unfinished` | nomd's evaluation of a day not finished yet, told as what is logged so far |
| `budget.exceeded` | that the energy budget was passed, by how much; on a cheat meal day, that it was intended |
| `targets.short` | which macronutrients, and the water, are short of their targets so far (at the hour set in nomd) |
| `diary.nothing_logged` | that nothing is logged yet (at the hour set in nomd) |
| `biometric.recorded` | a measurement (weight, body fat...); never a photo |
| `summary.weekly` | the week's averages, the change of weight and the week's cheat meal days |
| `ping` | nothing: it is nomd's **Send test** |

She does not hear of what she logged herself: when she logs, changes or removes an entry with her functions, nomd names her key in its
message and she skips it. This works when her **API key** is a key you made in nomd's settings (not a phone's login). The phone's entries,
the web app's and those of other keys and agents she does hear of, and so does what follows from her change, such as the budget being passed.

Each event she gets is a fact, not an order. With her node connected she hears it at once; otherwise it waits in her **Events** tab for the
next time one connects.

!!!info What nomd needs
In nomd, webhooks need the permission for notifications (**NOTIFICATIONS**); an administrator of nomd gives it. When Joi runs on the same
machine as nomd or in the same network (an address like `localhost`, `192.168.…`, a container's name), nomd also has to allow local
addresses for you (**notificationsAllowLocal**); nomd's administrators always may. And nomd must reach Joi: the address must work from
nomd's server. Joi shows the address it is opened at, or the API's public address when the administrator set one (Administration → API).
!!!

## What she can do

| Function | What it does | Permission by default |
|---|---|---|
| `nomd_foods` | Searches foods (yours and nomd's food databases), lists your own foods, recipes or supplements, reads one whole (every nutrient, a recipe's ingredients), finds foods by barcode, and lists nomd's nutrient codes and meal groups. | Allow |
| `nomd_write_food` | Creates a food or a supplement, changes one of yours, or deletes one of yours (a recipe too) into nomd's trash. Needs a key with write. | Allow |
| `nomd_write_recipe` | Creates a recipe from foods of nomd and their amounts, or changes one (name, ingredients, cooked weight, servings). nomd computes its values. Needs write. | Allow |
| `nomd_diary` | Reads a day of your diary: what you ate by meal (planned food marked as planned), exercise, water, the energy budget and the day's totals (all nutrients when you ask). | Allow |
| `nomd_log` | Logs what you ate on a day (today when she does not say, as nomd counts days), plans what you mean to eat, marks planned food eaten, changes an entry (amount, portion, time, meal, planned) or removes one, adds the water you drank, and sets a cheat meal or repays one early. Needs write. | Allow |
| `nomd_analyze` | Sends photos you sent her, and your words, to nomd's model: for a **meal** it proposes what to log, for a **label** it creates the food with the label's values. Needs write. | Allow |

All of them run at once, in her reply. They are on the [permission](../tools/permissions.md) rows of the Tools tabs and her Tasks tab,
named *nomd: ...*. To let her look but never change anything, deny the writing ones (or give her a key with read only). *Ask* takes a
function away too, as nobody can be asked during her reply.

## Logging a meal

Tell her what you ate. She finds the foods in nomd and logs them, with the portions nomd has (*1 large egg*, *1 slice*), in the meal you
name (breakfast, lunch, dinner, snacks, or your own groups). When she is not sure of a food, she asks nomd's model instead: it reads
your words, or a photo of the plate, and proposes entries. **A proposal logs nothing**: she tells you what nomd's model thinks, and logs
it when you agree (or with the changes you ask for).

## Planned food

Food you mean to eat and have not eaten yet is **planned** in nomd: *"plan chicken and rice for dinner"*, or anything for tomorrow
(everything on a day after today is planned). nomd counts it in the day as the plan, so the day's energy, budget and totals include it;
she reads it as planned and tells it apart from what you ate. When you say you ate it, she **marks it eaten** (at the time now) rather than
logging it again; she can also change it first (*"make it half the rice"*). Finishing the day in nomd makes everything still planned on it
eaten.

## Water

*"I drank half a litre of water"*: she adds 500 ml to the day's water in nomd (a negative amount takes some off). The day she reads shows
the water against its goal as nomd's diary counts it: what you drank and the water in what you ate.

## Cheat meals

A day in nomd can be a **cheat meal**: you mean to eat more than its budget, and what it eats over is taken off the budgets of the 7 days
after it. Ask her (*"today is a cheat meal"*, *"it isn't one after all"*) and she sets it or takes it back; *"take 300 more off today to pay
it off sooner"* repays early on a day after it. nomd allows only one at a time: when another is in the way, she tells you which.

She knows of it when she reads a day: on the cheat meal day, going over the budget is intended, so she does not scold you for it; on the
days after, she sees the budget lowered, by how much, and what is left to pay.

## Photos

Send her the photo in the chat, as any picture (see [Chats](../jois/chats.md)). She names it to nomd by its number among the pictures you
sent her: the one you just sent is 1, the one before it 2, and so on (the last twelve; her function `list_chat_images` lists them). So
*"log the lunch from the photo I sent this morning"* works too. The photo goes to nomd as Joi keeps it: a JPEG, scaled down.

A photo of a **nutrition label** becomes a food of yours in nomd, with the values on the label. Your words help: *"this is the protein bar
I eat, one bar is 60 g"*.

nomd's model must be set up in nomd and must take pictures; otherwise she is told so (409).

## Foods and recipes

She never makes up nutrient values: a food she creates gets the values you tell her or the label shows. For a recipe she finds each
ingredient in nomd and gives its amount; nomd computes the recipe's values from them, by weight. A change of the ingredients replaces them
all, so she reads the recipe first. Foods of nomd's databases (USDA and the like) are not yours: she cannot change them.

## When it does not work

| What she says | Why |
|---|---|
| *nomd is not set up* | The address or the key is missing in User Settings → Tools (or the administrator's). |
| *nomd does not take the key (401)* | The key is wrong, revoked or expired. Make a new one. |
| *nomd refused (403)* | The key has no *write*, or the food is not yours (a database's food can't be changed). |
| *nomd has no such thing (404)* | No food or entry of that id: she looks it up again. An older nomd may lack a call. |
| *nomd cannot do it now (409)* | nomd has no model set up, or its model does not take pictures. |
| *nomd could not be reached* | The address is wrong, or nomd is down, or the Joi server cannot reach it (a firewall, a container network). |
| *There is no image 3* | You sent her fewer pictures, or that one is older than the last twelve. |
| nomd's delivery fails with *401* | The webhook secret in Joi is not the one nomd showed (or nomd made a new one), or the clocks of the two servers are more than 5 minutes apart. |
| nomd's delivery fails with *403* | The webhook secret is not set in Joi for her. |
| nomd's delivery fails with *404* | The address is not hers any more (she was deleted), or the extension is not loaded. |
| nomd says it may only send to public addresses | nomd does not allow you local addresses: see *What nomd needs* above. |

!!!warning What she reads goes to the model, the photos go to nomd
What she reads in nomd (your foods, your diary) goes to her chat model; with a model of an outside provider, it goes to that provider.
The photos she sends go to nomd, and from there to nomd's model: with a model of an outside provider there, to that provider. In privacy
mode she still has these functions unless you mark them private (see [permissions](../tools/permissions.md)); outside privacy mode she can
send only pictures of messages that were not private.
!!!
