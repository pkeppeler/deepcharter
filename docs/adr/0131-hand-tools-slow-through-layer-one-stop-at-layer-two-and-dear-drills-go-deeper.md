---
status: accepted
---

# Hand tools slow through layer 1, stop at layer 2, and dear drills go deeper

Issue [#1647](https://github.com/pkeppeler/deepcharter/issues/1647). This is the user's design of 2026-11-28, with their rule of 2026-12-01 that an iron pickaxe must dig all the way through the first zone of layer 1, and their picks of 2026-12-01 on the curve, the stop, enchantments, the ladder and the cues. It supersedes [ADR 0069](0069-a-hand-tool-can-brute-force-a-pod-only-block-at-a-ruinous-cost.md), under which any hand tool could brute-force a pod-only block at 60 s and a ruinous cost. It amends SPEC section 9 (Hardness) and section 10, and the hand-tool lines of [ADR 0050](0050-company-rock-can-be-blasted-and-the-drill-still-refuses-it.md) and [ADR 0052](0052-the-prospectors-best-drill-bites-company-rock-and-a-shaped-charge-clears-a-column.md).

Amended by issue #1824: `LayerChain.bandAt` and `layerAt` answer empty for a level whose dimension type is given inline, so `HandBreak.outsideChain` is gone and the hand rule reads the chain directly; `InlineDimensionTypeTest` hosts such a level.

## Decision

- **The first zone is untouched.** Layer 1's first zone, the Topsoil Claims, is the top third of its band (`Zones.span`): Y -65 to -128, 64 rows. A hand tool mines it at vanilla speed down to its floor. At Y -128 an iron pick breaks ore, the zone's hardest block, in 15 ticks (0.75 s) and its rock in 8 ticks (0.4 s). `HandDepthTest` pins both.
- **The ore is a pick's.** The mod's ores join `minecraft:mineable/pickaxe`. Before, a pick broke them at a fist's speed (4.5 s), which would have made ore the block that cripples an iron pick in the first zone.
- **Below it, the rock hardens.** On natural rock (`deepcharter:natural_rock`) in layer 1 below the first zone, a hand tool's break time is multiplied by `2^(rows / 24)`, with `rows` counted from the zone's floor (0 at Y -128, so 2x at Y -152) (`HandDepth`):

  | Depth | Slowdown | Iron pick, rock / ore |
  |---|---|---|
  | Topsoil Claims floor (-128) | 1x | 0.4 s / 0.75 s |
  | Stone Benches floor (-192) | 6.3x | 2.5 s / 4.7 s |
  | Last rock row above the crust (-253) | 37x | 14 s / 28 s |

  Tool material still counts (diamond 8, netherite 9). Below the first zone, Efficiency, Haste, Mining Fatigue, water and footing do not count; only the tool's own speed does. Without that, Efficiency V would undo the gradient.
- **From layer 2 down, no vanilla tool bites.** The breach crust, the grained crust, Company rock and the rock of layer 2 and below (`deepcharter:deep_rock`) give every vanilla tool no progress at all, whatever its tier or enchantments. The swing is refused on the client, so no crack starts, and the server refuses a STOP or a direct `destroyBlock`. Nothing is worn. The brute force, its cost, sparks and grinding are gone.
- **The drill ladder.** The repair station sells two drills (`HandDrill`). Each cuts natural rock in the layers it reaches at a flat speed, whatever the depth in the layer, and is refused below:

  | Drill | Price | Layer 1 | Layer 2 | Layer 3 | Uses |
  |---|---|---|---|---|---|
  | Hand drill | $2,500 | 1.5 s | 8 s | refused | 400 |
  | Rock drill | $12,500 | 1 s | 4 s | 10 s | 800 |

  A drill is a pickaxe to every other block (iron's speed and drops) and wears one point a block. Its uses are what it is priced for, so nothing lifts them: it takes no enchantment (each enchantment's supported-item tag lists vanilla's items, not the drills, so a table offers none and a book does not apply), no material repairs it, and the anvil, the grindstone and the crafting grid refuse to combine two drills. A drilled block drops what it holds, ore included. No drill cuts the breach crust, the grained crust or Company rock: those stay a pod's or a charge's.
- **The game says why**, in three layers, each in the player's sight when it matters and never flooding it:
  - **Chat, once a session:** the first slowed swing says the rock hardens below the Topsoil Claims, a pick stops at layer 2, and neither a pod's drill nor a hand drill slows. A refused swing says why: no hand can dig rock this deep (a hand drill or a pod's drill can); the rock is below this drill's reach (the rock drill goes deeper), or below every drill's (only a pod's drill); or nothing but a pod's drill or a charge cuts a crust.
  - **The action bar:** "Hard rock: 1.5x slower by hand" on a swing at slowed rock, when the figure changes. A refused swing echoes its short reason ("Too hard by hand: hand drill or pod") at most every 3 s, and only when the crosshair readout is not already saying it and no other line (a cave-in warning, a gas blast, a creature's grab) is still on the bar. The client decides, since only it sees the readout and the bar. Neither line keeps pushing a more urgent one off the bar.
  - **The crosshair readout:** the same short line for as long as the player looks at the rock. Company rock keeps its own hint.
  - The slowdown is said from 1.5x, with one decimal under 2x ("1.5x", "1.9x", then "2x", "37x"). The first 14 rows below the Topsoil Claims slow a pick by under 1.5x and say nothing, so no line reads "1x slower".
  - A drill's tooltip and spec sheet give its reach and its time a block in each layer, and the repair station's SUPPLIES rows its price. The handbook's chapter 7, the one that takes the player into the Deep Claim where the slowdown bites, has a page on it; the handbook has no chapter on the repair station's on-foot tools.
- **The pod drill does not change.** It reads block hardness, not a player's progress.
- **Creative players are exempt** from all of it.

## Consequences

- **Placed stone counts as rock.** `deepcharter:deep_rock` takes in vanilla's `#base_stone_overworld`, so stone or deepslate a player places in layer 2 or below is pod, charge or drill only too, and in layer 1 it slows a pick by depth like the rock round it.
- **The default build gets harder in one place.** A player who brute-forced crust or Company rock by hand can no longer. It cost a pick a block, and the user asked for it gone.
- **Mining by hand is slower in the Stone Benches and the Deep Claim.** The table above is modelled from the curve; `HandDepthTest` measures three of its rows (the first zone's floor at 1x, one doubling at 2x and the last row at 37x) and `HandBreakIronClientTest` checks that the real client and the server give the same 8x progress.
- **The ladder is priced against a Mole layer 2 run ($452 net).** The hand drill is about 5.5 runs, and twice the tier 3 pod drill. The rock drill is about 28 runs, between the tier 4 and 5 pod drills. `EconomyAffordabilityTest` holds both bands and that each costs more than the pod drill doing the same job, so the Mole stays the way down.
- **A follow-up may add deeper tiers** when layers past 3 are built: a `DrillTier` with a longer `ticksPerLayer`.
- **Mixins** (the M2 rule): `BlockBehaviour.BlockStateBase.getDestroyProgress` at head (the one progress rule, on both sides); `ServerPlayerGameMode.destroyBlock(BlockPos)` at head (refuses a direct break); and, so two drills never merge, `AnvilMenu.createResult` at head (with an accessor on `ItemCombinerMenu` for its slots), `GrindstoneMenu.mergeItems` at head and `RepairItemRecipe.canCombine` at head. The client's `MultiPlayerGameMode.sameDestroyTarget` mixin is gone: nothing wears a pick while it mines any more.
- **A level outside the chain** (a dimension type given inline by a data pack) has no slowdown and no pod-only rock: every read of a layer on this path goes through `HandBreak.layerOf` or checks `HandBreak.outsideChain` first, since `LayerChain.layerAt` throws there. No GameTest hosts such a level yet: one crashes the server on its first tick elsewhere (`BreachService.crossEntities` reads `LayerChain.bandAt`), which is a separate fix.
- **Tuning** is `HandBreakTuning` in `LayerTuning`: `doublingRows` (24), `shownFrom` (1.5), `refusalEchoTicks` (60) and each drill's `DrillTier`.
