---
label: Alerts
icon: clock
order: 862
---

# Alerts

She can set herself **alerts**. At the time she set, she is told the note she wrote, and, when she chose one of her functions, what
that function answered then. So an alert is a reminder, or something she checks by herself:

- *"Remind me at six to call mom."* A reminder: at 18:00 she is told *call mom* and reminds you.
- *"Check every evening at nine whether I did my Japanese."* With [LingoLLM](../extensions/lingollm-usage.md): at 21:00 her function
  `lingollm_usage` reads what you did that day, and she praises you or nudges you.
- *"Every morning, look what is new on Hacker News."* Her `fetch_page` reads the page, as a task (see [Tasks](tasks.md)).

Just ask her. She picks the time, writes the note, and chooses the function and what to give it.

## The times

- **Once:** in a while (*in 20 minutes*, *in 2 hours*), at a time of day (*18:30*: today, or tomorrow when it has passed), or at a
  date and time. At most a year ahead.
- **Repeating:** she writes a cron expression for it: `0 21 * * *` is every day at 21:00, `30 8 * * MON-FRI` workdays at 8:30. At
  most every 15 minutes.
- The times are the Joi server's clock and time zone; she is told which.
- She has at most 20 alerts.

## When one goes off

- The function she chose is called as it would be in her reply, as you: with your settings and keys, and under your
  [permissions](../tools/permissions.md). A function you denied (or set to *Ask*: nobody could answer) is not called; she is told
  why. The tools of your nodes cannot be called by an alert, since no node may be connected then.
- What it answered goes to her as an [event](events.md) (`alert.went_off`), marked as data. When a node of hers is connected she
  answers there at once; otherwise the event waits in her dialog's **Events** tab until a node connects.
- A one-time alert is gone once it went off.
- **Missed while the server was down:** when the server starts, what was due meanwhile goes off once, and she is told when it was due.
  A one-time alert goes off late; a repeating one goes off once for the latest time it missed (a server down for three evenings gives
  one late evening check, not three).

## Seeing and removing them

Ask her which alerts she has, or to remove one. Her dialog's **Events** tab lists them too, above the waiting events: when, the next
time, her note and the function with its arguments. The delete button removes one; it never goes off.

!!!warning What the function answers goes to the model
What her function answers goes to her chat model, as in her reply. With a model of an outside provider, it goes to that provider.
!!!
