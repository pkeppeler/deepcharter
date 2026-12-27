---
status: accepted
---

# The head of Convoy Nine and the Lymphium node never run out

Issue [#2550](https://github.com/pkeppeler/deepcharter/issues/2550). Builds on [ADR 0027](0027-a-chassis-is-an-entity-type-and-an-unowned-wreck-is-registered-when-restored.md) (an unowned wreck is registered when it is restored) and [ADR 0250](0250-a-lost-pod-is-priced-by-the-depth-it-was-lost-at.md) (a pod the crew had comes back by depth).

## Context

A Hauler takes a wreck and Lymphium, and a world has one place for each. Charters share a world, so whatever the first crew takes is gone for the next. A wreck set once, as the Badger's was until [#2551](#amended-2026-12-27-the-badgers-shrine-2551), is also lost for good when it falls into the void or a crash loses it before its first restore: until then it is nobody's, and ADR 0250 brings back only a pod that a crew has had.

## Decision

- **A Hauler lies at the head for each charter that has had none.** When a player whose charter has had no Hauler, or who is on none, comes within 128 blocks of the head, and no find holds the place, `wreck/ConvoyWreck` sets one.
- **A charter has had its Hauler once one is registered to it.** From then on a loss is ADR 0250's: a debt by depth, no Lymphium. `ConvoyData` keeps the charters. Such a charter may tow another find, but the hangar does not restore it: "You've had your Hauler: get a lost one back by WRITE OFF". A Hauler that another charter gives it is no find, and does not count.
- **One at a time.** While a find lies near the head, the next crew has that one to fetch, and the wreck locator points to it. One that is towed off holds the place for 20 more minutes (`WreckTuning.convoyHeld`), a tow home and a stop on the way. After that the next can come, so a find left far off holds nobody up. One that is left within 128 blocks of the head, where the locator finds it, holds the place until somebody moves it. A find whose ground is loaded and does not hold it is gone.
- **The first is HAULER-0009,** and so is each one set after it was lost, until that number is registered. One set while HAULER-0009 still lies somewhere takes the next serial, for a number can be registered once. `Serials` never issues HAULER-0009.
- **A later one comes only while nobody can see the place:** whoever is within 48 blocks, past which the road's water hides it, has their back to it or rock before it. A crew never has to back off for its Hauler.
- **The ground is made where there is none.** In a world whose layer 4 exists already the head's column can be rock from top to bottom, or water: in 100 chunks of such a layer 35 had no floor for the node. Then the Hauler's room is opened in the rock, or the node gets a floor and water round it (`wreck/ConvoyGround`). It goes by the kind of block, not by who set it: rock, ore, gas, Densestone, obsidian and lava go, and any other block stays. A cave crate stays too, because it holds loot: the crew breaks it by hand. Whoever stands at a head with something in the way reads that it leaves a Hauler no room.
- **A `ConvoyData` that cannot be read lets crews through.** No Hauler is set and nothing is written over the file, but the node gives and the hangar restores: a broken file should cost nobody the Hauler they towed home.
- **The node gives Lymphium to anyone who carries none, until their charter has had its Hauler.** It cannot be broken or drilled. Lymphium sells for nothing, so taking more gains nothing, and the repair station does not sell it.

## Considered options

- **One wreck and one Lymphium, as the Badger's shrine had.** Rejected: the second crew is locked out of layer 5.
- **A fixed number of Haulers in the line.** Rejected: it runs out, and nobody can say how many charters a world will have.
- **A thicker hold instead of a thicker hull.** The Hauler leans toward cargo, and with its main parts alone it earned 3% less than a Badger. A hold cannot mend that: those dives end on the hull before the hold is heavy. So its hull is 1.55 times another pod's with the same part, and the lean pays from the first dive. It is the least that does: at 1.4 the haul paid (+12% on the Badger) but survival fell by 11%, at 1.55 by 1.4%, and at 1.6 the tier 5 engine adds 4.9%, under the 5% each part has to. The price is the repair, $1 a hull point: a wreck with a tier 4 hull costs $2,170 to mend, a Badger $1,400.
- **Lymphium as an ore of the Basin.** Rejected: it would have a price, so a crew could sell what it needs, and a rate that is quick enough for one Hauler makes it the best sale in the layer.
- **A stock of Lymphium for each charter, handed out once.** Rejected: one lost in a flooded cavern would be lost for good.

## Consequences

- Nobody explains why the lead pod is back. A crew that has the Hauler at home and pings near the head reads "Convoy Nine reports a full complement", and no line claims a reason.
- A Hauler that its crew scraps is gone for good, as a Prospector or a Badger is (ADR 0250). The scrap screen says so before the second press, and the crew keeps its parts.
- A wreck of its height does not fit a Badger's drift, 3 high. It waits at the mouth and comes back to the line when the Badger is where it fits, as every towed pod does that is too big for a tunnel. A shaft takes it (`TowingTest`).
- The balance model has a rule for its parts, `Buy.isAheadOfTheLayers`: a pilot who buys only what takes them deeper leaves tier 5. Without it one check fails, that no purchase makes the next dives worse: for a lone pilot who goes straight down, `cargo_bay 5` adds 0.1% of haul and takes 22% of survival. The rule ends when a layer 5 is built, whose pod is the Hauler.
- Nobody gains by towing finds home: the hangar scraps only a wreck that a charter owns, so a find can only be restored, or left lying.
- A world whose layer 4 was generated before this has no drowned pods in the chunks that exist. The Hauler and the node are set there all the same, when somebody comes near.

## Amended, 2026-12-27: the Badger's shrine (#2551)

The Badger takes a crew to layer 4, and its shrine held one wreck for good, so the second charter's ladder ended in layer 3. The shrine now follows the same rule, by the same code: `wreck/LastingWreck` is the rule, and `ConvoyWreck` and `ShrineWreck` say what is particular to each place. The 128 blocks, the 48, the 20 minutes, the look every second and the line for a place that is built on are the Hauler's. What differs at the shrine:

- **The first wreck is still the world's.** It is set as the shrine's chunk first loads, and goes on the record as it loads, in an older world too. None after it comes in sight of anybody, the first after an older world's included.
- **It stands on the shrine's own floor,** the row that the kneeling shapes and cards still mark. What a crew bored away under it is laid again, in the 4 by 4 it stands on, and rock, ore, gas and lava in its place go. It goes by the kind of block, as at the convoy's head: a player's stone or deepslate goes too, and planks, brick or glass stay. With no mark left, or in a Quiet generated before the shrine, it stands near the row the noise gives, which is what a locator says too.
- **It comes back grown in,** so the Hush wakes at the first cut for a charter that has not beaten it. A charter that has beaten it, and lost its find before it was restored, cuts the next one free in peace.
- **Nothing else of the shrine comes back.** The Fermium in the floor sells for $3,200, so one with every wreck would pay a crew to leave them lying. The first crew there takes it, and until a charter is on record with a Badger the hangar's refusals name the shrine. After that they name layer 3's rock. The repair station sells one for $4,500. A find still cannot be scrapped, and costs $8,000 and the Fermium to restore, so none pays.
- **Older worlds have no record,** and a missing one reads as nobody served. A charter counts once a Badger of its own loads, and from the start of the server if one is on its list of lost pods. One whose working Badger stands in ground that has not loaded since the update can find a wreck at the shrine, and is refused at the hangar if its own stands in the bay. A Badger that was scrapped before the update is on no record, so that charter gets another. One that was towed off the shrine and left unowned before the update is not on the shrine's record, so a second comes at once.
- **A later start's Badger counts** ([ADR 0232](0232-a-new-world-can-start-at-a-later-stage-with-the-kit-the-balance-model-gives.md)). The wreck is taken off the shrine only while no charter in the world, and nobody online without one, is due a Badger.
- **A Badger taken over from a charter that is gone** counts from the next time it loads, not at once as one that is restored does. The record is made as a Badger loads, for the older worlds' sake, and cannot tell the two apart.

Both places' lines changed with it. Whoever stands where something is built reads "Blocks in a Badger's place: clear them, then step away" (or a Hauler's): the fix, and that none comes while they watch. It shows only while somebody online is due one. And the hangar's refusal of a second names the way back of a lost one. One thing changed for the Hauler: a find last seen in ground that is loaded but does not tick is not taken for lost, because a pod made as its chunk loads is hidden from a query until the chunk ticks.
