---
label: Events
icon: bell
order: 730
covers:
  - joi-core/src/main/java/com/github/enerccio/joi/domain/events
  - joi-server/src/main/java/com/github/enerccio/joi/domain/events
  - joi-server/src/main/java/com/github/enerccio/joi/ui/dialogs/joi/JoiEventsPart.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/service/QueuedEventService.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/service/impl/QueuedEventServiceImpl.java
verified: 1e50487
---

# Events

Everything that changes around her reaches her as an event. An edit made in the UI is stored as a `QueuedEvent` (kind, time, text, data) and waits;
`JoiEvents` has the kinds the core reports, `AssistantEvents` those of her tasks, her alerts and the extensions. An alert of hers that goes off is `alert.went_off` (see [Alerts](alerts.md)); the Events tab lists her alerts above the waiting events.

## Reporting an event

The core (see `DESIGN.md`, Core and assistant) only says that something happened; the application decides how she is told. All of it is in `domain/events`:

| Class | Side | What it is |
|---|---|---|
| `NewEvent` | core | what happened: whom it is about, the kind, when, the text she is told (rendered already) and the payload; `NewEvent.change` for a value that went `from` one `to` another |
| `EventSinks` | core | the bean the core reports to: `report(event)` hands it to the sink and returns the `CharacterEvent` that is kept, empty for none |
| `EventSink` | core | the extension point: `happened(event)`. An application has one bean of it, found by its type at each report, or none: then nothing is kept and she is not told |
| `CharacterEvent` | core | an event as it is kept: its kind and text |
| `QueuedEventSink` | assistant | Joi's sink; the `CharacterEvent` it returns is the `QueuedEvent` |

`report` runs in the caller's thread and transaction, so an event is undone with the change it is about. Who reports: `JoiServiceImpl.saveAbout`, `BodyServiceImpl` (the
switch of a body, a part or an outfit, a new description, what is new), `ChatServiceImpl.changeMood`, `StanceServiceImpl.end`, `SummarizerServiceImpl`. They decide whether there is anything to tell (she has
chatted, it changed, it is in the profile she is in).

The services of her body and `JoiService.saveAbout` return the kept events, for a caller that tells her himself: a part or an outfit switched on a node is told in the turn that node
starts, so `NodeServiceImpl.takeOut` marks its event delivered, or she would be told twice.

`QueuedEventSink` queues an event as it is, but for two kinds. `summary.created` is told at once when a node is connected (`NodeService.tell`, nothing is kept) and queued when none is.
`body.added` is added to the event of its kind that waits already: the text on a line of its own, the lists of the payload joined. The assistant's own services (tasks, alerts, extensions) tell her through
`NodeService.tell` and queue what no node took.

`EventSinksTest` has the core's side, `QueuedEventSinkTest` the assistant's, `NodeServiceTest` what is told while a node is connected.

## Queued events

