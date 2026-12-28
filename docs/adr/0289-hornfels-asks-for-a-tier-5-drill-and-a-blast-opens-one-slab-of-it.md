---
status: accepted
---

# Hornfels asks for a tier 5 drill, and a blast opens one slab of it

Amended by [ADR 0311](0311-lavas-burn-follows-the-layer-and-a-thin-hull-is-spared.md): scoria, layer 6's rock, follows the same rule for a drill under tier 4.

The balance model said that whoever was ready for layer 4 was ready for layer 5 on the same day ([#2563](https://github.com/pkeppeler/deepcharter/issues/2563)). A Badger with tier 4 parts earned $8,750 a minute in the Lattice and $4,660 in the Drowned Deep, so layer 4 was a place to pass through. SPEC builds the Badger for layers down to 4 and the Hauler for layer 5.

## Decision

- **A drill under tier 5 cuts hornfels seven times as slowly.** It never refuses. A tier 4 Badger takes about 12 s a slab there, against 1.7 s for other rock. Faults, halls, wells and crystal are as quick as ever, so that pod can fly in, look round and leave.
- **Only the rock is hard.** Ore, crystal, chalcedony and Densestone in it are as they are anywhere. A slab takes as long as its hardest block, as every slab does, so ore with hornfels beside it waits for the hornfels.
- **A blast opens one slab of hornfels, whatever the charge.** A charge that bores along a face takes the first hornfels in each run of cells; a stick takes what is open toward it. Densestone, gas and every other rock in the blast go as before.
- **The rule is one class**, `HardRock`, with its numbers in `HardRockTuning`. The drill, the blasts, the readout and the upgrade terminal read it.
- **The pilot learns it before it costs them.** The drill throws sparks and the action bar names the cause and both ways on while it cuts; each of the crew is told once in full; the readout says it to anyone who looks at the rock on foot (from a seat the crosshair rests on the pod); the drill's page at the upgrade terminal says it to a pod that can take the part and to a Badger, which stops one tier short.

## The figures

Measured in the progression model with the Hauler (#2550) as layer 5's pod, the ore as quick as it is now, all four rows before the geodes' walls were mended:

| Hornfels | Badger, tier 4 | Hauler, tier 4 | Hauler, tier 4 with drill 5 | One player ready for layer 5 |
|---|---|---|---|---|
| as other rock | $8,750 a minute | $10,130, ready | $10,920, ready | 337 min |
| x6 | $5,450 | $5,220, not ready | $10,920, ready | 348 |
| **x7** | **$5,020** | $4,620, not ready | $10,920, ready | **368** |
| x8 | $4,630 | $4,150, not ready | $10,920, ready | 368 |

Layer 4 is ready at 263 min, so layer 5 comes 105 min later, in step with the layers before it. The table is the one the figure was picked from. The build after it, with the geodes' walls mended (ADR 0287), gives x7 $4,970, $4,580 and $10,880, and 348 min: a tier 4 Hauler with a tier 5 tank passes for ready by a hair, goes down, and buys the drill there. With the charges of the fight for the Lymphium in the model (#922) it is about 350 min, 90 after layer 4.

**Blasting is a living, and less of one than the drill.** At one slab a charge, a tier 4 Badger that blasts its way through every dive earns about $6,800 a minute. That is an estimate from the blast's size, its price and about 5 s a charge. No `Assumption` holds it, and the model's pilot does not blast. It is meant: work may pay more than waiting, and less than the part.

## Rejected

- **Rock that is harder for every drill.** At five times, a tier 5 Hauler earns less in layer 5 than in layer 4.
- **Heat on the hull while it cuts.** A tier 4 hull has 1,400 points and hardly notices.
- **Hornfels that no blast breaks.** The tier 3 drill at the Densestone sells freedom from carrying charges, and this follows it. It would also take from the operator the best use of the launcher down there.
- **Blasts as they were.** A $60 charge cleared four slabs in about 5 s and undid the rule.

## Consequences

- It hangs on one part: hull 5 and radiator 5 add survival, not speed.
- The Hauler is the first pod that takes a tier 5 drill. `HardRockTest` drives both sides of the rule.
- A gas pocket's own blast is not a charge and still clears the hornfels round it.
