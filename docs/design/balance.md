# The balance: prices, ore and how fast a player climbs

What the progression model ([ADR 0222](../adr/0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md)) says of the game's own values, and what to make of it. The audit of #2294, with the six questions of #2316 (2026-12-24). It changes no value, and takes the drill's speed as given.

**Every figure of today is in [`balance/snapshot.txt`](../../balance/snapshot.txt),** which CI holds to the game: prices, dives, when each thing is bought, and an `answer` line for each question. The figures here are of 2026-12-24 and are the ones that need words.

**All minutes are play after the first pod reaches layer 1.** The opening before that took about 20 minutes in the playtest.

## The six answers

[ADR 0230](../adr/0230-the-balance-is-judged-by-six-questions-and-three-of-them-can-fail-a-build.md) has the questions. The first three are hard: outside its range in [`balance/limits.txt`](../../balance/limits.txt) a build fails, but for the known misses listed there, which #2267 mends. Pace is the user's range; payoff and stakes are placeholders until the user has seen them.

1. **Pace (45 to 75 minutes to layer 2): too soon.** One player who digs steadily is ready after 30 minutes and 8 dives, for layer 3 after 2 hours 20 and for layer 4 after 3 hours 40.
2. **Payoff (at least 5% more haul, reach or survival): eight upgrades miss.**
   - **Four do nothing.** Cargo bays 2, 3 and 4: weight ends every dive before the bay is full. Heat shield 3: the brick rack of tier 2 already outlasts the lava of a dive.
   - **Four work, but too weakly to feel,** in haul: engine 1 (+4.1%), engine 4 (+4.6%), drill 3 (+3.8%) and drill 4 (+3.1%).
3. **Stakes (0.5 to 3 minutes to tow a wreck home, 9 to 18 to give one up, and a way back on debt): right in layer 1, wrong below it.**
   - Giving up a Mole costs 11.5 minutes of digging in layer 1, and 8.4 in layer 2, which is too cheap. With its main parts bought again it is 30 and 22 minutes; only the first figure is held.
   - Towing a Prospector home costs 10.2 minutes and a Badger 5.4, both too dear.
   - A Prospector or a Badger does not come back on debt: a crew with no money has to earn the restore first.
4. **Choice (a warning): what guards the pod first is another game.** That build is ready for layer 2 after 6 minutes, where haul first and reach first take 22, and for layer 3 later than they are (75 against 54).
5. **Crew (a warning): the last waits longest at the start.** In a crew of four the first pod is ready for layer 2 after 18 minutes and the last after 32.
6. **Extras (reported): every upgrade takes 4 hours 40, and the tools 20 minutes more.** Of the parts, only the hull holds back layer 2 when it is not for sale. The drill and the fuel tank hold back layer 3, and the engine too layer 4.

**Tools and suits.** The tether, tow cable, bolt driver, hand drill and rock drill are bought once every upgrade is, so they delay no layer. Suits are bought as they come, cheapest first, and they do: left to the end, layer 3 would come after 90 minutes and not 140, and layer 4 after 165 and not 220.

**How each is measured:**

- **Ready** means that an average dive over the whole layer brings home at least half of what the layer's best pod would with nothing to hurt it, lands with 30% of the tank and wrecks at most one time in twenty. The last never decides it today: a pod that hauls enough wrecks less often than that.
- **Payoff** is the most an upgrade does in any layer where a build buys it, or alone on that layer's own pod. Haul is dollars a minute, reach how deep the pod gets and comes back on its tank, survival how many dives' harm the hull takes. An upgrade that does nothing is always a miss, whatever the range.
- **Stakes** count dollars, for one player in the layer's own pod. A crew of four on one account needs a quarter of the minutes. The time a tow takes is not in them.
- **Not measured, only stated:** sight, time on foot, tools, slag brick (the hopper), the breach crust (the brace) and lava past the next slab (coolant 3).

