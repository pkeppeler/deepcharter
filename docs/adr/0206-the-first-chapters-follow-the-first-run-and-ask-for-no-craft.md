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

- **A finished step's popup names the next one**, and a player who joins on no charter inside the Continuity Office is told in chat how to reach the contract terminal. The line takes the place of "Directives wait on a charter": every shipped step is completed by the mod's own code, which does nothing on no charter, so no deed could raise that line any more.
- **In a lit town the fuse's step is recorded with the charter step**, so one popup names what is left, and the founder is sent `t01_lit` alone: never the power-on.

- **The dig step is done by ore in the bay, not by a depth.** The surface rock holds no ore and layer 1 starts 128 down, so a step done at ten blocks sent a crew back to sell with an empty hold. An older save that has the step keeps it. The first dive needs a pod that can reach that depth and return, which has its own issue.

## Considered options

- **Rename the directive ids after their new chapters.** Rejected: every rename needs a carry in two saved stores, and a player never sees an id.
- **Grant new steps to old saves (a new data version).** Rejected: nothing was added, so there is nothing to grant.
- **A chapter at the end for camp work.** Rejected: it would stay classified until the Prospector is restored, after the player needs it.
- **One welcome whose wording suits a dark and a lit town.** Rejected: it could not tell a new crew to put the fuse in, which is the first thing they must do.
