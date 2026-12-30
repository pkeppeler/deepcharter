# The balance: prices, ore and how fast a player climbs

What the progression model ([ADR 0222](../adr/0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md)) says of the game's own values.

**Today's figures are in [`balance/snapshot.txt`](../../balance/snapshot.txt),** which CI holds to the game: prices, dives, when each thing is bought, and an `answer` line for each question. `tools/balance.sh` writes it anew; `grep '^answer pace' balance/snapshot.txt` reads how long each layer takes. The figures here are of 2026-12-24. All minutes are play after the first pod reaches layer 1.

## The six questions

[ADR 0230](../adr/0230-the-balance-is-judged-by-six-questions-and-three-of-them-can-fail-a-build.md) has the reasons. Pace, payoff and stakes are hard: a build fails outside their range in [`balance/limits.txt`](../../balance/limits.txt). #2267 mended every miss the game had, so the file lists none. The ranges are the user's ([#2316](https://github.com/pkeppeler/deepcharter/issues/2316)), for one steady player: every upgrade adds at least 5%, giving up a wreck costs 9 to 18 minutes of digging, as a debt and never a wait, and the tow and restore bill is 0.5 to 3 minutes. Pace has none below layer 2 yet. **(A)** marks what the session chose and the user did not.

1. **Pace: when is a player ready for the next layer?** (A) Ready means that an average dive over the whole layer brings home half of what the layer's best pod would with nothing to hurt it, lands with 30% of the tank and wrecks at most one time in twenty.
   - **So ready means earning, not safe.** The wreck test never decides it today, and the average hides the worst zones: in Shift Change and Prospectors Run over 9 dives in 10 turn back early, even with the best main parts.
   - One player is ready for layer 2 after about 60 minutes and 16 dives; the range is 45 to 75. Layer 3 comes after about 155 and layer 4 after about 270: 95 minutes in layer 2 and 115 in layer 3, where the user wants 60 to 120 ([#2393](https://github.com/pkeppeler/deepcharter/pull/2393)). `BalanceModelTest` holds that range for every layer below the first. Layer 6 comes after about 420, 65 after layer 5: its rock is hot, so it asks for the Hauler's hull 5 and radiator 5 ([ADR 0311](../adr/0311-lavas-burn-follows-the-layer-and-a-thin-hull-is-spared.md)). The model repeats to about a dive, but the play it assumes is a guess: read a pace as give or take a quarter.
   - (A) Suits are in that, each tier on the way to the first layer whose ratings ask for it: heat 1, pressure 1 and 2 and air 1 before layer 3, pressure 3 and air 2 before layer 4. The snapshot has the pace without suits beside it.
2. **Payoff: does each upgrade do something a player notices?** At least 5% more haul (dollars a minute), reach (how deep the pod gets and comes back on its tank) or survival (how many dives' harm the hull takes), at its best in any layer where a build buys it, or alone on that layer's own pod. The range is one player's; the snapshot gives a crew's figure beside it. **None misses.** The weakest is drill 3, with 6% more haul.
   - Haul is exact to about one point: a judgment a third off moves it by as much. So 4% and 5% read alike, and nobody should tune to a tenth.
3. **Stakes: what does a mistake cost?** Minutes of digging for one player to earn it back, in the layer's own pod. A crew of four needs a quarter of them. The price depends on the depth of the wreck alone, for every pod (`LossTuning`):

   | In the middle of | Layer 1 | Layer 2 | Layer 3 | Layer 4 | Layer 5 | Layer 6 |
   |---|---|---|---|---|---|---|
   | Giving up a wreck (9 to 18) | 11.3 min | 13.3 | 11.8 | 11.8 | 11.8 | 14.8 |
   | Towing one home and restoring it (0.5 to 3) | 1.1 | 1.3 | 1.2 | 1.2 | 1.2 | 1.5 |
   | Its main parts bought again, reported only | 35 | 27 | 26 | 21.5 | 25.5 | 31.5 |

   - The model asks it in the middle of each layer and of its top and bottom zones. Near a border below layer 1 the price of giving up leaves the range, because the price grows smoothly with depth and income jumps there. The steepest climb is across the border of layers 4 and 5: a wreck on layer 4's floor (1,087 m) costs $92,600 to give up, where the middle of the layer costs $48,200.
   - The first restore of a wreck that a crew finds is not in the table: it is the price of the next chassis, and for a Hauler the charges of the fight for its Lymphium with it ([ADR 0250](../adr/0250-a-lost-pod-is-priced-by-the-depth-it-was-lost-at.md)).
4. **Choice: are different builds about as quick?** A warning when one takes over 1.5 times as long. A pilot who buys only what takes them deeper wants a radiator from layer 5 on, for the hot rock under it. A pilot who guards the pod first is ready for layer 2 after about 150 minutes, because the parts that guard are priced for layer 2's income, where haul first and reach first take 48 and 50.
5. **Crew: does the last player wait long?** A warning, on the same measure. In a crew of four the first pod is ready for layer 2 after about 46 minutes and the last after 70. That is luck as much as balance: layer 1's prices moved by a few percent put the last one anywhere from 56 to 86 minutes, for no more than who buys what on which landing.
6. **Extras: what can a player do without?** Reported only. All five main parts hold back layer 2 when one is not for sale. Every upgrade takes about 460 minutes; the tools a pilot carries and the suit tiers that no built layer asks for take about 10 more.

## What the figures hang on

- **Weight and space take turns.** A pod's thrust falls with its load, so with half its engine's power in cargo it does not climb. A bay fills in layers 1 and 2 with the engine of its own tier; below that the ore is so heavy that the pod always leaves on weight, and a bay helps by the share it bears ([mechanics.md](mechanics.md#what-upgrades-do-and-cost-2267)).
- **A fuller pod stays down longer and is hurt more,** so in layers 3 and 4 most dives with only the main parts turn back for the hull. Radiators, sounders and shields then earn money too.
- **Each step down from the top of layer 1 pays better,** into layer 2's first zone too ([ADR 0251](../adr/0251-each-zone-of-layer-1-pays-better-than-the-one-above-it.md)): a minute earns about $225, $245, $255 and then $434 with the best main parts, after what the dangers cost. After 40 minutes Stone Benches pays $194 and the Deep Claim $203. The build fails when a step turns round, or gives a pod on its way down less than 3% more (the `answer deeper` lines).
  - For a stock Mole the top zone still pays best. Parts are what open the way down.
  - It is the typical pilot's order. For one who takes one ore in four the top still pays best: $239, $217, $228. For one in three all are about alike.
  - It is an average over 25 starts. A stretch with few caves pays less.
  - Layer 2 below its first zone pays a Mole that has only just got there $96 in Shift Change and $126 in Prospectors Run. A Prospector ready for layer 3 finds $325 and $444, against $283 in the Deep Claim.
- **Bricks come from spoil.** A rack starts a dive with what the last one left and what the hopper's spoil makes, 32 bricks at most (#2311). So a larger rack helps on a bad dive and cannot burn more, dive after dive, than a hopper makes. The model always fills the rack, and counts none in the pilot's pack.
- **A brick press is used when it is needed** (A, #2508, `Assumption.PRESS_AT`). The pilot stops for a batch once the bricks left would not pay for the next opening of lava. One who refills whenever a batch fits is ready for layer 5 about 10 minutes later, and no answer leaves its limit. With 24 bricks in the pack a press still adds survival beside a heat shield, 29% in layer 2, 17% in layer 3, 66% in layer 4 and 116% in layer 5. Beside a liner alone it adds 3% in layer 5 and nothing above. That is against a pod as heavy, but the press makes a pod only 0.6 heavier at most.
- **Weight alone looks like safety.** A heavier pod turns home sooner and meets less harm a dive. `BalanceModelTest` therefore holds the larger rack to its 5% against a pod as heavy.
- **Prices move the pace almost in proportion.** `BalanceModelTest` logs what dearer layer 1 parts would do.

## How close it is to real play

One playtest was timed (2026-12-22). The model runs it without the tow job, at that day's prices for parts and layer 1's ores. The ore itself is where it lies today, and it has moved since (#2418).

- **The first sale** came 2:21 after reaching layer 1, and comes after 2:18 in the model. That proves nothing: the seconds a pilot spends on each ore were chosen to land near it.
- **Money for "all the upgrades",** $3,350, was there at about 14:30. By then one player in the model has earned about $2,760, and a crew of four about $3,830 for its first pod. This was not fitted. The playtest did not say how many shared the account, so the price has to lie between the two.

One session is thin. The marks of the next playtest should go into the same test.

## What it assumes

Each judgment is a line of `Assumption` with its reason, and the `assumption` lines of the snapshot mark as "worth measuring" those that the climb hangs on, for the next playtest, with `tools/playlog.py`. A judgment without the mark may still matter, because which landing a purchase falls on hides it.

**Danger** is gas, lava and falls, counted on real terrain from 25 starts (`balance/cave-ore.txt`), and in layer 4 the limpets a drill draws ([mechanics.md](mechanics.md#limpets-and-the-operators-arm-921-a)), each waited out or sprinted off, in layer 6 the hull that each slab of its hot rock takes and lava that burns 14 times as fast ([ADR 0311](../adr/0311-lavas-burn-follows-the-layer-and-a-thin-hull-is-spared.md)), and in layer 5 the Listeners that crystal wakes ([mechanics.md](mechanics.md#listeners-the-burst-and-the-echoes-928-a)), each waited out in silence. A damped head lowers what a lone pilot earns there, for its crystal is slower and silence costs them little: it is bought for safety. What a hit takes is the game's own sum for that pod with its parts. A pilot turns back with 40% of the hull left, and a wreck is towed home and restored, in time and money.

**The pilot** (A) buys the cheapest thing their pod can use, once what it needs is there (a spoil hopper comes with the first liner or shield, and a larger slag rack and a brick press after them), works a layer from the top down, and goes deeper once ready. Below layer 1, a pod that has the next layer's chassis but is short of haul, tank or safety there gets the cheapest part that mends it first, and the pilot saves for that. Of two things at one price the next chassis comes before a part. They build the outposts on the floors of layers 1 and 3, find the Prospector and the Badger with their catalysts, and fly the tow job after their second dive. A crew flies a pod each and fits out one first, but a pod that is ready for the next layer gets no more while a crewmate is short of something for it.

**Luck** moves a charter by about one dive either way (`CaveOreSurveyTest` rolls 200 of them).

## What it leaves out

- **Skill, getting lost, building, crafting, talking and dying.** All make real play slower. Read a figure as "about this, for someone who only digs".
- **Other danger:** the breach crust, creatures but the limpets and the Listeners, spores, a leaking cab, long contact with lava, lava that flows in later, and that liner 2 also lines in a fall.
- **What it states and does not measure:** sight (the scanner map's three parts too), time on foot, tools, slag brick (the hopper), the breach crust (the brace), quiet (the damped drill head), a crew's safety (the sonar burst; both the user's decision of 2026-12-27, #928) and lava past the next slab (coolant 3). `balance/limits.txt` lists each, and `BalanceModelTest` fails when the list and the model differ: one more takes the user's decision.
- **What is used up by choice** (nanobots, explosives, teleporters), a repaint, pads and the First Colony vault. `Rules.java` gives each its place, and `balance/limits.txt` says how much may be left out ([ADR 0229](../adr/0229-every-price-is-a-registered-entry-and-the-balance-model-has-to-place-it.md)).
- **The ore of the opening's road,** which pays the first repair and scanner: the model's pilots start with nothing.
- **The fifth cargo bay in layer 4.** Bought there before the fifth engine it adds 0.1% of haul and costs 22% of survival, for $45,000. The only word against it is the terminal's own line, "HAULS MORE IF THE ENGINE LIFTS IT". The model's pilots go by that line (`bay_waits_from`, a judgment), wait for the engine, and so buy the bay in layer 6. A player can still buy it early, and nothing here says that it pays in layer 4 with the engine in. In layer 5 the snapshot's +8.0% of haul is that of a Hauler with its protection fitted; one with its main parts alone gets +4.6%, because its dives end on the hull and not on a full hold.
- **The day a crew is ready for layer 5** stands near two edges, 30% of the tank left and half the haul, so a small change can move it by about 20 minutes.
- **What is not built:** layers 7 and 8, and the Crawler and the Behemoth.
