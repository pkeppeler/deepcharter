package io.github.pkeppeler.deepcharter.creature.hush;

import io.github.pkeppeler.deepcharter.layer.LayerChain.Band;
import io.github.pkeppeler.deepcharter.layer.Zones;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/**
 * Where the Hush's membrane hangs (#920): a height over every column of the Quiet, the same numbers on the server,
 * which decides what it touches, and on the client, which draws it. It has no blocks and no entity. At rest it hangs
 * from tendons on a jittered lattice and sags between them; where it lowers, one lobe is pulled down out of it.
 */
public final class HushShape {
    /** The layer and the zone it hangs in: the Quiet. */
    public static final int LAYER = 3;

    public static final int ZONE = 2;

    /** Blocks between two tendons, on each axis. */
    private static final double SPACING = 19;
    /** How far a tendon stands off its lattice point, as a share of the spacing. */
    private static final double JITTER = 0.32;
    /** Blocks a tendon draws the skin up over its sag, and how fast that falls off round it. */
    private static final double PINCH = 13;

    private static final double PINCH_WIDTH = 4.2;

    private HushShape() {}

    /**
     * The lobe drawn down out of the skin: its tip over ({@code x}, {@code z}), {@code depth} blocks under the resting
     * skin there. No lobe has depth 0.
     */
    public record Lobe(double x, double z, double depth) {
        public static final Lobe NONE = new Lobe(0, 0, 0);
    }

    /** The mean height of the resting skin in the layer 3 band {@code band}. */
    public static double restHeight(Band band) {
        return Zones.span(band, ZONE).low() + HushTuning.DEFAULT.restAboveFloor();
    }

    /** Whether {@code y} of {@code level} is in the Quiet. */
    public static boolean inQuiet(Level level, int y) {
        return Zones.of(level, y)
                .filter(zone -> zone.layer() == LAYER && zone.index() == ZONE)
                .isPresent();
    }

    /** Blocks the resting skin hangs over (or, negative, under) its mean height at ({@code x}, {@code z}). */
    public static double sag(double x, double z) {
        int cellX = Mth.floor(x / SPACING);
        int cellZ = Mth.floor(z / SPACING);
        double up = 0;
        for (int i = cellX - 1; i <= cellX + 1; i++) {
            for (int j = cellZ - 1; j <= cellZ + 1; j++) {
                double dx = x - tendonX(i, j);
                double dz = z - tendonZ(i, j);
                up += PINCH * Math.exp(-Math.sqrt(dx * dx + dz * dz + 0.6) / PINCH_WIDTH);
            }
        }
        double swell = 1.3 * Math.sin(x * 0.083 + 0.7) * Math.sin(z * 0.071 + 1.9);
        return up + swell - 1.5;
    }

    private static double tendonX(int i, int j) {
        return (i + 0.5 + JITTER * 2 * (hash(i, j, 1) - 0.5)) * SPACING;
    }

    private static double tendonZ(int i, int j) {
        return (j + 0.5 + JITTER * 2 * (hash(i, j, 2) - 0.5)) * SPACING;
    }

    /** Blocks {@code lobe} draws the skin down at ({@code x}, {@code z}): its whole depth at the tip, none far off. */
    public static double drawnDown(Lobe lobe, double x, double z) {
        if (lobe.depth() <= 0) {
            return 0;
        }
        double dx = x - lobe.x();
        double dz = z - lobe.z();
        double r = Math.sqrt(dx * dx + dz * dz);
        double tip = HushTuning.DEFAULT.tipRadius();
        // A blunt tip, then a throat that flares into the sheet, wider the deeper it is drawn.
        double flare = 3.0 + lobe.depth() * 0.16;
        return lobe.depth() * (r <= tip ? 1 - 0.04 * (r / tip) * (r / tip) : 0.96 * Math.exp(-(r - tip) / flare));
    }

    private static double hash(int i, int j, int salt) {
        long h = i * 0x9E3779B97F4A7C15L ^ j * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        return (h >>> 40) / (double) (1 << 24);
    }
}
