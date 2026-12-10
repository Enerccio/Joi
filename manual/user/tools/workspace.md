---
label: Her workspace
icon: file
order: 590
---

# Her workspace

Each assistant has her **own workspace** on the server: a folder of files, with subfolders, that she keeps between conversations. She
writes notes and texts there, reads them back, and her [tasks](../jois/tasks.md) leave files there for you, such as a script, a list
or a text to paste. Another assistant of yours has another workspace, and nobody else sees it.

The administrator sets how much fits (see below).

## What she can do with it

She has the file functions for it, always, without asking you: she lists, reads, writes, appends to, edits (a text replaced, or a
regular expression), searches (`grep_files`), moves, copies, merges and deletes files, and unpacks a zip. A path looks like
`/notes/plot.md`.

When you want a text you can paste, she can also offer a file to the clipboard of one of your nodes (`offer_file_to_clipboard`). That
needs a node where you switched on [clipboard offers](../node/clipboard.md): without one she is told it fails, and says so. The server
reads the file and sends its text to that node, where you see it and decide (or, if you chose *Allow* there, where it is copied at
once). If you have several such nodes she names the one she means (else the one you are talking through).

To give you a **file of any kind** (a PDF, a table, an image) she offers it on your computer or phone (`offer_file`): you see its name
and size and save it where you want. See [Files she offers](../node/files.md).

## PDFs and other files

Her workspace holds files of any kind: what her tasks download, what you upload in the Files tab. She **reads a PDF as text**:
`read_file` gives its text page by page ("--- page 2 of 14 ---") and `grep_files` searches it, as if it were a text file. The
server converts it once and keeps the text, so reading or searching it again is quick; when the file changes, it is converted again.
A very long PDF is read up to its first 2 000 000 characters (the administrator can change it in the page options, *Text of a
document*), with a note where it is cut. A scanned PDF has no text to read: she is told so. She can't edit a PDF with the replace
functions; she writes what she needs into a text file instead.

## Images

When you send her an image in the chat, she can **save it into her workspace** (`save_chat_image`): the one in your message, or an earlier one. So you can send a picture, and in a later message ask her to keep it. She can list the images you sent
(`list_chat_images`: the newest first, with the words they came with) and choose one by its number. The file is a JPEG, as the server kept it (large images were scaled down when you sent them), and its name ends in `.jpg`.

If her chat model takes images (it is marked *Multimodal* in the Models tab), she can also **look at** an image of her workspace (`view_image`), for example one she saved or one you uploaded in the Files tab. A model that does not take images is not offered the
function. Her tasks can do the same when the model that runs them takes images.

## How a task writes a file

When you ask for something as a file ("find how to install X and write me the install script"), she passes that on to the task that
does the search. The stronger model that runs it can save the file in her workspace, and tells her in its answer which ones: she is
told the paths at the end of the result, so she can say "the script is ready". A file of the same path is replaced.

A task can also **download a file** from the web into her workspace (`/downloads/...`): a PDF to read whole, a table, a picture. Send
her a link and say what you want ("read this paper and keep it", "download that CSV"): the link goes to the task as it is. What may be
downloaded, and how large, are the [page options](web-search.md#reading-pages).

## The Files tab

The Joi dialog has a **Files** tab with the workspace: browse the folders, read a text, download a file, upload a text file, an image or a zip, make a folder, delete
what you do not want, or clear it all. What you put there she can read, and what she writes appears there. The lock in each row
marks a file or folder private (see [Private files](#private-files)).

## Private files

A file or folder of her workspace can be **private**: she sees it only in [privacy mode](../privacy.md#privacy-mode), where she runs
on a model of your own network. Outside privacy mode it is not there for her, on any model, including one marked **Private**
(what she says then is not private, so it would reach an external model later): it is not listed or found, it
can't be read or copied (`@file:` either), and nothing is written over it. Everything in a private folder is private.

- **You mark it** with the lock in its row of the Files tab: an open lock is a file every model sees, a closed one a private one.
  Click to switch. A file in a private folder shows a closed lock that is off: switch the folder's.
- **She marks it** by writing in privacy mode: what she writes, makes, unpacks, copies or moves then is private.
- **The mark follows the file.** When a file is moved or renamed it stays private; a copy of a private file is private, also a copy
  out of a private folder. When it is deleted, the mark goes with it.
- Outside privacy mode she can't delete, move or copy a whole folder with something private in it (it does not know it is there); it can
  change the files it sees one by one.
- Her tasks see them only when they run on a private model in privacy mode.

You see them all in the Files tab.

## The limits (administrators)

**Administration → App settings → Workspace of an assistant** holds the limits, the same for every assistant: the largest file, the
whole workspace, the number of files, the largest image and the largest archive (a zip she unpacks). A field left empty uses the
default (1 MB a file, 20 MB, 500 files, 5 MB, 10 MB). A write that would pass a limit is refused with the reason, and she or the task
tries something smaller. A download is held to the largest file too: raise it if her tasks should keep large PDFs.
**File offers last** (hours, 24) is how long a file she offered can be downloaded.

Files of an assistant that was deleted for good are not removed from the server's disk.
