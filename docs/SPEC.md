# Deep Charter: vision and feature spec

Vision spec — settled 2026-10-06; numbers pending. Lore settled 2026-10-07 in [LORE.md](LORE.md).

The opening was redesigned on 2026-12-22 ([#2193](https://github.com/pkeppeler/deepcharter/issues/2193), [ADR 0200](adr/0200-no-craft-stands-before-the-first-upgrade.md)). Text marked **planned (#N)** is decided and not built: until issue #N lands the build does not do it, and sentences with "today" say what it does instead.

Terms in **bold** or capitalised as glossary terms are defined in [CONTEXT.md](../CONTEXT.md). Original game numbers: [REFERENCE.md](../original_flash_game/REFERENCE.md).

## 1. Vision

Deep Charter is a total-conversion Minecraft mod: Motherload (XGen Studios, 2004 Flash game) crossed with Terraria and Minecraft, with unlimited depth. Mod ID `deepcharter` (permanent, baked into saved worlds); the display title may change before a public release.

Pillars, ranked. The higher one wins a conflict.

1. The upgrade loop
2. Dread and mystery
3. Exploration through layers
4. Sandbox building

## 2. Audience, platform and assets

- **Audience:** the user and friends, co-op multiplayer from day one. Designed so it could be released publicly later.
- **Group size:** 2–4 core, up to about 8 supported.
- **Platform:** Fabric, Minecraft 26.3 (unobfuscated, Java 25). See [ADR 0002](adr/0002-fabric-on-26-3.md).
- **Distribution:** one Modrinth modpack (the mod plus Sodium and Lithium), installed through Prism or a similar launcher.
- **Recommended optional client mods** (never required; PR #234, [art direction](design/art-direction.md)): a dynamic-lights mod (LambDynamicLights) so held lamps and moving pods light the world smoothly, and an opt-in custom shader pack through Iris on OpenGL (Iris crashes on 26.3's Vulkan backend). Players without them see the plain ledgered light.
- **Servers:** dedicated servers supported from day one. Hosted on the user's Mac first (friends outside the home network need port-forwarding or a tunnel); a rented host later.
- **Assets:** our own. The friends build uses a private resource pack with the user's extracted original Motherload music and sounds; it is never published. Soundtrack sourcing for a public build is open (possibly one per layer).

## 3. World

### Surface and colony

- **Surface:** our own regolith plains, craters and terraced mesas, under a sky held at deep night, with the fog kept far (#1606, [art direction](design/art-direction.md), [ADR 0120](adr/0120-the-surface-sky-is-held-at-the-deep-night-with-the-dusks-fog-distances.md)). It is dry and bare: no sea, no grass, no trees, no animals, within the tall-world limits of [ADR 0029](adr/0029-the-campaign-is-one-tall-world-and-the-uncharted-chain-joins-through-seams.md). No monster lives on it, vanilla or ours: the colony's emptiness is the dread ([CREATURES.md](CREATURES.md#surface), decided in the creatures session on 2026-11-21, which replaced the plan to reskin the vanilla night monsters). The surface has no ore and no vanilla ore is promised near it: early metal is salvage (see Bootstrap in section 4, [ADR 0047](adr/0047-the-surface-has-no-ore-the-bootstraps-metal-is-salvage-and-the-yard-is-a-biome.md)), and the first ores are the layers'. The only life on it is pale fungal stalks on crater floors and in patches among the salvage crates (#855). No villages or settlements besides the colony. No Nether or End; the depths replace them.
- **Never called Mars:** the world may look like Mars, but the game never calls it Mars (lore guardrail).
- **Colony:** one derelict mining colony per world, at spawn, named Prosperity. One gate fuse, put in once per world, starts its other terminals for every charter (below).
- **The dark town** ([ADR 0204](adr/0204-one-fuse-powers-the-town.md)): every Company lamp, floodlight, lit sign and glowing panel but one is out and the terminals are dead. The chapel candle and one emergency lamp in the Continuity Office are the only lights in town, and the Continuity Office is always on. There are two contract terminals with the same job: the road head's is lit from the start, and the town's is dark with the rest and comes on with the gate. A world built before the road has only the town's, lit from the start. The burned-out bar is open for food. No monster spawns in the dark town. A fuse in the breaker at the west gate lights the town outward from the gate over a few seconds and starts the pump, ore processor, upgrade terminal, repair station and hangar, for every charter. The fuse lies in a box beside the breaker, and in the hauler's toolbox on the road; each gives another to anyone who carries none while the power is off.
- **The Haul Road** ([#2200](https://github.com/pkeppeler/deepcharter/issues/2200)): in a new world the west road runs on from the colony to a road head, far enough out that the town is a dark shape on the horizon. Its stops, in order: the road head with the lit contract terminal; a broken-down hauler with a lamp, a fuel can and the gate fuse for each player; a dead dig site with the motor pool (a row of parked Moles) and an old shaft over a visible vein. Lamps light one by one ahead of a player who has signed on. The stops hint that everyone left at once: lunches laid out, lamps left behind. No bodies and no explanation.
- **Buildings wake by fuse ([ADR 0210](adr/0210-a-building-wakes-by-its-own-fuse.md)):** a building with a breaker is shut and dark until its fuse is in, and its door names what it needs and roughly where that is. The fuse is found in the dig when the dig first makes you need the building. A fuse powers its building once per world, for every charter. The upgrade terminal sells a replacement for each, so a lost one never blocks and a fuse is never a story lock. **Nothing a player needs to recover from a loss is ever locked once the gate has power.** No fuse found in the dig locks repairs, restores, the tug, respawn or food. The gate fuse, the first thing a crew does, starts the repair station and the hangar. A building's service that needs a pod appears on the terminal the pod already parks at, so only on-foot shopping moves to a new place. Built so far: the Pay Office and the Personnel Office. The Pay Office's fuse comes with the first tow (#2204); the upgrade terminal sells one once it has been handed over, or to a charter past layer 1. A world whose town was lit before it had a door keeps it open.

| Depth | Building | What it gives |
|-------|----------|---------------|
| The gate | Pump, ore processor, upgrade terminal, repair station, hangar | The core loop |
| Middle of layer 1 | Pay Office, as the Company Store | Explosives, hull patches and suit tiers (they move there from the repair station) and tow cables (only crafted today). The reserve tank moves to the fuel pump |
| Bottom of layer 1, where lava starts (#2206) | The Brickworks | Slag bricks and crate pressing, on the ore processor's screen |
| Top of layer 2 (#2207) | Personnel Office | Repeatable work orders (on the ore processor's screen), the records board |
| Layer 3 (#2208) | Hoist House | The pads: fast travel to outposts |
| Layer 5 or deeper | Bunkhouse | Open: a lore session decides |

- **Conduit:** an undiggable Company pipe runs from the colony's ore processor straight down through every layer, at the same coordinates in each, ending in the Furnace. It is a landmark and the story's first clue ([LORE.md](LORE.md#8-prosperity)).
- **Width:** unlimited, no border.
- **Performance:** world height drives cost, because Minecraft generates whole columns. Keep layers about 256 blocks or less, and deep dimensions no taller than they need (up to 4,064, one dimension's limit, [ADR 0085](adr/0085-depth-is-one-axis-over-a-stack-of-tall-dimensions-and-the-dimension-machinery-stays.md)). If world files grow large, add a tool to trim unvisited chunks.

### Layers

- The underground is a chain of layers. Each layer's floor leads into the top of the next.
- The surface and story layers 1–8 share one tall dimension, the **campaign world**. A layer is a Y band with its own ambient light, fog and sky, set by biome. The depth readout is computed: layer offset plus local Y. See [ADR 0029](adr/0029-the-campaign-is-one-tall-world-and-the-uncharted-chain-joins-through-seams.md).
- Layers vary in thickness.
- **Zones:** each layer has 2–4 zones. Ore value, hazards, creatures and atmosphere step up between zones.

### Breaches

- A breach is a crust at each layer boundary. It is a soft gate: any drill can get through, slowly and painfully (heat, hull damage).
- Crossing is an event: rumble, a transmission, new music. There is no teleport and no fade.
- You can go too deep too early, and you will regret it.

### Seams and grained crust

- Below the campaign world, the worlds are up to 4,064 tall, the limit of one dimension ([ADR 0085](adr/0085-depth-is-one-axis-over-a-stack-of-tall-dimensions-and-the-dimension-machinery-stays.md)). Each joins the next at a **seam**: a fast background swap. The pod carries all its riders.
- A seam at a layer boundary sits in a **grained crust** (working name; the lore session names it). It has a vertical grain and flexes on a slow pulse. Rules: no sideways digging, placed blocks crumble, fluids are absorbed, and anything that stops in it is squeezed. A seam mid-layer sits in a plain slab of ordinary rock, with none of these rules.
- Seed-chosen **decoys** (set so that about a third of restricted crusts are seams) follow the same rules, so a seam at a layer boundary cannot be told from a decoy.

### Story layers

About 8 story layers, roughly 6–8 hours each: a 60+ hour campaign, finale at the bottom of the last. The campaign world ends at the finale's floor, where a seam leads to the Ramp. Themes are settled; each layer's lore, zones and beats are in [LORE.md](LORE.md#11-layers).

| # | Name | Theme |
|---|------|-------|
| 1 | The Claim | Dirt and stone, first ores (Ironium, Bronzium, Silverium, Goldium, Platinium), previous miners' abandoned shafts. Teaches the loop. |
| 2 | The Old Workings | Collapsed colony mine levels, rails, salvageable pod wrecks (including the Prospector wreck), first garbled transmissions, something moving in the dark. Ores: Cobaltium, Einsteinium, Cicatrium. |
| 3 | Fungal Hollows | Huge caverns of glowing fungi (natural light), spore-gas hazards, first real on-foot exploration. Ores: Fermium, Mendelevium. |
| 4 | The Drowned Deep | Flooded caverns and pressure (a Subnautica nod). The pod needs seals. The lost miners' story plays out here. Ores: Nobelium, Lawrencium. |
| 5 | The Lattice | Crystal and geode, emerald and ruby. Sound resonance attracts things; scanner interference. Ores: Emerald, Ruby. |
| 6 | The Magma Belt | Lava rivers and heat; the radiator becomes vital. The employer starts saying "turn back". Ores: Rutherfordium, Dubnium. |
| 7 | The Ossuary | Colossal bones and ancient structures, things that aren't fossils. "THE EYES." Ores: Seaborgium, Amazonite (the jackpot). |
| 8 | The Furnace | Head Office, the employer's true factories; the reveal; the final boss and the choice. |

### Ramp

A few hundred blocks at the top of the first uncharted world, below the seam at the finale's floor, where drilling gets exponentially harder. You can continue, but it is not worth it. It makes the end of the campaign obvious.

### Uncharted layers

- Below the ramp, without limit: a chain of deep dimensions, each up to 4,064 tall. Remixes of story-layer themes, each much harder than the one above; rewards grow far more slowly than difficulty.
- A bragging-rights grind for the records board.
- The altimeter reads "UNCHARTED".
- No rated materials exist for them, so no outpost there can be made habitable.

### Splice rule

- A layer's content is fixed the first time any charter breaks into it.
- An update adding story layer N+1 splices it in as a new world at the seam between the finale and the Ramp. The seam moves to the new world's floor; it is not a seam inside the campaign world. Breaking through N's floor leads into the new layer; its floor leads into whatever already existed.
- Nothing built is lost. Existing layers keep their terrain; their depth readings shift.
- Players already down there get a "the depths moved" story event.
- No shaft can reach a spliced layer early, so pre-mining is impossible.

### Darkness

- The darkness comes from each zone biome's ambient colour, darker with depth; the dimension's own ambient light is 0.
- Pod lights are a component track. On foot, the suit lamp runs on a battery.
- The original was fully lit; Minecraft's real darkness adds to the dread.

## 4. Core loop and progression

### The opening

Planned (#2193). No craft stands before the first upgrades, and a new player is digging within minutes ([ADR 0200](adr/0200-no-craft-stands-before-the-first-upgrade.md)).

| Minute | What happens | What it teaches |
|--------|--------------|-----------------|
| 0 | Dark. One lit machine, the contract terminal. Sign on. | Who hired you |
| 1 | Lamps light one by one down the Haul Road. A broken-down hauler holds a lamp, a fuel can and a fuse. | Light, salvage |
| 3 | A dead dig site with a row of parked Moles. Fuel yours and climb in. | The pod is yours |
| 5 | Drill the old shaft to a visible vein, fly out. | Drill, hold, rotor, fuel |
| 8 | Drive to a blacked-out Prosperity, put the fuse in the gate breaker, and the town lights up. | You brought it back |
| 10 | Sell the haul, buy a scanner. | Sell, then upgrade |
| 12 | First real dive, from the dig yard. | The core loop |

- It fails if a new player is not on their first real dive by minute 20. The server logs each player's play time to their first pod, dig, sale, upgrade and dive, and `/deepcharter rampup` prints them (#2199; `RampUpMark` says what each means). No modelled figure stands in for that measurement.
- **Pod before town**, after about three minutes on foot. A new player first spawns at the road head (#2201); respawn stays the Continuity Office.
- **Each player is issued a Mole** (#2196; section 7, Getting more pods), nearly dry and dented at the motor pool (#2201, #2256): the hauler's can brings it to one tank, and the repair station mends it from the first haul. The first vein always holds a haul worth at least a tier 1 scanner, for each player.
- **Money:** a Mole and one tank of fuel at the start, no cash, and four biofuel (12 L) in the player's pack with their first Mole, to put in the fuel slot when the tank runs low: nothing refills the tank until the player puts fuel in (#2254); a player who walked the road gets them when their Mole first stands in the lit town. The first haul always covers the scanner, then there is something worth buying every second or third dive in layer 1 (user, 2026-12-23, #2193; #2316 says how the balance is judged).
- **Hal guides the player on the pod radio** from the first boarding (#2203).
- **The first tow is a paid job** (#2204): a wrecked Mole in the middle of layer 1 holds the Pay Office's fuse.
- **Late joiners and repeat worlds:** everyone can walk the road, or report straight to Prosperity from the road head's terminal and still be issued a Mole (#2201).

### Bootstrap

Today's opening, which the plan above replaces. The salvage, stalks and crafting stay for tools, building and outposts.

- Start from the colony's salvage and fungal "wood". This replaces "start like normal Minecraft" on the user's art direction ([art direction](design/art-direction.md) section 11, decided with the user on 2026-10-08, issue #225, PR #234; built in [#245](https://github.com/pkeppeler/deepcharter/issues/245)). Salvage crates supply wood, cloth and scrap (scrap iron and scrap copper, melted in a furnace) and redstone. They are littered round the colony within a set block radius, not only at it (none stand on the pad or its margin): the radius is one number, `min_inclusive` and `max_exclusive` of `data/deepcharter/worldgen/density_function/surface/yard.json`: a ring from 100 to 160 blocks, which starts past the colony's pad and its graded margin. Hardy alien fungal stalks on crater floors, in patches among the crates, and in the caves of layer 1, are gatherable stand-ins for trees: a stalk presses into four planks, burns, and chars to charcoal. Stalk planks make every building piece vanilla makes from one named wood, in the stalk's own look, but no boat, since the surface has no water, and nothing that takes a stripped log ([#2270](https://github.com/pkeppeler/deepcharter/issues/2270)). A new player reaches tools and a light with no tree and no ore. One crashed supply lander, with a derrick's mast beside it, lies in the ring off to one side of the Haul Road in each new world, and breaks into the same salvage ([#471](https://github.com/pkeppeler/deepcharter/issues/471), [ADR 0252](adr/0252-the-crashed-lander-is-set-down-by-the-colonys-build-and-breaks-by-hand.md)).
- The first scanner is bought, not crafted: the first haul pays for tier 1 at the upgrade terminal (section 7, Scanner; [ADR 0200](adr/0200-no-craft-stands-before-the-first-upgrade.md)). The handbook asks for it in chapter 3 as the first part to buy, and in chapter 4, Seeing Below.
- Bring the town back with one fuse (section 3): the pump, ore processor, upgrade terminal, repair station and hangar start together, and the employer gets in touch. Nothing is crafted for it. A Mole runs on the fuel it was issued, or on solid fuel, until then.
- Each player is issued a Mole, free, in the colony hangar (#2196; section 7, Getting more pods). The first one issued in a world is the hangar's derelict, MOLE-0001.

### Economy

Progression is money: sell ore at terminals, buy pod upgrades. The first haul buys a scanner (#2195). The fuse comes before it (#2198). Crafting remains for tools, building and outposts.

- **Debt:** a charter that cannot pay for a tug, or for the restore of a pod it had, takes it on debt, and every write-off goes on debt. Half of every sale pays the debt until it is clear, and the money line, the terminals and the sidebar show it. The ore processor shows how each sale and work order pay divides, before and after. The tug is always sold on debt, whatever is owed. Nothing else is. The last member of a charter that owes cannot leave it.

- **Ore:** a physical, heavy, non-stacking item. Carrying it on foot slows you sharply, so the pod is the hauler. Ore can be stored, handed over and sold at terminals.
- **Cargo:** the cargo bay has a set number of slots. Weight reduces lift; too heavy to take off means dumping ore.
- **Ore names:** original-style (Ironium, Bronzium…) for shallow tiers, new minerals deeper: two sale ores a layer from layer 2 to 7, each about 1.6 times the price of the one below, Amazonite twice the step as the jackpot, and none new in layer 8 ([the ore ladder](design/mechanics.md#the-ore-ladder-1685-adr-0143), [ADR 0143](adr/0143-the-ore-ladder-is-two-sale-ores-a-layer-in-a-sliding-window.md)).
- **Prices:** fixed base prices, plus employer work orders ("deliver 20 X for a bonus") that can carry story beats.
- **Numbers:** upgrade costs and ore values start from the original's ([REFERENCE.md](../original_flash_game/REFERENCE.md)), scaled to fit, then tuned in playtesting.
- **Catalysts:** every chassis after the Mole, and every couple of component tiers, also needs a rare material found in one specific layer, on top of money. The Mole needs none ([ADR 0117](adr/0117-each-charter-member-crafts-one-mole-and-a-wreck-keeps-its-owners-place.md)).
- **Records board:** at the colony, in the Personnel Office, one entry per charter: deepest breach, wealth hauled, wrecks salvaged and so on. No single score.

## 5. Employee Handbook and teaching the rules

The **Employee Handbook** is a company-issued onboarding manual.

**The handbook does not teach** ([ADR 0208](adr/0208-one-objective-line-says-what-is-next-and-the-handbook-is-a-reference.md)). It opens nearly empty and gains a short page after the player does the thing it covers. One **objective line** on screen names the next thing to do, with an arrow and a distance where it has a place, on foot and seated; the dismiss key (Z) hides it until the key shows it again. Each control is named on the line where it is first needed, with its bound key. At most 150 words are required reading before the first dig.

- **Getting it:** every player is given it on joining, before any charter, and gets another if it is lost. It is bound to you. Open it from the item or a keybind.
- **Terminals:** colony and outpost terminals also show the charter's open Directives.
- **Scope:** today the onboarding chapters cover the bootstrap and layers 1–2 as a linear, explicit tutorial: no cryptic wording, no side chapters, no helpdesk. The Directives are shown as a **quest map**, and earlier miners' pencil paths continue it past layer 2 ([ADR 0065](adr/0065-the-handbooks-directives-are-a-quest-map-and-earlier-miners-pencil-paths-continue-it-past-layer-2.md)).

### Chapters

1. Signing on, the gate fuse and boarding your Mole
2. Flying and drilling
3. Selling, buying the first part and refuelling; camp and salvage work is a page here
4. The scanner
5. Layer 1's hazards
6. Your first breach
7. Salvaging the Prospector wreck in layer 2, ending at layer 2's floor

No Directive up to the first purchase needs a crafted item ([ADR 0206](adr/0206-the-first-chapters-follow-the-first-run-and-ask-for-no-craft.md)).

### Voice and visibility

- **Voice:** the employer's cheerful corporate voice. Previous miners' handwritten margin notes tell a different story. The handbook is "revised" five times as the story turns. Revisions change its tone, never its rules. Text, margin notes and revisions: [lore/handbook.md](lore/handbook.md).
- **Visibility:** show only the road just ahead, and never spoil.
  - The current Directives are explicit.
  - The next chapter shows its title and Directive list on its own tab. The current chapter's map does not preview it.
  - Anything further ahead is a redacted shape with a CLASSIFIED stamp.

### After layer 2

- The official chapters end with "Further documentation is restricted to Senior Personnel."
- From then on the back section fills only with **Notes** found in the world: wreck logs, torn pages, miners' scribbles.
- A Note picked up by anyone in a charter goes into every member's handbook, unread for each person.
- Using a Note in the world opens it to read, charter or not. A player on no charter is told to found one at the contract terminal to file it.
- Each Note also draws a **pencil path** on the pencil sheet (below), from earlier miners. It completes when the charter reaches the place the Note points to: a cache, a wreck or another Note. The place is the payoff; there is no claim button. A pencil path is not a Directive.
- The paths sit on one fixed **pencil sheet** after the last chapter (nothing drags or zooms), in Roz's green pencil: a box for the Note, a dashed line, an x at the place. The sheet exists once a Note has drawn a path.
- The first version ships two paths from existing Notes: N07, the prayer card, to the Prospector's wreck, and N10, Ines's log, to the Kells' shaft. More come with lore sessions. A wax cylinder found where a path ends ([#864](https://github.com/pkeppeler/deepcharter/issues/864)) is a payoff of the same kind, added with the cylinder.
- Revisions may also add stamped pages: a disciplinary notice, the Chairmen's Book or the Ledger. They carry no rules ([lore/handbook.md](lore/handbook.md#revisions)).

### Directives and progress

- **Directives** are the handbook's objectives, shown as a **quest map**: a tab down the side for the intro and one for each chapter on every page, and each chapter opens on a fixed flowchart of its steps, with its text under them (#2788): nothing on it drags, pans or zooms (playtest 3, #962). They complete automatically from game events: item obtained, block placed or repaired, layer entered, item crafted, or a custom trigger from our code.
- A step's card shows its instruction, a link to the sheet with its own text when that is not under the steps, and, when the step asks for an item (obtained or crafted), that item with its count and progress. It never lists the item's ingredients. A click on the item opens its recipe, as in the GregTech: New Horizons questbook (BetterQuesting). The chapters' texts are a short reference, each bound into the book once its step is done or its thing is met.
- The handbook's controls pages sit behind the chapters, each arriving with the step it covers, with each key read live from the player's bindings, so a rebind shows.
- A completed step shows a themed popup. The one thing pinned on screen is the objective line. The book opens where the player left it, and L opens it as well as H.
- Directives give no rewards. The employer's transmission bonuses still exist separately.
- Progress is shared by the charter, with personal read marks for each player.
- **The first step is a charter** ([#1585](https://github.com/pkeppeler/deepcharter/issues/1585)): chapter 1 opens with founding a charter or joining one at the contract terminal, and every other step waits on it. A player on no charter completes no Directive. A new player signs on at the road head's terminal.
- **Before a charter:** founding or joining carries the player's recipe discoveries and found Notes into the charter. A joiner takes the charter's Directive progress. Directive progress a player saved on no charter before #1585 carries into a charter they found.
- Terminals might show the same map later, in CRT style (an idea).

### Three channels

One job each. They can point at each other; a transmission can unlock a handbook chapter.

| Channel | Job |
|---------|-----|
| Handbook | A reference and a record of Directives; the objective line says what is next. |
| Work orders | Repeatable money tasks. The repeatable ones start when the Personnel Office wakes; the Founder's hands order stays from the start. |
| Transmissions | The story. The comms log (K) keeps every one received. |

Hal is the voice on the pod radio from the first boarding, with a line at each new thing (boarding, drive, drill, first ore, flying out of a bore, the dark town, the lights, a first hard landing). He talks to the player who is driving, once each. His lines never hold the screen.

### The world is a mystery; the rules never are

There are no Directives after layer 2, only pencil paths. Each new mechanic is explained the first time you meet it:

- A **Spec sheet** when you craft or buy something, for example a pad's power cost or a material's heat rating: a small corner slip names it and the key that opens it, so a first craft never stops play. It is the item's page in the **parts catalogue**, and can be looked up any time after.
- A one-time HUD or scanner warning on first exposure, such as "PRESSURE EXCEEDS HULL RATING".

The story stays in Transmissions and Notes.

Implementation: [ADR 0005](adr/0005-build-our-own-handbook.md); research in [research/handbook-build-vs-reuse.md](research/handbook-build-vs-reuse.md).

### Parts catalogue

Our own EMI-style viewer, styled as a Company parts catalogue ([ADR 0066](adr/0066-we-build-our-own-parts-catalogue-and-the-server-sends-each-player-only-their-charters-known-recipes.md)). It sits beside inventory screens. R on a hovered item shows its recipes, U its uses. It has search, favourites and a "craftable now" filter. Vanilla's recipe book is hidden.

- A recipe is **known** per charter. It becomes known when a quest step that asks for its item becomes current, or when anyone in the charter obtains the item or one of its ingredients. Vanilla items follow the same rule.
- The **rescue gear** is known from the start (#2261): the tow cable, the lead, string from salvage cloth, iron from scrap iron, and the crafting table and furnace. A tow is the way back from a wreck, so its recipes wait for no quest.
- Only what the campaign world yields exists. A recipe that needs or makes an item the world has none of is disabled, vanilla's included, and such items are left out of the catalogue and the creative tabs. A tag ingredient such as "any planks" shows only the members the world yields ([ADR 0093](adr/0093-recipes-and-items-the-campaign-world-does-not-yield-are-removed-by-a-derived-allowlist.md)).
- Unknown recipes still craft. The server sends each player only their charter's known recipes.
- The catalogue never stops at a dead end (#1955). Looking up an item whose recipe is not known yet names an ingredient to carry to learn it, shown as a cell that opens that ingredient's own recipe; an item no recipe makes reads NOT CRAFTED. For this the server also sends which items unlock each recipe, never a recipe's shape.
- A **search** also names items whose recipe is not known, greyed, and a click says what to carry (#2261). It never names what is from below layer 1, and no item a recipe does not make.

## 6. Charters

- The employer issues charters. At the colony's contract terminal a player either:
  - founds a charter (names it, becomes its Director; it gets its own account), or
  - signs on with an existing charter as crew through an Employment Contract.
- **Charters are open by default** ([#2197](https://github.com/pkeppeler/deepcharter/issues/2197)): one press joins, and the Director can turn approval on, which makes each new player an application the Director approves. Turning it off again signs on everyone waiting. A charter saved before this keeps asking for approval until its Director opens it.
- A new player in a world with the Haul Road starts at its head and signs on there ([#2201](https://github.com/pkeppeler/deepcharter/issues/2201)).
- Anyone can leave and found their own.
- The Director can remove a crew member at the contract terminal, with a second press. It works as leaving does, and a player in no charter can still drive the Mole they hold ([ADR 0211](adr/0211-the-director-removes-crew-on-leavings-path.md)).
- Each charter has its own account, pods, components, outposts, pads and story progress.
- Charters run in parallel and are friendly: no PvP, no contested ore. Competition might come in a later update.
- No money transfers between charters. Components are company property: bound to the charter and serial-numbered; installing another charter's parts voids them. Handing ore over physically is allowed.
- Outposts and pads belong to a charter, with a toggle to share them with other charters.

## 7. Pods

A pod is a vehicle with seats. There is no walkable interior while it moves. See [ADR 0004](adr/0004-pods-are-vehicles.md) and [research/walkable-pod-interior.md](research/walkable-pod-interior.md).

### Chassis

| # | Chassis | Seats | Where it comes from | Built for, and leaning |
|---|---------|-------|---------------------|------------------------|
| 1 | Mole | 1 | Issued to each player, free | Layers 1–2 |
| 2 | Prospector | 2 | Wreck in layer 2, at the end of onboarding | Up to layer 3. The first crew seat (navigator) |
| 3 | Badger | 2–3 | Wreck in layer 3 or 4 | Up to layer 4. Adds the operator seat; leans toward the drill |
| 4 | Hauler | 3 | Wreck in layer 4, at the head of Convoy Nine | Up to layer 5. Leans toward cargo |
| 5 | Crawler | 3–4 | Wreck in layer 6 | Up to layer 7. Leans toward armour against heat and pressure |
| 6 | Behemoth | 4–6 | Wreck in layer 7 | Everything below. Anchor mode |

- **A ladder with leanings:** each chassis is generally better than the one before, but each leans somewhere, so older chassis keep a job in a fleet: the old Hauler becomes the tender pod, the old Prospector the spotter.
- **Mole:** the first pod, capped for layers 1–2. Every player is issued one, and the first issued in a world is MOLE-0001.
- **Anchor mode (Behemoth):** parked and anchored, it unfolds into a small walkable temporary outpost (beds, storage, one terminal) and packs up to move. Walking only while anchored.

### Components

- Tiered parts installed in a chassis: drill, hull, engine, fuel tank, radiator, cargo bay, scanner, lights.
- They move over when you change chassis: with both pods parked at the hangar, the console's Move Parts puts each track's better part on the bigger pod and swaps the part it replaces back to the smaller one, so nothing is lost. Parts keep their charter and serial ([#1681](https://github.com/pkeppeler/deepcharter/issues/1681)).
- Each chassis caps component tiers: a part above the cap works at the cap. Restoring a salvaged chassis takes money plus catalysts.
- **Tier 1 is for sale (#2195):** the upgrade terminal sells every tier of every track, tier 1 too (the scanner's is $100: buy a scanner first, any four ores pay for it). No recipe makes a unit. A unit a player holds, a deep crate's unit and the find-set reward units still fit by use.
- The upgrade terminal sells a pod no tier above its chassis cap, and sells each tier only over the charter's tier below. The geophone (the passive listener until #928), a layer 3 shop part (user decision of 2026-12-04, #1028), is sold only to a pod with a navigator seat (A) ([ADR 0145](adr/0145-the-passive-listener-is-the-one-part-whose-tier-1-is-sold-and-it-needs-a-navigator-seat.md)). A purchase trades in the part it replaces: it is used up, for a quarter of its worth off the new part (user decisions of 2026-11-27 and 2026-11-28, #1672, #1610, #1661).

### Getting more pods

- **One issued Mole each:** each player gets one Mole, free, with no parts to craft. A player's first one comes with a full tank, an empty fuel slot and four biofuel in the player's pack; a write-off's replacement and a bought Mole bring none, so scrapping one is never a way to get fuel. A player's first one stands at the Haul Road's motor pool, nearly dry and dented, when they reach it on a charter, and four biofuel go into its owner's pack when it first stands in the lit town; in town, and for every later one, it is put in the hangar bay, fuelled ([ADR 0213](adr/0213-a-new-player-arrives-on-the-haul-road-and-draws-a-nearly-dry-mole-at-the-motor-pool.md)). The one place a player stays: leaving, rejoining or founding a charter issues no second one, and the Mole goes with its owner to the charter they are on.
- **Towing is the way back from a wreck, and it is meant to be the best way:** for any pod the crew had, tug and restore together cost a tenth of giving it up, by the depth it was lost at, and go on debt if need be ([ADR 0250](adr/0250-a-lost-pod-is-priced-by-the-depth-it-was-lost-at.md)). Giving one up costs far more (Write-off, below). Giving up means writing off a wreck left behind: one towed home and scrapped keeps its parts and hold.
- **The wreck keeps the place:** a Mole that is wrecked keeps its owner's one place, and a second cannot be had while it exists. The wreck frees the place when it is towed home and restored or scrapped at the hangar, or written off from anywhere for debt. Nothing scraps a wreck from afar.
- **The wreck keeps what was in it:** the fitted upgrades and the hold's ore stay in the wreck, and what each crew member carried moves into the wreck with them, so it is not lost to a fall or a fire; it goes back to the player who carried it, or to the Mole's owner if they are away. A new Mole starts bare, so recovering a wreck is worth more than replacing it.
- **Write-off:** any pod a crew had can be given up, with no wait and no ore. It adds to the charter's debt (section 4; its cash is not touched) by the depth the pod was lost at, from $2,000 in layer 1, destroys the wreck with its parts and cargo, and brings a bare pod of the same kind at once. A tow part of the way up does not lower the price. A pod that still works cannot be written off. Scrapping a wreck at the console and taking a new Mole costs no less than a restore.
- **No wreck decay:** a wreck stays until someone restores, scraps or writes it off.
- **Rescue tug:** the hangar console sells a one-use tug for about a Mole restore's price: a tiny pod with one seat and no drill that tows any pod a Mole can tow, a wreck or a working pod, under the same rules on whose pod it is, except a working pod loaded past what it could climb with itself. It burns fuel as any pod does and strands when it runs dry. Its one kind of part is a fuel tank, in the Mole's tiers: a stock tug reaches the upper layers, a bigger tank deeper. There is no cap on tugs: a member may buy one whatever tugs they have out, and a tug never keeps a Mole out of the bay. Docking at the hangar uses it up; a wrecked tug is lost, leaves no wreck and never holds a Mole place ([#1627](https://github.com/pkeppeler/deepcharter/issues/1627), [ADR 0129](adr/0129-the-rescue-tug-is-a-one-use-pod-for-one-that-tows-only-a-wreck.md), user decisions of 2026-11-27, 2026-11-30 and 2026-12-22). It comes with a tow cable aboard, and sells on debt (section 4).
- **Wrecks:** more chassis come from salvaging wrecks in specific layers (see the chassis table). Tow one home and pay to restore it, once: from then on it is the crew's, and a loss of it is priced as above. Fees still apply to wreck chassis (money, and catalysts for every chassis after the Mole: a Mole wreck takes money only, and a Prospector takes $2,500 and one Einsteinium, which each wreck bay's locker holds and the repair station sells; #1609, #1679).
- Each pod buys its own components.
- Together these keep a free Mole from being a cheap deep miner: an issued or crafted Mole is a capped Mole, a shallow helper, and the chassis above it come only from wrecks.

### Movement

The original's rules, in 3D.

- Treads on the ground, a rotor to fly.
- Drill down and sideways in 4 horizontal directions. Never up.
- The bore is the size of the pod; bigger pods carve bigger tunnels.
- Only ore is kept; dirt and stone are destroyed. A "keep stone" upgrade is possible later.
- Hard landings cause damage. Drilling slows with depth.

### Fuel and stranded

- Fuel is the clock. It drains even idle while anyone is aboard, faster while moving and drilling. A parked pod with nobody aboard burns none. A beep warns when low.
- Fuel is bought at the pump, which starts with the gate fuse. Coal, charcoal and biofuel held to a pod work anywhere.
- Running dry leaves the pod stranded: powered off and dark until it is refuelled (a fuel item, a fuel can filled at the pump, or a reserve tank) or a crewmate tows it home.
- No one else rescues a stranded pod, for free or for a fee. Not getting stranded is the player's job, and the game guarantees no way out ([ADR 0104](adr/0104-a-stranded-pod-is-the-players-to-get-home-and-the-company-sends-no-crew.md), user decisions of 2026-11-25 and 2026-11-26).

### Scanner

- An early component: a side-view minimap in the HUD, a vertical slice around the pod showing ore in range.
- **Tier 1 is bought like every tier (#2195).** The upgrade terminal sells the scanner from tier 1, stamped for the charter. Tiers are bought in order. A scanner unit from a deep crate, or one a player already holds, still fits by use ([ADR 0200](adr/0200-no-craft-stands-before-the-first-upgrade.md), which replaces the crafted scanner of [ADR 0048](adr/0048-the-tier-1-scanner-is-a-crafted-unit-fitted-by-use.md)).
- Upgrades extend range and detail. Later tiers reveal hazards such as gas pockets, otherwise invisible.
- **Ranges (#1507, user decisions).** Tier 1 sees about 12 blocks across; each tier above takes the range the tier below it had before, up to a tier 5 no shipped chassis takes. Every tier fits a whole-pixel zoom of the cockpit window, so none shows an out-of-range band ([mechanics.md](design/mechanics.md#scanner-ranges-and-the-full-view-1507-a)).
- **Directions ([#2291](https://github.com/pkeppeler/deepcharter/issues/2291), user decision of 2026-12-23).** Tiers 1 to 3 scan one sheet, along the way the pod faces. Tier 4 scans a second one at right angles to it, and tier 5 the whole box round the pod. The explored map takes all of it; the cockpit window shows one sheet at every tier ([ADR 0238](adr/0238-the-best-scanner-reads-its-box-by-the-cube-on-one-budget-for-the-server.md)).

### Camera

Normal Minecraft 3D, first or third person. Taking any seat of a pod switches to the third-person chase view, and leaving restores the view the player had; F5 still cycles it ([ADR 0095](adr/0095-pods-steer-like-a-boat-and-the-pilots-camera-chases-them.md), #1680).

## 8. Crew roles and co-op between pods

**Provisional until the prototype and playtest.**

Goal: crew, not passengers. A seat besides the pilot's should have a real-time job that clearly helps. The pilot can do a weaker version alone, so solo play works but a crew is better.

Passengers are allowed. Example: the Prospector's second seat, until the navigator's sonar exists (decided with the user on 2026-10-11, #200).

| Role | Job |
|------|-----|
| Pilot | The legs: movement, flight, fuel. |
| Navigator | The eyes: active sonar. Pings cost power and are loud enough to draw creatures; echoes are ambiguous (ore, gas, empty cave, something that moved) and must be read. Marks targets on the pilot's HUD. Only the navigator sees past the headlights. |
| Operator | The hands: manipulator arm (grabs artifacts and wall ore the drill would destroy) and charge launcher (clears cave-ins, used in boss fights). A turret comes later. |

- **Seats follow the chassis ladder:** the Mole has 1 seat (pilot), the Prospector adds the navigator, the Badger adds the operator. A rider may take the operator's seat while it is free, so one player or two can use it ([ADR 0260](adr/0260-a-rider-may-take-the-operators-seat-while-it-is-free-and-no-pod-is-left-to-fly-itself.md)).
- **Robots** are components that fill the navigator or operator seat with less skill. Bigger chassis add more systems, so robots matter more as the pod grows.
- Engineer and quartermaster roles are cut for now (or exist only as robots).
- Prototype navigator and operator first.

### Co-op between pods

- **Tender runs:** one pod brings fuel and empty cargo capacity down to a pod that keeps drilling.
- **Towing and winches:** rescue stranded pods, or haul pods too heavy to take off.
- **Infrastructure:** one player builds outposts, pads and lighting while another pushes the shaft deeper.
- **Spotting:** a player on foot or in a second pod scans ahead and marks targets.
- **Cave-in clearing** from above.

## 9. On foot

- Hybrid play: leave the pod to explore caverns, fight and build.
- **Blasting by hand:** a person on foot sets a blasting charge, a shaped charge, dynamite or plastic explosives on a floor or a wall with a right click, then runs clear of the fuse; a thrown charge sticks to the face it hits and blasts into it ([ADR 0126](adr/0126-explosives-drop-from-a-flying-pod-and-charges-are-set-by-hand-on-foot.md)).
- **Hardness:** rock hardens with depth for a hand. An iron pick mines layer 1's first zone, the Topsoil Claims, at vanilla speed; below it a hand tool's break time doubles every 24 rows (about 37 times by layer 1's floor), and Efficiency and Haste stop counting. From layer 2 down no vanilla tool breaks the rock at all, and none ever breaks the breach crust, the grained crust, Densestone or buried scrap: the way through those is a pod drill or a charge (a charge shatters buried scrap and leaves nothing, so only a pod drill brings it home, #1959). The repair station sells two drills that cut rock deeper, slowly, and drop its ore: a hand drill ($8,000, layers 1 and 2) and a rock drill ($16,000, down to layer 3); neither cuts crust or Densestone. The game says what is happening as a pick slows or is refused ([ADR 0131](adr/0131-hand-tools-slow-through-layer-one-stop-at-layer-two-and-dear-drills-go-deeper.md), which supersedes ADR 0069).
- **Environment:** heat, pressure and toxic air outside the pod, worse with depth.
- **Suit timer:** how long you can stay on foot outside a pod or habitable outpost.
- **Suit:** upgraded separately: oxygen and toxins, heat, pressure, lamp battery.
- **Where things are sold:** explosives, hull patches, suit tiers and tow cables are sold at the Company Store (section 3); the reserve fuel tank and the fuel can at the fuel pump. A hull patch is a field convenience: the repair station, never locked, is what mends a hull.
- **Food:** the world has no crops at the start, so the Company feeds a new hand: every player starts with a few sealed Company rations, the ore cars on the colony's track still hold the last shift's tins (a one-time find each), the canteen in the Lamp and Pick gives a ration every time it is used, and a salvage crate sometimes holds one. A fungal stalk cooks into a poor meal on a campfire or in a smoker, so food is renewable ([mechanics.md](design/mechanics.md#company-rations-838-a)).

## 10. Hazards

- Baseline from the original: Densestone (a plain drill refuses it, and no hand tool breaks it, [ADR 0131](adr/0131-hand-tools-slow-through-layer-one-stop-at-layer-two-and-dear-drills-go-deeper.md); a bought blasting charge clears it, [ADR 0050](adr/0050-company-rock-can-be-blasted-and-the-drill-still-refuses-it.md); a shaped charge clears a column of it and a tier 3 drill bites it slowly, [ADR 0052](adr/0052-the-prospectors-best-drill-bites-company-rock-and-a-shaped-charge-clears-a-column.md)), visible lava, invisible gas pockets (damage grows with depth), fall damage, earthquakes. Each layer adds its own.
- Earthquakes (in certain layers) and local cave-ins block a stretch of shaft, small or large, rather than erasing it.
- Ways to clear a blockage:
  1. Climb out and plant explosives, with the suit timer running.
  2. A pod-mounted charge launcher.
  3. Crewmates clearing from above.
  4. Emergency teleport items.
- The original's dynamite and plastic explosives (3×3 and 5×5) return as consumables. Neither clears Densestone. The blasting charge does: set from the seat under the pod, or on the face ahead of a pod square to the rock ([ADR 0121](adr/0121-a-charge-is-set-on-the-face-ahead-of-the-pod-as-well-as-under-it.md)), or by hand on foot, a fuse, a blast. Used in flight, any explosive drops and goes off 2 seconds after it lands ([ADR 0126](adr/0126-explosives-drop-from-a-flying-pod-and-charges-are-set-by-hand-on-foot.md)). So does its dearer cousin, the shaped charge, which clears the whole Densestone column under the pod, or along the facing up to 8 slabs.
- Hazards never delete player-built blocks. Creatures have their own rule (section 13).

## 11. Getting back up

Staged.

- **Early:** expensive emergency teleport items (the original's Quantum Teleporter and Matter Transmitter). They send you to the nearest pad or the surface, and you drop your cargo.
- **Mid and late:** player-built outposts and pads.

### Outposts and ratings

- Built at depth. They host terminals (sell, fuel, repair), pads, beds (respawn point), storage and lights.
- They sell at worse rates than the colony, so the surface trip still matters.
- Every depth has environment ratings: heat, pressure, flooding, quake bracing.
- An outpost built from materials below its depth's rating is uninhabitable (heat leaks in, water seeps in, the suit timer keeps running inside) but never destroyed.
- Rated materials come from that layer's own resources.
- Rated materials also hold against creatures. A creature breaks only placed blocks it can reach that are not rated for the depth, and it does so while nobody is near, so a rated shell keeps everything inside it safe. The game says so on the outpost's spec sheet, its terminal and a placement readout ([ADR 0072](adr/0072-creatures-break-exposed-unrated-blocks-even-while-nobody-is-near.md)).

### Pads

- Teleport only between pads you have built, paired with each other, at a power cost that grows with depth and mass.
- They carry players and pods with empty cargo bays. Nothing mined teleports.
- Built (#2208, [ADR 0217](adr/0217-pads-pair-an-outpost-plate-with-the-hoist-house-and-carry-nothing-mined.md)): a charter sets a plate in its outpost's hall, and the plate pairs with the Hoist House in Prosperity. There is no outpost-to-outpost trip. A trip waits for a 3 second count that moving or damage calls off. Only a person's way home takes debt, and a pad arrival is no depth reached.

The Behemoth's anchor mode is a temporary outpost.

## 12. Death and failure

- Planned (#2205): no fuse found in the dig locks the way back from a loss (section 3).
- Normal Minecraft respawn: the surface, or an outpost's beds. In the fiction this is the employer's Continuity Plan, and each death is a Continuity Event ([LORE.md](LORE.md#8-prosperity)).
- The pod's wreck stays at depth with its cargo, ready for a salvage run.
- Running out of fuel strands the pod (section 7).

## 13. Creatures and combat

Settled 2026-11-21 in the creatures session ([#13](https://github.com/pkeppeler/deepcharter/issues/13)). The full design, with the bestiary, bosses and combat kit: [CREATURES.md](CREATURES.md). Lore hooks: [LORE.md section 14](LORE.md#14-hooks-for-the-creatures-session).

- Rare, unsettling creatures in each layer, plus layer bosses. Dread wins over action.
- **Three families, each with one draw.** Moloch's things come to the dark and take (fuel, cargo, hunger, lamp battery) but never damage a hull or a person. The Sleeper's defences come to the drill (noise, heat, resonance) and hurt; killing one raises the zone's alarm. Gnawers, post-game only, come to the haul and eat.
- **Every mob costs you in the pod and on foot**, and gives you a reason to avoid it. Encounters are rare and costly, seldom lethal: an ordinary mob can cost you the run, a boss can leave a wreck.
- **Encounters scale by pods, not people.** Solo play is tuned with robots in the empty seats.
- **Layer bosses** in layers 3 to 7 guard a chassis wreck or catalyst. They gate the upgrade ladder, not the descent, and each charter fights each one once. Bosses mix pod fights and on-foot fights, by layer.
- **The finale:** phase 1 on foot, where the Chairman can be hurt only in the light of the crew's own lamps; phase 2 in pods, where only the drill and explosives hurt Head Office, which is built from what the charter sold and eats the cargo it takes.
- Pod combat uses mining gear first (drill, explosives, charge launcher), turrets later (from layer 6). On foot: normal Minecraft combat plus suit gear.
- **Placed blocks:** creatures break only exposed blocks not rated for the depth, even while nobody is near (section 11, [ADR 0072](adr/0072-creatures-break-exposed-unrated-blocks-even-while-nobody-is-near.md)).
- The surface has no monsters, and nothing of Moloch's lives below the Ramp.

## 14. Story and transmissions

Settled 2026-10-07. Canon, with spoilers: [LORE.md](LORE.md). Player-facing text: [lore/transmissions.md](lore/transmissions.md), [lore/handbook.md](lore/handbook.md) and [lore/notes.md](lore/notes.md).

Original lore with the original game's shape (a cheerful employer, vanishing miners, orders to turn back, a two-phase boss), expanded and "unabridged". Tone and guardrails: [LORE.md section 2](LORE.md#2-tone).

| Act | Layers | Beats |
|-----|--------|-------|
| 1 | 1–2 | The employer's cheerful Personnel pays bonuses while you bring Prosperity back with fuses; the first garbled relays; something moving in the dark. |
| 2 | 3–5 | Wrecks and relays of the vanished crews; the Employment Contract's fine print is unredacted; the Chairman's name echoes backwards in the Lattice. |
| 3 | 6–7 | The Chairman takes over the charter's account: orders to turn back, every threat with a receipt; THE EYES. |
| Finale | 8 | Head Office, the reveal, the two-phase boss and the choice. |

- **Employer:** H. Colom & Co. H. COLOM reversed is MOLOCH, and the name is in plain sight ([ADR 0098](adr/0098-the-name-is-in-plain-sight-the-secret-is-the-title-and-the-hiring.md)): the game drops the pretence in layers 5 and 8. The reveal is that "H. Colom" is a title worn by a former Director, and that it is hiring.
- **The reveal:** the Company is the lure of a parasite in the heart of a vast sleeping creature whose body is the deep. Everything sold goes down the Conduit to the parasite's Furnace ([LORE.md](LORE.md#3-the-spine)).
- **The finale is a choice** ([ADR 0031](adr/0031-the-finale-is-won-by-renunciation.md), [LORE.md](LORE.md#12-the-finale)). The fight breaks the boss but cannot kill him, and he offers the charter a **Controlling Interest**.
  - **Renunciation**, the true ending: every online charter member lets go of it at the Furnace together, and offline members do not count ([ADR 0096](adr/0096-renunciation-needs-the-whole-online-crew-signing-stays-the-directors.md)). It kills the boss. The charter loses its whole account, and every crew member receives an **Unnumbered Lamp**, a suit lamp that never runs out.
  - **Signing**, by the Director only, is final and permanent. The Director becomes the Chairman, with a payout and a recurring dividend, both paid into the charter's shared account. He carries the Controlling Interest for good, and his suit lamp never works again. The epilogue is grim.
- **Post-game hook:** the Ramp is the wall around the creature's heart, the Motherload. Both endings lead to the uncharted layers below it ([LORE.md](LORE.md#13-post-game)). A splice is the creature stirring ("the depths moved").
- Every change after the finale is presentation for that charter only, never a world edit.
- **Transmissions** go to the whole charter. Most trigger at the charter's deepest point reached; the bootstrap repairs and the finale beats trigger on events.
- **Comms log** (#1615): a key (K) opens every transmission the charter has sent the player, in order, each with when it came (its zone, breach or event), to read again or replay with its sounds. It is the transmissions channel's own screen, not a handbook page. It lists only what has reached the player, so it spoils nothing, and a member who joins later reads the charter's whole log. A garbled transmission stays garbled.
- A personal build could swap in the original's transmission text ([REFERENCE.md](../original_flash_game/REFERENCE.md)).
- **Altimeter:** depth reads in metres, one block to a metre, with the unit m: the cockpit altimeter, the scanner ruler, chat and terminals ([#1604](https://github.com/pkeppeler/deepcharter/issues/1604)). Each layer has its own trick, presentation only ([LORE.md](LORE.md#11-layers)). "UNCHARTED" shows below the ramp.

## 15. Presentation

- **Art:** 16× textures with GTNH-style layers (overlays, emissive glow, animated active states, connected textures), as decided in [art-direction.md](design/art-direction.md) (PR #234). Pod models are made in Blockbench and rendered with GeckoLib.
- **AI-assisted assets:** AI image models are allowed, curated by the user. Style consistency is managed with a reference sheet and curation. Any public release needs Modrinth's "Contains AI-generated content" disclosure, and Modrinth bans projects whose content is primarily or entirely AI-made, so the project must not become that. A local image model on the user's Mac is a separate install the user approves when needed. The private original audio and art are never used or copied.
- **UI:** retro CRT-terminal style with typewriter text, like the original's shops and transmissions.
- **Audio:** the friends build uses the private resource pack (section 2). Original audio list: [REFERENCE.md](../original_flash_game/REFERENCE.md). Public soundtrack is open.

## 16. First milestone

### Tech prototypes (behind the scenes)

The riskiest pieces first:

1. The layer chain and breach crossing.
2. The pod vehicle (movement, drilling, flight) on a dedicated server with several players.
3. The scanner HUD.

The walkable-interior prototype is dropped ([ADR 0004](adr/0004-pods-are-vehicles.md)).

### Vertical slice (for the friends)

Surface, powering the colony, the Mole, the onboarding handbook (implied by the handbook's scope), layers 1–2, terminals, the scanner, fuel and wreck rules, charters. About 5–10 hours of play.

## 17. Dev tooling

- Tooling choices (kept and rejected): [ADR 0001](adr/0001-reject-ai-modding-tool-wave.md).
- mcpfabric audit and pinning: [tooling/mcpfabric-audit.md](tooling/mcpfabric-audit.md).
- Platform: [ADR 0002](adr/0002-fabric-on-26-3.md).

## 18. Open questions

- Very late game: a way to drill up or angle upward? A pod upgraded at an outpost may not fit back up its own shaft, possibly by design.
- Final crew-role design, after the prototype.
- Gore stays out by default ([LORE.md guardrail 7](LORE.md#guardrails)); lift it only on the user's say.
- Finale numbers and rules: the dividend's size and cadence, and how the Chairman's dead suit lamp and the Unnumbered Lamp sit with the suit lamp's battery track.
- Records board extras proposed by the lore: a Continuity Events column, and a lamp or mask mark for each charter after the finale.
- Creature numbers: encounter cadence per zone, alarm, boss health per pod, and the rate of loss at an outpost while nobody is near ([CREATURES.md](CREATURES.md#11-open-questions)).
- What the Bunkhouse gives when it wakes (layer 5 or deeper): a lore session decides.
- What happens to dropped items and mobs that fall to a seam.
- Numbers tuning: layer thicknesses, drill speeds, and the prices past layer 2. The early prices (parts, scanner, lights, the Mole and Prospector, repairs) were scaled to a run's income in [PR 206](https://github.com/pkeppeler/deepcharter/pull/206).
- Duration and size of earthquake and cave-in blockages, per layer.
- Public release: name and branding, licence, original soundtrack sourcing.
- Competition between charters (a later update).
- A trimming tool for chunks nobody visits, if world size becomes a problem.
- Exact "couple of component tiers" cadence for catalysts, and which layer supplies which catalyst from layer 6 down. Built: Lymphium in layer 4 brings back a Hauler, Nervium in layer 5 a Crawler (#713). Proposed: Haemium in layer 6 for the Behemoth, and the names in [LORE.md](LORE.md#6-motifs).
- Exact component tier caps per chassis.
