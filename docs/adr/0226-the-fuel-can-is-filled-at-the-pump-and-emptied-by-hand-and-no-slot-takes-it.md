---
status: accepted
---

# The fuel can is filled at the pump and emptied by hand, and no slot takes it

Issue [#2275](https://github.com/pkeppeler/deepcharter/issues/2275). Changes the one-use can of the Haul Road ([ADR 0207](0207-the-haul-road-is-built-with-a-new-colony-and-the-town-is-drawn-on-its-horizon.md), [ADR 0213](0213-a-new-player-arrives-on-the-haul-road-and-draws-a-nearly-dry-mole-at-the-motor-pool.md)).

## Context

A crew that heard a pod was out of fuel did not know what to bring, and pump fuel could not leave the pump. The hauler already gave each new player a Fuel Can, which filled a pod to 10 L and was used up. Two items of one name would be worse than either.

## Decision

- **One can, kept.** The hauler's Fuel Can is the same item: it comes full, and once poured it stays, to be filled again. The fuel pump sells an empty one for $50 to a player who lost theirs.
- **It holds 10 L of pump fuel**, a stock tank, bought at that pump's price a litre from the same entry (`fuel/litre`), whole litres, as FILL UP does. No soot.
- **It empties only by a player's own act:** a right-click on a pod pours in what the tank has room for, and the rest stays in the can. As with coal, nobody is asked whose pod it is, so a crewmate's, another charter's, a rescue tug's and a derelict's tank all take it.
- **The pod's fuel slot does not take it.** The slot feeds the tank by itself whenever there is room, so a can in it would be a second tank that refills the first, which the user ruled out (2026-12-23). It would also hand the pilot the Reserve Fuel Tank's use from the seat. The can is therefore not in the `pod_fuel` tag, and a light tower does not take it either.
- **What keeps the $100 Reserve Fuel Tank and coal worth having:** a full can weighs 8, more than an ironium ore (5) and over twice what coal weighs a litre; it takes a slot of its own; it holds 10 L where the Reserve Fuel Tank gives 25; and it is poured from outside, never from a seat, of that pod or of another.
- **An empty can is the item's default.** The litres are a versioned component on the stack, and only the pump, a pour and the hauler set them. The component refuses 0, a negative number, NaN and more than a can holds, from the disk and the wire too, so a can sold, given by a command without the component, or read from data this build does not know holds no free fuel. An operator, or a player in creative mode, can still make a full can, as they can any item.

- **An empty can is no obstacle.** With one in hand a click on a pod boards it, dry or not. The readout aboard says what a dry pod needs.

## Consequences

- The hauler gives a new can to a player with none every five minutes until their pool Mole is fuelled, so to one who never draws a Mole for ever. Accepted: nothing buys a can, and its 10 L cost $10 at the pump.
- A can saved by an older build had no litres on it and reads as empty. A player still on the road gets it filled at the hauler, which now fills a poured can and gives a new one only to a player with none.
- The hauler's can slows its carrier by 16% on the way to the motor pool. `ArrivalPathTest` counts that in its times.
- A town pump cannot reach the hangar's bay (it serves 8 blocks). The can does, so the objective line sends the pilot of a dry Mole there to the pump, if the account pays for what they lack.
