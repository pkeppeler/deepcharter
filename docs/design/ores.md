# The ore look

Issue [#367](https://github.com/pkeppeler/deepcharter/issues/367) set the first look; [#1685](https://github.com/pkeppeler/deepcharter/issues/1685) redrew every ore, the user's pick of 2026-12-04. Before it, all seven ores used three shapes (clumps, threads, sockets), and Ironium, the cheapest, was the loudest block in every wall.

Every ore is the rock of its layer with our ore art over it. Each ore has a shape of its own, so the ores of one zone tell apart at a glance, and value reads in the art: the ore's pixels and glints rise with price, from Ironium's matte flecks to Mendelevium's burst.

## Which ore looks like what

Each look is one texgen op in [tools/textures/ore_shapes.py](../../tools/textures/ore_shapes.py), drawn in the ore's own 6-shade ramp (`<ore>_look` in the palette, the last shade its glint). `tools/tests/test_texture_packs.py` fails if this table and the recipes differ, or if two ores share a shape.

| Ore | Shape | Look |
|---|---|---|
| ironium | `flecks` | Six steel-grey flecks, a few rusted. Matte, no glint: the baseline a player learns to ignore. |
| bronzium | `beads` | Two round orange beads and a chip; one dull shine. |
| silverium | `wire` | A thin bright wire that runs off both sides and lines up with the next block, with three small swells that glint. |
| goldium | `nugget` | A big pan nugget and a small one, three glints. |
| platinium | `bars` | Two lilac-white bands, the upper one off both sides, glints on their top edges. |
| cobaltium | `cubes` | Three bevelled cobalt-blue cubes: the only right angles on the ladder. |
| einsteinium | `prisms` | Four teal prisms standing in a dark socket. |
| fermium | `bubbles` | A bunch of glossy pink bubbles, a glint on each. |
| mendelevium | `needles` | A burst of lime needles round a bright core, like a sound that stopped. |
| nobelium | `drips` | Violet liquid metal seeping down from the top edge in beaded drips. |
| lawrencium | `coral` | A branching red-orange coral with a lit knob at every tip. |
| emerald | `gem` | An emerald-cut gem in a dark setting, step facets, two table glints. |
| ruby | `cabochons` | Two domed rubies, each with a white sparkle on its lit side. |
| rutherfordium | `shards` | Broken shards of ice-blue glass, each a lit facet and a dark one. |
| dubnium | `net` | A woven net of magenta threads with bright diamond knots. |
| cicatrium | `scar` | A stitched scar: a dark crack, raised lips, pale stitches. No glint, no nugget. |

The later layers' ores are drawn and wait for their layers: [ore-looks/](ore-looks/README.md) holds their approved pixels.

How the table keeps the rules:

- **One ore, one shape.** No two ores share a shape, so neighbours in a zone differ in silhouette as well as colour.
- **Value reads in the art.** Ironium has about 10 ore pixels and no glint, Goldium about 41 and four glints, Fermium about 66 and eight. Cicatrium is the exception on purpose: a scar, not a find of metal.
- **Ironium is quiet by design.** Its flecks stand out of the rock less than any other ore's (`QUIET_ORE_MEAN_DELTA_E` in the test), so a deep wall is not loud with the cheapest ore.

Each ore has 4 textures, and the world picks one for each block at random, as vanilla does with its stone.

## Find blocks

The find blocks (#1659) are overlays on their host rock too, with the same edge, seam and stand-out rules: Buried Tools (`tools`, a drill rod across a crank wheel, in verdigris green), Buried Relic (`relic`, a riveted plate in faded colony violet) and Fossil Bed (`bones`, a curve of vertebrae with a rib or two, in warm bone). Each is a hue no ore of its layer has: `test_texture_packs` holds a find's flecks at least 25 delta E from every ore its layer places (`MIN_FIND_ORE_DELTA_E`; measured 26.2, 32.5 and 29.9), so a find in the wall is not taken for ore (#1883 review). A lamp shows a find in a wall; the scanner shows one behind it.

## The rules from round 2 hold

- **Overlays on the layer's rock.** Each ore block draws the rock of its `host` state (`packed_shale` in layer 1, `green_shale` in layer 2; [ADR 0055](../adr/0055-an-ore-block-has-a-host-state-that-says-which-layer-rock-it-sits-in.md)) by name, and the ore art over it as a cutout layer. The rock shows through everywhere else, and its top and bottom use the rock's end textures, as the rock block does. Until #549 the host was vanilla stone, which showed as grey patches in the brown and green rock.
- **No vanilla texture is overridden.** The mod ships no file in `assets/minecraft/` for a block or an item. The one vanilla file it ships is the sky's sun (ADR 0030), and a test pins that.
- **No glow.** A lampless ore is as dark as its stone.
- **Edges blend into the rock.** Only a thread or a vein of the ore reaches the edge of the block. A shape op fails the build on any other pixel there (texgen's edge check), a test fails on any other pixel on the edge, and another holds the ore over each rock it sits in to the rock's seam check (the wrap and rim ratios of `tools/layer_concepts/seams.py`).
- **Everything is generated.** The textures, the blockstates and the models come from `tools/textures/texgen.py`, and `--check` fails on a difference. The list of ore blocks and the host are in [tools/textures/overlays.json](../../tools/textures/overlays.json).

A layer's rock is a host in `overlays.json` and a value of the `host` state, so an ore's edge follows its rock.

## What changed

#1685 replaced the B1, B3 and B4 families (clumps, threads, sockets, drawn by the `cluster` and `seams` ops) with one shape per ore. The `cluster` and `seams` ops stay for the texture density packs.

The B2 option (flecks) and the four round-2 test packs are gone, and with them their scenario. The mod's old ore textures, which were a whole tile of rock with ore on it, are replaced by the overlays. [texture-density-2.md](texture-density-2.md) stays as the record of the pick.
