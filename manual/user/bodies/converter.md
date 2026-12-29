---
label: Converter page
icon: sync
order: 785
---

# The converter page

A page that turns an avatar into a `.joim`, the model file of Joi, without an account. It is for a quick conversion from any device, or for a friend who has an
avatar but no Joi. The administrator of the server switches it on by giving it a port, see [Server (Docker)](../getting-started/docker-server.md#the-converter-page).

1. Open the address of the page (for example `http://joi.local:8092`) and **upload** a `.unitypackage`, a `.zip`, a `.fbx`, or a finished `.vrm`.
2. Press **Convert to VRM**. It takes a few minutes. Conversions run one at a time, and those of the server's own users go first; the page says how many are
   before yours. You can close the page and come back to its address.
3. Look at the avatar. Try its expressions, tick what is **shown** as the model comes, and **remove** the parts you do not want. A click with **Ctrl** (or **⌘**) on the
   avatar finds a part in the list, and **Colours** has the [sliders of its materials](models.md#colours). The meshes, the shape keys and the largest
   texture are the same settings as in the [model dialog](models.md#conversion-to-vrm); press **Convert again** after you change them.
4. **Download .joim**, and upload that file as a model in Joi.

## What is kept

Nothing in Joi. The files are in a temporary folder that is deleted after 30 minutes without use, when the server restarts, or at once with **Delete now**. An upload whose
conversion failed is kept for a day.

The address of the page contains the upload's own random id. **Copy the link** to open the upload on another device or to show it to somebody. Whoever has the link can see, change and
delete the upload.

## When a conversion fails

The page shows the reason and the log. You can change the settings and convert again. To get help, send the link, or **Download the report**: a zip with the log, the settings, the
report of the converter, the materials and the names of the files. It has nothing of the avatar itself, no meshes and no textures.
