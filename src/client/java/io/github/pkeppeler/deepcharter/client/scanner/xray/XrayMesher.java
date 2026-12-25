package io.github.pkeppeler.deepcharter.client.scanner.xray;

import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import it.unimi.dsi.fastutil.bytes.ByteList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import it.unimi.dsi.fastutil.ints.IntLists;
import java.util.Arrays;
import java.util.function.IntBinaryOperator;
import java.util.function.IntUnaryOperator;
import net.minecraft.core.Direction;
import org.jspecify.annotations.Nullable;

/**
 * Works out the shape of one cube of explored ground (#2292). It reads only what it is given, so it runs on any thread.
 *
 * <p>A face and a point are each one number, with places inside the cube: 71,000 cubes of them must fit in memory.
 */
public final class XrayMesher {
    static final int SIDE = 16;

    /** The side of the cells that the edge of the known ground is drawn in: block by block it is ragged. */
    static final int COARSEST = 4;

    /** The cube with as many blocks of its neighbours round it as the coarsest cell is wide. */
    private static final int PADDED = SIDE + 2 * COARSEST;

    private final byte[] blocks = new byte[PADDED * PADDED * PADDED];
    private final byte[] cells = new byte[(SIDE + 2) * (SIDE + 2) * (SIDE + 2)];
    private final byte[] mask = new byte[SIDE * SIDE];
    private final IntArrayList found = new IntArrayList();

    /** How many of a cell's blocks have each code. */
    private final int[] counts = new int[XrayPalette.LAVA + 1];

    /**
     * The shape of a cube.
     *
     * @param near the surfaces of tunnels, caves and lava ({@link Face})
     * @param far as {@code near}, two blocks to a cell: a fraction of the faces, for a view that shows a block about a
     *     pixel wide
     * @param shell the edge of the known ground
     * @param ore one {@link Point} for the ore of a colour in each cell of {@link #COARSEST} blocks
     * @param gas as {@code ore}, gas
     * @param finds as {@code ore}, finds
     * @param trail what was dug, one {@link Point} for each such cell with its code as the colour: a tunnel seen from
     *     so far that its walls are thinner than a pixel
     * @param space which of the cells hold open space, a bit each ({@link XraySpace})
     */
    public record Mesh(
            IntList near,
            IntList far,
            IntList shell,
            IntList ore,
            IntList gas,
            IntList finds,
            IntList trail,
            long space) {}

    /** A face: its direction, the lowest block of it, its size along the two other axes, and what it is the edge of. */
    static final class Face {
        private Face() {}

        static int of(int direction, int x, int y, int z, int wide, int high, int code) {
            return direction | x << 3 | y << 7 | z << 11 | (wide - 1) << 15 | (high - 1) << 19 | code << 23;
        }

        static int direction(int face) {
            return face & 7;
        }

        static int x(int face) {
            return face >> 3 & 15;
        }

        static int y(int face) {
            return face >> 7 & 15;
        }

        static int z(int face) {
            return face >> 11 & 15;
        }

        static int wide(int face) {
            return (face >> 15 & 15) + 1;
        }

        static int high(int face) {
            return (face >> 19 & 15) + 1;
        }

        static int code(int face) {
            return face >> 23 & 15;
        }
    }

    /** A point: the block in its middle, how many blocks it stands for, and its colour. */
    static final class Point {
        private static final int MOST = 255;

        private Point() {}

        /** The side of a cube of as many blocks as {@code point} stands for, in half blocks. */
        static int halves(int point) {
            return (int) Math.round(2 * Math.cbrt(count(point)));
        }

        static int of(int x, int y, int z, int count, int colour) {
            return x | y << 4 | z << 8 | count << 12 | colour << 20;
        }

        static int x(int point) {
            return point & 15;
        }

        static int y(int point) {
            return point >> 4 & 15;
        }

        static int z(int point) {
            return point >> 8 & 15;
        }

        static int count(int point) {
            return point >> 12 & 255;
        }

        static int colour(int point) {
            return point >> 20 & 255;
        }
    }

    /**
     * The shape of {@code cells}.
     *
     * @param cells a reading's number for each block, by {@link ExploredSection#index}
     * @param beside the six cubes round it, by {@link Direction#get3DDataValue}; null where nothing is known
     */
    public Mesh mesh(short[] cells, short[] @Nullable [] beside, XrayPalette palette) {
        read(cells, beside, palette.codes());
        IntList near = surfaces(1);
        IntList far = surfaces(2);
        IntList shell = shell();
        IntArrayList ore = new IntArrayList();
        IntArrayList gas = new IntArrayList();
        IntArrayList finds = new IntArrayList();
        IntArrayList dug = new IntArrayList();
        long space = 0;
        for (int i = 0; i < cells.length; i++) {
            int x = i & 15;
            int y = i >> 8;
            int z = i >> 4 & 15;
            int code = blocks[block(x, y, z)];
            if (XrayPalette.isPoint(code)) {
                (code == XrayPalette.ORE ? ore : code == XrayPalette.GAS ? gas : finds)
                        .add(Point.of(x, y, z, 1, palette.marks().getByte(cells[i]) & 255));
            } else if (XrayPalette.isDug(code)) {
                dug.add(Point.of(x, y, z, 1, code));
            }
            if (XrayPalette.isShape(code)) {
                space |= 1L << XraySpace.bit(x / COARSEST, y / COARSEST, z / COARSEST);
            }
        }
        return new Mesh(
                near,
                far,
                shell,
                gathered(ore, COARSEST),
                gathered(gas, COARSEST),
                gathered(finds, COARSEST),
                gathered(dug, COARSEST),
                space);
    }

