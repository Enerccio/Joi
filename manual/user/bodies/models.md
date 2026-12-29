---
label: Models
icon: apps
order: 790
---

# Models

Open the **Bodies** tab. It lists your 3D models: name, format, size, when added, and the bodies each is in. A model that is in a
body cannot be deleted until you choose another model for that body. **Add model** and **Open** show the model dialog.

![The model dialog](../../images/model-dialog.png)

The dialog is split: the name, the upload and the settings on the left, a three.js preview on the right (turn it with the
mouse). Where you leave the divider is remembered. Changes are stored at once; there is no Save.

## What to upload

| You have | Upload |
|---|---|
| a `.vrm` or `.glb` | the file: one file with everything inside |
| a `.fbx` with its textures, or a `.gltf` with its buffers | one `.zip` |
| a VRChat avatar | its `.unitypackage`, as you bought it |
| a `.joim` | the file: it becomes a ready model |

There is no size limit: the upload streams into a file of yours and never into memory. In a zip or a package the avatar is
found by itself: VRM before GLB, glTF, FBX; among FBX files the humanoids, the largest of them (props and helper rigs are small).

A file that can't be used is refused, and the message says why:

- **incomplete or damaged:** a zip or a package that can't be read to its end. Wait until its download or copy is done, then upload it again;
- **no model in this file:** a package of shaders, textures or animations, or an add-on for an avatar you have to own already;
- **not a model:** another kind of file. A package inside a zip is not looked into: unpack the zip and upload the package.

## Conversion to VRM

A model that is not VRM is converted on the server with Blender and the VRM add-on (see [Install the server](../getting-started/server.md)
for where Blender is found). One conversion runs at a time, in the background: you can close the dialog, and it shows the log
live and the result.

What is left out is your choice, nothing is filtered on its own:

| Setting | Meaning |
|---|---|
| **Avatar FBX** | which FBX, when there are several |
| **Meshes** | a checklist, known after the first conversion: uncheck props and outfits you do not want |
| **Shape keys to delete** | names or parts of names, one per line |
| **Shape keys always on** | `mesh / key`, one per line: baked in |
| **Largest texture** | textures are scaled down to this size (2048 by default) |

**Convert to VRM** starts it; **Convert again** after a change. The converter uses the humanoid rig of the Unity metadata (else
the add-on guesses), gives each mesh the materials it wears on the avatar in the package (its prefab or scene; else it matches them by name) and keeps the shapes the author set there,
such as a body made to fit its clothes. What the author has switched off there (another outfit, other hair) starts hidden: tick its box in the
toggles to have it shown. It also maps visemes and blinking from VRChat names, and the moods from the names of the face keys. The report
(meshes, materials and how they matched, expressions, missing bones, warnings) is kept. The preview switches between the
**Uploaded** file and the **Converted VRM**.

The same conversion without an account is the [converter page](converter.md), when the administrator switched it on.

## What it can do

![The expressions and the toggles of a model](../../images/model-toggles.png)

Read from the VRM, under **What it can do**:

- **Expressions**: moods, blink, visemes, look and custom ones that move something. Each is a button that tries it on the preview.
- **Toggles**: every mesh, and every shape key that hides a part: one named hide, remove, off or toggle, or one that shrinks a part of the
  mesh to nothing ("Horns", "Glasses"; found when an avatar is converted). Each has a box that shows or hides it on the
  preview, and a name (**What she calls it**, "Hide Halo" becomes "halo") that you can change. The names are kept when you
  convert again. The boxes of a toggle row say whether it is shown by default, and whether to **Describe** it and whether it is
  an **Auto description** layer: see [Appearance](appearance.md). A part that is not shown is still listed there while its
  **Describe** box is ticked, since she can put it on; untick **Describe** to have it switched by you only.
- **Remove** on a toggle row takes a part off the model for good, such as the ears, tail and fangs of a character you want as a plain
  human: it is never shown, and it is in no list, outfit or group, so she does not know of it. What is part of it goes with it. No
  conversion is needed, and a click on it under **Removed parts** puts it back as it was. To make the file smaller too, uncheck the mesh
  in the conversion settings and convert again.
- **Bones**: the humanoid bones, with the required ones that are missing.

A toggle can be **part of** another: a shape key is part of the toggle of its mesh unless you say otherwise. A part is seen
only while the one it is part of is shown, so the bodysuit hidden hides its panties, and shows them as they were when it is
shown again.

A toggle can also be **covered by** others: the feet by the socks, the socks by the boots. The chain is followed, so the boots cover
the feet too. Nothing is switched by it; it says what is in the way:

- she is told what has to come off first when she changes a part that is covered (see [Appearance](appearance.md#what-she-is-told));
- a covered part is left out of how she looks, until what covers it is off;
- the close-ups of a part are taken without what covers it.

**Find a part on the model:** click it on the preview with **Ctrl** (or **⌘**) held. Its row in the list is marked and scrolled to, and the
line over the list says what it is and which material it has. A part that is a shape key of a bigger mesh is found too. It works in
the dialogs of a body and an outfit as well.

## Colours

Under **Colours** each material of the model has sliders, and the preview follows them while you drag:

| Slider | What it does |
|---|---|
| **Hue** | turns the colour around the colour wheel |
| **Saturation** | from grey to twice as strong |
| **Brightness** | from black to twice as bright |
| **Hue of the glow** | the same for what glows; only for a material that does |
| **Tint** | multiplies the material with a colour. Use it for white and grey, which have no hue to turn |

- **Coloured together** joins materials under one set of sliders, such as the hair with the tail and the ears. A material that
  joins takes the colour the group has.
- **As it was** takes the colours of a row away.
- The materials whose colour the author made adjustable come first. The hue, saturation and brightness the author set in Unity (Poiyomi,
  lilToon) are where the sliders start; they are read when the model is converted.
- Any model can be coloured, also one that was converted before or uploaded as a `.vrm`: nothing has to be converted again. To get the
  author's own settings into a model that does not have them, press **Convert again**.

A slider colours a whole material: what shares a material with something else changes with it. The colours of a model are where every
body made of it starts. A [body](bodies.md) and an [outfit](outfits.md) can have others. Her description is text, so when a colour changes,
change the words too (take new snapshots and propose it again, or edit it).

## Describing and groups

The dialog also holds the description of how she looks and the groups of toggles. See [Appearance](appearance.md). **Spring
bones** are set in their own panel: see [Spring bones](spring-bones.md).

## The `.joim` file

When you close the dialog (Exit or Esc) and what a `.joim` would hold has changed, a progress dialog writes a new one, in place
of the old. The dialog shows its size and time and a **Download .joim** link. It holds the whole VRM, so it is as big as the
model. It holds no images: the snapshots and your images only serve to make the description.

## Cleaning up

A converted model needs only its VRM. **Clean up files** (it says what it frees) deletes the upload and the files of older
versions. A warning says what you lose: no new conversion and no preview of the upload until you upload it again, and no
restoring an older version. The model keeps the upload's name, marked as removed, and its `.joim` stays current.
