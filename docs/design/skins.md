# Skinning Deep Charter

The art direction iterates, so a look should change by swapping a file and pressing F3+T, with no Java change. This page says where each kind of asset lives and how to try a skin. The theme format is [ADR 0032](../adr/0032-the-ui-theme-is-resource-pack-data-merged-key-by-key.md); the current inventory of looks is [current-state.md](current-state.md).

## Where each kind of asset lives

Paths are under `src/main/resources/` in the repo and under `assets/deepcharter/` (or `data/deepcharter/`) in a resource pack.

| Kind | Path | Reload |
|---|---|---|
| UI theme: colours, sizes, spacing and visual timings of the CRT terminals, handbook paper, scanner, pod readout, altimeter, account line, block readout above the hotbar (its `bottomOffset` replaces the old `offsetY`, which is ignored now), the navigator's sonar scope, the suit gauge, the Continuity Event's laughing skull, transmissions, breach fade and parts catalogue | `assets/deepcharter/theme/<area>.json` (the scanner's cells are the active pack's block textures, scaled down; `scanner.json` holds the shade, lift, frame and tint laid over them, the flat colours of a block with no usable texture, and the bright ore marks that stand in for ore textures in cells under `oreMarkBelowPixels` screen pixels, the depth ruler's spacing, sizes and colours, and `rockGrainLevels`, how far the quadrants of a rock cell are lightened and darkened by its block's place), areas `crt`, `handbook`, `scanner`, `hud`, `transmission`, `breach`, `pod`, `panel`, `cockpit`, `tow`, `beam`, `readout`, `catalogue` (the two consoles beside the inventory: their sizes and places, and the metal of its casing, knobs and switches; the spec sheet's console, its size and the gaps of its text; the glass is lit in the `crt` and `panel` colours and is the `panel/` glass sprite), `sonar`, `suit` (the suit gauge's bar, cells, margins and colours), `marker` (a marker toward a place in view: its icon, its colours and how far ones fade), `wreck_marker` (the colour of the one to the player's own wreck), `waypoint` (the colour of each mark a player can give a waypoint, the column over a place, and how near one is named), `continuity` (the death sequence: its cut, the skip's beat, the skull's grid of letters and their density, the margin of its holes, its bloom, tears, band and colours, the buttons, and how long a crewmate's dying body stands solid before it fades; the laugh itself is `sounds/continuity/laugh.ogg`, and a pack that replaces it replaces `continuity/laugh_envelope.json` with it: a laugh of more than 0 and at most 20 s, at 1 to 1000 values a second, each value a number; an envelope outside that is read as a steady 3.68 s laugh, and RETURN TO WORK comes no later than 40 s from the screen's opening at the death, whatever a pack says) | F3+T |
| The parts catalogue's favourite star (#1266): white, filled for a favourite and an outline for any other item, drawn a terminal line high and tinted in the `crt` and `panel` colours | `assets/deepcharter/textures/gui/sprites/catalogue/star.png` and `star_hollow.png` | F3+T |
| The terminal panel (#246, on in the mod: Hatch; a pack restyles it or sets `"enabled": 0`): the frame round the CRT, the glass over it, the buttons, the nameplate and the dressing, as nine-slice and fixed-size sprites placed by `theme/panel.json`; the terminal font, Unscii | `assets/deepcharter/textures/gui/sprites/panel/<slot>.png` (slots `frame`, `glass`, `button`, `button_hover`, `button_off`, `pip`, `pip_hot`, `pip_off`, `nameplate`, `dress_a` to `dress_d`; the nine-slice ones with a `.png.mcmeta`), `theme/panel.json` (`glassRadius` is the corner radius of the frame's porthole, 0 to 64: the glass sprite is cut to it and the scanlines stop at it, so a pack that redraws the frame's corner sets it to match and gives `glass` a nine-slice border of at least that, with the corner cell holding the arc), `font/terminal.json` (the mod's points at `unscii-8.ttf`; a pack's own `font/terminal.json` adds providers, which the game tries before the mod's). The sprites and `panel.json` are written by `tools/terminal_concepts.py` ([ADR 0042](../adr/0042-the-terminal-panel-is-a-theme-area-with-fixed-sprite-slots.md), [terminal-concepts.md](terminal-concepts.md)) | F3+T |
| The cockpit HUD of a seated pilot, the Ribbon (#247, [cockpit-concepts-2.md](cockpit-concepts-2.md); `enabled` 1 in the mod, 0 gives the plain HUD back), and the front camera's feed over the view (`cameraInstalled` 0 in the mod): a band along the top edge with the faces of the fuel, hull, cargo, depth and heat gauges and the warning lamps, a bezel for the scanner and a plate for the text readout. While it is drawn and the player sits in a pod, the vanilla hearts, food, armour, air and experience are not; the hotbar, the held item name and the action bar stay (#1457), and the plate stops short of the hotbar. The charter's account line is not on the plate: it stays at the left edge, `accountChatGap` under chat's lowest line (#1919; `accountY` down on a GUI too narrow for it there), where it is on foot, and shows the balance alone where the whole line would run into the cockpit (#1642). | `assets/deepcharter/textures/gui/sprites/cockpit/ribbon/<slot>.png` (the fixed-size `part_a` and `cap`, and `plate`, cut in nine with a `.png.mcmeta`), `theme/cockpit.json` (`enabled`, `minGuiWidth` and `minGuiHeight`, the colours of the bars, the camera's feed, then the `ribbon…` decals, gauges, lamps, scanner window and readout, and `digitsW`, `digitsH`, `digitsGap` and `digitsNarrowW`, the glyph sizes of the altimeter's pixel digits in `textures/gui/cockpit/digits.png`, a white sheet of the wide glyphs `0123456789-ft` then the narrow `,.`, tinted by `hud.json`'s `altimeterColor`). The sprites, the digit sheet and `cockpit.json` are written by `tools/cockpit_ribbon.py` | F3+T |
| Block look, with its layers (glow, animation, active state, connected casing; see [Textures](#textures)) | `blockstates/<id>.json`, `models/block/<id>.json`, `textures/block/*.png` and `*.png.mcmeta` | F3+T |
| Item look | `items/<id>.json` (item definition), `models/item/<id>.json`, `textures/item/*.png` | F3+T |
| Block and item texture art: palette and recipes | `tools/textures/palette.json` and `tools/textures/recipes/*.json` in the repo; a skin's own palette file (see [Textures](#textures)) | rebuild, then F3+T |
| Pod look, per chassis (`mole`, `prospector`): the GeckoLib model, its textures and glowmasks, the wreck variant, and the **drill tier map** that picks the cutter ([ADR 0040](../adr/0040-a-pod-look-is-a-file-per-chassis-and-the-drill-tier-picks-the-cutter.md)) | `pod/<chassis>.json` (the look file: a pack replaces it whole), `geckolib/models/pod/<chassis>.geo.json` (Bedrock geometry, box UV, bones named as in `BoneRole`, the cutters as bone sets `drill_head_<cutter>`), `textures/entity/pod/<chassis>.png` and `<chassis>_glowmask.png` and the same with `_wreck`, the paint mask `<chassis>_paint.png`, and the **hot mask** `<chassis>_hot.png` (#634): ember colours on the hull's metal and paint, drawn at full bright over the pod while lava burns its hull, as a render layer and no light (ADR 0024). A pack replaces it to change how hot metal looks. It is optional: a look whose intact texture has no `_hot` file loads and shows no hot look, and one that is there must fit the model; the model and textures are written by `tools/pod_concepts.py` | F3+T |
| Tow line (#508, [ADR 0049](../adr/0049-the-tow-line-is-a-chain-the-client-draws-from-the-attachment.md)): chain links along a hanging curve. The texture is two cells side by side, a link face on and the same link edge on; `theme/tow.json` sets the link length, width, overlap, tint and the least block light (`tow` area). The test pack `tow_cable_braid` is a braided steel cable | `textures/item/tow_chain.png` (written by `tools/textures`, recipe `item/tow_chain`), `theme/tow.json` | F3+T |
| Lampless figure (#250, the Reacher; [ADR 0044](../adr/0044-the-lampless-figure-is-a-geckolib-model-and-the-reacher.md), [figure-concepts.md](figure-concepts.md)): a GeckoLib model, a texture and an animation file with an `animation.figure.idle`, an `animation.figure.walk` and an `animation.figure.cling` (pressed to a pod's hull), all looping; the bone names are the contract (the animations name them), and the lamp bracket on the hat stays empty; the model and texture are written by `tools/lampless_figure.py` | `geckolib/models/creature/lampless_figure.geo.json`, `textures/entity/lampless_figure.png`, `geckolib/animations/creature/lampless_figure.animation.json` | F3+T |
| The lamp in the Retained's helmet (#449, #506, [ADR 0046](../adr/0046-the-retained-are-a-monster-that-never-attacks-and-the-lamp-carrier-has-its-own-files.md)): the lens in the hard hat's bracket is one bone, `lantern`, of the figure's own model; it is dark in the texture and lit in the glowmask, a dim amber drawn at full bright for a figure whose lamp is lit. A pack replaces the glowmask to change the light, and the model to change where it sits. Written by the same `tools/lampless_figure.py` | `textures/entity/lampless_figure_glowmask.png` (with the model and texture above) | F3+T |
| Tally (#917, [CREATURES.md](../CREATURES.md#tallies)): a GeckoLib model, a texture, a glowmask and an animation file with an `animation.tally.idle`, an `animation.tally.fly` and an `animation.tally.clamp` (gripping a hatch or a pack), all looping; the bone names are the contract (the animations name them); the amber eye is the `lens` bone, dark in the texture and lit in the glowmask, a dim amber drawn at full bright, and red in the glowmask of a Tally that watches a pod for the Recovery units. Written by `tools/tally.py` | `geckolib/models/creature/tally.geo.json`, `textures/entity/tally.png`, `textures/entity/tally_glowmask.png`, `textures/entity/tally_watching_glowmask.png`, `geckolib/animations/creature/tally.animation.json` | F3+T |
| Limpet (#921, [CREATURES.md](../CREATURES.md#limpets)): a GeckoLib model, a texture, a glowmask and an animation file with `animation.limpet.shut`, `.stir`, `.swim` and `.seal`, all looping; the bones the shipped animations name are the contract; its foot is at y 0 and its crown points up, and the code turns it to the rock, plate or suit it sits on. Written by `tools/limpet.py` | `geckolib/models/creature/limpet.geo.json`, `textures/entity/limpet.png`, `textures/entity/limpet_glowmask.png`, `geckolib/animations/creature/limpet.animation.json` | F3+T |
| Listener (#928, [CREATURES.md](../CREATURES.md#listeners)): a GeckoLib model, a texture, a glowmask and an animation file; the animations and bones that the shipped files name are the contract; its feet are at y 0. Written by `tools/listener.py` | `geckolib/models/creature/listener.geo.json`, `textures/entity/listener.png`, `textures/entity/listener_glowmask.png`, `geckolib/animations/creature/listener.animation.json` | F3+T |
| Recovery unit (#930, [CREATURES.md](../CREATURES.md#recovery-units)): a GeckoLib model, a texture, a glowmask of its lamps, a second one with them red for a unit that holds something, and an animation file with `animation.recovery_unit.stand`, `.walk`, `.grip`, `.drink`, `.shackle`, `.stow` and `.carry`, all looping; the bones that the shipped animations name are the contract, and `mouth`, `neck`, `reach`, each `shin_*` and each `foot_*`, which the code moves; its feet are at y 0. Written by `tools/recovery_unit.py` | `geckolib/models/creature/recovery_unit.geo.json`, `textures/entity/recovery_unit.png`, `textures/entity/recovery_unit_glowmask.png`, `textures/entity/recovery_unit_alert_glowmask.png`, `geckolib/animations/creature/recovery_unit.animation.json` | F3+T |
| Warden of Checkpoint (#930, [CREATURES.md](../CREATURES.md#checkpoint-wardens)): a GeckoLib model, a texture, a glowmask of its lamps, a second one with them red for a warden that refuses, and an animation file with `animation.warden.rest`, `.refuse` and `.wave`, all looping; the bones that the shipped animations name are the contract, and the code bows the bone `head`; its foot is at y 0. Written by `tools/warden.py` | `geckolib/models/creature/warden.geo.json`, `textures/entity/warden.png`, `textures/entity/warden_glowmask.png`, `textures/entity/warden_alert_glowmask.png`, `geckolib/animations/creature/warden.animation.json` | F3+T |
| The Great Listener (#929, [CREATURES.md](../CREATURES.md#the-great-listener)): a GeckoLib model, a texture and two glowmasks, one for its nerve, which goes out while it sleeps or is held, and one for its nodes. It has no animation file: the code moves its bones, so their names, pivots and lengths are the contract; y 0 is 16 blocks over the lair's floor. Written by `tools/great_listener_body.py` | `geckolib/models/creature/great_listener.geo.json`, `textures/entity/great_listener.png`, `textures/entity/great_listener_glowmask.png`, `textures/entity/great_listener_nodes_glowmask.png` | F3+T |
| Where the Great Listener strikes (#929): the ring on the edge of what the strike hits, the one that closes on the middle, and the flash as it falls. `edgeColor`, `edgeWidth`, `closingColor`, `closingWidth`, `flashColor`, `flashTicks`; widths in blocks. How wide the ring is and when it closes are the fight's | `theme/great_listener.json` (`great_listener` area) | F3+T |
| The operator's manipulator arm (#921): a texture laid along each bar of the arm, 16 pixels to a block of its length. Written by `tools/hull_arm.py` | `textures/entity/pod/hull_arm.png` | F3+T |
| Glow accents (#248, [ADR 0058](../adr/0058-glow-is-baked-translucent-planes-and-beams-are-client-drawn-cones-that-add-no-light.md)): a soft translucent halo round the small things that glow, in the three light colours (`warm` for true lamps, `sodium` for Company light, `cold` for the deep's own; every Company lamp fixture is sodium. Terminal screens keep their own green CRT glow and have no halo). Each is a flat plane or two in the emitter's block model with `light_emission` 15, textured `#halo`, so a pack changes a colour by swapping the texture, and the shape by editing the model. Ores do not glow | `textures/block/glow/halo_warm.png`, `halo_sodium.png`, `halo_cold.png`, and the `halo` texture variable and `#halo` planes of `models/block/{company_lamp_active,colony/wall_lamp,colony/floodlight,colony/gauge_panel}.json`; the textures come from `tools/textures/recipes/glow.json` (a `translucent` kind and a `halo` op), the colony models from `tools/colony/kit.py` | F3+T |
| Fake light beams (#248): the headlamp cone of a pod that holds a light block, and the colony floodlights' cones. Translucent and emissive, fading from the lamp to nothing, shortened by a raycast against blocks, and adding no light. `theme/beam.json` sets, for `headlamp` and `floodlight` each, the colour, length, radii, alpha, core, pitch and start of the beam, and the cone's `sides` and `drawDistance`. A pod's reach is its lights part's light level out of 15 of `headlampLength` | `textures/effect/beam.png` (multiplied by the colour; v runs along the beam, u round it), `theme/beam.json` (`beam` area) | F3+T |
| Text | `lang/en_us.json` (generated from `src/lang/en_us/<feature>.json`; never edit it) | F3+T |
| Sounds: the pod, drill, terminal and UI sounds, the Lamp Hymn and the drone beds (#249, [ADR 0057](../adr/0057-every-shipped-sound-is-built-from-a-committed-recipe-and-a-layers-drone-lives-in-its-biome-data.md)). Each shipped OGG is made by a recipe in `tools/sounds/recipes.py`; a pack replaces the file, or points the slot at others in `sounds.json` | `sounds.json` and `sounds/*.ogg` | F3+T |
| Which drone a place plays, and how often its creaks, groans and knocks come: `ambient_sounds` (`loop`, `additions` with a `tick_chance`) in each biome, and an empty `background_music` on the surface | `data/deepcharter/worldgen/biome/*.json` | world reopen, not F3+T |
| Overworld sky (sky, fog and horizon colours, stars, sun and moon angle, clouds off, dust in the air): a timeline on its own clock that swings between dusk and night over 288000 ticks (4 hours) | `data/deepcharter/timeline/sky.json` (tracks of `minecraft:visual/*` attributes, one keyframe at dusk and one at night), `data/deepcharter/world_clock/sky.json`, `data/minecraft/tags/timeline/in_overworld.json` | world reopen, not F3+T. The game rule `advance_time` false stops every world clock, so the sky stands still too |
| Sun: a round disc with a narrow glow baked in (the horizon glow, `sunrise_sunset_color`, is off). The mod's file replaces vanilla's sun in every dimension, and a user's pack with the same path still overrides it | `assets/minecraft/textures/environment/celestial/sun.png` | F3+T |
| Dust in the air: the particle the sky names in its `ambient_particles` track | `particles/dust_mote.json` and `textures/particle/dust_mote.png` | F3+T |
| The motes at the edge of a Drifter's gas | `particles/spore_mote.json` and `textures/particle/spore_mote.png` | F3+T |
| The breath of a spore sac: when it puffs is `particle_effects` in its animation file | `particles/spore_puff.json` and `textures/particle/spore_puff.png` | F3+T |
| Dimension look (sky, fog, ambient light of a layer), biomes | `data/deepcharter/dimension_type/`, `data/deepcharter/worldgen/biome/` | world reopen, not F3+T |
| Surface terrain: shape, craters, mesas, outcrops, biomes | `data/minecraft/dimension/overworld.json`, `data/deepcharter/worldgen/{density_function/surface,noise,noise_settings/surface,material_rule/surface,biome}` | new chunks (a world reopen); old chunks keep their blocks |
| Surface blocks (regolith, packed regolith, ochre regolith, regolith rock, basalt outcrop) | `blockstates/<id>.json` (2 to 4 weighted variants), `models/block/<id>_<n>.json`, `textures/block/<id>_<n>.png` | F3+T |
| The salvage crate and the fungal stalk (#245, [salvage-concepts.md](salvage-concepts.md)): the shape of each is the model's `elements` (the crate is drawn facing north and turned by its blockstate's `facing`, the stalk along `axis`), so a pack gives either a new silhouette with no Java. The mod ships crate A (freight) and stalk B (shelf); the test pack `salvage_crate_b` is an alternative look for the crate (a low sled under a tarp, kept by the pick of #505), a blockstate, a model and an item definition (and the textures only it uses, if it has any) | `blockstates/{salvage_crate,fungal_stalk}.json`, `models/block/<look>.json`, `items/{salvage_crate,fungal_stalk}.json`, `textures/block/*.png` | F3+T |
| What a crate holds, how far crates reach, what grows where: the crate's loot table, the radii of the yard (two numbers), the yard biome, and the features that place crates and stalks | `data/deepcharter/loot_table/blocks/salvage_crate.json`, `worldgen/density_function/surface/yard.json`, `worldgen/biome/salvage_yard.json`, `worldgen/{feature,placed_feature}/{salvage_crate,salvage_litter,fungal_stalk_column,fungal_stalk_cave,fungal_stalks,fungal_stalks_cave}.json` | new chunks (a world reopen); chunks already made keep what they hold |
| Layer terrain and structures | `data/deepcharter/worldgen/` today; the layer structures are Java | world reopen |
| The colony: which building stands where, and where each anchor is | `data/deepcharter/colony/layout.json` (written by `tools/colony/build.py` from `tools/colony/town.py`) | a new world: the colony is built once |
| The colony's buildings, the square with the Host, the paving and the signs on them | `data/deepcharter/structure/colony/*.nbt` (same generator) | a new world; the kit blocks they use are `blockstates/`, `models/block/colony/` and `textures/block/colony/` and reload with F3+T |
| Handbook text and chapters (a directive may list `needs`, items and counts shown on its step card) | `data/deepcharter/deepcharter/handbook_chapter/` and `lang` | world reopen |

`ThemeTest` and `AssetCompletenessTest` guard the first rows: the theme parses, and every registered block, item and entity has the asset files above, with a blockstate variant for each block state and a `.png.mcmeta` for each animated texture. `tools/tests/test_texgen.py` fails when a committed texture differs from what its recipe makes.

### Textures

Every PNG under `textures/block/` and `textures/item/` is generated ([ADR 0037](../adr/0037-texture-layers-are-generated-data-and-casings-connect-through-one-model-type.md)). `tools/textures/texgen.py` draws each one from a palette and a recipe, using the Python standard library only. Do not edit the PNGs: edit a recipe or the palette, then rebuild.

```sh
tools/py tools/textures/texgen.py          # rebuild the mod's textures
tools/py tools/textures/texgen.py --check  # what the tool test runs; writes nothing
```

The reference sheet, [texture-reference.png](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/texture-reference.png?raw=true), shows the palette and every texture at light levels 15, 7, 3 and 0, with glow layers at full light. It is the style guide for new art, generated or curated. It is generated and never committed (a tracked copy conflicted between parallel PRs): `tools/texture-sheet.sh` publishes it to `pr-media/readme/`, and `texgen.py --sheet FILE` writes one anywhere.

**A skin's own palette.** A palette file has the default's form, and names only the colours and ramps it changes. A ramp is a list from dark to light, and a recipe names its shades `steel.0` to `steel.6`:

```json
{ "description": "Cold dusk: blue-grey Company steel", "colours": { "steel": ["#101418", "#1a2128", "#26303a", "#34404c", "#465462", "#5e6e7e", "#8a9aaa"] } }
```

Build the skin's whole texture set into its pack. A `--recipes` directory is optional, for a skin that redraws a texture and does not only recolour it. Its recipes and templates replace the default ones by name:

```sh
tools/py tools/textures/texgen.py --palette skins/<option>/palette.json [--recipes skins/<option>/recipes] \
    --out skins/<option>/pack/assets/deepcharter/textures --sheet skins/<option>/texture-reference.png
```

The `rock` ramp is the stone the ores sit in. It matches the layer rock (vanilla stone until #241), so a skin that changes the rock changes `rock` with it.

**A new block or item texture.** Give it a recipe in `tools/textures/recipes/blocks.json` (for `block/<name>`) or `items.json` (for `item/<name>`), then rebuild. A PNG under `textures/block/` or `textures/item/` with no recipe fails the build and `--check`, and the message names it. A recipe is a list of layer operations, or a template with arguments: copy one that is close.

**Art drawn or curated by hand** (the art direction allows curated AI-assisted art, section 5) goes through the generator too. Commit the PNG under `tools/textures/sources/` (for a skin, `sources/` beside its `--recipes` directory), 16 pixels wide and one or more 16 x 16 frames tall. Its recipe draws it with the `source` op, and can add layers over it:

```json
"block/regolith_mesa": {"kind": "opaque", "layers": [{"op": "source", "file": "block/regolith_mesa.png"}]}
```

`--check` then compares the committed texture with the source, as for any recipe. An animated recipe takes a source with one frame or with as many frames as the recipe. The kind still applies, so a half-transparent pixel in a source fails the build.

**32x.** A recipe with `"size": 32` draws a 32 x 32 texture (and a source 32 pixels wide). Its ops work in its own pixels; `pixels` with `"scale": 2` draws 16x art at twice the size into it. Models need no change: their UVs are in 16ths of a block at any texture size. An `include` does not scale: the recipe it draws must have the same size, or the build fails and names both sizes. The reference sheet draws every texture in a cell of the same size, so a 32x texture shows its own pixels beside a 16x one.

**Ore clumps.** The `cluster` op draws mineral clumps lit from the top left, each in a shadow on the rock below and right of it, with veins that run out into the rock. Its `radius`, `vein` and `margin` are in the recipe's own pixels, and nothing scales them (or the `lumps` count) for 32x: a 32x recipe gives about twice the 16x radius (see `tools/textures/variants/c/recipes/ores.json`). Draw an ore's background with the same recipe as the rock it sits in, so the block edge does not show. A `socket` (rings of `[colour, share]` out from each clump) sinks a clump in a soft dark hollow. The `seams` op draws threads that run level across the tile, as a rock's grain does, swell into nuggets, and run off both edges one pixel thick. The `tint` op pulls every opaque pixel toward a colour.

**Variant packs.** `tools/textures/variants.json` names test packs, each a list of palette files and of recipe directories over the default ones. `texgen.py --variant <name>` writes only the textures those directories define into the pack, and `--check` checks it; `tools/tests/test_texture_packs.py` checks that each pack's blockstates, models and textures are complete. The texture density test ([texture-density.md](texture-density.md)) is the first use.

**Overlay ores.** An ore draws its host rock's own texture, named by reference (the mod's `packed_shale` or `green_shale`, by its `host` state, ADR 0055), with a cutout overlay over it, so the ore's edge is the host's and no vanilla texture is copied or replaced. The mod's ores are built this way: `tools/textures/overlays.json` names the property, the rocks and the blocks, the recipes `block/<ore>_overlay_<n>` in `recipes/ores.json` are the overlays, and a plain `texgen.py` run writes each ore's blockstate and models from them ([ores.md](ores.md)). A variant with `overlays` does the same for a test pack. `--check` fails on a changed model, and on any block or item texture, model or blockstate under the mod's `assets/minecraft/`. A skin build (`--out`, `--palette`, `--recipes`) writes textures only, and inherits the models by name.

**Layers.** Each is data in the model and blockstate files, so a pack can restyle or replace it:

| Layer | How | Example |
|---|---|---|
| Base | the model's face texture | `block/fuel_pump_front` |
| Glow | a second element over the face with `"light_emission": 15` and `"shade": false`, textured with a cutout PNG that holds only the lit pixels | `block/fuel_pump_front_glow` on `models/block/terminal.json` |
| Animation | a vertical strip of 16 x 16 frames, and `<texture>.png.mcmeta` with `{"animation": {"frametime": 4}}` | the CRT scan line of `block/fuel_pump_front_glow` |
| Active state | the block's `active` property; the blockstate file maps each value to a model | `blockstates/fuel_pump.json`: `active=true,facing=north` uses `block/fuel_pump_active`. A terminal is active when online, the Company lamp when lit |
| Connected casing | a blockstate variant `{"fabric:type": "deepcharter:connected", "tiles": {"alone": ..., "horizontal": ..., "vertical": ..., "corner": ..., "centre": ...}}`. Each face is drawn in quarters, from the tiles that match its neighbours, so a wall shows one border round the outside | `blockstates/conduit.json` |
| Columns on open faces | a blockstate variant `{"fabric:type": "deepcharter:column_faces", "plain": ..., "columns": ..., "body": ..., "groove": 7.0}` ([ADR 0259](../adr/0259-layer-3s-rock-draws-its-columns-on-its-open-faces-and-no-block-changes.md)). `plain` and `columns` are each a variant or a weighted list, `body` the texture behind the columns, and `groove` how many pixels behind an open face it stands (0 to 7) | `blockstates/basalt_core.json`, `blockstates/columnar_basalt.json` |
| Look by zone (layers 5 and 6) | a blockstate variant `{"fabric:type": "deepcharter:zone_look", "home": ..., "geode_fields": ..., "switchboard": ...}` (layer 6: `"cinder_crust"` and `"checkpoint"`), each a variant or a weighted list; a zone left out takes `home`, which also draws the block outside the layer. An ore, a find or scrap in the rock swaps the textures `block/hornfels_<n>` and `block/hornfels_end_<n>` for `block/hornfels_<zone>_<n>` and `block/hornfels_<zone>_end_<n>` by itself, and scoria's the same way, so a pack restyles a zone's rock once | `blockstates/hornfels.json`, `blockstates/scoria.json`, `blockstates/crystal_cluster.json` |

### Pod models

A pod model is a Bedrock `.geo.json` that GeckoLib draws, box UV only, at true size in pixels (y up, the floor at 0, the front toward -z). Blockbench exports it, and `tools/pod_concepts.py` writes the shipped ones. Name a bone one of the words of `BoneRole` (`drill_mount`, `drill_head`, `drill_ring`, `rotor`, `blade`, `fan`, `thruster`, `flame`, `wheel`, `links`, `leg`, `thigh` move; `body`, `canopy`, `lamps`, `winch` and the other still words ride along), alone or with a suffix: the game poses a bone by its word, so a re-export that keeps the names keeps the motion. There is no animation file.

A **look file**, `pod/<chassis>.json`, picks the model and the textures (a glowmask is the texture's name with `_glowmask`, drawn at full bright while the pod has power) and holds the tier map. The drill tier picks the cutter: a model holds a bone set for each cutter (`drill_head_tricone`, `drill_ring_tricone`, `drill_head_stacked` and so on) and the map says from which tier each shows.

```json
{
  "model": "deepcharter:pod/mole",
  "texture": "deepcharter:textures/entity/pod/mole.png",
  "glow": "lit",
  "paint": "deepcharter:textures/entity/pod/mole_paint.png",
  "cutters": {"0": "tricone", "1": "stacked", "2": "fluted", "3": "cluster"},
  "wreck": {"texture": "deepcharter:textures/entity/pod/mole_wreck.png", "glow": "never", "hide": ["rotor"]}
}
```

Re-map the cutters by replacing that file in a pack, with the same keys and other cutter names the model holds: F3+T applies it, and no build is needed. A tier shows the cutter of the highest key at or below it, and the map needs a key `0`, the stock drill. The tiers are the game's: the terminal shows the stock drill as `DRILL T0`. A look file that is broken (not JSON, an unknown key, a cutter or bone its model does not hold, a missing texture) does not stop the game: the game logs one error that names the pack, the file and the place, and draws the mod's own look for that chassis until the pack is fixed. `PodLookTest` and `PodGeoModelTest` check the shipped files, and `PodGeckoLibClientTest` checks that an install swaps the cutter in the game.

**Paint per pod.** Each pod wears its own paint ([ADR 0130](../adr/0130-each-pod-wears-its-own-paint-picked-at-the-hangar-console.md)): one of the server's `HullPaint`s, a stock one from its serial until a pilot picks one at the hangar console. The colours are a palette, `theme/pod.json`, one key per paint id (`sand`, `rust`, `cobalt`, `moss`, `ochre`, `plum`), each `"#RRGGBB"`, and `swatchBorderColor`, the thin frame round a paint's swatch on a screen; a pack restyles them on F3+T like any theme area (`PodPaintLook`); a pack recolours the paints and cannot add one. A pod of no charter keeps the stock paint, and a wreck is never painted (it has its own weathered texture). The look file's `paint` is the **paint mask**, `<chassis>_paint.png`, which `tools/pod_concepts.py` writes: a grey texel for each texel of the hull's paint, 128 for the base paint and brighter or darker for the shading, seams and rivets, and transparent everywhere else. The game multiplies the paint's colour by that grey and keeps every other texel as it was, once for each texture and colour (`PodPaint`). A look without a `paint` key is not painted. A pack that redraws the hull's texture redraws the mask too.

The lampless figure is a GeckoLib model like the pods, with a texture and an animation file ([ADR 0044](../adr/0044-the-lampless-figure-is-a-geckolib-model-and-the-reacher.md)). `SkinAssetsTest` checks that every pod look has its files, the figure has its four, and every particle that is drawn has its own. `spore_gas` draws nothing (it strews `spore_mote`s), so it must have no file, as with the game's own emitters.

### The surface

The surface is generated from data ([ADR 0036](../adr/0036-the-surface-is-generated-from-data-by-a-replaced-overworld-dimension.md)). Every number below is a JSON value in `data/deepcharter/worldgen/`.

| To change | Edit |
|---|---|
| Where the land sits, how steep it is | `density_function/surface/density.json` (base level 64, slope 1/16) and `relief.json` |
| Plains roughness | `rolling.json` (amplitude 2.6 blocks), `noise/surface_rolling.json` (feature size) |
| Mesas: how many, how tall, how wide a terrace | `mesas.json` (a terrace is 4 blocks, up to 5; the threshold is 0.077), `noise/surface_mesa.json` |
| Craters: spacing, size, depth, how many cells hold one | `cell_x.json` and `cell_z.json` (spacing, 96), `crater_radius.json`, `crater_present.json`, `craters.json` (depth 0.34 and rim 0.2 of the radius) |
| Basalt outcrops | `outcrops.json`, `noise/surface_basalt.json`, and `material_rule/surface.json` (the same noise picks the block) |
| The colony plateau and the great pit | `origin_distance.json`, `ramp.json`, `pit*.json`; the coordinates are in [ADR 0036](../adr/0036-the-surface-is-generated-from-data-by-a-replaced-overworld-dimension.md) |
| Which block goes where | `material_rule/surface.json` |
| How far from the colony the salvage crates lie (the yard, a ring from 100 to 160 blocks, clear of the pad and its margin; exact to a biome cell of 4) | `density_function/surface/yard.json` (`min_inclusive` and `max_exclusive`; the router's `temperature` reads it) |
| A biome's life and attributes | `worldgen/biome/{regolith_plains,mesa_country,basalt_field,salvage_yard}.json` |
| The look of a block | the blockstate lists weighted `model` entries; add a texture, a model and a line to the blockstate |

The mesa and basalt noises appear twice, in a density function (the shape) and in the material rule (the block): keep the thresholds in step.

### What a theme file looks like

One flat JSON object. A colour is a string, `"#RRGGBB"` (opaque) or `"#AARRGGBB"` (with alpha). Anything else is a number: a length in GUI pixels, a count of client ticks (20 are one second), a fraction of the screen, or an alpha from 0 to 255.

```json
{
  "phosphorColor": "#FFB000",
  "padding": 6,
  "lettersPerSecond": 40
}
```

The key names are the component names of the matching record: `CrtTuning` for `crt.json`, `HandbookScreenTuning`, and `ScannerLook`, `HudLook`, `TransmissionLook`, `BreachLook`, `PodPaintLook`, `PanelLook`, `CockpitLook`, `SonarLook`, `SuitLook` and `ContinuityLook` in `client/theme/`. Each record's Javadoc says what a key does. The mod's own file at the bottom lists every key and is the reference.

An open screen follows the reload at once. A typewriter's speed is read when it starts, so it applies to the next text.

Limits keep a skin from breaking play: the breach fade and shake are at most 100 ticks, a transmission stays up at most 1200 ticks, `centerY` and `accountY` are from 0 to 1, and the transmission panel must be wider than twice the CRT padding. A value out of range fails the reload and names the pack.

A pack's file is merged over the mod's key by key, so name only what changes. A bad colour, or a number out of range, fails the reload and the log names the pack, area and key. A key nothing reads is a warning in the log, usually a typo.

What stays in Java, on purpose: the position and size of the widgets on each terminal screen (they match hit areas and the server's menu), the scanner's reach, and any timing that gates play.

## Try a skin

1. Make a resource pack folder, for example `amber/`, with a `pack.mcmeta`:

   ```json
   { "pack": { "description": "Amber CRT", "min_format": 97, "max_format": 97 } }
   ```

2. Add `amber/assets/deepcharter/theme/crt.json` with the keys to change, for example `{ "phosphorColor": "#FFB000", "glowColor": "#30FFB000", "dimColor": "#7A5200" }`.
3. Put the folder in the game's `resourcepacks/` directory (for the dev client, `run/resourcepacks/`). Select it in Options, Resource Packs. To skin a block, item or sprite, put the replacement file at the same path as the mod's.
4. Edit a file, press F3+T in game, and the change shows. No restart, no build.

The test pack at `src/gametest/resources/resourcepacks/amber_crt/` is exactly this, and `UiThemeClientTest` turns it on and checks the screen.

## Skinned later

Not part of the UI theme; each lands its look as data from the start.

- **#239:** the layer-structure palette. The sky, fog and sun landed in the table above.
- **#244** landed the colony layout and its structure files (the table above). The palette is not data yet: a building's blocks are in its structure file.
- **#249** landed sound: the table above, and `docs/design/art-direction.md` section 9.
- **#248:** pod lights stay as they are until the lighting work.
