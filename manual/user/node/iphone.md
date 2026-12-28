---
label: The iPhone app
icon: device-mobile
order: 544
---

# The iPhone app

The iPhone app is a node on your phone: her body above the chat, her voice, your voice, photos, her questions to you and the files she
offers. It is in TestFlight for now (an invitation from whoever runs your server), or built from the source (`joi-ios/`, see the developer
manual).

## Connect it

The first screen asks for your server's address. If the server needs a sign-in, the app shows a code and a QR code: approve it in
**User Settings → Access → Connect a device**. Quicker: press **Pair a device** on the server and point the iPhone's camera at its code
(see [Access](../access.md#pairing-a-phone-with-its-camera)). **Sign out** is in the menu over her body.

## Talk to her

- Type and press **Send**.
- **The microphone**: tap it and talk. A pause ends what you said; tap again to end it at once; the **×** cancels. The words are
  recognized **on the phone**; no sound goes anywhere, only the words go to her.
- **Before it goes**, what the phone heard waits a moment under the chat, with a ring that runs down. The phone often mishears a word:
  - **Edit** stops it and puts the words into the text field, after what is there, with the keyboard up: correct them and press **Send**.
  - The **paper plane** (or the microphone button, which shows one) sends it now.
  - The **×** drops it.
  - Nothing pressed: it goes when the ring runs out.

  How long it waits is **Wait N s before sending** in the menu over her body → **Voice and hands-free** (3 seconds by default, up to 15;
  **Send at once** at 0). It holds for the wake word too.
- **Photos**, when she can look at images: the picture button, up to four with one message.
- **Her questions** (a task waits for your answer) and **files she offers** come as cards over the chat. See
  [Answering her questions](approvals.md) and [Files she offers](files.md).

## Stop, and Greet me

The **Stop** button beside **Send** is there while she thinks, writes or talks: her voice ends at once, and so does her reply. What she wrote so far is kept.

**Greet me** in the menu over her body has her greet you again, told with every event that waits for her: after you stopped a greeting, or when
one failed. A greeting you stopped in [privacy mode](../privacy.md#privacy-mode) comes by itself when you turn the mode off.

## Hands-free

The menu over her body → **Voice and hands-free**:

- **Listen for "Hey Joi"** (her name): the microphone stays open while the app is open or in the background, and what you say after her
  name goes to her. **Only while charging** limits it to when the phone charges. It does not listen while she talks. Nothing is recorded.
- **Siri**: "Hey Siri, Joi" opens the app and it listens. The shortcut **Talk to Joi** works with a Vocal Shortcut of your own phrase, the
  Action Button, Back Tap and the Control Center.
