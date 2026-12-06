package io.github.pkeppeler.deepcharter.colony;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.Direction;

/**
 * A road out of the colony (#1908, ADR 0146): it leaves the pad's edge {@code out}, as wide as the street it continues
 * (from {@code low} to {@code high}, the colony X or Z it spans, both inclusive), and {@link ColonyBuilder} lays it
 * past the edge on the graded ground. It is full paving for {@code full} blocks past the edge, then wears out: cracked
 * and missing plates (the packed regolith bed shows where a plate is gone, the edges go first) to {@code cracked},
 * scattered plates on bare ground to {@code scattered}, a stray plate now and then to {@code length}, and nothing past
 * it. Which column holds what is a pure function of the world seed and the column ({@link #kind}), so the same world
 * always builds the same road.
 */
public record ColonyRoad(Direction out, int low, int high, int full, int cracked, int scattered, int length) {
    public static final Codec<ColonyRoad> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                    Direction.CODEC.fieldOf("out").forGetter(ColonyRoad::out),
                    Codec.INT.fieldOf("low").forGetter(ColonyRoad::low),
                    Codec.INT.fieldOf("high").forGetter(ColonyRoad::high),
                    Codec.INT.fieldOf("full").forGetter(ColonyRoad::full),
                    Codec.INT.fieldOf("cracked").forGetter(ColonyRoad::cracked),
                    Codec.INT.fieldOf("scattered").forGetter(ColonyRoad::scattered),
                    Codec.INT.fieldOf("length").forGetter(ColonyRoad::length))
            .apply(instance, ColonyRoad::new));

    /** What a column of the road holds. */
    public enum Kind {
        /** A plate of footing concrete, the streets' block. */
        PLATE,
        /** The packed regolith bed a lost plate lay on. */
        BED,
        /** Nothing: the ground stays as it is. */
        NONE
    }

    /**
     * @throws IllegalArgumentException for a road that leaves up or down, spans no column, or
     *     whose bands do not run full, cracked, scattered, length outward
     */
    public ColonyRoad {
        if (!out.getAxis().isHorizontal()) {
            throw new IllegalArgumentException("a colony road leaves " + out + ", not to a side");
        }
        if (low > high) {
            throw new IllegalArgumentException(
                    "a colony road spans from its low edge to its high one, not " + low + " to " + high);
        }
        if (!(0 < full && full < cracked && cracked < scattered && scattered < length)) {
            throw new IllegalArgumentException("a colony road's bands run full < cracked < scattered < length, not "
                    + List.of(full, cracked, scattered, length));
        }
    }

    /** The colony X or Z of the pad's last column on the road's side, for a pad {@code padSize} blocks across. */
    public int edge(int padSize) {
        return out.getAxisDirection() == Direction.AxisDirection.NEGATIVE ? -padSize / 2 : padSize / 2 - 1;
    }

    /** The colony X of the column {@code beyond} blocks past the pad's edge, at {@code at} across the road. */
    public int x(int padSize, int beyond, int at) {
        return out.getStepX() == 0 ? at : edge(padSize) + out.getStepX() * beyond;
    }

    /** The colony Z of the column {@code beyond} blocks past the pad's edge, at {@code at} across the road. */
    public int z(int padSize, int beyond, int at) {
        return out.getStepZ() == 0 ? at : edge(padSize) + out.getStepZ() * beyond;
    }

    /**
     * What the road holds at the world column {@code worldX}, {@code worldZ}, which is {@code beyond} blocks past the
     * pad's edge (1 is the first column off the pad) and at {@code at} across the road. The road reaches one column
     * past each of its edges, where a plate strays now and then once the full paving ends.
     */
    public Kind kind(long seed, int worldX, int worldZ, int beyond, int at) {
        if (beyond < 1 || beyond > length || at < low() - 1 || at > high() + 1) {
            return Kind.NONE;
        }
        double half = (high() - low()) / 2.0;
        double edgeness = Math.abs(at - (low() + high()) / 2.0) / (half + 0.5);
        boolean fringe = at < low() || at > high();
        double white = white(seed, worldX, worldZ);
        if (beyond <= full) {
            return fringe ? Kind.NONE : Kind.PLATE;
        }
        if (beyond <= cracked) {
            double worn = (beyond - full) / (double) (cracked - full);
            if (fringe) {
                return white > FRINGE_PLATE ? Kind.PLATE : Kind.NONE;
            }
            // Clumped, so whole patches of plates go together, and the edges first.
            double keep = 0.6 * white + 0.4 * clumped(seed, worldX, worldZ);
            return keep > 0.2 + 0.5 * worn + 0.3 * edgeness * worn ? Kind.PLATE : Kind.BED;
        }
        if (beyond <= scattered) {
            double worn = (beyond - cracked) / (double) (scattered - cracked);
            if (white > 0.55 + 0.38 * worn + (fringe ? 0.2 : 0.15 * edgeness)) {
                return Kind.PLATE;
            }
            return !fringe && white(seed + 3, worldX, worldZ) > 0.55 + 0.4 * worn ? Kind.BED : Kind.NONE;
        }
        return !fringe && white > STRAY_PLATE ? Kind.PLATE : Kind.NONE;
    }

    /**
     * Whether a road column of a road cut past the road's length holds a stray plate on the cut's bed (#1915, ADR
     * 0153): as often as one does in the road's last band, the same for the same seed and column.
     */
    public static boolean strayPlate(long seed, int worldX, int worldZ) {
        return white(seed, worldX, worldZ) > STRAY_PLATE;
    }

    /** A fringe column past the full paving holds a plate above this share of its roll. */
    private static final double FRINGE_PLATE = 0.93;
    /** Past the scattered plates, a column holds a stray plate above this share of its roll. */
    private static final double STRAY_PLATE = 0.95;
    /** The blocks across one cell of the clumping noise. */
    private static final int CLUMP = 3;

    /** A roll from 0 to 1, the same for the same seed and column. */
    private static double white(long seed, int x, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        return (h >>> 11) / (double) (1L << 53);
    }

    /** Smooth noise from 0 to 1 over cells of {@link #CLUMP} blocks, so neighbouring columns roll alike. */
    private static double clumped(long seed, int x, int z) {
        int cellX = Math.floorDiv(x, CLUMP);
        int cellZ = Math.floorDiv(z, CLUMP);
        double fx = (x - cellX * CLUMP) / (double) CLUMP;
        double fz = (z - cellZ * CLUMP) / (double) CLUMP;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double north = lerp(white(seed + 1, cellX, cellZ), white(seed + 1, cellX + 1, cellZ), fx);
        double south = lerp(white(seed + 1, cellX, cellZ + 1), white(seed + 1, cellX + 1, cellZ + 1), fx);
        return lerp(north, south, fz);
    }

    private static double lerp(double from, double to, double by) {
        return from + (to - from) * by;
    }
}
