---
status: accepted
---

# Lava's burn follows the layer, and a thin hull is spared

[#2717](https://github.com/pkeppeler/deepcharter/issues/2717). Lava took 10 hull a second from a pod at every depth. A tier 5 Hauler has 3,410 hull, so in layer 6, the layer of lava, it could have stood in a river for nearly six minutes. SPEC says that the radiator becomes vital here.

## Decision

- **A table, one entry for each layer** (`LayerTuning.lavaTimes`): 1 for layers 1 to 5, 14 for layer 6. So lava there takes 140 hull a second before a radiator.
- **No hull goes from full to nothing in under 5 seconds** (`lavaLeastSeconds`), before a radiator. The rescue tug has 100 hull, and at the full rate it would be gone in 0.7 s, before its pilot could turn.
- **A heat shield's brick buys the same seconds at any depth.** It soaks as many times the hull as the lava burns.
- **What the crew is told.** Once, in the Switchboard, over the last crust: how many times as fast the lava eats a hull, that a radiator slows it, how much heat the ground asks of a suit, and that the Company Store sells heat tracks. The upgrade terminal says it of the radiator to any pod that can get there. Scoria's spec sheet says it of the rock.
- **The ground asks heat 3.** Slag brick and the Company's kit hold it, so an outpost can stand there.
- **On foot, the 60 seconds that every layer leaves a person in a dry pocket are read for a suit with heat tier 2 from layer 6 down.** Layers 1 to 5 keep the stock suit's.

## Seconds in lava from a full hull

| Pod | Hull | No radiator | Radiator 4 | Radiator 5 |
|---|---|---|---|---|
| Hauler, hull 5 | 3,410 | 24 | 61 | 122 |
| Badger, hull 4 | 1,400 | 10 | 25 | none fits |
| Rescue tug | 100 | 5 | none fits | none fits |

Modelled from the tuning. `DeepLavaTest` measures the rate on a parked Hauler, on a tug and on a pod with a shield, and holds the smallest pod that works there to 8 seconds.

## Consequences

- A parked pod burns as a crewed one does. A wreck has no hull to lose, and stays.
- Coolant, the liner and brick work as they did: they keep lava off, whatever it burns.
- A later layer adds an entry to the table. It may not be lower than the one above, which the record checks.
