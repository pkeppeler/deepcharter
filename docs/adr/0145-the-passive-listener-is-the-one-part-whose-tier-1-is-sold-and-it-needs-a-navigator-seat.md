---
status: accepted
---

# The passive listener is the one part whose tier 1 is sold, and it needs a navigator seat

[#1028](https://github.com/pkeppeler/deepcharter/issues/1028) builds passive listening (CREATURES.md section 8), a navigator's pod part. [ADR 0053](0053-tier-1-of-every-pod-part-is-a-crafted-unit-fitted-by-use-like-the-scanners.md) makes tier 1 of every pod part a crafted unit that the upgrade terminal does not sell. The user's decision of 2026-12-04 (on #1028, from the grilling of the ores, finds and crates bundle) is that this part "stays a normal layer 3 shop part", because passive listening is core counterplay for Drifters, Listeners and the Hush. The layer 3 find set's fossil sensor ([#1878](https://github.com/pkeppeler/deepcharter/issues/1878)) upgrades it, so the part itself is not a reward.

*Partly superseded by [ADR 0199](0199-the-return-gauge-is-a-second-part-whose-tier-1-is-sold.md) (#1275): the return gauge is a second track whose tier 1 is sold. What this ADR says of the listener stands.*

## Decision

- **The passive listener is the one track whose tier 1 is sold, not crafted (user decision).** `ComponentTrack.LISTENER` has one tier. `ComponentTrack.crafted()` is false for it alone, and `firstSoldTier()` is 1 for it and 2 for every other track. The rules that ADR 0053 made universal read these: `TierRefusal` refuses tier 1 only of a crafted track, `TrackOffer` offers its tier 1 as a row for sale, and `UpgradeTuning.worth` takes its tier 1 at its price, since it has no crafted worth. Its price is held by `EconomyAffordabilityTest` to a band of the run of a Prospector with tier 3 parts.
- **It has no crafted unit.** `PartUnits` registers none for it. Its pod-screen slot takes nothing, and its refusal names the upgrade terminal.
- **It needs a navigator seat (A).** `Chassis.takes(LISTENER)` is true only for a chassis with a navigator seat (`Chassis.hasNavigatorSeat`): a Prospector, not a Mole or the rescue tug. The terminal refuses it for a pod without one, before any money moves (`UpgradeRefusal.NO_NAVIGATOR_SEAT`), and the screen dims the track and says why. Moving parts between pods never lands it on a pod that cannot take it.

## Why the seat gate

- Seats follow the chassis ladder (SPEC section 7: the Prospector adds the navigator's seat). The ping is the navigator's (#988), and so is what this part hears: it draws on the navigator's sonar scope, which only the navigator sees.
- A part that would do nothing in a pod is a buy the terminal must refuse (the player-experience checklist's honest terminals, #1610, #1672).

## Considered Options

- **A crafted unit from layer 3 ore, as ADR 0053 has for every other track.** Rejected: the user's words are a shop part, and the ore ladder of layer 3 is being reworked (#1685).
- **Let the pilot hear on a solo pod.** Rejected for now: it is the navigator's part, as the ping is. An open question in [mechanics.md](../design/mechanics.md#passive-listening-1028-a).

## Consequences

- A future track whose tier 1 is sold sets `crafted()` false for it; every rule that reads the tier already reads `crafted()`.
- A charter on a Mole cannot fit the part until it has a Prospector.
