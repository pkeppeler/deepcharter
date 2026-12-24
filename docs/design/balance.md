# The balance: prices, ore and how fast a player climbs

The audit of issue #2294, begun on main at 7a1dbbe3d with the six questions of issue #2316 added on 2026-12-24. It changes no price, no ore, no fuel value and no drill value. The drill's speed is taken as given.

The figures come from the progression model ([ADR 0222](../adr/0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md)). Today's are always in [`balance/snapshot.txt`](../../balance/snapshot.txt), which CI holds to the game. The tables here are of that day.

**All minutes are play after the first pod reaches layer 1.** The opening before that took about 20 minutes in the playtest.

## What it says

**Being corrected (2026-12-24):** the figures on this page are from before the first review of #2346. `balance/snapshot.txt` is right.

Six questions ([ADR 0230](../adr/0230-the-balance-is-judged-by-six-questions-and-three-of-them-can-fail-a-build.md)), asked of today's game. The first three fail a build outside their range; what today's game misses is listed in `BalanceModelTest` for #2267.

1. **Pace: too quick in layer 1.** One player who digs steadily is ready for layer 2 after 24 minutes and 6 dives; the target is 45 to 75. They are ready for layer 3 after 2 hours 5 and for layer 4 after 3 hours 20.
2. **Payoff: 12 upgrades do nothing a player notices.** They are cargo bays 2 to 4, engines 1, 3 and 4, drills 3 and 4, the brace, liner 2, coolant 3 and heat shield 3.
3. **Stakes: right in layer 1, wrong below it.** Giving up a Mole costs 11 minutes of digging in layer 1 and 8 in layer 2. Towing a bigger pod home costs more minutes than that (9 in layer 3, 6 in layer 4), and a crew with no money cannot get one back at all.
4. **Choice: guarding the pod first is another game.** It is ready for layer 2 soonest (13 minutes against 20 and 22) and for layer 3 far later (70 against 28 and 30), because the guards are dear and a pilot can do without most of them.
5. **Crew: the last waits longest at the start.** In a crew of four the first pod is ready for layer 2 after 18 minutes and the last after 30.
6. **Extras: everything takes about 4 hours 20,** for one player and for four. Only the hull and the cargo bay hold back layer 2 when they are not for sale, and only the drill and the cargo bay hold back layers 3 and 4.

## The six answers

Minutes are play after the first pod reaches layer 1. A pod is **ready** for a layer when an average dive there brings home at least half of what the layer's best pod would with nothing to hurt it, lands with 30% of the tank and wrecks at most one time in twenty.

**Pace** (hard: 45 to 75 for layer 2)

| Ready for | One player | A crew of four, first to last |
|---|---|---|
| layer 2 | 24 | 18 to 30 |
| layer 3 | 125 | 120 to 140 |
| layer 4 | 200 | 180 to 230 |

**Payoff** (hard: at least 5% on one of the three). What each upgrade does in the layer where a build that buys it gets the most from it, or alone on that layer's own pod. Haul is dollars a minute, reach how deep the pod gets and comes back on its tank, survive how many dives' harm the hull takes. In bold: too little.

| Upgrade | Layer | Haul | Reach | Survive |
|---|---|---|---|---|
| cargo bay 1 | 1 | +22% | 0 | -17% |
| drill 1 | 2 | +19% | 0 | -12% |
| fuel tank 1 | 1 | +2% | +30% | -3% |
| hull 1 | 1 | +6% | 0 | +109% |
| **engine 1** | 2 | 0 | 0 | 0 |
| **brace 1** | 1 | 0 | 0 | 0 |
| **cargo bay 2** | 1 | 0 | 0 | 0 |
| drill 2 | 2 | +11% | 0 | 0 |
| fuel tank 2 | 1 | 0 | +31% | 0 |
| hull 2 | 1 | +3% | 0 | +122% |
| sounder 1 | 1 | +3% | 0 | +189% |
| coolant 1 | 1 | +4% | 0 | +230% |
| coolant 2 | 1 | 0 | 0 | +112% |
| engine 2 | 2 | +9% | 0 | -6% |
| radiator 1 | 2 | +4% | 0 | +16% |
| liner 1 | 2 | +19% | 0 | +85% |
| heat shield 1 | 2 | +18% | 0 | +42% |
| **liner 2** | 2 | -1% | 0 | +2% |
| sounder 2 | 2 | 0 | 0 | +84% |
| heat shield 2 | 2 | +1% | 0 | +18% |
| radiator 2 | 2 | +7% | 0 | +28% |
| **cargo bay 3** | 3 | 0 | 0 | 0 |
| **drill 3** | 3 | +2% | 0 | 0 |
| fuel tank 3 | 3 | 0 | +29% | 0 |
| hull 3 | 3 | +16% | 0 | +73% |
| **engine 3** | 3 | +3% | 0 | -4% |
| **coolant 3** | 3 | 0 | 0 | 0 |
| **heat shield 3** | 3 | 0 | 0 | 0 |
| radiator 3 | 3 | +1% | 0 | +27% |
| **cargo bay 4** | 4 | 0 | 0 | 0 |
| **drill 4** | 4 | +3% | 0 | 0 |
| fuel tank 4 | 4 | 0 | +36% | 0 |
| hull 4 | 4 | +17% | 0 | +63% |
| **engine 4** | 4 | 0 | 0 | 0 |
| radiator 4 | 4 | +1% | 0 | +52% |

