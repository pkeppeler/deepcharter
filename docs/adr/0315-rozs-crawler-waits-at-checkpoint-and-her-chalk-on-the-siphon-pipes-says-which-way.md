---
status: accepted
---

# Roz's Crawler waits at Checkpoint, and her chalk on the siphon pipes says which way

Issue [#713](https://github.com/pkeppeler/deepcharter/issues/713). Builds on [ADR 0279](0279-the-head-of-convoy-nine-and-the-lymphium-node-never-run-out.md) (a wreck for each charter), [ADR 0299](0299-a-crew-that-finds-the-storys-bay-empty-is-told-which-way-another-prospector-lies.md) (a rough way and no needle) and [ADR 0309](0309-layer-6-is-a-band-with-rivers-of-still-lava-and-one-checkpoint-for-each-world.md) (one Checkpoint for each world).

## Context

The Crawler's wreck lies in one hall, 96 to 192 blocks from the origin in a new world and up to 4,800 in one played before layer 6. A wreck locator reads 256 blocks at most, and nothing in the layer pointed to the hall.

## Decision

- **The wreck is a `LastingWreck`** (`CrawlerWreck`), as the Hauler's and the Badger's are: one for every charter that has had none, set while nobody can see the place, read by the locator before that. It stands on the road 15 blocks east of the hall's middle, past the gate, with its drill to the east, where Roz went on alone. She left one lamp burning on its back wall, which a crew at the gate sees first, and the client draws that wreck no darker than block light 12: the hall has no lamp, and a crew could not make out what they came for. That holds for the wreck that nobody owns, in the bay or on a cable; one that a crew has lost is as dark as any, but for the lamp. It has no serial of its own. The hall itself is unchanged, so no chunk costs more.
- **A crew learns the way in the Arteries, from chalk on the Company's siphon pipes** (`SiphonChalk`). Whoever is within 16 blocks of a pipe and sees it reads one line on the action bar, rider or walker: "Chalk: my Crawler, 350 m north-west, below. Tow her home. —R." The distance goes in steps of 50, and under 100 m it says "close by".
- **Past 500 m the line says to bring a Hauler.** Measured on 2026-12-29: a tug with a tier 3 tank burns 4.8 L in 500 blocks on the ground, with the wreck or without. The round trip to layer 6's floor takes 19.9 L. So 500 blocks out and back make 29.5 L, and its tank and one full fuel can hold 30.5. The 500 m are measured from the pipe and the fuel is spent from the crew's own shaft, so 1.0 L, about 50 blocks each way, is all the margin there is; a second can is the way out. A Hauler with tier 5 parts burns 7.2 L on those 1,000 blocks out of 50, and drives them a third faster.
- **The next pipe that speaks to a player stands at least 200 blocks from the last.** The last one speaks again to whoever comes back to it after 60 s. The line comes with a sound.
- **The objective line keeps it** for whoever has read a pipe: "Roz's Crawler: about 350 m north-west, below", with an arrow no finer than the words, as the way to another Prospector has. In layer 6 it comes after all that is about the player's own pod and their crew's and before the open steps, outside after those too. It ends ten minutes after the last pipe they read, and for the whole crew once one of them has seen the wreck from within 24 blocks: they know then where it is. It gives way to a locator that reads the wreck, whose figure is exact. Beside a pilot's scanner one row of it has no room, so any objective line then takes two short rows; on a GUI 320 wide with the scanner open even those have none, and the line waits until the panel is gone. This is kept in memory: after a restart the next pipe says it.
- **A record that cannot be read** sets no wreck, keeps the chalk silent, and the hangar restores no found Crawler: at $200,000 a crew is not given two. The Hauler's and the Badger's let the crew through.
- **A crew with its wreck in hand is sent to no other.** A find holds its place for 20 minutes after it is towed off, and a crew may save for $200,000 for longer. So the record notes which crew last had the wreck on its cable: while it is still on one, or stands at the hangar, that crew reads no chalk, has no line, no second wreck is set for it and its locator is told of none. The Hauler and the Badger have no such note yet.
- **It is silent** for a charter that has had its Crawler, while a crew has the wreck away from its place, and while a creature holds the player, whose way out has the bar.
- **The rivers' rows are read from the world's own feature data,** so one row of blocks a river is looked at, once a second, and layer 6's worldgen needs no change for it.

## Measured

How far a crew flies along a river before the first pipe speaks: median 60 to 104 blocks, and 52 to 204 in the median of each of 20 worlds. It is a model: the rivers are those worlds' own noise, the draw of pipes is the feature's odds, and the share of pipes that find a roof is counted in two real patches (15 of about 26, and 44 of about 55). About 1 flight in 60 follows a river that closes on itself with no pipe in it; such a crew has two more rivers. Over 300 blocks in the median the design would have had to change.

## Considered

- **Chalk as a block or a texture on the pipe.** Rejected: it would be a change of worldgen for a mark that nobody can read from a pod in passing.
- **A line through rock.** Rejected: a pilot in a bore beside the hall would read chalk that they cannot see.
- **A mark on the map or a needle.** Rejected, as in ADR 0299: the locator is what a crew pays for that.
- **A lead in the handbook.** It is full, and the mark is found where it is needed.

## Consequences

- A world where no site for Checkpoint could be settled has no Crawler and no chalk.
- A brass pipe with a pipe on it that a player stands in a river's row, upright, speaks as the Company's do.
