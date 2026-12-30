# Mechanics design log

Mechanics invented under the creative liberty of the `designing-mechanics` skill. One short section each.

**"Runs" in this log.** Until #2294 prices were counted in "runs": a short bore worth $123 net in layer 1 and $452 in layer 2. A run was never a whole dive. In the model that holds the balance now ([balance.md](balance.md), [ADR 0222](../adr/0222-the-balance-is-a-model-of-the-games-own-values-with-its-answer-committed.md)) a layer 1 run is about a quarter of a dive and a layer 2 run a little under half. The sections below keep the figures of their time, and the tests they name now count in dives or minutes. A section's figures are history, of the issue or PR its heading names, unless a figure's hidden comment names a line of `balance/snapshot.txt` ([balance.md](balance.md)).

**Prices and part sizes in this log are of their time too.** [What upgrades do and cost](#what-upgrades-do-and-cost-2267) has the ones #2267 set, and `balance/snapshot.txt` always has today's.

## What upgrades do and cost (#2267)

**Problem.** The balance model found four parts that did nothing and five too weak to feel. Weight was the cause: a stock engine cannot climb with more than about 10 light ores, so a 25-slot bay stayed over half empty, and each engine tier lifted only 7% more. The user agreed to the values below (2026-12-24), from a page of before and after. The table is that agreement; today's values are the snapshot's `part` and `upgrade` lines.

| Part | Tier 0 to 4 | Price, tier 1 to 4 |
|---|---|---|
| Cargo bay | 7, 10, 14, 20, 28 slots | $200, $1,600, $3,500, $12,000 |
| Engine, lift against stock | 1, 1.3, 1.8, 2.4, 3.2 | $600, $1,400, $4,500, $15,000 |
| Drill, speed against stock | 1, 1.4, 2, 2.65, 3.7 | $400, $1,300, $4,000, $13,000 |
| Fuel tank | 10, 13, 17, 25, 36 L | $500, $1,100, $3,800, $12,000 |
| Hull | 100, 180, 350, 750, 1,400 | $500, $1,000, $4,200, $14,000 |
| Radiator | as before | $1,000, $2,500, $6,000, $24,000 |

- **The bay and the engine take turns.** With the engine of its own tier a bay just fills in layers 1 and 2, so each one bought makes the other worth buying. A bay bought before its engine adds almost nothing.
- **From tier 3 the bay's frame bears part of the ore's weight:** 15% at tier 3, 30% at tier 4. Deep ore weighs three to six times as much as Ironium, so no pod fills a big bay with it, and more slots alone gave nothing. Only what is in the hold counts, not packs, spoil or a towed pod.
- **An engine's speed has a table of its own,** as before: 7% faster a tier. One table for both would drive a tier 4 pod three times as fast.
- **The top heat shield soaks half of a gas blast** with the same bricks, since a tier 2 rack already outlasts the lava of a dive in layer 3.
- **Drills 3 and 4 dig 6% faster** than before (user, 2026-12-24). The stock drill and tiers 1 and 2 are as they were.
- **Finds follow the dives:** relics $800 and the first colony's payroll $3,400. Fossils stay at $2,300 (A), still two fifths of a dive: they are so common in layer 3's walls that a dearer one lifts the layer's whole income, and giving up a wreck there would get too cheap. The items a dive uses up follow too, held to a share of a dive by `EconomyAffordabilityTest`.
- **A pod from before keeps all it has.** A hold with more in it than its bay now takes shows all of it, sells it and hands it out, and takes nothing, not even onto a stack, until it fits. The pod screen, the objective line, a line on boarding and one for each thing the drill loses say what the bay takes, what it holds and how many stacks have to go (`PodCargo.overLine`). Hull points and the fuel gauge stay as saved. No tank or hull got smaller (`PartRetuneTest`).

**Trade-off.** Fuller pods stay down longer, so with only the main parts more deep dives turn back for the hull's sake. That is what radiators, sounders and shields are for, and `balance/snapshot.txt` shows it on each `dive` line.

**Knobs.** `UpgradeTuning` (tiers, `engineSpeeds`, `oreWeightShares`), `PodHeatShieldTuning.Tier.gasShare`, `FindKind`, `FindSetTuning.vaultPayroll`.

## Cicatrium pacing (issue 209)

**Superseded by [Restore costs](#restore-costs-1609-1679-user-decisions) (#1679).** The Prospector restore cost $1,390 and 3 Cicatrium. Cicatrium sits only in Shift Change (0.02% per block) and Prospector's Run (0.06%), so 3 took about 50 runs of the deepest zone, and the Company advanced each charter the first 3 against its contract: spent once per charter, never put in a pack, shown as one line under the console's restore prices. At the friends playtest the advance was missed and the crew read Cicatrium as an impossible prerequisite. #1679 took Cicatrium and the advance out of the restore. The rejected alternatives still hold for any later catalyst: a rate that pays out in a few runs makes the ore the best sale (3 in 4 runs needed 13 times the deepest zone's rate), and a cheaper restore makes the catalyst a trinket.

## Restore costs (#1609, #1679, user decisions)

**Problem.** Two playtest findings. A crew that lost its only Mole in layer 1 could not restore it, because the restore took a layer 2 ore (#1609; #1634 had already made the Mole restore money-only in code, this pins it with tests and text). The Prospector restore's Cicatrium read as impossible, the Company advance went unnoticed, and the user asked for an expensive restore that takes Einsteinium instead (#1679).

**The prices (user decisions, 2026-11-27 and 2026-11-28).** Since #2419 they are for a wreck that a crew finds; one it had is [priced by depth](#what-losing-a-pod-costs-2419-user-decision).
- A Mole wreck restores for $100 and no catalyst. SPEC section 4: every chassis after the Mole needs a rare material. A Mole restore never refuses for ore, and the refusal names a catalyst only for a chassis that has one.
- A Prospector wreck restores for $2,500 and 1 Einsteinium: no Company advance, no Cicatrium. Read as one Einsteinium a restore; a later chassis gets its own catalyst and price when it is built.
- Against income (`EconomyAffordabilityTest`): a layer 2 run of a Mole with tier 2 parts nets about $452, so $2,500 is 5.5 runs, inside the 3 to 6 run band for the onboarding's last buy (it was 3.1 runs at $1,390).

**Where the Einsteinium comes from (A).** Einsteinium is in Prospector's Run only (0.0082% per block), so a Mole run there finds about 0.011 of one: one in about 91 runs, more than ten times the money's wait. The user's amount is one, so the amount cannot close that gap, and a rate ten times higher makes Einsteinium ($2,000) the best sale in layer 2. So there are two sources:
- **Free, once per wreck:** every wreck site's locker holds exactly one Einsteinium (`loot_table/chests/wreck_locker.json`), beside its Prospector. The crew that reaches a wreck has reached its catalyst, and the handbook's Recovering Company Property says to take it before towing. The objection that killed a world source for Cicatrium (one per world, so only the first charter gets it) does not apply: there is one Einsteinium per wreck, and a wreck is as scarce as its locker.
- **Bought, any time (orchestrator decision in review, A):** the repair station sells one Einsteinium for $3,000 (`HangarTuning.Catalyst.price`, `CatalystShop`). It covers what the locker cannot: a second restore of a Prospector that wrecked again, a locker whose Einsteinium was sold or looted, and a world whose wreck lockers were opened before this change (they rolled no Einsteinium). Nobody is ever locked out of a restore by the ore, only priced.

**Trade-offs.**
- A locker's Einsteinium sells for $2,000 at the colony ($1,600 at an outpost), the best single sale in a bay. That stays: the station's $3,000 is above it (the `Catalyst` record refuses a price at or under the ore's value), so selling the locker's one and buying it back loses at least $1,000. A crew that sells it has chosen money over that bay's free restore.
- A restore with a bought Einsteinium costs $5,500, about 12 layer 2 runs. That is the price of having sold or spent the free one.
- Cicatrium has no use but sale now, and since #1445 it is the dearest ore ([Ore prices and their order](#ore-prices-and-their-order-1445-user-decision)). It stays in the ore tables for SPEC's later catalysts (every couple of component tiers).
- Saved hangars keep an `advanced` list from before; it is ignored on load and dropped on the next save (a GameTest pins it).

**What the player is told.** The console lists every restore's price ("RESTORE PRICES: MOLE $100, PROSPECTOR $2,500 AND 1 EINSTEINIUM, BADGER $8,000 AND 1 FERMIUM, HAULER $25,000 AND 1 LYMPHIUM"). A refusal short of the ore names where the wreck's own free one lies ("Need 1 Einsteinium from her bay's locker or the repair station"; for a Badger, "Need 1 Fermium from her shrine or the repair station" until a charter has had one, and "from layer 3's rock" after that); short of the money and the ore together, one line names both ("Need $2,500 and 1 Einsteinium (her bay's locker has one)"; "Need $8,000 and 1 Fermium (her shrine holds one)", and "(dug in layer 3)" after that). Each fits the action bar with its widest arguments (`ActionBarFitClientTest`). The confirmation names what it took ("Wreck restored for $2,500 and 1 Einsteinium").

**Knobs.** `HangarTuning.RestoreCost` (money, an optional `Catalyst` of ore, count and the station's price, the transmission). The locker's Einsteinium pool in `wreck_locker.json`. `LootTableDropsTest` fails if the locker's Einsteinium stops matching the Prospector restore's catalyst; `EconomyAffordabilityTest` if the station's price falls to the ore's value.

**Open questions.**
- Is $2,500 at the top of the band right once layer 2 incomes are retuned? It moves with the run's net.

## Ore prices and their order (#1445, user decision)

**Problem.** Playtesters asked for the ore processor's prices in price order; the screen listed them in `OreType` declaration order, which put Cicatrium ($1,500) under Einsteinium ($2,000). The user decided Cicatrium is the most valuable ore.

**Decision.**
- The processor lists ores dearest first, both the price column and the WITHDRAW ORE list. Dearest first because the eye lands on the top row and the ore a crew hunts for is the dear one; the cheap ores are the ones nobody reads a price for. The order is `OreType.byPrice()`, sorted from the values at class load (a tie keeps declaration order), so a price change reorders the list with no hand-kept order to forget. The enum's declaration order is unchanged: it is the network ordinal and the order the registry, scanner, tints and handbook sheets use, and none of those read as a price list.
- Cicatrium sells for **$2,500** at the colony ($2,000 at an outpost). Since #1679 it is no catalyst, so the choice it offers is not sell-or-keep but where to spend a windfall: one find is the Prospector restore's money ($2,500, 5.5 runs of a Mole with tier 2 parts), or a bought Einsteinium ($3,000) less $500.
- At mass 2 it is by far the best haul per unit of engine power ($1,250, against Einsteinium's $500).

**Measured (`EconomyAffordabilityTest`).** A layer 2 run of a Mole with tier 2 parts in Prospector's Run finds 0.081 Cicatrium (one in about 12 runs): $202 if sold, against $526 of other ore, so 38% of the run's income, under the 50% stop that keeps the rare find from becoming the main income. One find is worth about 4.75 such runs. In Shift Change (0.02%) it adds about an eighth; in layer 3's zones (0.08% to 0.12%) about a quarter to a third of the ore's value per block. `EarlyRunModel` keeps Cicatrium out of a run's net, so every price band still measures the steady haul. A crew that sells its Cicatrium therefore earns about 1.38 times the modelled net in Prospector's Run and reaches that zone's price bands up to about a quarter sooner than the bands state (1 / 1.38 is 0.72 of the runs). That is accepted as the windfall's intent (orchestrator decision in review): it pays only a crew that digs the deepest layer 2 zone, it comes in lumps one find in about 12 runs, not as a steady rate, and the bands still hold for a crew that never finds one.

**Why the stop stays at half.** `CICATRIUM_SALE_SHARE` (0.5) is where a seller would earn 1.5 times the net and reach the bands a third sooner. Past that the rare find stops being a bonus beside the ore and becomes the reason to dig, and every band that counts runs would need a second, Cicatrium-inclusive column. Today's 38% leaves room for a retune of the price or the rate before that line.

**Rejected.** $5,000 or more, a step like the original's ladder: one find would be 11 runs and its expected sale about three quarters of a layer 2 run's income, which moves every band that counts in runs. Just over $2,000: "most valuable" by a rounding error, and no windfall.

**Knobs.** `OreType.CICATRIUM` value. `EconomyAffordabilityTest.CICATRIUM_SALE_SHARE` (0.5) caps it; the same test fails if another ore of layers 1 and 2 sells for as much or if one find stops paying for a Prospector restore.

**Since #1685** the ladder runs on past Einsteinium, and Fermium and Mendelevium (layer 3) sell for more than Cicatrium, which keeps its price: it is the dearest ore above layer 3, and the test holds it to that. Prospector's Run now nets $542 a Mole run (it drops Ironium and gains Cobaltium), so the Cicatrium share is 39%.

## The ore ladder (#1685, ADR 0143)

**Problem.** The ladder stopped at Einsteinium, which players already find in layer 2 (user decision, 2026-11-28): layer 3 paid in the same ores as layer 2, and a deep hold was full of Ironium. Ores are the steady income; finds (#1659) are lump money and a collection, and crates (#1653) hold what money cannot buy.

**The ladder (user decisions, 2026-12-04).** Two new sale ores a layer: one in the middle zone and one at the floor (in the four-zone layers 4 and 7, the third zone and the floor). Each price is about 1.6 times the one below; Amazonite, the last, jumps 2x as the jackpot. Einsteinium's line goes on with real heavy elements, and layer 5 has the gems. Layer 8 gets no new sale ore. Cicatrium stays as it is.

| Layer | Zone | Ore | Price | Mass | Status |
|---|---|---|---|---|---|
| 1 | Topsoil Claims | Ironium | 30 | 1 | built |
| 1 | Topsoil Claims | Bronzium | 60 | 1 | built |
| 1 | Stone Benches | Silverium | 100 | 1 | built |
| 1 | Stone Benches | Goldium | 250 | 2 | built |
| 1 | Deep Claim | Platinium | 750 | 3 | built |
| 2 | Shift Change | Cobaltium | 1,200 | 3 | built |
| 2 | Prospector's Run | Einsteinium | 2,000 | 4 | built |
| 2 | Shift Change down | Cicatrium | 2,500 | 2 | built |
| 3 | Spore Fields | Fermium | 3,200 | 4 | built |
| 3 | the Quiet | Mendelevium | 5,000 | 5 | built |
| 4 | Black Water | Nobelium | 8,000 | 5 | built |
| 4 | the Basin | Lawrencium | 12,500 | 6 | built |
| 5 | Singing Halls | Emerald | 20,000 | 6 | built |
| 5 | the Switchboard | Ruby | 32,000 | 7 | built |
| 6 | the Arteries | Rutherfordium | 50,000 | 8 | built |
| 6 | Checkpoint | Dubnium | 80,000 | 9 | built |
| 7 | the Watching Wall | Seaborgium | 125,000 | 10 | with layer 7 |
| 7 | Floor of Bones | Amazonite | 250,000 | 12 | with layer 7 |

The zone is where an ore first places. The looks of all of them are approved; the later layers' wait in [ore-looks/](ore-looks/README.md). Amazonite is a cluster of turquoise octahedra (option B, the user's pick).

**The sliding window.** Each zone holds 6 to 7 sale ores (Cicatrium counted), so the cheapest thin out with depth. Layer 1 and the Upper Levels hold every ore that exists at their depth, 4 or 5, which is the window's ceiling there: the window is held to 6 or 7 from Shift Change down, and to at most 7 everywhere. Built today:

| Zone | Sale ores |
|---|---|
| Topsoil Claims, Stone Benches | Ironium to Goldium |
| Deep Claim, Upper Levels | Ironium to Platinium |
| Shift Change | Ironium to Cobaltium, Cicatrium |
| Prospector's Run | Bronzium to Einsteinium, Cicatrium |
| the Garden | Bronzium to Einsteinium, Cicatrium |
| the Spore Fields | Silverium to Fermium, Cicatrium |
| the Quiet | Goldium to Mendelevium, Cicatrium |
| the Seep | Goldium to Mendelevium, Cicatrium |
| the Drowned Road | Platinium to Mendelevium, Cicatrium |
| Black Water | Platinium to Nobelium, Cicatrium |
| the Basin | Einsteinium to Lawrencium, Cicatrium |

A dropped ore's chance is not handed on: the zone's rock simply holds less of the cheap ore, and the deep zone's haul is dearer per ore and lighter in count.

**Placement (A).** The original's ores keep ADR 0015's chances, from the original's rows, but for layer 1's Ironium, Bronzium, Silverium and Goldium ([ADR 0251](../adr/0251-each-zone-of-layer-1-pays-better-than-the-one-above-it.md)). A new ore takes its chance in a zone from its neighbours there: the geometric mean of the ore below it and the original's ore above it, or half the ore below where nothing above it places (its home zone, the top of the window). So below layer 1 a new ore is always rarer than the cheaper one it takes its chance from: Cobaltium is 0.025% of a block in Shift Change, 0.027% in Prospector's Run, 0.094% in the Garden and the Spore Fields and 0.23% in the Quiet; Fermium 0.019% in the Spore Fields and 0.049% in the Quiet; Mendelevium 0.024% in the Quiet. `OrePlacementTest` holds every fill to the rule and counts the window in the world.

**The layer 3 bound, until #2294.** No test holds this any more: what a dive in each zone earns, and when each tier 4 part comes, are lines of `balance/snapshot.txt` ([balance.md](balance.md)), so a retune shows there. The rule layer 2 uses for its tier 3s: a tier 4 part ($5,000) takes at most 4 layer 3 runs of a Prospector with tier 3 parts, from the outpost on the layer 1 floor (the pod drives down layer 2's shaft, bores layer 3 and climbs back; layer 2's floor takes no kit, #1063). Measured: 3 runs in the Garden ($1,829 a run), 3 in the Spore Fields ($1,933) and 2 in the Quiet ($3,367); each zone was pinned at its measured count as a floor, so that a retune that doubled layer 3's income failed. #1856's rule holds: every cost stays reachable from the layers above it, because no part, restore or recipe asks for a new ore.

**Looks.** Every ore has a shape of its own ([ores.md](ores.md)); value reads in the art, ore pixels and glints rising with price. The scanner draws a flat mark of the ore's colour in cells under 6 screen pixels (`oreMarkBelowPixels`, 4 before), where the shrunk texture under the ore lift washed every ore out.

**The processor's price list.** It lists every ore of the ladder, dearest first. With layers 1 to 3's ten ores the lines sat in the right column at the default window, at the font's own pitch, with the work order heading and its pager under them, clear of the bottom row (#1685); layer 4's two more (#2162) do not fit there, so from layer 4 on the default window shows PRICES. The left column keeps its standard width, narrowed only as far as the right column needs and no narrower than its own widest label. Where the list does not fit there (the smallest GUI, a notice line taking the room, or the twelve ores since layer 4), a PRICES button takes its place and opens the list as a sheet of its own, in as many columns as the width holds, each as wide as its own longest line, with BACK (A, #1885, #2717). `OreProcessorScreen.layoutFits`, checked by `OreProcessorClientTest` at the default window, GUI scale 4 and 320 x 240, fails when a label outgrows its button, a price the right column, or the heading the room above the bottom row.

**Trade-offs.** A deep hold is worth more per ore and fills more slowly: the Quiet's run carries 6 ores where the Garden's carries 11. The new ores are heavy (mass 3 to 5), so a full bay of them slows the climb as Einsteinium does.

**Knobs.** `OreType` values and masses; the fill JSONs (`fill_<zone>.json`), whose new-ore chances follow the rule above; `OrePlacementTest.WINDOW_MAX` and `WINDOW_MIN`. A jump in a zone's income shows on its `dive` line in `balance/snapshot.txt`.

**Open.** The layers 5 to 7 ores ship with their layers, each with the same rule. Layer 4's shipped with it (#2162); its income is in `balance/snapshot.txt` too. Catalysts are out of this bundle.

## Finds (#1659)

**Problem.** Playtesters asked for good things in the rock that stand out on the scanner, so that boring sideways pays (user decision, 2026-11-27; examples: fossil bones, relics, caves of crates). A straight bore never leaves its 2-block column, and ore alone gives no reason to. Ores are the steady income; a find is lump money and a piece of a collection (#1878); crates (#1653) hold what money cannot buy.

**The finds (user decisions, 2026-12-04).** One kind per layer: claim-era tools in layer 1, first-colony relics in layer 2, fossils in layer 3; each later layer brings its own. Each kind has six finds, the parts of what its set builds at the colony (#1878):

| Layer | Kind | Finds | Colony price | Outpost price | Mass |
|---|---|---|---|---|---|
| 1 | Claim-era tools | Rig Tripod Legs, Rig Crank Wheel, Rig Drill Rod, Star Drill Bit, Claim Lantern, Claim Stake | $125 | $100 | 3 (Platinium's) |
| 2 | First-colony relics | Headframe Leg, Headframe Brace, Winding Wheel, Cable Drum, Pit Bell, Colony Nameplate | $800 | $640 | 4 (Einsteinium's) |
| 3 | Fossils | Fossil Skull, Neck, Ribcage, Forelimbs, Hind Limbs, Tail | $2,300 | $1,840 | 5 (Mendelevium's) |

**A find is cargo with mass.** It sells at a terminal (the ore processor at the colony, or an outpost's sell terminal at the outpost's share, 80%) for about one run's net income at its layer, priced at the terminal where that layer's runs end (A, #1883 review): layer 1's runs start and sell at the colony, layer 2's and 3's at the outpost on the layer 1 floor. `FindsTest` holds each to a share of a dive now (0.22 to 0.35 of one in layer 1, 0.34 to 0.53 in layer 2, 0.66 to 1.04 in layer 3). That is the old band of 0.8 to 1.25 of the run that prices were set by: a stock Mole in layer 1 from the colony ($123 net; a find $125 there), a Mole with tier 2 parts in layer 2 from the outpost ($452; a relic $448 there), a Prospector with tier 3 parts in layer 3 from the outpost ($1,829; a fossil $1,840 there). The colony pays more, as it does for ore. A detour to one pays like an extra run. It weighs what its layer's dearest ore does, so it costs that much hold space and lift. The processor's SELL ALL POD CARGO and SELL ALL CARRIED CARGO sell finds with the ore, and say how many. Its price list shows ore only: a find's prices are on its tooltip and on the tier 3 scanner. WITHDRAW ORE moves ore only; a find stays in the hold until it is sold, or taken out on the pod screen. A Tally takes ore only, so it leaves finds alone, and a wreck's salvage hands a find over with the rest of the hold.

**Placement (A).** A find block (Buried Tools, Buried Relic, Fossil Bed) is an ore block that sits in its host rock, placed by the zone fill from its ore list, in every zone of its layer. Each zone's chance is set so about one find lies in what a run's tier 2 scanner sweeps (its 49 columns by its 41 rows plus the run's slabs), counting only the rock: cave and shaft air hold none. Measured in the world in every zone (`OrePlacementTest`, 0.7 to 1.5 a run, so halving or doubling a chance fails); the deep zones of layer 3 are mostly cavern, so their chance per block of rock is the highest. Drilled, a find goes to the hold as an ore does, one of its kind's six at random; a full hold loses it, and the pilot is told which find was lost. Broken by hand, it drops one. Finds are not one of a kind: another shaft turns up another, and duplicates happen. A duplicate sells like any find.

**Away from the shaft: a stated deviation.** The issue asks for finds "always away from the shaft". A shaft a pilot bores cannot be known when the rock is made, so finds roll per block of rock, as ore does, and a run's own straight bore crosses some. Measured (`OrePlacementTest`, logged per zone): a run's 2 x 2 bore crosses about 0.02 finds in layer 1, 0.04 to 0.05 in layer 2 and 0.04 in layer 3, that is 2 to 5% of the finds in its scanner reach, so one run in 20 to 45 meets a find without a detour. What the game itself cuts is cleared (`FindClearance`): no find is left within 2 blocks of a claim shaft, an outpost's hall or the Conduit; one there goes back to its rock.

**The scanner.** Tier 1 shows a find as the rock it sits in. Tier 2, the first one bought, glints at it: the host rock under a strong violet tint and a white frame, a hue no ore has, "Something's here" in the full view. Tier 3 names the kind: the find block drawn as an ore is, framed, with its kind's name in the full view, and under the pointer's line what it pays at the colony and at an outpost, and its mass. Under 6 px a glint is a flat white mark and a named find a flat mark in its kind's colour; `test_scanner_marks` keeps every find and ore mark apart. The handbook's Seeing Below is the scanner's legend: "A tier 2 scanner glints at finds buried in the rock, and a tier 3 names them". This gives the first scanner purchase a reason, and the next a choice of which detour pays. `ScannerTuning.findGlintTier` (2) and `findKindTier` (3).

**Trade-offs.** A detour costs the fuel and minutes of a sideways bore, and a find takes the hold slot and lift of a dear ore. Selling now pays a run's worth; keeping it fills a set (#1878).

**Knobs.** `FindKind` prices and masses; the find chances in the fill JSONs; `FindClearance.BLOCKS`; `ScannerTuning.findGlintTier` and `findKindTier`; the theme's `findGlintTintColor`, `findGlintColor` and the kind marks.

**Open.** The later layers' kinds come with their layers. Crate caves (#1653) and survey slips mark finds too, and the find sets (#1878) give them a use besides the sale.

## Crate caves and survey slips (#1653)

**Problem.** A playtester in a large cave near layer 1's floor asked for deep caves to hold different crates from the surface ones, so exploring a cave pays (user decision, 2026-11-27). Ores are the steady income and finds lump money; crates hold what money cannot buy (user decisions, 2026-12-04).

**Crate caves (A).** A crate cave is a small cave, 7 to 9 blocks across and 5 high in layers 1 and 2 (5 to 7 across and 3 high in layer 3), carved only where all its box and a block round it are solid ground: the layer's rock and what the zone fill put in it, never air, a flowing fluid or a placed block. So it never opens onto a shaft or another cave, and stays sealed until a pod bores to it; lava and gas the fill left in its shell are sealed to rock first. The Conduit's line is saved data, which a worldgen thread must not read, so the feature keeps no clearance from it; the Conduit lays its casing when the chunk loads, after worldgen. That load first fills every part of a crate cave in the casing or its wall (the casing and the 2 blocks round it, the finds' clearance) with the layer's rock (#1899), as it turns finds there back into rock, so a crate cave never touches the casing or its ring: a cave on the axis is filled through the ring, and one beside it keeps the part beyond the ring and the crates there. Nothing records a cave, so the load tells one by its shape: a hollow of air and crates, face to face, that holds a cave crate, fits the largest cave's box (9 x 7 x 9, the most that fits a chunk inside the 3 blocks a cave keeps from its sides) and keeps those 3 blocks from its chunk's sides. Any other hollow is left alone. `ConduitCrateCaveTest` fills the largest cave on the casing's axis and a small one beside it, and leaves a hollow with no crate, a tunnel to the chunk's side, one that stops inside the 3 blocks a cave keeps from it, one wider than a cave, a bore taller than one and a cave opened onto a shaft. A world made before #1899 can keep a cave by the casing that the casing already emptied of its crates, or that a pilot opened onto a bore taller or wider than a cave; a cave opened by a short tunnel that was then closed behind it still fits the box, and its next load fills its part in the ring, crates included. Two or three deep crates stand on its floor. One feature (`crate_caves`) serves every layer, listed last in decoration step 10, so no feature already there is reseeded (`CampaignDecorationStepsTest`). Half the chunks of layers 1 and 2 try for one, up to 4 places each; layer 3, mostly cavern (20 to 28% rock), tries each zone apart, with more places, so the Garden and the Spore Fields hold caves too. Measured in the campaign world (`OrePlacementTest`, 36 chunks a zone): Topsoil Claims 6 deep crates, Stone Benches 13, Deep Claim 20, Upper Levels 16, Shift Change 14, Prospector's Run 17, the Garden 11, the Spore Fields 14, the Quiet 27, the Seep 21, the Drowned Road 21, Black Water 17, the Basin 23. At two or three crates a cave, that is a cave in every 4 to 15 chunks of layers 1 and 2, and one in every 3 to 8 of layer 3. A cave's air keeps 3 blocks from its chunk's sides, past layer 3's lining and seals, so a neighbour chunk reads the same rock whichever generates first; each cave entry draws its own random from the world seed and the chunk, so a cost window carves the caves the whole world does. Layer 3's caves are cut after the hollows' lining, so their walls are plain basalt, not columns: a sealed room, not a cavern. The scanner glints at its crates from tier 2 in a glint of their own (pale cyan, framed in the same cyan as the crate cave's mark, "A hollow in the rock"), not the find's violet in white, and names it "Crate cave" from tier 3; the cave itself reads as open space at every tier.

**What a deep crate holds**, from its layer's table (`loot_table/crates/deep_layer_<n>.json`), so value scales by layer:

| | Layer 1 | Layer 2 | Layer 3 | Layer 4 |
|---|---|---|---|---|
| Filler (2 to 3 rolls) | scrap, cloth, flares, blasting charges, a ration | scrap, redstone, flares, blasting and shaped charges, nanobots | scrap, air canisters, shaped charges, nanobots, decoys, bolts | as layer 3 |
| Survey slip | 35% | 40% | 45% | 50% |
| A free part unit at the layer's tier, named for it ("Drill Unit, Tier 2") | 6%, tier 1 | 8%, tier 2 | 10%, tier 3 | 12%, tier 3 (the units stop there) |
| A wax cylinder | 8% | 8% | 8% | 8% |

The cylinder share is flat on purpose: a recording is lore, not value, so a deeper crate pays in units and slips, not in songs.

A crate is worth opening before any scanner: a slip works at every tier.

**Survey slips.** Read (a right click), a slip marks the nearest find within 64 blocks along each axis that its reader's slips have not marked. That find then shows on the reader's scanner as the find it is, at any tier, until it is dug. The slip names the find's kind, not the find (the mark shows where), and says in chat how far and which way from the pod the reader rides (or the reader, on foot), as the scanner's ruler counts it and in the scanner's words: "Survey slip: Fossil. 30 M ahead, 2 M left, 12 M down. Your scanner shows it until it is dug." Ahead and behind follow the way the pod or the reader faces. It is used up. With no find in reach it says so on the action bar and is kept. The marks belong to the player who read the slip (`SurveyMarks`, kept on death, sent to that player alone), at most 16, since a mark lasts until its find is dug: at 16 a read is refused ("Your scanner holds 16 marks. Dig one, then read this. Kept.") and the slip kept. A dug find's mark is dropped when a slip is read, before the count: only marks in loaded chunks of the reader's level are checked, so a mark in another layer stays until its reader reads a slip there. The search reads only loaded chunks, and skips a chunk section whose palette holds no find.

**Tiered units (A).** "Free part units at the layer's tier": units were tier 1 only, so a unit now carries an optional `deepcharter:unit_tier`, which its tooltip shows ("Tier 2 unit: fits over a tier 1 part"). A tier 2 or 3 unit fits over a working part of the tier below it, within the chassis's cap, and trades that part in, as the terminal sells the tier. Fitted with nothing under it, it is refused as "Fit a tier 1 Drill part first: this unit goes over it"; above the cap, as "Tier 3 Drill part: fit it to a bigger chassis". A crate's unit is one of the drill, hull, engine, fuel tank, cargo bay or scanner, the tracks whose ladders reach tier 3, and its name carries its tier, so a tier 2 unit reads as one in a chest.

**The same tables underground.** The wreck locker (#1678's barrel, only in layer 2's wreck sites) holds its Einsteinium, its own cylinder in 30% of sites as before, and a layer 2 deep crate's roll in place of its old scrap, so a survey slip or a tier 2 unit can be in it, and now and then a second cylinder; #1678 adds the hold's best ([Prospector wreck sites](#prospector-wreck-sites-1678-a)). A salvage crate a claim shaft stands below the surface (layer 1's caches) carries its layer in a `cache` state and adds that layer's deep crate roll to its own; one on the surface, or one a player places, has cache 0 and does not, so a pressed crate set underground is no slip farm.

**Out of this bundle.** Catalysts and crate-only consumables. Notes stay placed in the world.

**Knobs.** The crate tables; `feature/crate_caves.json` (each layer's rows, size, crates, chance and tries); `SurveySlipItem.REACH`; `SurveyMarks.MAX`.

## Find sets (#1878)

**Problem.** A find (#1659) sells for about one run's net, so without anything else to do with one it is just lump money. The user's decision (2026-12-04, grilled with the orchestrator) makes each layer's six finds a set that a charter builds at the colony for a reward of that layer's kind, so "sell it now or keep it for the set" is a real choice.

**The plinth (user decisions).** A plinth is crafted (a bronzium cap on six slag bricks) and stands only on the colony's pad. Its first find chooses its set, and each charter has one plinth per set: a second plinth refuses that set's first find and says in chat where the charter's stands (a plinth the record names that is no plinth any more hands the set on to the new one). A find placed on it stays for good: it cannot come back out to sell, and a plinth with a find on it cannot be broken (explosions never move one). A duplicate is refused ("The set has its Pit Bell. Sell this one"). The collection belongs to the charter: any member's placed find counts for everyone, as a Note does, and another charter's plinth refuses yours. Saved in `FindSetData` (versioned), keyed by charter, so it survives a restart and a charter's dormancy; the plinth's block entity copies it and is put back from it when the two differ.

**What the plinth shows.** The trophy grows on top as one model, a part for each find placed, which cannot be taken apart. Before the set is whole the plaque on the front (a dark face in a brass rim, nearly the block's width) reads "???" and its count ("4 OF 6"), and nothing hints at what the build will be beyond the parts on it. Used with an empty hand it says the same. Completing the set plays a moment for 4 s: the rig's crank turns and its rod spins, the bell swings on the headframe, the skull's jaw settles shut, with a pit bell rung once and again (a sound of ours, `find_set.complete`). The plaque then reads the set's name: CLAIM No. 1, SHAFT No. 1, UNNAMED.

| Layer | Set | Builds | Size |
|---|---|---|---|
| 1 | Claim-era tools | a prospector's hand drill rig: tripod, crank wheel, rod and star bit, a lantern on a leg, the claim stake beside it | about 2 x 2 x 3 |
| 2 | First-colony relics | the pit bell on its headframe: two legs, the cross beam and braces, the winding wheel on top, the cable drum at its foot, the bell, the nameplate | about 3 x 3 x 3 (A: one block lower than the issue's "about 4", the most a block model reaches without splitting a leg in two) |
| 3 | Fossils | a skeleton laid tail to skull, never named | about 5.5 x 1 x 2 |

**What each set pays, switched on at once for every member.** Completing a set files its Note in every member's handbook, in the voice of whoever left the finds (Hal Brennan's rig, the banksman of Shaft No. 1, Roz's bones), ending with a line that says what the set now pays, and tells every member online.

- **Layer 1, a perk:** the charter's scanners glint at finds from tier 1, and look for them twice as far (`FindSetTuning.perkRangeFactor`): within twice the slice's reach ahead, behind, above and below, and within the bore's spread of the plane, a find is a white mark on the map, at its edge when it lies beyond what shows (A: the slice is a plane, so "range" is the slice's reach; a find a block beside the plane that the plane would miss is marked too). The perk's window is up to twenty times the plain slice's volume at tier 5, so it reads only the chunk sections whose palettes can hold a find and skips the rest unread (A: a bound on the scan, not on the window, so nothing is missed).
- **Layer 2, a hidden vault:** the first colony's vault appears 96 to 192 blocks across from the colony, halfway up layer 2, as a pink mark on the charter's scanners wherever it is. It is placed at run time, not by worldgen (no cost path): its place is chosen and saved at completion, in a chunk no other charter's vault holds (a roll that lands in one rolls again); its 5 x 4 x 5 room is sealed and carved when its chunk next loads, or within a second if it is loaded already, inside one chunk, and its light settled before the chunk is sent. A whole set with no vault (its completion could not make one) makes it the next time the pit bell is used or its plinth ticks. Its door opens once, for its own charter: the first colony's unpaid payroll, $2,250 into the account (A: a deposit rather than items to haul; five layer 2 runs of a Mole with tier 2 parts from the outpost, held by `FindSetsTest` to EarlyRunModel), and the colony strongbox, handed to whoever opens it. An opened vault leaves the scanner.
- **The colony strongbox** is a pod part (a track of its own, so it takes no shop part's place) with four locked slots on the pod screen. A Tally takes from the hold only, so it cannot reach them; a jettison, a terminal sale and a wreck's salvage take from the hold too. Their stacks weigh as cargo. When the pod wrecks, their contents go home to the owner charter instead of staying in the wreck: they wait at the charter's pit bell (the layer 2 plinth; use it with an empty hand to take them), and the members online are told; a written-off wreck sends them home the same way (where it cannot, the log names them). They are cargo to a teleport: a matter transmitter or a quantum teleporter drops them with the hold (SPEC section 11). A wreck scrapped at the hangar hands what its box kept to the scrapper with the hold. The hangar moves the part, not what is in it: the Move Parts line says the contents stay in the old pod. The slots take a stack only by a click (a shift-click from the pack never lands in them), Q dumps from them under the pod as from the hold, the MASS readout counts them, and they stay open while they still hold something after the part is moved or void, so nothing is stuck. The pod drill never bores a plinth that holds a find.
- **Layer 3, a unique part, the fossil sensor:** the whole set's plinth hands one to each member who uses it with an empty hand and carries none. Fitted beside the geophone (#1028), on a pod with a navigator seat as the geophone needs (a Mole refuses its unit for that cause), the geophone hears 20 blocks instead of 12 (`ListeningTuning.sensorRangeBlocks`, A: two thirds of the way to a ping's 24) and the scanner shows what it hears as teal marks, with the nearest one's kind and distance under the map ("DRIFTER 9 M"). Alone it does nothing. The geophone stays a normal shop part (CREATURES.md section 8).

**A way back from every loss.** The strongbox and the sensor are parts, so a wreck keeps them fitted and a towed-home, restored wreck has them again; the hangar moves them to a new pod as it moves every better part. A lost sensor is replaced at the plinth. A strongbox's contents never stay in a wreck.

**Trade-offs.** Each placed find is a run's worth not sold: a whole layer 2 set is about six runs kept back for a vault worth five plus the strongbox; a layer 3 set, six fossil runs, for a part.

**Knobs.** `FindSetTuning` (moment, perk factor, vault distance and payroll), `ListeningTuning.sensorRangeBlocks`, `PodStrongbox.SLOTS`, the theme's `plinth` area and the scanner's `vaultMarkColor`, `heardMarkColor` and `heardTextColor`; the part models are `tools/find_set_models.py`.

**Open.** The capstone for every set waits for layer 8 (#1879). The later layers' sets come with their layers.

## Lava and the bore (#231, #232, #288)

**Problem.** Lava floods a bore through layer rock. Deep Claim holds 1.25% lava per stone block (the data value now; the 1.67% in #231 is layer 2's Upper Levels), and a bore opens the cells beside it, so lava runs into the shaft. Pod damage is 10 hull per second (`lavaHullPerSecond`). Lava waits in the rock: the zone fill places no lava source where it would face air or growth below it or beside it (#1966), so at generation no cave the fill made has a still source on its wall, and lava a bore or a hand opens starts to flow within about 1.5 seconds (vanilla's lava delay, 30 ticks). A cave carved after the fill is sealed by its own carve: the crate cave turns lava in its shell to rock (#2028). `OpenedLavaFlowsTest` checks the fill in a chunk of layers 1 and 2. A throwaway probe of 24 chunks a layer put the lava this leaves out at 1.2% of the fill's lava in layer 1 and 1.5% in layer 2 (probed figures, not a test); layer 3's lining already sealed its cavern faces. A world generated before #1966 keeps its still cave-wall lava until something beside it changes.

**The pod shields its pilot (#288, A).** #231 measured that vanilla lava killed the seated pilot in about 2.6 seconds, long before the pod's hull mattered. That is instant death with no counterplay, so now the pod protects a seated pilot from lava, as it already does from gas.
- A pilot seated in a working pod takes no lava damage and none from the burning lava starts, and its fire is put out each tick. This is `LavaHazard.allowDamage`, which refuses `lava` and `on_fire` damage for a rider of a pod that is not a wreck.
- The hull takes the lava at the tuned rate instead: 10 hull per second, times the radiator factor. A stock Mole's 100 hull is 10 seconds in lava.
- A player outside a pod burns by vanilla's rules. So does the crew of a wreck.
- When the hull reaches 0 the pod is a wreck and its crew die with it (`CrewFate`), as for any other hull loss. The pilot's death is now the hull's, a few seconds after the first warning.
- The pod is fire-immune (its entity type is `fireImmune`), so it shows no flames and cannot light its rider. A dedicated, skinnable "hot hull" visual (a glow or heat shimmer) belongs to the lighting art issue (#248).
- A wreck in lava makes no burning flag and no sound.
- The cue. The pod flags `hullBurning` (synced) while lava touches it. The status HUD shows a line, "HULL BURNING", in the `podBurningColor` of `theme/hud.json`, and the pod hisses (`pod.hull_burning`, our own, every `lavaCueTicks` = 15 ticks). A pilot sees the hull number fall and has a few seconds to turn the pod out of the lava.

**The ladder (#232).** By hand: lining blocks placed from the seat. Then a liner upgrade that lines a ring every few slabs. Then a heat-shield hull track: it cuts the hull damage, and now it matters, because the hull is what lava takes. See the lava example in the `designing-mechanics` skill. Rung 3 is [the heat shield](#the-heat-shield-482-a). Rung 4, a warning when lava reaches the shaft behind the pod, is [the lava watch](#the-lava-watch-454-a).

### Lava vs. a straight bore: measured

#231 and #288. `LavaBoreTest` bores 100 columns of layer 1 side by side, from the top of the rock (about y 150 to 170) to the breach into layer 2. The pod is a stock Mole with a tier 1 scanner. It uses the real drill, fuel, hull, lava and breach code over real worldgen. The pilot is a bot that holds sprint and never reacts. It steps 2 blocks aside when Densestone refuses a slab (a clean straight column is about one in ten thousand, computed from the zone tables), and it tops up the tank when low (about 10 tanks a bore). The run takes about 3 minutes for 100 bores (172 s of server time on an 8-core Apple M2 under load; the whole command takes about 3 minutes 20 seconds). Command: [tests.md](../../.claude/skills/deepcharter-conventions/tests.md). The columns share one world seed: the game test world has a fixed seed (0), and repeat runs gave the same start heights and first lava.

The bot is unrealistic in two opposite ways. It never reacts, which is harsh. It also refuels for free, which is kind. Neither changes the headline. Before #288, a harness switch (`DEEPCHARTER_LAVA_BORES_RIDER=shielded`) healed the pilot to measure this case in advance. The game now does it, so the switch is removed.

| | Before (#287, the pilot burned) | After (#288, the pod shields the pilot) |
|---|---|---|
| Bores that reach layer 2 | 0 of 100 | 0 of 100 |
| Bores that touch lava | 96 | 96 |
| Died in lava | 96 (88 by the pilot first) | 96 (0 by the pilot first; the hull ran out) |
| Died of a fall or gas, no lava | 4 | 4 |
| Hull lost to lava per bore: p50 / p90 | 26 / 50 | 100 / 100 |
| Hull lost per encounter: p50 / p90 (mean) | 26 / 50 | 100 / 100 (81) |
| Seconds in lava per encounter: p50 / p90 | 2.6 / 5.0 | 10 / 10 (hull gone) |

- **A lava encounter costs the whole hull of a pod that keeps boring.** The bot never turns out of the lava, and the flood follows the shaft down, so 10 seconds at 10 hull per second is all 100. The lowest encounter, 13 hull, is one cut short by another death. A pilot who reacts is the point of the cue and of the #232 ladder.
- **No bore survives, by design.** A never-reacting bot cannot pass: any lava density that lets it pass removes the hazard. No tuning was changed.
- **The pilot no longer dies first.** The "pilot health lost to lava" figure in the log reads 20 at p50 because the crew die when the hull runs out, not because lava burned them.
- **Where.** 89 of 96 first contacts are in Deep Claim, and most are in its first slabs: the first lava comes after 6.0 slabs of Deep Claim on average, about 1 in 6 slabs (the bores end at the first lava, so this is a rough rate). The other 7 are lava just under the zone line, touched from Stone Benches.
- **Scanner.** "In time" is 8 slabs ahead, a quarter of the tier 1 32-down reach, about 15 seconds at the measured 36 pod ticks a slab. Counting any block of the connected lava body, the slice had it in view in 38 of 96 cases (40%), and 8 or more slabs ahead in 34 (35%). These are upper bounds. For the lava blocks the pod actually touched, it was in view in 13 of 96 (14%) and 8 or more slabs ahead in 12 (13%). The slice is one plane. It shows lava as open space, the same as air (BLOCKERS: fluids).
- **Other killers.** A fall into a cavern costs 35 to 100 hull, and a gas blast about 40 to 50 at this depth. Gas and falls are as deadly as lava.

**Reading it for #232.** Counterplay must exist before Deep Claim. The heat-shield track now has something to act on: it stretches the 10 seconds. The scanner must tell lava from air to be of any use.

### The thermal scanner tier (#300, A)

**Problem.** The tier 1 scanner draws lava as open space (BLOCKERS: fluids), and its slice is one block thick while a bore is two wide. So it showed the lava a pod touched, 8 or more slabs ahead, in 13% of bores.

**The tier.** Scanner tier 2, the best a Mole can fit, is the thermal tier (`ScannerTuning.lavaTier`).
- Two shades. A cell with lava in the plane is bright red (`lavaColor`, `#FF2A10`). A cell with lava only within 2 blocks of either side of the plane (`ScannerTuning.lavaSpread(chassis)`: half the bore's width and a block of margin, 2 for a Mole and a Prospector) is a dim brown-red (`lavaNearColor`, `#78463A`), close to the rock, so that it reads as heat in the wall and does not drown the bright cells. The bright red is far from gold (`#FFD21E`). Ore and gas keep their colours when they share a cell with lava beside it.
- Tier 1 is unchanged: lava is open space. That is what makes tier 2 worth its price. Water is open space at every tier, because no water hazard exists.
- Price: the standard ladder's $500, unchanged. Reason: a tier 2 part pays back in about two runs of layer 2 with tier 2 parts, and the thermal tier is a layer 2 purchase (`EconomyAffordabilityTest`).
- Tier 3 keeps gas, so the ladder reads: ore, then lava, then gas.

### Thermal scanner vs. a straight bore: measured

#300. The same 100 bores as above (`DEEPCHARTER_LAVA_BORES=100`). The pod keeps its tier 1 scanner, and the harness also reads what a tier 2 scanner would mark from the same spot. "In time" is still 8 slabs ahead.

| Lava, 8 or more slabs ahead | Tier 1 (open space) | Thermal, the plane only (`lavaSpread` 0) | Thermal, 2 blocks either side (as shipped) |
|---|---|---|---|
| Lava blocks the pod touched (strict) | 12 of 96 (13%) | 13 of 96 (14%) | 26 of 96 (27%) |
| Any block of the connected lava body | 34 of 96 (35%) | 38 of 96 (40%) | 91 of 96 (95%) |

- **Marking lava alone does little.** The plane is one block thick, so tier 2 with the plane only gained one case (13% to 14%). The lava that burns the pod is mostly beside the plane. The projection to either side is what makes the tier useful.
- **Strict understates it.** The blocks "touched" include lava that flowed into the shaft after the scan, which no scan could have shown. The whole-body figure is the one that matches the pilot's question, "is there lava ahead of me?": 95% against 35%.
- **The bot still dies.** It never reads the scanner, so survival is unchanged (0 of 100). The figures say what a pilot could have seen.
- The "plane only" column is a run with `lavaSpread` set to 0.
- **Scan cost.** One tier 2 slice read (about 4 per second in the HUD) took a median of 0.9 ms and a mean of 2.3 ms in the 100-bore run, on 100 busy pods. Each cell reads 5 blocks, and no two cells share one, so a column mask would not save reads. Left as it is.

**Knobs.** `ScannerTuning.lavaTier` (2), `ScannerTuning.lavaMargin` (1, so a spread of 2 for a Mole), `theme/scanner.json` `lavaColor` and `lavaNearColor`, `LayerTuning.lavaHullPerSecond` (10), `LayerTuning.lavaCueTicks` (15), `theme/hud.json` `podBurningColor`, the `pod.hull_burning` sound.

**Open questions.**
- ~~Should the tier 1 scanner mark lava, or is that a later tier's job (BLOCKERS: fluids)?~~ Answered by #300: a later tier's job. See the thermal tier above.
- Falls (35 to 100 hull) and gas (about 40 to 50 hull, from the same 1.25% density) kill as surely as lava. Do they need counterplay on the same ladder?
- ~~Fuel: a layer 1 descent takes about 10 tanks. Is that intended?~~ Answered by #289: a player climbs back to the pump between trips. See "Fuel per descent" below.
- Does the pilot need a reason to get out of the lava other than the hull? Today the cue is the HUD line and the hiss.

## Hand lining (#313, A)

**Problem.** The thermal scanner (#300) shows the lava, and nothing yet lets a pilot hold it back. A bore that meets lava loses its whole hull (0 of 100 reach layer 2). Rung 1 of the lava ladder (#232) is by hand: slow, cheap, and it teaches what the scanner shows.

**The ladder.**
1. By hand (this rung): fit a spoil hopper, so the drill keeps spoil; fuse the spoil into slag brick at the ore processor; and line, with a seated pilot placing the brick round the slab.
2. The liner upgrade lines a ring every few slabs as the pod drills (#232).
3. The heat-shield hull cuts what lava costs (#232). The hand rung keeps a niche: it is the cheapest counterplay, and it makes a safe highway for the charter.

**The mechanic.**
- **The spoil hopper.** The stock pod keeps no spoil: SPEC section 7 says only ore is kept, and the hopper is the "keep stone" upgrade it allows. The hopper is a part of its own track (`spoil_hopper`, one tier) that was sold for $100 at first, one early layer 1 run of a stock Mole, so a charter had it before Deep Claim, where lava starts. The terminal sells it for $100 ([Tier 1 is sold](#tier-1-is-sold-2195-user-decision)). Without it the drill destroys stone and dirt as before. The user chose this form (#313).
- **Spoil.** With a hopper the drill keeps one spoil for each block of waste rock it bores: the blocks in the tag `deepcharter:waste_rock` (stone and dirt). The hopper holds 64 blocks, and a drill past that loses the rock, as it loses ore past a full cargo bay. Spoil is not cargo, so it takes no ore slot. It is the mined blocks themselves in a pod attachment (`PodLining.State`, [#2274](#spoil-and-brick-as-items-2274-a)), and it cuts lift like ore does (0.1 mass each).
- **Slag brick.** The processor's new button, MAKE SLAG BRICK, turns 2 spoil into 1 brick, for no money ([#363](#liner-bricks-363-a)), from every pod the charter may use that is parked at the processor. The bricks go to each pod's rack (24, 0.2 mass each) and, when a rack is full, to the buyer's pack (a stack is 64). The processor's title row shows the racks against their size and the bricks in the pack, so the result stays on screen, and the pod screen shows its rack (#1649). It makes only the bricks that have a place to go. A brick is a plain full block, so lava neither flows into it nor replaces it. It drops itself when broken by hand. The drill bores it and gets nothing.
- **Lining.** The key R, from the pilot's seat (`key.deepcharter.line_slab`). The pod places one brick every 8 ticks, and stops while it does: no drive, no climb, no drill (the pod keeps its power, its lights and its fuel burn). Another press stops it. The cells, in order: lava first, then open cells beside lava, then the rest, lowest first. Since #1673 a press with lava in reach lines only the lava and the cells beside it, and stops ([Cover the lava, then the ring](#cover-the-lava-then-the-ring-1673-a)).
  - The ring: the air and fluid cells beside the footprint (2 wide and 3 tall for a Mole since #400), from the slab below the pod to the top of its box.
  - The floor: lava in the footprint's cells in the slab below and the one under it. The drill bores no liquid, and the pod touches lava the moment it sinks onto it.
  - Never replaced: rock, ore, Densestone, and a cell next to an unloaded chunk.
- **Bricks used.** The rack first (if `PodComponents.mayAccess` lets the pilot use the pod's stores), then the pilot's pack. No brick is made by lining.
- **Feedback.** A sound for each brick (`pod.lining_place`), the count in the action bar ("Lining: 3 placed, 14 left"), a HUD line while it works that names the part ("LINING LAVA  BRICKS: 3", #1673), the stock line ("Spoil 20/64") and the rack's slot by the hotbar, and a warning line after a lining that ran out ("OUT OF SLAG BRICK").
- **Persists.** Bricks are blocks in the world, saved with the chunk. Hazards do not delete them (SPEC section 10; the gas blast clears only `natural_rock`).

**Trade-offs.**
- Time: 8 ticks a brick. A lining of one slab with lava on both sides is 4 to 8 bricks, 32 to 64 ticks, about 1 to 2 slabs of drilling at 36 ticks a slab.
- Money: $100 for the hopper. A brick costs spoil, not money ([#363](#liner-bricks-363-a); it was $2).
- Mass: a full bay and rack weigh 12.8 of the Mole's 100 engine power, which is the hopper's trade-off. The rotor still climbs at its cap with that load (it needs 54% of its power for lift), and `EarlyRunModel` carries the mass (`hopperMass`): a hopper pod's braked descent burns a little more rotor fuel, and the Prospector restore still takes its 4 layer 2 runs (`EconomyAffordabilityTest`).
- Fuel: the pod burns idle fuel while it works.
- Spoil: it fills the bay in about 16 slabs, so a bay is 32 bricks. A pilot must go back to the processor for more.
- Honest limits: the pod lines only at rest. In a fall through a cave nothing can be done by hand.

**Tuning knobs.** `PodLiningTuning`: `spoilCapacity` (64), `spoilPerBrick` (2), `bricksPerSlot` (24, a stock rack, [#442](#liner-economy-after-432-442-a); it was 32), `ticksPerBrick` (8), `spoilMass` (0.1), `brickMass` (0.2). The tag `data/deepcharter/tags/block/waste_rock.json`. `PodLining.FLOOR_DEPTH` (2). The hopper's price: `UpgradeTuning` `SPOIL_HOPPER`, tier 1 ($100). The brick's stack size is the vanilla default of 64. Skins: the block texture, model and loot table, the hopper's item model and icon, the sound `pod.lining_place`, the lang keys, and `theme/hud.json` `podLiningColor` and `podLiningDryColor`.

### Cover the lava, then the ring (#1673, A)

**Problem.** Playtesters wanted a press to brick over the lava round the pod and stop, not go on to build the whole ring: bricks are scarce early, and stopping by hand meant watching for the moment the lava was covered. The lid over the pod (#1663) was laid first with nothing on screen to say so, once the lava warning line went (#1810).

**The mechanic.** Two modes, one key, no new key:
- A press with lava in reach (the ring, the two floor slabs, or lava over the pod) covers it: the lid if lava is overhead, then the lava cells and the open cells beside them, in the old order. It stops by itself once none is left, and says so in the action bar: "Lava covered. Bricks laid: 2, left: 18. Press again: ring" when a second press has a ring to lay, "Bricks laid: 2, left: 18. Lava above: fly past it" when it left lava on the way up, else "Lava covered. Bricks laid: 2, left: 18". Lava above comes before the ring, and in a pit with more lava farther along the tunnel it ends on "Lava not beside you yet: press R when it is". The plan is re-read before each brick, so lava that runs into a new cell mid-lining is chased.
- Lava in reach that no brick can go over (a stranger in the cell, an unloaded edge) starts nothing, not the ring: the press says there is nothing to line, and the pilot waits or moves.
- A press with no lava in reach lines the whole ring, but for a side the pod could drive out by, where it bricks only what lava can reach. If nothing else is open it says "No lava near your walls: nothing to line".
- Lava that a brick could stop only by shutting the pod's own way up stays, and the press lines the rest. With no rest it says "A brick there would shut you in: get past the lava".
- A press while lining still stops it.
- The HUD line names the part being laid and the bricks so far: LINING ROOF, LINING LAVA or LINING RING. The roof comes first in either mode, and never over the pod's own way up ([ADR 0330](../adr/0330-no-lining-shuts-the-way-its-own-pod-came-by.md)).

**Decisions (A).**
- The split is press again for the ring, not hold or double-press: the server sees one press at a time, and "again" needs no timing.
- "Beside lava" is the face-adjacent rule the order already used (urgency 1), not the liner's flood reach (#339): a hand cover is the cheap, local fix, and a pilot who wants more presses again.
- The state gained `whole` and `part`; it is version 2, and a version 1 save reads as a whole-ring lining (`PodLiningTest`). Its `used` count is the last lining's, by hand or by the liner's ring.

**The way out stays open (#2792, [ADR 0330](../adr/0330-no-lining-shuts-the-way-its-own-pod-came-by.md)).** Pods never drill up, so no lining lays a brick in a way up as wide as the pod, its own shaft first of all, whatever falls down it. A press that could only do that says "A brick there would shut you in: get past the lava". The rest of the row over the pod is roof: lava in it takes a brick, by hand and by the liner, falling or still. Where the pod can rise out of a pit in a tunnel's floor or over a step the whole row stays open, also when it could drive out level: shut in is worse than burnt. Over such a pit the sides get brick only on lava and beside it, and with none there the press says "Lava not beside you yet: press R when it is". A drift that the pod's own open shaft passes is no pit, and is ringed. The ring leaves a side open that the pod could drive out by, the tunnel it came by among them, but for the cells lava can reach. The first time a hull burns, a pilot with brick to lay reads "LAVA: press R to brick it" and not to fly up.

**Tuning knobs.** None new: the order is `PodLining.urgency`, the lid `PodLavaWatch.lavaAbove`.

**Open questions.** A measured bot that presses once and waits now covers instead of lining the ring; the [table below](#lining-vs-a-straight-bore-measured) was measured before #1673.

### Lining vs. a straight bore: measured

#313. The same 100 columns as above. The bot is the #300 bot, plus the lining bot of `LavaBoreTest` (`DEEPCHARTER_LAVA_BORES_LINING=3`, rack of `DEEPCHARTER_LAVA_BORES_BRICKS`), whose pod has the spoil hopper: each time the pod reaches a new slab and a thermal scanner would mark lava within 3 slabs below it and 2 blocks across, it presses the key and waits for the pod to finish, only when the pod rests on its slab. It never flies. The rack starts full (32 bricks); it cannot fuse more mid-dive. The runs are deterministic: the same lining run gave the same numbers twice.

| 100 bores of layer 1 | No lining (#300) | Lining, rack of 32 | Lining, 999 bricks |
|---|---|---|---|
| Bores that reach layer 2 | 0 | 10 | 12 |
| Bores that touch lava | 97 | 65 | 57 |
| Died in lava | 97 | 57 | 44 |
| Lava encounters per bore | 0.97 | 0.73 | 0.61 |
| Hull lost to lava per bore: mean / p50 / p90 | 78 / 100 / 100 | 28 / 11 / 100 | 24 / 5 / 100 |
| Hull lost per encounter: mean / p50 | 80 / 100 | 38 / 23 | 39 / 28 |
| Lining presses per bore: mean (p90) | none | 6.5 (11) | 7.1 (14) |
| Bricks (not cells) placed per bore: mean (p50 / p90) | none | 20 (19 / 32) | 21 (19 / 41) |
| Ticks standing still lining per bore: mean (p90) | none | 181 (292) | 196 (370) |
| Bores that pressed with no brick left | none | 16 | 0 |

The no-lining column is a new run of the #300 bot: a pod with no hopper keeps no spoil, so it carries none, and its numbers moved by one bore from #300's (96 touched lava). The lining pods have the hopper.

- **Lining halves the loss and does not make a bore safe.** 10 to 12 bores reach layer 2 against none, and the mean hull lost to lava falls from 78 to 24 to 28. Most encounters are shorter now: the median is 23 hull against 100.
- **It costs about 20 bricks and 9 seconds of standing still a bore.** That was about $40 of brick at the $2 a brick of #313 (bricks are free since [#363](#liner-bricks-363-a)), and it is 2% of the 8,000 ticks of a bore. The cost is small beside the gain, so the price and the time are not the limit.
- **A bigger rack buys 2 more survivors.** 16 bores ran out with 32 bricks, and 999 bricks gave 12 against 10. Supply is not what limits the hand rung.
- **What is left.** Of the 73 encounters of the 32-brick run, 11 began with a lining that was asked for and not done (the pod was falling through open cave, and the bot lines only at rest), 50 began within 2 slabs below a lining, and 12 had no lining asked for. The one bore traced in detail (a 12-bore diagnostic) was a fall: the pod dropped through open cave past the slab where the bot wanted to line, so it was never at rest there, and lava crept in through the cave from farther than the scanner marks. The other cases are not traced. By hand cannot cover that, which is the case for rung 2 (a liner that works as the pod drills, measured in [Liner (#339, A)](#liner-339-a)) and for the heat-shield hull.
- **The bores that line go deeper**, so they meet more lava than a bore that dies at the first. The no-lining bores last 6,149 pod ticks and the lining ones 8,092, so the table is a lower bound on what lining buys.

**Open questions.**
- Should a pilot be able to line from a hover (a pod in the air with its rotor)? It would cover the falls, at a cost of fuel.
- Should the ring reach one more slab? It would make the lining cover creeping lava, and cost twice the bricks.
- Do abandoned lined shafts from earlier charters belong in the world (the persistent highway)?

## Teaching the lava loop (#1667, A)

**Problem.** Playtesters could not tell how to get past lava, and did not see that the spoil hopper and slag brick go together. Each piece was described on its own (the hopper's and the brick's spec sheets, the controls page), and nothing joined them.

**The mechanic.**
- **A step chain in chapter 5** (7 before #2218), Staying Safe on the Claim, between the hull repair and the Deep Claim (where lava starts): fit a spoil hopper (`staying_safe/fit_hopper`, fitted from the unit or bought), fuse spoil into slag brick at the ore processor (`fuse_brick`, the MAKE SLAG BRICK action), and line a slab with slag brick (`line_slab`, a hand lining that has laid a brick). Each is a deed a player does once, as the operator asked.
- **Two pages** in the chapter, before the layer-floor page: the loop by hand in order (hopper, spoil, MAKE SLAG BRICK, the lining key, cover then ring, the roof and the readout's ROOF, LAVA, RING), then the later counters (liner, heat shield, radiator, the tier 2 scanner).
- **The spec sheets point at each other**: the hopper's names MAKE SLAG BRICK at the processor; the brick's names hopper spoil and the button.
- **A one-time line** the first time a rider's hull burns in lava (`hint/first_lava_burn` in the rider's read marks, kept over a relog) names the actions, not the chapter, which may still be hidden for that rider: fit a spoil hopper, MAKE SLAG BRICK, then the lining key beside the lava. Every rider gets it once, crew as well as pilot.
- **Catch-up.** A step a crew did before this build is credited: the pilot poll completes the hopper step for any pod that has one (a fit before the step existed fires no event again), the lining step counts the liner's rings, and a handbook store saved before the steps gives all three to a crew that finished the old chapter 7, once, as [ADR 0107](../adr/0107-a-step-added-to-a-shipped-chapter-reaches-old-saves-once-through-a-version-bump.md) did for the charcoal step. The charter store goes to version 3 and the personal store to version 4 (after #1585's version 3); each older version runs the steps added since, oldest first (`DirectiveCarry.beforeTheLavaLoop` last).

**Decisions.** The steps go in chapter 7 rather than a new chapter (A), so the chapter order and the quest map's rungs stay. Chapter 7 now closes only after a slab is lined, so chapters 8 and on wait for it: the user confirmed this gate (2026-12-01, on #1667). The first-burn line goes to chat, not the action bar: it names a chapter and the fix, which does not fit 316 pixels.

## Liner (#339, A)

**Problem.** Hand lining lifts the share of bores that reach layer 2 from 0 to 10 in 100, and most deaths in lava remain (57 of 100). A pilot can line only at rest, so a pod that drops through open cave, or falls past slabs, cannot line (11 of the 73 encounters of the hand run began that way), and each bore stops for about 180 ticks to line. Rung 2 of the lava ladder (#232) lines as the pod drills.

**The ladder.**
1. By hand ([Hand lining](#hand-lining-313-a)): cheap, slow, and it teaches the danger.
2. The liner (this rung): a part that lines the stretch it is about to bore, with no stop.
3. The heat-shield hull cuts what lava costs (#232). The liner keeps a niche: it is cheap, and it makes a safe highway for the charter.

**The mechanic.**
- **The part.** A track of its own, `liner`, with two tiers that the upgrade terminal sells. A tier 2 fits a Mole (the tier cap of a Mole is 2), so both are Mole parts. It has no stock part. The liner takes bricks from the rack that the spoil hopper and the ore processor fill ([Hand lining](#hand-lining-313-a)); it needs the rack, not the hopper itself.
- **When.** The liner keeps an anchor: the pod's column and the highest feet Y it has had in it since the last ring. A ring is due when the pod has sunk the tier's slabs below the anchor, or when it is in another column (a sidestep starts a stretch of bore of its own). A climb moves the anchor up. The HUD counts the slabs to the next ring.
- **What.** The cells of `PodLining.cellsToLine`, the same rule as by hand (air, fluid or replaceable only; never a cell with an entity; never rock, ore or Densestone), **but only the cells lava can reach** ([#432](#lava-and-the-taller-moles-lining-432-a): a cell joined to lava by open cells; hand lining lines them all, but for a side the pod could drive out by, [ADR 0330](../adr/0330-no-lining-shuts-the-way-its-own-pod-came-by.md)), and the ring reaches as many slabs below the pod's feet as the tier's interval, so it covers the stretch the pod is about to bore, and the next ring starts where it ends. Hand lining's ring reaches one slab below. The floor is the lava in the footprint down to the same depth. The order is lava first, then open cells beside lava, then the rest, lowest first: every kept cell joins lava, so it matters only when the rack pays for fewer cells than the ring has, and then the bricks go where the lava is.
- **Bricks.** The rack first, then the seated pilot's pack if `PodComponents.mayAccess` lets the pilot use the pod's stores, as hand lining does. A pod with no pilot uses its rack only. One brick lines `cellsPerBrick` cells (1 at tier 1, as by hand; 2 at tier 2, the cheaper fused lining). If the bricks pay for fewer cells than the ring needs, the liner lines the first ones in the order above (lava first), the rest stay open and are not caught up later, and the HUD shows OUT OF SLAG BRICK until the processor fills the rack.
- **Rest and fall.** Tier 1 lines only when the pod is on the ground: a ring that falls due in a fall waits, and is laid where the pod lands. Tier 2 also lines in the air, which is the gap by-hand lining cannot reach.
- **Where.** Only in a layer dimension. Above ground a ring would wall the sky and spend the rack. It never lines while the pilot lines by hand, or when the pod has no power.
- **A crew below (#2743, [ADR 0321](../adr/0321-nothing-that-works-by-itself-closes-the-way-up-of-a-crew-below.md)).** Pods never drill up, so the liner leaves open every cell over a crewed pod, or over what it has on its cable, however far up, and the cells of its own floor over a dug shaft with a crew within 64 rows below and 32 blocks across. Lava there stays, and the pilot is told. A fitter's lava watch (#713) keeps to the same rule, and the fitter is told too. Lining by hand is their own choice.
- **Drill speed.** Each tier slows the drill: ticks for each hardness are divided by 1 minus the penalty.

**Trade-offs.**

| Tier | Price | Ring every | Cells a brick | Drill speed | Lines in a fall | Layer 2 runs to buy |
|---|---|---|---|---|---|---|
| 1 | $500 | 4 slabs | 1 | -10% | no | 2 |
| 2 | $1,000 | 3 slabs | 2 | -15% | yes | 4 |

- Money: the part. Bricks cost spoil and no money ([#363](#liner-bricks-363-a); the build of #339 charged $2 a brick). A run in layer 2 with tier 2 parts and a hopper pod nets about $300 (`EconomyAffordabilityTest`, which bands both tiers).
- Time: the drill is 10% to 15% slower, which `EarlyRunModel` carries (`withLiner`), but the pod never stops. The liner pods spend 9,000 to 10,000 ticks a bore against 8,160 for hand lining and 6,170 unlined (the bores run longer because they live longer, and the drill is slower).
- Cargo and mass: the rack is the one the hopper has; the liner adds none.
- Honest limits: the liner holds lava and nothing else. Most of the bores it saves from lava die of gas (below).

**Tuning knobs.** `PodLinerTuning`: for each tier `ringEverySlabs` (4, 3), `cellsPerBrick` (1, 2), `drillSpeedPenalty` (0.10, 0.15), `linesWhileFalling` (false, true). The prices: `UpgradeTuning` `LINER`, $500 and $1,000. The rack: `PodLiningTuning.bricksPerSlot` (24, [#442](#liner-economy-after-432-442-a); the build of #339 had 32). The liner's view of lava ([#432](#lava-and-the-taller-moles-lining-432-a)): `PodLinerTuning.lavaSpread` (3) and `lavaAbove` (4). `PodLining.cellsToLine(pod, reach, lavaOnly)`. Skins: the part's item icon, model and lang keys, the HUD line `hud.deepcharter.pod.liner` and its colour, `theme/hud.json` `podLinerColor`.

### Liner vs. hand lining vs. a straight bore: measured

#339. The same 100 columns as [Lining vs. a straight bore](#lining-vs-a-straight-bore-measured), on this build. The liner pods carry the liner of the tier named, a rack of 32 bricks unless the column says more, and no spoil hopper. The bot only drills: it never lines for a liner pod and never turns back. The hand lining column is the #313 bot (`DEEPCHARTER_LAVA_BORES_LINING=3`). The runs are deterministic. `DEEPCHARTER_LAVA_BORES=100 tools/gametest.sh 'lava_bore_test*'`, with `DEEPCHARTER_LAVA_BORES_LINER=<tier>` for a liner column, `_BRICKS=<n>` for the rack and `_PACK=<n>` for bricks in the pilot's pack.

**The bot brakes in a fall.** An impact-speed landing rule (#322) merged before hand lining (#318), so a pod that holds its sink under the landing speed takes no hull damage, and the pilot of `EarlyRunModel.driveDownLitres` does that. The first #313 bot never braked: it sprinted and fell, and some of its deaths were landings. The bot now holds the rotor on while the pod sinks faster than `EarlyRunModel.DRIVE_DOWN_SINK` (0.6 blocks a tick), in a dive and in a sidestep, so the comparison is about lava and not about the bot's piloting. `DEEPCHARTER_LAVA_BORES_BRAKING=off` gives the old bot, in the second table.

**With braking (the default).**

| 100 bores of layer 1 | No lining | Hand lining, rack 32 | Liner 1, rack 32 | Liner 2, rack 32 | Liner 2, 999 bricks | Liner 2, rack 32 + pack 64 | Liner 1, rack 32 + pack 64 |
|---|---|---|---|---|---|---|---|
| **Died in lava** | 99 | 62 | 54 | 39 | 18 | 23 | 29 |
| **Hull lost to lava per bore: mean / p50 / p90** | 84 / 100 / 100 | 30 / 12 / 100 | 29 / 8 / 100 | 24 / 0 / 100 | 8 / 0 / 48 | 11 / 0 / 56 | 12 / 0 / 56 |
| **Reach layer 2** | 0 | 11 | 6 | 5 | 12 | 13 | 12 |
| Bores that touch lava | 99 | 69 | 55 | 39 | 18 | 23 | 30 |
| Lava encounters per bore | 1.00 | 0.78 | 0.56 | 0.40 | 0.18 | 0.23 | 0.30 |
| Died of something else | 1 | 27 | 40 | 56 | 70 | 64 | 59 |
| Bricks (not cells) placed per bore: mean | none | 20 | 24 | 21 | 28 | 28 | 33 |
| Ticks standing still lining per bore: mean | none | 186 | 0 | 0 | 0 | 0 | 0 |
| Pod ticks per bore | 6,170 | 8,160 | 8,943 | 9,663 | 10,073 | 10,113 | 9,557 |
| Bores whose rack ran out (hand: pressed with none) | none | 20 | 40 | 27 | 0 | 3 | 2 |

**No braking** (`DEEPCHARTER_LAVA_BORES_BRAKING=off`, the first #313 bot):

| 100 bores of layer 1 | No lining | Hand lining, rack 32 | Liner 1, rack 32 | Liner 2, rack 32 | Liner 2, 999 bricks |
|---|---|---|---|---|---|
| Died in lava | 97 | 57 | 51 | 37 | 18 |
| Hull lost to lava per bore: mean / p50 / p90 | 78 / 100 / 100 | 28 / 11 / 100 | 24 / 3 / 65 | 18 / 0 / 58 | 8 / 0 / 48 |
| Reach layer 2 | 0 | 10 | 6 | 5 | 12 |
| Hits over 20 hull that lava did not cause: landings / not landings (the first tally, before the damage sources were tagged) | 12 / 37 | 15 / 128 | 13 / 139 | 14 / 149 | 14 / 160 |
| Pod ticks per bore | 6,150 | 8,091 | 8,896 | 9,624 | 10,074 |

- **The lava-only headline.** With braking, lava ends 99 of 100 unlined bores, 62 hand lined, 54 with a tier 1 liner and 39 with a tier 2 liner, on the rack of 32. The mean hull lost to lava falls from 84 to 30, 29 and 24. The pilot never stands still with a liner (0 ticks against 186). The liner is better than the hand by 8 to 23 bores of 100 in lava, and by 1 to 6 hull a bore, on 32 bricks.
- **Braking is not what limits reach; gas is (measured).** The bot tags each loss of hull by what dealt it: lava (the pod touches it), gas (a gas pocket within a blast of the pod was mined that tick), a landing (the pod sank faster than 0.7 blocks a tick the tick before), or other. The only four callers of `damageHull` are lava, gas, the landing and the breach crust, so "other" is the crust (8 hull a slab). The causes are priority-ordered: a tick takes one cause, in the order lava, gas, landing, crust, so a tick with lava contact and a gas blast books all its hull to lava, which undercounts gas (#368 did not split a shared tick, and did not re-run these columns). A brick is one block; tier 2 lays two cells a brick, so the bricks rows are bricks and not cells. The braked runs:

| Braked, 100 bores | No lining | Hand 32 | Liner 1, 32 | Liner 2, 32 | Liner 2, 999 | Liner 2, 32 + pack | Liner 1, 32 + pack |
|---|---|---|---|---|---|---|---|
| Hull lost per bore: lava | 84 | 30 | 29 | 24 | 8 | 11 | 12 |
| Hull lost per bore: gas | 16 | 63 | 66 | 72 | 77 | 79 | 78 |
| Hull lost per bore: landing | 0 | 0 | 0 | 0 | 7 | 0 | 0 |
| Hull lost per bore: other (crust) | 0 | 3 | 2 | 2 | 4 | 4 | 4 |
| Hits over 20 hull: gas / landing / lava | 38 / 0 / 9 | 136 / 0 / 5 | 141 / 0 / 1 | 150 / 0 / 1 | 160 / 14 / 0 | 163 / 0 / 0 | 163 / 0 / 0 |
| Deaths by last cause: lava | 99 | 62 | 54 | 39 | 18 | 23 | 29 |
| Deaths by last cause: gas | 1 | 23 | 29 | 41 | 52 | 47 | 43 |
| Deaths by last cause: landing | 0 | 0 | 0 | 0 | 1 | 0 | 0 |
| Deaths by last cause: other (crust) | 0 | 4 | 11 | 15 | 17 | 17 | 16 |

  Gas deals every big non-lava hit but 14 landings (all in the 999-brick column, braked and still over 0.7), and it ends 23 to 52 bores of each lining column. The crust ends 4 to 17: those are pods that reached the breach with little hull. Gas is a hazard of its own (its counterplay is the radiator, not the liner). So "reach layer 2" is a gas figure as much as a lava one, and it is the secondary number here: a bore that survives lava lives long enough to meet more gas. With the rack of 32 the liner reaches layer 2 less often than the hand (5 and 6 against 11) for that reason, since it holds lava better and then dies of gas. Unbraked, the first #313 bot had 12 to 15 landings of this size per column and about the same count of other big hits (37 to 160), so braking changes the landings and not the reach.
- **The rack is the limit.** (Superseded by [#432](#lava-and-the-taller-moles-lining-432-a): the liner lines only what lava can reach, so 7 of 100 racks run dry, not 27 to 40.) With 32 bricks, 40 and 27 bores ran out, and the dry bores are where lava gets through: tier 2 with 999 bricks has lava ending 18 bores, against 39. The first measurement here (unbraked) said the same.
- **The pack closes most of the gap (the better design, kept).** (Superseded by [#432](#lava-and-the-taller-moles-lining-432-a): the pack added 2 to 4 bores, and the bricks a bore are 12 to 16, not 28 to 33. Partly restored by [#442](#liner-economy-after-432-442-a): with a rack of 24 the pack adds 4 to 6 bores.) The liner draws on the pilot's pack after the rack, as hand lining does. With one stack (64) in the pack, tier 2 has lava ending 23 bores and loses 11 hull per bore, and 13 reach layer 2, better than the hand on every lava figure and close to the 999-brick pod. The cost is bricks: 28 to 33 a bore on average over all 100 bores, and 40 for the bores that get through to layer 2 (the first build of this table said 78 to 82, a counting error, see [#363](#liner-bricks-363-a)), against 20 to 24 on the rack alone. The bricks the liner places per bore (rack alone) are 21 to 24 of 32 and the dry bores are the cost of leaving the rest of the stretch unlined.
- **Tier 2 against tier 1.** Rack alone: 39 against 54 in lava, 24 against 29 hull. With the pack: 23 against 29 and 11 against 12. Tier 2 costs twice the price and 5% more drill speed. With a full supply the second tier is a small gain on lava, and its fall lining and half the bricks a cell (2 cells a brick) are what it buys.
- **How the ring got its shape.** The first build laid a ring one slab tall, as by hand: it met lava in 93 to 97 bores and lost 59 to 69 hull a bore (unbraked), no better than no lining. The pod bores 3 or 4 slabs before the next ring, so a ring that covers one slab leaves the rest open. A ring as tall as the interval met lava in 75 to 80 bores (hull 43 to 48). A ring that is also due when the bore turns into a new column (the bot sidesteps 8 times a bore, and each sidestep starts a stretch no ring covers) gave the table.
- **A ring the rack cannot pay for stays unlined.** The liner lines the first cells (lava first) and the rest stay open. It does not catch up later, even when the pilot refills: the next ring covers the next stretch. That is a cost of a rack that runs dry, and one reason the dry bores die.
- **The bores that live longer meet more.** The lining bores last 8,100 to 10,100 pod ticks and the unlined 6,170, so the table is a lower bound on what lining buys (as in #313).
- **Economy.** The prices and the affordability bands were chosen before the measurements (the bands in `EconomyAffordabilityTest` came from the income model, and only tier 2's price was changed, from $1,250 to $1,000, to fit its 4-run band). The 100-bore runs did not tune them.

**Open questions.**
- Does a rack-limited liner earn its price when the hopper already refills the rack? (The rack is no longer the limit: see [#432](#lava-and-the-taller-moles-lining-432-a).) On the rack of 32 the liner beats the hand by 8 to 23 bores in lava for $500 to $1,000, and the pack brings it close to an unlimited rack, but a pod with a hopper and a stack of bricks that stops to line by hand reaches layer 2 as often (11 against 5 to 6). The liner's case is the pilot's time and the fall, not reach.
- Does a ring as tall as the interval waste bricks? (Answered by [#432](#lava-and-the-taller-moles-lining-432-a): it did, half of them, and the liner now skips the cells lava cannot reach.) A tier 2 ring lines every open cell of three slabs plus the pod's box, and the bore later removes (and loses) the bricks in its own path only when a ring cell was in the footprint. The measured bricks a bore are 21 to 24 on the rack and 28 to 33 with the pack: that is more than hand lining's 20, for 23 to 40 bores more held back.
- Should a rack upgrade (more than 32 bricks, more mass) be a part of its own, or a bigger stack of bricks the pilot carries? The lava ladder's rung 3 may make either unnecessary.
- Should the pod place bricks only beside lava when the rack is low, so a short rack is spent where lava is? Today it lines the open cells in order, lava first, and leaves the rest.
- The gas: measured, gas ends 23 to 52 of the 100 bores of each lining column (the crust 4 to 17), more than any lining stops. Answered by [Gas and the bore (#368)](#gas-and-the-bore-368-a): gas caps reach even for a pilot who steers, and the rung is a sounder part (#373), not the liner or the radiator.

## Liner bricks (#363, A)

*The brick counts of this section are of the ring of every open cell. [#432](#lava-and-the-taller-moles-lining-432-a) lines only the cells lava can reach: 12 to 16 bricks a bore, and the pack is nearly idle for the liner.*

**Problem.** The liner draws on the pilot's pack after its rack of 32, and the bricks cost $2 each at the processor. Issue #363 said a pack-fed liner lays 78 bricks a bore, $160, more than the $115 that a stock Mole's layer 1 run nets. **That 78 was a counting error in `LavaBoreTest`.** It counted the bricks in the pilot's pack at the end of the bore, and a pilot who dies has an empty inventory, so every dead pilot's 64 looked spent. The harness now keeps the pack count of the last tick the pilot was alive. The right numbers (100 braked bores, seed 0, liner 2, rack 32, pack 64):

| Bricks placed per bore | Mean | p50 | p90 | Max |
|---|---|---|---|---|
| All 100 bores | 27.6 | 19 | 56 | 96 |
| The 13 bores that reach layer 2 | 39.8 | 46 | 74 | 83 |

Liner 1 with the pack: 33.2 (was 82). The "Liner 2, 999 bricks" column (28) never used the pack, so it was right, and an unlimited pod and a pack-fed pod now agree (28 and 28). `EarlyRunModel` has no brick count in it: with free bricks nothing in the model needs one.

So the bill at $2 was about $55 a bore, and $80 (up to $166) for the bores that reach layer 2, which is the bore the liner is bought for. That is 70% of a layer 1 run, not 140%, and a lined run to layer 2 still nets $220 after it. The problem is smaller than the issue said. It is still a tax on the one bore that matters, in a part that already costs $1,000.

**Options weighed.** Net is a lined layer 2 run from `EarlyRunModel` ($300: Mole with tier 2 parts, tier 2 liner, hopper mass) less the bricks of one bore, at the mean of the 13 bores that reach layer 2 (40 bricks). An unlined stock layer 1 run nets $115.

| Option | Bricks a bore | Bill | Lined run nets | Against $115 | Cost to the rest of the game |
|---|---|---|---|---|---|
| $2 a brick (#339) | 40 | $80 | $220 | 1.9x | the tax above |
| $1 a brick | 40 | $40 | $260 | 2.3x | a price on spoil with no other use |
| **Free fuse: the spoil is the price (picked)** | 40 | $0 | $300 | 2.6x | spoil is the limit (below) |
| Line only lava-facing cells | 6.8 (all 100 bores, measured) | $14 (all bores) | about $290 | 2.5x | lava deaths 31 against 23, reach 11 against 13; needs a toggle |
| Layer 2 ore worth 17% more, bricks at $2 | 40 | $80 | $300 | 2.6x | every ore-priced pin moves: the matter transmitter falls to 3.4 runs (band 3.5 to 4) |

Net for lava-only is $300 less 6.8 bricks scaled to the layer 2 bores; it is an estimate (A), since only the all-bores mean was measured. 2.6x is the best case, for a bore that reaches layer 2 (13 of 100): it is not an average. A bore that dies early earns less and spends less.

- **Lava-facing only** was measured with a temporary filter in `PodLining.cellsToLine` (lava cells and open cells beside lava; not kept): 6.8 bricks a bore against 27.6 (-75%), lava deaths 31 against 23, reach 11 against 13. This is a real saving, and it costs 8 more bores in lava. It needs a toggle (a key, a pod state, a HUD word) to give the pilot the full ring back, which is more than #363 asked for. Not built; it is the next lever if bricks need to be scarcer.
- **More valuable ore** moves every other price to fix one line. Not built.
- **A cheaper brick** ($1) halves the bill and keeps a price on spoil that has no other use.

**The pick: bricks cost spoil and no money (A).** The processor fuses 2 spoil into a brick for nothing. Waste rock was already the brick's raw material (SPEC section 7: only ore is kept, and the hopper is the "keep stone" upgrade), so a hopper pod that brings spoil home lines for free, and a pod without a hopper has no rack to fill. The hopper stays a $100 part and SPEC section 4 is unchanged. The price and its charge code are removed: a later price is a redesign, not a knob.

**What limits it now is spoil.** (A) A bay holds 64 spoil, which is 32 bricks a dive. A bore that reaches layer 2 uses 40 on average and 83 at most: 80 bricks x 2 spoil / 64 a bay is 2.5 bays, so 3 dives of spoil for the dearest bores. The pilot fuses after each dive, the overflow of a full rack goes to the pack, and the pack fills over a few dives. This is arithmetic, not a pinned claim.

**Trade-offs.**
- Money: the bill falls to $0. The lined run nets $300 at best, 2.6x a layer 1 run, which is what the layer 2 run nets without bricks.
- Time: lining is paid for in earlier dives, not dollars.
- The bores do not change: the same liner, the same bricks. The 100-bore tables of the [Liner](#liner-vs-hand-lining-vs-a-straight-bore-measured) section are unchanged apart from the bricks rows (lava 23, reach 13, hull to lava 10.6 on this build).

**Pins.** `EconomyAffordabilityTest.aLinedRunToLayerTwoNetsMoreThanAnUnlinedLayerOneRun` keeps the liner's drill penalty and the hopper's mass from sinking a layer 2 run below a layer 1 run. `OreProcessorTest` (fusing takes no money, with a funded and an empty account) and `OreProcessorClientTest` pin that fusing is free.

**Open questions.**
- Is the 3-trip pack a slow loop for the dearest bores? A bigger bay costs mass, so lift.
- Should lava-only lining be the default, with full rings as a toggle? It saves 75% of the bricks for 8 more lava deaths in 100. Answered by [#432](#lava-and-the-taller-moles-lining-432-a) for the liner, with a better rule (cells joined to lava, not only cells beside it); hand lining keeps its full ring.

## Gas and the bore (#368, A)

**Problem.** Once lava is lined against, gas ends 23 to 52 of every 100 bores of layer 1 ([Liner](#liner-vs-hand-lining-vs-a-straight-bore-measured)). The bot of that table bores straight through pockets, so the figure is an upper bound. Is gas a cap on reach to layer 2 for a careful pilot, and if so what is the rung?

### The counterplay a player has today

Read from the code, not invented. The pilot's whole counterplay to seeing a pocket is to steer round it; the rest is soaking the blast.

| What | Where | What it does for gas |
|---|---|---|
| The blast | `GasHazard.java:41` (`damage`), `OreTuning.java:17` | Hull cost is depth in metres times the radiator factor times 0.164, the 0.05 a foot it was before depth read in metres (#1604; about 20 at the top of Deep Claim). Pods within a block of the pocket take it; a pocket mined by the drill or by hand vents (`GasHazard.java:29`, `PodDrill.java:210`). |
| Scanner, tier 3 and up | `ScannerTuning.java:23` (`gasTier` 3), `ScanSlice.java:85,120`, `ScannerHud.java:140` | Shows a pocket as a magenta cell in the slice (one block thick, in the pod's facing plane). Below tier 3 a pocket reads as rock. Price $1,250. **A Mole cannot fit it:** the Mole takes parts to tier 2 (`UpgradeTuning.java:14`), so the Mole sees no gas in layers 1 and 2. A Prospector (cap 3) can. |
| Radiator | `PodComponents.java:177`, `UpgradeTuning.java:91` | Gas and lava both read it. A Mole's best is tier 2: gas costs 0.75 of the hull ($500 for 0.9, $1,250 for 0.75). |
| Hull part | `PodComponents.java:133`, `UpgradeTuning.java:88` | More hull to spend; a soak, not an answer. |
| Hull nanobots | `Consumable.java:22`, `RepairTuning.java:18` | +30 hull for $345, from the seat, once per use. A soak. MK 2 (+80, $690) and MK 3 (half the max hull, $1,250) since #1671. |
| Dynamite, plastic explosives | `Consumables.pilot`, `Consumables.blast` | Clear natural rock, gas pockets included, within 1 (dynamite, $120 since #1458) or 2 (plastic, $400) of the row the pod's feet are in, with no blast, because they remove the block instead of mining it. So dynamite clears the slab under the pod and plastic the two slabs under it, for every chassis, and both leave the roof over a 3-row cab standing. Before [#1478](https://github.com/pkeppeler/deepcharter/issues/1478) the cube sat round the middle of the pod's box, which is a row above the feet of a 2.9-tall pod, so dynamite cleared no row under it. It works blind without a sounder: a Mole sees no pocket to aim at. |
| Handbook | `handbook.json:133,138` | "Hazards that can't be seen with the eye will show on higher-tier scanners"; "gas pockets you can't [see]". It names the danger and points at the scanner; it names no other counterplay. |

There is no gas line on the status HUD, no sound, no vent block and no consumable that finds a pocket. So for a Mole the bot's counterplay is none, and for a Prospector it is to see a pocket in the slice and step aside.

### The avoid bot

`DEEPCHARTER_LAVA_BORES_GAS=avoid` (default `ignore`, which reproduces every earlier number: the no-lining and liner 2 columns came out identical). It gives the bot a tier 3 reading from the same spot, as the thermal reading does (the pod keeps its tier 1 scanner): when the pod rests and the slice shows a pocket in one of the four cells the drill bores next, the bot steps 2 blocks to a side instead of drilling. The slice is one block thick, so a pocket in the footprint's other column is out of sight, as it is for a player, and the bot sees nothing of the cells a sidestep bores. This is a Prospector's counterplay, not a Mole's. **The avoid numbers are neither an upper nor a lower bound for a careful Prospector pilot.** The bot is over-equipped in one way (it reads a tier 3 slice from a pod that holds tier 1, with a cap-3 scanner a Mole cannot own) and under-equipped in others (its sidestep is blind: it does not check the cells it bores or the landing, so it can step into another pocket; and it sees one column of two). The decision below rests on the trend, not on the value: steering helps, gas stays a cap, and a Mole cannot see gas at all. The runs are deterministic (the liner 2 column ran twice with the same numbers).

Avoiding moves the bot's path (the liner 2 column makes 11.0 sidesteps a bore against 8.8), so a column meets different lava: the hand lining column touched lava in 82 bores against 69. Compare the columns for the trend, not to the bore.

### Measured: avoid against ignore

100 bores of layer 1 each, braked. Each pair is `ignore` over `avoid`. Hull is per bore; hits are over 20 hull in one tick; deaths are by the cause of the last loss. Causes are priority-ordered (lava, then gas, then landing, then crust); a shared tick books to lava and undercounts gas.

| 100 bores | No lining | Hand 32 | Liner 1, 32 | Liner 2, 32 | Liner 2, 999 | Liner 2, 32 + pack | Liner 1, 32 + pack |
|---|---|---|---|---|---|---|---|
| **Reach layer 2**: ignore | 0 | 11 | 6 | 5 | 12 | 13 | 12 |
| **Reach layer 2**: avoid | 0 | 12 | 17 | 21 | 31 | 33 | 29 |
| Hull lost: lava, ignore / avoid | 84 / 90 | 30 / 46 | 29 / 29 | 24 / 24 | 8 / 6 | 11 / 9 | 12 / 10 |
| Hull lost: gas, ignore / avoid | 16 / 10 | 63 / 46 | 66 / 57 | 72 / 60 | 77 / 64 | 79 / 65 | 78 / 68 |
| Hull lost: landing, ignore / avoid | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 7 / 7 | 0 / 0 | 0 / 0 |
| Hull lost: crust, ignore / avoid | 0 / 0 | 3 / 3 | 2 / 5 | 2 / 6 | 4 / 9 | 4 / 10 | 4 / 9 |
| Hits over 20 hull: gas, ignore / avoid | 38 / 24 | 136 / 100 | 141 / 121 | 150 / 128 | 160 / 136 | 163 / 138 | 163 / 142 |
| Hits over 20 hull: landing, ignore / avoid | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 14 / 15 | 0 / 0 | 0 / 0 |
| Hits over 20 hull: lava, ignore / avoid | 9 / 6 | 5 / 5 | 1 / 0 | 1 / 0 | 0 / 0 | 0 / 0 | 0 / 0 |
| Deaths, last cause lava: ignore / avoid | 99 / 99 | 62 / 69 | 54 / 48 | 39 / 38 | 18 / 13 | 23 / 18 | 29 / 18 |
| Deaths, last cause gas: ignore / avoid | 1 / 1 | 23 / 19 | 29 / 23 | 41 / 22 | 52 / 31 | 47 / 26 | 43 / 31 |
| Deaths, last cause landing: ignore / avoid | 0 / 0 | 0 / 0 | 0 / 0 | 0 / 0 | 1 / 2 | 0 / 0 | 0 / 0 |
| Deaths, last cause crust: ignore / avoid | 0 / 0 | 4 / 0 | 11 / 12 | 15 / 19 | 17 / 23 | 17 / 23 | 16 / 22 |
| Gas steps aside per bore (avoid) | 0.2 | 0.8 | 1.0 | 1.2 | 1.2 | 1.3 | 1.2 |

- **Seeing helps a lot, and is not enough.** Avoid raises reach to layer 2 from 5 to 13 up to 17 to 33 in the liner columns, and cuts gas deaths from 29 to 52 down to 22 to 31. It also cuts the gas hits of 20 hull by 13% to 26%.
- **Gas still caps reach.** In the liner columns, gas and the crust together still end 35 to 54 of 100 bores. The crust deaths are pods that arrive at the breach with the hull gas has taken (the crust is 8 hull a slab, `PodDrill.java:216`). Gas still takes 57 to 68 hull a bore in the liner columns, because the pod meets 1.4 to 1.7 blasts a bore that it did not see: the other column, and the cells it bores sideways (0.5 of the 1.5 blasts in the liner 2 column came during a sidestep).
- **A Mole cannot do even this.** The avoid column is a Prospector's. For a Mole the counterplay is the `ignore` row: 5 to 13 reach layer 2 in the liner columns.

### The bounds: a pilot who hears every pocket in the footprint

Two modes are design bounds, not counterplay the game has. Both read the real world blocks, not a scanner. Each is what a tier of the part below tells a pilot, and each was run for three columns only.
- `DEEPCHARTER_LAVA_BORES_GAS=sounder1` (tier 1): the bot knows every pocket in its 2 x 2 footprint, both columns, in the 2 slabs below. When one shows it steps aside to the side it would have taken anyway, with no look at the side's cells or landing.
- `DEEPCHARTER_LAVA_BORES_GAS=sounder` (tier 2): the same, and it also knows the cells the step bores and the landing, and tries all four sides for a clear one.

| 100 bores | No lining | Liner 2, 32 | Liner 2, 32 + pack |
|---|---|---|---|
| Reach layer 2: ignore / avoid / sounder1 / sounder | 0 / 0 / 0 / 0 | 5 / 21 / 36 / 46 | 13 / 33 / 50 / 60 |
| Hull lost to gas: ignore / avoid / sounder1 / sounder | 16 / 10 / 6 / 4 | 72 / 60 / 45 / 34 | 79 / 65 / 50 / 37 |
| Deaths by gas: ignore / avoid / sounder1 / sounder | 1 / 1 / 0 / 0 | 41 / 22 / 6 / 9 | 47 / 26 / 9 / 12 |
| Deaths by crust: ignore / avoid / sounder1 / sounder | 0 / 0 / 0 / 0 | 15 / 19 / 16 / 8 | 17 / 23 / 21 / 11 |
| Deaths by lava: ignore / avoid / sounder1 / sounder | 99 / 99 / 100 / 100 | 39 / 38 / 42 / 37 | 23 / 18 / 20 / 17 |

With the bounds, gas stops being the main killer (6 to 12 deaths), and 36 to 60 bores reach layer 2. Tier 1's bound is 10 bores short of tier 2's at the same rack: the side lookahead is worth about that. The 0.8 to 0.9 blasts a bore that remain with `sounder` are almost all during sidesteps (0.7 of 0.8 and 0.8 of 0.9), most likely the sidesteps the bot makes for Densestone, which a sounder could also warn about. That attribution is not traced.

### Decision: gas is a cap, and gets a rung (A)

Even a pilot who steers round every pocket the scanner shows reaches layer 2 in 17 to 33 of 100 bores in the liner columns, and a Mole sees none of them (5 to 13). Gas is the largest single cause of death in four of the five `ignore` liner columns (hand lining and liner 1 with a rack of 32 die more of lava). So gas gets a rung, filed as **#373**.

**The crust is the next cap.** With `avoid` and the bounds, crust deaths roughly equal gas deaths in the lined columns (liner 2, 32: crust 19, gas 22 with `avoid`; crust 16, gas 6 with `sounder1`). Some of them are gas hull loss carried to the breach, and some are the crust itself (8 hull a slab). Once the sounder lands the crust may lead, so its re-measure reports crust deaths, and a crust issue is filed with the numbers if it does.

**The seep sounder.** A new Mole-fittable part (a new component track, tiers 1 and 2), the gas ladder's rung 2. The ladder:
1. **By hand (exists).** Steer round a pocket the Prospector's scanner shows, or throw dynamite blind. It teaches the danger and costs a lot.
2. **The part.** The sounder tells the pilot where a pocket is. Tier 1, $400: every pocket in the 2 x 2 footprint, in the 2 slabs below, shows as a HUD line "SEEPAGE <slabs>" (a gas-coloured line like "HULL BURNING") and a hiss that quickens as the drill nears. The pilot steps aside by hand, or spends dynamite on it, which finally has an aim (dynamite clears the slab under the pod, plastic two slabs). It costs 5% of the drill's speed. Tier 2, $1,000: reaches 4 slabs below and 2 blocks to each side, so a sidestep is checked too, and the drill bleeds a marked pocket before it bores it (a 3 second pause; the blast then costs a quarter of the hull). It costs 10% of the drill's speed. Dread comes from the hiss, not the number.
3. **Mastery.** A Prospector's tier 3 scanner draws pockets on the map and makes the sounder unneeded; the sounder stays the cheap Mole part.

**Trade-offs.** Drill speed (5% and 10%, like the liner's 10% and 15%), one part slot, and a pause at tier 2.

**Price band.** A Mole with tier 2 parts nets about $348 a layer 2 run (`EarlyRunModel`). Tier 1 at $400 is 2 runs, inside the liner's tier 1 band of at most 2; tier 2 at $1,000 is 3 runs, inside the liner's tier 2 band of at most 4. The build adds the sounder to `EconomyAffordabilityTest` with its own drill penalty in `EarlyRunModel`.

*Superseded by [#442](#liner-economy-after-432-442-a): the bars are re-based on a rack of 24.*

**Target numbers** (100 braked bores of layer 1, the harness reading the real part instead of the bound). Each target is its bound minus 5 bores of reach, and plus 5 of gas deaths and of gas hull; the acceptance is "at least" (or "at most") the target.
- Tier 1, liner 2, rack of 32 (bound `sounder1`: 36 reach, 6 gas deaths, 45 gas hull): at least 31 reach layer 2; at most 11 deaths by gas; mean hull lost to gas at most 50.
- Tier 1, liner 2, rack of 32 plus a pack of 64 (bound 50, 9, 50): at least 45 reach; at most 14 gas deaths; gas hull at most 55.
- Tier 2, liner 2, rack of 32 (bound `sounder`: 46 reach, 9 gas deaths, 34 gas hull): at least 41 reach; at most 14 gas deaths; gas hull at most 39.
- Tier 2, liner 2, rack of 32 plus a pack of 64 (bound 60, 12, 37): at least 55 reach; at most 17 gas deaths; gas hull at most 42.
- The `ignore` columns do not move, so gas stays a hazard for a pod without the part.

**Knobs.** Per tier: footprint slabs, side reach, drill penalty, bleed pause and bleed damage share, price. The hiss interval in `DeepSound`. The part is a new `ComponentTrack`, as the liner was.

**Open questions.**
- Should a vented pocket leave a mark (a scar block, or a beacon on the charter's map) so the next pod of the charter steers round the shaft's pockets? It would make a bored shaft a safe highway for gas as the liner does for lava.
- Should the bleed be a hand action first, like hand lining (a key that bleeds the next pocket), before the tier 2 automates it?
- The sounder does not see lava. Should it? The thermal scanner at $500 already does, so no.
- The cause tally books a shared tick to lava. If the next measurement matters to gas at the margin, split a shared tick by source.

## Seep sounder (#373, A)

**Problem.** Gas caps the dive to layer 2 even for a pilot who steers round every pocket the game shows, and a Mole cannot be shown any ([Gas and the bore](#gas-and-the-bore-368-a)). The sounder is the gas ladder's rung 2: a Mole part that tells the pilot where a pocket is before the drill opens it.

**The part.** A new component track, `sounder`, tiers 1 and 2 (a Mole takes both). No stock part: tier 0 is none. The numbers are `PodSounderTuning`; the prices are `UpgradeTuning`.
- **Tier 1, $400.** Marks the nearest gas pocket in the pod's 2 x 2 footprint in the 2 slabs under its feet. The HUD shows "SEEPAGE <slabs>" (the slabs down to it), and the pod hisses, every 12 ticks for each slab away, so the hiss quickens as the drill nears. No reach to the side. The pilot steps aside by hand, or spends dynamite on the slab, which now has an aim: dynamite clears SEEPAGE 1, plastic explosives SEEPAGE 2. Costs 5% of drill speed.
- **Tier 2, $1,000.** Marks the footprint 4 slabs down, and the 2 blocks beyond each edge of the footprint (north, south, east, west) from the top of the pod's box to the slab under its feet, which is what a sidestep of 2 blocks bores and lands on. The HUD adds "SEEPAGE BESIDE E S" for the sides that have a pocket in them. It also bleeds: when the drill is about to bore a slab with a pocket in it, it waits 3 seconds (60 ticks, the HUD shows "BLEEDING SEEPAGE"), then bores it, and the blast costs the pod the larger of 45% of its most hull and half the blast, and never more than the blast (a stock Mole: 45 of 100 hull, or half of a blast of more than 90). Costs 10% of drill speed.
- **Mastery.** A Prospector's tier 3 scanner draws the pockets in its slice, so the sounder stays the cheap Mole part.
- **A pocket the sounder shows looks like stone.** The part is the only tell: a pocket has no texture of its own. The marks are read by the server each tick (`PodSounder`, from the loaded blocks only) and synced to the pilot as a versioned attachment (`pod_sounder`). A pod with no power marks nothing.

**The bot.** `DEEPCHARTER_LAVA_BORES_SOUNDER=1|2` gives the bot's pod the real part and nothing else about gas. It reads the part's HUD state: tier 1 steps aside (to the side it would have taken anyway) when the part marks a pocket; tier 2 steps aside when the pocket is in the next slab, to the first of the four sides the part does not mark, and drills on (bleeding it) when every side is marked or out of reach. It is an error together with `DEEPCHARTER_LAVA_BORES_GAS` other than `ignore`. The omniscient `sounder1` and `sounder` modes stay as the design bounds.

### Measured: the part against its target

*Superseded by [#442](#liner-economy-after-432-442-a): the bars are re-based on a rack of 24.* 100 bores of layer 1 each, braked, liner 2 with a rack of 32 bricks (and a pack of 64 where marked); the same bot, world and bore columns as the [liner](#liner-339-a) and [gas](#gas-and-the-bore-368-a) tables. Reach is bores that reached layer 2; gas hull is the mean hull a bore lost to gas. The targets are the bounds minus 5 bores of reach, and plus 5 of gas deaths and gas hull. All four rows meet their targets.

| Column | Reach: bound / target / measured | Gas deaths: bound / target / measured | Gas hull: bound / target / measured |
|---|---|---|---|
| Tier 1, rack 32 | 36 / 31 / **36** | 6 / 11 / **6** | 45 / 50 / **45.0** |
| Tier 1, rack 32 + pack 64 | 50 / 45 / **50** | 9 / 14 / **9** | 50 / 55 / **49.5** |
| Tier 2, rack 32 | 46 / 41 / **46** | 9 / 14 / **7** | 34 / 39 / **32.7** |
| Tier 2, rack 32 + pack 64 | 60 / 55 / **60** | 12 / 17 / **10** | 37 / 42 / **36.2** |

The no-part columns reproduce (the `ignore` rows of the gas table): liner 2, rack 32: 5 reach, 41 gas deaths, 72 gas hull; with the pack: 13, 47, 79 (78.6). The part does not change a pod without it.

What else the part did to the bores:

| 100 bores | No part, 32 | Tier 1, 32 | Tier 2, 32 | No part, 32 + pack | Tier 1, 32 + pack | Tier 2, 32 + pack |
|---|---|---|---|---|---|---|
| Reach layer 2 | 5 | 36 | 46 | 13 | 50 | 60 |
| Deaths by last cause: lava / gas / landing / crust | 39 / 41 / 0 / 15 | 42 / 6 / 0 / 16 | 37 / 7 / 0 / 10 | 23 / 47 / 0 / 17 | 20 / 9 / 0 / 21 | 18 / 10 / 0 / 12 |
| Hull lost per bore: lava / gas / landing / crust | 24 / 72 / 0 / 2 | 30 / 45 / 0 / 10 | 31 / 33 / 0 / 12 | 11 / 79 / 0 / 4 | 12 / 50 / 0 / 14 | 14 / 36 / 0 / 16 |
| Hits over 20 hull: gas | 150 | 97 | 72 | 163 | 106 | 79 |
| Gas blasts a bore (ticks that lost hull to gas) | 1.9 | 1.0 | 0.8 | 2.1 | 1.2 | 0.9 |
| Steps aside from a pocket a bore | 0 | 3.1 | 2.4 | 0 | 3.4 | 2.7 |

- **Tier 1 equals its bound.** It reads the same cells with the same rule, so it reproduces the bound's numbers (36 / 6 / 45 and 50 / 9 / 50, to the bore).
- **Tier 2 equals its bound, and gas is still a cost.** 46 and 60 reach layer 2, the bound's own numbers, with 7 and 10 gas deaths and 33 and 36 gas hull a bore (bound: 9 and 12, 34 and 37). The part still leaves 0.8 to 0.9 blasts a bore: the pod steps aside where a side is clear (2.4 to 2.7 times a bore) and bleeds where none is. How the cost was set is under Decisions.
- **The crust is the next cap, and leads in one column.** With the part the crust ends 16 and 21 of the tier 1 bores (it is the largest cause in the tier 1 column with the pack: 21 against 20 in lava and 9 in gas), and 10 and 12 of the tier 2 bores. Crust hull is 10 to 16 a bore. Filed as [#378](https://github.com/pkeppeler/deepcharter/issues/378).
- **Cost of the part.** 5% and 10% of the drill; and the pause, 3 seconds for each pocket the pod could not step round (about 0.8 to 0.9 blasts a bore at tier 2).

**Decisions (A).**
- Two tiers, $400 and $1,000: 2 and 4 layer 2 runs of a Mole with tier 2 parts and the part's own drill penalty (`EconomyAffordabilityTest`: $336 and $313 net a run). #373's prose says 3 runs for tier 2; the band is at most 4, the liner's tier 2 band at the same price, and tier 2 stays at $1,000 beside it (3 runs would need $937 or less).
- **The bleed cost is the larger of 45% of the hull and half the blast, never more than the blast (`bleedHullShare` 0.45, `bleedBlastShare` 0.5).** It was set by measurement, three times, on the tier 2 columns (reach / gas deaths / gas hull, rack 32, then with the pack; bound 46 / 9 / 34 and 60 / 12 / 37):
  - A quarter of the blast: 59 / 2 / 9.5 and 80 / 0 / 10.7. A bleed that cost 5 to 10 hull never needed the pilot to read SEEPAGE: drilling on always beat stepping aside.
  - At most a quarter of the hull (a flat 25): 59 / 2 / 20.3 and 79 / 2 / 22.8. Still a flat price at any depth.
  - Larger of 35% of the hull and half the blast: 56 / 7 / 27.3 and 72 / 10 / 30.7, 10 and 12 reach over the bound.
  - Larger of 45% of the hull and half the blast (kept): 46 / 7 / 32.7 and 60 / 10 / 36.2, which is the bound within 3 hull and no reach over it. With a side clear, stepping aside (no pause, no hull) is the better play again; the bleed is the floor when every side is marked.
  - A blast of layer 1 costs 36 to 51 hull on a stock Mole, so the cost is about the blast down to the bottom of the layer, and the bleed is mostly the pause and a cap at 45. Below layer 1 (the radiator and hull parts change both sides of this) the cap and the half-blast term are what scale it. The knobs are in `PodSounderTuning`.
- The marks are server state, synced as an attachment, not read by the client from its blocks: the client reads the same state as the bot.
- The marked region at tier 2 is the footprint 4 slabs down, and the 2 columns beyond each edge from the top of the pod's box to its landing slab. A pocket deeper than the landing slab at the side is not marked: it is not on a sidestep's way.
- The bleed is a pause before the pod bores the slab (any slab, down or sideways, that holds a pocket, so a pocket in a sidestep is bled too), not a key the pilot presses.
- A pod whose own drill opens the pocket is the only one that takes the bled cost: another pod in reach takes the whole blast, even with a tier 2 sounder (tested).
- The marks clear when the part is gone; the hiss plays only with a pilot seated; the HUD shows BLEEDING SEEPAGE while the drill waits on a pocket in any direction it bores.
- A pod that stops drilling in the pause starts the pause again (tested). A pocket mined by hand during the pause removes it: the slab bores at its own drill time (tested).
- The hiss is one sound (`pod.seep_hiss`, a thin whistling leak of our own), repeating faster as the pocket nears.
- The handbook's "Staying Safe" chapter gets a second page about the sounder (`staying_safe.text.2`). The first page is the canon text, untouched.

**Knobs.** `PodSounderTuning` per tier: `slabsBelow` (2, 4), `sideReach` (0, 2), `drillSpeedPenalty` (0.05, 0.10), `bleedPauseTicks` (0, 60), `bleedHullShare` (1, 0.45), `bleedBlastShare` (1, 0.5); `hissTicksPerSlab` (12). `UpgradeTuning` prices (400, 1000). `theme/hud.json` `podSounderColor`. The `pod.seep_hiss` sound.

**Open questions.**
- The crust ends 16 to 21 of 100 tier 1 bores and 10 to 12 tier 2 bores, and leads in the tier 1 pack column. [#378](https://github.com/pkeppeler/deepcharter/issues/378) holds these numbers (what a repair, or a pause before the crust, would answer).
- Should a vented pocket leave a mark (a scar block, or a beacon on the charter's map) so the next pod steers round the shaft's pockets? (From #368.)
- Should the bleed be a hand action first, like hand lining, before tier 2 automates it? (From #368.)

## Fuel per descent (#289, A)

**Problem.** #231 measured about 20 slabs a tank and about 10 tanks for a bore from the top of layer 1's rock to the breach, but its bot refuelled underground. Can a charter reach layer 2 at the pace the economy assumes (4 layer 2 runs for the Prospector, PR 206)?

**Verdict: reachable once, not repeatedly. The 4-run pace needs a way back down.** The layer 2 runs in `EarlyRunModel` start at the bottom of layer 1's shaft with a full tank. Two facts decide whether a pod can be there.

1. **A pod could not drive back down its own shaft.** The hull paid by distance fallen, so a braked fall cost the hull of a free one and a stock hull survived 23 blocks of 192. [Hard landings (#319)](#hard-landings-319-a) changed the rule to impact speed: a braked descent is safe and costs fuel (`EarlyRunModel.driveDownLitres`), which the layer 2 runs now include.
2. **A bore down has to carry its fuel.** There is no pump underground. The only field refuel is a fuel item fed to the parked pod (coal 2 L, charcoal 1 L, biofuel 3 L; see [Solid fuel](#solid-fuel-1280-a)), by reading the code, not tried in play.

Burn of a one-way bore of all 192 slabs, in the deepest zone, with no climb (`EarlyRunModel.boreLitres`): **139 L** when the section was written; **20 L** after #963 and **29 L** after #1596 raised the burn by 1 / 0.7. The tank tier sets how many tank-fulls that is:

| Tank tier | Litres | Tanks for the bore |
|---|---|---|
| 0 (stock) | 10 | 3 |
| 1 | 13 | 3 |
| 2 (the Mole's best) | 17 | 2 |
| 3 | 22 | 2 |
| 4 | 30 | 1 |
| 5 | 45 | 1 |
| 6 | 65 | 1 |

The tanks column is as of #1596 (29 L, tanks of 10, 13, 17, 22, 30, 45 and 65 L; they were 15, 25, 40, 60, 100 and 150 L above the stock 10 L, and 3, 2, 1, 1, 1, 1, 1 refills). The Decision below is the 139 L history: its argument still holds at 29 L.

- **Once is possible.** Now (#1596, 29 L), a Mole with the tier 2 tank of 17 L bores layer 1 with 6 coal (12 L) fed on the way and arrives about empty, or with a reserve tank and arrives with about 13 L. When this section was written (139 L), the same pod needed its tank of 25 L, as tier 2 was then, plus about 57 fuel items (114 L), or 45 with a reserve tank. Either way a 192-block climb is behind it.
- **Repeatedly is not.** A second layer 2 run starts at the surface again, and the shaft cannot be driven down. Each run would be a fresh bore. The Prospector restore's runs (`EconomyAffordabilityTest`) need a pod that can start a run at the shaft bottom: by the braked drive down (#319), or an outpost with a fuel pump and a sell terminal there (SPEC section 11, built at depth). Both are built: [Hard landings (#319)](#hard-landings-319-a) and [Outposts (#320)](#outposts-at-the-layer-1-floor-320-a).
- **Model limits (A).** The bore is counted from the top of the layer. The rock starts at y 150 to 170, so the true bore is shorter, by a tenth or less. The bore also takes the dearest zone's drill time for all of it. Both overstate the litres.

**Decision (A).** No tuning change. A tuning fix cannot work: to bore 139 L on one tank the tier would have to be 6 ($125,000), and to make a 192-block drop survivable the fall damage would have to be near zero, which removes the hazard. Both fixes are new mechanics, so they are not built here (follow-up issues in the PR). `EconomyAffordabilityTest` now pins the numbers above and the Prospector run count, so a change to fuel, tanks, hull, fall damage or layer 1's height shows here.

**Ladder (candidates, in the order of effort).**
1. By hand: a stack of coal and a one-way bore, then the Prospector wreck's salvage. Works once (today).
2. Impact-speed fall damage (built, #319): the hull pays for the speed at landing, as in Motherload, so a rotor-braked descent is safe. It costs the thrust burn on the way down (about 0.3 L per 20 blocks in the PodCargoFuelTest drops, so about 3 L for the shaft) and the pilot's attention, and it makes the rotor matter in the dive.
3. Outposts (SPEC section 11) at the layer 1 floor, with a fuel terminal: the pod starts each layer 2 run there. The charter builds it once and every pod shares it. Built, #320. Since #1063 the layer 3 floor takes one too ([Outposts at the deeper floors](#outposts-at-the-deeper-floors-1063-a)).
4. Mastery: a bigger tank or hull makes the one-way bore short (1 tank at tier 6, or a hull that takes the drop).

**Trade-offs.** Impact-speed damage makes falls readable and gives the rotor a second job, but it softens the fall hazard in the layers below. Outposts give the charter something to build and defend, but need layer 2's terminals, so they cannot be the first fix.

**Knobs.** `PodTuning.Movement` (`hardLandingSpeed` 0.7, `hullDamagePerSpeed` 50), `PodTuning.Fuel` (`tankLitres` 10, the burn rates), `UpgradeTuning` tank and hull values and prices, `pod_fuel/*.json`, the layer height (192).

**Open questions.**
- Is the first descent meant to be the one-way bore with a stack of coal? The handbook's chapter 6 ("Your first breach") should say so if it is.
- Should the descent's own ore count towards the first layer 2 run's income? It is not counted.

## Solid fuel (#1280, A)

**Problem.** Coal, charcoal and biofuel each gave 2 L, stacked to 64 and weighed nothing, so one slot was 128 L. A player could fell stalks, smelt a pile of charcoal and carry a free tank of fuel: no tension, and the pump was pointless ([user playtest, 2026-11-25](https://github.com/pkeppeler/deepcharter/issues/1280)). The campaign world also grows no crops, so biofuel could not be crafted at all ([#1288](https://github.com/pkeppeler/deepcharter/issues/1288)).

**Intent.** Solid fuel exists for **the field, where there is no pump**: a stranded pod, a deep bore, an outpost with no pump built yet. It is bulky, heavy and sooty, and it costs more per litre than pump fuel once the soot is paid for. It is never the better way to fill a tank at the colony. The cost is not a dollar a trip (a trip burns a litre or two, a few dollars on a $120 haul). It is the slot, the weight, a service that cannot be skipped, and the hours of fetching.

**What it does.** Each change copies something in the game:
1. **Solid fuel is bulky and heavy.** Coal, charcoal and biofuel stack to 16 (a default `max_stack_size`, through Fabric's `DefaultItemComponentEvents` for the vanilla items). They carry a `CargoWeight` (ADR 0097), counted by the same `OreEncumbrance` as ore: a pack slows a person on foot (the Ore/Fuel status, once Ore-laden, names both), and what the pilot carries cuts the pod's lift through `PodEvents.EXTRA_MASS`, as cargo does. A one-time line says why the first time a person carries a load of fuel with no ore in it.
2. **Fuel grades.** Charcoal gives 1 L, coal 2 L, biofuel 3 L (`pod_fuel/*.json`). Biofuel is the best solid per slot (48 L, against coal's 32 and charcoal's 16) and per mass, as the user asked ("more than coal"). It costs three stalk mash and three cooks for 3 L.
3. **Soot.** Burning solid fuel leaves soot in the engine (`soot` in `pod_fuel/*.json`: charcoal 1 L of soot a litre burned, coal 0.75, biofuel 0.1, pump fuel none). The soot is a pod attachment (`EngineSoot`, ADR 0097), and the engine pays for it in steps:
   - **Up to 3 L** (the grace): nothing.
   - **3 to 12 L**: the engine loses top speed and climb speed, in a straight line to 50% at 12 L, and burns more fuel, to +50%. At 4 L that is 5.6% slower and 5.6% more fuel; at 7.5 L, 25% and 25%. The pod's readout says so from the first percent: "ENGINE SOOTED 8 L: 25% SLOWER, 25% MORE FUEL". The loss was 29% between #1276 and #1594, to keep the pod ahead of a runner; #1594 retired that rule, so it is 50% again (see [Pod sprint](#pod-sprint-1276-1594-a)). Engine power is untouched, so the lift is.
   - **12 L and over: limp mode.** 30% of the speed and climb, twice the burn, and the readout says "ENGINE CLOGGED: LIMPING". The pod never stops, so one deep down can always climb home: the user's rule was a loss of efficiency until a service at the colony, not a stranding.
   - **At the colony the gate is hard, once the repair station works.** A pod in limp mode on the surface will not drill (launch): the pilot reads "Clogged. Repair station: service it, or scrape the flue (free)." and sprint does nothing. Driving, flying and the station are free, so it can reach the station. Both ways out are the repair station's, the last terminal of the repair chain, so until it is repaired (or its saved state cannot be read) the gate is off: a limp pod launches, slow and thirsty, and no line sends the pilot to a station that does not work. The HUD's limp line names no station for the same reason.
4. **Service.** The repair station's SERVICE ENGINE row clears the soot for **$10 a litre**, dearer than hull repair (the parked pod, the charter's account, a refusal for a clean engine, a wreck or unreadable soot). The row shows only once the pod has a litre or more of soot. A service of a full limp engine is $120, a trip's haul. **An account short of the whole bill buys a part service**: as many whole litres as it pays for ("SERVICE 3/13 L ($30)" from $35), so the service never refuses only because the bill is bigger than the account. Short of $10 the row says "SERVICE: $10 A LITRE" and cannot be pressed.
5. **The free flue scrape (no softlock).** Limp mode holds a pod at the colony, and a charter with $0 cannot pay for a litre, so a first-tank pilot on coal would be stuck. A pod in limp mode at the colony's repair station gets a second row, "SCRAPE FLUE (FREE, SLOW)" (`FlueScrape`). The pilot waits at the station for **60 s** (the row counts down) with the pod parked there, and the scrape leaves **11 L**, a litre under the limit: the pod launches, 26% slower and burning 44% more, and the paid service is still the way to a clean engine. It costs time, not money. It stops and clears nothing if the pilot walks out of the station's reach or leaves the game, or the pod is driven off, flies or drills; the pilot hears why. The server decides on the pod's tick. The row is not offered, and the action is refused, below the limit, away from the colony, or while a scrape runs.
6. **Biofuel (#1288).** Three stalk mash (the colony's campfire meal, `deepcharter:stalk_meal`, cooked from a fungal stalk) are fermented into one biofuel, shapeless, at the crafting grid. Stalks grow on crater floors and in layer 1's caves ([SPEC](../SPEC.md)). The old recipe (four crops) and the `biofuel_crops` tag are gone. It is the cleanest solid, not clean: its soot is 0.1 L a litre, a seventh of coal's.
7. **Reading what burns (#1438).** A playtester's engine sooted after a pump fill: charcoal fed earlier was still in the tank, and solid litres burn first, so nothing told them why. The soot account now keeps the solid fuel's item id while it holds one fuel (version 2 of the attachment; version 1 loads with no name, and a mix of fuels has none). The rule itself is unchanged.
   - The plain readout's fuel line always says what burns, in the FUEL tab's short names: "Fuel 78% (PUMP)", or "Fuel 70% (CHAR 3 L)" with the solid litres left (rounded up; MIX for a mix), and it changes back when the last litre has burned. An empty tank's line is the plain "Fuel 0%". It adds no line: at 320 x 240 a sprinting, sooted pod's readout has no room for one above vanilla's title.
   - The cockpit's FUEL title tab always names the burning fuel, in place of the word, so the status budget does not grow: the tab holds 4 letters, as it did for "FUEL" (since #1625 the tab is 37 px, sized for the wider of its title and its value), and at the least GUI it stands 2 px from the HULL tab. PUMP is pump fuel, COAL `minecraft:coal`, CHAR `minecraft:charcoal`, BIO `deepcharter:biofuel`, MIX a mix or a datapack fuel with no short name (lang keys `deepcharter.fuel.short.*`, each at most the width of "FUEL", which `tools/tests/test_cockpit_ribbon.py` checks, and the tab is sized for the widest). An empty tank reads plain FUEL, not PUMP: nothing burns, and PUMP would claim pump fuel does. The handbook's controls sheet after the cockpit's lists the names.
   - The cockpit's plate gets no row for it: the tab already names the fuel, a row in the calm state would take the status from 7.4% of a 427 x 240 screen to 9.7%, past the 9% budget (#1625's figures, with the plate down to the bay's count) (`tools/cockpit_ribbon.py`), and a row only for solid fuel pushed a full plate over the seated hotbar at 854 x 480. The solid litres left show on the plain readout and the pump's screen.
   - The first-soot line names the cause: soot from coal or charcoal burned earlier, solid fuel burns first, and only a service clears soot, not a pump fill.
   - The pump's screen says, under its header, "CHARCOAL STILL IN THE TANK BURNS FIRST: 3 L" and "ENGINE SOOTED: SERVICE AT THE REPAIR STATION" (soot past the grace) for the pod it fills, so the pilot reads it before paying and after.
   - The HUD's soot line does not add the solid litres still to burn: the fuel line above it already says them, and the soot line is the plain readout's widest.

**What the player pays.** Per litre, over the services the engine forces (`FuelTripEconomyTest` burns a fuel until the engine has been forced into limp mode and serviced three times, paying the real bill):

| Fuel | L an item | L a slot | Mass an item | Mass a slot | Soot a litre | Cash a litre (with services) | Trips between services (stock Mole) |
|---|---|---|---|---|---|---|---|
| Pump | | any | 0 | 0 | 0 | $1.00 | never |
| Biofuel | 3 | 48 | 0.5 | 8.0 | 0.1 | $1.00 | 75 |
| Coal | 2 | 32 | 0.6 | 9.6 | 0.75 | $7.53 | 10 |
| Charcoal | 1 | 16 | 0.4 | 6.4 | 1 | $10.07 | 8 |

Before: coal, charcoal and biofuel 2 L, stack 64, no mass: 128 L a slot. Coal and charcoal cost more cash a litre than the pump, which is the only thing a pump-less trip trades away. Biofuel costs the same cash a litre as the pump ($1.00, its litres free at the pump and its soot light) and is paid for in effort instead, below.

**What the effort is.** Nothing is invented. The test derives it from the game's data: a fungal stalk takes 7.5 s to fell bare-handed (the block's destroy time), a coal block 9.4 s with a stone pickaxe for 9 coal, and the recipes cook for 200 ticks (furnace, charcoal), 100 (smoker) and 600 (campfire) for the mash. Cooking runs by itself, so there are two bounds: hands-on only (the felling and mining), and waiting for each cook in turn. A charcoal item is one stalk, 7.5 s hands-on, 17.5 s waiting. A biofuel item is three stalks, 22.5 s hands-on, 37.5 s waiting with a smoker. The trip adds the 45 s a colony trip spends off the pod ([Crafted first-tier parts](#crafted-first-tier-parts-536-a)).

**Measured.** Layer 1, topsoil claims, the same trip burned many times (`FuelTripEconomyTest`, 1.39 L for a stock Mole, 5.65 L with a tier 3 tank):

| Trip | Pump | Biofuel | Coal | Charcoal |
|---|---|---|---|---|
| Stock Mole: net a trip | $123.61 | $123.37 | $112.79 | $107.99 |
| Stock Mole: a minute, hands-on / waiting | $104.46 | $88.98 / $81.06 | $94.20 | $77.46 / $64.45 |
| Tier 3 tank: net a trip | $384.95 | $383.81 | $334.60 | $320.60 |
| Tier 3 tank: a minute, hands-on / waiting | $153.19 | $114.23 / $97.79 | $129.81 | $94.71 / $70.49 |

- Pump fuel earns more a minute than every solid fuel, biofuel included, at both bounds and on both trips. Pump is the cheapest of the soot fuels in cash a litre ($1.00 against coal's $7.53 and charcoal's $10.07), and **on the stock trip it earns 10.9% a minute more than coal** (18% on the tier 3 trip). The test asserts at least 10% on the stock trip: a pump that felt pointless against coal at a 2% gap now has a margin a player feels.
- **Biofuel nets about what pump fuel does a trip** ($0.24 less on the stock trip, $1.14 less on the tier 3 trip), because its soot is light and its litres cost nothing at the pump, and the $10 service has made that soot cost what the pump's litres do. The effort is the cost: the 22.5 s of felling an item takes. It cannot match the pump a minute even if an item took no time to prepare (the break-even is -0.25 s on the stock trip and -0.20 s on the tier 3 trip, against the 22.5 s derived). The test asserts it stays below the pump even if felling were twice as fast, and prints the break-even.
- **Scraping is not a strategy.** A coal pilot who never pays and only scrapes, a minute at the station each time, earns less a minute than one who services and than the pump: $86.31 against $94.20 and $104.46 on the stock trip, $122.48 against $129.81 and $153.19 on the tier 3 trip. The test asserts both, so a change to the scrape's time or what it leaves cannot quietly make it the better way.
- The loss of speed and climb is not counted in the trips' time, which favours the solid fuels.

**Early game.** No first-run number changes: the first tank, the first trips (`PodFuelTripTest`) and the upgrade economy (`EconomyAffordabilityTest`) use the pump or a clean engine. What gets harder is the field refuel: a stack of coal is 32 L, was 128 L. The worst case, a pilot who runs on coal from the start (`FlueScrapeTest` pins its way out):

| | |
|---|---|
| Starting cash | $0 (a charter is founded with an empty account) |
| First trip's haul | about $124 net on pump fuel, $113 on coal over its services (stock Mole, layer 1, `FuelTripEconomyTest`) |
| Coal soot a trip | about 1.04 L clean (1.39 L burned at 0.75 L a litre), more as the engine fouls and burns more |
| Trips to limp | 10 on coal (charcoal 8, biofuel 75) |
| A full service at limp | $120 to $130, about a trip's haul |
| A flue scrape | free, 60 s at the station; leaves 11 L, 44% slower and 44% more fuel |
| After a scrape | the next coal trip goes limp again about two thirds of the way through (1 L of headroom at 1.44 times the burn); below the surface limp mode slows the pod and never stops it, so the trip comes home |
| A part service | whole litres at $10: $35 clears 3 L, a $113 haul clears 11 L, which takes a scraped engine from about 12.5 L to 1.5 L, under the grace |

So a broke pilot scrapes once, makes one slow trip, and pays for a near-full service out of its haul. The scrape is not a way to skip the service: it leaves the engine a litre from the limit, so a pilot who only scrapes runs about the last third of every trip limp, at 30% speed and twice the burn.

**Pod sprint (#1276).** Built as planned here: sprint multiplies the burn per second beside the engine's soot factor, so a sprinting pod on charcoal soots 29% more per block. [Pod sprint](#pod-sprint-1276-1594-a) has the numbers.

**Trade-offs.** A stack of 16 and a weight make a bore with carried fuel a real load, and the soot makes charcoal the poorest fuel. Coal is the best of the solids at cash a litre among the sooty ones, with one source (the colony's coal blocks). Biofuel is the best per slot and the cleanest, and the dearest in effort. Limp mode is a pace penalty and a trip to the station, never a stranding, and the flue scrape means it is never a softlock: money buys a clean engine, time buys a slow one. The service is paid at the colony, so a pilot who burns solid fuel at depth pays when they come home.

**Not built.** A flue brush (a field consumable that clears part of the soot): it needs a recipe, a texture and a use action for something the repair station already does at the colony, so it is left out. The speed loss is not in the drill: the drill is its own track.

**Knobs.** `FuelTuning` (`solidStack` 16, `weight`, `soot`: grace 3, limit 12, 50% loss and +50% burn at the limit, limp 30% and x2, $10 a litre, a scrape of 1,200 ticks that leaves 11 L), `pod_fuel/*.json` (litres and soot an item), `recipe/biofuel.json`, `EngineSoot.QUANTUM` (0.1 L), `PodTuning.Fuel`.

**Open questions.**
- Should a hangar part (a filter) cut the soot? A candidate for a later track.
- Should the speed loss reach the drill?

## Outposts at the layer 1 floor (#320, A)

**Problem.** The layer 2 runs of `EarlyRunModel` started at the surface: the pod drove down the 192-block shaft, bored, and climbed the whole shaft back to the pump and the processor in the colony. The shaft's climb ate most of the tank (a Mole with tier 2 parts bored 31 slabs a run) and there was no pump or buyer underground. SPEC section 11 puts player-built outposts at depth with a sell, fuel and repair terminal.

**What it does.** A charter crafts an **outpost kit** (four Bronzium, two Ironium, a pump motor, an ore feeder and redstone: $300 of ore, under one layer 2 run) and uses it on the top of a block at the layer 1 floor (and, since #1063, at layer 3's: [Outposts at the deeper floors](#outposts-at-the-deeper-floors-1063-a)), within 8 blocks of the top of the breach crust (`OutpostTuning.floorBand`). It unfolds a lit steel hall cut into the rock round that block, in the colony kit:
- 9 by 9 inside and 5 high, plated walls and ceiling, a concrete floor, corner posts, six wall lamps (the same sodium lamps as the colony), four of them in the top row, over a Hauler parked against a wall ([#2550](#the-hauler-and-convoy-nine-2550-a)).
- The colony's own **fuel pump** and **ore processor** (the sell terminal) stand against the north wall. They are the same blocks, so they work once the town has power (the power is world-wide) and a pod parked in the hall is served as it is at the colony.
- The middle 3 by 3 of the floor is left as it was, ringed with a hazard band: a pod drills down to layer 2 from the hall. It is the breach crust when the kit is used on the crust top, and plain rock when it is used higher (up to the floor band), which the drill still bores. A pod wider than the pit takes the band too: [A Badger through an outpost](#a-badger-through-an-outpost-2355-a). The middle 5 by 5 of the ceiling is left as it was too, so a shaft that ends over the hall stays open and a pod drops in. A pod that climbs out of layer 2 arrives in the hall (the crossing keeps the column).
- A charter has one outpost a layer. The kit is refused off a floor that takes it (layer 1's, and layer 3's and deeper since #1063), on a side face, without a charter, with a block entity (a terminal) in the way, with anything but a loose item or orb (and the builder) in the hall (`occupied`, which names the first: a mob, another player, a pod; `occupied_items` names the player whose items they are, see below), within 10 blocks of another outpost's middle (`overlaps`: the halls would cut into each other), and a second time. A refusal is made before the first block and keeps the kit, so the cut never deletes a build or buries an entity. A refused kit stays in the hand. The hall's blocks are Company property, unbreakable in survival like the colony's, so an outpost is never destroyed (SPEC section 11).
- **Loose items and XP orbs are swept, not refused (#1055, A).** A dropped stack or an orb in the hall's volume does not block the kit: once every check has passed and before the cut, each item goes into the builder's inventory and each orb pays all the experience it holds (a merged orb is touched once for each orb it merged, as vanilla pickup does, so mending repairs gear as it does at a pickup; an orb loaded holding none is discarded unpaid), and the entity is discarded as its contents move, so nothing is duplicated, lost or entombed. A refused kit sweeps nothing. A dropped stack is hard to see once the outline is up, and a mob or a crewmate is a fair reason to wait.
- **Overflow lies outside the shell (#1055, A).** What does not fit the inventory lies at the builder when the builder stands outside the shell. Else, after the cut, it lies on the first of: the cell just outside the wall on the builder's side if that is air; an air cell with a sturdy top under it, up to 4 cells further out on that line and in no other outpost's hall; a cell inside the new hall that the cut leaves as air (not entombed, and not lootable, as the hall is sealed). No block is ever set, so a neighbour's wall, a placed block or a fluid is never carved.
- **Another charter's items are not swept (#1055, A).** An item thrown by a player who is not on the builder's charter refuses the kit (`occupied_items`, naming that player), so a build never loots another crew's death pile and never buries it. The builder's charter's items, and items nobody threw, are swept. An item whose thrower is offline or unloaded counts as nobody's.
- **The terminals are the owner's, unless the owner shares (#752, A).** A pump or a sell terminal at depth serves the charter whose hall it stands in (`OutpostAccess`, wrapped round every pump and processor action). Another charter is served only while the owner's Director has opened the charter's outposts to others; a terminal that stands in no hall (one placed by hand) serves no one (`not_yours`).
- **Sharing is one charter setting, default off** (`Charter.outpostsShared`, charter data version 3; older saves read as closed). SPEC section 6 gives the toggle to the charter, not to each outpost. Only the Director may flip it, as only the Director answers applications; crew see its state. It is on the contract terminal: the Director's `OUTPOSTS: PRIVATE/SHARED` button, and for crew a status line ending `OUTPOSTS SHARED.` or `OUTPOSTS PRIVATE.`. A guest at a closed hall is told `message.deepcharter.outpost.closed`, and at a dormant charter's hall `message.deepcharter.outpost.closed_dormant`.
- **A dormant charter's outposts are closed to guests.** A charter with no Director cannot close its outposts, so `OutpostAccess` refuses a guest while the owner is dormant. The flag is kept: a revived charter is open again as it was left.
- **A guest pays the outpost's own prices and the owner takes no cut.** Rates read the level, not the charter (`OutpostRates`), and SPEC section 6 forbids money passing between charters.
- The shell is sealed against lava and gas before the cut (`RoomSeal`), and the outposts are saved per charter in `OutpostData` (version 1, `Unreadable` fallback).

**What it costs to run.** Prices depend on the level the terminal is in (`OutpostRates`), so every pump and sell terminal underground is an outpost's: a litre costs 2 times the colony's ($2) and ore pays 80 percent of its value (Ironium $24, Bronzium $48, Silverium $80, Goldium $200, Platinium $600, Einsteinium $1,600). SPEC says outposts sell at worse rates, so the surface trip still matters: for the 25 percent that these terms take from a run, for the upgrade, repair and hangar terminals, which stay in the colony, and for the first descent. The screens read the same rates, so what they show is what is charged.

**The model.** `EarlyRunModel.layerTwoRun` starts at the outpost with a full tank: no drive down the shaft, a climb of only the slabs bored, and the outpost's prices. The first descent is one braked drive from the surface (2 L).

| A Mole with tier 2 drill, tank and bay, layer 2 upper levels | Slabs | Litres | Net | Prospector restore ($1,390) |
|---|---|---|---|---|
| Before (from the surface) | 31 | 24.7 | $348 | 4 runs |
| After (from the outpost) | 48 | 24.4 | $413 | 4 runs |

The run count is the same, 3.36 against 3.99, so the Prospector pace of PR 206 holds. The outpost's prices take 25 percent of what the same run nets at the colony ($553).

The net rose 19 percent, so every price pinned in runs of a layer 2 run got relatively cheaper. Runs are the price over the net of the run that pays for it ($348 before, $413 after; the liner and the sounder use their own pods' runs, with the drill penalty each adds, $300 to $364 and $313 to $375). The bands are those of `EconomyAffordabilityTest`, a whole number of runs as a maximum, or a range for a consumable:

| Item | Price | Runs before | Runs after | Pinned band |
|---|---|---|---|---|
| Console tier 2 | $500 | 1.44 | 1.21 | at most 2 |
| Console tier 3 | $1,250 | 3.59 | 3.02 | at most 4 |
| Radiator tier 2 | $1,250 | 3.59 | 3.02 | at most 5 |
| Thermal scanner tier 2 | $500 | 1.44 | 1.21 | at most 2 |
| Liner tier 2 | $1,000 | 3.33 | 2.75 | at most 4 |
| Seep sounder tier 2 | $1,000 | 3.20 | 2.67 | at most 4 |
| Hull nanobots | $345 | 0.99 | 0.83 | 0.25 to 1 |
| Plastic explosives | $300 ($400 since #1458: 0.88 of today's $455) | 0.86 | 0.73 | 0.25 to 1 |
| Quantum teleporter | $690 | 1.98 | 1.67 | 1.5 to 2 |
| Matter transmitter | $1,390 before, $1,500 after | 3.99 | 3.63 | 3.5 to 4 |
| Tier 3 drill | $1,250 | 3.59 | 3.02 | none (logged against the bitten slab) |

Every band holds after the change. The matter transmitter is the one price that fell under its band at $1,390 (3.36 runs at the new net), so it alone was raised, back to the $1,500 it had before #319.

**Trade-offs.** The outpost saves the shaft climb and turns the run into a loop in layer 2, but it pays less for the same ore and charges double for the fuel, so a pilot who is carrying a full bay out of a deep run weighs the climb against the discount. It is one more thing to build before layer 2, at the price of an ore stack that a first layer 2 run replaces.

**Knobs.** `OutpostTuning` (`sellPercent` 80, `fuelPriceFactor` 2, `floorBand` 8), the kit's recipe (`data/deepcharter/recipe/outpost_kit.json`), the hall's size (`OutpostBuilder`), `Consumable.MATTER_TRANSMITTER` ($1,500).

**Open questions.**
- Beds, storage and a repair terminal belong to an outpost in SPEC section 11 and are not built here. The repair terminal waits for a repair price that is not the colony's.
- Rated materials (SPEC section 11: an outpost built below its depth's rating is uninhabitable) matter from layer 3 on. The deeper floors take the kit since #1063: [Outposts at the deeper floors](#outposts-at-the-deeper-floors-1063-a).

## Outposts at the deeper floors (#1063, A)

**Problem.** The kit worked only at the layer 1 floor, and layers 1 and 2 ask no rating (ADR 0076), so the outpost that leaks (#993) could not happen in play: every hall a player could build held.

**What it does.** The kit works at the floor of layer 1 and of every layer from layer 3 down that has a band (`OutpostBuilder.takesKit`, `OutpostTuning.deepFloorsFrom` 3): within `floorBand` blocks of the top of that layer's floor crust, as at layer 1. The hall is the same hall, and it stands in that layer, so `OutpostHabitability` judges it against that layer's row. A charter still has one outpost a layer, so it can hold one at layer 1's floor and one at layer 3's. Everything else that reads an outpost already keyed it by its layer (terminal access, prices, settling, visits, the incident report); the overlap check now compares halls of the same layer.

**It leaks as built.** The kit leaves its floor's middle (the crust, or the rock above it) and its ceiling hatch (the rock above) as they were, and neither holds layer 3's pressure 2. So a fresh layer 3 hall leaks: the suit keeps running inside at half the outside rate, and the pump's risk line says what leaks. The builder is told the moment it unfolds. The action bar says "Outpost up, but its shell leaks: read the chat" in place of "Outpost up", because the bar fades and a player who reads only it would see success. The chat line (`message.deepcharter.outpost.built_leaks`) names the axes, the parts that leak (the floor's middle, the ceiling hatch, or the kit's plating should a deeper row ever ask more than the plates hold; `OutpostBuilder.partOf`), and slag brick as the fix, and points at the fuel pump terminal for what is left. Slag brick is named because it holds every built layer, which `DeepOutpostTest.slagBrickHoldsEveryBuiltLayer` pins. Patched with slag brick or green shale, the hall holds and refills the suit. This is the hand stage of the ratings ladder: the kit gives a shell, the crew finishes it from the layer's own rock.

**Which floors (A).** Layer 2's floor takes no kit. Layer 3's runs start at the layer 1 floor's outpost and drive down layer 2's shaft (`EconomyAffordabilityTest` measures them that way); an outpost at the foot of that shaft would take the climb out of every layer 3 run, a pacing change of its own. Layer 2 asks no rating, so a hall there could not leak either. Its refusal gives the cause and the fix: "Layer 2 is served from layer 1's floor: set the kit there" (`served_from_above`).

**The unbuilt depth takes no kit.** It has no band (`LayerChain.layerAt` is empty there), so it has no floor, and the kit is refused as on the surface: "The kit works only at the floor of layer 1 or layer 3" (`not_here`). Every built layer has a rating row (a test pins `RatingTuning.layers` to the bands), so a hall the kit builds always has a row to be judged by; `OutpostKit.leakLine` fails loud if one does not. A layer added below layer 3 takes the kit by the same rule, and the `not_here` line then needs its new floor named.

**Knobs.** `OutpostTuning.deepFloorsFrom` (3).

**Open questions.**
- A layer 3 floor outpost is the bottom of the campaign: below its pit lies the unbuilt depth. It serves a pod that bores to the floor (sell and refuel before the climb), not the start of a run.
- A layer 2 floor outpost, if wanted, comes with a re-measure of layer 3's pacing.

## A Badger through an outpost (#2355, A)

**Problem.** The Badger bores 4 x 4 and a hall's pit is 3 x 3. A slab is refused whole, so a Badger that came down its shaft through the 5 x 5 hatch stood on the hazard band and could not go on, and nothing said why.

**What it does.** The drill takes the hazard band as well as the pit when the pod's slab covers the whole pit and stays inside the band's outer edge (`OutpostFloor.opensFor`). The pit and its band are 5 x 5, right under the hatch, so a pod wider than the pit that fits the hatch is always over them: no steering. A slab 4 wide has no middle block, so the hole reaches 1 block from the middle to the north and west and 2 to the south and east (or the other way for a shaft that came down on the other side). A Mole's or a Prospector's slab never covers the pit and any of the band at once, so both pass as before. The halls that stand need no change: the rule reads the outpost's record and the blocks that are there.

- **The hole is marked on foot.** Nothing stops a person who walks in, as with the pit a Mole leaves. The band is painted again on the footing that the hole now borders, so black and yellow still marks every edge. The terminals, posts, lamps and walls stand 4 blocks out and lose nothing.
- **A pad plate is never cut loose.** No new plate goes on the band. One laid there before keeps its floor: the drill refuses while the plate lies under it, and the bar says to move it.
- **The pace is the crust's.** The band has no hardness of its own (it is unbreakable by hand), so it cuts as breach crust does, which is what the pit is when the kit stands on the crust top.
- **Every refusal that stays says why**, every 2 seconds while the pilot holds on (`DrillRefusals`): the floor outside the band, the hall's walls and roof, a pad plate, and the last layer's crust.

**Pads beside the hole.** The hole stays open, because the pod climbs home through it. It is 4 x 4 after one Badger, which leaves a strip of floor 3 wide on two sides and 2 wide on the others, and 5 x 5 once a second Badger comes down at the other offset, which leaves 2 all round. A pad arrival therefore looks over the whole of its hall's floor, in half blocks, nearest the plate first (`PadLanding.inHall`). If no spot has floor under all of the pod, a pod may reach over the way down with floor under at least half of its cells, and it rests there. That is also how a Badger, which never fitted beside an open pit, now arrives. What is still refused (a hall full of furniture or people) says to clear the floor.

**A limit.** A kit used at the edge of a shaft 4 wide, not on one of its 4 middle blocks, still plates over one column of the shaft; the roof line tells the pilot who lands on it.

## Hard landings (#319, A)

**Problem.** Pod fall damage read the distance fallen (4 blocks free, 5 hull per block beyond), so a rotor-braked fall cost the hull of a free one and a stock hull survived 23 blocks. A pilot could never drive back down the charter's own 192-block shaft, which breaks Motherload's loop (bore once, then fly down it) and the economy's pace (#289). SPEC section 4 says "Hard landings cause damage", which the original game reads as impact speed.

**Rule.** The hull takes `(sink speed at landing - hardLandingSpeed) * hullDamagePerSpeed` hull points, where the sink speed is the pod's downward speed in blocks per tick when it lands (`HardLanding`). At or under `hardLandingSpeed` (0.7, 14 blocks per second) a landing is free. Gravity 0.08 and drag 0.98 give a free fall a terminal sink speed of 3.92, which costs about 225 hull, so a free fall of a deep shaft always wrecks a stock pod. A pilot who taps the rotor to hold the sink under 0.7 lands unhurt from any height, and burns fuel for it: holding a speed takes the rotor about half the ticks (`gravity / thrustAcceleration`), about 2 L for the 192-block shaft (`EarlyRunModel.driveDownLitres`; about 2.5 L measured). A seated rider takes no vanilla fall damage, the hull takes it (as for lava, #288); a wreck's crew and players outside a pod follow vanilla. The HUD shows "HARD LANDING", in `podHardLandingColor` of `theme/hud.json`, while the pod sinks faster than the damage speed.

**Calibration.** The old rule cost 10 hull for a 6-block fall and 30 for 10. The new one costs about 14 and 31 (free fall; 70 hull per block per tick). It is cheaper than the old rule from about 12 blocks on, because speed tops out and distance does not.

**Knobs.** `PodTuning.Movement` `hardLandingSpeed` (0.7) and `hullDamagePerSpeed` (70; 50 between [#1432](#the-sink-gauge-1432-a) and #1593), also `PodStats` (a part may change them), `theme/hud.json` `podHardLandingColor`, `lang pod.json` `hud.deepcharter.pod.hard_landing`, `EarlyRunModel.DRIVE_DOWN_SINK` (0.6, the model's assumed braked speed).

**Trade-offs.**
- It softens cavern falls: in the deeper layers a fall now hurts by speed, not depth. A pit of 20 blocks costs 56 hull, a fall of 40 or more wrecks a stock pod, and none of it grows with depth beyond that. The fall hazard is now "did you brake", so a hazard that wants depth to matter needs another source (a hull plating that cuts the speed damage, or a ceiling that drops).
- The rotor gets a second job on every descent, and the dive costs fuel and attention. A pod with no power (stranded, or a tow) cannot brake.
- A crew whose pod is wrecked by a fall still dies by the wreck rule (#67), not by fall damage.
- The drive down takes about 2 L of the tank before a layer 2 run starts. A run of a Mole with tier 2 parts nets $348, from about $375 or more. The Prospector restore money went from $1,500 to $1,390 to stay at 4 runs ($1,390 / $348 = 3.99). Three consumables were cut to stay in their bands at that income (`EconomyAffordabilityTest`): hull nanobots 350 to 345 (band 0.25 to 1.00 runs, now 0.99), quantum teleporter 750 to 690 (1.5 to 2.0, now 1.98), matter transmitter 1,500 to 1,390 (3.5 to 4.0, now 3.99). Both teleport items stay at the top of their bands.

**Open questions.**
- Should a part cut the speed damage (a landing-gear track), or lift `hardLandingSpeed`? It would be the hand-to-mastery step of the ladder: brake by hand, then buy a hull that lands hard.
- Should a free fall with a pilot hurt the pilot before the wreck? Today the wreck kills the crew.
- Should the HUD show the sink speed as a number as well as the warning?

## The SINK gauge (#1432, A)

**Problem.** Playtesters on the friends server could not tell how fast the pod was sinking until it hit. #1432 gave the pod a rotor ground cushion, a cheaper hard landing and a gauge. [#1593](https://github.com/pkeppeler/deepcharter/issues/1593) (user decision, 2026-11-27, at the friends playtest) reverted the first two: landings were too easy, and managing the touchy rotor was a good mechanic. The gauge stays.

**The buffer is a speed (user decision, 2026-11-25).** A landing is free at or under a sink of 14 blocks a second (`hardLandingSpeed` 0.7 a tick). A speed and not a drop height, because a gauge can show it while the pod falls and the pilot can act on it; a drop height is known only once the pod has landed, and the same drop is soft or hard by how the pilot braked. The cockpit shows it: while the pod is airborne and sinking, a SINK plate hangs under the ribbon's middle, below the altimeter, once the sink reaches 0.6 of the buffer (`sinkShowShare`, 8.4 blocks a second: a block bored straight down drops the pod one block, which peaks near 0.43, so drilling down never blinks it), with a bar of the sink against the buffer and the buffer marked (the bar runs to 4/3 of it). It is green under three quarters of the buffer, amber (`ribbonWarn`) up to it and red (`lowColor`) past it, and stays up for a second after the sink falls under that, so a feathered hover does not blink it. It reads the depth gauge's signal, as the altimeter does, so the signal decay darkens it. The plain HUD keeps its "HARD LANDING" line.

**Reverted by #1593 (A).** There is no ground cushion: the rotor does not brake a sink near the ground, so a pilot who lets go of a hover more than 4 blocks up lands over the buffer, and a soft landing is the pilot's rotor work again (tap jump, or feather it). The hull cost is 3.5 hull for each block a second over the buffer (`hullDamagePerSpeed` 70, as before #1432):

| Touchdown | Hull lost of 100 |
|---|---|
| buffer + 1 block a second (15) | 3.5 |
| buffer + 5 blocks a second (19) | 17.5 |
| free fall of 10 blocks (23) | 31 |
| free fall of the layer 1 shaft (65) | 180 (wreck) |
| free-fall terminal speed (78.4) | 225 (wreck) |

A free fall wrecks a stock pod from about 47 blocks, a 40-block fall costs about 93 hull, and a fall of the layer 1 shaft costs about 182. These follow the model v ← (v + 0.08) · 0.98 a tick, which reproduces the measured free falls.

**Hull tiers.** The hull track multiplies `maxHull` by its tier's ratio to the stock part (`UpgradeTuning`: 100, then 170 at tier 1 and 300 at tier 2). A fall of the layer 1 shaft (about 182 hull) and a landing at terminal speed (225) wreck a stock pod and a tier 1 hull, and only tier 2 survives them, as before #1432.

**Ladder.** By hand: watch the SINK gauge and feather the rotor. Later: a landing-skid part that deepens the buffer (the open question of [Hard landings](#hard-landings-319-a)), and a hull that shrugs off a hard landing.

**Knobs.** `PodTuning.Movement` `hullDamagePerSpeed` (70); `theme/cockpit.json` `ribbonWarn`, `sinkShowShare` (0.6), `sinkWarnShare` (0.75), `sinkBarW`, `sinkBarH`, `sinkSegments` (4), `sinkLimit` (3), `sinkBarGap`, `sinkHoldTicks` (20).

**Open question.**
- Should a loaded pod's rotor brake less? It does: past the brake limit (#1971) it cannot brake a fall to a safe landing, see [The straining rotor and the brake limit](#the-straining-rotor-and-the-brake-limit-1963-1971-a).

## Pod collisions (#1660, A)

**Problem.** At the friends playtest (2026-11-27) a player asked that two pods meeting in mid-air should both be wrecked. The operator's reason: a charter sharing one bore would have to bore it twice as wide and keep a traffic rule, down one side and up the other. SPEC section 6 says charters are friendly with no PvP, so a crash that kills could be used to grief another charter.

**User decision (2026-11-28, #1660).** Two pods of the same charter that collide take hull damage by their closing speed, and a hard enough impact can kill, with no cap. Pods of different charters never damage each other, so SPEC section 6 stands. [ADR 0174](../adr/0174-pods-of-one-charter-that-collide-lose-hull-by-closing-speed.md) records the rule.

**Rule (A).** `PodCollisions` notes every pod that ticks and, at the end of the level's tick, sweeps each pair along each pod's own move this tick, from where that move began to where the pod is now. A pair hits when their boxes start apart and meet during the tick; the closing speed is the difference of their velocities along the face they met on. Each pod loses `HardLanding.hullDamage` at that speed, by its own stats: free up to `hardLandingSpeed` (0.7 a tick, 14 blocks a second), then `hullDamagePerSpeed` (70, so 3.5 hull for each block a second over). Both pods take it, through `HullLosses` with `HullCause.COLLISION`, so a hull that runs out wrecks the pod and its crew dies by the wreck rule (CrewFate). Each seated player hears the crash (`pod.crash`) and reads "Crew pod hit at N m/s (safe 14): hull took N. Keep apart", which teaches the safe speed at the moment it is passed. When the hit strikes an empty pod or wrecks one, every online member of the charter is told in chat which two pods met, how fast, and what each lost or that it was wrecked, with the traffic rule; the wreck report alone does not name a cause. The Staying Safe chapter of the handbook names the hazard and the rule.

- **The same curve as a hard landing.** Landing on a crewmate's pod costs what landing on rock at that speed costs, and one number (14 blocks a second) is the safe speed for both, which the hit's line repeats. The SINK gauge shows only the pod's own sink, so it covers a fall onto a crewmate's pod and not a horizontal or mixed meeting, whose closing speed depends on the other pod too.
- **Velocity, not distance.** A pod's velocity is the one it set out with on its move, before a floor cut the move short, so a pod that drops through a crewmate's onto the ground in one tick hits it at its full sink speed. A towed pod has no velocity of its own: the cable places it, so only the other pod's speed counts against it. While the tow moves, the charged speed is off by at most the tow's speed: low when the other pod meets the tow head-on, high when it overtakes the tow going its way (a pod at 16 m/s overtaking a tow at 5 m/s is charged 16 for a real closing speed of 11). It stays (decision, #2011): the cable's step is a placement, and reading it as the towed pod's velocity would bring back the placement-as-move error the placement rule below removes. `PodCollisionTest` pins it: a crew pod dropping onto a towed pod is charged its own speed, and the report states that speed.
- **Once per contact.** A pair that was already overlapping when their own moves began does not hit, however long the boxes then overlap. Faces that only touch do not meet, so a pod sliding down another's side is not a crash.
- **A placement is not a move (#2011).** Each pod is swept along its own move this tick (`PodMovement.OwnMove`: from where its drive began to where it ended), never from where the tick began. A pod set down inside the tick after its own move (a tow step, a rock escape, a hangar slot, all `setPos`) starts the tick where it ends: it moved zero and its velocity counts as zero, so it cannot be charged a meeting it did not drive into. A crewmate that drives into it that tick still meets it, at the crewmate's own speed. A placement before the pod's own move only shifts where that move starts.
  - A pod set 6 blocks across another costs nothing; counted as a move it would read as 120 blocks a second.
  - A falling pod set down sunk into a crewmate's top costs nothing; swept back along its velocity from where it was set down, a place it never was, it would read as a hit at its full sink speed.
- **Who can hurt whom.** Only two pods of one live charter. A pod that is unowned, or whose owner is dormant or gone, is anyone's (the pod screen opens for anyone), so it belongs to no charter and neither hurts nor is hurt, even by another pod of its dormant owner flown by someone else (components the build cannot read count the same). A wreck neither hurts nor is hurt: it has no hull left. A tug and the pods on its cables never hurt each other, nor do two pods on one tug's cables, because the lines drag them into each other on every turn; a towed pod can still be hit by any other pod of its charter.
- **Pods stay passable.** Pods still pass through each other: the hit is hull, a crash and a line, not a stop. Making pods solid to each other would change towing, hangar slots and the tug's dock, which all place one pod next to or into another.

| Meeting | Closing speed | Hull lost by each stock pod | Source |
|---|---|---|---|
| Two pods driving head on at 4 blocks a second | 8 blocks a second | 0 | modelled |
| Two pods sprinting head on (8 blocks a second each) | 16 | 7 | modelled |
| A pod climbing at full rotor (7) into one sinking at the safe limit (14) | 21 | 24.5 | modelled |
| A drop meeting at 0.98, 1.37 and 1.76 blocks a tick | 19.6, 27.4, 35.3 | 19.6, 47.0, 74.5 | measured (`PodCollisionTest`) |
| A free fall at terminal speed onto a parked pod | 76 | about 218: both wrecked | measured |

The modelled rows assume the stock Mole's speeds (`PodTuning.Movement`): drive 0.2, sprint 0.4, climb 0.35 blocks a tick.

**Ladder.** By hand: keep the traffic rule, watch the SINK gauge, and bore a shared shaft two pods wide. Later (open question): a proximity tone when a crewmate's pod is close above or below, from the sounder or sonar, and the landing-skid part of [Hard landings](#hard-landings-319-a), which would soften both.

**Knobs.** `PodTuning.Movement` `hardLandingSpeed` and `hullDamagePerSpeed` (shared with hard landings), `PodCollisions.MAX_STEP` (a pair further apart than two of these at the end of a tick is not checked: a fall at terminal sink plus a block), `lang pod.json` `deepcharter.pod.collision` and `deepcharter.pod.collision.report`, the handbook's `staying_safe.text.1`.

**Open questions.**
- Should pods of one charter be solid to each other, so a slow touch stops a pod instead of passing through?
- Should a proximity cue warn of a crewmate's pod in the same bore before the hit? The cockpit has no collision alert: a hard landing's HARD LANDING alert is predictive, from the pod's own sink, and a meeting's closing speed depends on a pod the cockpit does not track.
- Should loose ore rattle in a collision as in a hard landing? It does not today.

## The void under a broken breach crust (#333, interim)

**Interim.** Remove it with the tall world ([ADR 0029](../adr/0029-the-campaign-is-one-tall-world-and-the-uncharted-chain-joins-through-seams.md), #214 and #215), where a breach is physical crust between two Y bands and nothing is open below it.

**Problem.** The crust is the bottom 3 blocks of a layer, and the surface's open floor is rock down to the bottom of the world. Under that there is nothing: a hole showed the clear colour, which is the fog colour (lifted to full brightness by a night-vision potion) or the sky's, a flat bright square.

**What it does.** `client/layer/BreachVoidCover` draws one black cover, a disc, 8 blocks under the bottom of the world (the surface and every layer), or higher when the camera is far above it (below). A hole in the floor shows darkness from any angle, at any distance and under night vision. The cover lies 8 blocks down so it stays clear of a crossing pod: the breach fires when the pod's feet pass the bottom, a pod falls under 4 blocks a tick, and the cover never cuts the pod, its particles or the fade. It draws nothing for a camera under the cover. `BreachVoidClientTest` reads the pixels of a 9 x 9 hole in the surface, layer 1 and layer 2, from 46 blocks above, straight down, from high at the side and from the floor at the side, with and without night vision, and checks that a pod under the bottom shows over the hole. Each frame must also show a lit lamp where the camera maths puts one, so a black frame cannot pass.

**A deep shaft (#1188).** The client draws the sections only up to the render distance above and below the camera's (`SectionOcclusionGraph.getRelativeFrom`), and a shaft's walls fade into the fog colour at their drawn ends. Past them a straight-down view showed the sky (in a layer the zone's fog colour since #1161, [ADR 0062](../adr/0062-the-campaign-world-applies-the-biome-layer-again-after-the-timelines-and-the-weather.md)), and in it the cover, then a square, far under the camera and only the render distance wide: a small black shape with a hard edge (about 12 pixels across from layer 1 at render distance 2, and most of the view down a shaft in unbuilt depth). So the cover now lies no deeper than one section under the sections the client draws, and takes the render-distance fog that the terrain shader gives a block at the same place, set per vertex on a disc of rings round the camera. A cover that deep is past the fog's end everywhere, so it is the fog colour, as the walls' ends are, and the shaft fades into fog with no edge. A cover under a hole nearer the camera than the render-distance fog stays black. It leaves out the environmental fog: with it, the hole of `BreachVoidClientTest` seen from 46 blocks above took 40 levels of the unbuilt depth's fog, which is what the cover hides. The disc reaches 0.6 of the camera's far plane. Anything under a cover lifted this way is past the fog's end, so it would draw as the fog colour anyway. In a layer the cover now also covers the nadir past the drawn sections that #1161's sky fog and `LayerSky` cover (the dark disc, and the sun and the moon from under water); those stay the guard that holds without it, and `CavernSkyClientTest` checks them with the cover off. `BreachVoidClientTest` also looks straight down a shaft deeper than the render distance, to the floor of layer 1, the floor of layer 2 and the bottom of the world, with and without night vision, and needs the middle of the picture, out to about 12 degrees off straight down where the walls' drawn ends show, to match the walls' fogged ends in the same frame; the `nadir-cover` scenario shows the same views. Since #1192 the unbuilt depth has a black fog of its own, from 2 to 20 blocks, so a shaft there fades into darkness, and at the bottom of the world the cover and the walls' ends are both black whatever the cover does; `BreachVoidClientTest` gives the air round its breach shaft's eye a layer 1 zone biome, a fog that is not black, so that view still tests the cover's edge ([ADR 0062](../adr/0062-the-campaign-world-applies-the-biome-layer-again-after-the-timelines-and-the-weather.md)).

**The surface.** The surface's bottom is the campaign world's, far under any ordinary view, so the lift applies to every surface frame: the cover lies one section under the drawn sections there too. No drawn block is under it, so it hides only what was sky below the horizon, which was the fog colour already; the `nadir-cover` scenario's high views over open ground at render distance 6 show no change. Clouds would be the one thing it could hide, from a camera high enough over them that the drawn sections end above them, but the surface draws none: the sky timeline (`data/deepcharter/timeline/sky.json`) sets `cloud_color` clear for the whole day. If clouds come back, keep the cover under them.

**The render type.** The cover uses `RenderTypes.debugQuads()`, checked in the 26.3 client jar. It is not gated on any debug mode. Its pipeline is `position_color` (so no fog of its own and no lighting: the fog is in the vertex colours), depth-tested with the normal comparison (the reversed-Z `GREATER_THAN_OR_EQUAL`) and does not write depth, has culling off (so the camera-side check above is what hides it from below), and blends as translucent (alpha 1 is opaque) in the order-independent-transparency phase, so water, particles and other translucent geometry above it sort against it. The sky is drawn before everything, and the terrain's depth hides the cover wherever there is rock.

**Mods.** Sodium replaces the terrain renderer only, and entity, particle and custom geometry still go through the vanilla submit path, so the cover should draw the same. I did not run Sodium. I cannot test Iris or any shader pack: a pack that does not draw this pipeline shows the void again.

**Trade-offs.**
- It is client-only.
- Black fog or generated rock were rejected: fog is the colour of the whole layer and cannot change on the surface's dusk, and rock below the crust would move `min_y`, which the crossing line, the depth readout and every layer test read.
- A hole shows void only at angles steep enough to pass the 3 blocks of crust (31 degrees above the floor, in the test's 9 wide hole). A shallow view towards the edge of the render distance meets rock first, so the cover needs no reach beyond what holes show. It reaches 0.6 of the far plane, for the deep shafts.

## The breach crust (#378, A)

**Problem.** With the [seep sounder](#seep-sounder-373-a) fitted, the crust at the foot of layer 1 ends 12 to 21 of 100 bores (the three columns measured below). It takes 8 hull a row, 3 rows, 24 in all. Nothing tells the pilot that the hull will not last it, and nothing repairs the hull between the last pocket and the crust.

### Measured: what a crust death brings to the crust

`LavaBoreTest` now splits each crust death (a death whose last hull loss was at the foot of the layer) into the hull the pod brought to its first crust row (the crust takes what is left of it, so that is also the hull the crust took) and tallies what had cost the brought pod its hull. Same bores as the [seep sounder table](#measured-the-part-against-its-target): 100 bores of layer 1, braked, liner 2, rack of 32 bricks, `DEEPCHARTER_LAVA_BORES_SOUNDER=<tier>`, and `DEEPCHARTER_LAVA_BORES_PACK=64` where marked. Output: the `[lava-bore] crust` lines.

| Crust deaths, no brace | Tier 1, 32 | Tier 1, 32 + pack | Tier 2, 32 + pack |
|---|---|---|---|
| Deaths | 16 | 21 | 12 |
| Hull brought to the crust, mean (max) | 7.5 (12.7) | 7.3 (12.7) | 10.5 (12.1) |
| Short of the full crust price of 24, mean (max) | 16.5 (23.4) | 16.7 (23.4) | 13.5 (14.0) |
| Hull the brought pod had lost to gas, mean | 92.5 | 92.7 | 89.5 |
| Hull the brought pod had lost to lava, landing, other | 0 | 0 | 0 |

- **No crust death is a fair one.** Every pod that died in the crust brought under 13 hull, and every one had lost about 90 hull to gas on the way. The crust took what was left, and its first row killed or nearly killed all of them. A pod that brought 24 or more was never killed by the crust.
- **The crust is the finishing blow, not the cause.** Halving what the crust takes would save only the pods that brought 12 or more, which is almost none of them (a first try that did halve it, measured 19 crust deaths against 21). The gap to close is the missing hull: 12 to 23 points.
- **Hull is the only thing that is missing, and there was no way to buy it mid-dive.** Hull Nanobots (+30) are priced for layer 2 ($345, $11.50 a hull), and the shop that sells them is on the surface (the Company Store since #2205).

### The rung: a crust warning for every pod, and the breach brace part

**The warning (every pod).** Within 16 slabs of the foot of a layer that has a crust to bore, and in the crust, the HUD shows an amber line when the hull is no more than what the crust rows left would take: `CRUST 7 DOWN  HULL 20, IT TAKES 24`, then `IN THE CRUST  HULL 12, IT TAKES 16`. A pod with enough hull sees nothing. The server and the client work it out from the same synced state (`PodBrace.status`). The last layer's crust is not drilled, so it has no warning.

**The breach brace (a part).** A new track, `brace`, one tier, $200 (two stock layer 1 runs, `EconomyAffordabilityTest`). It fits every chassis. It has no stock part.
- **At rest** means the pod is on the ground and its pilot gives no drill, drive or rotor input (sprint, a direction key or jump), and has given none for 20 ticks. A pod that falls into the hole of a slab it bored is not at rest, and neither is one whose pilot holds sprint: the brace never spends ore while the pilot is drilling.
- At rest, within 16 slabs of the crust, with the hull under the crust's price plus 4, the brace burns the cheapest ore in the bay once a second. Each ore patches 12 hull. It stops when the hull is 4 over the price.
- **It never spends more a hull than Hull Nanobots would.** It burns an ore only if the ore's price is at most the nanobots' price for the hull of one patch (`Consumable.HULL_NANOBOTS` price over `RepairTuning.nanobotHp`, times `hullPerOre`: $345 / 30 x 12 = $138). Ironium ($30), bronzium ($60) and silverium ($100) pass; goldium ($250) and the dearer ores do not. The cheapest ore patches at $2.50 a hull, 22% of the nanobots' $11.50: a deliberate discount for the part and for the ore that is nearly waste.
- The HUD says what it needs: `BRACE WAITS  LET GO OF THE CONTROLS` when the pod is not at rest, `BRACING  BURNING ORE FOR HULL` while it burns, `BRACE HAS NO ORE TO BURN` with an empty bay, `BRACE: NO ORE CHEAP ENOUGH` when every ore in the bay is over the cap. A pod with no power, or stranded, shows none of them.
- **What it costs.** The ore is the pilot's money: a patch from 6 hull is 2 ore, from 1 hull is 3. The time at rest is a second an ore, and the pilot must let go of the controls. The part never repairs more than the crust needs, and works nowhere else, so it is not a mid-dive heal against lava or gas.
- **The ladder.** By hand, the pilot reads the warning and uses Hull Nanobots, if the pack has them ($345, a layer 2 price): a layer 1 pilot has nothing else mid-dive. The brace automates a cheaper repair for ore the nanobots would not be spent on. Mastery is the hull track: a hull of 24 plus needs neither, and the warning stays quiet.

### Measured: the brace against no brace

Same bot and columns, plus `DEEPCHARTER_LAVA_BORES_BRACE=1`. The bot lets go of the drill when the brace is wanted and the pod rests, and sprints again when it is done (`braceIfAsked`). Measured on main after #394 (slag brick costs spoil) and with the brace gated on rest.

| 100 bores | Tier 1, 32: before | after | Tier 1, 32 + pack: before | after | Tier 2, 32 + pack: before | after |
|---|---|---|---|---|---|---|
| Reach layer 2 | 36 | 52 | 50 | 71 | 60 | 72 |
| Deaths: lava / gas / crust | 42 / 6 / 16 | 42 / 6 / 0 | 20 / 9 / 21 | 20 / 9 / 0 | 18 / 10 / 12 | 18 / 10 / 0 |
| Hull lost per bore to the crust | 9.8 | 12.5 | 13.5 | 17.0 | 15.7 | 17.3 |
| Bores that stopped to burn ore | 0 | 25 | 0 | 26 | 0 | 22 |
| Ore burned per braced bore (worth at the terminal) | 0 | 3.5 ($156) | 0 | 2.7 ($111) | 0 | 2.7 ($117) |
| Pod ticks at rest per braced bore | 0 | 87 | 0 | 68 | 0 | 68 |
| Bores that found the bay empty when the brace was wanted (died of the crust) | | 6 (0) | | 3 (0) | | 3 (0) |
| Bores that found only ore over the cap (died of the crust) | | 1 (0) | | 0 | | 0 |

The no-brace columns were measured again on the merged code and give the sounder table's own numbers (the tier 1 pack column reproduces 21 / 20 / 9 and 13.5 crust hull).

- **The crust stops ending bores, and the next cap is lava.** All 49 crust deaths in these three columns become reach (the reach gains, 16, 21 and 12, equal them). Lava is now the largest cause (42, 20 and 18 deaths).
- **It does not trivialize the crust.** Every bore that reaches it still loses 24 hull, which is up to a quarter of the hull, and a quarter of the bores pay for it in ore: $111 to $156, about a stock layer 1 run ($115). The pod that arrives with 24 hull or more pays nothing. A pod with an empty bay is not helped: 6, 3 and 3 bores found it empty when the brace was wanted, and none of them died of the crust (the output counts them: `died of the crust`). One bore found only ore over the cap, and did not die of the crust either.
- **What it leaves alone.** Gas and lava deaths are unchanged to the bore (6 and 42; 9 and 20; 10 and 18). The brace cannot repair outside the approach to the crust.

**Decisions (A).**
- **A part and a warning, not a halved crust.** Halving the crust's price saved 2 of 21 deaths; a repair saves all of them.
- **12 hull an ore, once a second, cheapest ore first.** A patch is 2 to 4 ore: about a layer 1 run's money, the price of a hull the pilot let the gas take. Cheapest first because the pilot would choose to burn it first; a lower figure makes the toll dearer than the cargo it saves.
- **The cap is derived from the nanobots' price and hull, never a literal.** `EconomyAffordabilityTest` pins both sides: (a) the cheapest ore is cheaper a hull than the nanobots; (b) the cap is exactly the nanobots' rate. `PodBraceTest` pins the refusal of ore over it, and the HUD line for it.
- **Rest is judged on the server from the pilot's input and the pod's contact with the ground, with 20 ticks of debounce.** A first version used "the drill is not working", which is false for the tick after each slab (the pod is off the ground, so the drill stops), and burned ore under a pilot who held sprint. Tests: a pod in the air, a pod that moved within the rest time, and a pilot holding the drill across bored slabs.
- **Reserve of 4**, so a patched pod crosses with a little hull and not with a fraction of a point.
- **The warning is for every pod and its colour is the hard landing's amber (`podHardLandingColor`).** No new theme key.
- **One tier, $200, any chassis**, bought for the dive down.
- **Sound.** The brace plays the Hull Nanobots sound (`repair.nanobots`) with each patch. Its item sprite is a recipe in `tools/textures/recipes/items.json`.

**Knobs.** `PodBraceTuning`: `hullPerOre` (12), `patchTicks` (20), `reserveHull` (4), `warnSlabs` (16), `restTicks` (20). `UpgradeTuning` price (200).

**Open questions.**
- Should the brace burn spoil from the hopper before ore? Cargo holds only ore, spoil sits in the hopper, and bricks now cost spoil (#394).
- Should the surface station sell a cheap layer 1 hull patch, so the warning has a by-hand answer short of Hull Nanobots?

## The void below (#1387, A)

**Problem.** The brace patches the hull to the crust's price plus its reserve of 4, so a braced pod crosses the crust with 4 to 15 hull. A cave under the crust then lands it hard: a free fall of 4 blocks or more costs hull (4 blocks about 1), and a 9-block fall costs about 27, which wrecks it. The crust warning had said the pilot was covered (`HULL 32, IT TAKES 24`), so the death read as the HUD lying. The only cue was the amber HARD LANDING line, about 10 ticks into the fall. Natural caves in layer 1 (#1300) make open space under the drill common.

**The cue (by hand, every pod).** Counterplay, not a nerf: the hard landing stays ([Hard landings](#hard-landings-319-a)), and braking with the rotor becomes a choice the pilot makes before the breakthrough.
- **The crust warning prices the drop.** The warning reads the open space under the crust, below the pod's footprint, and adds what a free fall into it would cost on landing: `CRUST 2 DOWN  HULL 26, IT TAKES 24 + DROP 27`, and `IN THE CRUST  HULL 26, IT TAKES 8 + DROP 27` in the crust. It shows when the hull is no more than the crust rows left plus the drop. Over solid rock, or over a drop that lands soft (3 blocks or less), the line is as before, with no drop part.
- **The drill sounds hollow.** For the last 2 rows before the drill breaks through into a drop that lands hard, the drill-down loop plays at a higher pitch. That holds anywhere, not only at the crust. A pilot who listens can stop, and brake with the rotor in the fall.
- **How the drop is priced.** `VoidBelow.dropCost` runs the pod's own fall: gravity 0.08 and drag 0.98 from `PodTuning.Movement`, from rest, over the blocks of the fall. It prices the sink speed at the end with `HardLanding.hullDamage`, so it reads the pod's own `hardLandingSpeed` and `hullDamagePerSpeed`. A fall of 3 blocks or less costs 0, 4 blocks about 1, 6 about 14, 9 about 27, 11 about 35, and 20 about 56 (`VoidBelowTest` asserts the 9). The fall lands on the highest rock under any cell of the footprint. A fluid counts as a floor, and so does a block in an unloaded chunk or past the bottom of the level, so an unknown is never priced as open. The read stops at 64 blocks, so a deeper fall is priced as 64 (about 117 hull, more than a stock hull). The server and the client read the same blocks, so the HUD and the tests agree.
- **Across a seam.** Play leads to none: every layer of the campaign world is a band of one level, so the probe reads through each crust. Only the separate dimensions `deepcharter:layer_1` and `layer_2` have a seam, and a crossing there puts the pod on a floor with no speed ([ADR 0089](../adr/0089-a-seam-is-crossed-by-a-swap-to-a-client-world-built-ahead-and-the-teleport-with-its-fade-is-the-fallback.md)), so there is no drop to price; reading past it is #1459, parked behind #217.

**The ladder.**
1. By hand: this section. The warning prices the drop, and the drill sounds hollow before it.
2. A sensor: the thermal scanner shows the cavity under the pod with its depth, and a `VOID BELOW` line names the fall and its price (#1392, [below](#the-cavity-sensor-1392-a)).
3. Mastery: brace tier 2 patches to the crust plus the drop, or a breakout arrest part fires the rotor after the last crust row. The hull track covers both (#1393).

**Trade-offs.**
- The pilot who heeds the warning still pays: the rotor burns fuel in the fall, and a pod with no power cannot brake.
- The brace still patches only to the crust's price plus its reserve. Covering the drop is rung 3.
- The hollow pitch gives away a cave under the drill anywhere in a layer. That is the by-hand stage the ladder wants, and the scanner rung adds the depth and the reach.

**Knobs.** `VoidBelowTuning`: `hollowRows` (2), `scanBlocks` (64), `hollowPitch` (1.4). `lang pod.json` `hud.deepcharter.pod.crust_ahead_drop` and `crust_in_drop`.

**Decisions (A).**
- **The drop goes on the crust warning, not on a line of its own.** It is the cost the warning left out. A second line would make the plate taller where it already carries the brace's line.
- **Only a drop that lands hard is priced or heard.** A soft drop costs nothing, so a cue for it would teach the pilot to ignore the cue.
- **2 rows of hollow pitch.** The drill takes over a second a row in layer 1, so the pilot hears it for at least one whole row before the breakthrough.
- **A pitch, not a new sound.** The hollow drill is the drill-down recipe's own loop at pitch 1.4 ([ADR 0057](../adr/0057-every-shipped-sound-is-built-from-a-committed-recipe-and-a-layers-drone-lives-in-its-biome-data.md)), so no new OGG and no new recipe. A skin that replaces the drill sound keeps the cue.
- **Unknown blocks are rock.** An unloaded chunk or the bottom of a level ends the read, so the cue never invents a drop.

**Open question.** The issue asked whether the brace's warning should reference the void cue. It now carries the drop's price; the brace's own lines are unchanged.

### The cavity sensor (#1392, A)

**Problem.** The hollow pitch gives two rows of warning and no depth: the pilot hears that a drop lands hard, not how hard, and hears nothing further ahead. The crust warning prices the drop only at the crust. Caves (#1300) open anywhere in a layer.

**The rung.** The thermal scanner (tier 2, `ScannerTuning.cavityTier`) reads the column under the pod's footprint, as the hollow pitch does, but as far down as the tier's map draws, less its last row (`VoidBelow.reach`: the area's `down` in `ScannerTuning.DEFAULT` minus 1, so 31 rows at tier 2), so the open rows under the farthest breakthrough it reads are on the map. It finds every gap in that column: after a gap it reads on from the gap's floor, the row the pod would land on and drill next. It shows them two ways:
- **On the map.** Each gap's open cells, under the pod's column, washed and edged, the floor edged where the map reaches it. A gap whose fall lands hard is in the hard-landing amber (`theme/scanner.json` `cavityTintColor`, `cavityEdgeColor`), one that lands soft in a neutral grey (`cavitySoftTintColor`, `cavitySoftEdgeColor`). The nearest hard fall is named `VOID 11M` at the bottom left of the map, where the heard line sits (above it when both show), so the depth reads even when the floor lies below the map. Both the cockpit window and the plain panel draw them.
- **On the readout.** `VOID BELOW  11 BLOCKS, -35 HULL: BRAKE`, an alert in the hard-landing colour, for the next landing: the first gap, when it lands hard, while the pod stands on the ground. The fall is what the pod drops after the drill breaks through (the bored row and the open rows), priced by `VoidBelow.dropCost`. A pod too heavy to brake (`PodLoad.cannotBrake`) reads `VOID BELOW  11 BLOCKS, -35 HULL`, beside the overload line that says a fall lands hard and to lighten the pod.

`VoidBelow.sensedGaps` is the one reading and `VoidBelow.sensed` its next landing: the server, the HUD line, the map and the tests share them, and they walk the same footprint and price the same fall as the hollow pitch (`VoidBelow.firstGap`, `fallAfter`).

**The ladder.** Rung 1 is the hollow pitch and the crust warning's drop, on every pod. This rung moves the warning from two rows to the scanner's reach and adds the depth and the price. Rung 3 (#1393) makes the brace or a breakout arrest pay for the drop.

**Trade-offs.**
- It costs no new part or slot: it is what the tier 2 scanner, $500, adds, beside lava. A Mole caps at tier 2, so every chassis can have it. The price is the upgrade the pilot already weighs, and a tier 1 pilot keeps only the hollow pitch.
- Better scanner tiers read further down (47, 64 and 95 rows), so the long view is still worth buying.

**Knobs.** `ScannerTuning.cavityTier` (2); the reach is each tier's `ScanArea.down` less 1; `VoidBelowTuning.scanBlocks` (64) caps the fall read; `theme/scanner.json` `cavityTintColor`, `cavityEdgeColor`, `cavityTextColor`, `cavitySoftTintColor`, `cavitySoftEdgeColor`; lang `hud.deepcharter.pod.void_below`, `void_below_heavy`, `deepcharter.scanner.void`.

**Decisions (A).**
- **The thermal tier, not a new part.** A part of its own would cost a slot and a new track for what is a reading of the same column; the thermal tier already reads "danger below" (lava), and a Mole can fit it.
- **The reach is the map's own, less its last row.** The sensor reads as far down as the map draws, so the mark never points at rock the map does not show, and a better tier reads further with no knob of its own. A gap whose breakthrough is on the map's last row would have its open cells below the map, so the reach stops a row short and the line never fires for a gap the map cannot draw.
- **The line shows for any hard landing, not only a fatal one, however far down.** It is the next landing: the pod meets it if it keeps drilling straight down, whether it is 3 rows or 31 away, and its price depends on the fall, not the distance. The line gives the fall and the price, and the map gives how far down it is. A fall that costs 35 of 100 hull still wants the rotor, and the price lets the pilot weigh it against the HULL line. A soft next landing shows no line, as for the hollow pitch.
- **Every gap on the map, the next landing on the line.** At a 31-row reach a soft gap often lies over a hard drop. Drawing only the first gap would leave the map blank over that drop, which reads as all clear; the map draws every gap, soft ones in grey. The line stays on the next landing, so it never warns of a drop the pod is not about to make: once it stands on the soft floor, the drop under it is the next landing.
- **The line's action is BRAKE.** It names the rotor's verb, as the hard-landing chat line does ("Hold jump to brake"), and the handbook teaches the brake on the page that teaches the tier 2 scanner. The unit is `-N HULL`, a loss, so it does not read as the hull the pod has.
- **The label sits at the map's bottom edge, not beside the fall.** Beside the fall's top, on its backing, it hid the cells right of the pod's lane, the rows the pod is about to dig past (`ScannerTiersClientTest` lost its far gold and far stone under it). The bottom rows are the deepest and farthest from the pod, and the heard line already reads there.
- **The line is narrow.** It must clear the tier 2 panel on the 320-wide GUI with its widest figures (a 64-block fall for 117 hull); `CavityScannerClientTest` measures it. The first draft added the rows down (`3 DOWN`) and ran under the panel at 238 GUI pixels, so where the drill breaks through is left to the map, and the price is `-N HULL` rather than `DROP TAKES N HULL`.
- **One cause, one line.** Beside a crust warning that already prices the drop (`PodStatusHud.CrustLines.pricesDrop`), the line is left off. In the air, the HARD LANDING line speaks instead.

## Bore size and the economy (#399)

**Problem.** The Mole is 1.9 wide and tall and bores 2 x 2. Cab and HUD ergonomics may want a larger pod, and a Prospector is 2.9 and bores 3 x 3. Nothing in the code may assume either size, so a chassis of any width and height has to scale the economy by the rules below. `Chassis` holds the two sizes; `OddChassisTest` and `TallChassisTest` run every behaviour on two test-only chassis, 3.9 x 2.9 (a 4-wide, 3-tall bore) and 1.9 x 3.9 (a 2-wide, 4-tall bore).

**The bore.** `W = ceil(width)` blocks on both horizontal axes, `H = ceil(height)` blocks tall (`Chassis.boreWidth`, `boreHeight`; `PodFootprint` is the pod's cells). A pod is centred in its bore. Width is both the pod's width and depth; only width and height may differ. One downward step bores `W x W` cells (`Chassis.slabCells`), one sideways step `W x H`.

**Drill time per slab.** The time does not grow with the bore. A slab takes the time of its hardest block: `ticks = ceil(hardness x ticksPerHardness x (1 + max(0, depth) / doublingDepth))` for that block, depth in metres and `doublingDepth` 305 m, the original's 1,000 ft (`PodDrill.drillTicks`). A wider bore is slower only because it is more likely to hold something harder than stone: with `p` the zone's ore chance, the chance a slab holds ore is `1 - (1 - p)^(W x W)`, and a slab with ore takes the ore's hardness (`EarlyRunModel.slabSeconds`). A Mole (4 cells) at `p` = 0.02 meets ore in 8% of slabs, a 4-wide pod (16 cells) in 28%.

**Ore per slab.** `W x W x p x yield` (`EarlyRunModel.run`). A 4 x 4 bore brings four times a Mole's ore from each slab for the same fuel per second, so the cargo bay fills in a quarter of the slabs. Bigger pods get their ore from a bigger bay and tank, which is what the chassis and its price are for, not from the drill.

**Fuel.** Per second, not per cell (`PodStats`): a bore costs the same fuel per second of drilling at any size. A wider pod costs more only through the slabs that hold ore.

**Lining per ring.** The ring is the open cells beside the footprint, `4 x W` cells for each row of the pod's height and of the reach below it. Hand lining reaches 1 slab below the pod's feet: at most `4 x W x (H + 1)` bricks (24 for a Mole, 64 for a 4 x 3 pod), and the floor adds `W x W` cells for lava under the pod. The liner rings the stretch it is about to bore: `4 x W x (H + ringEverySlabs)` cells, at `cellsPerBrick` cells to a brick (`PodLining.cellsToLine`, `PodLiner`). Brick, spoil and rack sizes are per part, not per chassis, so a wide pod empties its rack faster: a 4 x 3 pod's full ring is 2.7 times a Mole's.

**Sounder.** The footprint's `W x W` cells in each of the `slabsBelow` slabs; each side is a strip `sideReach` wide and `W` long, from the top of the pod's box (`H` high) to the slab it would land on (`PodSounder`).

**Scanner.** The thermal tier marks lava a block beyond the bore's edge on either side of the plane: `W / 2 + lavaMargin` (`ScannerTuning.lavaSpread`, 2 for a Mole and a Prospector, 3 for 4 wide). The pod marker on the scanner is `ceil(height)` cells tall on the plane.

**The hangar and the tow cable.** A bay place is `W + slotGap` blocks from the next (3 for a Mole, as before), so two parked pods never overlap (`Hangar.freeSlot`). A towed pod trails its tower by half of each hull's width plus `lineLength` (`TowTuning.trailDistance`), the same free line between the hulls for any pair, so two pods never overlap ([The tow line](#the-tow-line-425-a) gives its length). The colony's hangar and works bays are doors 4 wide and 4 high (`tools/colony/town.py`), so a chassis must stay under 4 x 4 to pass them (`OddChassisTest` reads the doors from the colony layout and checks it).

**What is per chassis, not derived.** The seat count and the best part tier (`Chassis`), the rider offsets (`PodRegistry`), the model, texture and cutter map (`assets/deepcharter/pod/<id>.json`), the restore price (`HangarTuning.restoreCosts`) and the handbook's story beats. A new chassis needs each of them, and each throws if it is missing.

**Open questions.** Is a pod worth more than four times a Mole's ore per slab? The price, bay and tank of a bigger chassis are the knobs that decide it. And a 5-wide pod does not pass the hangar's bay door: the town's door is the largest chassis the game can have until the town grows.

## Pod sizes for the cabs (#400)

**Problem.** #382 put the pilot in a canopy inside the Mole's 1.9 x 1.9 box. The seat put the rider's feet below the pod's feet (a rider hangs 0.6 below its seat, the seat was 0.375 up), the rotor, mast and aerials lay low on the roof, one stack was cut and first person was mostly cutter and roof. The user's direction: the pod may be larger if that helps, and the hole may differ per pod ([Bore size and the economy](#bore-size-and-the-economy-399) made the size a number of the chassis). Which size?

**Options.** From `EarlyRunModel` (stock stats, parts 2 / 2 / 2 for the layer 2 run, the hopper's mass aboard) and the formulas of #399. A "Mole" row is the Mole at that size; the Prospector row is for reference.

| Size (bore) | Slab cells | Sideways step cells | Hand ring, bricks (`4 x W x (H+1)`) | Liner ring, bricks at tier 2 | Topsoil run: slabs / ores / net | Layer 2 run: slabs / ores / net | Prospector restores (runs) |
|---|---|---|---|---|---|---|---|
| 1.9 x 1.9 (2 x 2), the Mole before | 4 | 4 | 24 | 20 | 16 / 2.2 / $115 | 31 / 4.3 / $348 | 4 |
| **1.9 x 2.9 (2 x 3), the pick** | 4 | 6 | 32 | 24 | 16 / 2.2 / $115 | 31 / 4.3 / $348 | 4 |
| 1.9 x 3.9 (2 x 4) | 4 | 8 | 40 | 28 | 16 / 2.2 / $115 | 31 / 4.3 / $348 | 4 |
| 2.9 x 2.9 (3 x 3) | 9 | 9 | 48 | 36 | 14 / 4.4 / $236 | 27 / 8.5 / $706 | 2 |
| 2.9 x 2.9, the Prospector | 9 | 9 | 48 | 36 | 14 / 4.4 / $236 | 27 / 8.5 / $706 | 2 |

- **Height is cheap in the economy; width is not.** Drill time, fuel and ore all read the slab (`W x W`), so a taller Mole earns exactly what the old one did and every `EarlyRunModel` pin holds. Height shows only in the sideways step, the lining ring and the sounder's side strips.
- **3 x 3 is rejected.** A 3 x 3 Mole is a Prospector in the economy (2.25 times the ore per slab, twice the net of a run), the Prospector's restore would take 2 Mole runs and not 4, and the next chassis could only be 4 x 4, which is the colony's door size (4 x 4: [bays](#bore-size-and-the-economy-399)).
- **2 x 4 is rejected.** A pilot's head is 30 pixels above the floor, so 2.9 holds the cab, the roof and the roof gear; the extra block is air that costs 8 more bricks a ring.
- **The pick: 1.9 x 2.9.** The look is a capsule standing upright, pilot behind the canopy at eye level, feet on the floor. The ladder: Mole 2 x 3, Prospector 3 x 3: each is wider, with more cells in a slab, and no lower ([ADR 0043](../adr/0043-the-mole-is-tall-for-an-upright-pilot-and-the-ladder-is-the-bore-width.md)). The Prospector stays 2.9 x 2.9: raising its deck from 29 to 33 pixels fits under its 46.4, so a taller hitbox would only add lining cost.

**The cabs.** Seat 0.6 up on every chassis: the rider's feet are on the pod's floor (`PodSeatsClientTest`). Mole: sill 17 pixels, glazing to 33, roof 33 to 35, two stacks (to 40 and 39) and two aerials (to 39), mast and rotor on the roof at 41 (blades above the stacks), model height 46.4. Prospector: sill 17, deck 33, roof to 39, stacks to 43 and 40, rotor at 44. `tools/pod_concepts.py` checks the models against the hitbox, the bore and the swing. No pod covers more than 55% of the middle of its pilot's picture, with any cutter ([ADR 0319](../adr/0319-a-pod-leaves-its-pilot-a-view-and-no-two-faces-share-a-plane.md)): `tools/py tools/pod_sight.py --parts` prints the share and what takes it.

**What the taller Mole costs: lava and gas columns.** `LavaBoreTest`, `DEEPCHARTER_LAVA_BORES=100`, seed 0, the same bot, world and columns as the [liner](#liner-339-a) and [seep sounder](#seep-sounder-373-a) tables. "Part" columns are liner 2 with a rack of 32 (and a pack of 64 where marked) and the sounder tier named. Deaths are by last cause: lava / gas / landing / crust. Hull is lost per bore, same order. Before: this build's parent, plain / liner columns re-run (they reproduced the earlier tables to the bore); the sounder columns are the figures of the [part against its target](#measured-the-part-against-its-target) table, which was not re-run on the parent. After: this build.

| 100 bores | Reach layer 2 | Deaths | Hull lost per bore |
|---|---|---|---|
| No lining, before | 0 | 99 / 1 / 0 / 0 | 83.6 / 16.4 / 0 / 0 |
| No lining, after | 0 | 98 / 2 / 0 / 0 | 84.8 / 15.2 / 0 / 0 |
| Liner 2, 32, before | 5 | 39 / 41 / 0 / 15 | 24 / 72 / 0 / 2 |
| Liner 2, 32, after | 6 (1 stalled) | 41 / 44 / 0 / 8 | 23.3 / 71.4 / 0 / 2.1 |
| Liner 2, 32 + pack, before | 13 | 23 / 47 / 0 / 17 | 11 / 79 / 0 / 4 |
| Liner 2, 32 + pack, after | 11 (1 stalled) | 16 / 57 / 0 / 15 | 7.1 / 83.4 / 0 / 4.0 |
| Sounder 1, 32, before | 36 | 42 / 6 / 0 / 16 | 30 / 45 / 0 / 10 |
| Sounder 1, 32, after | 16 (2 stalled) | 51 / 26 / 0 / 5 | 31.5 / 55.7 / 0 / 4.2 |
| Sounder 2, 32, before | 46 | 37 / 7 / 0 / 10 | 31 / 33 / 0 / 12 |
| Sounder 2, 32, after | 22 (1 stalled) | 50 / 18 / 0 / 9 | 36.8 / 45.8 / 0 / 6.3 |
| Sounder 1, 32 + pack, before | 50 | 20 / 9 / 0 / 21 | 12 / 50 / 0 / 14 |
| Sounder 1, 32 + pack, after | 30 (2 stalled) | 17 / 35 / 0 / 16 | 9.3 / 66.9 / 0 / 8.5 |
| Sounder 2, 32 + pack, before | 60 | 18 / 10 / 0 / 12 | 14 / 36 / 0 / 16 |
| Sounder 2, 32 + pack, after | 39 (1 stalled) | 21 / 24 / 0 / 15 | 13.1 / 55.1 / 0 / 11.0 |

- **The columns without a sounder hardly move.** A pod without the part has no sidestep sight to lose: the plain and the liner rows move by a bore or two.
- **The sounder rows lose 15 to 21 bores of reach. The cause is the exposure of a bigger sidestep, not the part.** Isolated on this build, with the Mole's height set back to 1.9 for the "before" runs (they reproduced the earlier tables to the bore), tier 1 and 2 with the pack:

  | Per bore | Tier 1 + pack, before | Tier 1 + pack, after | Tier 2 + pack, before | Tier 2 + pack, after |
  |---|---|---|---|---|
  | Sidesteps | 13.8 | 12.8 | 13.3 | 12.6 |
  | Steps aside from a pocket | 3.4 | 3.1 | 2.7 | 2.2 |
  | Gas blasts, all / while sidestepping | 1.2 / 1.1 | 1.7 / 1.5 | 0.9 / 0.8 | 1.4 / 1.2 |
  | Gas blasts while sidestepping, per sidestep | 0.080 | 0.117 (1.47 times) | 0.060 | 0.095 (1.58 times) |
  | Hits over 20 hull from gas | 106 | 138 | 79 | 117 |

  - **The bot does not sidestep more often** (13.8 to 12.8, 13.3 to 12.6), so a 6-cell slab refused whole is not the cause. Each sidestep meets a pocket about 1.5 times as often, which is the 6 cells over 4.
  - **The part equals its bound in all four columns** (tier 1: 16 and 30, tier 2: 22 and 39 of 100). The bounds are the omniscient bots (`GAS=sounder1`, `GAS=sounder`). Before, they were 36 and 50, 46 and 60. So the part reads what it should. The omniscient bot also loses 20 points, because its sidestep meets more pockets and, at tier 2, more often finds all four sides marked and bores the pocket. No tuning of the sounder can pass its bound.
  - Gas deaths go from 6 to 26 (tier 1) and 7 to 18 (tier 2) of 100 without the pack, and 9 to 35 and 10 to 24 with it. The parts still help: tier 2 with the pack reaches layer 2 in 39 bores of 100 against 11 with no part.
- **The #373 bars are re-based, as an (A) decision.** A bar was the bound minus 5 reach (and plus 5 gas deaths and gas hull). The bounds moved, so the bars move with them:

  | Column | Reach: old bar | Reach: new bar (bound minus 5) | Measured |
  |---|---|---|---|
  | Tier 1, rack 32 | 31 | 11 | 16 |
  | Tier 1, rack 32 + pack | 45 | 25 | 30 |
  | Tier 2, rack 32 | 41 | 17 | 22 |
  | Tier 2, rack 32 + pack | 55 | 34 | 39 |

  No cheap change brings the old bars back: a tier 1 `sideReach` of 1 would blur tier 1 into tier 2, and tier 2 is already at its omniscient bound. The exposure (lava touch, gas blast) is box physics and was not touched.
- **The braced column** (`DEEPCHARTER_LAVA_BORES_BRACE=1`, tier 1 sounder, rack 32 + pack, on code with #403): 46 of 100 reach layer 2 (30 without the brace). Deaths lava / gas / landing / crust: 17 / 35 / 0 / 0; hull lost 11.0 / 68.9; 26 bores stopped to burn 2.6 ore each ($93) for hull. The brace takes away the crust deaths (16 without it) and leaves the gas ones.
- **The harness's lead check** (`LavaBoreTest.check`) compared the whole lava body's lead with the scanner's reach. A taller pod meets bodies that stretch above it (bore 75 of the sounder 2 column read 62 slabs against a reach of 60), so it now reads the lava the pod touched. A touched block is at most the box's top row, `height - 1` above the feet, so that is what it adds to the reach (tier 1 and thermal both).

**The economy pins.** `EarlyRunModel` and `EconomyAffordabilityTest` read the slab only, so none of their numbers move (Mole layer 2 run $348 net, Prospector restore 4 runs, tier prices). No pin was re-pinned.

**Open questions.** What gives the Mole back some of the sidestep's exposure without the small cab (tier 1 `sideReach`, a 2-row sidestep, longer tier 2 strips, a cheaper bleed)? Answered by [Gas on the taller Mole (#424)](#gas-on-the-taller-mole-424-a), which also sets the bars back to the #373 rule and replaces the re-based bars above.

## Gas on the taller Mole (#424, A)

**Problem.** The 1.9 x 2.9 Mole of [#400](#pod-sizes-for-the-cabs-400) bores a sideways face of 6 cells and a downward slab of 4. The sounder columns lost 15 to 21 bores of reach, and the cause was gas: 1.5 times as many blasts a sidestep, the 6 cells over 4. The user asked for the taller cab for ergonomics, not a harder game. Which lever gives the exposure back?

**Candidates.** `LavaBoreTest`, `DEEPCHARTER_LAVA_BORES=100`, seed 0, liner 2 with a rack of 32, and a pack of 64 where marked; reach is bores that reached layer 2. "After #400" is the build before this change (the table in #400). Each candidate was measured alone on that build. The runs are deterministic.

| Candidate | Tier 1 | Tier 1 + pack | Tier 2 | Tier 2 + pack | Verdict |
|---|---|---|---|---|---|
| Before #400 | 36 | 50 | 46 | 60 | |
| After #400 | 16 | 30 | 22 | 39 | |
| A. Blast shared over the open face (the pick) | **21** | **47** | **30** | **53** | Both tiers; no new part number |
| B. Tier 1 `sideReach` 1, the bot reads the marks | 21 | 38 | | | Half of a 2-block step; blurs tier 1 into tier 2 |
| C. Tier 2 strips 3 blocks (not 2) | | | 25 | 40 | A sidestep is 2 blocks; the extra block only marks more sides |
| D. Cheaper bleed (30% of the hull, 0.4 of the blast, not 45% and 0.5) | | | 31 | 54 | Tier 2 only; beats the omniscient bot |
| E. A 2-row sidestep | rejected | | | | The 2.9 box would sit in rock |
| A + D | | | 31 | 54 | No better than D alone |

- **E, rejected without a run.** A pod 2.9 tall in a bore 2 rows tall has its top row inside the rock. The box is real (the lining ring, the hard landing and the lava touch all read it), so a bore smaller than the box is a bug and not a mechanic.
- **B** needs tier 1 to see half of the step, so it still bores blind into the other half, and it makes tier 1 the cheap tier 2. It adds 5 and 8 bores, a third of what A adds at the pack.
- **C** adds 3 and 1: the tier 2 strips already cover every cell a 2-block step bores and the slab it lands on. A longer strip only marks more sides, so more pods find all four sides marked and bore the pocket.
- **D** adds 9 and 15 on tier 2 and nothing on tier 1. It also puts the part 9 and 15 bores over its omniscient bound, which is the state [#373](#seep-sounder-373-a) tuned the bleed away from: drilling on beats stepping aside.
- **A + D** gave the same 31 and 54 as D alone, which is the first sign that tier 2 is not capped by gas any more (see below).

**The pick: A, the blast shared over the open face.** A sideways step bores a face of `boreWidth x boreHeight` cells, a downward one a slab of `boreWidth^2`. The pocket's gas vents along the open face and not into the slab, so the drilling pod takes the blast per cell of its slab: `Chassis.sidewaysBlastShare()` is the slab's cells over the face's, 1 at most (a 2 x 3 Mole: 4 over 6, 2/3; a 3 x 3 Prospector: 1). `GasHazard.vent` takes it for the pod whose drill opened the pocket, before the sounder's bleed (`PodSounder.drilledBlast`) caps it. A pod beside the blast, and every downward bore, takes the whole blast. It is the cause the measurement named (6 cells over 4), scaled by the same ratio, so on average a pocket in a sidestep of the taller Mole costs the hull it cost the old one. The share is per pocket: a single bore that opens two pockets pays 2/3 for each.

**Measured: the part against its new bound.** The omniscient bots on this build (`GAS=sounder1`, `GAS=sounder`). The bars are the #373 rule again: the bound minus 5 reach, and plus 5 gas deaths and gas hull. The bars of #400 (bound minus 5 of the old bounds: 11 / 25 / 17 / 34) are replaced.

| Column | Reach: bound / bar / measured | Gas deaths: bound / bar / measured | Gas hull: bound / bar / measured |
|---|---|---|---|
| Tier 1, rack 32 | 21 / 16 / **21** | 11 / 16 / **11** | 45.0 / 50 / **45.0** |
| Tier 1, rack 32 + pack 64 | 47 / 42 / **47** | 22 / 27 / **22** | 55.6 / 60.6 / **55.6** |
| Tier 2, rack 32 | 28 / 23 / **30** | 11 / 16 / **12** | 38.3 / 43.3 / **38.0** |
| Tier 2, rack 32 + pack 64 | 50 / 45 / **53** | 20 / 25 / **20** | 46.9 / 51.9 / **46.5** |

The tier 1 part equals its bound to the bore, as before. The tier 2 part now beats its bound by 2 and 3: the bleed drills on through a pocket the omniscient bot steps round, and a shared blast makes that cheaper. That is within the bar's room and is not tuned away.

**Measured: the four columns against the pre-#400 numbers.**

| 100 bores | Reach layer 2 | Deaths: lava / gas / landing / crust | Hull lost per bore: lava / gas / landing / crust |
|---|---|---|---|
| Tier 1, before #400 | 36 | 42 / 6 / 0 / 16 | 30 / 45 / 0 / 10 |
| Tier 1, after #400 | 16 | 51 / 26 / 0 / 5 | 31.5 / 55.7 / 0 / 4.2 |
| Tier 1, this change | 21 | 64 / 11 / 0 / 2 | 38.6 / 45.0 / 0 / 5.3 |
| Tier 1 + pack, before #400 | 50 | 20 / 9 / 0 / 21 | 12 / 50 / 0 / 14 |
| Tier 1 + pack, after #400 | 30 | 17 / 35 / 0 / 16 | 9.3 / 66.9 / 0 / 8.5 |
| Tier 1 + pack, this change | 47 | 18 / 22 / 0 / 11 | 11.6 / 55.6 / 0 / 12.3 |
| Tier 2, before #400 | 46 | 37 / 7 / 0 / 10 | 31 / 33 / 0 / 12 |
| Tier 2, after #400 | 22 | 50 / 18 / 0 / 9 | 36.8 / 45.8 / 0 / 6.3 |
| Tier 2, this change | 30 | 55 / 12 / 0 / 2 | 41.0 / 38.0 / 0 / 7.5 |
| Tier 2 + pack, before #400 | 60 | 18 / 10 / 0 / 12 | 14 / 36 / 0 / 16 |
| Tier 2 + pack, after #400 | 39 | 21 / 24 / 0 / 15 | 13.1 / 55.1 / 0 / 11.0 |
| Tier 2 + pack, this change | 53 | 21 / 20 / 0 / 5 | 15.3 / 46.5 / 0 / 13.3 |

- **The pack columns are back within 3 and 7 bores** (47 against 50, 53 against 60), and gas hull a bore is near the old values (55.6 against 50, 46.5 against 36). The gas deaths still run higher than before (22 against 9, 20 against 10), because the pods that gas no longer ends go on to die to something else.
- **The columns without a pack are not back: 21 against 36, and 30 against 46. The rest of the gap is lava, not gas.** Lava ends 64 and 55 of the 100 bores (it was 42 and 37) and the ring of the taller box costs 24 bricks and not 20, so a rack of 32 runs out sooner. A rack of 38 (32 x 24 / 20), which is a diagnosis and not a change, gives only 24 and 35. A touch of lava is box physics, as the issue said, and stays. It is a lava and lining question and not a gas one: [#432](https://github.com/pkeppeler/deepcharter/issues/432).
- **Gas still decides.** A Mole with no sounder: 7 reach layer 2 and 44 die of gas (hull 69 a bore of gas); with the pack 15 and 57 (81). Before #400: 5 and 41 (72), 13 and 47 (79). The part still matters (21 to 53 against 7 and 15), and the unprepared pilot dies to gas about as often as before.
- **The braced column** (`BRACE=1`, tier 1, rack 32 + pack): 62 of 100 reach layer 2 (46 after #400, 30 without the brace).

**Decisions (A).**
- The Mole's cab stays tall; the answer is in how a blast spreads, and not in the size of the bore, the sounder parts or the bleed. No sounder number changed.
- The share is the ratio of the cells, not a tuned number, so a chassis added later pays what its shape says (a 2 x 4 pays 1/2, a 3 x 3 pays the whole blast).
- The pass bars are the #373 rule against the new bounds: 16 / 42 / 23 / 45. They are design-log numbers; `LavaBoreTest` prints the figures and asserts none.
- Not a HUD change and not a new look, so no demo.

**Open questions.** Why a taller pod dies more to lava, and what the ring should cost it (a brick for each 6 cells, a bigger rack for a taller chassis, or a taller box that shrugs off the top row). Answered by [Lava and the taller Mole's lining (#432)](#lava-and-the-taller-moles-lining-432-a).

## Lava and the taller Mole's lining (#432, A)

**Problem.** After [#424](#gas-on-the-taller-mole-424-a) the pack columns were back (47 and 53 of 100 reach layer 2, against 50 and 60 before [#400](#pod-sizes-for-the-cabs-400)), but the columns without a pack were not: 21 and 30 against 36 and 46. Lava ended 64 and 55 bores of the 100 (it was 42 and 37). The user asked for the taller cab for ergonomics and not for a harder game. The box meets more lava (box physics, kept), and a ring of the taller box costs 32 bricks by hand and 24 at tier 2 (it was 24 and 20), so a rack of 32 runs dry sooner. What should the liner's ring cost a taller pod?

**Candidates.** `LavaBoreTest`, `DEEPCHARTER_LAVA_BORES=100`, seed 0, liner 2, rack 32 unless the row says more, the sounder part of the tier named (the bot reacts only to what the part tells it). Reach is bores that reached layer 2. Deaths are by last cause: lava / gas / landing / crust. The runs are deterministic.

| Candidate | Tier 1 | Tier 2 | Lava deaths (1, 2) | Racks that ran dry (1, 2) | Bricks a bore (1, 2) |
|---|---|---|---|---|---|
| Before #400 | 36 | 46 | 42, 37 | | |
| Baseline: #424, a ring of every open cell | 21 | 30 | 64, 55 | 37 (liner alone) | 24.5 (liner alone) |
| R. Rack scaled with the ring: 43 bricks (32 x 32 / 24) | 28 | 35 | 46, 44 | 38, 36 | 32.8, 30.9 |
| S. A lining cost per 6 cells | not run: the same as R | not run | | | |
| W. Only cells lava can reach, wide view (8 blocks, not 3 and 4) | 42 | not run | 25 | 11 | 15.2 |
| **L. Only cells lava can reach (the pick)** | **46** | **55** | **21, 18** | **7, 6** | **14.7, 14.3** |

| Other columns | Reach, baseline | Reach, L | Deaths lava / gas / landing / crust, L |
|---|---|---|---|
| No part, no lining | 0 | 0 | 98 / 2 / 0 / 0 (as before: nothing changed) |
| Liner 2, no sounder | 7 | 14 | 15 / 60 / 0 / 10 (baseline 41 / 44 / 0 / 7) |
| Tier 1 + pack 64 | 47 | 48 | 15 / 24 / 0 / 11 |
| Tier 2 + pack 64 | 53 | 58 | 15 / 21 / 0 / 5 |
| Braced (`BRACE=1`, tier 1 + pack) | 62 | 63 | 15 / 20 / 0 / 0 |

- **A bigger rack alone (R) does not do it.** 43 bricks gave 28 and 35, and 38 of 100 racks still ran dry. A ring is as tall as the pod's box plus the stretch below it, and most of its open cells hold air that no lava will ever flow into: the rack spent on them is the rack that is dry when lava comes. That is the cause the rack does not answer, and a rack that scales with the chassis is also a mass and a cargo cost on every pod that carries it.
- **S is R.** A brick for each 6 cells of the ring instead of each 4 is the same bricks spent for the same cells as a rack a third larger. It was not run for that reason.
- **L lines what lava can flood.** `PodLining.cellsToLine(pod, reach, lavaOnly)` finds every lava block in a view round the ring (`PodLinerTuning.lavaSpread` blocks beyond it on each side, 3 as far as lava spreads over open ground; `lavaAbove` cells over the top row of the box, 4, because lava pours down an open shaft and never up) and floods from each through open cells (air, fluid, a plant) inside the view. The ring keeps the open cells that flood, in the order above. The pod's own bore counts as open, so lava that can run down the shaft into the box is lined against. Rock, ore and Densestone stop the flood. Hand lining is not changed: the pilot lines the whole ring and keeps the control of what it costs.
- **W** widens the view to 8 blocks on every side and above. It gave 42 and lava ended 25 bores, so the wider view bought nothing, and it floods a bigger volume at each ring.
- **A taller pod pays no more for its lining.** The ring's cost no longer follows the height of the box but the lava in view: a bore lays 12 to 16 bricks, and only 7 of 100 racks run dry (37 before). The taller Mole of the same part, rack and bot is better off than the old one (lava ended 42 and 37 bores of 100 before #400, 21 and 18 now).

**The pick: L, and it overshoots (A).** The no-pack columns reach layer 2 in 46 and 55 of 100, ten and nine above the 36 and 46 of before #400. This is the honest result of a mechanic that fits the cause, and not a tuning to a number:
- The old numbers came from a ring that spent half of its bricks on air. With the bricks spent where lava is, lava ends 21 and 18 bores, which is what an unlimited rack gave on the old Mole (18, [Liner](#liner-vs-hand-lining-vs-a-straight-bore-measured)). More lining cannot bring it lower. What is left is lava that outruns the ring, and the gas and the crust.
- The only ways down to 36 and 46 are a smaller rack, a smaller view or a worse order, each a way to make lining worse on purpose. W (a wider view) did the opposite of what a smaller one would, and gave less than L. The #433 pack columns are kept or better (48 and 58 against 47 and 53, braced 63 against 62).
- Lava is not trivial. A pod with no part or no lining dies in it (98 of 100); with the liner alone 15 die in lava and 60 in gas; with the sounder 15 to 21 die in lava and 20 to 24 in gas.
- The cost is that a pack of bricks is worth little now: the pack adds 2 to 4 bores on the sounder columns, where it added 14 before #400 and 23 to 26 on the build of #424. The rack of 32 is enough for a bore (it runs dry in 7 of 100 bores), so a pilot has no reason to carry the 64 for the liner. It still pays for hand lining and for the liner of a pod with no hopper. The spoil bill falls with it: 12 to 16 bricks a bore against 25 to 33, so one bay of spoil (32 bricks) lines two bores.

**The bounds moved, so the bars move (A).** *(Superseded by [#442](#liner-economy-after-432-442-a).)* The omniscient bots (`GAS=sounder1` and `GAS=sounder`) on this build, with the #373 rule again (the bound minus 5 reach, plus 5 gas deaths and gas hull). The bars of #424 (16 / 42 / 23 / 45) are replaced.

| Column | Reach: bound / bar / measured | Gas deaths: bound / bar / measured | Gas hull: bound / bar / measured |
|---|---|---|---|
| Tier 1, rack 32 | 46 / 41 / **46** | 23 / 28 / **23** | 56.5 / 61.5 / **56.5** |
| Tier 1, rack 32 + pack 64 | 48 / 43 / **48** | 24 / 29 / **24** | 58.2 / 63.2 / **58.2** |
| Tier 2, rack 32 | 52 / 47 / **55** | 20 / 25 / **21** | 48.6 / 53.6 / **48.4** |
| Tier 2, rack 32 + pack 64 | 55 / 50 / **58** | 21 / 26 / **21** | 49.8 / 54.8 / **49.4** |

The tier 1 part equals its bound to the bore and the tier 2 part beats it by 3, as in #424. The bounds and the parts were measured on the build of the first draft, and the tier 2 no-pack bound and part again after the view above the box was made to count 4 cells over the top row of the box (it had counted 5): the bound went from 51 to 52, the part from 54 to 55, nothing else moved in the columns re-run (tier 1, tier 2 + pack). The bars are design-log numbers: `LavaBoreTest` prints the figures and asserts none.

**Pins.** `PodLinerTest`: a ring with no lava to reach lays nothing and leaves the rack full and not dry; lava 4 blocks over the top row of the box floods the ring and is lined against, 5 blocks over is not in the view; lava 3 blocks beside the ring, joined to it by open cells, is lined against and 4 blocks beside is not; lava sealed behind rock calls for nothing. `OddChassisTest` and `TallChassisTest` run a ring in an open room on the 3.9 x 2.9 and 1.9 x 3.9 chassis: no lava lays nothing, lava 3 blocks beside the ring lines all `4 x width x height` cells. The existing ring, pack split, drill and fall cases keep their brick counts with a lava source set in the shaft (a drilling pod has one in view for each ring, since the first ring lines the lava that is in its view). `EconomyAffordabilityTest` and `EarlyRunModel` read no brick count, so no pin moved.

**Trade-offs and tuning knobs.** `PodLinerTuning.lavaSpread` (3) and `lavaAbove` (4). Lava in an unloaded chunk reads as air, so a ring does not see it; the view is at most 3 blocks beyond the ring and a few more above the box, so the loaded chunks of a pod cover it. A pocket of lava further than the view away is not lined against until the pod bores near it, which is the cost of a view that is not the whole cave.

**Open questions.**
- Is a liner whose rack does not run dry and whose pack is idle still a rung that asks for spoil? A bore lays 12 to 16 bricks, so the hopper is needed for one bay in two bores. Answered by [#442](#liner-economy-after-432-442-a): a rack of 24 runs dry in 10 bores of 100, and the pack brings that to 0 or 1. The lava ladder's rung 3 (the heat-shield hull) may make the liner a niche part either way.
- Hand lining reaches one slab below the pod and lines the whole ring, 32 bricks for the taller Mole. It was not measured here and may want the same view as an option the pilot can choose.
- Lava that flows into a lined stretch later, from beyond the view, lines nothing: the liner counts what it sees at the ring. Answered by [#454](#the-lava-watch-454-a), the watch of rung 4 of the ladder. Since [#1663](https://github.com/pkeppeler/deepcharter/issues/1663) the watch draws no line; the thermal scanner is the pilot's cue.

## Liner economy after #432 (#442, A)

**Problem.** After [#432](#lava-and-the-taller-moles-lining-432-a) the liner lines only the cells lava can reach: a bore lays 12 to 16 bricks, the rack of 32 runs dry in 7 of 100 bores, and a pack of 64 bricks adds 2 to 4 bores of 100 (it added 14 before #400). The pack and the spoil hopper stopped being a reason to buy or carry anything. What gives the liner, its rack, the pack and the hopper each a reason to exist, without making the default pod harder than it is on main?

**Candidates.** `LavaBoreTest`, `DEEPCHARTER_LAVA_BORES=100`, seed 0, liner 2 and the seep sounder of the tier named (tier 1, tier 2), braking on. Reach is bores that reached layer 2. Dry is racks that ran out. The runs are deterministic; the rack is `DEEPCHARTER_LAVA_BORES_BRICKS`, the pack `_PACK=<n>`. Main (the build of #440, rack 32) is the baseline.

| Candidate | Kind | Reach, no pack (1, 2) | Reach, pack 64 (1, 2) | Racks dry, no pack (1, 2) | Lava deaths, no pack (1, 2) |
|---|---|---|---|---|---|
| Before #400 | | 36, 46 | 50, 60 | | 42, 37 |
| **Main: rack 32** | | 46, 55 | 48, 58 | 7, 6 | 21, 18 |
| A. Rack 16 | capacity | 36, 46 | 48, 57 | 32, 26 | 42, 35 |
| **A. Rack 24 (the pick)** | capacity | **44, 51** | **48, 57** | 10, 10 | 24, 22 |
| A. Rack 8 (tier 2 only) | capacity | not run, 8 | not run, 57 | not run, 87 | not run, 84 |
| B. A liner at half price ($250, $500) | price | 46, 55 | 48, 58 | 7, 6 | 21, 18 |
| C. Slag glaze: the pack's bricks absorb 2 hull of lava each (prototype, not kept) | new brick use | not run | not run, 58 (rack 32), 57 (rack 16) | | |
| D. A wider view, 8 blocks beside and over (tier 2 only) | information | not run, 50 | | not run, 11 | not run, 23 |

**The pack columns.** The same bot, rack and pack in 3 sizes. Reach (lava deaths, racks dry) for tier 1, then tier 2.

| Rack | Pack 0 | Pack 16 | Pack 32 | Pack 64 |
|---|---|---|---|---|
| 32 (main) | 46 (21, 7) / 55 (18, 6) | 47 (17, 3) / 56 (17, 3) | not run | 48 (15, 0) / 58 (15, 0) |
| **24 (pick)** | 44 (24, 10) / 51 (22, 10) | 46 (20, 5) / 55 (18, 5) | 47 (16, 1) / 56 (17, 2) | 48 (15, 0) / 57 (16, 1) |
| 16 | 36 (42, 32) / 46 (35, 26) | 46 (21, 7) / 55 (18, 6) | 47 (17, 3) / 56 (17, 3) | 48 (15, 0) / 57 (16, 1) |

- **The pack and the hopper have a measured job at every rack.** On the rack of 24 the pack adds 2, 3 and 4 bores at tier 1 for 16, 32 and 64 bricks, and 4, 5 and 6 at tier 2, and lava deaths fall from 24 to 15 and from 22 to 16. On main it adds 1 to 3. A bay of 32 bricks (16 rack + 16 pack, or 24 + 8) is the hopper's job: without the hopper there is no brick at all.
- **A pack of 16 restores main.** A rack of 24 with 16 bricks in the pack reaches 46 and 55 bores, the same as main with no pack. A first bay makes 32 bricks, 24 for the rack and 8 for the pack, so a pilot who keeps the overflow of two bays carries 16.
- **Rack 16 gives the pack a bigger job (11 to 12 bores) and costs the unpacked pod 10 bores.** It is the shape of before #400, but it is harder than main for every pod that carries no pack: 46 to 36 and 55 to 46 reach, lava deaths 21 to 42 and 18 to 35. Not picked for that reason.
- **Rack 8 is no liner.** 87 of 100 racks run dry without a pack.
- **B.** The price changes nothing in a bore. Liner tier 1 would take 1 layer 2 run to buy and tier 2 would take 2, against 2 and 4 (nets of $312 and $300, `EconomyAffordabilityTest`; this is arithmetic from the nets, not a run). It gives no reason to carry a pack or a hopper. Not built.
- **C.** A pod in lava burns bricks from the pilot's pack to cut the hull it loses. The bot never leaves the lava (the flood follows the shaft), so the bricks only stretch the time in it: contact ticks per encounter go from 132 to 367, lava deaths stay at 15 and reach stays at 58. The pack pays 10 more bricks a bore (26.0 against 15.7). A pilot who reacts could use those seconds; the bot cannot show it. It is a candidate for rung 3 of the lava ladder ([#232](https://github.com/pkeppeler/deepcharter/issues/232)), where it is noted. Not built.
- **D.** A view of 8 blocks (what #432 called W) on today's build: reach 50 (55), lava deaths 23 (18), racks dry 11 (6). More bricks go to lava that does not reach the pod. This measures a wider lining, not a HUD cue: the bot reads no HUD, so the cue itself has no number. Lava from outside the view is [#454](https://github.com/pkeppeler/deepcharter/issues/454).

**The pick: A, a rack of 24 (A).** The pack and the hopper each add a measured 2 to 6 bores, and the unpacked pod is closer to main than at 16. The default build is still a little harder than main when the pilot carries no bricks: tier 1 reaches layer 2 in 44 bores of 100 (46 on main), tier 2 in 51 (55); lava ends 24 and 22 (21 and 18); 10 racks in 100 run dry (7 and 6). The cost is on purpose and small, and a pack of 16 bricks removes it.

**What each part is for, on the pick** (tier 2 sounder, 100 bores):

| Part | Measured reason |
|---|---|
| Liner | Lava ends 22 bores with it and 98 without any part or lining (#432). Reach 51 against 0. |
| Rack of 24 | Carries a usual bore: 12 to 14 bricks on average. The rack alone leaves 10 of 100 racks dry; a rack of 8 leaves 87. |
| Pack | The long bores: with 16, 32 and 64 bricks reach is 55, 56 and 57, racks dry 5, 2 and 1. A bore lays up to 80 bricks. |
| Spoil hopper | The only source of slag brick. A full bay (64 spoil) makes 32 bricks, 24 for the rack and 8 for the pack (`OreProcessorTest`), which is about 2.3 bores. |

**Hand lining needs the pack.** A Mole's hand ring is 32 bricks ([ADR 0043](../adr/0043-the-mole-is-tall-for-an-upright-pilot-and-the-ladder-is-the-bore-width.md)), more than the rack of 24 holds, so a Mole that lines by hand draws at least 8 bricks from the pilot's pack for every ring. Before #442 a full rack (32) paid for one ring. The sounder 2 pod that lines by hand reaches layer 2 in 5 of 100 bores (6 on main), and lava ends 91 (90).

**Prices and the early-run model.** No price moved. The rack's size moves the mass of a hopper pod (`EarlyRunModel.hopperMass`), so the runs with a hopper moved a little. `EconomyAffordabilityTest`, before and after:

| | Main (rack 32) | After (rack 24) |
|---|---|---|
| Full bay and rack, mass of 100 engine power | 12.8 | 11.2 |
| Liner tier 1, $500: layer 2 run net, runs | $312.39, 2 | $312.41, 2 |
| Liner tier 2, $1,000: layer 2 run net, runs | $300.20, 4 | $300.22, 4 |
| Lined layer 2 run against an unlined layer 1 run ($115) | $300 | $300 |
| Prospector restore, $1,390 (no hopper mass) | 4 runs | 4 runs |
| Quantum teleporter (SPEC section 11 note), runs of $348 (band 1.5 to 2) | 1.98 | 1.98 |
| Matter transmitter, runs of $348 (band 3.5 to 4) | 3.99 | 3.99 |

**The bars move (A).** The omniscient bots on this build, rack 24, with the #373 rule (the bound minus 5 reach, plus 5 gas deaths and gas hull). They replace the bars of [#432](#lava-and-the-taller-moles-lining-432-a) (reach 41 / 43 / 47 / 50) and the older ones of #373, #400 and #424.

| Column | Reach: bound / bar / measured | Gas deaths: bound / bar / measured | Gas hull: bound / bar / measured |
|---|---|---|---|
| Tier 1, rack 24 | 44 / 39 / **44** | 23 / 28 / **23** | 56.5 / 61.5 / **56.5** |
| Tier 1, rack 24 + pack 64 | 48 / 43 / **48** | 24 / 29 / **24** | 58.2 / 63.2 / **58.2** |
| Tier 2, rack 24 | 48 / 43 / **51** | 20 / 25 / **21** | 48.6 / 53.6 / **48.4** |
| Tier 2, rack 24 + pack 64 | 54 / 49 / **57** | 21 / 26 / **21** | 49.4 / 54.4 / **49.1** |

The tier 1 part equals its bound to the bore and the tier 2 part beats it by 3, as in #424 and #432. The bars are design-log numbers: `LavaBoreTest` prints the figures and asserts none.

**Pins.** `OreProcessorTest`:
- a full bay fused into an empty rack makes 24 bricks for the rack and 8 for the pack;
- fusing into a rack of 22 fills it with 2 and sends 8 to the pack;
- a full rack and a full pack make nothing;
- a rack over its capacity (an older save with 30 bricks) keeps its 30, and every new brick goes to the pack, with nothing lost.

`PodLinerTest` pack-split cases set the rack by hand and pin the draw on the pack after the rack. The evidence scenarios `pod-liner` and `pod-liner-dry` start with a full rack of 24.

**Tuning knob.** The stock rack's 24, in `UpgradeTuning`'s `brick_rack` row ([the larger rack](#the-larger-slag-rack-2311-a)). A rack above the capacity (an old save) keeps what it has and is not topped up.

**Open questions.**
- Lava that flows into a lined stretch from beyond the view is not lined. Answered by [#454](#the-lava-watch-454-a): every pod watches for it, and the liner stays as it is. Since [#1663](https://github.com/pkeppeler/deepcharter/issues/1663) the watch draws no line; the thermal scanner is the pilot's cue.
- ~~Rung 3 (the heat-shield hull): candidate C is a start.~~ Answered by [#482](#the-heat-shield-482-a): built as the heat shield, and measured with a pilot that leaves the lava.
- Does hand lining want a rack of its own, now that the rack is smaller than the 32 bricks a Mole's hand ring costs?

## The lava watch (#454, A)

**Problem.** The liner lines only the cells lava can reach within its view (3 beside the ring, 4 over the box). Lava from beyond it, or from a chunk that was not loaded at the ring, can run into a stretch the pod has passed, and nothing told the pilot: the thermal scanner shows lava 36 blocks ahead and nothing behind. A wider view was measured and made things worse (candidate D of [#442](#liner-economy-after-432-442-a): reach 50 against 55, with more dry racks). So the gap becomes rung 4 of the ladder (#232): a warning, with seconds to act.

**The design.**
- **Trigger.** Flowing lava (not a still source) joined to the pod's box by open cells (air, fluid, a plant: the cells a ring takes a brick in) within 12 blocks of path. Rock, ore and lining cut the path, so sealed lava never warns. A source warns the moment it flows, which a bore that opens it makes happen at once. Lava inside the box itself is not read: the pod is burning then, and "HULL BURNING" says so.
- **Only lava that comes nearer.** A lavafall that has settled would keep the watch reading (and, while it drew a line, the line and the lamp on) for as long as the pod stayed near it. So the watch remembers the nearest lava of its last look. It warns when the lava is nearer than at the last look (or is new), and always when the lava is within 6 blocks. Farther lava that has come no nearer for 6 looks (60 ticks, two flow steps) falls quiet, and warns again when it next comes nearer. The reading is latched for those 6 looks, so a front that moves once in 30 ticks does not flicker it (it still matters for the cap).
- **Who has it.** Every pod with a pilot, with no part and no price. The pilot who most needs the warning is the one who bought no liner, and a part to hear lava behind would make the cheapest pod the blindest. A pod with no pilot, and a wreck, read nothing.
- **Cost.** One breadth-first walk of at most 12 blocks of open cells (about 2,300 cells in an open cave, a few dozen in a bore) every 10 ticks, so twice a second. It reads through `LoadedBlocks`: a chunk that is not loaded reads as air and is never loaded for it.
- **No line (#1663).** The watch first drew an ALERT line (`LAVA IN THE SHAFT <n> OFF  LINE OR LEAVE`, `LAVA ABOVE <n> OFF  CAP THE SHAFT OR LEAVE`). A playtester could not read it and found it came when they were already burning, and the user decided (2026-11-27, 2026-11-28) that lava is seen on the scanner, so both lines are gone for every pilot. The thermal scanner (tier 2, `ScannerTuning.lavaTier`) is the lava counter; a pilot with a tier 1 scanner gets no lava cue before the burn, by choice: the thermal tier is what they buy. "HULL BURNING" and its hiss stay, since they report the burn itself. The walk still remembers whether the first step of the path to the nearest lava leaves the box upward, for the cap below. The state is a server-only attachment (`pod_lava_watch`, version 1).
- **The cap (rung 4's counter for lava from above).** A ring of hand lining reaches the cells beside the box and one slab down, so no brick of it can stop lava that comes from above. While the watch reads lava above, hand lining first lays a lid of slag brick in the open cells over the box, at most one for each cell of the bore (`Chassis.slabCells`: 4 for the Mole), then goes on with the ring. Never in the pod's own way up ([ADR 0330](../adr/0330-no-lining-shuts-the-way-its-own-pod-came-by.md)): a chimney too narrow for the pod is closed, its shaft is not. The liner does not cap: its ring still follows lava in its own view. The lid cells are open cells one above the box, and lava or air in them is replaced. The lid is bricks the pilot already carries or the rack holds, so it costs no new item. **Cost:** 4 bricks for a Mole is one sixth of the 24-brick rack of [#452](#liner-economy-after-432-442-a), and 4 bricks at 8 ticks a brick is 32 ticks (1.6 s) of lining, well inside the 360 ticks the watch reads it before the burn. A Prospector (3 x 3 bore) pays 9.
- **Time to act.** Lava flows a block in about 1.5 seconds. The staged flow measured the watch speaking 360 ticks, 18 seconds, before the hull first lost a point, with the lava first seen 12 blocks off. At 10 hull per second a stock Mole has 10 seconds in lava on top.
- **What the pilot does.** Seeing lava on the thermal scanner: line by hand (the lining caps a chimney or a roof first when the watch reads lava above; in the pod's own shaft it lays no lid and says to get past the lava), move out of the shaft (a sidestep opens a new branch the lava follows slowly), or pull up and out. A pod with a liner lines its next ring by itself.

**Ladder.** By hand (#313), the liner (#339), the heat-shield hull (open), and the watch, whose cap stops what falls from above on the stretch already passed. It makes the default build no harder: the cap costs 4 bricks.

**Pins.** `PodLavaWatchTest`, 18 tests:
- lava flowing down a 19-cell shaft from outside the liner's view is read, as lava from above, before the first hull loss, and with the lava at least 2 blocks off;
- a pod with no lava about, and a pod with lava above a rock plug in the shaft (within reach as the crow flies, joined to nothing), read nothing for 400 ticks and keep the whole hull;
- flowing lava put in place directly reads exactly: 12 blocks along a corridor reads 12, 13 blocks reads nothing, beside the box reads 1; over the box it reads 1, 5 blocks up the shaft 5, 12 up 12 and 13 up nothing, all from above;
- a brick between the lava and the pod reads nothing, and a pod with no pilot reads nothing;
- lava that settles beyond the near band warns, then falls quiet with the lava still flowing; lava that settles within it keeps warning;
- hand lining after the warning from above lays a lid under a chimney, the warning goes out, and the lava runs on over the lid with the hull never burned;
- the state survives a save, and an unreadable version is kept and never throws.

**Tuning knobs.** `PodLavaWatchTuning.reach` (12), `scanEveryTicks` (10), `nearBand` (6) and `quietScans` (6).

**Open questions.**
- A cap that stops further lava needs bricks the pilot may not have: lava from above is then a reason to carry a few.
- ~~Does the heat-shield hull (rung 3) make the warning moot for a late pod?~~ No: [the heat shield](#the-heat-shield-482-a) only buys seconds, and the thermal scanner is what tells the pilot to use them.

## The heat shield (#482, A)

**Problem.** Rung 3 of the lava ladder ([#232](https://github.com/pkeppeler/deepcharter/issues/232)). Since #288 lava takes the hull, so a stock Mole has 10 seconds in lava. Hand lining, the liner and the lava watch keep lava out or say it is coming. Nothing buys a pod seconds once it is in the lava. Candidate C of [#442](#liner-economy-after-432-442-a) (the pack's bricks absorb lava hull damage) raised contact ticks from 132 to 367 on the bore bot and added no reach, because that bot never leaves the lava. This rung builds it as a part, and measures it with a pilot that does.

**The ladder.**
1. By hand ([Hand lining](#hand-lining-313-a)): cheap, slow, teaches the danger.
2. The liner ([Liner](#liner-339-a)): lines the stretch the pod is about to bore.
3. The heat shield (this rung): the pod burns slag brick in place of hull while lava touches it. It buys seconds and spends the bricks that would have lined the next stretch.
4. The top tier is a later part, with the heat-leaning Crawler chassis (SPEC section 7): the pod shrugs off brief lava and lining becomes optional. This tier is not that. It keeps lining necessary on layers 1 and 2 (measured below).

**The mechanic (slag glaze).**
- **The part.** A track of its own, `heat_shield`. Tier 1 is crafted and fits any chassis; tiers 2 and 3 are purchases ([below](#heat-shield-tiers-2-and-3-712-a)).
- **While lava touches the pod,** each tick's lava damage (10 hull a second, times the radiator ratio) is soaked by burning slag brick, 4 hull a brick (`hullPerBrick`). The brick comes from the rack first, then from the seated pilot's pack if `PodLining.mayUseStores` lets that pilot use the pod's stores. The rack is the pod's own part, so it burns for any pilot or none (as the liner draws on it; `PodHeatShieldTest` pins a stranger's pod); only the pack, which is the pilot's, is gated (A). With no brick left the lava takes the hull at the full rate. A full rack of 24 bricks soaks 96 hull, so it doubles a stock Mole's 10 seconds.
- **It soaks lava only.** A fall, gas and the crust are not its business. A radiator still counts: a cooler pod burns fewer bricks.
- **Feedback.** While the glaze has bricks the HUD swaps "HULL BURNING" for "GLAZE HOLDING  BRICKS LEFT: 14" (the same alert colour, so the cockpit lamp stays lit: the pod is still in lava). When the bricks are spent it shows "GLAZE SPENT" over "HULL BURNING". Each brick burned plays a crackle (`pod.glaze_burn`, glaze crazing). The hull hiss plays only when lava reaches the hull. The count is a synced pod field (`glazeBricks`), kept by the server each tick, so the HUD reads one number.

**Trade-offs.** The bricks are the liner's: a pod that glazes has fewer bricks to line with, and a rack of 24 holds one usual bore of lining (12 to 14 bricks). So the shield is a reason to carry a pack, and to keep the spoil hopper. It adds no weight and slows nothing.

**Tuning knobs.** `PodHeatShieldTuning.tiers` (hull a brick, pack first) and `UpgradeTuning` `HEAT_SHIELD` (prices); the tiers are in [the tiers section](#heat-shield-tiers-2-and-3-712-a). The sound `pod.glaze_burn`. Skins: the part's item icon, model and lang keys, the two HUD lines.

### The heat shield vs. the ladder: measured

#482. `LavaBoreTest`, `DEEPCHARTER_LAVA_BORES=100`, seed 0, a stock Mole with the tier 2 seep sounder (so the bot meets gas as the pick of [#442](#liner-economy-after-432-442-a) does), rack of 24, braking on. The runs are deterministic. New switches: `DEEPCHARTER_LAVA_BORES_SHIELD=1` (the part) and `DEEPCHARTER_LAVA_BORES_PILOT=leave|ignore`.

**The pilot that leaves the lava (`leave`).** It reacts after half a second of lava contact (10 ticks, the time to read the HUD line). It pulls the rotor and climbs until it has been clear of lava for half a second and 2 slabs above the contact, then turns back: the bore ends alive. A pilot that is still in lava after 3 seconds of climbing is trapped (it has sidestepped, and rock is over it): it lets go of the rotor, lines by hand, and drills on. `ignore` is the old bot that never reacts. A bore that turns back reaches nothing, so "reach" for `leave` is the bores that never needed to turn back or that lined out. The pilot has no sense of the shield: the glaze only pays for its climb.

| 100 bores, tier 2 sounder, rack 24 | Reach | Touched lava | Contacts a bore | Ticks in lava a bore | Hull lost to lava a bore | Hull a contact (mean / p50) | Lava deaths | Turned back | Bricks a bore (glaze) |
|---|---|---|---|---|---|---|---|---|---|
| Never reacts, liner 2 (the pick of #442) | 51 | 23 | 0.24 | 34.0 | 17.0 | 70.7 / 71.5 | 22 | 0 | 13.7 (0) |
| Never reacts, shield alone | 0 | 100 | 1.01 | 382.8 | 97.5 | 96.5 / 100.0 | 100 | 0 | 24.0 (24.0) |
| Leaves, no part, no bricks | 0 | 100 | 1.06 | 55.3 | 27.8 | 26.2 / 9.5 | 23 | 77 | 0.0 (0) |
| Leaves, rack only (hand lining out of a trap) | 0 | 100 | 1.18 | 54.4 | 27.2 | 23.0 / 10.5 | 22 | 77 | 1.7 (0) |
| **Leaves, shield alone** | 0 | 100 | 1.21 | 84.9 | 20.3 | 16.8 / 0.0 | 23 | 77 | 7.6 (7.1) |
| Leaves, liner 2 | 51 | 23 | 0.23 | 22.5 | 11.2 | 48.8 / 39.2 | 15 | 7 | 14.4 (0) |
| **Leaves, liner 2 + shield** | 51 | 23 | 0.24 | 36.1 | 11.2 | 46.7 / 38.7 | 16 | 7 | 15.8 (2.1) |
| Leaves, liner 2, pack 16 | 55 | 19 | 0.19 | 21.7 | 10.8 | 57.1 / 68.5 | 15 | 3 | 15.5 (0) |
| **Leaves, liner 2 + shield, pack 16** | 55 | 19 | 0.21 | 49.4 | 10.8 | 51.6 / 39.2 | 16 | 3 | 19.4 (4.5) |
| Leaves, liner 2, pack 64 | 57 | 17 | 0.17 | 21.3 | 10.6 | 62.6 / 70.6 | 15 | 1 | 16.4 (0) |
| **Leaves, liner 2 + shield, pack 64** | 59 | 17 | 0.17 | 91.3 | 8.7 | 51.0 / 66.4 | 11 | 1 | 27.0 (10.7) |

**Reading.**
- **It buys time in lava.** Alone, the shield takes the median hull lost in a lava contact from 9.5 to 0, and the hull lost to lava a bore from 27.8 to 20.3, while the pod spends 85 ticks a bore in lava against 55 without it. A bore that turned back keeps its whole hull instead of about 90.
- **It does not make lining optional.** The shield alone reaches layer 2 in 0 of 100 bores, as the pod with no part does, and the pod touches lava in every bore. The liner reaches it in 51. Every bore with no liner meets Deep Claim's lava and has to turn back. Seconds in lava do not cross it, because the flood follows the shaft: even a never-reacting pilot with the shield (which lives 19 seconds in lava instead of 10) reaches nothing.
- **It cannot save a trapped pod, and does not pretend to.** 23 bores die in lava with or without the shield. Those are pods that sidestepped and have rock overhead: the climb is blocked, and a Mole's hand ring is 32 bricks, 256 ticks, more than 96 hull of glaze and more than a rack of 24. Both need more bricks than the rack holds.
- **Under a liner it is nearly idle at the default rack.** The liner spends the rack, and the bores that touch lava are mostly those whose rack ran dry (2.1 bricks a bore go to the glaze). Reach stays 51 and the hull lost a bore is 11.2 with or without it.
- **It pays for a big pack.** With a pack of 16 bricks the shield changes nothing in reach (55 either way). With 64 it reaches layer 2 in 59 bores against 57 with the pack alone, and lava deaths fall from 15 to 11. The glaze converts spare bricks into seconds, which gives the pack and the spoil hopper another job after #442.
- **A flat cut was not built.** A part that cut lava damage by a share would duplicate the radiator, spend nothing, and have no tension with lining. Burning the liner's own brick is what keeps lining the better buy.

**The pick (A).** `hullPerBrick` 4, $750, rack then pack. 3 was measured too (3 hull a brick, shield alone: same reach and hull lost a bore, 20.3, and 78 ticks in lava against 85): a full rack soaks 72 hull, 7 seconds. 4 makes the sentence "a full rack doubles the time in lava". The default build is no harder than on main: the part is a new buy and changes nothing for a pod without it.

**Open questions.**
- Should the glaze draw the pack before the rack, so the rack stays for lining? It would make the pack the armour reserve. Not built: a pilot's spare bricks should not vanish without a choice.
- The top tier with the Crawler (SPEC section 7): a flat cut on top of the glaze, or a glaze that costs nothing. Not designed here.
- A trapped pilot needs lining that is cheaper than 32 bricks. The lava watch's cap (4 bricks) is the nearest thing today.

## Heat shield tiers 2 and 3 (#712, A)

**Problem.** Tier 1 ([the heat shield](#the-heat-shield-482-a)) is nearly idle under liner 2: it burns 2.1 bricks a bore. The track needs rungs that a bigger pack and a better chassis turn into more seconds in lava.

**The ladder.** Same mechanic, two knobs per tier (`PodHeatShieldTuning`):

| Tier | Hull a brick | Brick order | Price | Who takes it |
|---|---|---|---|---|
| 1 | 4 | rack, then pack | crafted | any chassis |
| 2 | 6 | rack, then pack | $1,250 | the best a Mole takes |
| 3 | 8 | pack, then rack | $2,500 | Prospector (a Mole fits it and works it as tier 2) |

A full rack of 24 buys about 10 s of lava at tier 1, 14 s at tier 2 and 19 s at tier 3. Tier 3 burns the pilot's pack before the rack, so the rack stays for lining. Only a pack the pilot may use (`PodLining.mayUseStores`) burns; with no usable pack tier 3 burns the rack.

**Trade-offs.** The bricks are still the liner's. Tier 3 asks for a Prospector, so it is also a bet on a bigger hangar bill. `EconomyAffordabilityTest` pins the prices: tier 2 is 4 layer 2 runs of a Mole with tier 2 parts ($348 a run), tier 3 is 2 layer 2 runs of a Prospector with tier 3 parts ($1,693 a run, about two Prospector restores of 4 Mole runs).

### Heat shield tiers: measured

`LavaBoreTest`, 100 bores, seed 0, `leave` pilot, liner 2, pack 64, rack 24, tier 2 seep sounder (the setup of the tier 1 table above, which this reproduces: tier 1 gives 11 lava deaths and 10.7 glaze bricks a bore). `DEEPCHARTER_LAVA_BORES_SHIELD=<tier>`. Tier 3 rides `OddPods.DEEP_MOLE`, the Mole's frame with a Prospector's tier cap, because a Mole would hold it to tier 2; the bot's bore is the Mole's.

| Shield | Reach | Touched lava | Contacts a bore | Ticks in lava a bore | Hull lost to lava a bore | Hull a contact (mean / p50) | Lava deaths | Bricks a bore (glaze) | Glaze ran dry |
|---|---|---|---|---|---|---|---|---|---|
| none | 57 | 17 | 0.17 | 21.3 | 10.6 | 62.6 / 70.6 | 15 | 16.4 (0) | 0 |
| tier 1 | 59 | 17 | 0.17 | 91.3 | 8.7 | 51.0 / 66.4 | 11 | 27.0 (10.7) | 12 |
| tier 2 | 60 | 17 | 0.18 | 119.9 | 8.2 | 45.8 / 25.4 | 10 | 26.5 (10.2) | 11 |
| tier 3 (Mole bore) | 61 | 17 | 0.20 | 142.6 | 7.9 | 39.5 / 22.0 | 9 | 26.1 (9.7) | 11 |

**Reading.** Tier 2 beats tier 1 on both bars of the issue: 10 lava deaths against 11, and 10.2 glaze bricks a bore against 10.7. Tier 3 (measured on a Mole bore, not a Prospector's 3 x 3) adds one more death saved and 9.7 bricks. The gains are small because 23 bores touch lava with the shield or without, and the trapped ones need more bricks than any rack holds (see tier 1). What the tiers buy is time: the median hull lost in a contact falls from 66.4 to 25.4 and 22.0. Tier 3's pack-first order does not show in the bore figures (the bot's pack mostly outlasts the contact); it shows in `PodHeatShieldTest`.

**The pick (A).** 6 and 8 hull a brick and $1,250 for tier 2, as the issue proposed. (A) Tier 3 costs $2,500, not the issue's $5,000: $5,000 was 3.6 Prospector restores for one death fewer in 100. (A) The terminal says what tier 3 does that the price does not: under its tiers a note reads "tier 3 burns the pack's bricks first, so the rack stays for lining". The HUD panel is unchanged. The default build is no harder than main: the tiers are new buys and change nothing for a pod without them.

## Coolant (#1666, A)

**Problem.** The user asked (2026-11-27, at the friends playtest) for an upgrade with a tier ladder that clears lava round the pod so it does not burn. Every lava counter before it is a brick route (hand lining, the liner, the heat shield's glaze) that needs the spoil hopper and the processor loop first, or a flat cut (the radiator). None clears lava that already touches the pod. The user then decided (2026-11-28) that coolant comes in canisters bought at the pump, apart from fuel, so lava defence and fuel time do not compete.

**The part.** A track of its own, `coolant`, three tiers. Tier 1 is crafted (`CSC` `IRI`: copper, Silverium, iron, redstone) and fitted by use; tiers 2 and 3 are on the standard ladder. A track of its own and not a radiator extension (A): the radiator is a flat cut that spends nothing, and gas reads it too, so folding a consumable into it would make every radiator tier a coolant tier and tie the gas counter to the pump.

| Tier | Rack | Prime (burn a contact still costs) | Quenches ahead of the drill | Price | Who takes it |
|---|---|---|---|---|---|
| 1 | 1 canister | 10 ticks, 5 hull | none | crafted | any chassis |
| 2 | 2 canisters | 5 ticks, 2.5 hull | the slab it bores | $500 | the best a Mole takes |
| 3 | 3 canisters | none | the slab it bores and the 2 past it | $1,250 | Prospector |

**The mechanic.**
- **At the hull.** Once lava has touched the pod for the tier's prime, the nozzles fire: lava in the pod's own cells boils off to air, and lava in the cells round its box (one block out on every side, above and below too, so a flood from the shaft above is capped) sets to the layer's own rock (`PodCoolant.rockAt`: packed shale in layer 1, green shale in layer 2, basalt in layer 3 and below), which the drill bores like any. Over a crew below, a cell that would set to rock boils off to air instead, every time, and the pilot reads "Crew 34 m below: lava boiled off, not plugged. Move off" ([ADR 0321](../adr/0321-nothing-that-works-by-itself-closes-the-way-up-of-a-crew-below.md)). Never a deeper layer's rock: basalt is rated for layer 3 outpost shells, so quenching layer 1 lava must not mint it. A quenched cell is waste rock like the rest, so a pod with a hopper keeps a spoil from it. Each lava cell quenched spends one quench; a canister holds 8 (`quenchesPerCanister`). The nozzles fire as far as the rack goes; with the rack dry the lava burns as before. The prime is the tier's cost in hull: a contact costs 5 hull at tier 1 against the 100 of a stock Mole that keeps boring. It is shown, not hidden: the upgrade terminal lists it (`PRIME 0.5 -> 0.25 S`), the pump's tip and the handbook name it, and while the hull burns with coolant in the rack the HUD says `COOLANT PRIMING: NOZZLES FIRE SOON`.
- **Ahead of the drill (tiers 2 and 3).** While the pod drills, every 10 ticks (`aheadEveryTicks`) it looks at the tier's slabs of the bore ahead, the one it bores first, each with the ring of cells round it across the bore, and sets their lava to the layer's rock (air over a crew below) before the drill opens it. A cell ahead costs `aheadCost` quenches (1). It reads only loaded cells, nearest slab first.
- **Canisters at the pump.** The fuel pump has a COOLANT button beside CLOSE and a COOLANT line under the tank. It fills the rack of the pod parked there, at $30 a canister; a part-used canister is topped up for its share (the quenches loaded times $30 / 8, rounded up to the dollar), and an account that cannot pay for a full rack loads what it pays for. A pod with no coolant system is refused. A greyed COOLANT says why in its tip: no coolant system, a full rack, or an account that cannot pay for a quench. The $30 is tuned, not derived: a canister is held to a quarter of a stock layer 1 run, within the band of 0.15 to 0.35 runs that `EconomyAffordabilityTest` pins. The price is flat at every pump (A): the depth rates are fuel's, and a second price ladder would be one more number to explain for little.
- **Readout.** The status HUD shows `COOLANT 1.5 / 2 CANISTERS` while the part is fitted; under one canister left it reads `COOLANT LOW 0.5 / 2 CANISTERS`, an alert in the burning colour that lights the fourth lamp, before lava touches. While lava touches it shows `COOLANT PRIMING` (coolant in the rack, the nozzles waiting out the prime) or `COOLANT DRY: REFILL AT THE PUMP` (an empty rack). The upgrade terminal's note says a canister quenches 8 lava cells, and the pump's tip says the same. Each firing plays a sound of its own (`pod.coolant_quench`, the recipe `pod/coolant_quench` in `tools/sounds`: a valve, a cold spray dying and the new rock ticking, higher and shorter than the lava's roar it counters). The rack is a synced pod attachment (`pod_coolant`, version 1), whose disk and wire codecs refuse a count outside 0 to the biggest rack, so a bad save is unreadable, not a rack bigger than any part.
- **An unreadable rack** (a save from another version) quenches nothing, and the pump refuses to load it ("This pod has data from another version of the mod"); the HUD then shows no coolant line at all, so it never says DRY over a rack the pump will not fill. The pilot gets a pod with no coolant until the rack reads again.
- **Exposure (accepted).** A pod quenches any lava within its footprint plus one cell, and ahead of the drill by tier, as the liner and hand lining change blocks, with no check of who owns the ground: it only turns lava to the layer's rock, or to air in the pod's own cells and over a crew below, never removes a block that is not lava.
- A wreck quenches nothing. A part traded down keeps no more quenches than its rack holds.

### Coolant vs. the ladder: measured

`LavaBoreTest`, 100 bores, seed 0, a Mole with the tier 2 seep sounder, the `leave` pilot (it climbs out after half a second of contact; see [the heat shield](#the-heat-shield-vs-the-ladder-measured)) unless the row says it never reacts. New switch: `DEEPCHARTER_LAVA_BORES_COOLANT=<tier>`, with one full rack for the whole bore (a trip from the pump; the bot's free fuel top-ups do not refill it). Tier 3 rides `OddPods.DEEP_MOLE`, the Mole's frame with a Prospector's cap, so it bores a Mole's 2 x 2. The liner rows have the default rack of 24 bricks and no pack. All rows measured on this branch, by hand: the table is a manual run of `DEEPCHARTER_LAVA_BORES=100 DEEPCHARTER_LAVA_BORES_SOUNDER=2 DEEPCHARTER_LAVA_BORES_PILOT=<leave|ignore> [DEEPCHARTER_LAVA_BORES_COOLANT=<t>] [DEEPCHARTER_LAVA_BORES_LINER=2] tools/gametest.sh 'lava_bore_test*'` at the PR's head, and `LavaBoreTest` only logs it. The key claim is pinned on a staged bore instead (Pins, below).

| 100 bores, tier 2 sounder | Reach | Touched lava | Contacts a bore | Ticks in lava a bore | Hull lost to lava a bore | Lava deaths | Turned back | Quenches a bore (canisters, $) | Rack ran dry |
|---|---|---|---|---|---|---|---|---|---|
| No part | 0 | 99 | 1.09 | 58.4 | 29.2 | 25 | 74 | none | none |
| Coolant 1 | 0 | 99 | 1.78 | 38.0 | 19.4 | 21 | 74 | 3.0 (0.38, $12) | 23 |
| **Coolant 2** | 39 | 89 | 2.96 | 23.2 | 11.6 | 13 | 21 | 13.0 (1.63, $49) | 45 |
| Coolant 2, never reacts | 39 | 89 | 2.96 | 45.2 | 22.5 | 34 | 0 | 13.0 (1.63, $49) | 45 |
| Coolant 3 (Mole bore) | 62 | 9 | 0.11 | 3.9 | 2.0 | 5 | 4 | 17.1 (2.13, $64) | 18 |
| Liner 2 | 37 | 37 | 0.39 | 36.7 | 18.3 | 23 | 14 | none | none |
| **Liner 2 + coolant 2** | 63 | 14 | 0.34 | 1.9 | 0.9 | 1 | 0 | 4.7 (0.59, $18) | 2 |

**Reading.**
- **Tier 1 buys hull, not reach.** It stops no contact (the bot still turns back from 74 bores, since its prime is as long as the bot's half second of reaction), but it cuts the hull lost to lava a bore from 29.2 to 19.4 and lava deaths from 25 to 21, for $12 of coolant a bore. It is the cheap rung for a pilot who has not built the brick loop.
- **Tier 2 is the liner's peer, not its replacement.** It reaches layer 2 in 39 bores to the liner's 37 and loses fewer to lava (13 to 23), but it spends $49 of canisters a bore and its rack runs dry in 45 of them; the liner spends bricks the drill made. Together they reach 63 and lose 1 bore to lava, and the liner cuts the coolant to $18 a bore: lining is what keeps the coolant cheap, and the coolant is what catches the lava the liner's view missed.
- **Reacting still matters.** The same tier 2 with a pilot that never leaves lava reaches as far (39) but loses 34 bores to lava, as many as no part: with the rack dry, lava burns as before.
- **Tier 3 is mastery, on a Prospector.** Looking 3 slabs ahead it keeps lava off in all but 9 bores, for $64 a bore; it is the rung where lining becomes optional for a pilot who pays for it every trip.
- **Gas and the crust now end most bores** that coolant saves from lava (15 and 5 at tier 2): reach past this point is the sounder's and the brace's job.

**Tuning: what was tried (A).** The first cut (racks of 2, 3 and 4 canisters, tier 2 quenching the slab it bores and the one past it) gave tier 2 a reach of 65 and 1 lava death for $57 a bore: lava solved for a sixth of a layer 2 run, and the liner left with no job. Charging 2 quenches a cell ahead swung it the other way: the rack ran dry in 79 bores, reach fell to 14 and lava deaths rose to 32, more than no part, because the pod went deeper on coolant it no longer had. The pick narrows tier 2 to the slab it bores, charges 1 a cell, and halves the racks to 1, 2 and 3, so a tier 2 rack runs dry in about half the bores: the canisters are a resource to manage, as the issue asked. The default build is no harder than main: the part is a new buy and changes nothing for a pod without it.

**Trade-offs.** Coolant costs money every run; bricks cost spoil the drill made anyway. It is reactive: it quenches what is there now, and lava that flows in later from beyond the ring meets it again and spends again, where a lined ring holds for good and for the whole charter. Tiers 2 and 3 quench lava ahead that might never have reached the shaft, so they spend more for the hull they save (3.0 quenches a bore at tier 1, 13.0 at tier 2). And the rock it leaves is a patch, not a lined shaft: the next bore through it opens whatever lies behind.

**The lava ladder now.**

| Rung | What it does | Pays in | What it cannot do |
|---|---|---|---|
| Thermal scanner (tier 2) | Shows lava in the rock ahead | $500 once | Stop anything |
| Hand lining | Bricks over lava beside and below the slab, and in the roof, but never over its own shaft | Spoil bricks, time standing still | Keep up with a drilling pod |
| Liner | Lines a ring every few slabs as the pod drills | Spoil bricks, a little drill speed | Line lava beyond its view, or a dry rack |
| Coolant system | Quenches lava at the hull, and by tier ahead of the drill | $30 a canister at the pump, every run | Hold a shaft for good; outlast a flood bigger than its rack |
| Heat shield | Burns brick in place of hull while lava touches | Spoil bricks (the liner's) | Keep lava out |
| Radiator | Cuts lava (and gas) damage by a share | Money once | Keep lava out |
| Lava watch | Caps a chimney or a roof when hand lining, never the pod's own shaft | 4 bricks | Warn (it draws no line since #1663) |

Each keeps a job: lining is the free and lasting answer, the shield turns spare bricks into seconds, the radiator also answers gas, and coolant is the one that needs no brick loop and acts at once, for money.

**Tuning knobs.** `PodCoolantTuning`: `quenchesPerCanister` (8), `canisterPrice` ($30), `aheadEveryTicks` (10), `aheadCost` (1), and per tier `canisters`, `primeTicks` and `slabsAhead`. `UpgradeTuning` `COOLANT` (prices). The sound `pod.coolant_quench` (our recipe; the private pack maps it to the original's refuel sound, not the lava's). Skins: the part's and the unit's item icons, the lang keys, the two HUD lines.

**Pins.** `PodCoolantTest`: a tier 1 pod in lava loses its prime's hull and no more, the lava in its cell boils to air and the lava beside it sets to the layer's rock, 2 quenches for 2 cells; on the liner's staged shaft (lava poured into an open column beside the bore at 5, 9 and 12 slabs down, 12 slabs drilled), a tier 2 rack spends 3 quenches and loses no hull, and with a liner 2 beside it 0 quenches; a dry rack lets the lava burn; tier 2 primes faster; a part traded down keeps its rack's worth; a tier 2 pod drilling down quenches the lava beside the slab it bores before the slab opens and never burns, where a tier 1 meets the same lava at the hull; the cells ahead are each slab and its ring; the pump loads a full rack of $30 canisters without touching the fuel, refuses a full rack, tops up half a canister for half its price, and refuses a pod with no coolant system and an empty account; an unreadable rack never throws and quenches nothing. `EconomyAffordabilityTest` bands the prices.

## Stronger hull nanobots (#1671, A)

**Problem.** Hull Nanobots (now MK 1, renamed from "Hull Repair Nanobots" so the three read as one family) add 30 hull for $345, from the seat. That was the original's number for a 100 point hull. A Mole in layer 2 runs a tier 2 hull of 300, and the hull parts climb to 500, 800 and beyond, so +30 barely dents a big hull: the operator, deep in layer 2 with low hull, asked for "ones that are stronger" (2026-11-27). The user decided (2026-11-28): stronger nanobot tiers only, for example +30, +80, then +50% of max hull, each priced for the layer it serves, and no slow-repair part, because losing hull stays the real risk of a dive.

**The decision recorded.** No regen part, beside the consumable or in its place. The hull ladder stays: the repair station at the colony ($1 a hull point, the cheap way, between dives), the breach brace (ore into hull at the crust, never dearer a point than MK 1), and the nanobots as the dear mid-dive answer, now in three tiers.

| Item | Adds | Price | Runs | A hull point, on the hull it serves | Who it is for |
|---|---|---|---|---|---|
| Hull Nanobots MK 1 | 30 | $345 | 0.76 Mole layer 2 runs | $11.50 | layer 2 on a stock or tier 1 hull |
| Hull Nanobots MK 2 | 80 | $690 | 1.53 Mole layer 2 runs | $8.63 | deep layer 2 and layer 3, a tier 2 or 3 hull |
| Hull Nanobots MK 3 | half the max hull | $1,250 | 2.76 Mole layer 2 runs, 0.72 Prospector runs | $5.00 on a tier 3 hull (250), $3.13 on a tier 4 (400) | the Prospector era's big hulls |

The runs are `EarlyRunModel`'s: a Mole with tier 2 parts nets $452 a layer 2 run, a Prospector with tier 3 parts $1,725. They are prices in runs, not dollars, so new ore in layers 2 and 3 that raises the income keeps them in proportion when the bands are re-read.

**Why these numbers (A).**
- MK 2 at 80 is 27% of a tier 2 hull's 300, about the share MK 1's 30 is of a stock 100: it does for a layer 2 hull what MK 1 did for the first one.
- MK 3 is a share of the max hull, not a number, so it grows with the hull part and never needs another tier for the next hull. Half a hull, not a full repair: a full repair from the seat would make the colony's station a convenience and the dive's hull loss a bill, not a risk.
- Each tier costs less a hull point on the hull it serves, so buying up is the better deal for a pilot who has the hull for it. On a stock hull MK 3 adds 50 for $1,250, a poor buy, and the spec sheet says "Worth it on a big hull".
- All three refuse a full hull and keep the item, cap at the max, and do nothing for a wreck, as MK 1 did.

**Trade-offs.** Every tier is money spent on the dive, not on the pod: $690 is one and a half Mole runs, and the station does the same 80 for $80 at home. The dearer tiers carry weight in the pack like any item. The brace's cap stays MK 1's price a point, so the brace is still a discount on the cheapest nanobots and never a dearer way to the same hull.

**Tuning knobs.** `RepairTuning.nanobotHp` (30), `nanobotMk2Hp` (80), `nanobotMk3Share` (0.5); the prices in `Consumable`. `EconomyAffordabilityTest` bands each against the runs above and checks the price a hull point falls with the tier. Skins: two item sprites (`tools/textures/recipes/items.json`), the lang names and spec lines.

**Pins.** `RepairStationTest.theStrongerNanobotsRepairEightyAndHalfTheMaxHull`: on a Mole with a tier 2 hull (300), MK 2 adds 80 and MK 3 half the max (150); MK 3 caps at the max; both are kept on a full hull. `EconomyAffordabilityTest` (the bands and the falling price a point), `SpecSheetsTest` (the sheets read 80 HP and 50% of max hull), `RepairStationTest` (the shop prices).

## The tow line (#425, A)

**Problem.** A towed pod trailed its tower with 0.6 blocks between the hulls, and the cable was a straight, stiff stick. The user found it claustrophobic and asked for a line "somewhere between a helicopter carrying something else, and tow rope".

**The line.** `TowTuning.lineLength` is 5 blocks of free line between the faces of the two hulls, so the middles of two Moles are 6.9 apart and of two Prospectors 7.9 (`trailDistance`). A tow rope is 1 to 3 blocks of slack; a helicopter's sling load hangs 10 to 30 below. 5 reads as a tow line that has room to move: the towed pod is a whole pod's length and more away, and a pod that hangs in the air shows a visible line under its tower. The reach (8) still covers the longest line with `reachSpare` (0.5) to spare: `reachFor` is 8.4 with two Prospectors, so a longer line would raise the reach with it. The length was chosen from the stills of the evidence scenarios (a flight, a drive and a shaft): at 5 the line reads as a line, with the sag and the swing visible, and both hulls and the line fit one frame with the pods' detail legible. Only 5 was recorded. A value from 4 to 8 is what the issue asked for, so it is a knob.

**In the air** the towed pod is a weight on the line. It falls under `gravity` (0.08 a tick) and keeps `drag` (0.97) of its speed each tick, and the line stops it at its length. It hangs below its tower, lags a little behind it while the tower flies (`TowingTest.aTowedPodHangsBelowAndBehindItsTowerInTheAir` pins at least 0.3 blocks on average), swings forward when the tower stops and the other way when it turns. The drag only removes energy, and the line takes up speed pointing away from the tower without giving any, so a swing cannot grow: `TowingTest.aSwingingTowedPodSettlesAndNeverSwingsWider` pins it.

**On the ground** it rests on the floor (`groundFriction` 0.6), slack while the tower is nearer than the line, and is pulled along with the line taut once the tower drives it out, so it trails exactly `trailDistance` behind. It stops at floors and walls as any pod does; it has no block collision while towed only so the line can never wedge it, and it is never counted as on the ground (the drill stops, as before).

**The cable** (#508) is a chain of links the client draws from the attachment ([ADR 0049](../adr/0049-the-tow-line-is-a-chain-the-client-draws-from-the-attachment.md)): straight when taut, and a hanging curve (depth `sqrt(3 x chord x spare / 8)`, the depth of a rope of that length hung over that chord) when the pod is nearer, so a slack line sags and a taut one does not. It runs from hitch to hitch, a half width from each pod's middle toward the other, the same measure the server's line uses, so a taut pod shows a taut line at any `lineLength`. The server sends nothing for it; a client with both pods loaded builds at most 96 links a frame into reused buffers.

**In a shaft.** The line never drags the towed pod into rock, by one rule: the towed pod is only where open space is. Its own fall and swing stop at walls like a pod's. Where the pod's box or the straight line from the tower to it is not in open space (the line would cut a corner), the line lies along the path the tower took, and the pod is drawn along that path (`PodTowing.placeFor`), toward the point `lineLength` plus the hulls back along it (`PodTowing.Line.pathPoints`). Up a straight shaft the line is straight and the pod hangs below the tower; round a bend it follows the tower round it; out of the shaft's top it hangs below the tower in the shaft. While the path is shorter than the line, the rest of the line is slack and the pod lies free on it. A tower that flies back takes its path in again. A pod too wide or too tall for the tower's way stays where it fits and cannot follow into it.

**A tow never jumps (#2781, A).** Every step is one the pod could make: into open space, and either less than a block or swept there. It is a block a tick at most, half a block more than its tower flew when it catches up along the path (0.85 at a rotor's climb), and more only when the tower itself falls faster; a step over a block is swept, so it goes through no floor. What a wall takes of the pull goes into the ways that are open, up or down first, which takes a pod from a tunnel into a shaft. One whose hull is caught on an edge (a rock on a cave floor, a pillar) goes round it: up, to a side or down by 2.5 blocks at most, to where the way on is open and the path is in sight (`roundTheEdge`). A wall laid into a hull holds it on the side its middle is on.

- **Hooking moves nothing.** The line starts as long as the pods are apart (`Line.length`), up to the reach, and is drawn in as the tower comes nearer, and by a quarter of what it flies. The same holds for the first tick after a load or a login.
- **A teleporter** that takes a tower more than 4 blocks in one tick brings its tow along whole, to the trail distance in the tower's sight. With no open place there the cable parts, the tow stays where it was, and those aboard both pods read where that is, in chat too. A pad takes no tower with a tow.
- **What it costs a crew.** A way narrower or lower than the wreck does not take it any more, wherever the tower goes: the wreck waits before it and the pilot is told. A Badger's drift is a row too low for a Hauler: sink one slab before the wreck and drive the drift again, 42 seconds for 20 blocks in layer 4 with a tier 3 drill. With the wreck hooked and waiting at the mouth it does the same from inside: sink a slab, drive back to the wreck, then on.
- **The one exception ([ADR 0328](../adr/0328-a-tow-passes-no-block-but-the-stone-lava-and-water-leave.md)):** stone, cobblestone and obsidian, which lava and water leave in a fresh shaft, let a tow through to the next open place on or beside the path, until #2799 lets a climbing pod push through them.

**Beside the wall (#2774, A).** A tower in a bore of the towed pod's own width rarely flies down the middle of it, and a wider pod fits at none of the places the tower's middle was. So where the point of the path is not open, the pod goes to the open place beside it (`PodTowing.beside`): the room is measured from the tower's own hull at that point outwards, so the pod's hull always covers the place the tower was in, and it ends in no other bore. One with no such place is drawn along the wall as far as it goes, which takes it round a corner it was hooked across. Every tower brings every wreck through a bore just wide enough for the two, up a shaft, along a tunnel, and round the bend and over the lip, from the middle to the walls, and none moves more than a block in a tick (`TowTightBoreTest`, over every size of pod registered). `TowingTest` and `TowNeverJumpsTest` hold the rest.

**A tow that is stuck says so.** When a tow is out of its line and comes no nearer, whether it lies still or is dragged along a wall while its tower flies off, the tower's crew reads why, with a chime the first time. It is decided once for each case, and anew when a block it named is gone, or the lava at it, and the tow is still held, from the blocks that the hull would meet on the next stretch of the path (`PodTowing.causeOf`):

| What stands there | The line |
|---|---|
| Up to 8 blocks: the way was wide enough and closed | "Tow stuck on Packed Shale. Get out and break it" ("rubble" for several kinds) |
| The same, with lava at one of them | "Tow stuck on Packed Shale: plug lava, then break it" |
| More, all in the hull's top row | "Tow stuck: roof too low. Dig 1 block down, back under the tow" |
| More | "Tow stuck: needs a way 4 blocks wide, 4 tall. Go back for one", with the bore of the pod they tow |

A crew clears it from the tug: set down, step out, break the blocks with a pick or a stick of dynamite, board, fly on. The cable holds. It comes after `stuckTicks` (10), so that a snag in passing says nothing, or at once when the cable is about to run out, for a tug at full climb is out of reach in 6; and again every `stuckRepeatTicks` (100) while the cable still reaches. After a second of following, the next time is a new case. Past its reach the objective line takes over with where the tow is.

**Chunks.** A towed pod moves only on its own tick, and a 7-block line leaves it in the next chunk when its tower is at a chunk's edge. Each 5 ticks the tower asks the chunk of the pod it tows, when that is not its own, to tick entities, with the ender pearl's ticket (`TicketType.ENDER_PEARL`, radius 2). It expires on its own 40 ticks after the tower stops asking (a tow cut, or a tower gone), so nothing is released. `TowingTest.aTowedPodInANeighbouringChunkKeepsTicking` pins it. A pod whose chunk is not loaded at all stays as it was until it is.

**Across a breach** the pod arrives `trailDistance` from the tower, beside it as before or hanging straight below it, or at the nearest shorter distance where the box fits in the layer it arrives in, and in the tower's place if none does, always in the tower's sight (`PodTowing.trailSpot`). Where it fits at none of these the cable parts and it stays behind.

**Tests.** `TowingTest` pins the distance on the ground, the hang below and behind in the air, the swing dying away, a tow up a 2-wide shaft and out of its top and one round a bend with the hull never in a wall, a pod with no path behind its tower after a reload following, a tower dropping 20 blocks fast costing the towed pod no hull, the chunk of the pod ticking, and the reach covering the longest line.

**Knobs.** `TowTuning`: `lineLength` (5), `reachSpare` (0.5), `gravity` (0.08), `drag` (0.97), `groundFriction` (0.6), `stuckTicks` (10), `stuckRepeatTicks` (100). The chain's own look is `theme/tow.json` (`linkLength` 0.28, `linkWidth` 0.2, `linkOverlap` 1.35, `tint`, `minBlockLight` 7, and `pickOutline` and `pickOutlineWidth`, the line box round the pod a person has picked).

**Hooked on foot (#1605, A).** The cable used to be fitted from the seat, and in the friends playtest it never hooked: a seated player's crosshair meets their own hull, so the click only ever picked the pod they sat in ("a pod cannot tow itself"). The user's call: the player gets out and connects the two pods on foot ([ADR 0119](../adr/0119-the-tow-cable-is-hooked-on-foot-by-right-clicking-one-pod-then-the-other.md)). With the cable in hand, a right-click picks the **tower** (a chain is drawn from it to the person, and the action bar says what to click next) and a second right-click on another pod hooks it as the towed pod, a wreck too; a wreck cannot be picked first. A click on empty ground, the cable leaving the hands, boarding a pod or 30 seconds (`TowTuning.pickTicks`) ends the pick, and a refused second click says why and keeps it. Right-clicking a towed pod frees it, as before. The cable does nothing from a seat, and says so. Pins: `TowCableOnFootTest`, `TowCableOnFootClientTest` (real right-clicks on the crosshair, a crewmate seated in the tow).


**Taught at the moment it matters (#1600, A).** Nothing pointed at the cable when a pod was stuck, and with one crafted Mole a player (#1595, #1634) a crewmate's tow is the way back. Three cues, no new mechanic. `PodRescueHint` watches each pod: stranded in a layer, or left there by its pilot low on fuel (`PodFuel.isLow`), the owner charter's online members get one line with the pod's name, the layer and the place (`deepcharter.pod.rescue.*`); a deep wreck's report adds `deepcharter.wreck.tow_hint`. It speaks once per stay in a layer and resets on the surface or on a cable (a pod refuelled and stranded again in one stay is not told twice), says nothing on the surface (a walk), nothing for a healthy pod whose pilot steps out, and nothing for an unowned pod. The handbook's Fuel Is Life chapter has a page on the recipe and the procedure (hold the cable, 30 s, the reach), and a controls page covers hooking it. The cable and lead recipes are known from the start, with the rest of the rescue gear (#2261); a quest card names only what its step asks for (SPEC). The charter line rescues no one (ADR 0104): it only says what the game already allows.

**Open questions.**
- The towed pod does not turn to face its tower. A wreck hanging from a Mole could pitch and yaw with the line.
- A pilot in the towed pod cannot steer it. A tow that a rider can brake (a drag on the line) would be a counter to a tower that outpaces its tow.

## Front camera (#448, A)

**Problem.** From the seat of a Mole the pilot looks out through the pod's own cab: two pillars, the roof bar and the cutter stand in the view ([cockpit concepts, round 2](cockpit-concepts-2.md)). The user wants that to be the way every pod looks, and a part, a front camera, that turns the window into a video feed so the view is clear. A part that only switches a model off is a toggle. The camera has to cost something, and the feed has to be something the hazards work on.

**The ladder.**
1. **By hand, the cab.** Every pod looks out through its cab. The pillars, the cutter and the body hide the view: taking the pod out of a still of the Mole's seat changes 51% of its pixels (76% of the middle of the view). They also tell the pilot what pod they are in.
2. **The camera, tier 1.** The pod's own body is not drawn from the seat, so the view is clear to the edges. The picture is a feed: it can be covered, cooked and cut. When the feed is down the cab is back, so a pilot never goes blind.
3. **Mastery, not built.** A hardened lens (tier 2) that the lava takes longer to cook and that clears static faster, and a later chassis whose canopy has no pillars to hide. The cab keeps its niche on the cheap pod.

**What the part is.** A new component track `camera`, one tier (1, "fitted"), no stock part. The numbers are `CockpitLook.CameraLook` (the theme, `theme/cockpit.json`) for what the feed does and `UpgradeTuning` (when it is built) for the price.
- **Cost, $350.** About three early runs of a stock Mole in layer 1 with tier 1 parts (about $115 each, [`UpgradeTuning`](../../src/main/java/io/github/pkeppeler/deepcharter/upgrade/UpgradeTuning.java)), or one layer 2 run with tier 2 parts (about $348 net, `EarlyRunModel`, [Pod sizes for the cabs](#pod-sizes-for-the-cabs-400)). It is a little under the seep sounder's tier 1 ($400): a view is worth less than a way to survive. It sits between the tier 1 parts ($200) and the tier 2 parts ($500), and below the sounder because it does not buy safety.
- **Until it is bought,** any resource pack can turn the camera on for free (`cameraInstalled`), and the same pack sets the lens, static and flicker numbers, because they are theme keys. That is fine for a concept round and not for the build: the build reads the part from the pod's components and keeps the hazard numbers in a tuning record, not in the theme.
- **Tier 1 of 1,** and it fits a Mole (cap 1). A Prospector's cab is a deck with no pillars in the eyes' line, so its pilot gains less: the track is allowed on both, and the Prospector keeps it for the colony's windows.
- **It draws power.** While the feed is live it burns a quarter of the engine's idle fuel again (a knob, `cameraIdleDrawShare` 0.25, not built in this round). A pod with no power, stranded or out of fuel, has no feed.

**What the feed does under each hazard (built in round 2, behind a test pack).**
- **A hit leaves static.** A hull hit of any size (a gas blast, a hard landing, the breach crust) puts static on the picture in proportion to the share of the hull it took (4 times the share, so a hit of a quarter of the hull is full static) and the static fades at 0.03 a tick, about 1.5 seconds from full. The pilot can see a blast land, and for a moment cannot see what is next: after a gas blast in a pocket-ridden bore, that moment is the cost. It does not tell a pilot where a pocket is (the sounder does that). The feed stays live under it.
- **Lava cooks the lens.** While the hull burns the picture shimmers in heat haze, more bands the hotter the gauge reads. The lens heats at 0.01 a tick while the hull burns, so the feed fails after 100 ticks (5 seconds) of lava, when it is full. Lava takes 10 hull a second from a stock Mole, so by the arithmetic about half the hull is gone then; the stills read 81/100 at the haze (about 45 ticks in) and 37/100 once the lens had failed (shot 25 ticks later): the cab is back in the view, the badge reads NO FEED, and the pilot flies by the pillars. The feed comes back when the lens has cooled to 0.6, at 0.02 a tick (a further 20 ticks after the fire is out). A radiator that cuts lava's damage does not slow the lens, so a hot-running pod chooses between a clear view and a longer stay in the lava.
- **A broken hull drops the feed.** At the low-hull mark (30 %) and below the feed drops out in bursts of 2 to 6 ticks, at a chance each tick that rises to 0.35 at no hull. At half the mark about one tick in 11 is out, at no hull about one in 3. The pilot sees the cab flicker in and out, and the hull gauge tells them why.
- **No power, no feed.** A stranded pod shows the cab.
- **The badge.** A small lamp and word at the top of the view: green CAM, amber CAM while static or heat is on the picture, red NO FEED.

**Why these.** They read as the hazards of a camera, not of a window: dread comes from what is almost seen, and a dropping feed shows the pilot their own pod is hurt. Each costs a moment of sight, never a death, and each has the cab as its fall-back, so the camera is a trade (a clear view against a part that fails in the places a pod is hurt) and not a free upgrade.

**Trade-offs.** $350, a share of the idle fuel (when built), and a view that fails when the pod is hurt; against the clear view all the time otherwise. A pod that lives in lava loses the feed and should keep the cab's habits.

**Knobs.** `theme/cockpit.json`: `cameraInstalled` (the stand-in for the part), `cameraStaticPerHull` (4), `cameraStaticFallPerTick` (0.03), `cameraLensHeatPerTick` (0.01), `cameraLensCoolPerTick` (0.02), `cameraLensDead` (1), `cameraLensRecover` (0.6), `cameraFlickerMaxChance` (0.35), `cameraFlickerMinTicks` (2), `cameraFlickerMaxTicks` (6), the haze, static and badge looks. Hull low mark: `hullLowFraction` (0.3).

**Decisions (A).** Recorded in the PR and in [cockpit-concepts-2.md](cockpit-concepts-2.md): the camera is one tier at $350; it hides the whole pod body, cutter included, from the seat while the feed is live; the cab is the fall-back; static comes from any hull hit and haze from the burn, not from the gas; the purchase flow waits for the build after the pick.

**Open questions.**
- Should the haze start before the burn, from lava within 3 blocks of the nose, so the camera is a lava tell? It would compete with the thermal scanner (tier 2, $500), so it is left out.
- Should the feed show the drill's cutter, a ghost of it, so the pilot sees the bore's aim without the pod?
- Tier 2, the hardened lens: slower to cook, faster to clear.
- What the camera costs in idle fuel, once there is a number to compare with `PodFuel`.

## The Retained at dark pods (#449, A)

**Problem.** The lore says "Things come to dark pods" ([LORE.md](../LORE.md#6-motifs)) and the game had a placeholder that walked the rails and faded. The user (pkeppeler, 2026-10-11) wants the Retained as a normal mob: scary, to be avoided, never a boss, never an attack. "Them grabbing and draining a pod, its gas, but not attacking is good." They are seen "in caverns and shafts", and "even creepier, if they had a small glowing lamp so you could see them from a distance in the dark". The decisions are in [ADR 0046](../adr/0046-the-retained-are-a-monster-that-never-attacks-and-the-lamp-carrier-has-its-own-files.md).

**Amended for #485 (A).** The user's call (pkeppeler, 2026-10-11, the M2 demo): the Retained must be killed. Otherwise they keep draining the pod's fuel. They do not fade away on approach or when lit. Everything below is the rule as it stands after #485; the first tuning of #449 (a figure took its fill, then let go; moving or lights freed the pod; light and people on foot faded it) is gone, and so are the numbers that went with it.

**The rule.**
- **Where.** The game's spawner places them in the open dark of layers 1 and 2 (every biome of the two lists them: weight 1, one at a time). Never on the surface, and never where it is lit: the spawn needs block light under 3, a solid floor and 3 blocks of air. The colony, the hangar and the founding Mole's bay stand in the surface level, so they are out whatever their light. The roll is cheap and comes first: 5 tries in 100 pass in layer 2, and 1 in 100 in layer 1, where the pilot is newer (#506: it was 2 in 100 and 1 in 200). At most 5 of the game's figures in a level, and a delay (400 ticks) after one is killed. The rail line of layer 2 keeps its own spawner (a figure on a rail site when a player is within 96 blocks) with its own cap and delay: the caverns' figures never hold back the figure of Prospector's Run, which is fixed lore. Every figure the spawner makes carries a tiny, dim lamp in its helmet (#506), so it shows from far off in the dark. On Peaceful the game's own spawner makes no monsters, so a Peaceful world has only the rail's figure ([ADR 0046](../adr/0046-the-retained-are-a-monster-that-never-attacks-and-the-lamp-carrier-has-its-own-files.md)).
- **Draw, and the warning.** A pod draws a Retained that is within 20 blocks when it has a pilot, power and fuel above 5 per cent, and no lights part that counts. A parked pod is left alone, and so are wrecks and lit pods. The figure walks to the pod (about 3 blocks a second; a Mole drives at 4). When it first sets off, the pilot reads "Something walks toward the pod. Light the pod, or drill rock." and hears a low rumble (`creature.approach`, a placeholder sound). That is seconds of warning, and a pod that drives away is not caught on the way.
- **One grip.** A pod has at most one figure on it: a second figure that picked the same pod drops its target as it arrives.
- **Grab.** A figure whose box is within 2.5 blocks of the hull takes hold: it closes on its place on the side of the hull that it came from, faces the pod and clings in a pose of its own, and the pilot reads "Something holds the hull. Drill rock, or get out and hit it." It never hurts the pilot, the hull or itself: nothing in it attacks.
- **Drain.** It takes 0.15 litres a second (1.5 points of a stock tank), and never under 5 per cent of the tank, so it cannot strand a pod by itself. There is no fill: it takes until the floor, and then it holds on. **The grip ends only when the figure dies, or the pod is gone** (destroyed or removed). Driving, the rotor and a light do not end it. A pilot who leaves the seat does not end it either: the pod stays held, and a person on foot can kill the figure there. A grip does not outlast its chunk: a figure is not saved, so a pod left far from every player is let go when the figure goes.
- **Health.** A Retained has 12 health. Nothing in the world hurts it, a fall, fire and an explosion included; only the void and `/kill`, which bypass invulnerability, kill it. Two things hurt it: **the pod's cutter** and **a person's hand**.
- **The cutter (from the seat).** While the pod drills, in any direction (a bore straight down is the main one), the cutter bites the figure on the hull for 2 health, the first bite as the drill starts and one more each 10 ticks. It needs no aim: the figure is on the pod. Six bites kill it, 2.5 seconds after the drill starts. A pod that stops drilling stops biting (the next drill bites at once). The pilot reads "The cutter bites it." at the first bite, hears it hurt and sees ash shaken off it at each bite.
- **A hand (on foot, or aimed from the seat).** A blow from a player (a sword, an axe, a fist, an arrow from a player) hurts it for the damage the weapon does; a sword of iron kills it in two blows. A seated pilot can swing at one beside the hull the same way, but only the cutter needs no aim.
- **Death.** It lets go, the pilot reads "It is gone. The hull is clear.", it makes a last sound, and it dissolves where it stands in smoke and ash over 20 ticks. No blood, no body. The level then waits 400 ticks before it makes the next one of that kind.
- **Light.** A lights part makes the pod lit, and a lit pod is not drawn (a figure in the pod's light walks on, whole). A light **no longer frees a pod that a figure already holds**, and it does not fade a figure. A light that reaches the spot where a figure would appear keeps it from appearing there (block light 3 or more).
- **People on foot.** A person near a figure does not make it fade. It does not flee and it does not attack. A person on foot in the dark draws a figure too, since #916 ([below](#the-retained-on-foot-916-a)).

**Counterplay, on the ladder.**
1. **By hand: drill it off.** Sprint down or drive into a wall (W) for 2.5 seconds. The warning gives the time to start, and the drain runs while the pilot reads. This is the main verb of the game, so a pilot who is digging anyway kills it without changing what they do. A pod that cannot drill (the surface, Densestone) cannot use the cutter: the pilot gets out and swings, or lights the pod before the next one comes.
2. **A part: lights.** A lights part (tier 1, $125) makes the pod lit and draws none. It is prevention only now: it does nothing to a figure that already holds the pod. A pilot with lights is safe from this mechanic, whatever the tier.
3. **Mastery: a bigger tank.** The drain is litres a second, so a bigger tank shrugs the time it takes to kill: the same 0.45 litres is 4.5 per cent of a stock tank and 1.8 per cent of a tier 2 tank. The old tool keeps its niche: a spare stock pod without lights is a pod the pilot must watch.

**First-hour fairness.** Every stock pod counts as dark, because no pod starts with a lights part, and the stock lamp must not count as light or "dark" would mean nothing. #449 set the bar: a first-hour pilot who reacts to the approach should lose about 5 per cent or less of a layer 1 run per grab, and a pilot who did not see it come under 10 per cent. Its pick measured 3.6 per cent reacted, 6.0 unreacted, and 25.9 for a grip nobody answers. #485 changes the answer from "move for a second" to "drill for 2.5 seconds", and removes the fill, so the answer takes longer and the unanswered grip takes the whole tank down to its floor. Measured on a stock Mole in layer 1 (a run burns 9.66 litres of its 10; the drill's own burn is not counted, because the pilot drills anyway):

| Case | Litres taken | Share of a run | Verdict |
|---|---|---|---|
| #449 pick, reacted (cue seen, 0.5 s, moving for 1 s) | 0.35 | 3.6% | Replaced |
| #449 pick, no cue (2 s) | 0.58 | 6.0% | Replaced |
| #449 pick, nobody answers (fill 2.5 L) | 2.5 | 25.9% | Replaced |
| **#485, reacted: 0.5 s, then the cutter takes 2.5 s** | 0.45 | 4.7% | Under 5% |
| **#485, no cue: 2 s, then 2.5 s** | 0.68 | 7.0% | Under 10% |
| **#485, nobody answers: down to the 5% floor** | 9.5 | 98.4% (0 slabs, $0 net) | The run is lost |
| A bite of 3 health (4 bites, 1.5 s): reacted | 0.30 | 3.1% | Rejected: a figure that dies this fast is not worth a part |
| A bite of 1 health (12 bites, 5.5 s): reacted | 0.90 | 9.3% | Rejected: over the bar |

The lights part ($125) pays back after 1.08 unanswered grabs, because an unanswered grab costs the whole run ($115). That is a stronger reason to buy lights than the #449 pick gave (4.2 grabs). The cost of that is only for a pilot who does not answer: a pilot who drills pays 4.7 per cent of one run and the lights part pays back after 23 grabs of that kind.

**This makes the default harder than main** (the pick of #449, a grip that ends by itself, gave 25.9% for a pilot who never answered). Stock Mole, layer 1: the reacted grab goes from 3.6% to 4.7% of a run, the unreacted one from 6.0% to 7.0%, and the unanswered one from 25.9% to 98.4%. The early game is no harder for a pilot who reads the line and drills; it is much harder for one who ignores a grab. That is the user's decision, "they must be killed", made as the numbers.

**Frequency, depth and the helmet lamp (#506, A).** The user (pkeppeler, 2026-10-11): the Retained are "not rare", a real presence once the player is fairly deep; they face the pod while they drain it; the lamp is a tiny, dim light in the helmet. Measured against the #498 rules (a grip drains until it is killed; a reacted grab costs 0.45 litres, 4.7% of a layer 1 run; unanswered it drains to the 5% floor). The model is in `RetainedEconomyTest.theFiguresRiseWithDepthAndStayFairInLayerOne`: placements a minute are 30 times the roll chance (measured in #449), a run is 4 minutes (assumed, down and back), and half the figures placed find the pod (assumed: they appear 24 or more blocks off, sense 20 blocks, and the pod moves). The 30 is pinned from #449 and does not depend on the roll or the cap; the model holds it down by the delay after a kill (one placement per 400 ticks, 3 a minute) and by the cap (figures that are not met are not killed, so a run places at most the cap over the unmet share: 10 with a cap of 5, and only 6 with the old cap of 3, which is why the cap rose). Neither limit binds in the table below; the test fails if the cap does.

| Layer | Roll chance | Placed a minute | Grabs a run (4 min, half meet) | Cost of those grabs, each reacted |
|---|---|---|---|---|
| 1, before #506 | 0.5% | 0.15 | 0.3 | 1.4% of a run |
| **1, now** | **1%** | **0.3** | **0.6** | **2.8% of a run (bar: under 5%)** |
| 2, before #506 | 2% | 0.6 | 1.2 | 2.2% of a tier 2 tank |
| **2, now** | **5%** | **1.5** | **3.0** | **5.4% of a tier 2 tank of 25 litres (bar: 1 to 5 grabs)** |

Layer 2 is five times as common as layer 1 (it was four times), and both are twice or more as common as before, so a pilot who is deep meets about three figures a run and one who is shallow meets about one in two runs. A pilot who answers each grab by drilling pays 2.8% of a layer 1 run on average, which stays under the 5% bar of #449; a pilot who ignores one still loses the run (98.4%), so a lit pod is worth more than before. **This makes the default harder than main:** layer 1 grabs per run go from 0.3 to 0.6 and layer 2 from 1.2 to 3.0, and the expected cost of a layer 1 run goes from 1.4% to 2.8% for a pilot who reacts (early game: the stock Mole, unpacked; a pilot with lights is unaffected). The cap of figures in a level rises from 3 to 5 so that the deep layer can hold its presence. The gain is a placement rate that is a guess for how many reach a pod; the first demo shows if it is right.

The helmet lamp is a 2 by 2 pixel lens in the hard hat's bracket, dull amber, no texel brighter than 170 of 255, drawn at full bright. In the layer 2 fog, with no night vision, it shows as a small amber point on the helmet from 20 blocks (`retained-helmet-light`: `lamp-far`), and from 4.5 blocks as an orange lens on a black head (`lamp-near`). It lights nothing around it. It reads as dim and wrong, a counterfeit of the miner's lamp, not a beacon.

**Candidates not built.**

| Candidate | Cost | Why not |
|---|---|---|
| A fill that ends the grip (the #449 rule) | none | It is the rule the user withdrew: the Retained must be killed |
| A ram: the pod rams the figure against rock | a new input, a hit test, a cost | The cutter does the same thing with no new input, and the main verb already does it |
| A tool in the hand that hits harder than the hand | a new item, a recipe | The sword and the axe do. The creatures session (#13) gave on-foot combat the bolt driver instead ([CREATURES.md](../CREATURES.md#on-foot)) |
| A lamp toggle (lamp off to save fuel) | an input, a packet and a cost on `PodFuel` | The lamp costs no fuel today, so there is nothing to save; the lights part is the choice. A follow-up if the lamp is given a fuel cost |
| A flare (a consumable thrown to draw it away) | an item, a recipe, a repair-station price | A good rung 2.5 for a pilot with no lights. A follow-up |
| A dynamic light that moves with the helmet lamp | a light block that follows it and a ledger | The glowmask already shows from afar with vanilla lighting; a follow-up |
| Outrun it | none | It is already true on the way to the pod: 3 against 4 blocks a second (8 sprinting, [Pod sprint](#pod-sprint-1276-1594-a)) |

**Measured.** All from the data the game runs on; the run model is `EarlyRunModel` (see [Fuel per descent](#fuel-per-descent-289-a)) and the tests are `RetainedEconomyTest` and `RetainedTest`.
- **A stock Mole in layer 1** (whole run: 16 slabs, $115 net, 9.66 litres): a grip met after the cue and killed by the cutter takes 0.45 litres (4.7 per cent of the run); without the cue, 0.68 (7.0); nobody answers, 9.5 (98.4 per cent: 0 slabs). A lights part costs $125, which is 1.08 unanswered grabs.
- **A Mole with tier 2 parts in layer 2** (a 25 litre tank): the same reacted grab takes 0.45 litres, 1.8 per cent of the tank.
- **In the game.** A figure placed 10 blocks from a dark pod reaches it in 67 ticks. A grip left alone on a tank at 20 per cent drains it to the floor in 121 ticks and goes on holding for the 100 ticks the test watches. The rotor held for 120 ticks and the treads held for 120 ticks do not break it. A pod that drills down kills the figure 53 ticks after the grab, and the tank lost 11.9 points of 100 in that time (the drain, the drill's own burn and the idle burn together). Two blows of 6 from a player kill one; every other source of damage in the world does nothing.
- **How often.** #449 measured the game's spawner at 6 figures in 12,000 ticks (10 minutes) in layer 2 at 2 tries in 100, which is 30 figures per minute for each unit of roll chance. #506 re-measured the roll in 40,000 tries each: layer 1 passed 391 (0.98%) and layer 2 passed 2,053 (5.1%). At that rate the spawner places about 0.3 figures a minute in layer 1 and 1.5 in layer 2 (scaled from the 10 minute measurement, not re-run), up to the cap. Figures no longer leave of themselves, so the cap of 3 holds them until they are killed or despawn (a natural figure is removed by the game's usual despawn rules once every player is far from it).

**Verdict (A).** A lit, careful pilot is never grabbed. A first-hour pilot who reads the warning and drills loses under 5 per cent of a layer 1 run, and one who did not see it come about 7. A pilot who ignores a grab loses the run. The lights part pays for itself after one unanswered grab, so a pilot who is grabbed and ignores it has a reason to buy it, and one who never meets a figure has none.

**By band (#799, A).** In the campaign world the layers are Y bands of one level, and the game's spawner picks its Y at random in the column under each player, so it would try the layers under a player who stands on the surface. A figure now appears of itself only in the band of a player who is in it (not a spectator), never in the surface band or in unbuilt depth. Each band has its own cap (`maxPerBand`) and its own wait after a kill, so the figures of layer 1 never use up the room of layer 2, and the rail's figure of Prospector's Run counts apart as before. The rule reads block light only, so the bottom of an open shaft, where the server keeps sky light at 15, is as dark as any cave. In a layer dimension the band is the whole level and nothing changes.

**Knobs.** `CreatureTuning`: `maxHealth` (12), `walkSpeed` (0.22), `litBlockLight` (3), `maxPerBand` (5, for the rail's figures and the game's own each, in each band), `respawnDelayTicks` (400), `senseCheckTicks` (5), `spawnClearanceBlocks` (16). `CreatureTuning.Cling`: `senseBlocks` (20), `reachBlocks` (2.5), `latchSpeed` (0.4 blocks a tick), `drainLitres` (0.15 a second), `floorPercent` (5), `biteDamage` (2), `biteTicks` (10). `CreatureTuning.Natural`: `chancePerTry` (0.05), `layerOneChancePerTry` (0.01), `roomBlocks` (3). The biome files' `spawns_by_category.monster` weight (1) sets how often the spawner picks it among the biome's monsters. `DeepSound.CREATURE_APPROACH`, `CREATURE_HURT` and `CREATURE_DEATH` (placeholders) and the lines `creature.deepcharter.approach`, `grab`, `bitten` and `dead` are the feedback.

**Open questions.**
- Should the lamp cost fuel, and have a switch? Then "run dark to save fuel" is a real choice and the Retained are its price.
- Should a killed figure drop something (a lamp, a scrap of company cloth), so that killing them pays? Answered by the creatures session (#13): no loot, so the dead keep their dignity. A brass Continuity tag that becomes a Note is a proposal ([CREATURES.md](../CREATURES.md#3-principles)).
- The hurt and death sounds are breath with no voice in it (`creature.hurt`, `creature.death`, #2448).

## Tallies skim a sample (#917, A)

**The problem.** The Conduit is the landmark of the whole game and nothing about it is alive. CREATURES.md gives Moloch's family a second small thing besides the Retained: a counting drone that costs you ore, not fuel, and that the player can always see coming. Moloch's things take and never break ([ADR 0072](../adr/0072-creatures-break-exposed-unrated-blocks-even-while-nobody-is-near.md)).

**What it does.**

1. **Where.** In layers 1 and 2, within 48 blocks (square) of the Conduit's axis. The casing is solid rock, so a Tally appears in dark open air near a pod or a person that holds ore, 10 to 20 blocks off, and flies down the bore. It never breaks a block and never touches the casing.
2. **What draws it.** A pod with a pilot, power, no lights and ore in the bay; or a person on foot in the dark (block light under 3) who carries ore and holds no light in either hand (the `deepcharter:hand_lights` rule the Retained keep to). A pod or person with no ore draws nothing: there is nothing to sample.
3. **Sensed.** A click every couple of seconds, an amber eye the size of a pin, and a scanner that reads it as ore: a block of ore that moves. The pilot gets one line when one finds the pod.
4. **The skim.** A Tally that trails its mark for 30 seconds clamps to the cargo hatch (a person's pack on foot), holds it for 3 seconds (2 on foot), takes the **cheapest** ore held as a "quality sample" and flies off. One sample per Tally.
5. **Counters.** The cutter bites it on the hatch while the pod drills and breaks it in 1 second, so a pilot who reads the clamp line and drills into rock loses nothing. On foot one blow breaks it, however light. A lit pod draws none, and neither does a person with a light in hand. It drops nothing.

**The ladder.** By hand: the cutter and a blow teach it. Automated: a lights part keeps it off a pod. Mastery: none needed; it stays a tax. Outrunning it works too: a pod that leaves its sense for 5 seconds drops it.

**Trade-offs.** A Tally costs the one thing the lights part does not otherwise protect, the haul. The cheapest-ore rule keeps a skim a pinch: it can cost at most the zone's cheapest ore, and hauling one cheap ore among dear ones draws it to the cheap one.

**Knobs.** `TallyTuning`: the zone (48), the check interval (10 s), the chance per check (layer 1 3 per cent, layer 2 10 per cent), the trail (600 ticks), the holds (60 and 40 ticks), the Tally's health (6) and the cutter's bite (2 each 10 ticks).

### Pacing

Rows are **measured** (asserted by a test, `TallyTest`) or **modelled** (computed in `TallyEconomyTest` from assumed shares). `[tally]` and `[tally-economy]` lines log them.

| Row | Kind | Value |
|---|---|---|
| Trail, then clamp (a pod that stays put, real flight) | measured | 637 to 683 ticks (32 to 34 s): the 30 s trail and an approach; the test asserts 600 to 700 |
| Clamp to gone | measured | 100 ticks at the hatch (3 s hold, 2 s flight off); 80 ticks on foot |
| The cutter, drill to broken | measured | 21 ticks, about 1 s; the test asserts 20 to 25 (health 6, 2 a bite, a bite every 10 ticks, the first at once) |
| One blow of 1 on foot | measured | breaks it |
| A Tally walled off from the pod | measured | never clamps and takes nothing |
| Skims a run | modelled | layer 1 0.09, layer 2 0.29 |
| Expected loss at the zone's mean ore | modelled | layer 1 $4.8 of a stock Mole's $115 net (4.2 per cent); layer 2 $24.8 of a tier 2 run's $413 (6.0 per cent) |
| The worst skim | modelled | one ore of $30 in layer 1: 26 per cent of a layer 1 run's net |

The modelled rows rest on three guesses, none measured: a 4-minute run, half of it in the casing zone; 60 per cent of Tallies keep the pod in sense for the whole trail; and 40 per cent of clamps find the pilot not answering inside the hold. The answering pilot is the 40 per cent: one who reads the clamp line and drills loses nothing, so a Tally is a tax on the inattentive and on the climb home, where the pod does not drill.

**Rules worth stating.**

- A Tally latches only from beside its mark (within `trailGapBlocks + 1`). One that cannot get there, walled off in a pocket, keeps trailing and never clamps, and it never passes through rock.
- Once clamped it takes its sample even if the pilot leaves, a parked pod included; it lets go only when its pod or person is removed (a log-off) or it is broken. A light does not free it, and that holds on foot too: a torch taken up after the clamp keeps further Tallies off but does not free the person.
- Layers 1 and 2 only. The Conduit beyond the Ramp is act 3.
- Not in Peaceful: a Tally neither comes nor skims there.
- A pod flown by a creative player draws none.

**Does this make the default harder?** Yes, a little: 4 to 6 per cent of a run on average, where before nothing here touched the haul. A first run that loses a $30 ore is a quarter of its net.

**Open.** Their act 3 job, calling the Recovery units, is [#930](https://github.com/pkeppeler/deepcharter/issues/930). The Tally has no call yet; it only needs a hook where a Tally sees an unauthorised pod.

## The Retained on foot (#916, A)

**Problem.** Every mob costs you in the pod and on foot ([CREATURES.md](../CREATURES.md#the-retained)). The Retained cost a dark pod its fuel, but a person who climbs out cost them nothing: the dark was only a problem inside the hull. The creatures session decided they come to a person in the dark the same way. They still never deal damage ([ADR 0046](../adr/0046-the-retained-are-a-monster-that-never-attacks-and-the-lamp-carrier-has-its-own-files.md), amended for #916).

**The rule.**
- **Who draws one.** A person on foot (not in a seat), alive, in survival or adventure, who stands where the block light is under 3 and holds no light in either hand. A light in hand is an item of the `deepcharter:hand_lights` tag: torches, lanterns, campfires, glowstone, sea lanterns, shroomlight, jack o'lanterns, end rods, froglights and the colony's lamps. A pack, and later the suit lamp and flares, add to the tag; the suit lamp replaces the hand check when it exists. On Peaceful nobody draws one. A creative or spectator player is never drawn.
- **Coming.** A figure within 16 blocks of such a person walks to them, as it walks to a dark pod. When it sets off, the person reads "Something walks toward you. A light in hand keeps it off." and hears the same low rumble. The first time, a person is also told the whole rule in chat. A person who lights up before it arrives is dropped: the figure walks on.
- **One grip.** A figure holds one thing, a pod or a person, and a person has at most one figure on them.
- **Cling.** A figure whose box is within 1.5 blocks of the person takes hold: it stands at their side, faces them, and follows them as they move. The person reads "Something holds you: slowed, hunger draining. Strike it off."
- **Weight.** The grip weighs on the person as 20 units of ore: the same modifier, cap and Overburdened status that carried ore gives ([OreEncumbrance](../../src/main/java/io/github/pkeppeler/deepcharter/ore/OreEncumbrance.java)), so they walk at 60 per cent of their speed, 4.3 blocks a second down to 2.6, and the status shows level 4. It adds to any ore they carry, up to the cap of 80 per cent.
- **Drain.** The grip takes a point of hunger every 6 seconds, as the game's own exhaustion (so the saturation goes first), and takes nothing once the food bar is at 6, a bar of 3 drumsticks. It never starves anyone. At 6 a person cannot sprint, as in the vanilla game; they can still walk and eat. Natural regeneration stops below 18, so a held person stops healing after the first points.
- **Ending.** Only the figure's death ends the grip. A light in hand, a lit cell and boarding a pod do not. A held person who climbs into a pod keeps draining in the seat while the figure trails (no physics, 8 blocks a second); only its death frees them. The figure has 12 health and takes any blow from a player, so the held person's own blow ends it as a crewmate's does. A person who dies, leaves, changes level or turns creative is let go of, and so is one on Peaceful: a figure neither draws nor holds a person there, and a grip ends when the difficulty turns Peaceful. A teleport within one level (a matter transmitter home, for one) keeps the grip, as only the figure's death frees: the figure trails at its latch speed with no physics, never jumping to the person, and the weight stays on them. The drain runs in the figure's own tick, and a figure ticks only where a player is near, so a short teleport should keep it trailing and draining until it catches up, while a long one (home from the bottom) leaves it behind in a chunk that does not tick: the drain stops, the weight stays, and the figure stands there until its chunk unloads (see below). A teleporter is a bought way out of a grip: it carries the person out of the figure's reach, and the figure cannot follow. A teleport to another level frees at once. A relog, or the figure's chunk unloading, frees the person, the same weakness as the pod grip; the weight is read from the live figure every tick, so a rejoin carries none. Nothing here is saved, as a figure is not.
- **Seated.** A person in a pod's seat is the pod's business: the dark pod draws the figure, not them.

**Counterplay, on the ladder.**
1. **By hand: a light in hand, or a blow.** A torch keeps one off for free. A person it has reached strikes it: two blows of an iron sword, twelve of a fist. Both are in every first hour.
2. **A part: lights, and a crewmate.** A pod with lights is not drawn, and a crewmate's blow ends a grip the held person cannot swing at. The suit lamp (not built) replaces the torch.
3. **Mastery.** A person who keeps their hands lit never meets one; the grip is a cost for the careless, not a toll on every dig.

**Measured** (`RetainedOnFootTest`, server, player units):

| What | Measured |
|---|---|
| A person stands in the dark, a figure 10 blocks away: until it holds them | 82 ticks, 4.1 s (the figure walks about 2 blocks a second; a person walks 4.3, so one who hears it and walks off is not caught) |
| Warning: from sensing at 16 blocks to a grip | about 7 s |
| Walking speed, held | 0.06 against 0.10, 2.6 blocks a second against 4.3 |
| Hunger drained, a full bar of 20 to the floor of 6 | 1,682 ticks, 84 s: 6.0 s a point |
| A bare-handed person kills it | 12 blows, 133 ticks, 6.7 s from the grab: about 1 point of hunger |
| A person with an iron sword kills it | 2 blows, 13 ticks from the first blow |
| A grip nobody answers | 84 s to the floor, then it holds on at 6 and takes nothing more |

The first tuning went in as measured. A grip is a real cost: a slow crawl and a food bar that empties in a minute and a half. It is not a death sentence: the bar stops at 3 drumsticks and never at zero, a fist is enough to end it, and a torch avoids it. A grip left to the floor costs 14 points, about three Company rations at 5 points each ([#838](#company-rations-838-a)): the three starting tins.

**This makes the default harder than main** (early game, no light, no pod): a person who steps out of a dark pod now has a risk where they had none, and nothing is lost for one who keeps a torch in hand or a lit pod. The unpacked early game, stock pod, no lights part: a person is as likely to meet one as a pod is, since the same figures draw both ([how often](#the-retained-at-dark-pods-449-a); no new spawns), and a figure that has a pod and a person to choose takes the pod. The rate a person is met on foot is not measured: it depends on how long they stand in the dark away from the pod.

**Knobs.** `CreatureTuning.Foot`: `senseBlocks` (16), `reachBlocks` (1.5), `loadMass` (20, the slowdown is this times `OreTuning.slowdownPerMass`), `secondsPerPoint` (6), `hungerFloor` (6). The lines `creature.deepcharter.foot_approach`, `foot_grab`, `foot_dead` and `foot_first`. The `EXTRA_MASS` event of `OreEncumbrance` is the hook.

**Candidates not built.**

| Candidate | Why not |
|---|---|
| Freeing the grip by swapping to a light | The rule decided in #485 and the creatures session: light prevents, only a blow frees |
| A grip that also dims the screen | Needs a client change and a test; the status and the figure at your side already read |
| The figure choosing a person over a pod | It takes whichever is nearer; with both in range it takes the pod, which the pilot can cut free |
| A grip that follows through a breach | A figure is not saved and does not cross a level change; a person who crosses is let go of |

**Open questions.** Should a suit lamp that is off count as dark, and drain battery? When it exists it replaces the hand check, as the issue says. Should a Continuity tag drop (CREATURES principle 7)?

## Early ore access: salvage (#245, A)

**Problem.** SPEC section 3 no longer promises vanilla ores near the surface (the surface is regolith rock with no ore, [ADR 0036](../adr/0036-the-surface-is-generated-from-data-by-a-replaced-overworld-dimension.md)), and the ten terminal parts are crafted from iron, copper and redstone. A new player has no trees either. The bootstrap has to give wood, metal and stone with nothing in the ground.

**The ladder.**
1. **By hand: salvage.** A crate breaks into planks, sticks, cloth, scrap iron, scrap copper and a dust of redstone. A furnace melts scrap one for one. A stalk, felled in a crater, is the wood and the fuel: it presses to four planks, burns, and chars to charcoal for a torch. The player learns that iron is something the Company left lying about, and that heat costs wood.
2. **The pod: the layers' ore.** The first real ore is Ironium in layer 1, sold at the ore processor. The terminals' parts are crafted once per world, so the pod never has to bring scrap-grade metal home.
3. **Mastery.** None is needed: the scrap stage is the bootstrap, and it ends when the colony is back online.

**Trade-offs.** Every scrap costs a furnace's worth of fuel: 44 scrap for the whole chain is about 30 planks, so a stalk is not only a log. The crates are a shared stock, as the repairs are: a crate one charter breaks is gone for all, and the chain needs about 26 of the 160 within 12 chunks of the origin. The cost of reaching them is a walk of 60 to 120 blocks from the pad's edge across ground with no cover, at dusk.

**Why not the others.**
- Vanilla ore veins near the surface: ADR 0036 removed them, and they put vanilla's ore textures back in the first frame.
- The mod's own ore outcrops on the surface: they make the pod the second thing a player meets, and ore is a heavy item for a pod to haul (ADR 0008).
- Raw iron and copper in the crates: it skips the furnace, which is the first thing the bootstrap teaches.

**Knobs.** The yard's radii (`density_function/surface/yard.json`, `min_inclusive` 100 and `max_exclusive` 160); the crates' rarity and spread (`placed_feature/salvage_litter.json`: one patch to 2 chunks, 8 tries within 4 blocks); the loot (`loot_table/blocks/salvage_crate.json`: planks 1 to 3, sticks 0 to 2, cloth 0 or 1, scrap iron 0 to 2, scrap copper 0 to 2, redstone 0 or 1); how many stalks and where (`placed_feature/fungal_stalks.json`: heights 36 to 58, 3 tries and 6 scatters to a chunk; `fungal_stalks_cave.json` for layer 1); a stalk's height (`feature/fungal_stalk_column.json`, 2 to 6; layer 1's `feature/fungal_stalk_cave.json` grows the same stalk kept in its chunk).

**Measured.** From the data the game runs on, by `SalvageBootstrapTest` with its fixed seeds: 12 crates carry the first goals (tools, a torch and a lantern, the fuel pump's two parts); 60 crates carry all four terminals (63 scrap iron, 63 scrap copper, 28 redstone against 23, 21 and 13 needed). A 12-chunk survey of a fresh world finds 160 crates, none nearer than 100 blocks, the farthest at 162.8 blocks, and 47 stalk columns on crater floors, none with its base above y 60.

**Open questions.**
- If every crate of a world is broken, the world has no iron. 160 against 26 is a long way off, and [#470](#renewable-salvage-470-a) answers it: the ore processor presses a pod's spoil into crates.
- Should a crate be a container that can be opened and left, so that a charter can leave salvage for another? Today it breaks into a loot table and is gone.
- The issue's other source, a wrecked prefab that drops salvage, is [the crashed lander](#the-crashed-lander-471-a).

## Renewable salvage (#470, A)

Since #2206 pressing crates and fusing spoil into brick are the Brickworks' services, off until it has power ([ADR 0215](../adr/0215-the-brickworks-fuse-is-uncovered-by-the-drill-in-the-deep-claim.md)).

**Problem.** Neither crates nor stalks regrow ([ADR 0047](../adr/0047-the-surface-has-no-ore-the-bootstraps-metal-is-salvage-and-the-yard-is-a-biome.md)). The yard holds about 6 times what the colony's repairs take, but a long multiplayer world breaks every crate in the end, and then it has no scrap iron, scrap copper, redstone or cloth, and wood only from the few stalks of the craters and of layer 1. Iron is not only the repairs: a tow cable takes 6, a reserve tank 10 with its bucket, and the vanilla tools take it too.

**Candidates.** Numbers are from `SalvageRenewalTest` (the real loot table over 4000 seeds, and `EarlyRunModel` for a stock Mole's run) and, for the first two rows, from the game's own tick rules by arithmetic. A layer 1 run of a stock Mole with a hopper nets $115 and brings home 42 spoil of the bay's 64. A crate holds on average 2.0 planks, 1.0 sticks, 0.5 cloth, 1.0 scrap iron, 1.0 scrap copper and 0.5 redstone.

| | What it is | Renews | Pace | Why not, or why |
|---|---|---|---|---|
| **A. Spore regrowth** | A felled stalk leaves a spore cap that grows a block back on a random tick | Wood only | At 1 growth in 8 random ticks (vanilla's 3 per 4096 ticks a block): 10,900 ticks, 9 minutes, a block; a 4-block stalk in 36 minutes, 16 planks | Nothing for scrap, cloth or redstone. It runs only in a loaded chunk, and stalks stand 129 to 281 blocks from the colony, where nobody stays: it grows when a player is there, which is the walk the stalks already cost. A new block, a new look (a cap and its stages), and a random tick the evidence worlds pin off |
| **B. Scrap reclaimer** | The ore processor turns spoil into scrap iron or scrap copper | Metal only | At the crate's own rate of metal (2 scrap for 24 spoil, 12 a scrap): 3.5 scrap a layer 1 run | Nothing for wood, cloth or redstone, and the terminals' parts need 13 redstone, so it cannot rebuild a colony. Fix those and it is C's crate with extra steps |
| **C. Contract bundle** | A purchase of a crate's worth of wood and scrap at the contract terminal | All | At the press's pace ($1,725 for the 26-crate chain over 15 runs of $115) a bundle is $66; at $20 the chain is $520, 4.5 runs | A price low enough to feel fair lets a first run buy the colony past the yard, and one high enough to hold the pace costs 2.2 Ironium for 1 iron and 1 copper. It is a new sink on the money the upgrades, the fuel and SPEC section 11's teleporters ($690 and $1,390) all draw on, and it re-opens their balance |
| **D. Crate press** | The ore processor presses spoil into a salvage crate, which breaks into the yard's loot | All | 24 spoil a crate: a layer 1 run presses 1.75 crates (a full bay 2.67): 1.75 iron, 1.75 copper, 3.5 planks, 0.9 redstone | **The pick** |

**Pick: D.** It uses the loops that exist and adds none:
- **Spoil** is the rock the hopper keeps from every bore, which today has one use (brick) and is lost past 64. A press gives the same rock a second use and a trade: 24 spoil is 12 bricks, half a rack. A charter that lines its shaft has less to press, and one that bores in safe rock has crates to spare, so the lava ladder and the renewal pull on one stock ([#313](#hand-lining-313-a)).
- **The hopper** is the gate. It is bought, for $100, which is a whole stock layer 1 run (`EconomyAffordabilityTest`), so no spoil, and no crate from the press, exists in a charter's first run. The yard's crates stay the start (ADR 0047), and the press is for the second hour on.
- **Money** is not touched. Nothing a crate drops sells at the processor (`noCrateDropIsAnOreAndSoThePressAddsNoIncome`), the press costs no dollar, and so the early-run income, the upgrade prices and the teleport items of SPEC section 11 stay as `EconomyAffordabilityTest` pins them. Nothing in SPEC changes.
- **One crate, one loot table.** The pressed crate is the yard's block and item, and it breaks into the yard's table, so wood, cloth, copper and redstone come as they do from the ground and no recipe or rate is a second copy. A crate's planks smelt 3.0 items and its scrap needs 2.0, so the press pays for its own fuel and a long world never needs a stalk for the furnace.
- **Co-op.** Spoil of every pod parked at the processor that belongs to the charter, or to no charter, is pressed (as for the fuse), and the crates are items a crew can hand over. A crate placed and broken is the same loot for any charter.

**The ladder.** By hand: the yard's crates (the bootstrap). The pod: a hopper, bore, press at the processor. Mastery: none is needed, the press is the long game and a charter that has the metal it needs stops pressing.

**Trade-offs.** Spoil spent on crates is not brick for lining. A crate is slow: a tow cable's 6 iron is 4 layer 1 runs. The crates go to the pack only (a pack with no room makes none, as for brick), and a full bay is lost past 64 if it is not pressed.

**Knobs.** `MarketTuning.spoilPerCrate` (24). The action `deepcharter:press_crates` and the button `PRESS CRATE` (`screen.deepcharter.processor.press`). The crate's loot, `loot_table/blocks/salvage_crate.json`, is shared with the yard, so retuning it retunes both.

**Looks.** None are new. The crate is the yard's crate, in whichever look the pack gives it. The only new thing on screen is the button on the processor's screen, between CLOSE and MAKE SLAG BRICK, drawn by the CRT button the screen already uses.

**Measured.**

| Number | Value | By |
|---|---|---|
| Spoil of a stock hopper Mole's layer 1 run | 42 of 64 | `aHopperRunInLayerOneBringsHomeMoreThanACratesSpoil` |
| The hopper's price against a run's net | $100 against $115: one run | `thePressNeedsTheHopperWhichTakesAWholeRunToBuy` |
| A tow cable's 6 iron | 4 layer 1 runs (at most 4) | `aTowCablesIronIsPressedWithinAFewRuns` |
| A crate's planks and its scrap | 3.0 smelts against 2.0 | `aCratesPlanksSmeltMoreThanItsScrap` |
| Money added | $0 | `noCrateDropIsAnOreAndSoThePressAddsNoIncome` |
| The conversion on a real pod and terminal | 55 spoil to 2 crates and 7 left; 23 to none; 24 to 1; room-limited; one crate from each of two pods and none from a rival's | `OreProcessorTest` |

**Economy impact.** None in dollars, and no change to the first hour: a charter's first run cannot press, and what a layer 1 run pays ($115) is the same. Early-game and unpacked columns are unchanged, so no default is harder than on main.

**Open questions.**
- Should a pressed crate be told from the yard's, for a pack that wants to (a stencil, a different lid)? Today it is the same block and item.
- Should the press take spoil from the player's pack as well as from parked pods? Spoil is a pod attachment, so it does not today.
- Spore regrowth (A) would still give stalks back to a world with a crew camped by a crater. It is a follow-up if play shows wood, not metal, to be the gap.

## Salvage lots (#1945, A)

**Problem.** A friends' server of five players in three charters found the crates short on a new map, and two players asked for more. Every player's first pod comes from the yard: the colony's terminals once a world, and a Mole each (the four hangar parts repair the founding Mole or craft each other member's own, [ADR 0117](../adr/0117-each-charter-member-crafts-one-mole-and-a-wreck-keeps-its-owners-place.md)), with a scanner beside it. The press ([#470](#renewable-salvage-470-a)) needs a working pod and a hopper, so it does not help before the first pod. The host asked for crates sized for a group of about six, in as many charters as they found.

**Since #2195, #2196 and #2198** nothing is crafted before the first dig: the Mole is issued, the first upgrades are bought and the town starts on one fuse. The lots and their sizes stay as they were, so the crates now feed tools, building and outposts.

**Sized when the opening was crafted.** A charter's terminal parts, Mole parts and scanner took 42.4 crates on average (49 at the 90th percentile), and six players' 131.4 (144), against a new world's yard of 169 to 173 crates (two survey runs). On paper the yard alone held about 1.2 times that; in play it held less, as the crates lie over about 49,000 square blocks of ring in patches a chunk or two apart and whoever finds a patch takes it.

**Pick: a lot for each player.** The first time a player is on a charter (founding, joining or reviving one), the Company sets down a lot of 24 crates of their own in the yard: three patches of 8, each round a point drawn over the ring's area, kept far enough inside its edges that its spread stays in it. 24 was sized as a Mole and a scanner for 9 players in 10, when both were crafted. A player has one lot, ever, saved by their UUID, so leaving and founding again brings none. The lot's crates are the yard's crates (cache 0, the yard's loot), anyone may break them, and a broken crate never comes back: the yard grows with the crew, it does not refill. The player is told in chat that the crates wait, with no direction (#2218: compass words in the first minute helped nobody): "Salvage: 24 spare crates wait beyond town. No hurry." They cannot be told apart from the yard's own crates once set down.

- **It helps a world that exists.** A member of a charter in a world from an older build gets their lot at their next login, so the friends' current map gains five lots (120 crates) the day the host updates.
- **It lands on the yard's own ground.** A patch waits, saved with its owner, until every chunk under its spread ticks, then goes only on the yard's biome, on the surface's own blocks (regolith, packed regolith, ochre regolith, regolith rock, basalt), within 2 blocks of its centre's height: never on a build, in a shaft, outside the ring or in an unloaded chunk. One whose ground takes too few crates moves the rest to a new centre, up to 16 times; then it is given up, with an error in the log naming the owner, and the owner is told how many crates were lost. A world whose overworld cannot place the yard (a superflat) records the lot but tells nobody and sets nothing down.
- **The press stays the long game.** A lot does not cover a tow cable for six; that comes from what is left and from the press.

**Alternatives.**

| | What | Why not |
|---|---|---|
| A. More crates per new world (a denser or wider yard) | Raise `salvage_litter`'s rarity or widen `yard.json` | Helps new chunks only: the friends' ring is generated. A fixed count is sized for one crew size, wrong for two players and for ten. A worldgen change also needs a cost pair. |
| B. Crates that come back over time | A broken crate regrows after a while | The issue's Done when keeps "never respawn", and a regrowing crate makes the press pointless. |
| C. A top-up when a charter is founded | Crates per charter | Moles are one per member, not per charter: six players in one charter would get one top-up for six Moles. |
| D. A lot per player (the pick) | 24 crates the first time a player signs on | Grows with the crew, helps a running world, keeps "never respawn". Costs a saved record and a second-a-tick check of the pending patches. |

**The ladder** is unchanged: by hand (the yard and the lots), the pod (hopper, press), and no mastery needed.

**Trade-offs.** A lot is free metal, so it eases the first hour of a big group: a group of six has about 315 crates against the yard's 170. A solo player gains 24 crates over the yard's, which changes little. An alt account brings a lot too; on a friends' server that is the host's business.

**Knobs.** `SurfaceTuning.lotCrates` (24), `lotPatchCrates` (8), `lotSpread` (4), `lotRerolls` (16), and `yardInner` and `yardOuter`, which a test holds equal to `yard.json`.

**Open questions.** Should the lot's crates be marked as the player's for a while? Today they are shared stock like the rest of the yard, as the co-op rule asks.

## The crashed lander (#471, A)

**Problem.** The yard is crates on bare ground. Nothing in it is worth a look from the road, and the wrecked prefab #245 asked for was never built. The user picked a downed supply lander with a derrick's mast fallen beside it, and asked that each look like what it is ([salvage-prefab-concepts.md](salvage-prefab-concepts.md)).

**What it is.** One a world, in the yard, off to one side of the Haul Road: a pale lander with a red nose, leaning over a snapped leg at the end of the trench it ploughed, one leg in the air. Its skin is torn open beside the hatch and peels outward with the bay's light behind it, and soot runs up from the hatch between clean plates. Its parachute lies beside it, bundled where its lines come down. Its windows, the light on its nose and the bay still burn, over the crates left on the deck. The mast lies along the road beside it, stepping in to its crown wheel. Where it stands and why it is not worldgen: [ADR 0252](../adr/0252-the-crashed-lander-is-set-down-by-the-colonys-build-and-breaks-by-hand.md).

**The ladder** is the crates': by hand only, and no step of the opening asks for it. It breaks with bare hands, faster with a pickaxe. A break takes the panel round it. When nothing joined to a part stands on the ground any more, that part comes down from the top over about a second: one of 60 blocks or more with a crash heard 64 blocks off, a smaller one with the sound of one break. When it is the hull that falls, its salvage lands in three heaps on open ground on the road's side of the foot, and one of its lamps lands lit beside them, so nobody searches a black furrow for black scrap. Any other part drops its salvage where it was. One leg, strut or parachute line holds up all that is joined to it, so to fell the hull a crew cuts every one. Whoever stands on it falls with it, and only the fall hurts them. The readout names the plates and struts and says that they break by hand.

**What it gives**, on average, worked out from the loot tables (`CrashedLanderTest` rolls them and holds the metal between a patch's and a lot's):

| | Scrap iron | Scrap copper | Redstone | Salvage timber | Cloth |
|---|---|---|---|---|---|
| A crate patch (8 crates) | 8 | 8 | 4 | 16 | 4 |
| **The whole wreck** (8 of its blocks are crates) | 18.8 | 13.4 | 7.2 | 16 | 9 |
| A player's lot (24 crates) | 24 | 24 | 12 | 48 | 12 |

No money, fuel, fuse or pod part. Its crates are the yard's own, so they also hold about 8 sticks between them and may hold a ration or, rarely, a wax cylinder.

**Trade-offs.** It is shared stock, as the crates are: whoever strips it leaves none for the next charter, and it never comes back. It is the most metal in one place in the yard, for some dozens of breaks and a walk off the road.

**Knobs.** `loot_table/blocks/lander_hull.json`, `lander_strut.json` and `lander_canopy.json`; the panel's reach (`LanderFall.PANEL_REACH`), how fast a part comes down (`TICKS_A_ROW`) and how much of it is seen to fall (`FALLS_EVERY`); the weights in `CrashSite`; the shape in `tools/colony/lander.py`.

**Open questions.** Should a second one lie farther out for a crew that finds the first stripped? Nothing in the handbook names it today, on purpose.

## Metal from the dig (#1959, A)

**Problem.** The host asked, in chat on the friends' server, to mine iron and copper underground and smelt them. All metal came from the surface: the yard's crates, a player's lot ([#1945](#salvage-lots-1945-a)) and the press ([#470](#renewable-salvage-470-a)), and in a multi-charter session iron and copper were the bottleneck for tools, terminal parts and Mole parts. Layer 1's ores are sale ores and do not smelt.

**Pick: buried scrap.** A block in layer 1's rock, the first claims' rusted junk: a bent strap, a nut and a curl of copper wire in the host rock. Only a pod's drill frees it, to one or two of the yard's own scrap iron (3 in 5) or scrap copper (2 in 5), which the furnace melts as before. It thins with depth, since the old claims worked the top of the Claim: the Topsoil Claims 2.5% of the rock, the Stone Benches 1.6%, the Deep Claim 0.8%, from the zone fill's ore list (so a block it takes rolls no hazard). The drill keeps it in the hold, stacked by kind as a pack stacks a pickup (`PodCargo.tryAddSalvage`), so a run's scrap takes at most a slot of each kind, not one a scrap as ore does; a full hold loses it as it loses ore. It sells for nothing, has no weight, and the scanner draws it as the rock it sits in. The pilot's first scrap into the hold says once, in chat, what it is and to smelt it in a furnace at the colony; scrap a full hold loses says so on the action bar, as a lost find does.

**Pod drill only (A).** No hand tool frees buried scrap, not a pick, not a hand drill: it is in `deepcharter:pod_drill_only`, which `HandBreak` refuses as it refuses the crusts, with its own line once a session ("Buried scrap is wedged in the rock ...") and a readout and action-bar hint ("Wedged in the rock: pod drill only"). A charge, set by hand or by a pod, shatters it and leaves nothing, as every blast does to what it clears. Why: in the Topsoil Claims a pick runs at vanilla speed, so an iron pick takes about 0.6 s a rock block and 1 s a scrap block with the swing delay; a 1 x 2 tunnel of 1,000 blocks (about 10 minutes) holds about 25 blocks of scrap, 37 scrap, and picking out the scrap a tunnel shows in its walls is about three times that. That is about ten times a pod's rate a minute, a Mole's iron in under 10 minutes with a pick and no hopper, which would make the crates and the press pointless. The hand stage of the metal ladder stays the yard's crates.

**Alternatives.**

| | What | Why not |
|---|---|---|
| A. A cheap metal ore that smelts to an ingot | A new `OreType` worth a few dollars | A new ore is a new rung of the price ladder, a scanner colour, a market row and a sale the economy tests price; a smeltable ore beside sale ores muddies "ore is the dig's, metal is the yard's" (#1445). |
| B. Make Ironium and Bronzium smelt | Their items smelt to iron and copper | The issue keeps them as sale ores; every ore smelted is money not earned, so the economy's prices would read against metal. |
| C. Buried scrap (the pick) | A junk block that drops the yard's scrap | One item chain, one furnace rule, one loot table; no money moves. Lore fits the claims (the Buried Tools find is the same ground). |

**Measured and modelled** (`DigMetalTest`; a run is `EarlyRunModel`'s pricing run of a stock Mole, a seventh of the old tank, so the rows are modelled from its slabs, the Mole's 4 cells a slab and its 0.7 yield; the block's chance is the fill's, which `OrePlacementTest` counts in the campaign world (measured, 5 sigma); a block's and a crate's contents are from the real loot tables over 4,000 seeds (measured)):

| | Iron | Copper | By |
|---|---|---|---|
| A block of buried scrap | 0.90 | 0.60 | measured |
| A yard crate | 1.00 | 1.00 | measured |
| A stock run in the Topsoil Claims (16 slabs, 1.1 blocks of scrap) | 1.01 | 0.67 | modelled |
| A stock run in the Stone Benches (9 slabs) | 0.36 | 0.24 | modelled |
| A stock run in the Deep Claim (4 slabs) | 0.08 | 0.05 | modelled |
| The press, a hopper run of the Topsoil Claims (1.75 crates) | 1.75 | 1.75 | modelled (#470) |
| A Mole's 14 iron by the dig alone | 14 runs | | modelled |
| A tow cable's 6 iron by the dig alone | 6 runs | | modelled |

In the campaign world (`OrePlacementTest`, 36 chunks a zone, measured): 8,810 of 352,998 rock blocks of the Topsoil Claims are buried scrap (2.50%), 8,947 of 553,639 of the Stone Benches (1.62%), 4,102 of 521,132 of the Deep Claim (0.79%), and none below layer 1.

A real trip that fills the stock hold of 7 is about three pricing runs, so about three scrap iron and two copper. The deeper zones give less a run because a stock pod's run there is short, and the junk is thinner.

**Neither pointless crates nor a flood.** The dig gives no wood, cloth or redstone, and needs a pod, which needs the yard: a charter's first Mole and its four terminals still come from crates (a group of six needs about 144 crates of the yard's 170 and the lots' 144, [#1945](#salvage-lots-1945-a); four charters of one player each need about 27 + 4 x 18 = 101 crates, the terminals once and a Mole and a scanner each, of the yard's 170 and the lots' 96). From the first pod on, the dig adds a crate's metal a short run, under the press's 1.75 crates, so the hopper keeps its reason; a pod with both gets both. A Mole's iron by the dig alone takes 14 runs, so the yard's first hour is unchanged. `DigMetalTest` asserts each bound.

**The ladder.** By hand: the yard's crates, as before (buried scrap refuses a hand). The pod: the drill takes buried scrap as it bores, at no cost but a slot of each kind, and the press. Mastery: none needed; the press stays the bigger renewable source.

**Gas.** Buried scrap is on the fill's ore list, so a block it takes rolls no hazard: the Stone Benches' gas pockets fall by about 1.6% of their share and the Deep Claim's by about 0.8% (lava and Densestone the same), too little to change a measured table.

**Trade-offs.** A slot or two of the hold that ore could take on a full run; the scrap rides to the colony and is taken out by hand from the pod screen. No default is harder than on main: nothing a player had before costs more.

**Knobs.** The chance in `feature/fill_topsoil_claims.json`, `fill_stone_benches.json` and `fill_deep_claim.json`; the drop in `loot_table/blocks/buried_scrap.json` (one or two, iron 3 to copper 2); the look in `tools/textures` (`scrap` shape, `buried_scrap_look`, `buried_scrap_wire`).

**Open questions.** Should the scanner show buried scrap, say from tier 2, so a pilot can steer for it? Today it reads as rock, which keeps the scanner about money, and the handbook says so. Should the hold's scrap come out at the ore processor with the sale, rather than by hand?

## Tier 1 is sold (#2195, user decision)

**Problem.** A first sale bought almost nothing: the terminal sold tier 2 and up, over a hand-crafted tier 1. The user decided on 2026-12-22 (#2193) that nothing is crafted before the first upgrades. This replaces the two sections below, which record the crafted tier 1 and why it was built, and every other statement in this log that a first-tier part is crafted, costs no money or waits for a unit. The minutes quoted below for the start (the kit's 12.3) are a model of an expert: they leave out reading, searching and waiting for friends. How long the start takes is measured from real players, by `/deepcharter rampup` (#2199).

- **Prices.** Each tier 1 costs what it did before it was crafted, except the scanner: $100, not $200. A stock Mole's first layer 1 run nets $123 (16 slabs, 2.24 ores; measured by `EconomyAffordabilityTest`, which also holds that the next $200 part takes two more runs at most). The sum is an expected value: a poor first haul can fall short, and the player digs a little further.
- **Trade-in.** Unchanged, a quarter of the old part's price. The scanner's tier 1 is now worth $25 in a trade-in, not $50.
- **Units.** No recipe makes one. The items stay: a deep crate and a find set give them, and one a player already holds still fits. The light tower takes a lantern where it took a lights unit.

## The crafted scanner (#483, A)

**Problem.** Until now the scanner was a $200 purchase at the upgrade terminal with no free tier: a Mole showed no scanner until its charter had earned two layer 1 runs blind. The user decided on 2026-10-11 (M2 demo, #200) that the first scanner is a crafted item, like the first-tier pieces of the first mining pod, and every tier after it is a purchase, so that mining by hand, which is too slow by then, pushes the player into the pod and its economy.

**The ladder.**
1. **By hand: crafted.** A scanner unit, 4 iron, 2 copper and 2 redstone in a 3 by 3 grid (`recipe/scanner_unit.json`), made in the bootstrap from the yard's scrap. Using it on the player's own charter's pod fits a tier 1 scanner stamped for the charter ([ADR 0048](../adr/0048-the-tier-1-scanner-is-a-crafted-unit-fitted-by-use.md)).
2. **The pod: bought.** Tier 2 (the thermal tier, $500) and above are bought at the upgrade terminal and need the tier 1 part fitted first. A tier 2 purchase trades the tier 1 part in ([below](#the-upgrade-terminals-tier-rules-1672-1610-1661-user-decisions-and-a)).
3. **Mastery.** None: no chassis makes the scanner unnecessary.

**What the other first-tier pieces are today.** The Mole's own first-tier pieces are not separately crafted: the hangar's four parts (tread assembly, rotor hub, drill head, fuel injector, `HangarParts`) repair the founding Mole, and the Mole then has its stock tier 0 parts. They go into the hangar console. The scanner has no stock tier, so it is the one first-tier piece with a crafted item of its own, and nothing else is changed here.

**Trade-offs.** The scanner costs crates, not dollars. The handbook asks for it in chapter 4, beside fitting it (#1431), so the runs of chapters 2 and 3 are blind unless a charter makes it early. A charter that does not craft and fit it digs blind and finds ore by luck, which is the slowness that tier 2 then sells the cure to.

**Measured.** By `ScannerCostTest`, from the shipped recipe files, the real crate loot table (crate `n` of a start is seed `n`, 1,500 starts) and the game's own block and furnace numbers. The kit is what a charter makes before its first run: the parts of the fuel pump, the ore processor and the upgrade terminal, and the Mole's four hangar parts. The minutes are one trip to the yard and back, the crates, the furnace and the crafting, with (A) marking what the model assumes.

| Number | Value |
|---|---|
| The recipe | 4 iron, 2 copper, 2 redstone (8 items, 6 ingots to smelt) |
| The kit before the first run | 30 iron, 22 copper, 12 redstone |
| Crates for the scanner alone | mean 4.8, median 5, 90th percentile 7 (one patch holds up to 8) |
| Crates for the kit | mean 30.6, median 30, 90th percentile 37 |
| Crates for the kit and the scanner | mean 34.5, median 34, 90th percentile 41: the scanner adds 13% |
| Minutes, the scanner alone | 2.2 |
| Minutes, the kit | 12.3 |
| Minutes, the kit and the scanner | 13.6: the scanner adds 1.3 |
| The old price | $200: 2 layer 1 runs of $115 before the first run |
| Tier 2 | $500, as before; 2 layer 2 runs at most |

The minutes use these (A) assumptions: the player sprints at 5.612 blocks a second; the trip is to the middle of the yard (130 blocks from the colony) and back, once; each crate costs 2 seconds to reach (a patch spreads over 4 blocks) and 1.8 to break by hand (1.5 times its 1.2 hardness); one furnace cooks one ingot at a time at 10 seconds each, which dominates; crafting is 5 seconds a part. A second furnace halves the smelting, which takes the scanner's added minutes from 1.3 to 0.8. The kit before the scanner is about 12 minutes from the colony, so the scanner is made on the same trip, about a tenth later, and is fitted before the first run instead of after the second.

**Knobs.** `recipe/scanner_unit.json` (the metal); `UpgradeTuning` (scanner tier 1 price 0, tier 2 $500); `TierRefusal.of` (tier 2 over tier 1, now every track's rule, #1610). The guards: `ScannerCostTest` (at most 8 crates in 9 starts of 10, at most 25% more crates than the kit and at most 2 minutes more), and `EconomyAffordabilityTest`'s tier 2 band.

**Economy impact.** The total a charter pays for a tier 2 scanner falls by $200 (it no longer buys tier 1), and a charter's first run is now seen. No other price moves, so `EarlyRunModel` and the early-run bands of `EconomyAffordabilityTest` are unchanged: the scanner's tier 1 is skipped in the early tier 1 band (it costs no money), and the tier 2 band is the one that guards it. This makes the default **easier** on the dollars and **harder** on the bootstrap: +4 iron, +2 copper and +2 redstone to the 30, 22 and 12 of the kit (+13% crates, +1.3 minutes). Unpacked and early-game columns for the run itself are unchanged.

**Open questions.**
- Should a charter be able to take a unit back out of a pod (to move it to a spare)? Today a tier 2 purchase trades the replaced part in (#1661), and the hangar's Move Parts carries the parts to a bigger chassis ([below](#moving-parts-to-a-bigger-chassis-1681-a)), so a unit is not needed for that.
- Should the unit be craftable by a second charter member who has no pod yet? Today it needs only the player's own charter's pod, so anyone can craft one.

## Scanner ranges and the full view (#1507, A)

**Problem.** The cockpit's scanner window is 98 by 82 GUI pixels and its cells come only in whole pixels. The old ranges grew smoothly (tier 1's 24, 8, 32 times 1, 1.5, 2 and 3), so tier 2's 73 by 61 cells were too many for 2 pixels and fell to 1, leaving a wide out-of-range band (#1492's raster) that nothing explained. And a crafted tier 1 already saw 49 blocks across, so the first purchase changed little about how a pilot digs.

**The ranges (user decisions).** Tier 1 is about 12 blocks across; each tier above takes the range the tier below it had before, and a new tier 5 keeps the old tier 4, so no range drops off the ladder. The thermal tier (lava, tier 2) and the gas tier (3) do not move. Each area is then fitted (A) to the window's zoom step: the cockpit draws a tier at the smallest whole cell size that covers the window (`ScannerHud.windowCellSize`), and the area is picked so the cells fill it or overhang it evenly.

| Tier | Before | Now (ahead, up, down) | Cells | Cell in the window | What the window shows (each way, up, down) |
|---|---|---|---|---|---|
| 1 | 24, 8, 32 | 6, 2, 8 | 13 x 11 | 8 px | all of it, 6, 2, 8; the edge cells cut 3 px a side |
| 2 | 36, 12, 48 | 24, 8, 32 | 49 x 41 | 2 px | all of it, 24, 8, 32, exactly |
| 3 | 48, 16, 64 | 36, 12, 48 | 73 x 61 | 2 px | 24, 3, 37; the full view shows the rest |
| 4 | 72, 24, 96 | 49, 16, 65 | 99 x 82 | 1 px | 49 behind and 48 ahead, 16, 65 |
| 5 | none | 72, 24, 96 | 145 x 121 | 1 px | 49 behind and 48 ahead, 5, 76 |

- **Tier 1's up and down scale with its width**, 2 up and 8 down (user decision). At 8 GUI pixels a cell it draws the block textures at 16 screen pixels on a GUI scale of 2, full size.
- **Tier 4 is the old tier 3 one block wider and deeper.** 97 by 81 cells at 1 px left a 1 px band; 99 by 82 does not.
- **The crop is centred on the area, not the pod (orchestrator decision, review of #1844),** so a cropped tier shows deeper than tier 2: tier 3 shows 37 rows down against tier 2's 32. One rule holds above it: the row over the tallest pod's top cell (3 up) is never cut, so the pod and the rock just over it always show (`ScannerHud.headroom`). For tier 3 that moves the crop 2 px down (18 px off the top, 22 off the bottom); tier 5 already shows 5 up. Tier 1 reaches only 2 up, which the tallest pod fills, so it keeps the centred crop.
- **Tier 3 is the one tier the window crops by more than a cell across.** No whole step fits 73 columns in 98 pixels: at 1 px it leaves a 25 px band, at 2 px it overhangs 24 px a side. The user's rules (no band, an even crop allowed, tier 3 takes the old tier 2) pick 2 px. So in the cockpit a tier 3 map is as wide as tier 2's and 5 rows deeper, plus gas; its full reach shows in the full view, and the terminal's SCAN WIDTH and SCAN DEPTH rows name it. The other fit, tier 3 at the old tier 3's range, breaks the ladder the user set. Reopen if playtests read tier 3 as no wider.
- **Prices.** Tier 5 is $25,000, the standard ladder above tier 4's $5,000. The Badger takes tier 4 and no chassis takes tier 5 (the Mole caps at 2, the Prospector at 3, the Badger at 4). The terminal's row now gives the price before the refusal for any tier past the pod's cap (`TIER 4  $5000  NO CHASSIS TAKES IT YET`, `TIER 3  $1250  NEEDS A PROSPECTOR`) and the handbook's Seeing Below says tiers 4 and 5 wait for a pod not yet found.
- **The terminal names the reach.** The scanner's rows show SCAN DEPTH and SCAN WIDTH (blocks each way) for the next tier, so a gain the cockpit window crops still reads, and the note says the full view shows all of it.
- **Saved parts lose a rung of range (orchestrator decision, review of #1844).** A part saves its tier number, which this does not change, so a saved scanner keeps its tier and takes that tier's new range: a saved tier 2 drops from 36 to 24 each way, a saved tier 1 to 6. No version bump (ADR 0107 is about a changed saved shape) and no migration up a tier: that would hand out lava and gas detection the pod never bought, and the terminal's locked rows say which pod takes what (tier 4 `NEEDS A BADGER`, tier 5 `NO CHASSIS TAKES IT YET`). No one-time notice either: the terminal's SCAN WIDTH and SCAN DEPTH rows show the reach of the tier fitted and the next.

**Pacing, measured.** `LavaBoreTest`, `DEEPCHARTER_LAVA_BORES=100`, seed 0, a stock Mole with the tier 1 scanner, the bot that never reacts (100 bores of layer 1, 14,273 slabs read on the way down). At each slab the harness also reads main's tier 1 area (24, 8, 32, the new tier 2's) from the same spot, so both columns are the same bores. New lines: `[lava-bore] ore in view` and `ore blocks seen per bore`.

| Row | Kind | Tier 1 now (6, 2, 8) | Main's tier 1 (24, 8, 32) |
|---|---|---|---|
| Slabs with an ore in view | measured | 12,027 of 14,273 (84%) | 14,273 (100%) |
| Ore blocks seen in one bore of layer 1 | measured | mean 86 (p10 65, p90 103) | mean 493 (p10 394, p90 656) |
| Lava body in view 8 or more slabs ahead (tier 1 draws it as open space) | measured | 16 of 106 encounters (15%) | 34 of 96 (35%), the #300 run above, an older build |
| Thermal tier 2, lava body marked 8 or more slabs ahead | measured | 101 of 106 (95%), now at 32 down | 91 of 96 (95%) at 48 down, the #300 run |
| Thermal tier 2, the lava blocks touched, 8 or more slabs ahead | measured | 38 of 106 (36%) | 26 of 96 (27%), the #300 run |

In the player's units: a pod on the crafted scanner still has ore on its map on most slabs, but a sixth as much to choose from, all within 6 blocks of the drill, so the first runs steer to the nearest ore rather than pick the best of a wide field. The thermal tier's shorter reach costs nothing measurable on lava warning (95% of bodies 8 or more slabs ahead either way): the bodies that kill are near. The bot never reads the map, so survival and the run's haul are unchanged by construction (0 of 100 reach layer 2, as before); the haul a pilot gives up by seeing less is not modelled.

**Does this make the default harder?** Yes, on purpose (user decision): a pod with only the crafted scanner sees a fifth of the columns and a quarter of the depth it did, so it finds less ore without steering, and the thermal tier, tier 2, now reads lava 32 rows down instead of 48. A pilot who buys tier 2 gets the old tier 1 view with lava on it.

### The full view (#1507, user decisions and A)

- **A key opens the scan full screen from any seat** (M by default, Xaero's World Map's; `ScannerViewKeys`). It shows the same slice the cockpit window shows: the same tier range, the same lava and gas rules, nothing beyond range, and the same marks (`ScanMarks`, #2160): the finds and the vault, what a fossil sensor hears, and the gaps under the pod, with the `HEARD` and `VOID` lines. A mark is at its true place or an arrow toward it, but for the vault. Under the pointer it is named (`Find`, `Vault`, `Heard: DRIFTER`); an arrow past the scan says only that, with no distance or depth. The vault's side is not known: inside the scan it is a hollow diamond that says how far ahead and down, and `side unknown`, never a distance from the pod. A find lies within the bore's spread of the plane, which counts as in it. A heard contact beside the scan's plane has a hollow ring wider than the pod's mark and says how far off (`HEARD 19 M EAST`), off the scan's frame. On the plain view the lines never cover lava, gas or a find; on the map they never cover those of the framed live scan at a pixel a block or closer (farther out a cell is under a pixel). Where they would, they are left out. Under a mark, the pointer reads lava, gas, ore or a find before the mark, but on its own cell only a find's mark gives way, and only to that find or its glint. The `HEARD` and `VOID` lines take their places before any name on the map. A right click marks a heard creature's or an in-scan find's own place; an arrow past the scan and the vault mark nothing. Past the area's edge the screen is the out-of-range raster.
- **Controls copy the full-screen map mods.** Drag with any button to pan, scroll to zoom round the pointer, C to centre on the pod again, the key or Escape to close. A drag cannot lose the map: some of it always covers the middle of the view.
- **Zoom is in whole GUI pixels a cell (#1948, A).** The wheel steps a pixel at a time from 1 to full size, the size that draws a block's 16-pixel texture at full size on screen (8 at GUI scale 2, 4 at scale 4; just over full size at an odd scale), then by whole multiples of full size up to 4 times it (32 at scale 2, 16 at scale 4). Past full size the full-size picture, built as it is below full size, is scaled up by a whole factor, nearest neighbour, so it stays crisp. (At GUI scales 1, 2 and 4 a full-size cell is exactly 16 screen pixels, so every texture pixel is as wide as the next; at an odd scale the full-size cell is resampled from 16 to a little more, as before, and the whole factor scales that.) The view opens at the largest of those sizes that shows the whole area, centred on the pod, but never at the closest: a small area that would fit at 4 times opens at 3 times, so the wheel can always zoom in from where it opens. An area that fits only at 1 px (tier 5 on a 320 x 240 GUI) opens there, with no zoom out left.
- **Hovering a cell names it** under the map, with where it lies from the pod's feet: a rock or ore by the block readout's name (a gas pocket below tier 3 reads as the stone it is drawn as), Lava, Lava beside the bore, Gas pocket, or Open space, then for example "3 M ahead, 4 M down" (metres as M, the cockpit's style). The heading names the tier, the reach each way, up and down, and the zoom in pixels a block.
- **Pod state while it is open (user decision: as any screen).** It is not a pause screen, so the world goes on, and the pilot's keys no longer reach the pod: it stops on its treads, stops drilling, and one in the air falls as with the inventory open. A pilot should land before studying the map; a navigator can keep it open while the pilot drives.
- **Co-op.** Each player opens their own view on their own client; nothing is sent to the server.
- **Cost.** The full view keeps its own picture of the cells (`ScannerMap.VIEW`), so it never makes the cockpit window rebuild its own. A picture is rebuilt only when the zoom changes below full size or a rescan reads differently (`ScanSlice.sameReading`; a pod at rest over still rock rebuilds nothing), and the view's picture is freed when the view closes. At full size and closer, a tier 2 picture is 49 x 41 cells of 16 pixels (a closer zoom only draws it larger); tier 5's would be about 7 million pixels, which no chassis can fit yet.
- **Step popups wait while it is open,** as they do behind a transmission, and show once it closes.

**Knobs.** `ScannerTuning.areas`; `UpgradeTuning` (scanner prices); `ScannerViewScreen` (the full view's zoom range and layout); `theme/cockpit.json` `ribbonScannerW` and `ribbonScannerH` (a new window size needs new areas: `ScannerWindowFillClientTest` fails a band or an uneven crop at every tier).

## The explored map and its parts (#2264, A)

**Problem.** The full scanner view showed only the scan round the pod now. A player 150 m down could not see their own shaft, the ore they had passed, or the way home.

**The ladder** (prices are the user's first guesses, in `UpgradeTuning`).
1. **By hand.** The full view as it was: one scan, forgotten as the pod moves.
2. **Map memory, $250.** The view shows everything explored, in the side view along the way the pod faces. Turning the pod gives the other side view.
3. **Map above, $750, over Map memory.** All three views at once, linked by one crosshair, and the cut moves.
4. **Map outlines, $1,000, over Map above.** Explored space up to 32 m off a side view's cut, with its distance.
5. **Crew map, $2,500, over Map outlines.** What the rest of the charter explored, where they are, and the waypoints they share: [the crew map](#the-crew-map-2290-user-decisions-and-a).
6. **Map x-ray, $50,000, over Map above.** The explored mine in 3D: [the x-ray](#the-map-x-ray-2292-user-decision-and-a).

Exploring is recorded from the start, whatever is fitted, so each part shows what was explored before it was bought. A part whose part below is missing is not sold, and the terminal names the one to buy first (`TierRefusal.Kind.NEEDS_PART`). Any chassis but the rescue tug takes them.

**What the best scanners add (#2291).** Tiers 1 to 3 put one sheet in the map, along the way the pod faces. Tier 4 ($5,000) scans a second sheet at right angles, so both side views fill in without turning the pod. Tier 5 ($25,000, no pod takes it yet) scans its whole box, so the view from above and every cut within 72 blocks fill in too. What a pilot sees of it follows the map parts: Map memory alone shows the one side view along the way the pod faces, and it takes Map above to see the other side and the view from above without turning. The tier 4 and 5 rows of the terminal say so in their tooltips. The cockpit window and the `LIVE SCAN` frame show one sheet at every tier, and ranges and prices are as they were.

Ore blocks in reach of a pod that stands still, counted in the campaign sample at one spot in the middle of each layer (measured, one seed; caves of the spot included). A side view shows 9 blocks of the box at a time.

| Tier | What it reads | Layer 1 | Layer 2 | Layer 3 | Layer 4 |
|---|---|---|---|---|---|
| 1 | a sheet of 143 blocks | 7 | 5 | 0 | 1 |
| 2 | a sheet of 2,009 | 97 | 88 | 23 | 14 |
| 3 | a sheet of 4,453 | 201 | 168 | 39 | 22 |
| 4 before | a sheet of 8,118 | 380 | 293 | 56 | 47 |
| 4 now | two sheets, 16,154 | 747 | 655 | 91 | 97 |
| 5 before | a sheet of 17,545 | 802 | 670 | 135 | 66 |
| 5 now | a box of 2,544,025 | 117,352 | 106,369 | 8,375 | 11,363 |

So tier 4 sees about twice the ore it did, and tier 5 60 to 170 times. The balance model states what a scanner shows and does not measure it ([balance.md](balance.md)), so its answers do not move.

**What counts as explored.** What the scanner showed, where the player or their pod has been, what they dug, and lit surfaces in their line of sight. In the dark a player makes out rock from space within 8 blocks, and an ore there is remembered as rock. Never a guess: unexplored ground is black, and zones deeper than the player has explored are not named. The storage is in [ADR 0219](../adr/0219-explored-ground-is-kept-by-block-on-the-server-in-a-file-for-each-player.md).

**Trade-offs.** The parts cost money that a drill, a hull or a better scanner would also take. They change no scan range, tier or dig speed.

**Knobs.** `UpgradeTuning` (the prices), `ExploredSight` (48 blocks, 8 in the dark, 192 rays a tick), `ExploredPicture` (the 9-block cut, the 32-block outlines). `ScannerTuning.crossTier` and `allRoundTier`, `ExploredRecorder.BOX_BUDGET` (what the scans all round may cost a tick). Guards: `ExploredMapTest`, `WideScanTest` (tiers 4 and 5, and the cost of five pods at once), `ExploredViewClientTest`, `ExploredPictureClientTest` (what a drawing works out on a campaign's map), `UpgradeTerminalTest.theMapPartsAreSoldOneOverTheOtherToAMole`, `BalanceModelTest` (the prices, in minutes of play).

**Tunnels on top (user decision, 2026-12-23).** In a cut, open space is drawn over ore, and ore over rock. A few specks of ore go where a tunnel runs in front of them, and moving the cut brings them back.

**Now against remembered (A).** The scan of now is drawn over the map at full brightness, in a thin frame named `LIVE SCAN`, just as the cockpit shows it, a Tally's echo included. What is only remembered is darker. Farther out than a pixel a block the frame is too small to see and has no name. A view the scan does not lie in shows the line where it crosses. **Its marks (#2160, A).** A find is known only along the scan's plane, so it is in the scan's own view and from above, never in the view across it; the vault, which may lie far beside the plane, only in the scan's own view. Past the frame they are arrows. A heard contact has a real place and is marked there in every view, hollow with how far off where the view is not cut through it. A gap is in the upright views whose cut holds it. Inside the frame every scanned cell stays as it is. Open space the player remembers beside the scan's plane, within the cut, is an edge line over the scan's rock with its distance (`3 M NORTH`). It comes with Map memory and never covers an ore. Space past the cut shows there with Map outlines. While the frame is drawn every distance is from the scan's plane, also when the player has moved the cut.

**Which label goes where (A).** A distance is written only where its own outline is by it and no other's is, the nearest tunnel's first, off the scan's frame where it can be and never over a find, gas or lava the scan shows. One past the frame has a tick from it to its tunnel, broken where it would cross an ore or a warning, so it is not read as the frame's own. A tunnel with no such place, or whose distance is written already, has none. The frame's name is written first, over its top left corner and in the frame's colour, and is there while the frame is in view at a block a cell; farther out it is left off.

**A pod that is elsewhere (A).** When the pod is not in the level or cut shown, its mark is hollow and dim and says how far off it is: `POD 48 M UP`, `POD 24 M SOUTH`. Outlines are named the same way, by compass.

**The look (A).** A terminal's glass (`theme/crt.json`: backdrop, scanlines, frames, type), with the scanlines stopped at the views, as they would dim every other row of single-block ore. The large view has the bright frame. The crosshair, the scan's frame and the depth colours of the view from above are `map…` keys in `theme/scanner.json`. A label is written only where it is whole and clear of the crosshair, the pod and other labels, so a small view with no room beside its shaft shows the zones' lines and not their names. A quest popup waits until the map closes, as it does for the scanner's full view.

## Waypoints (#2289, user decisions and A)

**Problem.** A player who finds a vein they cannot carry, a cave to come back to or the foot of a good shaft had no way to mark it. Map mods draw a column the height of the world, which says where to stand but not how deep. In a mine 2,000 blocks deep that is half an answer.

**The ladder.**
1. **By hand.** The player's own wreck, which the game marks for everyone (#2262), and whatever they remember.
2. **Map memory, $250** (user decision, 2026-12-23: no part of its own). Being aboard a pod that has it once opens waypoints for good ([ADR 0224](../adr/0224-a-players-waypoints-are-an-attachment-on-the-player-sent-to-them-alone.md)).
3. **Crew map, $2,500.** The waypoints that crewmates share: [the crew map](#the-crew-map-2290-user-decisions-and-a).

**In the world.**
- **An icon at the true place,** seen through rock, always 9 pixels. It fades from 64 blocks to 1,000 and never goes under 160 of 255. A wedge over it says that the place lies above the player, one under it below. The followed one does not fade and has brackets round it. An icon that steps aside from the crosshair keeps its shape.
- **A column from the player's own depth to the place** and no farther. Its near end has a flat cap: that is where to start digging. It shortens as they come level and is gone within 2 blocks. The followed one always has it. The others lose it between 48 and 160 blocks across. It is cut out behind the crosshair, every part of the HUD and every name.
- **A name only where it is asked for:** on the followed one, on the one nearest the crosshair, and on up to 3 within 24 blocks. A name covers no other icon while there is another place beside its own.
- **Several at one spot show as one,** `Camp +2`. The followed one is on top, then the one looked at, then the nearest.
- **The followed one has the line under the objective line,** as the wreck had, while it is out of view. A new wreck takes it once and gives it back when it is home, hidden, restored or given up. Two arrows never point at one place. There is no pointer at the screen's edge.
- **The same on foot and in every seat.** Nothing is drawn with the HUD hidden or a screen open.

**Told apart by more than colour (A).** A player picks a mark, each a shape with a colour of its own: diamond, square, circle, plus, hourglass, ring, frame, bars. The cross stays the wreck's.

**On the map.** A right click marks the place under the pointer, and on a mark opens it, as map mods do. From above at all depths that is the highest open space there, which the line under the map names. Every view shows every mark that is not hidden, the wreck included. One off the level or cut shown is hollow and says how far off it is, as the pod does.

**The list.** M where no map opens, and a `WAYPOINTS` button on the scan and on the explored map. The wreck is the first row. Each row has SHOW or HIDE and TRACK, which follows it, and an underlined name opens its screen, to rename or remove it. `NEW HERE` marks where the player stands. Where it cannot, the list says why. A quest popup waits until it closes, as it does for the maps.

**Trade-offs.** 32 for each player. A mark is private until its owner shares it. No teleport and nothing about creatures: pads and the geophone do those.

**Knobs.** `WaypointState.MOST`, `Waypoint.MAX_NAME`, `theme/waypoint.json` (colours, the column, how near one is named), `theme/marker.json` (size and fade, shared with the wreck). Guards: `WaypointTest`, `WaypointHudClientTest`, `WaypointMapClientTest`, `WreckMarkerClientTest`, `ScreenLayoutClientTest`.

## The crew map (#2290, user decisions and A)

**Problem.** Five players dig one mine and each has a map of their own part of it. A crew cannot see what has been dug already, where a mate is, or the vein a mate told them about.

**The ladder.**
1. **By hand.** Say a place aloud, or read out its coordinates and level.
2. **Crew map, $2,500, over Map outlines** (the user's price). One pilot's buy is enough for that pilot to see everything: sharing costs nobody a part, so nobody waits for the others to buy.

**Whose ground is whose (A).** Ground that only the crew explored has slanted lines over it, in every view, and `your crew's` after its name under the pointer. Zoomed out, where a block is under three pixels, it is coloured through and through. The hints under the map name the lines, or the colour, at every window size and zoom. The hint says `Stripes, dashes: crew's`. A tunnel off the cut that only the crew knows has a dashed outline in the crew's colour, and its line under the pointer says `your crew's` too. What the player explored too is drawn as theirs. Where a mate dug through rock the player remembers, the mate's tunnel shows. The map does not say whose of the crew a tunnel is.

**Where they are (A).** Each crewmate in play is a small figure with their name over or under them, clear of the tunnel they dig, solid in the cut or level shown, else hollow with how far off: `Riggs, 45 M DOWN`. It moves twice a second. One who is offline has no figure, and their ground stays. A right click on a figure marks where they are.

**Shared waypoints (A).** A waypoint is private. SHARE on its own screen shows it to the crew, and SHARED takes it back. Mates with the crew map see it on the map, in the list and in the world as `Gold vein, by Riggs`. The owner's row in the list says `shared`. HIDE hides it from the one who presses it. KEEP takes a copy into the player's own list, to track, rename or keep when the original goes. It hides the original from them and reads KEPT after.

**Leaving.** Who leaves the charter or is removed keeps their own map and their own waypoints. The crew loses sight of both within seconds, and they of the crew's. Whoever had looked at that ground since logging in is told once in chat, whatever layer they look at then (`Riggs's ground and waypoints are off your map.`).

**A pilot alone (A).** With nobody else on the charter the part shows nothing new. The terminal still sells it, but the first press only says so, and the second buys.

**Trade-offs.** It costs as much as a geophone and tells nothing that nobody in the crew has seen: no creatures, no other charters, no teleport, and not a mate's wreck.

**Knobs.** `UpgradeTuning` (the price), `CrewFeed` (what goes out in a tick, how long changes are gathered), `theme/scanner.json` `mapCrew…` (the colour, the lines and their spacing). Storage, traffic and their limits: [ADR 0237](../adr/0237-a-crews-maps-are-laid-over-each-other-as-they-are-sent-and-never-stored-together.md). Guards: `CrewMapTest`, `CrewWaypointTest`, `CrewMapClientTest`.

## The map x-ray (#2292, user decision and A)

**Problem.** Three flat views show a mine a cut at a time. Which shaft passes which cave, and what lies between two tunnels, the player has to put together in their head.

**The ladder.**
1. **By hand.** The three linked views of Map above and one crosshair.
2. **Map x-ray, $50,000, over Map above** (the user's price, a first guess). The top of the scanner's path. It does not need Map outlines or the crew map (A): a pilot alone has no use for the latter.

**The view.** X, or the button over the large view, swaps its flat view for the mine in 3D, and back; 1, 2 and 3 go back too. Own tunnels are solid green, the crew's orange, lava red. Caves are a pale blue veil that tunnels show through. Ore is a square, gas a soft round mark, a find a diamond. The known ground is a faint shell, and dark is what nobody has explored. The pod, crewmates and waypoints have the marks they have on the flat views. For depth and direction (A) a post goes through the pod with depths on it, the pod's label has its own, sea level is an outline over the known ground with an N on its north side, and the title says which way the view faces.

**The controls (A).** As the flat views': drag pans, scroll zooms to the pointer, a click moves the crosshair to what is seen there, right-click marks a waypoint, C goes to the pod. L, Up, Down, PgUp and PgDn move the crosshair and the small views, and not the 3D view. The map opens in 3D, turned as it was left, until the game closes. Only the right-drag, which turns the view, is new; a right-click that moves under 3 pixels still marks.

**Which ore shows (A).** O, or its button: all, only what lies within about 8 M of open space (the first choice), or none. Gas and finds show with each. From afar ore and gas fade, so that the tunnels read; a find shows from any distance. The pointer names no ore that is not shown. The choice stays for the next visit.

**The scan's marks (A).** A find in the scan and what the fossil sensor hears stand at their true places, and a find past the scan is an arrow at the scan's edge. A gap under the pod is the two edges of its column, with a bar where its floor was found. The vault is not in 3D: how far to the side it lies is not known, so no place there would be true. While the scanner points at one, a line says to look at the flat map, and X then shows the scan's own view. A cut the player has set, in 3D or on a flat map, stays: the line then says C first, then X, as C puts the cut back at the pod.

**Trade-offs.** It shows nothing that the flat views do not know, and of the live scan only its marks.

**Knobs.** `UpgradeTuning` (the price), `XrayOre.FIRST`, `theme/xray.json` (colours, brightness, the widths at which marks and shell fade). How it is drawn and what it costs: [ADR 0249](../adr/0249-the-mine-in-3d-is-static-buffers-built-off-the-render-thread-and-nothing-in-it-is-sorted.md). Guards: `XrayShapeTest`, `XrayModelClientTest`, `XrayViewClientTest`, `XrayKeepsUpClientTest`, `XrayScanMarksClientTest`.

## Crafted first-tier parts (#536, A)

**Problem.** The user decided on 2026-10-12 that every first-tier pod part is crafted, not bought, as the scanner's is ([above](#the-crafted-scanner-483-a)). A Mole's drill, hull, engine, tank, radiator and bay are tier 0 stock parts, and the lights, hopper, liner, sounder, brace and heat shield have none; tier 1 of each was a purchase ($100 to $750). Crafting must not make the opening noticeably cheaper or slower by accident.

**The ladder.**
1. **By hand: crafted.** A unit for each track, from salvage metal and, for the hazard answers, ore withdrawn from the pod's cargo at the ore processor (`recipe/<track>_unit.json`), fitted by using it on the player's own charter's pod ([ADR 0053](../adr/0053-tier-1-of-every-pod-part-is-a-crafted-unit-fitted-by-use-like-the-scanners.md)). The part is a tier 1 `part_<track>`, stamped and numbered like a bought one.
2. **The pod: bought.** Tier 2 and up are purchases at the upgrade terminal, at the prices they had. Tier 2 of every track is sold only over the crafted tier 1 (#1610; until then only the scanner needed it), and trades it in ([below](#the-upgrade-terminals-tier-rules-1672-1610-1661-user-decisions-and-a)). The terminal shows no row for the crafted tier (#1440): for each track it says what the part does, what is fitted and what the next tier gains, from the stats the track moves (`UpgradeStat`), and a track with no unit fitted, or crafted only, shows a line naming the unit that opens its recipe.
3. **Mastery.** Unchanged: a later chassis' higher cap makes the tier 1 and 2 parts a cheaper spare pod's.

**The recipes** (I iron ingot, C copper ingot, R redstone, B block of copper, nine ingots at a bench; N Ironium, Z Bronzium, S Silverium, G Goldium). Metal is the yard's: scrap melts to ingots, and redstone is a crate's. Ore is the dig's: the pod brings it up in its cargo.

| Unit | Grid | Materials | Why |
|---|---|---|---|
| Fuel tank | `ICI` `I I` `III` | 7 iron, 1 copper | A can: a ring of iron round a copper valve |
| Drill | `III` `ICI` ` R ` | 5 iron, 1 copper, 1 redstone | A cutter head on a copper shaft with a spark |
| Cargo bay | `III` `I I` `I I` | 7 iron | An open box: iron and nothing else |
| Hull | `III` `ICI` `I I` | 7 iron, 1 copper | Plate with a copper weld |
| Engine | `IRI` `ICI` ` R ` | 4 iron, 1 copper, 2 redstone | A rotor with its coil: the redstone-heavy one |
| Radiator | `CBC` `CRC` `CCC` | 16 copper (a block and 7 ingots), 1 redstone | Copper fins: the heat part, dear as its old $500 |
| Lights | ` Z ` `CRC` ` C ` | 1 Bronzium, 3 copper, 1 redstone | A lamp: ore for the glow, copper for the wiring (layer 1) |
| Spoil hopper | `N N` `C C` | 2 Ironium, 2 copper | A funnel of the rock it keeps (layer 1) |
| Breach brace | `ZCZ` ` Z ` | 3 Bronzium, 1 copper | A strut of the cheap ore the brace burns (layer 1, the crust) |
| Seep sounder | `ZCZ` `CRC` `ZNZ` | 4 Bronzium, 1 Ironium, 3 copper, 1 redstone | A listening ring (layer 1) |
| Liner | `SSS` `ZCZ` ` Z ` | 3 Silverium, 3 Bronzium, 1 copper | Rings of the layer 2 ore (layer 2, upper levels) |
| Heat shield | `GSG` `CSC` | 2 Goldium, 2 Silverium, 2 copper | The dear ore for the one part that stands in lava (layer 2, upper levels) |

**Where the ore comes from.** From the pod's cargo, through the ore processor's WITHDRAW ORE (below). The ore is the run's ordinary haul: the pilot digs as always, and keeps what a unit needs instead of selling it. A Bronzium kept is $60 not sold. (The first build of this section had the pilot break the ore out of the rock by hand beside the shaft; layer 2 rock cannot be broken by hand at all, SPEC section 9, and it asked the pilot to leave the pod for a chore, so the ore now comes the way all ore does.) A layer 1 block is Ironium at 2 percent and Bronzium at 2.4, Silverium at 0.5 and Goldium at 0.1; a layer 2 upper levels block is Silverium at 1.6 and Goldium at 0.3. So the lights, hopper, brace and sounder (layer 1 ores) come first, and the liner and heat shield wait for the layer 2 dig, where their hazard is. The hazard units' metal is copper and redstone, which the crates give beyond the iron the first six use, so they add almost no crates.

**WITHDRAW ORE.** One more action on the ore processor, beside MAKE SLAG BRICK ([#363](#liner-bricks-363-a)) and PRESS CRATE: no money changes hands, it works on every pod the charter may use that is parked at the processor, and the server decides.
- *The screen.* The button WITHDRAW ORE swaps the sheet for a list of the ores the parked pods hold, one row each (name and count in cargo) with three buttons: TAKE ONE, TAKE TEN, TAKE ALL. BACK returns to the sheet. The list scrolls (`ScrollList`) when it is longer than the window.
- *The action.* `deepcharter:withdraw_ore` with the ore (the path of its item id) and a count of at least 1. It takes what the cargo of the parked pods holds and the pack has room for, whichever is least, from the pods in order, and shrinks a cargo entry in place (`PodCargo.take`, which keeps the entry's mass in proportion). The ore goes to the pack. The account is not paid and no other ore is touched.
- *Refusals* (each leaves the cargo, the pack and the account as they were): the request is not an ore or the count is under 1 (`bad_withdrawal`); no pod the charter may use is parked here, which also covers another charter's pod (`no_pod`); the parked pods' cargo cannot be read (`unreadable_cargo`; an unreadable pod is skipped when another is readable); the parked pods hold none of that ore (`no_ore_in_cargo`); the pack has no room for it (`no_room_for_ore`). A player on no charter is refused by the terminal.
- *State.* None: it only moves items out of an existing store, so cargo and pod saves are unchanged and no version moves.

**What a new pilot builds first.** The kit (the terminals' parts and the Mole's four, 12.3 minutes) and the scanner come first, as before, and the first run of a stock Mole needs no unit. Then, by what each adds to a layer 1 run of a stock Mole (115 dollars net, 16 slabs): the **fuel tank** (24 slabs, $173), the **drill** (22 slabs, $162), the **cargo bay** (nothing alone, because the stock bay's 7 slots hold a stock run's ore; with the tank and drill, 32 slabs and $235), then the **hull** for the depth, the **engine** for the weight, and the lights, **spoil hopper** and **brace** with the layer 1 hazards they answer. The **sounder**, **liner**, **heat shield** and **radiator** come with layer 2. The terminal's first purchase is a tier 2 part over any of them.

**Measured.** By `FirstTierPartsCostTest`, from the shipped recipe files, the real crate loot table (1,500 starts), the ore values and `EarlyRunModel`. A run of a stock Mole is 71 seconds ((A) 26 seconds of bore, drive and climb by the model, and 45 seconds of walk to the pump and the processor, boarding, fuel and sale), so a $200 part took 2.1 minutes of runs and a $500 one 5.1. A run of a Mole with tier 2 parts in layer 2, where the sounder, liner and heat shield were priced, earns more in about as long. Ore counts at the run's rate, as the sales it forgoes: the ore is the run's ordinary haul, so a unit's ore costs the sale given up and nothing more. The withdrawal itself takes a few clicks and no model time. The minutes below are unchanged by the move from hand-mined to withdrawn ore, because the first build already priced the ore this way and left the mining out of the time.

| Unit | Minutes to make | Of which ore | Its old price | The old price's minutes | Share |
|---|---|---|---|---|---|
| Fuel tank | 1.9 | none | $200 | 2.1 | 0.92 |
| Drill | 1.4 | none | $200 | 2.1 | 0.69 |
| Cargo bay | 1.7 | none | $200 | 2.1 | 0.83 |
| Hull | 1.9 | none | $200 | 2.1 | 0.92 |
| Engine | 1.2 | none | $200 | 2.1 | 0.59 |
| Radiator | 3.8 | none | $500 | 5.1 | 0.73 |
| Lights | 1.4 | 0.6 ($60) | $125 | 1.3 | 1.10 |
| Spoil hopper | 1.2 | 0.6 ($60) | $100 | 1.0 | 1.14 |
| Breach brace | 2.2 | 1.8 ($180) | $200 | 2.1 | 1.07 |
| Seep sounder | 2.5 | 1.7 ($270) | $400 | 2.5 | 0.99 |
| Liner | 3.4 | 3.0 ($480) | $500 | 3.1 | 1.07 |
| Heat shield | 4.9 | 4.4 ($700) | $750 | 4.7 | 1.05 |
| Console (#502) | 1.9 | 1.2 ($120) | $200 | 2.1 | 0.92 |

| The opening | Before (bought) | After (crafted) |
|---|---|---|
| The kit, then the first full layer 1 run of a stock Mole | 12.3 minutes, then 71 seconds, $115 | The same: no unit is needed for it |
| The first six tier 1 parts | 8 runs, 10.9 minutes, **$1,500 spent** (the runs speed up as parts come in) | 11.9 minutes of crates, furnace and bench, **$0 spent** (10.7 if the kit's leftover metal is counted); 1.09 of the minutes of buying |
| Crates for the kit and all thirteen units | 30.6 mean, 37 at the 90th percentile (the kit) | 61.5 mean, 69 at the 90th percentile, of the 160 crates a 12-chunk survey holds |
| A whole layer 1 bore by the bore bot (`DEEPCHARTER_LAVA_BORES=12`) | 6,306 pod ticks (5.3 minutes) and 10 tanks per bore of a stock Mole | Unchanged: the bot's pod and its parts are the same; the units only change how a part arrives |

The first six crafted take 1.09 of the minutes the six bought took, inside the 0.75 to 1.25 the test allows, and each of the thirteen is inside 0.5 to 1.5 of its own old price's minutes. The money moves, not the time: a charter spends no dollars on a first-tier part, so its first sales buy tier 2. The hazard units cost ore a pilot would have sold, $1,870 of it for all seven.

How soon the ore is in the cargo is a second guard: the expected haul of the zone where each hazard bites (`FirstTierPartsCostTest`), at the pace of the runs the unit was priced against. The runs below are the runs to haul the rarest ore of the recipe; the pilot sells the rest as always.

| Unit | Rarest ore asked | Runs to haul it | Zone |
|---|---|---|---|
| Lights | 1 Bronzium | 0.9 | Topsoil Claims |
| Spoil hopper | 2 Ironium | 2.2 | Topsoil Claims |
| Breach brace | 3 Bronzium | 2.8 | Deep Claim |
| Seep sounder | 4 Bronzium | 3.7 | Stone Benches |
| Liner | 3 Bronzium and 3 Silverium | 2.2 | Upper Levels |
| Heat shield | 2 Goldium | 7.0 | Upper Levels |
| Console | 2 Bronzium | 1.9 | Topsoil Claims |

The heat shield's Goldium is the slow one: the sales forgone are 4.4 minutes of runs, but the ore turns up over about seven layer 2 runs, and the pilot earns on those runs as always.

**Knobs.** `recipe/<track>_unit.json` (the materials); `TierRefusal.of` (the tier rules); `UpgradeTuning` (tier 1 prices 0, tier 2 from $375). The guards: `FirstTierPartsCostTest` (the recipes' ingredients, that each ore lies in its hazard's zone and is in the haul of at most 8 runs of it, the crates for the whole set, the minutes against the old prices), `OreProcessorTest` (the withdrawal and its refusals), `OreProcessorClientTest` (the list and its layout), `PartFittingTest`, `UpgradeTerminalTest`, and `EconomyAffordabilityTest`'s tier 2 bands.

**No part has a money route past its unit.** Since #1610 tier 2 is sold only over the crafted tier 1, so a charter crafts every track's unit before it buys anything on that track. (Until then a charter could skip a unit and buy tier 2, at $375 for the lights, $1,000 for the sounder and the liner.) Tier 1 is crafted for every part by the user's decision (2026-10-12), so this stays. What makes it fair is WITHDRAW ORE: the unit's ore is the run's own haul, kept instead of sold, so the crafted route costs the sales it forgoes, 0.99 to 1.14 of the minutes the old price took, and it needs no new chore. A charter that wants the part sooner can sell nothing and craft the moment the ore is in the cargo.

**Economy impact.** The default is **easier** on the dollars (about $1,500 not spent on the first six, and every hazard answer's old price too) and **harder** on the bootstrap and the dig (about 30 more crates, 12 minutes, for the first six, and ore kept out of the sales for the hazard units). None before the first run. The early-game column of `EconomyAffordabilityTest` is now "every tier 1 costs no money"; the radiator's first purchase is its tier 2, $1,250, four layer 2 runs. The unpacked column is unchanged: no part is needed to start.

**Open questions.**
- Should a unit be reclaimable from a pod, to move it to a spare? Not today: a tier 2 purchase trades in the part it replaces (#1661), and Move Parts at the hangar carries the parts to a bigger chassis ([below](#moving-parts-to-a-bigger-chassis-1681-a)).
- A second charter breaks the same shared crates, so salvage thins with the crew; the press (#470) renews it. Watch the 160-crate survey.
- Breaking layer 1 ore by hand still works (it is vanilla), but nothing asks for it. Is the withdrawal too easy a way to keep ore, so that a pilot never sells the good ore? The price of a unit is the sale given up, so keeping is not free; watch the account at the milestone demo.

## The deepest point (#476)

A charter's deepest point is the greatest depth any online member in survival or adventure has stood at on the surface or in a layer, read once a second with `Depth.of` (the HUD's depth). `/deepcharter charter info` prints it in metres, like the HUD.

## Densestone and the straight shaft (#509, A)

Densestone was called Company Rock until #1607; ADRs keep the old name, and the block id and code keep `company_rock`.

**Problem.** Densestone is the one block the drill refuses ([ADR 0015](../adr/0015-zones-are-filled-block-by-block-from-the-originals-rows.md)). A Mole's 2 x 2 bore meets it in about 1 slab in 13 in Stone Benches and 1 in 10 in Deep Claim, so a straight shaft is one in ten thousand and the only answer is the bot's: step two blocks aside and drill on. That costs fuel and time, breaks the shaft the charter would like to keep as a highway, and sends the pod into the next pocket of gas. The user (2026-10-11) asked for the rock to be destroyable and for a straight shaft to be possible with enough purchases. Motherload cleared rocks with dynamite and C4, and the Company sells you the means to break its own rock ([ADR 0050](../adr/0050-company-rock-can-be-blasted-and-the-drill-still-refuses-it.md)).

**The ladder.**
1. **The blasting charge** (built, this section): $60 ($40 before [#1458](#explosive-tiers-1458-a)), set from the seat on the slab under the pod, a 3 second fuse, clears Densestone and natural rock in the bore square, 4 slab rows deep (2 before #1458). The pilot climbs clear or takes the hull hit.
2. **The shaped charge** (built, [#526](https://github.com/pkeppeler/deepcharter/issues/526), [ADR 0052](../adr/0052-the-prospectors-best-drill-bites-company-rock-and-a-shaped-charge-clears-a-column.md)): $160 ($100 before #1458), sold at the repair station. The same set-up, fuse, reach and damage as rung 1, and a directed blast: in each column of the bore square it clears the Densestone from the slab under the pod down to the first block that is not Densestone, at most 12 rows (8 before #1458). It costs more than two blasting charges ($120) and less than three ($180), and one climb and one fuse replace them in a thick stretch. See [The shaped charge](#the-shaped-charge-526-a).
3. **A drill that bites** (built, #526, ADR 0052): the drill at tier 3 or more, as the chassis' cap leaves it (a Prospector's best; a Mole never), bores Densestone slowly. It takes ten times as long as stone, burns three times the fuel and heats the hull. It needs no consumables, so a pilot who digs a lot stops buying charges; a pilot who needs one slab, or flies a Mole, buys a charge. See [The drill that bites](#the-drill-that-bites-526-a).

**The mechanic (rung 1).**
- **Where it is sold.** The Company Store, with dynamite and plastic explosives (#2205; the repair station before). Dynamite and plastic still skip Densestone (they are the answer to stone and gas); the charge is the one thing that does not.
- **Setting it.** A right click with the charge in hand, while piloting a pod that rests on the ground (`PodCharge.set`). In the air it drops instead and goes off where it lands ([#1644](#explosives-without-a-resting-pod-dropped-in-flight-and-set-by-hand-1644-1656-a)). It is refused, and kept, when a charge is already burning, when the hull is no more than the blast's damage plus the hard landing of the drop to the bottom of the hole it opens (a charge is never a suicide button; before [#1458](#explosive-tiers-1458-a) it counted the blast alone), or when no Densestone is in the blast: dynamite is the tool for plain rock. The guard is for a pod left sitting on its charge, which takes the whole blast and then falls into the hole with no rotor; a pilot who holds the rotor hovers clear of both. It reads the drop as `HardLanding` would land it, with the pod's own landing stats (`PodCharge.wreckingHull`): a blasting charge drops the pod its full depth, 4 rows, which lands at 0.717 blocks a tick, just over the hard-landing speed, and costs 1.20 (hard landings cost 70 a block a tick over the threshold), so the guard is 21.20. A shaped charge drops it its deepest column run, up to 12 rows, which lands at 1.195 and costs 34.65, so the guard over a full column is 54.65; a run of 3 rows or less lands under the hard-landing speed and costs nothing. Before #1593 the ground cushion of #1432 braked these drops, and the guards were 20 and 30.19. Loose ore in the riders' packs rattles a hard landing (1 hull an ore), so the guard counts it whenever the drop itself does damage ([#1686](https://github.com/pkeppeler/deepcharter/issues/1686)): with 3 loose ore the blasting charge's guard is 24.20, and the refusal says the pack ore is part of the cost and to rack it (`charge_hull_low_loose`).
- **The blast volume** is the bore square (2 x 2 for a Mole) under the pod's feet, `chargeDepth` rows deep (2 here, 4 since [#1458](#explosive-tiers-1458-a)). A margin of 1 was built first and measured worse: the 4 x 4 chamber it opens is more air for the liner to ring (rack ran dry in 61 bores of 100 against 6 with no margin, below).
- **What goes.** Blocks of `deepcharter:undiggable` (Densestone) and `deepcharter:natural_rock` (stone, deepslate, tuff, ores and gas pockets), and only in loaded chunks and under the ceiling row. Spared: slag bricks, lining, liner rings, any structure or build, the breach crust, bedrock, every fluid. A gas pocket in the volume goes with the blast and vents no more (the same rule as a pocket in a gas blast, so a charge is also a safe way to clear a pocket the pilot knows of). Lava is not touched, and the hole lets it flow in as a bore does. Ore in the volume is destroyed, not collected: the cost of the rule that a blast does not gather (dynamite does the same).
- **Hurts the pod too close.** A pod within `chargeReach` (3 blocks) of the volume takes `chargeDamage` (20 hull) times its share of the way in: 20 for a pod that sat on the blast, 10 for one 1.5 blocks away, none beyond 3. Every pod in reach takes it, the setter's too, and another charter's (the risk of a shared shaft); a wreck takes nothing. The action bar warns "Charge set under the pod: CLIMB 3 blocks clear" when the charge is set (#1613). The seated pilot is shielded, as from lava (#288).
- **Feedback.** The action bar counts the fuse down once a second ("Charge: blast in 3 s"), the joints of the Densestone the blast will clear widen and glow hotter in two steps, a third and two thirds of the way through the fuse (#539, [ADR 0056](../adr/0056-company-rock-has-a-host-state-and-a-crack-state-so-its-look-follows-its-layer-and-a-blast.md): a state, no block entity; they close again if no blast follows), flames and smoke rise from the slab every fourth tick, the fuse sound is dynamite's primed sound and the blast is the plastic explosives' (no new audio). The fuse lives on the pod and is not saved: a pod that unloads before the blast loses its charge.
- **Sideways (#1613, [ADR 0121](../adr/0121-a-charge-is-set-on-the-face-ahead-of-the-pod-as-well-as-under-it.md), A).** A pod boring sideways into a Densestone band had to go round or down. Now, when the pod's next sideways slab holds Densestone, the same right click sets the charge on that face, even with Densestone under the pod too: the pilot aims with the facing. The pod must be square to the compass (within `alignDegrees` of its nearest compass direction); off it, the charge is refused with "Face N, E, S or W to blast ahead; leave the wall to blast down", never quietly set under the pod. In a bore the grid has already squared the pod. With no Densestone ahead, the charge goes under the pod as before. The blasting charge clears the bore's face, 2 x 3 for a Mole, `chargeSideDepth` (2) slabs along the facing, by the same tags; the shaped charge clears Densestone along the facing to the first other block, at most `shapedSideDepth` (8) slabs (it stays at 8, not the 12 of the downward run: a sideways run is a tunnel, and a tunnel of 12 slabs for one charge leaves nothing to bore). The pod stands at the face, so the way out is backing away: out of `chargeReach` in the fuse spares the hull, and the bar says "Charge set ahead: BACK AWAY 3 blocks, blast in 3 s" (under the pod: "CLIMB 3 blocks clear"). The hull guard counts the blast alone (nothing drops), and its refusal says so. The refusals hold: lava at the end of a shaped run, no Densestone on the face or under the pod. Lining, bricks, structures, bedrock, crust and fluids stay. The blast is computed from a `ChargeSite` (volume and facing) that `ChargeSite.forPod` picks, not from the pod, so a charge dropped from flight (#1644) or set by hand (#1656) only builds a site. The handbook's controls page "The Mole: blasting" teaches it. Tests: `SidewaysChargeTest`. Knobs: `RepairTuning` `chargeSideDepth`, `shapedSideDepth`; the spec sheet shows CLEARS BELOW and CLEARS AHEAD.
- **The way out is the rotor.** A pod climbs by its rotor, and the rotor's lift is the engine power less the bay's mass, so a pod with a light bay clears the reach in about a second and a pod with a full bay of heavy ore barely moves in 3 seconds. That is the trade-off: sell or jettison before you blast, or pay hull. The measurements below hold the bot to a bot's skill: it holds the rotor and never jettisons.

**Trade-offs.** $40 a charge ($60 since [#1458](#explosive-tiers-1458-a)), a 3 second stop with the rotor held (fuel), and hull for a pod that is slow to leave. The default build is no harder than on main: the charge is a new purchase and changes nothing for a pod without it. Steering round the rock stays free, and costs a ragged shaft.

**Tuning knobs.** `RepairTuning` `chargeFuseTicks` (60), `chargeDepth` (2; 4 since #1458), `chargeDamage` (20), `chargeReach` (3). The price: `Consumable.BLASTING_CHARGE` ($40; $60 since #1458), held by `EconomyAffordabilityTest` to a quarter to one stock layer 1 run ($115), and a straight layer 1 shaft (5.4 refused slabs counted from the zone tables, $217) to at most two (three since [#1458](#explosive-tiers-1458-a)). Skins: the item icon (`item/blasting_charge`), its lang keys, the three refusal messages.

### Blasting charges vs. a straight shaft: measured

#509. Stale since #1458: these runs are of the build of #509, at $40 and 2 rows. The current ones are in [Explosive tiers](#explosive-tiers-1458-a). `LavaBoreTest`, `DEEPCHARTER_LAVA_BORES=100`, seed 0, braking on, the bot that never reacts to lava, gas `ignore` (the sounder column steps round gas as the bot of #442 does). Switch: `DEEPCHARTER_LAVA_BORES_CHARGES=1` (the bot sets a real blasting charge through the item's use path whenever Densestone refuses the slab under it, holds the rotor to hover clear, drills on after the blast; a bot without the switch sidesteps). The runs are deterministic. Every run now prints a `straight shafts` line.

| 100 bores | Sidestep (main) | Charges | Liner 2 + sounder 2, rack 24, sidestep | Liner 2 + sounder 2, rack 24, charges |
|---|---|---|---|---|
| Never left their column | 0 | **100** | 0 | 8 |
| Never stepped aside from a refused slab | 0 | **100** | 0 | **100** |
| Charges a bore (p10 / p50 / p90) | 0 | 5.3 (3 / 5 / 8) | 0 | 8.9 (5 / 9 / 12) |
| Cost a bore | $0 | $211 | $0 | $357 |
| Reached layer 2 | 0 | 0 | 51 | **77** |
| Died | 100 | 100 | 48 | 23 |
| of them, in lava | 98 | 98 | 22 | 11 |
| Hull lost to charges a bore | 0 | 2.2 | 0 | 42.2 |
| Deaths whose last loss was a charge | 0 | 0 | 0 | 3 |
| Sidesteps a bore | 6.1 | 0.0 | 13.3 | 2.5 |
| Fuel tanks a bore | 10.0 | 8.4 | 20.8 | 17.4 |
| Pod ticks a bore | 6,211 | 5,378 | 13,008 | 11,110 |
| Liner rack ran dry | n/a | n/a | 10 | 6 |

**Reading.**
- **A charge makes the shaft straight.** Without a liner every bore stays in its column and no bore steps aside from a refused slab: 5.3 charges, $211, about 1.8 stock layer 1 runs. The counted figure from the zone tables is 5.4 slabs, so one charge answers one refused slab, as designed (measured 5.3 charges, counted 5.4) (`EconomyAffordabilityTest` holds a straight shaft to at most two stock runs).
- **A straight shaft is faster and thriftier on fuel than the detour:** 5,378 pod ticks against 6,211, and 8.4 tanks against 10.0, because the bot no longer climbs out of a side step and re-bores.
- **A straight shaft is what the liner wants.** With the liner and the tier 2 sounder (the pick of #442) the bot reaches layer 2 in 77 bores of 100 against 51: the sidestepping bot of that column (13.3 steps a bore) leaves the lined column, so it re-lines it and bores into the pockets and the lava beside it, and 22 of its 48 deaths are in lava against 11 of 23. Only 8 of those bores never left their column, though none stepped aside from a refused slab: the sounder bot still steps aside from gas, as on main, and a charge could clear the pocket instead (not built, see below).
- **Lava still ends the stock Mole.** Without a liner every bore dies, 98 in lava, as on main. A charge does not touch the lava ladder.
- **The loaded pod pays.** The liner and rack weigh the pod down, and the bot never jettisons ore, so its rotor lifts it 2 blocks in the fuse and the charge costs it 42 hull a bore (4.7 a charge) and 3 deaths. The bot without a liner has a lighter pod and loses 2.2. A pilot who sells before blasting loses nothing.
- **The first builds had a margin of 1** (a 4 x 4 blast). With the liner column, 20 hull within 3 blocks reached layer 2 in 31 bores with the rack dry in 61: the wider chamber is more air to ring. Margin 0 is the pick.

**The pick (A).** $40, fuse 60 ticks, 2 rows deep, no margin, 20 hull within 3 blocks. How it got there, on the liner column (reached layer 2 / hull lost to charges a bore):
- 40 hull within 6 blocks, margin 1: 8 / 79.1, and 42 deaths whose last loss was a charge. A loaded pod cannot climb 6 blocks in 3 seconds.
- 30 hull within 3 blocks, margin 1: 20 / 53.6.
- 20 hull within 3 blocks, margin 1: 31 / 36.9. An 80 tick fuse was tried at 30 hull and made no difference: a loaded pod's lift, not time, is the limit.
- 20 hull within 3 blocks, margin 0: 77 / 42.2. The pick.

The price was not run at $60: counted from the zone tables, 5.4 charges at $60 are 2.8 stock layer 1 runs and break the guard of two.

**Open questions.**
- **Gas.** A charge clears a pocket without hurting the pod. Should the sounder bot blast the pockets it hears, in place of stepping aside? It would make the sounder a reason to buy charges, and a straight shaft a whole-column promise. Not built: it changes the gas ladder (#368, #373), which has its own numbers.
- **Sideways.** Built in #1613 (see Setting it above): both charges take the pod's facing.
- **Jettison.** A pilot who must hover could drop ore first (the cargo jettison exists). The bot never does, so the loaded-pod figure above is a bound.
- **The look.** The Densestone look is its own round ([#503](https://github.com/pkeppeler/deepcharter/issues/503), PR #523); it should read as blastable. Not touched here.

## HUD signal decay (#502, A)

**Problem.** The Ribbon ([#247](https://github.com/pkeppeler/deepcharter/issues/247)) tells the pilot everything: gauges, lamps, the scanner, a plate of warnings. The deep should take some of that away. The user's brief (2026-10-11): near the bottom of a layer the HUD fails at random, more often the deeper the pod goes, until near the floor it blinks off and the pilot flies blind, until they upgrade the console. It must feel like something down there is on the line, never like a bug, and a pilot who dies must still learn why.

**What it is.** A pure function of three synced facts, so nothing is sent and a test reads what the client draws: the layer, the pod's slabs over the layer's floor (`PodFootprint.feetY - minY`) and its console part. `SignalDecay.intensity` is 0 from the *onset* up, 1 in the *blackout band* at the floor, and a straight line between. Whether an instrument fails in a given cell of time is a second pure function of that intensity, the pod's seed (its UUID) and the cell (game tick / `decayCellTicks`), so every pilot of a pod sees the same glitch at the same tick and a test pins it. The decay only hides information: the drill, the brace, the liner and the hull behave as they do above it.

| Layer | Onset (slabs over the floor) | Blackout (and under) | Share of the layer in the band |
|---|---|---|---|
| 1 (192 tall) | 36 | 6 | 18.8% |
| 2 (256 tall) | 56 | 8 | 21.9% |
| 3 and deeper (the last row repeats) | 72 | 10 | |

**What fails, in order.** Each instrument has a threshold on the intensity. Over it, the instrument is faulty in a share of cells that grows from 0 at the threshold to 0.75 just under 1; half the faults are a *jump* (a false reading) and half a *drop-out* (dark); in the blackout every instrument is dark in every cell.

| Order | Instrument | Threshold | Layer 1 stock: starts failing at (slabs over the floor) | What a fault looks like |
|---|---|---|---|---|
| 1 | Scanner | 0 | 36 | Static all the time, in proportion to the decay (at most 70% of full); a jump is full static with torn bands; a drop-out is a dark window |
| 2 | Heat gauge | 0.2 | 30 | Bar and its value under the title (#1625) read a false value, or go dark; the title stays |
| 3 | Depth gauge, and the altimeter | 0.35 | 25 | As above; the altimeter's digits change, or it goes |
| 4 | Cargo gauge | 0.38 | 24 | As above |
| 5 | Fuel gauge | 0.42 | 23 | As above |
| 6 | Plate (the bay's count and every warning line) | 0.45 | 22 | A jump changes its digits; a drop-out replaces it with one line: `SIGNAL FAILING`, or in the blackout `NO SIGNAL  SOMETHING IS ON THE LINE` |
| 7 | Fuel lamp and alert lamp | 0.65 | 16 | A jump lights them or not at random; a drop-out puts them out |
| 8 | Hull gauge | 0.85 | 10 | As the other gauges |
| | Blackout | 1 | 6 | Everything above, dark |

**What never fails (the fair channels).** A pilot who dies in the dark must see why.
- **The hull lamp and the burning lamp** always show the pod's real state. They are what is killing the pilot now. The decay never faults them.
- **The tag.** A dark plate is not blank: it is a one-line tag, so the pilot knows the instruments are being taken and not that the game broke.
- **The hull alarm.** `alarm.hull_critical` sounds whenever the hull is at or under the low fraction, in the decay or not (#1664, `HullAlarm`); the decay never silences it. It plays over the drill and over every other warning (#2448).
- **Lore, in the handbook** ("Staying Safe", page 3) says what the pilot will see and what stays true.
- The bezel of the scanner and the band of the ribbon are the cab's, not the signal's: they are drawn through every fault.

**Audio.** `pod.signal_crackle`, a click on the line, with a gap that shrinks from 70 ticks at the onset to 12 at the blackout (the gap varies by the same hash from crackle to crackle, between half and one and a half intervals), louder and higher with depth; `pod.signal_lost`, the line's tone running down and a relay dropping, once as the cab goes dark. Both are ours since #2448; their lines in `tools/audio-pack-map.txt` name existing extracted files (`1971_clink`, `2006_lava`) for the private audio pack. All timings (cell length, crackle gaps, alarm gap) are theme data in `cockpit.json` (`decay*`), so a resource pack restyles the glitch.

**The console part.** A track of its own, `console`. Tier 0 is the console every pod ships with. Its tier value is the share of both distances that is left:

| Tier | Price | Share left | Layer 1 onset / blackout | Layer 2 onset / blackout | Priced as |
|---|---|---|---|---|---|
| 0 (stock) | 0 | 1 | 36 / 6 | 56 / 8 | |
| 1 | crafted | 0.6 | 21.6 / 3.6 | 33.6 / 4.8 | a crafted unit like every tier 1 part ([#536](#crafted-first-tier-parts-536-a)): 2 Bronzium, 2 copper ingots and 2 redstone, 1.9 minutes against the 2.1 minutes of the old $200 (`FirstTierPartsCostTest`, share 0.92) |
| 2 | $500 | 0.3 | 10.8 / 1.8 | 16.8 / 2.4 | two layer 2 runs of a Mole with tier 2 parts ($348 a run) |
| 3 | $1,250 | 0 | immune | immune | four layer 2 runs |

A Mole's cap is 2 and a Prospector's 3, so only a Prospector can be immune: the Mole's best console still has its last slab or two. That is the ladder's third rung ("mastery is a later chassis"), and it is deliberate: the top of the track is a reason to own the bigger pod.

**Ladder.** By hand: the pilot learns the band and fills the hull before the dive (the brace, nanobots), reading the crust warning while the plate is still true (16 slabs out; the plate starts to fail 22 slabs out, so the dive that wants the warning needs a console or a lucky cell). Then the console, which moves the band down the layer. Mastery: the Prospector's immune tier.

**Trade-offs.** Tier 1 costs a unit's ore and metal and tiers 2 and 3 cost money, and nothing else (no cargo slot, no weight); it is the one pod part that buys back information and not a number. The decay costs the pilot the readouts a careful dive needs: the sounder's line, the brace's prompt, the crust warning, the thermal scanner's lava.

**Measured: the bore bot.** `LavaBoreTest`, `DEEPCHARTER_LAVA_BORES=100`, seed 0, tier 2 seep sounder, liner 2, rack 24, braking on, a pilot that never reacts to lava. New switches: `DEEPCHARTER_LAVA_BORES_CONSOLE=<tier>` (the pod carries that console and the bot reads the plate and the scanner only on ticks the decay leaves them true; 0 is the stock console) and `DEEPCHARTER_LAVA_BORES_HEED=1` (a pilot with no brace turns back, alive, when the plate shows the crust warning). What the bot reads: the sounder's line (it steps aside from the pocket), the brace's prompt (it lets go of the drill), the crust warning (HEED), the thermal scanner (the lining bot). A pilot already resting for the brace waits through a dark plate. The runs are deterministic. "Band" is the pod's ticks with the decay on.

| 100 bores | No decay | Stock console | Console 1 | Console 2 |
|---|---|---|---|---|
| **Brace pod:** reach layer 2 | 60 | 49 | 56 | 58 |
| deaths | 39 | 50 | 43 | 41 |
| extra deaths against no decay | | +11 | +4 | +2 |
| deaths in lava | 22 | 23 | 22 | 22 |
| died inside the band | | 40 | 21 | 7 |
| bores that went into the band | | 89 | 77 | 65 |
| plate dark or jumping, of band ticks | | 32% | 36% | 40% |
| **No brace, heeds the crust warning:** reach | 48 | 42 | 47 | 50 |
| deaths | 24 | 34 | 27 | 24 |
| extra deaths against no decay | | +10 | +3 | 0 |
| turned back alive | 27 | 23 | 25 | 25 |
| turned back after reading the warning inside the band | | 23 | 25 | 4 |
| died inside the band | | 24 | 5 | 0 |
| bores that went into the band | | 89 | 77 | 54 |
| plate dark or jumping, of band ticks | | 30% | 36% | 41% |
| **Hand lining bot (scanner, rack 32):** reach, deaths | 2, 97 | 1, 98 | | |
| **Bare pod (no parts, reads nothing):** deaths | 100 | 100 | | |

Before the retune (curve 24/4 and 40/6, `maxFaultChance` 0.55, plate threshold 0.7, `decayBaseNoise` 0.35) the same bots cost 2 of 60 reach and 2 deaths for the brace pod and 3 extra deaths for the heeding pilot: a table that shows almost no cost, which is a knob too weak to be a hazard. The table above was measured on main after #534 and #542 (the earlier retune run on the tree before them gave +14 and +12 for the stock console: the shaped charge changed the bore bot's baseline slightly, not the decay).

Reading:
- **The decay is a real tax.** A stock console costs the heeding pilot 10 deaths in 100 and the brace pod 11. Console 1 takes back most of it (+3 and +4), console 2 nearly all (0 and +2). A bot that reads nothing loses nothing (the bare pod is identical to the bore), which is why the pick is a pilot that reads the plate: the cost is the information a pilot uses.
- **The plate now fails before the crust warning is needed.** The warning shows from 16 slabs out; the plate starts to fail 22 slabs out in layer 1, so in the stock column the plate is dark or false for about a third of the band and the warning is lost to those cells. Console 1 moves the plate's first failure to about 13 slabs out, after the warning has shown: 5 heeding pilots die in the band against 24. Console 2 moves the whole band to 11 slabs.
- **Deaths pile up in the band.** 40 of the stock brace pod's 50 deaths happen inside it (89 bores went in): the foot of the layer is where the pockets are, and the decay takes the sounder's line and the brace prompt away from the pilot who needs them.
- **The hand lining bot hardly feels it** (+1 death in 100): the lava it fears is high in the layer, not in the last 36 slabs, and it was already dying in 97.
- **The immune tier needs no run:** its intensity is 0 at every height (`SignalDecayTest`), so its column is the no-decay one.

**Default build harder than main.** Yes, by design: every pod now meets the decay at the foot of every layer, and the stock console cannot stop it. This restates and strengthens the earlier note (2 to 3 deaths in 100).

| Build | Cost of the decay on the stock console | With console 1 (crafted unit) |
|---|---|---|
| **Unpacked** (the bot's pod: seep sounder 2, liner 2, and a brace or a pilot who heeds the crust warning) | +10 deaths in 100 for the heeding pilot, +11 for the brace pod (and 11 fewer bores reach layer 2) | +3 and +4 |
| **Early game** (stock pod, tier 1 scanner, no parts; the bare bot) | 0 in the bot: it reads nothing from the plate, so there is nothing to take. A person loses the scanner's window from the first slab and the plate near the foot | 0 |

For a person the early-game cost is the dark display and the noise: a first dive has no sounder or brace to lose, so the scanner and the gauges are the loss, and the first answer, the console unit (2 Bronzium of the layer 1 haul, 2 copper, 2 redstone, 1.9 minutes), is as dear as the other hazard units; it was a $200 purchase before #542 made every tier 1 part crafted. (A) The user can veto the strength at the milestone demo: the knobs below are one record and one theme file.

**Tuning knobs.** `SignalDecayTuning`: the per-layer onset and blackout, the threshold of each instrument, `maxFaultChance` (0.75), `jumpShare` (0.5). `UpgradeTuning` `CONSOLE`: the shares (1, 0.6, 0.3, 0) and the prices (tier 1 is crafted, 0 at the terminal); `recipe/console_unit.json`. `cockpit.json` `decay*`: cell length (3 ticks), dead colour, scanner static (`decayBaseNoise` 0.7, `decayStaticDots` 400, size, alpha, bands), tag colours, crackle gaps. Sounds: `pod.signal_crackle` and `pod.signal_lost`; the hull alarm is its own cue (#1664).

**Open questions.**
- Should the Prospector's immunity be a Mole tier of its own, so the Mole is not the pod that always flies blind in the last slab? The Mole's tier 2 leaves 1.8 slabs in layer 1.
- Should layer 3 and deeper get a wider band, or a different fault (the gauges lying in a way that is wrong but plausible)? The table's last row repeats until they exist.

### The shaped charge (#526, A)

**Problem.** A thick Densestone stretch in layers 2 and 3 (about 1 slab in 5 and 1 in 3 as seen from the zone tables) took a blasting charge for every two rows: three or four climbs, fuses and $40s for one run of rock.

**The mechanic.** `PodCharge.Kind.SHAPED`, sold at the repair station, set exactly as a blasting charge is (from the seat, pod resting, a 60 tick fuse, "CLIMB CLEAR"). At the blast, each column of the pod's bore square is walked down from the slab under the pod: Densestone goes, and the walk stops at the first block that is not Densestone or after `shapedDepth` rows. Stone, ore, bricks, lining, structures, bedrock and fluids are never touched, and a gas pocket under the run is left shut. Reach 3 blocks and damage 20 hull as for rung 1, from the whole column (a pod standing on it takes the lot).

**Refusals** (the item is kept; lang keys in `repair.json`, tests in `ShapedChargeTest`): a charge already burning, a pod in the air, hull no more than the blast's 20 plus the drop down the deepest run (`charge_hull_low`; see [Setting it](#densestone-and-the-straight-shaft-509-a)), no Densestone starting under the pod in any column (`charge_no_company_rock`; a blasting charge would clear one on the second row, this one cannot start), and a column's run that ends on lava (`charge_opens_lava`).

**Counterplay for what it could open.**
- **Lava.** Refused, and the message names the way round: a blasting charge, whose hole is `chargeDepth` rows deep (4) and no wider than the bore, still works and lets lava flow as a bore does. The thermal scanner (tier 2) marks the lava a pilot should not open.
- **Gas.** A pocket below the run is not cleared. The drill then meets it, and the sounder (#373) is the answer, as for any pocket.
- **A cavern below.** The pod drops into it. The hard-landing rule applies; the climb-clear rule means the pilot is already hovering when the rock goes, which is the way to ride it out.
- **Another pod in the shaft below** is inside the volume and takes the damage by distance, as in rung 1.

**Numbers.**

| | Blasting charge | Shaped charge |
|---|---|---|
| Price | $60 ($40 before #1458) | $160 ($100 before #1458; a layer 2 net of $455: 0.35 runs, in the band 0.25 to 1) |
| Rows cleared | 4 (2 before #1458; any Densestone or natural rock) | up to 12 (8 before #1458; Densestone only, contiguous from the top) |
| Dollars a row | $15 a row | $13.33 a row at 12 rows, $32 a row at 5 rows |
| Break-even against blasting charges | | 9 rows (2 blasting charges are $120 for 8 rows, 3 are $180 for 12; the shaped charge is $160 for as many as 12) |
| Fuse, reach, damage | 3 s, 3 blocks, 20 hull | the same |

**Why $100 and 8 rows** (now $160 and 12, [#1458](#explosive-tiers-1458-a)). `EconomyAffordabilityTest` holds the price over two blasting charges and under three: the shaped charge is the buy for a stretch of three or more slabs, never for a short one. 8 rows was four blasting charges and the cap is what a cavern or a lava pocket one row past the rock would cost: a deeper blast is a longer unknown drop. Tuning knob: `RepairTuning.shapedDepth`.

### The drill that bites (#526, A)

**Problem.** Charges are a running cost. A charter that digs layer 3 for a season buys dozens. The user asked for enough upgrades to resolve the rock, not only consumables.

**The mechanic.** A drill whose tier (`PodComponents.effectiveTier`, so the chassis' cap applies and a part of another charter is void) is at least `PodRockBiteTuning.minTier` bores a slab with Densestone in it. `PodDrill` reads the rock as hardness 15 (stone is 1.5), so the usual timing and depth factor apply. While a slab with Densestone is under the cutter, the fuel rate is multiplied by 3 (`PodFuel`) and the hull takes 1.5 points a second, less by the radiator's ratio. A hull of 20 or less stops the bite with the action bar line "the cutter runs hot" (`company_rock_cutter_hot`), so it is never a way to burn the hull to nothing. A drill below the tier, a Mole (cap 2) with any part, and a hand all still refuse, with the old message.

**Why tier 3.** The design log said tier 5 or 6. No chassis fits them: the Mole caps at 2, the Prospector at 3 (the others are an open SPEC question). A tier 5 bite would be unreachable and "enough upgrades resolve it" would be false. Tier 3 is the Prospector's best drill, $1,250. The Mole keeps the charges as its answer, the Prospector's pilot digs through. When a later chassis allows tier 4 or more, the bite can move up: `minTier` is one number.

**Numbers** (`EarlyRunModel.biteSlab`, a drill of tier 3, 242 blocks down (layer 2), the log line of `aBittenCompanyRockSlabCostsOneToTwoBlastingChargeSlabsAndTakesMuchLongerThanStone`).

| | Stone slab | Bitten slab | Blasting charge, a slab's share |
|---|---|---|---|
| Time | 0.9 s | 8.65 s | 3 s fuse plus the climb |
| Fuel | 1x | 3x | |
| Hull | 0 | 13.0 (no radiator) | up to 20 a charge, 10 a slab |
| Dollars | | $21.82 (8.85 L at $1, 12.98 hull at $1) | $20 |

The bite is 9.6 times slower than stone and costs about a charge's price per slab ($21.82 against $20, in fuel and hull repair); the tier 3 drill itself costs $1,250, 3.6 layer 2 runs of $348. The tier buys freedom from carrying charges, not a discount: charges stay the cheaper, quicker answer for a few slabs (3 s fuse against an 8.65 s bite), and the bite is the one that never runs out. A full stock hull reaches the 20 hull floor after about 6 slabs, so a long bite wants repair stops. The first tuning had 1 and then 0.5 hull a second ($17.50 and $13.17 a slab), and made the bite cheaper and handier than a charge, so charges had no niche. A radiator cuts the heat (tier 3: 0.6). The test holds a bitten slab between one and two times a charge's price per slab. Tuning knobs: `PodRockBiteTuning` (`minTier` 3, `hardness` 15, `fuelMultiplier` 3, `heatHullPerSecond` 1.5, `hullFloor` 20).

## Explosive tiers (#1458, A)

**Problem.** The user's playtest (2026-11-26): each explosive should blast bigger than the one below it, and dynamite, plastic explosives and the charges should cost more, so explosives are a deliberate spend and not a routine one. On main the ladder was out of order. Dynamite cleared a 3 x 3 x 3 cube round the pod and plastic a 5 x 5 x 5 cube, but the blasting charge, the buy that clears Densestone, opened only the bore square 2 rows deep: 8 blocks under a Mole, a third of a stick of dynamite. A thrown charge (3 x 3, 2 rows) cleared more than a Mole's seated charge.

**What "bigger" means for each rung (A).** A blast has two sizes, and the ladder rises in the one a pod buys explosives for.
- **Depth, the rows cleared under the pod's feet.** A pod digs down. Dynamite's cube sits round the pod's feet row ([#1478](https://github.com/pkeppeler/deepcharter/issues/1478), after this design was first written), so it clears 1 slab below the feet and plastic 2: dynamite is the answer to a drift, a cave wall and a known gas pocket, and a slab of the floor. The blasting charge clears 4 (it was 2), the shaped charge up to 12 (it was 8). Depth rises at every rung.
- **Cells, the blocks cleared.** The dynamite's cube is smaller than the plastic's, and the blasting charge's hole is smaller than the shaped charge's. The charges are not compared with the plastic's cube in cells: a charge is no wider than the bore, because a wider chamber is more air for the liner to ring ([Blasting charges vs. a straight shaft](#blasting-charges-vs-a-straight-shaft-measured): a 4 x 4 chamber took the lined bores that reached layer 2 from 77 to 31). A charge buys depth and Densestone, not width.
- **What it clears.** Dynamite and plastic still skip Densestone (they are the answer to stone and gas); the charges are still the only blast that clears it. No change, so no ADR.
- **The thrown charge** is a fighting round, not the shaft tool. It now clears 1 row of its 3 x 3 (9 cells), under a Mole's seated charge (4 rows, 16 cells) in both sizes. It still clears only where its volume holds Densestone, and its fuse, reach and damage are unchanged.

`ExplosiveTiersTest` holds the ladder for every chassis: depth rises dynamite < plastic < blasting < shaped, cells rise within each pair, the thrown charge is under every seated charge in both, and the price rises with the blast in each pair (dynamite and plastic, the blasting and the shaped charge). A retune that breaks it fails.

**Before and after.** Cells and depth are for a Mole (a Prospector's charges are 3 x 3: 36 and up to 108 cells). Runs are the price over the net of the run of the layer the item is for, from `EarlyRunModel`: a stock layer 1 run nets $124, a Mole with tier 2 parts in layer 2 nets $455 (`EconomyAffordabilityTest`, measured in the model, not in a bore).

| | Before: blast | Before: price | After: blast | After: price | $ a cell, before / after | Share of a run, before / after |
|---|---|---|---|---|---|---|
| Dynamite | 3 x 3 x 3 (27), 1 row down | $100 | the same | **$120** | $3.70 / $4.44 | 0.81 / 0.97 of a layer 1 run |
| Plastic explosives | 5 x 5 x 5 (125), 2 rows down | $300 | the same | **$400** | $2.40 / $3.20 | 0.66 / 0.88 of a layer 2 run |
| Blasting charge | 2 x 2 x 2 (8), 2 rows down | $40 | **2 x 2 x 4 (16), 4 rows down** | **$60** | $5.00 / $3.75 ($20 / $15 a row) | 0.32 / 0.49 of a layer 1 run |
| Shaped charge | up to 2 x 2 x 8 (32) of Densestone | $100 | **up to 2 x 2 x 12 (48)** | **$160** | $3.13 / $3.33 at a full column | 0.22 / 0.35 of a layer 2 run |
| Thrown charge | 3 x 3 x 2 (18) | $55 | **3 x 3 x 1 (9)** | **$65** | $3.06 / $7.22 | 0.44 / 0.53 of a layer 1 run |

**Prices (A).** Each price rises, each stays in its band, and the dearer item of each pair is the bigger blast.
- **Dynamite $120**, just under a stock layer 1 run: the first run still pays for the first stick, with a few dollars over. Its blast is unchanged, so it is now dearer a cell; it is the first-run answer, and a pilot who needs one pays a run's net for it.
- **Plastic $400**, 0.88 of a layer 2 run, the plastic's layer. Unchanged blast.
- **Blasting charge $60.** It now clears twice the rows. Three pins hold the price. The drill that bites ([#526](#the-drill-that-bites-526-a)) must cost no less a row than a charge, or the charge loses its niche: at $60 a row is $15 against the bitten slab's $21.41 (1.4 times; the band is 1 to 2). The thrown charge must cost more than a seated one, for its reach (`ThrownKitPacingTest`, #985), and its band tops out at $68. And a straight layer 1 shaft must stay a purchase a charter can make: at $60 it measures $271 (2.2 stock runs) and counts $299 (2.4), over the old guard of two. The guard rose from two runs to three (A): the shaft is a deliberate spend now, and still one the charter keeps. A first price of $80 measured $361 (2.9 runs) and counted $399 (3.2), and broke the thrown charge's pin; $70 also broke it.
- **Shaped charge $160**, over two blasting charges ($120) and under three ($180), the pin of #526, and 12 rows is the three blasting charges it replaces (`shapedDepth` >= 3 x `chargeDepth`). It is a layer 2 and 3 tool, and at $160 it is past a stock layer 1 run, so `EconomyAffordabilityTest` now holds it to a layer 2 run's band (0.25 to 1) like the plastic.
- **Thrown charge $65**, in its band of 0.35 to 0.55 of a layer 1 run and over the blasting charge, the rule of #985: a throw pays for reaching from a distance, not for its blast, which is now the smallest. A cell of it is dear, because what a throw buys is its fight (`ThrownKitPacingTest`: the Hush solo, 2 charges and 4 decoys, is now $230, 51% of a layer 2 run, in its band of 30% to 70%; a Listener, a decoy and a charge, $90, 20%).

The price order inside each pair follows the blast. Across them it does not: a blasting charge ($60) is cheaper than a stick of dynamite ($120) and clears fewer cells (16 against 27), more rows down and Densestone. A straight shaft needs several charges and the bite holds a row's price, so a charge cannot cost a stick's price.

**A straight layer 1 shaft: measured.** `LavaBoreTest`, `DEEPCHARTER_LAVA_BORES=100`, `DEEPCHARTER_LAVA_BORES_CHARGES=1`, seed 0, braking on, gas `ignore`; the liner column adds `_LINER=2`, `_SOUNDER=2`, `_BRICKS=24`. Main is `a1cb037a`, run on 2026-11-26 with the same harness; the table in [Blasting charges vs. a straight shaft](#blasting-charges-vs-a-straight-shaft-measured) is from #509 and is stale (the game has moved since: main now measures 5.0 charges a bore there, not 5.3).

| 100 bores | Charges, main ($40, 2 rows) | Charges, #1458 ($60, 4 rows) | Liner 2 + sounder 2, charges, main | Liner 2 + sounder 2, charges, #1458 |
|---|---|---|---|---|
| Charges a bore (p10 / p50 / p90) | 5.0 (2 / 5 / 8) | 4.5 (2 / 4 / 7) | 8.7 (4 / 9 / 12) | 7.9 (4 / 8 / 11) |
| Cost a bore | $202 | $271 ($361 at $80) | $350 | $474 ($630 at $80) |
| Never stepped aside from a refused slab | 92 | 89 | 87 | 93 |
| Reached layer 2 | 0 | 0 | 71 | **78** |
| Died | 100 | 100 | 29 | 22 |
| Hull lost to charges a bore | 0.9 | 1.0 | 40.2 | 34.2 |
| Pod ticks a bore | 5,490 | 5,072 | 11,174 | 10,118 |

**Reading.**
- **Twice the depth saves about a tenth of the charges, not half.** Densestone comes a slab here and a slab there, so the rows a deep blast clears past the refused one seldom hold any: 4.5 charges against 5.0. The renewal count in `EconomyAffordabilityTest` predicts the same tenth (5.4 to 5.0); it counts higher than the bot because no unlined bore lives to the crust. So the shaft's price follows the charge's: $271 a bore at $60, a third more than main's $202, 2.2 stock runs.
- **The deeper hole costs the pod nothing more.** Hull lost to charges is 1.0 a bore against 0.9, and no death's last loss was a charge, in either column. The pod hovers clear during the fuse and then drops 4 rows instead of 2, a fall the rotor brakes as any other ([Hard landings](#hard-landings-319-a)). A pod left sitting on the blast takes its 20 hull and then falls the 4 rows, a landing that costs 1.2: 21.2 hull in all. So the hull guard now counts the drop (below, Rules kept), and `BlastingChargeTest` and `ShapedChargeTest` hold it over a full 4-row and 12-row hole with nothing under the pod: refused at the guard, survived 0.05 over it. One `BlastingChargeTest` case still props the pod on planks, to count the blast's 20 alone.
- **A few more unlined bores step aside.** 11 of 100 against 8; in the lined column fewer do (7 against 13). The bot sidesteps when a charge is refused, and in these runs a pod with hull at or under 20 was refused one (the guard is now 20; the runs were not repeated for it); unlined, almost every bore is burning in lava by then. The cause of the 3 was not traced.
- **The deeper charge helps the lined shaft.** With the tier 2 liner and sounder, 78 bores of 100 reach layer 2 against 71, 22 die against 29 (crust deaths 5 against 11), and the pod loses 34 hull a bore to charges against 40, in 10,118 ticks against 11,174. Fewer fuses means fewer hovers of a heavy pod, and the hole is no wider, so the liner rings no more air: its rack never ran dry. The width the liner punished at #509 stays out; the depth it does not mind is the size the charge grew in.
- **The runs that cost.** Every charge of these runs was set at $80, the first price tried; the counts do not read the price, and the $60 costs are the measured counts times $60.

**The cave-in shake (A).** Its charter and PvP rules are unchanged: a blast shakes the roof over a person on foot of the blaster's charter, or anyone where the server allows PvP, never a person in a seat. Its reach now scales with the blast: `CaveIns.blasted` takes the volume the blast broke (for a charge, the box round the cells it cleared, or its whole volume when it cleared none; for dynamite and plastic, their cube), and the 12 blocks of `shakeReach` count from that volume's edge, not its middle. A dynamite blast so reaches 13.5 blocks from its middle along an axis, a plastic one 14.5, a blasting charge's column 12 from each of its sides and 12 under its bottom row, which is 3 rows deeper than before. That reads right: the roof shakes where the rock broke, and a bigger blast breaks more. The bolt driver's pacing (`BoltDriverPacingTest`) blasts a point and is unchanged. `BoltDriverTest.aBiggerBlastShakesFartherBecauseTheReachIsCountedFromItsEdge` pins it: a person beyond 12 of a plastic blast's middle and within 12 of its edge is shaken, one beyond 12 of its edge is not.

**Harder than main.** Every explosive costs more, so the default build pays more for the same clearing: dynamite a fifth more, plastic a third, a straight layer 1 shaft a third more ($202 to $271 measured), and a thick Densestone column in layer 2 60% more ($100 to $160, for 12 rows instead of 8). Unpacked, the early game still affords its first stick from its first run ($120 of $124), and a first charge from half a run. Sidestepping Densestone stays free.

**Rules kept.** A charge is never a suicide button for a pod left sitting on it, counting the drop to the bottom of the hole it opens (a cavern already below that is the pilot's to sound, as under the drill's last slab): it is refused at a hull no more than the blast's 20 plus the hard landing of that drop (21.20 for a blasting charge; up to 54.65 for a shaped charge over a full 12-row column; [Setting it](#densestone-and-the-straight-shaft-509-a)), and the action bar warns to climb clear. Before, the guard was the blast alone. A drop of 3 rows or less lands under the hard-landing speed, so a charge that digs that little was safe, but a shaped charge over a full 12-row column could wreck a pod with up to 54.65 hull. So the guard now counts the drop. A blast does not gather ore: ore in a volume is destroyed, as before. Dynamite and plastic skip Densestone.

**Knobs.** `RepairTuning` `dynamiteRadius` (1), `plasticRadius` (2), `chargeDepth` (4, was 2), `shapedDepth` (12, was 8); `ThrownKitTuning.Charge` `depth` (1, new: it shared `chargeDepth` before); `CaveInTuning.shakeReach` (12, from the blast's edge); the prices in `Consumable`; `EconomyAffordabilityTest.STRAIGHT_SHAFT_RUNS` (3, was 2).

**Pins.** `ExplosiveTiersTest` (the ladder), `EconomyAffordabilityTest` (the bands, the straight shaft, the shaped charge's pair, the bite), `RepairStationTest` (the prices and the dynamite's and plastic's cubes), `BlastingChargeTest` and `ShapedChargeTest` (the charges' volumes), `ThrownKitTest` (the thrown charge's volume), `BoltDriverTest` (the shake from the edge). Evidence: the `explosive-tiers` scenario cuts each hole open.

**Open questions.**
- A pilot who wants a cell-for-cell bigger hole than plastic, with Densestone in it, has none: the charges are held to the bore by the liner. A later rung could be a charge that clears the plastic's cube and Densestone, sold deep, where a chamber is a camp and not a shaft.
- Dynamite clears one slab under a pod's feet and plastic two, so neither is a way down a shaft. A pilot who buys one to get down learns that from the hole; the handbook's spec sheet says "cube" and the size, not where the cube sits.

## Explosives without a resting pod: dropped in flight and set by hand (#1644, #1656, A)

**Problem.** At the friends playtest (2026-11-27) the user asked for two things the charges could not do. A pilot in flight had no way to blast below: the charges were refused in the air, and dynamite in the air cleared only the air round the pod. And a person on foot could not use a blasting charge at all, though the hand stage of clearing a blockage (SPEC section 10, "climb out and plant explosives") always meant one. [ADR 0126](../adr/0126-explosives-drop-from-a-flying-pod-and-charges-are-set-by-hand-on-foot.md) records the rules; the user's picks are the 2 second fuse from landing, that a pod hovering in reach takes the hit, that both placing and throwing work on foot, and that a thrown charge sticks to walls.

**One blast.** Each new way builds a `ChargeSite` from the face the charge sticks to and burns the pod's `PodCharge.Fuse`, so the joints widen, the blast and the cave-in are the pod's, and the refusals (`PodCharge.whyNot`) are the pod's too. `LooseCharges.siteFor` is the only new geometry:

| Charge | Dropped (lands on a floor) | Set by hand on a floor | Set by hand on a wall |
|---|---|---|---|
| Blasting charge | 2 x 2 bore square from the struck block toward +x, +z, 4 rows down | the same | 2 x 2 face opening upward from the struck block, 2 slabs in |
| Shaped charge | Densestone runs of that square, up to 12 rows | the same | runs along the facing, up to 8 slabs |
| Dynamite / plastic | natural rock in the 3 x 3 x 3 / 5 x 5 x 5 cube round the cell over the floor | the same | the cube round the cell in front of the wall |
| Thrown charge | (thrown only) the 3 x 3 under it, 1 row | (thrown only) | the 3 x 3 face round the struck block, 1 slab in |

**Dropped (#1644).** The charge leaves from under the pod with the item's sprite and the charge's sound, falls as a thrown item does, and sticks to the first face it reaches. Its fuse, `dropFuseTicks` (2 s), starts when it lands. The bar says how high to climb: "Charge dropped: CLIMB 3 blocks over where it lands" (5 for dynamite, 6 for plastic, whose cubes stand 2 and 3 rows over the floor), then on landing the climb left from where the pod is ("Charge landed: CLIMB 1 block more", or "you are clear"), and counts down. A pod still in reach when it goes off takes the hit; its pilot does not, shielded by the pod. As from the seat, a pod with no more hull than the blast (20) is refused the drop. A pod a hair over its slab counts as flying, so its charge lands right under it, behind that guard. A charge lost before it lands (out of the bottom of the world, an unloaded chunk) goes back in the pack. The cave-in a drop shakes is its pod's charter's, as a seated charge's is. Where the pod's charge would be refused, a dropped one fizzles, says why, and goes back in the pack, as a drowned flare does (A): the pilot could not see the floor it landed on, and a lost $160 for a guess would teach nothing the line does not. Lava, structures and lining are untouched as always.

**Pacing, measured.** `DroppedChargeTest` drops plastic, the tallest blast, from a stock Mole hovering 2 rows over the floor and holds the rotor: the pod is 9.1 rows up when it goes off, clear of the 6 it needs, and takes nothing. A Mole climbs at up to 0.35 blocks a tick, so even the plastic's 6 rows take about 1 of the 2 seconds. Modelled, not measured: a laden pod climbs slower, and one too heavy to lift should not drop over its own feet.

**Set by hand (#1656).** A right click on a floor or a wall sets the charge there (`ConsumableItem.useOn`), refusals keep it, and the fuse is the pod's 3 s. The face is the Mole's 2 x 2 bore square, laid toward the positive ends of the face's two axes (A): on a wall a click at the foot of the wall opens a 2 x 2 hole a person walks through. The bar names the way and the distance from the charge, as the pod's lines do, counting a cube's reach past the face: "Charge on the floor: GET 3 blocks from the charge", "Charge on the wall: BACK AWAY 3 blocks from the charge" (5 for dynamite, 6 for plastic). A charge on the underside of a block is refused: no charge bores up. Dynamite and plastic come too (A): the cube is the same code, and on foot they clear plain rock a hand tool takes a minute a block on, at a price that is no shortcut.

**Who is hurt (A).** A loose charge hurts by the thrown charge's rule, not the seated one: pods the setter's charter may use, and people in reach, never fatally, the setter and their crew always and others where PvP is on. A seated charge still hurts every pod in reach. A loose charge has no pod to hold it to a shaft; a charge on foot is a fighting tool too, and the thrown charge's rule is the one written for that.

**Ladder.** By hand on foot is the first rung of clearing a blockage (SPEC section 10); the drop is the pilot's way to blast below without landing; the charge launcher (layer 4) fires the same charges from the seat at range.

**Taught.** The handbook's controls page "Charges: flying, on foot", after "The Mole: blasting": "Flying, [use] drops it: climb before it blasts", "On foot, [use] it on a floor or wall, then run", "A thrown charge sticks". The spec sheets of the four explosives say they drop in flight and are set on foot; the thrown charge's says it sticks.

**Knobs.** `RepairTuning` `dropFuseTicks` (40), `looseWidth` (2); the depths, fuse and reach are the pod's. **Tests:** `DroppedChargeTest`, `HandChargeTest`, and `ThrownKitTest` (a charge sticks to a wall).

**Open.** Whether a dropped charge should be steerable (a pilot moving sideways throws it forward). The charge launcher does not replace the drop: it refuses what lands near the pod.

## The Kells' shaft (#716, A)

**Problem.** The lava ladder (#232) ends with "abandoned lined shafts from earlier charters are something to find". The Kells drilled from the Workings toward the Hollows ([LORE](../LORE.md), CY 19 and 20), so layer 2 has one: a place that shows what lining is for, and lets a pilot meet the counter on purpose.

**What it is.** One shaft at the end of every rail line in Prospector's Run (a structure of [ADR 0025](../adr/0025-layer-structures-are-drawn-from-the-seed-when-a-fresh-chunk-loads.md), `KELLS_SHAFT`). A drift with a rail runs from the line's last column to a lip. A 2 x 2 hollow, 20 to 80 blocks deep, goes from the lip to the first block above the crust, and the crust under it is broken through (#972): the shaft opens into the roof of layer 3's Garden, as the Kells drilled it (LORE, CY 19).
- **Gaps.** 2 to 4 per shaft. A gap is a block of lava standing in the brick wall (one more behind it), with three rows of slag brick round it.
- **Bulkhead.** At each gap the Kells sealed the hollow from below with a plug of brick. It has a hole beside the gap, and lava stands in the cell under the hole. A pod lands on the plug with the gap one row below its feet.
- **Decay.** Timber sets every third row, a quarter of their blocks fallen. A reserve of slag bricks, 3 for each gap, stands in the walls of the drift.

**The ladder.** By hand: the pod lands on the bulkhead, the pilot presses R, and hand lining (#313) bricks the gap and the lava under the hole. Then the pod bores the plug and goes on. A pod that bores the plug without lining sinks into the lava. Hand lining stops the rotor (`PodLining`'s stats listener), so a pod cannot line in the air: that is why there are bulkheads. The liner (#339) and the heat shield have the same job here as in any bore.

**Decisions (A).**
- The shaft's lava is its own, planted from the seed after the seal clears worldgen's lava near it. The number and place of the gaps therefore never read a neighbouring chunk that may not exist yet.
- A lava block in the wall alone never touches a pod: the touch reach is 0.01 and the Mole is 0.05 narrower than the hollow. The lava under the hole is what burns.
- A lined gap costs bricks beyond the gap: the lava under the hole and any open cell of the ring (a cave beside the shaft).
- The reserve is 3 bricks per gap (the drift has room for 12). Measured: a pilot with no hopper, carrying bricks in the pack, lined a gap with 2.1 bricks on average (6.3 a shaft); the first gap took 2.1 on average and 4 at most. 3 a gap covers the average gap with a brick to spare, so a pilot with no hopper lines the first gap from the reserve in most shafts, not in every one.
- The shaft's map node requires `hand-lining` (the shaft's mechanic, and `liner-t1` needs it too). The test loadout of a lining pod is the same as the node's: a scanner of tier 2 and the spoil hopper (the hopperless pilot carries bricks and has no hopper by design).

**Measured.** `KellsShaftBoreTest`: `DEEPCHARTER_KELLS_SHAFTS=30 tools/gametest.sh 'kells_shaft_bore_test*'`. 30 shafts of one world seed (50.7 blocks deep and 3.0 gaps on average), each with a stock Mole (a lining one has a scanner of tier 2 and the spoil hopper, as the map's `hand-lining` node asks; a bare one has a tier 1 scanner) and a rack of 24 bricks, from the rail line's floor to the crust. The shaft pods sink on the rotor at 0.3 blocks a tick, land on each bulkhead and bore it; the lined one presses R there when a lava cell is in reach. Each shaft column has a shaft of its own (a lined gap stays lined). The straight bore goes 8 blocks to the side of a bare shaft from the same height, with the bot of [Lava vs. a straight bore](#lava-vs-a-straight-bore-measured) (sprint to drill, step two blocks aside from a refused slab, brake in a fall). The lined bore presses R when it rests on a slab with lava within 3 slabs below and 2 across, read off the blocks and not a scanner, so it is a better pilot than the earlier lining bot. `DEEPCHARTER_KELLS_RESERVE=1` with the same count runs only the pilot with no hopper, who carries 64 bricks in the pack.

| 30 runs of each | Shaft, hand lining | Shaft, no lining | Straight bore, no lining | Straight bore, hand lining |
|---|---|---|---|---|
| Reach the crust alive | 30 | 30 | 0 | 0 |
| Died in lava | 0 | 0 | 26 | 13 |
| Died otherwise | 0 | 0 | 0 | 4 |
| Stalled (the bot gave up) | 0 | 0 | 4 | 13 |
| Touched lava | 1 | 30 | 26 | 16 |
| Lava contacts a run (mean) | 0.07 | 2.90 | 1.00 | 0.63 |
| Ticks in lava a run (mean) | 0.9 | 46.8 | 136.5 | 154.6 |
| Hull lost to lava a run (mean) | 0.4 | 23.4 | 78.2 | 24.0 |
| Bricks a run (mean) | 8.5 | 0 | 0 | 20.2 |
| Lining presses a run (mean) | 2.9 | 0 | 0 | 3.7 |
| Pod ticks a run (mean) | 795 | 434 | 633 | 1,516 |

Each column sums to 30 in the first four rows. The shafts are 50.7 blocks deep with 3.0 gaps on average. A pilot with no hopper, carrying 64 bricks (a run of its own: 30 more pods in one server run out of memory), reached the crust 30 times in 30 and touched lava 0 times, with 6.3 bricks a run, 3.0 presses, 2.1 bricks a gap and 2.1 for the first gap (4 at most). The means move by a few ticks between runs of the same code: the pods are not seeded.

- **The shaft is a different dig.** The same Mole reaches the crust 30 times in 30 with or without lining; beside it the straight bore reaches it 0 times in 30 either way, which matches the layer 1 tables. Lava is the only thing that ends a shaft run: the straight bores' other deaths and stalls are the bot's.
- **Lining costs time and bricks and saves the hull.** It takes 361 more pod ticks (the presses, the bricks and the plugs) and 8.5 bricks, and saves 23 hull.
- **The bare shaft hurts but does not kill.** Each gap is one contact of about 16 ticks (8 hull). Before the gap spacing was fixed (gaps at least 3 rows apart), 2 of 30 bare Moles died in lava: a later gap's wall had overwritten an earlier gap's lava, so two bulkheads stood one row apart. The spacing gate (`LayerStructuresTest`) covers 100 cells.
- **The bore columns are a bot's numbers, not a pilot's.** 4 bare and 13 lined bores stalled, and 4 lined ones died of something that was not lava: the bot's sidestep cannot get out of a slab refused on every side (Densestone, and in the lined column also its own brick), so the pod stands until the stall limit. Read the lined bore as a floor on what lining buys, as the earlier tables are.

**Tuning knobs.** The `KELLS_*` constants in `StructureKind`, and `StructureKind.margin()`: the rail line's placement margin grows by the shaft's reach.

**Open questions.**
- The layer 3 end (#972, A) is a hole through the crust and nothing more: it opens into the open rows under layer 2's crust, or onto layer 3's rock where a column stands under it. A ladder or a marker of Tomas's lost lamp at the foot is not built.
- Should a pod with the liner part (rung 2) skip the bulkheads' lava, since it lines as it drills? It lines only cells lava can reach, so it should: not measured.
- Does a bare shaft cost enough hull (23 on average over 3 gaps) to make a shaft with no lining a real choice, or is it too cheap?
- One of 30 lined Moles touched lava once, and why is not traced. It cost under 1 hull on average.
- ~~A wreck bay and a rail line can fall in one cell, so a wreck bay could overwrite a shaft's drift or lining.~~ Settled by #1678: a wreck site's placement passes over any spot where it, or its shell, meets the cell's rail line or Kells' shaft.

## Prospector wreck sites (#1678, A)

**Problem.** At the friends playtest a player who hunted down a Prospector wreck in Prospector's Run found it in a pocket a few blocks across: a 13 by 13 bay, 5 high, round a 3-block pod. The arrival after a long hunt to layer 2's floor read as nothing. The operator asked for the barrel there to hold good loot, and the user gave creative liberty on the site (2026-11-28).

**The site.** One per spacing cell of Prospector's Run, where the bay was (ADR 0025), drawn by `ProspectorWrecks.draw`. The story is one crash: a Prospector broke through the roof of an old working, fell across the rail line, ploughed along the floor and stopped against what it pushed up. Its crew camped beside it and waited. In the site's own axes, `u` along the skid with the pod at the origin:

| Part | Where | What it reads as |
|---|---|---|
| The scar | an oval 41 by 19 blocks; the roof 9 high over the pod falling to 4 at the rim, ragged | a low cave the crash opened, not a room: about 3,500 blocks of hollow, some 130 times the pod's volume and 4 times the old bay's 845 (the test asks for 100 times) |
| The breach | a chimney 9 high at u -14, a heap of fallen roof 3 high under it, a torn cable hanging | where it came through |
| The rail line | intact from the -u rim to the heap; torn rails thrown on the floor beyond | what it fell across |
| The furrow | scorched blackstone between ridges of layer 2 rubble, from the heap to the pod | the skid |
| The bank | rubble 3 high just ahead of the pod, falling away | what stopped it |
| The lamps | four of the Prospector's caged lamps (the Company's lamp, breakable here) at the pod's corners, dark | what the crash shook loose |
| The hold | the pod's +v side: goldium and platinium ore spilled (7 spots, each on a 60% roll, a third platinium), one Company steel crate always and a second on a roll | its cargo; each crate breaks into layer 2's deep crate table |
| The camp | the pod's -v side: a timber-beam prop to the cracked roof with the foreman's notice (N11) on a plank at its foot (timber taken from the rail line), a lunch pail on the scorch of a cold fire, two bedrolls, the locker | the crew who waited |
| Plating | torn riveted plate and bent grating (the colony's plate and grating by look, breakable) on 5% of the free floor | the hull it shed |

Only PROSPECTOR-0002's site is lit: one of the four lamps is lit, and it keeps Ines's log (N10) on a plank and the cabin phonograph (#861) at u 5, v 5, as before. An ordinary site is dark until a lamp comes in, after the art direction: dread is absence, a camp with nobody in it.

**N11.** The foreman's notice ("not to follow Long-Term Staff into unlit workings", Prospector's Run, nailed to a prop) was written for the slice but placed nowhere. It is layer 2's own Note, so it spoils nothing past what layer 2 reveals, and it gives every site a Note, not only PROSPECTOR-0002's. Every site holds the same N11: the first found files it for the charter, and later sites are worth their hold, not their Note. Using a second copy opens the Note to read again and says `Your charter has this Note already.` in the action bar; it files nothing and sends no new-Note sync, so no new-Note cue plays (`Notes.find` returns `ALREADY_FOUND`, pinned by `NotesTest`).

**The reward.** What a crew takes from a site, beside the Prospector to tow and restore:

| Source | What | How often |
|---|---|---|
| Locker: Einsteinium | 1, the Prospector restore's catalyst (#1679) | always, exactly 1 |
| Locker: the hold's ore | 1 Cicatrium, layer 2's dearest ($2,500) | always, exactly 1 |
| Locker: a high-tier consumable | a quantum teleporter, plastic explosives or a reserve fuel tank (2 each), or hull nanobots (1) | always, one |
| Locker: a part | a tier 2 unit of the drill, hull, engine, fuel tank, cargo bay or scanner (`loot_table/parts/tier_2_unit.json`, shared with layer 2's deep crate) | 35%, and 8% more from the deep crate roll: about 40% |
| Locker: a deep crate roll and a cylinder | as #1653 and #864 set them | as before |
| Crates of the hold | one or two layer 2 deep crates | 1 always, a second in half |
| Spilled ore | about 4 goldium or platinium ore blocks | each spot 60% |

A quantum teleporter is a way home from the floor; plastic explosives and a fuel tank pay for the next dive. The Cicatrium is the money: $2,500, the Prospector restore's cash, so the locker pays for restoring the pod that lies beside it.

**Pacing.** Numbers are from the tables and `EconomyAffordabilityTest`'s run (a Mole with tier 2 parts, layer 2, nets $452 at the outpost):
- Sites: one in each 384 by 384 block cell of Prospector's Run. A bore lands in a site's footprint about once in 190 (779 of 147,456 columns), so a run not aimed at one meets none; the tier 2 wreck locator (256 blocks) reaches about 1.4 cells' worth of floor, so a run aimed at a site reaches one, and the next is a cell, some 384 blocks of floor, away. A locker fills once, the first time anyone opens it.
- Per site, expected: 1 Einsteinium; 1 Cicatrium ($2,500, 5.5 runs); 1 consumable; 0.40 tier 2 units from the locker and 0.12 from the hold's 1.5 crates, 0.52 in all ($260 at the $500 tier 2 price); 0.3 cylinders; about 4 blocks of spilled goldium or platinium. Per run, that is the same for a run that reaches a site and nothing for one that does not.
- The locker's part over the hold's crate: the same tier and table, at 35% against a crate's 8%, so the locker is where a crew can expect a part; the crates are where the slips and the filler are.
- Bands: the 35% is fixed. The site stands in layer 2 only, and a layer 3 site would get its own table at tier 3, as the crates do.

**Trade-offs.**
- A site's bounds hold about 7 times the old bay's blocks, so the chunks that draw it cost more; the cost pair in the PR measures it.
- Every site pays the same, so a charter that finds several sites in a layer of 384-block cells earns several hauls. That is the reward for travel along the floor, the exploring the playtest asked to pay; Einsteinium stays at exactly one a locker, so no locker is a catalyst seam.
- The pod is where it was (the origin), so the slice, the pencil path and the wreck locator are unchanged.
- A crew that finds PROSPECTOR-0002's bay empty reads which way the nearest site with a wreck lies, in steps of 50 m with an arrow to the point of the compass ([ADR 0299](../adr/0299-a-crew-that-finds-the-storys-bay-empty-is-told-which-way-another-prospector-lies.md)).

**Knobs.** `ProspectorWrecks` (`HALF_U`, `HALF_V`, `HEIGHT`, `BREACH_U`, the spill spots and the camp's places); `loot_table/chests/wreck_locker.json` and `loot_table/parts/tier_2_unit.json`.

**Open questions.**
- The crates and the spilled ore show on the scanner as any ore and crate do; the site itself does not. Should the scanner name a wreck site at tier 3, as it names a crate cave?
- A site placed against a cave of the zone opens into it. Nothing seals it, as no structure is sealed against air.

## The grained crust (#746, A)

**Problem.** The seams of the campaign world (#216) swap a background world under the pod, and a swap is only safe if nothing the player builds or digs can sit across it. The restriction has to read as the material's doing and not as a rule the game announces, so the crust has one property, a vertical grain that flexes on a slow pulse, and the four rules follow from it. Design: the comments on [#185](https://github.com/pkeppeler/deepcharter/issues/185); the block and the decoy hash: [ADR 0060](../adr/0060-the-grained-crust-block-id-is-permanent-and-a-decoy-is-drawn-from-a-hash-of-the-seed-and-the-boundary.md). Names and messages are placeholders until the lore session (#12).

| Rule | What the material does | What the player sees | Counterplay |
|---|---|---|---|
| No sideways digging | A drill pushed across the grain skates | Sparks at the face, a squeal, 4 hull a second of heat (less by a radiator), a line that says so | Bore down along the grain, as in any rock |
| No placing | A rigid block cannot flex, so it crumbles on the next pulse | The first attempt prints a line once for each player; the block breaks with its dust and drops nothing | None: build somewhere else |
| No fluids | The grain draws liquid into itself | The fluid is gone the tick after it arrives, with a puff of smoke | None needed: it also stops a flood |
| Don't linger | Each pulse squeezes what stops in it | A pod that is neither moving nor drilling loses 5 hull a pulse; a player on foot takes 4 damage a pulse; a pod that moves or drills takes none. Ten ticks before each pulse the grain creaks and sheds dust for what it will squeeze | A pod keeps moving or drills: the crust is crossed, not parked on. A player on foot has no exemption: get off the crust |

**Ladder.** By hand: the pilot learns to keep the drill pointed down and the pod moving. There is no upgrade that lifts a rule, since the crust is what keeps the swap safe: the rules are the crust, not a hazard to buy off. The heat of the skating drill is the one number a radiator changes.

**Knobs (`LayerTuning`).** `grainPulseTicks` (100, 5 s), `grainSqueezeHull` (5), `grainSqueezeDamage` (4), `grainSkateHeatPerSecond` (4). At 5 hull a pulse a pod that parks in the crust loses a hull in 20 pulses (100 s); the breach crust takes 24 in one crossing, so a parked pod is the slow death and a crossing the fast one.

**Open questions.** Whether a decoy should squeeze less than a seam (it must not: a seam cannot be told from a decoy); whether the pulse should be heard from a distance (the warning creak is positional, so a player near a squeezed pod hears it too).

## The phonograph and the wax cylinders (#864, A)

**Problem.** The colony is quiet in the way an abandoned place is, and the user wants more of the unsettling. The oldest recordings there are, First Sounds' playbacks of Scott de Martinville's phonautograms (1857 to 1860, CC BY), are exactly that: warbling, ghostly voices from before recording was meant to be heard. They are a find and a place, never a rule.

**The pieces.**
- **A phonograph** a player crafts from planks, an iron ingot and a copper ingot (what the salvage crates give). A wax cylinder in it plays; an empty hand stops and starts it; a sneaking empty hand takes the cylinder out; breaking it drops the cylinder and stops the sound. It plays at the block, audible about 24 blocks out, with no "Now playing" text. A player who walks into earshot while it plays hears it start again from the top; its stop reaches only the players it was sent to.
- **Wax cylinders**, one recording each (Gamme de la Voix 1860, Jeune Jouvencelle 1857, Othello 1860), found in the lockers of wreck sites (about three in ten) and rarely in salvage crates (about one in twenty-five). Never crafted. "Au clair de la lune" is never one: it is the wreck's song (#861).
- **The colony's phonograph** on the Lamp and Pick's counter: Company property that holds a rack of the three (and, since #946, the doll and the nursery rhyme below), which cannot be ejected or taken. Each play starts the next. The whole charter shares it. Rarely, at night, with nobody in the room, it starts by itself: a check every 12,000 ticks (ten minutes) in the third of the sky's cycle round its darkest point, a 4% chance each, at most once a night, so about one night in four. Atmosphere only.

**Trade-offs.** None to pay: nothing here is power. The cost is the find (a wreck site's camp, a lucky crate), and a phonograph is a luxury in a bootstrap that wants every ingot for a pump motor.

**Knobs.** `SoundTuning.phonographRange`, the `ColonyTuning.phonograph*` fields, the crate pool's `random_chance` in `loot_table/blocks/salvage_crate.json`, the locker's in `loot_table/chests/wreck_locker.json`.

**Open.** The pencil path (#849) should pay out cylinders too. A fourth recording is one more entry in `RECORDINGS` in `tools/sounds/first_sounds.py`. "Au clair de la lune" (#861) is made there too but is never one of them.

## First Sounds in the dark (#866, A)

**Problem.** The wax cylinders (#864) are a find. The user also wants the oldest recordings there are to be a faint, building unease in the layers themselves, never noise. So they are heard rarely and far off, and the deeper the player is the more often and the more worn they come.

**The pieces.**
- **Fragments, not songs.** `tools/sounds/ambience.py` cuts short fragments (about 1 to 3 seconds; #946 added more: a syllable of Othello, a breath of the vocal scale, half a word of Tasso's Aminta, probably in Scott's own voice (First Sounds notes that he apologized in writing for reversing the word order, which indirectly names him as the speaker), the tuning fork surfacing from noise) and one warm-up crackle, from the same First Sounds recordings as the cylinders, each in the tiers it is made for. Its `ambience.json` holds every cut. The wreck's song (#861) is never one.
- **Three wears.** `faint` (layer 1): low-passed, distant, quiet. `worn` (the Old Workings): band-limited with crackle and a dropout or two. `broken` (everything deeper): slowed and pitched down, heavily filtered, gated dropouts and a stutter. The deepest words (Aminta) are only in the worn and broken tiers, and since #946 a human ear's phonautogram is broken only.
- **One client ticker** (`client/sound/AmbienceTicker`, per player, no server state: it is atmosphere and carries no rule) asks a pure `AmbienceScheduler` each tick. The gap per layer is drawn at random between two ends (`AmbienceTuning.layers`): layer 1 every 15 to 30 minutes, layer 2 every 5 to 12, deeper every 3 to 8. The surface and colony get none. A layer past the table takes its last entry, so a new layer is never silent and needs no code. A fragment never follows itself. If one falls due while the Lamp Hymn, a phonograph, a transmission or another fragment sounds (or ended within 10 seconds), it waits a drawn 20 to 90 seconds and tries again.
- **From the dark:** a place 12 to 28 blocks away, picked for rock between it and the player, then air, then no lamp, so it seems to come from behind a wall.
- **The Company horn** hangs from the roof over the middle of the punch clock's hall in Shift Change (layer 2), chosen because that hall holds the lore's still-ticking clock; the gallery is a dead end that few cross. A player within 24 blocks of it hears the fragments from the horn instead of from the dark (the layer's own or, since #946, one of the horn's own pool: see below), at the layer's own rate (the horn's timer replaces the layer's and never runs beside it; both are drawn again after every fragment, and the horn's gap is never shorter than the layer's). The one extra is the first fragment after arriving, not sooner than a minute: 1.3 seconds of crackle (the tuning fork's noise before it finds its note), then the fragment. It is scenery: no collision, instant to break, no drop, no rule.
- **Beside the biome's own sounds.** A fragment may land on a vanilla-style creak or knock of the layer's biome (`ambient.layer_*_creak`, `_knock`). That is by intent: the dark is allowed to be busy for a moment, and the quiet rule keeps only the hymn, the phonograph, the transmissions and other fragments apart.
- **Subtitles** explain nothing: "A voice, far off" and "Static".

**Trade-offs.** Nothing to pay and nothing to learn: it is never a signal, so a player who mutes the ambient slider loses nothing. The risk is annoyance, which the rates answer: the first layer is a thing a player hears twice in a long session and wonders about.

**Knobs.** `AmbienceTuning` (rates, retry, quiet, horn range and timer, distances); the volume and `attenuation_distance` of each event in `sounds.json`; each wear's numbers in `tools/sounds/ambience.py`.

**Open.** None left from #861: it took the ticker's quiet rule and playing code and kept its own pure decision (`RetainedWarning`), since the warning has no timer.

## Au clair de la lune (#861, A)

**Problem.** The oldest recordings are heard rarely and far off (#866), and the Retained (#449) are the one thing in the dark that comes with no sound at all. The user's call (2026-11-21): the 1860 phonautogram of "Au clair de la lune", "wreck first, then the dark". The song is learnt where it is safe, and then it is a warning where it is not.

**The pieces.**
- **Two variants**, both made by `tools/sounds/first_sounds.py` from one source (`SONGS`, never the cylinder set `RECORDINGS`): `song/wreck.ogg`, the phonograph's treatment on the whole 21.7 seconds, and `song/dark.ogg`, the opening line (0.1 to 4.1 s, up to the singer's first breath) low-passed and distant with a three-second tail and a long reverb, at about -30 LUFS (the ambience's faint and broken voices are -26 to -32; the wreck's is -19), with no wow, so that it is the same steady tune. Mono, credited in `CREDITS.md`, listed in `first_sounds.json` with its cut. They are the sound events `song.wreck` and `song.dark`: in no cylinder, no loot table and no random ambience pool.
- **The wreck's phonograph** (`wreck_phonograph`) stands in PROSPECTOR-0002's crash scar alone, on the far side of the pod from the breach (u 5, v 5) (Prospector's Run, layer 2: the wreck with one lamp still lit, beside Ines's log; no ordinary site has one, so the song stays rare and meaningful and the warning is not diluted), a block of the same Company grade as the colony's phonograph: unbreakable, no item, no loot, and no cylinder, so its song cannot be taken. A player within 14 blocks starts it (it is heard to 16); a player who walks in while it sings hears it from the top. A right click switches it off, or on again.
- **Off lasts until nobody has been within 14 blocks for five minutes** (6,000 ticks, counted from the later of when it was spent and when anyone was last near, so a visitor who lingers and steps out and back is not sung to again). A song that ends by itself is the same: it does not start again while a visitor stays. The next visitor, or the same one much later, hears it start. *Why:* a player who switches it off is not sung to again on the way out, so the off switch is believed; and the tune stays learnable for everyone. The two saved values are the game times it was last spent and last had someone near, so leaving the chunk's simulation or restarting does not make a switched-off phonograph sing at once (a playback is not saved).
- **The warning.** A Retained 16 to 32 blocks away that the player does not see (its head and its body centre are each outside a 70 degree view cone or behind rock) for two seconds, at most once per figure and once in 7.5 minutes (9,000 ticks), makes the dark's variant come from the figure, positional, as ambient sound. Per player, on the client, no server state, and the Retained are not touched: it reads them only. It is never random: with no figure near it cannot play. `RetainedWarning` (pure) decides; `AmbienceTicker` feeds it the figures and plays the sound, with the ambience's quiet rule (no overlap with the hymn, a phonograph, a transmission, a fragment or the song itself) and a longer one of its own: not for a minute after a wreck's phonograph sounds, which also restarts the two-second count. The song is learnt in the safe place first.
- **The margin note**, "If you hear the song and there's no radio, leave. —R.", is beside the paragraph of "Recovering Company Property" (chapter 7), which opens when the breach into the Old Workings is made, where the wrecks are. It is Roz's: it says what to do and not why.
- **Subtitles** explain nothing: "A voice, crackling" and "A song, far off".

**Trade-offs.** Nothing to pay, and nothing the player needs: a player who never hears it loses nothing, and one who learns it can leave a Retained's neighbourhood or light their pod. It is a cue, not a rule. The risk is a false teaching, which the rules answer: it plays only for a real figure, and never beside a wreck's song.

**Knobs.** `SoundTuning.wreckSong*` (range, trigger range, length, re-arm time); `WarningTuning` (ranges, cooldown, count, view cone, quiet after a wreck's song); the volume and `attenuation_distance` of each song in `sounds.json`; the dark's cut, tail and reverb in `tools/sounds/first_sounds.py`.

**Open.** The creatures session (#13) may later change how the Retained use the song (a figure that hums it, a sighting that ends it). The cue is a client reading of the figures and needs nothing from them. The story bay is drawn from the choice of the colony's pad, as its lamp is, so it has the phonograph whenever it has the lamp; no fallback bay is needed. The warning's suppression after a wreck's song is global (any `song.wreck` heard, one minute of grace), not by distance, which is enough while one phonograph sings; more would need a distance rule. Seen is a 70 degree view cone, not the render frustum.

## The punch clock that calls the hours (#938, A)

**Problem.** The lore's "punch clock still ticking" (Shift Change, layer 2) has only ever been a lit block. The user's call (2026-11-22) was to use the old recordings more widely, and Frank Lambert's 1878 talking clock, a lead cylinder of him calling out the hours (and skipping ten), is the obvious one for a clock. It must stay rare and a little wrong.

**The pieces.**
- **The clock** is a Company punch clock block (`company_clock`, scenery like the horn: no collision, instant to break, no drop, no rule) that the PUNCH_CLOCK hall places before its lit one, a few blocks from the PA horn.
- **Rare:** a player within 24 blocks of it may hear it call an hour. `ClockCaller` (pure, in `src/main`; `AmbienceTicker` feeds it and plays the sound) draws the gap between 30 and 90 minutes of play, so about one call an hour, the first not before five minutes. Its timer runs only while a player is near and is kept when they leave, so a visitor passing through hears nothing and one who lingers hears it. It has no period to learn. It waits (a drawn 20 to 90 seconds, then tries again) while the hymn, a phonograph, a transmission, a fragment or a song sounds, and the ambience's own fragments wait for it.
- **Right, wrong or skipped:** about 40% of the calls are the world's hour on a twelve-hour dial (0 is six in the morning; midday and midnight are twelve), 40% another hour, and 20% the hour before and then the hour after, the true one missing, as Lambert skips ten. A call is never the same hours as the one before, whatever the hour is.
- **The sound is Lambert's own voice.** One event per hour, `ambience.clock.hour_N`, each the word of Frank Lambert's 1878 talking clock (a lead cylinder; the recording skips ten, so there is no hour 10). `tools/sounds/lambert_clock.py` cuts the eleven words of the recording's clear section (0:22 to 0:33) into `clock/hour_N.ogg`, mono, levelled to -30 LUFS under -1 dBTP, and `tools/sounds/lambert_clock.json` records the source URL, its sha256, its tags verbatim and every cut. The mp3 is never committed. The recording carries a do-not-distribute notice; it is published here at the user's direction (see `CREDITS.md`).
- **Ten.** The clock never calls it: at ten a call is never the right one and is the hour before and then the hour after (nine, then eleven), or a wrong hour; a skip or a wrong call never strikes ten either.
- **Deep fragments:** `ambience.clock.fragment` is one more voice in the `broken` tier's pool (four cuts of the recording's indistinct sections, slowed, pitched down and broken up by a gate), so in the layers below the Old Workings the ambience's draw sometimes gives it from the dark, rarely and never twice in a row, like any fragment.

**Trade-offs.** Nothing to pay and nothing to learn: it is never a signal. The wrong hours are the point, and they teach nothing false because nothing depends on the hour. The risk is annoyance, which the rate answers.

**Decisions.** The per-hour cuts (`HOURS_CUTS`) were mapped from the loudness envelope, not by ear: 12 bursts were found in the clear section for 11 hours, and the first 11 are used. They want a listen. The clock lives in the layer-2 hall only: the colony is the safe hub, and a second clock would dilute a place. The deep layers get the clock as fragments from the dark instead of a clock to find.

**Knobs.** `ClockTuning` (range, gaps, shares of right, wrong and skipped calls, the word length); the volume and `attenuation_distance` of each event in `sounds.json`; `HOURS_CUTS`, `FRAGMENT_CUTS` and the target level in `tools/sounds/lambert_clock.py`.

**Open.** The Lambert cuts want a listen (a bad cut is one edit to `HOURS_CUTS` and a re-run). A clock in a wreck or the colony is one more `company_clock` in a structure.

## More early recordings (#946, A)

**Problem.** The first three cylinders and the ambience (#864, #866) draw on a handful of Scott's phonautograms. The oldest recordings there are are more than that, and more of them would make the dark stranger without making it louder.

**The pieces.**
- **Deep fragments.** Six more fragments, in the `broken` tier only (a count that will drift: read `FRAGMENTS`): Lucae's 1862 phonautogram made with a human ear (the oldest and the deepest, so the first layers never hear it), the "Ki!" and tuning fork of Donders' 1865 noematachogram, Morey's 1874 "oo", and the 1860 vocal scale with its crosstalk, and two cuts of a far-off choir (the chorus conducted by August Manns, recorded on an Edison cylinder in 1888, sung from "Israel in Egypt"), heard as a choir far below. A hymn or a choir is found material, which LORE guardrail 4 now allows. Cut to 1 to 2 seconds and worn as the others are.
- **The horn's pool.** The Company horn (#866) plays, after its static warm-up, either a fragment of the layer's tier or one from a pool of its own that the dark never plays (`AmbienceFragments.hornPool()`, events `ambience.horn.*`): Pouillet's 1850 diapason scale, a train on the elevated railroad (1878) and its test voices, and the Volta Laboratory's barometer (1884). They are worn as the Old Workings' are and sit near -29 LUFS. The scheduler holds the pool apart from the tiers (it is not a depth), so the dark cannot name it; near a horn each fragment of the layer's tier and of the pool is as likely as the next. The rates do not change.
- **Five more cylinders.** Counting (about 1881), the Hamlet soliloquy (about 1884), Sullivan's toast at Little Menlo (1888), Edison's "Around the World on the Phonograph" (1888) and "The Lost Chord" (1888), each a whole recording in `tools/sounds/first_sounds.py` with the cylinder treatment, trimmed to its strongest 15 to 30 seconds, both ends in a pause so no word is clipped (counting and Hamlet are shorter and whole), and levelled with the first three (no louder than about -13.5 LUFS, true peak under -1 dBTP). They are found in wreck lockers and salvage crates like the first three, one more entry in each table's cylinder pool: the chance of a cylinder is the same, and only the choice among them widens. The colony's rack gets only the two below. The tooltip is the title and the year.
- **Two for the colony only (at the user's direction).** The Edison talking-doll prototype's "Twinkle, twinkle, little star" (1888, 13 seconds, whole) and the Volta Laboratory's nursery rhyme as the machine winds down (1885, the first 24 seconds, ending in a pause) are appended to the colony phonograph's rack (`Recording.COLONY_RACK`), so they play in the Lamp and Pick. LORE guardrail 6 keeps a child's rhyme out of the deep: neither is in a wreck locker, a salvage crate or any ambience pool, and tests hold that.
- **Credits.** One `CREDITS.md` entry per source, in the form its holder gives. The Volta and Edison files state no licence, so they are credited and linked with none claimed.

**Trade-offs.** A player now finds a cylinder they cannot hear in the colony, and a given cylinder in a locker is rarer (one in eight, not one in three). Florence Nightingale's 1890 recording was not obtained (Wikimedia refused the download), the doll and the nursery rhyme are the colony's alone under LORE guardrail 6, and the Edison doll's "Now I lay me down to sleep" was not obtained: its NPS page says "The requested video is no longer available", and no audio link is in the page or its index.

**Knobs.** The `FRAGMENTS` and `SOURCES` in `tools/sounds/ambience.py`; the cylinder entries in `RECORDINGS` in `tools/sounds/first_sounds.py`; the two loot tables' cylinder pools; each event's volume in `sounds.json`.

**Open.** A sixth cylinder (Nightingale) is one more `Recording` entry once its file can be fetched and its licence read.

## Grained crust decoys (#216, A)

**Problem.** If only seams were grained, the first grained crust a player met would show them where a seam is. A seam then needs decoys among the other crusts that follow the same four rules.

**The draw.** Each layer's floor is a boundary. One hash of the world seed and the boundary's own Y (the lowest row of its crust) decides it, and about a third come out grained (`grainDecoyChance`). The Y is the identity, not the band's place in the list: the bands are fixed in Y, so a band added anywhere redraws no other boundary, and no chunk is asked: every chunk reaches the same answer. A chunk pass (`GrainedCrustPass`, a placed feature of the unbuilt-depth biome, which every column of the campaign world holds) swaps the breach crust that the material rule lays for the grained crust where the draw says so. The grained crust takes the breach crust's place in the floor rows, so it carries the same hardening (#1110 below): bedrock's blast resistance, immovable, and wither- and dragon-immune.

**Layer data.** A `deepcharter:bands` layer takes `floor_crust`: `draw` (the default), `normal` or `grained`. A seam's layer sets `grained`; the first breach (layer 1 to 2) sets `normal`, because handbook chapter 8 teaches it. Layers 2 and 3 say nothing of their floors, so both are drawn, and only layer 1's floor is `normal`. No seam's layer data exists yet (seams are #217), so nothing sets `grained` in the shipped data.

**The rules a grained floor keeps.** A grained floor is as hard to get through as a breach crust, or a player could skip the breach by picking through it. A hand tool treats it as a pod-only block at the same cost (`HandBreak`, ADR 0069), a charge does not open it (it is not Densestone or natural rock, and it has bedrock's blast resistance), and the drill refuses the last layer's floor whichever crust it is (`PodDrill`), so the protection never depends on the last floor's layer data. A drill bores a grained floor above the last layer as any rock, with none of the breach crust's hull damage.

**Ladder.** None: a decoy is the same block with the same rules as a seam, so no counterplay tells them apart. A decoy that squeezes less would give the seam away.

**Trade-offs.** A decoy costs the player nothing they would not pay at a seam, but it is a crust that the drill must bore straight down through, and one a pod cannot park on. The drill takes no crust hull damage through a grained crust (that is the breach crust's), only the squeeze if the pod stops. A generated grained crust next to fluid already in the world is not flagged changed (worldgen sends no neighbour update), so it absorbs only once that fluid flows; crust rows are rock-sealed in practice.

**Knobs.** `grainDecoyChance` (1/3). **Open questions.** None.


## Company rations (#838, A)

**Problem.** A new player's first playtest found no food anywhere and starved before reaching the first crop. The surface has no animals or plants, and the first terminal repair takes real time.

**The answer.** The Company feeds its hands, in five sources, two of them endless (the canteen and stalk mash). All of it is free: no money, no charter state.
- **Starting tins.** Every player is given 3 Company rations once, with the handbook on first join. A ledger on the player (`ColonyRations.LEDGER`, kept on death) records it, so a later join, a death or a respawn gives none.
- **Ore cars.** Each ore car on the colony's track holds 2 tins, a one-time find for whoever opens it first. The car's block state `looted` stores it (the world holds only the block), and a looted car is drawn without its heaped ore. A later use says it is empty. Per car, not per charter or per player: it is a find, the cars are few, and the crew shares it.
- **The canteen.** A dispenser in the Lamp and Pick gives a ration on every use, with no limit and no record (#1439: one a day was too little for a hungry player, and the limit stopped no problem). It gives no light, so the bar stays a dark room.
- **Crates.** A salvage crate holds one ration one time in four.
- **Stalk mash.** A fungal stalk cooks into stalk mash on a campfire (30 s) or in a smoker (5 s). It fills little (3 hunger, little saturation), so a ration is better, but it never runs out. The furnace still turns a stalk into charcoal (the campfire's fuel), so the recipes do not clash.

**Trade-offs.** The ration fills as much as bread (5 hunger, 4 saturation) and a stack of them keeps, so a dig is feedable. Food is free at the colony, so hunger costs a trip back to the Lamp and Pick, not money: the pressure is how far a dig runs from the canteen and how many tins it carries.

**Knobs.** `ColonyRations.STARTING_RATIONS` (3), `OreCarBlock.TINS` (2), the crate's `p` (0.25) in `salvage_crate.json`, the food values in `ColonyRations`, the cooking times in `stalk_meal_*.json`.

**Open questions.** Should a charter's hangar or an outpost have its own canteen? Should a ration spoil, so a stockpile is not free? Not now: both add a system for no problem seen yet.

## The regolith slump (#836, A)

**Problem.** The user's first playtest: "regolith should fall like sand". Plain regolith is the surface's loose skin, one block thick over the packed layer, and a block that hangs in the air over a cut looks wrong. Making it fall also gives the surface a hazard of its own: a shallow bore under the skin brings the skin down into the tunnel.

**What the material does.** Loose regolith of every colour is a falling block, as sand is: the plains' `regolith`, the mesa's `ochre_regolith`, and any colour added later (#1588). `regolith_packed` and `regolith_rock` are not, so a deep shaft's walls, the colony pad (its regolith, and the mesa's ochre where a build keeps it, always lies on dirt, packed regolith or rock) and anything placed on the pad hold. A fall is only started by an update to the block or the one under it, so generation, which writes blocks without updates, does not bring overhangs down.

| Situation | What happens | Counterplay |
|---|---|---|
| A bore or a hand cut leaves the skin with air under it | The skin falls into the cut and lands on whatever is under it | Cut deeper, through the packed layer, where the walls hold; or leave the skin standing and cut under packed |
| The skin falls where a pod sits | The pod refuses the block: it spills as an item of its colour and never lands inside the pod | None needed: a slump cannot bury or trap a pod |
| A shaft goes straight down from the surface | The skin round the shaft keeps its support, so it stands | None needed |

**Ladder.** By hand: the pilot learns to bore below the skin, or shore a cut with packed regolith (a placed block does not fall). There is no upgrade, since the hazard is cheap: loose regolith in a tunnel is dust the drill clears like any block.

**Decisions (A).**
- Every colour of loose regolith falls (the user, #1588): falling is a property of regolith, not of one colour. A colour is a block named `regolith` or `<colour>_regolith`, registered through `SurfaceBlocks.registerRegolith`. `RegolithFallTest` walks every block of ours named for regolith and fails one that hangs or is not the plains' block, unless it is a named holding layer (`regolith_packed`, `regolith_rock`, which the user kept holding). The spec sheets say which is which: loose regolith "falls like sand when nothing holds it", packed "holds, so shore a cut with it". The mesa's surface lies on the packed layer as the plains' does, so its ground and a colony graded into it hold. #836 made only the plains' kind fall, since its issue named the plains only.
- A pod in the landing cell refuses the block, which spills as an item, rather than sitting inside it. Minecraft's falling block ignores entities when it lands, so a slump could otherwise leave the pod embedded.
- The dust a falling block kicks up is the average colour of that colour's textures (`0x94482F` plain, `0xBF8E54` ochre).

**Knobs.** None: the behaviour is the vanilla falling block's. The dust colours are the arguments of `SurfaceBlocks.registerRegolith`.

**Open questions.** Whether a slump should cost the pod something (a hull knock, a slowed drill) so a shallow bore has a price; whether the scanner should show a thin skin over a cut. Neither is built.

## Hard rock and the hand drills (#1647, A)

**Problem.** The user found mining dark shale with a pickaxe at a depth of about 1,000 feet felt wrong. Until #1647, layer 1 broke at vanilla speed all the way down, and then every hand tool could brute-force the rock below at 60 s and a ruinous cost ([ADR 0069](../adr/0069-a-hand-tool-can-brute-force-a-pod-only-block-at-a-ruinous-cost.md), #858). There was no gradient, only a step. The user's design: hand mining gets slower through layer 1 and stops at layer 2, and a costly hand-tool ladder goes deeper. Their rule: an iron pick digs all the way through the first zone, the Topsoil Claims ([ADR 0131](../adr/0131-hand-tools-slow-through-layer-one-stop-at-layer-two-and-dear-drills-go-deeper.md)).

**Ladder.**
1. **By hand: slowing, then stopped.** The Topsoil Claims are vanilla speed. Below them a pick takes twice as long every 24 rows, and Efficiency and Haste stop counting. By the floor of layer 1 a pick is 37 times slower, which is pointless but still possible. From layer 2 down no vanilla tool bites at all: crust, Densestone and deep rock give it no progress.
2. **A drill, bought.** The repair station's hand drill ($2,500) cuts layer 1 at 1.5 s a block whatever the depth, and layer 2 at 8 s. The rock drill ($12,500) cuts layer 1 at 1 s, layer 2 at 4 s and layer 3 at 10 s. Both wear out (400 and 800 blocks) and nothing lifts that: no enchantment, and no anvil, grindstone or crafting grid combines two. Both drop the ore, and never cut crust or Densestone.
3. **Mastery** is the pod: the Mole drills layer 2 rock with no slowdown by depth, carries the ore home and crosses the crust. The drills are for a pocket the pod cannot reach, a tunnel on foot or a spare hand; never the way down.

**How the player is told** ([ADR 0131](../adr/0131-hand-tools-slow-through-layer-one-stop-at-layer-two-and-dear-drills-go-deeper.md) has the whole cue design). On the first slowed swing, a chat line says the rock hardens below the Topsoil Claims, a pick stops at layer 2, and neither a pod's drill nor a hand drill slows. The slowdown is said from 1.5x, with one decimal under 2x. A swing at slowed rock puts "Hard rock: Nx slower by hand" on the action bar when the figure changes, so it never keeps pushing the suit's air line off the bar. The crosshair readout says the same while the player looks at it. A refused swing makes no crack, says why in chat once a session (too hard to dig by hand, below this drill's reach or every drill's, or a crust no hand tool cuts), and echoes the short reason on the action bar at most every 3 s, only when the readout is not already saying it and no other line is still on the bar. A drill's tooltip and spec sheet give its reach and its time a block in each layer.

**Trade-offs.**
- The drills are dear on purpose: the hand drill is about 5.5 Mole layer 2 runs and twice a tier 3 pod drill, the rock drill about 28 runs. A drill's block is 8 or 10 times a pod's time, with no hold and no fuel.
- Efficiency no longer helps below the first zone, so an enchanted pick gains nothing there; the gradient would be pointless otherwise.
- (A) The ores join `mineable/pickaxe`. A pick broke them at a fist's 4.5 s before, which made ore the slowest block in the first zone.
- The drills are sold at the repair station, the shop for on-foot tools (the tether, the bolt driver); the user confirmed it on #1647.
- (A) Placed stone and deepslate count as rock: in layer 2 and below they are pod, charge or drill only.
- (A) The default build gets harder in one place: brute-forcing crust or Densestone by hand is gone.

**Knobs (`HandBreakTuning` in `LayerTuning`).** `doublingRows` (24), `shownFrom` (1.5), `refusalEchoTicks` (60), `handDrill` and `rockDrill` (`DrillTier`: `uses`, `ticksPerLayer`). Prices are `Consumable.HAND_DRILL` and `ROCK_DRILL`.

### Pacing, in player units

| Row | Value | |
|---|---|---|
| Iron pick, ore at the Topsoil Claims' floor | 15 ticks (0.75 s) | Measured (`HandDepthTest`) |
| Iron pick, rock one doubling (24 rows) below | 15 ticks (2x) | Measured (`HandDepthTest`) |
| Iron pick, rock 72 rows below, real client | 1/60 a tick (8x) on the client and the server alike | Measured (`HandBreakIronClientTest`) |
| Iron pick, last rock row of layer 1, with or without Efficiency V and Haste II | 278 ticks (37x, 14 s) | Measured (`HandDepthTest`) |
| Any vanilla tool, layer 2 rock | never | Measured (`HandBreakTest`) |
| Hand drill, layer 2 rock, real client | 1/160 a tick (8 s) on the client and the server alike, then the block goes | Measured (`HandBreakClientTest`) |
| Hand drill price | 5.5 Mole layer 2 runs | Measured (`EconomyAffordabilityTest`) |

**Open questions.** More drill tiers once layers below 3 are built. Whether a drill should cut grained crust at a seam. A drill head as a pod part that shares the ladder.

## The navigator's sonar (#988, A)

**Problem.** The Prospector's second seat has been a passenger seat since #507. SPEC section 8 gives it a job: the navigator, who sees what the pilot cannot, and is loud for it. This is the first crew seat with its own tool, and the ground #924 (creature signatures) and the Sleeper's answer to noise build on.

**The tool.** The navigator presses V (the ping key). The pod pays power, a ring goes out, and the scope on the navigator's screen (left edge, a round plan view, the pod at the middle and facing up) fills with echoes. The pilot's scanner and Ribbon are not touched; the scope is the one thing only the navigator sees past the headlights.
- **Echoes are contacts of four kinds, drawn as four shapes** so they read without colour: ore (filled square), gas (hollow square), an empty cave (small dot), something that moved (cross). A tick over or under a shape says it is 2 or more blocks above or below the pod.
- **Ambiguous on purpose.** A block echo is a 4-block cell of the world's grid, reported at its middle, so the navigator knows the neighbourhood and not the block. A cell with any ore in it is ore; else a cell with a gas pocket is gas; else a cell at least half air is a cave. Gas reads as gas only inside 12 blocks: farther off it reads as an empty cave, the SPEC's ambiguous echo, so the navigator has to get closer or listen for the hiss. A creature's signature is data: see [Sonar signatures and the lure](#sonar-signatures-and-the-lure-924-a).
- **Cells within 6 blocks of the pod are silent**: its own cab and bore are not a cave. Chunks that are not loaded return nothing, as the scanner shows them. A ping returns at most 32 echoes: what moves first, then ore, gas and open space, nearest first.
- **Marks.** The navigator looks toward an echo (within 12 degrees of the look) and presses G: it goes on the HUD of everyone riding the pod as a diamond in its kind's colour with its kind and distance, at the screen's edge toward it when it is off screen or behind. A mark holds a minute and outlives the echo it came from, so the pilot flies by it after the next ping. A pod holds three; a fourth drops the oldest; G toward a marked echo (even after its echo faded) takes its mark off. A pod takes a mark at most every 5 ticks; a refused one changes nothing and syncs nothing. The server checks the seat and that the echo is on the pod's picture.
- **Costs and refusals.** Power: a ping takes 0.4 L from the tank and never takes it under the pod's urgent-fuel reserve (6%): the navigator cannot ping the pod dry. A pod without power cannot ping. The sonar rings for 4 seconds before the next ping. Each refusal says why on the action bar.
- **Loud.** The ping plays a sound at the pod and fires `SonarEvents.PINGED`, a noise 48 blocks wide: twice what the ping sees. The Sleeper's answer it ([below](#sonar-signatures-and-the-lure-924-a)).

**Ladder.** By hand: ping and read, mark what the pilot should fly to or from. A part: passive listening (silent, short range; #1028, not built) and the sonar burst (#928). Mastery: the robot navigator (`robot-crew`) pings on a fixed timer and cannot stay quiet; it calls `PodSonar.ping(pod)`, which asks nothing of a seat.

**What sonar reveals against the scanner.** Ore: the scanner shows ore at every tier, as a one-block slice in the pod's facing plane; sonar's ore echoes are 3D (a 24-block radius, coarse to a 4-block cell) and need no scanner part, so they reveal no ore the scanner hides, only more of it at less precision. Gas: the scanner shows gas pockets only from tier 3 (`ScannerTuning.gasTier`), and a pocket otherwise looks like stone. Sonar does reveal gas pockets, within 12 blocks, with no scanner tier. This is chosen, not matched: SPEC section 8 names gas among the navigator's echoes, it needs a Prospector with a navigator, it is ambiguous beyond 12 blocks, and it costs power and noise. It makes the Prospector's navigator a second gas counter beside the tier 3 scanner and the seep sounder; if playtests find gas trivial on a Prospector, lower `gasResolveBlocks` or make gas resolve only from the scanner's tier.

**Who gets the state.** `pod_sonar` syncs to every client tracking the pod (`AttachmentSyncPredicate.all()`), not only its riders. Fabric offers `all`, `targetOnly` and `allButTarget`, and the interface is a plain `BiPredicate`, so a "riders only" predicate is one line, but it is evaluated only when tracking starts and when the value changes: a player who boards later gets nothing until the next ping or mark, and there is no public resend. A navigator who boards a pod with marks set would see none. Left as `all()`; the data is a few dozen bytes on ping and mark.

**Trade-offs.** Power from the tank the pilot also needs; noise that calls the Sleeper's once #924 lands; the navigator's eyes on the scope and not the view; a mark list of three.

**Hooks.** `SonarEvents.COLLECT` (a listener adds echoes with a `SonarKind` to the sink: a Sleeper creature a real echo, the hollow ones none, a Company machine ore), `SonarEvents.PINGED` (the noise: the ping carries its origin and `noiseBlocks()`, and `SonarPing.hears` is the distance test; `SonarLure` is its first caller), the entity tags of [the signatures](#sonar-signatures-and-the-lure-924-a) for the plain case, and `PodSonar.State` on the pod (synced, versioned) for anything that reads what the pod holds. Passive listening (#1028) is a ping that skips the sound and `PINGED` and uses a shorter range: `SonarTuning` is the record to extend. The robot navigator (#1029) calls `PodSonar.ping(pod)` on a timer.

### Pacing, in player units

Each row is asserted in `PodSonarTest`. *Measured*: read off the running game (the tank's own reading, the world clock, the event a listener receives). *Modelled*: worked out from the tuning tables, not run.

| Row | Value | |
|---|---|---|
| Power per ping | 0.4 L, 4% of a stock 10 L tank | measured (the tank before and after a real ping) |
| Pings from a full stock tank to the 6% reserve | 23 | measured (pinging until refused, the wait cleared between) |
| What a ping costs in the pod's other burn | 6.3 s of idling, 2.1 s of driving, 1.3 s of drilling | modelled (0.4 L over 0.063, 0.19 and 0.32 L/s) |
| Pings in one tank pinging as soon as the sonar clears, idling between | about 14, over about a minute | modelled (9.4 L usable over 0.1 L/s of pinging and 0.063 L/s of idling) |
| Range | 24 blocks to the middle of a cell: the farthest echoing ore cell was 22.8 blocks off, the nearest silent one 26.6 | measured |
| Noise radius | 48 blocks | measured (the event's radius, and `SonarPing.hears` at 48 and at 48.01) |
| An echo shows | 200 ticks, 10 s | measured on the world clock (the picture clears on tick 200 or 201) |
| Sonar rings between pings | 80 ticks, 4 s | measured (refused on every tick before 80, accepted on it) |
| A mark holds | 1200 ticks, 60 s, three at a time | measured (lapses on its tick; the fourth drops the oldest) |
| Server cost of a ping | 2.8 ms for the first ping in a cold test JVM | measured (one reading, logged as `[sonar]`, not asserted) |

A default build is not harder than on main: nothing changes for a pod with no navigator, and a navigator who never pings spends nothing.

**Knobs.** `SonarTuning` (range, noise, power, wait, lifetime, cell, blind zone, gas distance, moving speed, echo cap, mark life, marks, aim) and `theme/sonar.json` (the scope's look). **Open questions.** Should the ping's cost grow with depth? Should a ping light the echoes' cells for the pilot's lamps? Should marks be shared between a towed pair? None is built.

## Sonar signatures and the lure (#924, A)

**Problem.** The navigator's sonar is how a crew senses the Sleeper's defences, and its blind spot is what keeps Moloch's things unsettling ([CREATURES.md](../CREATURES.md#2-the-three-families)). A ping must also be a decision: it is how you see them and how you call them.

**Signatures are entity tags** (`data/deepcharter/tags/entity_type/`), so a new creature joins with a line of JSON and the sonar never changes:
- `sonar_echoes`: real things, the Sleeper's creatures and gnawers. An echo at the creature's block, **moved** when it goes faster than 1 block a second, else a still contact (an ore return: a body standing still is a dense return). A creature on the ground is judged by its horizontal speed, so gravity does not make a standing mob read as moving. It ships empty: no Sleeper creature is built yet (Drifters #918, gnawers #936); its first member is a line here.
- `sonar_ore`: Company machines, an ore echo at any speed, as the pilot's scanner reads them. Tallies.
- `sonar_hollow`: Moloch's things, no echo. The Retained (`lampless_figure`); masks join when built. It wins over the two tags above, so a type in a broad tag can still be silenced.
- `sonar_cave`: things that read as an empty cave at any speed (CREATURES.md's Drifters: "sonar reads one as empty cave"). The Drifter, since #1028 (it had been named in an old tag the sonar did not read).
- `sonar_hears`: creatures a ping draws. It ships empty, for the same reason.

The tags map to kinds in one table (`SonarTags`), the first match deciding: hollow, ore, cave, echoes. A creature that joins a tag brings the attribute the tag needs: for `sonar_hears`, a follow range of at least the noise radius (checked by a test over the shipped tag).

**The lure.** On `SonarEvents.PINGED`, every creature in `sonar_hears` within the ping's noise radius (`SonarPing.hears`: a straight line of 48 blocks, through rock) gets a navigation to where the ping came from, at its own full pace. The order holds for `SonarTuning.lureTicks` (200 ticks, 10 s, CREATURES.md's ten seconds of silence): while it holds, a creature whose own goals have sent it elsewhere is sent again within 10 ticks, and a new ping refreshes the hold. After it the creature is left to its goals, and what it does on arrival is the creature's. A creature's pathfinder is also capped by its follow range, so a Sleeper's creature sets a follow range of at least the noise radius (48 blocks) in its attributes to come the whole way; one with a shorter reach comes as far as its path goes and stops (the measurement below).

**Ladder and trade-offs.** By hand, ping and read, and pay for it in who comes. The listening part (#1028) is the quiet way; the sonar burst (#928) the loud one; the robot navigator (#1029) cannot choose. No new cost: the noise was already there, and now something answers it.

**Pacing, in player units.** Asserted in `PodSonarTest`, with a husk (a walker with no goals, follow range 35) standing in for a Sleeper's creature. *Measured*: read off the running game. *Modelled*: worked out, not run.

| Row | Value | |
|---|---|---|
| Who hears a ping | tagged creatures within 48 blocks, in a line through rock; a tagged one at 52 blocks stayed, an untagged one inside the noise stayed | measured |
| The edge | 48.00 blocks hears, 48.01 does not | measured |
| A walker from 36 blocks off at the hull | 375 ticks, 19 s: the husk's own pace, about 1.7 blocks a second over the 31 blocks it had to cover | measured (one husk in a straight 7-block-wide corridor) |
| A walker heard from 47.5 blocks, follow range 35 | walked 34 blocks and stopped 13.9 blocks off | measured: why a Sleeper's creature sets its follow range to 48 |
| The hold | a cow with all its own goals, taken off the ping at tick 13, was heading for it again within 10 ticks; 40 ticks after the 200-tick hold it was left alone | measured |
| A walker at a player's walking pace (4.3 blocks a second) from the edge of the noise | 11 s to cover 48 blocks | modelled |
| What the navigator can do with it | ping, mark, and the pilot has about the time it takes the nearest one to cross the gap | modelled |

A default build is not harder than on main: no Sleeper creature is shipped, so nothing yet answers a ping. The first (#918) makes it so, and states its own pacing.

**Knobs.** `SonarTuning.noiseBlocks` (48) is the radius, `lureTicks` (200) the hold; the tags are the signatures. **Open questions.** Should a ping also wake things that are not the Sleeper's? (CREATURES.md says the sonar burst does.) Neither is built.

## The first tank, and no Company recovery (#963, #1430, A)

> **Superseded in part by [#1596](#fuel-lasts-30-shorter-and-the-tank-ladder-is-flatter-1596).** The burn rates, the minutes a tank lasts ("four minutes" below is now three) and the trip table here are #963's. The no-recovery rule stands.

**Problem.** The third playtest: the first pod "can only dig like 10 blocks before it runs out of fuel", then sits dark at the bottom of the shaft. The burn rates came from the original's per-second values (0.063, 0.19 and 0.32 L/s on a 10 L tank), but our drill takes 2.4 s a block in layer 1 (24 ticks of stone, slowed by depth, plus the pod's settling), so the same seconds bought far fewer blocks. Nobody had measured a tank in blocks. And a pilot who ran dry, broke and alone had no way out at all: #963 first answered that with a Company recovery, which #1430 took out again (below).

**Measured** (`PodFuelTripTest`: the real stock pod, the real drill and a scripted pilot's inputs, in plain layer 1 stone; the pad is the top of layer 1, so a trip starts with the braked fall to the stone).

| One full tank | Before (10 L, 0.32 L/s drilling) | After (10 L, 0.046 L/s drilling) |
|---|---|---|
| Straight bore down layer 1 | 13 blocks, 31 s of drilling, then stranded | 93 blocks, 230 s, then stranded |
| First trip: 40 blocks down, a 6-block side tunnel at 20 and at 40, home on the rotor | 42.0 L, 152 s: four tanks, and a stranding at 38 s | 6.0 L, 152 s, home with 40% of the tank |
| What a tank of that mix lasts | 0.6 min | 4.2 min |
| Climb home from 40 blocks down | 3.4 L in 18 s | 0.48 L in 18 s |
| Low-fuel tone (21%) | 2.1 L: 0.6 of the climb home | 2.1 L: 4.3 times the climb home |
| Tank tiers 1 to 6, minutes of that mix | 0.9, 1.5, 2.4, 3.6, 6.0, 9.0 | 6.3, 10.5, 16.8, 25.2, 42.1, 63.1 |
| Reserve tank (+25 L) | 2.1 min | 14.7 min |

**The retune.** The three burn rates fall to 0.009 idle, 0.027 moving and 0.046 drilling (a seventh of the original's), and nothing else moves: not the tank (10 L), the litre price ($1), what a fuel item gives, the reserve tank's 25 L or the tank ladder's ratios, so every one of those keeps its meaning and each tier still multiplies the minutes (1.5x, 1.7x, 1.6x ...). The rate was the wrong number, not the tank. Pins in `PodFuelTripTest`: 60 to 98 blocks and 180 to 360 s of drilling from a tank (so it still runs dry); the first trip home with 30% left and 3.5 to 6 minutes of its mix in the tank; the tone leaves twice the climb home; each tier and the reserve at least 1.4x. The issue asks the first trip to carry "3 to 4 minutes of mixed play": the scripted pilot is quick (the trip is 2.5 minutes), so the target is read as a tank of 3.5 or more minutes of that mix, because a human is slower than the script and spends the slack.

**What it moves in the economy.**
- The Densestone cutter (tier 3 drill) burned three times the drilling rate. That multiplier is now 21, so the cutter burns what it did and a bitten slab still costs about a blasting charge (`PodRockBiteTuning`).
- The economy is counted in runs, and a run was a whole tank. With a seventh of the burn a tank is seven runs of fuel, but the bay (7 slots on a stock pod) and the drill's minutes still make a run, so `EarlyRunModel` keeps a run at the trip a seventh of a tank pays for (`PRICING_RUN_TANK_SHARE`): its slabs are as they were (48 and 31) and "runs to afford" means what it did, so no part price moves for pacing. A run nets 10% more (fuel is cheaper: $455 against $413 from the outpost, $370 against $348 from the surface), so the matter transmitter, the one price at the top of its band, went from $1,500 to $1,650 to stay at 3.6 layer 2 runs.
- Fuel is cheaper to burn and as dear to buy: a tank is $10 and lasts four minutes, where it was $10 for 31 s of drilling. Fuel is still the clock; it just no longer ends a first trip at the 10th block.

**Harder or easier.** Easier on the first hour (a first tank carries a real trip), and about 10% easier on money per run. Nothing is harder.

**No Company recovery (#1430).** #963 shipped a Company winch crew: a minute after a pod stranded with its pilot aboard, the crew hauled pod and pilot to the colony for $30 a layer, with the hull paying what the account could not ([ADR 0073](../adr/0073-the-company-winches-a-stranded-pod-home-for-a-fee-that-the-hull-pays-when-the-account-cannot.md)). The user took it out after the friends-server playtest: a paid rescue makes stranding too easy ([ADR 0104](../adr/0104-a-stranded-pod-is-the-players-to-get-home-and-the-company-sends-no-crew.md)). There is no rescue, free or paid, and no guaranteed way out in its place. A stranded pod stays dark where it stopped until it is refuelled (a fuel item or a reserve tank) or a crewmate tows it home; the pilot can also leave it and come back with fuel, where the shaft allows. #963's case, a solo pilot dry at the bottom of a shaft with nothing, can now cost the pod and its ore. Not getting stuck is the player's job, and that is the mechanic.

**Amended for #1434: a parked pod burns nothing.** The user's call (2026-11-25, from a playtest): the idle burn runs only while a player is aboard, pilot or passenger. A pod with nobody aboard burns no fuel, so a pod left at the pad, in a shaft or under tow keeps its tank; on a tow the tower burns its own fuel, as before. A pilot who logs out takes a solo pod with them, so it burns nothing; with others aboard, the pod burns for them. Only the burn stops: the pod stays powered, and these side effects are accepted: a parked pod with a lights part keeps lighting its area indefinitely, which suppresses vanilla mob spawns nearby and lifts the dark for `Tally.drawsOnFoot(Player)` near it; the tether winch stays free while the pilot is out on foot, which is what the tether is for (park at a shaft top and winch back up at no cost); creatures are unaffected, because `LamplessFigure.draws` and `Tally.draws(pod)` need a player rider. Fuel is still the clock of a trip, because a trip has someone aboard. Pin: `PodCargoFuelTest`.

**Trade-offs.** The fuel clock now has teeth: the beep is an order, and the retune above is what makes it fair, since a first tank carries a real trip and the tone leaves four times the climb home. The reserve tank's 25 L is 2.5 tanks, and 14.7 minutes of the first trip's mix: a reserve is a whole second trip, which is what it is for, and its $100 price is under a stock layer 1 run. Co-op pays: a crewmate with a tow cable or a fuel item is the only rescue there is.

**Knobs.** `PodTuning.Fuel` (the three rates), `PodRockBiteTuning.fuelMultiplier`, `EarlyRunModel.PRICING_RUN_TANK_SHARE`.

**Pins.** `PodFuelTripTest` (the tank in the pilot's units, the beep, the ladder). `PodAttachmentTest` loads a pod saved with the old recovery clock and checks it is dropped.

## Fuel lasts 30% shorter, and the tank ladder is flatter (#1596)

**Problem.** The friends playtest (2026-11-27): one stock tank almost got a pod through layer 1 (93 of its 98 blocks of stone), and with the tier 2 tank "a deep mining trip needs no thought about fuel at all". The user's decisions: in game chat (2026-11-27), keep the stock tank at 10 L but make it last as long as 7 L did (the burn is 1 / 0.7 times higher); on the issue (2026-11-28), on top of that, flatten the tank ladder so tier 2 no longer makes fuel a non-issue, starting from 10, 13, 17, 22, 30, 45 and 65 L for tiers 0 to 6 (was 10, 15, 25, 40, 60, 100 and 150 L). Those sizes are kept: the first trip still comes home and every tier still gains at least 1.25x over the one below. So a stock tank lasts 70% of its old time, and a bigger tank lasts 70% of what its new, smaller litres lasted before (tier 2: 5.1 minutes of the mix, was 10.6).

**The change.** `PodTuning.Fuel`: 0.009, 0.027 and 0.046 L/s (idle, moving, drilling) become 0.01286, 0.03857 and 0.06571. `UpgradeTuning`: the tank track's litres. Nothing else in `src/main` moves except the Densestone cutter's multiplier (below).

**Measured** (`PodFuelTripTest`, #1594's speeds, the stock Mole, plain layer 1 stone; the same script before and after).

| Row | Before | After |
|---|---|---|
| Straight bore on one stock tank | 93 blocks, 230 s, then stranded | 66 blocks, 160 s, then stranded |
| First trip: 40 blocks down, a side tunnel at 20 and at 40, home on the rotor | 156.7 s, 6.1 L burned, home with 3.9 L (39%) | 156.7 s, 8.8 L burned, home with 1.2 L (12%) |
| What a stock tank of that mix lasts | 4.2 min | 3.0 min |
| Climb home from 40 blocks down | 0.48 L in 18 s | 0.69 L in 18 s |
| Low-fuel tone (21%, 2.1 L) | 4.3 times the climb home | 3.0 times the climb home |
| A full tank, idle, driving, drilling (tier 0) | 1,111 s, 370 s, 217 s | 778 s, 259 s, 152 s |
| Tank tiers 1 to 6, minutes of that mix | 6.4, 10.6, 17.0, 25.5, 42.5, 63.7 | 3.9, 5.1, 6.5, 8.9, 13.4, 19.3 |
| Reserve tank (+25 L) with a stock tank | 14.9 min | 10.4 min |

All rows are measured. Each tier's gain over the one below is now 1.3x to 1.5x (was 1.5x to 1.7x, 1.5x to 1.6x above): `MIN_TIER_GAIN` in the test is 1.25. The first trip still comes home, but with a thin 12% of the tank: a pilot who turns round at the low-fuel tone has 3 times the climb home left, and a pilot who ignores it is stranded sooner. Pins: a stock tank drills 60 to 75 blocks and 125 to 190 s (so it no longer nearly gets through layer 1), the first trip is home with at least 10%, the tone leaves twice the climb home, and the same litres last 70% as long in each activity.

**What it moves in the economy (the decisions).**
- **Pump price.** Kept at $1 a litre. A trip burns 1.43 times the litres, so a stock layer 1 run's fuel is $1.98 where it was $1.39; the run nets $368 where it netted $370 (surface start) and $452 where $455 (outpost start). Fuel is under 1% of a run, so no part price moves.
- **The pricing run.** `EarlyRunModel.PRICING_RUN_TANK_SHARE` goes from a seventh to 1 / 4.9 of the tank, so a run is the same trip (the same slabs, 48 and 31) and "runs to afford" keeps its meaning. The model prices a run on the old tank ladder (`PRICING_TANK_LITRES_BY_TIER`): a real pod can make the same trip on a smaller tank, and the user asked for less fuel, not dearer parts.
- **Tank part prices** are kept ($500, $1,250, $5,000, $25,000, $125,000 for tiers 2 to 6; tier 1 is crafted from 7 iron and 1 copper), so a litre of tank costs about 2.5 to 3 times what it did: tier 2 is $125 for each litre over tier 1, where it was $50. That is the user's point (a bigger tank should matter less), and each tier is still worth its price: tier 1 adds 30% to every trip for a cheap craft, tier 2 adds 70% over stock for $500, under 1.4 stock runs, where engine tier 2 adds 13% for the same $500. Cutting the tank's prices would give it a price list of its own, unlike every other track, and lower the step to the Mole's best tank.
- **The Densestone cutter** burned 21 times the drilling rate, and now burns 14.7 times, so a bitten slab costs the same litres and about a blasting charge.
- **Field fuel items** keep their litres (coal 2, charcoal 1, biofuel 3): a litre is a litre of tank, so each item lasts 70% as long as before, like the tank. The measured effect is in the favour of the pump: a pump trip out-earns coal by 16% a minute (it was 11%), because a coal pilot reaches the limit after 21 trips where it was 30.
- **Soot and limp thresholds** keep their litres (grace 3, limp 12, a scrape leaves 11): soot is per litre burned, so a trip fouls the engine 1.4 times faster, a coal pilot is serviced every 7 trips where it was every 10, and the free scrape is as before. This is harder on solid fuel and was left because the stock trip still reaches the limit only after several trips, and the pump is the answer to it.
- **The return gauge** (the low-fuel tone) stays at 21%, which still leaves 3 times the climb home from 40 blocks and 2.1 L, the whole climb from the bottom of layer 1.
- **Tank refills for a one-way bore of layer 1** (`EconomyAffordabilityTest`): 29 L (was 20 L), so 3, 3, 2, 2, 1, 1, 1 tanks by tier (was 3, 2, 1, 1, 1, 1, 1).

**Harder or easier.** Harder on fuel, deliberately: a stock tank is 30% shorter, tier 2 is 17 L (was 25), and every tier above is smaller. Money is as it was.

**Knobs.** `PodTuning.Fuel` (the three rates), `UpgradeTuning` (the tank litres), `PodRockBiteTuning.fuelMultiplier`, `EarlyRunModel.PRICING_RUN_TANK_SHARE` and `PRICING_TANK_LITRES_BY_TIER`.

## Overgrowth (#974, A)

**Problem.** The Fungal Hollows are the Sleeper's growth, and a bore is a hole in it ([CREATURES.md](../CREATURES.md#overgrowth)). A hazard that is not a mob and needs no new sensor: leave a bore alone and it heals over. It must read before it costs, never trap anyone, and never take a block a player built (SPEC section 10: hazards never delete player-built blocks).

**What it does.** A bore that nobody visits grows over with the `overgrowth` block, from the walls inward, a few cells at a time. It is a soft full block with no drop.

**The look (A).** Growth, not a cube set in a hole. The block is damp, dark moss in the layer palette: clumped greens (the `moss` ramp), dark pits, pale tufts and a ragged border so neighbouring cells merge into one mat. It is one id with a weighted blockstate over five textures chosen by position, three moss and two with a pale mould colony (a soft round bloom with a fuzzy halo, the `mold` ramp), so a bore's lining reads as patches. Round it goes a film, `overgrowth_veneer`, a vanilla multiface block (as glow lichen is): a thin cutout layer on the faces of the rock, so the growth seems to creep over a surface. The film glows faintly in the dark, as a warning: its models give the faces a `light_emission` of 6 (out of 15), so it is drawn that bright in the dark, but it gives no block light (the block's light level is 0), so it lights nothing, not the bore, the pod or a mob spawn. The full `overgrowth` block does not glow.

| Where | What the film does |
|---|---|
| Ahead of the fill | A pending bore cell that a pass weighs but does not fill gets film on its rock faces, about a third of them bare. The growth front shows on the walls before the plug arrives, which is the warning |
| Round a plug | When a cell grows, each air cell within 2 of it takes a film with a chance that falls with distance (`spillNearPercent` beside it, `spillFarPercent` further out), fixed by the cell: partial and ragged round a closed mouth, never a frame |
| On a roof | A film on the face of a ceiling hangs 6/16 of a block of strands (crossed cutout planes inside the cell, so vanilla lights them as an air cell, not as a black quad of the opaque block) |
| Variation | Each face picks moss or mould (4 to 1) by position through the blockstate |

The film has no collision, breaks at once by hand or by the drill, drops nothing, blocks no light, has no rating, and has no item. It needs no state of its own: a check every `filmCheckTicks` removes it (leaving water if it was waterlogged) unless growth stands within `filmReach` of it, or it is a pending bore cell of a chunk unvisited for the delay. A film never retreats because of a chunk it cannot see: an unloaded cell in reach counts as held. It counts as air to a cave-in and to the roof-bolt driver (a thin film is no roof and does not fill the cell under one): a click on a film on a roof goes through to the block behind, and the bolt takes the film's cell. A block is placed into its cell like glow lichen. So a cut plug takes its film within 2 s, and a visit takes the film ahead of the fill (but not what standing growth still holds). The film is placed only where growth could be: inside the hollows biome tag, and never within `holdReach` of a lining block. The closing rules and timings of the growth are unchanged.

| Situation | What happens | Counterplay |
|---|---|---|
| A bore goes unvisited for 5 minutes | The film starts: the cells that touch rock fill first, then the cells that touch the film | Come back before it closes, or line it |
| A player stands within 32 blocks of the bore | Nothing grows, and the clock starts over | Visiting is the cheapest counterplay |
| Growth stands against a roof of rock | (A, #1117) Roots knit it: [the cave-in](#the-bolt-driver-and-the-cave-in-987-a) cannot bring it down | Let it hold, or cut it and bolt |
| A pod or a player stands in a cell | That cell is skipped | None needed: it never walls anyone in |
| A lining block (slag brick) is within 2 blocks of a cell | That cell never grows | Line the shaft |
| A placed block (a liner, a slag brick, a torch, a floor) is in the way | It is never replaced: growth only fills air | None needed |
| The cell is outside a `fungal_hollows` biome | Nothing grows | None needed |

**The ladder.**
1. By hand: cut it on foot. It has no tool requirement and a hardness of 1 (stone is 1.5): 1.5 s with an empty hand, a quarter of a second with an iron axe (it is in `mineable/axe`). It drops nothing.
2. The drill: re-bore it. The drill goes through at the speed of the soft block and burns **3 times** its fuel while a slab with growth in it is under the bit, as the Densestone cutter does. A slab of growth costs about twice the fuel of a slab of stone (hardness 1.0 against 1.5 is 2/3 of the ticks, at 3 times the rate; the drill test pins the ratio). It stacks with the Densestone cutter's multiplier on a mixed slab (both burn their extra: 1 + 2 + 2 = 5 times). A pod with no power never reaches the extra burn: the drill returns before it. So a long unvisited shaft is a real bill, and a pod that comes back early pays nothing.
3. Mastery: lining a shaft keeps it open for good. A lining block within 2 blocks of a cell holds that cell open, so a brick every 5 blocks of shaft is all it takes, and the brick never wears. It is a reason to carry bricks into a dig that has no lava: the lava ladder already makes slag brick the lining, and the Hollows give it a second use.

**What a bore is (A).** An air cell that a pod drill or a hand cut out of natural rock (the tag `natural_rock`), the surface's waste rock (dirt), Densestone (the tag `undiggable`; it is not in `natural_rock`) or growth. Breach crust is cut through `BreachService`, not this path, and does not make a bore. A mark is pending until growth fills the cell (or a placed block does); cutting the growth marks it again. A chunk with no pending mark is not tracked. The drill and the hand-break event mark the cell in an attachment on its chunk, only when the cell is in a hollows biome, so a world with no hollows biome (the layers above, whose zones are not in the tag) never writes anything and pays nothing. The tag `deepcharter:fungal_hollows` lists the three zones of layer 3 (garden, spore fields and quiet). Why not "any air next to rock": it would close natural caves too, which are the layer's own space, and the Drifters live in them. Why not a scan of the drill's path: a cell mark is the same cost, survives a tow or a respawn, and says exactly what to regrow.

**Visits (A).** A player who is not a spectator (creative players count as visitors) within `visitRadius` blocks (3D) of any bore cell of a chunk visits the chunk; a pod counts through its pilot. The chunk keeps one last-visit time, written at most every 30 s, so a chunk is saved when a visit is stamped and when growth fills a cell, not every tick. An empty parked pod does not hold the growth back: it would need an entity query on the tick path (m2-rules.md), and the pod itself is safe, since growth never fills a cell an entity is in. Growth only runs in a chunk that is loaded and ticking, as random ticks do.

**Never traps (A).** The player who could be walled in is within the radius, so nothing grows near them; a player who is not in the level (logged out) is not: leaving counts as a visit, and joining clears the growth from the feet and head cells, which stay pending; an entity in a cell stops that cell; the drill bores growth; a hand cuts it. A parked pod can be boxed in by growth above it, and then the pilot cuts it from the seat's side on foot: that is rung 1.

**Sensed (A).** The film is the warning: moss cells show on the walls long before a bore closes (the 3 x 3 bore below takes 2 minutes to close from the first cell), and a growth cell sheds a spore into an open side now and then. The film on the rock ahead of the plug means a bore is closing, and it clears once the bore is visited again (a visit takes the film ahead of the fill, not what standing growth still holds).

**Knobs (`OvergrowthTuning`).** `delayTicks` (6000, 5 minutes), `visitRadius` (32), `passTicks` (100), `cellsPerPass` (3, for the whole chunk), `holdReach` (2), `visitStampTicks` (600), `maxLooks` (48, the cells one pass weighs: a chunk of thousands costs a scan of its keys and 48 block reads). Chunks pass on their own tick of the 100, by chunk hash, `drillFuelMultiplier` (3), `hardness` (1.0). The film: `filmReach` (2, how far it spills from a grown cell and how near growth must stand to hold it), `filmCheckTicks` (40), `spillNearPercent` (70), `spillFarPercent` (35), `filmBarePercent` (33, the share of rock faces a filmed cell leaves bare). Data: the biome tag `deepcharter:fungal_hollows` (the zones of layer 3), the block tag `deepcharter:lining` (slag brick), `minecraft:mineable/axe`.

**Pacing: measured.** `OvergrowthTest.theBoreGrowsAtTheMeasuredPace`: a 3 x 3 bore 8 cells long (72 cells), cut in a stone box in a test biome of the tag, with no player near, left to the clock on the real tick path. The test passes only if the first cell grows 6000 to 6100 ticks after the cut and the bore closes within 8 passes of the fewest possible (23 passes). Its log line: `[overgrowth] pacing: first growth 6077 ticks (303.9 s) after the bore was cut; closed (72 cells) 2300 ticks (115.0 s) after the first`. The whole class runs in about 25 s of wall time, the pacing test taking a few seconds of it (the server ticks unthrottled).

| What | Ticks | Time |
|---|---|---|
| Unvisited until the first cell grows | 6077 | 5:04 |
| First cell to a closed bore (72 cells at 3 every 100 ticks) | 2300 | 1:55 |

**Open questions.** Whether the scanner should mark growth (it reads as rock to sonar at present); whether the liner part should ring a shaft with a brick even without lava, so the part that "keeps it open for good" does so with no pilot; the lore name and the Sleeper's reason (the lore session, #12).

## Drifters and the alarm (#973, A)

**Problem.** CREATURES.md gives the Sleeper's family its draw, the drill, and layer 3 its first creature: the Drifter, a spore bladder that drifts toward noise, and the alarm that a kill raises. This is the mechanics, built before layer 3 exists (#972 builds the worldgen). The biome tag `deepcharter:fungal_hollows` lists only layer 3's zones (#972), so **nothing changes in layers 1 and 2 and the default build is no harder**; the numbers below bite in layer 3.

**The rule.**
- **Where.** A drifter is placed (by the mod, never by the game's spawner) only where the source of the noise and the place itself are in a biome of the tag `deepcharter:fungal_hollows`. The shipped tag holds layer 3's three zones (#972); the gametest data pack adds a test biome. In a zone with no tag biome nothing appears, whatever the noise.
- **What draws it.** A drifter hears a **pod drilling** 28 blocks off, a person on foot **sprinting** 20 off and **walking** 10 off. A person who sneaks or stands still is silent (a look every 5 ticks must see them cover 0.1 blocks a tick), and so is a creative player, a spectator, and anyone moved more than a block a tick (a teleport or a change of level). It drifts toward the nearest noise at 1.6 blocks a second (0.08 a tick, eased in over about 20 ticks; 1.53 measured). With no noise it wanders at 0.4 blocks a second.
- **The tell.** Three senses come before any cost: the glow (the core and the veins are drawn at full bright, so it shows in the dark), the hiss (a sound each 2 to 4 seconds, louder while it is drawn) and a line to the person whose noise draws it (a pod's goes to its pilot, *"A pale glow hisses toward the drill. Stop drilling: it passes."*). It cannot burst until it has **swelled for 60 ticks (3 s)** (below), and a drifter is placed at least 18 blocks from the source, which is 10 seconds of drifting.
- **The swell (#1212).** It grows, flares and flickers, and hisses every second at a rising pitch. One count on the server, synced as it moves, says how far it is, so everyone near sees the same stage, also one who comes near half way through. It starts when the drifter hears a noise and a pod, a person or an outpost's machine is within 4.8 blocks (what it drifts in 3 s) of setting it off, so it is full as it arrives. The one whose noise it hears is told once for each drifter what the swell means and how to end it. While it hears nothing the count holds, and shows it: the flare goes out and its own light sinks below that at rest, the hiss drops and is quiet; once it is no longer drawn (40 ticks) the swell sinks back over 1.5 s, dark and quiet also if the noise comes back, and the next one starts from nothing. A blow that does not kill, a push, or a target that gets away changes nothing: a full one stays full while it hears a noise. The swell belongs to the drifter, not to the one it swells at, so whoever comes to one that is already swollen gets a second (20 ticks within its reach) before it bursts on them. A killing blow bursts it at any stage. Unloaded, it is gone without a burst.
- **The sac's breath (#1205)** is only a look: it puffs pale specks from its gills on each out-breath, which harm nothing and are gone within a block or so. It stops with the first tick of a swell, and comes back once the swell has sunk away, so a sac that does not breathe is still swollen.
- **The chain's turn (#1206)** is only a look too: drawn, it turns its head to the noise, a quarter turn in about two seconds; once it is no longer drawn it turns back, as softly, to the way it drifts, so a chain that looks away has lost you. The other two forms have no front and never turn. Where a drifter goes, how fast and what it touches do not depend on the way it faces.
- **The burst.** On touch (a pod or a person within 0.2 blocks of its skin) or when a pod that is **drilling** has its hull within 2.5 blocks of it, only when its swell is full, and only while it hears the noise. Then it is a cloud of spore gas, as wide as its form's (Forms, below), hanging 8 seconds. It harms from the pop, and lit violet motes (`deepcharter:spore_mote`, which no biome scatters) drift out to its edge from then on; its dust fills it as the torn body goes. A pilot in it is told so for as long as the hull falls, a person on foot once. That body plays for 10 ticks and is gone: it hurts, blocks and stops nothing, nothing can hit it, and no cap counts it.
- **In the pod.** The gas eats the hull of a pod **with a person aboard** at **3 hull a second for each cloud** it is in: 24 hull, 24 per cent of a Mole, for one cloud sat in from the burst to the end (23.85 measured). The pilot is shielded by the hull, as from lava. A wreck and an empty pod take nothing.
- **On foot.** The gas poisons (poison I, renewed each half second) and blinds (renewed to 2 seconds past the gas) a person in it. Vanilla poison stops at half a heart: it cannot kill alone, but a person blind and poisoned in a cave is in the trouble CREATURES.md section 4 promises; the suit timer (a later issue) turns that into a clock.
- **Popping it.** A drifter has 4 health: an arrow pops it, a fist takes four blows. A blow, a projectile or an explosion pops it where it floats; the fall, fire and the void's friends do not. **A pop at range is safe:** the widest gas is 5.5 blocks round, so a pilot or a person 6 or more blocks off loses nothing. A pop **raises the alarm**; a burst on touch does not (it was not killed).
- **The alarm.** Killing a drifter rings the alarm of its **zone** (a third of a layer by height, the cut the layer's biomes use; no zone names needed) for **3 minutes** from the last kill (a second kill starts it again, it never stacks). While it rings: a source draws drifters **three times as often**, may have **one more alive**, and the zone's drifters hear **half again as far**. It shows plainly: a deep drone beats every 5 seconds for every person in the zone, a person on foot is told once when it rises (*"The hollows are awake. More will come to the sound of you."*), and the pilot's readout carries *"ALARM: THE HOLLOWS ARE AWAKE 143 S"*. In layer 6 both speak of Scabs, which are what it calls there ([Scab crust](#scab-crust-931-a)).
- **Cadence and caps.** A *source* is a drilling pod with a person aboard, **once however many sit in it**, plus one for the people on foot who make a noise, together, however many they are. Each source looks every 5 seconds and places a drifter at the chance of its zone: top 0.25 a minute, middle 0.33, bottom 0.5. One source may have 1 alive in its zone (2 under the alarm), so two pods hold two; the zone holds at most **2, 3 and 4** (top, middle, bottom), whatever the sources. No packs, no farming (a kill pays nothing and raises the alarm), no experience, no loot.
- **Forms (#1204).** Each placement draws one of three forms, a jellyfish, a spore sac or a chain, by weight (equal thirds, `DrifterTuning.Spawn.variantWeights`) from the same seeded source of chance as the place, rolled after it, so the weights never move where a drifter appears (the roll takes one draw, so later rolls in the same tick do shift). The form is synced. Its box and its gas follow its drawn body (#1212, `DrifterTuning.bodies`); every other number is the same for all three.

  | Form | Box, across and high | Box over the ground | Gas | A Mole drives off from its hull (measured) | A person walks off |
  |---|---|---|---|---|---|
  | Before #1212, all | 2.0 x 2.0 | | 4.5 | 17 ticks, 2.4 hull (worked out) | 0.8 s |
  | Jellyfish | 1.6 x 1.4 | 0.97 | 4.5 | 18 ticks, 2.55 hull | 0.8 s |
  | Sac | 1.8 x 1.8 | 0.28 | 5.5 | 22 ticks, 3.15 hull | 1.0 s |
  | Chain | 1.2 x 1.2 | 1.03 | 3.5 | 14 ticks, 1.95 hull | 0.6 s |

  Nobody sprints out of the gas: it blinds, and the game stops a blinded player's sprint. The hull lost in a cloud sat in to its end is the same for all: 24. A placement still needs the old box free (2.0 x 2.0), whatever the form, so drifters appear where they did. A drifter carries its box over the ground by the third column where it can, the height it was drawn at before, so a jellyfish comes with its bell at a person's height; against a wall it goes lower, under a lintel.
- **The game's switches.** The mod places drifters itself, so it honours `spawn_mobs` and Peaceful: nothing is placed while the rule is off or on Peaceful, and a drifter on Peaceful removes itself. A place is in the source's own zone and in the world's bounds.
- **Sonar.** (Superseded, #1028: the drifter is in `sonar_cave`, which the sonar reads, and the old tag is gone.) Sonar does not exist yet. The entity type tag `deepcharter:sonar_echo/empty_cave` names the drifter as the thing sonar reads as empty cave; the sonar work (#924) reads the tag.

**Counterplay, on the ladder.**
1. **By hand: stop.** Stop drilling and the drifter loses the noise, drifts on, and bursts at nothing. A pilot who stops for a few seconds costs the run a few seconds. A person stands still or sneaks.
2. **Pop it at range.** A charge, an arrow or the bolt driver (later issues, CREATURES.md section 8) from 6 blocks or more. It raises the alarm, so the price of a clean pop is more of them: a trade the player chooses.
3. **Mastery: listening.** Passive listening (#924) hears the hiss; the damped drill head is layer 5's. Neither is built here.

**Pacing, measured** (`DrifterTest` and `DrifterPacingTest` log the `[drifter]` lines; a run is 4 minutes of drilling, the figure the Retained's economy uses):

| Measure | Value | How |
|---|---|---|
| Drift toward a drilling pod | 1.53 blocks a second (tuned 1.6), aimed 0.99 | `aDrifterDriftsTowardADrillingPod`, over 20 ticks after the ease |
| A pod's own descent while it drills | about 0.8 blocks a second (24 ticks a stone slab) | drill tuning (`PodTuning.Drill`); so a drifter gains about 0.7 a second on a pod boring straight down |
| First tell to contact, a drifter placed at the nearest (18 blocks) | about 10 s | 17 blocks at 1.6 a second |
| First tell to contact, at the edge of hearing (28 blocks) | about 17 s; 26 s under the alarm (42 blocks) | 27 blocks at 1.6 a second |
| First tell to burst, already beside the hull | 3.2 to 3.5 s (the swell, 60 ticks) | `aDrifterBurstsWhenAPodDrillsBesideItButNotBeforeTheTell`: 64 to 69 ticks |
| Hull lost by a pilot who ignores one (sits in the one cloud) | 23.85 of 100 (24 %) | `theGasEatsTheHullOfAPodWithAPersonAboard...` |
| Hull lost leaving at once (the pod drives 4 blocks a second, the clouds are 3.5 to 5.5 round; the pod's own sprint, at 8, is out in half the time) | about 0.3 to 3 | the first tick costs 0.15 hull; `the gas had cost the hull 0.30 1 ticks after the burst` |
| Hull lost by a pilot who ignores a chain (alarm, 3 clouds over the same hull) | up to 72 (a wreck is 100) | 3 clouds at 24; the zone holds 2 to 4 |
| Placements a run, top / middle / bottom zone | 1.00 / 1.33 / 1.99 (expected 1.00 / 1.33 / 2.00) | `DrifterPacingTest`, 20,000 runs each, through the spawner's own roll |
| The same under the alarm | 3.00 / 4.00 / 5.99 | the same, alarm ringing |
| Wait between two placements for one source, no alarm / alarm | top 240 s / 80 s, middle 180 s / 60 s, bottom 120 s / 40 s | `chancePerCheck` |
| Drifters a zone holds, one source / two sources / alarm, one source | 1 / 2 / 2 (up to the cap 2, 3, 4) | `driftersKeyOnTheTagAndAreCountedByPodsAndCappedByZone` |
| The alarm | 3600 ticks from the last kill, 180 s on the readout, ends | `theAlarmShowsDronesAndEnds` runs all 3,600 ticks |

**Priced against the hazards that exist.** Lava is 10 hull a second, for as long as the pod touches it, times the radiator. A gas pocket's blast is 0.164 hull a metre of depth, once: 25 hull at 152 m, 50 at 305 m. One cloud is 3 a second for at most 8 seconds: less than a gas pocket in the layers the Hollows sit at, a tenth of lava's rate, and a pilot who drives clear takes a few points. The pocket is a surprise; the cloud has 10 seconds of tell and answers to a verb. Chained, it can wreck a pod that ignores it (the CREATURES.md line "can wreck a pod that ignores them, but never in one hit and never without a tell"): one cloud is a quarter of a Mole, never a hit.

**Decisions (A).**
- **The alarm is session-only; no ADR 0077.** The alarm is held in memory, never saved, and the readout attachment is not persistent. A restart forgets up to 3 minutes of alarm. That is the same class as the hold and the fuse (session state), the player loses nothing they could keep (no item, no progress, no account), and the worst case is a calm minute after a reload. Saving it would need a versioned `SavedData` and a decode fallback for a state that cannot be worth a migration. If the alarm ever has to survive a restart (a persistent zone state, the "while nobody is near" visits of #927), ADR 0077 is reserved for that move.
- **A zone is a third of a layer by height** (`Zones.index`), the cut the biomes and the lore's zone names already use, not a named biome: the alarm and the cadence work in layers that have no zone names yet, and in the campaign world's bands.
- **Spawned by the mod, not the game's spawner.** The vanilla spawner would hand out drifters by weight and by area, not by source of noise, and could not count pods. `Drifters` rolls once per source, so the count is of pods (CREATURES.md section 4) and the tag is the only gate.
- **Spore damage is a flat 3 a second, not scaled by the radiator.** It is gas, not heat, and the radiator is the heat track; a part that answers spores is a later rung (a hull seal, or listening).
- **Only a pod with a person aboard is eaten.** CREATURES.md says "while you sit in it". An empty pod near a burst is the unattended-block territory of #926 and ADR 0072, and is not touched here.
- **Poison does not kill.** Vanilla poison stops at half a heart. A drifter on foot cannot kill alone, only blind and wound; the suit timer and the Continuity Event rule of CREATURES.md section 4 make a drifter lethal on foot when they exist.
- **A burst needs a 3 s swell, which counts only while a noise is heard, and comes only while it hears one.** So a drifter that loses the noise bursts at nothing. A drifter placed beside a quiet pod is harmless (`aQuietWorldDrawsNothing`). It makes "stop drilling" the answer.
- **A kill by anything that pops it raises the alarm**, the pilot's cutter does not apply (it is not on the hull). A blow, an arrow, a charge's blast and `/kill` all ring it.
- **Sounds.** The drone (`creature.alarm_drone`), the hiss (`creature.drifter_hiss`, breath through a wet slit with the skin stretching under it) and the burst (`creature.drifter_burst`, a slack wet pop and the gas sighing out) are ours since #2448. Each has a line in `tools/audio-pack-map.txt` pointing at an original's file.
- **The art is a translucent bladder in the deep's own cold light** (art-direction section 8): three boxes turned against each other, a bright core, veins and four tendrils, written by `tools/drifter.py`. The core and the veins are a glowmask drawn at full bright.
- **Placed blocks (CREATURES.md section 9, ADR 0072) are not here.** A drifter breaks nothing; #926 owns it.

**Mutations run** (each turned a test red, then reverted): the 100-tick look gate in `tick` removed; the zone's source count replaced by 1; the cap check removed; the `spawn_mobs` and Peaceful gate removed; the zone check in `place` removed; the 60-tick tell set to 0 (`DrifterTest`).

**Knobs.** `DrifterTuning`: `maxHealth` (4), `driftSpeed` (0.08), `wanderSpeed` (0.02), `armTicks` (60), `noticeTicks` (20), `sinkPerTick` (2), `huskTicks` (10), `calmTicks` (40), `touchBlocks` (0.2), `drilledBeside` (2.5), `hissTicks` (80), `bodies` (Forms, above). `Noise`: `drill` (28), `sprint` (20), `footstep` (10), `footstepMin` (0.1), `footstepMax` (1.0), `lookTicks` (5). `Cloud`: `ticks` (160), `hullPerSecond` (3), `poisonTicks` (80), `blindTicks` (40), `lookTicks` (10). `Spawn`: `checkTicks` (100), `perMinute` (0.25, 0.33, 0.5), `zoneCap` (2, 3, 4), `perSource` (1), `minBlocks` (18), `maxBlocks` (36), `tries` (24). `Alarm`: `ticks` (3600), `chanceMult` (3), `extraEach` (1), `senseMult` (1.5), `droneTicks` (100).

**Open questions.**
- Whether the cloud should thin as it ages (it is flat for 8 seconds), and whether a hull part should answer spores.
- Whether the crew on foot as one source is right for a big group spread over a layer (it places by the first footstep it hears).
- Whether the alarm should also lengthen the cloud, and what a "sprinting only" crew should cost; the first demo shows if the numbers are right.
- The sonar echo, the hiss on passive listening, and the on-foot kill need #924, #925 and the suit timer.

## Away settling (#1004, A)

**Problem.** A dread that stops when you look away is not dread. [ADR 0072](../adr/0072-creatures-break-exposed-unrated-blocks-even-while-nobody-is-near.md) wants the dark to keep working on an outpost nobody is near, and a Minecraft world only runs what is loaded. This builds the part that needs no creature: the ledger, the roll and what a visit takes. Rule: [ADR 0079](../adr/0079-away-settling-rolls-visits-in-fixed-windows-of-game-time-from-draws-surveyed-while-loaded-and-applies-them-when-the-zone-is-loaded.md).

**The loop.** The server sweeps every outpost every 5 seconds. For the time since it last looked it rolls visits in one-minute windows of game time, from what the outpost had to lose the last time it was loaded. While a player is within 48 blocks (a spectator does not count) the time passes unrolled. When the whole zone is loaded the pending visits are met in the world: the Retained take a quarter of the pod fuel stored in the zone's barrels and chests (1 to 16 items a visit). The online members of the charter hear "Disturbance reported at Outpost 1." when a visit is rolled; the first of them to open one of the hall's terminals on return gets a typed incident report. Nothing is ever force-loaded, and a hall nobody loads keeps its visits until someone does.

**The ladder** (hand, then automated, then mastery).
1. **By hand: light.** The Retained come to dark places only. Keep the hall lit (the kit's lamps are, and a lamp is cheap) and nothing comes.
2. **Automated: carry your fuel.** A pod's tank is not storage. Fuel in the pod, or in a pod's reserve tank, is never taken; only fuel left in a barrel is.
3. **Mastery (#926 and #1005, built; the Recovery with #1006):** rated, damped, closed shells keep the Sleeper's out as well.

**Trade-offs.** Stored fuel is convenient (a full barrel at the outpost saves the trip down) and is what the dark takes. The lamp costs nothing but the kit's own, so the real cost is a hall left dark and stocked: an outpost you build, stock, and abandon.

**Pacing** (`AwaySettlingPacingTest`, median of 101 outposts, days of game time, 20 minutes each, for a dark hall that is never visited by a player):

| Fuel items stored | Layer 1 (2 visits a day) | Layer 2 (6 visits a day) |
|---|---|---|
| 64 (one stack) | 7 days | 3 days |
| 512 | 20 days | 7 days |
| 1,728 (a full barrel) | 59 days | 20 days |

**Harder or easier.** Harder than main for one case only: fuel left in a dark hall's storage, which nothing took before. A lit hall, a pod's tank, and a hall a player stays near are as they were. The early game is unchanged (the kit's lamps keep the first hall lit).

**Knobs.** `SettlingTuning`: `windowTicks` 1200, `sweepIntervalTicks` 100, `nearBlocks` 48, the reach (8 out, 8 up, 2 down), `maxWindowsPerSweep` 2000, `pendingCap` 10000, `fuelShare` 0.25, `maxFuelItemsPerVisit` 16, `maxOrePerVisit` 4, `maxBlocksPerVisit` 3, and the per-layer rates (Retained 2 and 6 a day; the Sleeper's 3 a day per unit of noise in layer 3 since #1005; the Recovery 0 until #1006).

**Open questions.** Whether "dark" should count the whole hall rather than any dark corner (a hall with one dead lamp is dark enough now). Whether outposts should have numbers of their own, so the alert does not name a layer. The incident report is read by the first member to return, so the rest of the charter never sees it; a shared log may be better. The salvage heap's art is the crate's.

## The shell's exposure rule (#1239, A)

**Problem.** [ADR 0072](../adr/0072-creatures-break-exposed-unrated-blocks-even-while-nobody-is-near.md) lets creatures break only what they can reach, and away settling counted every block of the zone as reachable. Underground there is no sky to be "outside" under: a cave, a shaft and a hall are all air. Rule: [ADR 0135](../adr/0135-a-shell-is-exposed-where-it-faces-a-pocket-of-open-air-too-big-to-be-a-room.md).

**The rule.** A pocket of open air (air, fluid, anything with no collision, a door left open) is a room while it is small: at most 32 blocks along any axis and 4,096 cells, all in loaded chunks. Past any of those it is outside. A block with a face on outside air is reached. The Sleeper's break reached blocks the depth does not rate; the Retained take only from reached storage. Natural rock (`#wild`) is never broken.

**What the player sees.**
- The placement readout gains SHELTERED, "Safe while the shell stays closed", for a block that would not hold on its own but stands where every way in is walled by blocks that do.
- The hall's fuel pump gains an unattended risk line: "UNATTENDED: SEALED AND QUIET", or each risk with its fix: how many blocks a visit can reach, how many gaps to the deep the hall's shell has ("close the hatch and walls"), and whether the hall is dark ("light it"). The ore processor has no room under its header for it. The handbook's Staying Safe chapter gains a page that says what outside, a gap and exposed mean, and that an open hatch exposes storage.

**The ladder.**
1. **By hand: close it.** Shut the door, block the hatch. Any closed shell keeps the Retained out, whatever it is made of, and stops reach.
2. **Rate the outside.** Line the shell with what the depth holds (slag brick, green shale, the kit's plate); unrated decoration inside is then SHELTERED.
3. **Mastery (#926 slice B, #1005):** damping and the Sleeper's noise, so a closed, rated, damped outpost draws nothing at all.

**Trade-offs.** A sealed hall is a door to open on every trip, and the hatch the pod comes down is the first gap. Rated blocks cost slag or the Company's plate. A short pocket (an airlock, a closet under 32 blocks) counts as a room, so a cheap baffle works, but a long drive or the pod's shaft does not.

**Harder or easier.** Easier than main for storage in a closed hall, which the Retained took before. Harder for nothing in this slice: the Sleeper's rate was 0 in every built layer until #1005 set layer 3's ([below](#the-sleepers-visits-while-nobody-is-near-1005-a)).

**Knobs.** `ShellTuning`: `openSpan` 32, `pocketCap` 4,096. The survey runs at `SettlingTuning.sweepIntervalTicks` and is skipped where the Sleeper's rate is 0 and nothing is stored.

**Open questions.** No sound marks a shell sealing or opening yet; slice B of #926 decides whether it needs one. Whether an open trapdoor in a floor should count as open (it does: a creature can climb through it). Whether a pocket under water should be a room (it is, under the same limits). Whether the risk line should name the gaps' places, not only their count.

## Felt, heard noise and live breaking (#926 slice B, A)

**Problem.** Slice A ([the shell's exposure rule](#the-shells-exposure-rule-1239-a)) made a closed shell keep creatures out, but nothing yet drew a creature to an outpost or broke a block while the crew was there, and the CREATURES promise of damping had no block. Rule: [ADR 0179](../adr/0179-a-creature-hears-through-the-same-open-space-it-reaches-and-felt-is-a-seal-pods-pass.md).

**The rule.** A machine (a terminal or a furnace), a parked pod's engine or a pad is heard when the shell's rule reaches it: it faces outside air. In the Hollows, while a player is within 48 blocks, the loudest heard source draws Drifters as a drill does (24 blocks). An armed drifter that reaches it bursts, and the gas breaks the nearest two blocks it reaches that the depth does not rate, from a closed set of what players build with (`deepcharter:burst_breaks`), never the world's own rock, landmarks or crates. The mine's timbering is of that building wood too (#2443), and stands in layers 1 and 2 alone, where nothing is rated and so a burst breaks nothing. Fungal felt, pressed from glowcaps, has no collision for a pod or a person and is a full block to everything else, so a curtain of it closes a pocket for reach and sound without stopping the pod.

**What the player sees.**
- A drifter drawn to the hall: "Machines lure a pale glow. Seal up, or hang felt in rated walls." in the action bar of the nearest player, with the hiss.
- A burst crumbles what it eats, block by block, with the block's own break sound, and the players within 16 blocks read "The spore gas ate what this depth does not hold. Build rated." (once every 30 seconds at most).
- The pump's unattended risk line gains "N MACHINES HEARD OUTSIDE: HANG FELT"; SEALED AND QUIET now also means nothing is heard.
- Felt's spec sheet: "Muffles sound; pods pass. Creatures eat it: hang it in a rated shell." Felt across an open hatch quiets the hall but is itself exposed; felt inside a closed, rated shell reads SEALED AND QUIET. The outpost kit's sheet now states the rule: "Outpost with pump and sell. Creatures break exposed unrated blocks."

**The ladder.**
1. **By hand: wall it up.** Close the hatch and every gap, or box a machine in rock. Free, but the pod's way in is the first gap.
2. **Felt curtains (built).** Hang felt across the hatch: the pod drives through it, a drifter does not, and nothing inside is heard. A booth of felt round one machine quiets it alone. Felt is rated for nothing, so a burst that reaches it eats it: hang it inside a rated shell.
3. **Damped crystal (layer 5, planned).** A rated damping block, so the curtain and the shell are one.

**Trade-offs.** Felt costs glowcaps, which are also hand lights. A curtain hides what is past it: a pod pushing through cannot see the drifter on the far side. A machine in a booth is reached only by walking through felt.

**Harder or easier.** Harder than main in layer 3 only, and only while a player is there: an open hall with a furnace draws Drifters, and each burst there eats two unrated blocks. Layers 1 and 2 are unchanged (nothing hunts by ear there). Away settling reads the same noise since #1005 ([below](#the-sleepers-visits-while-nobody-is-near-1005-a)).

**Knobs.** `ShellTuning`: `machineLoudness` 1, `engineLoudness` 2, `padLoudness` 3, `burstBreaks` 2. `DrifterTuning.Noise.outpost` 24. The refresh runs at `SettlingTuning.sweepIntervalTicks` (100).

**Deviations from the plan.** The plan's recipe was 2 glowcap and 1 salvage cloth for 2 felt. Salvage cloth comes only from crates, a supply that does not come back, and a hatch takes 25 felt, so the recipe is 4 glowcaps for 2: the Hollows grow it. The plan's line read "UNDAMPED MACHINES"; it says "MACHINES HEARD OUTSIDE: HANG FELT", cause and fix, as slice A's lines do, and counts engines and pads too.

**Open questions.** Drifters steer straight, so one drawn to a machine behind rock presses on the rock; whether they should follow the open air in (path-finding through the outside pocket) is open. No sound marks a curtain being pushed through beyond wool's step. Whether pads should be louder still once they are built.

## The Sleeper's visits while nobody is near (#1005, A)

**Problem.** Away settling ([above](#away-settling-1004-a)) built the roll, but the Sleeper's family rolled nothing: its rate was 0 and its draw was a placeholder (the zone's terminal count). CREATURES section 9 promises that "a few in-game weeks away from a camp built of colony materials is a ruin", and that a closed, rated, damped outpost comes back as you left it. Rule: [ADR 0079](../adr/0079-away-settling-rolls-visits-in-fixed-windows-of-game-time-from-draws-surveyed-while-loaded-and-applies-them-when-the-zone-is-loaded.md), as amended.

**The rule.** The survey's noise is now what a creature outside hears ([slice B](#felt-heard-noise-and-live-breaking-926-slice-b-a)): the summed loudness of the heard sources, a machine 1, a parked engine 2, a pad 3, after felt and walls. The Sleeper's come to a layer's outpost at that layer's rate for each unit of noise, up to `noiseCap` (4), and only while something exposed and unrated is left. Each visit breaks up to 3 exposed unrated blocks (storage spills into a salvage heap); a broken block lays bare what was behind it, so a hall goes from the inside out. Layer 3 is the first layer with a rate, 3 a day per unit of noise, and no Retained rate (CREATURES lists none in the Hollows). A report of the Sleeper's visits says "Machines heard outside. Seal the shell or hang felt.", and the rolled visit tells the charter's online members "Disturbance reported at Outpost N." at the moment it is rolled, as the Retained's do.

**The ladder.** As slice B's: wall it up by hand, hang felt, then damped crystal at layer 5. Away settling adds no rung of its own; it makes the rungs matter while you are gone.

**Trade-offs.** A furnace or pump left heard is a draw every day you are away, not only while you are there. Felt and a rated shell cost glowcaps and slag; a heard hall of colony planks is cheaper and lasts a few weeks.

**Pacing** (`SleeperSettlingPacingTest`, measured: the real roll and the real breaks on a 9 by 9 by 5 hall of stalk planks, walls and ceiling, open up a shaft, median of 21 outposts, days of game time, 20 minutes each):

| Heard noise | Half the planks gone | Nine tenths | All |
|---|---|---|---|
| 1 (one machine) | 19 days (14 to 23) | 34 days (27 to 40) | 38 days (32 to 44) |
| 2 (two machines, or a parked pod) | 9 days (8 to 13) | 17 days (15 to 21) | 18 days (16 to 23) |
| 4 (the cap) | 5 days (4 to 6) | 9 days (8 to 10) | 9 days (9 to 11) |

The test asserts the noise-2 median to nine tenths is 14 to 35 days. A closed slag hall with its opening plugged and curtained, a furnace working inside, loses nothing in 30 days of certain visits (`SleeperSettlingTest`).

**Harder or easier.** Harder than main in layer 3 only, and only for a hall left heard with unrated blocks a creature reaches: such a hall lost nothing while away before. A quiet hall, a closed rated one and every hall in layers 1 and 2 are as they were. No layer 3 outpost is built in play yet (the kit founds in layer 1, #1063), so this bites once that lands.

**Knobs.** `SettlingTuning.noiseCap` 4, the layer 3 row `LayerRates(0, 3.0, 0)`, `maxBlocksPerVisit` 3; the loudness weights stay in `ShellTuning`.

**Deviations from the plan.** The plan's survey summed `Kind.loudness` over every heard source; #2049 made `OutpostNoise.heard` count only sources in the Hollows, so a hall outside them is silent to the Sleeper's as it is to the Drifters. Only layer 3 has a Sleeper's rate, so that changes nothing today. The plan's hall was a kit-size hall with a 5 by 5 hatch (417 planks); the test hall is the settling tests' room with a 1 by 1 shaft, the walls and ceiling lined (320 planks).

**Open questions.** Whether layers 4 and 5 hear outside the Hollows once they are built (their creatures are the Sleeper's too). Whether a ruined hall should say "ruin" in the report once nothing is left to break.

## The bolt driver and the cave-in (#987, A)

**Problem.** CREATURES section 8 gives on-foot play a bolt driver, a mining roof-bolter that fires bolts and sets roof bolts "against cave-ins". No cave-in existed: SPEC section 11 lists them as a hazard (blocking a stretch of shaft rather than erasing it) and nothing in the game dropped a roof. So the driver's second half had nothing to answer. Both halves are built here: the hazard, small and readable, and the counter.

**The cave-in (`CaveIns`).** The natural rock over a person on foot comes down.
- It starts when a blast goes off near them: dynamite, plastic explosives, the blasting and shaped charges and a thrown charge all shake the roof over each person on foot within 12 blocks (of the rock the blast broke since [#1458](#explosive-tiers-1458-a), so a bigger blast shakes farther; of its middle before), if the server allows PvP or the person is on the charter that set the blast off (the pod's owner, or its pilot's charter; the thrower's, for a thrown charge), so no crew is griefed by another's blast. `CaveIns.shake` is the call an earthquake or a creature would make later; nothing starts one on its own yet ([ADR 0081](../adr/0081-a-blast-shakes-the-roof-over-a-person-on-foot-and-roof-bolts-hold-it.md)).
- The roof is the first block over their head within 5 blocks, within 3 blocks flat of where they stood, when it is natural rock with air under it. A person in a pod seat is not shaken (the pod is the cover). Rock a person built, Densestone and the grained crust are never a roof.
- It warns for 60 ticks (3 s, the warning every hazard here gives): the roof creaks at the start and again with 30 ticks left, once for everyone near (#2448), sheds dust every 10 ticks, and the person is told. Then the loose roof falls as falling rock and lies where it lands, so a collapsed stretch is a heap in the tunnel to mine through, not a hole. Rock that would land on a person shatters on them instead (a falling block settles inside the cell of whatever stands there, which entombed them): it hurts by the blocks it fell, 1 health each up to 6, never takes their last health, and leaves no block. Rock that lands on a snow layer or a plant overwrites it.
- The roof is read again at the fall: a roof bolt set while it creaks saves what it reaches.
- (A, #1117) [Overgrowth](#overgrowth-974-a) anywhere between a head and the rock holds that column, the top row of a bore alone too. It is a rule, not a gap: it has to grow in, a pod takes it away as it drives through, it grows on into the way, and a bolt holds the roof at once. Cut it and the rock is loose, during a creak too. Only a full column holding was weighed and dropped: cave-ins would have to break growth.

**The roof bolt (`roof_bolt` block).** The driver, used on the underside of a roof, hangs a bolt in the cell under it. Every roof block within 3 blocks of a bolt holds. A bolt is a block, not an attachment: it shows as a plate and rod against the ceiling, a creature or a hand can break it, it goes when its roof does, it drops nothing, and it persists with the chunk like any block. It has no item; only the driver sets one.

**The bolt driver.** A tool (`Consumable.Kind.TOOL`) bought at the repair station ($175) and kept. Its bolts are consumed items sold in packs of 8 for $24 (`Consumable.perPurchase`); a pack that does not fit in the inventory whole is refused and nothing is charged. The driver draws on the pack and the offhand, never on what is worn:
- A right click on a roof sets a roof bolt. Refused: in a pod seat, with no bolts, where the player may not build, on anything that is not natural rock, within 2 blocks of another bolt (it would hold nothing new). The bolt is spent before the roof bolt hangs.
- A right click anywhere else fires a bolt along the look line, 24 blocks. It stops at the first block and changes nothing there; at the first creature it takes 5 health. A Retained has 12, so it takes three (a Tally's one blow breaks it). It hurts another player only where the server allows PvP.
- Either costs one bolt (a creative player's pack is not touched). Firing rests 12 ticks, setting 20.

**Ladder.** By hand: the cave-in is a creak to run from. The driver: you bolt the stretch before you blast, or in the three seconds the creak gives. Later rungs, not built: a pod part that bolts as it bores (the liner's cousin), and a rated roof that needs none.

**Trade-offs.** Bolts cost money every shot, and a bolt set is a bolt not fired. Measured by `BoltDriverPacingTest` on the real driver and cave-in, with the dollars modelled from `EarlyRunModel`:

| What | Number | Basis |
|---|---|---|
| Creak before the first rock falls | 60 ticks (3 s) | measured, `BoltDriverPacingTest` |
| Roof cells that fall, and how far from the person | 29, as far as 3 cells | measured |
| Bolts to end a Retained | 3 ($9) | measured |
| Bolts to break a Tally | 1 | measured |
| Roof bolt spacing in a 1-wide tunnel | 1 every 5 blocks | measured |
| Bolting 100 blocks of tunnel | 20 bolts, $60, 13% of a layer 2 run | spacing measured, dollars modelled |
| Three Retained fights in a layer 2 run | $27, 6% of the run's $455 | modelled |
| The driver | $175, 38% of a layer 2 run | modelled |
| A pack of 8 bolts | $24, 5% of a layer 2 run | modelled |

**Harder or easier.** The cave-in is new and harder, but only a blast starts one, and nothing on foot is shaken by a pod's drilling or by the walk. The default pod build is unchanged (a pilot's roof is never shaken). Unpacked, on foot near a pod's blast, the risk is new: a person with no driver and no bolts has the 3 s creak to leave the stretch (3 blocks flat, a few steps) and otherwise takes 2 to 5 health from one rock. Early game, where a pilot dynamites with a crew mate on foot, the crew mate takes it; on a server with PvP off, only the crew of the charter that set the blast do.

**Knobs.** `CaveInTuning` (`warnTicks`, `cueTicks`, `stretchRadius`, `ceilingReach`, `boltReach`, `shakeReach`, `fallDamage`, `fallDamageMax`) and `BoltDriverTuning` (`range`, `damage`, `fireCooldownTicks`, `setCooldownTicks`, `boltSpacing`); prices and the pack size in `Consumable`.

**Pins.** `BoltDriverTest` (ids, firing and ammo, range, no grief, PvP, the pod seat, setting, the creak before the fall, the held and loose stretch, a bolt set during the creak, the blast hook from a pod's dynamite and whose charter it shakes, a person who ignores the creak, a stop that forgets a creak, persistence across a chunk save and load) and `BoltDriverPacingTest`.

**Open questions.** An organic start for cave-ins in layers 2 and 3 (a loose-roof worldgen feature, or the deep tremors of SPEC section 11), once on-foot exploring has places worth collapsing. Whether the Sleeper's creatures should start one, as the immune response to drilling.

## The tether (#986, A)

**Problem.** A person on foot (SPEC section 9) has nothing between them and a long fall, a grip they cannot walk out of, or a wreck to haul away. CREATURES section 8 lists "a line to the pod's winch: pulls you back, and tows in the Hush fight" as the on-foot kit's answer.

**The line.** The tether is a $90 item at the repair station (0.73 of a stock layer 1 run, `TetherPacingTest`), and a tool: nothing uses it up. Used on a pod the person's charter may access (`PodComponents.mayAccess`; an unowned pod is anyone's, a wreck has no winch) it clips on; used again on the same pod, or sneaking in the air, it unhooks. It pays out `TetherTuning.length` (24 blocks) from the middle of the hull. The 24 crosses a gallery (25 long) and the Prospector's wreck room (11) and not the rail line (63), and is five tow lines (`TetherPacingTest` reads the hollows from the generator).

**Winching.** Using the tether in the air toggles the winch: it hauls the person toward the pod at `winchSpeed` (0.5 blocks a tick, 10 a second, about twice a sprint) and stops by itself at the hull. The whole line takes 2.4 s (`TetherTest`, measured). The pilot, from the seat, uses the tether in the air to start the winch of everyone clipped to the pod. A pod with no power (stranded) has no winch. The pull is a velocity the person's own client moves them by, with its own collision: a push along clear air, never a teleport.

**What the line does to a fall.** Past its length a taut line pulls back, so a person who steps off a lip hangs on it, with no fall to land. The line is a path, not a straight rope: straight when clear, or over one corner (up the face from the person to the winch's height, then across), which is how a person hanging below a ledge is caught and hauled up the face and over it. A line stretched past `snapMargin` (3 blocks) snaps; the longest free fall on a 24 block line is about two blocks a tick at the catch, which holds.

**Snags.** Rock or lava across every route snags the line: the winch does not haul, the person is told, and a line that stays snagged for `snagTicks` (2 seconds) snaps. The winch refuses a lava path (A), so the pilot's reel never drags a crewmate into it; a person already in lava is hauled out. A haul the centre ray calls clear but that closes less than `stallProgress` blocks on the pod in `stallTicks` (the body is stuck on rock the ray missed) counts as snagged and goes quiet. Walking to a clear line starts it over. A snapped line is not lost, only slow to rig again: the tether cools down for `snapCooldownTicks` (10 seconds), the cost of jamming a winch. Unhooking a snagged or taut line pays the same cooldown, and stopping a snagged winch by hand snaps the line, so the price cannot be dodged; unhooking a slack line is free.

**Towing.** With the line clipped, using the tether on a second pod hooks that pod to the first with the tow cable's own cable and rules (`PodTowing`, ADR 0022 and 0049): the charter must be allowed at it, it must be in the tow line's reach, and a pod tows one pod. A wreck is towable. Using it on a towed pod frees it. The person need not ride the tower, so a crew can hook a wreck from the ground and then drive off with it.

**Noise.** A hauling winch plays a clank and sounds a decoy in `creature/DrawSources` (ADR 0078, #1027) at the pod: `noiseRadius` (40) of pull, renewed every `noiseInterval` (10) ticks and lasting two ticks past the next renewal, so it has no gap. A creature drawn to the drill that asks `DrawSources.noiseTarget` while within that radius is sent to the winch instead, the same way as to a thrown decoy. Stopping the winch or unhooking removes its decoy at once, and a snagged or stalled winch (no clank) lapses within the interval. One entry per winch: a renewal replaces the last, since the pod may have moved.

**Ends.** A clip is a session's: it is not saved, and holds only the pod's UUID. It ends on the next tick when the person dies, boards a pod, changes level, or their pod is removed, unloads or is wrecked; a person who reconnects starts free.

**Trade-offs.** It costs a hotbar slot and $90. The line is short enough that a pod is still the way to go anywhere; the winch pulls only when the way is clear, so a cave with corners needs the person to walk the line clear; a snagged line costs ten seconds in a fight.

**Knobs.** `TetherTuning`: `length` 24, `snapMargin` 3, `clipReach` 6, `winchSpeed` 0.5, `arriveGap` 1, `snagTicks` 40, `snapCooldownTicks` 200, `noiseInterval` 10, `noiseRadius` 40, `stallTicks` 20, `stallProgress` 0.05. The price is `Consumable.TETHER`.

**Pins.** `TetherTest` (clip and reach, another charter's refusal, unhook, every end, the length and the snap, the winch's time over the line, the snag and the cleared line, the lip, the loud winch, the pilot, a stranded pod, the tow), `TetherPacingTest` (cost against the run net, length against the hollows), `TetherClientTest` (the drawn line), `RepairStationTest` and `EconomyAffordabilityTest` (the price).

**Open questions.** The Retained's grip on foot (#925) is not built, so there is nothing to winch out of yet: the winch sets a velocity, which a slow from a grip does not touch. The suit timer is not built either. The winch has a clank of its own (`tool.winch`, #2448).

## The thrown kit (#985, A)

**Problem.** CREATURES section 8 gives the operator flares, decoys and charge rounds, and a crew on foot has nothing: the Hush's solo answer is "fused charges and thrown decoys on timers", the Great Listener's is "set a decoy, plant, retreat", and the Retained on foot are kept off by a light in hand, which is also the thing a person needs both hands for. The kit is the operator's rounds by hand, and every throw is bought (pillar 1).

**The three.** Each is a consumable the repair station sells, used from the hand on foot. A throw from a seat is refused and kept; a Badger's operator fires the flare and the decoy instead ([Flare and decoy rounds](#flare-and-decoy-rounds-2469-a)). It flies like a snowball. A flare or a decoy lands on the top face of a block; a wall or a creature turns it back and it drops. A charge sticks to the face it hits, wall or floor, and blasts into it ([#1656](#explosives-without-a-resting-pod-dropped-in-flight-and-set-by-hand-1644-1656-a)); a ceiling or a creature turns it back.

| Item | Lands, then | Reads as | Costs |
|---|---|---|---|
| Flare | stands a burning light block for 90 s | real block light, so every rule that reads block light sees it (the natural spawn, the Retained on foot at block light under 3); and a pod or a person on foot within 10 blocks counts as lit from the tick the flare lands, while the block stands, so neither draws a Retained: the light engine publishes the block's light a tick or more later, and the person is not left open till then (#1073). A flare that finds no footing (water, a solid cell) goes out and comes back to the thrower | $12 |
| Decoy | rings a tin gong every second for 45 s | a noise source: `DrawSources.noiseTarget` hands a creature within 40 blocks the decoy instead of the drill. Drifters (#918) steer at it, and it is on sale | $25 |
| Charge | burns a 3 second fuse, then blasts | the pod's blasting charge, through `PodCharge.detonate`: the 3 x 3 column under it, 1 row deep (2 before [#1458](#explosive-tiers-1458-a), when it shared the seated charge's depth), clears Densestone and natural rock only where the column holds Densestone, spares what is built, bedrock and fluids, hurts a pod in reach by distance | $65 ($55 before #1458) |

**Ladder.** By hand: the kit is the hand stage of the operator's charge launcher (the Badger), which fires the flare and the decoy from a seat at range (#2469); a thrown charge stays in the hand. A crew with the operator throws less; a solo player on foot throws more.

**Counterplay and its limits.** A flare keeps a Retained off a dark pod or a person on foot, and frees no one already held: the cutter or a blow still ends a grip (CREATURES section 3). A charge hurts a person at the blast, but never kills: it leaves half a heart at worst, so the cost of a bad throw is health and a lesson, not a run. Who is hurt is a rule (below). A decoy does nothing to Moloch's things: they are drawn to the dark.

**Measured and modelled** (`ThrownKitPacingTest`, quoted by the PR). Measured from real runs: the throw ranges, the flare's burn, the decoy's lifetime and the charge's fuse, each from landing to its end; prices are read from `Consumable` and a run's net from `EarlyRunModel`, the economy test's own model ($124 in layer 1, $455 in layer 2). Modelled: how long each fight lasts, how fast a person walks (4.3 blocks a second) and the Listeners' patience (10 s).

| What | Number | Band |
|---|---|---|
| Flat throw, level with the eyes (measured) | lands 11 blocks away after 11 ticks | 8 to 16 |
| Lob, 15 degrees up (measured) | lands 24 blocks away after 25 ticks | 14 to 30 |
| Holding a dark stretch for five minutes (modelled fight, measured burn) | 4 flares, $48, 11% of a layer 2 run | 2 to 6 throws, 5% to 25% |
| The Hush, solo: a three minute tow under decoys, two charges | 6 throws, $230, 51% of a layer 2 run ($210 before #1458) | 4 to 10 throws, 30% to 70% |
| A Listener: a decoy, a charge | 2 throws, $90, 20% of a layer 2 run ($80 before #1458) | 2 to 3 throws, 10% to 35% |
| One flare against the Retained's cadence (measured burn) | 90 s against a 20 s wait after a kill: 4.5 gaps | 3 to 10 |
| A decoy's lifetime (measured) | 45 s | 20 s to 90 s |
| A charge's fuse against the walk out of its reach (measured fuse, modelled walk) | 61 ticks against 24 | at least twice, at most 6 s |

**Knobs.** `ThrownKitTuning` (throw speed, flare light, reach and burn, decoy noise, pull and pulse, charge fuse, radius and damage to a person), the three prices in `Consumable`, and `RepairTuning`'s charge depth, damage and reach, which the thrown charge shares with the pod's.

**Decisions (A).**
- The flare is a block, not an entity with a virtual light: the light engine and every light rule see it with no special case, and a scheduled tick puts it out through an unload. Its reach for pods is the one part a block cannot carry (a pod's lights are not block light), so `DrawSources` holds it, and only counts it while the block still stands ([ADR 0078](../adr/0078-draw-sources-are-the-one-place-thrown-things-speak-to-creatures.md)).
- The decoy's hook is `DrawSources.noiseTarget(level, from, drillAt)`: `Drifter.steer` calls it, so the decoy is on sale (#975); the Hush makes its own (#920), and the Listeners add theirs when they land.
- A flare that finds no footing goes out and is given back, with a message: a throw into a flooded bore is a lesson, not a loss.
- Friendly fire is deliberate. A thrown charge hurts the thrower and their own charter's crew (the fuse and the GET CLEAR bar warn them), and other players only where the server allows PvP. It never hurts a pod that another charter owns; an unowned pod and one of the thrower's charter are hurt as the pod's own charge hurts them.
- A thrown charge clears rock only where its column holds Densestone, the pod's own rule, kept in one place in `PodCharge`: otherwise a $65 throw would be dynamite that outranges the seat.
- Thrown things are not saved. A throw whose chunk unloads is spent, as the pod's fuse is; a flare's block is saved and burns out on its own, though after a restart it no longer keeps a pod from being drawn to the dark.

**Open questions.** Whether a decoy should wake the Retained's cousins (Tallies click toward noise); whether a thrown charge should break a creature's grip on a pod when it lands on the hull; a suit lamp that makes the flare optional on foot.

## The light tower (#1614, A)

**Problem.** A playtester asked for a hard-to-craft structure that lights a large region underground (#1614). Darkness is the dread (pillar 2, SPEC) and Moloch's things come to the dark (CREATURES section 2), so a light that ends the dark would end the dread. The user's decisions (2026-11-28): it lights a 24-block radius; it runs on a swappable battery of about 30 minutes or on fuel it burns (coal, charcoal, gas or the like), the PR picks; Moloch's things will not enter its light. The design keeps the light earned and kept: dear to craft, fixed in place, a small circle in caves that run for hundreds of blocks, and it goes dark when nobody feeds it.

**What it is.** A two-high block, like a terminal: a concrete footing with a riveted fuel housing, a lattice mast and a caged lamp. It places where the lamp has room. The block entity is the footing's.

- **Recipe (A).** Einsteinium over two Platinium beside a lantern, over two Cobaltium beside a fuel valve: $5,900 of sale ore at the colony price, plus the lantern and the valve (#2195 put the lantern where a lights unit was). Einsteinium is the layer 2 floor ore, so the tower is a layer 2 purchase in practice: late-ish, after the outpost kit (layer 1 ores and parts), before a Prospector restore ($2,500 and an Einsteinium). It stacks to 1.
- **Fuel, not a battery (A).** It burns pod fuel by its litres (`pod_fuel/*.json`): a litre burns 5 minutes, so a coal (2 L) burns 10, a charcoal (1 L) 5, a biofuel (3 L) 15. The tank holds 6 L: a full tank is the user's 30 minutes. A battery would be a new item, a charger and a recipe for something the game already has: the pod's solid fuels, which a crew carries anyway. Fuel is fed by using it on the tower, one item a click, as a pod is refuelled; a full tank refuses the item, says so and keeps it.
- **Readout.** An empty hand on it: `Light tower: 23 min of fuel left (4.6 / 6.0 L)`, or, dry, `Light tower dark: feed it coal, charcoal or biofuel`. The item's tooltip gives the radius, the burn a litre, the tank and the creature rule. Each number has its unit.
- **Light.** One vanilla block light reaches 14 blocks, so a 24-block radius needs a field. The tower keeps a cubic lattice of points 7 apart round its lamp (171 points within 24) and sets an invisible glow block (block light 15, no shape, replaceable, no drop) in the air cell of each point's 7 x 7 x 7 cube nearest the point, within the radius. A cube of rock gets none. In open air the darkest cell is 3 + 3 + 3 steps from a glow: block light 6. Measured in a flat room (`LightTowerTest`): one pass sets 86 glows and the darkest open floor cell in the radius reads 7, judged against `BlockLightOracle`; the floor 39 blocks out (the radius and the spill) reads 0. Glows are real block light, so every rule that reads block light sees them with no special case: the natural spawn, the outpost's dark hall (`OutpostVisits.Survey.dark`), a person on foot.
- **Moloch's things keep out (the user's rule).** While it burns, the sphere of 24 blocks round its lamp is the tower's light (`DrawSources.towerLighting`; a place at exactly 24 is inside, at 25 outside, both pinned by the test). The Retained and the Tallies read it each tick (`creature/TowerLight`): nothing in it draws them (a pod, a person on foot), none appears in it, and one that finds itself inside lets go of what it holds (the pilot or person is told: `It lets go and backs out of the tower's light`). The two creatures let go differently, so each keeps its own step: a Retained releases a hull or a person and forgets its target; a Tally unclamps from a hatch or pack and forgets its mark, and one already leaving keeps leaving and walks straight out, away from the lamp, to 3 blocks past the edge. One walking the dark turns at the edge. The radius is the rule, not the glows: a cell the light has not reached yet, or a pocket it cannot reach, is still inside.
- **Upkeep and warning.** Warned once at a minute left (`The light tower gutters: 1 min of fuel left. Feed it pod fuel`, with a sound of its own at the lamp, #2512), then told when it goes dark (`The light tower is out of fuel and has gone dark`). Both lines go to everyone within 64 blocks of the lamp (`tellBlocks`), not only those in its light, so a pilot working just past the edge learns the light went out. A person hears one tower notice in 10 seconds, with its count and one sound; a creature's hold puts it off (#2736). Dry, it puts its glows out, 8 a tick, except a glow another burning tower's light covers: overlapping lights leave no gap. It burns by game time: a tower whose chunk was unloaded burns the minutes it missed when it next ticks, so nobody's absence keeps a light burning for free, and a dry tower fed after an absence owes nothing out of the new fuel.

**The ladder.** By hand: a torch in hand or a thrown flare (90 s, $12) keeps the Retained off one person or pod for a moment. A part: the pod's lights keep them off one pod for good. Placed: the tower keeps a 24-block circle clear for half an hour a tank, for the whole crew and anything in it, frees what is already held, and is the first light that does. It is the charter's: a camp at a find, the outpost hall, a wreck site through a tow. The old tools keep their niche, since the tower does not move.

**Trade-offs.** It costs a layer 2 haul to make and fuel to run, ties the crew to its circle, and does nothing about the Sleeper's things, which come to noise (CREATURES: "light keeps Moloch's things away; quiet keeps the Sleeper's away"). A drilling pod inside the circle still draws Drifters. Its fuel is the pod's fuel, so a crew that feeds the tower carries less for the dive.

| What | Number | Measured or modelled |
|---|---|---|
| A litre burns | 301 s (5 min; tuning 300) | measured over 200 ticks, `LightTowerTest` |
| A full tank (6 L) | 30 min | the measured burn times the tank |
| A coal / charcoal / biofuel | 10 / 5 / 15 min | modelled: the item's litres times the measured burn |
| An hour lit | 12 L: 6 coal, 12 charcoal or 4 biofuel | modelled |
| Glows in a flat room 12 high | 86 | measured |
| Darkest open floor cell in the radius | block light 7 (6 at worst in open air) | measured; the worst case modelled |
| A figure placed 10 blocks in walks out | 137 ticks | measured |

**Server cost.** A burning tower looks at 2 lattice points a tick (each a scan of at most 343 cells) and sets at most 2 glows, so its light spreads over about 4 seconds and the light engine sees at most 2 new sources a tick; going dark it removes 8 a tick. `LightTowerTest.aTowerCostsTheTickLittle` times a whole pass in one call on the wall clock: 171 points setting 107 glows took 1.2 to 3.4 ms, and a pass holding them 0.4 to 0.7 ms, so the shipped 2 points a tick cost about 14 to 40 microseconds, under a thousandth of a tick (the test fails at 1 ms). It never loads a chunk: a point whose cells are not loaded waits for the next pass. A glow its tower could not take away (an unloaded chunk) puts itself out on a random tick when no burning tower's light holds it.

**Knobs.** `LightTowerTuning`: `radius` (24), `latticeSpacing` (7), `glowLevel` (15), `surveyPointsPerTick` (2), `glowRemovalsPerTick` (8), `tankLitres` (6), `secondsPerLitre` (300), `lowWarningSeconds` (60), `tellBlocks` (64). The recipe; the litres a fuel gives (`pod_fuel/*.json`).

**Decisions (A).**
- Fuel only, no battery: it reuses the pod's fuels and needs no charger. A battery stays open if a playtest finds feeding fiddly.
- The light is a sphere, not a flood from the lamp: it passes through rock, as the creature rule does, so a sealed pocket inside the radius is lit too. A flood fill would cost a pass over up to 58,000 cells.
- A tower frees a pod or a person a Retained or a Tally holds, where a pod's lights and a flare do not: the user's rule is that they will not enter its light, and one holding a pod inside it would be in it.
- The light is the tower's own, not the charter's: any crew can feed it, and its light keeps things off everyone.
- No placement limit (the surface too, where nothing of Moloch's lives). The recipe is the limit.
- Fed by a click on the block, so a seated pilot gets out to feed it, as at the outpost's pump and sell terminal. A tower stands still beside work done on foot or from a parked pod, and feeding from the seat at a distance would be a new control for one block.
- The going-dark sound is `DeepSound.LIGHT_OUT` (#1937), the sound a thrown flare makes burning out, played lower for the bigger lamp: a flame sputtering, falling in on itself, and its casing ticking as it cools. It replaced vanilla's extinguish hiss, which `gradle/banned-vanilla-sounds.txt` now bans.
- To an unattended outpost's survey, a burning tower counts like any lamp, and its tank does not limit that protection: the survey reads the hall's block light while it is loaded, and a lamp already keeps a hall lit for free with no end ("By hand: light", above). The tower matters to the survey only if lamps someday cost fuel.
- Where the player first meets it: the handbook's Staying Safe page names the tower, its parts and where each ore is mined (Einsteinium at the floor of layer 2, Cobaltium in Shift Change, Platinium in the Deep Claim), and the recipe book shows it like any recipe. Its tooltip and readout hint say what to do with it.

**Open questions.** Whether a tower should be noise the Sleeper's things hear. A bigger tank or a battery tier as an upgrade.

## Pod hazard cues (#854, A)

**Problem.** A gas blast and a hard landing cost hull, and an overloaded pod's jump did nothing, each with no cue of its own. A player could not tell what had happened, or that the cargo was the reason the rotor would not lift.

**Cue.** Every hazard that hurts or blocks the pod names its cause the first time and while it lasts: an action-bar line, a sound at the pod and, where it is cheap, particles.

| Hazard | Line | Sound | Particles |
|---|---|---|---|
| Gas blast, per pod hurt | `Gas blast: the hull took N` | `pod.explosion` | green gas cloud |
| Hard landing, per landing that costs hull | `Hard landing: the hull took N. Hold jump to brake` | `pod.crash` | dust |
| Overloaded lift, when the pilot presses jump with no lift | `Pod overloaded: the rotor can't lift this cargo. Dump some` (or `...can't lift this load` when cargo is not the reason: towing takes the lift) | `cargo.full` | none |

**Who is told.** The line goes to every player seated in the pod, because all of them are in the hull that was hit; the lift line goes to the pilot alone, the only one who presses jump. The sound is played at the pod, so everyone in earshot hears it.

**Rate.** A blast and a landing cue each event, and say nothing when the hull took under half a point (gas above sea level, a soft landing, a blast out of reach). A hit that empties the hull still reaches the riders it ejects. The overloaded line cues on each new press of jump, and repeats every `PodCuesTuning.overloadRepeatTicks` (40) while it stays held, a little under the 60 ticks the line stays on the bar.

**Open.** A tiered sensor could name a hazard before it hurts (the ladder's second stage); this is only the by-hand stage, the cue after the fact.

## Environment ratings (#989, A)

**Problem.** SPEC section 11 gives every depth ratings for heat, pressure, flooding and quake bracing and says an outpost built below them is uninhabitable. Nothing in the game said what a block holds, what a depth asks, or whether the block in your hand would hold where you aim it, and [#926](https://github.com/pkeppeler/deepcharter/issues/926) (creatures break exposed unrated blocks) needs those answers first. The model is ADR 0076 (`docs/adr/0076-*.md`).

**Where ratings start.** Layers 1 and 2 ask nothing (`RatingTuning.DEFAULT`): CREATURES section 9 states the first notice "below layer 2", and the note above says rated materials matter from layer 3 on. The tags still rate the blocks, because layer 3 and up will ask for them; layer 3's row comes with its worldgen ([#972](https://github.com/pkeppeler/deepcharter/issues/972)), and a test fails until it states one. So today the readout shows nothing on the surface or in layers 1 and 2, and the spec sheet is what a player sees.

**What a block holds (measured: `OutpostRatingsTest` reads the tag data, the same the game reads).**

| Block | Heat | Pressure | Flooding | Quake |
|---|---|---|---|---|
| Packed shale, breach crust (layer 1's own rock) | 1 | 1 | 1 | 1 |
| Green shale (layer 2's own rock) | 2 | 2 | 2 | 2 |
| Basalt and columnar basalt (layer 3's own rock) | 3 | 3 | 3 | 3 |
| Slag brick (fused from spoil) | 2 | 2 | 2 | 2 |
| Company kit (plate, concrete, beam, terminals, lamps) | 2 | 2 | 2 | 2 |
| Window glass | 2 | 0 | 2 | 0 |
| Grating | 2 | 0 | 0 | 2 |
| Vanilla blocks, regolith, stalks, glowcaps, ore, rubble | 0 | 0 | 0 | 0 |

**The readout and the sheet.** Where a depth asks something, holding a block and aiming at a block puts a word above the hotbar, two lines under the top of the block readout (`PlacementReadoutHud`, fading as the block readout does): HOLDS HERE or WILL NOT HOLD UNATTENDED, and for the last "Short on: heat, quake". A block's tooltip, its spec sheet, states "Rated: heat 2, pressure 2, flooding 2, quake 2"; a block rated nothing has no such line. Where a block holds comes with the first layer that asks.

**Left to others.** SHELTERED and its shelter hook are #926's: they need the shell's exposure, so that issue adds them with its rule. Whether an outpost's shell holds its layer comes with its first caller, the suit timer and uninhabitable outposts ([#993](https://github.com/pkeppeler/deepcharter/issues/993)).

**Cost of a rated shell (modelled, an example for a future layer that asks level 2; no layer does yet; `OutpostRatingsPacingTest`).** A small outpost is a room 3 by 3 inside and 2 high with a shell one block thick: 82 blocks. Below layer 1 a hand cannot break rock, so the shell is slag brick, 2 spoil each: 164 spoil. A Mole with tier 2 parts and a full spoil bay brings 32 bricks per layer 2 run, and the hopper does not change that run's net, $413. That is 3 runs of spoil and no money. From layer 1 spoil a stock Mole brings 21 bricks and nets $115 a run: 4 runs.

**Decisions (A).**
- Ratings start at layer 3; layers 1 and 2 ask nothing.
- Slag brick is level 2: the one rated block below layer 1 that a player can make, and the reason the hopper and the processor matter from layer 3. Its pressure went to 3 with layer 4 (#2162) and to 4 with layer 5 (#2563), its quake to 3 with layer 5, as the Company's blocks' did, so it stays the fix in every built layer.
- Glass and grating are rated unevenly on purpose, so the four axes mean different things and a window is a weakness in a shell.
- A vanilla block is unrated: a pack may rate one by adding it to a tag.

**Knobs.** `RatingTuning.DEFAULT` (the layer rows and the highest tag level), the tags in `data/deepcharter/tags/block/rating/`.

**Layer 3's row (#972, A).** Heat 1, pressure 2, flooding 1, quake 2: its caverns are huge and their roofs far, so pressure and quake are what it asks; it has no water and little heat. Green shale, slag brick and the Company kit hold there; layer 1's packed shale falls short on pressure and quake. Layer 3's own basalt is rated 3 on every axis, one above green shale, as each layer's rock has been one above the last's.

**Open questions.** None for the row; layer 4 states its own.

## Vanilla block movers and the breach crust (#1110, A)

**Problem.** The crust at each layer's floor is the one gate the pod's drill, a creative hand and nothing else may open ([ADR 0059](../adr/0059-the-campaign-world-has-fixed-bands-from-y-320-to-y-minus-2032-and-old-worlds-are-not-migrated.md), [ADR 0061](../adr/0061-a-crossing-in-the-campaign-world-is-an-event-in-place-found-by-the-root-vehicles-y-with-the-crust-rows-as-hysteresis.md)). It had stone's blast resistance (6) and vanilla's default push reaction, so any explosion of power 3 or more broke part of it, and a piston pushed it, pulled it (sticky) or lifted it. A broken crust skips the breach gating: no crossing event, no hull cost, no transmission.

**Rule.** Every crust block (the crust rows of every layer's floor, found from `CampaignBands`, not only the last) has bedrock's blast resistance (3,600,000) and `PushReaction.IMMOVEABLE`, and is in `minecraft:wither_immune` and `minecraft:dragon_immune`. The grained crust that replaces it at a seam or decoy (#216) holds the same. Its hardness stays 5, so the drill's refusal, the hand-break guard and `PodCharge`'s spare of crust are unchanged. An enderman cannot hold it (it is not in `enderman_holdable`), and a falling block lands on it and leaves it alone.

**Decision.** Blast-proof and immovable, with no tell: a blast that meets crust is a blast that meets a wall, which is what a player expects of a floor. A visible or audible tell (a thud, a spark) was left out because no hook catches "an explosion reached this block" without a mixin on `Explosion`, and the crust's job is to be a floor, not a puzzle.

**Survival TNT.** The recipe exists and crafts (nothing removes vanilla's, and unknown recipes still craft, [ADR 0070](../adr/0070-the-server-recipe-book-holds-exactly-the-known-recipes-and-the-vanilla-recipe-packets-carry-it.md)), but the gunpowder has no source in the pack: no vanilla monster spawns (#943), the vanilla structures that hold loot are emptied or unreachable, the Nether and the End have no portal, and the salvage crate drops planks, sticks, cloth and redstone. The crust is blast-proof anyway, so creative and operator `/give` change nothing.

**Tests.** `BreachCrustMoversTest` runs each mover against the crust of every layer: TNT, a creeper (3), a charged creeper (6), an end crystal, a bed or anchor (5, fire), a wither's spawn blast (7), a piston push, a sticky pull, a piston lifting from under the floor, a falling block, and the wither, dragon and enderman tags.

## The Fungal Hollows (#972, A)

**Problem.** SPEC section 3 makes layer 3 huge caverns of glowing fungi with spore gas and the first real exploring on foot, and #504 settled its rock: columns that line only the faces open to air, cheap dark cubes behind. The band must stay cheap to generate (ADR 0029).

**The band.** Y -768 to -513 (256 blocks), the three zones in equal thirds: the Garden on top, the Spore Fields, the Quiet at the bottom. The caverns are three stacked halls, each about 85 blocks: the band's density is a floor, two holed rock shelves at the zone edges, and 2D basalt columns that stand from floor to roof, fewer in the Quiet. The roof rows under layer 2's crust are open, as layer 2's top is under layer 1's. Every block of the core within `depth` (1) blocks of an open cell, straight along an axis, becomes a column (`AirFaceLiningFeature`), after the zone fill, so exposed ore keeps its basalt host.

**The columns (#504).** Both basalt blocks draw hexagonal columns on each face that is open, to air, water or any other block that does not fill its cell, except lava and the columnar basalt itself, so a shaft a pod digs is lined like a cavern ([ADR 0259](../adr/0259-layer-3s-rock-draws-its-columns-on-its-open-faces-and-no-block-changes.md)). This is a look only: digging changes no other block, so drops, prices, hardness, light and the scanner are as they were. Behind the columns each block has a dark body flush with the rock beside it, so nothing shows between them, even through rock one block thick. The core is columned in layer 3's own rows only: its beds in layer 4's top, and a core built with in another layer, are plain cubes. A core built with in layer 3 shows columns.

**The hazard: spore gas.** The Spore Fields' fill holds the layer's most gas pockets (12% of non-ore rock against 5 and 6), and the pockets are the existing `gas_pocket`: the same blast, sounder, scanner tier and sideways share. No new counter is needed, so the gas ladder serves layer 3 as it is; a haze of spores marks the zone: the biome's ambient particles, dust motes at 0.3 and cold `minecraft:glow` glints at 0.02 (the user's pick from the concept stills, #1147). Spore-gas clouds that drift in the open caverns belong to the Drifters (#918).

**Light.** Glowcaps, a small fungus on cavern floors, give block light 6 (`LayerTuning.glowcapLight`): cold, small and scattered, so the caverns stay dark and a lamp still matters. A picked glowcap is a hand light (`hand_lights`): it keeps the Retained off a person on foot as a torch does.

**Lava stays in the rock.** The lining lines lava that faces a cavern and turns lava up to two blocks further in to basalt (`AirFaceLiningFeature.SEAL_MARGIN`), because a columnar block passes light; one block let lava light the caverns round it. Lava on the faces lit thousands of open cells and made the band cost 2.90x `tall_layer` per row; sealed, it is within ADR 0086's per-band bar (the judged pool is on #1133). Lava is still a drilling hazard inside the rock, at the table's chance per block of rock that is not near a cavern.

**Ore and hazards.** The original's rows 134 to 203 in thirds, by the formula of ADR 0015: more Goldium and Platinium, Einsteinium in every zone, Cicatrium 0.08% to 0.12%. Densestone 10% to 13% and lava 5% to 6% of non-ore rock, never less than Prospector's Run.

**Steps.** Layer 3's fill, lining and growth stand in decoration steps no other biome uses, so they reseed no feature of layers 1 and 2 ([ADR 0015](../adr/0015-zones-are-filled-block-by-block-from-the-originals-rows.md)'s amendment), and its growth and lining never write outside their own chunk ([ADR 0088](../adr/0088-layer-features-never-write-outside-their-own-chunk.md)).

**Tuning knobs.** The noise in `campaign.json` (column threshold 0.40, 0.62 in the Quiet; shelf thickness and holes), `line_hollows.json` (`depth`), `groove` in the two basalt blockstates (`GROOVE` in `tools/layer_concepts/make.py`), the glowcap counts in `glowcaps_<zone>.json`, the fills in `fill_<zone>.json`, `LayerTuning.glowcapLight`, and the giants' looks in `tools/fungus/make.py` (`GLOW`, `ROOTS`).

**Look calls.** The user picked from the concept stills (#1147): the shipped fog, glow, ambient light, bare Quiet and cold basalt with lava kept in the rock stay; the spore gas is the denser haze. The giant fungi grow mixed ([#1202](https://github.com/pkeppeler/deepcharter/issues/1202)): great stalks, parasols and spire clusters, weighted per zone. The Garden grows all three forms, the Spore Fields mostly spires, and the Quiet lone parasols, with some spires and no great stalks. Each giant stays inside its own chunk, at most 15 blocks across, and glows: a parasol's rim and gills, a spire cluster's tips. A parasol's gills are dark between and brightest at the rim, and dim veins of the same cold light run down its stem from the cap to the ground ([#1329](https://github.com/pkeppeler/deepcharter/issues/1329)). Drifters and Overgrowth are #975 and #976.

**Open questions.** The Garden and the Spore Fields borrow layer 2's drone and music until layer 3 has its own; the Quiet is silent on purpose.

## The Drowned Deep (#2162, A)

**Problem.** SPEC section 3 makes layer 4 flooded caverns and pressure, and LORE section 11 names its zones: the Seep, the Drowned Road, Black Water and the Basin, whose breach is underwater. The band must stay cheap to generate (ADR 0086), and its water must neither flow on its own nor cost the light engine. The pod under water is [#2163](https://github.com/pkeppeler/deepcharter/issues/2163)'s; this band only has to be reachable.

**The band.** Y -1024 to -769 (256 blocks), under layer 3's floor crust, which is now a real breach. Unbuilt depth is Y -2032 to -1025. Layer 4 has four zones of 64 rows each (`Zones.count`; layers 1 to 3 keep three). The rock is siltstone (`deepcharter:siltstone`), grey art tinted per zone as layers 2 and 3's rock is (`RockTint`): the Seep a wet mud grey-brown, the Drowned Road a dim grey-teal, Black Water a cold steel blue and the Basin a drowned grey-green. The last two are the zone tints the layer 4 ores were approved on. The top 25 rows interbed with layer 3's basalt, as layer 3's top does with layer 2's shale. Its floor crust is drawn from the seed, as layers 2 and 3's are.

**The shape (A).** Each zone has its own cavern, gated to its rows, inside one `y_band` that is sampled only in the band (ADR 0136):

- **The Seep:** rock under a solid roof, cut by wide flooded pockets (`cave_cheese` under -0.3) and thin vertical fissures where the water comes down (`|drowned_fissures|` under 0.05).
- **The Drowned Road:** a flat tunnel 19 rows tall, centred on Y -866, that winds along a ridge of 2D noise (`|drowned_road|` under 0.2), in a pillared gallery from Y -886 to -842 (pillar noise over 0.5), with pockets beside it.
- **Black Water:** one wide hall from Y -955 to -901, its floor and roof moved by 2D noise, with few pillars (pillar noise over 0.6, about as sparse as the Quiet's columns).
- **The Basin:** a lower hall with more pillars (over 0.5), whose floor runs down to a few rows above the crust, so the breach lies under the water.

Each zone's term is sampled only on its own rows, rounded out to the 8-row cells, so a cell reads one zone's noises. The one overlap is deliberate: the Basin's gate runs 8 rows over its zone, to Y -952, because its hall's roof rises into them, and Black Water's gate covers the same rows, so a cell there takes the more open of the two halls and the edge between them is not a flat ceiling. Measured (`DrownedDeepTest`, 3 chunks): the Seep is 56% water, the Drowned Road 66%, Black Water 83% and the Basin 76%. The band is open on purpose: solid rock costs the material rule and the fill per block, water costs almost nothing (the flood measured within noise of none), so the open shape is what keeps the band near the cost bar.

**Water.** Every open cell of the band is flooded with still water. `deepcharter:flood` (`FloodFeature`) writes it into the chunk being generated, after the fill and the seal, so it gets no fluid tick, as the zone fill's lava gets none (ADR 0015). Water never rises, so a bore down through a cavern's roof leaves the shaft above it dry; a cut into a cavern lets the water into the cut and down, never up. A room cut later seals its shell against water as against lava (`RoomSeal` replaces every fluid). The pod's liner seals against lava only, and water needs no lining: the water that comes into a bore stays at the row it came in at or below it, and its answer is the cab's seal ([#2163](#the-pod-under-water-2163-a)), not a ring. `DrownedDeepTest` cuts a shaft down to a cavern and a tunnel sideways into one, each with the sample ticking, and the water fills the tunnel and never rises into either shaft. The seal: the air-face lining runs with siltstone as both its rock and its lining, so it changes no rock and only turns lava within 3 blocks of a cavern to siltstone (`AirFaceLiningFeature.SEAL_MARGIN`), and no lava lights or boils the water.

**The warning before it.** A rider whose pod first reaches the Quiet, layer 3's floor zone, and whose cab would leak under layer 4's pressure is told once, in chat: "Below the Quiet the caverns are flooded, and this cab leaks under that water: a tier 3 hull seals it." (or that no hull the pod takes seals it). A pod already sealed for it says nothing (`PodSeals.warnOfTheFloodBelow`, `PodUnderWaterTest`).

**Ore and hazards.** The original's rows 203 to 272 in quarters, by ADR 0015's formula carried down, and the new ores by ADR 0143's neighbour rule. Row 260 is where the original's base tier range widens to six, so the Basin's Einsteinium jumps (0.68% of a block, against 0.19% above it), and its new ores follow it: the Basin pays best by far.

| Zone | Sale ores | Cicatrium | Company Rock | Lava | Gas |
|---|---|---|---|---|---|
| the Seep | Goldium to Mendelevium | 0.14% | 14% | 6.5% | 6.5% |
| the Drowned Road | Platinium to Mendelevium | 0.16% | 15% | 7% | 7% |
| Black Water | Platinium to Nobelium (0.024%) | 0.18% | 16% | 7.5% | 8% |
| the Basin | Einsteinium to Lawrencium (0.042%) | 0.20% | 17% | 8% | 9% |

The hazards step up zone by zone from just over the Quiet's (13%, 6% and 6%); a hazard's chance is of the rock that is not ore.

**Light and fog.** Each zone sets its own through biome attributes: fog and sky the same colour, darker with depth, Black Water darkest and closest (2 to 24 blocks). Each zone's water fog is a stated colour whose red is exactly 0, as the Quiet's above it is, so the eyes' adjustment under water never lifts it toward a full channel and no zone edge lifts it either (#1213, ADR 0062's note of #1187); it ends where the zone's air fog ends. Each zone tints its water blocks to match its rock (`water_color`). The Seep, the Drowned Road and the Basin borrow layer 2's drone and music; Black Water is silent, as the Quiet is.

| Zone | Fog, distances | Ambient light | Water fog | Water fog end | Water tint |
|---|---|---|---|---|---|
| the Seep | `#0a0d10`, 3 to 40 | `#08090a` | `#000c0a` | 40 | `#7c7450` |
| the Drowned Road | `#070c10`, 3 to 36 | `#07080a` | `#00100e` | 36 | `#48766e` |
| Black Water | `#020406`, 2 to 24 | `#040506` | `#000208` | 24 | `#263a4a` |
| the Basin | `#050806`, 3 to 32 | `#050605` | `#000a04` | 32 | `#4a6840` |

**What lava and water leave (#2792).** Stone, cobblestone and obsidian, where a bore lets them meet. A drill takes these (`#deepcharter:lava_stone`) in any layer in no more time than the layer's own rock. Before that, one source that a flooded bore turned to obsidian held a Badger for about 56 s and took about 11% of its tank. They shut an unlined shaft over its pod: [#2799](https://github.com/pkeppeler/deepcharter/issues/2799) opens the way through.

**Steps.** The fill, the seal and the flood stand in decoration steps 1, 2 and 3, which no other band uses, so they reseed nothing above them ([ADR 0015](../adr/0015-zones-are-filled-block-by-block-from-the-originals-rows.md)'s amendment, `CampaignDecorationStepsTest`), and none writes outside its own chunk ([ADR 0088](../adr/0088-layer-features-never-write-outside-their-own-chunk.md)).

**Outposts.** Layer 4 asks heat 1, pressure 3, flooding 2 and quake 2 (`RatingTuning`): flooding and pressure step up one each. Pressure 3 is where the pod's seals (#2163) leak a stock cab and a tier 3 hull holds. Siltstone is rated 3 for pressure and 2 on the other axes, so it holds in its own layer, as basalt does. The Company's blocks and slag brick go from pressure 2 to 3, so the kit's plates and the leak line's fix (slag brick) still hold every built layer (`DeepOutpostTest`); green shale stays at 2, so a layer 4 hall leaks through the rock the kit leaves (its floor and hatch) until that is patched, as a layer 3 hall does through packed shale. The suit pays for the pressure step on foot.

**Crate caves.** Each zone tries for crate caves, with more places the more of it is water, since a cave needs solid rock round it, so each zone holds about as many as layers 2 and 3 do (21, 21, 17 and 23 deep crates in 36 chunks, `OrePlacementTest`). A crate cave is carved only in solid rock, and water is not, so every one is a dry, sealed room in the drowned rock until a bore opens it. Its crates roll `deep_layer_4.json`: layer 3's table with a survey slip in 50% and a tier 3 unit in 12%, since the unit ladders stop at tier 3.

**Not yet.** No finds (each layer brings its own kind, and layer 4's has no issue yet) and two creatures: the [limpets](#limpets-and-the-operators-arm-921-a), which key on the `deepcharter:drowned_deep` biome tag that holds the four zones, and [the Undertow](#the-undertow-922-a) in the Basin. Convoy Nine came with the Hauler ([#2550](#the-hauler-and-convoy-nine-2550-a)), Hal's Mole with [its log](#the-notes-of-the-deep-and-hals-mole-2760-a).

**Tuning knobs.** The layer 4 subtree of `campaign.json` (each zone's thresholds and rows) and the `drowned_*` noises; `fill_<zone>.json`; `line_drowned_deep.json`; each zone biome's fog, water fog and water tint; `RockTint`'s layer 4 colours and contacts; `RatingTuning`'s layer 4 row.

## The Notes of the deep and Hal's Mole (#2760, A)

**Problem.** The story below layer 2 had three of its ten Notes in the game. The rest have a zone each and no place, in halls a crew falls through in a minute, and worlds exist whose halls are generated. What the lore's reader needs most, Hal's log, lies in a wreck that was not built.

**How a crew finds one.** The server sets a Note beside the way the crew is going, on ground nobody knows, with a miner's lamp still burning beside it ([ADR 0326](../adr/0326-the-deep-notes-are-set-beside-a-crews-way-as-it-comes.md)). The lamp is what they see. It says the same thing in every zone, so after the second one a crew goes to a lamp.

| Note | Zone | Beside |
|---|---|---|
| N12, Personnel memo | the Garden | a lamp |
| N13, Roz's page | the Spore Fields | a lamp |
| N17, the hymn sheet | the Drowned Road, in the water | the first pod behind the Hauler, and a lamp |
| N18, Hal's Mole log | Black Water | in MOLE-0117 |
| N19, Roz's page | the Basin, in the water | a lamp |
| N20, Roz's page | the Singing Halls | a lamp |
| N21, Template printout | the Switchboard | a lamp |

**MOLE-0117.** A Mole on the floor of the hall, worn by still water, nobody in it, an oil lamp still burning on its masthead: the lamp he misses in T27. Its light is made out from some 30 blocks, past the fog. From T27 on a wreck locator points to it and calls it MOLE-0117, until the crew has his log. Its radio crackles as a crew comes within 40 blocks: five times, three seconds apart, faint at first and louder the nearer they are. While they stay the five come again each minute, up to three rounds, and a step out of reach costs none, so that somebody who turns, drills and listens again still has something to go by; then it is silent for five minutes. Once N18 is filed it is silent for good. Using it opens the log. It stays: nothing takes or breaks it, a tow cable finds no hold, and no other gauge, marker or line speaks of it.

**How many a crew meets** (measured by `PlacedNotesCrewTest` and `PlacedNotesExplorerTest`, `DEEPCHARTER_NOTE_CREWS=5` three times, at beb8d0e94, 15 crews of each kind; met is within 16 blocks and in view; the hymn sheet is out of the count, as no crew there comes by the convoy):

| | Bores straight down | Walks in each hall |
|---|---|---|
| Notes met, of 6 | 5.3 | 4.3 |
| MOLE-0117 is set | 15 of 15 | 15 of 15 |
| It lies in a tier 1 locator's reach while they are in Black Water | 15 of 15 | 15 of 15 |
| They meet it with no locator | 14 of 15 | 12 of 15 |

These are 30 places of one world, 2,000 blocks apart, and not 30 worlds. The crew is a bot of one player: it bores at 8 ticks a block, falls through open space, and the second kind walks 35 seconds in each hall, no more than 40 blocks from its bore. It goes to a lamp in plain view, a Note's within 20 blocks and the Mole's within 30, and toward the Mole's radio, of which it hears one round of five crackles, not three. It has no wreck locator.

**Knobs.** `PlacedNotesTuning`; the note of each zone and how far off it is made out, in `PlacedNote`.

**Open questions.** Should a pencil path lead from Okoro's log to the Mole, for a crew that went by it?

## The Lattice (#2563, A)

**Problem.** SPEC section 3 makes layer 5 crystal and geode, and LORE section 11 names its zones: the Geode Fields, the Singing Halls and the Switchboard. After four layers of dark rock and water it has to feel like another place, and each zone stranger than the one above. The band only builds the place: its creatures ([#928](https://github.com/pkeppeler/deepcharter/issues/928)), its boss ([#929](https://github.com/pkeppeler/deepcharter/issues/929)) and its notes come later.

**The band.** Y -1280 to -1025 (256 blocks), under the Basin, in three zones. The rock is hornfels (`deepcharter:hornfels`), baked stone, tinted per zone (`RockTint`). Its top rows interbed with layer 4's siltstone. Unbuilt depth is Y -2032 to -1281. Its last three rows are the last crust, which no drill opens.

**The breach under water (A).** The Basin's water stays over the hole ([ADR 0286](../adr/0286-no-fluid-crosses-the-top-of-layer-4s-floor-crust.md)). A pod drills out of the bottom of a flooded hall and drops into dry rock with the water hanging over it. The way back is the same hole, and nothing has to be sealed.

**The shape (A), zone by zone** ([ADR 0287](../adr/0287-the-lattices-crystal-is-placed-by-features-in-a-decoration-step-of-its-own.md)):

- **The Geode Fields:** solid rock that hides closed geodes, 12 to 21 blocks from the middle to the outside of the shell. A pale shell of chalcedony, a lining of lit crystal, and open space inside. Faults, narrow cracks open from under the roof down into the halls, run through the zone and break some geodes open, so a crew that finds one sees the light in the wall. The rest show nothing from outside: the scanner's caves or luck finds one.
- **The Singing Halls:** halls about 70 blocks high with few pillars, crystal spires up to 30 long hanging from the roof and standing on the floor. One clearing of 32 by 32 blocks to every 96 by 96 has no spires, for #929's arena.
- **The Switchboard:** wells that open in the halls' floor and run down to the last crust, joined by two galleries, at Y -1223 and Y -1251. Threads of crystal hang the length of each well, and pulses of light run down them. The threads that start in the hall above show a crew where the way down is.

**No trap.** From every place a Prospector fits in the sample (66,828 of them) there is a way to the halls that never needs to break Densestone and climbs only through open space (`LatticeTest`). The Geode Fields are the one zone of the deep that is mostly rock, so they hold a third of the hazards the ladder would give: 6% Densestone, 3% lava and 3.5% gas, where 18%, 8.5% and 9.5% would come next. At those, nearly every slab a Badger bores would need its rock bite, and at this depth a tier 4 drill's bite takes 17 s and about 25 hull (before a radiator), over 84 rows, and three slabs in four would open lava. The faults are the other way down.

**Ore and hazards.** The original's rows carried down (ADR 0015) and ADR 0143's neighbour rule. Emerald ($20,000, mass 6) starts in the Singing Halls and Ruby ($32,000, mass 7) in the Switchboard, where the window drops Cicatrium.

| Zone | Sale ores | Company Rock | Lava | Gas |
|---|---|---|---|---|
| the Geode Fields | Einsteinium to Lawrencium, Cicatrium | 6% | 3% | 3.5% |
| the Singing Halls | Einsteinium to Emerald (0.026%), Cicatrium | 19% | 9% | 10% |
| the Switchboard | Einsteinium to Ruby (0.012%) | 20% | 9.5% | 10.5% |

Lava, gas and Company Rock are kept one block off open space, so the faces of a hall are crystal, rock and ore.

**Hard rock ([ADR 0289](../adr/0289-hornfels-asks-for-a-tier-5-drill-and-a-blast-opens-one-slab-of-it.md)).** A drill under tier 5 cuts hornfels seven times as slowly: about 12 s a slab for a tier 4 Badger, against 1.7 s. Open space, crystal and ore are as quick as anywhere. The ladder: look round in the pod you have; carry charges, each of which opens one slab whatever its size; fit drill 5 ($50,000) and it is ordinary rock. Only a Hauler takes that drill, and most crews arrive in a Badger, so the lines a crew meets at the rock name the Hauler. The action bar says it half a second into each slab, which leaves the bar free for a warning the rest of the time; each of the crew reads it once in full in chat, on the first slab, which then leaves the bar out; the block readout says it on foot, since from a seat the crosshair rests on the pod; the drill's page says it to a Hauler and a Badger, without the Hauler's name: the Badger's tier 5 row above it reads "NEEDS A HAULER".

| | Badger, tier 4 | Hauler, tier 4 | with drill 5 | Ready for layer 5 |
|---|---|---|---|---|
| hornfels as other rock, before the geodes' walls were mended | $8,750 a minute | $10,130 | $10,920 | 337 min |
| x7, as built | $4,970 | $4,580 | $10,880 | about 350 min, 90 after layer 4 |

These are the balance model's, with the Hauler in it (#2550). Layer 4 pays the same Badger $4,660. A Badger that blasts through every dive earns about $6,800: an estimate, held by no `Assumption`, and the model's pilot does not blast. **Knobs:** `HardRockTuning`.

**Ratings.** Heat 1, pressure 4, flooding 2, quake 3: the layer is dry and cold, so only pressure and quake step up. A stock suit lasts 60 s on foot, the floor `SuitPacingTest` holds every built row to. The Company's blocks and slag brick go up to pressure 4 and quake 3, so the kit and its fix still hold every built layer.

**Light, fog and sound.** The crystal lights the layer: a block of it gives light 9, a cluster 7, and one block in eight of a thread 8 (`LayerTuning`), all of it tinted cold by the biome's block light. The Halls are the one place in the deep where a crew sees farther than its lamp, so their fog stands back.

| Zone | Fog, distances | Ambient light | Far chime of crystal, a tick |
|---|---|---|---|
| the Geode Fields | `#08070f`, 4 to 48 | `#0b0c14` | 0.0003 |
| the Singing Halls | `#0a0c18`, 8 to 112 | `#1d2638` | 0.0016 |
| the Switchboard | `#050c12`, 6 to 80 | `#141d26` | 0.0008 |

The drone is the layer's own (`ambient.layer_5_loop`, a recipe in `tools/sounds/recipes.py`): a low fifth with five notes of glass over it that swell and fade out of step.

**The look.** The user's pick of 2026-12-26: "Frost for the singing halls, glass for the switchboard, nerve for the third." Of the veins in the Geode Fields' rock, on 2026-12-27: "small forks". Each zone has rock and crystal of its own, so a crew sees where it is before it reads the depth.

| Zone | Rock | Crystal | Light it throws |
|---|---|---|---|
| the Geode Fields | dark and fine-grained, a pale vein that slants and forks through one block in five | grey-violet | `#eef0ff` |
| the Singing Halls | plain | pale ice-blue | `#d6e8ff` |
| the Switchboard | dark and chipped | threads only | `#8fc6ff` |

The client picks the look from a block's place (`ZoneLook`): there is no block or block state for it, so it costs the world nothing and an older chunk needs no update. The price is that hornfels or crystal carried up to the town has the halls' look, as the item does. Rock changes look over the same rows as its colour, along a line that winds a few blocks at a time, because single blocks of the other rock would read as ore. An ore, a find or scrap wears the rock it sits in. Crystal changes at the zone's edge, so a geode or a spire has one look from end to end. The scanner, the map, and the bits that fly off a broken block show the same.

The light of a zone is its block light, so a lamp or a torch placed there takes the colour too. The ores beside a torch and a floodlight in the Switchboard still tell apart (evidence scenario `lattice-crew`).

**Seeing is not being safe.** Crystal light does not count as light to what comes to the dark: a person on foot in a lit hall draws as they would in a black one, and only a light brighter than the crystal (10 or more) keeps it off (`creature/Lit`, the one place that says so). What lives there, the [Listeners](#listeners-the-burst-and-the-echoes-928-a), is blind, so nothing tells a player this today: the line that explains it comes with the first creature of the dark in the layer.

**The way home.** A climb from the layer's floor (1,343 m) takes a stock Badger 7.4 of its 10 L, with as much as it can lift, and the return gauge has that mark from the moment it lands. A wreck is brought up by a stock tug with a full fuel can.

**What the light costs.** Nothing that shows: 25 new chunks take 2.3 to 2.4 s with the crystal lit and 2.3 s with it dark, and a bore of 145 rows through a hall has its light settled within 10 ms of the last block (one container, 2026-12-26).

**An older world.** Chunks that exist keep plain shale in these rows. The Lattice is about 80 blocks past the ground a crew ever had loaded (measured, [ADR 0285](../adr/0285-layer-5-is-a-band-under-the-basin-and-chunks-made-before-it-keep-their-rock.md)).

**Where the later work attaches.** The three zones are the `deepcharter:lattice` biome tag, which is where the Listeners (#928) hear and stand, and what the Great Listener (#929) will go by. Crystal, clusters and threads are the block tag `deepcharter:ringing_crystal`: what rings under a drill.

**Tuning knobs.** The layer 5 subtree of `campaign.json` and the `lattice_*` noises; `geodes.json`, `crystal_spires.json`, `crystal_threads.json`; `fill_<zone>.json`; `line_lattice.json`; each zone biome's fog, light and tint of block light; `LayerTuning`'s crystal, cluster and thread light; `RockTint`'s layer 5 colours; `RatingTuning`'s layer 5 row.

## The Magma Belt (#2717, A)

Layer 6, Y -1536 to -1281. Its lava is the light, the way and the danger. [ADR 0309](../adr/0309-layer-6-is-a-band-with-rivers-of-still-lava-and-one-checkpoint-for-each-world.md) has the rivers and the hall, [ADR 0311](../adr/0311-lavas-burn-follows-the-layer-and-a-thin-hull-is-spared.md) the burn, [ADR 0310](../adr/0310-from-layer-6-down-the-cheapest-ore-takes-the-chance-of-the-one-that-left.md) the ore.

**The shape (A), zone by zone:**

- **The Cinder Crust:** burnt rock with narrow tubes through it. Blisters of lava, 2 to 4 blocks across, lie sealed in the rock. The first rows under the breach hold none, so its shaft is dry.
- **The Arteries:** three wide halls, one over another, each with a river of still lava along its middle, one block deep. Closed pillars with lava in them, the arteries, join a river to the rock over its hall. The Company's siphon pipes stand in the rivers and go up through the roof.
- **Checkpoint:** dense rock with few openings, and one hall in each world: a clear floor of 48 by 32 with 22 rows over it, a gate with a booth to each side and a sign, and an empty bay behind the gate. The floor west of the gate is #932's, the bay #713's.

**The pulse.** A bright front runs along each river, and up each artery, twelve times a minute. It is animated textures picked by a block's place, so it costs no tick and moves no light. The Arteries' drone has the same beat in it, as a double stroke every 5 s. The two are not in step: a front is at another place of the river each moment. Up an artery the front fades over two to three blocks, and one picture of the lava covers three blocks each way, so neither blinks nor shows its blocks.

**The looks (A, the user has not chosen).** Each zone's scoria has textures of its own, picked by a block's place as layer 5's are (`ZoneLook`): ash in thin beds in the Cinder Crust, the rock the ores were approved on in the Arteries, dense plain stone at Checkpoint. An ore or a find wears the rock it sits in. Another look is another set of pictures and a tint, with no change to a block or to the world.

**Ore and hazards ([ADR 0310](../adr/0310-from-layer-6-down-the-cheapest-ore-takes-the-chance-of-the-one-that-left.md)).** Rutherfordium ($50,000, mass 8) starts in the Arteries and Dubnium ($80,000, mass 9) in Checkpoint. The cheapest ore of each zone is as common as the cheapest of the zone above.

| Zone | Sale ores | Company Rock | Lava in the rock | Gas |
|---|---|---|---|---|
| the Cinder Crust | Fermium to Ruby | 7% | 0.5%, and blisters | 1.5% |
| the Arteries | Fermium to Rutherfordium (0.012%) | 10% | 0.5% | 2% |
| Checkpoint | Nobelium to Dubnium (0.023%) | 12% | 0.5% | 2% |

**The burn.** Lava takes 140 hull a second here, 14 times what it takes higher up. A tier 5 Hauler has 24 s in it with no radiator, 61 with radiator 4 and 122 with radiator 5. A thin hull is spared: none goes from full to nothing in under 5 s. A heat shield's brick buys the seconds it always bought. **Knobs:** `LayerTuning.lavaTimes`, `lavaLeastSeconds`.

**The rock (A).** Scoria is hard: a drill under tier 4 cuts it seven times as slowly. Hornfels asks for tier 5; the Crawler (#713), found down here, takes no more than tier 4. It is hot too: each slab a pod bores costs hull, by its radiator's tier. With the hull down to the slabs that warn, the bar says to fly out where it would say the drill is weak, from the first slab on (#2804).

| Radiator | none | 1 | 2 | 3 | 4 | 5 |
|---|---|---|---|---|---|---|
| Hull a slab | 110 | 106 | 102 | 96 | 80 | 20 |

It costs no more than a tenth of a whole hull before a radiator, and it can take the last of one: from four slabs left the bar says how much hull there is. Flying, standing and parking cost nothing. So a crew does not walk out of layer 5 the day it arrives: layer 6 is ready for one player after about <!--fig answer pace layer 6: ready after {} min-->420<!--/fig--> minutes, <!--fig answer pace layer 6: {} since-->65<!--/fig--> after layer 5, once their Hauler has hull 5 and radiator 5 ($165,000). An earlier pod can go down, look round by the open halls and tubes, and pay for each slab. **Knobs:** `HotRockTuning`, `HardRockTuning`.

**How a crew knows.** Over the last crust, in the Switchboard, each player reads two lines once. The first says that the rock below is hot to bore and lava burns so much faster, and which part their own pod lacks for it (radiator tier 5, drill tier 4), or that it lacks none, or which pod takes the radiator. The second says what heat the ground asks of a suit and what theirs has. Every hot slab sears: a sizzle at the pod, under every alarm, and the heat gauge jumps and falls back (`heatHotSlab` in the cockpit's theme). The first one also says in chat why the hull drops, and from then on the bar names the cost every ten seconds while a pilot bores, or once a dive for a pod whose chassis takes no better radiator. A hull that will not outlast the slab is warned while the drill is still in it. The radiator's page at the upgrade terminal says what a slab costs this pod now and at the next tier. Lava lies in the open and lights the hall round it, or in the rock, where the thermal line of a tier 2 scanner marks it.

**Ratings.** Heat 3, pressure 4, flooding 2, quake 3. Heat is the axis that steps up. Slag brick and the Company's kit go up to heat 3 with it, so an outpost can stand here. A suit with heat tier 2 lasts 60 s on foot in a dry pocket; a stock suit lasts less, and the line over the breach says which part to buy. The two lines over the breach, on the pod and on the suit, stand whole in the ten rows of the closed chat at 320 x 240, beside the cockpit's plate (`HeatBelowRowsClientTest`, #2804).

**Light, fog and sound.** An artery gives light 10 (`LayerTuning.arteryLight`), and lava 15. The layer has two drones, `ambient.layer_6_loop` and the Arteries' `ambient.layer_6_pulse_loop`: a low roar and two tones half a step apart.

## Scab crust (#931, A)

**Problem.** Layer 6 burns a hull, and nothing in it touches the way back. The Scabs close the door behind a crew: the shaft it came down by. Built so far: the crust, the way through it, and what brings a pair that lays it. Their body is `tools/scab.py`'s: a long arched thing on hooked ribs that walks in loops, holds on to floor, wall or roof with its feet, and lies flat in the hole it closes, where a wave runs down it as it presses. [ADR 0317](../adr/0317-scab-crust-closes-only-rows-a-crewed-drill-just-bored-and-crumbles-by-itself.md) has the rules of the place, [ADR 0318](../adr/0318-a-pod-pushes-through-scab-crust-where-its-drill-cannot-reach.md) the push.

| | Fresh | Cold |
|---|---|---|
| For | 20 s, longer while a pair works on it | 3 minutes, then it crumbles |
| Looks | glows, light 7 | pale plates |
| On foot | burns who stands on it, as magma does; a careful step does not | nothing |
| A pod that climbs or backs into it | 1.5 s a row, and 3% of the full hull times the radiator's ratio, a Crawler two thirds of that | 2 s a row |
| The same with all the load it can climb with | 3 s | 4 s |

Ahead and below, the drill cuts it as rock. A bare hand takes 2.3 s a block, with no tool, and any blast clears it. It drops nothing.

**In a shaft** it lies overhead, behind the pod. **In a level tunnel** it stands as a wall behind it: the pod backs through, or turns round in its bore and drills.

**Never trapped.** Measured (`PodCrustPushTest`) on the weakest pod there can be, a stock Mole with 15% in its tank, a tenth of its hull and 95% of the load it can climb with: out through five cold rows in 28 s with 4% of the tank left and no hull lost, and through five fresh ones in 23 s with 6% of the tank and the last 5% of its hull. It has 0.4 L left then. That is a staged lid: the Scabs close no row over a pod whose tank would not also last the climb out of the layer.

**Where it never lies:** in a cave; on or in place of any block; within 2 blocks of slag brick; at a pad or in an outpost; on a pod, a person, a creature, a dropped item or a tow line; within 4 blocks of the nearest pod of the bore, or between two pods with either under 12 off. Never a sixth row over one pod (ADR 0317 has the one exception, after a restart), and none over any pod from there down to the floor of the layer, crewed (somebody of its charter on foot within 16 blocks counts) or parked, in the shaft or in a tunnel off it, whose tank would not last the drive to the shaft, what is shut and the climb out of the layer. A wreck, or a parked pod that would not get home without crust either, wards nothing. None while a rescue tug is about. A pair that may close nothing more goes home.

**What brings them.** The heat of a crewed pod's drill in the Magma Belt. It gathers while the drill works and goes half as fast while it does not, and a radiator slows it, by three quarters of what it takes off lava. A Crawler, which heat does two thirds of the harm, counts as one with a better radiator. In full, a crew with a radiator of tier 5 would draw next to none. At 7 s' worth a pair looks for a way: from open lava or the wall of an artery, up to 96 steps over any rock they can hold on to, floor, wall or roof, to where the fresh bore is open to a cave or goes on from an old shaft. They come only for a row that they can close or a leak, and never out within 4 blocks of a pod or of a person on foot. A pair that can lay nothing for 45 s goes home. Two for a pod, three under the alarm, six in a level with those on their way home, none with `spawn_mobs` off or on Peaceful.

**The ways to be rid of them.** Let go of the drill for 5 s at the sight of them, and they go home with nothing laid: the first crust never lies sooner than 9 s after they show, so a crew has 4 s to see them and stop. They come no nearer than 2 blocks to slag brick. Where a bore is to go the lining key lays four bricks round its mouth first, one a side, in 2 s, and only then a ring, where there are walls to line. A liner lays none of them: a brick never crumbles, and laid without being asked for it shuts the shaft of a pod that dives beside this one, or the tunnel this one came by. The key leaves off a brick that would lie over a crew below ([ADR 0321](../adr/0321-nothing-that-works-by-itself-closes-the-way-up-of-a-crew-below.md)), lays the others and says so: "Bricks left off: 1. Crew 12 m below: move off to line". While a side is left off over a crew, the key lays no ring there. It leaves off a brick that the pod could not pass over as well, in a tunnel no higher than the pod, and says "Bricks left off: 2. They would shut your tunnel" ([ADR 0330](../adr/0330-no-lining-shuts-the-way-its-own-pod-came-by.md)): there a rested drill or a flare keeps them out. A lined mouth holds for as long as the bricks stand, for whoever bores on from the foot of the shaft too. While a flare burns within 8 blocks of the pod or of the mouth none sets out for that bore, and those that are out turn back. A coolant system saves the hull from a fresh row as the pod breaks through it, for a quarter of a canister whatever the row's width: only when the row would take hull that no heat shield soaks, and only while half the rack stays for lava. The push takes as long as through any fresh row. None sets out while a brick by the pod cracks ([one trouble at a time](#lining-cracks-715-a)). One that drills 5 s in every 15 draws none. Once a pair has gone, the next 20 s of drilling are free.

| Staged, a Hauler with drill 5 that never lets go (`ScabsTest`) | Measured |
|---|---|
| the pair shows | after 18 s |
| the first row is shut | after 33 s |
| the fifth | after 49 s |

The rock is hot after 7 s there, but a pair comes only for a row it can close, so not while the pod is still by the mouth, and it looks once in 5 s.

**What a crew is told.** When a pair comes out the crew hears it scrape up the rock, at the pod, since it may be 90 blocks off, and reads "Scabs climb to shut your bore. Rest the drill 5 s to stop them." It comes once more after 5 s if the drill still runs. When they turn back, a line says so. While crust shuts the bore the gauges say how far up it is, how many rows and how many of them are hot; in a tunnel whether it is ahead, behind, left or right, and there only while the way up is shut too. The pilot also reads how far the push is, or what stops it (no fuel, too much ore), and for their first three lids what to press. The other seats have no gauges, so they and who is on foot in the bore get one line on the action bar when it shuts. An empty tank and a load too heavy to climb with stay above it on a full plate. The first lid is explained once in chat in two lines, what to do now and what keeps them out next time, to every crew under it and to who is on foot in the bore within 16 blocks, and opens a page of the handbook. A row of hot crust that takes hull says how much, what is left and when new rows cool; one that coolant took says what it cost and what is left.

**Killing one** (8 health, any weapon or blast) lays nothing more, and rings the alarm of its zone, the Drifters' ([by the same rules](#drifters-and-the-alarm-973-a)): 3 minutes from the last kill. While it rings the rock heats twice as fast, the free 20 s too, and three come instead of two, so a crew that kills a pair and drills on has 13.5 s of drilling to the next, not 27, and rows that shut half again as fast. The readout says "ALARM 143 S: MORE SCABS, SOONER", and who is on foot is told once. Letting go costs 5 s and rings nothing; killing them is for a crew that has to be on foot at the mouth.

**Running lava they stop first.** Where a bore has opened still lava and it runs into the five rows by the mouth, they lay crust in the wall where it comes in, not in the bore, so a pod on its way home does not break it open over itself. The shaft drains, and then they close it. That crust goes like any other, and however it goes the lava is back in its place and runs again.

**How often is right,** measured on Haulers (a Crawler, with two thirds of the heat, draws its pairs later): about 0.6 pairs a dive for a crew with the best radiator, and with radiator 4 pairs early enough that some of the crews that ignore them are shut in: a crew has to meet the lesson before it owns the best radiator. Not every dive draws one, so nobody learns that there is always a pair. The bores that say so have no lining, so the time that a cracking brick holds the Scabs off is not in the figure. A crew with no radiator has turned back before a row can close. The one number behind it is how much drilling the first pair takes; a radiator counts for three quarters only.

**On real ground** (`ScabDrawTest`, measured on layer 6's final rock: a blind bot bores straight down from a cave of the Arteries without a stop, with gas and Company rock taken out of its way). The rows and the length of a dive are the balance model's with hull 5 and the layer's hot rock. "Ignores" drills on and climbs home through the lid with 95% of the load it can climb with; what a lid costs is that climb against the same climb with the crust taken away. "Answers" lets go of the drill 1 s after they show and waits until they have gone.

| Dive | Pair came | Ignores: dives with a lid | A lid costs | Answers: lids, and what it costs over all dives |
|---|---|---|---|---|
| no radiator: 10 rows, 155 s | 26 of 64 | 0 | | not flown |
| radiator 4: 15 rows, 197 s | 36 of 64 | 9 | 6.8 s (2.8 to 8.0), $159 of hull, 0.26 L: 3.5% of the dive | 0, 2.7 s: 1.4% |
| radiator 5: 41 rows, 429 s | 33 of 51 | 25 | 14.4 s (7.8 to 17.0), $69 of hull, 0.56 L: 3.4% of the dive | 0, 3.2 s: 0.8% |

That last share is over all dives: on a radiator 4 dive that does draw a pair, answering costs 4.8 s of 197, 2.4%. No dive drew a second pair. A pair costs a crew that answers 4.9 s of its drilling. Ignoring one costs 10.9 s with radiator 5, counted over the pairs that shut nothing too, and 1.7 s with radiator 4, where three pairs in four come too late in the dive to close a row. So with radiator 4 answering is the dearer choice on average, and what it buys is a sure way home. The money is under 0.3% of a dive's net in every case.

Four in one pod lose what one pilot does. Four pods in one level share the room for three pairs, so no pod is worse off for the others (worked out from the cap, not flown).

**Knobs.** `ScabTuning`: `Crust`, `Push`, `Place`, `Draw`. **Tests:** `ScabsTest`, `ScabWaysTest`, `ScabAnswersTest`, `ScabDrawTest`, `ScabCrustTest`, `PodCrustPushTest`, `tools/tests/test_scab.py`.

## Suit timer and habitable outposts (#993, A)

**Problem.** SPEC section 9 gives a person on foot a suit timer and section 11 says an outpost below its depth's rating is uninhabitable: "heat leaks in, water seeps in, the suit timer keeps running inside". Until now nothing on foot read the depth and no outpost said whether its shell held. The model is ADR 0083 (`docs/adr/0083-*.md`).

**Ladder.**
1. **By hand.** Time every trip, retreat before the amber line, patch a hall's open pit and hatch with slag brick, and read the placement readout and the risk line to see what is short.
2. **Suit tracks and an air canister** raise what the suit holds and top the reserve up in the field: the tracks are [#1064](https://github.com/pkeppeler/deepcharter/issues/1064) (see [Suit tracks](#suit-tracks-1064-a)), the canister [#1194](https://github.com/pkeppeler/deepcharter/issues/1194). The stock suit is rated (0,0,0), as a block is, so a track is a step in every row.
3. **Mastery.** Rated halls at every depth, and the top suit tiers: the timer stops being a trip's limit. The deeper-floor kit ([#1063](https://github.com/pkeppeler/deepcharter/issues/1063)) is the answer to a hall that does not hold.

**The suit.** A reserve of 180 suit-seconds, kept for each player across logins, levels and crossings (a versioned attachment, `deepcharter:suit`). It pays only on foot (alive, not creative or spectator, not seated in a pod), and only where the depth's row asks something (`DepthRatings.requiredAt`). A depth with no row, the campaign's unbuilt depth, reads as (5,5,5). The surface, layers 1 and 2 and any level outside the chain ask nothing, so the suit is inert there: **the default build is no harder than before**, in the unpacked and the early game alike. A second on foot costs `0.5 + 0.5 * (heat the depth asks over the suit's) + 0.5 * (pressure over) + [submerged] 1.0 * (flooding over)`, summed so that every suit-track step shows. Quake is ignored. Submerged, or seeping inside a hall that is short on flooding, is wet.

**Rest.** A powered pod seat or a habitable hall gives back 15 a second (full in 12 s). A pod with no power holds the reserve. Under water with reserve left the air holds at full; at zero vanilla drowning resumes.

**Warnings and harm.** An amber line at 30 s left with a rasp every 5 s, a red, blinking line at 10 s with two louder rasps every second, "SUIT BREACHED" at zero with two long, low ones, again every 4 s while it stays breached. A breach hurts 2 hit points every 40 ticks, about 20 s from zero to death at full health, with a new damage type (`deepcharter:suit_exposure`, which armour does not cut and difficulty does not scale, so it runs on Peaceful too) where the depth still asks something. The first drain says once, for each player and across deaths, what is short: "SUIT RATING EXCEEDED: HEAT, PRESSURE", or "SUIT DRAINING AT THIS DEPTH" where no axis is short (a row that asks only flooding, while dry, costs the base alone). A respawn refills the suit.

**The gauge.** Top left, under the altimeter's row, where it is clear of vanilla's action bar, title, hotbar and potion effects on every GUI size: "SUIT 1:42" (the time left at the current rate), a segmented bar and the axes that drain it, in phosphor, then amber, then red and blinking. It is hidden where the suit is inert, while seated in a pod, for a creative player or a spectator, and in a sound hall once the suit is full, so a layer-1 hall shows nothing. A suit log this build cannot read shows "SUIT LOG UNREADABLE" in red, and the suit neither drains nor hurts.

**Outposts.** `OutpostHabitability.of(level, outpost)` reads the hall's shell, its 442 cells less the 405 inside, against the row at the hall's middle: habitable when a row exists and every block of the shell meets it on the suit's axes, heat, pressure and flooding. Quake is not judged: a shortfall there does not leak air, it is a structural risk. A gap (air or a fluid) is not judged; it is the creature rule's exposure ([#926](https://github.com/pkeppeler/deepcharter/issues/926)), which later replaces the box with its flood fill. Inside a hall that holds, the suit refills. Inside one that does not it runs at `leakShare` (0.5), half the outside rate however many blocks fall short, so an unrated hall doubles a person's time, and dripping water shows the seep. No fluid is placed and nothing is destroyed. The kit's hall leaves its crust pit and rock hatch open, so against a row of heat 2 it holds only once they are patched with slag brick.

**The risk line.** One line under the header of the outpost's fuel pump and sell terminal: "SHELL HOLDS: SUIT REFILLS HERE" in phosphor, "SHELL LEAKS: heat, pressure (14 blocks): SUIT RUNS AT 50%" in amber (the share is `leakShare`, so it follows the tuning, and the axes are never quake), or "NOTHING IS RATED AT THIS DEPTH". Hidden where the depth asks nothing, so today it shows only in layer 3 and the unbuilt depth. A guest sees the line the owner does.

**Pacing in player units (`SuitPacingTest` prints `[suit-pacing]` lines; whole seconds until the reserve is spent).**

| Case | Result | Measured or modelled |
|---|---|---|
| Unbuilt depth, on foot, dry (5.5 a second) | 33 s | measured |
| Unbuilt depth, submerged (10.5 a second) | 18 s | measured |
| Unbuilt depth, inside an unrated hall (2.75 a second) | 66 s | measured |
| Refill from empty in a powered pod seat | 12 s | measured |
| Zero to death, full health (10 hits, 40 ticks apart) | about 20 s: up to 3 s to the first hit, then 18 s | measured |
| A row (1,1,1), dry | 120 s | modelled |
| A row (2,2,2), dry | 72 s | modelled |
| A row (2,3,3), submerged | 30 s | modelled |
| A row (5,3,0), dry | 40 s | modelled |

The test fails if a built row that asks something (from layer 3 on) leaves a stock suit under 60 s dry, and it shows the check refusing a row that does (the unbuilt depth's). [Layer 3's row](#environment-ratings-989-a) gives a stock suit 90 s dry.

**Decisions (A).**
- The environment is the depth's row, and the suit is rated like a block: one table for what a block and a person must hold.
- Costs are summed, not maxed; a hall leaks at half, whatever the number of bad blocks; the capacity is 180 s.
- A hall is judged for the suit on heat, pressure and flooding only. A hall short on quake alone shelters the suit and its risk line says it holds: quake is a structural risk, not a leak, and is left to a later change.
- The suit is inert in layers 1 and 2 and on the surface, and its breach is harmless where the depth asks nothing. The places this is harder than before are layer 3 and the unbuilt depth below it, which no early run reaches: the unpacked and the early-game columns are unchanged.
- "Water seeps in" is particles and the drain, with no real water: placing fluid would delete a player's blocks.
- Flooding is answered by the air track (#1064, "oxygen and toxins"), so the SPEC's four suit tracks stay four.
- The air holds only where the suit is active, so a swim at the surface is as it was.

**Knobs.** `SuitTuning.DEFAULT` (capacity, base and per-level costs, the stock suit's ratings, the uncharted row, `leakShare`, refill, warning times, breach damage and cadence), `RatingTuning.DEFAULT` (the rows), `theme/suit.json` (the gauge).

**Open questions.** Whether a hall's leak should grow with its worst axis rather than stay a flat share. (Layer 3 now asks heat 1, pressure 2, flooding 1 and quake 2, `RatingTuning`: a stock suit lasts 90 s there dry, modelled, over this test's minute.)

## Suit tracks (#1064, A)

**Problem.** The suit (#993) is rated (0,0,0) and holds 180 suit-seconds, so below layer 2 a person on foot has a fixed trip and nothing to spend money on. SPEC section 9: "Suit: upgraded separately: oxygen and toxins, heat, pressure, lamp battery". The model is [ADR 0091](../adr/0091-the-suit-tracks-are-a-personal-attachment-bought-a-tier-at-a-time-and-the-air-track-carries-flooding-and-capacity.md).

**Ladder.**
1. **By hand.** The stock suit: time the trip, retreat before the amber line, patch a hall.
2. **The tracks.** Three tracks bought a tier at a time at the repair station, tiers 1 to 3, next tier only. Heat and pressure each add a level of rating. Air adds a level of flooding rating and raises the capacity to 240, 300 and 360 s, so the SPEC's "oxygen and toxins" and flooding are one track and the four SPEC tracks need no fifth ("toxins" is a name until a toxin axis exists). The lamp battery stays its own, later track.
3. **Mastery.** All three at tier 3 against a rated hall at every depth: the timer stops being a trip's limit. The air canister ([#1194](https://github.com/pkeppeler/deepcharter/issues/1194)) tops the reserve up in the field.

**Trade-offs.** Money, and the order of purchases: a pilot chooses whether the next $1,100 buys 4 s of heat or 11 s of air. A bigger suit takes longer to fill, because the refill is a flat 15 a second (A): 24 s from empty at air tier 3.

**Where it pays.** Layers 1 and 2 and the surface ask nothing of a suit, so a track buys nothing there. The Company Store says so in its intro, and the fitting message says it again: the tracks pay off from layer 3 down.

**Prices (A).** Banded against the layer 2 runs that fund them (`EconomyAffordabilityTest`): tier 1 within two runs of a Mole with tier 2 parts from the outpost (net $455 a run), tier 2 within four, tier 3 within two runs of a Prospector with tier 3 parts (net $1,728 a run; three for air).

| Track | Tier 1 | Tier 2 | Tier 3 | Runs to afford |
|---|---|---|---|---|
| Heat | $450 | $1,100 | $2,500 | 1 Mole, 3 Mole, 2 Prospector |
| Pressure | $450 | $1,100 | $2,500 | 1 Mole, 3 Mole, 2 Prospector |
| Air | $550 | $1,400 | $3,000 | 2 Mole, 4 Mole, 2 Prospector |

**Pacing in player units (`SuitPacingTest`; whole seconds until the reserve is spent, at the unbuilt depth's (5,5,5)).**

| Suit | Dry | Submerged | Measured or modelled |
|---|---|---|---|
| Stock (180 s) | 33 s | 18 s | measured |
| Heat tier 1, 2, 3 | 36, 40, 45 s | | heat 3 dry measured |
| Air tier 1 (240 s) | 44 s | 26 s | modelled |
| Air tier 2 (300 s) | 55 s | 36 s | modelled |
| Air tier 3 (360 s) | 66 s | 48 s | measured |
| Heat 3 and pressure 3 | 72 s | | modelled |
| All tier 3 | 144 s | 80 s | modelled |
| All tier 3, inside an unrated hall | 288 s | | modelled |
| Refill from empty in a powered pod seat, stock | 12 s | | measured |
| Refill from empty, air tier 3 | 24 s | | measured |
| A row (2,2,2) with heat 2 and pressure 2, stock capacity: the base alone | 360 s | | modelled |
| An air canister (60 s) on a spent suit, stock | 11 s | | measured |
| An air canister on a spent suit, all tier 3 | 24 s | | modelled |

**Decisions (A).**
- The suit's tier 1 is bought, not crafted: SPEC section 7's crafted tier 1 is the pods' and the scanner's (ADR 0048), and section 9 keeps the suit separate.
- Tiers are personal, kept on death, and bought one at a time; the next tier only.
- Prices are on the layer 2 run curve above. Payoff only below layer 2: layers 1 and 2 stay rated NONE.
- "Toxins" is a name only until a toxin axis exists.
- The refill rate stays flat.
- The air canister is split out to #1194 and built there (below).

**The air canister (#1194, A).** A consumable, $150, stacking to 16, sold at the repair station only (no recipe), a layer 3 item at about a third of a Mole layer 2 run ($455). It is an emergency extension, not a refill: retreating stays the default answer to an amber gauge. Used on foot with a right click, not thrown, it adds `canisterSeconds` (60) to the suit's reserve wherever the person is: below the amber line in a tunnel, breached (the suit leaves BREACHED at once, so no further breach hit lands), or from an unpowered pod seat. It never fills past the suit's own capacity, so a part-used canister wastes the rest. It is refused and kept on a full suit ("SUIT ALREADY FULL"), when the suit's log cannot be read, and where the suit already refills for nothing: a powered pod seat or a sound hall ("SUIT ALREADY REFILLING"). A canister is worth the same minute to every suit, so it buys more of a better one: from empty it lasts 11 s at the unbuilt depth on a stock suit and 24 s on an all-tier-3 one. The normal item cooldown applies. `SuitReserve.topUp` is the one place the reserve is added to from outside the suit's tick.

**Knobs.** `SuitTrack` (prices, tiers), `SuitTuning.DEFAULT.capacities`, `SuitTuning` costs per level, `SuitTuning.DEFAULT.canisterSeconds`, `Consumable.AIR_CANISTER` (price), `theme/suit.json` (the gauge).

**Open questions.** Whether the refill should grow with capacity once the canister exists; whether a toxin axis should join the air track or stand alone.


## The pod under water (#2163, A)

**Problem.** Layer 4, the Drowned Deep ([#2162](https://github.com/pkeppeler/deepcharter/issues/2162)), is flooded caverns, and SPEC section 3 says the pod needs seals there. Nothing in the pod's code handled water. Measured on main before this change, and after it, by `PodUnderWaterTest`: a stock Mole with a tier 2 lights part and its seated pilot, in a carved water room in layer 1 beside a dry twin, dropped 6 blocks onto a stone bed, then driven 20 ticks, flown 20 ticks and drilled 200 ticks (`[pod-water]` lines). All measured.

| What | Dry | In water, before | In water, after |
|---|---|---|---|
| Fastest sink | 0.89 blocks a tick | 0.89: no buoyancy and no drag, it fell as in air | 0.89, unchanged |
| Hull after the 6-block drop | 85.6 of 100 | 100: vanilla clears a fall in water, so it never lands hard | 100 |
| Drive, 20 ticks | 4.0 blocks | 4.0 | 2.4 |
| Rotor, 20 ticks | rose 6.4 | 6.4 | 6.4, unchanged |
| Drill, 200 ticks | 3.8 blocks down | 3.9 | 3.9, unchanged |
| Fuel spent | 7.50% | 7.50% | 7.50% |
| A light block, at rest | yes | none: the light needed an air cell in the pod's column | yes, waterlogged |
| The seated pilot's air | full | gone in 15 s, then drowning (health 18.8 at 16.5 s; dead at 35 s in a longer run) | full (299 of 300 at worst, over 300 ticks under water) |

**The ladder.**
1. **By hand.** Keep out of the water, or keep the dive short: a leaking cab gives the crew 30 s of air before drowning starts, and the HUD names the leak the moment a rider's head goes under. Leaving the water stops the cost; a repair at the colony stops a hull leak.
2. **The hull track.** Each hull tier seals the cab to a pressure rating, the same axis the outposts and the suit read (`RatingTuning`). The stock hull, and every hull a Mole can fit, holds pressure 2: all of layer 3. Tier 3, a Prospector's best, holds 3; tier 5 holds 4 and tier 6, the top, every depth.
3. **Mastery.** A later chassis (the Badger, the Crawler that leans to armour against pressure) takes the tiers that seal the deep caverns. [Limpets](#limpets-and-the-operators-arm-921-a) attack this seal: each cracks one level off it.

**The rules.**
- **A sealed cab.** While the seals hold, every rider whose head is under water keeps a full breath (the pilot and a crew seat alike; the rule keys on the pod, not the chassis). Seals are passive: a stranded pod or one with no power seals as well.
- **The leak.** The cab leaks where the depth's pressure is above what the hull's tier seals (a depth with no row, the unbuilt depth, asks the highest level, as the suit reads it), or where the hull is under a quarter of its most. A submerged rider then loses air at half open water's rate, so 30 s of air; once it is spent the cab gives nothing back and the rider drowns at vanilla's pace. A leak that starts on a submerged rider is heard once by the crew (see Cues below). The first time a rider's cab leaks for each cause, one chat line says why and what fixes it (one mark per cause).
- **The HUD.** While the pod is in water, the readout says WATER DRAG  DRIVE 60%. While a rider's head is under water and the cab leaks, an alert in the hard-landing amber: CAB LEAKING: HULL TIER 3 SEALS HERE (the lowest tier this chassis fits that seals the depth), CAB LEAKING: TOO DEEP FOR THIS POD (when no tier it fits does), or CAB LEAKING: HULL UNDER 25%. Under it, while the pilot's head is under water, AIR 24 S: LEAVE THE WATER (the seconds to drowning at the leak's rate), amber, then red from 10 s, then DROWNING: LEAVE THE WATER, blinking at the suit gauge's blink. The cockpit hides vanilla's air bubbles, so the readout carries the clock. Every line fits the smallest GUI and the cockpit's plate (`PodSealsClientTest`, `CockpitHudClientTest`).
- **Movement.** In water (`isInWater`, any of the pod's box in water) a pod keeps 60% of its drive, through `PodStats` as the sprint boost does. The fall, the rotor and the drill are unchanged: a fall into water already did no damage on main (vanilla clears the fall). There is no buoyancy. No current moves a pod that is flown ([ADR 0331](../adr/0331-no-current-moves-a-pod-that-is-flown.md)): falling water used to take a fifth off what a laden rotor lifts, and no gauge said so.
- **The lights.** A pod's light takes a still water source cell as well as air. It is placed waterlogged with no neighbour's shape updated, and the water is put back as a still source the same way, so a source beside an air pocket never starts to flow (`PodUnderWaterTest` cuts such pockets beside a moving lit pod).
- **Fuel.** No change.
- **On foot.** A player who leaves the pod under water is on the suit's rules ([Suit timer](#suit-timer-and-habitable-outposts-993-a)), unchanged.

**Trade-offs.** The seal rides the hull track the player already buys for hit points, so it adds no part slot and no new purchase: the cost is the hull's price, and the chassis cap. A Mole cannot seal past layer 3 at any price, which is the chassis ladder at work. A leaking cab still drives, drills and climbs: the cost is the crew's air, a clock the player can read.

**Decisions (A).**
- The hull track buys the seal, not a new part or the radiator: the issue prefers an existing track, the hull is what water presses on, and the radiator keeps its heat job (and the limpets' hot-hull counter).
- The seal reads the pressure axis of the depth's rating row, so layer 4's own row (#2162's) decides where a stock cab leaks there; layer 4 asks pressure 3, one above layer 3, which only a Prospector's tier 3 hull and better hold.
- The leak costs only a rider under water, so its lines show only then; the drag line shows whenever the pod is in water.
- A leak is half open water's rate, not a full flood: 30 s gives a pilot time to climb out, which keeps the danger readable rather than instant. Drowning itself is vanilla's.
- The depth line names a fix only when this chassis can fit it; otherwise it says the pod is too deep, so it never sends a Mole shopping for a hull it cannot take.
- Water slows only the drive, to 60%. A sink rule would need `PodMovement`, which takes no more changes (m2-rules); a fall into water is already harmless. Nothing shipped is harder: no built layer has water a pod meets on the way down.
- The lights work under water.

**Knobs.** `PodWaterTuning.DEFAULT` (the seal per hull tier, the leak's hull share and air share, the drive share in water, the urgent air seconds, the cues' quiet seconds); `RatingTuning.DEFAULT` (the depth rows); `theme/suit.json` `blinkTicks` (the DROWNING blink).

**Open questions.**
- The readout's OVERLOADED: FALLS LAND HARD line and the SINK gauge's free-fall sums (`HardLanding.freeFallSpeed`) count a fall as in air: in water a fall never lands hard, so they overstate the danger there.
- Whether a pod should sink slowly in water (a `PodEvents` hook would be needed), and whether it should be buoyant when its bay is empty.

**Cues (#2171).** The leak has a sound of its own, `pod.cab_leak`: water gushing into a small space, so it is never taken for the sounder's seep hiss. As the air line turns red, `pod.air_low` taps three times on a hollow air bottle. Both go to the pod's riders only, at their ears: the water is coming into the cab, and a player outside has nothing to act on. They sit on the UI slider with the pod's other warnings (the hull and fuel alarms), so turning creatures or the engine loops down does not lose them. Each plays again only once its cause has been gone for `cueQuietSeconds` (10 s), so a pod bobbing at the surface cues once.

## The breach and the cave-in sound like rock, not blasts (#1293, A)

**Problem.** A crossing and a cave-in both played vanilla's explosion, which reads as a cartoon blast, and neither is one. Nothing explodes: a crust gives way under the drill, and a roof falls.

**The breach (`breach.rumble`, `breach/rumble`, about 5.6 s).** Built by `breach_rumble` in `tools/sounds/recipes.py`, in three parts:

1. **Strain** (to 1 s): a low groan (a saw sliding 44 to 74 Hz under a rising band) climbs in volume, with six dry ticks and a few creaks.
2. **The give** (at 1.05 s): a sub-bass fracture (a sine falling 62 to 26 Hz with a 12 ms soft start) and a muffled thud, so it is felt more than heard. A short dry crackle of small stones (500 to 1,400 Hz) rides it, and nothing is bright.
3. **The fall-through** (to the end): a dark cave tail (noise under a lowpass sliding 220 to 70 Hz), a trickle of debris that thins out, one faint metallic ping (a bar's inharmonic partials at 640 Hz) at 2.9 s, and a low dissonant tone (55, 58.3 and 77.8 Hz) that swells to a little past 2.5 s and dies. The last second fades to silence, so the layer's drone and the Lamp Hymn (`HymnMoments`, played at the same crossing) have the room.

It plays to the pilot only, as the rumble did, from `BreachEffects.begin`: a crossing moves the pilot, so a sound at the old place would be left behind. Volume 0.7 in `sounds.json` and 0.8 at the call put its peak next to the hymn's.

**The cave-in (`cave_in.collapse`, `layer/cave_in`, about 3.7 s).** `cave_in` in the same file: a muffled thump, a rockfall of stones and heavier blocks that thins over two seconds, two lesser thuds as the big ones land, and a thin trickle of debris. Dull throughout (nothing above 3.5 kHz to speak of). It plays at the collapse, from `CaveIns.fall`, and is encoded mono (`recipes.MONO`), because the game pans and fades only a mono sound: from 15 blocks away it is quieter and comes from the side the rock fell on, so you hear where it fell. The breach stays stereo, as it plays to the pilot and has no place.

**The other blasts (#1557, A).** `checkVanillaSoundGate` found four more vanilla aliases in `sounds.json` and a vanilla music and cave mood in the overworld dimension type. The blasts now reuse the cave-in's rock fall, pitched by size: `pod.explosion` (gas in the hull) at 0.8, `drill.dynamite` at 1.0 and `drill.plastic` at 1.25, so a bigger charge sounds like more rock coming down, not a blast. `creature.approach` is the layer's creak at 0.7. The dimension type's cave mood is `ambient.layer_1_creak` and its music slot `music.layer_1`, with no creative-mode track. A skin or the private audio pack still replaces each by id.

**Knobs.** The recipes' constants and seeds (2520, 2521, 2522); each sound's `volume` in `sounds.json`; the call's volume and pitch in `BreachEffects.begin` and `CaveIns.fall`. A skin replaces the OGGs.

**Tests.** `test_soundgen.py` and its two sisters (`BreachSoundTest`: length, no bright transient at the give, the strain rising, the tail ending in near silence; the PCM hash and decode checks cover both recipes; `ChannelTest`: the cave-in OGG is mono and the breach OGG is stereo), `BoltDriverTest` (a collapse plays `cave_in.collapse` near it and no explosion), `BreachFadeHoldClientTest` (a crossing starts `breach.rumble` and not the explosion), `SoundEventsTest`.

## The Claim: caves, strata and abandoned shafts (#1277, A)

**Problem.** The playtest: "in the initial part of digging down, it seems there are no caves. When it's all solid block on the scanner, it looks like the pod isn't moving." The dig from the colony crossed about 120 rows of solid regolith rock under the surface, and layer 1 was one rock from top to floor, so neither the wall nor the scanner showed progress.

**Caves.** One density term, `density_function/claim_caves.json`, added to the campaign's final density outside its interpolation, so a narrow cave stays narrow: pockets (the cave cheese noise over a threshold), tall fissures (a vertically stretched noise near zero) and narrow passages (two ridge noises near zero, as vanilla's noodles). A mask noise sets each narrow term's width, so a fissure or a passage pinches out rather than ending square. Each threshold is a gradient over depth, so the caves open up on the way down. The surface band's underground gets sparse pockets alone, from y -60 (4 rows over the band's floor) to y 20, well under the deepest ground (the pit's floor, about y 42), so nothing opens to the sky and the colony's pad is never undercut. 26.3 samples both branches of a `range_choice` over the whole volume, so the term's corner noise costs the same at every row of every band, whether it carves there or not (#1300 measured the surface at about 1.25x main's cost a row); a density function that skips the rows outside its band is [#1367](https://github.com/pkeppeler/deepcharter/issues/1367). The per-block part is the narrow terms, and the pockets are one interpolator for both bands. Each narrow term is one `deepcharter:narrow_cave` function (#1472), float for float the vanilla expression it replaced, which leaves an interpolation cell shut without working out its blocks when the cell's corners prove it shut. Layer 1's noise fill writes the strata's rock in advance ([ADR 0108](../adr/0108-the-campaigns-noise-fill-writes-layer-1s-strata-rock-in-advance.md)), so the material rule's rewrite of every row is mostly a block over itself, which is skipped. With both, ADR 0086's gate reads the surface at 0.74x and layer 1 at 1.07x of a reference layer's cost a row (numbers in PR #1490). Layer 3's halls stay the showpiece.

**Strata.** Each zone of layer 1 has its own rock, laid by the campaign's material rule: Topsoil Claims' hardpan (olive: green enough to stand apart from the packed shale on the scanner, dark enough that Ironium's and Goldium's flecks stand out of it), Stone Benches' packed shale (as before) and Deep Claim's black shale (cold blue-grey, the step to layer 2's grey-green). Each contact is centred 6 rows under the zone's edge, moved up to 6 rows either way by a contour noise (`noise/claim_contact.json`, read once a column, in steps of one row) and raised by the column's surface depth (0 to about 5 rows, a slow wave across the claim). Both of layer 1's zone contacts are long gradients of 64 rows: the rock gives way to the next by a dither and its colour drifts with it ([Rock transitions](#rock-transitions-1551-a)). A sharp contact, the style these began as and still the default, has a thin bed of the lower rock 2 rows thick, 2 rows above the line. One material rule of our own, `deepcharter:strata` (`StrataRule`, `material_rule/claim_strata.json`), lays all of it: it works out a column's contacts once and then compares rows, because each vanilla condition a rule tests costs about the same at every block, and a contour made of noise bins doubled layer 1's cost per row. The three rocks are drawn in one grey and tinted by depth (`RockTint`); their home colours are the old ramps' middle shades. On the scanner the three are at least 20 apart in RGB at the cells' size, and each is at least 25 from open space, so a cave in the black shale still reads (`ClaimStrataScannerClientTest`). An ore and Densestone take the stratum as their host (ADR 0055's `Host`, two values added).

**Abandoned shafts.** About one chunk in ten of layer 1 holds a first-generation shaft (`ClaimShaftFeature`): a hand-dug 3 x 3 hollow 12 to 30 rows deep, stalk-plank timbering every five rows with a fifth rotted out, a ladder with rungs gone, candle niches with burnt-out stubs, a prayer card in a fifth of the niches in Topsoil Claims and over half in the Deep Claim, a lunch pail at the end of a short drift at the foot, and now and then a salvage crate. Its top is a rubble plug where the collar fell in, or an open mouth where the rock's top or a cave is over it. It cuts through whatever caves it meets. The lunch pail and the prayer card are blocks of their own, which drop themselves.

**Hooks (A).** Abandoned, not deadly: no new hazard. Seams of ore (3 to 8 blocks) on the faces of caves and shafts (`CaveOreFeature`), six tries a chunk, with Goldium likelier than in the rock, and Silverium too in the top two zones: a cave is worth a look on the scanner. The Deep Claim gets seven more tries of its own, mostly Goldium, and no seam holds Platinium ([ADR 0251](../adr/0251-each-zone-of-layer-1-pays-better-than-the-one-above-it.md)). A few salvage crates on a cave floor: two tries a chunk, each finding a floor only where a cave is under it, so a cache is an odd find, wood and scrap a long way from the yard.

**Cave stalks (#1401).** Topsoil Claims' stalks (`fungal_stalks_cave`) pick the zone's own rows, 128 to 191 of the layer, four tries a chunk. They had picked rows 10 to 150, and the biome check dropped every try under the zone, so almost none grew. Measured at #1453, about twenty times as many grow now, nearly all with 12 or more open rows over them: they stand on the floor of the open room over the rock's top, about a clump to a chunk, with a great stalk now and then, where a crew can see and fell them. The caves under the rock's top stay all but bare: a try grows only where its row is open, and only about 6% of those rows are. A roof filter (rock within a few rows over the stalk) would keep them to those caves, where they would be all but unseen and no great stalk has room; the room was chosen instead.

**In-chunk.** Every new feature writes only its own chunk ([ADR 0088](../adr/0088-layer-features-never-write-outside-their-own-chunk.md)); `TheClaimTest` checks every placement step and every shaft's bounds. Topsoil Claims' older cave stalks (`fungal_stalks_cave`) keep to their chunk too (#1348), and `ClaimCaveStalksTest` checks every block they write. The shafts seal their shell before they carve (the M2 rules). They stand in decoration step 10, which no other band uses, so no feature reseeds.

**The cost references.** `tall_baseline`, `tall_surface`, `tall_layer` and `tall_layer_floor` read layer 1's biomes for their zones. They now read frozen copies (`reference_<zone>`, test pack only) with main's features, so the per-band reference stays what it was and a layer's new content is charged to its band, not to the bar.

**Tuning knobs.** The thresholds in `claim_caves.json` (pockets, fissures, passages; each a gradient over depth); the contacts, amplitude and surface multiplier in `claim_strata.json`, the contour noise's octave; `claim_shafts.json` (rarity), `claim_shaft.json` (depths); `claim_cave_ores.json` and `deep_claim_cave_ores.json` (tries), `claim_cave_ore.json` (weights, sizes); `claim_salvage_caches.json` (tries, crates).

**Open questions.** The layer 1 dimension (outside the campaign world) keeps one rock and the old caves. The strata's grain (#1272) and a depth ruler on the scanner come next.

## Rock transitions (#1551, A)

**Problem.** Rock changed between zones in one way, a wavy line with a thin bed, so a descent read as a ruled step. The user wants the first layer's change to be almost imperceptible: digging down you feel the rock slowly change colour without being sure, and only a higher-tier scanner, which shows a wider view, makes it certain.

**Styles.** A contact of the strata rule names its style in data (`material_rule/*.json`, `StrataRule.Style`), with the rows it spans, centred on the contact and moved by the column's contour noise as before:

| Style | Rows | The lower rock |
|---|---|---|
| `sharp` | none | The old line: a thin bed of it 2 to 3 rows over the contact |
| `short_gradient` | 12 to 20 | Its chance rises evenly from 0 to 1 with depth, by the dither of a hash of the block's position |
| `long_gradient` | 48 to 128 | The same, and the rock's colour drifts with it (below) |
| `interbedded` | 12 to 64 | Bands of it in the upper rock, one in each cycle of 6 rows, one row thicker each cycle |

A gradient adds one integer hash to a block in its rows and samples no noise (a rule with no amplitude, like layer 3's beds, reads neither the noise nor the surface depth): the column's contour noise is still read once a column, and the prefill (ADR 0108) guesses a gradient's block from the same hash. No dither is a band, because the hash has none.

**Mapping.**

| Boundary | Style | Rows | Why |
|---|---|---|---|
| Layer 1: Topsoil Claims to Stone Benches (hardpan to packed shale), contact 6 rows under the zone's edge | long gradient | 64 | The user's ask: the first layer's change is a drift |
| Layer 1: Stone Benches to Deep Claim (packed shale to black shale) | long gradient | 64 | Same. A zone is 64 rows, so two gradients of 64 lie end to end and the rock is changing for 128 of layer 1's 192 rows; 100 would overlap |
| Layer 1's floor, centred 11 rows over it (black shale to layer 2's green shale) | short gradient | 16 | The edge of a layer is felt, so it is a short blur, not a drift. It ends at the last rock row, so the crust meets green |
| Layer 3's top, centred 12 rows under layer 2's crust (green shale to basalt core) | interbedded | 25 | The deep eases into the basalt in beds, a different hand from the claim's. Layer 3's caverns keep their columns, which line only basalt |
| Layer 2: Upper Levels to Shift Change, on the zone's edge (tint only) | sharp | | The Old Workings are mine levels: a level's floor is a ruled line, and its thin khaki bed is the first stain of the iron water below |
| Layer 2: Shift Change to Prospector's Run (tint only) | short gradient | 16 | The stain gives way to the deep's cold over a short blur, so a pilot coming down the Run feels the change in a few slabs |
| Layer 3: the Garden to the Spore Fields, across the rock shelf between the two halls (tint only) | interbedded | 24 | The spores' cast seeps into the basalt in beds that thicken downward, read on the shelf's face from either hall |
| Layer 3: the Spore Fields to the Quiet (tint only) | long gradient | 64 | The Quiet creeps in: the colour drains so slowly over the lower hall that only a wide scan makes it certain, as layer 1's drift |
| Any contact with no entry | sharp | | The default |

Every style is in the game, and no two layers use the same pair: layer 1 drifts, layer 2 is ruled then blurred, layer 3 is banded then drifts. Layer 3's top beds of green shale (blocks) span 25 rows and its Garden's beds of colour span 24: the block beds are centred 12 rows under layer 2's crust and take that row's odd count; the tint's lie on a zone's edge and take whole cycles of 6.

**Zone colours (layers 2 and 3).** Each of these layers has one rock, so a zone differs from the next in colour alone, and its contacts are tint-only: the same block either side, so worldgen does nothing for them (no rule, no block switch, no noise read) and they cost nothing to generate. The colour a zone's rock is multiplied by:

| Zone | Colour | Why |
|---|---|---|
| Upper Levels | grey-green (the green shale's home colour, as layer 2 always looked) | Continuity with the green that speckles into layer 1's floor |
| Shift Change | warm khaki | The old workings' water ran iron here, where Cicatrium first appears |
| Prospector's Run | cold slate-blue | The deep's light reaching up toward layer 3's blue-black |
| The Garden | cold blue-black (the basalt core's home colour, as layer 3 always looked) | The user's pick of cold basalt (#1147) |
| The Spore Fields | a spore-teal cast | The zone of the spore haze and the most gas pockets |
| The Quiet | drained grey with a cold violet edge (`767CC0`) | The silent hall: colour leaves the rock as sound leaves the air |

Neighbouring zones are at least 40 apart in tint (of 441); on the scanner the texture scales that down, most in layer 3's dark basalt, so its zones read as a shift of cast more than a step, as the layer's darkness wants. The colours are what the rock is multiplied by, not what it looks like: a lamp's light is warm, so the Quiet's tint is bluer than the drained grey with a cold violet edge that it reads as on a wall or a drilled face. The scanner has no lamp, so the Quiet shows bluer there than in the world, and its dark rock still sits close to the scanner's open-space colour: it is a colour for the world more than for the scanner (#2511). Green shale out of layer 2's rows (layer 1's floor, layer 3's top beds) keeps its home colour. Layer 3's columns, a cavern's lining and a shaft's alike, are drawn in the Garden's basalt and take each zone's cast over it (`RockTint.columnCast`), so dug and lined rock read as one, on the scanner too (#2485).

**Colour, not blocks.** The long gradient's drift is a render-time tint (`RockTint`), not intermediate rock blocks. The hardpan, the packed shale and the black shale are drawn in one neutral grey, and a client block colour multiplies it by a colour that moves in a straight line in RGB from one rock's colour to the next over a gradient, by the block's height. The switch between the two rock blocks is dithered over the same rows, and a block of either has the same colour there, so no speckle shows: only the colour moves, a channel at most 2 a row. The rocks are the same blocks as before (hardness, drill time, spoil, drops, tags), so no pacing moves. The scanner multiplies each rock cell's texture by the same function at the cell's height, so a wide scan shows the drift and a tier-1 slice, a few rows tall, barely does. An ore takes its host's colour (its model's host layer carries the tint). A rock outside its own rows (a placed one) and any other block keep their own colour. For ore, a blended block is its own host rock (a hardpan block is a hardpan host whatever the tint), and the ore tables follow the zone by height as before.

**Existing worlds.** New chunks only. A saved chunk keeps its rock: a seam where it meets a new chunk, as with #1300.

**Tuning knobs.** The contacts, styles and lengths in `claim_strata.json` and `basalt_top_strata.json`; the zone colours and the tint-only contacts of layers 2 and 3 in `RockTint`'s profiles; the home tints in `RockTint` and `HOME_TINT` in `tools/layer_concepts/make.py` (a test holds them equal); the grey ramp `claim_grey` in `tools/textures/palette.json`.

**Open questions.** The tint is a function of height, at the contacts' rows before the contour noise moves them, so a column whose contact is moved a few rows is a few rows off its colour: not visible on a drift this long, to be checked on scanner stills at tier 1 and the top tier on the user's machine. The `layer_1` dimension (outside the campaign world) draws its packed shale with the drift's colour at its heights.

## Pod controls and the chase camera (#1281, #1268, A)

**Problem.** The pod read WASD relative to the pilot's view, snapped to four directions, and turned to face where it drove. With a camera behind the pod, pressing back made it turn round and drive at the camera. That is a top-down scheme, and Minecraft players already know the vehicle one ([ADR 0095](../adr/0095-pods-steer-like-a-boat-and-the-pilots-camera-chases-them.md)).

**Rule.** Tank controls, the ground-vehicle convention: a tracked vehicle's skid steer, as tank games and the "tank controls" of third-person games drive. The first version copied the vanilla boat (`AbstractBoat`); the user's friends-server playtest (2026-11-26, [#1442](https://github.com/pkeppeler/deepcharter/issues/1442)) found its carried turn wrong for a vehicle on treads, so the steering half is now tank-style and the camera half stays.

| Key | Pod | Convention | Note |
|---|---|---|---|
| W | drives forward along the pod's facing | throttle along the yaw | **Instant speed.** The drive speed is the stock `horizontalSpeed` stat, reached at once: the measured fuel, trip and bore tables and the client smoothing price that speed |
| S | backs up without turning, at 0.4 of the drive speed | reverse is slower, and does not turn | It never drills. **W with S cancels** |
| A, D | turn the yaw (A left, D right) at a steady 6 degrees a tick while held, and stop the tick after release | skid steer: a constant yaw rate while held, zero on release, no carried momentum | In a bore as wide as the pod, one press turns a quarter to the next compass direction (below) |
| bare A or D | turns in place, no creep forward | a tracked vehicle pivots on the spot | Lets a pod line up in a shaft or a tight cave without moving |
| S with A or D | backs up while turning, A still swinging the nose left and D right | tank controls: the turn key names the way the nose turns, whatever the throttle | Not a car's mirrored reverse steer. It is also what the boat did, so nothing a player learned changes |
| Space | rotor up | unchanged | |
| sneak | dismount | vanilla | |
| sprint | drills down when no direction key is held; with W, a 100% boost ([Pod sprint](#pod-sprint-1276-1594-a)) | the boat has none | the boost never reaches the drill |

**Camera.** Taking the pilot seat switches to third person (`THIRD_PERSON_BACK`) and leaving restores the view the player had. There is no option to turn it off. The view yaw takes the pod's turn every tick, as `AbstractBoat.positionRider` adds `deltaRotation` to its rider, so the angle to the pod stays in first and third person. **Unclamped view (a deviation):** the boat clamps the rider's view to 105 degrees from the nose; the pod does not, because #1268 and #1281 ask for free mouse look. In third person the view also eases back behind a driving pod (4 degrees a tick) once the mouse has been still for a second, so the camera chases; first person never settles. **No room behind (#1972, [ADR 0169](../adr/0169-a-chase-view-with-no-room-behind-the-rider-goes-to-its-eyes-through-one-mixin.md)):** with a wall close behind the camera, vanilla's camera would stop a hand's width behind the rider and show only the back of its head. Whenever the chase camera would sit within 1.5 blocks of the rider's eyes, whether the pod is backed against a wall or the view is turned toward a side wall of a two-wide bore, it stands at the eyes instead, the rider is not drawn and the view is what lies ahead; the chase view comes back once there are 2 blocks of room. The view setting stays third person throughout, so the eyes view shows the canopy but no hands, unlike first person. The cut is its own cue: no line is sent, since a mouse sweep past a side wall would send one each time.

**The grid overrides the steering.** When the drill engages, the pod turns square to the compass at 15 degrees a tick, and the slab's first tick waits until it is square and centred. A sideways bore takes the compass direction nearest the nose, and only while W presses the pod against rock ahead of it. A bore down takes the nearest one too. In a bore as wide as the pod (rock beside it on both sides, on the ground) the pod squares itself and A and D do not steer it, so tunnels stay straight. One press of A or D there, while the pod is roughly square (within 15 degrees), turns it a quarter to the next compass direction (D clockwise), eased at the align rate; a held key is one press. W then drills the branch. A towed pod turns toward the way the line drags it, at 10 degrees a tick. Everything is the server's: the client sends only its keys, as before.

**Knobs.** `PodSteeringTuning`: `turnSpeed` (6 degrees a tick: a quarter turn in 15 ticks, and 120 degrees in a one-second hold, close to the boat steering's 121 in its first second, which players already had in their hands), `reverseShare` (0.4), `alignDegrees` (15), `alignTolerance` (0.5). `PodChase`: `LOOK_HOLD_TICKS` (20), `SETTLE_DEGREES` (4), `EYES_BELOW` (1.7 blocks), `CHASE_ABOVE` (2.2 blocks). The chase camera needed no change: it adds the pod's turn to the view each tick, so a turn that stops at once stops the view with it, and the third-person ease-back (4 a tick, under the 6 of the turn) only runs once the mouse is still.

**Open questions.**
- Whether the pod should accelerate to its speed. It does not yet: the speed is a stat the client smoothing and the fuel numbers assume.
- A heavy pod or a chassis might turn slower; the turn speed is one number, ready to become a stat.

## A pod over its own shaft (#2694, A)

**Problem.** A pod is a hair narrower than its bore: a Mole is 1.9 wide and its shaft 2. Driven over the shaft it hung in the clear only within 0.05 of the middle, and it moves 0.2 a tick, so it fell in on some crossings and rolled over on others.

**Rule.** A pod that rolls onto a hole no wider than its own bore stays level on it, moving or at rest, while level ground with room for the pod goes on at two opposite sides, until its pilot holds sprint alone, which takes it down.

| The pod | What happens |
|---|---|
| drives over its own shaft, forward, sprinting, on a slant or in reverse | rolls over |
| stops on it, or its pilot gets out, or it runs dry, is wrecked or is pushed onto it | stays |
| its pilot holds sprint with no direction key | centres and goes down, the tug too, which has no drill but takes an open bore |
| drives over a hole a block or more wider than its bore (a Mole over a Prospector's 3-wide shaft, a tug over a Mole's) | falls in every time |
| is bigger than the shaft (a Prospector over a Mole's) | rolls over, as it always did |
| comes along a tunnel as wide as the shaft that ends at it | falls in every time, as before: there is no ground on the far side |
| comes along a tunnel that goes on past the shaft | rolls over |
| bores the ground from under itself, or has it dug or blasted away | falls, as before |
| is in the air: in a fall, a hover, or a climb out of the shaft | meets no new floor |
| is on a tow cable | goes where the cable and its weight take it, as before |

A trench as wide as the bore counts by its narrow side, so a pod rolls across it and along it. A limp pod, the tug too, stays put on sprint at a colony whose repair station works: the drill refuses it there and says why ([Solid fuel](#solid-fuel-1280-a)).

**Why it rolls over and does not fall.** A fall the pilot did not ask for costs hull and a climb; a crossing that surprises them costs one key. Everything is the server's (`PodSpan`), so the client draws a pod that drives on level ground.

**Knobs.** The hole's limit is the chassis's bore. `PodSpan`: `FIRST_LINE_TICKS` (10), `LINE_TICKS` (40), `LINES` (3), `SHAFT_ROWS` (2).

**The cue.** When a pod comes to rest over a shaft of its own size, in the clear or on the lip, its pilot reads on the action bar: "Over a shaft: hold Left Control to drop, Space brakes". The keys are the pilot's own. A pod past its brake limit reads "Over a shaft: too heavy to brake. Lighten the pod first". The line comes three times a stop, two seconds apart, and again after the pilot has held a key or the pod has moved. The later starts send a lone pilot to exactly such a shaft, and their arrival lines name the key too. It is not shown while the pod is driven across, to a pod nobody pilots, to a limp pod the drill refuses, at a ledge or on the lip of a wider hole, over a dip one block deep, or where lava or water stands in the first two rows down; deeper liquid it does not see.

## Pod sprint (#1276, #1594, A)

**Problem.** The user, 2026-11-25 (#1276): "the player should be able to 'sprint' to make the pod move faster. And generally, the pod should be faster than a player on foot always." #1389 doubled the stock cruise to 8 blocks a second, added sprint at +40% and cut the soot loss to 29% to keep the cruise ahead of a runner. The user, 2026-11-27, at the friends playtest (#1594): the base speed was too fast for fine adjustments and sprint far too fast; the speed before #1389 was good. Cruise and flight went back to 4 blocks a second, and sprint stays, at what the base speed had become: 8.

**The outrun rule is retired.** #1276's rule, that the pod always outruns a player on foot, no longer holds at cruise: a sprinting player runs 5.61 b/s and a sprint-jumping one 6.74, past a 4 b/s pod. The pod's sprint is what outruns a running player, on a clean engine at every chassis and engine tier (stock 8 b/s). `PodSprintTest` still measures the player through vanilla's own `travel`, as the client runs it, and asserts the sprint against the measured sprint-jump. #1409 (evidence scenarios with fixed tick legs overshoot at the doubled cruise) is moot for the cruise: the scenarios' legs were tuned for 0.2 blocks a tick, which is the stock speed again. Only sprint reaches 0.4.

**Pod sprint.** Holding the sprint key with W drives the pod twice as fast, on the ground and in the air, and burns 2.58 times the moving fuel, so a sprinted block costs 29% more fuel than a cruised one, as it did at #1389. The pod has no speed ramp ([Pod controls](#pod-controls-and-the-chase-camera-1281-1268-a): the speed is reached at once), so the boost is to the top speed alone. A readout line ("SPRINT +100% SPEED", in the theme's `podSprintColor`) shows while it boosts, and a one-time line tells the pilot the first time, naming their own keys and the cost a block (about 29% more fuel). The boost reaches the drive as a `PodStats.MODIFY` listener on `horizontalSpeed`, set a tick after the keys, so it multiplies with the engine tier and with soot. The handbook's Mole sheet "The Mole: drill and sprint" has the line.

| | Cruise | Sprint |
|---|---|---|
| Speed | the `horizontalSpeed` stat | x2 |
| Moving burn | `movingLitresPerSecond` | x2.58 |
| Fuel a block | 1 | 1.29 |

**Where it does not boost.**
- **The drill.** Sprint with no direction key still drills down, and sprint with W into rock bores sideways at the drill's own rate. The boost is off while the drill bores and in a bore as wide as the pod (rock beside it on both sides), so it does not even shorten the drive from one slab to the next. The drill stays its own track (issue item A).
- **S.** Reverse is never boosted: backing out is the slow, careful move, and the reverse share stays the one number for it. Sprint with S neither boosts nor drills.
- **A bare A or D.** It turns the pod in place and drives nothing ([Pod controls](#pod-controls-and-the-chase-camera-1281-1268-a)), so there is no creep to boost.
- **A passenger.** Only the pilot's keys drive the pod, so a navigator's sprint does nothing.

**Measured** (`PodSprintTest`, pump fuel; litres a block from the tank's fall over 39 ticks of driving; it asserts the stock row, the soot row and the 2x ratio of every row):

| | Sprint on foot | Sprint-jump on foot |
|---|---|---|
| Player | 5.61 b/s | 6.74 b/s |

| Pod | Cruise | Sprint | Cruise fuel a block | Sprint fuel a block |
|---|---|---|---|---|
| Mole or Prospector, stock engine | 4.00 b/s | 8.00 b/s | 0.00675 L | 0.00871 L |
| engine tier 1 | 4.27 | 8.53 | 0.00633 | 0.00816 |
| engine tier 2 (the Mole's cap) | 4.53 | 9.07 | 0.00595 | 0.00768 |
| engine tier 3 (Prospector) | 4.80 | 9.60 | 0.00562 | 0.00726 |
| stock Mole, 11.99 L of soot (just short of limp) | 2.00 | 4.00 | 0.02022 | 0.02608 |

The air rows are the same numbers: the rotor does not change the drive speed. The cruise is the stock 4.00 b/s at 0.00675 L a block, as before #1389; a sprinted block costs 29% more.

**Tuning.** The stock `horizontalSpeed` is 0.2 blocks a tick, 4 blocks a second again. The engine tiers keep their ratios. `sprintBoost` is 2 so a stock sprint is 0.4 a tick, 8 blocks a second, what the cruise was between #1389 and #1594. `sprintBurn` is 2.58, so a sprinted block still costs 29% more than a cruised one (it was 1.8 at a boost of 1.4; at a boost of 2 it would have made a sprinted block cheaper than a cruised one). The trip and fuel tables are unchanged, since `EarlyRunModel`, `PodFuelTripTest` and `FuelTripEconomyTest` price the vertical bore and the climb, not the drive.

**Soot and limp mode.** Soot cuts the drive speed ([Solid fuel](#solid-fuel-1280-a)) by up to 50% just short of limp mode again. The 29% of #1276 held the cruise past a sprinting player's 5.61 b/s; with the rule gone nothing needs that cap, and the 50% of #1323 is the soot's own design: a fouled engine is a real cost, and the flue scrape leaves a pod 44% slower again. A stock pod just short of limp mode cruises at 2.0 b/s and sprints at 4.0, as slow as a stock cruise. Limp mode, at 30% of the speed, cruises at 1.2 b/s and sprints at 2.4 b/s.

**Trade-offs.** Sprint is fuel for time: a sprinting trip across the yard or up a long cavern is faster and dearer. It never helps the drill, so a shaft costs what it did. On solid fuel it soots faster per block, so a coal pilot who sprints services sooner. A fine adjustment is a cruise: the pod turns slowly and stops at once.

**Knobs.** `PodTuning.Movement.horizontalSpeed` (0.2), `PodSteeringTuning`: `sprintBoost` (2), `sprintBurn` (2.58); `FuelTuning.Soot.lossAtLimit` (0.5); `theme/hud.json` `podSprintColor`.

**Open questions.**
- Should a sprinting pod be louder to the Drifters, as a sprinting person is ([Drifters and the alarm](#drifters-and-the-alarm-973-a))? A second cost that fits the dread of the deep.
- Should an engine tier raise the boost, or should a part (an afterburner) be the boost's own track?
- Whether the pod should ramp to its speed, which would make the boost an acceleration as well.

## The pod screen's fuel slot and hold (#1270, A)

**Problem.** Fitting a part was a blind right-click, nothing showed what was fitted, and fuel and the hold could not be seen from the pod (user playtest 4, [#1270](https://github.com/pkeppeler/deepcharter/issues/1270)). A hold the crew can use as a chest opens two cheeses: ore moved into the pack rides weightless for the pod and past the cargo bay's size, and skips the spill of a teleport.

**What it is.** One screen per pod ([ADR 0102](../adr/0102-the-pod-screen-holds-any-item-keeps-ore-until-a-terminal-and-feeds-the-tank-from-a-fuel-slot.md)): a slot for every part track, a fuel slot with a gauge, and the hold.

- **Fitting is for good.** A part's serial and charter stamp make it company property; a fitted part never comes back out, so parts cannot move between pods or be stripped from a wreck. A better part still replaces it at the upgrade terminal, which hands back the old one.
- **The fuel slot is a hopper, not a tank.** It holds one stack (16 of solid fuel) and feeds the tank a piece at a time, only when the tank has room for the whole piece, so nothing burns off the top. It weighs what its fuel weighs. It is a reserve a pilot loads at the colony, paid for in lift, not free litres: 16 coal in the slot is 32 L of range and their full weight on the rotor.
- **A better unit swaps in** ([#2412](https://github.com/pkeppeler/deepcharter/issues/2412)). A unit put on a filled part slot (click, number key or shift-click) fits over the part there by the rules of using it on the pod. The old part is used up, with no money back (that is only at the terminal); a void part of another charter drops at the pod. The screen says which, on the unit's tooltip beforehand and on the message line after. A unit that would not fit says why.
- **A shift-click says why.** One that moves nothing because the hold is full says so. At a wreck, fuel that goes to the hold says why the fuel slot passed it by.
- **The hold is a chest for everything but ore.** Tools, bricks, food and fuel go in and out freely, up to the cargo bay's size, and weigh as they would in a pack. Ore goes in but stays until the ore processor takes it (sale or withdrawal), so the bay's size stays the haul's limit. A teleport spills the whole hold, kit and all (SPEC section 11: nothing mined teleports, and outpost materials and hand-mined stone are mined too); salvaging a wreck takes the whole hold too.

**Trade-offs.** Every slot of stowed gear is a slot not hauling ore, and fuel in the slot or the hold cuts lift as ore does. Kit in the hold is lost to the spill of a teleport or a recovery; kit in the pack is not, but the pack is small. The cargo bay's tiers now buy room for kit as well as ore.

**Tuning knobs.** The fuel slot's stack (the item's own stack size, `FuelTuning.solidStack` for solid fuel); the page size (36) is layout, not tuning.

**Open questions.** Whether a seated pilot should be able to open the screen while flying (today yes, from any seat, with the key); whether spare units in the hold should be allowed to sit there unfitted (today yes, by drag).

## Dumping cargo (#1456, A)

**Problem.** A pod too heavy to fly had no way out but driving to a terminal, and the pilot could not tell why it would not lift (friends-server playtest, [#1456](https://github.com/pkeppeler/deepcharter/issues/1456)). Ore in the pack rode weightless then; [Loose ore](#loose-ore-in-the-pack-1540-a) prices that.

**What it is** ([ADR 0103](../adr/0103-cargo-dumps-to-the-ground-under-the-pod-and-a-seated-player-picks-up-no-ore.md)). Q on a stack in the pod screen's hold drops one of it under the pod, Ctrl+Q the stack. The dump key (B) is gone ([#1540](https://github.com/pkeppeler/deepcharter/issues/1540), [ADR 0110](../adr/0110-ore-moves-freely-between-hold-and-pack-and-loose-ore-costs-the-pod.md)). It lies on the ground, where a crewmate or the pilot on foot can pick it up: a player in a seat picks up nothing a pod dumped. The first time the cargo keeps a held jump from climbing (a load of half the engine's power on a stock Mole, where the thrust no longer beats gravity), the pilot is told once which key dumps.

- **Ladder.** By hand: dump, land, step out and carry what you can, or come back for it with a lighter pod or a second one. A crew splits it: the pilot dumps, a crewmate on foot gathers and walks it to a terminal. Later: an engine or a lighter hull lifts more, so dumping is for the deep, heavy hauls.
- **Readable.** The overload cue on jump names the pod screen's key (E) and the drop key, and the one-time line says it the first time the cargo holds the pod down.

**Trade-offs.** Dumped ore is ore not sold this trip; on the ground it lies five minutes before it despawns, so a dump deep down is usually a loss. Dump over lava and it burns.

**Tuning knobs.** Where the items land (spread over 80% of the pod's width, at its floor).

**Open questions.** Whether dumped ore should lie longer (the extended lifetime of a recovery spill) so that a crew can come back for it; whether a dump while airborne should cost the dumped ore's fall.

## Loose ore in the pack (#1540, A)

**Problem.** Walling ore out of the pack ([ADR 0102](../adr/0102-the-pod-screen-holds-any-item-keeps-ore-until-a-terminal-and-feeds-the-tank-from-a-fuel-slot.md), [ADR 0103](../adr/0103-cargo-dumps-to-the-ground-under-the-pod-and-a-seated-player-picks-up-no-ore.md)) took a refusal and a dump key to explain, and the bay's size was the only limit. The user wanted the choice instead: ore moves freely, and pack ore past the bay costs ([#1468](https://github.com/pkeppeler/deepcharter/issues/1468), [ADR 0110](../adr/0110-ore-moves-freely-between-hold-and-pack-and-loose-ore-costs-the-pod.md)).

**What it is.** Ore in a rider's pack is loose ore while they ride. It weighs double against the lift, it cramps the cab (the drill and A and D slow by half a percent for each unit of ore mass, at most half), and each ore adds a hull point to a hard landing. A full stock bay of goldium (7 ore, 70 mass) in the pack costs 35% of the drill and the steering, and 7 hull on a hard landing, and 140 against a lift of 100: it does not leave the ground alone.

- **Ladder.** By hand: rack the ore in the hold (the pod screen, E) before the climb. A bigger bay or a stronger engine makes the rack cheaper than the pack. A crewmate on foot carries ore at the walking cost.
- **Readable.** LOOSE ORE on the cockpit readout while any rider carries loose ore, a one-time line on the first, a line over the pack in the pod screen, and `Loose aboard: x2` on an ore's tooltip while seated.

**Trade-offs.** Pack ore is the only way past the bay's size, and it is paid for in lift, drill time, turning and hull: worth it for a short hop with a few rich ore, not for a haul. The measured penalty is in the PR (`PodLooseOreTest`).

**Tuning knobs.** `LooseOreTuning`: the weight factor (2), the cramp for each unit of mass (0.005) and its cap (0.5), the rattle for each ore (1 hull).

**Open questions.** Whether the cramp should also slow the pod's drive speed; whether a pack's ore should count against a bay slot instead once the bay can be upgraded further.


## Pack ore and load (#1446)

**Problem.** The pilot's pack weighed on the pod's lift only for what was not ore (`OreEncumbrance`: "ore rides in the bay, and the pack rides in the seat"), so ore in a seated pilot's pack weighed nothing: free cargo slots. `PodLoadTest.aSeatedPilotsPackOreWeighsOnThePodAndKeepsAHeavyPodDown` showed it: three ironium in the pack added 0 to the pod's extra mass.

**Pick (A): the pack's ore counts.** Everything a seated rider carries, ore included, weighs on the pod through `PodEvents.EXTRA_MASS`, the same weight it has on foot: the pilot's pack, a passenger's in a second seat, and, through the cable, the packs of whoever sits in a towed pod. Boarding with ore is not refused: a pod that cannot lift its riders' packs says so on the load gauge (#1449), and they drop the ore or fly light. The bay holds only loose ore, never a pack's items, so nothing is counted twice. Ore does not stack, one piece to a slot, and every slot is heavy: ironium is 5 a piece, so about 10 slots of it in the pack alone reach a stock Mole's climb limit of 50. Carry ore in the bay.

**The climb limit is what OVERLOADED means (#1449).** The rotor's thrust scales with the lift left (`PodMovement`: `thrustAcceleration * lift / enginePower`), and gravity takes 0.08 a tick, so the held rotor climbs only while the lift share is over `gravity / thrustAcceleration`: half the engine's power for every Mole (thrust 0.16, twice gravity; an engine part raises the power and the limit with it). From that load up the pod cannot climb, though it still drives, and the rotor only slows a fall. Before #1449 nothing said so until the load reached the whole engine power, so a pod at 60 sat on the floor with a silent HUD. `PodLoad.climbLimit()` is `limit * (1 - gravity / thrust)`; the cockpit's LOAD gauge marks it after 10 of its 13 segments (a segment a tenth of the limit, and three past it to show how far over), and at and over it the bar turns `lowColor`, the fifth lamp lights, the plate says OVERLOADED and a held jump gets the overlay line. A pod with no gravity climbs at any load short of the engine; a lining pod's rotor is stopped by the lining, not the weight, so it never reads OVERLOADED for that.

**Load-scaled burn: declined.** A playtester asked whether a heavier pod should burn more fuel per second. It does not, and will not for now: the user's call (2026-11-26) is that fuel is right as it is, after [#1437](https://github.com/pkeppeler/deepcharter/issues/1437) (fuel too dear) closed. Mass already costs fuel: it cuts lift, so a heavy pod climbs slower and holds the rotor longer for the same climb, and the burn is per second of rotor. A second, per-second charge for the same mass would make a full bay dearer twice. Reopen it only with a fuel table that makes the light case cheaper, not the full case dearer.

## The straining rotor and the brake limit (#1963, #1971, A)

**Problem.** Two blind spots in the load against lift. #1963: past the whole engine the load leaves no lift, so a held jump did nothing at all and the rotor stayed folded and still; a playtester on the floor of a deep shaft read it as a broken animation. #1971: between the climb limit and the engine the held rotor still thrusts, but not enough to brake a fall, so a heavy tug (packs and a towed wreck, about 83) landed hard enough to wreck it with the rotor held all the way down, and nothing said so beforehand.

**The straining rotor (A).** While the pilot holds jump and the load is at or over the climb limit, the server marks the pod straining (`PodData.STRAINING`, worked out each tick in `PodMovement`, not saved). The client folds the blades out and turns the rotor at half its flying speed, surging 12 degrees a tick either way on a 12-tick beat, and the rotor loop plays at pitch 0.7: the same rotor working harder, not a new sound. It strains with lift left too (a pod at 50 to 100 sinks however it thrusts), so straining wins over flying in the animation. A straining rotor burns fuel as a flying one does: the engine works as hard, it only lifts less. That burn follows the pilot's input (jump held), not the load, so it is not the load-scaled burn declined under Pack ore and load. The overload line (#854) names the cause and the fix on every held press, and now points at the gauge: `Over LOAD: open pod (E), drop ore (Q)`, `Over LOAD: the rotor can't lift this load. Lighten the pod`, or `Over LOAD with pack ore: rack it in the hold (E)`. The figures stay on the LOAD gauge: with the widest key names (`Right Control`) the line has no room for them. The first-overload chat hint (#1456) uses the same words, so the player meets one wording.

**The brake limit (A).** `PodMovement`'s fall with thrust t settles at a sink of `drag / (1 - drag) * (gravity - t)`, 49 times the net pull at drag 0.98. The rotor brakes a fall of any height to a safe landing while that sink stays at or under the hard-landing speed, so `PodLoad.brakeLimit()` is the load at which `t = gravity - hardLandingSpeed * (1 - drag) / drag`, worked out from `PodMovement.thrust`, the one rule the movement itself runs: about 59 for a stock Mole (thrust 0.16, gravity 0.08, hard landing 0.7 a tick), between its climb limit of 50 and its engine of 100. An engine part raises it with the power; a hull or landing part that raises the hard-landing speed raises it too. A lining pod, held by the arm and not its weight, gets the engine's power, as for the climb limit.

**What the pilot is told.** Option one of #1971: tell, do not cap or cushion. The danger stays real, a heavy pod that drops lands hard, but it is readable before the drop:
- The LOAD gauge marks the brake limit with a line in the SINK readout's amber, beside the climb limit's red mark (about two segments apart on a stock Mole), so a pilot loading up sees the limit coming before they reach it. The bar's red already says OVERLOADED from 50; the amber mark is where it starts to cost a landing.
- Past the brake limit the plate's OVERLOADED becomes OVERLOADED: FALLS LAND HARD for as long as it holds.
- Once, a second after the load reaches it with a pilot aboard, the action bar says `Can't brake a fall: LOAD 83, brake limit 58. Lighten the pod`, with the overload thud at pitch 0.6 in the pilot's ears (a load cue, not the hull alarm: the hull is whole until the drop). The load is written as the gauge writes it (rounded) and the limit as the whole number under `brakeLimit - 0.5`; the plate and the line both warn when the first is over the second (`PodLoad.cannotBrake`). So the line never reads a load at or under its limit, and no load at or over the true limit goes unwarned; a load up to a unit short of it may be warned early. The second's wait keeps it from being lost under vanilla's dismount hint when the pilot boards a pod already past the limit. For 60 ticks after it, the time vanilla shows a line, the overload line does not repeat over it. A load that drops under the limit and comes back is told again.
- In the fall itself the SINK gauge (#1432) shows the sink passing the buffer, as for any fall.

Capping the load the rotor accepts (option two) would turn a heavy haul into a refusal with no play in it, and a rotor that holds any load (option three) would make the climb limit the only cost of weight and empty the SINK gauge of meaning for a loaded pod. Neither fits "a death should feel earned".

**Ladder.** By hand: lighten (dump ore, rack pack ore in the hold, drop the tow) or go down by drilling, not dropping. An engine part raises both limits. Later: the planned breakout arrest (#1393) and cavity sensing (#1392) answer the drop itself.

**Knobs.** `PodCuesTuning` `strainPitch` (0.7), `noBrakeDelayTicks` (20), `noBrakeHoldTicks` (60), `noBrakePitch` (0.6); `PodMotion` `ROTOR_STRAIN_DEGREES` (30), `ROTOR_STRAIN_SURGE` (12), `ROTOR_STRAIN_PERIOD` (12). The brake limit itself follows `PodTuning.Movement` and the pod's stats, with no knob of its own.

**Open question.**
- With an engine part the two marks keep their places (both scale with the power); a hull or landing part that raises the hard-landing speed moves the amber mark right, and past the bar's end (65 on a stock Mole) it is not drawn. No such part exists yet.

## What losing a pod costs (#2419, user decision)

**Problem.** Giving up cost $2,000 at any depth, so a mistake in layer 4 cost under a minute of digging. A Prospector or a Badger could not be given up, and one that could not be reached was gone for good.

**The rule.** One baseline: giving a pod up costs $2,000 at the top of layer 1 and grows with the depth it was lost at, for every kind of pod. A tow and restore cost a tenth of it. Both go on debt, need no ore and end with a full pod of the same kind in the hangar. Which wreck is the crew's, and which depth counts: [ADR 0250](../adr/0250-a-lost-pod-is-priced-by-the-depth-it-was-lost-at.md).

| Lost at | Give up | Tug and restore |
|---|---|---|
| Middle of layer 1 | $2,600 | $260 |
| Middle of layer 2 | $4,000 | $400 |
| Middle of layer 3 | $11,900 | $1,190 |
| Middle of layer 4 | $48,200 | $4,820 |
| Middle of layer 5 | $173,200 | $17,320 |

**Trade-offs.** Giving up is 9 to 18 minutes of digging and all the parts, a tow half a minute to 3 and nothing lost. So a wreck is worth fetching at every depth, and one out of reach never ends a crew's game.

**Knobs.** `LossTuning.givenUp` (dollars at some depths) and `towedShare`. `BalanceModelTest` holds the minutes.

## One Mole each, and the wreck keeps the place (#1595, user decision)

**Problem.** A later charter bought a refurbished Mole at a growing fee, so a friend who joined late started a step behind. A free spare would have let a pilot stuck deep skip the rescue.

**The rule.** The Company issues each player one Mole, free, in the hangar bay while they are on a charter and in town (#2196, [ADR 0202](../adr/0202-debt-is-the-charters-and-only-the-way-back-takes-it-on.md)). The first one issued in a world is the hangar's derelict. A wreck keeps its owner's place, and only the wreck's end frees it: restored or scrapped at the hangar, or written off. There is no remote scrapping.

**The ladder.** By hand: tow the wreck home with a tow line or a crewmate (#425), then restore it for money or scrap it (free, parts and hold come back). A tool that automates it: the rescue tug (#1627, below), which comes with a cable aboard. Mastery: none, the rescue stays the player's job ([ADR 0104](../adr/0104-a-stranded-pod-is-the-players-to-get-home-and-the-company-sends-no-crew.md)). A write-off gives a wreck up: two presses, no wait, debt by depth, and the wreck, its parts, its cargo and the crew's stores are gone as a bare Mole arrives, in the bay or before its door.

**Trade-offs.** A wreck's fitted upgrades, its ore and what the crew carried (moved into the wreck when the hull runs out, so nothing drops, and handed back to each pilot, or to the Mole's owner if they are away) wait for the owner, so a rescue is worth more than a replacement. A write-off is ten times the tow and restore, and every part the wreck carries, so a wreck worth towing is towed. A pod that still works cannot be written off, so a stuck pilot cannot buy a spare to skip the climb.

**Debt (#2196).** The tug, the restore of a pod the crew had and a replacement Mole take on debt for what the account cannot cover; half of every sale pays it. The tug is $100, the rest goes by [depth](#what-losing-a-pod-costs-2419-user-decision). The last member of a charter in debt cannot leave it, and a player's Mole goes with them to another charter.

**Knobs.** `LossTuning`, `HangarTuning.deliveryRadius` (64 blocks: the whole town). `/deepcharter hangar release <player>` frees a place by hand. See [ADR 0117](../adr/0117-each-charter-member-crafts-one-mole-and-a-wreck-keeps-its-owners-place.md).

**Open questions.**
- Should a wreck a charter-mate owns be scrappable by another member? Today the charter owns the wreck, so any member at the console can scrap it.
- A Mole removed any way but a wreck holds its place for good. Nothing removes one today.
- Should the hangar show where a wrecked Mole went down? The charter is told in chat when it happens (#67).

## A scrap asks first (#2499, A)

SCRAP ends a pod for good, so it asks, as the write-off does: a screen with the pod's serial, what drops, where the hold goes, what restoring it costs instead, and then two presses inside thirty seconds. For a Mole it says what the next one costs; for a Prospector or a Badger, that it is gone for good. A wreck restored or towed off between the two presses is not scrapped.

## The parts a scrap drops fit by hand (#2482, A)

**Problem.** A scrap dropped the wreck's parts, and nothing took them: only a unit fitted by hand, no terminal buys a part, and Move Parts works between two standing pods.

**The rule.** A part item fits by use on a pod, or in the pod screen, by the rules of a unit: stamped for your charter, on a pod your charter owns, within the chassis' cap. It keeps its serial. Three differences from a unit:

- **It may skip tiers.** The charter climbed the ladder when it bought the part, and the lower tiers were traded in (#1661). Asking for the tier below would leave every tier 2 part as dead as before. Move Parts skips tiers too.
- **A loose part carries nothing in.** The pod keeps its litres, up to the new tank's size, and the damage it has taken, as with Move Parts. A part may have been on a pod before, so a fill would make fuel and repairs from nothing. A unit and a purchase still fill.
- **The part it replaces goes to the pilot's pack,** or to their feet when the pack is full. A unit uses the old part up; a loose part is the charter's own property changing pods, as with Move Parts, so nothing vanishes. An equal or better part is refused.

A part that a scrap, a tug or a swap leaves on the ground does not despawn. Lava and the void still take it. A stock part is no item: a scrap drops one part at most for each track that had one fitted.

**The economy.** Per wreck lost in the middle of layers 1 to 5 ([what losing a pod costs](#what-losing-a-pod-costs-2419-user-decision)):

| Way | Layer 1 | Layer 2 | Layer 3 | Layer 4 | Layer 5 | Parts |
|---|---|---|---|---|---|---|
| Give up | $2,600 | $4,000 | $11,900 | $48,200 | $173,200 | lost |
| Tow and restore | $260 | $400 | $1,190 | $4,820 | $17,320 | stay on the pod |
| Tow, scrap, buy the next Mole | $260 | $400 | $1,190 | $4,820 | $17,320 | refitted by hand |
| Tow, scrap, hand the parts to a second pod | $100 | $100 | $100 | $100 | $100 | on that pod |

The last row is the one new gain. The player who lost the Mole has none, and the rest of the bill is due only when they buy one again; it goes with them to another charter, and the parts stay the old charter's. Nothing sells a part, so no money comes in by this door, and no price moves.

## The hangar hatch (#2279, A)

**Problem.** The bay had a solid roof, and its door is 4 wide and 4 high. A tower with a wreck behind it had to come down outside, line up and drag the wreck through the door: the game teaches a pod to come home from above, so the last ten blocks were the hardest.

**The hatch.** A 5 x 5 opening in the roof over the middle of the bay, in a frame of luminous hazard paint with a Company lamp on each corner. The widest chassis (3.9) passes it with 0.55 blocks to spare each side. A tower comes down through it with what it tows hanging under, sets it on the floor, and the console restores it. A tug docks as before when it rests on the floor. Pods pass through each other, so a tower that comes straight down lands in its tow's space without harm: a Mole pilot who wants to see the floor flies aside once the line goes slack, then lands.

**The bay's places** ring the hatch, 4.5 blocks from the middle, so nothing is parked where a tow comes down (`Hangar.freeSlot`). The places in the doorway on the east side fill last. The derelict Mole stands in one of them too.

**What it lets in.** Daylight. No rain (no surface biome has any) and no creatures (none spawns in a surface biome and nothing climbs the roof). A person who walks in from the roof falls nine blocks and is hurt, not killed; a pod that drops through takes a hard landing as anywhere.

**Older worlds** keep the solid roof and the old grid of places: the bay tells by the frame in its roof.

**Open questions.** Roof doors that open for a pod above (#2279, option 2), as art later.

## The rescue tug (#1627, A)

**Problem.** A wreck keeps its owner's place (#1595), and a solo player has nobody to tow it home. The user decided on a one-use tug bought at a terminal (2026-11-27), then made it a tiny Mole for one that cannot dig and tows only a wreck (reversed 2026-12-22: any pod, and no cap), with tiered fuel tanks and fuel managed as in any pod (2026-11-30).

**The rule.** The hangar console sells a tug for $100, the price of a Mole restore: a solo recovery, tug and restore, is $200, twice a restore after a crewmate's tow. The tug is a pod of its own chassis: one seat, no drill, one block wide and two long (a square 0.95 hitbox, ADR 0129). It tows any pod a Mole can tow, wreck or working, at one fixed load whatever that pod holds (#2276), under the same rules on whose pod it is. A member may buy any number of tugs (#2271), but a tug never keeps a due Mole out: four Mole places are kept from sales, and a Mole with no place moves a parked tug off one or takes it back for its price. A working pod loaded past its own climb limit is refused, so a tug is no freight lift. Landing back in the bay after a trip uses it up a moment later, drops what it carries there and leaves the wreck by the console. A wrecked tug is lost and leaves nothing. It never holds a Mole place. A tow falls behind only where it does not fit: while a loaded tow in the tug's own level is out of the cable's reach, the tug does not dock. It waits in the bay, and once it is on the ground it says how far back the tow is, with a chime and then again every ten seconds, until the pilot flies back for it or gets out and takes the cable off it (#2578). So a wide wreck never comes home through a bore only the tug fits.

**Fuel (A).** The tug burns as a Mole does and strands when dry. Its one kind of part is the fuel tank, on the Mole's own ladder and prices, and its tank is 0.82 of a Mole's at each tier: 8.2 L stock, 10.7 (tier 1, crafted), 13.9 (tier 2, $1,100), 20.5 (tier 3, $3,800, its cap). It was 0.7 until layer 5 (#2563), whose floor takes 17.1 L, and 0.75 until layer 6 (#2717), whose floor takes 19.9 L. Modelled from a measured climb with a wreck in tow (about 0.0055 L a metre) and a minute of driving to find the wreck: a stock tug makes the round trip to layer 1's floor (319 m, about 5.8 L) and not layer 2's (575 m, about 8.6 L); a tier 2 tank makes layer 2's, a tier 3 tank every built layer's (layer 3: 831 m, about 11.5 L; layer 5: 1,343 m, 17.1 L). **A full fuel can does the same for $10:** 8.2 L and the can's 10 cover the round trip to layer 5's floor, and two cans the one to layer 6's (19.9 L); two (16) with the tow (30) stay under the climb limit (50). So the console's write-off screen says to take one below layer 1 and two below layer 5, and the tow is the tenth it promises (`RescueTugTest`).

**The way home (#2276, A).** A tug has the tier 2 return gauge built in: its FUEL gauge marks the climb to the pad plus the drive straight across to the hangar bay, chimes as the tank nears it, and the pilot is told once in words. In the playtest a tug dropped most of the shaft with a wreck in tow. A towing tug falls only when its rotor stops, which is a dry tank or a released key: the 30 load is under the climb limit (50) and the brake limit (59). A stock tank covers the trip when flown directly: 319 m down, 100 blocks across and back and the climb with the tow leave 3.6 of 8.2 L (`TugTripTest`), so the tank and thrust are unchanged.

**The ladder.** By hand: a crewmate and a tow cable (#425). Bought: the tug, for a solo player or a crew whose pods are down, its range bought tier by tier. Mastery: none; a wreck is still the player's to fetch.

**Trade-offs.** Money and a trip; it reaches only the bores already dug, and only as deep as its tank; the pilot's pack is lost if the tug is.

**Docking is told (#1941, A).** A pilot who stopped by the hangar and saw the tug vanish took docking for a fault. Each player aboard a launched tug in the bay is now told, with an action-bar line that gives the wait and the way out and a chime, on the tick it comes in or the tick they board it there. It docks only once it rests on the floor and `dockSettleTicks` (two seconds, whole seconds since the line says it) have passed since a player aboard was last told. A tug in the bay with nobody aboard waits for a player, so no one boards a tug that docks under them unwarned. A pilot who did not mean to dock lifts off or drives out in that time; leaving the bay starts the wait again on return.

**A tow left behind (#2578, #2590, A).** A tug whose tow is out of the cable's reach waits in the bay and says how far back it is, whether the tow's ground is loaded or not ([ADR 0293](../adr/0293-a-tow-cable-is-on-record-from-the-towers-end-too.md)); the objective line points to it on the way and on foot, also while the tug is not loaded. The pilot flies to it or takes the cable off it on foot, then boards the tug to dock it. A pod whose tug went while its ground was not loaded comes off the cable once that ground ticks, and if it is dry in a layer its crew are told where it is (`PodRescueHint`).

**Knobs.** `HangarTuning.tugPrice` ($100), `dockSettleTicks` (40); `TugTuning.towLoad` (30), `tankShare` (0.82); the tug's part cap (3) in `Chassis.TUG`.

**Open questions.**
- Should a tug tow another charter's pod? Today the cable's access rule decides, as for any tow.
- Should the hangar refund a tug that docks without a wreck? The user said no (2026-11-30).

## Moving parts to a bigger chassis (#1681, A)

**Problem.** SPEC section 7 promised that parts "move over when you change chassis", and nothing did it: a crew that restored the Prospector flew it on stock parts while the Mole kept everything they had paid for.

**The rule.** At the hangar console, **Move Parts** takes exactly two of the charter's working pods standing at the hangar bay or before its door (the flat boxes of `Hangar.podsAtBay`, as paint and the pod switch reach, #2439), with nobody aboard, on chassis of different caps. On each track, the smaller pod's part of the charter moves to the bigger pod when it is better there: the bigger pod has the stock part or none, a void part of another charter, or a lower tier of the charter's own. The part it displaces goes back to the smaller pod in its place. A track the bigger pod already holds as well or better stays as it is on both. No part drops, none is used up and none costs money. Each part keeps its charter and serial, and a moved tank or hull keeps the litres and the damage taken, as any fit does. A part above a pod's cap works held to the cap, on either pod: a part that goes back to the smaller pod can be over its cap too. The action bar says how many moved, how many went back and how many are capped ("Moved 3 parts to PROSPECTOR-0001; 2 went back; 3 capped"), and each pod's screen marks which parts are held, saying of each that it "works at the chassis' best tier". Naming them in chat was tried: on a 427-wide GUI the chat lines covered the action-bar line. A refusal names what to fix: how many pods are ready, and how many of the charter's pods in reach have someone aboard or are wrecks; three or more ready pods; two of the same cap; nothing better to move. The action-bar line is the move's cue, as it is for assemble and restore: no sound.

**Why a swap, not a trade-in.** #1661 makes a bought tier use up the old part. A move is not a purchase: it is the charter's own parts changing pods, so nothing is consumed. Swapping the displaced part back keeps the smaller pod a working spare, the "old tool keeps a niche" rung, and a Mole keeps its owner's place (#1595) so it stays useful as a second pod. The smaller pod keeps its stock part wherever nothing came back.

**The ladder.** By hand: Move Parts, which needs both pods home and parked. Mastery: each later chassis' higher cap makes the move worth more: the terminal sells a pod no tier above its cap (#1672), so the Mole's parts move up and the Prospector buys on from there.

**Trade-offs.** Both pods must be at the colony, so a chassis change is a trip home. The pod you move from flies on what it gets back, so the spare is weaker.

**Knobs.** `HangarTuning.wreckRadius` (the reach, shared with restore and scrap). Code: `HangarTerminal.moveParts`, `PodComponents.moveBetterParts`. Guards: `MovePartsTest`, `HangarClientTest`, `TerminalWaresTest` (no sale).

**Open questions.**
- One track at a time is not offered: the console sends no arguments, so the server never trusts a choice from the client. A per-track move would need the screen to list both pods' parts. Worth it once there are three chassis in a fleet.
- A move only goes up a chassis. Moving parts back down (a Prospector wrecked, the crew flying the Mole) is not offered; the parts would work capped anyway.
- With three or more of the charter's pods parked, the console refuses and asks for two. A fleet may want to pick.

## The Badger (#2164, A)

**Problem.** SPEC section 7's third rung, a wreck in layer 3 or 4 that adds the operator seat and leans toward the drill, had nothing built. LORE puts its wreck in the Quiet, grown into a shrine with kneeling shapes round it: its crew of three quit in CY 20 and walked down into the Hollows. Without it a crew that reaches layer 3 has no chassis to restore, the operator has no seat, and #920 (the Hush), #921 (limpets) and #923 (the operator's kit) wait on it.

**The chassis.** `Chassis.BADGER`: 3 seats, parts up to tier 4, 3.9 wide and 2.9 tall, so a 4 x 3 bore: 16 cells a slab against the Prospector's 9, 12 cells a sideways step against 9, and under the colony's 4 x 4 doors (the bore-width ladder of [ADR 0043](../adr/0043-the-mole-is-tall-for-an-upright-pilot-and-the-ladder-is-the-bore-width.md)). Its height stays the Prospector's: the ladder asks for width first, and a 4 x 4 bore is left for the chassis above it, which can only grow taller under the doors. The lining ring of a 4 x 3 pod is 2.7 times a Mole's ([Bore size and the economy](#bore-size-and-the-economy-399)), so a Badger empties its liner's rack faster.

**The lean.** Every slab takes `BadgerTuning.drillTimeShare` (0.8) of the time it would take another chassis with the same drill part (`PodBadger`, a multiplier in the stat pipeline's base phase, [ADR 0010](../adr/0010-pod-stats-are-a-modifier-pipeline.md)). A 4 x 4 slab meets ore, which is harder than rock, more often than a 3 x 3 one (28% of slabs at a 2% ore chance against 17%), so without the lean the wider bore would bore slower; with it, a slab of rock is a fifth quicker and fuel per slab drops with it, since fuel is per second. `BadgerChassisTest` drives a real Badger and a real Prospector through the same rock and measures it.

**The seats.** Three abreast in one wide cab (`PodRegistry`, the model's `seat_*` bones, [ADR 0127](../adr/0127-riders-sit-in-a-tub-on-seat-bones-and-the-prospectors-crew-sit-side-by-side.md)): the pilot on the left and the navigator on the right, as in a Prospector, and the operator between them, each 16 pixels, a rider's shoulders, apart. Seats are boarding order (`PodSeat`): the first aboard pilots, the second navigates, the third operates; when the pilot gets off, each moves up a seat. A rider steps out on its own side; the operator, on the middle line, on the left, as the Mole's pilot does.

**The operator seat.** It fires charges: [The charge launcher](#the-charge-launcher-923-a). Its panel (`OperatorHud`) stands where the navigator's sonar scope does and wears its look. The operator sees the scanner, as the navigator does, and none of the pilot's gauges or alarms. A rider may take the seat while it is free ([ADR 0260](../adr/0260-a-rider-may-take-the-operators-seat-while-it-is-free-and-no-pod-is-left-to-fly-itself.md)). The attack button sends its manipulator arm to what is on the hull ([Limpets](#limpets-and-the-operators-arm-921-a)).

**The wreck: a shrine in the Quiet.** One shrine in each world, and a wreck on it for each charter that has had none (below). `BadgerShrine.chunk(seed)` draws one chunk 96 to 192 blocks from the world's origin, at an angle the seed picks; the colony stands at the world spawn, near the origin, so the shrine is a walk across the Quiet's floor from the Conduit's shaft. The feature (`BadgerShrineFeature`) stands in layer 3's step 10 after the crate caves, where it sorts after every feature already there and so reseeds none of them (ADR 0015's amendment), and it runs after the fill, the lining and the growth, so it clears and builds on what they made; steps 0 to 4 run before them and step 9 is the surface's. It draws from the seed alone, never the decoration random, so a feature added later in the same step cannot move it. It writes only its own chunk, 3 blocks clear of its sides (ADR 0088). In the chunk's middle it clears an 8 by 8 floor, 7 rows high, and seals the shell round it:

| Part | Where | What it reads as |
|---|---|---|
| The wreck | the middle, a Badger at hull 0, unowned (the first is `BadgerWreck`'s, set when the chunk first loads, as the Prospector's are) | the pod its crew walked away from, grown over: the Quiet's grey, pale growth climbing from the ground, a few cold glints on its plates, no lamp lit, its rotor gone |
| Eight kneeling shapes | two to each side, bowed toward the wreck | never explained (LORE section 2: faith is quiet) |
| The offering | one block of Fermium ore set in the floor before the drill, once | the restore's catalyst, for the first crew there |
| Three prayer cards | against the pod's nose, beside the offering | one for each of the crew |
| Four glowcaps | at the clearing's corners | the shrine's only light, cold |

No giant fungus grows in the shrine's chunk (`GiantFungusFeature` skips it), so none is cut in half by the clearing.

**One for every charter (#2551).** A charter that has had no Badger finds one at the shrine, whatever another did before: when somebody of it comes within 128 blocks and none that belongs there lies anywhere, one is set, unseen, on the shrine's own floor, grown in and with the Hush asleep over it. It is the Hauler's rule and code (`LastingWreck`, [ADR 0279](../adr/0279-the-head-of-convoy-nine-and-the-lymphium-node-never-run-out.md#amended-2026-12-27-the-badgers-shrine-2551)), with its 20 minutes for a find that is towed off and left. A charter has had its Badger once one is registered to it, by a restore or a later start. From then on a loss is priced by its depth, scrapping it ends it, and the hangar restores no other: "You've had your Badger: get a lost one back by WRITE OFF".

By the time a second crew comes the shrine is what the first made of it. The strands went with the first wreck and come with the next. The kneeling shapes, cards and glowcaps are as they were left and the Fermium is gone. Where the floor was bored away under the wreck it is laid again, 4 by 4. Where the wreck stands, whatever the world makes there goes, by the kind of block: rock, ore, gas, lava and obsidian, a player's own stone or deepslate among it. A bridge of planks, brick or glass stays, and while somebody is due a Badger whoever stands there reads "Blocks in a Badger's place: clear them, then step away".

**Restoring it.** $8,000 and 1 Fermium (`HangarTuning.restoreCosts`), towed home and restored at the hangar console as any wreck ([ADR 0027](../adr/0027-a-chassis-is-an-entity-type-and-an-unowned-wreck-is-registered-when-restored.md)): it takes the charter's next serial, BADGER-0001 for the first. Fermium ($3,200) is the Quiet's own ore, so the restore is paid from the band the wreck is met in (`ObtainableItemsTest`). The shrine's offering is one, for the first crew; the repair station sells more at $4,500. $8,000 is about four and a half layer 2 runs of a Prospector with tier 3 parts ($1,728 net each), as the Prospector's $2,500 was five and a half of a Mole's. Parts then move onto it with Move Parts ([Moving parts to a bigger chassis](#moving-parts-to-a-bigger-chassis-1681-a)): the Prospector's go up, and the displaced stock parts go back. The hangar's price line now names all three restores.

**The look.** `tools/pod_concepts.py`'s `badger`: heavier and more like a locomotive than the Prospector (art direction, section 3). A long low hull on five-wheeled treads under fenders, an armoured prow ahead of the cab that carries the drill's yoke, so the drill leads the pod, one cab glazed across three seats with a pillar between each two, a hatch over each seat, an engine deck behind the cab with a tall stack and a short one, brow lamps on arms outboard of the cone, and the four cutters scaled to the 4-wide bore (`BADGER_SCALES`: each as long as the one-block lead allows, and as wide as leaves the pilot a view of the bore).

**Ladder.** The chassis is the mastery rung of the drill: a Badger's slab is wider and quicker than any part makes a Prospector's. The Prospector keeps a niche as the cheaper spare and the spotter.

**Trade-offs.** The restore's price and the trip down to the Quiet; a wider ring of lining per step; a wider bore that lava and gas find more often; and [the Hush](#the-hush-920-a) over the wreck.

**Knobs.** `Chassis.BADGER` (seats, cap, size), `BadgerTuning.drillTimeShare`, `HangarTuning.restoreCosts` ("badger"), `BadgerShrine` (`MIN_RADIUS`, `MAX_RADIUS`, the offering), the shrine's layout in `BadgerShrineFeature`, the look in `tools/pod_concepts.py` and `pod/badger.json`.

**Open questions.**
- No Note leads to the shrine yet: a lead (a Note of the crew's, or the transmission that "arrives here with nothing in it") is a later story beat. Until then the wreck locator is what finds it ([The wreck locator](#the-wreck-locator-1676-user-decision-and-a)).

## The Hauler and Convoy Nine (#2550, A)

**Problem.** The ladder of pods ended at the Badger. Layer 4 had ore and nothing to work toward, and the parts above tier 4 were on no pod.

**The chassis.** `Chassis.HAULER`: 3 seats, parts up to tier 5, 3.9 wide and 3.9 tall, so a 4 x 4 bore. It cannot be wider than the Badger, because the colony's doors are 4 x 4, so it is a row taller: 16 cells a sideways step against 12, and a hand lining ring of 80 bricks against 64. The slab, and so the ore of a shaft, is the Badger's. It takes the last size that fits through the town: the Crawler and the Behemoth can have no bigger bore until the town grows ([ADR 0043](../adr/0043-the-mole-is-tall-for-an-upright-pilot-and-the-ladder-is-the-bore-width.md)).

**The lean.** Ore weighs `HaulerTuning.oreWeightShare` (0.6) of what it would on another chassis with the same cargo bay. It is a multiplier on a stat of its own, `PodStats.oreWeightShare`, which the bay's tier sets first ([ADR 0010](../adr/0010-pod-stats-are-a-modifier-pipeline.md)). The lean is weight and not slots: in layer 4 every pod leaves on weight long before its hold is full, and half as many slots again moved nothing in the model. `HaulerChassisTest` weighs the same ore on both pods.

**The hull.** A Hauler has 1.55 times the hull of another pod with the same hull part (`HaulerTuning.hullTimes`). With the main parts alone the hull ends most dives in layer 4, long before the hold is heavy, so the lean gave a new Hauler nothing: it earned 3% less than the Badger it was bought with. At 1.4 times the haul paid, but its longer dives used up 11% more of the hull than a Badger's do. At 1.6 times the hull outlasts the dive and the tier 5 engine falls under the 5% each part has to add. At 1.55 it is within 2% of the Badger. The price is the repair: at $1 a hull point, a wreck with a tier 4 hull costs $2,170 to mend, and a Badger $1,400.

**What it is worth** (modelled, layer 4, by the [balance model](balance.md); `BalanceModelTest.aHaulerPaysFromTheDayItIsBought` holds both rows to 5%):

| Parts, at tier 4 | Badger, dollars a minute | Hauler |
|---|---|---|
| The main ones | 4,070 | 4,560 (+12%) |
| Every one | 4,660 | 5,220 (+12%) |

**Tier 5 (A).** It has a pod now, so each part has to pay for itself by 5% like the ones below. Two did not, and were raised: the tier 5 cargo bay bears 50% of the ore's weight (it was 40%), and the tier 5 engine lifts 4.4 times the stock one (it was 4). Tier 6's engine went up with it, and no chassis takes it. No price moved.

**In a small space.** It is as wide as the Badger, so it passes the hangar's hatch, and it opens an outpost's floor as the Badger does ([#2355](#a-badger-through-an-outpost-2355-a)). It takes the hall's fourth row too, where the lamps hung, so in a new outpost those hang a row higher. A hall built before hangs them higher itself, the first time a pad finds no spot there for a pod.

**Convoy Nine.** One line in each world, on the Drowned Road (`ConvoyNine`): the head 96 to 192 blocks from the world's origin and eleven drowned pods behind it, 7 to 18 blocks apart, traced along the noise that shapes the road, so the line bends as the road does. Two hundred seeds each give a whole line (`ConvoyNineTest`). The pods are blocks (`DrownedPodBlock`): a Prospector with no drill, for the Hauler bored for all of them, its lamps lit under the water and two of its crew at rest behind the glass. Nothing breaks one, by hand, drill or charge, and none gives anything. A click says that it is sealed from the inside.

**The head.** A clearing of still water eight blocks across with the Hauler in it, Captain Okoro's log (N16) before its nose. The hymn sheet (N17) lies in the water beside the first pod behind it ([the Notes of the deep](#the-notes-of-the-deep-and-hals-mole-2760-a)). The Hauler's lamps light the water there, and that light stays when it is gone. Its cab is empty, and nothing says why. There is always one for a charter that has had none, and a find that is towed off and left holds the next one up for 20 minutes, or, left within 128 blocks of the head, until somebody moves it ([ADR 0279](../adr/0279-the-head-of-convoy-nine-and-the-lymphium-node-never-run-out.md)).

**How a crew finds it.**

| With | What it gives |
|---|---|
| The navigator's ping, within 192 blocks across | The hymn, heard from the head's side, and a line with the metres and the compass point |
| No sonar, within 48 blocks | The hymn from the head itself, every 27 seconds or so |
| The wreck locator, 128 or 256 blocks | The Hauler, before anyone has been there |
| The eye | Two lamps on each pod |

**The Lymphium.** One node on the Basin's floor, in the column under the head, lit, on a mound in a clearing. Okoro's log draws a pencil path to it: straight down under the lead pod. Using it gives one Lymphium to a pack that holds none, until the charter has had its Hauler. In a world whose layer 4 exists already its floor, or the Hauler's room on the road, is made when somebody comes near and there is none. [The Undertow](#the-undertow-922-a) guards it: it gives none to a charter that has not driven the Undertow down yet. Once it has, a lost vial is fetched again with no fight.

**Restoring it.** $25,000 and 1 Lymphium, once; after that a loss is priced by its depth. That is 1.3 dives of a Badger with every part, and three times the Badger's price, as the Badger's was three times the Prospector's.

**A crew of one** can do all of it but ping: the locator or the ear finds the line, a Badger with a tow cable or a rescue tug with a full can brings the wreck home (up a shaft of the Badger's; its drift is a row too low for the wreck, which waits at the mouth until the crew sinks the drift's floor by a row), and the node is worked by hand, once the Undertow is down.

**The look.** `tools/pod_concepts.py`'s `hauler`: the Badger's cab further forward, and behind it a closed hold as wide as the hull that runs on over the cab's roof, with a hazard lip, two hatches and a stack at each rear corner. Its cutters are smaller than the Badger's. Its wreck is worn by still water, with every lamp lit. The drowned pods are `tools/convoy_models.py`'s.

**Trade-offs.** The restore's price, the trip to two places in the dark, a bigger ring of lining, a drill no faster than a Prospector's, and with every part fitted dives half as long again, so more harm a dive.

**Knobs.** `Chassis.HAULER`, `HaulerTuning`, `HangarTuning.restoreCosts` ("hauler"), `ConvoyNine` (radius, spacing), `WreckTuning` (`convoy...`), `UpgradeTuning`'s tier 5.

**Open questions.**
- Is an hour and a half of tier 5 parts in layer 4 too long, once layer 5 is there to go on to?
- Should Captain Okoro's fate be told, in layer 5 or below?

## The charge launcher (#923, A)

**Problem.** The Badger's third seat had nothing to work, and a pod could blast only under itself, on the face ahead or where a charge fell. A caved-in passage, a Densestone wall across a cavern or a drifter hanging in the way meant driving up to it or climbing out.

**What it does.** From the operator's seat a right click with an explosive in hand fires it along the operator's view (`ChargeLauncher`). It flies as a thrown thing does, sticks to the first floor or wall and is a loose charge from there ([Explosives without a resting pod](#explosives-without-a-resting-pod-dropped-in-flight-and-set-by-hand-1644-1656-a)): the same site, 2 second fuse, blast and cave-in as a dropped one, and the same things spared (the grained crust, lava, anything built). Ore in the blast is lost, as in every blast. Charges come from the operator's own pack at the store's prices.

**The aim.** The panel names the charge in hand and how many are in the pack, and says READY with the distance, RELOADING, or why the shot would be refused. A mark stands in the view where the charge would land. The server makes the same sum when the button is pressed, so what the panel says is what happens, and a refused shot keeps the charge. The one difference: the server also refuses a landing in a chunk that does not tick yet, which the panel cannot know. The launcher's reach lies inside the lowest simulation distance, so that is only a chunk still loading:

| The panel says | When | The cure, on the panel and in the bar |
|---|---|---|
| TOO CLOSE TO THE POD | the blast would reach the pod | aim farther off |
| WON'T STICK TO A ROOF | it would hit the underside of a block | a wall or a floor |
| NOTHING WITHIN 48 M (30 M from under water) | nothing to stick to within the launcher's reach | nearer rock |
| SOMEONE IS IN THE WAY | a crewmate, an animal or another pod is in the line of fire, and would turn the charge back | past them |
| THROWN BY HAND ONLY | a thrown charge is in hand | a flare, a decoy or an explosive |
| NO FLOOR WITHIN 48 M (30 M) | a flare or a decoy reaches no floor in reach | aim lower or nearer |
| NO DRY FOOTING THERE | a flare would land with no dry room to stand | open, dry floor |
| NO DENSESTONE THERE | a blasting or shaped charge at plain rock | dynamite |
| NO ROCK TO CLEAR | dynamite or plastic where no natural rock lies | natural rock only |
| LAVA BEHIND IT | a shaped charge whose run ends on lava | a blasting charge |

**It sees past the pod and holds still.** In the chase view the operator's camera stands over the pod, so the pod is not in front of the target. Where there is no room over it, under a low roof or in a bore, the camera goes to the launcher's sight, just past the hull along the view ([ADR 0169](../adr/0169-a-chase-view-with-no-room-behind-the-rider-goes-to-its-eyes-through-one-mixin.md)). The operator's view does not turn with the pod or settle behind it, as every other seat's does, and a shot does not carry the pod's speed. So a mark held while the pilot drives is where the charge lands.

**Near is the pilot's, far is the operator's.** A charge that would reach its own pod is refused, so the launcher does not replace the charge set under the pod. The same goes for a shot at a creature beside the pod, which would drop back into reach. A pod that moves into the blast after the shot is hit, but always keeps 1 hull: the blast of its own shot never wrecks a crew, though the gas of a drifter it pops can still drain what is left. Everyone aboard is told to get clear for as long as the pod is in reach.

**Against creatures (A).** A fired charge that strikes a creature takes 6 health from it: it pops a drifter (4) and ends a Retained (12) in two. It is then spent even where it finds nothing to clear, and the bar says what it hit and what stopped it, or a blasting charge over plain rock would be a round that costs nothing. And every charge's blast, at rest under a pod, dropped, set by hand, thrown or fired, now harms the creatures in its reach by the rule a hull has, 8 at the blast and less with distance. [Drifters](#drifters-and-the-alarm-973-a) had promised that since #973 and it was not so. The Retained do not feel a blast, by their own rule. A drifter popped raises the alarm, as any kill does.

**Alone, or two.** A lone pilot lands, takes the seat from the pod's screen, fires and takes the controls back. Alone at the launcher they keep the pod's gauges and alarms. Two players are a pilot and an operator, and they can change over in flight.

**Heard and seen from the seat.** A charge's blast carries 64 blocks, past the launcher's reach, and is no louder beside it than before.

**What it costs, and why it is no cheap drill.** A shot costs what the same charge costs dropped, and clears the same cells:

| Charge | Price | Clears into a floor | A block costs |
|---|---|---|---|
| Dynamite | $120 | 9 of natural rock (its cube's other rows are the air over the floor) | $13.33 |
| Plastic explosives | $400 | 50 of natural rock | $8.00 |
| Blasting charge | $60 | 16, only where Densestone lies among them | $3.75 |
| Shaped charge | $175 | up to 48, Densestone only | $3.65 at best |

The drill is far cheaper: a stock drill burns 0.066 litres a second, so a Badger's slab of 16 blocks that takes as long as 30 s costs 2 litres, $2 at the pump and $4 at an outpost, 12 to 25 cents a block. The cheapest shot at plain rock is 30 times that, and the two cheaper ones work only on Densestone, which the drill refuses. (Worked out from `PodTuning.Fuel` and the prices, not measured.) Every blast destroys the ore in it, so a shot gathers nothing: $0 of ore for a dollar of charge in every zone, where the balance model's dives bring home $0.60 (Prospector's Run) to $73 (the Topsoil Claims) for each dollar spent. What the launcher sells is reach.

**Under water** (#2469) a fired round, charge, flare or decoy, keeps 0.95 of its speed each tick, against a thrown one's 0.8, and carries about 30 blocks where a throw carries 9: layer 4 is flooded, and the seat has to work there. A shot from a submerged muzzle reaches 30 blocks, and the refusal names that figure; a dry muzzle's reaches 48 whatever water the shot then crosses. No current moves a fired round. The panel's sum is the flight's, through the surface both ways. A decoy rings where it lies under water; a flare would drown there and is refused. What a thrown thing does is unchanged.

**Knobs.** `LauncherTuning` (speed 2 blocks a tick, reach 48 blocks, in water 0.95 a tick and 30 blocks, reload 1.5 s, strike 6), `RepairTuning.creatureDamage` (8). **Tests:** `ChargeLauncherTest`, `OperatorLauncherClientTest`, `OperatorSeatClientTest`.

**Closed (#2469, A).** Water is kinder to a fired round than to a thrown one: it carries about 30 blocks, above.

## Limpets and the operator's arm (#921, A)

**Problem.** Layer 4 had water and pressure and nothing living in it, and the Badger's operator had one tool. CREATURES gives the layer the limpet: a stone-shelled thing of the Sleeper's that comes to a drill's heat, seals onto the hull where the cutter cannot reach it, and works at the seals. It is the first creature that needs the third seat, so the manipulator arm arrives with it.

**What a crew meets, in order.**

| When | What happens | What they see and hear |
|---|---|---|
| After 8 s of drilling under water in layer 4 | A drill draws one: 1.2 a minute of drilling in the Seep, 1.5 in the Drowned Road, 1.8 in Black Water, 2.2 in the Basin | nothing yet |
| It stirs, 3 s | A lump of the rock 8 to 16 blocks off, with a way through the water to the drill, lifts and shows a pale rim | stone grinding, and "Stone stirs near. Stop drilling 10 s and it gives up." |
| It swims, 3 blocks a second | Its foot comes first. If the drill is quiet for a second it hangs where it is, and after 10 s it gives up | the lit rim in the dark; the navigator's ping reads it as something that moved |
| It seals on, on the back, a side or the roof, wherever open water lies beside the hull | No cost | three knocks through the hull for everyone aboard; the readout "LIMPETS 1: SEAL CRACKS IN 30 S" with the nearest cure and its keys under it; the first time ever a chat line with all of them, and the handbook page |
| 30 s later (60 s for a crew's first) | The seal under it cracks | the knock again; "SEAL CRACKED: CAB LEAKS", the cab's own air line, and "HULL EATEN IN 30 S", or the next crack where that is sooner |
| 30 s after the seals first fall short of the depth | The water presses in: 1.5 hull a second for each crack that leaves them short | the knock, and "LIMPETS 1: WATER EATS THE HULL" |
| The last one goes | A crack goes with its limpet | "The limpet is off. The seals hold again." |

The action bar lies over the pod's readout, so a rider who sees the readout gets the settling, the cracks, the count and the pressing from the readout and the knock alone, and the other seats get them in the bar.

**One rule for the leak.** A crack takes one level off the pressure the hull's seals hold (`PodSeals.seal`), and the leak, its air and its cues are the cab's own ([The pod under water](#the-pod-under-water-2163-a)). So a better hull has cracks to spare. Layer 4 asks pressure 3:

| Hull | Its seals hold | In layer 4 with no limpet | Cracks before it leaks |
|---|---|---|---|
| stock to tier 2 | 2 | leaks already, for the depth | it leaks as before, and each crack costs hull |
| tiers 3 and 4 | 3 | sealed | the first |
| tier 5 | 4 | sealed | the second |
| tier 6 | 5 | sealed | the third |

No chassis built takes a hull past tier 4, so today the first crack always leaks there; `LimpetTest` tries a seal to spare in layer 3, which asks less. Only cracks that leave the seals short cost hull, and the 30 s run from when they first do, so a second crack on such a hull gives them too. Coolant and the heat shield answer lava and do nothing here.

**Off again.** The readout names the way nearest to hand.

- **The operator's arm.** From the Badger's operator's seat the attack button sends it: 1 s to the limpet that has been on longest, 2 s until it can go again, at no cost. While there is one on the hull the operator's panel is the arm's: how many, the seconds to the next crack, which side the arm takes next, the button, and the corners of a box round it. With none, the panel and the button are as they were.
- **Stop drilling** while one is still on its way: after 10 s it gives up. That works in every zone, with any pod.
- **A hand on foot** has one off the hull in one pull. None settles but where open water lies beside the hull: in a bore that is the roof, where the pilot climbs out onto it. It keeps its spot, so a pod that bores on with one on its side or back shuts it in between the hull and the rock, where no hand gets at it. Then the gauges say "NO ROOM TO PULL IT: BACK OUT" in place of "GET OUT AND PULL", until the pod is out in the open again. A pod with no power can neither sprint nor climb, so it is told to pull where a hand has room and "NO ROOM TO PULL IT: REFUEL" where none has. A stock suit has 39 s there. From a seat it is out of reach.
- **Leave the water,** and all of them let go after 3 s. Water never rises in layer 4, but it runs down a bore, so a pod's shaft is dry only down to the first cavern it opened. Measured in 80 bores through real terrain (`CaveSurvey.air`), for a stock engine, unladen, at 7 blocks a second:

| Zone | Rows of a bore that are wet | Rows up to dry air (10th, 50th, 90th of 100) | Climb |
|---|---|---|---|
| The Seep | 77% | 5, 25, 45 | 1, 4, 6 s |
| The Drowned Road | all | 56, 81, 107 | 8, 12, 15 s |
| Black Water | all | 120, 145, 171 | 17, 21, 24 s |
| The Basin | all | 184, 208, 232 | 26, 30, 33 s |

  So the readout names it only where open water leads straight up to air within 48 rows, and how far that is. Elsewhere it says to get out and pull.
- **A hot hull.** With a radiator fitted, a sprint runs the engine's heat out through the plates and all of them let go: after 8, 6, 5, 4 and 3 s for tiers 1 to 5. The stock radiator cannot. It burns what a sprint burns and nothing more. In a bore as wide as itself a pod cannot sprint: there the same keys race the engine with the drill off, for the same fuel (`PodSprint.races`): at the rock's face the pod is held, partway along a sideways tunnel it drives on at its cruise.

**On foot.** One on its way to a pod turns to a person in the water within 5 blocks, and a block dug by hand under water counts as 2 s of drilling. It sits on the front of the suit, where they can look down at it. After 4 s it cracks the suit's seal and the suit drains twice as fast; the gauge says why. Three pulls of their own hand, by the attack or the use button, have it off, one of a crewmate's, or leaving the water, or getting into a pod.

**The ladder.** By hand: stop the drill, climb out, or get out and pull. A part: the radiator, and the hull's better seals. Mastery: a crew with an operator goes on drilling.

**What it is not.** No kill: a hit on its way makes it shut and sink, so it raises no alarm, pays nothing and drops nothing. A blast shuts one on its way as a hit does; neither it nor a launched charge moves one that is sealed on, and the hull pays only what the charge costs it anyway. It never touches the fuel, the cargo or a block. A parked pod with nobody aboard is as its crew left it, for however long, and a wreck has none. Nothing comes on Peaceful or with `spawn_mobs` off.

**What it costs the server.** Each pod and each digger counts its own drilling, and a roll falls once in 5 s of it, so nothing runs for a pod that waits. When a roll comes up, the water is followed out from the drill once, each cell of it at most, to 16 blocks: 3 to 4 ms measured in a cavern of some 5,000 cells once the server is warm, and at most 17,000 cells in open water. That also keeps one from starting in water behind the rock, from which it could never arrive. One comes to a pod at a time, at most three sit on a hull, and at most 6 are on their way within 48 blocks, whoever drew them.

**State.** What is on a hull is `PodLimpets`, on the pod: saved, crossing a breach with it, gone with a pod that is given up. What is on a suit is `SuitLimpet`, on the player: saved, not kept across a death. The creature on the hull is only their body, and is made again where it is missing. How the arm swings is not saved.

**The look.** A ridged cone, which reads as a lump of the rock until it moves: the user's pick on [#921](https://github.com/pkeppeler/deepcharter/issues/921), out of three. `tools/limpet.py` writes it.

**What they cost a dive.** The balance model meets them (`Hazards.limpets`, `BalanceModelTest`). Its best pod drills for about half a minute of a dive in layer 4, so the first numbers, 20 s of grace and one every two minutes, would have let nearly every dive pass with none. With these a dive draws 0.5 of them in the Seep and 0.75 to 0.92 below it, rolled as the game rolls. The model has each waited out with no radiator, and sprinted off with one, so it costs time and a little fuel, and no hull:

| One player, best main parts | Before | With limpets | Pay a minute |
|---|---|---|---|
| No radiator: they stop the drill 10 s for each | 167 to 184 s a dive, $10,500 to $19,200 | 3.0 to 3.9 s more, less than $1 | 1.8 to 2.1% less |
| Radiator tier 2 | 194 to 211 s, $13,400 to $26,200 | 2.4 to 3.7 s more, $1 | 1.2 to 1.7% less |
| Radiator tier 4 | 217 to 276 s, $16,100 to $36,700 | 2.0 to 3.6 s more, $1 | 0.9 to 1.3% less |

Everything of layer 4 is bought a minute later at most: after 359 minutes for one player, not 358, and after 359 with or without them for a crew of four with a pod each. A crew of a Badger with an operator pays less than that, a second of the arm for each, which the model does not count. The averages hide that nine dives in ten turn back early there: a dive in the Basin that goes its whole length meets 0.92 of them and gives 10 s for each, about 5% of its time. Only a pod that bores without a pause pays more, 22 s of waiting for each minute of drilling in the Basin, and no dive of the model does that.

**Left alone.** On a stock Mole, the weakest pod there is, `LimpetTest` measures 124 s from the knock to the wreck with one limpet and 80 s with three that knock at once, 30 s more for a crew's first. The gauges name a cure from the knock on, so all of it is left to act in. That Mole's cab leaks at this depth with no limpet too, so its crew has its own air to think of first.

**Two pods.** A limpet goes for the pod whose drill drew it, and only to a person in the water within 5 blocks instead. A pod with nobody in it draws none and gets none, even when it is the nearer.

**Decisions (A).**
- The arm takes the limpet that has been on longest and needs no aim. From the chase view a limpet is behind the pod's own hull as often as not, so an aim would ask for a camera and not a decision. The operator's choice is the seat, the moment and the order against a shot.
- The panel is the arm's while there is something on the hull, even with a charge in hand. The use button still fires it.
- They come to drilling alone.
- **None near the convoy's wrecks or Hal's Mole (#2785).** No limpet is set out on rock, and none takes hold of a hull or a suit, within 36 blocks across of a wreck of Convoy Nine, at any height of the Drowned Road (`LimpetTuning.convoyBlocks`). 36 blocks is where the Road's water fog ends, so no limpet comes where one view holds it and a wreck's lamps. None is sent to a drill or a digger that near, so none is heard to stir that cannot arrive. One on its way shuts and sinks when its mark comes that near, and turns to no swimmer there. One already on a hull keeps its hold when the pod drives up. The same holds round Hal's Mole (#2760), in Black Water.
- A limpet does not raise the Sleeper's alarm. Nothing kills one, and the alarm is for killing.

**Knobs.** `LimpetTuning` (when they come), `PodLimpetTuning` (what they do to a hull, the hot hull, the arm), `SuitLimpetTuning`. **Tests:** `LimpetTest`, `LimpetClientTest`, `tools/tests/test_limpet.py`.

**Open questions.** Whether a sprint should heat a hull at all with the stock radiator, slowly.

## The Undertow (#922, A)

**Problem.** Layer 4 had three crew seats and nothing that needed all three. CREATURES section 6 sets the Basin's boss there: a shape as wide as the cavern, seen only on sonar, that drags pods with its current and coils round them. It is the first fight for a whole crew, and it has to be one that a lone pilot can win as well.

**What it is.** A line of 25 points, 60 blocks long, on the server and nowhere else: no entity, no blocks and nothing drawn in the world, as [ADR 0262](../adr/0262-the-hush-is-a-height-both-sides-compute-with-no-entity-and-no-blocks.md) decides for the Hush. What a player has of it is the navigator's scope, the silt that goes with its water, its sounds and one line on the gauges.

**It breathes.** One pass takes about 25 seconds, and goes on until it is driven down:

| It | For | What happens | What the pod's gauges say |
|---|---|---|---|
| stirs | 10 s, on waking and when a crew comes back | nothing | UNDERTOW IN 8 S: GET BEHIND ROCK |
| circles | 8 s | it swims round the crew, about 20 blocks off, and slides off any charge | nothing |
| lies still | 3 s | it lies down on the floor, 12 blocks or more from any pod, and the silt drifts toward it | IT PULLS IN 3 S: GET BEHIND ROCK |
| draws | 10 s | the water carries every pod with open water between it and the mouth, at 1.8 blocks a second, within 26 blocks | IT PULLS: SPRINT AWAY, with its keys |
| coils | until cut | a pod that reached its mouth is held; after 3 s it loses 2.5% of its hull a second | COILED, CRUSH IN 3 S: HOLD (the drill key), then CUT THE COILS, 2 LEFT |
| thrashes | 3 s and 1.5 s | a charge has hurt it: a warning, then the water throws pods outward at 9 blocks a second | THROWN IN 3 S: GET BEHIND ROCK |

In water a pod cruises at 2.4 blocks a second and sprints at 4.8, so hands off is a coil within 10 seconds, driving away wins slowly and a sprint wins fast.

**Two rules answer all of it.** Rock between a pod and its mouth keeps the water off: a pillar, or the pod's own bore. And a drill that bites rock holds the pod fast. A pod whose middle is out of the water, as in a dry hole of the floor, feels nothing at all. The gauges say HELD FAST: THE WATER GOES BY behind rock and at the drill, and the silt goes by too, so that a pilot who did as told still sees where it lies. A hollow that the pod can see out of, such as a charge's own crater, is no shelter: the water lifts it over the lip. A pod down its bore is no shelter for another in the open beside it: though the Undertow swims round the first, under the floor there, it lies down over the floor and draws the second. While rock hides every pod it only circles, and says so: "Rock hides you, so it circles. Open water brings it in."

**It gives up a pod it hunts in vain.** After 13 seconds of circling and drawing in which its water has carried no pod (`vainTicks`), it turns to another that its water can reach: from a pod behind rock, one held by its drill, even in the open, or one that slips behind rock at each draw. A pod in its reach keeps its turn until it has lain down to draw it once, or has looked from all round it (about 38 seconds): it may see that pod from one side only. The crew it turns to is told "It turns from another pod to you. Get behind rock.", and it circles them for the usual 8 seconds before it draws. Then it takes a pod it has not passed over yet, else the one it passed over the longest ago, and never one out of its reach. A pull starts the count anew but does not change whom it hunts, so among three pods or more one that is pulled now and then can keep it by one that hides. A pod whose crew leaves it gives up its turn; no line is said. With no other pod in reach it turns to none: a lone pilot in a bore stays safe. In a flooded hall, a pod in the open beside one hunted in vain was first pulled 12 to 35 seconds after it came, by the way the creature happened to face.

**Blows.** What drives it down is a blow, and there are two:
- **A charge that bursts within 5 blocks of its body while it lies still,** of any kind and from anyone. One that bursts by it as it swims does nothing, and the crew is told to wait. One that bursts within 26 blocks of any part of its body, but not within 5, is said to be too far from it. It then throws the water, so each hit asks the pilot to brace. Thrown more than 4 blocks into rock, a pod loses up to 8% of its hull; after a shorter run nothing.
- **A pod that cuts itself out.** Three coils, 1.5 seconds of the drill key and 0.2 L each.

It takes 6 blows with one pod there and 3 more for each pod beyond, counted to 8.

**The seats.**
- **Pilot:** reads the silt and the marks, keeps rock between, holds the drill key in a coil.
- **Navigator:** a ping shows the body, with the last ping's outline faint behind it, so that two pings tell which way it goes. While it lies still, brackets beat round its mouth, and the one echo it gives is on the floor under it: a flat shot at the mouth itself flies past, one at the mark lands there.
- **Operator:** fires at the mark. A charge bursts where it lands, so it lies on the floor when it can be hit. In a coil the arm takes one coil off.
- **Alone,** in any pod whose hull holds the Basin's water (tier 3, from a Prospector up; below that the cab leaks there, Undertow or not): nobody pings, and nobody needs to. The silt shows where it lies. A lone pilot lets it coil and cuts out, or sets off a charge as the water brings them near.

**No cheap way out.** A coiled pod that is dry, switched off or left goes on being crushed for 6 seconds, longer than the 4.5 that cutting takes, and its release is no blow. Before a coil such a pod is dead to it: it draws and coils only a working pod with a player minding it. A person on foot is carried by the water and never coiled or hurt. A lone pilot who logs off in its coils does go free. That gains them nothing: the count of blows stays as it was, and it warns again when they are back.

**One danger at a time.** While it is awake no limpet comes to a drill in its waters, and one on the hull waits: the panels then say LIMPETS 2: THEY HOLD STILL, with no count and no cure.

**Who is told what.** Everyone reads once: "The Undertow wakes. It guards what lies here. You need not fight it: rock stops its pull. To drive it down, set dynamite or plastic explosives where the silt goes, or drill its coils. Blows needed: 6". They read it at the waking, or at the first warning or draw they are in, so a late joiner, a second crew and one that is back after a restart get it too. After that each waking says how many blows are left. A pilot who reads the gauges gets all its lines in the chat, which keeps the count of blows while the action bar has their own charge's countdown; everyone else gets them on the action bar, but for the node's refusal, which goes to chat.

**What a listener hears.** Its head while it swims, as UNDERTOW with a fossil sensor. Once it lies still there is nothing to hear: then it takes a ping. A mark on its body is called UNDERTOW, not MOVED, for as long as the last ping shows it there.

**Losing.** A pod it crushes is a wreck where it lay, by the rules every wreck follows ([ADR 0250](../adr/0250-a-lost-pod-is-priced-by-the-depth-it-was-lost-at.md)). It does not feel a wreck. The count of blows is saved. A minute after the last of the crew has gone it sleeps, and nothing wakes it again but a hand on the Lymphium or another charter's first drilling of the crust, so a tug or a tower goes in and brings the wreck out in peace. The wreck report in the chat, which every loss sends, names both ways home.

**A tower and its tow.** It carries and coils the tower. What hangs on the cable follows on the line and is not taken itself.

**What wakes it.**
- **The Lymphium.** Whoever reaches for it before their charter has driven the Undertow down is refused, told why, and wakes it (`Undertow.guards`, which the node asks last, so nobody wakes it for a vial they could not have had). The refusal comes in the chat, since the action bar has the warning of what they woke. It says what hull the fight takes, and is not said again for 3 seconds however often they press. Once a crew has driven it down they may take a vial, give it away and take another: that is help between crews, and it stays. It gates the ladder, not the descent.
- **The breach.** A charter's first drilling of the Basin's crust wakes it, once ever. The bore shelters the pod, so it can always cross. It has no fixed place: any column of the floor will do.
- No pod can bore the Basin's crust before a layer is built under it, so until then only the Lymphium wakes it.
- Where it is awake within 144 blocks no second one wakes: it is one creature. Whoever reaches for the Lymphium then is told how far off it is awake and which way. While one is going down they are told so, and the next to ask wakes it.
- With nobody of a crew within 72 blocks in the Basin for a minute it sleeps, as far down as it was.

**Once for a charter.** How far down it is, is saved for each charter (`UndertowData`), and so are the lairs in which it is awake. A crew that dies, leaves or stops the server finds both as they were, and is warned for 10 seconds before it does anything. Where two crews meet in one lair, a blow counts for each charter that is not done with it, on its own count, and it goes down when the last of them is done. A crew that is done with it is still carried and coiled there: that is co-op.

**Without a charter** nobody can take what it guards, so it does not wake for them, and whoever helps to drive it down is told to sign on.

**Decoys.** It hunts by noise: while it circles, a decoy that sounds draws it off the pods, and it lies round the decoy, still, for 8 seconds, then smothers it.

**Measured** (`UndertowTest`): a tick of its draw costs the server 10 to 55 microseconds with one pod and 18 to 72 with four, over several runs, of the tick's 50,000. A pod whose pilot only starts to cut as the crush begins keeps over 85% of its hull. Three whole fights in a flooded hall:

| Who | How | Took | Coiled | Hull left |
|---|---|---|---|---|
| three seats, each played by a robot's rule | 18 blasts placed at the marks | 110 s | never | all of it |
| one pilot, and the drill key when they were too slow | 6 to 10 sticks of dynamite ($720 to $1,200), set off as the water brings them near | 120 to 160 s | at most once | 88 to 100% |
| one pilot | the drill key alone | 110 to 155 s | 6 times | 70% |

The hall is flat, and a robot's rule never misreads a mark. Its blasts are set off at the mark with no launcher, range or flight, and its pilot does not steer, so that run shows that the marks are enough, not that robots do worse than people. One test fires the real launcher from the operator's seat, for one blow. A crew in the real Basin takes longer.

**In the balance model** a Hauler's restore costs 8 sticks of dynamite ($960) over its $25,000: what a lone pilot who wins with charges uses, between the 6 and 10 measured. The drill key wins for nothing but hull and time, so it is the dearer way.

**Knobs.** `UndertowTuning`; the look in `theme/undertow.json` and `tools/undertow.py`; the sounds in `tools/sounds/recipes.py` (`undertow_*`).

**Decisions (A).**
- The breach wakes it once ever, not on every crossing, so it is no toll on the way down.
- It lies still while it draws. A moving target nobody can see would be luck; a still one makes the navigator's mark true.
- The silt shows at every particle setting, Minimal too: for a lone pilot it is the only thing that says where it lies.
- Where a weak console has lost its warning plate that deep ([HUD signal decay](#hud-signal-decay-502-a)), the action bar says what the plate would.

## Listeners, the burst and the Echoes (#928, A)

**Problem.** The Lattice pays best where it is loudest, and nothing heard it. CREATURES gives it the Listener: a crystal cluster among crystal clusters, blind, that comes to what rings. It asks the opposite of the Undertow: there a pod must not stop, here a crew has to know when to be quiet.

**One rule: it goes to a place, not to a person.** Whatever rings leaves a ring: a place, a reach and an end. A Listener that has a way to the place comes to it and cuts what it touches there. So quiet holds it, leaving the place beats it, and a noise thrown elsewhere leads it off.

| What rings | Heard | For |
|---|---|---|
| A drill in crystal | 40 blocks | while it cuts, and 1 s after |
| The same with a damped head | 12 | the same |
| A drill in any other rock | 8 | the same |
| A ping, a sonar burst | 48 | 4 s |
| A charge | 48 | 4 s |
| Crystal broken by hand | 16 | 2 s |
| A decoy, thrown or fired | as far as it pulls | as long as it calls |
| An outpost's running machine that no wall muffles | 24 | while it runs |

One piece of crystal broken by hand wakes one and does not bring it: the ring is over before it has lifted itself. Who goes on breaking has it there.

Only what a crew does rings: a pocket of gas does not, for nobody picks one, and a damped head would be no answer to it. The first run of crystal under a drill after the crossing goes unheard, until 10 s have passed without any, so nobody's first bite wakes one.

**Heard over the drill.** Most of them wake to the pod's own drill, so what warns of one has to be louder. As played, against the loudest drill loop (-17.5 LUFS over 0.4 s): the waking tone is -15.8 at 20 blocks and the steps -16.2, both in a band where the drill has 7 LU less; its cut on the roof is -13.7. None is over the hull alarm (`ListenerHeardTest` in `tools/tests/test_soundgen.py`).

**What a crew meets, in order.**

| When | What happens | What they see and hear |
|---|---|---|
| Before | It stands beside a geode or a vein, still | a cluster like the others; on the sonar, ore |
| Something rings in its reach | It lifts on its legs: 3 s, which nothing shortens | its own tone from its own place, a blue nerve lit through it, and a line that names the cause: drill, ping, charge or hand |
| It walks, 3 blocks a second | To the ring, by a way it can walk. It drops down a shaft without harm and climbs nothing | a ringing step from where it is; on the sonar, something that moved |
| It is there | It raises a blade for 1 s, then cuts: 70 hull, or 5 health (2.5 hearts), every 2 s. A cut shoves nobody | the raise, then "It cuts the hull. Go quiet, or fly off." |
| Quiet | It stands where it is, in mid step or mid cut | the tone stops |
| 10 s of quiet | It walks home deaf, and hears nothing for a minute once there. With no way home it falls to dust | the notes it woke with, falling, heard 56 blocks off, and a line: it gives up and goes |

At most two are awake for each crewed pod within 64 blocks of the ring, three under the alarm, and a ring wakes one in 3 s. Two at a full Badger's 1,400 hull need 20 s, and the first cut comes no sooner than 4 s after the line.

**In a pod's own shaft.** A Mole's shaft is 3 wide and a Badger's 4. A Listener that hears the drill drops down it, lands on the roof and cuts there. It is never in the way: a pod passes one that is awake, frozen or stunned, so the pilot climbs out through it. On foot it can be walked away from (a person walks 4.3 blocks a second) or stood out.

**Answers.**

- **Quiet.** Free, always there, and costs 10 s.
- **Listening.** The geophone names its steps and does not ring.
- **A decoy,** thrown or fired, leads all of them to itself.
- **The damped drill head,** a part: crystal rings to 12 blocks instead of 40 and takes 1.5 times as long to drill. Other rock is cut as before. Slower where the money is, so a sidegrade.
- **The sonar burst,** a part: the navigator holds the ping key for 1 s. Listeners within 24 blocks in the water, the air or behind rock stand stunned for 5 s, shaking and with their light out, and the navigator reads whether it held any. It takes 2 L and 30 s to charge. One on its way home goes on when it is let go, as deaf as before. It is a ping and more: Listeners from 24 to 48 blocks come to it, and whatever else hears a ping comes from 64.
- **A charge** breaks one, and nothing else does. That raises the alarm the drifters have ([The Hush](#the-hush-920-a)): for its time Listeners hear half as far again and one more wakes.

**Where they stand.** The world's seed and a cell of 32 blocks give each place, on a floor within 3 blocks of crystal: most in the Geode Fields, few in the other two zones and none in the Halls' clearings. None stands within 6 blocks of what somebody built, within 48 of a crew's landing, or appears in sight. Only the landings are saved (`ListenerLandings`): a crew that comes back finds the same ones. The place of one that broke stays empty for 10 minutes. It drops nothing and pays nothing.

**How often.** Measured (`ListenerStandsTest`, on 2026-12-27): 32 minutes a zone of a Hauler that digs shaft after shaft and falls silent for each one that wakes. The counts are small, so read them as "about". The column with a damped head is from before the last change to where they stand.

| Zone | One wakes every | With a damped head | Share of the drilling that is in crystal |
|---|---|---|---|
| Geode Fields | 4 min (8) | 32 min (1) | 16% |
| Singing Halls | 16 min (2) | never (0) | 45% |
| Switchboard | 16 min (2) | 16 min (2) | 11% |

Cells of 40 blocks with 4, 3 and 3 at most in 64 were tried on the same walk: one in 8 minutes (4), in 32 (1) and in 16 (2). The aim is one in 4 to 6 minutes in the Geode Fields, so the cells stay at 32 and the most at 12, 4 and 4.

To a dive that is 1 to 3 seconds of quiet, under 2% of what it pays. The balance model names both parts as stated, not measured, as it does lights and scanners (the user's decision of 2026-12-27): its pilot flies alone and waits every Listener out, so it has no use for a quieter drill or a burst.

**Outposts.** The Lattice's outposts are heard as those of layer 3 are: only a running machine that no felt, damped crystal or rated shell muffles. A visit follows the same warnings, and none comes without them. **Damped crystal** is the layer's own damping block, made of felt and Lattice crystal: it muffles as felt does, a pod passes it, and it is rated for the Lattice, so shell and curtain are one block.

**Echoes.** One ping in four, and never two within 2 minutes, shows one to three contacts that moved where nothing is, at places where something once did. They are on the ping alone. The geophone hears nothing there and the next ping shows nothing, which is how to tell. They never act, never draw a wreck's mark or a waypoint, and nothing in the game explains them. When the first ones vanish the navigator reads once: "Ping twice before you trust one."

**What it costs the server.** One that stands takes a full tick in ten and is asked once a second what rings, and not at all while nothing does. Measured with a crew in the Geode Fields: 1.20 ms a tick alone, 1.30 among the 10 Listeners that stood there, 1.73 among as many Drifters.

**What it is not.** It breaks no block, takes no cargo and no fuel, and does not come on Peaceful or with `spawn_mobs` off. A pod with nobody aboard rings nothing. The boss (#929) is not here: `Rings` is what it can listen to.

**The look.** A cluster of Lattice crystal that lifts itself on four legs. `tools/listener.py` writes it. The user picked it on 2026-12-27 over a tuning fork and a geode on legs.

**Knobs.** `ListenerTuning` (what rings, what one does, where they stand), `DampedHead`, `SonarBurstTuning`, `Echoes`, and the outposts' rate in `SettlingTuning`. **Tests:** `ListenerTest`, `ListenerStandsTest`, `OutpostNoiseTest`, `SonarHudClientTest`, `tools/tests/test_listener.py`.

## Flare and decoy rounds (#2469, A)

**Problem.** The launcher cleared rock and hurt what it struck, and did nothing about what a charge is the wrong answer to: the Retained and the Tallies, which want the dark, and what comes to the drill.

**What it does.** From the operator's seat a right click with a flare or a decoy in hand fires it (`ChargeLauncher`). The rounds are the thrown items at the thrown prices ($12, $25): no new item, recipe or price, so the balance model reads the same. From the muzzle on it is the thrown one (`ThrownKitEntity`): it lands on the top face of a block, a wall, a roof or anyone in its way turns it back and it drops, and it lights or rings for the thrown time with the thrown reach. So everything that reacts to a thrown one reacts to a fired one, through `DrawSources` and the flare's block light, and a creature added later needs no launcher code.

| Family | Flare round | Decoy round |
|---|---|---|
| Moloch's: the Retained, Tallies | none takes hold of a pod or person within 10 blocks of it; it frees no one already held | nothing: they want the dark |
| The Sleeper's: drifters | nothing | they head for it instead of the drill, within 40 blocks |
| The Sleeper's: the Hush | the shot itself is a report it hears | the shot, then the decoy: it comes down on the noise |

**The aim.** The panel names what is loaded and what it does where it lands (NO GRABS IN 10 M, LURES 40 M), the distance to the landing with the turns counted, and how long it burns or rings. A shot that would be wasted is refused and keeps the round: no floor within the launcher's 48 blocks, or a flare with no dry footing. A decoy rings under water. There is no blast, so nothing is too close, and a flare at the pod's own feet is a fair shot.

**Against a tower.** A tower turns Moloch's things away; a flare only means that none takes a new hold near it, and frees nobody already held. The difference is what a tower is for.

**Under water** the refusals for reach say that the water cut it.

**Your own pod.** A fired flare or decoy never strikes the pod that fired it, so a round turned back by a wall beside the pod still lands on the mark. The Retained and the Tallies test the light at the pod, so the panel says whether a flare's landing COVERS POD or leaves the POD OUTSIDE its 10 blocks. That is a warning, never a refusal: a far flare can cover a friend on foot.

**A chunk still loading** takes no shot; only the server knows it, and says so.

**The reload** is the launcher's: one shot of anything holds up everything it takes for 1.5 s.

**A choice made (A).** A thrown charge stays a thing for the hand: the launcher's explosives already do its work, and a third kind of charge in the seat would only be a worse blasting charge.

**Tests:** `LauncherRoundsTest`, `OperatorLauncherClientTest`.

## The upgrade terminal's tier rules (#1672, #1610, #1661, user decisions and A)

**Problem.** Three playtest findings at the friends server (2026-11-27). Two Moles carried tier 3 engines that did nothing: the terminal sold a tier above the chassis cap and applied it capped, so the money bought nothing. A player skipped from tier 1 to tier 3 on a track with nothing between. And every purchase dropped the part it replaced as an item, a free spare nobody asked for.

**The rules** (`TierRefusal.of`, which the server decides by and the screen draws by):
- **No tier above the cap** (#1672, user decision 2026-11-27: refuse, not confirm). The terminal refuses a tier above the parked pod's chassis cap, and the line names the cap and the smallest shipped chassis that takes the tier ("This pod takes up to tier 2: tier 3 needs a Prospector"), or says no chassis takes it yet. The row on the screen says the same (TIER 3  NEEDS A PROSPECTOR) and cannot be pressed.
- **Tiers in order** (#1610). Tier N of a track is sold only to a pod with the charter's tier N-1 of that track fitted, for every track. Tier 2 waits for the crafted tier 1, as the scanner's always did. The refusal names the tier to buy first, or the unit to craft for tier 2; the screen marks the row LOCKED with the same reason. A void part of another charter counts as nothing.
- **Trade-in** (#1661, user decisions 2026-11-27 and 2026-11-28). A bought tier uses up the part it replaces: nothing drops or comes back. The terminal takes a quarter of the old part's price off the new one (`UpgradeTuning.tradeInShare`), tier 1 included since it is sold (#2195). The row says what it trades in and the credit (BUY TIER 2  $450  TRADES IN T1 (-$50)), shortened to fit, and its tooltip always gives the list price, the credit and what is paid. An engine row keeps its lift while any wording leaves it room; on the smallest GUI the lift moves to the tooltip. The order rule means a purchase only ever replaces the charter's own tier below.

**Calls made here (A).**
- The crafted tier 1's worth is the price it had before it was crafted, which its recipe is tuned to: $200 for most tracks, $500 the radiator and liner, $125 the lights, $100 the hopper, $400 the sounder, $750 the heat shield, and $200 the wreck locator (crafted from the bootstrap's metal like the scanner). `FirstTierPartsCostTest` reads the same table, so there is one.
- Tier 1 with no pod parked now answers "park a pod" before "crafted, not sold": the rule needs the pod's part.
- Fitting a crafted unit by hand already refuses a pod that holds the charter's part of the track. The one part a unit can replace is a void part of another charter, and that still drops: it is the other charter's property, not the fitter's to trade in.
- Moving parts between pods stays possible with Move Parts at the hangar (#1681): a swap, not a trade-in. A part over a pod's cap can still reach it that way (a swap back to the Mole), so the cap marking stays: the pod screen's tooltip names the tier fitted and the tier it works at, and a capped engine says what it lifts in this pod, since the part's own "Lifts" line is its full tier's.
- `ComponentTrack.needsFirstTier` is gone: it was the scanner's exception and is now every track's rule.

**Trade-offs.** A charter must climb each ladder rung by rung, so a big account buys reach only as fast as it can afford each step, and the steps below are spent. The trade-in softens that by a quarter. A Mole can no longer bank parts for a future Prospector at the terminal; the Prospector buys its own tier 3s.

**Economy impact.** **Harder** on the dollars for a charter that skipped units or tiers: tier 2 now needs every unit crafted (the units cost crates and ore, `FirstTierPartsCostTest`), and a pod pays each rung below the one it wants. **Easier** for a charter that climbs in order: each rung costs a quarter of the rung below's worth less (tier 2 $450 over a $200 unit, tier 3 $1,125 over tier 2, tier 4 $4,688 over tier 3). `EconomyAffordabilityTest` prices each tier from the list and is unchanged: its bands are upper bounds on runs to afford a tier, which a lower price only meets sooner. Unpacked and early-game columns are unchanged: no part is needed to start, and the first purchases are tier 2s over crafted units, $25 to $187 under list.

**Knobs.** `UpgradeTuning.tradeInShare` (0.25), `UpgradeTuning.craftedWorth`; `TierRefusal.of` (the rules). Guards: `UpgradeTerminalTest` (the refusals and their lines, the in-order ladder on a Prospector, the trade-in price and no drop), `UpgradeTerminalClientTest` (the rows), `PodScreenTest` (the capped tooltip).

**Open questions.**
- The tooltip is the one place the list price shows when a row is short. If players miss it, a second line under the tiers could name it for the chosen row.

## The wreck locator (#1676, user decision and A)

**Problem.** A wreck could be found only by searching, by a Note's pencil path (the story Prospector) or by luck. The sonar pings ore, gas, caves and movement, not wrecks. At the friends playtest the operator could not find a Prospector wreck in Prospector's Run, and players lose their own wrecked Moles once the chat line that said where scrolls away.

**The part.** A pod part, the wreck locator, on its own track (`ComponentTrack.LOCATOR`). Its panel sits beside the scanner: in the cockpit, left of the scanner's bezel under the Ribbon; on the plain HUD, left of the scanner's map (top right when the pod has no scanner). Open, it shows a dial whose needle points to the nearest wreck (up is the way the pod faces, marked by a green tick), the compass point and the metres across to it (NE 25 m), and how many metres down or up it lies (DOWN 10 m, one block to one metre per #1604). Folded, it is a title tab. Its key (N by default) folds and opens it, and the title names the key as the player has bound it (`WRECK [N]`). With nothing in reach it says NO SIGNAL and its reach (IN 128 m). Everyone aboard sees it, as everyone aboard sees the scanner.

**The ladder (user decisions, 2026-11-28 and 2026-12-24).**
- Tier 1, $400 at the upgrade terminal (sold, not crafted, since #2195): finds the nearest wreck that is the charter's own or nobody's, within 128 blocks. A charter that is gone or dormant owns nothing.
- Tier 2, $1,500 at the upgrade terminal: finds any wreck within 256 blocks and says what is in its hold.
- Neither points to PROSPECTOR-0002, which the Notes lead to, nor to the wreck on the pod's own cable.
- Mastery: none yet. The rescue tug (#1627) is the natural next rung.

**What it reads.** It never loads a chunk.
- Loaded wrecks are read live.
- A wreck that is not loaded is read where it was last seen, with its hold as it was then (`WreckSightings`, saved). A restore, a scrap or a write-off forgets it.
- A wreck site nobody has generated is placed from the world's seed (`UnvisitedWrecks`). It counts only while the site's chunk has never been finished: a finished chunk in memory has, and for another the saved chunk's status is read off the server thread, once. So a Prospector that was towed, restored or given up is not found where the seed put it. No new saved state, and it holds for worlds made before. A reading costs up to about 0.2 ms, once a second per locator.
- MOLE-0117 (#2760) is blocks and no pod. The locator points to where it lies for the pod's charter from T27 until that charter has filed N18, at either tier, and calls it by its name. It is nobody's to take, so it is never called unowned.
- The Badger's shrine is placed from the seed too, and shown while the pod's charter is due a Badger and none that belongs there lies anywhere, visited or not (`ShrineWreck`, #2551), as the head of Convoy Nine is for a Hauler. Its column is exact, and its height is read off the generator's noise, a few rows from where the shrine's floor is laid. So a crew with tier 2 can find it before anyone has been there. The panel says NO SIGNAL, never that there is no wreck.

**What it says, and to whom (review, cycle 1).**
- No power (a stranded pod, out of fuel) reads NO POWER / NO READING, never NO SIGNAL: an unpowered pod took no reading, which is not "nothing in reach".
- A found wreck reads YOURS, UNOWNED or OTHER CREW in words, not only colour, and under it MOLE, PROSPECTOR or BADGER when the kind is known. A wreck whose saved parts cannot be read is OTHER CREW. Of two equally near, the one at the lower block position is pointed to.
- Tier 2's hold lines name the two best kinds (ore by what it sells for, then anything else by count), then `+N MORE KINDS`, or HOLD EMPTY, or HOLD UNKNOWN for a wreck never seen. The hold is the bay, the hopper and the rack: what a salvage gives anyone, not the crew's packs. A long name wraps.
- A wreck on this pod's own cable is skipped: it is the one being brought home, so the needle points to the next.
- A wreck within the hangar console's reach, the distance RESTORE works at, is at home and skipped, whoever owns it (#2573). One towed past that distance is found again. The answer comes from the block the wreck stands in, so a wreck at rest does not change it.
- An unowned wreck on another crew's cable is skipped: that crew is bringing it in. If the pod towing it is itself a wreck, nothing is being brought in, and it is shown. A pilot's own wreck stays shown. The cable is read only while both pods are loaded.
- A short high ping (the scanner's ping sound at pitch 1.6, above the sonar's) plays at the pod when a reading first finds a wreck, if anyone is aboard. Otherwise the panel is passive.
- On foot there is no panel: the locator is a pod part, and the suit has no instrument for it.
- The reading syncs to every client tracking the pod, not only its riders. Fabric's sync predicates are evaluated when tracking starts and on a change, so a riders-only one would leave a player who boards later with nothing until the next change (the sonar's finding, above). A reading is a few bytes, sent at most once a second and only when it changes.

**Scale.** A reading walks every wreck noted in the pod's level, once a second per locator. That is cheap at tens or hundreds of wrecks; a world with thousands would want the sightings indexed by level and region.

**Trade-offs.** A component slot, $400 at tier 1 and $1,500 at tier 2. The panel takes a corner of the view, which its key folds away. It points but does not path: the way down to a wreck is still dug.

**Knobs.** `WreckTuning.locatorRanges` (128, 256), `locatorOwnAndUnownedTiers` (1), `locatorScanTicks` (20); the tier 2 price in `UpgradeTuning`; the panel's look in `theme/scanner.json` (`locator…`).

**Open questions.**
- Should the hangar console show where a wrecked Mole lies, with no part? The locator answers this for a pilot within 128 m; a charter with no locator still has only the chat line.

## Pod paint (#1601, user decision and A)

**Problem.** Since every member can have a Mole (#1595), one paint per charter made a crew's pods look alike, at the bay and on a terminal's pod switch. A playtester asked for each pod to be its own colour; the user picked the rule (2026-11-28): the pilot picks from 6 to 8 palette swaps at the hangar console, the first pick free and a repaint for a small fee. [ADR 0130](../adr/0130-each-pod-wears-its-own-paint-picked-at-the-hangar-console.md).

**How it plays.** A new pod wears a stock paint from its serial, so a crew's pods differ from the day they are made (consecutive serials of one chassis never share one). At the hangar console a pilot parks a pod, opens PAINT POD and picks one of six: sand, rust, cobalt, moss, ochre, plum. Every pod terminal's switch shows a swatch of the pod's paint beside its serial, so the pod named on the screen is the one in the bay.

**Calls (A).**
- Six paints, not eight. Every pair stays apart under a lamp in the dark and for a red-green colour-blind eye (`ThemeLooksTest`). To get there, the old violet became plum and four paints changed lightness.
- The stock paint follows the serial, not a counter: no saved state until a pilot picks.
- The repaint is $25, a quarter of a Mole restore: paint stays a choice of look, not money.
- The switch names the paint as well as showing it (`MOLE-0001 PLUM`), so colour is never the only cue. The text stays phosphor because three paints are too dark for text on the glass.

**Knobs.** `HangarTuning.repaintPrice`; the colours in `theme/pod.json`.

**Open questions.** Chat and action-bar lines name pods in plain text, since the server does not know the theme's colours; a pack-independent tint would need the colours on the server.

## The Hush (#920, A)

**Problem.** The Badger lay in its shrine for whoever walked up with a tow line. CREATURES section 6 sets the Quiet's boss over it: a pale membrane across the cavern's roof that hears, lowers toward the loudest thing and crushes what it reaches. It is the first boss, so it also has to teach what a boss is here: driven off, never killed, and a gate on the ladder, not on the depth.

**The skin.** It has no blocks and no entity. `HushShape` is a height over every column of the Quiet, the same numbers on the server, which decides what it touches, and on the client, which draws it: tendons on a jittered lattice, a sag between them, and a lobe drawn down out of it. It hangs a mean 48 rows over the zone's lowest row, about 29 over the shrine's floor, because the Quiet's fog closes at 48 blocks: a skin at the roof, 62 up, would never be seen. It is over the whole Quiet. A pod or a person passes through it where it rests. It is drawn only where the cavern is open: about 4% of its height is basalt column, and a shaft or a small room dug in one shows none of it, but a lobe that comes down is always shown.

**What it hears.** Every noise in the Quiet shows as a ripple across the skin over it, seen and heard from the floor, stronger and longer the louder it is, whether or not the Hush is awake, so a crew has seen what ripples before anything comes down.

| Noise | Loudness |
|---|---|
| A step (none for one who sneaks or stands) | 6 |
| A sprint | 18 |
| A block broken by hand | 24, for a second |
| A pod under its pilot's hand | 26 |
| A cut at the growth | 30 |
| A bolt driven or fired, a launcher's shot, a pod that crashes | 40, for 2 s |
| A pod that tows | 44 |
| A drill | 50 |
| A decoy, a tether's winch | 60, and before all of these |
| A sonar ping | 90, for 3 s: over all but a decoy and a charge |
| A charge of any kind, a gas pocket | 100, looked for over 8 s, and before a decoy |

Silent: sneaking, standing, falling, placing blocks, a flare, an idling pod.

Each block across the floor from the tip takes 0.4 off. It goes to the loudest that is left, faster the louder it is: at a decoy's loudness 5.6 blocks a second across and 3.4 down, at a step's about 40% of that. Rock over a noise stops it: it comes down onto the rock.

**What it does.** Its tip holds what it reaches. A person is slowed to a crawl, and after a second and a half loses 1.5 health a second (a step out of its reach and back within two seconds buys no new wait); a pod is pinned, and loses 3% of its hull a second. It lets go when it has heard nothing for 2.5 seconds: stand still, or take your hands off the controls. It says so, and hears nothing for three seconds more, so that the freed can get away. The line that says how to get free comes when the grip starts and again with each crush, once a second, with the hold's creak (#2701). In a breached suit it is one line with the breach. A crush's line waits 2 s, until the other line starts to fade, for the suit's 30 s or 10 s warning and for the decoy's line, if they came after the grip. A strand's line is not shown to who is held. A pod it let go of, or was driven off, in the air is set down slowly until it lands or climbs, so hands off never costs a fall, nor does logging off in its hold. Nothing is lost before it has said "It is over you", with its sound, and closed.

**The ladder.**
1. By hand: silence. Sneak, stand still, let go of the keys.
2. The thrown kit: a decoy draws it off, but sound dies under it, so it smothers one it has lain on for 8 seconds. A charge set far off calls it away; one within 5 blocks of its lowered body makes it recoil, up and deaf for 20 seconds.
3. The Badger's operator (#923), who fires charges at range, for the crews who come after: the first Badger is won by hand.

**The Badger grown in.** Eight strands run from the wreck up into the skin. Each takes 5 blows on the wreck, from anyone on foot, one every three quarters of a second for each person. A grown-in wreck takes no line (`PodTowing.Refusal.GROWN_IN`). The first cut wakes the Hush.

**Once for a charter.** Whether it is awake and how much is cut are the wreck's own saved state (`PodGrowth`), and the charters that are done with it are the world's (`HushData`). So whoever dies, leaves or logs out, whatever pod is wrecked under it, and however often the server stops, the same wreck lies there, as cut as it was, for that charter or the next. Once it is restored or lost, the next one at the shrine is grown in whole, and wakes the Hush for whoever has not beaten it (#2551). It ends when the Badger leaves the Quiet, up or down: every charter with someone in the Quiet within 72 blocks of it, and the tower's, is done with it. A Badger that left the shrine before this, or was handed out by a later start, has no growth and wakes nothing.

**Scaling.** One charge drives it off one person with one pod. It counts who is in the Quiet, not a crew in the Spore Fields above. Each pod past the first asks half a charge more and each person on foot past the first a quarter, both counted to 8.

**Trade-offs.** The cuts are loud and take 30 seconds alone; decoys cost $25 each and buy about 15 seconds. Silence costs air: a stock suit lasts about a minute and a half in the Quiet, and a pod's seat fills it in 12 seconds. Leaving is up through the skin, so the tow has to be timed against a recoil or a decoy.

**Pacing.** *Measured*: `HushSoloTest` plays it with one mock player, a Prospector and store goods alone. It cuts, throws, hooks the tether and flies by the items and the pod's keys, but the test teleports it between those places instead of walking it there: 45 seconds, 3 decoys and 1 charge ($140), nothing lost. That player never misses, never looks for anything and starts beside the wreck. *Modelled*: a person needs two to three times that, near the three minutes and $230 the thrown kit was priced for ([The thrown kit](#the-thrown-kit-985-a)).

**Knobs.** `HushTuning`; the look in `theme/hush.json` and `tools/hush.py`; the sounds in `tools/sounds/recipes.py` (`hush_*`).

**Decisions (A).**
- No entity and no blocks ([ADR 0262](../adr/0262-the-hush-is-a-height-both-sides-compute-with-no-entity-and-no-blocks.md)): the cost does not grow with the cavern.
- The geophone hears its tip while it moves, within its usual range, and the fossil sensor names it HUSH. A sonar ping gives no echo of it.
- It pays nothing but the Badger.

## The Great Listener (#929, A)

**Problem.** Layer 5 teaches that noise draws a Listener and silence freezes it. Its boss has to be the same rule at the size of a cathedral, and ask for the one thing no fight has yet: that somebody leaves the pod while the pod is in danger. Why it is built as it is: [ADR 0312](../adr/0312-the-great-listeners-lair-is-chosen-as-a-crew-comes-and-laid-where-nobody-has-been.md) for its lair, [ADR 0313](../adr/0313-the-great-listener-strikes-what-rang-and-a-blow-shuts-it-until-it-has-struck.md) for the fight.

**The rule.** Noise brings its four legs down in 3 s; 10 s of quiet lift them, with a sound and a line that says why. One leg at a time hangs 3 s over the place that rang and comes down there, on 4 blocks round it: a tenth of a pod's hull, or four hearts. It strikes places, never people, and cannot hear feet. With more pods there up to three legs strike at once.

**What rings.** A pod that flies, drives or drills; a drill in crystal, a charge, a shot, a ping; a decoy, which it hears alone while it sounds and breaks in four strikes. A pod that idles on the ground is silent.

**What the sonar shows.** A ping marks each lit or shut node of a standing leg as NODE, a kind of its own in its own colour. A lair has more ore round it than the 32 echoes that a ping returns, so nodes come before all else.

**What hurts it.** A charge set by hand on a lit node, 2.5 blocks up a standing leg. It burns 3 s, counts for whoever set it wherever they are by then, and folds the leg for 75 s. One burns at a time. A blow shuts every node until it has struck some rounds more: 12 shared over the fight. A shot, something thrown or a working pod within 12 blocks shuts a node for 4 s.

**What it takes.** 4 blows, 2 more for each pod past the first and 1 for each person on foot past the first, 12 at most, saved for each charter as a share. A crew that makes no mistake takes 102 s alone and 149 s as four, with 4 to 7 charges and 4 to 6 decoys.

**What its body shows.** A cluster of crystal grown down out of the roof, on four legs. Each leg says what the fight does with it:

| Leg | What is seen |
|---|---|
| Quiet | Drawn up under the cluster, node behind its lids |
| Noise | Comes down in 3 s and stands |
| Before a strike | It swings over the place in 0.8 s. Six claws stand on the ground round it, on the very edge of what the strike reaches, and the foot hangs in the middle, over a pod too. At 3 s it falls, and 1.2 s later its foot is home |
| Node open | Lids off, lit, from the moment that the foot is home. The block readout names it "Listener Node" |
| Node shut | Lids clapped shut, dark; the same name |
| Charge set | The charge round the node, which blinks hot, twice as fast in the last 1.2 s |
| Broken | Thrown up, claws limp, for 75 s; the last 3 s on its way down. Driven off, it goes with its legs as broken as they are |
| Held by a burst | All of it shakes and goes dark, its nerve too, while the nodes stay lit |

**The ring.** From the lift to the fall an amber ring lies on the ground on the edge of what the strike hits, and a second one in it closes from there to the middle, where it is on the tick of the blow. Then the whole place flashes once. Both go up and down steps, and lie flat in the air round what flies. Under a burst the second one stands still. It is no particle, so it is there at every setting, and it belongs to the fight, not to the look (`GreatListenerRing`; colours and widths in `theme/great_listener.json`).

For the 10 s that it warns, all of it beats, bright and dark, once a second. Asleep it hangs 3 blocks further up, closed and dark. Driven off, it draws up into the roof in 5 s, and is not there any more for that charter. It never has a hit box.

**How a crew finds it.**
- A ping in the Geode Fields or the Halls within 192 blocks of its lair is answered by a deep hum from that side, and a line gives the metres and the way. The first time it stands in the chat and says that what hums is far larger than a Listener.
- Within 64 blocks it is heard with no sonar every 20 s, louder the nearer, so a lone pilot is led too.
- A drill in crystal or a charge within 48 blocks wakes it, once for each charter, and it says where it woke.
- Once somebody has stood in the lair it is marked on the explored map of everybody in their charter.

*Measured*, in blocks, from a pod that comes into layer 5 down a shaft of its own to the lair's middle: the first crew there, by three ways in for each world.

| World | View distance | Across | Straight, from where it comes in | Straight, from the first floor it meets | Clearings a ping reaches |
|---|---|---|---|---|---|
| 1 | 10 | 34 to 44 | 166 to 167 | 125 to 129, one with none | 11 to 14 |
| 2 | 10 | 11 to 52 | 162 to 173 | 118 to 153 | 11 to 13 |
| 3 | 10 | 41 to 57 | 165 to 174 | 41 to 151, one with none | 10 to 14 |
| 4 | 10 | 20 to 41 | 164 to 169 | 106 to 139, one with none | 11 to 16 |
| 5 | 10 | 6 to 52 | 163 to 175 | 6 to 54 | 14 to 16 |
| 1 and 3, one way in each | 32, the most a host can set | 41 and 57, the same clearings | 167 and 174 | 151, one with none | 14 and 10 |

The pod goes straight down, so it is as far across from the floor as from where it came in. One with none went through both zones by wells and its own shaft.

A clearing within 144 blocks across goes first, the 192 of a ping's answer less 48 for where the crew lands: one that nobody has explored, then one that somebody has only seen. A near one that is only in somebody's sight, or on its way in, is waited for 30 looks before one that was seen or a farther one is taken. Nothing less is asked of a clearing during that wait, and the wait starts anew when none of the clearings waited for at the last look is waited for now, so one that hands on to another clearing by clearing keeps its count (#2804). Only then comes a farther one, which takes a layer that others have explored ([ADR 0312](../adr/0312-the-great-listeners-lair-is-chosen-as-a-crew-comes-and-laid-where-nobody-has-been.md)).

**What it leaves.** For a charter that has driven it off the Halls' chime stops for good, and no Listener in the Halls wakes to their pods, people, blasts or outposts. The Geode Fields and the wells are as they were. Where another charter's crew is as near a blast or a decoy, one wakes as ever. Everybody in the charter is told once, at the end or at their next login.

**Trade-offs.**
- *Air.* A stock suit holds 60 s there, less than the fight, so one alone goes back to a pod between two blows. A pod parked in the lair is never struck while nobody is aboard. The suit's warning is read and heard over the fight: its lines go to the chat, and its sounds drop to half for that player.
- *The burst* holds it for 5 s with its nodes open, and rings. While a blow has it shut the burst does nothing to it: the navigator is told so, and none goes out unless another creature is near enough to be held.
- *The floor.* While it is awake no charge is set on it but on a node, and no blast opens it, a gas pocket's neither, awake or asleep: under it are wells. A drill does. Near its edge a strike throws towards the middle.

**Solo.** A decoy on the far side, a charge on the nearest open node, back from the leg, air, again: 4 decoys and 4 charges.

**Knobs.** `theme/great_listener.json`; `GreatListenerTuning` (`Lair`, `Legs`, `Strike`, `Will`, `Call`); `AirDuck.SHARE`; the sounds in `tools/sounds/recipes.py` (`great_listener_*`).

## Passive listening (#1028, A)

**Problem.** The navigator's ping (#988) sees, and it is loud: it calls the Sleeper's creatures from 48 blocks (#924). Against the things that hunt by sound (Drifters, Listeners, the Hush, CREATURES.md section 8) the crew needs a way to know what is coming without making the noise that brings it. A Drifter is worse than a blind spot for the ping: it reads as an empty cave, so a ping cannot tell one from the cave it hangs in.

**The part.** A pod part on its own track, the geophone (`ComponentTrack.LISTENER`, one tier). While the pod has power, every half second it hears each creature with a sonar signature that moves faster than the ping's moved threshold (1 block a second) within 12 blocks of the pod, and puts it on the navigator's sonar scope as a hollow diamond in its own colour (`theme/sonar.json` `heardColor`), live between pings. A contact is held where it was last heard for 2 seconds after its last sound, fading, so a creature that pauses between steps does not blink out. The scope's title reads `SONAR  GEOPHONE 12 m` (or `GEOPHONE: NO POWER` on a pod without power), a legend under the hint says what the diamonds are, and the half-range ring, which is the geophone's 12 blocks, is drawn in the heard colour while it hears.

**What it hears, and what it does not.**
- What moves, of anything a ping echoes: real creatures, Company machines, and a Drifter, which pings as an empty cave but hisses as it drifts. A Drifter drawn to a noise drifts at 1.6 blocks a second and is heard; one wandering at 0.4 is not: the geophone hears the one that is coming.
- Nothing that stands still, and nothing hollow (the Retained, masks): Moloch's things are as silent to it as to a ping.
- No ore, gas or caves: that is still the ping's.
- It is silent. It costs no fuel (it needs the pod powered, and says GEOPHONE: NO POWER on the scope when it is not), plays no sound and fires no `SonarEvents.PINGED`, so nothing that answers a ping answers it.

**Who it is for (A).** The navigator: the part needs a navigator seat (ADR 0145), so the terminal refuses it for a Mole and says why, and a Prospector takes it. A Mole's slot for it in the pod screen names the terminal.

**A shop part (user decision, 2026-12-04, on #1028).** Passive listening is core counterplay, so it is a normal layer 3 shop part, not a find reward, and the one track whose tier 1 is bought, not crafted ([ADR 0145](../adr/0145-the-passive-listener-is-the-one-part-whose-tier-1-is-sold-and-it-needs-a-navigator-seat.md), which partly supersedes ADR 0053). It has no crafted unit. The price is held by `EconomyAffordabilityTest` to 1 to 2 layer 2 runs of a Prospector with tier 3 parts, the pod that has the seat: a layer 3 price, bought on reaching layer 3, not saved for.

**Ladder.**
1. By hand: ping, and pay for what you see in who comes.
2. This part: hear what comes, quietly, close, and only what moves. The ping is still how you see the rest.
3. The fossil sensor (#1878, the layer 3 find set reward): fitted with this part, what it hears shows on the scanner too, with the creature's kind and at a longer range. The geophone's one read for it is `PodListening.heard(pod)`, a list of `HeardContact`s (what kind, its block, how far, when last heard), on both sides; the sensor reads that and none of the geophone's workings. With the sensor fitted the geophone hears 20 blocks (`PodListening.range`, built by #1878: see [Find sets](#find-sets-1878)).

**Trade-offs.** The price, and a part that shows less than a ping: no kind on the scope, no ore, nothing still, and half the reach (12 blocks against 24). It never replaces the ping; it tells the navigator when not to ping.

**Pacing, in player units.** Asserted in `PodListeningTest` (server) and `PodListeningClientTest` (the scope). The handbook's Staying Safe chapter names the part and where it is sold. *Measured*: read off the running game. *Modelled*: worked out, not run.

| Row | Value | |
|---|---|---|
| How far it hears | a mover 10.00 and 11.66 blocks out is heard, 12.21 is not; a still one and a hollow one that moves are not | measured |
| How soon | within one listen, half a second, of a mover coming in range, or of power coming back | measured |
| The hold | a contact that stopped was dropped 2.0 s later | measured |
| What it costs to run | no fuel, no ping; it needs the pod powered | measured |
| A Drifter drawn by the drill, from 15 blocks | heard 11.7 blocks out (its contact carries its type for #1878; the scope shows no kind), and a ping at that moment read it as an empty cave; it reached the hull 24.7 s later, of a Prospector drilling down that bored 18 blocks in that time | measured (one Drifter, one Prospector, a stone bore) |
| The same Drifter, at a pod that has stopped | about 6 s from 11.7 blocks to the hull, at its drawn 1.6 blocks a second over the 9 or so blocks to the hull's side | modelled |
| A walker at a player's walking pace (4.3 blocks a second) | under 3 s from 12 blocks to the hull | modelled |
| Price | $2,500: 1.45 layer 2 runs of a Prospector with tier 3 parts ($1,725 a run), in a band of 1 to 2; the heat shield's tier 3 and the suit tracks' tier 3, the other Prospector buys for layer 3, cost the same | measured (`EconomyAffordabilityTest`, from `EarlyRunModel`) |

A default build is not harder than on main: the part is new, and nothing else changed. The Drifter now pings as an empty cave, which CREATURES.md always said and the build had missed (its tag was one the sonar did not read); a ping at a Drifter returned nothing before.

**Knobs.** `ListeningTuning`: `rangeBlocks` (12, less than a ping's 24, which its constructor checks), `intervalTicks` (10), `holdTicks` (40), `maxContacts` (16). The price in `UpgradeTuning` (`LISTENER`). The look in `theme/sonar.json` (`heardColor`). What it hears is `SonarTags.isHeard`: any signature but the hollow.

**Open questions.**
- A sound to the navigator when a new contact is first heard (a soft tick, the navigator's ears only) would make the cue land at the moment without the eyes on the scope. It needs a sound of our own, so it is not built here.
- Should the pilot see heard contacts on a solo Prospector, with nobody in the navigator seat? Not now: it is the navigator's part, as the ping is.

## The return gauge (#1275, A)

**Problem.** Running dry deep down is the classic Motherload death. The pilot sees the fuel bar and the depth and has to guess what the climb home costs, and a pod that strands on the way up looks to a new player like a broken game, not a spent climb (the show-the-cause rule).

**The ladder.**
1. **By hand (default).** No estimate on the gauge. The handbook's Fuel Is Life chapter (page 5) teaches the rule of thumb once: a climb burns about 0.56 L for each 100 m straight up with an empty bay, a little more with ore aboard, far more close to the rotor's lift. The figure is worked out from the same model as the mark (`ReturnGauge.stockLitresPerHundredMetres`), so a retune cannot leave the page behind. The first time a rider's pod ever runs low (the low-fuel beep's threshold) down in a layer, one chat line names the cause with the depth and what a climb of 100 m costs this pod as loaded, and says to turn back (`ClimbHomeHint`, one read mark per player, so once ever, not once per layer). The line sells the gauge only to a pod that has none. A pod too heavy to climb gets a line that says to dump ore instead.
2. **Return gauge (this part, `ComponentTrack.RETURN_GAUGE`).** Tier 1 draws a **return mark** on the cockpit's fuel bar: the fuel the climb straight up to the colony's pad takes from here, at the pod's load, engine and soot now. Tier 2 adds a **point-of-no-return chime** (`DeepSound.FUEL_RETURN_CHIME`, two strokes of a small brass bell, the mod's own) when the tank falls to a quarter over the mark, and the mark flashes in the warning colour for two seconds as it sounds, so a pilot with the sound down still sees it. It chimes once per seat (a pilot who boards a pod already near its mark hears it at once), and again only after the tank has been back over half again the mark (a refuel, or a climb that shrank the mark), so a tank that wavers about the line does not chatter. A pod too heavy to climb at all has its mark at the bar's far end in the warning colour: no tank pays that climb.
3. **Mastery (not built: a follow-up).** A later tank or chassis leaning that makes the climb cheap enough that the gauge matters less, and a one-shot emergency consumable (a climb charge, or a flare beacon for a tow) so a misjudged climb is not a hard death.

**How the mark is worked out.** The server works it out every half second for each pod with a working gauge (`ReturnGauge.refresh`), since only the server knows the colony, and syncs it (`return_mark`, a versioned, synced, unsaved attachment). It steps the pod's own climb rule tick by tick from rest: the held rotor's push (`PodMovement.thrust` at the lift the load leaves), gravity and the drag (`PodTuning.Movement.fall`), capped at the climb speed, and once the speed settles counts the rest at that speed; each tick burns the moving rate times the soot's burn multiplier, as `PodFuel.tick` burns a flying pod. So the mark and the pod cannot drift apart, and `ReturnGaugeTest` holds it to the real pod. Home is one block over the colony pad's ground; a pod outside the colony's level (the overworld) or before the colony is built has no mark.

**What it does not count, said on the terminal's note and the handbook page (A).** It prices one climb: straight up an open bore on the held rotor alone, the cheapest way home. Each other way up costs more, and the player is told so:
- *A sprint.* W with sprint burns `PodSteeringTuning.sprintBurn` times the moving rate in the air and climbs no faster (`PodSprint`). Pricing it would make the mark jump each time the key goes down, and a pilot who sprints the climb chose the dearer way up.
- *The drill.* A climb that bores into rock on the way, an up-slanted bore or a ceiling of ore, burns the drilling rate (`PodFuel.activity` checks the drill before the rotor). The mark cannot know what rock the way up holds.
- *A shaft that has caved in or flooded since,* which must be dug again.
- *The drive across the surface to the pad.*

**The issue's open questions.**
- *The drill's drain while climbing (A).* A climb through open air never drills, so the mark has no drill term; a climb that bores on the way burns the drilling rate, and the mark says it does not count it (above).
- *Co-op (A).* The pilot sees the mark and hears the chime; a passenger does not. The mark is drawn on the fuel bar and the chime follows the low-fuel beep, and both are the pilot's alone (`PodSeat.showsPodStatus`): a navigator has the sonar, not the pod's gauges. So the mark adds no new rule for who sees what, and a crew calls the turn as it already calls the low-fuel beep, by the pilot saying so. The synced mark reaches every client, so a later change that gives a crew seat the gauges gives it the mark too. The one-time chat line goes to every rider in survival, since it teaches and it is the rider's first time, not the seat's.

**The slot (A).** The issue proposed an instrument or component slot, competing with the scanner and the sounder. The pod has no slot budget: every track has its own fitting. Building one is a larger, harder-to-reverse change to every part, so this part costs money only, like every other part, and the slot competition is left to a later issue if the play-test wants it.

**A shop part (A).** No crafted tier 1: tier 1 is sold at the upgrade terminal, as the geophone's is ([ADR 0199](../adr/0199-the-return-gauge-is-a-second-part-whose-tier-1-is-sold.md), which partly supersedes ADR 0145's "the one part"). A gauge is an instrument bought for a deep run, not a bootstrap part, and a recipe would need a material the first layers do not yet ask for.

**Trade-offs.** The price ($500 for tier 1, $1,250 for tier 2), for an answer the player can work out by hand from the depth and the rule of thumb. It is readable, not a guarantee.

**Pacing, in player units.** *Measured*: asserted in `ReturnGaugeTest`, which rests a stock Mole at the foot of an open shaft in layer 1 and holds the rotor to the top. *Modelled*: worked out from the same climb model, not run.

| Row | Value | |
|---|---|---|
| Climb of 30, 90, 170 blocks, empty bay | mark 0.170, 0.499, 0.941 L; burned 0.170, 0.500, 0.941 L | measured |
| The same climbs, load 25 of the climb limit's 50 | mark 0.174, 0.505, 0.945 L; burned the same to 0.001 L | measured |
| The same climbs, load 45 (the most a stock Mole climbs with) | mark 0.235, 0.565, 1.007 L; burned the same to 0.001 L | measured |
| Mark against fuel burned | within 0.02% in every case; the bar is 10% | measured |
| Rule of thumb | 0.56 L for each 100 m, empty | measured (the 90-block climb, 0.50 L) |
| Climb home from layer 1's floor (about 320 m) | about 1.8 L, 18% of a stock tank | modelled |
| From layer 2's floor (about 580 m) | about 3.2 L, 32% of a stock tank, 19% of a tier 2 tank | modelled |
| From layer 3's floor (about 830 m) | about 4.6 L, 46% of a stock tank, 27% of a tier 2 tank | modelled |
| Price | tier 1 $500, a tier 2 part's price, held to 0.5 to 2 layer 2 runs of a Mole with tier 2 parts; tier 2 $1,250 over it less the trade-in, at most 4 such runs | measured (`EconomyAffordabilityTest`, from `EarlyRunModel`) |

A default build is not harder than on main: the hint and the handbook page only tell, and the part is new.

**Knobs.** `UpgradeTuning` (`RETURN_GAUGE`: the prices), `FuelTuning.returnGauge` (`chimeHeadroom` 0.25, `rearmHeadroom` 0.5), `ReturnGauge.REFRESH_TICKS` (10), `ClimbHomeHint.PER_METRES` (100), the mark's colour in `theme/cockpit.json` (`returnColor`).

## The first dive (#2230, A)

**Problem.** A new crew could not reach ore. The issued Mole's 10 L tank ran dry 103 blocks down, the first ore is at depth 128, and the charter has no cash.

**What it does.** **Spare fuel in the player's pack** (user decision of 2026-12-23, #2254): a first Mole has a full tank and an empty fuel slot, and four biofuel (`HangarTuning.spareBiofuel`) go in the owner's pack, or at their feet when it is full. One chat line says what they are for, with the inventory key. The player puts them in the slot ([ADR 0102](../adr/0102-the-pod-screen-holds-any-item-keeps-ore-until-a-terminal-and-feeds-the-tank-from-a-fuel-slot.md)), so managing fuel is theirs from the first dive. They go in the pack's rows before the hotbar, so the fuel is not in hand at the first boarding, and a dead player is issued nothing until they respawn. Only a player's first free issue brings them: a write-off's replacement, a Mole after an operator release, and a bought Mole bring none. A Mole from the Haul Road's motor pool is issued nearly dry, and its four come when it first stands in the lit town (ADR 0213).

**The low tank with fuel in hand.** While the tank is low, or the pod is stranded, and the rider's own pack holds pod fuel, the pod's readout shows one warning line with the inventory key: "LOW FUEL: LAND, the key, FUEL SLOT", or "NO FUEL: the key, FUEL SLOT". It is where the pilot looks: a chat line fades while the drill key is held. The pod screen's fuel gauge says FUEL. Opening that screen releases the rotor key, so a pod in flight falls: the low-fuel line and the issue line say to land first.

**The dig keeps its speed** (user decision of 2026-12-22, #2234). #2230 first made the drill twelve times as fast above layer 1, and the user rejected it: the drilling balance is right, and the ramp-up shortens only what comes before the dig.

**Measured** (`FirstDiveTest`, the sample terrain, a scripted pilot, 3 L wasted first):

| | |
|---|---|
| First press of the drill to layer 1 | 214 s |
| 25 blocks into layer 1, a 6 block side tunnel, home on the rotor | 275 s |
| Left in tank and pack on landing, one biofuel put in at each low-fuel tone | 3.3 L (with three biofuel, 0.3 L) |
| Haul from nine columns under the dig yard, no scanner | $60 to $320, mean $178 |

**Trade-offs.** The way down is over three minutes of empty rock on a first dig. The spare fuel leaves little over: a pilot who dawdles much more than the script, or goes deeper, has to turn for home at the low-fuel tone. The real world's seed will differ from the script's.

**Knobs.** `HangarTuning.spareBiofuel` (4).

## Hal on the pod radio (#2203)

The problem: a new player read a book to start, and nobody in it was a person, so finding Hal's pod in layer 4 meant nothing.

- **One voice, one player.** Hal talks to the player who is driving, in whatever pod, each line once. No passengers: a two-seater, a new Mole after a wreck or a Prospector needs no rule of its own. A crew of five in one place hears five copies, each at its own moment, and hears only its own.
- **Moments, not places:** boarding, driving, drilling, the first ore, the way out of a bore, the dark town, the lights, a first hard landing. Only the dark town is tied to a place.
- **Voice, never instruction.** The climb out and the hard landing wait for the first dig. What can play before it stays short: boarding, drive and drill, or boarding, drive, the dark town and the lights for a pilot who puts the fuse in first.
- **Veterans are not new hands.** A player who had already dug has only the lights left.
- **What waits.** What can play before a first dig, and the first ore, waits for the screen, and only a later moment drops it (the hello never). The climb and the hard landing are dropped after `radioWaitTicks`. Nothing is logged: a line missed is gone.
- **Tuning knobs:** `RadioTuning` (driving speed, sight of the town, earshot on foot, the climb and the bore's depth) and `theme/transmission.json` (size, place, hold and wait).

## The Personnel Office wakes (#2207, A)

**What it is.** Waking the Personnel Office posts the repeatable work orders at the ore processor and opens the records board inside it ([ADR 0216](../adr/0216-the-drill-turns-up-the-personnel-fuse-and-the-board-counts-from-when-it-can.md)). The Founder's hands order is posted from the start. The Morale Initiative no longer waits for layer 3: the building is its gate. Its ore, quantity and pay are as they were. A town built without the office keeps the old rule (a powered town, a charter that has reached layer 3), has no records board and is never due or sold the fuse.

**The fuse.** The first rock bored in the Upper Levels while the office is shut, by a pod's drill or by hand, turns it up, once in a world (`FuseFinds`, shared with the other buildings). A lost one is bought at the upgrade terminal.

**The board.** One entry per charter, in founding order, with no score.

| Count | From | In a world older than the board |
|---|---|---|
| Deepest point | the charter | whole |
| Orders filled | the work orders: every repeat round and each finished one-shot | whole |
| Outposts | the outposts standing | whole |
| Ore sold | dollars the ore processor paid for ore, finds and order rewards | from the day the board began counting |
| Wrecks salvaged | wrecks the hangar restored or scrapped | from the day the board began counting |

A count that began late carries a mark, and the foot of the board says that earlier work is not on file. The reader's own charter is marked and on screen.

**Trade-offs.** A crew can raise "wrecks salvaged" by wrecking its own Mole and restoring it for $100. It is a bragging number that pays nothing.

**Knobs.** `FuseFinds.where`, `Building.PERSONNEL_OFFICE`'s fuse price ($100).

## Buildings wake by fuse, and the Company Store (#2205, A)

**The problem.** Everything on foot was sold at one screen from the first minute, so no dive ever made the town grow.

**The rule.** A building stays shut and dark until its own fuse is in the breaker by its door ([ADR 0210](../adr/0210-a-building-wakes-by-its-own-fuse.md)). Waking it is a moment: the breaker slams, the shutter goes up, its lamps come on and everyone online reads who did it. The Pay Office is the first, and trades as the Company Store.

- **The Store sells** the explosives, hull nanobots, suit tiers and a ready-made tow cable ($90, the tether's price; the cable is still craftable).
- **The fuel pump sells** the reserve tank, because a pilot needs it to get home.
- **The repair station keeps** repairs, engine service, the teleporters, the thrown kit, the tether, the bolt driver, the air canister, the hand drills and the catalysts.
- **The fuse** costs $100 at the upgrade terminal once one has turned up, by the first tow (#2204) or otherwise, or the charter has reached layer 2.

**Trade-off.** A new crew buys its first dynamite $100 later than before. Nothing that gets a player back from a loss moves behind it.

**Knobs.** `Building.fusePrice`; where each breaker, door and terminal stand (`tools/colony/town.py`, `SITES`).

**The door line** says where the fuse is: the first tow, or the breaker and the terminal once it has been handed over.

## The first tow (#2204, A)

**Problem.** Towing is the best way back from a wreck, and a player first met it when their own pod lay wrecked deep, with money and patience both short.

**The job.** From layer 1 on, the hangar offers a tow: a wrecked Mole at the foot of an old Company shaft by the west gate, 199 m down, with a free tug to fetch it. The steps and the rules are in [ADR 0214](../adr/0214-the-first-tow-is-a-job-down-an-old-shaft.md).

**Trade-offs.** The trip is calm: no hazard is in the shaft, nothing hunts there, and the tug comes home with over half its tank. It takes about five minutes. The $250 is one to two layer 1 runs.

**Knobs.** `HangarTuning`: `jobBounty`, `jobRowsDown`, `jobSpotEast`, `jobSpotSouth`, `jobSpotColumns`, `jobSpotRows`, `jobSpotStepEast`, `jobSpotStepSouth`.

**Open.** A charter with cheap parts and a rich crew may skip it and buy the Pay Office fuse.

## Pads (#2208, A)

**Problem.** By layer 3 the trip from town to an outpost is about 72 s down and 119 s up at the Mole's own speed (`PadCommuteTest`), with the surface drive besides. A crew that has already dug the way learns nothing by driving it again.

**Ladder.** By hand: drive and climb. Then a pad plate in an outpost hall, once the Hoist House has its fuse, which is in the first deep crate of the Hollows. Ride down empty, drive the ore home.

**Trade-offs.** The plate costs $5,000, and each trip its fare: $20 on foot and $100 in a Mole from layer 1's floor, $45 and $225 from layer 3's. Nothing mined rides, so a trip home by pad means a sale at the outpost's 80%. A trip waits for a 3 second count, which damage calls off: a pad is no way out of a fight.

**Modelled** (`PadEarningsTest`: a Prospector with tier 3 parts, a layer 3 run from the outpost on the layer 1 floor, with the town's own distances).

| Zone | Drive both ways, a minute | Pad out, haul home | Pad both ways |
|---|---|---|---|
| Garden | $755 | $765 (1.01) | $638 (0.85) |
| Spore Fields | $794 | $808 (1.02) | $679 (0.85) |
| Quiet | $1,383 | $1,455 (1.05) | $1,298 (0.94) |

**Knobs.** `PadTuning`: the plate's price, the price of a unit, the depth step, the mass of a person and of a pod seat, the count and how still it asks for, and how near the pump a plate lies. The replacement fuse's price (`Building.HOIST_HOUSE`).

**Open.** Whether a later chassis or hull should lower the fare. Whether a second kind of pad should join two outposts.

## The Haul Road (#2200, user decision and A)

**Problem.** Friends took hours to reach the dig and lost interest ([#2193](https://github.com/pkeppeler/deepcharter/issues/2193)). The user decided a new player starts at the far end of a dark road, walks about three minutes past hints of what happened, finds their pod and drives it into the blacked-out town. #2200 builds the place; #2201 moves the spawn there and hands out the Moles.

**What it does.**
1. **A level road** runs 800 blocks west from the pad at the pad's height, cut through rises and built over dips, so a pod drives it with no rotor. It is broken plates on a packed bed, with a lamp post every 18 blocks.
2. **Three stops,** walked in this order (blocks past the pad's edge): the road head (780), with the contract terminal, a shift shelter with lunches laid out and eight spawn spots; a broken-down hauler (560), with a lamp lit in its empty cab and a toolbox; a dead dig site (330), with eight painted motor pool bays, a table still set and the old shaft.
3. **Lamps light ahead** of a signed-on player, one every 0.4 s, up to 34 blocks toward town, and stay lit.
4. **The toolbox** gives each player a fuel can and a lantern once, and the gate fuse to anyone who carries none while the town has no power, as the box by the breaker does. The can holds 10 L of pump fuel and is kept once poured ([The fuel can](#the-fuel-can-2275-a)).
5. **The old shaft** is a pit 4 blocks square and 3 deep over 64 ironium ore. A pod falls into it with no hull damage. The first time each signed-on player comes within 24 blocks, the ore is made whole.
6. **The town on the horizon.** The road head is far past the chunks a client holds, so the client draws the town's silhouette, projected from its own blocks, against a low rust glow, behind everything it has loaded, larger than life far off and life size near.

**Ladder and trade-offs.** No upgrade path: this is the way in, walked once. The road costs about 160 more chunks at world creation (about 12 s in a 4 vCPU container). The shaft's ore refills once per player, so a world with many players holds that much more ore, at $30 each and at most one fill a player.

**Knobs.** `tools/colony/road.py` (distances, stops, lamp spacing), `HaulRoadTuning` (lamp pace and reach, vein reach), `ColonyTuning.haulRoadBank`, the horizon's colours and scale in `tools/colony/horizon.py`.

**Arrival (#2201, ADR 0213).** New players start at the road head, their Moles stand in the bays, and the town's own contract terminal is dark until the gate fuse.

## The fuel can (#2275, A)

**Problem.** A pod with an empty tank far down is stuck, its crew did not know what helps, and pump fuel could not leave the pump. A Mole towed home dry stood 18 blocks from a pump that serves 8.

**What it does.** The user signed it off on 2026-12-23. Why it is built this way is in [ADR 0226](../adr/0226-the-fuel-can-is-filled-at-the-pump-and-emptied-by-hand-and-no-slot-takes-it.md).

- **The can.** Each new player has one from the hauler; a lost one is $50 at the FUEL PUMP, empty. The pump's CAN button sells one to a player with none and fills the one they carry, at the pump's price a litre. Right-click any pod to pour: it takes what fits, and the rest stays in the can. The tooltip gives the litres and the mass, and a bar under the icon shows a part-used one.
- **A wreck takes no fuel** (#2372): all fuel goes into a pod through one door, `PodFuel.fillTo`, which refuses a wreck. A click with a can, coal, a Reserve Tank or a Reserve Fuel Tank salvages it and says to restore it at the HANGAR, the fuel slot takes nothing new and burns none of what it holds (which can be taken out), and the pump sells nothing into it. That closed two routes that filled a wreck: the pump, which charged for it, and a fuel tank part. The hauler counts a can saved by another version of the mod as no can, and gives a new one.
- **Said where it is needed.** A stranded pod's readout says NEEDS FUEL CAN, COAL OR TOW, or how to use the can to a rider who has one. The line its charter gets names a filled Fuel Can and coal before the tow cable. The objective line and the hangar's line for a dry Mole in the bay name the can and the pump.

**Ladder.** By hand: coal, charcoal and biofuel, found or made, sooty. Then the can: clean, ten litres, somebody has to bring it. The Reserve Fuel Tank is the pilot's own way out, from the seat. A tow brings home a pod that no fuel would.

**Trade-offs.**

| | Litres | Price | Mass | Used from the seat |
|---|---|---|---|---|
| Fuel Can | 10 | $50 once, $10 a fill | 8 full, 1 empty | no |
| Reserve Fuel Tank | 25 | $100 each | 0 | yes |
| 5 coal | 10 | found; soot | 3 | yes, in the fuel slot |

A spare can in a pilot's pack costs the lift of more than one ore on every trip.

**Knobs.** `FuelTuning.Can` (`litres` 10, `emptyMass` 1, `massPerLitre` 0.7) and the price in `Consumable.FUEL_CAN`.

**Open.** A hose, or fuel along the tow cable, from a pod with fuel to spare (option 3 of the issue) is not built.

## Spoil and brick as items (#2274, A)

**Problem.** The pod kept spoil as a number and showed a readout. The user asked twice for real blocks that move like any inventory (#1649, #2274).

- **The stores are stacks.** The pod screen has 12 hopper slots (two rows of 6, right of the parts) and the rack's slot (one for each 24 bricks, so a [larger rack](#the-larger-slag-rack-2311-a) has more). The hopper takes only `deepcharter:waste_rock` blocks, 64 in all in any mix; the rack takes only slag brick. A drag, a shift-click and Q work as on the hold. A shift-click from the pack tries the hopper or rack first, onto its own kind before an empty slot, and passes what they do not take to the hold; past the hopper's limit the screen says so.
- **The drill keeps the block it broke** (stone, not cobblestone). Over the limit, or with a new kind of rock and no slot free, the rock is lost as before; a loss for want of a slot, under the limit, is told to the pilot once. 12 slots are more than a run's kinds of rock.
- **The Brickworks takes from the hopper's slots in order**, any mix: 2 blocks a brick, and a crate's price as before.
- **Weight.** A mined block weighs 0.1 and a slag brick 0.2 aboard a pod: in the hopper, the rack, the hold and a rider's pack, so moving one to the pack never makes the pod lighter with its pilot aboard. On foot neither weighs anything, so the opening is no slower. The pod screen's MASS line counts the hopper and rack with the hold, as flight does.
- **Where stores go.** They stay with the pod through a teleport and a breach (a pad refuses a pod with spoil, as before, and a rider with any waste rock in the pack: the tag `deepcharter:mined` holds it all), a wreck keeps them, a salvage (and so a scrap) hands them to the salvager, a lost tug or a delivered tow job drops them, and a write-off destroys them with the hold. Every site that ends a pod goes through `PodStores`.
- **Older saves.** A version 2 state, which counted the stores, loads as stone and slag brick.
- **Seated, the rack is a slot by the hotbar** with its count and the lining key, on the side the off-hand is not.

**Tuning knobs.** `PodLining.HOPPER_SLOTS` (12), and `PodLiningTuning`'s `spoilCapacity`, `bricksPerSlot` and `spoilMass`.

## The larger slag rack (#2311, A)

**Problem.** A liner in layer 2 burns 16 bricks on an average dive and more than 24 on a bad one, so a stock rack runs dry with lava still ahead. The user decided (2026-11-28, #1649) that an upgrade makes the rack larger.

**The part.** The upgrade terminal sells the slag rack (`brick_rack`) for $600: 48 bricks in two slots of 24, where the stock rack has one. A Mole takes it. The ore processor fills it like the stock one, so all 32 bricks of a full hopper go to the pod and none to the pack.

**Why one tier.** A second only adds weight, and 25 minutes or more to layer 2: [ADR 0258](../adr/0258-the-larger-slag-rack-has-one-tier-because-a-second-only-adds-weight.md).

**Trade-off.** Each brick weighs 0.2, so a full larger rack weighs 9.6, about as much as the ore a stock Mole can lift. A pilot can carry fewer.

**The ladder.** By hand: bricks in the pilot's pack work and weigh the same, but they take pack slots, and they are not there for the next pilot. The part: the pod carries them. Mastery: coolant and a heat shield need fewer bricks.

**No brick is lost.** A smaller rack comes after a larger one only when Move Parts takes the larger to a bigger pod. The rack then follows the cargo bay's rule (#2267): it keeps every brick, shows them, gives them out and takes none until they fit. The console says so in chat, and a brick put in is refused with how many have to go. A buy keeps the bricks that were there. A salvage, a scrap and a delivered wreck hand on every brick, over the size or not. The part has no crafted unit. One that a scrapped wreck dropped is fitted by hand (#2482), only over a smaller rack, so it shrinks none.

**Knobs.** `UpgradeTuning` (the sizes and the price) and `PodLiningTuning.bricksPerSlot`. The pod screen has room for two rack slots (`PodMenu.RACK_ROOM`): [the brick press's](#the-brick-press-2508-a) button has the rest of the row.

**What it does not sell.** 24 bricks in the pack do for the liner what the part does. The part sells pack slots, bricks that stay with the pod, and a press at the processor that puts all 32 bricks of a full hopper in the pod.

## The brick press (#2508, A)

**Problem.** The larger rack does nothing for a pilot who carries bricks: 24 in the pack do the same for free. The hopper fills up again on the way down, and its spoil is of no use until the pod is back in town. The user decided (2026-12-27): "build the brick press".

**The part.** The upgrade terminal sells the brick press (`brick_press`) for $1,000 to any pod with a spoil hopper, a Mole included. A rescue tug takes none. Its button stands beside the rack on the pod screen. It says how many bricks a press makes now: a batch of 8 out of 16 spoil in 3.2 seconds, or fewer when the spoil or the room is short, at the processor's price of 2 spoil a brick. Bricks go to the rack, then to the pack of whoever works the press.

**Worked by hand.** Nothing but the button starts a batch, and one press is one batch. The pod has to stand still, with somebody aboard who may use it. Driving, drilling, lining, a fall or a shove, leaving the pod or its charter, death in the seat, an empty tank and a wreck each end the batch, and so does a full rack with a full pack. The line says why, and what was not pressed stays spoil. A pod on a tow cable presses nothing. So a pilot still thinks about bricks, as the fuel slot makes them think about fuel (#2254).

**A batch of 8 (A).** Three fill a stock rack and four empty a full hopper. A single brick a press would be clicking, and a whole hopper is 13 seconds with no way to stop but to drive.

**What tells that it works.** The button counts the batch, the readout says PRESSING BRICK 3/8 with the screen closed, the line over the item bar counts for a rider who has no readout, and the press is heard for each brick. A pilot at lava with no brick is told of the pod screen, not of town, while the press would work for them once the pod stands still.

**The ladder.** By hand: bricks from town, in the rack and the pack. The part: bricks made where they are burned, for a pause. Mastery: coolant and the top heat shield need fewer.

**Beside the processor.** Its button stays free and presses a whole bay at once, in town. The press needs no Brickworks: it is the pod's own.

**What it is worth.** With 24 bricks in the pack and a heat shield it lets the hull take 29% more harm in layer 2, 17% in layer 3, 66% in layer 4 and 116% in layer 5, against a pod as heavy. Beside a liner alone it adds next to nothing for a pilot who carries that many. `BalanceModelTest` holds it to 5%.

**Knobs.** `PodPressTuning` (the batch and the ticks a brick takes) and the price in `UpgradeTuning`.

## The Crawler (#713, A)

**The chassis.** `Chassis.CRAWLER`: 4 seats, parts up to tier 5 but a drill up to tier 4 ([ADR 0314](../adr/0314-a-chassis-place-on-the-ladder-is-not-its-part-cap-and-the-crawler-takes-no-tier-5-drill.md)), 3.9 wide and 2.9 tall: a Badger's box, a row lower than the Hauler. The fourth seat is the fitter's ([ADR 0260](../adr/0260-a-rider-may-take-the-operators-seat-while-it-is-free-and-no-pod-is-left-to-fly-itself.md)).

**The lean.** Heat does 0.67 of the harm it does another chassis with the same radiator (`CrawlerTuning.heatShare`), and the hull is twice as thick with the same hull part (`CrawlerTuning.hullTimes`). That is all heat: lava, gas, hot rock, the cutter in Company rock and a skid on a hot crust. It lifts and bores as any other pod with its parts, so it earns less than a Hauler and outlasts it: in the balance model <!--fig answer payoff crawler restore: haul {}-->-18%<!--/fig--> of haul and <!--fig answer payoff crawler restore: survive {}-->+147%<!--/fig--> of survival in layer 6.

**The restore.** <!--fig upgrade crawler restore: {}, solo-->$200,000<!--/fig--> (`HangarTuning.restoreCosts`, "crawler"). And 1 Nervium, which the node in the Great Listener's lair gives to a crew that has driven it off (#929). Short of either, the refusal names both and where the Nervium comes from.

**What the seats see (A).** Who sits behind another rider looks past them: the operator and the fitter sit higher than the pilot and the navigator and farther out, and `tools/tests/test_pod_sight.py` lets heads cover at most a tenth of the middle quarter of a second row's picture, straight ahead and 30 degrees down. Aboard any pod no name stands over those who share it, in any view (`CrewNames`): from the chase view it would lie on the hull round the crosshair, over somebody the hull hides. Over other pods' riders, and from outside, names stay. In a shaft of its own bore the Crawler's chase view goes to the rider's eyes, as other pods' does ([ADR 0169](../adr/0169-a-chase-view-with-no-room-behind-the-rider-goes-to-its-eyes-through-one-mixin.md)).

**Where it is (A).** On the road past Checkpoint's gate, with one lamp still burning on its back wall, one for every charter that has had none, as the Hauler and the Badger are ([ADR 0315](../adr/0315-rozs-crawler-waits-at-checkpoint-and-her-chalk-on-the-siphon-pipes-says-which-way.md)). Up in the Arteries Roz chalked the way on the Company's siphon pipes. Whoever sees one from within 16 blocks reads it: "Chalk: my Crawler, 350 m north-west, below. Tow her home. —R." For ten minutes their objective line keeps the way, until one of the crew has seen her. Past 500 m it says to bring a Hauler: that far and back is about all that a tug with its best tank and a full fuel can has. The next pipe to speak stands at least 200 blocks on. A crew that has had its Crawler reads none, nor does one whose wreck stands at the hangar while they save for it.

**Knobs.** `CrawlerTuning`, `HangarTuning.restoreCosts`, `ChalkTuning`.

**The look (A).** Four feet, sheet C of `tools/crawler_looks.py`: the orchestrator's pick. The user has not chosen, and may take another ([#2798](https://github.com/pkeppeler/deepcharter/issues/2798)).

## Lining cracks (#715, A)

**Problem.** The user's idea (#232): deep down, a lined shaft should need a second look. Until now a brick held lava back for good. [ADR 0316](../adr/0316-strain-on-a-lining-counts-on-the-crewed-pod-beside-it.md) has the decision, what was measured for it and what was rejected.

**What happens.** A crewed pod that stays beside a wall that holds lava back strains it: 60 s in layer 5 and 20 s in layer 6 until one brick cracks (layer 6's is a first figure, set by measurement in #2732). Six seconds after the hairline the crack opens and the crew is warned. Six seconds later it spits lava at the pod, 1.5 s in every 3, until it is laid again or the pod has gone. With nobody aboard, or no power, it waits. The brick is never deleted. Away from every such wall the strain runs off twice as fast as it grew, so moving off works before the crack too, and an open crack that no pod works on closes to a hairline again.

**What tells it.** The hairline glows a dull red and ticks. The open crack glows bright and the wall creaks, and the readout says `LINING CRACKS: RE-LINE (R)`, or `NO BRICK: MOVE OFF` with none aboard. A rider who is not the pilot reads `LINING CRACKS: TELL THE PILOT`, and with no pilot aboard `MEND IT ON FOOT`: the key is the pilot's. With a fitter aboard (#713) the key is theirs too: they read it, and whoever minds a pod whose pilot has no brick, or that has no pilot, reads `TELL THE FITTER`. A fitter on lava watch lays the brick at its hairline, before anybody is warned; a watch that starts later shows `FITTER LAYS IT` until it has. Each pilot reads once why it cracks and both ways out. When the key has laid the brick, the bar says `Crack mended. Bricks left: 11`. The handbook's page on staying safe and the liner's page at the upgrade terminal say it before the first crack. A rider with no gauges and a person on foot within 8 blocks read it on the action bar; with nobody at the controls the rider is sent to who minds the pod, by seat: `tell the operator`. A spit is drops of lava from the crack and a hiss of its own, with HULL BURNING as in lava. It is no block of lava, so it lights nothing and what lies there is safe.

**The ladder.**
1. **By hand.** The lining key takes the cracked brick first: one brick, 0.4 s. On foot, use a slag brick on it. Drilling on is an answer too.
2. **The liner** lays cracked bricks again with its next ring, so a pod that keeps sinking need not stop. Liner 2 fuses what it lays, and fused brick strains at half the rate for everyone who uses the shaft.
3. **Mastery.** Coolant puts a spit out for one quench, and the radiator and the heat shield cut it as they cut lava.

**Staying put.** A place that was re-lined holds twice as long each time, so five minutes parked by one wall ask for two bricks in layer 5 and not four, and in layer 6, by its first figure, for three and not eleven.

**Trade-offs.** A crack costs a brick or the place. Pressing brick, waiting on a fuse and boring Densestone beside lava are what the strain asks a crew to think about.

**One trouble at a time (#931).** No brick cracks beside a pod while [Scabs](#scab-crust-931-a) are out for it or their lid is over it: the strain stays full and the brick goes when they are done, or after 4 minutes of waiting in any case. Scabs do not set out for a pod with a crack at work beside it, and one that nobody has mended for a minute holds them off no longer. The rest of the layer's troubles are #2732's.

**Knobs.** `LiningStrainTuning`.

## Night vision, fog and water under the surface (#1201, #1213, A)

**Problem.** Vanilla brightens a fog colour to a full channel under night vision (air) and as the eyes adjust (water), unless one channel is exactly 0. Night vision turned every layer's dark fog into bright haze, snapping to black at the unbuilt depth. Water at the top of layer 1 lifted to lavender and gold where the camera blends in the surface, and water blocks above layer 4 were vanilla's blue.

**Night vision (A).** It helps you see built layers and does nothing for the dark. It lights rock and ore as far as the fog lets you see, and leaves every fog under the surface as it looks without it. The surface keeps vanilla's night vision. No layer looks different without it. The rule and the options weighed: [ADR 0248](../adr/0248-a-biome-says-how-much-of-night-visions-fog-lift-it-keeps.md).

**Water (A).** The surface's water fog is Topsoil Claims'; its blue at 0 carries into the blend. Every biome tints its own water blocks, toward its rock or its fog, lighter than the fog so a pool still reads as water in the lamps. None keeps vanilla's `#3f76e4`. Layer 4's four tints are in the Drowned Deep's table. Under water in a biome of ours, vanilla's mote takes the biome's tint (#2453).

| Where | Water tint |
|---|---|
| the surface's biomes, Topsoil Claims | `#8c6c40` |
| Stone Benches | `#7c623c` |
| Deep Claim | `#6c5434` |
| Upper Levels | `#5a7c6a` |
| Shift Change | `#4e6e5e` |
| Prospectors' Run | `#44605a` |
| the Quiet | `#3a566a` |
| the Spore Fields | `#3c746c` |
| the Garden | `#44607e` |
| the unbuilt depth | `#101418` |

**Tuning knobs.** Each biome's `effects.water_color`, `water_fog_color` and `night_vision_fog_lift` (1 gives vanilla's haze back).

## The story below layer 2 (#2752)

The script's T19 to T33 ([transmissions.md](../lore/transmissions.md)) fire on the zones and breaches of layers 3 to 5.

- **Never in the way.** A transmission or a line of Hal's waits, undrawn and untyped, while a screen is open, and while the player or the pod they are in has a creature on it, lies wrecked, or has a warning up that costs life or hull. Whether a creature has hold of them is the server's answer (`PlayerHolds.any`), told to that player's client as one synced flag (`HeldFlag`), so a new creature needs no change in the overlay. Every warning of the pod's readout counts but those that may stand for a whole climb (`PodStatusHud.PATIENT`: load, soot, fuel or a rack running low); so does the low-hull alarm, and on foot the suit's air from amber down. A new warning holds a message unless it is added to that list. A message also waits while a woken boss's fight is with the player (#2804), from the waking until the boss is driven off or sleeps, or the player is out of it, so it does not lie over the boss's warning. Which fight is with whom is one server answer (`BossFights`), where each boss registers its own test, synced to the player alone as a flag of its own (`BossFightFlag`): the next boss needs no change in the overlay. The Hush's is the crowd in its hearing while the Badger is awake, the Undertow's everyone in its waters until it sinks, and the Great Listener's everyone in the ring of its lair until it leaves. Spectators, the creative and the dead are in no fight. A message that waits cannot be dismissed, because nobody has seen it, and counts as not there for popups, the drone and the dismiss key. It comes back after 3 seconds with nothing to wait for (`calmTicks`), so a warning that comes and goes does not make it flash. A replay asked for in the comms log never waits.
- **Passed messages (A).** Where a crew's deepest point is past messages that never fired, and they are of more than one depth, all are fired at once: each pays its bonus and goes into every member's comms log, and only the deepest plays, saying how many came. It is one rule for a world older than the messages and for a crew that flew past a zone. Messages of one depth are left to play as a member stands there ([ADR 0324](../adr/0324-a-crew-past-its-messages-is-caught-up-in-one-go.md)).
- **The pay is said.** Under a message that pays is one line, "Personnel bonus: $N", and after a catch-up what all of them paid; the comms log has the line under its entry.
- **B4** is $10,000, paid by T29 and T30. A dive in layer 5 brings home from <!--fig dive geode_fields: ores for {}-->$31,000<!--/fig--> in the Geode Fields to <!--fig dive singing_halls: ores for {}-->$120,000<!--/fig--> in the Singing Halls, so B3's $500 would not be noticed there. Both are paid to any charter that reaches layer 5, a new one flown there included: $20,000 is worth that trip.
- **`[DEATHS]`** is the charter's Continuity Events: each death of a member while on the charter, counted from the release that added it. An older charter starts at 0.
- **`[CREW]`** takes the members' names in turn, the reader's own first, round again for a crew of one.
- **Echo lines** are on the Company's headers in layer 5, the sender's name reversed by the code.

**Knobs.** `TransmissionTuning` (bonuses, poll); `transmissions.json` (triggers, framing, a closing line of its own, italics); `PodStatusHud.PATIENT`.
