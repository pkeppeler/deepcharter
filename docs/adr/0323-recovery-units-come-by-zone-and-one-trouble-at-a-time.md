---
status: accepted
---

# Recovery units come by zone, and one trouble at a time

[#930](https://github.com/pkeppeler/deepcharter/issues/930): what sends a Recovery unit, how often, and what keeps one away. [ADR 0322](0322-a-recovery-unit-holds-a-pod-only-while-it-may-and-the-ore-stays-aboard-until-it-goes.md) has what it does once it is there.

## Decision

- **The rate belongs to a zone, by its name** (`RecoveryTuning.Draw.minutes`). A zone without a rate has no visits. Only the zones below the authorised area have one, so nothing comes above it.
- **More often the further below is meant by the dive.** The mean time between visits is the same in the Cinder Crust and the Arteries, and shorter in Checkpoint. A dive in the Crust still has fewer, since a unit finds an open way in 50 of 100 looks there and in 81 of 100 in the Arteries. `RecoveryDiveTest` holds those shares.
- **A chance every 5 s, for each pod once and each person on foot.** The crew has to be in act 3 and to have ore. The same questions decide as at the clamp, so a unit is not sent to a pod that it could not hold.
- **The first notice counts as a visit.** Act 3 begins with T35, and the charter then has the same two minutes: nobody is robbed while the notice that announces it is still on the screen.
- **The pause counts from the end of a visit,** 2 minutes for the charter and everybody who was with it. A person visited on foot has 10, but only on foot: a crewmate who steps out, draws a unit and climbs back in does not spare the pod. It is kept in memory: a restart ends it, and a person's goes when they leave the game. The charter's stays, so to log out and in again gains nothing.
- **One trouble at a time.** A hazard that asks for the crew now registers with `PodTroubles`, and a unit waits, or lets go with nothing. A unit costs neither hull nor the way home, so it is always the one that gives way. `PodHolds` is for what has hold of a pod, `PodTroubles` for what keeps its crew busy. A trouble counts until a minute after it began, however often it comes and goes in that time, or a crack left open on purpose, or a fall of lava that stays where it is, would be the cheapest answer to every unit. A hull that burns counts for as long as it burns: it costs hull or coolant, so it is no cheap answer. One that has settled counts again only once it has been gone for 30 s: the lava watch starts afresh with every crew that climbs in, so to hop out and in beside a fall would end any hold. A limpet on the hull and heat are no troubles: a crew carries both for minutes at a time and works on, and neither asks for the pilot at once.
- **A person alone is visited only where they could get to a pod of their own.** Otherwise eight seconds in a shackle could be what they were short of.
- **A Tally that calls is a warning with an answer.** It is seen and heard for 15 s, and one blow breaks it. None comes during a pause, when a call would lapse, and a crew that broke one is left in peace for as long as after a visit. By the Conduit the visits come 1.3 to 1.8 times as often as by the zone alone, worked out and not measured; twice is the most that was wanted.

## Rejected

- **Metres past the line as the rate.** It would stand in for the zones until layer 6 is on the map, and then have to come out again.
- **A rate that rises within a zone.** The three figures rest on a few dozen bores of a bot, and a curve through them would look like more.
- **The Tally's sample as well as its call.** Two losses from one creature, and the second would hide the first.
