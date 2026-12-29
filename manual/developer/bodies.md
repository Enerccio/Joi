---
label: Bodies and models
icon: apps
order: 720
covers:
  - joi-core/src/main/java/com/github/enerccio/joi/domain/bodies
  - joi-core/src/main/java/com/github/enerccio/joi/domain/animations
  - joi-server/src/main/java/com/github/enerccio/joi/domain/convert
  - joi-server/src/main/java/com/github/enerccio/joi/ui/convert
  - tools/convert_model.sh
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/impl/BodyServiceImpl.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/impl/ProfileServiceImpl.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/impl/StanceServiceImpl.java
  - joi-core/src/main/java/com/github/enerccio/joi/domain/service/StanceService.java
verified: 1e50487
---

# Bodies and models

## Entities

`Model` is a 3D model of the user: the upload, the converted VRM, the snapshots and images, the `.joim`, all as resources, and what was decided on
it (toggle names, the description, groups, default state, spring chains, notes, the last proposal, conversion settings), stored as extended
attributes. `Body` belongs to an assistant and points to the user's models (the full one and, optionally, a lighter one for the Looking Glass). One
body of hers is active. Her bodies have different names, case aside (she switches by name): `BodyService.create` refuses a taken one, and
`BodyDialog` asks `BodyService.nameTaken` before it stores a rename, marking the field and keeping the old name.

| Class | In `domain/bodies` | What it is |
|---|---|---|
| `ModelCapabilities` | | read from the VRM's glTF JSON: expressions (the ones she can show with `set_expression` are `BodyService.expressions`: the mood presets but neutral and the model's own), toggles, humanoid bones |
| `ToggleTree` | | what is part of what; the effective state of a toggle |
| `ToggleCovers` | | what has to be off for a part to be seen (`Model.toggleCovers`), along the chain |
| `MaterialColor`, `ModelColors`, `ColorGroup` | | how a material is coloured, the layers of colours, the materials coloured together |
| `Appearance` | | the description plus the sentence of each part off its default, put together for a state |
| `AppearanceProposal` | | what the multimodal model proposed, kept until used or discarded |
| `DescribedPart`, `ToggleGroup` | | parts described apart; groups with named states; a toggle's states are named by `Model.shownWords` / `hiddenWords` ("worn", "taken off"), which is what her prompt, events and `change_body_part` say |
| `BodyState` | | a body's state of its parts (part id to state id) and of toggles under an outfit (`@<toggle id>`), and the outfit put on last (`#outfit`) |
| `Outfit` | | a preset of the model's toggles with a name and a description; a JSON list on the body |
| `SpringBones`, `SpringChain` | | the spring chains guessed from bone names and written into the VRM |
| `Blender` | | runs headless Blender, one process at a time; each run is a call of the job of the conversion (see [Jobs](jobs.md)); its output is read on a thread of its own, so the timeout holds and a hung Blender is killed and frees the lock |
| `ModelFiles`, `ConversionSource`, `ConversionReport` | | unpacking the upload, finding the avatar, what the converter reports; a refused upload is a `ModelFileException` with its reason (not a model, no model inside, unreadable: the cause is in the log) |

## Profiles

