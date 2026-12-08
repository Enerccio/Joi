---
label: Server tools
icon: tools
order: 600
expanded: true
---

# Server tools

A **server tool** is a function the server itself gives her, as opposed to the tools a [node](../node/index.md) offers. The
server tools are `web_search` and `fetch_page`. Both start a [task](../jois/tasks.md): the tool answers at once ("searching, I
will tell you"), the task runs on her deep reasoning model after her reply, and she reports the result. The third,
**Search and read in her turn** (`search_web_now` and `read_web_page_now`), has her search and read pages herself while she answers,
under a permission of its own: see [Web search and pages](web-search.md#searching-in-her-own-turn).

Whether she may use a tool, and who decides, is a **permission chain**: see [Permissions](permissions.md). The search sources and
how a page is read are set up in [Web search and pages](web-search.md). What a task writes for you as a file is in [Her workspace](workspace.md).

## Where the tools are listed

The same panel appears in three places:

| Place | Whose setting |
|---|---|
| **Administration → Tools** | the administrator's: for every user |
| **User Settings → Tools** | yours: for all your assistants |
| the **Tasks** tab of her dialog | hers alone |

Each tool is a row with its permission (Inherit, Allow, Ask, Deny) and the one in force, with where it comes from ("Ask (from the
administrator)"). A change is stored at once. The web search panel below the permissions has its own **Save**.

A loaded [extension](../extensions/index.md) can add rows of its own tools under the server's (for example *Marginalia: read a book*), which
follow the same chain, and a section of its settings at the bottom of the Administration and User Settings tabs, with its own **Save**
(for example [Marginalia's books](../extensions/marginalia-books.md)). Her dialog's **Tasks** tab has the same sections under **Extension
settings**, for her alone: what you leave empty there is yours, else the administrator's. A field you leave empty says where the value
in force comes from (*yours from User Settings → Tools* or *the administrator's*) and shows that value greyed out; a key or other secret is
never shown, only that one is used from there. The same holds in User Settings for what the administrator set. An extension that another application calls (a
webhook, as [nomd](../extensions/nomd.md) does) shows her address for it there, to paste into that application. An extension's tool that runs during her reply, not as a task, has
nobody to ask: *Ask* leaves it out of her reply as *Deny* does.

![The Tools tab of the User Settings](../../images/settings-tools.png)
