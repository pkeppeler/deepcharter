package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredCubesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;

/**
 * One view of a made-up explored map, with no screen round it, for the tests of what a drawing costs. Render thread.
 */
public final class ExploredPictureProbe {
    private static final int WIDTH = 1600;
    private static final int HEIGHT = 900;

    /** Cubes along X, up Y and along Z, a scanned plane in each: as many as a full campaign leaves (ADR 0219). */
    public static final int ALONG = 74;

    public static final int UP = 64;
    public static final int DEEP = 15;

    private static final int VARIANTS = 16;

    /** Where the gold and the near shaft lie, ahead of the scan's middle. */
    public static final int GOLD_AHEAD = 4;

    public static final int NEAR_OFF = 3;
    public static final int FAR_OFF = 5;

    private final ResourceKey<Level> level;
    private final ExploredPicture picture;
    private int firstNumber;

    public ExploredPictureProbe(ResourceKey<Level> level, int view) {
        this.level = level;
        this.picture = new ExploredPicture(MapPlane.values()[view - 1]);
    }

    /**
     * The cube at ({@code x}, {@code y}, {@code z}) of the made-up map: rock with some ore in one plane, and a tunnel.
     */
    private byte[] cube(int variant) {
        RandomSource random = RandomSource.create(variant);
        short[] cells = new short[4096];
        for (int i = 0; i < 256; i++) {
            int y = i >> 4;
            int x = i & 15;
            boolean tunnel = (x >= 6 && x <= 8) || y == variant;
            cells[y << 8 | 8 << 4 | x] = (short) (firstNumber + (tunnel ? 0 : random.nextInt(20) == 0 ? 2 : 1));
        }
        return ExploredProbe.packed(cells);
    }

    /** Takes in a campaign's map as the server sends it. */
    public void fill() {
        // The readings of the player's own map come first, and this map's after them.
        firstNumber = ClientExplored.readings();
        List<Reading> readings = List.of(
                Reading.VISITED,
                new Reading(Kind.ROCK, Blocks.STONE.defaultBlockState()),
                new Reading(Kind.ORE, Blocks.GOLD_ORE.defaultBlockState()));
        ClientExplored.receive(new ExploredCubesPayload(level, readings, List.of(), true));
        List<byte[]> variants = new ArrayList<>();
        for (int i = 0; i < VARIANTS; i++) {
            variants.add(cube(i));
        }
        List<ExploredCubesPayload.Cube> cubes = new ArrayList<>();
        for (int x = 0; x < ALONG; x++) {
            for (int y = 0; y < UP; y++) {
                for (int z = 0; z < DEEP; z++) {
                    cubes.add(new ExploredCubesPayload.Cube(
                            SectionPos.asLong(x, y - UP, z), variants.get((x + 3 * y + 5 * z) % VARIANTS)));
                }
            }
        }
        ClientExplored.receive(new ExploredCubesPayload(level, List.of(), cubes, false));
    }

    /** One changed cube arrives, {@code away} cubes behind the cut in the middle. */
    public void change(int away, int variant) {
        ClientExplored.receive(new ExploredCubesPayload(
                level,
                List.of(),
                List.of(new ExploredCubesPayload.Cube(
                        SectionPos.asLong(ALONG / 2, -UP / 2, DEEP / 2 + away), cube(variant))),
                false));
    }

    /** The slowest and the middle one of {@code times} runs of {@code drawing}, in milliseconds. */
    public static double[] warm(int times, IntFunction<double[]> drawing) {
        double[] millis = new double[times];
        for (int i = 0; i < times; i++) {
            millis[i] = drawing.apply(i)[0];
        }
        Arrays.sort(millis);
        return new double[] {millis[times / 2], millis[times - 1]};
    }

    /** A damaged cube arrives. */
    public void damaged() {
        ClientExplored.receive(new ExploredCubesPayload(
                level, List.of(), List.of(new ExploredCubesPayload.Cube(0, new byte[] {0, 1, 0, 1, 9})), false));
    }

    /**
     * Draws the view with its middle ({@code across}, {@code down}) blocks from the map's own, the cut {@code cut}
     * blocks from the middle plane, at the scale {@code step} of the ladder. Answers the milliseconds, drawings and
     * pieces.
     */
    public double[] draw(int across, int down, int cut, int step) {
        return show(false, true, DEEP / 2 * 16 + 8 + cut, ALONG * 8 + across, UP * 8 + down, step);
    }

