package io.github.pkeppeler.deepcharter.client.scanner.xray;

import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMesher.Face;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMesher.Mesh;
import io.github.pkeppeler.deepcharter.client.scanner.xray.XrayMesher.Point;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import it.unimi.dsi.fastutil.ints.IntList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import org.jspecify.annotations.Nullable;

/** One cube of made-up ground and its shape in the 3D view (#2292), for the tests in other packages. */
public final class XrayShape {
    /** The numbers of the made-up ground. */
    public static final short ROCK = XrayMine.ROCK;

    public static final short CAVE = XrayMine.OPEN_SPACE;
    public static final short TUNNEL = XrayMine.VISITED;
    public static final short LAVA = XrayMine.LAVA;
    public static final short ORE = XrayMine.FIRST_ORE;
    public static final short OTHER_ORE = XrayMine.FIRST_ORE + 1;

    private final short[] cells = new short[ExploredSection.BLOCKS];
    private final short[] @Nullable [] beside = new short[Direction.values().length][];

    public XrayShape fill(short number) {
        Arrays.fill(cells, number);
        return this;
    }

    public XrayShape set(int x0, int y0, int z0, int x1, int y1, int z1, short number) {
        for (BlockPos at : BlockPos.betweenClosed(x0, y0, z0, x1, y1, z1)) {
            cells[ExploredSection.index(at.getX(), at.getY(), at.getZ())] = number;
        }
        return this;
    }

    /** Puts the ground of {@code next} on the side {@code direction}. */
    public XrayShape beside(Direction direction, XrayShape next) {
        beside[direction.get3DDataValue()] = next.cells;
        return this;
    }

    private Mesh mesh() {
        return new XrayMesher().mesh(cells, beside, XrayMine.PALETTE);
    }

    /** The blocks of wall that the near shapes show towards {@code direction}. */
    public int wall(Direction direction) {
        return area(mesh().near(), direction);
    }

    /** As {@link #wall}, of the far shapes. */
    public int farWall(Direction direction) {
        return area(mesh().far(), direction);
    }

    /** As {@link #wall}, of the edge of the known ground. */
    public int edge(Direction direction) {
        return area(mesh().shell(), direction);
    }

    /** Whether a block at ({@code x}, {@code y}, {@code z}) of this cube is near the open space of it, or of {@code east}. */
    public boolean isNearSpace(int x, int y, int z, XrayShape east) {
        long here = SectionPos.asLong(0, 0, 0);
        long there = SectionPos.asLong(1, 0, 0);
        return new XraySpace(
                        here,
                        section -> section == here
                                ? mesh().space()
                                : section == there ? east.mesh().space() : 0)
                .isNear(x, y, z);
    }

    public int faces() {
        return mesh().near().size();
    }

    private static int area(IntList faces, Direction direction) {
        return faces.intStream()
                .filter(face -> Face.direction(face) == direction.get3DDataValue())
                .map(face -> Face.wide(face) * Face.high(face))
                .sum();
    }

    /** The places of the marks seen from near. */
    public List<BlockPos> marks() {
        return mesh().ore()
                .intStream()
                .mapToObj(point -> new BlockPos(Point.x(point), Point.y(point), Point.z(point)))
                .toList();
    }
}