What the model does not measure, and only states:

- sight: scanner 1, lights 1, lights 2, console 1, locator 1, console 2, scanner 2, return gauge 1, locator 2, return gauge 2, scanner 3, console 3, lights 3, listener 1, lights 4, scanner 4
- slag brick: spoil hopper 1
- time on foot: suit heat 1, suit pressure 1, suit air 1, suit heat 2, suit pressure 2, suit air 2, suit heat 3, suit pressure 3, suit air 3
- the next layer: prospector restore, badger restore

**Stakes** (hard: 0.5 to 3 towed home, 9 to 18 given up, and a way back for every pod). Minutes of digging one player needs to earn it back, in the layer's own pod. A crew of four on one account needs a quarter of it. A wreck's parts are not counted: buying a Mole's five main parts again after giving it up is $3,250, about 17 minutes of layer 1.

| Layer | A wreck towed home | Given up | A dry tank | A lost hold | A gas pocket | Lava |
|---|---|---|---|---|---|---|
| 1 | 1.1 | 10.9 | 0.5 | 3.2 | 0.2 | 0.1 |
| 2 | 0.8 | 8.0 | 0.4 | 2.5 | 0.3 | 0.1 |
| 3 | 8.9 | it cannot be | 0.2 | 3.4 | 0.2 | 0.0 |
| 4 | 5.5 | it cannot be | 0.0 | 2.0 | 0.1 | 0.0 |

**Choice** (a warning): the minute each build is ready. A build buys its own kind of part first, then what takes it deeper.

| Ready for | Haul first | Reach first | Survive first | A crew of four, haul, reach, survive |
|---|---|---|---|---|
| layer 2 | 20 | 22 | 13 | 18, 20, 8 |
| layer 3 | 28 | 30 | 70 | 36, 40, 75 |
| layer 4 | 58 | 60 | 120 | 100, 105, 120 |

**Crew** and **extras** are in the lists above and in the snapshot, with the upgrades that a cheaper part outdoes.

## Danger

Counted by the same pilots who count ore (`CaveOreSurveyTest`, `balance/cave-ore.txt`). The top two zones have none but falls.

| Zone | Gas, for 100 rows bored | Gas, for 100 ores off walls | Lava, for 100 rows | Lava, for 100 ores | Falls counted | Blocks of a fall |
|---|---|---|---|---|---|---|
| Topsoil Claims | 0 | 0 | 0 | 0 | 86 | 29 |
| Stone Benches | 0 | 0 | 0 | 0 | 20 | 18 |
| Deep Claim | 4 | 2 | 13 | 8 | 9 | 13 |
| Upper Levels | 4 | 5 | 10 | 8 | 99 | 19 |
| Shift Change | 8 | 8 | 23 | 14 | 21 | 13 |
| Prospectors Run | 15 | 17 | 44 | 33 | 5 | 6 |
| Garden | 6 | 25 | 7 | 1 | 87 | 84 |
| Spore Fields | 12 | 46 | 8 | 3 | 69 | 97 |
| Quiet | 10 | 35 | 15 | 3 | 73 | 58 |
| Seep | 23 | 57 | 22 | 4 | 0 |  |
| Drowned Road | 23 | 56 | 22 | 7 | 0 |  |
| Black Water | 15 | 61 | 10 | 5 | 0 |  |
| Basin | 20 | 72 | 14 | 5 | 0 |  |

