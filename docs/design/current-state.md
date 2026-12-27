# Deep Charter: current state of the design

A factual inventory of everything in the game as it looks today (issue #223). It does not judge the look; a separate critique follows it.
Every screenshot was shot in the game by the committed `design-tour` evidence scenario
([DesignTourScenario.java](../../src/gametest/java/io/github/pkeppeler/deepcharter/test/evidence/DesignTourScenario.java)),
so the same views can be shot again after the overhaul. To reshoot: `tools/record-evidence.sh design-tour`. The images are hosted on the
`pr-media` branch and are not committed here.

Shot on Minecraft 26.3 with the dev client, GUI scale 2, 854 x 480 (the whole window; stills before #285 were 800 x 450 and cut off the right and bottom edges). The world is a normal world with a fixed seed (not the flat test world), so the
surface is our own regolith terrain (#240). The camera has no night vision unless the still's name says otherwise. Stills named `...-no-night-vision`
or `...-as-played` show what a player sees; the other layer stills use night vision so the shapes can be seen.

## How to read an entry

- **Vanilla:** `yes` means Minecraft's own asset or behaviour, unchanged. `partly` means vanilla content used in a new way (a vanilla block as
  a model, a vanilla particle in a hazard's cue). `no` means the mod made it.
- **Swap** says how to replace the look, in three kinds:
  - **(a) Resource-pack file.** The asset path. Replace the file and the look changes, with no code change.
  - **(b) Data.** A JSON or datapack value (dimension type, biome colour, worldgen).
  - **(c) Hard-coded in Java.** A colour, model, layout or draw call in code, given as `file:line`. These block a drop-in reskin. Every one of them
    is listed again in [Hard-coded visuals](#hard-coded-visuals).
- Paths are under `src/main/resources/` (assets and data) or `src/main/java/io/github/pkeppeler/deepcharter/` (`main/`) and
  `src/client/java/io/github/pkeppeler/deepcharter/client/` (`client/`). Texture sizes are in pixels.

## Counts

| Category | Count |
|---|---|
| Dimensions | 3 (surface, layer 1, layer 2); 6 zones in 6 layer biomes and 3 surface biomes |
| Custom blocks | 24 (7 ores, 2 hazards, breach crust, conduit, Company lamp, note, 6 terminals, 5 surface blocks) |
| Block textures | 55, all 16 x 16 frames, generated from recipes (`tools/textures/`); 7 animated; 77 block-state variants |
| Items | 68 (44 with a 16 x 16 sprite, 24 block items) |
| Entities | 3 types (Mole, Prospector, lampless figure); looks: 2 pods, 1 wreck look, 1 derelict, 1 figure (the Reacher, GeckoLib) |
| Structures | The colony's structure files (the square with the Host, the processor's pipe, the service apron, the streets, the Works, the headframe, the hoist house, the hangar, the Continuity Office, the chapel, the bunkhouse, the two offices, the Lamp and Pick, and the Host's hands) placed from one layout file, the road out of the west gate that the builder lays past the pad (#1908), the Conduit, and 7 layer structure kinds; the colony kit (`tools/colony/kit.py`) and 12 signs they are built from |
| Screens | 9 shot (handbook, fuel pump, ore processor, upgrade, repair station, hangar console, contract, pod cargo, vanilla inventory), 1 not reachable (CRT demo) |
| HUDs | 6 (pod status, scanner, altimeter, account, transmission overlay, breach fade) |
| Particles | 4 (`deepcharter:dust_mote`, `spore_gas` and its `spore_mote`, `spore_puff`; the tow line is a rendered chain since #508) |
| Sound events | The drones, the Lamp Hymn and the pod, drill, terminal and UI sounds are ours (#249), so are most cues (#1700), the rest are vanilla placeholders; plus the music events |
| Fonts | 1 (`deepcharter:terminal`, Unscii, for the terminal screens since #246; everything else is the vanilla font) |
| Tour stills | 144 |


---

## 1. Dimensions and terrain

### Surface (the overworld, layer 0)

| | |
|---|---|
| What | Our own surface (#240, [ADR 0036](../adr/0036-the-surface-is-generated-from-data-by-a-replaced-overworld-dimension.md)): flat regolith plains, impact craters, terraced mesas and black basalt outcrops, one great pit south of the colony. No grass, trees, animals or water. The colony stands on a flat plateau at the origin. The sky is ours: a dusk-to-night timeline with a round sun, no clouds and dust in the air (#239). |
| Vanilla | **no** for the terrain, the blocks and the biomes. **partly** for light and the day and night cycle for gameplay; the sky and fog are ours. The mod removes villages, outposts and strongholds. |
| Source | `data/minecraft/dimension/overworld.json`, `data/deepcharter/worldgen/{density_function/surface,noise,noise_settings/surface,material_rule/surface,biome}`, blocks `regolith`, `regolith_packed`, `ochre_regolith`, `regolith_rock` and `basalt_outcrop` (2 to 4 weighted variants each, drawn from recipes by `tools/textures/texgen.py` since #242: low-contrast rust-red and ochre ground with dust grains and small pebbles, packed and rock beds in wavy layers, near-black basalt), `data/minecraft/worldgen/structure_set/{villages,pillager_outposts,strongholds}.json` (emptied: no structures) |
| Cost | Per new column of the tall campaign world, against the layers alone: see [ADR 0036](../adr/0036-the-surface-is-generated-from-data-by-a-replaced-overworld-dimension.md). |
| Time of day | The gameplay clock is vanilla's 24000 ticks (beds, spawning). The sky follows its own clock, `deepcharter:sky`, and swings between dusk and night over 4 real hours, never full day. |
| Swap | **(b)** the worldgen JSON above, the blockstates, and a datapack `minecraft:dimension_type/overworld` (light, fog attributes); **(a)** the block textures and models, the sun texture and the dust particle. The sky is the timeline in `data/deepcharter/timeline/sky.json` ([skins.md](skins.md)); which number shapes the land is in [skins.md](skins.md) too. Nothing in Java draws the surface or its sky. |

![surface-south-noon](https://github.com/pkeppeler/deepcharter/blob/pr-media/327/surface-south-noon.png?raw=true) ![surface-east-noon](https://github.com/pkeppeler/deepcharter/blob/pr-media/327/surface-east-noon.png?raw=true)
![surface-west-noon](https://github.com/pkeppeler/deepcharter/blob/pr-media/327/surface-west-noon.png?raw=true) ![surface-north-noon](https://github.com/pkeppeler/deepcharter/blob/pr-media/327/surface-north-noon.png?raw=true)
![surface-south-dusk](https://github.com/pkeppeler/deepcharter/blob/pr-media/327/surface-south-dusk.png?raw=true) ![surface-north-night](https://github.com/pkeppeler/deepcharter/blob/pr-media/327/surface-north-night.png?raw=true)

From the pad: rust-red plains with a low roll, ochre terraced mesas on the horizon, black basalt knobs, craters with raised rims, and a huge pit to the south.
The stills show the surface blocks' placeholder textures from before #242, which draws them from recipes. The sky stills (`sky-up-*`) are #239's.

### Layer 1 (`deepcharter:layer_1`)

| | |
|---|---|
| What | A cave world in stone, 192 blocks tall (y 0 to 191), under a stone ceiling. No sky. Three zones of equal height, top to bottom: **Topsoil Claims**, **Stone Benches**, **Deep Claim**. |
| Vanilla | **partly.** The rock is the mod's own (`packed_shale` in layer 1, `green_shale` in layer 2, ADR 0051) and the cave shapes use vanilla noise (`cave_cheese`, `spaghetti_3d`). The ores, hazards and crust are the mod's. |
| Dimension type | `data/deepcharter/dimension_type/layer_1.json`: `has_skylight: false`, `has_ceiling: true`, `has_fixed_time: true`, `skybox: none`, `ambient_light: 0.06`, ambient light colour `#1c1814`, sky light level 4, fog start 8 and end 64 blocks, `cardinal_light: nether`, `visual/sky_light_color #7a7aff` (never seen: there is no sky, `sky_light_factor 0`), `timelines #minecraft:in_nether` (vanilla's Nether timeline, as a placeholder), music `deepcharter:music.layer_1` every 600 to 1800 ticks. |
| Fog colour per zone | Topsoil Claims `#2a2118`, Stone Benches `#241c14`, Deep Claim `#1e1610` (`data/deepcharter/worldgen/biome/*.json`). Each biome also tints its own water (the table under [Night vision, fog and water](mechanics.md#night-vision-fog-and-water-under-the-surface-1201-1213-a)). |
| Terrain | `data/deepcharter/worldgen/noise_settings/layer_1.json` and `density_function/layer_tunnels.json`: one density function (a floor gradient, a ceiling gradient, cheese caves, spaghetti tunnels), no surface rules except 3 blocks of Breach Crust at the floor (`material_rule/layer.json`). |
| Blocks | Stone, 3 layers of Breach Crust at the floor, the five ores Ironium to Platinium (Platinium only in Deep Claim; see [Custom blocks](#2-custom-blocks)), Densestone, lava, Gas Pocket (a stone-textured block). |
| Light | Block light only. Ambient light is 0.06, so an unlit cave is nearly black. |
| Swap | **(b)** the dimension type (light, fog distance, ambient colour, music), the biome `fog_color`, the noise settings (shape), `zone_fill` features (ore and hazard chances). **(a)** the textures of the mod blocks. Nothing in Java sets layer fog, sky or light. |

![layer-1-cave-as-played-no-light](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-1-cave-as-played-no-light.png?raw=true) ![layer-1-cave-south](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-1-cave-south.png?raw=true)
![layer-1-cave-west](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-1-cave-west.png?raw=true) ![layer-1-cave-north](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-1-cave-north.png?raw=true)
![layer-1-cave-east](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-1-cave-east.png?raw=true) ![layer-1-cave-up](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-1-cave-up.png?raw=true)
![layer-1-cave-down](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-1-cave-down.png?raw=true)

The cave is stone-grey with irregular walls. As played, with no light, the view is almost black with a short fog. The other stills use night vision, which lights the
cave evenly with no shadows and, when these were taken, also brightened the fog colour: the tan haze (layer 1) and the lavender haze (layer 2) in them is the fog colour as night vision showed it, not the fog a player sees.
These stills predate #1201: night vision no longer lifts any fog underground.

The breach at the floor of layer 1 (the way down):

![layer-1-breach-crust-floor](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-1-breach-crust-floor.png?raw=true) ![layer-1-breach-crust-floor-low](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-1-breach-crust-floor-low.png?raw=true)
![layer-1-breach-crust-broken](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-1-breach-crust-broken.png?raw=true)

### Layer 2 (`deepcharter:layer_2`)

| | |
|---|---|
| What | The same kind of cave world, 256 blocks tall (y 0 to 255). Zones: **Upper Levels**, **Shift Change**, **Prospector's Run**. |
| Vanilla | **partly**, as layer 1. |
| Dimension type | `data/deepcharter/dimension_type/layer_2.json`: as layer 1 but `ambient_light: 0.02`, ambient colour `#0c0a09`, fog start 2 and end 32 blocks, music `deepcharter:music.layer_2`. It has the same `visual/sky_light_color #7a7aff` and `timelines #minecraft:in_nether`. |
| Fog colour per zone | Upper Levels `#1c1c24`, Shift Change `#181820`, Prospector's Run `#14141a`. |
| Terrain | `noise_settings/layer_2.json`, the same density function as layer 1 over 256 blocks. |
| Blocks | As layer 1, plus Cicatrium Ore (Shift Change and Prospector's Run) and Einsteinium Ore (Prospector's Run only); see [Custom blocks](#2-custom-blocks). |
| Swap | As layer 1. |

![layer-2-cave-as-played-no-light](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-2-cave-as-played-no-light.png?raw=true) ![layer-2-cave-south](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-2-cave-south.png?raw=true)
![layer-2-cave-west](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-2-cave-west.png?raw=true) ![layer-2-cave-north](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-2-cave-north.png?raw=true)
![layer-2-cave-east](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-2-cave-east.png?raw=true) ![layer-2-cave-up](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-2-cave-up.png?raw=true)
![layer-2-cave-down](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/layer-2-cave-down.png?raw=true)

Darker and with a shorter fog than layer 1. Fog colours are blue-grey rather than brown.

### Ore and hazard placement

Each zone has a `zone_fill` feature (`data/deepcharter/worldgen/feature/fill_<zone>.json`, class `main/ore/ZoneFillFeature.java`) with a chance per block
for each ore and hazard. Chances differ by zone (for example Ironium 0.022 in Topsoil Claims and 0.0115 in Stone Benches, 0.0126 in Prospector's Run;
Platinium 0.000033 in Deep Claim, 0.000908 in Prospector's Run). Hazards (Densestone, lava, Gas Pocket) appear from Stone Benches (Densestone
only) down. **Swap: (b)** the feature JSON.

---

## 2. Custom blocks

19 blocks, each with a block item. All textures are 16 x 16 (an animated one is a strip of 16 x 16 frames), and `tools/textures/texgen.py` generates every one from its recipe (#242). The tour shows them in a row on the colony pad, fronts to the camera. The stills and the sheet below are from before #242; [the reference sheet](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/texture-reference.png?raw=true) shows the textures of today at four light levels.

![block-gallery-1](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/block-gallery-1.png?raw=true) ![block-gallery-2](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/block-gallery-2.png?raw=true)
![block-gallery-3](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/block-gallery-3.png?raw=true)

All block textures in one sheet, from before the ores became overlays on the host stone ([ores.md](ores.md)) (nearest-neighbour, 6 times scale; alphabetical: breach crust, bronzium ore, cicatrium ore, Densestone, conduit,
contract terminal front, einsteinium ore, fuel pump front, goldium ore, hangar console front, ironium ore, note, ore processor front, platinium
ore, repair station front, silverium ore, terminal side, terminal top, upgrade terminal front):

![texture-sheet-blocks](https://github.com/pkeppeler/deepcharter/blob/pr-media/227/texture-sheet-blocks.png?raw=true)

| Block | Id | Source | Texture and model | Variants | Looks now | Vanilla | Swap |
|---|---|---|---|---|---|---|---|
| Breach Crust | `breach_crust` | `main/layer/LayerBlocks.java:19` | `textures/block/breach_crust.png` (16x16); model parent `block/cube_all` | 1 | Layered dark-rust crust: wavy beds of brown and black, with black cracks and a lit lip. A full cube. The 3 blocks at each layer floor. | no | **(a)** `assets/deepcharter/textures/block/breach_crust.png`; model `assets/deepcharter/models/block/breach_crust.json`; blockstate `assets/deepcharter/blockstates/breach_crust.json` |
| Bronzium Ore | `bronzium_ore` | `main/ore/OreRegistry.java, OreType.java` | `textures/block/bronzium_ore_overlay_0.png` to `_3.png` (16x16 cutout overlays); the models draw the rock of the block's `host` state (`packed_shale_<n>` or `green_shale_<n>`, by reference) and the overlay over it (parent `deepcharter:block/ore_overlay`, ADR 0055) | 4 (picked at random for each block) | Two large orange domes over the vanilla stone (B1, clumps). Only the ore is drawn, so the edge is the rock's. No glow. | no (it draws the mod's own rock by reference and overrides no file) | **(a)** the overlay textures `assets/deepcharter/textures/block/bronzium_ore_overlay_<n>.png`; the generated models `assets/deepcharter/models/block/bronzium_ore_<host>_<n>.json` and blockstate `assets/deepcharter/blockstates/bronzium_ore.json` (all from `tools/textures/overlays.json` and `tools/textures/recipes/ores.json`; see [ores.md](ores.md)) |
| Cicatrium Ore | `cicatrium_ore` | `main/ore/OreRegistry.java, OreType.java` | `textures/block/cicatrium_ore_overlay_0.png` to `_3.png` (16x16 cutout overlays); the models draw the rock of the block's `host` state (`packed_shale_<n>` or `green_shale_<n>`, by reference) and the overlay over it (parent `deepcharter:block/ore_overlay`, ADR 0055) | 4 (picked at random for each block) | A dark red hairline that runs into a hollow with a red clump in it, over the vanilla stone (B4 socket on a B3 thread). Only the ore is drawn, so the edge is the rock's. No glow. | no (it draws the mod's own rock by reference and overrides no file) | **(a)** the overlay textures `assets/deepcharter/textures/block/cicatrium_ore_overlay_<n>.png`; the generated models `assets/deepcharter/models/block/cicatrium_ore_<host>_<n>.json` and blockstate `assets/deepcharter/blockstates/cicatrium_ore.json` (all from `tools/textures/overlays.json` and `tools/textures/recipes/ores.json`; see [ores.md](ores.md)) |
| Company Lamp | `company_lamp` | `main/colony/ColonyBlocks.java, CompanyLamp.java` | `textures/block/company_lamp_iron.png`, `textures/block/company_lamp_cage.png`, `textures/block/company_lamp_glass.png`, `textures/block/company_lamp_lit.png` (16x256, 16 frames); models `company_lamp.json` and `company_lamp_active.json` (custom elements: base, glass, cage, cap) | 2 | A small caged lamp: cast-iron base and cap, iron bars round amber glass. Lit (`active`): the glass glows sodium amber at full light with a short buzz, and the block gives light 15. Dark: dull amber glass, no light. Placed lit; the colony stands seven along its streets (#244); lighting is #248. | no | **(a)** `assets/deepcharter/textures/block/company_lamp_iron.png`, `assets/deepcharter/textures/block/company_lamp_cage.png`, `assets/deepcharter/textures/block/company_lamp_glass.png`, `assets/deepcharter/textures/block/company_lamp_lit.png`; models `assets/deepcharter/models/block/company_lamp.json`, `company_lamp_active.json`; blockstate `assets/deepcharter/blockstates/company_lamp.json` |
| Densestone | `company_rock` | `main/ore/HazardBlocks.java` | `textures/block/company_rock_joint_0.png` to `_2.png` (16x16); three models on parent `block/cube_all`; for each, a glow cutout `_glow` (8 frames), and for each of two widening steps a dark `_wide_<n>` and a hot `_blaze_<n>` cutout, each traced from the joints; models `_glow` and `_wide_<n>` stack them over the cube (the lit element at `light_emission` 15); one blockstate with weights and four y rotations each, for each `crack` (0 to 2) and `host` | 3 (picked at random for each block; one in five is `_2`, with the survey chevron) | The Joint (#535): dense, cool, fine-grained rock crazed by dark shrinkage joints with a lighter lip, tiling like vanilla stone. A faint chiselled chevron on one block in five. A hazard: cannot be drilled. In layer 2 (`host=green_shale`) the joints glow like lava, slowly; while a charge burns the joints widen and brighten in two steps (`crack`, #539, ADR 0056). | no | **(a)** `assets/deepcharter/textures/block/company_rock_joint_0.png` to `_2.png` and their `_glow`, `_wide_1`, `_wide_2`, `_blaze_1`, `_blaze_2` cutouts; models `assets/deepcharter/models/block/company_rock_joint_0.json` to `_2.json`, their `_glow` and `_wide_<n>` models and the parents `company_rock_glow.json`, `company_rock_wide.json`; blockstate `assets/deepcharter/blockstates/company_rock.json` |
| Company Conduit | `conduit` | `main/colony/ColonyBlocks.java` | `textures/block/conduit.png`, `textures/block/conduit_horizontal.png`, `textures/block/conduit_vertical.png`, `textures/block/conduit_corner.png`, `textures/block/conduit_centre.png` (16x16 each); blockstate model `deepcharter:connected` (ADR 0037); item model parent `block/cube_all` | 1 | A connected casing: dark riveted steel plates. A wall of it joins into one plate, with a black and yellow hazard band only round the wall's outer edges (the Conduit's corners). The item shows the lone tile, banded all round. | no | **(a)** the five tiles `assets/deepcharter/textures/block/conduit.png`, `assets/deepcharter/textures/block/conduit_horizontal.png`, `assets/deepcharter/textures/block/conduit_vertical.png`, `assets/deepcharter/textures/block/conduit_corner.png`, `assets/deepcharter/textures/block/conduit_centre.png`; blockstate `assets/deepcharter/blockstates/conduit.json` names them; item model `assets/deepcharter/models/block/conduit.json` |
| Contract Terminal | `contract_terminal` | `main/charter/terminal/ContractTerminal.java` | `textures/block/contract_terminal_front.png` (16x16), `textures/block/contract_terminal_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `textures/block/terminal_standby_glow.png`, `textures/block/terminal_side.png`, `textures/block/terminal_top.png` (16x16); models `contract_terminal.json` (offline) and `contract_terminal_active.json`, both on parent `deepcharter:block/terminal` (a cube, and a glow element on the front with light_emission 15) | 8 | Riveted dark steel housing with an enamel label on the sides and a vent on top. Front: a steel bezel round a dark CRT, three unlit buttons and a brass nameplate. Online (`active`): the CRT glows green with a smiling face and a rolling scan line, and the green button lights. Offline: the screen is dark, with a smiling face burned in faintly, and only a red standby light glows. Always online, so always lit: it never went dark. | no | **(a)** `assets/deepcharter/textures/block/contract_terminal_front.png` (16x16), `assets/deepcharter/textures/block/contract_terminal_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `assets/deepcharter/textures/block/terminal_standby_glow.png`, `assets/deepcharter/textures/block/terminal_side.png`, `assets/deepcharter/textures/block/terminal_top.png` (16x16); models `assets/deepcharter/models/block/contract_terminal.json`, `contract_terminal_active.json` and `terminal.json`; blockstate `assets/deepcharter/blockstates/contract_terminal.json` |
| Einsteinium Ore | `einsteinium_ore` | `main/ore/OreRegistry.java, OreType.java` | `textures/block/einsteinium_ore_overlay_0.png` to `_3.png` (16x16 cutout overlays); the models draw the rock of the block's `host` state (`packed_shale_<n>` or `green_shale_<n>`, by reference) and the overlay over it (parent `deepcharter:block/ore_overlay`, ADR 0055) | 4 (picked at random for each block) | Two cyan-green crystals, each in a dark hollow, over the vanilla stone (B4, sockets). Only the ore is drawn, so the edge is the rock's. No glow. | no (it draws the mod's own rock by reference and overrides no file) | **(a)** the overlay textures `assets/deepcharter/textures/block/einsteinium_ore_overlay_<n>.png`; the generated models `assets/deepcharter/models/block/einsteinium_ore_<host>_<n>.json` and blockstate `assets/deepcharter/blockstates/einsteinium_ore.json` (all from `tools/textures/overlays.json` and `tools/textures/recipes/ores.json`; see [ores.md](ores.md)) |
| Fuel Pump Terminal | `fuel_pump` | `main/terminal/TerminalTypes.java, TerminalBlock.java` | `textures/block/fuel_pump_front.png` (16x16), `textures/block/fuel_pump_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `textures/block/terminal_standby_glow.png`, `textures/block/terminal_side.png`, `textures/block/terminal_top.png` (16x16); models `fuel_pump.json` (offline) and `fuel_pump_active.json`, both on parent `deepcharter:block/terminal` (a cube, and a glow element on the front with light_emission 15) | 8 | Riveted dark steel housing with an enamel label on the sides and a vent on top. Front: a steel bezel round a dark CRT, three unlit buttons and a brass nameplate. Online (`active`): the CRT glows green with a fuel drop and a rolling scan line, and the green button lights. Offline: the screen is dark, with a fuel drop burned in faintly, and only a red standby light glows. | no | **(a)** `assets/deepcharter/textures/block/fuel_pump_front.png` (16x16), `assets/deepcharter/textures/block/fuel_pump_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `assets/deepcharter/textures/block/terminal_standby_glow.png`, `assets/deepcharter/textures/block/terminal_side.png`, `assets/deepcharter/textures/block/terminal_top.png` (16x16); models `assets/deepcharter/models/block/fuel_pump.json`, `fuel_pump_active.json` and `terminal.json`; blockstate `assets/deepcharter/blockstates/fuel_pump.json` |
| Gas Pocket | `gas_pocket` | `main/ore/HazardBlocks.java` | vanilla `block/stone`; model parent `block/cube_all` | 1 | No texture of its own: the model points at vanilla `minecraft:block/stone`, so it looks like plain stone until it bursts. | partly (the gas pocket uses a vanilla texture) | **(a)** model `assets/deepcharter/models/block/gas_pocket.json` (give it its own texture); blockstate `assets/deepcharter/blockstates/gas_pocket.json` |
| Goldium Ore | `goldium_ore` | `main/ore/OreRegistry.java, OreType.java` | `textures/block/goldium_ore_overlay_0.png` to `_3.png` (16x16 cutout overlays); the models draw the rock of the block's `host` state (`packed_shale_<n>` or `green_shale_<n>`, by reference) and the overlay over it (parent `deepcharter:block/ore_overlay`, ADR 0055) | 4 (picked at random for each block) | A thin gold thread that swells into one big bright nugget, over the vanilla stone (B3 thread and B1 clump). Only the ore is drawn, so the edge is the rock's. No glow. | no (it draws the mod's own rock by reference and overrides no file) | **(a)** the overlay textures `assets/deepcharter/textures/block/goldium_ore_overlay_<n>.png`; the generated models `assets/deepcharter/models/block/goldium_ore_<host>_<n>.json` and blockstate `assets/deepcharter/blockstates/goldium_ore.json` (all from `tools/textures/overlays.json` and `tools/textures/recipes/ores.json`; see [ores.md](ores.md)) |
| Hangar Console | `hangar_console` | `main/hangar/HangarTerminal.java` | `textures/block/hangar_console_front.png` (16x16), `textures/block/hangar_console_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `textures/block/terminal_standby_glow.png`, `textures/block/terminal_side.png`, `textures/block/terminal_top.png` (16x16); models `hangar_console.json` (offline) and `hangar_console_active.json`, both on parent `deepcharter:block/terminal` (a cube, and a glow element on the front with light_emission 15) | 8 | Riveted dark steel housing with an enamel label on the sides and a vent on top. Front: a steel bezel round a dark CRT, three unlit buttons and a brass nameplate. Online (`active`): the CRT glows green with a pod with a porthole and a drill and a rolling scan line, and the green button lights. Offline: the screen is dark, with a pod with a porthole and a drill burned in faintly, and only a red standby light glows. | no | **(a)** `assets/deepcharter/textures/block/hangar_console_front.png` (16x16), `assets/deepcharter/textures/block/hangar_console_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `assets/deepcharter/textures/block/terminal_standby_glow.png`, `assets/deepcharter/textures/block/terminal_side.png`, `assets/deepcharter/textures/block/terminal_top.png` (16x16); models `assets/deepcharter/models/block/hangar_console.json`, `hangar_console_active.json` and `terminal.json`; blockstate `assets/deepcharter/blockstates/hangar_console.json` |
| Ironium Ore | `ironium_ore` | `main/ore/OreRegistry.java, OreType.java` | `textures/block/ironium_ore_overlay_0.png` to `_3.png` (16x16 cutout overlays); the models draw the rock of the block's `host` state (`packed_shale_<n>` or `green_shale_<n>`, by reference) and the overlay over it (parent `deepcharter:block/ore_overlay`, ADR 0055) | 4 (picked at random for each block) | Four small brown chunks with a fine vein, over the vanilla stone's own texture (B1, clumps). Only the ore is drawn, so the edge is the rock's. No glow. | no (it draws the mod's own rock by reference and overrides no file) | **(a)** the overlay textures `assets/deepcharter/textures/block/ironium_ore_overlay_<n>.png`; the generated models `assets/deepcharter/models/block/ironium_ore_<host>_<n>.json` and blockstate `assets/deepcharter/blockstates/ironium_ore.json` (all from `tools/textures/overlays.json` and `tools/textures/recipes/ores.json`; see [ores.md](ores.md)) |
| Note | `note` | `main/handbook/HandbookRegistry.java, NoteBlock.java` | `textures/block/note.png` (16x16); model parent `custom elements` | 1 | A flat sheet of aged paper, 12 x 12 pixels and 1 pixel tall, with a red Company letterhead mark and typed lines. Not a cube. | no | **(a)** `assets/deepcharter/textures/block/note.png`; model `assets/deepcharter/models/block/note.json`; blockstate `assets/deepcharter/blockstates/note.json` |
| Ore Processor Terminal | `ore_processor` | `main/terminal/TerminalTypes.java, TerminalBlock.java` | `textures/block/ore_processor_front.png` (16x16), `textures/block/ore_processor_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `textures/block/terminal_standby_glow.png`, `textures/block/terminal_side.png`, `textures/block/terminal_top.png` (16x16); models `ore_processor.json` (offline) and `ore_processor_active.json`, both on parent `deepcharter:block/terminal` (a cube, and a glow element on the front with light_emission 15) | 8 | Riveted dark steel housing with an enamel label on the sides and a vent on top. Front: a steel bezel round a dark CRT, three unlit buttons and a brass nameplate. Online (`active`): the CRT glows green with a cog and a rolling scan line, and the green button lights. Offline: the screen is dark, with a cog burned in faintly, and only a red standby light glows. | no | **(a)** `assets/deepcharter/textures/block/ore_processor_front.png` (16x16), `assets/deepcharter/textures/block/ore_processor_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `assets/deepcharter/textures/block/terminal_standby_glow.png`, `assets/deepcharter/textures/block/terminal_side.png`, `assets/deepcharter/textures/block/terminal_top.png` (16x16); models `assets/deepcharter/models/block/ore_processor.json`, `ore_processor_active.json` and `terminal.json`; blockstate `assets/deepcharter/blockstates/ore_processor.json` |
| Platinium Ore | `platinium_ore` | `main/ore/OreRegistry.java, OreType.java` | `textures/block/platinium_ore_overlay_0.png` to `_3.png` (16x16 cutout overlays); the models draw the rock of the block's `host` state (`packed_shale_<n>` or `green_shale_<n>`, by reference) and the overlay over it (parent `deepcharter:block/ore_overlay`, ADR 0055) | 4 (picked at random for each block) | Two thick, level, lilac-white bars over the vanilla stone (B3, threads). Only the ore is drawn, so the edge is the rock's. No glow. | no (it draws the mod's own rock by reference and overrides no file) | **(a)** the overlay textures `assets/deepcharter/textures/block/platinium_ore_overlay_<n>.png`; the generated models `assets/deepcharter/models/block/platinium_ore_<host>_<n>.json` and blockstate `assets/deepcharter/blockstates/platinium_ore.json` (all from `tools/textures/overlays.json` and `tools/textures/recipes/ores.json`; see [ores.md](ores.md)) |
| Repair Station Terminal | `repair_station` | `main/terminal/TerminalTypes.java, TerminalBlock.java` | `textures/block/repair_station_front.png` (16x16), `textures/block/repair_station_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `textures/block/terminal_standby_glow.png`, `textures/block/terminal_side.png`, `textures/block/terminal_top.png` (16x16); models `repair_station.json` (offline) and `repair_station_active.json`, both on parent `deepcharter:block/terminal` (a cube, and a glow element on the front with light_emission 15) | 8 | Riveted dark steel housing with an enamel label on the sides and a vent on top. Front: a steel bezel round a dark CRT, three unlit buttons and a brass nameplate. Online (`active`): the CRT glows green with a cross and a rolling scan line, and the green button lights. Offline: the screen is dark, with a cross burned in faintly, and only a red standby light glows. | no | **(a)** `assets/deepcharter/textures/block/repair_station_front.png` (16x16), `assets/deepcharter/textures/block/repair_station_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `assets/deepcharter/textures/block/terminal_standby_glow.png`, `assets/deepcharter/textures/block/terminal_side.png`, `assets/deepcharter/textures/block/terminal_top.png` (16x16); models `assets/deepcharter/models/block/repair_station.json`, `repair_station_active.json` and `terminal.json`; blockstate `assets/deepcharter/blockstates/repair_station.json` |
| Silverium Ore | `silverium_ore` | `main/ore/OreRegistry.java, OreType.java` | `textures/block/silverium_ore_overlay_0.png` to `_3.png` (16x16 cutout overlays); the models draw the rock of the block's `host` state (`packed_shale_<n>` or `green_shale_<n>`, by reference) and the overlay over it (parent `deepcharter:block/ore_overlay`, ADR 0055) | 4 (picked at random for each block) | A thin level pale thread with two pale crystals over the vanilla stone (B1 clumps and B3 thread). Only the ore is drawn, so the edge is the rock's. No glow. | no (it draws the mod's own rock by reference and overrides no file) | **(a)** the overlay textures `assets/deepcharter/textures/block/silverium_ore_overlay_<n>.png`; the generated models `assets/deepcharter/models/block/silverium_ore_<host>_<n>.json` and blockstate `assets/deepcharter/blockstates/silverium_ore.json` (all from `tools/textures/overlays.json` and `tools/textures/recipes/ores.json`; see [ores.md](ores.md)) |
| Upgrade Terminal | `upgrade_terminal` | `main/terminal/TerminalTypes.java, TerminalBlock.java` | `textures/block/upgrade_terminal_front.png` (16x16), `textures/block/upgrade_terminal_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `textures/block/terminal_standby_glow.png`, `textures/block/terminal_side.png`, `textures/block/terminal_top.png` (16x16); models `upgrade_terminal.json` (offline) and `upgrade_terminal_active.json`, both on parent `deepcharter:block/terminal` (a cube, and a glow element on the front with light_emission 15) | 8 | Riveted dark steel housing with an enamel label on the sides and a vent on top. Front: a steel bezel round a dark CRT, three unlit buttons and a brass nameplate. Online (`active`): the CRT glows green with an up arrow and a rolling scan line, and the green button lights. Offline: the screen is dark, with an up arrow burned in faintly, and only a red standby light glows. | no | **(a)** `assets/deepcharter/textures/block/upgrade_terminal_front.png` (16x16), `assets/deepcharter/textures/block/upgrade_terminal_front_glow.png` (16x96, 6 frames, with `.mcmeta`), `assets/deepcharter/textures/block/terminal_standby_glow.png`, `assets/deepcharter/textures/block/terminal_side.png`, `assets/deepcharter/textures/block/terminal_top.png` (16x16); models `assets/deepcharter/models/block/upgrade_terminal.json`, `upgrade_terminal_active.json` and `terminal.json`; blockstate `assets/deepcharter/blockstates/upgrade_terminal.json` |
| Plinth | `plinth` | `main/colony/plinth/PlinthRegistry.java` (#1878) | `textures/block/plinth_front.png`, `_side.png`, `_top.png` (16x16); model parent `block/orientable`; the build on top and the plaque's text are drawn by `client/colony/PlinthRenderer.java` from the block models `models/block/find_set/<find>.json` (`tools/find_set_models.py`) | 4 (facing) | Dressed grey stone with a brass band, a brass plaque on the front that reads ??? and its count (4 OF 6) until the set is whole, then the set's name; the set's trophy grows on top, one part a find. | no | **(a)** the plinth textures, the find set textures `textures/block/find_set_<timber, steel, brass, bone>.png`, and the generated part models |
| First Colony Vault | `first_colony_vault` | `main/colony/plinth/PlinthRegistry.java` (#1878) | `textures/block/first_colony_vault_front.png`, `_front_open.png`, `_side.png` (16x16); model parent `block/orientable` | 2 (open) | A riveted steel strongroom safe with a brass wheel; open, its door shows a dark inside. No item: placed in its room in layer 2 when a charter's layer 2 find set completes. | no | **(a)** the vault textures |

Block-state variants: the five terminals and the hangar console have 8 variants each (`facing=north|east|south|west`, the same model turned
0, 90, 180, 270 degrees, times `active=true|false`). The Company lamp has 2 (`active`). The Note has one `multipart` entry. Every other block has one
variant (`""`). So there are 6 x 8 + 2 + 1 + 11 = 62 block-state variants.
All terminals share two textures (`terminal_side.png`, `terminal_top.png`, also used for the bottom) and the offline glow `terminal_standby_glow.png`,
and have their own `*_front.png` and `*_front_glow.png`.

---

## 3. Items

51 items (including the block items above). All textures are 16 x 16 flat sprites on vanilla's `item/generated` model, generated from recipes (#242; the stills and the sheet below are from before it); there are no 3D item
models. Block items use their block model. The tour shows them in the inventory screen (36 to a page).

![items-gallery-1](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/items-gallery-1.png?raw=true) ![items-gallery-2](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/items-gallery-2.png?raw=true)

All item textures in one sheet (nearest-neighbour, 5 times scale; alphabetical order of the file names in the table below):

![texture-sheet-items](https://github.com/pkeppeler/deepcharter/blob/pr-media/227/texture-sheet-items.png?raw=true)

| Item | Id | Kind | Source | Texture | Swap |
|---|---|---|---|---|---|
| Biofuel | `biofuel` | Fuel | `main/fuel/FuelRegistry.java` | `textures/item/biofuel.png` (16x16) | **(a)** `assets/deepcharter/textures/item/biofuel.png` |
| Bronzium | `bronzium` | Ore (what drilling gives; sold at the processor) | `main/ore/OreType.java` | `textures/item/bronzium.png` (16x16) | **(a)** `assets/deepcharter/textures/item/bronzium.png` |
| Cicatrium | `cicatrium` | Ore (what drilling gives; sold at the processor) | `main/ore/OreType.java` | `textures/item/cicatrium.png` (16x16) | **(a)** `assets/deepcharter/textures/item/cicatrium.png` |
| Dynamite | `dynamite` | Consumable | `main/repair/Consumable.java` | `textures/item/dynamite.png` (16x16) | **(a)** `assets/deepcharter/textures/item/dynamite.png` |
| Einsteinium | `einsteinium` | Ore (what drilling gives; sold at the processor) | `main/ore/OreType.java` | `textures/item/einsteinium.png` (16x16) | **(a)** `assets/deepcharter/textures/item/einsteinium.png` |
| Fuel Valve | `fuel_valve` | Outpost kit ingredient | `main/terminal/TerminalParts.java` | `textures/item/fuel_valve.png` (16x16) | **(a)** `assets/deepcharter/textures/item/fuel_valve.png` |
| Goldium | `goldium` | Ore (what drilling gives; sold at the processor) | `main/ore/OreType.java` | `textures/item/goldium.png` (16x16) | **(a)** `assets/deepcharter/textures/item/goldium.png` |
| Employee Handbook | `handbook` | Handbook | `main/handbook/HandbookRegistry.java` | `textures/item/handbook.png` (16x16) | **(a)** `assets/deepcharter/textures/item/handbook.png` |
| Hull Nanobots MK 1 | `hull_nanobots` | Consumable | `main/repair/Consumable.java` | `textures/item/hull_nanobots.png` (16x16) | **(a)** `assets/deepcharter/textures/item/hull_nanobots.png` |
| Ironium | `ironium` | Ore (what drilling gives; sold at the processor) | `main/ore/OreType.java` | `textures/item/ironium.png` (16x16) | **(a)** `assets/deepcharter/textures/item/ironium.png` |
| Matter Transmitter | `matter_transmitter` | Consumable | `main/repair/Consumable.java` | `textures/item/matter_transmitter.png` (16x16) | **(a)** `assets/deepcharter/textures/item/matter_transmitter.png` |
| Ore Feeder | `ore_feeder` | Outpost kit ingredient | `main/terminal/TerminalParts.java` | `textures/item/ore_feeder.png` (16x16) | **(a)** `assets/deepcharter/textures/item/ore_feeder.png` |
| Breach brace part | `part_brace` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_brace.png` (16x16, a brass frame round a steel plate crossed by a brace, a hazard strip below) | **(a)** `assets/deepcharter/textures/item/part_brace.png` |
| Console part | `part_console` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_console.png` (16x16, a steel monitor with a green screen crossed by a red tear) | **(a)** `assets/deepcharter/textures/item/part_console.png` |
| Heat shield part | `part_heat_shield` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_heat_shield.png` (16x16, a brass frame round a basalt plate with an orange glaze) | **(a)** `assets/deepcharter/textures/item/part_heat_shield.png` |
| Cargo bay part | `part_cargo_bay` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_cargo_bay.png` (16x16) | **(a)** `assets/deepcharter/textures/item/part_cargo_bay.png` |
| Drill part | `part_drill` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_drill.png` (16x16) | **(a)** `assets/deepcharter/textures/item/part_drill.png` |
| Engine part | `part_engine` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_engine.png` (16x16) | **(a)** `assets/deepcharter/textures/item/part_engine.png` |
| Fuel tank part | `part_fuel_tank` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_fuel_tank.png` (16x16) | **(a)** `assets/deepcharter/textures/item/part_fuel_tank.png` |
| Hull part | `part_hull` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_hull.png` (16x16) | **(a)** `assets/deepcharter/textures/item/part_hull.png` |
| Lights part | `part_lights` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_lights.png` (16x16) | **(a)** `assets/deepcharter/textures/item/part_lights.png` |
| Radiator part | `part_radiator` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_radiator.png` (16x16) | **(a)** `assets/deepcharter/textures/item/part_radiator.png` |
| Scanner part | `part_scanner` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_scanner.png` (16x16) | **(a)** `assets/deepcharter/textures/item/part_scanner.png` |
| Seep sounder part | `part_sounder` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_sounder.png` (16x16, a brass listening horn over three yellow arcs) | **(a)** `assets/deepcharter/textures/item/part_sounder.png` |
| Passive listener part | `part_listener` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_listener.png` (16x16, a brass-rimmed hydrophone with a cold glass face and sound arcs) | **(a)** `assets/deepcharter/textures/item/part_listener.png` |
| Return gauge part | `part_return_gauge` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_return_gauge.png` (16x16, a steel-rimmed dial with a cold face, a brass needle and a red mark at the top) | **(a)** `assets/deepcharter/textures/item/part_return_gauge.png` |
| Slag rack part | `part_brick_rack` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_brick_rack.png` (16x16, a brass rack with three steel shelves of slag brick) | **(a)** `assets/deepcharter/textures/item/part_brick_rack.png` |
| Brick press part | `part_brick_press` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_brick_press.png` (16x16, a steel ram in a brass frame over a slag brick) | **(a)** `assets/deepcharter/textures/item/part_brick_press.png` |
| Colony strongbox part | `part_strongbox` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_strongbox.png` (16x16, a riveted steel box with a brass lock and a red seal) | **(a)** `assets/deepcharter/textures/item/part_strongbox.png` |
| Colony Strongbox | `strongbox_unit` | Reward unit (#1878): from the first colony's vault, fitted by use | `main/upgrade/PartUnits.java` | `textures/item/strongbox_unit.png` (16x16, as the part) | **(a)** `assets/deepcharter/textures/item/strongbox_unit.png` |
| Fossil sensor part | `part_fossil_sensor` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_fossil_sensor.png` (16x16, a brass-rimmed bone-white dish with a cold eye) | **(a)** `assets/deepcharter/textures/item/part_fossil_sensor.png` |
| Fossil Sensor | `fossil_sensor_unit` | Reward unit (#1878): from the whole fossil set's plinth, fitted by use | `main/upgrade/PartUnits.java` | `textures/item/fossil_sensor_unit.png` (16x16, as the part) | **(a)** `assets/deepcharter/textures/item/fossil_sensor_unit.png` |
| Wreck locator part | `part_locator` | Pod part (one item per component track; tier is data on the stack) | `main/upgrade/ComponentItems.java` | `textures/item/part_locator.png` (16x16, a round steel dial with a red needle pointing up and right) | **(a)** `assets/deepcharter/textures/item/part_locator.png` |
| Plastic Explosives | `plastic_explosives` | Consumable | `main/repair/Consumable.java` | `textures/item/plastic_explosives.png` (16x16) | **(a)** `assets/deepcharter/textures/item/plastic_explosives.png` |
| Platinium | `platinium` | Ore (what drilling gives; sold at the processor) | `main/ore/OreType.java` | `textures/item/platinium.png` (16x16) | **(a)** `assets/deepcharter/textures/item/platinium.png` |
| Pump Motor | `pump_motor` | Outpost kit ingredient | `main/terminal/TerminalParts.java` | `textures/item/pump_motor.png` (16x16) | **(a)** `assets/deepcharter/textures/item/pump_motor.png` |
| Quantum Teleporter | `quantum_teleporter` | Consumable | `main/repair/Consumable.java` | `textures/item/quantum_teleporter.png` (16x16) | **(a)** `assets/deepcharter/textures/item/quantum_teleporter.png` |
| Reserve Fuel Tank | `reserve_fuel_tank` | Consumable | `main/repair/Consumable.java` | `textures/item/reserve_fuel_tank.png` (16x16) | **(a)** `assets/deepcharter/textures/item/reserve_fuel_tank.png` |
| Reserve Tank | `reserve_tank` | Fuel | `main/fuel/ReserveTank.java` | `textures/item/reserve_tank.png` (16x16) | **(a)** `assets/deepcharter/textures/item/reserve_tank.png` |
| Outpost Kit | `outpost_kit` | Outpost (used on the floor of layer 1, or of layer 3 and deeper, it builds the charter's outpost) | `main/outpost/OutpostRegistry.java` | `textures/item/outpost_kit.png` (16x16, a steel case with a hazard stripe and a brass handle) | **(a)** `assets/deepcharter/textures/item/outpost_kit.png` |
| Silverium | `silverium` | Ore (what drilling gives; sold at the processor) | `main/ore/OreType.java` | `textures/item/silverium.png` (16x16) | **(a)** `assets/deepcharter/textures/item/silverium.png` |
| Tow Cable | `tow_cable` | Pod tool | `main/pod/PodRegistry.java` | `textures/item/tow_cable.png` (16x16) | **(a)** `assets/deepcharter/textures/item/tow_cable.png` |

The 19 block items show their block model and have no sprite of their own (`items/<block>.json` points at `models/block/<block>.json`; the terminals and the Company lamp point at their `_active` model, so the icon shows the lit screen or glass; the seven ores point at `models/block/<ore>_ore_packed_shale_0.json`, the packed shale with the ore over it): `breach_crust`, `bronzium_ore`, `cicatrium_ore`, `company_lamp`, `company_rock`, `conduit`, `contract_terminal`, `einsteinium_ore`, `fuel_pump`, `gas_pocket`, `goldium_ore`, `hangar_console`, `ironium_ore`, `note`, `ore_processor`, `platinium_ore`, `repair_station`, `silverium_ore`, `upgrade_terminal`. **Swap:** the block's own assets in [section 2](#2-custom-blocks).

**Swap for every item:** **(a)** `assets/deepcharter/textures/item/<name>.png` (the sprite), `assets/deepcharter/models/item/<name>.json` (the model) and
`assets/deepcharter/items/<name>.json` (the item definition that picks the model). Nothing about items is hard-coded.
What they look like: the seven ore items are shaded lumps, nuggets for the metals and crystal clusters for Einsteinium and Cicatrium; every
other item is drawn as the thing itself (a gear, a valve wheel, a copper coil, a jerry can, a caged headlamp). All are lit from the top left
in the palette's ramps and have a one-pixel dark outline.

---

## 4. Entities and models

None of the entities has a custom 3D model.

**Since #243 the pods have.** The Mole and the Prospector, intact and wrecked, are GeckoLib models with a look file each ([ADR 0040](../adr/0040-a-pod-look-is-a-file-per-chassis-and-the-drill-tier-picks-the-cutter.md), [skins.md](skins.md#pod-models)); the drill tier shows the cutter. The tables below describe the pods as they are now; the pictures are #223's slabs, kept as the "before".

### Mole (`deepcharter:pod`)

![mole-unlit-day-front](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/mole-unlit-day-front.png?raw=true) ![mole-unlit-day-side](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/mole-unlit-day-side.png?raw=true)
![mole-unlit-day-back](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/mole-unlit-day-back.png?raw=true) ![mole-unlit-day-top](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/mole-unlit-day-top.png?raw=true)

The pictures: the old slab, which looked the same from the front, side and back. The Mole now has a front, the cone, and a back.

| | |
|---|---|
| Source | `main/pod/PodRegistry.java`, `main/pod/Chassis.java` (width 1.9, height 2.9, 1 seat), `client/pod/PodGeoRenderer.java`, `client/pod/PodClientRegistry.java` |
| Model | `geckolib/models/pod/mole.geo.json`: the Capsule, a GeckoLib model with the cutter of every drill tier as bone sets ([ADR 0040](../adr/0040-a-pod-look-is-a-file-per-chassis-and-the-drill-tier-picks-the-cutter.md)). |
| Texture | `textures/entity/pod/mole.png` and `mole_glowmask.png` (512 x 512, written by `tools/pod_concepts.py`) |
| Variants | The drill tier shows the cutter (T0 tricone, T1 stacked rings, T2 fluted auger, T3 and up cluster, from `pod/mole.json`). A wreck is the derelict texture, with no rotor. The rotor's blades fold out to lift off and in on landing (folded while it drills), and the hull carries the pod's own paint (ADR 0130): its serial's stock paint until a pilot picks one at the hangar console, coloured from `theme/pod.json`. |
| Vanilla | no |
| Swap | **(a)** a pack replaces `pod/mole.json`, the model or the textures |

Lit and unlit in a dark room (the lights part is a light source round the pod; it adds no glow or lamp to the model):

![mole-unlit-dark-front](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/mole-unlit-dark-front.png?raw=true) ![mole-lit-dark-front](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/mole-lit-dark-front.png?raw=true)
![mole-lit-dark-side](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/mole-lit-dark-side.png?raw=true) ![mole-lit-dark-back](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/mole-lit-dark-back.png?raw=true)

### Prospector (`deepcharter:prospector`)

![prospector-unlit-day-front](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/prospector-unlit-day-front.png?raw=true) ![prospector-unlit-day-side](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/prospector-unlit-day-side.png?raw=true)
![prospector-unlit-day-back](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/prospector-unlit-day-back.png?raw=true) ![prospector-unlit-day-top](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/prospector-unlit-day-top.png?raw=true)

| | |
|---|---|
| Source | `main/pod/PodRegistry.java`, `main/pod/Chassis.java` (width 2.9, height 2.9, 2 seats), `client/pod/PodGeoRenderer.java` |
| Model | `geckolib/models/pod/prospector.geo.json`: longer, two seats side by side, a winch, wider cutters. |
| Texture | `textures/entity/pod/prospector.png` and `prospector_glowmask.png` |
| Variants | As the Mole's, with the cluster from T3 (the Prospector's cap). The wreck is scorched, with one lamp lit. |
| Vanilla | no |
| Swap | **(a)**, as the Mole |

![prospector-unlit-dark-front](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/prospector-unlit-dark-front.png?raw=true) ![prospector-lit-dark-front](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/prospector-lit-dark-front.png?raw=true)
![prospector-lit-dark-side](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/prospector-lit-dark-side.png?raw=true) ![prospector-lit-dark-back](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/prospector-lit-dark-back.png?raw=true)

### Wrecks

A pod whose hull reaches 0 is a wreck: powered off, drawn with the wreck variant of its look file (`client/pod/PodGeoRenderer.java`, `main/wreck/Wrecks.java`): a weathered texture, the derelict Mole without its rotor, the scorched Prospector with one lamp lit.

![wrecks-mole-and-prospector-day](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/wrecks-mole-and-prospector-day.png?raw=true) ![wreck-mole-front-day](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/wreck-mole-front-day.png?raw=true)
![wreck-prospector-front-day](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/wreck-prospector-front-day.png?raw=true)

| | |
|---|---|
| Vanilla | no |
| Swap | **(a)** `wreck` in `pod/<chassis>.json`, and the `_wreck` textures |

### The founding Mole in the hangar

The derelict Mole is a `deepcharter:pod` made with hull 0 (`main/hangar/Hangar.java`), so it is drawn as the derelict Mole; repairing it at the hangar console makes it MOLE-0001 and a working Mole.

![hangar-derelict-mole](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/hangar-derelict-mole.png?raw=true) ![hangar-founding-mole-repaired](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/hangar-founding-mole-repaired.png?raw=true)

Swap: as the Mole.

### Lampless figure (`deepcharter:lampless_figure`)

![lampless-figure-front](https://github.com/pkeppeler/deepcharter/blob/pr-media/423/lampless-figure-front.png?raw=true) ![lampless-figure-side](https://github.com/pkeppeler/deepcharter/blob/pr-media/423/lampless-figure-side.png?raw=true)
![lampless-figure-back](https://github.com/pkeppeler/deepcharter/blob/pr-media/423/lampless-figure-back.png?raw=true) ![lampless-figure-close](https://github.com/pkeppeler/deepcharter/blob/pr-media/423/lampless-figure-close.png?raw=true)
![lampless-figure-dark-no-night-vision](https://github.com/pkeppeler/deepcharter/blob/pr-media/423/lampless-figure-dark-no-night-vision.png?raw=true) ![lampless-figure-fading-by-a-lit-pod](https://github.com/pkeppeler/deepcharter/blob/pr-media/423/lampless-figure-fading-by-a-lit-pod.png?raw=true)

| | |
|---|---|
| Source | `main/creature/LamplessFigure.java` (a normal mob since #449: it comes to a dark pod, clings and drains the tank, [ADR 0046](../adr/0046-the-retained-are-a-monster-that-never-attacks-and-the-lamp-carrier-has-its-own-files.md); the creatures session, #13, is for the rest), `client/creature/LamplessFigureRenderer.java` (built in #250: the Reacher) |
| Model | `assets/deepcharter/geckolib/models/creature/lampless_figure.geo.json`: 23 bones, 47 cubes, 44 px (2.75 blocks) tall, a hard hat with a lamp bracket holding a 2 by 2 pixel lens (the `lantern` bone), no face; written by `tools/lampless_figure.py` |
| Texture | `assets/deepcharter/textures/entity/lampless_figure.png`, 128 x 128: matte black, no texel brighter than 36 of 255 |
| Helmet lamp | `textures/entity/lampless_figure_glowmask.png`: clear except on the lens in the helmet's bracket, a dim amber (no texel brighter than 170 of 255), drawn at full bright for a figure whose lamp is lit (#506: every figure the spawner makes; the rail's figure has none lit) |
| Animations | `assets/deepcharter/geckolib/animations/creature/lampless_figure.animation.json`: `animation.figure.idle` (stooped, head tipped over), `animation.figure.walk` and `animation.figure.cling` (pressed to a pod's hull), all looping |
| Variants | 1 look; the lamp is lit or not; a dead figure goes translucent as it dissolves, and its shadow goes with it |
| Vanilla | **no** |
| Swap | **(a)** the texture, model and animation files, and the glowmask, each a pack file ([skins.md](skins.md)); **(c)** nothing: the renderer only names the ids in `LamplessFigureAssets.java` |

Built from the user's pick, C, the Reacher, of [figure-concepts.md](figure-concepts.md) (#250, [ADR 0044](../adr/0044-the-lampless-figure-is-a-geckolib-model-and-the-reacher.md)). The pictures above are the figure as built, from the design tour; the zombie it replaced is on the left of the before and after pictures in [PR #423](https://github.com/pkeppeler/deepcharter/pull/423).

### Drifters (`deepcharter:drifter`)

| | |
|---|---|
| Source | `main/creature/Drifter.java` (the draw, the swell, the burst), `client/creature/DrifterRenderer.java` and `DrifterMotion.java` |
| Models | `assets/deepcharter/geckolib/models/creature/drifter_<form>.geo.json`, one each for the jellyfish (51 bones, 158 cubes), the sac (43, 305: 65 of the cubes are the skin it tears into, drawn only as it bursts) and the chain (41, 64); written by `tools/drifter.py` |
| Texture and light | `assets/deepcharter/textures/entity/drifter_<form>.png` and `_glowmask.png`, 512 x 512; a swelling form's glowmask is drawn again on top, up to 2.5 times over, as its flare |
| Animations | `assets/deepcharter/geckolib/animations/creature/drifter_<form>.animation.json`: `idle` and `drawn` loop; `swell`, `burst` and `flicker` are read at the moment the drifter's own state says. A form whose `swell` moves the bone `loops` stills its loop as it swells: the sac holds its breath, the chain stops waving. The sac's loops name the moments it puffs `spore_puff`s, and the chain's burst the moment each of its links does and the bone it leaves by (`DrifterPuffs`). The chain alone turns its head to the noise it is drawn to (`DrifterVariant.turnsToNoise`) |
| Variants | 3 forms, each at rest, drawn, swollen and torn |
| Vanilla | sounds: **yes**, the hiss and the burst |
| Swap | **(a)** the texture, model and animation files, and the glowmask, each a pack file ([skins.md](skins.md)) |

### Other entities

The mod's entity types are the ones that `PodRegistry`, `CreatureRegistry` and `RepairRegistry` register. The Notes are blocks, not entities. The tow cable is drawn as a chain
of links ([Other](#7-other)).

---

## 5. Structures

### The colony

Built once at world spawn by `main/colony/ColonyBuilder.java`: an 80 x 80 pad cleared 36 blocks high, with the company town on it, placed from structure files ([ADR 0039](../adr/0039-the-colony-is-placed-from-a-layout-file-and-the-host-has-his-hands-as-a-later-piece.md)). `data/deepcharter/colony/layout.json` names each piece, where it goes from the middle of the square (north is -Z) and where each anchor is; the files in `data/deepcharter/structure/colony/` are the pieces. Both are written by `tools/colony/build.py` from `tools/colony/town.py`, from the colony kit (the Company's riveted plate, red pilasters, brass bands, glass windows, glowing hatches, pipes, lattice girders, sodium lamps, enamel signs, mine track and ore cars). The layout is the user's pick of round 2, layout A, the Pithead Works ([colony-concepts-2.md](colony-concepts-2.md)), with the Host at 10 blocks, and the rest of the town round the square at the same scale: a pod's bay is 4 wide and 4 high, a door is 2 high, a storey is 4 blocks, a player is 1.8. Vanilla: **no** (the buildings are the mod's; the beds, the candle, the lectern, the shelves, the barrels and the spruce furniture are vanilla blocks).
**Swap for the whole colony: (c)** `tools/colony/town.py`, then `tools/colony/build.py`; or **(b)** the layout and structure files in a data pack. The paving, the signs and the buildings' materials are in the structure files.

Overview:

![colony-aerial-south](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/colony-aerial-south.png?raw=true) ![colony-aerial-northwest](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/colony-aerial-northwest.png?raw=true)
![colony-aerial-northeast](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/colony-aerial-northeast.png?raw=true) ![colony-from-straight-above](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/colony-from-straight-above.png?raw=true)
![colony-from-the-south-edge](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/colony-from-the-south-edge.png?raw=true)

A player's walk through it, from the Continuity Office to the hangar (GIF; [MP4](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/colony-walk.mp4?raw=true)):

![colony-walk](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/colony-walk.gif?raw=true)

| Building | Source (`tools/colony/town.py`) | What it is made of | Look now |
|---|---|---|---|
| Pad and ground | `ColonyBuilder.java` (`flatten`, `roughGround`) | Gravel, coarse dirt and packed mud in a noise pattern under the town | A flat plate cut out of the terrain; the streets and the buildings' floors are paved over it |
| Square | `square` | 21 x 21 of riveted plate edged with hazard bands, brass studs, four pipe lamp posts | A dark plate with a yellow and black border |
| Streets | `streets` | Concrete footing, 3 wide along the south row, 5 wide on the west side and on the west road to the gate, and the ways to the office and the Works' bay; the road continues past the gate, laid by `ColonyBuilder` from the layout's `roads` and wearing away to nothing by 100 blocks out (#1908); a bare dig yard beside the apron, edged with a hazard band and a lamp on each corner; caged sodium lamps (`company_lamp`) | Grey paving between the buildings |
| Service apron and terminals | `apron` | A bay of footing concrete off the north side of the west road, hazard bands along its sides, a brass stop line at its back and four steel bollards; the pump, the ore processor and the repair station stand round it, the upgrade and contract terminals on the square's north edge, each two blocks high (#1435, moved off the square in #1908); the processor's brass pipe runs overhead from the Conduit's casing to the processor's back on steel posts, across the west street at Y 6, turning at brass pipe joints (`pipe_run`, #1938) | A painted bay with three terminals round it |
| The Host | `square`, `hands`, `main/colony/FounderStatue.java` | A bronze Founder, 10 blocks tall to his raised hand, on a red plinth 5 blocks high with a brass cornice, floodlights and the plaque OUR FOUNDER. His body is a block display; his hands are another, a piece that the first work order places | A bronze man in a frock coat, one hand lowered and empty, the other raised in welcome once restored, with a slot in his chest |
| Works | `works` | A two-storey Works hall 14 x 11, bay 4 x 4 and a door on the square, a crusher house on its roof, a trussed conveyor from the headframe's bin, two ore bins on legs, a stack, mine track and two ore cars | A red and black ore house with a lit upper floor |
| Headframe and Conduit | `headframe`, `main/colony/Conduit.java` | A black lattice tower 30 blocks tall round the Conduit's casing, a sheave deck with two wheels and a beacon, two skips on ropes, a tipple bin, back legs to the hoist house | A black iron tower over the square's north side |
| Hoist house | `hoist_house` | A Works hall 13 x 7 with the rope ports, a door on the west street, a ladder and a stack | The winding house behind the tower |
| Continuity Office | `office` | A 9 x 9 house, a blue concrete pad (the world spawn), a lectern, shelves with Note N04, a door facing the square | A small house east of the square |
| Hangar | `hangar` | A 15 x 15 Works hall, 8 high, a bay 4 x 4 facing the west street, a hazard-edged pad, the hangar console inside | The largest building; the derelict Mole stands in it |
| Chapel | `chapel` | A 9 x 10 house, a door on the west street, spruce-slab pews, a lit candle on a brass altar, Note N03 | A small house with a candle |
| Bunkhouse | `bunkhouse` | A 14 x 8 house, a door on the south street, eight white beds in two rows | A long house with white beds |
| Pay Office | `pay_office` | A 9 x 9 house, a counter with a grille and a gate, barrels, Note N02 | A house with a brass plaque |
| Personnel Office | `personnel_office` | A 9 x 9 house, a spruce desk, Note N01 | A house with a brass plaque |
| Lamp and Pick | `lamp_and_pick` | A 13 x 11 house, dark windows, a scorch of coal blocks, a counter, stools and barrels, its lit sign over a door that faces the square across the south street | A dark house with a glowing sign |

Close-ups, in the order of the table:

![terminal-row](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/terminal-row.png?raw=true) ![statue-from-the-square](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/statue-from-the-square.png?raw=true)
![statue-close](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/statue-close.png?raw=true) ![statue-hands-from-above](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/statue-hands-from-above.png?raw=true)
![conduit-from-the-square](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/conduit-from-the-square.png?raw=true) ![conduit-from-the-west](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/conduit-from-the-west.png?raw=true)
![conduit-from-the-north](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/conduit-from-the-north.png?raw=true) ![continuity-office-from-the-square](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/continuity-office-from-the-square.png?raw=true)
![continuity-office-inside](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/continuity-office-inside.png?raw=true) ![hangar-from-the-square](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/hangar-from-the-square.png?raw=true)
![chapel-from-the-square](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/chapel-from-the-square.png?raw=true) ![chapel-altar-and-candle](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/chapel-altar-and-candle.png?raw=true)
![bunkhouse-from-the-square](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/bunkhouse-from-the-square.png?raw=true) ![pay-office-from-the-square](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/pay-office-from-the-square.png?raw=true)
![personnel-office-from-the-square](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/personnel-office-from-the-square.png?raw=true) ![lamp-and-pick-from-the-square](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/lamp-and-pick-from-the-square.png?raw=true)

**For the lore session.** The user's round-2 picks call the statue "the Host" (a welcome with one open hand and one empty one, a slot in his chest); the lore canon and the game's text still say "the Founder" (the plaque OUR FOUNDER, the work order "Restore the Founder's hands", `FounderStatue`, the sculpture piece `founder_c`). Which name stands, what the plaque says, and what the slot in his chest is for are the lore session's to decide: `docs/LORE.md` is not edited here. The signs on the buildings are placeholders for the same pass: ORE HOUSE, SHAFT NO 1, OUR FOUNDER, H. COLOM & CO., DEEPER TOGETHER!, and the seven this rebuild added (HANGAR, CONTINUITY, CHAPEL, BUNKHOUSE, PAY OFFICE, PERSONNEL, LAMP & PICK). Each is one line in `tools/colony/signs.py`.

### The terminals in the colony

The five terminals stand on the ground, each two blocks high; each is a mod block ([section 2](#2-custom-blocks)). Their screens are in [section 6](#6-screens-and-huds).

![terminal-fuel-pump](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/terminal-fuel-pump.png?raw=true) ![terminal-ore-processor](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/terminal-ore-processor.png?raw=true)
![terminal-upgrade-terminal](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/terminal-upgrade-terminal.png?raw=true) ![terminal-repair-station](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/terminal-repair-station.png?raw=true)
![terminal-contract-terminal](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/terminal-contract-terminal.png?raw=true)

The hangar console stands in the hangar ([section 2](#2-custom-blocks)). Vanilla: **no**. Swap: **(a)** the block textures; position **(c)** `main/hangar/Hangar.java` (5 east and 3 north of the hangar's anchor, inside the bay).

### The hangar with the derelict Mole

![hangar-derelict-mole](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/hangar-derelict-mole.png?raw=true) ![hangar-derelict-mole-from-the-door](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/hangar-derelict-mole-from-the-door.png?raw=true)
![hangar-derelict-mole-from-the-back](https://github.com/pkeppeler/deepcharter/blob/pr-media/371/hangar-derelict-mole-from-the-back.png?raw=true)

### Structures in layers 1 and 2

Seven kinds, placed by `main/layer/LayerStructures.java` and `StructureSite.java` (one per spacing cell of 384 blocks, in its zone), drawn by
`main/layer/StructureKind.java`. Each has a layer, a zone and a size in code, and the blocks are vanilla. Vanilla: **no** (the structures are the mod's; the blocks are vanilla except the Notes).
**Swap: (c)** the palette and layout are in `StructureKind.java` (lines in the table). There are no structure NBT files or template pools.
These stills use night vision.

| Kind | Layer and zone | Source | Size (blocks) | Made of | Look now |
|---|---|---|---|---|---|
| Topsoil shaft | 1, Topsoil Claims | `StructureKind.java:21` | 3 x 3, full zone height | Stone-brick floor and collar, salvage-timber collars every 8, a ladder, a candle niche with Note N05 | A square shaft with a ladder |
| Benches shaft | 1, Stone Benches | `:28` | as above | as above, Note N06 | as above |
| Deep shaft | 1, Deep Claim | `:35` | as above | as above, Note N07 | as above |
| Gallery | 2, Upper Levels | `:45` | 27 x 5 x 4 | Cobblestone floor, a rail, timber-post props with salvage-timber caps, raw-iron blocks, rubble at one end, a black-concrete board with Note N08 | A collapsed mine gallery |
| Punch clock | 2, Shift Change | `:81` | 17 x 17 x 5 | Polished-andesite floor, two rails, stone-brick pillars, bookshelves, an iron-block clock with a sea lantern, Note N09 | A square station hall |
| Rails | 2, Prospector's Run | `:106` | 65 x 5 x 4 | Coarse-dirt floor, one rail with gaps, timber-beam and salvage-timber sets every 8 | A long timbered drift |
| Wreck | 2, Prospector's Run | `:155`, `ProspectorWrecks.java` | 41 x 19, roof 4 to 9 high (#1678) | Green-shale floor; a breach chimney with a rubble heap and hanging chains; the rail line it fell across, cut; a blackstone furrow between rubble ridges to the wrecked Prospector at hull 0; the rubble bank it stopped against; four of its caged lamps shaken loose; its hold split open (goldium or platinium ore, one or two deep crates); the crew's camp (a timber-beam prop, Note N11 on a plank, a lunch pail on a cold scorch, two bedrolls, the locker barrel); torn plate and grating. Every site is dark but PROSPECTOR-0002's, which has one lamp lit, Note N10 on a plank and the cabin phonograph | A crash scar several times the pod's size, with the crew's camp |

![structure-topsoil-shaft-looking-down](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-topsoil-shaft-looking-down.png?raw=true) ![structure-topsoil-shaft-note-niche](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-topsoil-shaft-note-niche.png?raw=true)
![structure-topsoil-shaft-looking-up](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-topsoil-shaft-looking-up.png?raw=true) ![structure-benches-shaft-looking-down](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-benches-shaft-looking-down.png?raw=true)
![structure-benches-shaft-note-niche](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-benches-shaft-note-niche.png?raw=true) ![structure-benches-shaft-looking-up](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-benches-shaft-looking-up.png?raw=true)
![structure-deep-shaft-looking-down](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-deep-shaft-looking-down.png?raw=true) ![structure-deep-shaft-note-niche](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-deep-shaft-note-niche.png?raw=true)
![structure-deep-shaft-looking-up](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-deep-shaft-looking-up.png?raw=true)

Gallery, punch clock and rails:

![structure-gallery-toward-the-rubble](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-gallery-toward-the-rubble.png?raw=true) ![structure-gallery-quota-board](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-gallery-quota-board.png?raw=true)
![structure-gallery-note-n08](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-gallery-note-n08.png?raw=true) ![structure-punch-clock-overview](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-punch-clock-overview.png?raw=true)
![structure-punch-clock-shelves](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-punch-clock-shelves.png?raw=true) ![structure-punch-clock-lit-clock](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-punch-clock-lit-clock.png?raw=true)
![structure-rails-long-drift](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-rails-long-drift.png?raw=true) ![structure-rails-timbering](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-rails-timbering.png?raw=true)

Wreck sites (PROSPECTOR-0002's, with the lamp and Note N10, and an empty bay):

![structure-wreck-prospector-0002](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-wreck-prospector-0002.png?raw=true) ![structure-wreck-prospector-0002-side](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-wreck-prospector-0002-side.png?raw=true)
![structure-wreck-prospector-0002-back](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-wreck-prospector-0002-back.png?raw=true) ![structure-wreck-the-lamp](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-wreck-the-lamp.png?raw=true)
![structure-wreck-note-n10-on-the-table](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-wreck-note-n10-on-the-table.png?raw=true) ![structure-wreck-from-above](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-wreck-from-above.png?raw=true)
![structure-wreck-prospector-0002-no-night-vision](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-wreck-prospector-0002-no-night-vision.png?raw=true) ![structure-wreck-empty-bay](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/structure-wreck-empty-bay.png?raw=true)

### The Conduit in the layers

The Conduit's casing runs through every layer at the same X and Z. See the [Conduit](#the-colony) row.

---

## 6. Screens and HUDs

All terminal screens share one look, the "CRT": near-black glass, phosphor-green text with a glow made by drawing the
text four times offset by 1 pixel, scanlines every 2 pixels, bloom at the top and bottom edges, a typewriter that types the text.
**Since #246 the screens are physical machine panels** ([terminal-concepts.md](terminal-concepts.md)): the glass is a porthole in the Hatch bulkhead door
(a riveted frame with a hinge, a dogging wheel, a gauge, stencils and a chrome Company nameplate), the buttons are sprite plates with a rotary knob, and the text is
set in Unscii (6 pixels a letter). The stills below were shot before #246 and show the plain CRT: boxed buttons, no frame, the vanilla font. A pack can still switch the
panel off and the screens are drawn as those stills show. The handbook is not a terminal and keeps its own look. Vanilla: **no**.
**Swap: (a)** the frame, the glass, the buttons and the decals (`assets/deepcharter/textures/gui/sprites/panel/`) and `theme/panel.json`, **(c)** the rest: the colours are `client/ui/CrtTuning.java:36-38`; the draw code is `client/ui/CrtDraw.java:15-43`,
`CrtButton.java:23`, and `CrtScreen.java:144` (the typewriter cursor block); the layout of each screen is in its own file.

### Handbook

The "Employee Handbook" item opens a paper book drawn flat: cream paper with ruled lines, a dark-red binding strip on the left, ink text in the vanilla font, red rubber stamps (EMPLOYEE COPY, ISSUED, RESTRICTED, COMING SOON), a black redaction bar, and two tabs (Handbook, Notes); pages: cover, issue slip, Founder's letter,
contents, chapter text pages, a directives page for each chapter (a chapter not yet unlocked is classified: no title, black redaction bars),
an end page, the employment contract (Appendix A), and a Notes tab.

![handbook-opened-from-the-item](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-opened-from-the-item.png?raw=true) ![handbook-page-cover](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-page-cover.png?raw=true)
![handbook-page-slip](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-page-slip.png?raw=true) ![handbook-page-letter](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-page-letter.png?raw=true)
![handbook-page-contents](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-page-contents.png?raw=true) ![handbook-page-chaptertext](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-page-chaptertext.png?raw=true)
![handbook-page-chapter](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-page-chapter.png?raw=true) ![handbook-page-chapter-classified](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-page-chapter-classified.png?raw=true)
![handbook-page-appendix](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-page-appendix.png?raw=true) ![handbook-page-contract](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-page-contract.png?raw=true)
![handbook-notes-tab](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/handbook-notes-tab.png?raw=true)

| | |
|---|---|
| Source | `client/handbook/HandbookScreen.java`, `PaperDraw.java`, `PaperButton.java`, `HandbookScreenTuning.java`, `HandbookPages.java`; the chapters are data: `data/deepcharter/deepcharter/handbook_chapter/*.json` (9), text in `src/lang/en_us/handbook.json` |
| Texture | None. Paper, binding and rules are `fill()` calls; the item sprite is `textures/item/handbook.png`, 16 x 16 |
| Vanilla | no |
| Swap | **(a)** `textures/item/handbook.png`; **(b)** chapter JSON and lang text; **(c)** the paper, `HandbookScreenTuning.java:46-48` (page size 320 x 200 and colours), `PaperDraw.java:21-36` (`sheet`: shadow, paper, ruled lines, binding; `border`), `:66-77` (`stamp`), `:80-113` (redaction bars), `PaperButton.java:16-18` and `:34-35` (tab and button fill), `HandbookScreen.java:390-398` (the sheet and page number), `:428-617` (every page's draw code, with the stamps at `:435`, `:446`, `:531`, `:545-547`, `:555` and the rule and margin `fill()` calls at `:601`, `:607`, `:616`) |

### Dead terminal

A terminal with no power opens no screen: the action bar says where the fuse goes. Source `client/terminal/TerminalScreen.java`, `TerminalScreens.java`.

### Fuel Pump screen

Source `client/fuel/FuelPumpScreen.java`. Shows the parked pod's fuel and a FILL UP button.

![screen-fuel-pump-online](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/screen-fuel-pump-online.png?raw=true)

Swap **(c)**.

### Ore Processor screen

Source `client/market/OreProcessorScreen.java`. The ore price list, the account, sell buttons, the work order.

![screen-ore-processor-online](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/screen-ore-processor-online.png?raw=true)

Swap **(c)**. Prices are data-like tuning in `main/ore/OreType.java:12-18`.

### Upgrade Terminal screen

Source `client/upgrade/UpgradeScreen.java`. The fourteen part tracks of the parked pod (the console, #502, is the last).

![screen-upgrade-terminal-online](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/screen-upgrade-terminal-online.png?raw=true)

Swap **(c)**.

### Repair Station screen

Source `client/repair/RepairStationScreen.java`. Hull repair and consumables for the parked pod. At 854 x 480 (GUI scale 2) the intro text wraps to two lines and the screen shows four of ten rows, with CLOSE and a SCROLL hint below them.

![screen-repair-station-online](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/screen-repair-station-online.png?raw=true)

Swap **(c)**.

### Hangar Console screen

Source `client/hangar/HangarScreen.java`. Sells a bare Mole to a player who has none (the first is issued free), restores the nearest wreck or scraps one after asking (#2499), and writes off the player's own wreck for debt.

![screen-hangar-console-online](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/screen-hangar-console-online.png?raw=true)

Swap **(c)**.

### Contract Terminal screen

Source `client/charter/terminal/ContractScreen.java`; the one terminal that is online from the start. A refused press is told under the header on every terminal's page, in the `refusalColor` of `theme/crt.json` (`client/terminal/TerminalViewScreen.java`). A press that worked and shows nowhere else on its page (parts moved, a tug, a restore, salvage crates, the pump's reserve tank) is told in the same place, in the phosphor colour (#2534).

![screen-contract-terminal](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/screen-contract-terminal.png?raw=true)

Swap **(c)**.

### Pod screen

Opened by sneaking and using a pod, or with the inventory key from a seat (#1270, #1537), as on a horse: `PodEntity` is a `HasCustomInventoryScreen`. Source `client/pod/PodScreen.java`, on the CRT menu screen
(`client/ui/CrtMenuScreen.java`) the terminals' slot screens use: the part slots, the fuel slot and its gauge, and a page of the hold beside the inventory. Vanilla: **no**.

It has room for four rows of seven parts and five rack slots (#2361); one line under the parts says a refusal, what loose ore costs, or the intro. `PodScreenLayoutClientTest` fails when a part track or a rack slot has no room left, or when any two things on the screen overlap or leave the content.

A window with less content than that (a 320 x 240 GUI) gets a narrow layout (#2365): the pack stays at the bottom, and the tabs beside it turn what is over it between PARTS (parts, fuel, readouts, rack) and CARGO (the same hold page, hopper, strongbox). The hold count moves to the title's line. It moves only the client's slots (`client/pod/mixin/SlotPositionAccess`), so the menu, its page and every click are the same in both. A shift-click that the server took into a slot of the view not shown is said on the message line (`PodMovedPayload`). `PodScreenNarrowClientTest` holds that.

Swap **(a)** the CRT theme, as for the terminals, **(c)** the layout, `pod/PodMenu.java` and `client/pod/PodScreen.java`.

### Inventory (vanilla)

The inventory screen is vanilla, unchanged (the item gallery stills show it). Swap **(a)** vanilla GUI textures.

### UI kit demo

`test/support/CrtDemoScreen.java` (a test source) is a development demo of the CRT kit and is not reachable in play. Not shot.

### Pod status HUD

Since #247 a seated pilot gets the Ribbon cockpit instead (a band of gauges along the top edge, the scanner hung from its right end, the readout on a plate under it: [cockpit-concepts-2.md](cockpit-concepts-2.md)); what follows is the plain HUD, which shows on foot never, and while seated only when a pack turns the cockpit off or the GUI is under 320 x 240. Top left, while riding a pod: four white lines of plain text in the vanilla font ("Hull 70/100", "Fuel 61%", "Cargo 2", "Depth 14 m"), and
"STRANDED" when stranded, and a red "HULL BURNING" line while lava burns the hull (`podBurningColor` in `theme/hud.json`). A pod with a heat shield (#482) swaps it, while the glaze has bricks, for "GLAZE HOLDING  12 BRICKS LEFT" in the same colour, and adds "GLAZE SPENT" to "HULL BURNING" when they run out. A pod with a seep sounder (#373) adds magenta lines (`podSounderColor`): "SEEPAGE 3" (slabs down to a gas pocket under the pod), "BLEEDING SEEPAGE" while the drill waits on a pocket, and "SEEPAGE BESIDE E S" for the sides a sidestep would meet one on (tier 2). Every pod gets an amber line (`podHardLandingColor`) when its hull would not outlast the breach crust (#378): "CRUST 7 DOWN  HULL 20, IT TAKES 24", or "IN THE CRUST ..." once in it. A pod with a breach brace adds "BRACE WAITS  STOP THE DRILL", "BRACING  BURNING ORE FOR HULL" or "BRACE HAS NO ORE TO BURN". No frame, no icons. Where these lines would lie over chat (#2588), the readout ends above chat's lines: notes drop, short lines share rows, and then the lowest in `PodStatusHud.URGENCY` go, counted as "+2 MORE". Source `client/pod/PodStatusHud.java` (the source calls it "Plain text readout... the real HUD design comes later").
Vanilla: **no**. Swap **(c)** `PodStatusHud.java:23` (colour), `:54-56` (layout).

![hud-pod-status-and-altimeter-surface](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/hud-pod-status-and-altimeter-surface.png?raw=true) ![hud-pod-in-third-person-surface](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/hud-pod-in-third-person-surface.png?raw=true)

### Scanner HUD

Top right, while riding a pod with a scanner part: a titled grid map ("SCANNER MK 1") of the cells around the pod, one flat colour per cell kind (air `#101820` near-black, rock `#5C5248` brown-grey, ore `#E8E8F0` white,
gold ore `#FFD21E` yellow, gas `#E040E0` magenta from tier 3, the pod `#38F06E` green, frame black). Tier 1 covers 13 x 11 cells (6 each side along the facing, 2 up, 8 down), 3 pixels
a cell; the area grows with the tier up to tier 5 (#1507, [mechanics.md](mechanics.md#scanner-ranges-and-the-full-view-1507-a)). Source `client/scanner/ScannerHud.java`,
`main/scanner/ScannerTuning.java:30-32`. Vanilla: **no**. Swap **(c)** `ScannerTuning.java:30-32` (colours, cell size), `ScannerHud.java:106-128` (draw).

![hud-scanner-tier-1-surface](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/hud-scanner-tier-1-surface.png?raw=true) ![hud-scanner-tier-4-layer-2](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/hud-scanner-tier-4-layer-2.png?raw=true)

### Altimeter

Top centre, always on while in a world: white vanilla text "46 m" (depth in metres, one block to a metre, negative below sea level), which jitters during a breach.
Source `layer/Altimeter.java`, `client/layer/BreachHud.java`. Visible in every HUD still. Vanilla: **no**.
Swap **(c)** `BreachHud.java:27` (colour), `:36-43` (position).

![hud-altimeter-layer-1-floor](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/hud-altimeter-layer-1-floor.png?raw=true)

### Account HUD

Left, in the row under chat's lowest line (#1919: `accountChatGap` 2 below it, so chat closed or open never covers it and its input box is lower still; `accountY` 0.645 only on a GUI too narrow for it there, such as 213 x 120): the charter name and balance ("Design Tour Co.  $5000") in CRT green, in the same spot on foot and in the pilot's seat
(#1642: it is no longer a row of the cockpit's plate). Where the whole line would run into the cockpit on a narrow GUI, it shows the balance alone. Source `client/market/AccountHud.java`. It is in the pod HUD stills above. Vanilla: **no**. Swap **(c)** `AccountHud.java:41`.

### Transmission overlay

A CRT panel in the middle of the screen that types a message out: a coloured header (green for live, red for an unknown sender, amber for a relay)
and the body text. Source `client/transmission/TransmissionHud.java`, `TransmissionOverlay.java`; the messages are data
(`data/deepcharter/transmissions.json`, 19 entries; the body text is placeholder). Vanilla: **no**.
Swap **(b)** `transmissions.json` and `src/lang/en_us/transmission.json`; **(c)** `TransmissionOverlay.java:34-40` (colours), `TransmissionHud.java:36`
(panel fill), `:52-88` (layout).

![hud-transmission-t05](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/hud-transmission-t05.png?raw=true) ![hud-transmission-t06](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/hud-transmission-t06.png?raw=true)
![hud-transmission-t02](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/hud-transmission-t02.png?raw=true) ![hud-transmission-surface_arrival](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/hud-transmission-surface_arrival.png?raw=true)

### Breach HUD

When a player crosses a layer, the whole screen fades to black (about 20 ticks: 8 in, 4 black, the rest out) while the altimeter shakes by up to 3 pixels, then a
transmission types. Source `client/layer/BreachEffects.java`, `BreachHud.java`. Vanilla: **no**. Swap **(c)** `BreachEffects.java:15-20` (timings and
jitter), `BreachHud.java:46-52` (a black `fill()`).

![hud-breach-fade](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/hud-breach-fade.png?raw=true)

### Other vanilla UI that shows

The "Press Left Shift to dismount" line (also while seated), the hotbar (shown while seated again since #1457), health and hunger bars (hidden while seated since #247), the crosshair, and the chat are vanilla. Swap **(a)** vanilla GUI assets.
There are no advancement or recipe toasts and no beginner tutorial hints (see Advancements below), and the locator bar is off.

---

## 7. Other

### Particles

The mod defines `deepcharter:dust_mote`, and for a Drifter's gas `spore_gas`, which draws nothing and strews `spore_mote`s to its edge, and `spore_puff`, the breath of a spore sac and what a bulb of a chain leaves as it pops. The tow line is not a particle since #508: `client/pod/TowChainRenderer` draws links along a hanging curve (`TowChain`) from `textures/item/tow_chain.png` and `theme/tow.json`. Vanilla: **no**. Swap: **(a)** that texture, or **(b)** the `tow` theme area.
Not shot: it needs two pods and a tow cable in motion (the `m2-towing` scenario shows it).

### Lighting

- **Pod lights.** A powered pod with a lights part holds one vanilla `minecraft:light` block in its own column and moves it with the pod
  (`main/pod/PodLights.java:25`, ADR 0024). The light level is the part's tier value from `main/upgrade/UpgradeTuning.java`. No lamp or beam is drawn. Vanilla: **partly**
  (the light block). Swap **(c)** `PodLights.java:86` and the tier values in `UpgradeTuning.java`.
- **Dimension light.** Layer ambient light and colour: [layers](#layer-1-deepcharterlayer_1), set in the dimension type JSON. Swap **(b)**.
- **Candles, lanterns, lava.** Vanilla light sources used in structures: the chapel candle, the shaft candles, the punch-clock sea lantern, the wreck lamp, lava.

![mole-lit-dark-front](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/mole-lit-dark-front.png?raw=true) ![prospector-lit-dark-front](https://github.com/pkeppeler/deepcharter/blob/pr-media/317/prospector-lit-dark-front.png?raw=true)

### Sounds and music

Only names and uses are given here. No audio is copied, played into a recording, or published.

- The sound events are in `main/sound/DeepSound.java`, registered in `main/sound/SoundRegistry.java`. Each is mapped in `assets/deepcharter/sounds.json`. Since #249 the pod engines and rotor,
  the drill's dig and blocked, the terminal's power-on and online chord and the UI sounds point at OGGs of ours (`assets/deepcharter/sounds/`, each made by a recipe in `tools/sounds/`), and since #1700 so do
  an ore dropping into the hold, the overload's thud, the crash (lower and louder the harder the hit), refuelling, the nanobots, the sonar's ping, the terminals' confirm, the pad's ride, an incoming transmission, a roof bolt and the suit's warning. The layers' music
  slots are silent. No event plays a vanilla Minecraft sound since #2448 (`tools/tests/test_vanilla_standins.py` keeps it so). A private audio pack (built by `tools/build-audio-pack.sh` from files that stay out of the repo) replaces
  them at play time through `tools/audio-pack-map.txt`; the drone beds, the Lamp Hymn and the online chord have no original and are not in it. Vanilla: **partly**.
- The surface wind (`ambient.surface_loop`) plays at about -37 LUFS with a gust range of 3 LU, under the pod, the terminals and speech: typing clicks peak over it, and the groan stands at most 6 LU over it (#2252, `SurfaceWindTest` in `tools/tests/test_soundgen.py`).
- Each layer's drone plays at about -31 LUFS, its loudest 0.4 s at least 6 LU under the pod loops and over the surface wind; its creak and knock stand at most 6 LU over it. While Hal's radio, a transmission or a terminal's hum plays it ducks to at least 6 LU under them (#2304, `LayerDroneTest`, ADR 0109).
- The drone beds (#249) are `ambient_sounds` in each biome: `ambient.surface_loop` with `ambient.surface_groan`, `ambient.layer_1_loop` with its creak and knock, `ambient.layer_2_loop` with its creak and knock. The Lamp Hymn
  (`hymn.colony`, `hymn.layer_1`, `hymn.layer_2`) plays from `main/sound/HymnMoments.java` on founding or joining a charter, going down a breach and coming up into the colony; its first three
  notes (`hymn.chapter`, about four seconds) play to each online member when a handbook chapter's last directive is done (`handbook/HandbookEvents.CHAPTER_COMPLETED`, fired by
  `HandbookProgress.sweep`, never for progress already held on joining). The phrase is queued: it plays on the next tick at the earliest, not
  while a repaired machine's chord rings, and not at all if that player's hymn is still playing then (#1267).
- Groups and where they play: pod (engine idle, drive, drill side and down, rotor, the operator's launcher `pod.launcher_fire` and arm `pod.arm_reach`, the brick press `pod.brick_press` for each brick, crash, explosion, the seep sounder's hiss `pod.seep_hiss`, repeating faster as a gas pocket nears, the heat shield's crackle `pod.glaze_burn` for each brick it burns, the signal decay's crackle `pod.signal_crackle` and the line running down `pod.signal_lost`, #502, the cab leak's water `pod.cab_leak` and the low air's taps `pod.air_low`, to the riders only, #2171), drill (dig, blocked, dynamite,
  plastic), cargo (collect, jettison, full), fuel (low, refuel), repair (nanobots), breach (rumble), the roof bolt, the crashed lander coming down (`lander.fall`, heard 64 blocks off, #471), scanner (ping), UI (typewriter, hover, select, confirm,
  purchase, sale, error, refused), terminal (power on, online chord, teleport; a repair that brings a terminal online plays the power-on and the chord in the world where the repairer stands, `main/sound/TerminalSounds.java`, #1267), transmission (incoming, menace), alarms (fuel critical, hull critical), the suit (warning).
- Music: `deepcharter:music.layer_1` plays in layer 1 and `music.layer_2` in layer 2, each every 600 to 1800 ticks, set in the dimension types; the shipped sound is three seconds of
  silence, and the private pack (original `BGM_main` and `BGM_core`) fills them. `music.terminal` loops while a terminal screen is open (`client/sound/TerminalMusic.java`) and plays the terminal's hum (ours). No vanilla music plays on the
  surface or in a layer: a surface biome sets an empty `background_music`. Engine loops are `client/sound/PodLoops.java`; the typewriter click is `client/sound/TypewriterSound.java`;
  the low-fuel beep is `client/pod/LowFuelBeep.java`.
- Swap: **(a)** `assets/deepcharter/sounds.json` (point an event at other files), or a resource pack; **(b)** the music event per dimension in the dimension type JSON;
  **(c)** nothing visual.

### Fonts

Since #246 the mod ships one font: Unscii 2.1 (`unscii-8`, public domain), `assets/deepcharter/font/unscii-8.ttf`, as the font id `deepcharter:terminal` (`font/terminal.json`), set at size 6.
Every terminal screen's text goes through it (`client/ui/CrtText.java`); it is used only while a terminal screen is open with the machine panel on. Every other screen and HUD uses vanilla's default font.
The CRT glow is made by drawing the font in green with a 1-pixel halo (`client/ui/CrtDraw.java:29-34`). Vanilla: **yes** (the font of everything but the terminals). Swap **(a)** a resource-pack font
(a pack's own `font/terminal.json` adds providers, which the game tries before Unscii); the halo is **(c)**.

### Advancements and toasts

The handbook's directive advancements (`data/deepcharter/advancement/handbook/`) have no display, so nothing draws them: they drive the handbook's chapters and show no toast. Vanilla's own
advancements are not loaded (`handbook/mixin/ServerAdvancementManagerMixin`, ADR 0067), so there are no advancement toasts and no recipe unlocks from them. The advancements key (L) and the pause menu's
Advancements button open the handbook screen (`client/handbook/HandbookKeys`). The locator bar is off (`surface/SurfaceWorldRules`). Vanilla's beginner tutorial ("Find a tree") is kept off
in our worlds (`client/handbook/mixin/TutorialMixin`, ADR 0221). Nothing here to restyle.

### Not there at all

Nothing of these exists yet, so there is nothing to restyle and each one is new work:

- **Creative tab.** No `CreativeModeTab` is registered, so the mod's items and blocks are in no creative inventory tab.
- **Mod icon.** `fabric.mod.json` has no `icon` field, and `assets/deepcharter/` has no icon file, so the mod list shows the default icon.
- **Block entity renderer.** No `BlockEntityRenderer` is registered. Every block, the terminals included, is drawn by its blockstate and model only.

---

## Placeholders

Already marked placeholder in code or issues:

- ~~**Pod model (Mole, Prospector, wrecks):** `client/pod/PodRenderer.java:19`: "Placeholder model", a scaled vanilla block~~ Done in #243: GeckoLib models, see [ADR 0040](../adr/0040-a-pod-look-is-a-file-per-chassis-and-the-drill-tier-picks-the-cutter.md)
- ~~**Lampless figure (behaviour):** `main/creature/LamplessFigure.java:20` ("PLACEHOLDER until the creatures session (#13)"), `CreatureRegistry.java:19`; its look is built since #250; issue #83 "M2 (placeholder): the lampless figure"~~ Done in #449 for the Retained as a mob: [ADR 0046](../adr/0046-the-retained-are-a-monster-that-never-attacks-and-the-lamp-carrier-has-its-own-files.md); the other creatures, and the Chairman, are the creatures session (#13)
- **Pod status HUD:** `client/pod/PodStatusHud.java:19`: "Plain text readout of the ridden pod; the real HUD design comes later"
- **Transmission texts:** `src/lang/en_us/transmission.json:10-27`: every body of T01 to T18 starts "[PLACEHOLDER Txx: the lore session writes this text]"
- ~~**All sounds and music**~~ Done in #249, #1700 and #2448: every sound event the mod plays is ours; blocks still make Minecraft's own sounds when they are broken, placed or walked on (their `SoundType`), doors, gates, buttons and plates when they move (`BlockSetType`, `WoodType`), and a piece of the crashed lander breaks with its block's own (`LanderFall`); the layers' music slots are silent, and a private audio pack (#57) may still replace what it maps
- **Text, sounds and models in general:** `docs/PLAYING.md:45`: "only the surface and layers 1 and 2 exist, with placeholder text and models. The lore and the creatures are unfinished."
- **Handbook chapter text test fixtures:** `src/gametest/.../evidence/HandbookScreenScenario.java` uses "PLACEHOLDER:" chapter titles; the shipped chapters do not

---

## Hard-coded visuals

Every look that is fixed in Java and cannot be replaced by swapping a resource-pack file or a data value. These block a drop-in reskin.

**Since #226** the UI rows (CRT look and drawing, handbook paper, pod status HUD, scanner HUD, altimeter, account HUD, transmission overlay, breach fade) are resource-pack data, no longer fixed in Java: see [skins.md](skins.md). Their `file:line` entries below are as of #227. What stays in Java from those rows: the position and size of each terminal screen's widgets, and the scanner's reach.

| Visual | What is fixed | Where |
|---|---|---|
| ~~Pod models~~ | Done in #258 (item models) and replaced in #243 ([ADR 0040](../adr/0040-a-pod-look-is-a-file-per-chassis-and-the-drill-tier-picks-the-cutter.md)): each chassis is a GeckoLib model, textures and a look file a pack replaces, and the drill tier map is data. | `client/pod/PodGeoRenderer.java`, `PodLook.java`, `assets/deepcharter/pod/` |
| ~~Lampless figure model~~ | Done in #250 ([ADR 0044](../adr/0044-the-lampless-figure-is-a-geckolib-model-and-the-reacher.md)): the Reacher is a GeckoLib model, a texture and an animation file a pack replaces. | `client/creature/LamplessFigureRenderer.java`, `LamplessFigureAssets.java` |
| CRT look (all terminal screens, account HUD, transmissions) | Colours (background `#050A06`, phosphor `#7CFC9A`, dim `#2E7A45`, hover `#123D20`), scanline spacing 2 and colour, glow, bloom, padding, typewriter speed | `client/ui/CrtTuning.java:36-38` |
| CRT drawing | Background fill, scanlines, bloom bands, 4-way halo text, 1-pixel frames, button fill | `client/ui/CrtDraw.java:15-43`, `client/ui/CrtButton.java:23`; the typewriter cursor block is `client/ui/CrtScreen.java:144` |
| Each terminal screen's layout | Fixed GUI coordinates and text; no textures | `client/terminal/TerminalScreen.java`, `client/fuel/FuelPumpScreen.java`, `client/market/OreProcessorScreen.java`, `client/upgrade/UpgradeScreen.java`, `client/repair/RepairStationScreen.java`, `client/hangar/HangarScreen.java`, `client/charter/terminal/ContractScreen.java` (refusal colour `:48`) |
| Handbook paper | Page size 320 x 200, paper `#F1E4C3`, edge `#C9B48A`, binding, ink `#111111`, margin ink, stamp, redaction bars; every page element is `fill()` and `text()` | `client/handbook/HandbookScreenTuning.java:46-48`, `PaperDraw.java:21-36` (`sheet`: shadow, paper, ruled lines, binding; `border`), `:66-77` (`stamp`), `:80-113` (redaction bars), `PaperButton.java:16-18` and `:34-35` (tab and button fill), `HandbookScreen.java:390-398` (the sheet and page number), `:428-617` (every page's draw code, with the stamps at `:435`, `:446`, `:531`, `:545-547`, `:555` and the rule and margin `fill()` calls at `:601`, `:607`, `:616`) |
| Pod status HUD | White text lines at top left, margin 4 | `client/pod/PodStatusHud.java:22-23`, `:54-56` |
| Scanner HUD | Cell colours (air, rock, ore, gold, gas, pod, frame), 3-pixel cells, margin 4, panel layout, white title | `main/scanner/ScannerTuning.java:30-32`, `client/scanner/ScannerHud.java:35-37`, `:106-128` |
| Altimeter | White text at top centre, margin 4 | `client/layer/BreachHud.java:26-27`, `:36-45` |
| Account HUD | CRT-green text at the left, below the middle | `client/market/AccountHud.java:21`, `:41` |
| Transmission overlay | Panel fill `#EA050A06`, text `#7CFC9A`, relay `#FFC857`, unknown sender `#FF5A4F`, panel size and position, cursor block | `client/transmission/TransmissionOverlay.java:34-40`, `TransmissionHud.java:30-36`, `:52-88` |
| Breach fade | Black full-screen fill, fade timings (20 ticks: 8 in, 4 black), jitter 3 pixels over 10 ticks | `client/layer/BreachEffects.java:15-20`, `client/layer/BreachHud.java:46-52` |
| Colony layout and buildings | Every building, its size, position and blocks, the paving, the Host and the pipe | `tools/colony/town.py` (then `tools/colony/build.py`), `data/deepcharter/colony/layout.json`, `data/deepcharter/structure/colony/*.nbt`; the ground noise in `main/colony/ColonyBuilder.java`, the Host's hands in `main/colony/FounderStatue.java`, the Conduit in `main/colony/Conduit.java` |
| Layer structures | The size, blocks and layout of the 7 structures, and where Notes and candles sit | `main/layer/StructureKind.java:21-150` |
| Pod lights | A vanilla light block at the pod's position; the level comes from the part's tier value; no lamp is drawn | `main/pod/PodLights.java:25-90`, `main/upgrade/UpgradeTuning.java` |
| ~~Tow cable~~ | Done in #508: a rendered chain of links (`client/pod/TowChainRenderer.java`, `TowChain.java`) between the two pods, from the attachment | `client/pod/TowChainRenderer.java` |
| Colony terminals' facing and place | All face south in a row at z -8, both halves placed by `TerminalBlock.place` | `main/colony/ColonyBuilder.java` (`terminals`), the anchors in `tools/colony/town.py` |

---

## Vanilla Minecraft, unchanged or reused

- **Unchanged:** the surface's sky, sun, moon, clouds, weather and night monsters (its terrain, biomes and blocks are ours since #240), the font, the hotbar and inventory screens, health and hunger bars,
  the crosshair, chat, the particle used for the tow cable, the light block, every block in the colony and the structures except the terminals, the Conduit and the Notes.
- **Reused as the look of a mod thing:** Mole (raw copper block), Prospector (iron block), wrecks (coal block), the Gas Pocket's
  texture (stone), what a block sounds like when it is broken, placed, walked on, opened or pressed, the layer rock (stone).

---

## The design tour

Two runs of one commit give the same stills, apart from one that can differ a little (`colony-aerial-northwest`): see [evidence.md](../../.claude/skills/deepcharter-conventions/evidence.md).

`design-tour` shoots these stills (name = file name on `pr-media`, under `227/`). The tour was reshot in full at `5a844375` for #1813; the list below is out of date (#1823).

1. `handbook-opened-from-the-item`
2. `handbook-page-cover`
3. `handbook-page-slip`
4. `handbook-page-letter`
5. `handbook-page-contents`
6. `handbook-page-chaptertext`
7. `handbook-page-chapter`
8. `handbook-page-chapter-classified`
9. `handbook-page-appendix`
10. `handbook-page-contract`
11. `handbook-notes-tab`
12. `items-gallery-1`
13. `items-gallery-2`
14. `surface-south-noon`
15. `surface-east-noon`
16. `surface-west-noon`
17. `surface-north-noon`
18. `sky-up-noon`
19. `surface-south-dusk`
20. `sky-up-dusk`
21. `surface-north-night`
22. `sky-up-night`
23. `colony-aerial-south`
24. `colony-aerial-northwest`
25. `colony-aerial-northeast`
26. `colony-from-straight-above`
27. `colony-from-the-south-edge`
28. `terminal-fuel-pump`
29. `terminal-ore-processor`
30. `terminal-upgrade-terminal`
31. `terminal-repair-station`
32. `terminal-contract-terminal`
33. `terminal-row`
34. `statue-from-the-square`
35. `statue-close`
36. `statue-hands-from-above`
37. `continuity-office-from-the-square`
38. `continuity-office-inside`
39. `hangar-from-the-square`
40. `chapel-from-the-square`
41. `chapel-altar-and-candle`
42. `bunkhouse-from-the-square`
43. `pay-office-from-the-square`
44. `personnel-office-from-the-square`
45. `lamp-and-pick-from-the-square`
46. `conduit-from-the-square`
47. `conduit-from-the-west`
48. `conduit-from-the-north`
49. `hangar-derelict-mole`
50. `hangar-derelict-mole-from-the-door`
51. `hangar-derelict-mole-from-the-back`
52. `terminal-fuel-pump-dead`
53. `terminal-ore-processor-dead`
54. `terminal-upgrade-terminal-dead`
55. `terminal-repair-station-dead`
56. `terminal-hangar-console-dead`
57. `screen-fuel-pump-online`
58. `screen-ore-processor-online`
59. `screen-upgrade-terminal-online`
60. `screen-repair-station-online`
61. `screen-contract-terminal`
62. `screen-hangar-console-online`
63. `hangar-founding-mole-repaired`
64. `mole-unlit-day-front`
65. `mole-unlit-day-side`
66. `mole-unlit-day-back`
67. `mole-unlit-day-top`
68. `prospector-unlit-day-front`
69. `prospector-unlit-day-side`
70. `prospector-unlit-day-back`
71. `prospector-unlit-day-top`
72. `wrecks-mole-and-prospector-day`
73. `wreck-mole-front-day`
74. `wreck-prospector-front-day`
75. `block-gallery-1`
76. `block-gallery-2`
77. `block-gallery-3`
78. `mole-unlit-dark-front`
79. `prospector-unlit-dark-front`
80. `mole-lit-dark-front`
81. `mole-lit-dark-side`
82. `mole-lit-dark-back`
83. `prospector-lit-dark-front`
84. `prospector-lit-dark-side`
85. `prospector-lit-dark-back`
86. `lampless-figure-dark-no-night-vision`
87. `lampless-figure-front`
88. `lampless-figure-side`
89. `lampless-figure-back`
90. `lampless-figure-close`
91. `lampless-figure-by-a-lit-pod`
92. `screen-pod-cargo`
93. `hud-pod-status-and-altimeter-surface`
94. `hud-pod-in-third-person-surface`
95. `hud-scanner-tier-1-surface`
96. `layer-1-cave-as-played-no-light`
97. `layer-1-cave-south`
98. `layer-1-cave-west`
99. `layer-1-cave-north`
100. `layer-1-cave-east`
101. `layer-1-cave-up`
102. `layer-1-cave-down`
103. `structure-topsoil-shaft-looking-down`
104. `structure-topsoil-shaft-note-niche`
105. `structure-topsoil-shaft-looking-up`
106. `structure-benches-shaft-looking-down`
107. `structure-benches-shaft-note-niche`
108. `structure-benches-shaft-looking-up`
109. `structure-deep-shaft-looking-down`
110. `structure-deep-shaft-note-niche`
111. `structure-deep-shaft-looking-up`
112. `layer-1-breach-crust-floor`
113. `layer-1-breach-crust-floor-low`
114. `layer-1-breach-crust-broken`
115. `hud-altimeter-layer-1-floor`
116. `hud-breach-fade`
117. `hud-transmission-t05`
118. `hud-transmission-t06`
119. `layer-2-cave-as-played-no-light`
120. `layer-2-cave-south`
121. `layer-2-cave-west`
122. `layer-2-cave-north`
123. `layer-2-cave-east`
124. `layer-2-cave-up`
125. `layer-2-cave-down`
126. `hud-scanner-tier-4-layer-2`
127. `structure-gallery-toward-the-rubble`
128. `structure-gallery-quota-board`
129. `structure-gallery-note-n08`
130. `structure-punch-clock-overview`
131. `structure-punch-clock-shelves`
132. `structure-punch-clock-lit-clock`
133. `structure-rails-long-drift`
134. `structure-rails-timbering`
135. `structure-wreck-prospector-0002`
136. `structure-wreck-prospector-0002-side`
137. `structure-wreck-prospector-0002-back`
138. `structure-wreck-the-lamp`
139. `structure-wreck-note-n10-on-the-table`
140. `structure-wreck-from-above`
141. `structure-wreck-prospector-0002-no-night-vision`
142. `structure-wreck-empty-bay`
143. `hud-transmission-t02`
144. `hud-transmission-surface_arrival`
