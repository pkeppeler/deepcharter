# Deep Charter

![The town of Prosperity with its lamps on, seen from outside the gate](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/town-lit.png?raw=true)

**Dig down. Sell what you find. Go deeper.**

Deep Charter is a co-op Minecraft game in the spirit of [Motherload](https://en.wikipedia.org/wiki/Motherload_(video_game)), in 3D. You and your crew sign a charter with the Company. You ride a pod down through the layers of the world. You drill ore, carry it up, sell it, and spend the money on a better pod. A better pod goes deeper. Fuel is the clock, and the dark is the danger.

The game wants you to feel two things. The first is the pull of the upgrade loop: one more dive, one more part. The second is dread and mystery. The deeper you go, the less the Company's cheerful signs explain.

It is a Fabric mod for Minecraft 26.3, for 2 to 4 friends (up to about 8). The plan is in [docs/SPEC.md](docs/SPEC.md).

**Status.** This is an early friends build. It has the colony, layers 1 to 6 and the main machines, all in one tall world. There is no public release, and it is not on Modrinth. The story is unfinished. The look is a rust-red world under a night sky that never turns to day, a small riveted company town, and a black shaft below it ([art direction](docs/design/art-direction.md)).

## Feature map

Everything in the game on one page: every part you can buy, every hazard and what answers it, the goals, the ore and money flows, the creatures and the machines, with what is built next to what is planned.

[![The feature map poster: every feature of the game as a tile, grouped by ladder](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/feature-map.png?raw=true)](https://pkeppeler.github.io/deepcharter/)

- [The interactive map](https://pkeppeler.github.io/deepcharter/): pan, zoom, filter by ladder, status and kind, click a feature for a screenshot and its links.
- [The map source](docs/feature-map/map.json): the one file the page is generated from.

## What is in the pack

A player installs one modpack in a launcher such as Prism. [docs/PLAYING.md](docs/PLAYING.md) has the install steps, the controls and the known issues.

| Piece | What it is |
|---|---|
| **Deep Charter** | The mod itself. It needs Fabric Loader 0.19.5, Fabric API 0.164.0 and Java 25. |
| **Sodium and Lithium** | Two speed mods that come in the pack. They are not ours. |
| **Skins** | The look of the screens and HUD is resource-pack data ([skins](docs/design/skins.md)). A resource pack can restyle it, and F3+T reloads it. |
| **Optional** | [LambDynamicLights](docs/PLAYING.md#optional-mod-dynamic-lights), for smooth moving light. You add it yourself. |

## Feature tour

The tour follows a new player's first run.

### 1. The road

![The Haul Road at night, the town far ahead](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/road.png?raw=true)

You wake in the dark on the Haul Road, outside a mining town called Prosperity. One terminal is lit. Sign on there, or join your friends' charter. Then walk the road; its lamps light as you go. (The same terminal can also send you straight to town, where your Mole waits in the hangar.) A broken-down hauler holds a lamp, a full fuel can and, while the town is still dark, a fuse. Whoever worked here left in a hurry.

### 2. Your first pod

![A worn Mole waits at the motor pool](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/motor-pool.png?raw=true)

At a dead dig site your Mole waits, dented and nearly dry. It is yours, and it is free. Fill it from the can and climb in. A pod is a vehicle with seats. It drives on treads, lifts on a rotor, and drills down and sideways, never up.

### 3. The first dive

![A pod drills down toward ore](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/drilling.gif?raw=true)

Standing still, hold sprint to drill down, or drive into a wall to drill sideways. Ore goes into the cargo bay. A heavy load cuts your lift. Fuel drains while anyone is aboard, faster when you drill. A dry pod loses power, and drops if it was flying. It waits there until someone tows it or brings fuel: a can or a lump of coal wakes it. In the pilot's seat, a bar along the top of the screen shows fuel, hull, load, depth and heat. (This picture uses night vision.)

### 4. Light the town

![Prosperity from above with its lamps on](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/town-street.png?raw=true)

Drive on to town. It is dark and its machines are dead. Put the fuse in the breaker at the west gate. The lamps come on outward from the gate, and the main machines start. One player does this once, for every charter in the world.

### 5. Sell, repair, upgrade

![The pod screen with ore in the hold](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/ore-cargo.png?raw=true)

Park by the ore processor and sell. The money goes to your charter's account. Mend the hull at the repair station and buy fuel at the pump. Other buildings, the Company Store too, stay shut until you find their own fuse.

![The upgrade terminal listing parts and prices](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/upgrade-terminal.png?raw=true)

The upgrade terminal sells your pod's parts, except a few you earn from finds. Pick a part to see what it does and what the next tier gains. Buy a scanner first: your first full hold of ore pays for it.

![The drill on the front of a Mole changes as better drills are bought](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-cutter-swap.gif?raw=true)

Better parts show on the pod. Each pod also wears its own paint, so a crew can tell its pods apart.

![Pods of one charter parked side by side, each in its own paint](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-paint.png?raw=true)

### 6. See through the rock

![The full screen map: the rock the pod has scanned so far, and the scan it sees now](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/scanner-map.png?raw=true)

The scanner draws a side view of the rock around your pod. Better scanners see farther and show hazards, such as lava and gas. With a scanner, press M in a pod to see its scan full screen. The Map memory part shows everything you have explored, and further map parts add the views shown here.

### 7. Deeper

The first layer teaches the loop. Below it are collapsed mine levels, then the Fungal Hollows, then the Drowned Deep, then the Lattice. Hard crust divides the layers. Any pod drill gets through, slowly and at a cost to the hull. Only the bottom of the last layer stays shut.

![Glowing mushrooms on the rock of a Fungal Hollows cavern](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/hollows-garden.png?raw=true)

The Fungal Hollows are huge caverns lit only by cold glowing mushrooms. (This picture uses night vision.) The Drowned Deep under them is flooded with still, black water. Down there a stock suit lasts about a minute on foot, less under water. A Mole leaks there as well: no hull it can carry seals it, though a better hull on a bigger pod will. None of that water falls through the hole in its floor. Below lies the Lattice, a dry layer of glowing crystal, geodes and long hanging threads.

Outposts you build underground sell fuel and buy ore. Somewhere on the way you find wrecks that become better pods. Bigger pods add a navigator's seat, and later an operator's.

![A pod sits in lava with its hull glowing like hot metal](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/pod-hot-hull.png?raw=true)

Lava burns a pod's hull. At zero the pod is a wreck. You can line a shaft with slag brick to keep lava out, or buy parts that soak the heat. Gas pockets look like plain stone and burst when you drill them. A sounder part warns you.

![A tall black figure stands at the edge of a pod's light](https://github.com/pkeppeler/deepcharter/blob/pr-media/readme/reacher.png?raw=true)

You are not alone down there. Lampless figures, the Retained, walk to dark pods and drain their fuel. A pod's lights keep them off, but do not free a pod they already hold. Drilling does. Brass drones click over ore and take samples from your hold.

A wrecked or dry pod is not lost. A friend can tow it home with a cable. Playing alone, you can hire a rescue tug at the hangar, on credit if you must.

The repair station and the Company Store sell tools for when things go wrong, from flares and blasting charges to tow cables. Press H for the Employee Handbook. It gains pages as you do things, and one line on screen says what to do next.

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
