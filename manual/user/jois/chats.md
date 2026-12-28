---
label: Chats
icon: comment-discussion
order: 880
---

# Chats

The **Chats** tab of her dialog shows the conversation as a transcript, oldest at the top. You can talk to her here, below the
transcript, or in a [node](../node/index.md) or the phone app; this tab is where you read it back and clean it up.

## Saying something

Below the transcript is a field for your words. **Enter** sends them, **Shift+Enter** starts a new line. Your message shows dimmed while she
answers, and is replaced by the exchange when her reply is stored.

When she has a voice (a TTS model and a voice actor, see [Speech](../models/speech.md)), she speaks her reply here too, as she does in a node.
The speech is made after the reply is shown; when it is ready, the card gets a **play button**. Nothing plays by itself: press it to hear her.
A speech that fails leaves the reply as it is, without the button.

### Showing her an image

Press the picture button next to the field and choose an image, or paste one (**Ctrl+V** / **Cmd+V** while the field is focused) or drop
one on it. At most four go with one message, each at most 20 MB; PNG, JPEG, GIF, BMP and WebP are read. The images wait under the field as small
pictures, with a button to take one away. Send them with words ("What is this error?"), or alone.

She looks at them with your words, in the same turn, and the image stays part of the conversation: she sees it in later turns too, and it
shows in the transcript, small (click it to open it). A photo is turned upright and scaled to at most 1568 pixels on its longest side before it is
kept, so a large one costs no more than a small one. Deleting the message deletes the image.

She can only look at images when a model of hers takes them:

- her **chat model** is marked **Multimodal (accepts images)** in the [Models tab](../models/text-models.md): she looks at the image herself; or
- her **deep reasoning model** is marked **Multimodal** and her chat model is not: it describes each image once, when you send it, and she
  gets that description in place of the picture (`[The user attached an image. You cannot see it, but this is what it shows: ...]`). The texts
  of both prompts are in the Templates tabs and can be changed.

Her models are the ones in her About tab, or yours in User Settings where hers are empty.

When neither is the case the attach button is off, and a message with an image is refused with a note that says why.

## Privacy mode

**Privacy mode** at the top of the tab turns it on or off for her (see [Privacy mode](../privacy.md#privacy-mode)). It follows the mode
when it is switched on a node or by her. A message said in privacy mode shows a lock next to its time.

## What a card shows

![Her Chats tab: two exchanges, with reasoning and the functions she used](../../images/joi-chats.png)

- **What you said** on the right, with the images you sent, or an **event** in the middle with its kind (a part of her was switched, a task finished;
  see [Events](events.md)).
- **Her reasoning**, folded, when the model thought.
- **Her reply** as formatted text, with when it was said, which model answered and which node it came through, and the pictures her
  tools brought in that turn (a screenshot of a page, a picture she looked at on a node), small (click one to open it). She saw them
  in that turn only; deleting the message deletes them.
- **Tools used (3): ...**, folded: every tool she used in the reply, in the order it happened, with the arguments she wrote and
  what it answered. A failed call is marked.
- A **play button** when the reply was spoken (in this tab, a node or the phone app): the pieces of speech are joined into one clip kept on the message.
- **Notes** of the system (for example *approved automatically*): these are for you. She is
  never given them, they do not count as a conversation, and they are not in her summaries.

## What was sent to the model

Every message she answered has an **(i)** button, **Prompt info**: what was sent to the model for it, read only, in tabs:

- **Request**: first her functions (each name, description and parameters: what the model gets beside the messages, and reads before
  them), then every message of the prompt under its role (system, user, assistant, tool): her persona, the summaries and memories that were in it,
  the conversation, the tools she called in that turn and what they answered. Images are named, not shown. Messages stored before
  2026-12-02 have no functions.
- **Reasoning** and **Response**: what the model thought and answered (and, when you edited her reply, what she wrote first).
- **Tools used**: each call with its arguments and its result.
- **Details**: the model and protocol, the tokens sent and answered, the time to the first token and to the end, the node, how many memories
  and summaries were in the prompt.

**Prompt history**, above the transcript, lists her latest 50 messages, newest first (when, what started it, the model, the tokens), with the
same tabs for the one you choose. It reads what is stored with the messages, so it has the turns that came from a node or the phone too, and
it is there after a restart. A message from before prompts were stored, or a reply that failed, says that no prompt was stored.

Everything is shown as it was sent, your words and her memories included: do not open it on a shared screen.

## Reading and loading

The tab opens at the latest 30 messages at the bottom. Scroll to the top and the 30 before them load, with what you were reading
kept in place. Nothing is dropped.

The tab follows the conversation while it is open. A message you just sent shows dimmed under the transcript, with what she
does now: "waiting for her turn" while a turn before it runs, then "*name* is thinking", "*name* is using *function*" while she
calls one, and "*name* is writing". Her reasoning (open) and her reply show on that card as the model writes them. When her
reply is stored, the card is replaced by the exchange. The turns of one assistant run one at a time.

**Stop** on the card stops her. What she wrote so far is kept as her reply; when she wrote nothing, the words of a message you sent here come back
into the empty message field.

A turn that started before you opened the tab shows when it is stored.

## Deleting

A message has a trash button. A message with images takes them with it: the files are deleted. Or check messages and delete them together; shift-click checks a range. A deleted message is
gone from what she is shown next time: the prompt is built from the stored history on every turn.

## Summarizing

Check a message and press **Summarize** to have the messages up to it written down as a summary. All the messages since the last
summary are checked too, so there is no gap, and you are asked first. See [Summaries](summaries.md).

The messages a summary covers are shown faded (hover one to read it clearly): she no longer gets them as messages, only the summary
in their place. They stay in the transcript until you delete them. The nodes and the app draw a line under the last of them instead.

## What she is shown

Each turn she gets her system prompt (with her [summaries](summaries.md) of what is older), the latest messages no summary covers, and, in front of a message after a pause or on a
new day, a line with the date and time it was said. She is told the time that way and not in the system prompt, so the
prompt stays the same from turn to turn and the model can reuse its work on it.
