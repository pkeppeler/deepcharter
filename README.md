# Deep Charter

![One pod tows another pod on a cable](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/hero.gif?raw=true)

**Dig down. Sell what you find. Go deeper.**

Deep Charter is a co-op Minecraft game in the spirit of [Motherload](https://en.wikipedia.org/wiki/Motherload_(video_game)), in 3D. You and your crew sign a charter with the Company. Then you ride a pod down through the layers of the world. You drill ore, carry it up, sell it, and spend the money on a better pod. A better pod lets you go deeper. Fuel is the clock, and the dark is the danger.

The game wants you to feel two things. The first is the pull of the upgrade loop: one more dive, one more part. The second is dread and mystery. The deeper you go, the less the Company's cheerful signs explain what is down there.

It is a Fabric mod for Minecraft 26.3, for 2 to 4 friends (up to about 8). The plan is in [docs/SPEC.md](docs/SPEC.md).

**Status.** This is an early friends build. It has the colony, layers 1 to 5 and the main machines, all in one tall world. There is no public release (not on Modrinth yet). The look is "Prosperity at night": a rust-red world under a held night sky, a small riveted company town, and a black shaft below that your lamp barely lights ([art direction](docs/design/art-direction.md)). The ores, the town and the pods are in their new art. The sounds and the story text are still stand-ins.

## Feature map

Everything in the game on one page: every part you can buy, every hazard and what answers it, the goals, the ore and money flows, the creatures and the machines, with what is built next to what is planned.

[![The feature map poster: every feature of the game as a tile, grouped by ladder](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/feature-map.png?raw=true)](https://pkeppeler.github.io/deepcharter/)

- [The interactive map](https://pkeppeler.github.io/deepcharter/): pan, zoom, filter by ladder, status and kind, click a feature for a screenshot and its links.
- [The map source](docs/feature-map/map.json): the one file the page is generated from.

## What is in the pack

A player installs one modpack in a launcher such as Prism. [docs/PLAYING.md](docs/PLAYING.md) has the install steps, the controls and the known issues.

| Piece | What it is |
|---|---|
| **Deep Charter** | The mod itself: the layers, the pods, the colony and its machines, the scanner, the handbook. Fabric Loader 0.19.5, Fabric API 0.164.0, Java 25. |
| **Sodium and Lithium** | Two speed mods that are in the pack. They are not ours. |
| **Skins** | The look of the screens and HUD is resource-pack data, not code ([skins](docs/design/skins.md)). A resource pack can restyle it in game with F3+T. |
| **Optional, planned** | A dynamic-lights mod (LambDynamicLights) for smooth moving light, and an opt-in shader pack through Iris on OpenGL. The pack does not include them today. |

## Feature tour

The tour follows one run, in the order of the game loop.

### 1. The colony

![The statue of the Host on its plinth in the middle of the Pithead Works town, with the hangar and the ore house beside it](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/colony-square.png?raw=true)

You start in Prosperity, a run-down Company mining town built on the spawn: the Pithead Works. The Host's statue stands in the square, ten blocks tall, and the hangar, ore house, pay office and the rest ring it on a pad of rust-red regolith. The town is dark and its machines are dead. One fuse in the breaker at the west gate lights it and starts them all, and then you can earn. The sky is held at night, near black with hard stars.

![The hangar, seen across the square](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/colony-hangar.png?raw=true)

The hangar issues each player one pod, free.

### 2. Your pod

![A pod in flight, seen from the seat, with the cockpit ribbon along the top of the view](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-flying.png?raw=true)

A pod is a vehicle with seats. It drives on treads, lifts on a rotor and drills down and sideways, never up. A cockpit ribbon runs along the top of your view: a bar each for fuel, hull, cargo, depth and heat, the altimeter in the middle and four warning lamps at the end, with the scanner hung from its right end. Any warning, such as a burning hull, is written under the scanner. The ribbon follows your GUI Scale setting. The rotor folds flat when the pod is parked, the pilot sits in the canopy, and the paint comes from your charter, so a crew's pods match. The founding pod is the Mole, a machine 2 blocks wide and 3 tall, and wrecks you find deeper down include the Prospector, a second body with its own look.

![Two Moles and a Prospector of one charter parked side by side, each in its own paint](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-paint.png?raw=true)

Each pod wears its own paint, so a crew tells its pods apart. A new pod gets one of six; repaint it at the hangar console (the first coat is free, then $25). Every pod terminal names the paint beside the pod's serial, with a swatch of it.

### 3. Drilling and fuel

![A pod drills down through three slabs of stone](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/drilling.gif?raw=true)

Sprint to drill down, or drive into a wall (W) to drill sideways. Ore goes into the cargo bay and the stone is gone, unless you fit a spoil hopper (stop 10; its brick needs the Brickworks powered). Fuel drains while anyone is aboard, and faster when you drill. A pod with no fuel is stranded and dark. Buy fuel at the colony pump, or feed the pod coal. (This picture uses night vision, so you can see the bore.)

### 4. The scanner

![The Scanner Mk 2 map of the rock around a pod](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/scanner-map.png?raw=true)

The scanner is a side-view map of the rock around your pod, drawn cell by cell, each a small copy of the block's own texture, and ore shows its own flecks, or, where a cell is too small to read a texture, a bright mark in the ore's colour. A better scanner sees farther, and higher tiers also show hazards, such as lava, that you cannot see in the dark.

### 5. Ore and selling

![The pod screen, its hold loaded with ore](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/ore-cargo.png?raw=true)

Ore is heavy and lives in the pod's cargo bay. A heavy load cuts your lift. Park by the ore processor in the colony and sell it, and the money goes to your charter's account.

![The fuel pump terminal in an outpost hall on the layer 1 floor, selling fuel at $2 a litre](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/outpost.png?raw=true)

You do not have to climb home for fuel or a buyer. Use an outpost kit on the floor of layer 1 or layer 3 and it unfolds a steel hall with a fuel pump and an ore processor that sell for your charter alone. Fuel costs twice the colony price and ore pays four fifths of its value, so the colony trip still pays. Layer 3 asks a rating, so a hall there leaks until you line its floor's middle and ceiling hatch with slag brick.

### 6. Upgrades and the hangar

![The upgrade terminal showing hull prices](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/upgrade-terminal.png?raw=true)

Every terminal is a Hatch machine panel: a green screen in a riveted steel frame, with a status strip along the bottom. Money buys better parts there: every tier of the drill, hull, engine, tank, radiator, cargo, scanner, lights, spoil hopper, liner, seep sounder, breach brace, heat shield, coolant system, console and wreck locator, from tier 1. Buy a scanner first: any four ores pay for it. The terminal says what each part does, what your pod has fitted, and what the next tier gains. The hangar holds your pods and sells a new one. Wrecks you find deeper down become better pods.

![The Mole's cutter changes from a tricone to stacked rings to a fluted auger as two drill upgrades are bought](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-cutter-swap.gif?raw=true)

The drill part shows on the pod. Each drill tier changes the cutter on the front, and the swap is at once: a tricone at tier 0, stacked rings at tier 1, a fluted auger at tier 2, where the Mole tops out. A cluster comes from tier 3, on pods that can fit it, such as the Prospector. A glance tells you how well a pod is fitted.

### 7. Repair

![The repair station screen](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/repair-station.png?raw=true)

The repair station fixes the hull, and sells a matter transmitter that takes you home, but you drop your cargo. The Company Store, in the Pay Office once its fuse is in, sells dynamite to blast a blocked shaft.

### 8. Lights in the dark

![A pod lights a dark room, and the light follows it](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-lights.gif?raw=true)

Below the surface there is no sky. An unlit cave is almost black. The pod's lights are the only light you have, and a stranded pod puts them out.

![A lampless figure stands in a dark room beside a lit pod](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/reacher.png?raw=true)

![A pod's headlamp throws a faint cone of light across a black room; a second pod waits dark behind it](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/glow-beams.png?raw=true)

A pod with its lights on throws a cone of light from the headlamp. A pod with no lights, or a stranded one, throws none.

![Floodlights on the colony towers throw amber beams into the night sky over the town](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/floodlight-beam.png?raw=true)

The town glows too. Lamps, gauges and floodlights give off a soft amber halo, and the floodlights throw beams into the night. It is only a look: the rock around you stays as dark as before.

You are not always alone down there. A lampless figure, tall and thin and black, stands at the edge of your light. It never attacks, and it never says what it wants.

### 9. Lava and the hull

![Lava burns the hull of a pod](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-lava.gif?raw=true)

Lava hurts the pod, not the pilot. The hull bar along the top of your screen drops, and the lamps at its end light, until you leave or repair. At zero the pod is a wreck.

![A pod sits in a pool of lava with its hull glowing orange and red like hot metal](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-hot-hull.png?raw=true)

While lava burns the hull, the pod itself glows like hot metal, red in the seams and orange on the plates. When the pod leaves the lava, the glow goes out.

![The upgrade terminal listing the heat shield's tiers and their prices](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/heat-shield-tiers.png?raw=true)

While lava touches the pod, the heat shield burns slag brick instead of hull. Buy tiers 2 and 3 at the upgrade terminal: a brick soaks 6 hull at tier 2 and 8 at tier 3. Tier 3 burns the bricks in your pack first, so the bricks in the pod's rack stay for lining.

### 10. Lining the shaft

![Looking down a shaft whose walls are lined with slag brick where the lava pockets were](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-lining.png?raw=true)

A thermal scanner shows lava pockets beside your shaft before you reach them. Stop a slab above, press R from the seat, and the pod lines the slab walls with slag brick while it stands still. Then drill on. Buy a spoil hopper at the upgrade terminal and the drill keeps the stone it bores. Once the Brickworks has power (its fuse turns up in the Deep Claim), the ore processor fuses that stone into the brick.

The liner part does it for you. Fit one and the pod lines the shaft with slag brick as it drills, wherever lava could get in, which seals the walls against lava pockets the thermal scanner has shown you. Tier 1 acts every 4 slabs, tier 2 every 3 and also in a fall, and it stretches your slag further. The cost is drill speed: a better liner is a slower drill. The readout shows your slag and how many slabs are left to the next lining. (These two pictures look down the shaft from above; from the seat the cab frame hides the walls.)

![Looking down a shaft the liner has lined with slag brick](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-liner.png?raw=true)

At the end of each rail line in Prospector's Run is a shaft the Kells, an old charter, lined with brick and bored down to the crust.

![Looking down the Kells' shaft: a brick-lined hollow under a timber frame](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/kells-shaft.png?raw=true)

At each gap in the lining the Kells plugged the shaft with brick. Lava stands under the hole in the plug.

### 11. Gas and the seep sounder

![The pod's readout counts down the slabs to a gas pocket: SEEPAGE 1](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-sounder.png?raw=true)

A gas pocket looks like plain stone. Fit the seep sounder and the readout counts the slabs down to it, and the pod hisses faster as you close in. Tier 1 hears 2 slabs down. Tier 2 hears 4 slabs down and 2 blocks to each side, and at the last slab the drill stops for three seconds and bleeds the pocket. That still costs hull, but less than opening it blind. The sounder also slows the drill a little.

### 12. Wrecks and towing

![A working pod beside a dark wreck](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/wreck.png?raw=true)

A pod with no hull goes dark and stays where it fell, and its owners are told. A crew can rescue each other: get out, hold a tow cable and right-click the working pod, then the wreck, and drive it home with the wreck in tow, as in the picture at the top. The cable is long, so the wreck trails well behind you.

### 13. The breach

![A transmission from an unknown signal, on a green screen](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/breach-transmission.png?raw=true)

A crust of hard rock at the floor of each layer is a breach. Any drill can get through, slowly and hot. In the campaign world you cross by digging, in place, with no teleport: a rumble, then a transmission on a green screen. The words in this picture are stand-ins until the story is written.

![The pod's readout warns CRUST 7 DOWN, HULL 8, IT TAKES 24](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/breach-brace.png?raw=true)

The crust costs hull, so the readout warns you before you reach it: how many slabs down it is, what hull you have, and what the crust will take. Near the floor the cab's instruments can fail and blank the readout, so a good console part is what keeps the warning on screen (the picture is a Prospector with the top console). Short of hull, you can heal first, or fit the breach brace. Park above the crust with your hands off the controls, and the brace burns ore from the cargo bay to patch the hull (`BRACING  BURNING ORE FOR HULL`).

### 14. The handbook

![The Employee Handbook contents page](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/handbook.png?raw=true)

Press H for the Employee Handbook. Its chapters are directives that tick off as you do them, drawn as a flowchart (stop 18). It teaches the rules. The world stays a mystery.

### 15. One tall world

![A cavern of layer 3, the Fungal Hollows: basalt columns, and glowcaps along a ledge](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/hollows-garden.png?raw=true)

The surface and the layers are bands of one tall world, each with its own light and fog ([ADR 0029](docs/adr/0029-the-campaign-is-one-tall-world-and-the-uncharted-chain-joins-through-seams.md)). Layer 3 is the Fungal Hollows: huge caverns held up by basalt columns, in three levels, the Garden, the Spore Fields and the Quiet. Cold glowcaps are its only light. (This picture uses night vision.) Under it, layer 4 is the Drowned Deep: damp siltstone whose caverns are flooded with still, black water, in four zones down to the Basin, where the breach lies under the water. Its water stays above the hole: a pod drops through into layer 5, the Lattice, a dry layer of crystal in three zones, the Geode Fields, the Singing Halls and the Switchboard.

### 16. On foot

![The suit readout at the top left: SUIT 0:13 on an amber bar, HEAT -5 PRESSURE -5](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/suit-timer.png?raw=true)

From layer 3 down, heat, pressure and water drain your suit's 3 minute reserve. It warns amber, then red, and at zero it breaches and hurts. A powered pod seat or a sound outpost hall refills it, an air canister adds a minute, and the Company Store sells suit tiers. Layers 1 and 2 ask nothing.

The repair station also sells a kit for use on foot: flares and decoys to throw, charges with a fuse, a tether that clips to your pod and winches you home, and the bolt driver. A flare keeps the Retained off you and the Tallies off a pod. See [the thrown kit](docs/design/mechanics.md#the-thrown-kit-985-a), [the tether](docs/design/mechanics.md#the-tether-986-a) and [the bolt driver](docs/design/mechanics.md#the-bolt-driver-and-the-cave-in-987-a).

### 17. Tallies and the sonar

![The sonar scope on the pilot's HUD, with echoes round the pod](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/navigator-sonar.png?raw=true)

Tallies are brass counting drones that click over ore in layers 1 and 2. One that trails your pod clamps to the cargo hatch and takes a sample of the cheapest ore. The cutter breaks it, and a lit pod draws none ([creatures](docs/CREATURES.md#tallies)).

The Prospector's second seat, on the right beside the pilot's, is the navigator's: the first aboard pilots and the second navigates. Press V to ping the sonar and G to mark an echo on the pilot's HUD. Real things echo, hollow things such as the Retained do not, and a ping is loud ([the sonar](docs/design/mechanics.md#the-navigators-sonar-988-a)).

### 18. Recipes, spec sheets and the quest map

![A recipe console beside the parts catalogue](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/parts-catalogue.png?raw=true)

The parts catalogue lists the items your charter knows, with recipes and uses, and a search also shows unlearned items in grey. Hover an item and press R or U.

![A spec sheet of the scanner unit over the recipe console](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/spec-sheet.png?raw=true)

Each Company item has a spec sheet with its ratings, read from the game's own numbers.

![The handbook's quest map: a chapter as a flowchart with a pencilled note](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/quest-map.png?raw=true)

The handbook's quest map draws each chapter's directives as a flowchart. After chapter 7, each Note you find draws a pencil path from earlier miners. You finish it by reaching the place it points to.

To refresh these images, see [docs/tooling/readme-tour.md](docs/tooling/readme-tour.md).

## Dev quickstart

Prerequisite: JDK 25. Gradle comes from the wrapper.

```sh
./gradlew build             # compile, package, run the server GameTest
./gradlew runClient         # launch the dev client (offline dev account)
./gradlew runGameTest       # server GameTests
./gradlew runClientGameTest # client GameTests (opens a game window)
./gradlew runClientGameTest -PclientTests=HangarClientTest   # only the matching client test classes
```

Tests live in `src/gametest/`. `tools/play.sh` launches the dev client with the pinned mcpfabric bridge into a fresh test world ([docs/tooling/play-test.md](docs/tooling/play-test.md)).

On macOS, client GameTests, `tools/record-evidence.sh` and `tools/play.sh` render with Vulkan (MoltenVK), so they run with the screen locked. Set `DEEPCHARTER_GL=1` to use OpenGL instead (for example for Iris shaders).

On macOS at most two game clients run at a time (`DEEPCHARTER_CLIENT_SLOTS`, default 2). A run that finds both slots taken waits its turn and prints its queue position; Ctrl-C needs no cleanup, except after a direct `./gradlew runClientGameTest`, when you run `./gradlew --stop`. See [gradle/clientlock.gradle.kts](gradle/clientlock.gradle.kts).

The engineering rules (code layout, tests, evidence, merging) are in the [deepcharter-conventions skill](.claude/skills/deepcharter-conventions/SKILL.md).

## Third-party software

The pods are drawn with [GeckoLib](https://github.com/bernie-g/geckolib) 5.5.7 by Tslat and Gecko, MIT licence, "Copyright (c) 2026 GeckoLib". Its jar is bundled unchanged inside the mod's jar, with its own `LICENSE.txt`. The audit is [docs/tooling/geckolib-audit.md](docs/tooling/geckolib-audit.md).

The terminal font is Unscii 2.1 (`unscii-8`) by Viznut, from [viznut.fi/unscii](https://viznut.fi/unscii/), in the public domain. The font file is in the mod's jar with its licence note, [`font/unscii-license.txt`](src/main/resources/assets/deepcharter/font/unscii-license.txt). The source, the licence and the sha256 are in [docs/design/terminal-concepts.md](docs/design/terminal-concepts.md#fonts).

## License

[MIT](LICENSE). Data files copied from Minecraft (for example the vanilla material rule, ADR 0011) belong to Mojang and are not relicensed by this license.
