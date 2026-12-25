package io.github.pkeppeler.deepcharter.client.scanner.xray;

import java.util.function.LongUnaryOperator;
import net.minecraft.core.SectionPos;

/**
 * Which ore lies near open space (#2292), told by cells of {@value XrayMesher#COARSEST} blocks: a cube has a bit for
 * each of its cells, set where there is open space in it. Any thread.
 */
final class XraySpace {
    private static final int CELLS = XrayMesher.SIDE / XrayMesher.COARSEST;

    /** How many cells off counts as near: 8 blocks. */
    private static final int NEAR = 2;

    /** The bits of the cube and of those round it, by the way there. */
    private final long[] round = new long[27];

    /** Of the cube {@code section}; {@code spaceOf} gives the bits of a cube, 0 for one not known. */
    XraySpace(long section, LongUnaryOperator spaceOf) {
        for (int i = 0; i < round.length; i++) {
            round[i] = spaceOf.applyAsLong(neighbour(section, i));
        }
    }

    /** The {@code i}th of the 27 cubes at and round {@code section}; 13 is the cube itself. */
    static long neighbour(long section, int i) {
        return SectionPos.offset(section, i % 3 - 1, i / 9 - 1, i / 3 % 3 - 1);
    }

    static int bit(int x, int y, int z) {
        return (y * CELLS + z) * CELLS + x;
    }

    /** Whether open space lies within {@link #NEAR} cells of a block, by its place in the cube. */
    boolean isNear(int x, int y, int z) {
        int cx = x / XrayMesher.COARSEST;
        int cy = y / XrayMesher.COARSEST;
        int cz = z / XrayMesher.COARSEST;
        for (int ny = cy - NEAR; ny <= cy + NEAR; ny++) {
            for (int nz = cz - NEAR; nz <= cz + NEAR; nz++) {
                for (int nx = cx - NEAR; nx <= cx + NEAR; nx++) {
                    int cube = (cube(ny) * 3 + cube(nz)) * 3 + cube(nx);
                    int at = bit(Math.floorMod(nx, CELLS), Math.floorMod(ny, CELLS), Math.floorMod(nz, CELLS));
                    if ((round[cube] >> at & 1) != 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Which of three cubes in a row the cell {@code cell} lies in, 1 for the middle one. */
    private static int cube(int cell) {
        return Math.floorDiv(cell, CELLS) + 1;
    }
}
