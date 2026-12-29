---
status: accepted
---

# Recovery units come by zone, and one trouble at a time

[#930](https://github.com/pkeppeler/deepcharter/issues/930): what sends a Recovery unit, how often, and what keeps one away. [ADR 0322](0322-a-recovery-unit-holds-a-pod-only-while-it-may-and-the-ore-stays-aboard-until-it-goes.md) has what it does once it is there.

## Decision

- **The rate belongs to a zone, by its name** (`RecoveryTuning.Draw.minutes`). A zone without a rate has no visits. Only the zones below the authorised area have one, so nothing comes above it, and nothing comes at all until those zones are built.
- **A chance every 5 s, for each pod once and each person on foot.** The crew has to be in act 3 and to have ore. The same questions decide as at the clamp, so a unit is not sent to a pod that it could not hold.
- **The pause counts from the end of a visit,** 2 minutes for the charter and everybody who was with it, 10 for a person visited on foot. It is kept in memory: a restart ends it, and a person's goes when they leave the game. The charter's stays, so to log out and in again gains nothing.
- **One trouble at a time.** A hazard that asks for the crew now registers with `PodTroubles`, and a unit waits, or lets go with nothing. A unit costs neither hull nor the way home, so it is always the one that gives way. `PodHolds` is for what has hold of a pod, `PodTroubles` for what keeps its crew busy.
- **A person alone is visited only where they could get to a pod of their own.** Otherwise eight seconds in a shackle could be what they were short of.
- **A Tally that calls is a warning with an answer.** It is seen and heard for 15 s, one blow breaks it, and the call waits out the pause as every visit does.

## Rejected

- **Metres past the line as the rate.** It would stand in for the zones until layer 6 is on the map, and then have to come out again.
- **A rate that rises within a zone.** The three figures are guesses until dives are measured, and a curve through them would look like more.
- **The Tally's sample as well as its call.** Two losses from one creature, and the second would hide the first.
