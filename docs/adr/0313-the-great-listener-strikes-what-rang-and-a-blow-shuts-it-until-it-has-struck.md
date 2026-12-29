---
status: accepted
---

# The Great Listener strikes what rang, and a blow shuts it until it has struck

Layer 5's boss ([#929](https://github.com/pkeppeler/deepcharter/issues/929)) is to be fought by a crew in which the pods are loud bait and the people on foot do the harm, by one player alone with decoys, and by a second charter later.

## Decision

- **It is a place and a state, with no hit box** (`GreatListenerFight`). It strikes the place that rang ([ADR 0296](0296-a-listener-goes-to-a-place-that-rang-and-only-what-a-crew-does-rings.md)), never who made the noise, and it cannot hear feet. Ten seconds of quiet lift its legs. In its lair a pod that flies, drives or drills rings too, which it does not for a small Listener.
- **Only a charge set by hand on a lit node hurts it.** A shot, a landing throw and a working pod near a node shut it, so no launcher does the job. The charge counts for whoever set it, whoever is there when it goes off, and as the server stops: they were told to walk away.
- **A blow shuts every node until it has struck some rounds more**: 12 rounds shared over the blows but the last (`GreatListenerTuning.Will.shutFor`), so 4 after each of 4 blows, 2 from 7 on. Legs that strike together are one round. Meanwhile a sonar burst does nothing to it: none goes out, unless another creature is near enough to be held. One charge burns at a time, and with all four legs folded the first of them comes up again, in 3 s and with a sound of its own. A decoy lasts 4 strikes, so for one player it is one decoy for one opening.
- **What it takes goes by who was there in the last minute**: 4 blows, 2 more for each pod past the first, 1 for each person on foot past the first, 12 at most. How far it is driven off is saved for each charter as a share, as the Undertow's is, so whoever joins or leaves changes what is left fairly.
- **What it is doing is in memory.** That it is awake is saved. After a restart, or 10 s with nobody there, it warns again for 10 s.

Crews that make no mistake (scripted, `GreatListenerCrewTest`), from the end of the warning:

| Crew | Time | Charges | Decoys |
|---|---|---|---|
| 1 on foot, who goes back to a pod for air | 102 s | 4 | 4 |
| 2 on foot | 112 s | 5 | 5 |
| 4 on foot | 149 s | 7 | 6 |
| 2 on foot, 2 in pods | 123 to 150 s | 7 | 5 or 6 |

The crew with pods varies from run to run: which places ring, and so which leg goes where, depends on how the pods stand after a strike.

The floor for one is 84 s by sums: a gap from blow to blow is four strikes and a fuse. People take longer.

## Considered options

- **No rule between two blows.** Built first: every leg that stood had an open node, so the fight was one walk from foot to foot, and 26 s long.
- **A timer after a blow.** The same length, with nothing to do in it. With strikes to be drawn, the crew keeps something ringing, and the gap is when one alone fetches air.
- **More blows.** It takes about 15 to last 90 s, all alike, at $60 each.
- **Only the leg that has just struck opens.** About 7 s a blow, so half a minute again.

## Consequences

- The fight outlasts a stock suit, which holds 60 s there. One player alone needs a pod in the lair to breathe in; a scripted one without it died. Progress is kept.
- The suit's warning comes before the fight. While the amber or the red one is up, what the fight has to say goes to the chat, and its sounds start at half their volume for that player (`AirDuck`).
- A pod parked there with nobody aboard is never struck. With somebody aboard it is struck only when something rings within 5 blocks of it, and a whole hull takes 10 strikes.
- It departs from [ADR 0262](0262-the-hush-is-a-height-both-sides-compute-with-no-entity-and-no-blocks.md) in how it is drawn: it has an edge, so one entity that is not saved carries its body (`GreatListenerBody`). The state stays the world's, so an unload or a `/kill` loses nothing: `GreatListenerBodies` puts another there.
- The body is told moments of the game's clock (`GreatListenerPose`: when a strike falls, when a leg stands again), not counts, so it is sent only when something else begins. Each client works out from it where a leg is, and the server's tests ask the same code.
- **A node opens once its foot is seen on the ground**: 24 ticks after a strike, 8 after a burst that has brought the legs down. It is never drawn open while it refuses a charge.
- The ring on the ground that says where a strike falls is worked out from the same pose and drawn apart from the body, so another look keeps it. What is hit and what is drawn ask one class (`GreatListenerRing`), as a charge in the hand and the readout's name of a node do (`GreatListenerNodes`).
- Its legs are aimed in code, not by an animation file: the feet stand elsewhere in every lair and it strikes anywhere. A shin is three pieces that slide into each other.
- While it is awake no charge is set by hand on its floor but on a node. No blast, gas included, opens the floor that was laid, awake or asleep (`PodCharge.SPARES`): under it are wells. A drill does.
- A charge that a resting pod sets beside a node does nothing. The blast does not say whose it was, so everybody there is told that it takes a hand.
- Its nodes are the one creature's sign with a sonar kind of its own (`SonarKind.NODE`). As ore, two or three of the four were cut from a ping in a real lair, where 133 to 192 ore echoes compete for 32 places.
- A new loud thing rings here when it rings for a Listener (`Rings.live`).
