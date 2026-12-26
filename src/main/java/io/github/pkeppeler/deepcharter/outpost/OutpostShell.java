package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.outpost.OutpostData.Outpost;
import io.github.pkeppeler.deepcharter.scanner.LoadedBlocks;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * The shell's exposure rule (ADR 0135, which fills ADR 0072's "open space reachable from outside"): which blocks of an
 * outpost a creature can reach.
 *
 * <ul>
 *   <li>A cell is <em>open</em> when a creature can stand in it: air, a fluid, anything with no collision, or a door,
 *       trapdoor or gate whose {@code open} property is set.
 *   <li>A face-connected pocket of open cells is <em>outside</em> when it spans more than {@link ShellTuning#openSpan}
 *       blocks on any axis, holds more than {@link ShellTuning#pocketCap} cells, or reaches a chunk that is not loaded
 *       (nothing is known of it). Any other pocket is a room.
 *   <li>A block is <em>reached</em> when it is outside itself or has a face on an outside cell. A visit breaks only
 *       reached blocks, and the Retained take only from reached storage.
 * </ul>
 *
 * A closed door is a block like any other: rated, it is shell; unrated, it stops reach but is itself a candidate. The
 * rule reads blocks only ({@link Terrain}), never loads a chunk, and floods a pocket at most once per survey: a flood
 * stops as soon as its pocket is known to be outside, so a cave next to the zone costs one capped flood, not the cave.
 */
public final class OutpostShell {
    private static final Direction[] FACES = Direction.values();

    private OutpostShell() {}

    /**
     * What the rule reads: the blocks, and which chunks are loaded (by {@link ChunkPos#pack}; an unloaded chunk is
     * outside).
     */
    public record Terrain(BlockGetter blocks, LongPredicate chunkLoaded) {
        /** The blocks of {@code level}, with its loaded chunks. Never loads one. */
        public static Terrain of(Level level) {
            return new Terrain(
                    level, chunk -> LoadedBlocks.isLoaded(level, ChunkPos.getX(chunk), ChunkPos.getZ(chunk)));
        }

        boolean loaded(long pos) {
            return chunkLoaded.test(ChunkPos.pack(
                    SectionPos.blockToSectionCoord(BlockPos.getX(pos)),
                    SectionPos.blockToSectionCoord(BlockPos.getZ(pos))));
        }
    }

    /**
     * A survey of a zone: what is outside, and which of the zone's blocks a visit may break. Learns of a block a visit
     * broke through {@link #opened}, so a visit that breaks several blocks reflows only what each break changed.
     */
    public static final class Shell {
        private final Terrain terrain;
        private final BoundingBox zone;
        private final ShellTuning tuning;
        private final Predicate<BlockState> breakable;
        private final Long2ObjectOpenHashMap<BlockState> states = new Long2ObjectOpenHashMap<>();
        private final LongSet outside = new LongOpenHashSet();
        /** The room each open cell known to be in a room is in, as an index into {@link #rooms}. */
        private final Long2IntOpenHashMap roomOf = new Long2IntOpenHashMap();

        private final List<LongList> rooms = new ArrayList<>();
        /** The zone's candidates, in the order the zone was scanned, then the order breaks laid them bare. */
        private final LongLinkedOpenHashSet candidates = new LongLinkedOpenHashSet();

        private int reads;

        private Shell(Terrain terrain, BoundingBox zone, ShellTuning tuning, Predicate<BlockState> breakable) {
            this.terrain = terrain;
            this.zone = zone;
            this.tuning = tuning;
            this.breakable = breakable;
            roomOf.defaultReturnValue(-1);
            for (int x = zone.minX(); x <= zone.maxX(); x++) {
                for (int y = zone.minY(); y <= zone.maxY(); y++) {
                    for (int z = zone.minZ(); z <= zone.maxZ(); z++) {
                        long pos = BlockPos.asLong(x, y, z);
                        if (isCandidate(pos)) {
                            candidates.add(pos);
                        }
                    }
                }
            }
        }

        /** True when {@code pos} is an open cell of an outside pocket, or stands in a chunk that is not loaded. */
        public boolean isOutside(BlockPos pos) {
            return outside(pos.asLong());
        }

        /** True when a creature reaches the block at {@code pos}: it is outside, or has a face on an outside cell. */
        public boolean reaches(BlockPos pos) {
            return reaches(pos.asLong());
        }

        /** The blocks of the zone a visit may break: breakable by the survey's rule, and reached. */
        public List<BlockPos> candidates() {
            List<BlockPos> list = new ArrayList<>(candidates.size());
            candidates.forEach(pos -> list.add(BlockPos.of(pos)));
            return list;
        }

        /**
         * How many cells of {@code outpost}'s hall shell (walls, floor and ceiling, the kit's hatch included) are open
         * onto the outside.
         */
        public int gaps(Outpost outpost) {
            BlockPos centre = outpost.centre();
            int edge = OutpostBuilder.EDGE;
            int top = OutpostBuilder.HEIGHT + 1;
            int gaps = 0;
            for (BlockPos pos :
                    BlockPos.betweenClosed(centre.offset(-edge, 0, -edge), centre.offset(edge, top, edge))) {
                int dx = pos.getX() - centre.getX();
                int dy = pos.getY() - centre.getY();
                int dz = pos.getZ() - centre.getZ();
                boolean shell = Math.abs(dx) == edge || Math.abs(dz) == edge || dy == 0 || dy == top;
                if (shell && terrain.loaded(pos.asLong()) && isOutside(pos)) {
                    gaps++;
                }
            }
            return gaps;
        }

        /**
         * Learns that the block at {@code pos} changed (a visit broke it, or spilled it into a heap): reads it again
         * and, if it is open now, joins it to its neighbours' pockets. The rooms it touched are flooded again; what is
         * outside stays outside, since opening a cell only ever grows a pocket. Afterwards the shell answers as a fresh
         * survey of the world would.
         */
        public void opened(BlockPos at) {
            long pos = at.asLong();
            states.remove(pos);
            candidates.remove(pos);
            LongSet changed = new LongOpenHashSet();
            changed.add(pos);
            if (isOpen(pos)) {
                LongList joined = new LongArrayList();
                joined.add(pos);
                for (Direction face : FACES) {
                    forgetRoom(BlockPos.offset(pos, face), joined);
                }
                if (outside(pos)) {
                    // A flood stops at the first outside cell it meets, so the rooms the break joined are marked
                    // here: every cell of them is open and touches the break.
                    joined.forEach(cell -> {
                        outside.add(cell);
                        changed.add(cell);
                        for (Direction face : FACES) {
                            changed.add(BlockPos.offset(cell, face));
                        }
                    });
                }
            }
            changed.forEach(cell -> {
                if (zone.isInside(BlockPos.getX(cell), BlockPos.getY(cell), BlockPos.getZ(cell)) && isCandidate(cell)) {
                    candidates.add(cell);
                }
            });
        }

        /** The blocks of the zone whose state {@code test} accepts, in the order the zone is scanned. */
        public List<BlockPos> matching(Predicate<BlockState> test) {
            List<BlockPos> found = new ArrayList<>();
            for (int x = zone.minX(); x <= zone.maxX(); x++) {
                for (int y = zone.minY(); y <= zone.maxY(); y++) {
                    for (int z = zone.minZ(); z <= zone.maxZ(); z++) {
                        long pos = BlockPos.asLong(x, y, z);
                        if (terrain.loaded(pos) && test.test(state(pos))) {
                            found.add(BlockPos.of(pos));
                        }
                    }
                }
            }
            return found;
        }

        /** How many blocks the survey has read from the terrain: its cost. */
        public int reads() { // test-seam: the rule's cost budget (ADR 0135), held by OutpostShellTest beside a cave
            return reads;
        }

        private boolean isCandidate(long pos) {
            return terrain.loaded(pos) && breakable.test(state(pos)) && reaches(pos);
        }

        private boolean reaches(long pos) {
            if (outside(pos)) {
                return true;
            }
            for (Direction face : FACES) {
                if (outside(BlockPos.offset(pos, face))) {
                    return true;
                }
            }
            return false;
        }

        /** Drops the room {@code pos} is in, if any, adding its cells to {@code into}. */
        private void forgetRoom(long pos, LongList into) {
            int room = roomOf.get(pos);
            if (room >= 0) {
                LongList cells = rooms.get(room);
                cells.forEach(roomOf::remove);
                into.addAll(cells);
                cells.clear();
            }
        }

        private BlockState state(long pos) {
            BlockState state = states.get(pos);
            if (state == null) {
                state = terrain.blocks().getBlockState(BlockPos.of(pos));
                states.put(pos, state);
                reads++;
            }
            return state;
        }

        private boolean isOpen(long pos) {
            return OutpostShell.isOpen(terrain.blocks(), BlockPos.of(pos), state(pos));
        }

        /** Whether {@code pos} is outside, flooding its pocket the first time an open cell of it is asked about. */
        private boolean outside(long pos) {
            if (outside.contains(pos)) {
                return true;
            }
            if (!terrain.loaded(pos)) {
                return true;
            }
            if (roomOf.get(pos) >= 0 || !isOpen(pos)) {
                return false;
            }
            Flood flood = flood(pos);
            if (flood.outside) {
                outside.addAll(flood.cells);
            } else {
                int room = rooms.size();
                rooms.add(flood.cells);
                flood.cells.forEach(cell -> roomOf.put(cell, room));
            }
            return flood.outside;
        }

        /** The pocket of open cells round {@code start}, until it is known to be outside. */
        private Flood flood(long start) {
            LongList cells = new LongArrayList();
            LongSet seen = new LongOpenHashSet();
            LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
            Span span = new Span(start);
            seen.add(start);
            cells.add(start);
            queue.enqueue(start);
            while (!queue.isEmpty()) {
                long cell = queue.dequeueLong();
                for (Direction face : FACES) {
                    long next = BlockPos.offset(cell, face);
                    if (seen.contains(next)) {
                        continue;
                    }
                    if (!terrain.loaded(next) || outside.contains(next)) {
                        return new Flood(cells, true);
                    }
                    if (!isOpen(next)) {
                        continue;
                    }
                    seen.add(next);
                    cells.add(next);
                    span.include(next);
                    if (span.longest() > tuning.openSpan() || cells.size() > tuning.pocketCap()) {
                        return new Flood(cells, true);
                    }
                    queue.enqueue(next);
                }
            }
            return new Flood(cells, false);
        }
    }

    private record Flood(LongList cells, boolean outside) {}

    /** The box a flood has covered so far. */
    private static final class Span {
        private int minX;
        private int minY;
        private int minZ;
        private int maxX;
        private int maxY;
        private int maxZ;

        Span(long start) {
            minX = maxX = BlockPos.getX(start);
            minY = maxY = BlockPos.getY(start);
            minZ = maxZ = BlockPos.getZ(start);
        }

        void include(long pos) {
            int x = BlockPos.getX(pos);
            int y = BlockPos.getY(pos);
            int z = BlockPos.getZ(pos);
            minX = Math.min(minX, x);
            minY = Math.min(minY, y);
            minZ = Math.min(minZ, z);
            maxX = Math.max(maxX, x);
            maxY = Math.max(maxY, y);
            maxZ = Math.max(maxZ, z);
        }

        int longest() {
            return Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ)) + 1;
        }
    }

    /**
     * Surveys {@code zone}: which of its blocks {@code breakable} lets a visit break and a creature reaches. Floods
     * only the pockets next to a breakable block (and those {@link Shell#isOutside} is later asked about).
     */
    public static Shell survey(Terrain terrain, BoundingBox zone, ShellTuning tuning, Predicate<BlockState> breakable) {
        return new Shell(terrain, zone, tuning, breakable);
    }

    /**
     * True when a block placed at {@code at} would be out of every creature's reach for good: the cells round it that a
     * creature could stand in or break through ({@code breakable}) make a closed pocket, walled by blocks that hold (or
     * the world's own rock). This is SHELTERED in the placement readout. A spot whose pocket reaches a chunk that is
     * not loaded is not promised.
     */
    public static boolean sheltered(Terrain terrain, BlockPos at, Predicate<BlockState> breakable, ShellTuning tuning) {
        long start = at.asLong();
        if (!terrain.loaded(start)) {
            return false;
        }
        LongSet seen = new LongOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        Span span = new Span(start);
        seen.add(start);
        queue.enqueue(start);
        while (!queue.isEmpty()) {
            long cell = queue.dequeueLong();
            for (Direction face : FACES) {
                long next = BlockPos.offset(cell, face);
                if (seen.contains(next)) {
                    continue;
                }
                if (!terrain.loaded(next)) {
                    return false;
                }
                BlockPos nextPos = BlockPos.of(next);
                BlockState state = terrain.blocks().getBlockState(nextPos);
                if (!isOpen(terrain.blocks(), nextPos, state) && !breakable.test(state)) {
                    continue;
                }
                seen.add(next);
                span.include(next);
                if (span.longest() > tuning.openSpan() || seen.size() > tuning.pocketCap()) {
                    return false;
                }
                queue.enqueue(next);
            }
        }
        return true;
    }

    /**
     * The blocks a burst at {@code centre} reaches (ADR 0179): those with a face on an open cell that the gas spreads
     * to from the burst, through open cells only, without leaving the ball of {@code radius} blocks round it. A block
     * counts when its own middle is in the ball too. Nearest first. Cells in a chunk that is not loaded are skipped.
     */
    public static List<BlockPos> reachFrom(Terrain terrain, Vec3 centre, double radius) {
        BlockPos startPos = BlockPos.containing(centre);
        long start = startPos.asLong();
        if (!terrain.loaded(start)
                || !isOpen(terrain.blocks(), startPos, terrain.blocks().getBlockState(startPos))) {
            return List.of();
        }
        double most = radius * radius;
        LongSet seen = new LongOpenHashSet();
        LongSet reached = new LongLinkedOpenHashSet();
        LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
        seen.add(start);
        queue.enqueue(start);
        while (!queue.isEmpty()) {
            long cell = queue.dequeueLong();
            for (Direction face : FACES) {
                long next = BlockPos.offset(cell, face);
                if (!seen.add(next)) {
                    continue;
                }
                BlockPos nextPos = BlockPos.of(next);
                if (!terrain.loaded(next) || Vec3.atCenterOf(nextPos).distanceToSqr(centre) > most) {
                    continue;
                }
                if (isOpen(terrain.blocks(), nextPos, terrain.blocks().getBlockState(nextPos))) {
                    queue.enqueue(next);
                } else {
                    reached.add(next);
                }
            }
        }
        List<BlockPos> blocks = new ArrayList<>(reached.size());
        reached.forEach(pos -> blocks.add(BlockPos.of(pos)));
        blocks.sort(Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(centre)));
        return blocks;
    }

    /**
     * True for a door, trapdoor or fence gate, whose {@code open} property says whether a creature can pass. A barrel
     * has the property too, while a player looks into it, and stays a block.
     */
    private static boolean isPassage(BlockState state) {
        return state.hasProperty(BlockStateProperties.OPEN)
                && (state.is(BlockTags.DOORS) || state.is(BlockTags.TRAPDOORS) || state.is(BlockTags.FENCE_GATES));
    }

    /**
     * True when a creature can stand in {@code state} at {@code pos}: air, a fluid, no collision, or a door, trapdoor
     * or gate left open.
     */
    static boolean isOpen(BlockGetter blocks, BlockPos pos, BlockState state) {
        if (isPassage(state)) {
            return state.getValue(BlockStateProperties.OPEN);
        }
        return state.isAir()
                || !state.getFluidState().isEmpty()
                || state.getCollisionShape(blocks, pos).isEmpty();
    }
}