    /** A copy that nothing changes, of no more memory than it needs. */
    private static IntList fixed(IntArrayList list) {
        return IntLists.unmodifiable(IntArrayList.wrap(list.toIntArray()));
    }

    private static int block(int x, int y, int z) {
        return ((y + COARSEST) * PADDED + z + COARSEST) * PADDED + x + COARSEST;
    }

    private void read(short[] cube, short[] @Nullable [] beside, ByteList codeOf) {
        Arrays.fill(blocks, XrayPalette.UNKNOWN);
        for (int i = 0; i < cube.length; i++) {
            blocks[block(i & 15, i >> 8, i >> 4 & 15)] = codeOf.getByte(cube[i]);
        }
        for (Direction direction : Direction.values()) {
            short[] next = beside[direction.get3DDataValue()];
            if (next == null) {
                continue;
            }
            for (int deep = 0; deep < COARSEST; deep++) {
                int at = isPositive(direction) ? SIDE + deep : -1 - deep;
                for (int v = 0; v < SIDE; v++) {
                    for (int u = 0; u < SIDE; u++) {
                        int x = x(direction, at, u, v);
                        int y = y(direction, at, u, v);
                        int z = z(direction, at, u, v);
                        blocks[block(x, y, z)] = codeOf.getByte(next[ExploredSection.index(x, y, z)]);
                    }
                }
            }
        }
    }

    private static boolean isPositive(Direction direction) {
        return direction.getAxisDirection() == Direction.AxisDirection.POSITIVE;
    }

    // A layer across a direction has its own two axes, u and v: z and y on x, x and z on y, x and y on z.

    static int x(Direction direction, int along, int u, int v) {
        return direction.getAxis() == Direction.Axis.X ? along : u;
    }

    static int y(Direction direction, int along, int u, int v) {
        return direction.getAxis() == Direction.Axis.Y ? along : v;
    }

    static int z(Direction direction, int along, int u, int v) {
        return switch (direction.getAxis()) {
            case X -> u;
            case Y -> v;
            case Z -> along;
        };
    }

    private int cell(int side, int x, int y, int z) {
        return cells[((y + 1) * (side + 2) + z + 1) * (side + 2) + x + 1];
    }

    /** Fills {@link #cells} with what each cell of {@code size} blocks a side is, those round the cube too. */
    private void gather(int size, IntUnaryOperator whole) {
        int side = SIDE / size;
        int i = 0;
        for (int y = -size; y < SIDE + size; y += size) {
            for (int z = -size; z < SIDE + size; z += size) {
                for (int x = -size; x < SIDE + size; x += size) {
                    int first = block(x, y, z);
                    if (size == 1) {
                        cells[i++] = blocks[first];
                        continue;
                    }
                    Arrays.fill(counts, 0);
                    for (int dy = 0; dy < size; dy++) {
                        for (int dz = 0; dz < size; dz++) {
                            for (int dx = 0; dx < size; dx++) {
                                counts[blocks[first + (dy * PADDED + dz) * PADDED + dx]]++;
                            }
                        }
                    }
                    cells[i++] = (byte) whole.applyAsInt(size * size * size);
                }
            }
        }
        if (i != (side + 2) * (side + 2) * (side + 2)) {
            throw new IllegalStateException(size + " blocks a cell do not fill a cube");
        }
    }

    /** What a cell is that {@link #counts} was filled for: a tunnel wherever one runs, else what most of it is. */
    private int most(int size) {
        if (counts[XrayPalette.TUNNEL] > 0) {
            return XrayPalette.TUNNEL;
        }
        if (counts[XrayPalette.CREW] > 0) {
            return XrayPalette.CREW;
        }
        int known = size - counts[XrayPalette.UNKNOWN];
        if (known == 0) {
            return XrayPalette.UNKNOWN;
        }
        int space = counts[XrayPalette.CAVE] + counts[XrayPalette.LAVA];
        if (2 * space < known) {
            return XrayPalette.ROCK;
        }
        return counts[XrayPalette.LAVA] > counts[XrayPalette.CAVE] ? XrayPalette.LAVA : XrayPalette.CAVE;
    }

    private IntList surfaces(int size) {
        gather(size, this::most);
        return edges(size, XrayMesher::surface);
    }

