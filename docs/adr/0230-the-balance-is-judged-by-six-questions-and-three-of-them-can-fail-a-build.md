---
status: accepted
---

# The balance is judged by six questions, and three of them can fail a build

Issue [#2316](https://github.com/pkeppeler/deepcharter/issues/2316), part of [#2193](https://github.com/pkeppeler/deepcharter/issues/2193). Builds on [ADR 0222](0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md), whose model had no targets.

## Context

The model measured one thing: how long until everything is bought. The user (2026-12-23) does not mind a long way to 100%. What counts is when a player is ready for the next layer, whether an upgrade is worth having and what a mistake costs. The model also had no danger in it, so every part that guards a pod looked worthless.

## Decision

- **Six questions.** Pace, payoff and stakes are held by `BalanceModelTest` to the ranges in `balance/limits.txt`, which only the user moves. Choice and crew warn in `balance/snapshot.txt`, and extras is only reported there. A warning never fails.
- **Danger is counted on real terrain,** by the same survey that counts ore: gas set off, lava opened and falls into caves, for each zone, apart for rows bored down and slabs bored for ore on walls.
- **What a hit costs is the game's own sum,** asked of a real pod with its parts on. A part that softens a blow counts the day it does.
- **A dive carries the chance of each hull state.** At every step some share of dives turns back hurt and some share is a wreck, which is towed home. It is a sum and never a roll, so the same code gives the same answer.
- **Ready** is three numbers in `Assumption`: haul, tank left and chance of a wreck, on the average dive over the whole layer. The first zone alone will not do: it is mostly open cave, and lets a stock Mole through after one dive.
- **A pilot goes a layer deeper when ready,** and no longer when five parts are at their best.
- **A pilot who is short of something saves for what mends it** (amended 2026-12-25, [#2488](https://github.com/pkeppeler/deepcharter/issues/2488)). Once the pod is the next layer's chassis and is short of haul, tank or safety there, they buy the cheapest part that brings a short figure to what is asked, or a good step closer (`Assumption.MENDS_BY`). When nothing is short or no part helps, they buy the cheapest thing, as before. Before this a pod a hair short of haul got lights and maps first, and a little more weight cost layer 3 over an hour. That holds from layer 2 on, when a pilot has been through a breach and knows what a deeper layer asks. In layer 1 they do not, and buy what is cheap: that is `Assumption.MENDS_FROM_LAYER`, and the snapshot prints what a pilot who knew would give.
- **Payoff is the most an upgrade does** to haul, reach or survive: as bought in any of four builds, taken off the layer's finished pod, or alone on the layer's own pod. One that only looks poor beside a cheaper part is a warning under choice.
- **Stakes is a list of losses.** Each is priced in minutes of digging in its layer, and names its range or is only reported.
- **What the model cannot measure is stated:** sight, time on foot, tools, slag brick, the breach crust and lava past the next slab. The report says so on each line.
- **Core is measured:** a track is core for a layer when a player who cannot buy it is ready later.
- **What today's game misses is a `miss` line in `balance/limits.txt`, with how far.** A new miss fails, so does one that grows past its figure, and so does a line that is mended. Nobody adds a line, widens a range or changes an `Assumption` to pass: change the price, the effect or the place, or ask the user.
- **An upgrade that does nothing is a miss** whatever the range says.
- **A tool that is kept is an extra.** The model buys it once every upgrade is bought, so it delays no layer.
- **A thing is bought once what it needs is there.** A spoil hopper comes with the first liner or heat shield, for its brick is of no use before. A suit tier is bought on the way to the first layer whose ratings ask for it, and one that no built layer asks for is an extra. A test fails on a purchase that only makes the next dives worse.
- **A mended or smaller miss needs no user decision.** The merge gate wants a link for any other change of `balance/limits.txt`.

## Considered options

- **Rolling dice for wrecks, many dives over.** Rejected: the answer would move with the seed, and a rare wreck needs many rolls.
- **"Survive" as the share of dives not cut short.** Tried and dropped: it is 1 as soon as one part makes a pod safe, so the next one reads as nothing. It is now how many dives' harm the hull takes, a capacity like reach.
- **Danger from the bore bot of `LavaBoreTest`.** It plays real ticks and takes minutes for one layer and one pod. Its measurements give the pilot's three numbers for lava and gas instead.

## Consequences

- The user decided the ranges: layer 2 (2026-12-23), payoff and stakes (2026-12-24, #2316). Giving a wreck up is a debt and never a wait. Pace has no range below layer 2 yet.
- Tests that hold a price to `Dives` now read an income with danger in it.
- Terrain that changes where gas or lava lies fails the survey, as ore does.
