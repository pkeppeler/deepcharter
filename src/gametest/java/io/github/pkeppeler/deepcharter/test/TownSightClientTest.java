package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * The town on the horizon (#2200), in a natural world with the Haul Road: from 800, 400 and 120 blocks out along the
 * road, a near-black shape stands above the ground and reads at 1.6 to 1 or better against what is right behind it. It
 * is told from the screen's own pixels, so it fails when the sight does not arrive, is not drawn or is painted over.
 */
public class TownSightClientTest implements FabricClientGameTest {
    private static final double LEAST_CONTRAST = 1.6;
    /** A pixel with no channel over this belongs to the shape: the night sky's darkest is well over it. */
    private static final int SHAPE_CHANNEL = 6;
    /** A shape of fewer pixels than this is a stray dark speck and not a town. */
    private static final int LEAST_PIXELS = 150;
    /** How far above the shape's top edge the colour behind it is read. */
    private static final int ABOVE = 4;

    private static final int SETTLE_TICKS = 60;
    private static final double EYE = 1.62;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        HaulRoadPins.built = true;
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            ClientWait.until(context, "the player in the world", client -> client.player != null);
            HaulRoad road = singleplayer
                    .getServer()
                    .computeOnServer(server ->
                            HaulRoad.of(server).orElseThrow(() -> new AssertionError("there is no Haul Road")));
            BlockPos centre = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> Colony.placed(server).orElseThrow().center());
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            player(server.getPlayerList().getPlayers()).setGameMode(GameType.SPECTATOR));
            ClientChecks.withHudHidden(context, () -> {
                for (int blocks : new int[] {800, 400, 120}) {
                    check(context, singleplayer, road, centre, blocks);
                }
            });
        } finally {
            HaulRoadPins.built = false;
        }
    }

    private static void check(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            HaulRoad road,
            BlockPos centre,
            int blocks) {
        double z = road.spawnSpots().getFirst().pos().getZ() + 0.5;
        Vec3 feet = new Vec3(centre.getX() + 0.5 - blocks, centre.getY() + 1, z);
        // Level with the horizon and turned toward the town, a little above it.
        float pitch = (float) -Math.toDegrees(Math.atan2(12 - EYE, blocks));
        singleplayer
                .getServer()
                .runOnServer(server -> player(server.getPlayerList().getPlayers())
                        .teleportTo(server.overworld(), feet.x, feet.y, feet.z, Set.of(), -90f, pitch, true));
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(SETTLE_TICKS);
        double contrast = contrast(context.takeScreenshot("town-sight-" + blocks), blocks);
        require(
                contrast >= LEAST_CONTRAST,
                "from %s blocks the town reads at %s to 1 against what is behind it".formatted(blocks, contrast));
    }

    private static ServerPlayer player(List<ServerPlayer> players) {
        return players.getFirst();
    }

    /** The contrast of the largest near-black patch in the screen's middle against the median pixel above its top. */
    private static double contrast(Path screenshot, int blocks) {
        try (InputStream in = Files.newInputStream(screenshot);
                NativeImage image = NativeImage.read(in)) {
            List<int[]> shape = largestDarkPatch(image);
            require(
                    shape.size() >= LEAST_PIXELS,
                    "from %s blocks no town is drawn: the largest dark patch is %s pixels"
                            .formatted(blocks, shape.size()));
            int[] top = new int[image.getWidth()];
            java.util.Arrays.fill(top, Integer.MAX_VALUE);
            double dark = 0;
            for (int[] at : shape) {
                top[at[0]] = Math.min(top[at[0]], at[1]);
                dark += luminance(image.getPixel(at[0], at[1]));
            }
            List<Double> behind = new ArrayList<>();
            for (int x = 0; x < image.getWidth(); x++) {
                if (top[x] != Integer.MAX_VALUE) {
                    behind.add(luminance(image.getPixel(x, top[x] - ABOVE)));
                }
            }
            behind.sort(null);
            return (behind.get(behind.size() / 2) + 0.05) / (dark / shape.size() + 0.05);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<int[]> largestDarkPatch(NativeImage image) {
        int width = image.getWidth();
        int from = image.getHeight() / 8;
        int to = image.getHeight() * 5 / 8;
        boolean[] seen = new boolean[width * image.getHeight()];
        List<int[]> largest = new ArrayList<>();
        for (int y = from; y < to; y++) {
            for (int x = 0; x < width; x++) {
                if (seen[y * width + x] || !isShape(image.getPixel(x, y))) {
                    continue;
                }
                List<int[]> patch = new ArrayList<>();
                ArrayDeque<int[]> next = new ArrayDeque<>();
                next.add(new int[] {x, y});
                seen[y * width + x] = true;
                while (!next.isEmpty()) {
                    int[] at = next.remove();
                    patch.add(at);
                    for (int dx = -1; dx <= 1; dx++) {
                        for (int dy = -1; dy <= 1; dy++) {
                            int nx = at[0] + dx;
                            int ny = at[1] + dy;
                            if (nx >= 0
                                    && nx < width
                                    && ny >= from
                                    && ny < to
                                    && !seen[ny * width + nx]
                                    && isShape(image.getPixel(nx, ny))) {
                                seen[ny * width + nx] = true;
                                next.add(new int[] {nx, ny});
                            }
                        }
                    }
                }
                if (patch.size() > largest.size()) {
                    largest = patch;
                }
            }
        }
        return largest;
    }

    private static boolean isShape(int argb) {
        return Math.max(Math.max(argb >> 16 & 0xFF, argb >> 8 & 0xFF), argb & 0xFF) <= SHAPE_CHANNEL;
    }

    /** The relative luminance of a pixel, as contrast ratios are defined on it. */
    private static double luminance(int argb) {
        return 0.2126 * linear(argb >> 16 & 0xFF) + 0.7152 * linear(argb >> 8 & 0xFF) + 0.0722 * linear(argb & 0xFF);
    }

    private static double linear(int channel) {
        double share = channel / 255.0;
        return share <= 0.04045 ? share / 12.92 : Math.pow((share + 0.055) / 1.055, 2.4);
    }
}
