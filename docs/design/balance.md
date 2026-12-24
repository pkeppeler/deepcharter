# The balance: prices, ore and how fast a player climbs

The audit of issue #2294, begun on main at 7a1dbbe3d and brought up to 7d8514fbd (both 2026-12-23). It changes no price, no ore, no fuel value and no drill value. The drill's speed is taken as given.

The figures come from the progression model ([ADR 0222](../adr/0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md)). Today's are always in [`balance/snapshot.txt`](../../balance/snapshot.txt), which CI holds to the game. The tables here are of the second commit, from before the three map parts were sold (#2264).

**All minutes are play after the first pod reaches layer 1.** The opening before that took about 20 minutes in the playtest.

## What it says

1. **A player who digs steadily finishes the Mole in about 27 minutes.** That is every part they would want in layer 1: 16 purchases in 7 dives, more than two a dive. No landing goes by with nothing to buy.
2. **A player who buys only what takes them deeper is through everything that is built in just under 2 hours.** One who buys everything takes about 5 hours.
3. **A crew of four climbs about as fast as one player** when each fits out their own pod, because four pods earn four hauls and need four sets of parts: their Moles are finished between minutes 24 and 28. Buying for one pod first, a crew has its main parts at tier 2 in about 20 minutes.

What the figures should be is not said here. The targets come with [#2316](https://github.com/pkeppeler/deepcharter/issues/2316), and the prices that meet them with #2267.

## The five things most out of line

1. **Weight ends almost every dive, so most of the hauling parts do nothing.** This is physics and not a rule of the model. A pod's thrust is 0.16 at most and falls with its load, and gravity takes 0.08, so with half its engine's power in cargo it does not climb at all. For a stock engine that is about 10 light ores. (The model's pilot keeps half of their best climb, which costs them less than one ore more.) The first cargo bay already has 15 slots. Bays 2 to 5 ($450 to $23,750) haul no more ore. The four engines a built pod takes cost $6,463 together and lift about 2 or 3 light ores more. No dive in today's climb burns more than 9 litres, so tanks 3 and 4 (22 and 30 litres) are never needed for a haul.
2. **The top zone's caves fill the hold at once, with plain ore.** More than half of the top zone is open cave, and a pilot passes an ore about every two blocks they fly. **Gold on the walls is not the cause.** It is under 2% of the ore there. Of 86 caves flown, 19 showed any gold in their first 16 ores, and none a seam of it. A pilot who takes the better half of what they see finishes the Mole in about the same time with no gold on walls at all (26 minutes against 27, or 30 against 27 if they stay in layer 1 to buy every extra). One who takes only the best ore in ten gains 4 minutes from it, and one in fifteen 11, but layer 1 is fast for all of them without it. So rarer gold, option 1 of #2267, would not slow the start by much for anyone.
3. **Going down inside layer 1 pays less, not more.** With the same pod a minute in the top zone earns about $220, and in Stone Benches and Deep Claim, where gas and lava start, about $160. The deeper zones have few caves.
4. **The layers pay in jumps.** A minute earns about $190 in layer 1, $370 in layer 2, $620 in layer 3 and $2,400 in layer 4. Layer 2 holds a player who buys everything for an hour and three quarters. In layer 4, about five dives pay for a $23,750 part.
5. **Running costs hardly count.** A tank of fuel costs $10 and a haul sells for $450 to $750. In the top zone fuel, repairs and all come to about 4% of the haul. Fuel limits a dive by its litres, never by its price.

Also: 11 parts ($23,750 to $118,750) are in the price list and no built pod takes them.

## How close it is to real play

One playtest was timed (2026-12-22, `/deepcharter rampup`). The model is run without the tow job, which was not in the game that day.

| Mark | Played | Model |
|---|---|---|
| From reaching layer 1 to the first sale | 2:21 | 2:05 |
| From reaching layer 1 to money for "all the upgrades" | about 14:30 | 12:30 for a crew of four's first pod, 19:10 for one player |

- **The first row proves nothing:** the 8 seconds a pilot spends on each ore were chosen to land near it. The second row was not fitted.
- **The second row is a loose test.** "All the upgrades" is read as the five main tracks (drill, hull, engine, tank, bay) at tier 2, the best a Mole takes. The playtest did not say, nor how many shared the account, and the two readings lie to either side of what was played.
- The test allows 25% on the first. For the second, what was played has to lie between the two: the model may be about 14% slower than it is or 24% faster before it fails. It uses that day's prices, so a new price cannot fail it. One timed session is thin: the marks of the next playtest should go into the same test.

## What it assumes

Each of these is a judgment. The last column is how far the curve moves when the number is a third lower or higher, at the end of the Mole, the Prospector, the Badger and layer 4's parts.

| Assumption | Value | A third off moves the curve |
|---|---|---|
| Ores in sight for each one taken, the dearest first | 2 | 2 to 16% |
| Seconds in town between two dives | 60 | 9 to 12% |
| Seconds to notice an ore on a wall, reach it and line up | 8 | 5 to 11% |
| Seconds the first tow takes, for the tow job's $250 | 300 | 1 to 6% |
| Share of the ore in a bore's path that is kept | 0.7 | under 3% |
| Share of its best climb that a pod keeps under a full load | 0.5 | under 3% |
| Hull points lost on a dive | 20 | under 3% |
| Blasting charges used on a dive, below the top zone | 1 | under 3% |
| Share of the tank kept as spare | 0.2 | none |

**How picky a pilot is** cannot be told from outside, so here is the whole range. Being picky pays, up to a point: past one in ten the tank ends the dive.

| Takes one ore in | 1 | 2 | 3 | 4 | 6 | 8 | 10 | 15 |
|---|---|---|---|---|---|---|---|---|
| Mole finished, minutes | 32 | 27 | 24 | 24 | 24 | 22 | 21 | 24 |
| The same with no gold on walls | 36 | 26 | 28 | 27 | 25 | 25 | 25 | 35 |

A few minutes up or down there is only which landing a purchase falls on.

**Luck.** The model takes the average of what a cave holds. Rolled ore by ore for 200 charters, the Mole is finished in 27 to 31 minutes for eight in ten of them (30 in the middle), and in 23 to 27 for a pilot who takes one ore in eight. For the same climb, layer 1 alone, the average says 27 and 26, so luck and whole ores move a charter by about one dive either way. The best haul of all of them sold for $1,230. The survey's seams of gold are rare and big, so one lucky player can still do better than any figure here.

**In the survey,** where a pilot flies through real caves: they reach ore 4 blocks off, and leave a cave after 24 blocks with none. A third off either number moves the curve by 5% at most. A cave is flown until 400 ores are off its walls. It was 60 at first, and then zones ran dry in the model that do not in the ground: that made today's layer 1 look slower than it is.

It also assumes that a player:

- buys the cheapest thing their pod can use, as soon as they can pay;
- works a layer from the top down, and goes a layer deeper once the five main parts are the best their pod takes;
- builds the outpost on layer 1's floor for layers 2 and 3, and one on layer 3's floor for layer 4, and flies home to shop;
- finds the Prospector and the Badger with their catalysts, which lie at the wrecks;
- flies the tow job's wreck home after their second dive;
- in a crew, flies a pod each, and fits out one pod first.

**What it cannot know:** skill, getting lost, building, crafting, talking, dying, and time spent looking around. It has no danger in it either: every dive costs the same 20 hull, so the hull, radiator, liner and heat shield look worthless here (#2316). All of these make real play slower. Read a figure as "about this, for someone who only digs", and the brackets as a pilot a third quicker or slower.

**Left out, with the reason.** The rule of each is in `test/support/balance/Rules.java`, and `balance/limits.txt` says how much may be left out ([ADR 0229](../adr/0229-every-price-is-a-registered-entry-and-the-balance-model-has-to-place-it.md)):

- The First Colony vault's $2,250: it needs six different relics, and few crews finish the set before they leave layer 2.
- Items bought by choice (nanobots, explosives, teleporters, drills for the hand), a repaint and a tug. Their prices are in the snapshot.
- The flight back through a cave to the shaft. A pilot who went far into one has it to do.
- The weight of the spoil hopper's load. Full, with its brick rack, it weighs 12.8, about a quarter of what a stock pod can lift, so a pilot who uses it hauls about a quarter less ore.
- What the opening gives: the ore of the road's vein, which pays the first repair and the first scanner before layer 1 is reached (#2193). The model's pilots start with nothing and buy the scanner after their first dive.
- The pads of layer 3 on. A plate and its trips are bought by choice, to save a flight.
- Losses and debt. A write-off costs $2,000, about 11 minutes of layer 1.
- What is planned and not built: layers 5 to 8 and their ores, the Hauler, the Crawler, the Behemoth, the scanner map's add-ons (#2264).

## Today's curve

Prices are after the trade-in of the part below (a quarter of its price). "Worth" is the price in minutes of digging in the layer where it is bought. Brackets: a pilot a third quicker, and a third slower.

| Part | Price | Worth, in minutes of its layer | Solo, everything | Solo, straight down | Crew of four, first pod | Crew of four, all pods |
|---|---|---|---|---|---|---|
| cargo bay 1 | $200 | 1.1 | 3 (2 to 3) | 3 | 3 | 5 |
| cargo bay 2 | $450 | 2.4 | 18 (15 to 20) | 14 | 14 | 15 |
| cargo bay 3 | $1,125 | 1.8 | 130 (105 to 155) | 32 | 115 | 175 |
| cargo bay 4 | $4,688 | 2.0 | 220 (180 to 260) | 75 | 200 | 230 |
| cargo bay 5 | $23,750 | | no built pod takes it | | | |
| drill 1 | $200 | 1.1 | 6 (4 to 7) | 3 | 6 | 5 |
| drill 2 | $450 | 2.4 | 20 (18 to 24) | 14 | 18 | 20 |
| drill 3 | $1,125 | 1.8 | 135 (110 to 160) | 38 | 120 | 175 |
| drill 4 | $4,688 | 2.0 | 230 (190 to 270) | 85 | 200 | 230 |
| drill 5 | $23,750 | | no built pod takes it | | | |
| drill 6 | $118,750 | | no built pod takes it | | | |
| fuel tank 1 | $200 | 1.1 | 6 (4 to 7) | 6 | 6 | 8 |
| fuel tank 2 | $450 | 2.4 | 20 (18 to 24) | 18 | 18 | 22 |
| fuel tank 3 | $1,125 | 1.8 | 140 (110 to 165) | 42 | 120 | 175 |
| fuel tank 4 | $4,688 | 2.0 | 240 (200 to 280) | 95 | 200 | 240 |
| fuel tank 5 | $23,750 | | no built pod takes it | | | |
| fuel tank 6 | $118,750 | | no built pod takes it | | | |
| hull 1 | $200 | 1.1 | 6 (4 to 16) | 6 | 6 | 8 |
| hull 2 | $450 | 2.4 | 24 (20 to 28) | 20 | 18 | 26 |
| hull 3 | $1,125 | 1.8 | 145 (115 to 170) | 46 | 125 | 175 |
| hull 4 | $4,688 | 2.0 | 250 (210 to 300) | 105 | 210 | 240 |
| hull 5 | $23,750 | | no built pod takes it | | | |
| hull 6 | $118,750 | | no built pod takes it | | | |
| engine 1 | $200 | 1.1 | 14 (12 to 16) | 6 | 14 | 11 |
| engine 2 | $450 | 2.4 | 28 (22 to 32) | 20 | 20 | 26 |
| engine 3 | $1,125 | 1.8 | 150 (120 to 175) | 52 | 130 | 180 |
| engine 4 | $4,688 | 2.0 | 260 (210 to 310) | 115 | 210 | 250 |
| engine 5 | $23,750 | | no built pod takes it | | | |
| engine 6 | $118,750 | | no built pod takes it | | | |
| radiator 1 | $500 | 1.3 | 42 (34 to 50) |  | 36 | 50 |
| radiator 2 | $1,125 | 3.0 | 85 (70 to 105) |  | 80 | 90 |
| radiator 3 | $4,688 | 7.6 | 190 (155 to 220) |  | 165 | 190 |
| radiator 4 | $23,750 | 10 | 280 (230 to 330) |  | 250 | 270 |
| radiator 5 | $118,750 | | no built pod takes it | | | |
| scanner 1 | $100 | 0.5 | 3 (2 to 3) | 3 | 3 | 3 |
| scanner 2 | $475 | 2.5 | 28 (22 to 50) |  | 36 | 44 |
| scanner 3 | $1,125 | 1.8 | 155 (125 to 180) |  | 130 | 180 |
| scanner 4 | $4,688 | 2.0 | 270 (220 to 320) |  | 210 | 250 |
| scanner 5 | $23,750 | | no built pod takes it | | | |
| lights 1 | $125 | 0.7 | 3 (2 to 3) |  | 3 | 3 |
| lights 2 | $344 | 1.8 | 14 (12 to 16) |  | 14 | 15 |
| lights 3 | $1,157 | 1.9 | 160 (130 to 190) |  | 135 | 180 |
| lights 4 | $3,438 | 1.5 | 210 (175 to 250) |  | 190 | 230 |
| spoil hopper 1 | $100 | 0.5 | 3 (2 to 3) |  | 3 | 3 |
| liner 1 | $500 | 1.3 | 46 (38 to 56) |  | 40 | 50 |
| liner 2 | $875 | 2.4 | 60 (50 to 75) |  | 54 | 65 |
| sounder 1 | $400 | 1.1 | 32 (26 to 38) |  | 26 | 30 |
| sounder 2 | $900 | 2.4 | 65 (54 to 80) |  | 60 | 70 |
| brace 1 | $200 | 1.1 | 14 (12 to 16) |  | 14 | 11 |
| heat shield 1 | $750 | 2.0 | 56 (46 to 65) |  | 54 | 60 |
| heat shield 2 | $1,063 | 2.9 | 70 (58 to 85) |  | 65 | 75 |
| heat shield 3 | $2,188 | 3.5 | 165 (135 to 200) |  | 145 | 180 |
| coolant 1 | $400 | 1.1 | 32 (26 to 38) |  | 26 | 34 |
| coolant 2 | $400 | 1.1 | 32 (26 to 38) |  | 26 | 34 |
| coolant 3 | $1,125 | 1.8 | 155 (125 to 180) |  | 135 | 180 |
| console 1 | $200 | 0.5 | 32 (26 to 38) |  | 26 | 30 |
| console 2 | $450 | 1.2 | 38 (30 to 44) |  | 30 | 40 |
| console 3 | $1,125 | 1.8 | 160 (125 to 190) |  | 135 | 180 |
| locator 1 | $200 | 0.5 | 32 (26 to 38) |  | 26 | 30 |
| locator 2 | $700 | 1.9 | 52 (42 to 60) |  | 50 | 54 |
| listener 1 | $2,500 | 4.0 | 175 (140 to 200) |  | 150 | 180 |
| return gauge 1 | $500 | 1.3 | 46 (38 to 56) |  | 40 | 50 |
| return gauge 2 | $1,125 | 3.0 | 90 (75 to 110) |  | 85 | 95 |
| suit heat 1 | $450 | 1.2 | 38 (30 to 44) |  | 30 | 40 |
| suit heat 2 | $1,100 | 3.0 | 75 (60 to 90) |  | 70 | 80 |
| suit heat 3 | $2,500 | 6.7 | 110 (85 to 130) |  | 100 | 165 |
| suit pressure 1 | $450 | 1.2 | 42 (34 to 44) |  | 30 | 44 |
| suit pressure 2 | $1,100 | 3.0 | 80 (65 to 100) |  | 75 | 85 |
| suit pressure 3 | $2,500 | 6.7 | 115 (95 to 140) |  | 105 | 170 |
| suit air 1 | $550 | 1.5 | 52 (42 to 60) |  | 44 | 54 |
| suit air 2 | $1,400 | 3.8 | 95 (80 to 115) |  | 90 | 100 |
| suit air 3 | $3,000 | 4.9 | 180 (145 to 210) |  | 155 | 180 |
| prospector restore | $2,500 | 6.7 | 125 (100 to 155) | 28 | 110 | 170 |
| badger restore | $8,000 | 13 | 200 (165 to 240) | 65 | 190 | 230 |

## What a dive earns

In the layer's own pod (Mole, Mole, Prospector, Badger) with the best main parts it takes (drill, hull, engine, tank, bay), starting at the zone's top. Below layer 1 it sells at the outpost for 80%.

| Zone | Minutes | Ores | Sells for | Costs | A minute |
|---|---|---|---|---|---|
| Topsoil Claims | 3.1 | 9 | $700 | $27 | $220 |
| Stone Benches | 3.8 | 10 | $700 | $89 | $160 |
| Deep Claim | 4.0 | 10 | $740 | $90 | $160 |
| Upper Levels | 2.6 | 8 | $1,200 | $91 | $430 |
| Shift Change | 3.3 | 9 | $1,300 | $96 | $360 |
| Prospectors Run | 3.7 | 8 | $1,500 | $100 | $380 |
| Garden | 3.4 | 5 | $2,300 | $95 | $650 |
| Spore Fields | 3.2 | 4 | $2,300 | $93 | $690 |
| Quiet | 3.3 | 3 | $3,500 | $93 | $1,000 |
| Seep | 1.6 | 3 | $4,100 | $84 | $2,500 |
| Drowned Road | 1.9 | 3 | $5,300 | $86 | $2,700 |
| Black Water | 2.1 | 3 | $5,200 | $87 | $2,400 |
| Basin | 2.2 | 2 | $8,100 | $87 | $3,600 |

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
| Mole finished, buying everything | 27 min | 34 min | 47 min | 1 h 36 |
| Upgrades and dives in layer 1 | 16 in 7 | 15 in 9 | 15 in 13 | 15 in 27 |
| Most dives in a row with nothing bought | 0 | 0 | 1 | 3 |
| Mole finished, straight down | 21 min | 31 min | 41 min | 1 h 17 |
| Prospector, buying everything | 2 h 5 | 2 h 14 | 2 h 30 | 3 h 22 |
| Prospector, straight down | 28 min | 38 min | 48 min | 1 h 25 |
| A crew of four's Moles, buying everything | 21 to 25 min | 20 to 39 min | 37 min to 1 h | 1 h 12 to 2 h 19 |

The first upgrade does not move in any of them. In a crew the last player waits longest, because one account fits out one pod first.

**What would move the curve,** for #2267: prices do, almost in proportion. Rarer gold on walls hardly does (point 2). Fewer ores on the top zone's walls would, but it changes how the caves feel. A bay or an engine that carries more would speed everyone up, so points 1 and 2 have to be settled together.
