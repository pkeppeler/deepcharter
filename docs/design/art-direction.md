# Art direction

The decided art direction for [#225](https://github.com/pkeppeler/deepcharter/issues/225), settled with the user on 2026-10-08 (PR #234). The options, the critique and the in-game tryouts that led here are the record: [art-direction-options.md](art-direction-options.md). Tools come from [tooling-options.md](tooling-options.md) (PR #228). Stills of today's game: [current-state.md](current-state.md) (PR #227).

Every visual is a drop-in skin ([#226](https://github.com/pkeppeler/deepcharter/issues/226)): a file in a resource pack or a datapack, with a stable id. Code names slots and never geometry or colours.

## The vision

*Prosperity at dusk.* A rust-red world that is never named. (The lore's guardrail: it may look like Mars, but it is never called Mars.) Bare regolith, craters and terraced mesas under a sky held at deep night, near black with hard stars ([ADR 0120](../adr/0120-the-surface-sky-is-held-at-the-deep-night-with-the-dusks-fog-distances.md)). There is no grass, no tree, no animal and no water. The one living thing is the hardy fungus of the bootstrap (section 11).

In the middle of it sits a small Company town: roofed, signed prefabs of riveted steel under sodium lamps, with a headframe 40 to 60 blocks tall and a giant bronze Founder statue over the Conduit. The town is cheerful, gaudy and a little too clean. Under it, a black hole goes down forever.

You pilot a machine that looks like a Motherload capsule built from Atlantis-digger parts, with a big drill, a porthole and lamps. Bigger chassis grow into the Atlantis digger itself. Below ground, each layer has its own dark colour, and the only true light is the lamp you carry. Terminals are physical machines with riveted bezels and green CRT glass. A short hymn comes back slower the deeper you go.

Light tells the story. There are three kinds:

- **Warm white:** a true lamp, steady and small. A miner's lamp, a pod's headlamps, the chapel candle.
- **Sodium amber:** Company light, buzzing and everywhere in town. It looks like warmth and is not.
- **Cold:** the deep's own light, living and not ours.

Rules for all areas:

- **Quiet faith (lore guardrail):** the chapel's one candle is the only white light in town, and dread is absence (made-up bunks, a lamp lit in an empty cab), never gore.

- **Silhouettes** are big, simple and readable. Detail goes into texture and light, not into tiny geometry.
- **Materials** are worn industrial: riveted plate, brass, cast iron, rubber, caged lamps, enamel signs, rust at the rivets, dust against every wall.
- **Scale** is small people and pods in very large spaces, with a few huge landmarks.
- **Dread** comes from darkness first, then a lamp.

## 1. Sky

- **Decision (#1606, [ADR 0120](../adr/0120-the-surface-sky-is-held-at-the-deep-night-with-the-dusks-fog-distances.md)):** the sky is held at the deep night, with the dusk's fog distances (start 20, end 150), so it is dark but not foggy. The gameplay day and night clock keeps running underneath, and so does the sky clock; every track of the timeline holds one value. The first decision (2026-10-08) was a slow dusk-to-night swing over real-time hours; the friends playtest of 2026-11-27 chose the held night as creepier. Fix the square vanilla sun with a small round one, and the over-wide sun glow with a narrower, fainter one.
- **Material, palette, silhouette:** a near-black sky (`#07050a`) with hard stars and a small moon, a dark rust fog (`#160c0a`), cool sky light at a low factor (0.16), thin dust, no clouds. The sun is below the horizon. The dusk palette (butterscotch to rust to maroon, a pale-blue glow round a small low sun) is what a pack restores by giving the tracks keyframes again.
- **Tools:** vanilla 26.3 timelines and environment attributes (tooling-options "Atmosphere"); a texture swap for the sun. Optional later: Nuit for a sister planet.
- **Dust:** drifting dust is an `ambient_particles` attribute with a dust particle of our own.
- **Skin and data:** `data/deepcharter/timeline/*.json` plus the `in_overworld` tag; `assets/minecraft/textures/environment/celestial/sun.png`. Sky data is server data and needs a world reopen. Tryout sources: `docs/design/tryouts/`.
- **Not chosen:** a fixed dusk (no rhythm), the near-black deep night with its own fog (8 to 72: too foggy, #1606), `has_fixed_time` (freezes gameplay time and breaks beds). Eternal night was first set aside as too hard to read; the held night keeps the dusk's fog distances for that reason.

## 2. Surface

- **Decision:** regolith plains, craters and terraced mesas, from our own generator. No living flora or fauna, no water.
- **Living things:** none, except the bootstrap's gatherable fungal stalks (section 11), the same prop as the "dry white stalks" below.
- **Limits (ADR 0029):** about one material-rule condition per block, no sea and no aquifers, and every feature is measured: the gate holds each band to at most 1.05x `origin/main`'s CPU per filled row, measured in the same session ([ADR 0124](../adr/0124-the-campaign-cost-gate-pairs-a-branch-with-main-in-one-session.md)), and a new band to 1.15x one layer's ([ADR 0086](../adr/0086-each-campaign-band-is-held-to-one-layers-cost-per-row-and-the-whole-worlds-ratio-is-only-tracked.md)).
- **Material, palette, silhouette:** iron-oxide reds and ochres, dust beige, black basalt outcrops. Low contrast, so the land stays behind everything else. Long flat horizons broken by mesas and crater rims. Dead props only (survey stakes, dry white stalks, a fallen mast), each one measured.
- **Tools:** vanilla worldgen JSON with density functions (`distance_to_point` for craters, `floor` and `round` for terraces) and weighted block-model variants (tooling-options "Surface").
- **Skin and data:** `data/minecraft/dimension/overworld.json`, `data/deepcharter/worldgen/**`, regolith blocks in `assets/deepcharter/{blockstates,models,textures}/block/`. New block ids need one registration line each.
- **Not chosen:** rifts and black badlands as the whole surface (kept as an idea for one biome later), a terraformed oasis, a recoloured vanilla terrain (it costs 1.8x per column and floods the layers).

## 3. Pods

- **Decision:** a hybrid ladder. The Mole is a Motherload-style capsule built from Atlantis-digger materials. Each larger chassis grows toward the full Atlantis digger, up to the Behemoth.
- **Material, palette, silhouette:** a rounded capsule hull, a dark window band, a toothed spiral drill, twin caged headlamps. The Prospector is longer and wider, with two seats side by side in one wide cab and a winch ([ADR 0127](../adr/0127-riders-sit-in-a-tub-on-seat-bones-and-the-prospectors-crew-sit-side-by-side.md)). Later chassis get heavier and more locomotive-like. One shared detail kit (rivets, lamp cages, drill rings, tread links) makes the ladder read as one product line. Paint is a palette swap per pod, so a crew's pods read apart: each wears its own from six (sand, rust, cobalt, moss, ochre, plum), a stock one from its serial until its pilot picks one at the hangar console ([ADR 0130](../adr/0130-each-pod-wears-its-own-paint-picked-at-the-hangar-console.md), #1601). Unlit pods have dark lenses and no beam.
- **Tools:** Blockbench for the models and GeckoLib 5.5.7 at runtime, jar-in-jar, with glowmasks. Agents edit through the vendored Blockbench MCP's headless mode. Fallback: vanilla `ModelPart` loaded from the same JSON.
- **Skin and data:** `assets/deepcharter/geckolib/{models,animations}/pod/<chassis>.*.json`, `textures/entity/pod/<chassis>/<skin>.png` plus `_glowmask.png`, Blockbench sources under `art/blockbench/`. Part tiers are bones.
- **Not chosen:** the pure Motherload capsule for every chassis, the pure Atlantis digger for the Mole (too long for the bore), a diving bell (reads as a submarine).

## 4. Colony

- **Decision:** a Company town plus a monument. The town is roofed, signed, sodium-lit prefabs in one material language. The monument is a 40 to 60 block headframe and a giant Founder statue. The statue must not read as a cross: open empty hands, a slot in the chest. Everything is built from editable structure files. [ADR 0030](../adr/0030-art-direction-decisions.md) amends ADR 0016 and keeps the pad flattening in `ColonyBuilder`.
- **Material, palette, silhouette:** corrugated steel, riveted plate, grating, pipes, caged sodium lamps, cream enamel signs with red lettering and the bull's-head logo, black-and-yellow hazard bands, bronze and brass on the monument. Two or three storeys. Abandoned: collapsed roofs and missing panels, never castle notches.
- **Tools:** structure `.nbt` pieces written by a Python script, JSON block models with free rotation, mcpfabric screenshots for preview.
- **Skin and data:** `data/deepcharter/structure/colony/*.nbt`, `colony/layout.json`, `colony/palette/*.json`; reload with `/reload` and a dev rebuild command.
- **Built (#244):** the user's round-2 pick overrides the sizes above: layout A of [colony-concepts-2.md](colony-concepts-2.md), a 30-block headframe, and the Host at 10 blocks with his plinth at 5, at the scale of a player and a pod (a bay 4 wide and 4 high, a door 2 high, a storey 4 blocks). The layout file and the structure files are as named above; a palette file and the dev rebuild command are not built. [ADR 0039](../adr/0039-the-colony-is-placed-from-a-layout-file-and-the-host-has-his-hands-as-a-later-piece.md).
- **Not chosen:** Motherload-style clay domes (too close to the original), the town without a monument (no skyline), the monument without a town (no human scale).

## 5. Textures

- **Decision:** 16x, with GTNH-style layers: overlays, emissive glow, animated active states, connected textures.
- **Material, palette, silhouette:** detail in layers, not resolution. Most detail where the eye rests (pods, terminals, landmarks); terrain stays quiet. A reference sheet of palette and style is kept in the repo.
- **Tools:** a Python generator on the standard library only, `tools/textures/texgen.py` ([ADR 0037](../adr/0037-texture-layers-are-generated-data-and-casings-connect-through-one-model-type.md)); Pillow, numpy and `uv` would each need an audit first. Also `light_emission` on model elements, an `active` blockstate property, animated `.mcmeta`, and a Fabric Renderer API block-state model for connected casings. Aseprite only if the user buys it.
- **Skin and data:** `assets/deepcharter/{textures,models,blockstates}/`, the palette and recipes in `tools/textures/`. The reference sheet is [texture-reference.png](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/texture-reference.png?raw=true) (generated, not committed: `tools/texture-sheet.sh`). How a skin brings its own palette: [skins.md](skins.md#textures).
- **AI-assisted assets (SPEC section 15):** AI image models are allowed, curated by the user, with style held by the reference sheet. The disclosure and Modrinth rules, the local-model install and the ban on reproducing XGen's assets are in SPEC section 15. Hand-directed and scripted work must stay a substantial part.
- **Not chosen:** 32x for our blocks only, 64x or HD everywhere, labPBR as a base (an optional later layer for Iris users).
- **Ores (decided 2026-10-09):** every ore is vanilla stone's own texture, by reference, with our ore art over it as a cutout layer: B1 clumps, B3 threads, B4 sockets, or a blend, ore by ore ([ores.md](ores.md), #367, [ADR 0030](../adr/0030-art-direction-decisions.md)). The look test that led there: [texture-density.md](texture-density.md) (#336), [texture-density-2.md](texture-density-2.md) (#354). Not decided here: 32x, and a richer 16x for the other blocks.

## 6. Layers 1 and 2

- **Decision:** the original game's depth-band fog colours, darkened, with near-black ambient light and lamp tint doing the rest. Grades differ by place, never one grade everywhere.
- **Material, palette, silhouette:** layer 1 fog brown going black, layer 2 a near-black green, dust in the lamp light. Own rock per layer: rust-brown packed regolith going to dark shale, then grey-green shale scarred by old workings. Company infrastructure and miners' traces as dressing. Company Rock becomes a basalt plug or stencilled Company concrete that belongs in rock, lava becomes flows and falls instead of single cubes, and the breach crust becomes a cracked, layered crust.
- **Tools:** biome attributes (`fog_color`, `ambient_light_color`, `block_light_tint`), vanilla post effects for the per-layer grade, added when a player crosses a breach.
- **Skin and data:** `data/deepcharter/worldgen/biome/*.json`, `assets/deepcharter/post_effect/*.json`, `shaders/post/*.fsh`.
- **Concept round 1 (#241):** three looks for the rock, Company Rock, lava and crust, for you to pick from: [layer-concepts.md](layer-concepts.md). The user's answer: Strata for layer 1, Fractured for layer 2, Columnar for layer 3. **Concept round 2 (#447):** the texture of each layer's rock, three options to pick from: [layer-concepts-2.md](layer-concepts-2.md).
- **Not chosen:** pure black everywhere (layers lose their identity). The anatomy palette (the lore's hidden reading) stays a texture detail at most.
- **Biome-only limits (#744):** the layer's fog, ambient colour, sky light factor, music and bed rules live in the zone biomes, so one dimension type can serve every band of the campaign world ([ADR 0059](../adr/0059-the-campaign-world-has-fixed-bands-from-y-320-to-y-minus-2032-and-old-worlds-are-not-migrated.md), with the cutover checklist). A biome cannot set `ambient_light`, `cardinal_light` or `has_skylight`. Measured by `LayerAtmosphereClientTest` (luminance 0 to 255 at 854 x 480; `campaign_sample` is the campaign type: skylight, default cardinal light, no ambient light, the sky timeline; the biome is a layer 1 zone biome). #744 read a test type without the timeline: floor 19.8 (1.05x), surface-biome shaft 102.8:

  | Scene | Today's layer | campaign_sample (#761) |
  |---|---|---|
  | Lit room wall (light block 8) | 15.0 | 15.3 (1.02x) |
  | Lit room floor | 18.8 | 21.4 (1.14x) |
  | Lit room ceiling | 24.9 | 14.0 (0.56x) |
  | Unlit wall | 9.7 | 9.9 |
  | Bottom of a 21-block shaft under open sky | not possible | 10.5 at dusk and at night; a sealed room of the same shape in the campaign type reads 9.3 (a surface biome: 29.0 at dusk, 10.2 at night) |

  Every scene is cut in layer 1's packed shale (#798; the shaft was vanilla stone until then: 21.8, and 64.2 and 24.0 for the surface biome). The first four rows read the 80 x 80 pixels in the middle of the screen and did not change. The #798 stills (`CampaignAtmosphereScenario`) build their own rooms and read within 0.5 of these rows; they show today's sealed room at 10.5.

  - **Cardinal light.** The default has down 0.5 and up 1.0; the nether value has 0.9 for both. This explains the ceiling (0.56x). It predicts 1.11x for the floor; 1.14x was measured in `campaign_sample` (1.05x in #744's test type).
  - **Ambient light** has no visible effect on blocks. It feeds `Lightmap.getBrightness` (entity brightness, the HUD vignette) and the pathfinding light value: 0.06 at light 0 in layer 1 and 0.02 in layer 2, against 0. Read on the client by `LayerAtmosphereClientTest` (#761): `Lightmap.getBrightness` at light 0, layer 1 against the campaign type (a function read, not a rendered entity).
  - **Sky light in a shaft.** The server keeps sky light 15 in an open shaft (0 in a sealed room). The biome's factor of 0 hides it from the lightmap, so the picture is right. Spawn light checks, plant growth, undead burning and daylight sensors read the raw value: not measured.
  - **A biome edge is soft.** The camera blends biomes. Sky light factor at a layer biome's edge, by blocks below the edge (negative: above it): -8: 0.94, -4: 0.70, 0: 0.32, 2: 0.20, 4: 0.07, 6: 0.03, 8: 0.002, 12 and more: 0. The surface floor stays open, so the top 8 or so blocks of layer 1 are a mix. A biome fill in a test that is shorter than the blend lets the next biome in.
  - **The sky timeline overrides the biome, unless the biome layer of [ADR 0062](../adr/0062-the-campaign-world-applies-the-biome-layer-again-after-the-timelines-and-the-weather.md) is applied after it.** Measured in #744, in the surface's own type, a layer 1 biome reads factor 0.62 and fog 20 to 150 at sky time 0 (its own: 0 and 8 to 64), and the same shaft renders at 67.9 against the sealed room's 21.8.

## 7. UI and HUD

- **Decision:** terminals become physical machine panels: bezel, rivets, CRT inset, chunky buttons, one terminal font. Piloting gets a cockpit HUD with gauges (fuel, hull, depth, heat) that hides the vanilla hotbar while seated. On foot, the vanilla HUD stays for now.
- **Material, palette, silhouette:** riveted dark metal, phosphor green CRT with typewriter text, bevelled buttons, a chrome nameplate with the bull logo. Gauges echo the original's red hull cylinder, amber fuel can and yellow altimeter, redrawn as our own.
- **Tools:** vanilla screens, nine-slice GUI sprites, one font id, a free pixel font (Unscii, VT323 or Departure Mono).
- **Skin and data:** `assets/deepcharter/font/terminal.json`, `textures/gui/sprites/**` plus `.mcmeta`, `crt/skin.json` (values from `CrtTuning`).
- **Not chosen:** a refined full-screen CRT with no machine around it, a re-skinned vanilla HUD on foot (later).

## 8. Lighting

- **Decision:** all four.
  1. Glow accents, with three light colours: warm white for true lamps, sodium amber for Company light, cold for the deep's own.
  2. Fake volumetric headlamp and floodlight beams.
  3. Dynamic lights as a recommended optional client mod (SPEC section 2).
  4. An opt-in custom shader pack (Iris, OpenGL).
- **Material, palette, silhouette:** small things glow; the world around them stays black. Ores glint only in lamp light. Beams are translucent cones that fade along their length, shortened by a raycast. The real light stays the ledgered light block (ADR 0024).
- **Tools:** model-element `light_emission`, the entity `eyes` render type, LambDynamicLights (optional), Iris on OpenGL (it crashes on Vulkan).
- **Skin and data:** `_glowmask.png` and `_glow` layers beside each texture; `block_light_tint` in biome data; beam models under `assets/deepcharter/models/`.
- **Not chosen:** a required mod of any kind. Both the dynamic lights and the shader pack stay opt-in.

## 9. Sound

- **Decision:** a drone bed per layer, plus a short "Lamp Hymn" motif at key moments. Generated with open-source tools; never the private audio.
- **Material, palette, silhouette:** the surface is wind, dust hiss and a far metallic groan. Below are low sub-bass drones, slow beating tones, creaks and rare unexplained knocks. The hymn is a lone instrument, original (no quoted hymns), slower and more distorted with depth. Pods sound like machines; terminals click and hum.
- **Tools:** numpy and scipy, ffmpeg filter graphs, Bfxr2 or jsfxr for blips. A sound heard at a place is written mono, which needs an ffmpeg with libvorbis (`tools/install-ffmpeg.sh`).
- **Skin and data:** `assets/deepcharter/sounds.json` plus OGG files, `ambient_sounds` in biome data, recipes in `tools/`.
- **Not chosen:** diegetic sound only (long silences, less range).
- **Built in [#249](https://github.com/pkeppeler/deepcharter/issues/249)** ([ADR 0057](../adr/0057-every-shipped-sound-is-built-from-a-committed-recipe-and-a-layers-drone-lives-in-its-biome-data.md)): the surface, layer 1 and layer 2 each have a drone bed in their biomes' `ambient_sounds` (the surface: wind and dust hiss, a far metallic groan; layer 1: a sub-bass drone with one pair of tones beating every ten seconds, creaks, rare knocks; layer 2: lower, a beat every twenty-four seconds, a thin ringing, heavier knocks, more of them in the deeper zones), and no vanilla music plays on the surface or in a layer. The Lamp Hymn is a seven-note reed motif of our own, played to one player on founding or joining a charter, going down a breach and coming up into the colony: slower (0.8, 1.2 and 1.75 seconds a beat) and more worn (pitch drift, tape wobble, clipping, fewer bits) with each layer. Its first three notes, on the colony reed, mark a finished handbook chapter (#1267). The pod engines and rotor, the drill, the terminal's power-on, its rising chord as a repaired machine comes online (#1267) and its hum, and the UI clicks and chirps are ours too. The two low-fuel alarms (#1597, `alarm/fuel_low` and `alarm/fuel_critical`) are harsh cockpit buzzers of our own, two saws a minor second apart, hard-driven and chopped: the low one is a single 0.3 second pulse every 1.5 seconds, the critical one a 0.3 second two-tone klaxon (a fourth apart) every half second, higher, louder and denser, played below the urgent fuel level. The low-hull alarm (#1664, `alarm/hull_critical`) is a 0.3 second whoop of our own, a square falling from 1.5 kHz to 420 Hz over a square an octave under it, rattled and hard-driven: it falls where the fuel buzzers hold a pitch, so the two never pass for each other, and it repeats from every 1.6 seconds at the low hull share to every 0.6 seconds at an empty hull, at the UI volume the fuel alarms play at, and the subtitles name both (Hull alarm, Fuel alarm). The cues that were note blocks or other sounds known from Minecraft are ours since #1700, each a thing the town would own: an ore knocks into a steel bin, a load past lifting comes down on its stop, fuel goes in by a hand pump, nanobots are a swarm of small tools, a crash is buckling plate, the sonar sends one tone and gets it back, a terminal pulls in a relay, a transmission chatters like a teleprinter, and the pad's ride is clamps, a winding motor and an air brake. A sound heard at a place in the world is mono (`recipes.MONO`), because OpenAL fades and pans mono sources only: a stereo pod engine played at full volume to every player whose client tracked the pod (#1946). The rest, heard by one player at their own ears, are stereo. The terminal's hum is a low 55 Hz cabinet hum with soft harmonics over a dark room tone, nothing loud above 1 kHz, at volume 0.3 (#1943). The surface's wind is on the Weather slider (#1942). Every OGG is made by a recipe in `tools/sounds/`, which a test checks.

## 10. The lampless figure

- **Decision:** wrong proportions. Almost a miner, but too tall and thin, with joints in the wrong places. Behaviour stays with the creatures session ([#13](https://github.com/pkeppeler/deepcharter/issues/13)).
- **Material, palette, silhouette:** matte black, an empty lamp bracket on the helmet, no face, edges slightly smeared. It stays black even in the lamp beam. Wrongness without gore.
- **Tools:** a Blockbench model (the same path as the pods).
- **Skin and data:** the model and texture under `assets/deepcharter/`; the vanilla zombie pose goes.
- **Not chosen:** a plain tall miner, a faded translucent miner.

## 11. Bootstrap

- **Decision (replaces SPEC section 4's "start like normal Minecraft"):** colony salvage plus fungal "wood". Salvage crates and wrecked prefabs supply wood, cloth and scrap. Crates are littered around the colony within a set block radius, not only at it. Hardy alien fungus stalks in craters and caves are gatherable stand-ins for trees. Fungal stalks and scattered salvage crates are surface features, measured against the 1.15× bar (ADR 0029, per band since [ADR 0086](../adr/0086-each-campaign-band-is-held-to-one-layers-cost-per-row-and-the-whole-worlds-ratio-is-only-tracked.md)).
- **Material, palette, silhouette:** crates stencilled with the Company mark; pale, hardy stalks that look like they should not grow here.
- **Tools:** loot tables, worldgen features, handbook chapter data.
- **Skin and data:** `data/deepcharter/loot_table/**`, `data/deepcharter/worldgen/**`, `data/deepcharter/handbook/**` (chapter 1 directives change).
- **Not chosen:** a terraformed pocket with imported trees (brings green back into the first frame), a supply drop with a starter crate.
- **Built in [#245](https://github.com/pkeppeler/deepcharter/issues/245)** ([salvage-concepts.md](salvage-concepts.md), [ADR 0047](../adr/0047-the-surface-has-no-ore-the-bootstraps-metal-is-salvage-and-the-yard-is-a-biome.md)): the crates lie in a ring 100 to 160 blocks from the colony, clear of its pad, the stalks grow on crater floors and in the caves of layer 1, and early metal is salvage: scrap iron and copper from the crates, melted in a furnace. The surface has no ore. Three shapes of the crate and three of the stalk were shot as options, one of each shipped, the rest test packs.

## Implementation issues

Milestone "Art direction overhaul (before M3)". Skins first.

| Order | Issue | Area | Depends on |
|---|---|---|---|
| 0 | [#226](https://github.com/pkeppeler/deepcharter/issues/226) Skinnable visuals | all | PR 227 merging (design-tour) |
| 1 | [#239](https://github.com/pkeppeler/deepcharter/issues/239) Dusk-to-night sky timeline and a round sun | 1 | #226 |
| 2 | [#240](https://github.com/pkeppeler/deepcharter/issues/240) Regolith surface generator | 2 | #226 |
| 3 | [#241](https://github.com/pkeppeler/deepcharter/issues/241) Layer 1 and 2 depth palettes and grades | 6 | #226, #240 |
| 4 | [#242](https://github.com/pkeppeler/deepcharter/issues/242) Texture system and re-texture pass | 5 | #226 |
| 5 | [#243](https://github.com/pkeppeler/deepcharter/issues/243) Pod models with GeckoLib (Mole, Prospector, wrecks) | 3 | #226, #242 |
| 6 | [#244](https://github.com/pkeppeler/deepcharter/issues/244) Colony rebuild (prefabs, headframe, statue) | 4 | #226, #240, #242 |
| 7 | [#245](https://github.com/pkeppeler/deepcharter/issues/245) Salvage crates, scattered prefabs, fungal stalks | 11 | #240, #242, #244 |
| 8 | [#246](https://github.com/pkeppeler/deepcharter/issues/246) Terminal machine panels and font | 7 | #226, #242 |
| 9 | [#247](https://github.com/pkeppeler/deepcharter/issues/247) Cockpit HUD | 7 | #243, #246 |
| 10 | [#248](https://github.com/pkeppeler/deepcharter/issues/248) Lighting (glow, beams, optional mods, shader pack) | 8 | #241, #242, #243, #244 |
| 11 | [#249](https://github.com/pkeppeler/deepcharter/issues/249) Sound drones and the Lamp Hymn | 9 | #226, #241 |
| 12 | [#250](https://github.com/pkeppeler/deepcharter/issues/250) Lampless figure model | 10 | #226, #242 |

Each issue closes with a before/after demo from the `design-tour` scenario, which arrives with PR 227 (still open when this was written).

## Settled lines this changed

SPEC sections 2, 3, 4 and 15 changed in PR #234, and [ADR 0030](../adr/0030-art-direction-decisions.md) records the hard-to-reverse calls.

- **Section 3, "vanilla-style frontier":** replaced by our own bare regolith surface.
- **Section 3, trees and animals:** removed. The surface has no trees and no animals.
- **Section 3, "vanilla night monsters":** removed by the creatures session (#13, 2026-11-21): the surface has no monsters ([CREATURES.md](../CREATURES.md#surface)).
- **Section 3, "vanilla ores near the surface for the bootstrap":** removed. Early ore access (iron and the like) was decided with the bootstrap in [#245](https://github.com/pkeppeler/deepcharter/issues/245): the surface has none, and salvage supplies the metal ([ADR 0047](../adr/0047-the-surface-has-no-ore-the-bootstraps-metal-is-salvage-and-the-yard-is-a-biome.md)).
- **Section 4, "start like normal Minecraft":** replaced by salvage plus fungal wood.
- **Section 15, "consistent with vanilla (16×)":** now 16× with GTNH-style layers.
- **Section 15, "AI-assisted, with the user curating":** now spelled out (AI images allowed, curated, with disclosure).
- **Section 2, distribution:** adds recommended optional client mods.
