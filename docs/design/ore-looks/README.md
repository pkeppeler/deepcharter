# Ore looks

The user approved these ore looks on 2026-12-04, for #1685. #1685 ported the built ores to texgen shape ops (`tools/textures/ore_shapes.py`, [ores.md](../ores.md)); this folder keeps the later layers' ores, Nobelium to Amazonite, as the reference their layers port from.

`data.json` holds:

- `ores`: each ore's name, zone, price, mass, scanner mark colour, shape, the approved look in words, the zone it is drawn on (`home`), and its 6-shade `ramp`, dark to light, the last shade its glint.
- `pro`: the four approved 16x16 textures of each ore. A texture is a palette `p` (hex colours) and a 256-character string `d`, row by row from the top left: `.` is clear, and a character of `0-9a-zA-Z` is that index of `p`.
- `zones` and `rock`: the zones of layers 4 to 7 and stand-in rock textures (four each, in the same format) the looks were drawn on, until those layers have their own rock.
- `tries` and `tex`: Seaborgium's look and the Amazonite tries A, B and C (with an earlier `geode`), `px` and `glints` their mean ore pixels and glints. Amazonite's pick is still open (B recommended).

The rule each look keeps: light from the top left, a dark rim and shadow bottom right, and only a thread or vein reaches the block edge. A port matches these pixels with a texgen shape op, as #1685 did for the built ores, and runs texgen's edge checks.
