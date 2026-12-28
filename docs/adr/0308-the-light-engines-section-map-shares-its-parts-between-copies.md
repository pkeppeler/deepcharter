---
status: accepted
---

# The light engine's section map shares its parts between copies

Vanilla's light engine keeps every lit section in one hash map, `DataLayerStorageMap`, one for block light and one for sky light. After each batch of light changes it copies the whole map and publishes the copy, so that other threads read light without a lock. A vanilla column has 24 sections and ours has 147, so one copy is up to 8.4 MB of keys and 4.2 MB of values. G1 calls an array of at least half a region humongous (1 MB in the shipped server, which has 2 MB regions) and gives it regions of its own.

In a run recorded with Java's flight recorder (`HITCH_JAVA_FLAGS`; `wreck_found`, 4 pilots, 10 minutes) the server allocated 83.4 GB in arrays of 1 MiB or more, about 98% of it these copies, out of about 190 GB in all. The collections they caused were at least 74% of each of the 44 server gaps over 300 ms found in the first eight runs (#1175). What stays in memory is 1 to 2 GB, so nothing leaked.

## Decision

`layer/SharedSectionMap` replaces the hash map behind both storages, on the server and on the client. It holds 32 by 32 small maps, and a chunk column's sections all sit in one of them, picked by the low bits of the column's x and z.

- **Who may write:** only the thread that runs the light engine writes to the map or copies it, as in vanilla, and never to a map it has published.
- **When a part is copied:** a copy of the map shares every part, and the first write to a part after that copies the part and writes to the new one.

`layer/mixin/DataLayerStorageMapMixin` puts it in place where the storage is built. Taking its line out of `deepcharter.layer.mixins.json` gives vanilla's map back. The map extends `Long2ObjectOpenHashMap` only because the field has that type; the methods the light engine never calls throw.

## What it measured

`tools/hitch/run.sh` plays the shipped server (`-Xms2G -Xmx4G`) with 4 bot pilots on a 4-core cloud machine. Each pair is one run with vanilla's map and one with the shared map, built from the same commit, the first without the mixin's line. `tools/py tools/hitch/report.py --world <start world> <run>...` prints the figures. The first three are on the tree before layer 5, the last two with it.

| Pair | New columns | Pauses over 150 ms | Longest pause | Total pause | Server gaps over 300 ms | CPU s per 1,000 columns | Peak memory |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `wreck_found` 1 | 6,515 / 6,572 | 147 / 0 | 675 / 95 ms | 52.0 / 5.6 s | 13 / 0 | 201 / 148 | 4.6 / 4.6 GiB |
| `wreck_found` 2 | 6,563 / 6,571 | 174 / 0 | 581 / 148 ms | 56.2 / 5.7 s | 8 / 0 | 201 / 152 | 4.6 / 4.7 GiB |
| `fresh` | 6,313 / 6,407 | 70 / 0 | 650 / 109 ms | 24.3 / 4.2 s | 10 / 0 | 149 / 122 | 4.6 / 4.6 GiB |
| `fresh`, layer 5 | 6,214 / 6,384 | 77 / 0 | 243 / 94 ms | 25.9 / 5.2 s | 14 / 0 | 172 / 141 | 4.6 / 4.6 GiB |
| crew's pace, layer 5 | 4,034 / 4,141 | 103 / 0 | 307 / 139 ms | 32.3 / 4.4 s | 7 / 0 | 217 / 163 | 4.6 / 4.0 GiB |

Each cell is vanilla's map, then ours. One more `fresh` run with ours alone had a longest pause of 143 ms.

- The crew's-pace pair has two pilots on new ground and two in shafts they have dug. Its runs are 14 minutes and not 20: the server kicked a bot for floating at the same moment in both, which ended them. `run.sh` allows flight since.
- The longest pauses left, 148 and 143 ms, were mixed collections late in a run, with the heap at 3.9 to 4.0 of its 4 GB and an evacuation failure. A request for a large array started the first of the two; which one is not known.
- The least heap left after any collection past 15 minutes was 1.2 to 2.0 GB with either map. A histogram 14 minutes into a run with ours held 1.1 GB, most of it in `long[]` and `byte[]`, which fits loaded chunks with their blocks and light.
- No pod in motion went six client ticks without a move with ours; the longest gap was 224 ms.
- Building and lighting whole columns costs no more: 136.2 ms of processor time a column against 140.4 (medians of three runs of four rounds each, `tools/cost-run.sh campaign 4 tall_layer tall_layer_floor`). That test keeps few columns loaded, so its maps are small; the saving in the table comes with a server's many.
- Copying the map and writing one column's sections took 10 to 29 ms with vanilla's map and under 0.1 ms with ours, at 849,000 sections.

