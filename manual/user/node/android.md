---
label: The Android app
icon: device-mobile
order: 545
---

# The Android app

The Android app is a node on your phone: her body above the chat, her voice, your voice, photos, and her questions to you. It needs
Android 11 or newer (talking to her by voice needs Android 12: Android 11 has no recognizer that stays on the phone). It is built from the source for now (`joi-android/`, see the developer manual); there is no store listing.

## Connect it

The first screen asks for your server's address (`joi.example.com` means `https://joi.example.com`). Press **Connect**.

- If the server needs a sign-in, the app shows a code like `WDJB-MJHT`, a QR code and **Or open the link**. On the server, open
  **User Settings → Access → Connect a device**, type the code and press **Approve**. The app goes on by itself.
- Quicker: on the server press **Pair a device**, and in the app press **Scan the server's code** and point the phone at its QR code. The
  app connects, and the server approves it with no address and no code to type (see [Access](../access.md#pairing-a-phone-with-its-camera)).
  The phone's own camera app may work too, but some (realme's) skip the code: it is a `joi://` link, not a web page.

The app keeps the pairing encrypted on the phone (it is not in the phone's backups) and goes straight to the chat the next time.
**Sign out** in the menu over her body (**⋮**) forgets it; revoke the phone in **User Settings → Access** to cut it off on the server.

A server on your home network without TLS works only at the emulator's or the phone's own addresses: use `https`, or reach home through a VPN.

## Talk to her

- Type in the field and press **Send** (or the keyboard's send key). Her answer is written as her voice plays. While she speaks, music from
  other apps goes quieter and a podcast or an audiobook pauses, as with a navigation app; both come back when she is done.
- **The microphone**: tap it and talk. A pause sends what you said; tap again to send it at once; the **×** cancels. The words are
  recognized **on the phone** (Android's own recognizer); no sound goes anywhere, only the words go to her. The first time, Android asks
  for the microphone. A phone without an on-device recognizer says so: install the language in the phone's speech settings.
- **Photos**: when she can look at images, the picture button offers **Take a photo** or **Choose from the photos** (up to four with one
  message). They are made smaller on the phone before they are sent.
- **Her look** (the hanger over her body, when her body has parts or outfits): her outfits and the parts you can switch. She may
  refuse, in her own words.
- **Chat over her**: in the menu over her body. With the phone upright, she fills the whole screen and the chat is see-through bubbles
  over her lower half, so she stays where she is when the keyboard comes up. With the phone lying down, she is beside the chat either way.
  The phone remembers the choice.
- **Privacy mode**: in the menu over her body. A lock shows over her body while it is on. See [Privacy mode](../privacy.md#privacy-mode).
- **Her questions**: when a task of hers waits for your answer (a web search, a page to read), a card over the chat asks: **Approve**,
  **Deny**, or **Always approve** in its menu. See [Answering her questions](approvals.md).
- **Files she offers**: when she gives you a file (a PDF, a table), a card shows its name and size: **Save…** puts it where you choose.
  See [Files she offers](files.md).

Her body is drawn on the phone: the first time the app downloads it (it says how large), then it keeps it until her body changes.

## Hands-free

Open **⋮ → Hands-free**.

- **Wake word**: turn on **Listen for "Hey Joi"** (her name) and say "Hey Joi, what time is it?". The microphone stays open while the app is
  open or in the background: Android shows its green dot and a notification, and the battery pays for it. **Only while charging** limits
  it to when the phone charges. It does not listen while she talks. Nothing is recorded.
- **From the launcher**: long-press the Joi icon and choose **Talk** (drag it to the home screen for a button of its own). The app opens
  and listens.
- **With the Assistant**: "Hey Google, open Joi" opens the app. For it to listen at once, make a routine that opens the link `joi://talk`.
- Any app that opens links (Tasker, a button of the phone, an NFC tag) can open `joi://talk` too.

## Stop, and Greet me

The **Stop** button beside **Send** is there while she thinks, writes or talks: her voice ends at once, and so does her reply. What she wrote so far is kept.

**Greet me** in the menu over her body has her greet you again, told with every event that waits for her: after you stopped a greeting, or when
one failed. A greeting you stopped in [privacy mode](../privacy.md#privacy-mode) comes by itself when you turn the mode off.

## When the connection drops

A bar over the chat says **Connecting…** or **Connection lost, trying again in N s**; she is shown frozen and gray meanwhile. What you said
while it was down is not sent: words you spoke wait in the field. A connection the server ended for good (the phone was revoked) says why,
with **Try again**.

Android closes the app when it sits idle for a while. Opened again within a few minutes, it connects as if it never left: she
does not greet you again. The minutes are **A phone may be away unnoticed** in [User Settings → General](../settings.md).
