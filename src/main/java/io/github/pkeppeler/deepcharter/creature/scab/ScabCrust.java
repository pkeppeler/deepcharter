package io.github.pkeppeler.deepcharter.creature.scab;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Overgrowth;
import io.github.pkeppeler.deepcharter.outpost.OutpostData;
import io.github.pkeppeler.deepcharter.pad.PadBlock;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodCrustPush;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;

/**
 * Where the Scabs' crust may be laid (#931, ADR 0317). A row of a fresh bore closes whole or not at all, behind the
 * pod, and never on anything that is somebody's. The crust itself is {@link ScabCrustBlock}.
 */
public final class ScabCrust {
    private static final ResourceKey<Block> KEY =
            ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "scab_crust"));

    /** It has no item and drops nothing, and a bare hand takes it away. */
    public static final Block BLOCK = Registry.register(
            BuiltInRegistries.BLOCK,
            KEY,
            new ScabCrustBlock(BlockBehaviour.Properties.of()
                    .setId(KEY)
                    .strength(ScabTuning.DEFAULT.crust().hardness(), 1f)
                    .sound(SoundType.BASALT)
                    .lightLevel(state -> state.getValue(ScabCrustBlock.FRESH)
                            ? ScabTuning.DEFAULT.crust().light()
                            : 0)
                    // A piston that pops a block tells it nothing, and a plug's lava would be gone.
                    .pushReaction(PushReaction.IMMOVEABLE)
                    .noLootTable()));

    /** Why a row stays open. */
    public enum Refusal {
        /** Bored too long ago. */
        OLD,
        /** On ground that is not loaded, or whose entities are not there yet. */
        NOT_LOADED,
        /** Something stands in one of its cells: a ladder, a torch, lava, rock. */
        FILLED,
        /** It opens to the side, so crust would close nothing. */
        OPEN_SIDE,
        /** Lining holds it open. */
        LINED,
        /** At a pad. */
        PAD,
        /** In an outpost, or the outposts cannot be read. */
        OUTPOST,
        /** A pod, a person, a creature or a dropped item is in it. */
        OCCUPIED,
        /** A pod is too near, or it lies between two pods. */
        POD,
        /** A tow cable runs through it. */
        TOW_LINE,
        /** As many rows as may be lie over a pod already. */
        ENOUGH,
        /** The tank of a pod would not last through what lies over it and the climb out of the layer. */
        TANK;

        /** Whether it is over as soon as somebody moves on. */
        boolean passes() {
            return this == POD || this == OCCUPIED || this == TOW_LINE;
        }
    }

    /** The rows that hold crust the Scabs laid, by their cells. Held in memory: see {@link #wayHome}. */
    private static final Map<ResourceKey<Level>, Map<List<BlockPos>, FreshBores.Row>> CLOSED = new HashMap<>();

    /** Blocks from a pod within which somebody of its charter on foot counts as its crew. */
    private static final int CREW_BESIDE = 16;

    private ScabCrust() {}

    public static void init() {
        FreshBores.init();
        ServerPlayerEvents.JOIN.register(ScabCrust::freePlayer);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> CLOSED.clear());
    }

    /**
     * Lays one cell of crust in {@code row}, and answers which; empty when the row is closed or must stay open. The
     * whole row is judged again each time, so whoever comes meanwhile stops it.
     */
    public static Optional<BlockPos> layNext(ServerLevel level, FreshBores.Row row) {
        if (refusal(level, row).isPresent()) {
            return Optional.empty();
        }
        Optional<BlockPos> next = row.cells().stream()
                .filter(cell -> level.getBlockState(cell).isAir())
                .findFirst();
        next.ifPresent(cell -> {
            level.setBlock(cell, BLOCK.defaultBlockState(), Block.UPDATE_ALL);
            CLOSED.computeIfAbsent(level.dimension(), key -> new HashMap<>()).put(row.cells(), row);
        });
        return next;
    }

    /**
     * Why {@code row} may not close for the sake of {@code pod}: it would be a row too many on its way home, or its
     * tank would not last. The one question for every pod that may have to come up through the row, whoever's it is and
     * with anybody in it or not: {@link #pods} asks it of each near the row, and the Scabs of the pod they came for,
     * wherever that is. Shut rows are counted from what the Scabs remember and from the blocks, and the larger number
     * holds: after a restart they remember nothing.
     */
    public static Optional<Refusal> wayHome(ServerLevel level, PodEntity pod, FreshBores.Row row) {
        ScabTuning.Place tuning = ScabTuning.DEFAULT.place();
        int rows = Math.max(remembered(level, pod, row), standing(level, pod, row)) + 1;
        if (rows > tuning.mostClosed()) {
            return Optional.of(Refusal.ENOUGH);
        }
        // Along a tunnel the way to the shaft is not known, so it is taken for as long as one may be.
        double drive = row.axis() == Direction.Axis.Y ? aside(pod.getBoundingBox(), row) : tuning.sameBore();
        return lastsHome(level, pod, rows, drive) ? Optional.empty() : Optional.of(Refusal.TANK);
    }

    /** The shut rows but {@code row} that the Scabs laid near {@code pod} or near anything it has just bored. */
    private static int remembered(ServerLevel level, PodEntity pod, FreshBores.Row row) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        Map<List<BlockPos>, FreshBores.Row> closed = CLOSED.getOrDefault(level.dimension(), new HashMap<>());
        // Ground that is not loaded keeps its crust.
        closed.keySet()
                .removeIf(cells -> cells.stream()
                        .allMatch(cell -> blocks.canChange(cell)
                                && !blocks.getBlockState(cell).is(BLOCK)));
        List<BlockPos> been = new ArrayList<>(List.of(pod.blockPosition()));
        FreshBores.of(level, pod.getUUID())
                .forEach(bored -> been.add(bored.cells().getFirst()));
        return (int) closed.keySet().stream()
                .filter(cells -> !cells.equals(row.cells()))
                .filter(cells -> been.stream().anyMatch(at -> isNear(at, cells.getFirst())))
                .count();
    }

    /** The rows but {@code row} with crust in them, by the blocks: along {@code row}'s bore, and in the pod's own. */
    private static int standing(ServerLevel level, PodEntity pod, FreshBores.Row row) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        Direction.Axis axis = row.axis();
        int at = Mth.floor(pod.getBoundingBox().getCenter().get(axis));
        int far = Math.abs(row.at() - at) + ScabTuning.DEFAULT.place().boreBlocks();
        int step = row.at() >= at ? 1 : -1;
        int rows = 0;
        for (int n = 0; n <= far; n++) {
            int by = at + n * step - row.at();
            if (by != 0
                    && row.cells().stream()
                            .anyMatch(cell -> blocks.getBlockState(cell.relative(axis, by))
                                    .is(BLOCK))) {
                rows++;
            }
        }
        boolean inBore = aside(pod.getBoundingBox(), row) == 0;
        return rows + (inBore ? 0 : ScabLid.over(pod).map(ScabLid::rows).orElse(0));
    }

    private static boolean isNear(BlockPos at, BlockPos shut) {
        ScabTuning.Place tuning = ScabTuning.DEFAULT.place();
        return Math.abs(at.getX() - shut.getX()) <= tuning.sameBore()
                && Math.abs(at.getZ() - shut.getZ()) <= tuning.sameBore();
    }

    /** Blocks from {@code hull} to the bore that {@code row} is in, across it: 0 for a pod in that bore. */
    private static double aside(AABB hull, FreshBores.Row row) {
        AABB box = boxOf(row);
        double sum = 0;
        for (Direction.Axis axis : Direction.Axis.values()) {
            if (axis != row.axis()) {
                double off = Math.max(0, Math.max(box.min(axis) - hull.max(axis), hull.min(axis) - box.max(axis)));
                sum += off * off;
            }
        }
        return Math.sqrt(sum);
    }

    private static AABB boxOf(FreshBores.Row row) {
        return AABB.encapsulatingFullBlocks(row.cells().getFirst(), row.cells().getLast());
    }

    /** Whether there is a cell of {@code row} left to lay, and nothing against it. */
    static boolean canClose(ServerLevel level, FreshBores.Row row) {
        return refusal(level, row).isEmpty()
                && row.cells().stream()
                        .anyMatch(cell -> level.getBlockState(cell).isAir());
    }

    /** Why {@code row} must stay open now, if it must. Loads nothing. */
    public static Optional<Refusal> refusal(ServerLevel level, FreshBores.Row row) {
        if (!FreshBores.isFresh(level, row)) {
            return Optional.of(Refusal.OLD);
        }
        LoadedBlocks blocks = new LoadedBlocks(level);
        for (BlockPos cell : row.cells()) {
            // After a load the blocks are there before what lies among them.
            if (!blocks.canChange(cell) || !level.areEntitiesLoaded(ChunkPos.pack(cell))) {
                return Optional.of(Refusal.NOT_LOADED);
            }
            BlockState state = blocks.getBlockState(cell);
            if (!state.isAir() && !state.is(BLOCK)) {
                return Optional.of(Refusal.FILLED);
            }
        }
        if (opensAside(level, blocks, row)) {
            return Optional.of(Refusal.OPEN_SIDE);
        }
        Optional<Refusal> held = held(level, blocks, row);
        if (held.isPresent()) {
            return held;
        }
        AABB box =
                AABB.encapsulatingFullBlocks(row.cells().getFirst(), row.cells().getLast());
        // entity-query: the row's own chunks are loaded, and are asked for above
        if (!level.getEntities((Entity) null, box, one -> !one.isSpectator()).isEmpty()) {
            return Optional.of(Refusal.OCCUPIED);
        }
        return pods(level, row, box);
    }

    /** What is somebody's near {@code row}: lining, a pad or an outpost. */
    private static Optional<Refusal> held(ServerLevel level, LoadedBlocks blocks, FreshBores.Row row) {
        BlockPos low = row.cells().getFirst();
        BlockPos high = row.cells().getLast();
        int reach = ScabTuning.DEFAULT.place().holdReach();
        for (BlockPos near :
                BlockPos.betweenClosed(low.offset(-reach, -reach, -reach), high.offset(reach, reach, reach))) {
            BlockState state = blocks.getBlockState(near);
            if (state.is(Overgrowth.LINING)) {
                return Optional.of(Refusal.LINED);
            }
            if (state.getBlock() instanceof PadBlock) {
                return Optional.of(Refusal.PAD);
            }
        }
        OutpostData outposts = OutpostData.get(level.getServer());
        if (!outposts.isReadable()
                || row.cells().stream()
                        .anyMatch(cell ->
                                outposts.containing(level.dimension(), cell).isPresent())) {
            return Optional.of(Refusal.OUTPOST);
        }
        return Optional.empty();
    }

    /**
     * Where lava runs into {@code row}: still lava in the wall beside it, with some of it in the row already. Crust
     * goes there and not in the bore, so a pod that climbs home does not break it open over itself.
     */
    public static Optional<BlockPos> leak(ServerLevel level, FreshBores.Row row) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        if (!FreshBores.isFresh(level, row)
                || row.cells().stream().noneMatch(cell -> runs(blocks, cell))
                || held(level, blocks, row).isPresent()) {
            return Optional.empty();
        }
        for (BlockPos cell : row.cells()) {
            for (Direction side : Direction.values()) {
                BlockPos beside = cell.relative(side);
                // Lava runs in from beside and from above, never up.
                if (side != Direction.DOWN
                        && side.getAxis() != row.axis()
                        && !row.cells().contains(beside)
                        && blocks.canChange(beside)
                        && blocks.getBlockState(beside).is(Blocks.LAVA)
                        && blocks.getFluidState(beside).isSource()
                        && !isTaken(level, new AABB(beside))) {
                    return Optional.of(beside);
                }
            }
        }
        return Optional.empty();
    }

    /** Stops the leak at {@code source}, which {@link #leak} found. */
    static void plug(ServerLevel level, BlockPos source) {
        level.setBlock(source, BLOCK.defaultBlockState().setValue(ScabCrustBlock.PLUG, true), Block.UPDATE_ALL);
    }

    /** Whether anybody or anything is in {@code box}, or a tow cable runs through it. */
    private static boolean isTaken(ServerLevel level, AABB box) {
        // entity-query: the box is on ground that is loaded, and is asked for before
        return !level.getEntities((Entity) null, box, one -> !one.isSpectator()).isEmpty()
                || podsNear(level, box).stream().anyMatch(pod -> isTowedThrough(pod, box));
    }

    /**
     * Whether crust can do {@code pod} any harm: somebody is aboard or by it, or it would get home without. A wreck
     * and a parked pod that is stranded anyway lose nothing, and ward no shaft. Stranded is one that would not get
     * home by the shortest drive there can be, since its real one is not known.
     */
    private static boolean isOwedAWay(ServerLevel level, PodEntity pod, FreshBores.Row row) {
        return pod.getPassengers().stream().anyMatch(Player.class::isInstance)
                || (!Wrecks.isWreck(pod)
                        && (hasCrewBeside(level, pod) || lastsHome(level, pod, 0, aside(pod.getBoundingBox(), row))));
    }

    /** Whether somebody of its charter stands by {@code pod}, to fill it from a can perhaps. */
    private static boolean hasCrewBeside(ServerLevel level, PodEntity pod) {
        double reach = CREW_BESIDE;
        return level.players().stream()
                .anyMatch(player -> !player.isSpectator()
                        && player.distanceToSqr(pod) <= reach * reach
                        && PodComponents.mayUse(player, pod));
    }

    /** The pods within {@code sameBore} to the side of {@code box}, over it and down to the floor of the layer. */
    static List<PodEntity> podsNear(ServerLevel level, AABB box) {
        ScabTuning.Place tuning = ScabTuning.DEFAULT.place();
        AABB near = box.inflate(tuning.sameBore(), tuning.boreBlocks(), tuning.sameBore());
        double floor = LayerChain.layerAt(level, Mth.floor(box.minY))
                .map(band -> (double) band.minY())
                .orElse(near.minY);
        // entity-query: a pod whose chunk is not loaded has nobody at its controls, and crust crumbles
        return level.getEntities(
                EntityTypeTest.forClass(PodEntity.class), near.setMinY(Math.min(near.minY, floor)), one -> true);
    }

    private static boolean isTowedThrough(PodEntity pod, AABB box) {
        return PodTowing.tower(pod)
                .filter(tower -> box.inflate(0.5)
                        .clip(
                                pod.getBoundingBox().getCenter(),
                                tower.getBoundingBox().getCenter())
                        .isPresent())
                .isPresent();
    }

    /** Whether lava runs through {@code row} that will drain once nothing feeds it. */
    static boolean runs(ServerLevel level, FreshBores.Row row) {
        LoadedBlocks blocks = new LoadedBlocks(level);
        return row.cells().stream().anyMatch(cell -> runs(blocks, cell));
    }

    private static boolean runs(LoadedBlocks blocks, BlockPos cell) {
        FluidState fluid = blocks.getFluidState(cell);
        return fluid.is(FluidTags.LAVA) && !fluid.isSource();
    }

    private static boolean opensAside(ServerLevel level, LoadedBlocks blocks, FreshBores.Row row) {
        for (BlockPos cell : row.cells()) {
            for (Direction side : Direction.values()) {
                BlockPos beside = cell.relative(side);
                if (side.getAxis() != row.axis()
                        && !row.cells().contains(beside)
                        && blocks.getBlockState(beside)
                                .getCollisionShape(level, beside)
                                .isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * What the pods near {@code row} have against it, crewed or parked. Every one that is not wholly over a shaft's row
     * may have to come up through it, by a tunnel off the shaft too, and is asked {@link #wayHome} if crust can harm
     * it. Of one side a row keeps {@code overPod} off the nearest; with pods on both sides it keeps
     * {@code betweenPods} off each. A tug goes down to a wreck and has to come back with it, so while one is near
     * nothing closes.
     */
    private static Optional<Refusal> pods(ServerLevel level, FreshBores.Row row, AABB box) {
        ScabTuning.Place tuning = ScabTuning.DEFAULT.place();
        double under = Double.MAX_VALUE;
        double over = Double.MAX_VALUE;
        List<PodEntity> below = new ArrayList<>();
        for (PodEntity pod : podsNear(level, box)) {
            if (isTowedThrough(pod, box)) {
                return Optional.of(Refusal.TOW_LINE);
            }
            if (pod.chassis().isTug()) {
                return Optional.of(Refusal.POD);
            }
            AABB hull = pod.getBoundingBox();
            double along = Math.max(
                    0,
                    Math.max(box.min(row.axis()) - hull.max(row.axis()), hull.min(row.axis()) - box.max(row.axis())));
            double off = Math.hypot(along, aside(hull, row));
            boolean isOver = hull.getCenter().get(row.axis()) > box.getCenter().get(row.axis());
            if (isOver) {
                over = Math.min(over, off);
            } else {
                under = Math.min(under, off);
            }
            // Nobody goes home down a shaft, so one that is wholly over its row need not pass it. Along a tunnel each
            // way may be the way home.
            if ((row.axis() != Direction.Axis.Y || hull.minY < box.maxY) && isOwedAWay(level, pod, row)) {
                below.add(pod);
            }
        }
        boolean between = under < Double.MAX_VALUE && over < Double.MAX_VALUE;
        if (Math.min(under, over) < (between ? tuning.betweenPods() : tuning.overPod())) {
            return Optional.of(Refusal.POD);
        }
        return below.stream().flatMap(pod -> wayHome(level, pod, row).stream()).findFirst();
    }

    /**
     * Whether {@code pod} still gets out of the layer, up to where an outpost can stand, with {@code rows} on its way:
     * a drive of {@code drive} blocks to the shaft, the push through each, and the climb.
     */
    private static boolean lastsHome(ServerLevel level, PodEntity pod, int rows, double drive) {
        return LayerChain.layerAt(level, pod.getBlockY())
                .map(band -> PodCrustPush.tankLasts(pod, rows, drive, band.maxY() + 1 - pod.getY()))
                .orElse(false);
    }

    /** Who logged out in a bore that has closed since comes back to air. */
    private static void freePlayer(ServerPlayer player) {
        BlockPos feet = player.blockPosition();
        for (BlockPos cell : List.of(feet, feet.above())) {
            if (player.level().getBlockState(cell).is(BLOCK)) {
                player.level().destroyBlock(cell, false);
            }
        }
    }
}
