package io.github.pkeppeler.deepcharter.pod;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.fuel.EngineSoot;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.BreachService;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.GrainedCrust;
import io.github.pkeppeler.deepcharter.layer.LastFloor;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Overgrowth;
import io.github.pkeppeler.deepcharter.layer.OvergrowthTuning;
import io.github.pkeppeler.deepcharter.ore.BuriedScrap;
import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.GasHazard;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.outpost.OutpostFloor;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * Pod drilling (SPEC section 7): sprint bores down, driving forward into a wall bores sideways, never up. The bore is
 * the pod's footprint, one slab at a time, and the pod turns square to the compass first so the bore stays straight
 * (ADR 0095).
 */
public final class PodDrill {
    /**
     * Blocks a pod drives through without drilling them (fungal felt, ADR 0179): the drill leaves them standing, and
     * their collision lets the pod pass.
     */
    public static final TagKey<Block> POD_PASSES =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "pod_passes"));

    /** The blocks that ring when they are cut (#928): the Lattice's crystal, grown, in points or in threads. */
    public static final TagKey<Block> RINGING =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "ringing_crystal"));

    /** A pod's drill works on a slab, every tick that it does, on the server. */
    public static final Event<Cutting> CUTTING =
            EventFactory.createArrayBacked(Cutting.class, listeners -> (pod, level, crystal) -> {
                for (Cutting listener : listeners) {
                    listener.onCutting(pod, level, crystal);
                }
            });

    @FunctionalInterface
    public interface Cutting {
        /** {@code crystal} says that some of the slab rings: the Lattice's crystal. */
        void onCutting(PodEntity pod, ServerLevel level, boolean crystal);
    }

    private static final double ALIGNED = 1e-6;

    /** Ticks spent on one slab; a different slab or direction starts over, as soon as the pod faces it. */
    record Progress(Direction direction, BlockPos slabOrigin, int ticks) {
        boolean continues(Direction direction, BlockPos slabOrigin) {
            return this.direction == direction && this.slabOrigin.equals(slabOrigin);
        }
    }

    private PodDrill() {}

    public static void init() {}

    /**
     * The cells of the slab that {@code pod} drills, the way it drills now: inside {@link PodEvents#BORED}, those it
     * has just bored. Server only.
     */
    public static List<BlockPos> slab(PodEntity pod) {
        return Slab.of(pod, pod.drillDirection()).cells();
    }

    /** {@code depth} is in metres. Above sea level the depth is negative; the drill is no faster for it. */
    public static int drillTicks(PodStats stats, float hardness, int depth) {
        double ticks = hardness
                * stats.ticksPerHardness()
                * (1 + Math.max(0, depth) / PodTuning.DEFAULT.drill().doublingDepth());
        return Math.max(1, (int) Math.ceil(ticks));
    }

    /** Called every pod tick, on the server only. */
    static void tick(PodEntity pod, PodStats stats) {
        Direction wanted = PodEvents.isPowered(pod) && !PodLining.working(pod) ? wantedDirection(pod) : null;
        if (wanted == null) {
            stop(pod);
            return;
        }
        if (EngineSoot.launchRefused(pod)) {
            // A pod in limp mode does not leave a colony whose repair station works: it is serviced there
            // first (#1280).
            if (pod.getControllingPassenger() instanceof ServerPlayer pilot && pod.tickCount % 40 == 0) {
                pilot.sendOverlayMessage(Component.translatable("deepcharter.fuel.launch_refused"));
            }
            stop(pod);
            return;
        }
        if (pod.chassis().isTug()) {
            // The tug has no drill (#1627): it only goes where bores already are, and down those the same keys take it.
            Slab under = Slab.of(pod, wanted);
            if (wanted == Direction.DOWN && !under.hasWork()) {
                centre(pod, under, stats);
            } else {
                PodTug.refuseDrill(pod);
            }
            stop(pod);
            return;
        }
        Slab slab = Slab.of(pod, wanted);
        // Progress belongs to the slab it was made on. Judge that before the pod is centred: a pod that was moved off
        // its slab (teleport, push, tow) and is still sliding onto the next one must not hold the old slab's ticks, or
        // it could slide back and resume them.
        Progress progress = pod.drillProgress();
        if (progress != null && !progress.continues(wanted, slab.origin())) {
            pod.setDrillProgress(null);
            progress = null;
        }
        // Centre before judging the slab: a pod straddling a third column can see an all-air footprint, and
        // sliding onto it (off a ledge, past a wall's edge) is how it reaches something to drill.
        boolean centred = centre(pod, slab, stats);
        if (slab.acrossGrain()) {
            // The grain does not bite across it (#746): the drill skates, with sparks, a squeal and heat, and makes
            // no progress.
            GrainedCrust.skate(pod, wanted);
            stop(pod);
            return;
        }
        if (!slab.hasWork() || !slab.allowed(pod)) {
            if (slab.hasWork()) {
                DrillRefusals.tell(pod, slab.level(), slab.cells());
            }
            stop(pod);
            return;
        }
        pod.setDrilling(true);
        // The drill sets the pace from its first tick: a sprint that drove the pod into the rock ends here.
        PodSprint.stop(pod);
        pod.setDrillDirection(wanted);
        // The turn to the grid and the slide to the centre both finish before the first tick of the slab counts.
        boolean squared =
                PodSteering.align(pod, wanted.getAxis().isHorizontal() ? wanted : PodSteering.nearestCardinal(pod));
        if (!centred || !squared) {
            return;
        }
        CUTTING.invoker().onCutting(pod, slab.level(), slab.hasCrystal());
        if (slab.hasCompanyRock()) {
            // Every tick of the slab, the first and the last included (#526): the cutter's heat and its extra fuel.
            PodRockBite.heat(pod);
            PodFuel.burnForBite(pod, stats, PodRockBite.fuelMultiplier());
        }
        if (slab.hasOvergrowth()) {
            // The growth of an unvisited bore (#974): soft, but it clogs the drill, so every tick of the slab burns
            // extra fuel.
            PodFuel.burnForBite(pod, stats, OvergrowthTuning.DEFAULT.drillFuelMultiplier());
        }
        int ticks = progress != null ? progress.ticks() + 1 : 1;
        // A sounder that bleeds makes the drill wait before it bores a pocket; the blast then costs the pod at most a
        // share of its hull (PodSounder).
        int drillTier = HardRock.drillTier(pod);
        Optional<BlockState> hot = slab.hot();
        Optional<BlockState> lowIn = hot.filter(rock -> HotRock.isLow(pod, rock));
        slab.hardFor(drillTier).ifPresent(rock -> HardRock.grind(pod, slab.level(), wanted, ticks, rock, lowIn));
        hot.ifPresent(rock -> HotRock.cutting(pod, rock, ticks));
        float damped = slab.hasCrystal() && DampedHead.fitted(pod) ? DampedHead.SLOWER : 1;
        if (ticks
                < damped * slab.drillTicks(stats, drillTier)
                        + (slab.hasGasPocket() ? PodSounder.bleedPauseTicks(pod) : 0)) {
            pod.setDrillProgress(new Progress(wanted, slab.origin(), ticks));
            return;
        }
        pod.setDrillProgress(null);
        int held = oreHeld(pod);
        slab.bore(pod, stats);
        PodEvents.BORED.invoker().onBored(pod);
        if (oreHeld(pod) > held) {
            PodEvents.ORE_KEPT.invoker().onOreKept(pod);
        }
    }

    /** The ore in the hold, 0 for a hold this build cannot read, which takes none. */
    private static int oreHeld(PodEntity pod) {
        return pod.cargo().isReadable() ? pod.cargo().entries().size() : 0;
    }

    private static void stop(PodEntity pod) {
        pod.setDrilling(false);
        pod.setDrillProgress(null);
    }

    /**
     * Down on sprint with no direction key held; a horizontal direction on W pressed against rock, the compass
     * direction the pod faces nearest. S, A and D alone never drill. Null when the pod is not on the ground or is not
     * asked to drill, and while it races its engine to heat limpets off ({@link PodSprint#races}).
     */
    private static @Nullable Direction wantedDirection(PodEntity pod) {
        if (!pod.onGround() || !(pod.getControllingPassenger() instanceof ServerPlayer pilot)) {
            return null;
        }
        Input input = pilot.getLastClientInput();
        if (PodSprint.races(pod, input)) {
            return null;
        }
        if (steers(input)) {
            Direction facing = PodSteering.nearestCardinal(pod);
            boolean pushing = input.forward() && !input.backward() && pod.horizontalCollision;
            return pushing && PodSteering.pressedAgainstRock(pod, facing) ? facing : null;
        }
        return input.sprint() ? Direction.DOWN : null;
    }

    /**
     * Whether {@code input}, the powered pilot's, asks the pod to go down, and nothing makes the drill refuse the keys
     * before it looks at the slab: what takes a pod down a hole its treads span ({@link PodSpan}). It asks with the
     * keys that drill down.
     */
    static boolean asksDown(PodEntity pod, Input input) {
        return input.sprint() && !steers(input) && !refusesKeys(pod);
    }

    /** Whether the drill takes no key at all now: the pilot lines a slab, or a limp pod may not launch. */
    static boolean refusesKeys(PodEntity pod) {
        return PodLining.working(pod) || EngineSoot.launchRefused(pod);
    }

    private static boolean steers(Input input) {
        return input.forward() || input.backward() || input.left() || input.right();
    }

    /** Slides the pod toward the centre of its bore; true once there. The centre is inside blocks the pod already overlaps. */
    private static boolean centre(PodEntity pod, Slab slab, PodStats stats) {
        double speed = stats.alignSpeed();
        double dx = slab.centreX() - pod.getX();
        double dz = slab.centreZ() - pod.getZ();
        pod.setPos(pod.getX() + Mth.clamp(dx, -speed, speed), pod.getY(), pod.getZ() + Mth.clamp(dz, -speed, speed));
        return Math.abs(dx) <= speed + ALIGNED && Math.abs(dz) <= speed + ALIGNED;
    }

    /** The cells one bore step removes, and what is in them. */
    private record Slab(ServerLevel level, Direction direction, List<BlockPos> cells, double centreX, double centreZ) {
        static Slab of(PodEntity pod, Direction direction) {
            PodFootprint foot = PodFootprint.of(pod);
            int width = foot.width();
            int height = foot.height();
            int lowX = foot.lowX();
            int lowZ = foot.lowZ();
            int feetY = foot.feetY();
            List<BlockPos> cells = new ArrayList<>();
            if (direction == Direction.DOWN) {
                int y = Mth.ceil(pod.getY() - PodFootprint.EPSILON) - 1;
                for (int x = lowX; x < lowX + width; x++) {
                    for (int z = lowZ; z < lowZ + width; z++) {
                        cells.add(new BlockPos(x, y, z));
                    }
                }
            } else {
                boolean alongX = direction.getAxis() == Direction.Axis.X;
                int along = alongX ? lowX : lowZ;
                int front =
                        direction.getAxisDirection() == Direction.AxisDirection.POSITIVE ? along + width : along - 1;
                for (int lateral = alongX ? lowZ : lowX; lateral < (alongX ? lowZ : lowX) + width; lateral++) {
                    for (int y = feetY; y < feetY + height; y++) {
                        cells.add(alongX ? new BlockPos(front, y, lateral) : new BlockPos(lateral, y, front));
                    }
                }
            }
            return new Slab((ServerLevel) pod.level(), direction, cells, lowX + width / 2.0, lowZ + width / 2.0);
        }

        BlockPos origin() {
            return cells.getFirst();
        }

        boolean hasCompanyRock() {
            return cells.stream().anyMatch(pos -> state(pos).is(HazardBlocks.UNDIGGABLE));
        }

        boolean hasCrystal() {
            return cells.stream().anyMatch(pos -> state(pos).is(RINGING));
        }

        boolean hasOvergrowth() {
            return cells.stream().anyMatch(pos -> state(pos).is(LayerBlocks.OVERGROWTH));
        }

        /** A sideways slab with any grained crust in it: the grain runs up and down, so a drill bores along it and never across it. */
        boolean acrossGrain() {
            return direction.getAxis().isHorizontal()
                    && cells.stream().anyMatch(pos -> state(pos).is(LayerBlocks.GRAINED_CRUST));
        }

        private boolean hasBand() {
            return cells.stream().anyMatch(pos -> state(pos).is(ColonyKit.HAZARD_BAND));
        }

        boolean hasGasPocket() {
            return cells.stream().anyMatch(pos -> state(pos).is(HazardBlocks.GAS_POCKET));
        }

        boolean hasWork() {
            return cells.stream().anyMatch(pos -> breakable(state(pos)));
        }

        /**
         * A slab is refused whole, so the bore is never ragged: unbreakable, Company rock to a drill that cannot bite it or a hull too hot to (#526), outside the world, the ceiling row, last-layer crust, or
         * a cell that cannot change without loading a chunk (breaking a block tells its four sides, so a bore at the edge of the
         * loaded chunks waits until the next one is loaded; a pilot's view keeps the chunks around a bore loaded).
         * Also a {@link DrillProof} block that holds something: a plinth with a find on it (#1878).
         * The one unbreakable block a drill takes is an outpost's hazard band, where {@link OutpostFloor#opensFor} says
         * (#2355), and not where a pad plate lies on it: a plate has no collision, so the pod stands on the floor and
         * would cut it from under the plate.
         */
        boolean allowed(PodEntity pod) {
            LoadedBlocks blocks = blocks();
            boolean bandOpens =
                    hasBand() && OutpostFloor.opensFor(level, cells) && !DrillRefusals.plateOver(blocks, cells);
            for (BlockPos pos : cells) {
                BlockState state = blocks.getBlockState(pos);
                if (level.isOutsideBuildHeight(pos) || pos.getY() >= level.getMaxY() || !blocks.canChange(pos)) {
                    return false;
                }
                if (state.getBlock() instanceof DrillProof proof && proof.drillProof(level, pos)) {
                    return false;
                }
                if (state.is(HazardBlocks.UNDIGGABLE)) {
                    if (!PodRockBite.canBite(pod) || PodRockBite.tooHot(pod)) {
                        return false;
                    }
                } else if (state.is(ColonyKit.HAZARD_BAND)) {
                    if (!bandOpens) {
                        return false;
                    }
                } else if (breakable(state)
                        && (state.getDestroySpeed(level, pos) < 0 || isLastFloor(level, pos, state))) {
                    return false;
                }
            }
            return true;
        }

        /** The rock of the slab that is too hard for a drill of {@code drillTier}, if any is. */
        Optional<BlockState> hardFor(int drillTier) {
            return cells.stream()
                    .map(this::state)
                    .filter(state -> HardRock.slows(state, drillTier) > 1)
                    .findFirst();
        }

        /** The hot rock of the slab, if it has any. */
        Optional<BlockState> hot() {
            return cells.stream().map(this::state).filter(HotRock::is).findFirst();
        }

        int drillTicks(PodStats stats, int drillTier) {
            int depth = Depth.of(
                    level, cells.stream().mapToInt(BlockPos::getY).min().orElseThrow());
            int ticks = 1;
            for (BlockPos pos : cells) {
                BlockState state = state(pos);
                if (state.is(HazardBlocks.UNDIGGABLE)) {
                    ticks = Math.max(ticks, PodRockBite.drillTicks(stats, depth));
                } else if (state.is(ColonyKit.HAZARD_BAND)) {
                    // Unbreakable to a hand, so it has no hardness of its own: it cuts as the crust it frames does.
                    ticks = Math.max(
                            ticks, PodDrill.drillTicks(stats, LayerBlocks.BREACH_CRUST.defaultDestroyTime(), depth));
                } else if (breakable(state)) {
                    ticks = Math.max(ticks, PodDrill.drillTicks(stats, hardness(pos, state, drillTier), depth));
                }
            }
            return ticks;
        }

        /**
         * How hard a block is to this drill. What lava and water left in a layer ({@link LayerBlocks#LAVA_STONE}) is
         * never harder than the layer's own rock: a flooded bore turns each source of lava it reaches to obsidian,
         * which would hold a drill for a minute (#2792).
         */
        private float hardness(BlockPos pos, BlockState state, int drillTier) {
            float hardness = state.getDestroySpeed(level, pos) * HardRock.slows(state, drillTier);
            if (!state.is(LayerBlocks.LAVA_STONE)) {
                return hardness;
            }
            return LayerChain.layerAt(level, pos.getY())
                    .map(band -> LayerBlocks.layerGround(band.layer()).defaultBlockState())
                    .map(rock ->
                            Math.min(hardness, rock.getBlock().defaultDestroyTime() * HardRock.slows(rock, drillTier)))
                    .orElse(hardness);
        }

        /** A full bay, or cargo that cannot be read, loses the ore: a drill that refused would trap the pod in its own tunnel (SPEC: only ore is kept). */
        void bore(PodEntity pod, PodStats stats) {
            boolean band = hasBand();
            boolean crust = false;
            Optional<BlockState> hot = hot();
            for (BlockPos pos : cells) {
                BlockState state = state(pos);
                if (!breakable(state)) {
                    continue;
                }
                if (state.is(LayerBlocks.BREACH_CRUST)) {
                    crust = true;
                    BreachService.breakCrust(level, pos);
                } else {
                    OreRegistry.typeOf(state.getBlock()).ifPresent(ore -> {
                        if (pod.cargo().isReadable()) {
                            if (pod.cargoUsed() >= stats.cargoSlots()) {
                                PodCues.oreLost(pod);
                            }
                            ItemStack mined = OreRegistry.stack(ore);
                            pod.cargo().tryAdd(pod, HoldReason.MINED, mined);
                            // A full hold shows on the gauge; one over its bay's size needs more than a slot freed.
                            if (pod.cargo().isOver(pod)
                                    && pod.getControllingPassenger() instanceof ServerPlayer pilot) {
                                // action-bar: deepcharter.ore.lost_hold_over
                                pilot.sendOverlayMessage(lostOver(pod, mined));
                            }
                        } else {
                            pod.cargo().logDiscardedOre(pod);
                        }
                    });
                    // A find (#1659) rides home in the hold as an ore does: one of its kind's at random. A full
                    // hold loses it, as it does an ore, but a find is rare: the pilot is told what was lost.
                    FindRegistry.kindOf(state.getBlock()).ifPresent(kind -> {
                        if (pod.cargo().isReadable()) {
                            ItemStack find = FindRegistry.roll(kind, level.getRandom());
                            if (!pod.cargo().tryAddFind(pod, HoldReason.MINED, find)
                                    && pod.getControllingPassenger() instanceof ServerPlayer pilot) {
                                pilot.sendOverlayMessage(
                                        pod.cargo().isOver(pod)
                                                ? lostOver(pod, find)
                                                : Component.translatable(
                                                        "deepcharter.find.lost_hold_full", find.getHoverName()));
                            }
                        } else {
                            pod.cargo().logDiscardedOre(pod);
                        }
                    });
                    if (state.is(BuriedScrap.BLOCK)) {
                        keepScrap(pod, pos, state);
                    }
                    if (state.is(SlagBrick.WASTE_ROCK)) {
                        PodLining.keepSpoil(pod, state.getBlock());
                    }
                    // A fuse box (#2206) goes with the slab, like any rock in it.
                    if (state.is(FuseBox.BLOCK) && pod.getControllingPassenger() instanceof ServerPlayer pilot) {
                        FuseBox.drilledOut(pilot, level, pos);
                    }
                    level.destroyBlock(pos, false);
                    if (state.is(HazardBlocks.GAS_POCKET)) {
                        GasHazard.vent(level, pos, pod, pod.chassis().blastShare(pod.drillDirection()));
                    }
                    if (Overgrowth.cutsBore(state)) {
                        Overgrowth.markBore(level, pos);
                    }
                }
            }
            if (band) {
                OutpostFloor.repaintBand(level, cells);
            }
            if (crust) {
                HullLosses.take(pod, HullCause.CRUST_BORE, stats.crustHullDamage());
            }
            hot.ifPresent(rock -> HotRock.bored(pod, rock));
        }

        /**
         * Buried scrap (#1959) rides home in the hold: the scrap its loot table gives, stacked as a pack stacks it. A
         * full hold loses it, as it does an ore, and the pilot is told what was lost, as for a find. The pilot's first
         * scrap kept says once what it is and where it goes.
         */
        private void keepScrap(PodEntity pod, BlockPos pos, BlockState state) {
            if (!pod.cargo().isReadable()) {
                pod.cargo().logDiscardedOre(pod);
                return;
            }
            @Nullable ServerPlayer pilot = pod.getControllingPassenger() instanceof ServerPlayer player ? player : null;
            boolean kept = false;
            for (ItemStack drop : Block.getDrops(state, level, pos, null)) {
                ItemStack lost = pod.cargo().tryAddScrap(pod, HoldReason.MINED, drop);
                kept |= lost.getCount() < drop.getCount();
                if (!lost.isEmpty() && pilot != null) {
                    pilot.sendOverlayMessage(
                            pod.cargo().isOver(pod)
                                    ? lostOver(pod, lost)
                                    : Component.translatable(
                                            "deepcharter.ore.scrap_lost_hold_full", lost.getHoverName()));
                }
            }
            if (kept
                    && pilot != null
                    && ReadMarks.isReadable(pilot)
                    && !ReadMarks.isRead(pilot, BuriedScrap.FIRST_DRILLED_MARK)) {
                ReadMarks.mark(pilot, BuriedScrap.FIRST_DRILLED_MARK);
                pilot.sendSystemMessage(Component.translatable("deepcharter.ore.first_buried_scrap"));
            }
        }

        /** What a hold over its bay's size lost, and how many stacks have to go before it takes more. */
        private static Component lostOver(PodEntity pod, ItemStack lost) {
            int occupied = pod.cargo().occupied();
            int capacity = PodStats.of(pod).cargoSlots();
            return Component.translatable(
                    "deepcharter.ore.lost_hold_over",
                    lost.getHoverName(),
                    capacity,
                    occupied,
                    PodCargo.toGo(occupied, capacity));
        }

        private BlockState state(BlockPos pos) {
            return blocks().getBlockState(pos);
        }

        /** A cell in an unloaded chunk reads as air, so the plain read never loads the chunk next door at the edge of a bore. */
        private LoadedBlocks blocks() {
            return new LoadedBlocks(level);
        }

        private static boolean breakable(BlockState state) {
            return !state.isAir() && !(state.getBlock() instanceof LiquidBlock) && !state.is(POD_PASSES);
        }
    }

    /**
     * True for what a drill takes nothing of at the bottom of the world: the last layer's floor ({@link LastFloor}),
     * and that layer's crust in any row, grained or not.
     */
    static boolean isLastFloor(ServerLevel level, BlockPos pos, BlockState state) {
        return LastFloor.holds(level, pos)
                || ((state.is(LayerBlocks.BREACH_CRUST) || state.is(LayerBlocks.GRAINED_CRUST))
                        && LayerChain.layerAt(level, pos.getY())
                                .filter(band -> band.layer() >= LayerChain.layerCount(level))
                                .isPresent());
    }
}
