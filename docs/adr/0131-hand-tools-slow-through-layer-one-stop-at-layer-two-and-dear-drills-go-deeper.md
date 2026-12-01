---
status: accepted
---

# Hand tools slow through layer 1, stop at layer 2, and dear drills go deeper

Issue [#1647](https://github.com/pkeppeler/deepcharter/issues/1647). This is the user's design of 2026-11-28, with their rule of 2026-12-01 that an iron pickaxe must dig all the way through the first zone of layer 1, and their picks of 2026-12-01 on the curve, the stop, enchantments, the ladder and the cues. It supersedes [ADR 0069](0069-a-hand-tool-can-brute-force-a-pod-only-block-at-a-ruinous-cost.md), under which any hand tool could brute-force a pod-only block at 60 s and a ruinous cost. It amends SPEC section 9 (Hardness) and section 10, and the hand-tool lines of [ADR 0050](0050-company-rock-can-be-blasted-and-the-drill-still-refuses-it.md) and [ADR 0052](0052-the-prospectors-best-drill-bites-company-rock-and-a-shaped-charge-clears-a-column.md).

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
- **The game says why.**
  - The first swing at slowed rock says in chat, once a session, that the rock hardens below the Topsoil Claims, that a pick stops at layer 2, and that a pod drill does not slow.
  - A swing at slowed rock puts "Hard rock: Nx slower by hand" on the action bar when the figure differs from the last one shown, so it never keeps pushing a more urgent line (the suit's air) off the bar.
  - A refused swing says why once a session: rock too hard for any pick (with the hand drill and the Mole named), rock below the drill's reach, or a crust no hand tool cuts.
  - The crosshair readout shows the slowdown, "Too hard by hand: hand drill or pod", or "Below this drill's reach" for as long as it holds. Company rock keeps its own hint.
  - A drill's tooltip and spec sheet give its reach and its time a block in each layer.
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
- **Tuning** is `HandBreakTuning` in `LayerTuning`: `doublingRows` (24) and each drill's `DrillTier`.