A profile (home, work) is the state of an assistant's bodies in one place: the body she is in and the state of its parts and outfit
(`domain/bodies/Profiles`, kept by `ProfileService` as one JSON extended attribute of the `Joi`, `Joi.profiles`, no migration). The
**default profile** is not stored there: it is what the bodies keep themselves (`Body.active`, `Body.partStates`), so an assistant
without other profiles has only what is on her bodies. Another profile keeps its active body's uuid and, for each
body, its part states (a new one starts as a copy of the default's). `Profiles` also has the nodes' assignment (node id → profile),
the names of the nodes that connected (`seen`, at hello, so a node can be assigned while it is away) and what each said it is (`devices`: `hello.kind` and `software`, `NodeServiceImpl.device`, the Profiles tab's Device column, so two nodes of the same name are told apart) and the profile of her last turn
(`last`).

`BodyService`'s calls that read or change the state take the profile (`null` or `"default"` for the default one): `active(joi, profile)`,
`partStates`, `switchPart`, `changePart`, `wear`, `wearOutfit`, `activate`, `switchBody`, `appearance`, `toggles`, `currentOutfit`,
`bodyInfos`, `prompt`. The calls without it are the default profile (they are overrides with their own transaction, not default methods: a
default method called through the proxy would run its inner call outside the transaction). A change calls `bodyChanged(joi, profile)`, which
tells `CharacterStages.bodyChanged(joi, profile)` once the change is committed; the nodes in that profile only get the `event` `body` (a change of the default
profile's active body, a deleted body or a model's change, profile null, goes to all).

Which profile a turn is in: a node's turn gets `TurnInput.profile` from `NodeService.profileOf(session)` (its `hello.nodeId`);
`ChatServiceImpl.chat` fills a turn that comes from no node with the profile of the last one. `PrepareStep` gives
`BodyService.prompt(joi, profile, last)` and `BodyService.state(...)`, where `last` is the profile of her previous turn, and remembers the new one;
`{{profile}}` in the body section and `{{profileFrom}}` in the state (only when there is more than one profile) are how she is told where she is and
that she moved. The body section (`BODY_PROMPT`) has what stays the same in a body (`{{partChoices}}`: each part with the states it can take,
`{{outfits}}`: all of them); the state (`BODY_STATE`, `[Your body now: …]`, added to the newest message only) has `{{outfit}}`, `{{parts}}` with
their states now, `{{appearance}}` and the stance. Both render the same `BodyTemplateData` (`BodyServiceImpl.data`).
Her functions (`BodyTools`, `AnimationTools`) take the profile from the turn's input. Events about her body (`body.part_switched`,
`body.outfit_changed`, `body.switched`) are queued only when the change is in the profile she was in last; a change elsewhere is
told when she moves there, by the note in the prompt.

A turn the server starts (`NodeService.tell`: a task that ended, a summary) goes to the node with the most recent user activity
(`NodeSession.lastActive`: a `say`, a `part` or a `display`), among the ones that speak, so the answer is voiced there and she is in
that node's profile.

The API's `GET /api/v1/jois/{id}/body` takes `?node=<nodeId>` (protocol 1.12) and answers the body of that node's profile; the Java node and the iOS
client send their stable id. The UI is the Profiles tab (`ui/dialogs/joi/JoiProfilesPart`) and the Profile choice at the top of the Bodies
tab (`JoiBodiesPart`), which passes the profile to `BodyDialog` and `OutfitDialog`.

## What covers a part

`Model.toggleCovers` is one step of the chain as the user said it (a toggle's id to the ids of the toggles that cover it). `ToggleCovers.of` follows it, stops at a loop, and
leaves out what is gone or removed and what the part is part of. `above(part)` is everything that covers a part, `inTheWay(part, seen)` what does now, `names` what she calls
them. Unlike `ToggleTree` it changes no state and no renderer knows of it. It is used in four places:

- `BodyServiceImpl.doSwitch` and `changePart`: `JoiDefaults.partCovered` is added to the event and to her answer, and parts that come out from under another are "in sight again";
- the body section: `{{partChoices}}` has the chain (it changes with the model only, so the prompt cache holds), `{{parts}}` in the newest message what is in the way now;
- `Appearance` leaves the sentence of a covered part out;
- `AppearancePanel.parts` gives each part's `without` to the viewer, which hides them in its close-ups.

## Colours

A colour is stored per material, by the name of the material in the VRM: `{"Hair": {"hue": 40}}`. `MaterialColor` drops what changes nothing, so equal looks are equal values. The layers,
each over the one before, material by material:

1. what the author set: `UnityMaterial` reads it from the `.mat` (Poiyomi's hue shift, saturation, brightness and emission hue; lilToon's `_MainTexHSVG`), and the converter
   copies it into the report (`ConversionReport.Material.color`, `adjustable`). Nothing is painted into a texture. With a mask it is for a part of the material, so it is left out;
2. `Model.colors`;
3. `Body.colors`, the same in every profile;
4. `Outfit.colors` of the outfit put on last (`BodyState.WORN`), which stay after a part is switched.

`BodyService.colors(body, profile)` puts them together, `ModelColors.wire` makes the `BodyColor`s of the API, the previews and the photos. A layer may hold `MaterialColor.NONE`: there the
material is as it comes, whatever is below. The list of materials is not stored: `ModelColors.materials` reads it from the JSON chunk of the file, so a model of any age has it.
`ui/bodies/ColorsPanel` edits one layer in the dialogs of a model, a body and an outfit and on the converter page; the groups (`Model.colorGroups`) are only its rows. A dragged slider goes to the
preview, and is stored on the browser's `change`.

## Conversion

`ModelConverter` runs Blender with `convert_avatar.py` (in `joi-core`, the resources of `domain/bodies`): FBX to VRM 1.0 with the VRM add-on. It needs no database and no
user: it takes the file, a work folder and the settings of a `Model`, which need not be stored, and answers with the VRM, the report and the spring chains, or the error.
`ModelConversionService` calls it for a stored model, the converter page for an upload, `ConvertModel` from the command line. The upload is
unpacked into a work folder, which is deleted afterwards; from a package only the FBX, its `.meta`, the `.mat` files, the textures, the prefabs and the scenes. Materials,
prefabs and the FBX refer to files by GUID: `ConversionSource` takes a file's GUID from its `.meta`, and the name of its folder in the package only when the `.meta` has none
(a package not written by Unity may have folders with other names). The config keys are in the script's docstring. By hand:

```bash
tools/convert_model.sh --work <folder> avatar.unitypackage                # the whole conversion: a .joim, the log, the work files kept
tools/convert_model.sh --settings settings.json avatar.unitypackage      # with the settings of a report of the converter page
/Applications/Blender.app/Contents/MacOS/Blender -b --factory-startup --python convert_avatar.py -- config.json   # the script alone
```

Which Unity material a part of the avatar gets is decided in this order:

1. What the mesh wears on the author's avatar: `ConversionSource.meshMaterials` reads it with `UnityRenderers` from the package's prefabs, else its scenes. The avatar that tells
   the most slots counts, the first by path among equals. An instance of the FBX overrides the slots of a renderer it names only by Unity's id, the xxHash64 of
   `Type:SkinnedMeshRenderer->//RootNode/root/<path>/SkinnedMeshRenderer0`; the script knows the names, so it hashes them (`unity_renderer_ids`). An unpacked avatar names
   its objects. Unity numbers the slots as the faces first use them, not as the FBX lists them (`slots_as_in_unity`).
2. The remapping in the FBX's `.meta` (`ConversionSource.materialMap`).
3. The names (`match_by_name`).

The same avatar tells how the shape keys of each mesh stand (`weights`, by their number in the FBX; an unpacked one all of them, an instance only what differs from the
FBX). `set_shape_keys` sets them before any key is removed, and `prune_shape_keys` bakes what a removed key did into the mesh (`bake_weight`): authors fit a body to its
clothes with them. An expression's key is baked too, up to its weight, since the viewer resets it; a toggle keeps its weight as its default.

It also tells which meshes are switched off (the object, one above it or the renderer; an unpacked avatar may also have a mesh deleted, an instance a component removed).
They stay in the VRM: `mark_hidden` puts `joi_hidden` in the extras of their nodes, and `ModelCapabilities` reads such a mesh as a toggle that is not shown as the model comes,
so the user's default state still wins. The root's own switch does not count, since a scene keeps its other avatars off.

A shape key is a toggle by its name (`TOGGLE_KEYS`, the same rule as `ModelCapabilities.TOGGLE_KEY`) or by what it does: `find_hide_keys` finds the keys that shrink a part to almost nothing
("Horns", "Choker") and puts their names in the extras of the mesh's node (`joi_hide_keys`), where `ModelCapabilities` reads them. The part has to be whole loose pieces of the mesh; a key that pulls
in a patch of a larger piece fits the mesh to its clothes and is baked. A key of an expression is not a toggle. One that hides the whole mesh is the mesh's own toggle: it is not kept, and when it is on, the
mesh is marked `joi_hidden`.

A toggle the user removes (`Model.removedToggles`) stays in the VRM and in `ModelCapabilities`. `Model.kept(capabilities)` is what is left, without what is part of a removed
one: every list of parts (the described parts, the outfit's boxes, the groups, the lines of the appearance prompt) goes over it. The state sent to a renderer has every toggle, the
removed ones hidden (`BodyState.toggles`, `Model.defaultShown`, `AppearancePanel.toggles`), since the renderer has to hide them.

The report says which: `by` is `avatar`, `meta` or `name`. A prefab made of another prefab, and a file Unity saved as binary, tell nothing. The material's `_Color` tints its
texture, and its `_Mode` makes it cut out or see-through. Poiyomi's TransClipping (mode 9) is a cut-out:
it hides what is behind it, and as a glTF blend, which writes no depth, a face would show the inside of the head. lilToon has a shader for each kind of transparency:
`UnityMaterial` knows them by GUID and says them as a `_Mode`. An `_AlphaMask` is multiplied into the alpha of a copy of the texture (`masked_image`). The VRM's materials are plain glTF ones: the add-on's operator sets the MToon values but does not switch MToon on, so
`tint_nodes` puts the tint where the glTF exporter reads it.

VRM 1.0 allows no negative scale, so `apply_negative_scales` puts the scale of a mirrored mesh into the mesh, with its shape keys and normals. When the add-on refuses an export it
returns only `CANCELLED`; `export_errors` asks its validator for the reasons, which become the error of the conversion. `ConvertAvatarTest` runs the script in the real Blender (skipped without it).

Nothing is filtered on its own: the avatar FBX, the meshes, the shape keys to delete or bake and the largest texture are the user's choice.
Spring bones are not made by the converter: `SpringBones` rewrites only the VRM's JSON chunk and copies the binary. A VRM comes from the user
(an imported `.joim` too), so its node tree is not trusted: a child that would close a loop is left out of the tree. Likewise `VrmaFiles` and
`UnityMaterial` give nothing for a file they can't read instead of failing the whole import, and the FBX path from an archive must stay in the
work folder.

### The converter page

`ui/convert/ConverterView` (`/convert`) converts without a login. `ConverterService` (`domain/convert`) has the uploads in memory, a `ConverterWorkspace` each: a random id, a folder in
`<data>/work/converter` and a `Model` that is never stored. One thread converts them in their order; `Blender.run` with `yielding` starts only when no other conversion waits. A sweep each
minute deletes what is idle, and the start of the server deletes the whole folder. `writeReport` makes the zip for somebody who helps; `ModelConverter` takes the path of the work folder
out of the log, the error and the report, so that the page does not tell where the server keeps its files.

The page is on a port of its own, `joi.converter.port`. The servlet container opens it with `joi-server/src/main/jetty/joi-converter.xml`: in the image through `docker-entrypoint.sh`, in
development with `mvn jetty:run -pl joi-server -Djoi.converter.port=8092` (the POM's profile `converter-port`). The desktop app does not open it. Two classes keep the ports apart:

- `ConverterPortFilter`: on that port only the Vaadin servlet and the health check answer. A new servlet is off it without further work.
- `ConverterPortGuard`: a `BeforeEnter` listener on every UI. A navigation in the browser is a request to `/`, so only here is it known which view is meant. The converter is shown on its port
  only, and no other view there.

## Appearance

`AppearanceService` takes snapshots (the viewer renders them and sends them like uploads), proposes a description, and describes outfits. A proposal
runs in the background, one at a time, goes to the user's deep reasoning model when it takes images (else the chat model; the outfit photoshoot resolves both from the body's assistant first, `AppearanceService.model(Joi)`), and shows its progress.
Images larger than 1568 px are scaled down. Its prompts are templates: the appearance prompt (`SelfImageTemplateData`), the part prompt
(`PartImageTemplateData`) and the outfit prompt (`OutfitImageTemplateData`).

The model's description, the sentences of the parts and the body's description have private versions (`Model.privateAppearance`,
`privatePartShown`, `privatePartHidden`, `privateGroupSentences`, `Body.privateDescription`), read only by a private turn and falling back
to the public text when blank: `Model.appearance(secret)`, `DescribedPart.sentence(model, state, secret)` / `privateSentence` /
`setPrivateSentence`, `Appearance.of(model, state, secret)`. `AppearancePanel` shows them under its **Private versions** checkbox (marked by
the `private-version` class), `BodyDialog` and `OutfitDialog` have the private descriptions (`Outfit.privateDescription`, `describedPrivately`, `description(secret)`).
An animation can be private (`AnimationPack.privateOnly`): offered to her only in a private turn. See [Privacy mode](privacy.md#a-turn).

## The containers

A processed model is exported as a `.joim`, written on the dialog's Exit when it changed (`JoimService`; the changed check is a fingerprint,
`ModelService.exportFingerprint`). A body's animations are written into its `.joia` the same way (`JoiaService.exportBody`). The one a new file
replaces is deleted with its file at once (`ModelService.discardDerived`). `ModelService.cleanUp` frees what a converted model no longer needs. The
formats are in `joi-core/protocol` (see [The protocol](protocol.md)).

## Where she is shown

The core does not know what shows her: it calls the bean `CharacterStages` (`domain/bodies`), which passes each call to every bean of the type `CharacterStage`. They are looked up at the call
(an `ObjectProvider`), since a stage uses services that use this one.

| Method | When | Who calls it |
|---|---|---|
| `animate(joi, animation, name)` | she plays an animation once | `AnimationTools` |
| `express(joi, expression, weight, seconds)` | she shows an expression for a moment | `ExpressionTools` |
| `bodyChanged(joi, profile)` | her body is to be read again; after the commit | `BodyServiceImpl` |
| `mood(joi)` | the face of a mood changed in User Settings | `UserSettingsPart` |
| `stance(joi)` | she holds another animation, or none | `StanceServiceImpl` |
| `privacy(joi)` | privacy mode was switched | `PrivacyServiceImpl` |

`animate` and `express` return in how many places she is shown, all stages added up: with 0 (no stage, or a stage that shows her nowhere now) her function answers that nobody saw it. Joi's stage is
`NodeServiceImpl` (`NodeService` extends `CharacterStage`): every call is a frame to her connected nodes. `CharacterStagesTest` has the calls with several stages and with none, `NodeServiceTest` the frames.

## Animations

`Animation` is a clip (a VRMA resource with its name, description, tags and what `VrmaFiles` read from the JSON chunk). `AnimationPack` is an
animation: steps (`AnimationStep`: clip, loop, speed, in place, reverse, rotation as `StepRotation`, translation as `StepTranslation`, blend in), a
loop flag and the preview body. The translation is an offset `[x, y, z]` in metres in the model's space, held within ±10 m per axis and null
below a tenth of a millimetre; the viewer adds it to the hips after the rotation.

Clips and animations are in folders (`AnimationFolder`, of the kind `CLIPS` or `ANIMATIONS`), as Marginalia's book folders: nested, the
names of one parent unique case insensitive, without a slash. They are a list in the user setting (`JoiUserSetting.animationFolders`, an
extended attribute, no table) and an item names its folder by uuid (`Animation.folder`, `AnimationPack.folder`, extended attributes); an
unknown uuid is the top level. `AnimationFolders` is the tree (children, ancestors, paths, the label `Idle / Standing / Breathe` and the
order by it); `AnimationFolderService` changes it: create, rename, move (not into itself or below), delete with the content moved up
(refused when a folder in it has the name of one above) or with all of it, move items, `clipsByPath` / `animationsByPath` for the
choices.
FBX and BVH are converted by `AnimationConversionService` with `convert_animation.py` in the same Blender process queue. `AnimationRoles` is
the JSON on an assistant that says what plays asleep, falling asleep, waking up, idle and talking. `AnimationTools` offers `play_animation` and
sends an `animation` frame to her nodes.

**Stances.** `AnimationTools` also offers `set_stance` (an animation by name, the same list) and `end_stance`: an animation she holds,
looped in place of idle and talking until she ends it or takes another (dancing, sitting). `StanceService` (`StanceServiceImpl`) keeps it
on her (`Joi.stance`, the uuid, an extended attribute), notes it in the conversation (`stance.taken`, `stance.left`), and tells her nodes
(`CharacterStages.stance`, the `stance` frame); when the user ends it (`end(joi, true)`, the End button of `JoiAnimationsPart`) she gets the
event `stance.ended` (`JoiDefaults.eventStanceEnded`). `BodyServiceImpl.prompt` sets `BodyTemplateData.stance` (with `stanceSince` and
`stanceReason`) when the active body plays that animation, `animated` when it plays any, and `recentStances` from her ledger
(`StanceLog`: `Joi.stanceLog`, the last five, each the uuid, from, to, `why` and `endedWhy`, said by `describe` with fixed times); the
default body prompt says what she holds or that she holds none, then the ledger. `set_stance` and `end_stance` take a required `reason`
(`StanceLog.oneLine`, at most 200 characters); `StanceServiceImpl.save` moves the stance she held into the ledger. Both functions are `noAnswer` (`AnimationTools.noAnswer`). On a node,
`AvatarDirector.stance` (Java and Swift) plays it looped while she is idle or talking: entering talking or idle in a stance keeps it
playing (`enterHeld`), a gesture is ignored (`gesture` returns early), asleep and waking up win over it. The server refuses
`play_animation` too while she holds a stance her body plays (`AnimationTools.heldStance`), and tells her to change or end it. The JavaFX node and the iOS app pass null for an
animation the body shown lacks (`AvatarPane.has`, `AnimationPlayer.has`) and check again when a body is shown (`RendererBridge.onShown`,
`ChatModel.bodyShown`).

## The viewer

`setColors` colours materials in their fragment shader (`recolor`, `recoloredShader`): the first colour of a material adds the functions of `RECOLOR` through `onBeforeCompile` (with its own program cache
key), after that a colour is a uniform. An MToon material is coloured in its lit and its shade colour alike, its outline copy by the same name; lit and unlit glTF materials after `color_fragment`. The
colours are kept for the next model shown. A new version of three-vrm may change the lines `recoloredShader` looks for.

`_node` finds the mesh of a toggle by the name it has in the file, which GLTFLoader keeps in `userData.name`: the node's own name is made unique, so a mesh and a bone that share one are `Tongue_1` and
`Tongue`. A bone is never the answer. Find a mesh by name only through it.

A click with Ctrl or Command that did not drag picks the part under the mouse (`_pick`): a ray against the meshes as they are posed now, then the shape keys that move the triangle hit, so a part made by a shape key
is told from its mesh. `ModelViewer.PickedEvent.toggles` finds the toggles; `ModelViewer.mark` marks and scrolls to their rows.

`joi-model-viewer.js` plays clips with `@pixiv/three-vrm-animation` (retargeting to the body's rig) and `playSequence` plays steps. A
step's clip is prepared from a copy of the clip as made: reversed, turned (`_rotateClip`: the hips' rotation and their path around
where they start), moved (`_translateClip`: the offset added to the hips' path; a clip with no hips track gets one key at the rest
place, `normalizedRestPose`), held in place. `setRotationTool` and `setTranslationTool` put `TransformControls` (rings or arrows) on a
handle at the hips; the step is made again as it is dragged (`_remakeStep`) and `step-rotated` / `step-translated` tell the dialog
when the mouse lets go. The node's
renderer page (`joi-node/src/main/renderer`) wraps the same file. An animation can force her face while it plays (`AnimationPack.eyes` and
`expression`, in the `.joia` as `eyes` and `expression`, set in `AnimationPackDialog`): see *Her face* in [Writing a node](nodes.md).

A model's textures can be shrunk before they are drawn: `max-texture-size` (the longer side, in pixels) draws each larger image into a canvas of that
size (`shrinkTextures`; an image several textures share is shrunk once), so the GPU gets the small one. The renderer page sets 1024 in its native
mode, the iOS and Android apps: a model with twenty textures of 2048 pixels takes about 435 MB of GPU memory, more than a phone's web view can
always have (it then draws her black, without her parts), and about 110 MB at 1024. `texturesOf` finds every texture of a model, also those an
MToon material keeps only in its uniforms, and `disposeObject` frees them when the model is taken away.
