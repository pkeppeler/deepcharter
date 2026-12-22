---
status: accepted
---

# The first chapters follow the first run and ask for no craft

Issue [#2218](https://github.com/pkeppeler/deepcharter/issues/2218), after [ADR 0200](0200-no-craft-stands-before-the-first-upgrade.md). The small fix that makes the new rules playable; [#2202](https://github.com/pkeppeler/deepcharter/issues/2202) still turns the handbook into a reference.

## Decision

- **Chapter `welcome` holds sign on, the fuse and board your Mole. `fuel_is_life` holds fly, drill and return. `every_sale_counts` holds sell, buy and refuel.** Refuelling follows the first sale because a new charter has no cash for the pump.
- **"Get your Mole" is not a step.** The Company issues the Mole on sign-on, so the step was done before the fuse above it and its popup never showed. The boarding step says where the Mole stands. A player whose Mole waits (away from town, or a full bay) is told in chat.
- **The chapters `back_online` and `meet_the_mole` are gone.** Their steps keep their ids, so the ids no longer say which chapter lists them.
- **The gathering steps, `repair_mole`, `haul_ore` and `install_component` are gone.** Salvage and camp work is a text page in `every_sale_counts`. Buying installs, so the second step was the same press.
- **No saved data moves.** Every step a chapter still lists is one an older save may hold, and no chapter an older save could read is classified by the new order. A saved id that no chapter lists is kept and ignored.
- **A charter founded in a lit town gets its own welcome, `t01_lit`,** which asks for no fuse. Its handbook step completes by itself, as before.

## Considered options

- **Rename the directive ids after their new chapters.** Rejected: every rename needs a carry in two saved stores, and a player never sees an id.
- **Grant new steps to old saves (a new data version).** Rejected: nothing was added, so there is nothing to grant.
- **A chapter at the end for camp work.** Rejected: it would stay classified until the Prospector is restored, after the player needs it.
- **One welcome whose wording suits a dark and a lit town.** Rejected: it could not tell a new crew to put the fuse in, which is the first thing they must do.