### The large arrays, before and after

Arrays of 1 MiB or more in 10 minutes of `wreck_found` with 4 pilots, by the code that made them. The run without the map is on the tree before layer 5, the run with it has layer 5.

| Made by | Without | With |
| --- | --- | --- |
| Copies of the light map | 22,089 (82.2 GB) | 0 |
| The light engine's work queue, as it grows | 10 (0.01 GB) | 109 (0.12 GB) |
| The light engine's other tables, as they grow | 24 (0.06 GB) | 22 (0.06 GB) |
| Density buffers of world generation | 411 (0.99 GB) | 417 (1.00 GB) |
| Points of interest, and start-up | 21 (0.09 GB) | 21 (0.09 GB) |

Why the work queue's went from 10 to 109 has not been looked into. The queue is vanilla's own, and so are the tables.

### On a busy machine

The run with the map in that table shared its 4 cores with a push's checks. It had six pauses over 150 ms in its first 503 seconds, the longest 182 ms, all while the checks ran. The three quiet `wreck_found` runs with the map had none in the same 503 seconds, the longest 82 to 97 ms. The players' host is a Mac that runs the server and a client, so it is the case that matters most: the stops of 0.3 to 0.7 s are gone, and pauses up to about 0.2 s can remain when every core is taken.

## What a read costs

A read goes through two maps where vanilla goes through one.

- Meshing a section on the client makes 670 to 4,260 lookups, most in layer 3 (five places from the surface to layer 5, three rounds each, 75 to 408 sections a round).
- Reads spread over 849,000 sections take 8 to 13 ns longer, which would be 0.8 to 2.7% of meshing a section. That overstates it: a mesher asks for the same few sections again and again. Its own lookups, recorded and replayed in order through both maps, take 1.1 to 1.7 ns longer (medians of 41 passes, two runs), which is 0.2 to 0.3%.
- A replay has no meshing between its lookups to push the maps out of the processor's cache, so the true figure can be higher. It would take over about 4.7 ns a lookup to reach 1%.
- Meshing runs on worker threads. The render thread makes up to about 13,000 lookups a frame (layer 3): 0.02 ms at the replayed figure, 0.17 ms at 13 ns.
- Sodium 0.9.2, run with Lithium 0.26.2 at the same five places, makes no lookup while it meshes. It makes two for each section whose light it copies, 3 to 13 copies a meshed section: under 0.1% of the meshing.
- A server tick makes 15,400 lookups on average and 65,100 in the busiest minute (`wreck_found`, 4 pilots, 16 minutes; ticks of 12.1 and 23.6 ms). Three spells of ten busy ticks, replayed the same way, took from 2.6 ns less to 1.6 ns more a lookup: at most 0.1 ms, 0.5% of a tick.
- The counter (in `get` and `containsKey`) and the replay were throwaway code and are not in the tree.

## Consequences

- `SharedSectionMapTest` holds a copy under 512 KB, compares the map with a plain one over random changes with old copies kept, and reads published copies on one thread while another goes on writing. `SharedSectionMapLightTest` lights a generated patch from the surface to layer 5 with both maps and compares every published section byte for byte.
- A mod that replaces the light engine, or reads the storage's map by iterating it, would clash. Lithium 0.26.2 and Sodium 0.9.2 do neither.
- A Minecraft update that changes how the light storage calls its map meets a throwing method or a failed mixin, not wrong light.

## Considered

- **A larger heap or other collector flags.** The crew's host is a 16 GB machine that also runs a client. The copies would stay.
- **One flat array of parts per column.** Faster to read, but tied to a loaded square, which this map is not.
- **A longer coast for the pod.** It hides a late server and lets a hidden stop overshoot further ([ADR 0082](0082-the-client-coasts-a-pod-through-a-late-server-and-caps-its-catch-up.md)).
