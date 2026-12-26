---
status: accepted
---

# The head of Convoy Nine and the Lymphium node never run out

Issue [#2550](https://github.com/pkeppeler/deepcharter/issues/2550). Builds on [ADR 0027](0027-a-chassis-is-an-entity-type-and-an-unowned-wreck-is-registered-when-restored.md) (an unowned wreck is registered when it is restored) and [ADR 0250](0250-a-lost-pod-is-priced-by-the-depth-it-was-lost-at.md) (a pod the crew had comes back by depth).

## Context

A Hauler takes a wreck and Lymphium, and a world has one place for each. Charters share a world, so whatever the first crew takes is gone for the next. A wreck set once, as the Badger's is, is also lost for good when it falls into the void or a crash loses it before its first restore: until then it is nobody's, and ADR 0250 brings back only a pod that a crew has had.

## Decision

- **A Hauler lies at the head for each charter that has had none.** When a player whose charter has had no Hauler, or who is on none, comes within 128 blocks of the head, and no unowned Hauler set there lies anywhere in the level, `wreck/ConvoyWreck` sets one.
- **A charter has had its Hauler once one is registered to it.** From then on a loss is ADR 0250's: a debt by depth, no Lymphium. `ConvoyData` keeps the charters.
- **One at a time.** While a find lies somewhere, on a cable or left on the way, the next crew has that one to fetch, and the wreck locator points to it. A find whose ground is loaded and does not hold it is gone.
- **The first is HAULER-0009,** and so is each one until that number is registered. A later one takes the next serial. `Serials` never issues HAULER-0009.
- **A later one comes only while nobody can see the place:** whoever is within 48 blocks, past which the road's water hides it, has their back to it or rock before it. A crew never has to back off for its Hauler.
- **The node gives Lymphium to anyone who carries none, until their charter has had its Hauler.** It cannot be broken or drilled. Lymphium sells for nothing, so taking more gains nothing, and the repair station does not sell it.

## Considered options

- **One wreck and one Lymphium, as at the Badger's shrine.** Rejected: the second crew is locked out of layer 5.
- **A fixed number of Haulers in the line.** Rejected: it runs out, and nobody can say how many charters a world will have.
- **A thicker hold instead of a thicker hull.** The Hauler leans toward cargo, and with its main parts alone it earned 3% less than a Badger. A hold cannot mend that: those dives end on the hull before the hold is heavy. So its hull is 1.55 times another pod's with the same part, and the lean pays from the first dive.
- **Lymphium as an ore of the Basin.** Rejected: it would have a price, so a crew could sell what it needs, and a rate that is quick enough for one Hauler makes it the best sale in the layer.
- **A stock of Lymphium for each charter, handed out once.** Rejected: one lost in a flooded cavern would be lost for good.

## Consequences

- Nobody explains why the lead pod is back. A crew that has the Hauler at home and pings near the head reads "Convoy Nine reports a full complement", and no line claims a reason.
- Nobody gains by towing finds home: the hangar scraps only a wreck that a charter owns, so a find can only be restored, or left lying.
- A world whose layer 4 was generated before this has no drowned pods in the chunks that exist. The Hauler is set on the road there all the same, and the node is set on the Basin's floor when somebody comes near its place and finds none.
