---
status: accepted
---

# A crew that finds the story's bay empty is told which way another Prospector lies

Issue [#2648](https://github.com/pkeppeler/deepcharter/issues/2648). Builds on [ADR 0208](0208-one-objective-line-says-what-is-next-and-the-handbook-is-a-reference.md) (the objective line) and [ADR 0025](0025-layer-structures-are-drawn-from-the-seed-when-a-fresh-chunk-loads.md) (the wreck sites).

## Context

The handbook and the Notes send every charter to PROSPECTOR-0002. Charters share a world, so the second finds her bay lit and empty. It is not stuck: every square of 384 by 384 blocks of layer 2 holds a wreck site. But nothing says so, and without a wreck locator the search is blind.

## Decision

- **The objective line says it.** In the empty bay: "Her bay is empty. Another Prospector lies about 250 m north-east, in Prospector's Run". Away from it, in place of the steps that need a Prospector: "Another Prospector: about 250 m north-east, in Prospector's Run". In the bay it comes before the steps, since an earlier one can be open still, and after danger, fuel, a full hold and a tow.
- **A crew is told once a member has stood in the bay with nothing in it.** That is kept for the charter (`ProspectorTrailData`), so the others and whoever joins later have the line too. A crew that has had a Prospector itself needs no visit once PROSPECTOR-0002 is restored.
- **It lasts while the crew has no Prospector or bigger pod.** A lost one is still the crew's: it comes home by a tow, or a bare one stands in for it at once ([ADR 0250](0250-a-lost-pod-is-priced-by-the-depth-it-was-lost-at.md)). Only a scrap ends one, and the line comes back then, with every step done too.
- **A wreck they found is theirs to fetch.** Beside it, with it on their cable or at home, or once they have towed it any way themselves, the steps have the line. Else the way leads back to it, wherever it lies by now, until another crew has it.
- **The way leads to the nearest site that still has its wreck** (`ProspectorTrail.nearest`): one whose chunk was never finished (`UnvisitedWrecks`), or one where the server has an unowned Prospector on record (`WreckSightings`). A chunk is loaded for neither. It is worked out at each poll of the line, so it moves on when somebody takes that wreck.
- **It is rough on purpose:** eight points of the compass and steps of 50 m. The cockpit shows no north, so the line has an arrow, along the middle of the point it names and not to the wreck. Close by it says "above you" or "below you" when the hollow is not at the player's height, and no figure. The wreck locator still finds the wreck.
- **It never changes under the reader for want of an answer:** while a site that could be nearer is being read, the line says what it said. A site whose chunk cannot be read counts as not known.

## Considered options

- **A new wreck in the bay, as the Badger's shrine and the head of Convoy Nine have** ([ADR 0279](0279-the-head-of-convoy-nine-and-the-lymphium-node-never-run-out.md)). Rejected: those are the world's only ones, and Prospectors have no end.
- **A board in the bay.** Rejected: older worlds' bays are drawn already, and what it says would go out of date.
- **A chat line.** Rejected: it is gone by the time the crew has fetched a tug.
- **Telling a crew before it has been to the bay.** Rejected: Ines's log and the phonograph are there, and the find would be a chore.
- **The exact distance.** Rejected: with it on screen a pilot can home in, which is what the locator is sold for.

## Consequences

- The handbook, the Notes and the locator are unchanged: they lead to PROSPECTOR-0002, and the line takes over where they stop being true.
- A world from before this has no record of which crew has which pod. A crew that restored a Prospector counts as having one until one of its bigger pods has loaded. One that scrapped its only Prospector before the update is not told.
- The wreck a crew is sent to is an ordinary site: dark, with a locker of its own for the Einsteinium.