When a node of hers connects, the waiting events go to her in the order they happened, in the greeting's turn, before the greeting (see
[Nodes](nodes.md)); a node that is not greeted is told them in a turn of their own (cause `events_waited`, an Event message with the text of all
of them; a turn of only a task's result keeps `task_ended`). `QueuedEventPlan` is pure and tested on its own: it
merges them first.

- a part switched again and again is one event from the first state to the last (the last text, which says how it looks now); one that ended in the
  state it began in is dropped;
- a name, what she calls the user, her personality, her voice or her body changed again and again: the texts of the steps in a row, nothing when the value
  is back where it began;
- a body described again, an outfit put on again: the last one;
- an event about a body that is gone, and any older than a week (`MAX_AGE`, except a task's result), are marked handled without a message;
- the rest as it came.

Every event that went in a merge is marked handled with the one that is told.

### When the turn does not tell her

`NodeSession.Pending` carries the ids of its queued events, and `startTurn` gets a `Telling` (the events, the greeting, whether privacy mode was on).
As the turn ends, `NodeServiceImpl.untoldBy` decides what goes back to what waits. `requeue` makes the queued events wait again
(`QueuedEventService.waitAgain`) and stores the others as a new `QueuedEvent`, so the Events tab lists them at once, and `NodeSession.owe` keeps their ids:

| The turn | What happens to the events |
|---|---|
| stored | told; nothing goes back |
| stored as private, and privacy mode was left while it ran | outside the mode she does not see that message, so they are told again soon in a public turn, without the secret ones |
| failed or stopped | they wait on the server; the same node tells her after her next turn or with the next event (`pendOwed`), not at once: a model that is down would be asked for ever |
| failed or stopped, and privacy mode was left while it ran | told soon in a public turn, the greeting with them (`tellOwed`) |
| its node is gone (`closed`) | the turn goes on and tells her; what no turn has begun to tell waits for the next node |

`Pending.secret` and `QueuedEvent.secret` (an extended attribute) mark the result of a task, an alert or an extension that came in privacy mode. `deliverWaiting` and
`tellable` leave these out of a public turn; they wait on the server until the mode is on. What the core reports is written from the public texts and is never secret.

A greeting that no turn gave stays due (`NodeSession.greetingDue`, see [Nodes](nodes.md)). `NodeService.greet(joi)` (the Events tab) and the frame `greet`
start it at once with everything that waits.

## The Events tab

The Joi dialog's Events tab (`ui/dialogs/joi/JoiEventsPart`) lists her upcoming events: `QueuedEventService.findUpcoming(joi)`, the waiting
ones (not handled, not deleted) in the order she is told them, the oldest first, or none when she is not the current user's
(`JoiService.findForUser`). A card's trash button deletes one after a confirmation: `QueuedEventService.deleteUpcoming(joi, uuid)` soft-deletes
it when the event is hers, the assistant is the current user's and it still waits; else it returns false. The list is read again when the tab
is shown, not live. `JoiEventsPartTest` covers the order and the delete.

## The kinds

`persona.renamed`, `persona.user_renamed`, `persona.personality`, `persona.voice` (only after she has chatted: before that it is the initial setup); `mood.changed` (the user chose her mood in the Joi dialog, `ChatService.changeMood(joi, key, true)`; a chain in `QueuedEventPlan` like the others, from → to, nothing if it came back; her own `set_mood` queues none); `stance.ended` (the user ended her stance in the Joi dialog, `StanceService.end(joi, true)`; told as it came; her own `end_stance` queues none);
`body.switched`, `body.part_switched`, `body.outfit_changed`, `body.added`, `body.described`; `task.ended` (a task of hers ended; the payload's `status` is `done`, `failed`, `denied` or `cancelled`); `alert.went_off`; `summary.created`
(a summary was made, see [Summaries](summaries.md)); and the
events a node starts: `node.first_boot`, `node.connected`, `node.looking_glass_entered`, `node.looking_glass_exited`, `node.server_restarted`,
`node.part_switched`; and what an extension tells her, `extension.<symbolic name>.<kind>` (`JoiExtensionContext.tell`, template
`EXTENSION_EVENT`, cause `events_waited`; see [Extensions](extensions.md#acting-by-itself-data-the-users-scope-and-events)).

## Causes of a turn started by the server

A turn the server starts has a cause, sent to the node in the `turn` frame: `first_boot`, `connected`, `looking_glass_entered`,
`looking_glass_exited`, `part_switched`, `server_restarted`, `events_waited`, `task_ended`, `summary_created`. Each has a template that the user can change
(`AssistantPromptField.FIRST_BOOT_EVENT`, `CONNECTED_EVENT`, `LOOKING_GLASS_ENTERED_EVENT`, `LOOKING_GLASS_EXITED_EVENT`, `SERVER_RESTARTED_EVENT`, `TASK_EVENT`,
`JoiPromptField.PART_REQUEST_EVENT`, `SUMMARY_EVENT`) and is stored as an event message. The message of a `summary_created` turn is stored with the kind `node.summary_created`: the
summaries skip it when they decide whether a conversation has anything to summarize, or her reaction to a summary would be summarized, and
that reaction told again, for ever.

Changes made on a node reach the server's `NodeSession`, which gathers what it has not told her yet: after the last event it waits 1.5 s, and while a turn of
hers runs it waits for the turn to end, then starts one turn whose input has the text of every event, one per line, in order.

## Notes

A note (`ChatMessageType.LOG`) is not an event: it is for the user and she never sees it.
