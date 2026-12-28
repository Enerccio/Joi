---
label: Summaries
icon: archive
order: 745
covers:
  - joi-core/src/main/java/com/github/enerccio/joi/domain/summary
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/SummarizerService.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/impl/SummarizerServiceImpl.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/impl/SummaryServiceImpl.java
  - joi-core/src/test/java/com/github/enerccio/joi/domain/service/impl/SummaryTokensTest.java
verified: 1f85fdc
---

# Summaries

The user side is in [Summaries](../user/jois/summaries.md). This page is how it is built.

## The pieces

| Piece | Where | What it is |
|---|---|---|
| `Summary` | `domain/model/impl` | a time (`coverFrom` inclusive to `coverTo` exclusive), a `SummaryType` (`DAY`, `WEEK`, `MONTH`, `YEAR`; `ROLLING` is not made yet), the text, and the extended attributes `partial`, `origin`, `messageCount` |
| `SummaryCoverage` | `domain/memory` | which summaries a prompt shows: a longer one covers the shorter ones in its time |
| `SummaryDays` | `domain/summary` | her day, week, month and year: they begin at the day boundary, a week on Monday. Pure |
| `SummaryPlan` | `domain/summary` | decides what is due now from the summaries and the messages no summary covers. Pure, tested on its own |
| `ConversationHold` | `domain/summary` | the extension point of who says that a conversation is not at its end (`QUIET` below) |
| `SummaryQueue` | `domain/summary` | the queue: lanes, limits, the order of one assistant's jobs. Pure |
| `SummaryText` | `domain/summary` | the words about a time, for the prompt and the events. Pure |
| `ModelRound` | `domain/summary` | one request to a model that answers in text; a job's requests go with the cache key of `JoiInference.SUMMARIZE` (see [A chat turn](chat-turn.md)) |
| `SummarizerService` | `domain/service` | the tick, the jobs, the manual summary and the event she is told |
| `SummaryService.lane` | `domain/service` | which lane a model's summaries wait in, and its limit |

## A partial and a whole day

A summary made from messages (after a pause, when the conversation grew, by hand) is a **part of a day**: `partial`, covering from its first
message to its last (+1 ms), never across the day boundary (the messages are split by day, and by what the model can read at once: half of its
context, `budget(ai)`; with private messages in the day, the smaller of the summary model's and the private model's, `Work.parts`). When a day ends, `DAY_ROLL` summarizes what is left of it and then:

- one part only: it takes the whole day for its time, no model is asked;
- several: the day summary prompt (`DAY_SUMMARY_PROMPT`) writes one summary of the whole day, and the parts are soft-deleted.

A roll-up (a day of parts, a week, a month, a year) goes through `Work.rollUp`: one prompt when it fits half the context of the model that
reads it; else the summaries (oldest first) are grouped so that each group fits, each group of two or more is summarized with the same
prompt for its own stretch of time (`SummaryText.stretch`), and the results go on as entries labelled "Part of the time"
(`SummaryText.Entry.group`) until one prompt holds them. When no two fit together, each is shortened alone. After `MAX_ROLL_DEPTH` (4) rounds
the prompt is sent as it is. The full texts and the public texts are rolled up apart, each for its own model.

"Covered up to" is the largest `coverTo` of the summaries that are not `ROLLING` (`SummaryPlan.coveredUpTo`). The prompt's history starts there.

## The rules of `SummaryPlan`

- `QUIET`: no message for the pause time, the unsummarized messages hold something other than the answers to summaries
  (`node.summary_created`), and nothing holds the conversation: the summarizer asks every bean of the type `ConversationHold`
  (`holds(joi)`) each time it looks at her. The assistant's is `JoiTaskServiceImpl`: a task of hers that is `QUEUED`, `RUNNING` or `WAITING` (`findOpen`) still brings its
  result into the conversation. A hold only stops this summary, the ones below are made all the same.
