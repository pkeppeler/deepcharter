---
status: accepted
---

# The vanilla furnace and chest are restyled in place by resource override

Issue [#1421](https://github.com/pkeppeler/deepcharter/issues/1421): a playtester found the first furnace and chest they placed in vanilla's look, which breaks the colony's one material language ([art direction](../design/art-direction.md)). The user picked the looks from the concept round (2026-11-26): furnace A, the **firebox** (a squat riveted firebox on skids with a slotted firedoor, a brass gauge and a flue), and chest B, the **supply crate** (a framed freight crate with corner castings, corrugated panels and twin doors). The issue asks that vanilla behaviour and recipes stay the same. This amends the rule in [ADR 0051](0051-the-rock-of-layers-1-and-2-is-the-mods-own-blocks-and-the-lava-is-redrawn.md) and `tools/textures/texgen.py` that the mod overrides no vanilla block.

## Decision

- **The vanilla blocks keep their ids; only their look changes.** `minecraft:furnace` and `minecraft:chest` stay the blocks every recipe, hopper, comparator, recipe book and saved world already names. The mod ships a few files under `assets/minecraft/` that point at its own art (`texgen.RESTYLED` lists them, and `test_texture_packs` pins every vanilla file the mod ships):
  - `models/block/furnace.json` and `furnace_on.json` take `deepcharter:block/company_furnace` and `company_furnace_lit` as their parents, so vanilla's blockstate, the item and every facing draw the firebox. The lit model adds a glowing plane over the firedoor's slots (`light_emission` 15); the block's own light stays vanilla's.
  - `items/chest.json` draws the crate's three models closed, and `models/block/chest.json` gives a broken chest the crate's bits.
  - `textures/gui/container/furnace.png`, `generic_54.png` and the furnace's flame and arrow sprites are the Company panel (`tools/textures/containers.py`): enamel in a riveted steel frame, steel slot wells where vanilla's slots are. The enamel stays light because vanilla draws the screens' titles in dark grey. `generic_54` serves every chest-like screen (chest, double chest, barrel, ender chest, minecart chest), so they all take the panel.
- **The firebox does not hide its neighbours' faces.** Vanilla counts a furnace a whole occluder, so a block beside or on the smaller firebox would skip the face it turns to it and the world would show through the gaps. `FurnaceBlockMixin` gives `FurnaceBlock` no occlusion shape and keeps vanilla's light dampening of 15; its Javadoc names the two methods. `CompanyFurnaceTest` pins the rest as vanilla's: light, collision, redstone. The flue stays inside the block, because a hopper on a furnace is common and a flue through it would show.
- **The crate draws through a renderer of its own.** Vanilla draws the chest's lid in code, so a restyle of the model alone cannot give the crate doors. `SupplyCrateRenderer` replaces vanilla's renderer for the chest's block entity type and draws three block models (`supply_crate`, `supply_crate_door_west`, `supply_crate_door_east`), which a Fabric model-loading plugin loads. The doors swing out on hinges at the front corners by up to 105 degrees, eased like vanilla's lid. A copper chest, which shares the type, goes back to vanilla's renderer, as does the trapped chest, whose type the crate does not take. The crate stays inside vanilla's single-chest box (1 to 15 across, 14 high), so its outline and collision match what is drawn; its corner castings stand half a pixel proud. The exception is the double chest: each half draws a whole crate, so it reads as two crates side by side, while its outline and collision run to the shared edge, which leaves a 2 px seam between the crates that the outline covers. One long crate is #1842.
- **Copper chests stay vanilla's** until #1843 restyles them; they share the chest's type, so the crate's renderer hands them to vanilla's.
- **The art is drawn fresh.** The block textures are texgen recipes (`company_furnishings.json`) in the mod's palette; the screens come from `containers.py`. Neither copies a vanilla pixel.

## Considered options

- **New Company blocks (`deepcharter:company_furnace`, `deepcharter:supply_crate`).** Rejected: every vanilla recipe that makes or takes a furnace or a chest would have to change or be duplicated (the issue keeps recipes the same), worlds already hold vanilla furnaces and chests that would keep the old look, and vanilla's block entity types would need the new blocks added to their valid blocks. The override gives the same look with no data change.
- **A full-cube firebox.** Rejected: the user's pick is the silhouette, skids and flue included; a cube would need no mixin but would lose the shape the round was about.
- **The flue above the block, as in the concept.** Rejected: a hopper, a second furnace or a slab on top would show the flue poking through it.
- **A double chest as one long crate.** Deferred to #1842: it needs a second set of models, and two crates side by side read well meanwhile.
- **Drawing every chest whatever the camera sees** (`shouldRenderOffScreen()`), so that an open door past the block's edge is never culled. Rejected: 26.3 culls a block entity by its block's box and offers no wider box per renderer, only this switch, which turns culling off for every chest in view distance. The cost is an open crate at the very edge of the screen whose block has left the view while a door has not; the door then vanishes a frame early.

## Consequences

- Every furnace and chest, in every world, takes the new look at once; no saved data changes.
- A pack can restyle the firebox or the crate by replacing the mod's models or textures, as with any of the mod's blocks.
- The other vanilla blocks recipes still name (trapped chest, barrel, crafting table, smoker, blast furnace, smithing table, anvil) and the player's inventory screen keep vanilla's look until their own issues restyle them the same way: #1835, #1836, #1837 and #1838.
- A block display or a held block that draws the chest by its built-in model still shows vanilla's chest; the game shows none today.
- The crate's renderer replaces vanilla's for the chest's block entity type, and the renderer registry keeps the last registration for a type, so another mod that registers its own chest renderer either replaces the crate or is replaced by it, by load order.
- A furnace is no longer a solid render. That changes only drawing: the chunk mesher draws the faces of blocks beside a furnace, and a furnace no longer darkens its neighbours' ambient occlusion, as no shaped block does. Everything that asks whether a furnace is solid for play reads its collision shape, which is whole as before: suffocation, view blocking (vanilla's default for both is a whole collision shape), redstone, mob spawning on top (a sturdy face) and support for torches and the like. Light reads the dampening the mixin keeps at 15.
