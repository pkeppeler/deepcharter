package io.github.pkeppeler.deepcharter.client.scanner;

import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.layer.LatticeLook;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredCubesPayload;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredSection;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading.Kind;
import io.github.pkeppeler.deepcharter.test.support.GridBlocks;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import net.minecraft.world.level.block.state.BlockState;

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

    /** The scale, by its place on the ladder, of eight pixels a block. */
    private static final int TEXTURED = 8;

    private final ResourceKey<Level> level;
    private final MapPlane plane;
    private final ExploredPicture picture;
    private int firstNumber;

    public ExploredPictureProbe(ResourceKey<Level> level, int view) {
        this.level = level;
        this.plane = MapPlane.values()[view - 1];
        this.picture = new ExploredPicture(plane);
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
        receive(variants, ALONG, UP);
    }

    /**
     * Takes in what a scanner that reads all round leaves: the cubes in the middle of the map, {@code across} of them
     * along, up and deep as far as the map goes, known through and through.
     */
    public void fillAllRound(int across) {
        List<byte[]> variants = new ArrayList<>();
        for (int variant = 0; variant < VARIANTS; variant++) {
            RandomSource random = RandomSource.create(variant);
            short[] cells = new short[ExploredSection.BLOCKS];
            for (int i = 0; i < cells.length; i++) {
                cells[i] = (short) (firstNumber + (random.nextInt(20) == 0 ? 2 : 1));
            }
            variants.add(ExploredProbe.packed(cells));
        }
        receive(variants, across, across);
    }

    /** Takes in the middle {@code along} by {@code up} cubes of the map, as deep as it goes, from {@code variants}. */
    private void receive(List<byte[]> variants, int along, int up) {
        List<ExploredCubesPayload.Cube> cubes = new ArrayList<>();
        for (int x = (ALONG - along) / 2; x < (ALONG + along) / 2; x++) {
            for (int y = (UP - up) / 2; y < (UP + up) / 2; y++) {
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

    /** Open space, one block thick: columns and rows from the scan's middle, and blocks beside the scan's plane. */
    public record Space(int ahead0, int ahead1, int up0, int up1, int off) {}

    /**
     * What a view with the scan's frame in it shows: the distances of its outlines, and for each scanned cell the pixel
     * in its middle and whether it is plain rock.
     */
    public record Framed(List<Integer> outlined, List<Integer> middles, List<Boolean> rock) {}

    /** The block {@code ahead}, {@code up} and {@code off} from {@code origin}, along this view and beside it. */
    public BlockPos at(BlockPos origin, int ahead, int up, int off) {
        return plane == MapPlane.WEST_EAST ? origin.offset(ahead, up, off) : origin.offset(off, up, ahead);
    }

    /**
     * Draws a tier 2 scan of {@code ground} round {@code origin} over a map that remembers {@code spaces} alone, with
     * the cut {@code cut} blocks off the scan's plane.
     */
    public Framed framed(BlockGetter ground, BlockPos origin, List<Space> spaces, int cut, boolean outlines, int step) {
        // Another level in between empties the map.
        ClientExplored.show(Level.NETHER);
        short number = (short) ClientExplored.readings();
        Map<Long, short[]> cubes = new HashMap<>();
        for (Space space : spaces) {
            for (BlockPos pos : BlockPos.betweenClosed(
                    at(origin, space.ahead0(), space.up0(), space.off()),
                    at(origin, space.ahead1(), space.up1(), space.off()))) {
                cubes.computeIfAbsent(SectionPos.asLong(pos), any -> new short[ExploredSection.BLOCKS])[
                        ExploredSection.index(pos.getX(), pos.getY(), pos.getZ())] = number;
            }
        }
        ClientExplored.receive(new ExploredCubesPayload(
                level,
                List.of(Reading.VISITED),
                cubes.entrySet().stream()
                        .map(cube ->
                                new ExploredCubesPayload.Cube(cube.getKey(), ExploredProbe.packed(cube.getValue())))
                        .toList(),
                false));
        Direction facing = plane == MapPlane.WEST_EAST ? Direction.EAST : Direction.SOUTH;
        ScanSlice scan = ScanSlice.scan(ground, origin, facing, 2, Chassis.MOLE, Set.of(), ScanSlice.FindReach.NONE);
        ExploredPicture.Shot shot = new ExploredPicture.Shot(
                false,
                outlines,
                plane.depth(origin) + cut,
                plane.across(origin) + 0.5,
                plane.down(origin) + 0.5,
                ExploredPicture.Scale.LADDER.get(step),
                WIDTH,
                HEIGHT,
                ScannerLook.current());
        ExploredPicture fresh = new ExploredPicture(plane);
        try {
            fresh.show(shot, Optional.of(scan));
            List<Integer> middles = new ArrayList<>();
            List<Boolean> rock = new ArrayList<>();
            for (int ahead = -scan.area().halfWidth(); ahead <= scan.area().halfWidth(); ahead++) {
                for (int up = -scan.area().down(); up <= scan.area().up(); up++) {
                    BlockPos at = at(origin, ahead, up, 0);
                    middles.add(fresh.pixel(
                            middle(plane.across(at), shot.left(), shot.scale()),
                            middle(plane.down(at), shot.top(), shot.scale())));
                    rock.add(scan.cell(ahead, up) instanceof ScanSlice.Cell.Rock);
                }
            }
            return new Framed(
                    fresh.labels().stream()
                            .map(ExploredPicture.Label::distance)
                            .sorted()
                            .toList(),
                    middles,
                    rock);
        } finally {
            fresh.release();
        }
    }

    /**
     * Whether the map draws the hornfels at {@code at} with the rock of {@code look}: from a scan that shows it now
     * when {@code live}, or else as the map remembers it.
     */
    public boolean drawsHornfels(BlockPos at, LatticeLook look, boolean live) {
        BlockState rock = LayerBlocks.HORNFELS.defaultBlockState();
        ClientExplored.show(Level.NETHER);
        short[] cube = new short[ExploredSection.BLOCKS];
        cube[ExploredSection.index(at.getX(), at.getY(), at.getZ())] = (short) ClientExplored.readings();
        ClientExplored.receive(new ExploredCubesPayload(
                level,
                List.of(new Reading(Kind.ROCK, rock)),
                live
                        ? List.of()
                        : List.of(new ExploredCubesPayload.Cube(SectionPos.asLong(at), ExploredProbe.packed(cube))),
                false));
        Optional<ScanSlice> scan = Optional.empty();
        if (live) {
            // The pod four blocks beside the cell, in rock all round.
            BlockPos pod = at(at, -4, 0, 0);
            GridBlocks ground = new GridBlocks().fill(pod.offset(-40, -20, -40), pod.offset(40, 20, 40), rock);
            Direction facing = plane == MapPlane.WEST_EAST ? Direction.EAST : Direction.SOUTH;
            scan = Optional.of(
                    ScanSlice.scan(ground, pod, facing, 2, Chassis.MOLE, Set.of(), ScanSlice.FindReach.NONE));
        }
        ScannerLook theme = ScannerLook.current();
        ExploredPicture.Scale scale = ExploredPicture.Scale.LADDER.get(TEXTURED);
        ExploredPicture.Shot shot = new ExploredPicture.Shot(
                false,
                false,
                plane.depth(at),
                plane.across(at) + 0.5,
                plane.down(at) + 0.5,
                scale,
                WIDTH,
                HEIGHT,
                theme);
        int size = scale.pixels();
        int[] tile = ScannerMap.drawn(theme, ScanSlice.Cell.ROCK, rock, look, at.getY(), size);
        ExploredPicture fresh = new ExploredPicture(plane);
        try {
            fresh.show(shot, scan);
            int left = middle(plane.across(at), shot.left(), scale) - size / 2;
            int top = middle(plane.down(at), shot.top(), scale) - size / 2;
            for (int i = 0; i < tile.length; i++) {
                int expected = live ? tile[i] : ScannerMap.over(theme.explored().rememberedShadeColor(), tile[i]);
                if (fresh.pixel(left + i % size, top + i / size) != expected) {
                    return false;
                }
            }
            return true;
        } finally {
            fresh.release();
        }
    }

    /** The pixel in the middle of the block {@code block}, as the picture lays its grid from {@code edge}. */
    private static int middle(int block, double edge, ExploredPicture.Scale scale) {
        int first = Math.floorDiv((int) Math.floor(edge), scale.blocks()) * scale.blocks();
        return (int) Math.round((first - edge) * scale.pixelsABlock())
                + Math.floorDiv(block - first, scale.blocks()) * scale.pixels()
                + scale.pixels() / 2;
    }

    public void close() {
        picture.release();
    }

    public static int cubes() {
        return ClientExplored.cubes();
    }
}
