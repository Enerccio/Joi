---
label: Web search and pages
icon: search
order: 580
---

# Web search and pages

Her functions `web_search(question)` and `fetch_page(url, question)` start a task: the stronger model gets the question and two
internal functions, `search` and `read_page`, and loops (at most 10 rounds) until it writes a short answer with the sources it
used. The limits **Searches per task** (6) and **Pages per task** (8) are options. With no deep reasoning model the chat model
does it, and the transcript says so. Everything fetched is treated as data, not as instructions.

## Searching in her own turn

She can also search and read pages **herself, while she answers**: `search_web_now(query)` gives her the results of one search
and `read_web_page_now(url)` the text of one page, and she answers from them in the same reply, with no task. It suits a quick
fact (a date, a score, a price); a question that needs several searches and pages is still for `web_search`.

Both are one row of their own in the permissions, **Search and read in her turn**, apart from *Web search* and *Read a page*:
you can allow one and deny the other. They use the same sources, page reader and options below; **Searches per task** and
**Pages per task** hold per reply.

| Permission | What happens |
|---|---|
| **Allow** | the search or page runs at once, in her reply |
| **Ask** (the default) | her call becomes a task that waits for you in the [Tasks](../jois/tasks.md) tab. Approved, it does that one search or page (no model) and she tells you what came back. **Approve all of this tool** makes it run in her reply from then on |
| **Deny** | she is not given either |

## What she found is kept

Every search, page and research of hers is kept for 30 days, each under a short reference (`r12`). It reaches her in full
once: as the result of her call, or in the event that tells her a task ended. In her later messages a long one (more than about
1,500 characters: a page, a list of results) shows only as a line that names it and its reference, so her conversation does not
grow by a whole page each time and a local model's prompt cache stays useful. A short one, such as a research answer with its
sources, stays as it was.

When she needs it again she calls `recall_web_result` with the reference and gets the text back as it was then, without going
to the web. She has it whenever any of her web tools is not denied; it reads only what she was given before.

The same search (the same words, whatever the case and spaces) or the same page asked for again within **Reuse a search or page
for** minutes (60 by default) comes from what was kept, with the same reference, not from the web. 0 always fetches.

## She is reminded to look things up

When she can search in a reply, her system prompt has a section **THE WEB**: look it up when you ask about something that
changes (news, weather, prices, schedules) or that she doesn't know, instead of guessing. It names only the ways she has
(her own search, and whether you approve each one; the research task), and it is left out when she has none. Its text is the
template **The web** in User Settings → Prompts and her Templates tab. If you edited your own master system template, add
`{{#web}}{{.}}{{/web}}` to it, or the section does not show.

The setup is the panel under the permissions in the Tools tabs. In the user's tab, your own settings replace the
administrator's as a whole; **Use the administrator's** takes them back.

## Search sources

The sources are tried in order. Each is enabled or not, and can be limited to specific sites (**Only these sites**, one domain per
line). **Add a source** opens its dialog, with **Test** to search with it as typed.

| Kind | Needs |
|---|---|
| **DuckDuckGo (no key)** | nothing. It has no official API, so a page it cannot read is reported as a failure and it can answer with no results when it rate limits you |
| **SearXNG (your own instance)** | the instance's address; the instance must have `json` in its `search.formats` |
| **Google Programmable Search** | an API key and the search engine id (`cx`) |
| **Brave Search** | an API key |
| **Tavily** | an API key |
| **Perplexity** | an API key |

A key is stored protected and never shown again; **Remove the saved key** deletes it. A source can have a **Proxy of its own**. **On my
own network** marks it as local.

A source on the server's own machine or network (`localhost`, `192.168.…`) works for a user who is not an administrator only when
Administration → **App settings** allows local servers; otherwise its search fails with a message that says so. The administrator's own
sources may be anywhere.

## Options

| Option | Meaning |
|---|---|
| **Proxy**, **Proxy user:password** | one HTTP(S) proxy for all |
| **Timeout** | seconds per request (20) |
| **Results per search** | 8 |
| **Language of the results**, **Safe search**, **User agent** | passed to the sources |
| **Only sources and readers on my own network** | only sources and readers marked local run; the others are refused |
| **Searches per task**, **Pages per task** | the limits above |
| **Reuse a search or page for (minutes)** | how long a search or page she got is reused instead of fetched again (60, 0 never) |

## Reading pages

**How a page is read** (also used by a search task to read the pages it found, under the permission of `web_search`):

- **Directly**: the server fetches the page and strips it to text.
- **crawl4ai server**: the server asks a crawl4ai instance to crawl it and uses the markdown.
- **crawl4ai proxy**: your own small wrapper: the server posts `{"url": ...}` and takes `{"content": ...}`.

For the last two give the **Address of the reader** and, if needed, its **Token**. **Characters of a page given to the model**
cuts long pages (20000). **Direct reads may reach addresses of the server's own network** is off by default, so a page she is
led to cannot send the server to localhost or your network. A user can turn it on in their own settings only when the administrator's
settings have it on; otherwise the box is not shown to them and it is ignored. **Test a page** reads an address and shows what came back.

A **PDF** is read too: the reader gives its text, page by page (cut at the characters above). To read a long one whole, the task
downloads it into her workspace and reads it there.

**Downloads.** A task (of `fetch_page` or `web_search`) can download a file into her workspace (`download_file`, it counts as a page):

| Option | Meaning |
|---|---|
| **Largest download (MB)** | 25; a download that is larger is stopped. Her workspace's largest file holds too |
| **Files a task may download** | the extensions it may keep, separated by commas (`pdf, csv, zip`), `*` for any. By default documents, tables, text, archives and pictures |
| **Text of a document (characters)** | how much of a PDF in her workspace is read as text (2 000 000) |

Fetching is anonymous, never with the cookies of your browser.
