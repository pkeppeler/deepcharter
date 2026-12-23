# The balance: prices, ore and how fast a player climbs

The audit of issue #2294, on main at 7a1dbbe3d (2026-12-23). It changes no price, no ore, no fuel value and no drill value. The drill's speed is taken as given.

The figures come from the progression model ([ADR 0222](../adr/0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md)). Today's are always in [`balance/snapshot.txt`](../../balance/snapshot.txt), which CI holds to the game. The tables here are of the audit's date.

**All minutes are play after the first pod reaches layer 1.** The opening before that took about 20 minutes in the playtest.

## What it says

1. **A player who digs steadily finishes the Mole in about 26 minutes.** That is every part they would want in layer 1: 15 purchases in 8 dives, about two a dive. The target in SPEC is one upgrade every one or two dives.
2. **A player who buys only what takes them deeper is through everything that is built in about 2 hours.** One who buys everything takes about 5 hours 20.
3. **A crew of four climbs about as fast as one player** when each fits out their own pod, because four pods earn four hauls and need four sets of parts. Buying for one pod first, a crew has its main parts at tier 2 in about 15 minutes.

## Since the audit

The tables below are of the audit's day. One change that landed on main after it moved the balance, and the model saw it:

- **Paid silver orders open in layer 2 and not in layer 3** (#2241, the Personnel Office). Silverium then brings $125, where an outpost pays $80. A layer 2 dive earns about a quarter more. A player who buys everything has the Prospector after 2 h 15 and not 2 h 40, and all that is built after about 4 h 50. Layer 1 does not move.

## The five things most out of line

1. **Weight ends almost every dive, so most of the hauling parts do nothing.** A pod cannot climb with more than half its engine's power in cargo: about 9 or 10 light ores for a stock engine. The first cargo bay already has 15 slots. Bays 2 to 5 ($450 to $23,750) haul no more ore. The four engines a built pod takes cost $6,463 together and lift about 2 or 3 light ores more. No dive in the model burns more than 11 litres, so tanks 3 and 4 (22 and 30 litres) are never needed for a haul.
2. **The top zone's caves fill the hold at once, with plain ore.** Almost half of the top zone is open cave, and a pilot passes an ore about every block and a half they fly. **The gold seams are not the cause:** seams are about 4% of the ore on layer 1's cave walls (352 of 9,230 counted), and gold is under 2% of it. With no gold on cave walls at all, the Mole is finished in 27 minutes and not 26. So rarer gold, option 1 of #2267, would hardly slow anyone.
3. **Going down inside layer 1 pays less, not more.** With the same pod a minute in the top zone earns about $210, in Stone Benches $150 and in Deep Claim $140, where gas and lava start. The deeper zones have few caves.
4. **The layers pay in jumps.** A minute earns about $155 in layer 1, $245 in layer 2, $690 in layer 3 and $2,500 in layer 4. Layer 2 is a plateau of more than two hours for a player who buys everything. In layer 4, six dives pay for a $23,750 part.
5. **Running costs hardly count.** A tank of fuel costs $10 and a haul sells for $500 to $700. In the top zone fuel, repairs and all come to about 4% of the haul. Fuel limits a dive by its litres, never by its price.

Also: 13 parts ($23,750 to $118,750) are in the price list and no built pod takes them.

## How close it is to real play

One playtest was timed (2026-12-22, `/deepcharter rampup`).

| Mark | Played | Model |
|---|---|---|
| From reaching layer 1 to the first sale | 2:21 | 2:16 |
| From the first upgrade to money for "all the upgrades" | about 12 minutes | 12 minutes for a crew's first pod, 16 for one player |

- The first row is not proof: the 8 seconds a pilot spends on each ore were chosen to fit it. The second row was not fitted.
- "All the upgrades" is read as the five main tracks (drill, hull, engine, tank, bay) at tier 2, the best a Mole takes. The playtest did not say, nor how many shared the account.
- The test allows 25% on the first and a third on the second. One timed session is thin: the marks of the next playtest should go into the same test.

## What it assumes

Each of these is a judgment. The last column is how far the curve moves when the number is a third lower or higher, at the end of the Mole, the Prospector, the Badger and layer 4's parts.

| Assumption | Value | A third off moves the curve |
|---|---|---|
| Seconds in town between two dives | 60 | 10 to 13% |
| Seconds to notice an ore on a wall, reach it and line up | 8 | 3 to 8% |
| Ores in sight for each one taken, the dearest first | 2 | 1 to 10% |
| Share of the ore in a bore's path that is kept | 0.7 | 1 to 6% |
| Hull points lost on a dive | 20 | under 3% |
| Blasting charges used on a dive, below the top zone | 1 | under 3% |
| Share of the tank kept as spare | 0.2 | none |

It also assumes that a player:

- buys the cheapest thing their pod can use, as soon as they can pay;
- works a layer from the top down, and goes a layer deeper once the five main parts are the best their pod takes;
- builds the outpost on layer 1's floor for layers 2 and 3, and one on layer 3's floor for layer 4, and flies home to shop;
- finds the Prospector and the Badger with their catalysts, which lie at the wrecks;
- in a crew, flies a pod each, and fits out one pod first.

**What it cannot know:** skill, getting lost, building, crafting, talking, dying, and time spent looking around. All of these make real play slower. Read a figure as "about this, for someone who only digs", and the brackets as a pilot a third quicker or slower.

**Left out, with the reason:**

- The First Colony vault's $2,250: it needs six different relics, and few crews finish the set before they leave layer 2.
- Items bought by choice (nanobots, explosives, teleporters, drills for the hand), a repaint and a tug. Their prices are in the snapshot.
- The weight of the spoil hopper's load. Full, with its brick rack, it weighs 12.8, about a quarter of what a stock pod can lift, so a pilot who uses it hauls about a quarter less ore.
- Losses and debt. A write-off costs $2,000, about 13 minutes of layer 1.
- What is planned and not built: layers 5 to 8 and their ores, the Hauler, the Crawler, the Behemoth, the scanner map's add-ons (#2264), the first tow's $250 (#2204).

## Today's curve

Prices are after the trade-in of the part below (a quarter of its price). "Worth" is the price in minutes of digging in the layer where it is bought. Brackets: a pilot a third quicker, and a third slower.

| Part | Price | Worth, in minutes of its layer | Solo, everything | Solo, straight down | Crew of four, first pod | Crew of four, all pods |
|---|---|---|---|---|---|---|
| cargo bay 1 | $200 | 1.3 | 3 (2 to 3) | 3 | 3 | 6 |
| cargo bay 2 | $450 | 2.9 | 13 (10 to 18) | 9 | 13 | 16 |
| cargo bay 3 | $1,125 | 4.6 | 165 (135 to 190) | 34 | 155 | 210 |
| cargo bay 4 | $4,688 | 6.8 | 260 (220 to 300) | 85 | 240 | 280 |
| cargo bay 5 | $23,750 | | no built pod takes it | | | |
| drill 1 | $200 | 1.3 | 6 (5 to 7) | 3 | 6 | 6 |
| drill 2 | $450 | 2.9 | 16 (12 to 18) | 13 | 16 | 18 |
| drill 3 | $1,125 | 4.6 | 175 (140 to 200) | 38 | 160 | 210 |
| drill 4 | $4,688 | 6.8 | 270 (230 to 320) | 90 | 250 | 280 |
| drill 5 | $23,750 | | no built pod takes it | | | |
| drill 6 | $118,750 | | no built pod takes it | | | |
| fuel tank 1 | $200 | 1.3 | 6 (5 to 7) | 6 | 6 | 9 |
| fuel tank 2 | $450 | 2.9 | 18 (15 to 22) | 16 | 18 | 22 |
| fuel tank 3 | $1,125 | 4.6 | 180 (145 to 210) | 46 | 165 | 210 |
| fuel tank 4 | $4,688 | 6.8 | 280 (240 to 330) | 100 | 250 | 280 |
| fuel tank 5 | $23,750 | | no built pod takes it | | | |
| fuel tank 6 | $118,750 | | no built pod takes it | | | |
| hull 1 | $200 | 1.3 | 6 (5 to 11) | 6 | 6 | 9 |
| hull 2 | $450 | 2.9 | 22 (18 to 26) | 18 | 18 | 26 |
| hull 3 | $1,125 | 4.6 | 190 (150 to 220) | 50 | 170 | 210 |
| hull 4 | $4,688 | 6.8 | 290 (240 to 330) | 110 | 260 | 280 |
| hull 5 | $23,750 | | no built pod takes it | | | |
| hull 6 | $118,750 | | no built pod takes it | | | |
| engine 1 | $200 | 1.3 | 9 (7 to 11) | 6 | 9 | 12 |
| engine 2 | $450 | 2.9 | 26 (22 to 30) | 18 | 22 | 26 |
| engine 3 | $1,125 | 4.6 | 190 (155 to 220) | 56 | 175 | 220 |
| engine 4 | $4,688 | 6.8 | 300 (250 to 340) | 120 | 260 | 280 |
| engine 5 | $23,750 | | no built pod takes it | | | |
| engine 6 | $118,750 | | no built pod takes it | | | |
| radiator 1 | $500 | 2.0 | 50 (42 to 60) |  | 46 | 54 |
| radiator 2 | $1,125 | 4.6 | 105 (85 to 125) |  | 105 | 120 |
| radiator 3 | $4,688 | 6.8 | 230 (190 to 270) |  | 220 | 230 |
| radiator 4 | $23,750 | 9.5 | 320 (260 to 360) |  | 290 | 300 |
| radiator 5 | $118,750 | | no built pod takes it | | | |
| scanner 1 | $100 | 0.6 | 3 (2 to 3) | 3 | 3 | 3 |
| scanner 2 | $475 | 1.9 | 46 (38 to 54) |  | 42 | 50 |
| scanner 3 | $1,125 | 1.6 | 200 (160 to 230) |  | 180 | 220 |
| scanner 4 | $4,688 | 1.9 | 300 (250 to 350) |  | 260 | 280 |
| scanner 5 | $23,750 | | no built pod takes it | | | |
| lights 1 | $125 | 0.8 | 3 (2 to 3) |  | 3 | 3 |
| lights 2 | $344 | 2.2 | 13 (10 to 15) |  | 9 | 16 |
| lights 3 | $1,157 | 1.7 | 200 (165 to 230) |  | 180 | 230 |
| lights 4 | $3,438 | 5.0 | 250 (210 to 290) |  | 240 | 270 |
| spoil hopper 1 | $100 | 0.6 | 3 (2 to 3) |  | 3 | 3 |
| liner 1 | $500 | 2.0 | 50 (42 to 60) |  | 50 | 60 |
| liner 2 | $875 | 3.6 | 75 (65 to 90) |  | 70 | 85 |
| sounder 1 | $400 | 1.6 | 30 (26 to 36) |  | 26 | 30 |
| sounder 2 | $900 | 3.7 | 80 (65 to 95) |  | 80 | 90 |
| brace 1 | $200 | 1.3 | 9 (7 to 11) |  | 9 | 12 |
| heat shield 1 | $750 | 3.1 | 70 (60 to 85) |  | 65 | 80 |
| heat shield 2 | $1,063 | 4.3 | 85 (70 to 100) |  | 85 | 95 |
| heat shield 3 | $2,188 | 3.2 | 210 (170 to 240) |  | 190 | 230 |
| coolant 1 | $400 | 1.6 | 30 (26 to 36) |  | 32 | 36 |
| coolant 2 | $400 | 1.6 | 36 (30 to 42) |  | 32 | 40 |
| coolant 3 | $1,125 | 1.6 | 200 (160 to 230) |  | 180 | 220 |
| console 1 | $200 | 0.8 | 30 (26 to 36) |  | 26 | 30 |
| console 2 | $450 | 1.8 | 36 (30 to 42) |  | 36 | 40 |
| console 3 | $1,125 | 1.6 | 200 (165 to 230) |  | 180 | 230 |
| locator 1 | $200 | 0.8 | 30 (26 to 36) |  | 26 | 30 |
| locator 2 | $700 | 2.9 | 65 (52 to 75) |  | 60 | 75 |
| listener 1 | $2,500 | 3.6 | 210 (175 to 250) |  | 190 | 230 |
| return gauge 1 | $500 | 2.0 | 58 (48 to 70) |  | 56 | 65 |
| return gauge 2 | $1,125 | 4.6 | 120 (95 to 140) |  | 110 | 125 |
| suit heat 1 | $450 | 1.8 | 40 (32 to 48) |  | 36 | 46 |
| suit heat 2 | $1,100 | 4.5 | 95 (75 to 110) |  | 85 | 105 |
| suit heat 3 | $2,500 | 10 | 135 (110 to 160) |  | 130 | 140 |
| suit pressure 1 | $450 | 1.8 | 46 (32 to 54) |  | 42 | 50 |
| suit pressure 2 | $1,100 | 4.5 | 100 (80 to 115) |  | 95 | 110 |
| suit pressure 3 | $2,500 | 10 | 150 (120 to 175) |  | 145 | 160 |
| suit air 1 | $550 | 2.2 | 58 (48 to 70) |  | 56 | 65 |
| suit air 2 | $1,400 | 5.7 | 125 (100 to 145) |  | 115 | 130 |
| suit air 3 | $3,000 | 4.3 | 220 (180 to 260) |  | 200 | 230 |
| prospector restore | $2,500 | 10 | 160 (135 to 190) | 28 | 155 | 200 |
| badger restore | $8,000 | 12 | 250 (200 to 290) | 70 | 240 | 270 |

## What a dive earns

In the layer's own pod (Mole, Mole, Prospector, Badger) with the best parts it takes, starting at the zone's top. Below layer 1 it sells at the outpost for 80%.

| Zone | Minutes | Ores | Sells for | Costs | A minute |
|---|---|---|---|---|---|
| Topsoil Claims | 3.1 | 9 | $680 | $27 | $210 |
| Stone Benches | 3.8 | 10 | $660 | $90 | $150 |
| Deep Claim | 4.1 | 10 | $660 | $91 | $140 |
| Upper Levels | 2.7 | 9 | $880 | $92 | $290 |
| Shift Change | 3.4 | 9 | $950 | $98 | $250 |
| Prospectors Run | 3.7 | 8 | $1,200 | $100 | $300 |
| Garden | 2.9 | 5 | $2,000 | $91 | $660 |
| Spore Fields | 3.6 | 5 | $2,500 | $96 | $670 |
| Quiet | 3.7 | 4 | $3,700 | $96 | $970 |
| Seep | 1.7 | 4 | $4,500 | $85 | $2,600 |
| Drowned Road | 2.1 | 4 | $5,600 | $87 | $2,600 |
| Black Water | 2.2 | 3 | $5,400 | $87 | $2,400 |
| Basin | 2.2 | 2 | $8,700 | $87 | $3,900 |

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

What a pilot meets in caves, measured by flying simulated pilots through real terrain in five places far apart (`CaveOreSurveyTest`, `balance/cave-ore.txt`). The counts of rare ores there are small, so their shares are rough.

| Zone | Rows that are open cave | Blocks bored for each cave found | Ores in sight for each block flown | Gold, share of wall ore |
|---|---|---|---|---|
| Topsoil Claims | 46% | 29 | 0.7 | 1.7% |
| Stone Benches | 5% | 188 | 0.8 | 0.9% |
| Deep Claim | 2% | 357 | 1.2 | 1.6% |
| Upper Levels | 31% | 47 | 0.6 | 7.9% |
| Shift Change | 3% | 250 | 0.7 | 6.4% |
| Prospectors Run | 1% | 735 | 0.8 | 14.7% |
| Garden | 71% | 23 | 0.5 | 32.1% |
| Spore Fields | 61% | 26 | 0.4 | 42.5% |
| Quiet | 53% | 30 | 0.3 | 55.6% |
| Seep | 58% | 22 | 0.5 | 34.2% |
| Drowned Road | 56% | 25 | 0.3 | 0.0% |
| Black Water | 74% | 15 | 0.3 | 0.0% |
| Basin | 55% | 20 | 0.2 | 0.0% |

## Every other price

Worth is in minutes of digging in the layer where it starts to matter.

| What | Price | Worth | Set in |
|---|---|---|---|
| A litre of fuel, colony and outpost | $1, $2 | under 0.1 | `FuelTuning`, `OutpostTuning` |
| A coolant canister | $30 | 0.2 | `PodCoolantTuning` |
| A hull point mended; a litre of soot cleared | $1; $10 | under 0.1 | `RepairTuning`, `FuelTuning` |
| Reserve tank, tether | $100, $90 | 0.6 | `Consumable` |
| Blasting charge, dynamite | $60, $120 | 0.4, 0.8 | `Consumable` |
| Shaped charge, plastic explosives | $160, $400 | 0.7, 1.6 | `Consumable` |
| Hull nanobots 1, 2, 3 | $345, $690, $1,250 | 1.4, 2.8, 1.8 | `Consumable` |
| Quantum teleporter, matter transmitter | $690, $1,650 | 2.8, 2.4 | `Consumable` |
| Flare, decoy, thrown charge | $12, $25, $65 | 0.1 to 0.4 | `Consumable` |
| Bolt driver, 8 bolts, air canister | $175, $24, $150 | 0.7, 0.1, 0.2 | `Consumable` |
| Hand drill, rock drill | $2,500, $12,500 | 10, 51 | `Consumable` |
| Mole restore, new Mole, rescue tug, repaint | $100, $100, $100, $25 | 0.6, 0.6, 0.6, 0.2 | `HangarTuning` |
| Write-off (debt) | $2,000 | 13 | `HangarTuning` |
| Einsteinium, Fermium as a catalyst | $3,000, $4,500 | 12, 6.5 | `HangarTuning` |

| Payout | Worth | Set in |
|---|---|---|
| Messages in layers 1 and 2: $100, $250, $250, $250 and two of $500, once each | about 8 minutes in all for one player, most of it in layer 2 | `TransmissionTuning`, `transmissions.json` |
| The Founder's hands: $600 for 10 Bronzium, once | nothing: the ore sells for the same | `MarketTuning` |
| Morale Initiative: $1,250 for 10 Silverium, from layer 3, without end | $125 for a Silverium, where an outpost pays $80 | `WorkOrder` |
| Finds: $125, $560, $2,300 | 0.8, 2.3, 3.3 minutes each | `FindKind` |

## Three curves to pick from

All three keep the first upgrade where it is, about 3 minutes in, and none touches the drill. They differ in how long the Mole stays interesting.

| | A: a light touch | B: an upgrade a dive (recommended) | C: every second or third dive |
|---|---|---|---|
| Mole finished, buying everything (today 26 min) | 35 min | 53 min | 1 h 50 |
| Upgrades a dive in layer 1 (today 1.9) | 1.4 | 0.9 | 0.4 |
| Prospector, buying everything (today 2 h 40) | 2 h 55 | 3 h 10 | 4 h 15 |
| Prospector, straight down (today 29 min) | 42 min | 52 min | 1 h 40 |
| Everything built, straight down (today 2 h) | 2 h 10 | 2 h 20 | 3 h 10 |
| What it would take | layer 1's parts at 1.4 times today's price | 2 times | 4 times |
| How it feels | still two things at many stops | most landings buy one thing, and you choose it | you save up, and a bad dive hurts |

The figures are the model's, with every layer 1 part but the first scanner at that many times its price and nothing else changed. They show what a curve costs, and do not settle how #2267 gets there.

**B is the recommendation.** It is the target already in SPEC (an upgrade every one or two dives for the first hour), and it gives the user's "each upgrade is more of a payoff" without making the start a grind. A still hands out two things at many stops. C keeps friends who play an hour at a time in layer 1 for two evenings.

In all three, layer 4 needs dearer things to buy: today its parts take one player 20 minutes.

**Until the user picks,** `balance/targets.txt` holds curve B as a stand-in, a fifth to either side of each figure. Its figures past layer 1 were worked out before #2241 made layer 2 richer. Today's game misses 54 of its ranges, each marked `until #2267`. Another curve is another version of that one file.

**What would move the curve,** for #2267: prices do, almost in proportion. Rarer gold on walls does not (point 2). Fewer ores on the top zone's walls would, but it changes how the caves feel. A bay or an engine that carries more would speed everyone up, so points 1 and 2 have to be settled together.