    /** As {@link #draw}, the view from above at all depths. */
    public double[] drawAbove(int across, int step) {
        return show(true, false, -UP * 8, ALONG * 8 + across, DEEP * 8, step);
    }

    private double[] show(boolean allDepths, boolean outlines, int cut, int across, int down, int step) {
        int[] before = picture.work();
        picture.show(
                new ExploredPicture.Shot(
                        allDepths,
                        outlines,
                        cut,
                        across,
                        down,
                        ExploredPicture.Scale.LADDER.get(step),
                        WIDTH,
                        HEIGHT,
                        ScannerLook.current()),
                Optional.empty());
        return cost(before);
    }

    private double[] cost(int[] before) {
        int[] after = picture.work();
        return new double[] {
            after[0] == before[0] ? 0 : picture.lastMillis(), after[0] - before[0], after[1] - before[1]
        };
    }

    /** What a view with the scan's frame in it shows. */
    public record Framed(List<Integer> outlined, int orePixel, boolean scanUnchanged) {}

    /**
     * Draws a tier 1 scan, with gold at {@link #GOLD_AHEAD}, over the memory of its own shaft and, with {@code shafts},
     * of two more: one {@value #NEAR_OFF} blocks north of the scan's plane and over the gold, one {@value #FAR_OFF}.
     */
    public Framed framed(BlockGetter ground, BlockPos origin, boolean shafts, boolean outlines, int step) {
        int first = ClientExplored.readings();
        short[] cells = new short[4096];
        for (int y = 0; y < 16; y++) {
            for (int across = -1; across <= 1; across++) {
                cells[ExploredSection.index(origin.getX(), y, origin.getZ() + across)] = (short) first;
                if (shafts) {
                    cells[ExploredSection.index(origin.getX() + GOLD_AHEAD + across, y, origin.getZ() - NEAR_OFF)] =
                            (short) first;
                    cells[ExploredSection.index(origin.getX() - GOLD_AHEAD + across, y, origin.getZ() - FAR_OFF)] =
                            (short) first;
                }
            }
        }
        ClientExplored.receive(new ExploredCubesPayload(
                level,
                List.of(Reading.VISITED),
                List.of(new ExploredCubesPayload.Cube(SectionPos.asLong(origin), ExploredProbe.packed(cells))),
                false));
        ScanSlice scan =
                ScanSlice.scan(ground, origin, Direction.EAST, 1, Chassis.MOLE, Set.of(), ScanSlice.FindReach.NONE);
        ExploredPicture.Scale scale = ExploredPicture.Scale.LADDER.get(step);
        ExploredPicture fresh = new ExploredPicture(MapPlane.WEST_EAST);
        try {
            BlockPos gold = origin.east(GOLD_AHEAD);
            fresh.show(
                    new ExploredPicture.Shot(
                            false,
                            outlines,
                            origin.getZ(),
                            gold.getX() + 0.5,
                            MapPlane.WEST_EAST.down(gold) + 0.5,
                            scale,
                            WIDTH,
                            HEIGHT,
                            ScannerLook.current()),
                    Optional.of(scan));
            boolean unchanged = true;
            for (int ahead = -scan.area().halfWidth(); ahead <= scan.area().halfWidth(); ahead++) {
                for (int up = -scan.area().down(); up <= scan.area().up(); up++) {
                    ScanSlice.Cell cell = scan.cell(ahead, up);
                    BlockPos at = origin.offset(ahead, up, 0);
                    unchanged &= fresh.at(at.getX(), MapPlane.WEST_EAST.down(at))
                            .filter(seen -> seen.live() && seen.cell().equals(cell))
                            .isPresent();
                }
            }
            return new Framed(
                    fresh.labels().stream()
                            .map(ExploredPicture.Label::fromCut)
                            .sorted()
                            .toList(),
                    fresh.pixel(WIDTH / 2, HEIGHT / 2),
                    unchanged);
        } finally {
            fresh.release();
        }
    }

    public void close() {
        picture.release();
    }

    public static int cubes() {
        return ClientExplored.cubes();
    }
}
