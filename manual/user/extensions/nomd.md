---
label: nomd
icon: flame
order: 904
---

# nomd

With this extension she works with your **nomd**, the nutrition tracker: she finds your foods and recipes and reads their values, creates
foods and recipes, logs what you ate in your diary and tells you what is in a day, and she sends photos you send her (a meal, a nutrition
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

## What she can do

| Function | What it does | Permission by default |
|---|---|---|
| `nomd_foods` | Searches foods (yours and nomd's food databases), lists your own foods, recipes or supplements, reads one whole (every nutrient, a recipe's ingredients), finds foods by barcode, and lists nomd's nutrient codes and meal groups. | Allow |
| `nomd_write_food` | Creates a food or a supplement, changes one of yours, or deletes one of yours (a recipe too) into nomd's trash. Needs a key with write. | Allow |
| `nomd_write_recipe` | Creates a recipe from foods of nomd and their amounts, or changes one (name, ingredients, cooked weight, servings). nomd computes its values. Needs write. | Allow |
| `nomd_diary` | Reads a day of your diary: what you ate by meal, exercise, the energy budget and the day's totals (all nutrients when you ask). | Allow |
| `nomd_log` | Logs what you ate on a day (today when she does not say, as nomd counts days), changes an entry (amount, portion, time, meal) or removes one. Needs write. | Allow |
| `nomd_analyze` | Sends photos you sent her, and your words, to nomd's model: for a **meal** it proposes what to log, for a **label** it creates the food with the label's values. Needs write. | Allow |

All of them run at once, in her reply. They are on the [permission](../tools/permissions.md) rows of the Tools tabs and her Tasks tab,
named *nomd: ...*. To let her look but never change anything, deny the writing ones (or give her a key with read only). *Ask* takes a
function away too, as nobody can be asked during her reply.

## Logging a meal

Tell her what you ate. She finds the foods in nomd and logs them, with the portions nomd has (*1 large egg*, *1 slice*), in the meal you
name (breakfast, lunch, dinner, snacks, or your own groups). When she is not sure of a food, she asks nomd's model instead: it reads
your words, or a photo of the plate, and proposes entries. **A proposal logs nothing**: she tells you what nomd's model thinks, and logs
it when you agree (or with the changes you ask for).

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

!!!warning What she reads goes to the model, the photos go to nomd
What she reads in nomd (your foods, your diary) goes to her chat model; with a model of an outside provider, it goes to that provider.
The photos she sends go to nomd, and from there to nomd's model: with a model of an outside provider there, to that provider. In privacy
mode she still has these functions unless you mark them private (see [permissions](../tools/permissions.md)); outside privacy mode she can
send only pictures of messages that were not private.
!!!