- `AUTO`: on, and the tokens of the unsummarized messages pass the limit; the oldest are summarized until about half of the limit is left,
  never the newest message. The limit is `autoSummaryPercent` of the context of the model her turns run on (`PrivacyService.turnModel`:
  in privacy mode her private chat model, else her chat model) (`JoiDefaults.AUTO_SUMMARY_PERCENT`, 25), at most
  `historyContext` (`historySummaryPercent` of it, `SummarizerServiceImpl.historyPercent`: the chain, 60 by default, held between 1 and
  `HISTORY_SUMMARY_MAX_PERCENT`, 75), and `AUTO` is on at that limit even when the user did not turn it on: the history has no count
  of messages, so the context bounds it (`SummarizerServiceImpl.config`). A model that does not say how long its context is gets
  `AUTO_SUMMARY_TOKENS` (16 000) when the user turned it on. `SummaryFields` shows both shares in tokens for the chat model that applies. Their + and − buttons move by 5 % and any whole percentage from 1 is valid: the step is set on the page only (`buttonsBy5`, the page's minimum 0 so the buttons stop at multiples of 5), since Vaadin's `setStep` makes the server accept only values counted from the minimum (1, 6, 11...).
- `CONTEXT`: never planned. A turn that would overfill the context asks for it (`SummarizerService.makeRoom`, see [A chat turn](chat-turn.md#the-prompt-is-built-for-the-models-cache)). It is not put in
  the queue, because the queue's jobs first wait for her turn to end (`awaitIdle`) and that would never happen. It runs on the summarizer's
  executor as an administrator's job, under the lock per assistant that the queue's jobs take after their wait (`SummarizerServiceImpl.lock`),
  so the two never write side by side, and a queued job that wakes up after it finds itself not due. It summarizes like `AUTO` (origin
  `auto`) but does not tell her: the future completes with the texts of `SUMMARY_EVENT`, which the turn gives her with its words.
- A message counts its words (characters / 4), the user's images and her kept tool calls with their results (`MessageTokens.of`, also used by the
  turn's check). The summarizer's transcript has the kept calls too ("(Mira used marginalia_read_part {...}, which answered: ...)"), so a
  summary carries what she read. A long web result in them is its note in both (`ResultBlocks.brief`), as her prompts show it. An image counts by its pixels with
  Marginalia's `EstimatedImageTokenizer` (750 pixels a token, as sent). The estimate is worked out once when the message is stored
  (`StoreStep`, `ChatImageService.tokens`) and kept on it (`ChatMessage.imageTokens`, an extended attribute), so the trigger reads no file.
  When notes were written for a model that cannot see, the notes' characters count instead. An older message without the estimate counts
  each image as one of unknown size (1600). Her tools' pictures do not count: the model gets them only in their turn.
- `DAY_ROLL`: a day that ended (now is past its end) that has a part or unsummarized messages.
- `WEEK`, `MONTH`, `YEAR`: a period that ended, past its time of day (`SummaryDays.runAt`), without a summary of its kind or a longer one, with
  summaries of lower rank inside it, and **with a day summary that begins after it ended**: so there is always one day summary, and the week going on is
  never summarized. A period waits while a shorter job inside it is due (the weeks of a month come before the month).
- A job is checked again when it runs (`SummarizerServiceImpl.execute`): what was due when it was queued may not be (the user wrote, a task started). `MANUAL`
  is the exception: the user asked.

## The queue

`SummaryQueue` keeps a **lane** per model: `SummaryService.lane(ai)`.

- A model with a GPU lock (`AI.getGpuLock`): the lane of that **GPU**. Its limit is the least `AI.getConnections()` of every model whose lock is on it,
  and the least positive `maxConcurrent` of the GPU's locks. The platform's `GpuArbiter` and `AIGate` still apply to each request: the queue only keeps
  the summaries from filling them.
- Any other model: the lane `ai:<user>:<model>`, the model's connections.
- The jobs of one assistant never run side by side and go in the order of `Kind.rank()`: the days (`DAY_ROLL` before the others, `priority`), the
  weeks, the months, the years. Between assistants the one whose job came first goes first. A job queued or running is not queued again (`Job.key`).

## The tick and the settings

`SummarizerServiceImpl` looks at every assistant once a minute (`joi.summary.tick-seconds`, 0 in the tests, which call `check`) and after every turn
(`AFTER_CLEANUP`, for the growing conversation). It runs each job in the request scope of the assistant's owner, as a job of the administrator's log (kind `summary`, named after the assistant and the
kind: `JoiJobs`, see [Jobs](jobs.md)).

The settings are a chain (the assistant, the user setting, the default): `pauseMinutes` (the pause), `autoSummary`, `autoSummaryPercent`, `historySummaryPercent`,
`weeklySummaryTime`, `monthlySummaryTime`, `yearlySummaryTime`, `summaryModel` (else the auxiliary, the deep reasoning, the chat model). The prompts:
`SUMMARY_PROMPT` (messages), `DAY_SUMMARY_PROMPT`, `WEEK_SUMMARY_PROMPT`, `MONTH_SUMMARY_PROMPT`, `YEAR_SUMMARY_PROMPT`, `SUMMARY_EVENT`.

## Images

The model that writes a summary is given no images: `SummarizerServiceImpl.transcript` writes "[attached an image: note]" for a message that had one, with the note the describer made when there is one.

## Two texts

A summary has a public text (`summary`) and, when private messages went into it, a full text (`fullSummary`, written by `fullModelUsed`).
`Summary.text(full)` is what a model reads: the full text for a private turn (privacy mode on) when there is one. `Work.summarizeMessages`, `rollDay` and
`rollPeriod` write both when something private is in their sources: the full text by a private model (`completePrivate`), the public one by
the summary model from the messages with notes in place of the private ones (`PrivacyNotes`) or from the public texts. `prompt(joi, full)`
shows one or the other. The event tells her the public text. See [Privacy mode](privacy.md).

## The event

Each summary a model wrote is reported to `EventSinks` as `summary.created` (see [Events](events.md)): the assistant's sink tells her at once, in a turn with the cause
`summary_created`, or queues it when no node is connected. The message of that turn has the kind `JoiEvents.SUMMARY_TOLD`, which is how the summarizer knows it. `settle(joi)` queues what is due now and completes when no job of hers waits or runs: a node's
greeting waits for it, so a summary due as the node connects is told in the greeting's turn (see [Nodes](nodes.md)). A part that only took the whole day, and a week made of one summary, are not new: no event.

## A summary in the middle of something

A summary is written while the conversation goes on (`AUTO`, `CONTEXT`) and after a pause that may only be a break. A model that reads a summary
as the end of a chapter wraps up what is going on: a game, a task, a lesson. The defaults guard against it, all in templates the user can change:

- `SUMMARY_PROMPT` says the conversation may not be over, forbids rounding it off, and asks for a last part "Still going on:" in the present
  tense: what is in progress, where it stands and what comes next. `DAY_SUMMARY_PROMPT` keeps what the last part says is going on.
- The `{{#summaries}}` section of the master template says a summary is bookkeeping, that the last one runs into the messages, and that what it
  says is going on is still going on. It is fixed text, so the system prompt stays the same from turn to turn.
- `SUMMARY_EVENT` says nothing stopped, that she goes on where it stands without wrapping up, recapping or asking what's next, and replies in a few
  words (an empty reply is an error, so she must say something; if it is her move, she makes it).

The cut itself keeps recent messages where it can: `AUTO` and `CONTEXT` leave about half of the limit (`Work.oldest`), never the newest message.
`QUIET` takes everything after a pause; the "Still going on" part carries the thread over. `SummarizerTest.aSummaryWrittenMidActivityKeepsItOpenAndTellsHerItEndedNothing`
checks the prompt, the cut and the event.

## The UI

`SummaryFields` (`ui/widgets`) holds the settings, the same in `UserSettingsPart` and her About tab. `JoiSummariesPart` is the Summaries tab (both texts, the full one under a lock; the pen edits both through
`SummaryService.edit`); the
Summarize button is in `JoiChatsPart` (`SummarizerService.rangeUpTo`, `summarize`).

## Tests

`SummaryDaysTest`, `SummaryPlanTest` and `SummaryQueueTest` are pure. `SummarizerTest` runs the whole thing with the fake model, `TaskHoldsSummaryTest` a task that holds a summary back, `PrivacyTest`
the two texts, `JoiSummariesTest` the tabs, the settings and the edit.
