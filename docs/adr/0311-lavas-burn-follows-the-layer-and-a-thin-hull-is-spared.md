---
status: accepted
---

# Lava's burn follows the layer, a thin hull is spared, and scoria is hot to bore

[#2717](https://github.com/pkeppeler/deepcharter/issues/2717). Lava took 10 hull a second from a pod at every depth. A tier 5 Hauler has 3,410 hull, so in layer 6, the layer of lava, it could have stood in a river for nearly six minutes. SPEC says that the radiator becomes vital here.

## Decision

- **A table, one entry for each layer** (`LayerTuning.lavaTimes`): 1 for layers 1 to 5, 14 for layer 6. So lava there takes 140 hull a second before a radiator.
- **No hull goes from full to nothing in under 5 seconds** (`lavaLeastSeconds`), before a radiator. The rescue tug has 100 hull, and at the full rate it would be gone in 0.7 s, before its pilot could turn.
- **A heat shield's brick buys the same seconds at any depth.** It soaks as many times the hull as the lava burns.
- **Scoria is hard, as hornfels is** ([ADR 0289](0289-hornfels-asks-for-a-tier-5-drill-and-a-blast-opens-one-slab-of-it.md)): a drill under tier 4 cuts it seven times as slowly, and never refuses it. Hornfels asks for tier 5. Scoria asks for one less, because the Crawler, the pod found at Checkpoint (#713), takes no drill over tier 4. A blast opens one slab.
- **Scoria is hot to bore** (`HotRock`). Each slab of it costs the pod hull, by the tier of its radiator: 110 with none, then 106, 102, 96, 80 and 20. So the first four help a little, and the fifth is the part for this rock. No slab costs over a tenth of a whole hull before a radiator. A pod that flies, stands or is parked pays nothing, nor does the rescue tug, which has no drill. It takes the last of a hull, as the breach crust does. With four slabs left or fewer, each slab tells the pilot how much hull is left and what to do. While the hull is that low, the action bar's line on a weak drill gives way to that one, which is said in its place as each slab begins, the first slab too (#2804).
- **Radiator 5 lists at $165,000,** from $90,000. It is the part this layer asks for.
- **What the crew is told.** Once, in the Switchboard, over the last crust, in two lines: the rock below is hot to bore, lava burns so many times as fast, and which of radiator 5 and drill 4 this pod lacks; and how much heat the ground asks of a suit, against what theirs has. The first hot slab says why the hull drops, once to each of the crew, every slab sizzles and jumps the heat gauge, and the bar names the cost every ten seconds while a pilot bores, with the radiator as the fix. A pod whose chassis takes no better radiator reads it once a dive, with the pod that does, or with none when it has the best. A hull that will not outlast the slab under the drill is warned while the drill is still in it. The radiator's page at the upgrade terminal says it to any pod that can get there.
- **The ground asks heat 3.** Slag brick and the Company's kit hold it, so an outpost can stand there.
- **On foot, the 60 seconds that every layer leaves a person in a dry pocket are read for a suit with heat tier 2 from layer 6 down.** Layers 1 to 5 keep the stock suit's.

## Seconds in lava from a full hull

| Pod | Hull | No radiator | Radiator 4 | Radiator 5 |
|---|---|---|---|---|
| Hauler, hull 5 | 3,410 | 24 | 61 | 122 |
| Badger, hull 4 | 1,400 | 10 | 25 | none fits |
| Rescue tug | 100 | 5 | none fits | none fits |

Modelled from the tuning. `DeepLavaTest` measures the rate on a parked Hauler, on a tug and on a pod with a shield, and holds the smallest pod that works there to 8 seconds.

## Why the rock is hot

Lava alone kept nobody in layer 5. In the balance model a pod that was ready for layer 5 (350 minutes) was ready for layer 6 on the same day: by then a pod has coolant, a liner and a heat shield, and they keep all of a bore's lava off, at 14 times the burn or at 26. What the model says of each step, for one player:

| Layer 6 | Ready after | Giving up a wreck there |
|---|---|---|
| scoria as any other rock | 350 min | 13.7 min |
| hard, for a drill under tier 5 | 380 | 13.7 |
| and hot, by the radiator's usual share, 160 a slab | 410 | 17.0 |
| and hot, by its own table | 410 | 14.6 |
| the same, hard only for a drill under tier 4 | 410 | 14.6 |
| **and radiator 5 at $145,000** | **420, 65 after layer 5** | **14.8** |

The last row is from the ore survey after the last change to the layer's rock. The others were read before it, when the last row's wreck was 14.6 too, so the step from 14.6 to 14.8 is the survey's and not the price's.

So the drill no longer decides when a pod is ready: hull 5 and radiator 5 do. A price moves that a dive at a time: at $130,000 it is still 410. A hotter table did not move it, and made the last cargo bay worth less than the 5% each upgrade has to be.

**The price went to $165,000 when the story messages of layers 3 to 5 began to pay their bonuses (#2752).** With them $145,000 read 410 minutes for one player, 56 after layer 5, under the hour each layer is meant to last. The model counts whole dives, so the pace moves in steps: up to $160,000 it stays there, and from $165,000 it reads 420 minutes, 65 after layer 5, and 400 to 430 for a crew of four, the last pod 24 minutes after the first. The figures round this paragraph are from before those bonuses.

A crew of four is ready between 390 and 410 minutes, the last pod 22 minutes after the first. Without the rule below it is 65, and the price is not why: three pods landed on $300,000 and left it there for the first pilot, and then ready pods bought drills and maps while the last flew without the radiator. Now a pod that is ready leaves the account to a crewmate who is not ([balance.md](../design/balance.md)). That is an assumption about people (A), `ready_shares` in the snapshot, and a fair one: friends who share an account finish the pod that holds them all up. It moves no crew figure of layers 2 to 5. A cheaper radiator is not better for a crew: at $135,000 one player takes 56 minutes, under the hour each layer is meant to last.

The usual share (0.4 of the cost with radiator 4, 0.2 with radiator 5) had to start at 160 a slab to be felt behind radiator 4, and that is more than a pod with none can earn a living at.

## Rejected

- **A crust that refuses a drill under tier 5.** SPEC section 3 says that any drill gets through a crust, slowly and painfully.
- **Heat on a pod that stands in the layer.** A parked pod would be a wreck by the time its crew came back for it.
- **Dearer heat tiers for the suit.** A pilot buys them after the pod is ready, so their price moves nothing.
- **More lava in the rock.** Ten times as much changes nothing for a pod with coolant and a liner.

## Consequences

- **What lava costs on its own,** as the share of the best haul a tier 5 Hauler brings home: with radiator 4 and no liner, coolant or shield, 37%, and 43% where there is no lava; with radiator 5, 80% and 92%. A pod with all of that gear notices none. Hot rock is the larger part.
- **By the minute the liner and the heat shield do not pay in this layer yet.** The linings that crack beside lava (#715) and the Scabs (#931) both give the liner its work here, and they measure it there.
- **A way home with little hull left:** fly up the bore or out by a tube, which costs none; nanobots, a teleporter or a transmitter, each used from the seat. A cave-in falls on a person on foot, not on a pod in its bore.

- A parked pod burns as a crewed one does. A wreck has no hull to lose, and stays.
- Coolant, the liner and brick work as they did: they keep lava off, whatever it burns.
- A later layer adds an entry to the table. It may not be lower than the one above, which the record checks.
