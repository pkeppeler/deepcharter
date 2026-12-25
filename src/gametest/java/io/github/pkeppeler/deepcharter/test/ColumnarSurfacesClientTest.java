package io.github.pkeppeler.deepcharter.test;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene.Wall;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #504: nothing shows through layer 3's rock. A wall of it stands across a room whose far side is
 * lit magenta, and no pixel of that colour may reach the camera, straight on or along the wall: generated columns one
 * and two blocks thick, the core a drill leaves between two shafts, blocks that meet only along an edge, and columns
 * beside ore and a placed block, and rock behind still and flowing lava and behind glass, dry, flooded, and by
 * ambient light. The wall with a block taken out is the control. A floor, a roof and the core a shaft lays open show
 * columns that run on from block to block, in its zone's colour, one inside the rock draws nothing, and one beside
 * buried lava draws its cube's face.
 */
public class ColumnarSurfacesClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ColumnarSurfacesClientTest.class);
    private static final int VIEWS = 3;
    private static final String FLOODED = "-flooded";
    /** The faces of a plain cube seen from one side. */
    private static final int CUBE_FACE = 1;
    /** The sides of a column; two of them lie along an axis and four are slanted. */
    private static final int SIX_SIDES = 6;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the player in the world", client -> client.player != null && client.level != null);
            TestServerContext server = singleplayer.getServer();
            BlockPos corner = server.computeOnServer(
                    minecraftServer -> ColumnarScene.corner(TestLayers.level(minecraftServer, ColumnarScene.LAYER)));
            ColumnarScene.look(context, server, ColumnarScene.eye(corner, 0), ColumnarScene.target(corner, 0));
            server.runOnServer(minecraftServer ->
                    ColumnarScene.room(TestLayers.level(minecraftServer, ColumnarScene.LAYER), corner));
            ClientChecks.withHudHidden(context, () -> {
                List<String> faults = new ArrayList<>();
                server.runCommand("tick freeze"); // the lava stays as it is laid
                for (Wall wall : Wall.values()) {
                    leaks(context, server, corner, wall, "", faults);
                }
                server.runCommand("tick unfreeze");
                leaks(context, server, corner, Wall.MIXED, FLOODED, faults);
                server.runCommand("effect give @a minecraft:night_vision infinite 0 true");
                leaks(context, server, corner, Wall.COLUMNS_ONE_DEEP, "-night-vision", faults);
                control(context, server, corner);
                shaftShowsColumns(context, server, corner, faults);
                floorsAndRoofsShowColumns(context, server, corner, faults);
                shaftKeepsItsZonesColour(context, server, corner, faults);
                ClientChecks.require(faults.isEmpty(), "layer 3's rock: " + String.join("; ", faults));
            });
        }
    }

    private static void leaks(
            ClientGameTestContext context,
            TestServerContext server,
            BlockPos corner,
            Wall wall,
            String how,
            List<String> faults) {
        server.runOnServer(minecraftServer -> ColumnarScene.wall(
                TestLayers.level(minecraftServer, ColumnarScene.LAYER), corner, wall, how.equals(FLOODED)));
        for (int view = 0; view < VIEWS; view++) {
            if (view == 0) {
                ColumnarScene.look(context, server, ColumnarScene.eye(corner, 0), ColumnarScene.target(corner, 0));
            } else {
                ColumnarScene.turn(
                        context, server, ColumnarScene.eye(corner, view), ColumnarScene.target(corner, view));
            }
            String name = "columnar-" + wall.name().toLowerCase(Locale.ROOT) + how + "-" + view;
            int seen = magenta(context.takeScreenshot(name));
            LOGGER.info("[columnar] {}: {} pixels of the backdrop", name, seen);
            if (seen > 0) {
                faults.add(name + " shows " + seen + " pixels of what is behind the wall");
            }
        }
    }

    /** The core between two shafts is drawn as columns, and the core inside the rock not at all. */
    private static void shaftShowsColumns(
            ClientGameTestContext context, TestServerContext server, BlockPos corner, List<String> faults) {
        BlockPos middle = corner.offset(4, 3, 7);
        server.runOnServer(minecraftServer -> {
            var level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            ColumnarScene.fill(level, middle.offset(-2, -2, 0), middle.offset(2, 2, 2), LayerBlocks.BASALT_CORE);
            level.setBlock(middle.offset(1, 0, 1), Blocks.LAVA.defaultBlockState(), Block.UPDATE_CLIENTS);
        });
        ColumnarScene.look(context, server, ColumnarScene.eye(corner, 0), ColumnarScene.target(corner, 0));
        int open = context.computeOnClient(client -> faces(client, middle));
        int buried = context.computeOnClient(client -> faces(client, middle.offset(-1, 0, 1)));
        int byLava = context.computeOnClient(client -> faces(client, middle.offset(0, 0, 1)));
        LOGGER.info(
                "[columnar] core open to a shaft: {} faces, core inside the rock: {}, by buried lava: {}",
                open,
                buried,
                byLava);
        List<Vec3> flanks = context.computeOnClient(client -> flanks(client, middle));
        if (flanks.isEmpty()) {
            faults.add("the core a shaft lays open shows no column's flank (" + open + " faces)");
        }
        for (int up = -1; up <= 1; up += 2) {
            int row = up;
            if (!flanks.equals(context.computeOnClient(client -> flanks(client, middle.above(row))))) {
                faults.add("the column does not run on into the block " + (row > 0 ? "over" : "under") + " it");
            }
        }
        // The breaking overlay draws the block with nothing round it: its cracks must lie on the column shown.
        List<Vec3> alone = context.computeOnClient(client -> ColumnarScene.flanks(
                client,
                BlockAndTintGetter.EMPTY,
                middle,
                ClientLight.clientLevel(client).getBlockState(middle)));
        if (!alone.containsAll(flanks)) {
            faults.add("the breaking overlay is drawn on another column than the block's");
        }
        if (buried != 0) {
            faults.add("a core inside the rock draws " + buried + " faces");
        }
        if (byLava != CUBE_FACE) {
            faults.add("a core beside buried lava draws " + byLava + " faces, not its cube's one");
        }
    }

    /** A shaft's columns in the Spore Fields have the zone's cast, green over red and blue; the Garden's have none. */
    private static void shaftKeepsItsZonesColour(
            ClientGameTestContext context, TestServerContext server, BlockPos corner, List<String> faults) {
        BlockPos garden = corner.offset(4, 3, 7);
        BlockPos spores = server.computeOnServer(minecraftServer -> {
            var level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            BlockPos at = corner.atY(ColumnarScene.sporeFields(level));
            ColumnarScene.fill(level, at.offset(-1, -1, -1), at.offset(1, 1, 1), Blocks.AIR);
            ColumnarScene.fill(level, at, at, LayerBlocks.BASALT_CORE);
            return at;
        });
        ClientWait.until(
                context,
                "the Spore Fields' core on the client",
                client -> ClientLight.clientLevel(client).getBlockState(spores).is(LayerBlocks.BASALT_CORE)
                        && ClientLight.clientLevel(client)
                                .getBlockState(spores.above())
                                .isAir());
        for (int colour : context.computeOnClient(client -> colours(client, garden))) {
            if ((colour & 0xFFFFFF) != 0xFFFFFF) {
                faults.add("a Garden shaft's columns are tinted " + Integer.toHexString(colour));
                break;
            }
        }
        for (int colour : context.computeOnClient(client -> colours(client, spores))) {
            int green = (colour >> 8) & 0xFF;
            if (green < 0xF0 || ((colour >> 16) & 0xFF) > green * 0.8 || (colour & 0xFF) > green * 0.8) {
                faults.add("a Spore Fields shaft's columns are tinted " + Integer.toHexString(colour));
                break;
            }
        }
    }

    private static List<Integer> colours(Minecraft client, BlockPos pos) {
        var level = ClientLight.clientLevel(client);
        return ColumnarScene.colours(client, level, pos, level.getBlockState(pos));
    }

    /** A floor and a roof show their columns' flanks down the grooves, not only their flat ends over a dark body. */
    private static void floorsAndRoofsShowColumns(
            ClientGameTestContext context, TestServerContext server, BlockPos corner, List<String> faults) {
        for (Block rock : List.of(LayerBlocks.BASALT_CORE, LayerBlocks.COLUMNAR_BASALT)) {
            List<BlockPos> middles = server.computeOnServer(minecraftServer ->
                    ColumnarScene.floorAndRoof(TestLayers.level(minecraftServer, ColumnarScene.LAYER), corner, rock));
            ColumnarScene.look(context, server, ColumnarScene.eye(corner, 0), ColumnarScene.target(corner, 0));
            for (BlockPos middle : middles) {
                int flanks =
                        context.computeOnClient(client -> flanks(client, middle).size());
                String what = (middle == middles.getFirst() ? "floor" : "roof") + " of " + rock;
                LOGGER.info("[columnar] {}: {} flanks of a column", what, flanks);
                if (flanks < SIX_SIDES - 2) {
                    faults.add("a " + what + " shows " + flanks + " slanted flanks of its columns");
                }
            }
        }
    }

    private static List<Vec3> flanks(Minecraft client, BlockPos pos) {
        var level = ClientLight.clientLevel(client);
        return ColumnarScene.flanks(client, level, pos, level.getBlockState(pos));
    }

    private static int faces(Minecraft client, BlockPos pos) {
        var level = ClientLight.clientLevel(client);
        return ColumnarScene.facesAt(client, level, pos, level.getBlockState(pos));
    }

    /** A wall with one block out shows the backdrop, so a wall that shows none is closed and not merely dark. */
    private static void control(ClientGameTestContext context, TestServerContext server, BlockPos corner) {
        server.runOnServer(minecraftServer -> {
            var level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            ColumnarScene.wall(level, corner, Wall.COLUMNS_ONE_DEEP, false);
            ColumnarScene.fill(level, corner.offset(4, 3, 7), corner.offset(4, 3, 7), Blocks.AIR);
        });
        ColumnarScene.look(context, server, ColumnarScene.eye(corner, 0), ColumnarScene.target(corner, 0));
        int seen = magenta(context.takeScreenshot("columnar-control"));
        ClientChecks.require(seen > 200, "a wall with a hole in it shows only " + seen + " pixels of the backdrop");
    }

    /** The pixels of the backdrop's colour: red and blue well over green, which no rock of the layer is. */
    private static int magenta(Path screenshot) {
        try (InputStream in = Files.newInputStream(screenshot);
                NativeImage image = NativeImage.read(in)) {
            int seen = 0;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int argb = image.getPixel(x, y);
                    int red = (argb >> 16) & 0xFF;
                    int green = (argb >> 8) & 0xFF;
                    int blue = argb & 0xFF;
                    if (red > 30 && red > green * 1.7 && blue > green * 1.7) {
                        seen++;
                    }
                }
            }
            return seen;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
