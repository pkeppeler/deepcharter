---
status: accepted
---

# The larger slag rack has one tier, because a second only adds weight

Issue [#2311](https://github.com/pkeppeler/deepcharter/issues/2311), from the user's decision of 2026-11-28 on [#1649](https://github.com/pkeppeler/deepcharter/issues/1649) that an upgrade makes the rack larger. Judged by [ADR 0230](0230-the-balance-is-judged-by-six-questions-and-three-of-them-can-fail-a-build.md).

## Context

A pod's rack holds 24 slag bricks, 0.2 mass each. A liner lays them against lava and a heat shield burns them. The issue asked for a larger rack in tiers. An upgrade has to add at least 5% to haul, reach or survival, and a layer should take 60 to 120 minutes.

## Decision

**One tier: 48 bricks in two slots of 24, for $600.** Every size was asked of the balance model, for one player.

| Rack | Hull takes more harm, in layer 2 | With bricks alone, on a pod as heavy | Ready for layer 3 | Minutes in layer 2 |
|---|---|---|---|---|
| 24, every pod's | | | 145 min | 85 |
| **48, over 24** | 16 to 27% | 10 to 23% | **150 min** | **90** |
| 64, over 48 | 4 to 14% | 0 to 9% | 220 min | 165 |
| 72, over 48 | 6 to 18% | 0 to 10% | 220 min | 165 |
| 96, over 72 | 6 to 8% | 0 | not asked | |

- **The hopper is the limit.** Its 64 spoil make 32 bricks a dive, so a rack cannot burn more than that dive after dive.
- **The rest is weight.** A heavy pod turns home sooner and meets less harm a dive, which reads as safety and is none. `BalanceModelTest` holds the part to its 5% against a pod as heavy.
- **A price does not mend a second tier.** Its $1,200 or so is about four minutes of layer 2's income. The delay is over an hour, and a full rack of 64 weighs 12.8.

**Bricks over the rack's size stay in the pod,** by the cargo bay's rule (#2267): the rack shows them, gives them out and takes none until they fit. Only Move Parts leaves a pod with a smaller rack than before.

**The pilot's pack stays as good as the rack.** The processor puts there what a full rack cannot take, and a liner that ignored it would stop with bricks in hand. So the part sells pack slots, bricks that stay with the pod for the next pilot, and a press at the processor that puts all 32 bricks of a full hopper in the pod. The model's pilot carries none, so its figure is the most the part is worth.

## Considered

- **Two or three tiers.** The table. Anyone who adds one measures it again, against a pod as heavy.
- **Lighter bricks from a second tier.** It mends the weight and leaves nothing to buy, since the bricks are never used up.
- **Dropping what does not fit at the player's feet.** It scatters bricks at the hangar for a part that was only moved.

## Consequences

- With 24 bricks in the pack a stock rack does exactly what the part does. With 128 in the pack a liner's pod in layer 2 takes 57 to 78% more harm and earns 11 to 13% less a minute, for the bricks weigh 25.6.
- The model no longer fills a rack for free before each dive. It holds what the last dive left and what the hopper's spoil makes. No pace moved by that.
- A deeper layer with more lava, a bigger hopper or lighter brick would make a second tier worth asking about again.