- **A gas pocket** takes 0.164 hull a metre of depth, less by the radiator and by a sounder that bleeds it: about 40 to 50 of a stock Mole's 100 at the bottom of layer 1. A sounder also lets the pilot step round three pockets in four.
- **Lava** takes 10 hull a second, less by the radiator. A liner holds it off while its bricks last, coolant puts it out, a shield burns bricks in place of hull. A bare pod sits in it for 2.6 seconds each time.
- **A fall** counts when nobody brakes, one in twenty. Falls in layer 4 end in water and take nothing.
- **A pilot goes home** with 40% of the hull left. A wreck is towed home with its hold and restored; the time and the money are in the dive.
- Not in it: the breach crust, creatures, spores, a leaking cab, lining by hand, and lava that flows in later from beyond the bore. Shafts already dug are taken as safe.

## The five things most out of line

1. **Weight ends almost every dive, so most of the hauling parts do nothing.** This is physics and not a rule of the model. A pod's thrust is 0.16 at most and falls with its load, and gravity takes 0.08, so with half its engine's power in cargo it does not climb at all. For a stock engine that is about 10 light ores. (The model's pilot keeps half of their best climb, which costs them less than one ore more.) The first cargo bay already has 15 slots. Bays 2 to 5 ($450 to $23,750) haul no more ore. The four engines a built pod takes cost $6,463 together and lift about 2 or 3 light ores more. No dive in today's climb burns more than 9 litres, so tanks 3 and 4 (22 and 30 litres) are never needed for a haul: they pass above for reach alone.
2. **The top zone's caves fill the hold at once, with plain ore.** More than half of the top zone is open cave, and a pilot passes an ore about every two blocks they fly. **Gold on the walls is not the cause.** It is under 2% of the ore there. Of 86 caves flown, 19 showed any gold in their first 16 ores, and none a seam of it. A pilot who takes the better half of what they see has a Mole's best parts no later with no gold on walls at all (26 minutes against 33: which landing a purchase falls on moves it more than the gold does). One who takes only the best ore in ten gains 6 minutes from it, and one in fifteen 12, but layer 1 is fast for all of them without it. So rarer gold, option 1 of #2267, would not slow the start by much for anyone.
3. **Going down inside layer 1 pays less, not more.** With the same pod a minute in the top zone earns about $220, in Stone Benches about $160 and in Deep Claim, where gas and lava start, about $130. The deeper zones have few caves.
4. **The layers pay in jumps.** A minute earns about $190 in layer 1, $370 in layer 2, $620 in layer 3 and $2,200 in layer 4. Layer 2 holds a player who buys everything for an hour and 40 minutes. A stock Mole earns only about $100 there, so going down with nothing bought no longer pays. In layer 4, about five dives pay for a $23,750 part.
5. **Running costs hardly count where nothing hurts.** A tank of fuel costs $10 and a haul sells for $450 to $750. In the top zone fuel, repairs and all come to about 2% of the haul. In Deep Claim repairs and charges take almost a third. Fuel limits a dive by its litres, never by its price.

Also: 11 parts ($23,750 to $118,750) are in the price list and no built pod takes them.

## How close it is to real play

One playtest was timed (2026-12-22, `/deepcharter rampup`). The model is run without the tow job, which was not in the game that day.

| Mark | Played | Model |
|---|---|---|
| From reaching layer 1 to the first sale | 2:21 | 2:05 |
| From reaching layer 1 to money for "all the upgrades" | about 14:30 | 12:30 for a crew of four's first pod, 19:10 for one player |

- **The first row proves nothing:** the 8 seconds a pilot spends on each ore were chosen to land near it. The second row was not fitted.
- **The second row is a loose test.** "All the upgrades" is read as the five main tracks (drill, hull, engine, tank, bay) at tier 2, the best a Mole takes. The playtest did not say, nor how many shared the account, and the two readings lie to either side of what was played.
- The test allows 25% on the first. For the second, what was played has to lie between the two: the model may be about 16% slower than it is or 24% faster before it fails. The parts and layer 1's ores are at that day's prices, so a new price for those cannot fail it. Fuel, repairs, charges, finds and message bonuses are today's. One timed session is thin: the marks of the next playtest should go into the same test.

## What it assumes

Each of these is a judgment. The last column is how far the climb moves when the number is a third lower or higher, to the nearest 5%, at the end of the Mole, the Prospector, the Badger and layer 4's parts. One at 15% or more is worth measuring in play: `tools/playlog.py` reads what a session logged.

| Assumption | Value | A third off moves the climb |
|---|---|---|
| Seconds in lava each time a bore opens some (the bore bot that climbs out) | 2.6 | about 20% |
| Share of the hull left at which a pilot goes home | 0.4 | about 20% |
| Ready: share of the layer's best undisturbed haul | 0.5 | about 20% |
| Ores in sight for each one taken, the dearest first | 2 | about 15% |
| Seconds to notice an ore on a wall, reach it and line up | 8 | about 10% |
| Seconds in town between two dives | 60 | about 10% |
| Seconds a tow takes: the tow job's, and each wreck's | 300 | about 5% |
| Blasting charges used on a dive, below the top zone | 1 | about 5% |
| Share of the ore in a bore's path that is kept | 0.7 | next to nothing |
| Share of the tank kept as spare | 0.2 | next to nothing |
| Share of its best climb that a pod keeps under a full load | 0.5 | next to nothing |
| Hull points lost to small bumps on a dive | 5 | next to nothing |
| Share of the pockets a sounder marks that the pilot steps round (the bore bot) | 0.75 | next to nothing |
| Share of the drops into a cave that a pilot does not brake | 0.05 | next to nothing |
| Ready: share of the tank left on landing | 0.3 | next to nothing |
| Ready: chance of a wreck on a dive | 0.05 | next to nothing |

**How picky a pilot is** cannot be told from outside, so here is the whole range. Being picky pays, up to a point: past one in ten the tank ends the dive.

| Takes one ore in | 1 | 2 | 3 | 4 | 6 | 8 | 10 | 15 |
|---|---|---|---|---|---|---|---|---|
| A Mole's best parts, minutes | 48 | 33 | 24 | 24 | 24 | 22 | 21 | 24 |
| The same with no gold on walls | 44 | 26 | 28 | 27 | 25 | 25 | 27 | 36 |

A few minutes up or down there is only which landing a purchase falls on.

**Luck.** The model takes the average of what a cave holds. Rolled ore by ore for 200 charters who stay in layer 1, a Mole has its best parts in 24 to 28 minutes for eight in ten of them (27 in the middle), and in 20 to 24 for a pilot who takes one ore in eight. So luck moves a charter by about one dive either way. The best haul of all of them sold for $1,190 at today's prices. The survey's seams of gold are rare and big, so one lucky player can still do better than any figure here.

**In the survey,** where a pilot flies through real caves: they reach ore 4 blocks off, and leave a cave after 24 blocks with none. A third off either number moves the curve by 5% at most. A cave is flown until 400 ores are off its walls. It was 60 at first, and then zones ran dry in the model that do not in the ground: that made today's layer 1 look slower than it is.

It also assumes that a player:

- buys the cheapest thing their pod can use, as soon as they can pay;
- works a layer from the top down, and goes a layer deeper once their pod is ready for it, or once nothing is left to buy that could make it so;
- builds the outpost on layer 1's floor for layers 2 and 3, and one on layer 3's floor for layer 4, and flies home to shop;
- finds the Prospector and the Badger with their catalysts, which lie at the wrecks;
- flies the tow job's wreck home after their second dive;
- in a crew, flies a pod each, and fits out one pod first.

**What it cannot know:** skill, getting lost, building, crafting, talking, dying, and time spent looking around. Of danger it has gas, lava and falls and no more. All of these make real play slower. Read a figure as "about this, for someone who only digs", and the brackets as a pilot a third quicker or slower.

**Left out, with the reason.** The rule of each is in `test/support/balance/Rules.java`, and `balance/limits.txt` says how much may be left out ([ADR 0229](../adr/0229-every-price-is-a-registered-entry-and-the-balance-model-has-to-place-it.md)):

- The First Colony vault's $2,250: it needs six different relics, and few crews finish the set before they leave layer 2.
- Items bought by choice (nanobots, explosives, teleporters, drills for the hand), a repaint and a tug. Their prices are in the snapshot.
- The flight back through a cave to the shaft. A pilot who went far into one has it to do.
- The weight of the spoil hopper's load. Full, with its brick rack, it weighs 12.8, about a quarter of what a stock pod can lift, so a pilot who uses it hauls about a quarter less ore.
- What the opening gives: the ore of the road's vein, which pays the first repair and the first scanner before layer 1 is reached (#2193). The model's pilots start with nothing and buy the scanner after their first dive.
- The pads of layer 3 on. A plate and its trips are bought by choice, to save a flight.
- Giving up a wreck, and debt: every wreck here is towed home.
- What is planned and not built: layers 5 to 8 and their ores, the Hauler, the Crawler, the Behemoth, the scanner map's add-ons (#2264).

## Today's curve

Prices are after the trade-in of the part below (a quarter of its price). "Worth" is the price in minutes of digging in the layer where it is bought. Brackets: a pilot a third quicker, and a third slower.

| Part | Price | Worth, in minutes of its layer | Solo, everything | Solo, straight down | Crew of four, first pod | Crew of four, all pods |
|---|---|---|---|---|---|---|
| cargo bay 1 | $200 | 1.0 | 3 (2 to 3) | 3 | 3 | 5 |
| cargo bay 2 | $450 | 2.3 | 18 (15 to 20) | 14 | 18 | 20 |
| cargo bay 3 | $1,125 | 1.8 | 130 (105 to 155) | 34 | 120 | 150 |
| cargo bay 4 | $4,688 | 2.1 | 210 (170 to 250) | 65 | 190 | 230 |
| cargo bay 5 | $23,750 | | no built pod takes it | | | |
| drill 1 | $200 | 1.0 | 6 (4 to 7) | 3 | 6 | 6 |
| drill 2 | $450 | 2.3 | 20 (18 to 24) | 14 | 18 | 22 |
| drill 3 | $1,125 | 1.8 | 130 (105 to 155) | 34 | 120 | 155 |
| drill 4 | $4,688 | 2.1 | 220 (175 to 250) | 70 | 200 | 230 |
| drill 5 | $23,750 | | no built pod takes it | | | |
| drill 6 | $118,750 | | no built pod takes it | | | |
| fuel tank 1 | $200 | 1.0 | 6 (4 to 7) | 6 | 6 | 8 |
| fuel tank 2 | $450 | 2.3 | 20 (18 to 24) | 18 | 18 | 26 |
| fuel tank 3 | $1,125 | 1.8 | 135 (105 to 165) | 38 | 125 | 155 |
| fuel tank 4 | $4,688 | 2.1 | 220 (180 to 260) | 80 | 200 | 230 |
| fuel tank 5 | $23,750 | | no built pod takes it | | | |
| fuel tank 6 | $118,750 | | no built pod takes it | | | |
| hull 1 | $200 | 1.0 | 6 (4 to 16) | 6 | 6 | 8 |
| hull 2 | $450 | 2.3 | 24 (20 to 28) | 20 | 18 | 30 |
| hull 3 | $1,125 | 1.8 | 135 (110 to 165) | 42 | 125 | 155 |
| hull 4 | $4,688 | 2.1 | 230 (190 to 270) | 85 | 200 | 230 |
| hull 5 | $23,750 | | no built pod takes it | | | |
| hull 6 | $118,750 | | no built pod takes it | | | |
| engine 1 | $200 | 1.0 | 14 (12 to 16) | 6 | 14 | 11 |
| engine 2 | $450 | 1.2 | 34 (28 to 40) | 20 | 18 | 38 |
| engine 3 | $1,125 | 1.8 | 140 (115 to 170) | 42 | 130 | 160 |
| engine 4 | $4,688 | 2.1 | 230 (190 to 270) | 90 | 210 | 230 |
| engine 5 | $23,750 | | no built pod takes it | | | |
| engine 6 | $118,750 | | no built pod takes it | | | |
| radiator 1 | $500 | 1.4 | 44 (34 to 50) |  | 32 | 48 |
| radiator 2 | $1,125 | 3.1 | 90 (70 to 105) |  | 80 | 85 |
| radiator 3 | $4,688 | 7.6 | 180 (150 to 220) |  | 170 | 190 |
| radiator 4 | $23,750 | 11 | 260 (210 to 300) |  | 240 | 250 |
| radiator 5 | $118,750 | | no built pod takes it | | | |
| scanner 1 | $100 | 0.5 | 3 (2 to 3) | 3 | 3 | 3 |
| scanner 2 | $475 | 1.3 | 44 (34 to 50) |  | 18 | 48 |
| scanner 3 | $1,125 | 1.8 | 140 (115 to 175) |  | 130 | 160 |
| scanner 4 | $4,688 | 2.1 | 240 (200 to 280) |  | 210 | 230 |
| scanner 5 | $23,750 | | no built pod takes it | | | |
| lights 1 | $125 | 0.6 | 3 (2 to 3) |  | 3 | 3 |
| lights 2 | $344 | 1.8 | 14 (12 to 16) |  | 14 | 15 |
| lights 3 | $1,157 | 1.9 | 155 (125 to 180) |  | 140 | 165 |
| lights 4 | $3,438 | 5.6 | 200 (165 to 240) |  | 190 | 230 |
| spoil hopper 1 | $100 | 0.5 | 3 (2 to 3) |  | 3 | 3 |
| liner 1 | $500 | 1.4 | 48 (38 to 56) |  | 36 | 54 |
| liner 2 | $875 | 2.4 | 65 (50 to 75) |  | 56 | 65 |
| sounder 1 | $400 | 1.1 | 28 (24 to 34) |  | 22 | 34 |
| sounder 2 | $900 | 2.4 | 70 (54 to 80) |  | 60 | 65 |
| brace 1 | $200 | 1.0 | 14 (12 to 16) |  | 14 | 11 |
| heat shield 1 | $750 | 2.0 | 58 (46 to 70) |  | 52 | 58 |
| heat shield 2 | $1,063 | 2.9 | 75 (58 to 85) |  | 65 | 70 |
| heat shield 3 | $2,188 | 3.6 | 160 (130 to 190) |  | 145 | 170 |
| coolant 1 | $400 | 1.1 | 28 (24 to 34) |  | 22 | 38 |
| coolant 2 | $400 | 1.1 | 28 (24 to 34) |  | 22 | 38 |
| coolant 3 | $1,125 | 1.8 | 145 (120 to 175) |  | 135 | 160 |
| console 1 | $200 | 0.5 | 28 (24 to 34) |  | 22 | 34 |
| console 2 | $450 | 1.2 | 34 (28 to 40) |  | 26 | 44 |
| console 3 | $1,125 | 1.8 | 145 (120 to 180) |  | 135 | 165 |
| locator 1 | $200 | 0.5 | 28 (24 to 34) |  | 22 | 34 |
| locator 2 | $700 | 1.9 | 52 (42 to 65) |  | 46 | 58 |
| listener 1 | $2,500 | 4.1 | 165 (135 to 200) |  | 155 | 175 |
| return gauge 1 | $500 | 1.4 | 48 (38 to 56) |  | 36 | 54 |
| return gauge 2 | $1,125 | 3.1 | 95 (75 to 110) |  | 85 | 90 |
| suit heat 1 | $450 | 1.2 | 38 (32 to 46) |  | 26 | 44 |
| suit heat 2 | $1,100 | 3.0 | 80 (65 to 95) |  | 70 | 75 |
| suit heat 3 | $2,500 | 6.8 | 105 (85 to 130) |  | 100 | 115 |
| suit pressure 1 | $450 | 1.2 | 38 (32 to 46) |  | 32 | 44 |
| suit pressure 2 | $1,100 | 3.0 | 85 (65 to 100) |  | 75 | 80 |
| suit pressure 3 | $2,500 | 6.8 | 120 (95 to 140) |  | 110 | 115 |
| suit air 1 | $550 | 1.5 | 52 (42 to 65) |  | 42 | 54 |
| suit air 2 | $1,400 | 3.8 | 100 (80 to 120) |  | 90 | 100 |
| suit air 3 | $3,000 | 4.9 | 175 (140 to 210) |  | 160 | 180 |
| prospector restore | $2,500 | 6.8 | 125 (100 to 150) | 28 | 120 | 140 |
| badger restore | $8,000 | 13 | 200 (160 to 230) | 58 | 180 | 230 |

## What a dive earns

In the layer's own pod (Mole, Mole, Prospector, Badger) with the best main parts it takes (drill, hull, engine, tank, bay), and nothing else, starting at the zone's top. Below layer 1 it sells at the outpost for 80%. "Cut short" is the share of dives that went home for the hull's sake: with no sounder, liner or coolant a Mole can hardly work Prospectors Run at all.

| Zone | Minutes | Ores | Sells for | Costs | A minute | Cut short |
|---|---|---|---|---|---|---|
| Topsoil Claims | 3.1 | 9 | $700 | $12 | $220 | 0% |
| Stone Benches | 3.8 | 10 | $700 | $75 | $160 | 0% |
| Deep Claim | 3.7 | 9 | $680 | $210 | $130 | 36% |
| Upper Levels | 2.6 | 8 | $1,200 | $130 | $410 | 1% |
| Shift Change | 2.4 | 6 | $790 | $270 | $220 | 89% |
| Prospectors Run | 1.9 | 1 | $150 | $280 | -$70 | 100% |
| Garden | 3.4 | 5 | $2,300 | $230 | $610 | 7% |
| Spore Fields | 3.1 | 4 | $2,000 | $330 | $540 | 46% |
| Quiet | 3.3 | 3 | $3,300 | $300 | $910 | 33% |
| Seep | 1.6 | 3 | $4,000 | $410 | $2,200 | 17% |
| Drowned Road | 1.9 | 3 | $4,800 | $510 | $2,300 | 53% |
| Black Water | 2.1 | 3 | $4,800 | $460 | $2,100 | 46% |
| Basin | 2.2 | 2 | $7,500 | $490 | $3,200 | 53% |

## Where ore is

The chance that a block of rock is each ore (`worldgen/feature/fill_<zone>.json`):

| Zone | Ironium | Bronzium | Silverium | Goldium | Platinium | Cobaltium | Einsteinium | Cicatrium | Fermium | Mendelevium | Nobelium | Lawrencium |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| Topsoil Claims | 2% | 2.4% | 0.5% | 0.1% |  |  |  |  |  |  |  |  |
| Stone Benches | 2% | 2.4% | 0.5% | 0.1% |  |  |  |  |  |  |  |  |
| Deep Claim | 1.97% | 2.36% | 0.558% | 0.112% | 0.0033% |  |  |  |  |  |  |  |
| Upper Levels | 1.33% | 1.6% | 1.66% | 0.328% | 0.0611% |  |  |  |  |  |  |  |
| Shift Change | 1.33% | 1.6% | 1.65% | 0.317% | 0.05% | 0.025% |  | 0.02% |  |  |  |  |
| Prospectors Run |  | 1.51% | 1.56% | 0.517% | 0.0908% | 0.0273% | 0.0082% | 0.06% |  |  |  |  |
| Garden |  | 1.2% | 1.24% | 1.24% | 0.237% | 0.0944% | 0.0375% | 0.08% |  |  |  |  |
| Spore Fields |  |  | 1.24% | 1.24% | 0.237% | 0.0944% | 0.0375% | 0.1% | 0.0187% |  |  |  |
| Quiet |  |  |  | 1.14% | 0.532% | 0.227% | 0.0972% | 0.12% | 0.0486% | 0.0243% |  |  |
| Seep |  |  |  | 0.99% | 0.99% | 0.434% | 0.19% | 0.14% | 0.095% | 0.0475% |  |  |
| Drowned Road |  |  |  |  | 0.99% | 0.434% | 0.19% | 0.16% | 0.095% | 0.0475% |  |  |
| Black Water |  |  |  |  | 0.99% | 0.434% | 0.19% | 0.18% | 0.095% | 0.0475% | 0.0238% |  |
| Basin |  |  |  |  |  |  | 0.676% | 0.2% | 0.338% | 0.169% | 0.0844% | 0.0422% |

What a pilot meets in caves, measured by flying simulated pilots through real terrain in five places far apart (`CaveOreSurveyTest`, `balance/cave-ore.txt`). The counts of rare ores there are small, so their shares are rough. A pilot who flies up to an ore bores on from there, so a zone with few caves can have more rock to bore than it has rows.

| Zone | Rows that are open cave | Blocks bored for each cave found | Ores in sight for each block flown | Gold, share of wall ore |
|---|---|---|---|---|
| Topsoil Claims | 58% | 25 | 0.5 | 1.8% |
| Stone Benches | 8% | 195 | 0.6 | 1.5% |
| Deep Claim | 3% | 363 | 0.8 | 3.5% |
| Upper Levels | 36% | 44 | 0.5 | 7.5% |
| Shift Change | 5% | 250 | 0.6 | 5.8% |
| Prospectors Run | about 0 | 755 | 0.6 | 15.5% |
| Garden | 77% | 18 | 0.4 | 30.1% |
| Spore Fields | 75% | 24 | 0.3 | 42.8% |
| Quiet | 69% | 28 | 0.3 | 54.9% |
| Seep | 64% | 21 | 0.4 | 33.9% |
| Drowned Road | 64% | 24 | 0.3 | 0.0% |
| Black Water | 77% | 15 | 0.3 | 0.0% |
| Basin | 70% | 20 | 0.2 | 0.0% |

## Every other price

Worth is in minutes of digging in the layer where it starts to matter.

| What | Price | Worth | Set in |
|---|---|---|---|
| A litre of fuel, colony and outpost | $1, $2 | under 0.1 | `FuelTuning`, `OutpostTuning` |
| A coolant canister | $30 | 0.2 | `PodCoolantTuning` |
| A hull point mended; a litre of soot cleared | $1; $10 | under 0.1 | `RepairTuning`, `FuelTuning` |
| Reserve tank, tether, tow cable | $100, $90, $90 | 0.5 | `Consumable` |
| Blasting charge, dynamite | $60, $120 | 0.3, 0.6 | `Consumable` |
| Shaped charge, plastic explosives | $160, $400 | 0.4, 1.1 | `Consumable` |
| Hull nanobots 1, 2, 3 | $345, $690, $1,250 | 0.9, 1.9, 2.0 | `Consumable` |
| Quantum teleporter, matter transmitter | $690, $1,650 | 1.9, 2.7 | `Consumable` |
| Flare, decoy, thrown charge | $12, $25, $65 | 0.1 to 0.3 | `Consumable` |
| Bolt driver, 8 bolts, air canister | $175, $24, $150 | 0.5, 0.1, 0.2 | `Consumable` |
| Hand drill, rock drill | $2,500, $12,500 | 6.7, 34 | `Consumable` |
| A replacement fuse; the Hoist House's | $100; $1,000 | 0.5; 2.7 | `FuseSale` |
| Mole restore, new Mole, rescue tug, repaint | $100, $100, $100, $25 | 0.5, 0.5, 0.5, 0.1 | `HangarTuning` |
| Write-off (debt) | $2,000 | 11 | `HangarTuning` |
| Einsteinium, Fermium as a catalyst | $3,000, $4,500 | 8, 7 | `HangarTuning` |
| A pad's plate | $5,000 | 8 | `PadTuning` |

| Payout | Worth | Set in |
|---|---|---|
| Messages in layers 1 and 2: $100, $250, $250, $250 and two of $500, once each | about 6 minutes in all for one player, most of it in layer 2 | `TransmissionTuning`, `transmissions.json` |
| The tow job: $250, once | 1.3 minutes, for about 5 minutes of work | `HangarTuning` |
| The Founder's hands: $600 for 10 Bronzium, once | nothing: the ore sells for the same | `MarketTuning` |
| Morale Initiative: $1,250 for 10 Silverium, from layer 2, without end | $125 for a Silverium, where an outpost pays $80 | `WorkOrder` |
| Finds: $125, $560, $2,300 | 0.7, 1.5, 3.7 minutes each | `FindKind` |

## What dearer parts would do

Three curves were offered on 2026-12-23. The user liked C, and then found that one curve is too narrow a thing to aim at: a longer way to 100% is fine, and what counts is when a player is ready for the next layer and whether each upgrade is worth having. So none of these is a target. They stay as a measure of how far prices reach. Each has layer 1's parts, all but the first scanner, at that many times their price, and nothing else changed.

| | Today | A: 1.4 times | B: 2 times | C: 4 times |
|---|---|---|---|---|
| Ready for layer 2, buying everything | 24 min | 31 min | 44 min | 1 h 20 |
| Upgrades and dives in layer 1 | 14 in 6 | 14 in 8 | 14 in 12 | 14 in 23 |
| Most dives in a row with nothing bought | 0 | 0 | 1 | 2 |
| Ready for layer 2, straight down | 21 min | 24 min | 34 min | 1 h 5 |
| Prospector, buying everything | 2 h 6 | 2 h 20 | 2 h 34 | 3 h 22 |
| Prospector, straight down | 28 min | 36 min | 46 min | 1 h 19 |
| The last of a crew of four ready for layer 2 | 29 min | 32 min | 56 min | 2 h 5 |

The first upgrade does not move in any of them. In a crew the last player waits longest, because one account fits out one pod first.

**What would move the curve,** for #2267: prices do, almost in proportion. Rarer gold on walls hardly does (point 2). Fewer ores on the top zone's walls would, but it changes how the caves feel. A bay or an engine that carries more would speed everyone up, so points 1 and 2 have to be settled together.
