---
status: accepted
---

# Strain on a lining counts on the crewed pod beside it

[#715](https://github.com/pkeppeler/deepcharter/issues/715): deep down, a brick that holds lava back should crack, warn and at last let lava in, so that a lined shaft needs a second look. The first design gave every brick a timer from the moment it was laid.

## Context

Measured on 289 straight shafts for each layer, on layer 6's branch (2026-12-28), counting only lava as it generates:

| A shaft, top to floor | Layer 5 | Layer 6 |
|---|---|---|
| Bricks that hold lava back, on average | 6.7 | 14.1, and 33 or more in one shaft in ten |
| Places with such bricks | 3.8 | 1.5 |
| Rows where a pod is beside one | 24 | 10 |

With a timer on each brick, a crew that comes back after an hour finds all of them weeping.

## Decision

- **The strain is one number on the pod** (`LiningStrain`): the time a crewed pod spends with a brick that holds lava back in the wall beside its hull. Such a brick is one whose spit would meet the pod where it stands: one test says which bricks strain, which one still cracks and whether a spit hits. It takes only what the lining key reaches, so the readout never asks for what the key cannot do. A pod on a cable, or one that falls or climbs past, adds nothing. Layers 1 to 4 have no limit, layer 5 has 60 s and layer 6 has 20 s, a first figure that [#2732](https://github.com/pkeppeler/deepcharter/issues/2732) sets by measurement. It is kept as a share of the limit, so what a pod gathered in layer 5 counts in layer 6 for as much of the way to a crack, and not for as many seconds.
- **Away from every such wall the strain runs off,** twice as fast as it grows (`runOff`): 30 s away take off a whole limit of 60 s. So moving off is an answer that works before the crack too, and not only after it. Without this, short stops at walls far apart would add up to a crack that no single stop explains.
- **At the limit one brick cracks,** the one with the widest crack first. A hairline, 6 s later an open crack with the warning, 6 s later a spit of lava for 1.5 s in every 3. A pod that moves off ends it, and its strain starts again from nothing. The open crack falls back to a hairline at once, or within 2 s where the pod was unloaded or taken away, so a bright crack means a pod is still at work on it.
- **The crack is a state of the block** (`SlagBrickBlock.CRACK`), so whoever passes later sees which brick it was. It does nothing by itself. An old crack goes first the next time, after the whole limit and with the whole warning.
- **With nobody aboard a crack stands still.** It is still at work, so getting out for a moment is no cure, and a player alone can get out and lay the brick by hand. Whoever climbs in again after 3 s or more has 3 s before the next spit. After a shorter hop it goes on where it was, or hopping out and in would hold every spit off. If another crew lays the brick again meanwhile, it counts for the empty pod's place: what is seen is a sound brick, not whose hand laid it.
- **A pod without power counts as an empty one.** It strains nothing and none runs off, a crack beside it stands still, and the readout has no line of it. It is the running pod that shakes the wall, and a crew with a dry tank can neither lay a brick nor move off. A dry tank is trouble enough.
- **The crack at work is not saved.** A pod or a shaft that is loaded again is quiet. A strain that a newer build saved is left as it is and logged once: no brick cracks beside that pod in this build.
- **A spit is harm and no block of lava.** `LavaHazard` asks whether one is on the pod, so the radiator, the heat shield and the hull alarm treat it as lava, and one quench of coolant puts it out, with the next one in its own time. A person in it, on foot or in a wreck, is burned once a spit, for 4 health at most, and not set alight.
- **A brick laid over a cracked one is a new brick.** The lining key takes the cracked bricks that hold lava back first, then the lid; an old crack with no lava behind it any more is laid with the rest of the ring; the liner lays them with its next ring; a person on foot uses a brick on them. Each time a place is re-lined its limit doubles, to 16 times the first at most. The place is 8 blocks round the first brick re-lined there, in that layer alone, and does not move with the later ones.
- **Fused is a state of the brick too** (`FUSED`). A pod with liner 2 fuses all it lays, by liner or by hand. Where every brick that holds lava back is fused, strain counts at half the rate.
- **A brick is what was laid last.** A fused brick that a pod without liner 2, or a person on foot, lays again is a plain one, and a plain one that a pod with liner 2 lays again is fused.

## Rejected

- **A timer on every brick.** See above. It also needs a list of bricks or a scan of shafts.
- **A block of lava as the spit.** Flowing lava with no source goes out after 30 ticks and spreads nowhere (measured), so it would have to be set again every few seconds. Each time the shaft is lit twice over, it burns what lies in the cell, and it can meet the pod's own light blocks.
- **Fusing as a bonus of the pod that has liner 2.** A good lining would then help only its maker.

## Consequences

- No block entity and no random tick. A shaft with nobody in it costs nothing once its last open crack has closed: an open crack asks every 2 s, by a scheduled tick of its block, whether a pod still works on it. The block asks and not the pod, because a pod can be unloaded or taken away and then closes nothing. A pod with power is looked at once a second in layers 5 and below with a crew aboard, and anywhere, empty or not, while it has strain left to run off. The dearest look cost 17 microseconds: a timed loop of 20,000, five times over, in a GameTest in a cloud container (2026-12-28), that read 96 blocks round a Hauler and the six sides of each. The look as built reads 64 and stops at the first lava.
- **Four crewed Haulers, each at the foot of a shaft with 200 rows of brick against lava, cost the server thread 8, 21 and 18 microseconds of processor time a tick more with this than without it** (three runs, standard error 10 to 11 each), on about 550 for everything in the test world. Each run switched it on and off in 40 pairs of 200 ticks (2026-12-28). A timer round the code alone, with lava behind all four walls, read 20 to 37 microseconds of elapsed time a tick. One call in those runs took 13 ms and a few took 4. That is the game doing something for the first time and not the strain: timed by kind over 156 cracks, twice, the first call of each kind took 0.1 to 1.8 ms, and in the last three quarters of a run none took over 0.9 ms (median 1 microsecond for a look, 33 for a hairline, which sets a block). The 13 ms did not come again. Whether it was class loading or compiling was not told apart.
- Bricks from before this are sound and not fused, and nothing happens to them until a crew stays beside them.
