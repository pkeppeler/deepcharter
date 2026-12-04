package io.github.pkeppeler.deepcharter.scanner;

import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * A vertical slice of blocks in a pod's facing plane: one block thick, running along {@code facing}
 * and centred on {@code origin}. How far it reaches and what it tells apart depend on the scanner's tier
 * ({@link ScannerTuning}). Shared code over any {@link BlockGetter}.
 *
 * <p>Cells are addressed by {@code ahead} (blocks along the facing, negative behind) and {@code up}
 * (blocks above the origin, negative below). An unloaded chunk reads as air.
 */
public final class ScanSlice {
    /** Ore blocks, by the common convention tag. */
    public static final TagKey<Block> ORES =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("c", "ores"));

    /**
     * What a scanner glints at from {@link ScannerTuning#findGlintTier()} and names from {@link ScannerTuning#findKindTier()}:
     * the finds (#1659) and the deep crates of a crate cave (#1653).
     */
    public static final TagKey<Block> GLINTS =
            TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("deepcharter", "scanner_glints"));

    private static final ScannerTuning TUNING = ScannerTuning.DEFAULT;

    private final int tier;
    private final ScanArea area;
    private final BlockPos origin;
    private final Direction facing;
    private final Cell[] cells;
    private final BlockState[] states;

    private ScanSlice(int tier, ScanArea area, BlockPos origin, Direction facing, Cell[] cells, BlockState[] states) {
        this.tier = tier;
        this.area = area;
        this.origin = origin;
        this.facing = facing;
        this.cells = cells;
        this.states = states;
    }

    /**
     * What the pod's scanner sees, or empty when the pod has no working scanner (none fitted, another charter's, or a pod
     * whose parts are unreadable). Never throws on unreadable pod state.
     */
    public static Optional<ScanSlice> scan(BlockGetter level, PodEntity pod) {
        return scan(level, pod, Set.of());
    }

    /**
     * As {@link #scan(BlockGetter, PodEntity)}, showing each find at a position in {@code marked} (a survey slip's,
     * #1653, as {@link BlockPos#asLong}) as the find it is, whatever the tier.
     */
    public static Optional<ScanSlice> scan(BlockGetter level, PodEntity pod, Set<Long> marked) {
        int tier = PodComponents.effectiveTier(pod, ComponentTrack.SCANNER);
        return tier == 0
                ? Optional.empty()
                : Optional.of(scan(level, pod.blockPosition(), pod.getDirection(), tier, pod.chassis(), marked));
    }

    /**
     * Whether {@link #scan(BlockGetter, PodEntity)} would show an ore: the same tier, area and facing, but it only asks each block
     * whether it is an ore, and stops at the first. False when the pod has no working scanner. Never throws on unreadable pod state.
     */
    public static boolean hasOre(BlockGetter level, PodEntity pod) {
        int tier = PodComponents.effectiveTier(pod, ComponentTrack.SCANNER);
        if (tier == 0) {
            return false;
        }
        ScanArea area = TUNING.area(tier);
        BlockPos origin = pod.blockPosition();
        Direction facing = pod.getDirection();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int up = area.up(); up >= -area.down(); up--) {
            for (int ahead = -area.halfWidth(); ahead <= area.halfWidth(); ahead++) {
                pos.set(origin).move(facing, ahead).move(Direction.UP, up);
                if (level.getBlockState(pos).is(ORES)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Reads the slice of a scanner of {@code tier} (1 or more) around {@code origin}, the feet of a pod of {@code
     * chassis}, whose bore sets how far beside the plane lava counts.
     */
    public static ScanSlice scan(BlockGetter level, BlockPos origin, Direction facing, int tier, Chassis chassis) {
        return scan(level, origin, facing, tier, chassis, Set.of());
    }

    /** As the overload without {@code marked}, with a survey slip's marks (#1653) shown as their finds at any tier. */
    public static ScanSlice scan(
            BlockGetter level, BlockPos origin, Direction facing, int tier, Chassis chassis, Set<Long> marked) {
        if (facing.getAxis().isVertical()) {
            throw new IllegalArgumentException("a slice runs along a horizontal facing, not " + facing);
        }
        ScanArea area = TUNING.area(tier);
        boolean showsLava = TUNING.showsLava(tier);
        boolean showsGas = TUNING.showsGas(tier);
        boolean glints = TUNING.glintsAtFinds(tier);
        boolean names = TUNING.namesFinds(tier);
        int lavaSpread = TUNING.lavaSpread(chassis);
        Cell[] cells = new Cell[area.columns() * area.rows()];
        BlockState[] states = new BlockState[cells.length];
        for (int up = area.up(); up >= -area.down(); up--) {
            for (int ahead = -area.halfWidth(); ahead <= area.halfWidth(); ahead++) {
                BlockPos pos = origin.relative(facing, ahead).above(up);
                BlockState state = level.getBlockState(pos);
                int index = index(area, ahead, up);
                if (state.is(GLINTS) && !names && !marked.contains(pos.asLong())) {
                    // A find the tier does not name is drawn, and read out, as the rock it sits in (#1659); a deep
                    // crate (#1653) as the cave it stands in.
                    boolean inRock = state.getBlock() instanceof OreBlock;
                    cells[index] = glints ? Cell.FIND_GLINT : inRock ? Cell.ROCK : Cell.AIR;
                    states[index] = inRock ? OreBlock.hostRock(state) : Blocks.AIR.defaultBlockState();
                    continue;
                }
                cells[index] = classify(level, pos, state, facing, showsLava, showsGas, lavaSpread);
                states[index] = state;
            }
        }
        return new ScanSlice(tier, area, origin.immutable(), facing, cells, states);
    }

    public int tier() {
        return tier;
    }

    /**
     * Whether {@code other} reads the same as this slice: the same tier, place, facing, cells and block states. A
     * rescan of rock that has not changed is such a slice, so a picture drawn from this one still shows it (#1507).
     */
    public boolean sameReading(ScanSlice other) {
        return other == this
                || (tier == other.tier
                        && area.equals(other.area)
                        && origin.equals(other.origin)
                        && facing == other.facing
                        && Arrays.equals(cells, other.cells)
                        && Arrays.equals(states, other.states));
    }

    public ScanArea area() {
        return area;
    }

    /** The block the slice is centred on: the pod's feet when it was read. */
    public BlockPos origin() {
        return origin;
    }

    /**
     * The world position of the cell ({@code ahead}, {@code up}), as {@link BlockPos#asLong}: the client's rock grain
     * reads it for every cell on every rescan, so it allocates no position.
     */
    public long posLong(int ahead, int up) {
        return BlockPos.asLong(
                origin.getX() + facing.getStepX() * ahead,
                origin.getY() + up,
                origin.getZ() + facing.getStepZ() * ahead);
    }

    public Cell cell(int ahead, int up) {
        if (!area.contains(ahead, up)) {
            throw new IllegalArgumentException("cell (ahead %d, up %d) is outside the slice".formatted(ahead, up));
        }
        return cells[index(area, ahead, up)];
    }

    /**
     * The block state in a cell, whatever the cell reads as: the client draws a rock or ore cell with this state's own texture (an ore in green shale
     * draws green shale). For a lava cell it is
     * the lava, or air for lava only beside the plane, and for water or a plant on a scanner that reads them as open space it is that block.
     */
    public BlockState state(int ahead, int up) {
        if (!area.contains(ahead, up)) {
            throw new IllegalArgumentException("cell (ahead %d, up %d) is outside the slice".formatted(ahead, up));
        }
        return states[index(area, ahead, up)];
    }

    /** Row-major, top row first, so the HUD can walk the array in draw order. */
    private static int index(ScanArea area, int ahead, int up) {
        return (area.up() - up) * area.columns() + ahead + area.halfWidth();
    }

    private static Cell classify(
            BlockGetter level,
            BlockPos pos,
            BlockState state,
            Direction facing,
            boolean showsLava,
            boolean showsGas,
            int lavaSpread) {
        if (state.is(ORES)) {
            return new Cell.Ore(state.getBlock());
        }
        if (state.is(GLINTS)) {
            return new Cell.Find(state.getBlock());
        }
        if (showsGas && state.is(HazardBlocks.GAS_POCKET)) {
            return Cell.GAS;
        }
        if (showsLava) {
            Cell lava = lavaReading(level, pos, facing, lavaSpread);
            if (lava != null) {
                return lava;
            }
        }
        // Fluids are named explicitly so the rule does not depend on their collision shapes.
        if (state.getBlock() instanceof LiquidBlock) {
            return Cell.AIR;
        }
        return state.getCollisionShape(level, pos).isEmpty() ? Cell.AIR : Cell.ROCK;
    }

    /**
     * {@link Cell#LAVA} when the block at {@code pos} is lava, {@link Cell#LAVA_NEAR} when only a block within {@link ScannerTuning#lavaSpread(Chassis)}
     * blocks either side of the plane at that spot is, and null for neither. The pod's bore is wider than the one-block plane, and lava beside
     * the plane is lava the pod can touch.
     */
    private static @Nullable Cell lavaReading(BlockGetter level, BlockPos pos, Direction facing, int lavaSpread) {
        if (level.getFluidState(pos).is(FluidTags.LAVA)) {
            return Cell.LAVA;
        }
        Direction side = facing.getClockWise();
        for (int distance = 1; distance <= lavaSpread; distance++) {
            if (level.getFluidState(pos.relative(side, distance)).is(FluidTags.LAVA)
                    || level.getFluidState(pos.relative(side, -distance)).is(FluidTags.LAVA)) {
                return Cell.LAVA_NEAR;
            }
        }
        return null;
    }

    /** What a cell holds. */
    public sealed interface Cell {
        Cell AIR = new Air();
        Cell ROCK = new Rock();
        Cell LAVA = new Lava();
        Cell LAVA_NEAR = new LavaNear();
        Cell GAS = new Gas();
        Cell FIND_GLINT = new FindGlint();

        /**
         * Anything without a collision shape, and any fluid: air, water, plants, and lava on a scanner below {@link ScannerTuning#lavaTier()}.
         * Water reads as open space at every tier: there is no water hazard (docs/BLOCKERS.md).
         */
        record Air() implements Cell {}

        /**
         * Solid, and not ore. Below {@link ScannerTuning#gasTier()} this includes gas pockets, which look like stone.
         */
        record Rock() implements Cell {}

        /** A cell with lava in it, seen by a scanner of {@link ScannerTuning#lavaTier()} or better. */
        record Lava() implements Cell {}

        /**
         * A cell with no lava in it but lava within {@link ScannerTuning#lavaSpread(Chassis)} blocks beside the plane,
         * seen by a scanner of {@link ScannerTuning#lavaTier()} or better.
         */
        record LavaNear() implements Cell {}

        /** A gas pocket, seen by a scanner of {@link ScannerTuning#gasTier()} or better. */
        record Gas() implements Cell {}

        record Ore(Block block) implements Cell {}

        /**
         * A find (#1659) on a scanner of {@link ScannerTuning#findGlintTier()} that does not name it: "something's
         * here".
         */
        record FindGlint() implements Cell {}

        /**
         * A find, its kind named, on a scanner of {@link ScannerTuning#findKindTier()} or better: drawn as an ore is.
         */
        record Find(Block block) implements Cell {}
    }
}