    /** The code of the face between a cell of {@code code} and the {@code next} one, or 0 for none. */
    private static int surface(int code, int next) {
        if (!XrayPalette.isShape(code)) {
            return 0;
        }
        if (XrayPalette.isDug(code)) {
            return XrayPalette.isDug(next) ? 0 : code;
        }
        if (code == XrayPalette.LAVA) {
            return next == code || next == XrayPalette.UNKNOWN ? 0 : code;
        }
        // Where a cave was only seen in part no wall is drawn, as there is none: the edge of the known ground is there.
        return next == XrayPalette.ROCK || XrayPalette.isPoint(next) ? code : 0;
    }

    private IntList shell() {
        gather(COARSEST, size -> {
            int known = size - counts[XrayPalette.UNKNOWN];
            int space = counts[XrayPalette.CAVE] + counts[XrayPalette.LAVA];
            return known == 0 ? XrayPalette.UNKNOWN : 2 * space < known ? XrayPalette.ROCK : XrayPalette.OPEN_END;
        });
        return edges(COARSEST, (code, next) -> next == XrayPalette.UNKNOWN ? code : 0);
    }

    /** The faces between the cells of {@code size} blocks, each of the code {@code between} says, 0 for none. */
    private IntList edges(int size, IntBinaryOperator between) {
        int side = SIDE / size;
        found.clear();
        for (Direction direction : Direction.values()) {
            int step = direction.getAxisDirection().getStep();
            for (int along = 0; along < side; along++) {
                int next = along + step;
                boolean any = false;
                for (int v = 0; v < side; v++) {
                    for (int u = 0; u < side; u++) {
                        int code = cell(
                                side, x(direction, along, u, v), y(direction, along, u, v), z(direction, along, u, v));
                        int face = code == XrayPalette.UNKNOWN
                                ? 0
                                : between.applyAsInt(
                                        code,
                                        cell(
                                                side,
                                                x(direction, next, u, v),
                                                y(direction, next, u, v),
                                                z(direction, next, u, v)));
                        mask[v * side + u] = (byte) face;
                        any |= face != 0;
                    }
                }
                if (any) {
                    merge(direction, along, side, size);
                }
            }
        }
        return fixed(found);
    }

    /** Covers the marked cells of one layer with as few rectangles as going row by row finds, and clears them. */
    private void merge(Direction direction, int along, int side, int size) {
        for (int v = 0; v < side; v++) {
            for (int u = 0; u < side; ) {
                byte code = mask[v * side + u];
                if (code == 0) {
                    u++;
                    continue;
                }
                int wide = 1;
                while (u + wide < side && mask[v * side + u + wide] == code) {
                    wide++;
                }
                int high = 1;
                while (v + high < side && isRow(v + high, u, wide, side, code)) {
                    high++;
                }
                for (int row = v; row < v + high; row++) {
                    Arrays.fill(mask, row * side + u, row * side + u + wide, (byte) 0);
                }
                // A coarse layer's outer side is the side of its last block.
                int at = isPositive(direction) ? along * size + size - 1 : along * size;
                found.add(Face.of(
                        direction.get3DDataValue(),
                        x(direction, at, u * size, v * size),
                        y(direction, at, u * size, v * size),
                        z(direction, at, u * size, v * size),
                        wide * size,
                        high * size,
                        code));
                u += wide;
            }
        }
    }

    private boolean isRow(int v, int u, int wide, int side, byte code) {
        for (int i = 0; i < wide; i++) {
            if (mask[v * side + u + i] != code) {
                return false;
            }
        }
        return true;
    }

    /** One point for the {@code points} of each colour in each cell of {@code cell} blocks, in the middle of them. */
    static IntList gathered(IntList points, int cell) {
        long[] keyed = new long[points.size()];
        for (int i = 0; i < keyed.length; i++) {
            int point = points.getInt(i);
            long key = Point.colour(point);
            key = key << 4 | Point.x(point) / cell;
            key = key << 4 | Point.y(point) / cell;
            key = key << 4 | Point.z(point) / cell;
            keyed[i] = key << 32 | point;
        }
        Arrays.sort(keyed);
        IntArrayList gathered = new IntArrayList();
        for (int from = 0; from < keyed.length; ) {
            int x = 0;
            int y = 0;
            int z = 0;
            int count = 0;
            int to = from;
            while (to < keyed.length && keyed[to] >> 32 == keyed[from] >> 32) {
                int point = (int) keyed[to++];
                int many = Point.count(point);
                x += many * Point.x(point);
                y += many * Point.y(point);
                z += many * Point.z(point);
                count += many;
            }
            gathered.add(Point.of(
                    Math.round((float) x / count),
                    Math.round((float) y / count),
                    Math.round((float) z / count),
                    Math.min(count, Point.MOST),
                    Point.colour((int) keyed[from])));
            from = to;
        }
        return fixed(gathered);
    }
}
