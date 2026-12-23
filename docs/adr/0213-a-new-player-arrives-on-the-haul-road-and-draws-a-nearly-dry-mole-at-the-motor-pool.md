---
status: accepted
---

# A new player arrives on the Haul Road and draws a nearly dry Mole at the motor pool

Issue [#2201](https://github.com/pkeppeler/deepcharter/issues/2201), part of the opening redesign ([ADR 0200](0200-no-craft-stands-before-the-first-upgrade.md)). The road itself is [#2200](https://github.com/pkeppeler/deepcharter/issues/2200).

## Decision

- **A world with a Haul Road starts a new player at the road head**, on one of its spawn spots, facing the town. A death still brings a player back to the Continuity Office. A world built before the road keeps the old arrival whole, spawn, lit terminal and hangar issue.
- **The town's contract terminal is dark until the gate has power**; the road head's is lit. Only the colony's own plinth terminal is affected, asked by position (`Terminals.darkUntilPowered`).
- **Where a Mole is issued follows where its player is.** Near the motor pool it stands in the first free bay, 5% full and with 60 of its 100 hull (user decision, #2256). Past eight it stands on the road before the west bays, so no player waits for another to drive off. In town it is issued in the hangar as before. A late joiner gets the same, by either way.
- **The road head offers "Report straight to Prosperity"** to a crew member who has no Mole yet. It puts them by the hangar, where the issue above gives them a whole, full Mole, with the four biofuel in their pack (#2254).
- **The motor pool's Mole carries no spare biofuel.** A nearly dry tank would drink a spare in its fuel slot at once and leave the hauler's can nothing to do. Nothing fills a tank or a fuel slot by itself (user decision of 2026-12-23): the player pours the hauler's can. When that Mole first stands on the pad of the lit town its owner gets four biofuel in their pack, a hangar Mole's number, once, and puts them in by hand. It follows each owner's own Mole, not who sells, so a crew where one member sells for all still gives everyone theirs.
- **Only a first Mole is issued at the pool.** One issued again after a write-off goes to the hangar.
- **A lost can is replaced at the hauler's toolbox, at most once in five minutes of game time for each player,** while the pool Mole is still to be issued, or is still its owner's and was never fuelled or is under the low-fuel mark, until it first stands in the lit town. A wrong turn can burn the hauler's can (about 320 blocks out and back, cruising), and on the road there is no other fuel. A Mole destroyed before then clears what is owed.
- **A player who dies before reaching the pool** comes back in the Continuity Office and is issued their Mole in the hangar, as Report straight does.
- **A death before the town has power, and a wreck before it has power, are told the way on** in chat: the road, or the gate fuse that starts the hangar.

## Considered options

- **Issue at the pool on sign-on, from anywhere.** Rejected: the road head is some 450 blocks from the pool, so the chunk is not loaded. The Mole is there when its owner walks up.
- **Stock the spare at issue.** Rejected, as above.
- **Fill the tank when the Mole reaches town.** Rejected by the same decision: fuel is the player's to manage.
- **A limit on the number of replacement cans.** Rejected: the can after the last one would strand a new player.
- **No wait between replacements.** Rejected: anyone who left their own Mole dry could fill chests with 10 L cans.
- **A can only until the first pour.** Rejected: it stranded a player who took a wrong turn.
- **A hull low enough to set off the cockpit's alarm.** Rejected: the dent is a reason to visit the repair station, not an emergency. At 60 a Mole survives a fall of about 20 blocks, three times the depth of the old shaft.
- **Move an issued Mole to the hangar when its owner reports straight.** Rejected: its chunk is not loaded from the road head, and the button is only offered before there is one.

## Consequences

- The first haul has to pay the repair ($40), a tank of fuel and the scanner ($100). Two slabs of the vein pay $210 (`ArrivalPathTest`). The vein holds 64 ore, two slabs each for eight players who arrive together.

- The founding derelict stays in the hangar until a town issue takes it; in a world whose first Mole is issued on the road, `MOLE-0001` is that pool Mole.
- A player who signs on far from both places is told once which one their Mole waits at.