**Heat shield 3, more closely.** A dive in layer 3 opens lava about once on average, and twice in the worst tenth. Two openings burn 7 to 9 of the 24 bricks in a tier 2 rack. A pod trapped in lava for long would need more, and that is not in the model.

**The spoil hopper costs haul.** Its load is weight, and takes about 9% off what a Mole earns in layer 2.

## Danger

Counted by the same simulated pilots who count ore (`CaveOreSurveyTest`, `balance/cave-ore.txt`), for each zone. The top two zones have none but falls.

- **A gas pocket** takes 0.164 hull a metre of depth, less by the radiator and by a sounder that bleeds it: about 40 to 50 of a stock Mole's 100 at the bottom of layer 1. A sounder also lets the pilot step round three pockets in four.
- **Lava** takes 10 hull a second, less by the radiator. A liner holds it off while its bricks last, coolant puts it out, a shield burns bricks in place of hull. A bare pod sits in it for 2.6 seconds each time.
- **A fall** counts when nobody brakes, one in twenty. Falls in layer 4 end in water and take nothing.
- **A pilot goes home** with 40% of the hull left. A wreck is towed home with its hold and restored; the time and the money are in the dive.
- **Not in it:** the breach crust, creatures, spores, a leaking cab, lining by hand, and lava that flows in later from beyond the bore. Shafts already dug are taken as safe.

## The five things most out of line

1. **Weight ends almost every dive, so a bigger cargo bay does nothing.** This is physics and not a rule of the model. A pod's thrust is 0.16 at most and falls with its load, and gravity takes 0.08, so with half its engine's power in cargo it does not climb at all. For a stock engine that is about 10 light ores, and the first bay already has 15 slots. Each engine lifts a little more, for 4 to 6% more haul. No dive in the climb burns more than about 9 litres, so tanks 3 and 4 (22 and 30 litres) pay in reach alone.
2. **The top zone's caves fill the hold at once, with plain ore.** More than half of the zone is open cave, and a pilot passes an ore about every two blocks they fly. **Gold on the walls is not the cause:** it is under 2% of the ore there, and a pilot who takes the better half of what they see finishes a Mole in 31 minutes with it or without. Only the pickiest gain much. So rarer gold, option 1 of #2267, would not slow the start.
3. **Going down inside layer 1 pays less, not more.** With the same pod a minute earns about $205 in the top zone, $155 in Stone Benches and $115 in Deep Claim, where gas and lava start. The deeper zones have few caves.
4. **The layers pay in jumps.** A player who buys everything earns about $170 a minute in layer 1, $330 in layer 2, $500 in layer 3 and $2,100 in layer 4.
5. **Running costs hardly count where nothing hurts.** In the top zone fuel and repairs come to about 2% of the haul, in Deep Claim to almost a third. Fuel limits a dive by its litres, never by its price.

Also: the parts from $23,750 up are in the price list and no built pod takes them, but for the fourth radiator.

## How close it is to real play

One playtest was timed (2026-12-22, `/deepcharter rampup`). The model runs it without the tow job and at that day's prices for parts and layer 1's ores.

| Mark | Played | Model |
|---|---|---|
| From reaching layer 1 to the first sale | 2:21 | 2:18 |
| Money for "all the upgrades", $3,350, at about 14:30 | yes | one player has earned $2,824 by then, a crew of four $3,699 for its first pod |

- **The first row proves nothing:** the 8 seconds a pilot spends on each ore were chosen to land near it. The test allows 25%.
- **The second was not fitted.** The playtest did not say how many shared the account, so the price has to lie between the two sums, with no slack. "All the upgrades" is read as the five main tracks at tier 2, the best a Mole takes, and the scanner.
- One timed session is thin. The marks of the next playtest should go into the same test.

## What it assumes

Each judgment is a line of `Assumption`, with its reason. The snapshot's `assumption` lines say how far the climb moves when one is a third off. **Worth measuring in play** (`tools/playlog.py` reads what a session logged), the most telling first:

- ores in sight for each one taken (2): about 30%;
- seconds in lava each time a bore opens some (2.6, from the bore bot), the share of ore in a bore's path that is kept (0.7), blasting charges a dive (1), and the haul that counts as ready (half): about 20% each.

