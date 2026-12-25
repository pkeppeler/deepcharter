# The balance: prices, ore and how fast a player climbs

What the progression model ([ADR 0222](../adr/0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md)) says of the game's own values. It takes the drill's speed as given.

**Today's figures are in [`balance/snapshot.txt`](../../balance/snapshot.txt),** which CI holds to the game: prices, dives, when each thing is bought, and an `answer` line for each question. The figures here are of 2026-12-24. All minutes are play after the first pod reaches layer 1.

## The six questions

[ADR 0230](../adr/0230-the-balance-is-judged-by-six-questions-and-three-of-them-can-fail-a-build.md) has the reasons. Pace, payoff and stakes are hard: a build fails outside their range in [`balance/limits.txt`](../../balance/limits.txt), but for the known misses listed there, which #2267 mends. The ranges are the user's ([#2316](https://github.com/pkeppeler/deepcharter/issues/2316)), for one steady player: every upgrade adds at least 5%, giving up a wreck costs 9 to 18 minutes of digging at every depth, as a debt and never a wait, and the tow and restore bill is 0.5 to 3 minutes. Pace has none below layer 2 yet. **(A)** marks what the session chose and the user did not.

1. **Pace: when is a player ready for the next layer?** (A) Ready means that an average dive over the whole layer brings home half of what the layer's best pod would with nothing to hurt it, lands with 30% of the tank and wrecks at most one time in twenty.
   - **So ready means earning, not safe.** The wreck test never decides it today, and the average hides the worst zones: in Shift Change and Prospectors Run about 9 dives in 10 turn back early, even with the best main parts.
   - **Too soon.** One player is ready for layer 2 after 26 minutes; the range is 45 to 75. Layer 3 comes after 110 and layer 4 after 200. The model repeats to about a dive, but the play it assumes is a guess: read a pace as give or take a quarter.
   - (A) Suits are in that, each tier on the way to the first layer whose ratings ask for it: heat 1, pressure 1 and 2 and air 1 before layer 3, pressure 3 and air 2 before layer 4. The snapshot has the pace without suits beside it: layer 3 after 100 minutes and layer 4 after 175.
