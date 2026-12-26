package io.github.pkeppeler.deepcharter.test;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene.Edge;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #2510: where a look goes round layer 3's rock, nothing shows through its joints. A pillar one
 * block across, the end of a wall one block thick, the block next to that end and an outside corner stand in a room
 * that is all lit magenta, and are looked at level, from above and from below. No pixel of that colour may lie inside
 * the rock's outline, and the middle of each still is rock, so an empty room fails.
 *
 * <p>No view of the corner is taken from 285 degrees: from above there, five pixels of the backdrop show through the
 * notch between the outlines of the corner's column and the next arm's. The columns are one piece from end to end, and
 * the notch is between two of them, not at a joint.
 */
public class ColumnarLedgesClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ColumnarLedgesClientTest.class);
    /** The least red of a pixel that counts as the lit backdrop's: low, or a dim corner of it reads as rock. */
    private static final int LIT = 20;
    /** Blocks from the rock's middle to its camera, level and then up or down. */
    private static final double AWAY = 1.4;

    private static final double RISE = 1.1;
    /** Screen columns to each side that must be closed too: more than one drum of a column stands out past another. */
    private static final int BESIDE = 16;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            TestServerContext server = singleplayer.getServer();
            BlockPos corner = server.computeOnServer(
                    minecraftServer -> ColumnarScene.corner(TestLayers.level(minecraftServer, ColumnarScene.LAYER)));
            ColumnarScene.look(context, server, Vec3.atCenterOf(corner), Vec3.atCenterOf(corner.east()));
            ClientChecks.withHudHidden(context, ParticleStatus.MINIMAL, () -> {
                List<String> faults = new ArrayList<>();
                views(context, server, corner, Edge.PILLAR, LayerBlocks.BASALT_CORE, faults);
                views(context, server, corner, Edge.WALL_END, LayerBlocks.COLUMNAR_BASALT, faults);
                views(context, server, corner, Edge.BESIDE_END, LayerBlocks.COLUMNAR_BASALT, faults);
                views(context, server, corner, Edge.CORNER, LayerBlocks.BASALT_CORE, faults);
                ClientChecks.require(faults.isEmpty(), "layer 3's rock: " + String.join("; ", faults));
            });
        }
    }

    private static void views(
            ClientGameTestContext context,
            TestServerContext server,
            BlockPos corner,
            Edge edge,
            Block rock,
            List<String> faults) {
        BlockPos foot = ColumnarScene.ledgeFoot(corner);
        server.runOnServer(minecraftServer -> ColumnarScene.ledgeRoom(
                TestLayers.level(minecraftServer, ColumnarScene.LAYER), corner, foot, edge, rock));
        Vec3 joint = Vec3.atBottomCenterOf(foot.above(2).east(edge.east()));
        boolean laid = false;
        for (int turn : edge.turns()) {
            for (int up = -1; up <= 1; up++) {
                double angle = Math.toRadians(turn);
                Vec3 eye = joint.add(AWAY * Math.sin(angle), up * RISE, -AWAY * Math.cos(angle));
                if (laid) {
                    ColumnarScene.turn(context, server, eye, joint);
                } else {
                    ColumnarScene.look(context, server, eye, joint);
                    laid = true;
                }
                String still =
                        "columnar-ledges-" + edge.slug() + "-" + turn + (up == 0 ? "" : up > 0 ? "-above" : "-below");
                Backdrop backdrop = backdrop(context.takeScreenshot(still));
                if (backdrop.atMiddle()) {
                    faults.add(still + " has no rock in the middle of it");
                }
                int seen = backdrop.enclosed();
                if (seen > 0) {
                    LOGGER.info("[columnar] {}: {} pixels of the backdrop inside the rock", still, seen);
                    faults.add(still + " shows " + seen + " pixels of the backdrop through the rock");
                }
            }
        }
    }

    /** A still's pixels of the backdrop's colour, row by row. */
    private record Backdrop(BitSet seen, int width, int height) {
        boolean atMiddle() {
            return seen.get(height / 2 * width + width / 2);
        }

        /**
         * The backdrop's pixels with something else both over and under them in their own column of the screen and in
         * the columns {@link #BESIDE} to each side: a hole in the rock, not the backdrop round it.
         */
        int enclosed() {
            int[] top = new int[width];
            int[] bottom = new int[width];
            for (int x = 0; x < width; x++) {
                top[x] = height;
                bottom[x] = -1;
                for (int y = 0; y < height; y++) {
                    if (!seen.get(y * width + x)) {
                        top[x] = Math.min(top[x], y);
                        bottom[x] = y;
                    }
                }
            }
            return (int) seen.stream()
                    .filter(at -> {
                        int x = at % width;
                        int y = at / width;
                        if (x < BESIDE || x >= width - BESIDE) {
                            return false;
                        }
                        for (int column = x - BESIDE; column <= x + BESIDE; column += BESIDE) {
                            if (y <= top[column] || y >= bottom[column]) {
                                return false;
                            }
                        }
                        return true;
                    })
                    .count();
        }
    }

    /** The backdrop's colour is red and blue well over green, which no rock of the layer is. */
    private static Backdrop backdrop(Path screenshot) {
        try (InputStream in = Files.newInputStream(screenshot);
                NativeImage image = NativeImage.read(in)) {
            BitSet seen = new BitSet();
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int argb = image.getPixel(x, y);
                    int red = (argb >> 16) & 0xFF;
                    int green = (argb >> 8) & 0xFF;
                    int blue = argb & 0xFF;
                    if (red > LIT && red > green * 1.7 && blue > green * 1.7) {
                        seen.set(y * image.getWidth() + x);
                    }
                }
            }
            return new Backdrop(seen, image.getWidth(), image.getHeight());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
