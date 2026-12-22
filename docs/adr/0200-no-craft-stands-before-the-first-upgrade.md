---
status: accepted
---

# No craft stands before the first upgrade

Issue [#2194](https://github.com/pkeppeler/deepcharter/issues/2194), part of the opening redesign ([#2193](https://github.com/pkeppeler/deepcharter/issues/2193)). User decisions of 2026-12-22, from the friends' playtest feedback. **Decided, not built:** each part lands with its own issue, and until it does the build behaves as the superseded ADRs say.

Four friends lost interest in their second hour, before each of them had a pod. `BootstrapCost` puts the bootstrap at 12.3 minutes, but it models an expert (a sprint, 2 seconds to each crate, 5 seconds a craft, no reading or searching). About 70% of that is one furnace. Before the first dig came eleven one-off crafted parts (seven for three terminals, four for a Mole), four more for each other player, and about 2,400 words of handbook and transmissions. Drilling was step 16. The first sale bought almost nothing, because every first-tier part was hand crafted.

## Decision

- **Nothing is crafted before the first upgrades.** A new player drives and digs before they make anything. A player is on their first real dive by minute 20, or the opening has failed.
- **Each player is issued a Mole** ([#2196](https://github.com/pkeppeler/deepcharter/issues/2196)). No parts are assembled for it.
- **The upgrade terminal sells every tier**, tier 1 at the price it had before it was crafted ([#2195](https://github.com/pkeppeler/deepcharter/issues/2195)). The one exception is the scanner's, $100 and not $200, so that any four ores pay for it.
- **The terminals are not repaired with crafted parts** ([#2198](https://github.com/pkeppeler/deepcharter/issues/2198), [#2205](https://github.com/pkeppeler/deepcharter/issues/2205)). One found fuse at the gate powers the pump, ore processor, upgrade terminal, repair station and hangar; each later building wakes when its own fuse is found in the dig.
- **The handbook stops teaching** ([#2202](https://github.com/pkeppeler/deepcharter/issues/2202)). One objective line on screen names the next thing to do.
- **Giving up a wreck has no wait** and goes on the charter's debt ([#2196](https://github.com/pkeppeler/deepcharter/issues/2196), whose ADR records the detail).
- **Crafting stays** for tools, building and outposts.

The design and its timetable are in [SPEC.md section 4](../SPEC.md#4-core-loop-and-progression).

## What this supersedes

Only these parts. Everything else in each ADR stands.

| ADR | Superseded | Stands |
|-----|------------|--------|
| [0048](0048-the-tier-1-scanner-is-a-crafted-unit-fitted-by-use.md) | The scanner unit is crafted; the terminal does not sell scanner tier 1 | A unit a player holds still fits by use; tiers are bought in order |
| [0053](0053-tier-1-of-every-pod-part-is-a-crafted-unit-fitted-by-use-like-the-scanners.md) | Every first-tier part is crafted and none is sold | Fit by use (held units and find-set reward units); the parts whose tier 1 was already sold; the ore processor's WITHDRAW ORE |
| [0014](0014-terminal-repair-is-one-world-wide-chain.md) | Terminals are repaired by inserting crafted parts, in a prerequisite chain | Power is one world-wide, versioned state; the access policy; terminals cannot be broken |
| [0117](0117-each-charter-member-crafts-one-mole-and-a-wreck-keeps-its-owners-place.md) | A Mole is assembled from four crafted parts, and the founding Mole is repaired; the write-off's wait, its payment from the account and the refund of a filing; the rejected option "scrap or write off from a distance without a wait"; the consequence that a broke solo player has no way out | One place a player, and the other wreck rules; [ADR 0104](0104-a-stranded-pod-is-the-players-to-get-home-and-the-company-sends-no-crew.md) stands |
| [0021](0021-the-hangar-is-a-terminal-and-its-repair-founds-the-mole.md) | Repairing the console with four parts founds the Mole | The hangar is a terminal; restore; the order of checks in an action |
| [0133](0133-the-scanner-craft-step-moves-to-chapter-six-and-keeps-its-id.md) | Chapter 6 asks the player to craft a scanner unit, under the id the step had in chapter 1 | Fitting a scanner is chapter 6's step; saved progress that holds the old id still loads |
| [0132](0132-the-charter-step-comes-first-and-a-charter-has-always-done-it.md) | Chapter 1 as the way a new player is told to sign on, with the gathering and crafting steps behind it | A player on no charter completes no Directive; a charter has always done the charter step |

## Considered options

- **Keep the craft and make it cheaper** (fewer parts, faster smelting). Rejected. The cost is as much the reading, searching and one-off recipes as the furnace, and a cheaper gate still stands between a new player and their pod.
- **Keep the craft for later players only.** Rejected. The friends who lost interest were waiting for their own pods.
- **Start every player in town with a Mole and no walk.** Kept as a choice for late joiners and repeat worlds, not the default: the road teaches light, salvage, fuel and drilling by doing.

## Consequences

- The surface yard's salvage no longer paces the opening. It still supplies wood, metal and crate lots for tools and building.
- The crafted bootstrap items and their handbook steps go with the issues above. Those issues handle old saves and held items.
- Money from the first haul has to buy something: the first haul always covers the scanner.
- The expert model in `BootstrapCost` stops being the pacing gate ([#2199](https://github.com/pkeppeler/deepcharter/issues/2199)).