**How picky a pilot is** cannot be told from outside, so here is the whole range. Being picky pays, up to a point: past one in eight the tank ends the dive.

| Takes one ore in | 1 | 2 | 3 | 4 | 6 | 8 | 10 | 15 |
|---|---|---|---|---|---|---|---|---|
| A Mole's best parts, minutes | 47 | 31 | 28 | 28 | 25 | 25 | 25 | 28 |
| The same with no gold on walls | 37 | 31 | 31 | 28 | 29 | 29 | 29 | 42 |

A few minutes up or down there is only which landing a purchase falls on.

**Luck** moves a charter by about one dive either way. Rolled ore by ore for 200 charters who stay in layer 1, a Mole has its best parts in 28 to 33 minutes for eight in ten of them.

It also assumes that a player:

- buys the cheapest thing their pod can use, as soon as they can pay;
- works a layer from the top down, and goes a layer deeper once their pod is ready for it, or once nothing is left to buy that could make it so;
- builds the outpost on layer 1's floor for layers 2 and 3, and one on layer 3's floor for layer 4, and flies home to shop;
- finds the Prospector and the Badger with their catalysts, which lie at the wrecks;
- flies the tow job's wreck home after their second dive;
- in a crew, flies a pod each, and fits out one pod first.

**What it cannot know:** skill, getting lost, building, crafting, talking, dying, and time spent looking around. All of these make real play slower. Read a figure as "about this, for someone who only digs", and the snapshot's brackets as a pilot a third quicker or slower.

**Left out, with the reason.** The rule of each is in `test/support/balance/Rules.java`, and `balance/limits.txt` says how much may be left out ([ADR 0229](../adr/0229-every-price-is-a-registered-entry-and-the-balance-model-has-to-place-it.md)):

- The First Colony vault's $2,250: it needs six different relics, and few crews finish the set before they leave layer 2.
- What is used up by choice (nanobots, explosives, teleporters), a repaint, and the pads of layer 3 on.
- The flight back through a cave to the shaft. A pilot who went far into one has it to do.
- What the opening gives: the ore of the road's vein, which pays the first repair and the first scanner before layer 1 is reached (#2193). The model's pilots start with nothing and buy the scanner after their first dive.
- Giving up a wreck: in the climb every wreck is towed home.
- What is planned and not built: layers 5 to 8 and their ores, the Hauler, the Crawler, the Behemoth, the scanner map's add-ons (#2264).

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

## What dearer parts would do

Three curves were offered on 2026-12-23. The user liked C, and then found that one curve is too narrow a thing to aim at: a longer way to 100% is fine, and what counts is when a player is ready for the next layer and whether each upgrade is worth having. So none of these is a target. They stay as a measure of how far prices reach. Each has layer 1's parts, all but the first scanner, at that many times their price, and nothing else changed.

| | Today | A: 1.4 times | B: 2 times | C: 4 times |
|---|---|---|---|---|
| Ready for layer 2, buying everything | 31 min | 37 min | 54 min | 1 h 55 |
| Upgrades and dives in layer 1 | 16 in 8 | 15 in 10 | 15 in 15 | 15 in 32 |
| Most dives in a row with nothing bought | 0 | 0 | 1 | 4 |
| Ready for layer 2, straight down | 22 min | 26 min | 37 min | 1 h 6 |
| Prospector, buying everything | 2 h 20 | 2 h 31 | 2 h 48 | 3 h 51 |
| Prospector, straight down | 30 min | 38 min | 49 min | 1 h 22 |
| The last of a crew of four ready for layer 2 | 32 min | 49 min | 1 h 17 | 2 h 47 |

**What would move the curve,** for #2267: prices do, almost in proportion. Rarer gold on walls hardly does (point 2). Fewer ores on the top zone's walls would, but it changes how the caves feel. An engine that carries more would speed everyone up, so points 1 and 2 have to be settled together.
