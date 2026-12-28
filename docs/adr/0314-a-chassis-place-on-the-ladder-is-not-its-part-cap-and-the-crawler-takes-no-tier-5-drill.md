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
- **The Crawler is held to a tier 4 drill.** By the balance model, with every part, a Crawler with a tier 5 drill would earn 8% less than a Hauler in layer 6. Few would feel that, and the Hauler would have no work left. With tier 4 it is 18% less in layer 6 and 63% less in layer 5. So the Hauler opens the way, and the Crawler works where the lava is.
- **The rock of layers 6 and 7 never asks a Crawler for a drill it cannot take.** It is found in layer 6, and layer 7 is built for it. Rock there that cuts slowly under a tier 5 drill, as hornfels does, would leave it slow where it is meant to work. Whoever builds either layer keeps the rock to a tier 4 drill, or gives the Crawler tier 5 and says what the Hauler is then for.

## Considered options

- **A part cap of 6 for the Crawler.** Rejected: it would take the tier 6 drill, engine and tank, be better than a Hauler at everything, and end it.
- **A rank written beside each chassis.** Rejected: a second statement of the list's order.

## Consequences

- Nothing changes in play until the Crawler is in: no shipped chassis is held to less on any track (`ChassisLadderTest`).
- The upgrade terminal's view carries the cap of each track. Its head line still says the chassis' own.
- The figures were measured on layer 6 as it stood on 2026-12-28, before its lava was tuned. They are read again when the Crawler is built.