2. **Payoff: does each upgrade do something a player notices?** At least 5% more haul (dollars a minute), reach (how deep the pod gets and comes back on its tank) or survival (how many dives' harm the hull takes), at its best in any layer where a build buys it, or alone on that layer's own pod. The range is one player's; the snapshot gives a crew's figure beside it. **Nine miss:**
   - Cargo bays 2, 3 and 4 and heat shield 3 do nothing.
   - Engines 1, 2 and 4 and drills 3 and 4 work, but too weakly to feel: 3 to 5% more haul.
   - Haul is exact to about one point: a judgment a third off moves it by as much. So 4% and 5% read alike, and nobody should tune to a tenth.
3. **Stakes: what does a mistake cost?** Minutes of digging for one player to earn it back, in the layer's own pod. A crew of four needs a quarter of them. **Right in layer 1, wrong below it:**
   - Giving up a Mole (9 to 18) costs 11.5 minutes in layer 1 and 8.4 in layer 2, too cheap: the user wants it to rise with the depth of the wreck. With its main parts bought again it is 30 and 22, which is only reported.
   - Towing a wreck home (0.5 to 3), the tow and restore bill without the time it takes, costs 10.2 minutes in layer 3 and 5.4 in layer 4, too dear.
   - A Prospector or a Badger does not come back on debt, so a crew with no money has to earn the restore first.
4. **Choice: are different builds about as quick?** A warning when one takes over 1.5 times as long. A pilot who guards the pod first is ready for layer 2 after 56 minutes, because a rack of brick and spoil is heavy for a stock engine, where haul first and reach first take 22.
5. **Crew: does the last player wait long?** A warning, on the same measure. In a crew of four the first pod is ready for layer 2 after 18 minutes and the last after 24, for layer 3 after 105 and 145. A part more or less in the shop can move the last by several dives, for no more than who buys what on which landing.
6. **Extras: what can a player do without?** Reported only. Of the parts, only the hull holds back layer 2 when it is not for sale. The drill and the fuel tank hold back layer 3, and those and the engine layer 4. Every upgrade takes 260 minutes. The tools a pilot carries and the suit tiers that no built layer asks for, bought last, take 20 more.

## Why the misses are there

- **Weight ends almost every dive, not space.** A pod's thrust is 0.16 at most and falls with its load, and gravity takes 0.08, so with half its engine's power in cargo it does not climb. For a stock engine that is about 10 light ores, and the first bay already has 15 slots. A bigger bay adds nothing, and an engine only a little.
- **The top zone's caves fill the hold at once, with plain ore.** Gold on the walls is not the cause: it is under 2% of the ore there, and a typical pilot finishes a Mole about as soon without it. So rarer gold, option 1 of #2267, would not slow the start.
- **Going down inside layer 1 pays less, not more.** With the same pod a minute earns about $205 in the top zone and $115 in Deep Claim, where gas and lava start.
- **Tier 2's brick rack already outlasts the lava of a dive in layer 3,** so heat shield 3 is never needed. Even the worst dive in ten opens lava twice, and that burns 7 to 9 of its 24 bricks.
- **Prices move the pace almost in proportion.** `BalanceModelTest` logs what dearer layer 1 parts would do.

## How close it is to real play

One playtest was timed (2026-12-22). The model runs it without the tow job, at that day's prices for parts and layer 1's ores.

- **The first sale** came 2:21 after reaching layer 1, and comes after 2:18 in the model. That proves nothing: the seconds a pilot spends on each ore were chosen to land near it.
- **Money for "all the upgrades",** $3,350, was there at about 14:30. By then one player in the model has earned $2,824, and a crew of four $3,699 for its first pod. This was not fitted. The playtest did not say how many shared the account, so the price has to lie between the two.

One session is thin. The marks of the next playtest should go into the same test.

## What it assumes

Each judgment is a line of `Assumption` with its reason, and the `assumption` lines of the snapshot mark as "worth measuring" those that the climb hangs on, for the next playtest, with `tools/playlog.py`. A judgment without the mark may still matter, because which landing a purchase falls on hides it.

**Danger** is gas, lava and falls, counted on real terrain (`balance/cave-ore.txt`). What a hit takes is the game's own sum for that pod with its parts. A pilot turns back with 40% of the hull left, and a wreck is towed home and restored, in time and money.

**The pilot** (A) buys the cheapest thing their pod can use, once what it needs is there (a spoil hopper comes with the first liner or shield), works a layer from the top down, and goes deeper once ready. Of two things at one price the next chassis comes before a part. They build the outposts on the floors of layers 1 and 3, find the Prospector and the Badger with their catalysts, and fly the tow job after their second dive. A crew flies a pod each and fits out one first.

**Luck** moves a charter by about one dive either way (`CaveOreSurveyTest` rolls 200 of them).

## What it leaves out

- **Skill, getting lost, building, crafting, talking and dying.** All make real play slower. Read a figure as "about this, for someone who only digs".
- **Other danger:** the breach crust, creatures, spores, a leaking cab, long contact with lava, lava that flows in later, and that liner 2 also lines in a fall.
- **What it states and does not measure:** sight (the scanner map's three parts too), time on foot, tools, slag brick (the hopper), the breach crust (the brace) and lava past the next slab (coolant 3).
- **What is used up by choice** (nanobots, explosives, teleporters), a repaint, pads and the First Colony vault. `Rules.java` gives each its place, and `balance/limits.txt` says how much may be left out ([ADR 0229](../adr/0229-every-price-is-a-registered-entry-and-the-balance-model-has-to-place-it.md)).
- **The ore of the opening's road,** which pays the first repair and scanner: the model's pilots start with nothing.
- **What is not built:** layers 5 to 8 and the bigger chassis.
