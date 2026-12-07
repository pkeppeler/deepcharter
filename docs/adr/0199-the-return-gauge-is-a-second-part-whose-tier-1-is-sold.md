---
status: accepted
---

# The return gauge is a second part whose tier 1 is sold

Partly supersedes [ADR 0145](0145-the-passive-listener-is-the-one-part-whose-tier-1-is-sold-and-it-needs-a-navigator-seat.md), which made the passive listener the one track whose tier 1 is sold, and so takes a second exception to [ADR 0053](0053-tier-1-of-every-pod-part-is-a-crafted-unit-fitted-by-use-like-the-scanners.md) (every tier 1 is a crafted unit). Issue [#1275](https://github.com/pkeppeler/deepcharter/issues/1275), under the creative liberty of `designing-mechanics` (pod upgrades).

## Decision

- **The return gauge's tier 1 is sold at the upgrade terminal, not crafted (A).** `ComponentTrack.RETURN_GAUGE` has two tiers; its `source()` is `SOLD`, so `crafted()` is false and `firstSoldTier()` is 1, and the rules ADR 0145 wired to `crafted()` apply unchanged: `TierRefusal` does not refuse its tier 1, `TrackOffer` offers it for sale, and `UpgradeTuning.worth` takes it at its price. Tier 2 is bought over tier 1, at its price less the trade-in.
- **It has no crafted unit.** `PartUnits` registers none for it.
- **Its prices are held by a test.** `EconomyAffordabilityTest` holds tier 1 ($500) and tier 2 ($1,250) to the run of a Mole in layer 2, where the climb home first takes a real share of a tank.
- **ADR 0145's "the one track" is now "a shop part".** What it says about the listener (one tier, the navigator seat) stands.

## Why

- A gauge is an instrument bought for a deep run, not a part a crew needs to start digging: the bootstrap's crafted units (ADR 0053) are what a first dive is built from, and a player meets the climb home as a real cost only from layer 2.
- A crafted tier 1 would need a recipe from a material the first layers do not yet ask for, and the craftability walk (`ObtainableItemsTest`) would ask for that material at the layer the part is first wanted.

## Considered Options

- **A crafted unit, as ADR 0053 has for most tracks.** Rejected for the reasons above.
- **Amend ADR 0145 in place.** Rejected: its title states the rule, and a reader of the title would be misled.

## Consequences

- The shop parts are the listener and the return gauge; a third one follows this ADR and sets `source()` to `SOLD`.
- Reversing it is small: one `Source` case, a unit and its recipe, and the prices.
