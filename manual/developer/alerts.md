---
label: Alerts
icon: clock
order: 731
covers:
  - joi-server/src/main/java/com/github/enerccio/joi/domain/alerts
  - joi-server/src/main/java/com/github/enerccio/joi/domain/service/AlertService.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/service/impl/AlertServiceImpl.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/chat/AlertTools.java
  - joi-server/src/main/java/com/github/enerccio/joi/domain/templates/AlertEventTemplateData.java
verified: 75719bb
---

# Alerts

Her alerts (user side: [Alerts](../user/jois/alerts.md); the design: `DESIGN.md` → Her alerts). At a time, or the times of a cron
expression, the server calls one of her functions with the arguments she gave and tells her the note and what it answered.

## Kept and read

- `Alert` (record): `id` (8 hex characters), `cron` (six fields, Spring's) or `at` (an instant), `note`, `function`, `arguments` (a Gson
  `JsonObject`), `created`, `last` (when a repeating alert last went off: its time, not when it ran; `wentOff(time)`). `call()` is what she is told (`lingollm_usage {"days":1}`).
- `Alerts`: the JSON array on her, `Joi.alerts` (an extended attribute, no migration); `read` leaves out what it cannot read. `MAX` 20,
  `NOTE_LENGTH` 300.
- `AlertTime.parse(when, now)`: `20m` / `2h` / `1d` / `in 90 minutes`, `18:30` (today or tomorrow), an ISO date and time (the server's
  zone unless it has an offset), else a cron expression (five fields get `0` seconds before them; six and `@daily` as they are), refused
  when it never goes off or more often than `MIN_INTERVAL` (15 minutes). A one-time alert is in the future and at most `MAX_AHEAD` (366 days).

## AlertService

`AlertServiceImpl` (bean in `services-config.xml`):

- `add(joi, when, note, function, arguments, check)`: with `check`, the function must be in `ChatService.alertFunctions(joi, kind)` and the
  arguments must fit its schema (`checkArguments`: the required ones, no unknown one, the JSON types, an `enum`). `JoiExtensionContext.setAlert`
  adds without the check (an extension moving its own alerts over, whose function may not be offered yet). The list is changed in
  `JoiService.update` under the service's lock.
- The timer: one platform thread (`joi-alerts`), a `ScheduledFuture` per alert by `<joi id>:<alert id>`. When one fires it is let go only
  while it is still the alert's future (a change meanwhile timed it anew); a repeating one is timed again from its own time (not from now: a
  clock a little early would fire twice); the work runs on a virtual thread (`joi-alert`) as her user (`ApiRequestAttributes` of the owner).
- `fire`: reads her alerts again (gone: nothing), removes a one-time alert first (so it goes off once even when the call hangs) or stores
  the time on a repeating one as its `last` (never back to an earlier one), calls the
  function by name in `alertFunctions` (not there: the error says so) with `CALL_LIMIT` (two minutes), on a `joi-alert` thread that
  carries the caller's request scope, as a turn's calls do (an extension's function reads its settings as her user), renders `ALERT_EVENT`
  (`AlertEventTemplateData`: `note`, `function`, `result`, `error`, `due` when its time is more than a minute ago) and tells her: a
  connected node (`NodeService.tell`, cause `events_waited`), else a `QueuedEvent` of the kind `alert.went_off` (payload `alert`, `function`).
- `start()`: a few seconds after the start (`joi.alerts.start-seconds`, 5; `-1` in the tests, which call it themselves) it times the alerts of
  every assistant; a one-time alert whose time passed fires at once, and a repeating one whose `missed()` is not null (the latest of its
  times after `last`, or after `created` when it never went off, that is before now) fires once for that time.
- `goOff(joi, id)`: fires one now (the tests).

## Her functions outside a turn

`ChatService.alertFunctions(joi, kind)` runs the listeners of `COLLECT_TOOLS` (the first of them asks the providers of her functions, see [A chat turn](chat-turn.md#who-offers-her-functions)) one after another on a `Collector` (a `TurnControllerEvent` with no
turn: her chat model, the private one in privacy mode; `TurnProperties.PRIVATE` from her privacy mode; a `TurnInput` of the kind
`alert.went_off` in the profile she was in last; `TurnProperties.ALERT` set), each waited for up to 30 seconds. So an alert sees what her turn
would: the chain of permissions, the extensions loaded now, her settings. `NodeServiceImpl` and `AlertTools` offer nothing when
`TurnProperties.alert(...)` is set. A task function (`web_search`, an extension's task) starts its task: its result is an event of its own
(`task.ended`).

`AlertTools` offers `set_alert(when, note, function?, arguments?)`, `list_alerts` and `remove_alert(id)` to every turn; the description
of `set_alert` carries the server's zone, never the time now (it would change her prompt every minute and break the model server's cache:
see *Events* in [A chat turn](chat-turn.md)); the results of `set_alert` and `list_alerts` say the time now. `arguments` may come as an object or as JSON text.

## The UI

The Events tab (`ui/dialogs/joi/JoiEventsPart`) lists her alerts above the waiting events (when, the next time, the note, `call()`; delete
with a confirmation) and reads them again when shown.

## Tests

`AlertTimeTest` (pure: the forms of `when`, what is refused, the JSON, `checkArguments` through `AlertServiceImplAccess`) and `AlertsTest`
(a proxy extension with a setting offers `test_shelf`, which reads its settings as an extension does): she sets, lists and removes an alert in her turns with the fake model; refused for a function she
does not have, an alert function, wrong or missing arguments, past `MAX`; `alertFunctions` has the extension's function and `remember`,
not `set_alert`; an alert goes off and leaves a queued event with the answer; denied meanwhile (the error); a reminder once (removed); the
real timer two seconds ahead; a one-time alert missed while the server was down (late, `due`); a repeating one keeping `last` and making up
once for three missed evenings, then nothing more; an extension's `setAlert` without the check;
the Events tab lists and deletes.
