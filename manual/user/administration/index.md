---
label: Administration
icon: shield
order: 430
expanded: true
---

# Administration

Administrators have an **Administration** button under the tabs, which opens a page with these tabs:

![The Administration page](../../images/admin.png)

| Tab | What it holds |
|---|---|
| **Users** | the accounts: user name, full name, whether administrator. **Add user**, edit, **Permissions**, delete. You cannot delete yourself |
| **GPUs** | GPU locks, below |
| **App settings** | what you decide for everybody: whether users who are not administrators may use servers on this machine or the local network (TTS models marked local, search sources such as a SearXNG instance), off by default; and the limits of the [workspace](../tools/workspace.md) every assistant has (size of a file, of all, number of files) |
| **API access** | whether API keys and the device login are offered, whether every user may use the API, and the lifetimes. See [Access tokens](../access.md) |
| **Tools** | the administrator's permission for every server tool and the web search sources everyone gets. See [Server tools](../tools/index.md) |
| **Extensions** | the model providers and features loaded from the extensions folder. See [Extensions](extensions.md) |
| **Update** | updates a Docker server from its Git checkout. See [Updates](updates.md) |
| **Jobs** | the log of what ran for whom and the calls it made to models. See [Jobs](jobs.md) |
| **Database Backups** | backups of the database |
| **Cleanup** | permanently removes deleted objects |
| **Resource Files** | the files of the data folder |

![The API access tab](../../images/admin-api-access.png)

## GPU locks

![The GPUs tab](../../images/admin-gpus.png)

A GPU holds one thing at a time. A **lock** says how to fill it: **acquire steps** run in order before the first job of the lock, **release
steps** run when a job of another lock needs the GPU (or with *Unload now*), and **steps before every job** run each time. Steps
call a server by HTTP; headers are stored encrypted, and a step can name `{{model}}` and `{{lock}}`. Text models and TTS models
choose a lock, and every request waits for its turn. The tab shows each GPU, its locks and the jobs running and waiting. The
jobs of one lock run side by side: a lock whose start-up loads the conversation model and the speech model keeps both loaded.

**Sharing the GPU with other programs** (Marginalia on the same card, say) works best through a **card arbiter**: gpu-control's
`/gpu/lease` (see Marginalia's `tools/gpu-control/README.md`). Set **Card arbiter (gpu-control)** and **Token of the card arbiter** in the GPU's dialog, and in each lock what the
card must hold for it: **Models on the card** (the models of the llama-server router, such as her chat model) and **Containers on the
card** (`chatterbox`, a ComfyUI). The programs then take turns: gpu-control switches the card for the one whose turn it is, Joi keeps
it between her replies, and lets it go when another program asks, after what is running ends. Nothing is unloaded in the middle of a
reply, and a program that crashes frees the card. Her reply waits while the other program finishes its job and the card is switched.
With an arbiter, leave out steps that unload models or stop containers: gpu-control does that.

**The GPU is used outside** (without an arbiter): tick it when other programs use the GPU too: the acquire steps then run before every
job, and must make room by themselves. They only look at the card when a job starts, so another program can still unload her model in
the middle of a reply.

## Backups

![The Database Backups tab](../../images/admin-backups.png)

**Database Backups** shows the database size and its backups. Create one by hand, set **Create backups automatically** with a
cron **Schedule** (`0 3 * * *` is every day at 3:00) and **Keep scheduled backups** (0 keeps all; manual backups are never deleted).
**Restore on restart** schedules a restore, applied when the application restarts.

## Cleanup

**Cleanup** permanently removes deleted objects that are no longer used anywhere, with the data that belongs only to them.
Deleted objects that are still referenced are kept. After it, [Trash](../trash.md) can no longer restore them. **Resource Files**
removes the files nothing uses.
