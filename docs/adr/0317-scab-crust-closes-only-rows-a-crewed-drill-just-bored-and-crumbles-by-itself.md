---
status: accepted
---

# Scab crust closes only rows a crewed drill just bored, and crumbles by itself

[#931](https://github.com/pkeppeler/deepcharter/issues/931): the Scabs of layer 6 seal a fresh bore with hot crust. [CREATURES.md](../CREATURES.md#scabs) promises that a way home can be blocked and never erased, and SPEC section 10 that a hazard never deletes a player's blocks.

## Decision

- **A row is what closes.** `FreshBores` keeps each bite that the drill of a crewed pod takes in the biomes of `#deepcharter:magma_belt`, for 5 minutes, in memory. A row is one of them. So a cave is never closed, and after a restart nothing closes until a drill works again.
- **It closes whole or not at all, and only into air.** Every cell of the row has to be air or crust. A ladder, a torch or any other block in it keeps the row open, so nothing is ever replaced.
- **`ScabCrust.refusal` is the one rule,** and every cell laid asks it again. A row stays open where:
  - it is not loaded, or its entities are not there yet (they come after the blocks), or it opens to the side;
  - lining lies within 2 blocks of it, Overgrowth's reach;
  - it is at a pad or in an outpost, or the outposts cannot be read;
  - a pod, a person, a creature or a dropped item is in it, or a tow cable runs through it;
  - a pod is under 4 blocks off, or the row lies between two pods and either is under 12 off, pods in a branch among them;
  - it would be the sixth closed row over a pod, counted over the whole bore and whoever laid them;
  - the tank of a pod that may have to come up through it, as laden as it is, would not last through the closed rows on its way, taken as cold, and the climb out of the layer.
- **Lava that runs in is stopped in the wall.** The one crust outside a bore: it takes the place of still lava beside a fresh row, and only where some has run into the row. Never by lining, at a pad or in an outpost, and never where anybody or anything is. **It gives the lava back however it goes:** crumbled, dug, drilled, pushed or blasted; a piston does not move it. So nobody gets a lined shaft from them, and no river and no lava of a player's is drained.
- **Every pod that may have to come up through a row is asked one question,** `ScabCrust.wayHome`: would the row be one too many on its way, and would its tank last the drive to the shaft, the push through every shut row and the climb? Shut rows are counted from what the Scabs remember and from the blocks, and the larger number holds. Along a tunnel nobody knows how far the shaft is, so a row there asks for a drive of 64 blocks. **Crust wards nobody it cannot harm:** a wreck, and a parked pod with nobody aboard, and nobody of its charter on foot within 16 blocks, that would not get home by the shortest drive even with no crust, say nothing about the tank. Both still count for a row between two pods. The cases:

  | Case | What keeps its way up open |
  |---|---|
  | Two pods in one shaft | each is 12 blocks or more from a row between them, and the lower one is asked |
  | Two pods in two branches of it | both are asked, up to 64 blocks from the shaft, with the drive to it in the sum |
  | A pod in a shaft beside it | asked as if it were in a branch: they cannot tell the two apart, so the row may stay open for nothing |
  | A parked pod below that still gets home | asked like any other |
| A wreck, or a parked pod that is stranded without crust | keeps nothing open, or one left at the bottom would ward a shaft for ever |
| A crewed pod with an empty tank | asked, and its tank lasts nowhere, so no row closes over it |
| A pod far below | asked down to the floor of the layer |
| A pod beside a shaft's row, level with it | asked; only one that is wholly over the row is not |
  | A tug on its way down to a wreck | nothing closes while a tug is within 64 blocks of the shaft, up to 128 over the row and down to the floor of the layer |
  | The pair's own pod, farther off than that | asked wherever it is |

  Not covered: somebody else's pod in a tunnel more than 64 blocks from the shaft, and one on ground that is not loaded, where the crust goes by itself once somebody is near.
- **After a restart a lid can be up to 10 rows, for as long as the old ones stand** (3 minutes and 20 seconds of loaded ground at most). What the Scabs remember is gone, and the blocks are read along the new row's bore and the pod's own only. So a pod that had five rows shut over its shaft, and bores a new tunnel off it after the restart, can get five more in the tunnel: those in the shaft lie round a corner from both. Its tank is then asked for the five it can see.
- **A pair keeps its crust fresh while it stands at the mouth,** and it does not stand there for ever: 45 s without a cell laid send it home.
- **It goes by itself.** Fresh crust is cold after 20 s and gone 3 minutes after that, by scheduled ticks, which the chunk saves. Crust laid where crust was broken first clears the tick the old one left, or it would crumble on the old one's time. A pod or a person can always wait.
- **It is not rock.** A hand digs no `natural_rock` below layer 1, so crust is not in that tag, and a bare hand opens it at any depth. Blasts clear it through a tag of their own, `#deepcharter:blastable`: natural rock and crust.

## Rejected

- **Any open cell by the lava.** It would close the layer's own halls, and routes that nobody dug.
- **Marks on the chunk, as Overgrowth keeps them.** They outlive the visit, and a crew that comes back a day later would find a shaft that closes for work it has forgotten.
- **Crust that stays until somebody opens it.** A person on foot under it has a minute of suit, and a charter would find its old shafts shut.

## Consequences

- Who logged out in a bore comes back to air: joining clears crust from their feet and head.
- A pod on ground that is not loaded does not count. It has nobody at its controls, and the crust over it crumbles.
