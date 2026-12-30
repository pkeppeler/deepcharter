---
status: accepted
---

# No current moves a pod that is flown

[#2792](https://github.com/pkeppeler/deepcharter/issues/2792): water that falls down a shaft pushed a pod down by 0.014 blocks a tick, vanilla's current. The rotor of a laden pod has less than that to spare, so a Badger with tier 3 parts lifted 99 there where its gauge said 120. LOAD, OVERLOADED and the return gauge did not know it, and a pilot who obeyed them could not come up.

## Decision

`PodEntity.isPushedByFluid` is false while somebody is at the controls and the pod has power. It is the one question vanilla asks before it pushes, for water and for lava, so both currents go. Everything else keeps them: an empty pod, a stranded one and a wreck.

The drag of water on the drive stays ([mechanics.md](../design/mechanics.md#the-pod-under-water-2163-a)). The Undertow, the Hush and limpets move a pod by rules of their own and are not touched.

## Considered

- **Count the current in the gauges.** The limit would jump as the water comes and goes round the pod, and a pilot would have to dump ore for a fault they cannot see before they are in it.
- **Stronger rotors under water.** One more number, and still wrong at the edge.

## Consequences

- A laden pod climbs faster through falling water than it did.
- Sideways nothing changes: a pod's drive is set each tick, so a current never moved it along.
