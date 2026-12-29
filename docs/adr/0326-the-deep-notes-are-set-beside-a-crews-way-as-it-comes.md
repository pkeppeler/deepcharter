---
status: accepted
---

# The deep Notes are set beside a crew's way as it comes, and Hal's Mole is made of blocks

Issue [#2760](https://github.com/pkeppeler/deepcharter/issues/2760). Builds on [ADR 0020](0020-notes-are-found-by-the-charter-and-read-by-the-player.md) and [ADR 0219](0219-explored-ground-is-kept-by-block-on-the-server-in-a-file-for-each-player.md).

## Context

The script gives layers 3 to 5 seven Notes with a zone each and no exact spot: N12, N13, N17 to N21. Worlds exist whose layers 3 to 5 are generated, and a worldgen change would reach only what is left of them. A hall is some hundred blocks across and dark, and a crew that bores straight down is through a zone in a minute or two.

## Decision

- **The server sets each Note once for a charter, as its crew comes** (`handbook/placed/NotePlacer`). A crew on its way down gets it by the first floor of the hall under it, one that goes sideways gets it 28 blocks ahead, where that is hidden from them, or else just past what a lamp there shows from: 5 to 13 blocks from that way and in view of it. One that explores the hall above gets nothing yet, since it may go down anywhere.
- **Beside each stands a miner's lamp that still burns**, under water too. It breaks, so it never stops a pod, and it gives nothing.
- **Only on the world's own ground, that nobody has explored and nobody can see.** Nothing but rock, crystal and growth within 5 blocks, so never by a pad, an outpost, a shrine, a lair's floor or anything a player set; no lava or stream beside it; a hall's height over it. Those in play are asked block by block, those offline by their files, by the cube. The best scanner shows all the ground round its pod, so for such a crew nothing is new: after 40 looks in vain, ground that nobody has *been* near will do. Never less than that: where all of a zone is walked, no Note comes, and nothing in the game says that one is missing.
- **A crewmate's map that cannot be read** stops the placing for that charter in this session.
- **A Note that nobody met is set again** when the crew is over 96 blocks away and in the zone, at most three times. The old one goes with its lamp, once its ground is loaded and nobody is within 96 blocks. One that somebody of any charter has been by stays for good.
- **The hymn sheet lies by the convoy**, beside the first pod behind the Hauler whose ground nobody knows. A road that was generated before the convoy has no pods, and there it lies as the others do.
- **Roz's page in the Singing Halls is never within 28 blocks of the middle of a clearing.** The Great Listener's lair ([#929](https://github.com/pkeppeler/deepcharter/issues/929)) can only be in one, so it does not matter which comes first. Her page in the Basin keeps 88 blocks from the Lymphium, which the Undertow is woken at.
- **MOLE-0117 is blocks, as Convoy Nine's drowned pods are,** made from the Mole's own model, its cab empty. Its log is in it: using any side opens and files N18. It stays: nobody can tow, restore, scrap, sell or break it. `Serials` never issues its number. It is set beside the way as a sheet is, but up to 20 blocks from it, over at least 4 rows of whole rock and over no cell that anybody has been in, down to the layer's floor, with a way round it on every side. It never moves.
- **Every crew that crosses Black Water has one.** It needs more level ground than a sheet, so all the ground beside the way is read for it, the nearest first, and once 24 looks there are in vain it may lie anywhere round the crew, farther out with each look, up to 100 blocks. That is within a wreck locator's reach.
- **What the game has already leads there.** The wreck locator points to it from T27, Hal's last message, until the charter has filed N18, and names it "MOLE-0117": never "UNOWNED", as nobody may take it. A nearer wreck still comes first. The marker to a crew's own wreck and the map leave it out. And one lamp burns on it, on oil: in T27 he says that he must have left his lamp on the pod. The client draws its light past the fog, which ends at 24 blocks, so it is made out from some 30.
- **It is heard, too:** the pod's signal crackle, five times three seconds apart and louder the nearer they are, as somebody whose charter has not filed N18 comes within 40 blocks. While anybody stays there the five come again each minute, three rounds in one visit at most. Then, and after any visit, it is silent for 5 minutes. It waits while a transmission plays, and no text goes with it.
- **One for each charter,** unless one lies within 192 blocks already, which then serves both. T27 plays as a crew enters Black Water, and the script says that his Mole lies nearby.

One look every 5 ticks tries one place for one Note, reads at most 48 columns, for MOLE-0117 96 and as many again round the crew, and only chunks that are loaded. Measured on 30 crews in a cloud container, as processor time: 0.02 to 0.24 ms a look on average for a crew. After the first hundred looks of each, 14 of some 28,900 took over 3 ms, 12 ms at most: the ones that set something, once a Note. `PlacedNotesData` keeps where each lies; a record that cannot be read sets nothing.

## Considered options

- **Worldgen.** It owes a cost pair and never reaches ground that exists.
- **A place from the world's seed.** The same for everybody, and in a hall this size nobody would come by it.
- **MOLE-0117 as a pod.** About 45 places ask whether a pod is a wreck: the locator, the wreck markers, the objective line, lost pods, the hangar, limpets, the play log. Each would need an exception, and so would every later one. A pod can also fall, drift, cross a floor or be lost in a crash.
- **One MOLE-0117 in the world.** Truer, but T27 would lie to the second crew, and nothing would lead it there. The Hauler lies there again for each crew too ([ADR 0279](0279-the-head-of-convoy-nine-and-the-lymphium-node-never-run-out.md)).
- **A rescue of every Note by the comms log or a count.** It would promise one that a walked-out world cannot have.

- **Nearer places for a crew that explores,** 16 to 24 blocks ahead of them instead of 28. Built and measured on 15 crews: they met 4.0 of 6 Notes with it and 4.1 without. Taken out again.
- **More chance for the Mole:** nearer, farther, a longer search beside the way. A crew that looks for a wreck looks at its locator, so chance is the wrong tool.

## Consequences

- Two charters each have their own sheets, and each can read the other's.
- A crew that digs the floor away under the Mole leaves it hanging, as the drowned pods.
- A crew that never goes to the convoy does not meet the hymn sheet.
