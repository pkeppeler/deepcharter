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
| 24, every pod's | | | 150 min | 90 |
| **48, over 24** | 13 to 34% | 6 to 22% | **150 min** | **90** |
| 64, over 48 | 4 to 6% | 0 to 1% | 175 min | 115 |
| 72, over 48 | 5 to 10% | 0 | 180 min | 120 |

The ranges are over the pods that burn brick there: a liner of either tier, a heat shield of either tier, and the best of both. They stand on the ore and the 25 starts of [ADR 0251](0251-each-zone-of-layer-1-pays-better-than-the-one-above-it.md) and on the pilot of [#2488](https://github.com/pkeppeler/deepcharter/issues/2488), who buys what a short pod needs.

- **The hopper is the limit.** Its 64 spoil make 32 bricks a dive, so a rack cannot burn more than that dive after dive.
- **The rest is weight.** A heavy pod turns home sooner and meets less harm a dive, which reads as safety and is none. `BalanceModelTest` holds the part to its 5% against a pod as heavy.
- **A second tier takes what is left of layer 2's time.** Layer 3 comes 25 to 30 minutes later, and layer 2 takes 115 to 120 of the 120 minutes it may. A price does not mend that: its $1,200 or so is about four minutes of layer 2's income, and the rest is the weight. A full rack of 64 weighs 12.8.
- **One tier is a judgment.** A second tier passes every limit of `balance/limits.txt`: 64 bricks read survive +6%, 72 read +11%, by their weight. Only this part's own test, against a pod as heavy, refuses them, with 0.9% and 0%.

**Bricks over the rack's size stay in the pod,** by the cargo bay's rule (#2267): the rack shows them, gives them out and takes none until they fit. Only Move Parts leaves a pod with a smaller rack than before.

**The pilot's pack stays as good as the rack.** The processor puts there what a full rack cannot take, and a liner that ignored it would stop with bricks in hand. So the part sells pack slots, bricks that stay with the pod for the next pilot, and a press at the processor that puts all 32 bricks of a full hopper in the pod. The model's pilot carries none, so its figure is the most the part is worth.

## Considered

- **Two or three tiers.** The table. Anyone who adds one measures it again, against a pod as heavy.
- **Lighter bricks from a second tier.** It mends the weight and leaves nothing to buy, since the bricks are never used up.
- **Dropping what does not fit at the player's feet.** It scatters bricks at the hangar for a part that was only moved.

## Consequences

- With 24 bricks in the pack a stock rack does exactly what the part does. With 128 in the pack a liner's pod in layer 2 takes 57 to 89% more harm and earns 9 to 13% less a minute, for the bricks weigh 25.6.
- The model no longer fills a rack for free before each dive. It holds what the last dive left and what the hopper's spoil makes. No pace moved by that.
- A deeper layer with more lava, a bigger hopper or lighter brick would make a second tier worth asking about again.
