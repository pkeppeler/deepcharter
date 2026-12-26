---
status: accepted
---

# Layer 3's rock draws its columns on its open faces, and no block changes

[#504](https://github.com/pkeppeler/deepcharter/issues/504), the user's decision of 2026-10-11: columnar rock lines only the blocks that touch air, in caves and shafts, 1 to n blocks deep, with solid dark cubes between them, because hexagonal columns on a square grid leave corners to see through.

## What was true before

Layer 3 (#972) met half of it. Worldgen lines each generated cavern with `columnar_basalt`, one block deep, over `basalt_core`. Two things were missing:

- **Thin rock was see-through.** A wall one or two blocks thick has a cavern on both sides, so all of it is lined and no core stands behind the columns. In `ColumnarSurfacesClientTest`'s room, 45,367 of a still's 409,920 pixels showed what was behind a wall one block thick, and 25,173 behind one of two.
- **A dug shaft showed plain cubes.** The lining runs once, as a chunk generates.

The four slanted sides of a column also came out near black, a limit round 2 of the concepts recorded: the game lights them from the block's own cell.

## Decision

- **The client draws the columns, by one model type, `deepcharter:column_faces`** (`ColumnFacesModel`), which both basalt blocks name in their blockstates. It reads the block's neighbours when a section is meshed. A face is open where the neighbour does not fill its cell and is neither columned rock itself nor lava.
- **Each block has a dark body of its own behind its columns.** The body is flush with every closed face and stands 7 pixels back from every open one (`groove`; at 4 it covered the columns' slanted sides, and 4, 5 and 7 cost the same faces), so rock of any thickness is as closed as a cube. A post closes the corner where two blocks meet only along an edge.
- **One vertical column of blocks has one look**, picked by x and z alone, so a column runs on from block to block. Picked per block, as the lining was before, a wall seen from above read as loose shards. The price is that a column repeats its texture and its joint every block.
- **A side against lava is one whole face of the body.** A lava source hides the rock it lies against but for a slit over it, and flowing lava at half height leaves about half of that dark face in sight. Lava is up to 6% of the layer's rock, buried: columns there would draw about ten faces where nobody can look.
- **A column's face takes the light of the open cell it looks into**, with no ambient occlusion.
- **The rock takes its zone's colour, dug or lined** ([#2485](https://github.com/pkeppeler/deepcharter/issues/2485), amended 2026-12-25). The columns are multiplied by the core's tint at their height over its home tint (`RockTint.columnCast`), the core's and the lining's alike, so a shaft in the Spore Fields or the Quiet has the cast its cubes had and the cavern beside it has the same. The Garden's cast is white: nothing changes there. The scanner reads the same function, so its lined cells take the cast too.
- **The core draws the face its neighbour leaves out** ([#2494](https://github.com/pkeppeler/deepcharter/issues/2494), amended 2026-12-25). For culling the core is a full cube, so a slab, a stair or any other block that leaves part of its cell open drops the face it has against the core, and down the groove one looked into it. The model emits that very face, from the neighbour's own model, wherever the game's own rule (`Block.shouldRenderFace`) left it out. Lava is no such block and keeps its rule.
- **A column is one piece; its cross-joint is painted** ([#2510](https://github.com/pkeppeler/deepcharter/issues/2510), amended 2026-12-26). The upper drum stood 0.4 px off the lower one, and the flanks stopped short with their staggered caps. Where a look goes round the body (a pillar, a wall's end, an outside corner) the backdrop showed through both. The joint is now a crack in the side texture, one joined line, on variants 1 and 3 of the six only, because with more the cracks of columns side by side line up across a wall and look ruled. Keeping the step would have taken ledge faces: 7% to 22% more in the counted views to close only some of it, 21% to 63% to close all of it. One drum draws 19% to 28% fewer faces than the two did.
- **The core is columned in layer 3's rows only** (`CampaignBands.LAYER_3`), as `RockTint` colours a rock by its rows.
- **The lining stays one block deep.** The body hides whatever is behind it, so a deeper lining would look the same and only change what a digger picks up.

## Rejected

- **Turning the core beside a dug block into `columnar_basalt` on the server.** It would change what a player digs up and sells. The lining does not hide light, so it would also change the light, and let lava behind a shaft's wall shine through. It writes blocks round every block the drill takes, and a shaft dug before the change would stay plain.
- **A second lining block deep in worldgen.** It moves the see-through limit from two blocks to four and changes the drops, the light and the cost of the band.
- **A bigger core box in the block model.** A fixed model cannot be flush with rock and set back from air, so either the slots stay or the box shows in front of the columns.

- **A neutral lining, with dug rock following it** (#2485). Dug and lined rock match as well, but then a shaft in the Quiet looks like one in the Garden and the Spore Fields lose the green they have had since #1551. Ore in the wall would still take its host's zone tint, so its blocks would stand out.
- **A body flush with a partial neighbour's side, as beside lava** (#2494). It closes the gap too, but a slab would take the columns off the whole side, the open half included.

## What it draws

Faces within 24 blocks of the camera in the `columnar-surfaces` scenario, after culling:

| View | Before | After |
|---|---|---|
| Cave | 114,171 | 42,550 |
| Shaft, looking at the wall | 75,635 | 45,388 |
| Shaft, looking up | 81,683 | 47,865 |
| Thin rock between two shafts | 73,310 | 46,225 |
| Flooded shaft | 75,838 | 47,028 |
| Shaft in the Spore Fields | 87,021 | 44,480 |
| Seam to layer 4 | 117,741 | 68,443 |

The fall comes from the caverns' lining, which drew every side of every column. Core gets dearer: a block in a shaft's flat wall draws 4 to 9 faces, by its look and turn, where its cube drew 1.

The amendments of 2026-12-25 leave every figure in the After column as it is. A block that leaves a face out against the core adds that face.

After the amendment of 2026-12-26 the seven views draw 32,406, 32,569, 34,567, 33,131, 33,685, 33,145 and 55,770 faces, in the table's order.

## Consequences

- No world changes: no chunk generates differently, no new world is needed, and shafts dug before this show columns.
- Digging costs no extra chunk rebuild. The game already meshes again every section within one block of a changed block, and the model reads no further than that.
- Rock with no open face and no lava beside it draws nothing, and a column leaves out the faces that look away from every open side. On a floor or a roof that is none of its flanks: they show down the grooves.
- The core stays a full cube to light, collision, creatures and culling. Its neighbours leave out the face they have towards it, so the model closes the ends of its grooves itself.
- The hit box stays the full cube, so the outline, the overgrowth's film and what hangs on a wall sit at the block's face, up to 7 pixels before a groove, as they do on the lining.
- The breaking overlay, and a block a piston moves or that falls, are drawn with nothing round them, so as a whole column. The overlay is drawn at the block's place, where that is the column shown, so the cracks lie on it.
- A core a player builds with in layer 3 shows columns too: the block does not record who placed it.
- A renderer mod must support Fabric's renderer API, as `deepcharter:connected` ([ADR 0037](0037-texture-layers-are-generated-data-and-casings-connect-through-one-model-type.md)) already needs.
