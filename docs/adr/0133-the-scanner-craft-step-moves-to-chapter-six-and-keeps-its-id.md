---
status: accepted
---

# The scanner craft step moves to chapter 6 and keeps its id

*Superseded in part by [ADR 0200](0200-no-craft-stands-before-the-first-upgrade.md) (#2195): the step that asked for a crafted scanner unit is gone, and the terminal sells the scanner. Saved progress that holds its id still loads.*

Amends [ADR 0048](0048-the-tier-1-scanner-is-a-crafted-unit-fitted-by-use.md) (where the craft step sits). Issue #1431, a user decision of 2026-11-25: the scanner stays a crafted item, and the step that asks for it moves later, next to fitting it. A playtester said crafting it in chapter 1, long before it can be fitted, made no sense.

## Decision

- **The step is chapter 6's first.** `seeing_below` asks for a scanner unit, then for fitting it (`install_scanner`), then for finding ore. Chapter 1 no longer asks for the scanner.
- **The id stays `deepcharter:handbook/welcome/craft_scanner`.** ADR 0048 made it permanent because saved progress names it. A chapter lists its directives by id, and nothing reads a chapter from an id's path, so the old id works in chapter 6. Its advancement stays at `advancement/handbook/welcome/craft_scanner.json`, still completed by holding a unit. Its lang key stays `deepcharter.handbook.directive.welcome.craft_scanner`, since a directive's key follows its id.
- **No carry and no version bump.** A crew that crafted the scanner already has the id done, and reads it done in chapter 6. A crew that did the rest of chapter 1 but not the scanner now has chapter 1 finished. [ADR 0107](0107-a-step-added-to-a-shipped-chapter-reaches-old-saves-once-through-a-version-bump.md) is about a new id reaching old saves; this step adds none.

## Considered Options

- **A new id, `handbook/seeing_below/craft_scanner`, with a carry.** Rejected. A directive is completed through the advancement of the same id, so a new id needs a new advancement that players who hold no unit any more cannot earn again. It would also need a rename in `DirectiveCarry` and its tests, for an id no player sees.

## Consequences

- The id's path names chapter 1 while the step sits in chapter 6. The pinned lists in `HandbookChaptersSixToNineTest` say so.
- The handbook no longer asks for the scanner before the first runs in chapters 4 and 5. A charter that crafts it early still can: the recipe is the same, and its ingredients make it known.
- A crew from before ADR 0048 that bought tier 1 and finished chapter 6 never crafted a unit, so chapter 6 opens again on the craft step for them. Until now chapter 1 stood open on the same step, so their handbook moves forward, not back.
