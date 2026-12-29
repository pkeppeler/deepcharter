---
status: accepted
---

# A chassis' place on the ladder is not its part cap, and the Crawler takes no tier 5 drill

Issue [#713](https://github.com/pkeppeler/deepcharter/issues/713). Builds on [ADR 0043](0043-the-mole-is-tall-for-an-upright-pilot-and-the-ladder-is-the-bore-width.md) and [ADR 0279](0279-the-head-of-convoy-nine-and-the-lymphium-node-never-run-out.md).

## Context

One number, `tierCap`, said two things: the best part a chassis takes, and which of two chassis is the bigger. That held while each chassis took one tier more than the last. The Crawler does not. It takes tier 5 parts as the Hauler does, a drill only up to tier 4, and alone the top heat shield.

## Decision

- **Which chassis is bigger is its place in the list of shipped ones** (`Chassis.rank`). It is not a number of its own, which could disagree with the list. A tug or a test's chassis has no place.
- **What part a chassis takes is asked for each track** (`Chassis.cap`). A chassis may be held to less on a track (`Chassis.holding`), never to more, so `tierCap` stays the best tier it takes of anything.
- **Move Parts leaves a part with the pod that works it in full.** A Hauler's tier 5 drill stays on the Hauler. A part that neither pod works in full still moves up, as before.
- **The Crawler is held to a tier 4 drill.** By the balance model, with every part, a Crawler with a tier 5 drill would earn 9% less than a Hauler in layer 6. Few would feel that, and the Hauler would have no work left. With tier 4 it is 18% less in layer 6 and 63% less in layer 5. So the Hauler opens the way, and the Crawler works where the lava is.
- **The rock of layers 6 and 7 never asks a Crawler for a drill it cannot take.** It is found in layer 6, and layer 7 is built for it. Rock there that cuts slowly under a tier 5 drill, as hornfels does, would leave it slow where it is meant to work. Whoever builds either layer keeps the rock to a tier 4 drill, or gives the Crawler tier 5 and says what the Hauler is then for.
- **The Crawler takes 0.67 of the heat from lava, gas and hot rock alike,** and one place says so. With coolant and a liner no lava reaches the hull in layer 6, so there the hot rock is what the lean is for. In the model a Crawler with every part survives 2.5 times as well as a Hauler with radiator 5, and 2.3 times with radiator 4. Without the lean on hot rock it would be 1.7 and 1.5 times, and 1.5 is the least it should be.
- **With radiator 4 the Crawler earns 3% more than a Hauler, and that stays.** Radiator 5 is what makes a crew ready for layer 6. One that comes early has a reason to want the Crawler.
- **The restore aims at $200,000 and 1 Nervium.** It should take one player 25 to 35 minutes of all they earn from their first dive in layer 6, and a crew of four 5 to 9. The model says 31 and 7. For a player who owns every tier 5 part already it is about 10 minutes, at a Hauler's $20,700 a minute. The price stands at $200,000. Read again on 2026-12-28 on layer 6 at 5e843b114, that is 25 minutes for one player and 8.7 for a crew of four, counted from nothing. Counted after the cash they arrive with it is 22 and 4.1, which is the least it can be: the model buys nothing else meanwhile, while a real crew also buys parts, looks for the wreck, tows it and fights for the Nervium. It is read once more when layer 6 is on main.

## Considered options

- **A part cap of 6 for the Crawler.** Rejected: it would take the tier 6 drill, engine and tank, be better than a Hauler at everything, and end it.
- **A rank written beside each chassis.** Rejected: a second statement of the list's order.

## Consequences

- The Crawler is the one shipped chassis held to less on a track (`ChassisLadderTest`). It is as wide as the Hauler before it and a row lower, so on the ladder it is bigger by what it bears and not by its box (`ShippedChassisTest`).
- One method says what the chassis takes of heat (`PodCrawler.heatShare`). Lava and gas read it through the radiator's share, and hot rock beside it (`HotRock.hullPerSlab`).
- The upgrade terminal's view carries the cap of each track. Its head line still says the chassis' own.
- The figures are the balance model's, on layer 6 as [#2717](https://github.com/pkeppeler/deepcharter/issues/2717) had it on 2026-12-28 (5d8910bd7), where scoria asks for a tier 4 drill. The one for a tier 5 drill is of the same day, with scoria at tier 5. Nobody has flown them. They are read again when the Crawler is built.
