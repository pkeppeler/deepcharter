---
status: accepted
---

# Where an item no recipe makes is found is read from the loot tables

Issue #1984, a follow-up to #1955 (PR #1979). The parts catalogue ends a recipe chain at an item no recipe makes with NOT CRAFTED: salvage cloth ends lead, then string, then cloth. The chain sends the player to fetch the item, and the screen did not say where. No record of where an item comes from existed, and a hand-kept one would go stale with the next loot change.

## Decision

- **The places come from the loot tables the server loaded.** `handbook/ItemSources` reads every loot table file of ours from the server's resources and collects, at any depth, its item entries, item tag entries and references to other tables. A **place** is a table the player meets: a block of ours that breaks into it (named by the block), a creature of ours that drops it (named by the creature), or a table of ours that no other table names and that is no block's or creature's, such as the wreck's locker (named by `deepcharter.catalogue.place.<path>`, with its id in words as the fallback a client shows for a datapack's table that has no line). A table another table names, such as a deep crate's layer contents, is no place of its own: what it yields counts at the place that names it. A block is never the source of its own item.
- **It reads the files, not the parsed `LootTable`.** The parsed table keeps its pools and entries private, and reaching them would take an accessor mixin for each of five classes. The files are what the loot loader parsed, datapack overrides included, and no code of ours changes a loot table after it loads.
- **The places ride in the recipe unlocks payload** ([ADR 0070](0070-the-server-recipe-book-holds-exactly-the-known-recipes-and-the-vanilla-recipe-packets-carry-it.md)'s amendment for #1955), as names, for items no recipe makes, up to three each and at most 512 items (the shipped game has a few dozen). The payload refuses an item with no places, one with more than three, and a made item sent with places, so a decoded payload is one the server could build. `KnownRecipesTest` measures each shipped entry against a 256-byte budget and checks that 65,000 unlocker entries and 512 such entries fit the 1 MiB limit together. The payload is built once per recipe manager, and `/reload` replaces the loot tables with the recipes, so a reload rebuilds both.
- **The console names two places** under NOT CRAFTED, as a second line that glows ("FROM DEEP CRATE OR SALVAGE CRATE"), and says AND MORE for a third. An item with no known place keeps NOT CRAFTED alone.
- **Terminals and hand-outs are not read.** A terminal's wares and the find-set rewards live in code, not in a table; an item found only there keeps NOT CRAFTED alone until a later issue reads them.

## Consequences

- A loot file that cannot be opened or is not JSON is skipped with a warning (the loot loader refuses it too); any other exception in the walk is a bug and is not caught. `ItemSourcesTest` checks every loot table of ours the server loaded was read.

- The walk can name a place whose table never yields the item (an entry behind a condition no roll meets). `ItemSourcesTest` rolls every place's table, in every state of its block, until each item it is named for has dropped, and fails on one that never does in 20,000 seeds.
- A new loot table that no other table names and that is no block's needs its `deepcharter.catalogue.place.<path>` line: `ItemSourcesTest` fails without it.
- A vanilla block's table is not read, so a vanilla item found only in vanilla blocks keeps NOT CRAFTED alone.
- A creature table of ours would be rolled as a chest by the test, which has no killer to give it; the first one fails `ItemSourcesTest` until the test learns to roll it.
