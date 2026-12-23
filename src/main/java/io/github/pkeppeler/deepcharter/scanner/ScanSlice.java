package io.github.pkeppeler.deepcharter.scanner;

import io.github.pkeppeler.deepcharter.ore.FindRegistry;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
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
     * What a scanner glints at from {@link ScannerTuning#findGlintTier()} and names from {@link
     * ScannerTuning#findKindTier()}: the finds (#1659) and the deep crates of a crate cave (#1653).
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
    private final List<Mark> marks;

    private ScanSlice(
            int tier,
            ScanArea area,
            BlockPos origin,
            Direction facing,
            Cell[] cells,
            BlockState[] states,
            List<Mark> marks) {
        this.tier = tier;
        this.area = area;
        this.origin = origin;
        this.facing = facing;
        this.cells = cells;
        this.states = states;
        this.marks = List.copyOf(marks);
    }

    /**
     * What a charter's find sets add to its scanners (#1878).
     *
     * @param perkFactor 0, or with the layer 1 set whole how many times the tier's own area the scanner looks for
     *                   finds; finds then glint from tier 1
     * @param vault      the first colony's vault, shown wherever it is while it waits to be opened
     */
    public record FindReach(int perkFactor, Optional<BlockPos> vault) {
        public static final FindReach NONE = new FindReach(0, Optional.empty());

        public FindReach {
            if (perkFactor < 0) {
                throw new IllegalArgumentException("the perk reaches 0 or more times the area, got " + perkFactor);
            }
        }

        boolean findPerk() {
            return perkFactor > 0;
        }
    }

    /**
     * Something the scanner points at that may lie beyond its cells (#1878): a find the layer 1 set's perk found, or
     * the first colony's vault. {@code ahead} and {@code up} are counted as a cell's are but are not bounded by the
     * area: the map draws a mark beyond its edge at the edge, pointing the way.
     *
     * @param ahead blocks along the facing
     * @param up    blocks above the pod's feet
     * @param kind  what it is
     */
    public record Mark(int ahead, int up, MarkKind kind) {}

    /** What a {@link Mark} points at. */
    public enum MarkKind {
        /** A find. */
        FIND,
        /** The first colony's vault. */
        VAULT
    }

    /**
     * What the pod's scanner sees, or empty when the pod has no working scanner (none fitted, another charter's, or a
     * pod whose parts are unreadable), each find at a position in {@code marked} (a survey slip's, #1653, as {@link
     * BlockPos#asLong}) shown as the find it is, whatever the tier, with what the pod's charter's find sets add
     * ({@code reach}, #1878). Never throws on unreadable pod state.
     */
    public static Optional<ScanSlice> scan(BlockGetter level, PodEntity pod, Set<Long> marked, FindReach reach) {
        int tier = PodComponents.effectiveTier(pod, ComponentTrack.SCANNER);
        return tier == 0
                ? Optional.empty()
                : Optional.of(scan(level, pod.blockPosition(), pod.getDirection(), tier, pod.chassis(), marked, reach));
    }

    /**
     * The cells {@link #scan(BlockGetter, PodEntity, Set, FindReach)} shows, without its marks: what the explored map
     * remembers of a scan (#2264). A mark may lie past the cells, and looking for one costs far more than the cells.
     *
     * @param findPerk whether the layer 1 set is whole, so finds glint from tier 1
     */
    public static Optional<ScanSlice> scanCells(BlockGetter level, PodEntity pod, Set<Long> marked, boolean findPerk) {
        int tier = PodComponents.effectiveTier(pod, ComponentTrack.SCANNER);
        return tier == 0
                ? Optional.empty()
                : Optional.of(cells(
                        level,
                        pod.blockPosition(),
                        pod.getDirection(),
                        tier,
                        pod.chassis(),
                        marked,
                        findPerk,
                        List.of()));
    }

    /**
     * Whether {@link #scan(BlockGetter, PodEntity, Set, FindReach)} would show an ore: the same tier, area and facing,
     * but it only asks each block whether it is an ore, and stops at the first. False when the pod has no working
     * scanner. Never throws on unreadable pod state.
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
     * Whether the scan would show lava: false below the thermal tier, with no working scanner, or with none in the
     * slice. Never throws on unreadable pod state.
     */
    public static boolean hasLava(BlockGetter level, PodEntity pod) {
        int tier = PodComponents.effectiveTier(pod, ComponentTrack.SCANNER);
        if (tier < TUNING.lavaTier()) {
            return false;
        }
        ScanSlice slice =
                scan(level, pod.blockPosition(), pod.getDirection(), tier, pod.chassis(), Set.of(), FindReach.NONE);
        for (Cell cell : slice.cells) {
            if (cell == Cell.LAVA || cell == Cell.LAVA_NEAR) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads the slice of a scanner of {@code tier} (1 or more) around {@code origin}, the feet of a pod of {@code
     * chassis}, whose bore sets how far beside the plane lava counts, with a survey slip's marks (#1653) shown as their
     * finds at any tier, and what a charter's find sets add ({@code reach}, #1878, {@link FindReach#NONE} for none):
     * with the layer 1 perk a find glints from tier 1, and one within the perk's reach of the slice, in the plane or
     * within the bore's spread beside it, is a {@link Mark} even beyond the cells; the vault is a mark wherever it is.
     */
    public static ScanSlice scan(
            BlockGetter level,
            BlockPos origin,
            Direction facing,
            int tier,
            Chassis chassis,
            Set<Long> marked,
            FindReach reach) {
        List<Mark> marks = new ArrayList<>();
        if (reach.findPerk()) {
            perkMarks(level, origin, facing, TUNING.area(tier), reach.perkFactor(), TUNING.lavaSpread(chassis), marks);
        }
        reach.vault().ifPresent(vault -> {
            BlockPos d = vault.subtract(origin);
            marks.add(new Mark(d.getX() * facing.getStepX() + d.getZ() * facing.getStepZ(), d.getY(), MarkKind.VAULT));
        });
        return cells(level, origin, facing, tier, chassis, marked, reach.findPerk(), marks);
    }

    private static ScanSlice cells(
            BlockGetter level,
            BlockPos origin,
            Direction facing,
            int tier,
            Chassis chassis,
            Set<Long> marked,
            boolean findPerk,
            List<Mark> marks) {
        if (facing.getAxis().isVertical()) {
            throw new IllegalArgumentException("a slice runs along a horizontal facing, not " + facing);
        }
        ScanArea area = TUNING.area(tier);
        boolean showsLava = TUNING.showsLava(tier);
        boolean showsGas = TUNING.showsGas(tier);
        boolean glints = TUNING.glintsAtFinds(tier) || findPerk;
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
                    cells[index] =
                            glints ? (inRock ? Cell.FIND_GLINT : Cell.CAVE_GLINT) : inRock ? Cell.ROCK : Cell.AIR;
                    states[index] = inRock ? OreBlock.hostRock(state) : Blocks.AIR.defaultBlockState();
                    continue;
                }
                cells[index] = classify(level, pos, state, facing, showsLava, showsGas, lavaSpread);
                states[index] = state;
            }
        }
        return new ScanSlice(tier, area, origin.immutable(), facing, cells, states, marks);
    }

    /**
     * The finds within the perk's reach (#1878): {@code factor} times the area along the facing, above and below, and
     * within the bore's {@code spread} either side of the plane, each a mark, one to a cell of the plane, in draw
     * order. Over a level (the client's, under its Tally echoes) it reads only the chunk sections whose palette holds a
     * find, so a reach of hundreds of thousands of blocks of rock costs a few thousand palette checks; any other block
     * getter is read block by block.
     */
    private static void perkMarks(
            BlockGetter level,
            BlockPos origin,
            Direction facing,
            ScanArea area,
            int factor,
            int spread,
            List<Mark> marks) {
        Reach reach =
                new Reach(origin, facing, factor * area.halfWidth(), factor * area.up(), factor * area.down(), spread);
        Set<Mark> found =
                new TreeSet<>(Comparator.comparingInt((Mark mark) -> -mark.up()).thenComparingInt(Mark::ahead));
        BlockGetter inner = level instanceof EchoedBlocks echoed ? echoed.inner() : level;
        if (inner instanceof LevelReader reader) {
            reach.sections(reader, found);
        } else {
            reach.cells(level, found);
        }
        marks.addAll(found);
    }

    /** The perk's box round a slice, in the slice's own terms. */
    private record Reach(BlockPos origin, Direction facing, int ahead, int up, int down, int spread) {
        private Direction side() {
            return facing.getClockWise();
        }

        /** The mark of a find at {@code pos}, or nothing when it lies outside the box. */
        private Optional<Mark> markOf(BlockPos pos) {
            BlockPos d = pos.subtract(origin);
            int along = d.getX() * facing.getStepX() + d.getZ() * facing.getStepZ();
            int beside = d.getX() * side().getStepX() + d.getZ() * side().getStepZ();
            boolean inside =
                    Math.abs(along) <= ahead && Math.abs(beside) <= spread && d.getY() <= up && d.getY() >= -down;
            return inside ? Optional.of(new Mark(along, d.getY(), MarkKind.FIND)) : Optional.empty();
        }

        void cells(BlockGetter level, Set<Mark> found) {
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int dy = up; dy >= -down; dy--) {
                for (int along = -ahead; along <= ahead; along++) {
                    for (int beside = -spread; beside <= spread; beside++) {
                        pos.set(origin).move(facing, along).move(side(), beside).move(Direction.UP, dy);
                        if (level.getBlockState(pos).is(FindRegistry.FINDS)) {
                            markOf(pos).ifPresent(found::add);
                        }
                    }
                }
            }
        }

        void sections(LevelReader level, Set<Mark> found) {
            BlockPos a =
                    origin.relative(facing, -ahead).relative(side(), -spread).below(down);
            BlockPos b = origin.relative(facing, ahead).relative(side(), spread).above(up);
            int minX = Math.min(a.getX(), b.getX());
            int maxX = Math.max(a.getX(), b.getX());
            int minZ = Math.min(a.getZ(), b.getZ());
            int maxZ = Math.max(a.getZ(), b.getZ());
            int minY = Math.max(a.getY(), level.getMinY());
            int maxY = Math.min(b.getY(), level.getMaxY());
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
                for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                    ChunkAccess chunk = level.getChunk(cx, cz, ChunkStatus.FULL, false);
                    if (chunk == null) {
                        continue;
                    }
                    for (int sy = minY >> 4; sy <= maxY >> 4; sy++) {
                        LevelChunkSection section = chunk.getSection(chunk.getSectionIndexFromSectionY(sy));
                        if (section.hasOnlyAir() || !section.maybeHas(state -> state.is(FindRegistry.FINDS))) {
                            continue;
                        }
                        for (int y = Math.max(minY, sy << 4); y <= Math.min(maxY, (sy << 4) + 15); y++) {
                            for (int x = Math.max(minX, cx << 4); x <= Math.min(maxX, (cx << 4) + 15); x++) {
                                for (int z = Math.max(minZ, cz << 4); z <= Math.min(maxZ, (cz << 4) + 15); z++) {
                                    if (section.getBlockState(x & 15, y & 15, z & 15)
                                            .is(FindRegistry.FINDS)) {
                                        markOf(pos.set(x, y, z)).ifPresent(found::add);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /** What the scanner points at beyond, or within, its cells (#1878): the perk's finds and the vault. */
    public List<Mark> marks() {
        return marks;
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
                        && Arrays.equals(states, other.states)
                        && marks.equals(other.marks));
    }

    public ScanArea area() {
        return area;
    }

    /** The way the slice runs: the pod's facing when it was read. */
    public Direction facing() {
        return facing;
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
        Cell FIND_GLINT = new FindGlint(false);
        Cell CAVE_GLINT = new FindGlint(true);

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
         * A find (#1659), or a crate cave's deep crate when {@code cave} (#1653), on a scanner of
         * {@link ScannerTuning#findGlintTier()} that does not name it: "something's here", or "a hollow in the rock".
         */
        record FindGlint(boolean cave) implements Cell {}

        /**
         * A find, its kind named, on a scanner of {@link ScannerTuning#findKindTier()} or better: drawn as an ore is.
         */
        record Find(Block block) implements Cell {}
    }
}
