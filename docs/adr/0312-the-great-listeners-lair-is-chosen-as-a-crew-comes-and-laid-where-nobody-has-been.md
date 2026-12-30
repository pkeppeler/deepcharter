---
status: accepted
---

# The Great Listener's lair is chosen as a crew comes, and laid where nobody has been

The Great Listener ([#929](https://github.com/pkeppeler/deepcharter/issues/929)) stands on four legs in a clearing of the Singing Halls, and people fight it on foot. 53% of the Halls' floor is open well, about 72 blocks deep, and 1 clearing in 20 has ground to fight on. Worlds whose Halls exist already have no place for it at all.

## Decision

- **The server lays a floor over the wells of one clearing, once in a world**, when the first crew comes into layer 5 (`Lairs`, `LairGround`). It fills open cells and cuts no rock, since what lies behind the rock may be lava. No worldgen file changes, so old worlds get it too. It is saved (`LairData`) once laid, all in one tick.
- **It is a clearing that is loaded, that nobody has built in or can see now, with no pod in it or in the wells under it.** Of those it takes, the nearest first:
  1. one that a crew's first ping reaches and that nobody has explored;
  2. one that the ping reaches and that somebody has only seen, never coming within 48 blocks;
  3. a farther one that nobody has explored.

  Then less is asked of any of them after 30 looks, one a second: that nobody has been within 48 blocks, and 30 looks later nothing about who has been near.
- **What the first ping reaches is 144 blocks across** (`GreatListenerTuning.nearBlocks`): the 192 in which one is answered, less 48 for where the crew lands. The choice itself reads whatever is loaded up to 18 chunks each way, 430 blocks at the corner, and a lair that no ping reaches is a boss that a crew cannot find. One that near which is only in somebody's sight, or on its way in, is waited for 30 looks before 2 and 3. No look of that wait asks anything less, and the wait starts anew when none of the clearings waited for at the last look is waited for now, so a wait that moves from one clearing to two and then to the other keeps its count ([#2804](https://github.com/pkeppeler/deepcharter/issues/2804)). One in sight of which nobody knows more than is asked holds off less for as long as it is so.
- **It never covers a way that somebody has gone**, at any step. A pod climbs through open space alone, so a floor over its shaft would shut its way home. The explored maps ([ADR 0219](0219-explored-ground-is-kept-by-block-on-the-server-in-a-file-for-each-player.md)) tell, offline players' too: a clearing is barred when anybody has been in, or dug, one of the 8 rows right under a cell that would be laid. A body falls at most 3.92 blocks a tick and the map is written every tick, so at most 3 rows are missed.
- **Only the campaign's own level chooses one**, the overworld. A test's level of the same type does not.

## Considered options

- **Placing it in worldgen.** It would need new chunks, and the cost pair of a changed layer path.
- **Telling a dug shaft by its walls.** Built first: only what is dug goes straight up and down. A bore that moves over by a block, a drift, a trench and a short shaft all passed for natural, and their way home would have been shut.
- **Leaving holes open in the floor.** Most clearings have narrow natural holes too, and a person thrown about in the fight would fall 72 blocks through one. 5 of 36 clearings were left when every such hole was kept or barred.

## Consequences

- **A walk through a hall bars it for good**, where its ground lies two rows or more under the floor: 67 of 310 columns to stand on in one clearing, 139 of 479 in another. The lair goes to a hall that nobody has walked. 36 to 48 clearings are in reach of the choice, and 10 to 16 of a ping.
- **A first crew has it 6 to 57 blocks across from where its pod comes in**, over 15 ways in, in 5 worlds ([mechanics.md](../design/mechanics.md#the-great-listener-929-a)).
- **Where every clearing in reach is barred there is no lair**, and the log says so once, with the reason for each. The crew gets one when it goes on to halls that are not.
- The rule leans on the explored maps being older than layer 5 (24 and 28 December 2026). A map at its size limit drops what was visited last of all, and one that cannot be read is logged and says nothing: a shaft known to that map alone could be covered.
- Whoever logged off on low ground in the hall comes back standing on the floor.
- One look costs 11 to 12 ms, and the floor with it 10 to 18 ms, on a test server with small maps. There is one look a second until the lair is laid, and none after.
- The Nervium's node stands on the floor. One that a command takes away is set again.
