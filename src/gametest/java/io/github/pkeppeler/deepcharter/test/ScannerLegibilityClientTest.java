package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.ScannerLook;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.scanner.ScanArea;
import io.github.pkeppeler.deepcharter.scanner.ScannerTuning;
import io.github.pkeppeler.deepcharter.test.ScannerHudTest.HudShot;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * #537: ore stays easy to spot on the scanner map, measured at the size the cells have on screen and not on the
 * unscaled tile. Each ore of a row (Ironium, Bronzium, Silverium, Goldium) sits between rock and lava. The ore cell is
 * compared with the rock and lava cells round it, once with large cells (a tier 1 scanner in the cockpit window; lava
 * reads as open space there, so only rock is the background) and once with the smallest a Mole draws (a tier 2 scanner
 * at GUI scale 1: 2 screen pixels a cell, lava in the background). The baseline is the flat ore colour that main drew,
 * against the flat rock and lava colours it drew: the theme keeps all three.
 */
public class ScannerLegibilityClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("ScannerLegibility");
    private static final ScannerTuning TUNING = ScannerTuning.DEFAULT;
    private static final int RGB = 0xFFFFFF;
    private static final int ROW = ScannerHudTest.GOLD_UP;
    /** The row's first cell, behind the pod: tier 1 reaches 6 each way (#1507), and the row is 10 cells long. */
    private static final int FIRST = -4;
    /** How far (RGB distance, of 441) a pixel must be from a background cell's mean colour to stand out of it. */
    private static final double CONTRAST = 48;
    /** The ore's mean may be this share of the old flat colour's distance from the background: a mark tinted to tell its ore apart is a little nearer to the lava than white was. */
    private static final double SEPARATION_FLOOR = 0.8;

    /**
     * Ores held to less than {@link #SEPARATION_FLOOR} as a flat mark, each with its reason. The old marks were all
     * near white; the approved marks (#1685) are each ore's own hue, so the cheap ones sit nearer the rock and the
     * lava than white did. Each still stands out pixel for pixel (share 100%, over {@link #CONTRAST}).
     */
    private static final Map<OreType, Double> SEPARATION_FLOOR_BY_ORE = Map.of(
            // Steel grey, the quietest mark: measured 176 of the old 265 (0.66).
            OreType.IRONIUM, 0.62,
            // Orange, beside lava's red-orange in the row: measured 82 of 265 (0.31), still past the 48 a pixel needs.
            OreType.BRONZIUM, 0.28,
            // Pink, beside lava in the second row: measured 174 of 265 (0.66).
            OreType.FERMIUM, 0.62,
            // Lime, as bright as the rock round it is dark only in part: measured 211 of 265 (0.797).
            OreType.MENDELEVIUM, 0.76);
    /** The screen pixels of a block texture's side: a cell this large draws the texture at full size. */
    private static final int FULL_SIZE_PIXELS = 16;
    /** The share of an ore cell's pixels that must stand out at full size, where the host rock shows between flecks. */
    private static final double FULL_SIZE_SHARE = 0.95;

    /**
     * Ores held to less than {@link #FULL_SIZE_SHARE} at full size, each with its reason. The #1685 looks draw most
     * ores as a few shapes on the rock (value reads in the art), so more of their cell is the host rock. Each floor
     * sits a point or two under the measured share beside it. Small cells draw flat marks and keep the old bar.
     */
    private static final Map<OreType, Double> FULL_SIZE_SHARE_BY_ORE = Map.of(
            // Six matte flecks and no glint: the quietest ore on the ladder.
            OreType.IRONIUM, 0.90,
            // Two beads and a chip, lit by one dull shine.
            OreType.BRONZIUM, 0.92,
            // One thin wire across the block, with three small swells.
            OreType.SILVERIUM, 0.90,
            // A big nugget and a small one, the rest of the cell host rock.
            OreType.GOLDIUM, 0.91,
            // Three blue cubes on the rock: measured 91.4%.
            OreType.COBALTIUM, 0.90,
            // A pink bubble cluster: measured 93.0%.
            OreType.FERMIUM, 0.92,
            // A thin-rayed green burst, more rock than rays: measured 91.0%.
            OreType.MENDELEVIUM, 0.90);
    /** How far (RGB distance) the marks of two ores must be apart for the eye to tell them apart at 2 pixels. */
    private static final double MIN_MARK_DISTANCE = 30;

    private static final Block SHALE = block("packed_shale");
    /** One cell each from {@link #FIRST} ahead; every ore has rock or lava on both sides. {@code null} is lava. */
    private static final List<Block> BLOCKS = Arrays.asList(
            SHALE,
            null,
            OreBlocks.of(OreType.IRONIUM),
            SHALE,
            OreBlocks.of(OreType.BRONZIUM),
            null,
            OreBlocks.of(OreType.SILVERIUM),
            SHALE,
            OreBlocks.of(OreType.GOLDIUM),
            SHALE);

    /**
     * The ores of #1685, in a second row two below the first (tier 1 reaches 8 down), each with rock or lava on both
     * sides, so the small-cell still shows their marks beside the others.
     */
    private static final List<Block> NEW_BLOCKS = Arrays.asList(
            SHALE,
            OreBlocks.of(OreType.COBALTIUM),
            SHALE,
            OreBlocks.of(OreType.FERMIUM),
            null,
            OreBlocks.of(OreType.MENDELEVIUM),
            SHALE);

    /** A row of the test: its height above the pod and its cells, one each from {@link #FIRST} ahead. */
    private record Row(int up, List<Block> blocks) {}

    private static final List<Row> ROWS = List.of(new Row(ROW, BLOCKS), new Row(ROW - 2, NEW_BLOCKS));

    /** The floor a block is held to: its own entry in {@code byOre}, else {@code standard}. */
    private static double floorOf(Map<OreType, Double> byOre, double standard, Block block) {
        return OreRegistry.typeOf(Objects.requireNonNull(block))
                .map(ore -> byOre.getOrDefault(ore, standard))
                .orElse(standard);
    }

    private static Block block(String path) {
        return BuiltInRegistries.BLOCK.getValue(Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, path));
    }

    private static boolean isOre(Block block) {
        return block != null && block != SHALE;
    }

    private static double[] mean(int[] pixels) {
        double[] mean = new double[3];
        for (int pixel : pixels) {
            mean[0] += (pixel >> 16) & 0xFF;
            mean[1] += (pixel >> 8) & 0xFF;
            mean[2] += pixel & 0xFF;
        }
        for (int i = 0; i < 3; i++) {
            mean[i] /= pixels.length;
        }
        return mean;
    }

    private static double distance(double[] a, double[] b) {
        return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2));
    }

    private static double[] rgb(int colour) {
        return new double[] {(colour >> 16) & 0xFF, (colour >> 8) & 0xFF, colour & 0xFF};
    }

    /** How well an ore cell stands out of the cells round it. */
    private record Legibility(double share, double separation) {
        /** {@code share}: the share of the ore pixels that are {@link #CONTRAST} or more from the mean of every background cell. {@code separation}: the distance of the ore's mean from the nearest background mean. */
        static Legibility of(int[] ore, List<double[]> backgrounds) {
            long far = Arrays.stream(ore)
                    .filter(pixel -> backgrounds.stream().allMatch(bg -> distance(rgb(pixel), bg) >= CONTRAST))
                    .count();
            double nearest = backgrounds.stream()
                    .mapToDouble(bg -> distance(mean(ore), bg))
                    .min()
                    .orElseThrow();
            return new Legibility((double) far / ore.length, nearest);
        }
    }

    /** Mounts the first player on a new pod with a scanner of {@code tier} and builds the row round it, the lava in stone so that it stays where it is. */
    private static void buildRow(ClientGameTestContext context, TestServerContext server, int tier) {
        ScannerHudTest.mountFirstPlayer(server, tier);
        ClientWait.until(
                context,
                "the client riding a pod",
                client -> client.player != null && client.player.getVehicle() instanceof PodEntity);
        List<BlockPos> positions = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.vehicle(player, PodEntity.class);
            ServerLevel level = (ServerLevel) pod.level();
            Direction facing = pod.getDirection();
            List<BlockPos> placed = new ArrayList<>();
            for (Row line : ROWS) {
                BlockPos row = pod.blockPosition().above(line.up());
                for (int i = 0; i < line.blocks().size(); i++) {
                    BlockPos at = row.relative(facing, FIRST + i);
                    for (Direction around : new Direction[] {
                        Direction.UP, Direction.DOWN, facing.getClockWise(), facing.getCounterClockWise()
                    }) {
                        if (!placed.contains(at.relative(around))) {
                            level.setBlock(at.relative(around), Blocks.STONE.defaultBlockState(), 3);
                        }
                    }
                    Block block = line.blocks().get(i);
                    level.setBlock(at, (block == null ? Blocks.LAVA : block).defaultBlockState(), 3);
                    placed.add(at);
                }
            }
            return placed;
        });
        ClientWait.until(
                context,
                "the row of blocks",
                client -> positions.stream()
                        .allMatch(at -> !ClientLight.clientLevel(client)
                                .getBlockState(at)
                                .isAir()));
        context.waitTicks(2 * TUNING.rescanTicks() + 2);
    }

    /** Measures each ore of the row against its background and requires it to be as legible as the old flat colour was; returns the side of a cell in screen pixels. */
    private static int measure(ClientGameTestContext context, String label, ScanArea area, boolean lavaShows) {
        ScannerLook look = ScannerLook.current();
        HudShot shot = HudShot.take(context, label, area);
        int size = (int) Math.round(Math.sqrt(shot.cellPixels(FIRST, ROW).length));
        for (Row line : ROWS) {
            List<double[]> backgrounds = new ArrayList<>();
            List<double[]> flatBackgrounds = new ArrayList<>();
            flatBackgrounds.add(rgb(look.rockColor() & RGB));
            if (lavaShows) {
                flatBackgrounds.add(rgb(look.lavaColor() & RGB));
            }
            for (int i = 0; i < line.blocks().size(); i++) {
                if (!isOre(line.blocks().get(i)) && (line.blocks().get(i) != null || lavaShows)) {
                    backgrounds.add(mean(shot.cellPixels(FIRST + i, line.up())));
                }
            }
            for (int i = 0; i < line.blocks().size(); i++) {
                if (!isOre(line.blocks().get(i))) {
                    continue;
                }
                Legibility now = Legibility.of(shot.cellPixels(FIRST + i, line.up()), backgrounds);
                boolean gold = line.blocks().get(i) == OreBlocks.of(OreType.GOLDIUM);
                int[] flat = new int[size * size];
                Arrays.fill(flat, (gold ? look.goldOreColor() : look.oreColor()) & RGB);
                Legibility old = Legibility.of(flat, flatBackgrounds);
                LOGGER.info(
                        "[scanner-legibility] {} {}px cells {}: share {} (old {}), separation {} (old {})",
                        label,
                        size,
                        line.blocks().get(i),
                        now.share(),
                        old.share(),
                        now.separation(),
                        old.separation());
                // A cell at a block texture's full size (tier 1 in the cockpit window since #1507) shows the host
                // rock between the flecks pixel for pixel, so some of its pixels are the rock's (FULL_SIZE_SHARE).
                double fullSize = floorOf(
                        FULL_SIZE_SHARE_BY_ORE, FULL_SIZE_SHARE, line.blocks().get(i));
                double wanted = size >= FULL_SIZE_PIXELS ? Math.min(old.share(), fullSize) : old.share();
                require(
                        now.share() >= wanted,
                        "%s (%dpx cells) %s: %.0f%% of its pixels stand out of the rock and lava round it, the old flat colour's %.0f%%"
                                .formatted(label, size, line.blocks().get(i), now.share() * 100, old.share() * 100));
                // A textured ore keeps its grain, so its mean is nearer the rock than a flat white was; only a flat
                // mark is held to the old distance.
                require(
                        size >= look.oreMarkBelowPixels()
                                || now.separation()
                                        >= floorOf(
                                                        SEPARATION_FLOOR_BY_ORE,
                                                        SEPARATION_FLOOR,
                                                        line.blocks().get(i))
                                                * old.separation(),
                        "%s (%dpx cells) %s: its mean is %.0f from the nearest rock or lava cell, the old flat colour's %.0f"
                                .formatted(label, size, line.blocks().get(i), now.separation(), old.separation()));
            }
        }
        if (size < look.oreMarkBelowPixels()) {
            expectOresTold(shot);
        }
        return size;
    }

    /**
     * In a small cell every ore of the rows is one flat mark: their marks differ from each other by at least
     * {@link #MIN_MARK_DISTANCE}.
     */
    private static void expectOresTold(HudShot shot) {
        List<Block> ores = new ArrayList<>();
        List<double[]> marks = new ArrayList<>();
        for (Row line : ROWS) {
            for (int i = 0; i < line.blocks().size(); i++) {
                if (isOre(line.blocks().get(i))) {
                    ores.add(line.blocks().get(i));
                    marks.add(mean(shot.cellPixels(FIRST + i, line.up())));
                }
            }
        }
        for (int i = 0; i < ores.size(); i++) {
            for (int j = i + 1; j < ores.size(); j++) {
                double apart = distance(marks.get(i), marks.get(j));
                require(
                        apart >= MIN_MARK_DISTANCE,
                        "%s and %s: their small-cell marks should differ by %.0f or more, they differ by %.0f"
                                .formatted(ores.get(i), ores.get(j), MIN_MARK_DISTANCE, apart));
            }
        }
    }

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        int markBelow = ScannerLook.current().oreMarkBelowPixels();
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            TestServerContext server = singleplayer.getServer();
            server.runCommand("time set midnight");
            context.waitTicks(20);
            buildRow(context, server, 1);
            int large = measure(context, "scanner-legibility-large", TUNING.area(1), false);
            require(
                    large >= markBelow,
                    "the large case should have cells of %d screen pixels or more, it has %d"
                            .formatted(markBelow, large));
            ScannerHudTest.leavePod(context, server);
            // Since #1507 a Mole's tiers draw 8 and 2 GUI pixels a cell in the cockpit window, so at GUI scale 2 no
            // cell is small; at scale 1 a tier 2 cell is 2 screen pixels, the smallest the game draws for a Mole.
            int scale =
                    context.computeOnClient(client -> client.options.guiScale().get());
            context.runOnClient(client -> client.options.guiScale().set(1));
            try {
                context.waitTicks(5);
                buildRow(context, server, 2);
                int small = measure(context, "scanner-legibility-small", TUNING.area(2), true);
                require(
                        small < markBelow,
                        "the small case should have cells under %d screen pixels, it has %d"
                                .formatted(markBelow, small));
            } finally {
                context.runOnClient(client -> client.options.guiScale().set(scale));
            }
        }
    }
}
