package io.github.pkeppeler.deepcharter.test;

import com.mojang.blaze3d.platform.NativeImage;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.RockTint;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientLight;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene.Pair;
import io.github.pkeppeler.deepcharter.test.support.ColumnarScene.Wall;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.util.ARGB;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client GameTest for #504: nothing shows through layer 3's rock. A wall of it stands across a room whose far side is
 * lit magenta, and no pixel of that colour may reach the camera, straight on or along the wall: generated columns one
 * and two blocks thick, the core a drill leaves between two shafts, blocks that meet only along an edge, and columns
 * beside ore and a placed block, and rock behind still and flowing lava and behind glass, dry, flooded, and by
 * ambient light. The wall with a block taken out is the control. A floor, a roof and the core a shaft lays open show
 * columns that run on from block to block, one inside the rock draws nothing, and one beside buried lava draws its
 * cube's face. The core and the generated lining have one colour in each zone (#2485), and beside slabs, stairs and
 * other partial blocks the core shows no more of what is behind them than the lining does (#2494). A pillar one block
 * across shows nothing at its joints (#2510).
 */
public class ColumnarSurfacesClientTest implements FabricClientGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ColumnarSurfacesClientTest.class);
    private static final int VIEWS = 3;
    private static final String FLOODED = "-flooded";
    /** The faces of a plain cube seen from one side. */
    private static final int CUBE_FACE = 1;
    /** The sides of a column; two of them lie along an axis and four are slanted. */
    private static final int SIX_SIDES = 6;
    /** The least red of a pixel that counts as the lit backdrop's. */
    private static final int LIT = 30;
    /**
     * The same in the lining's still, which the core's is held against: lower, since a torch's light flickers by a step
     * from one still to the next and would tip a pixel at the limit over it in one of them alone.
     */
    private static final int LIT_IN_REFERENCE = 20;
    /** The same round a pillar, where a dim corner of the backdrop must not read as something in front of it. */
    private static final int DIM_LIT = 20;
    /** Blocks from the pillar's middle to its camera, level and then up or down. */
    private static final double PILLAR_AWAY = 1.4;

    private static final double PILLAR_RISE = 1.1;
    /** Screen columns to each side that must be closed too: more than one drum of a column stands out past another. */
    private static final int EDGE = 16;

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
            // No particles: a torch's flame and smoke cover other pixels of the backdrop in every still.
            ClientChecks.withHudHidden(context, ParticleStatus.MINIMAL, () -> {
                List<String> faults = new ArrayList<>();
                server.runCommand("tick freeze"); // the lava stays as it is laid
                for (Wall wall : Wall.values()) {
                    leaks(context, server, corner, wall, "", faults);
                }
                server.runCommand("tick unfreeze");
                nothingShowsThroughPartialBlocks(context, server, corner, faults);
                leaks(context, server, corner, Wall.MIXED, FLOODED, faults);
                server.runCommand("effect give @a minecraft:night_vision infinite 0 true");
                leaks(context, server, corner, Wall.COLUMNS_ONE_DEEP, "-night-vision", faults);
                control(context, server, corner);
                shaftShowsColumns(context, server, corner, faults);
                floorsAndRoofsShowColumns(context, server, corner, faults);
                rockHasItsZonesColour(context, server, corner, faults);
                closesItsNeighbours(context, corner.offset(4, 3, 3), faults);
                pillarShowsNoBackdropAtItsJoints(context, server, corner, faults);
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
            stand(context, server, corner, view);
            String name = "columnar-" + wall.name().toLowerCase(Locale.ROOT) + how + "-" + view;
            int seen = magenta(context.takeScreenshot(name), LIT).seen().cardinality();
            LOGGER.info("[columnar] {}: {} pixels of the backdrop", name, seen);
            if (seen > 0) {
                faults.add(name + " shows " + seen + " pixels of what is behind the wall");
            }
        }
    }

    /** Puts the camera at a wall's still {@code view}; the first waits for the wall just laid to reach the client. */
    private static void stand(ClientGameTestContext context, TestServerContext server, BlockPos corner, int view) {
        Vec3 eye = ColumnarScene.eye(corner, view);
        Vec3 target = ColumnarScene.target(corner, view);
        if (view == 0) {
            ColumnarScene.look(context, server, eye, target);
        } else {
            ColumnarScene.turn(context, server, eye, target);
        }
    }

    /**
     * A pillar one block across has no rock behind the sides of its columns, so a slit at a joint shows what is beyond
     * it (#2510): a column with a cross-joint and one without, looked at from all round, level, from above and below.
     */
    private static void pillarShowsNoBackdropAtItsJoints(
            ClientGameTestContext context, TestServerContext server, BlockPos corner, List<String> faults) {
        pillar(context, server, corner, LayerBlocks.BASALT_CORE, true, "core-jointed", faults);
        pillar(context, server, corner, LayerBlocks.BASALT_CORE, false, "core", faults);
        pillar(context, server, corner, LayerBlocks.COLUMNAR_BASALT, true, "lining-jointed", faults);
    }

    private static void pillar(
            ClientGameTestContext context,
            TestServerContext server,
            BlockPos corner,
            Block rock,
            boolean jointed,
            String name,
            List<String> faults) {
        BlockPos foot = context.computeOnClient(client -> ColumnarScene.pillar(client, corner, rock, jointed));
        server.runOnServer(minecraftServer ->
                ColumnarScene.pillarRoom(TestLayers.level(minecraftServer, ColumnarScene.LAYER), corner, foot, rock));
        pillarViews(context, server, Vec3.atBottomCenterOf(foot.above(2)), name, faults);
    }

    private static void pillarViews(
            ClientGameTestContext context, TestServerContext server, Vec3 joint, String name, List<String> faults) {
        boolean laid = false;
        for (int turn = 45; turn < 360; turn += 90) {
            for (int up = -1; up <= 1; up++) {
                double angle = Math.toRadians(turn);
                Vec3 eye = joint.add(PILLAR_AWAY * Math.sin(angle), up * PILLAR_RISE, -PILLAR_AWAY * Math.cos(angle));
                if (laid) {
                    ColumnarScene.turn(context, server, eye, joint);
                } else {
                    ColumnarScene.look(context, server, eye, joint);
                    laid = true;
                }
                String still = "columnar-pillar-" + name + "-" + turn + (up == 0 ? "" : up > 0 ? "-above" : "-below");
                int seen = enclosed(magenta(context.takeScreenshot(still), DIM_LIT));
                if (seen > 0) {
                    LOGGER.info("[columnar] {}: {} pixels of the backdrop inside the pillar", still, seen);
                    faults.add(still + " shows " + seen + " pixels of the backdrop through the pillar");
                }
            }
        }
    }

    /**
     * The backdrop's pixels with something else both over and under them in their own column of the screen and in the
     * columns {@link #EDGE} to each side: a hole in a pillar, not the backdrop round it.
     */
    private static int enclosed(Screen backdrop) {
        int[] top = new int[backdrop.width()];
        int[] bottom = new int[backdrop.width()];
        for (int x = 0; x < backdrop.width(); x++) {
            top[x] = backdrop.height();
            bottom[x] = -1;
            for (int y = 0; y < backdrop.height(); y++) {
                if (!backdrop.seen().get(y * backdrop.width() + x)) {
                    top[x] = Math.min(top[x], y);
                    bottom[x] = y;
                }
            }
        }
        return (int) backdrop.seen().stream()
                .filter(at -> {
                    int x = at % backdrop.width();
                    int y = at / backdrop.width();
                    if (x < EDGE || x >= backdrop.width() - EDGE) {
                        return false;
                    }
                    for (int column = x - EDGE; column <= x + EDGE; column += EDGE) {
                        if (y <= top[column] || y >= bottom[column]) {
                            return false;
                        }
                    }
                    return true;
                })
                .count();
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
        int open = context.computeOnClient(client -> ColumnarScene.facesAt(client, middle));
        int buried = context.computeOnClient(client -> ColumnarScene.facesAt(client, middle.offset(-1, 0, 1)));
        int byLava = context.computeOnClient(client -> ColumnarScene.facesAt(client, middle.offset(0, 0, 1)));
        LOGGER.info(
                "[columnar] core open to a shaft: {} faces, core inside the rock: {}, by buried lava: {}",
                open,
                buried,
                byLava);
        List<Vec3> flanks = context.computeOnClient(client -> ColumnarScene.flanks(client, middle));
        if (flanks.isEmpty()) {
            faults.add("the core a shaft lays open shows no column's flank (" + open + " faces)");
        }
        for (int up = -1; up <= 1; up += 2) {
            int row = up;
            if (!flanks.equals(context.computeOnClient(client -> ColumnarScene.flanks(client, middle.above(row))))) {
                faults.add("the column does not run on into the block " + (row > 0 ? "over" : "under") + " it");
            }
        }
        // The breaking overlay draws the block with nothing round it: its cracks must lie on the column shown.
        List<Vec3> alone =
                context.computeOnClient(client -> ColumnarScene.flanks(client, BlockAndTintGetter.EMPTY, middle));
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

    /**
     * A shaft's columns and the generated lining beside them have one colour in every zone: none of their own in the
     * Garden, green over red and blue in the Spore Fields, and red over blue in the Quiet, whose grey is warmer than
     * the basalt.
     */
    private static void rockHasItsZonesColour(
            ClientGameTestContext context, TestServerContext server, BlockPos corner, List<String> faults) {
        for (int zone = ColumnarScene.GARDEN; zone <= ColumnarScene.QUIET; zone++) {
            int in = zone;
            BlockPos core = server.computeOnServer(minecraftServer -> {
                var level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
                BlockPos at = corner.offset(4, 0, 4).atY(ColumnarScene.middleRow(level, in) + 2);
                ColumnarScene.fill(level, at.offset(-1, -1, -1), at.offset(2, 1, 1), Blocks.AIR);
                ColumnarScene.fill(level, at, at, LayerBlocks.BASALT_CORE);
                ColumnarScene.fill(level, at.east(), at.east(), LayerBlocks.COLUMNAR_BASALT);
                return at;
            });
            ClientWait.until(context, "the rock of zone " + zone + " on the client", client -> {
                var level = ClientLight.clientLevel(client);
                return level.getBlockState(core).is(LayerBlocks.BASALT_CORE)
                        && level.getBlockState(core.east()).is(LayerBlocks.COLUMNAR_BASALT)
                        && level.getBlockState(core.above()).isAir();
            });
            Set<Integer> dug = Set.copyOf(context.computeOnClient(client -> ColumnarScene.colours(client, core)));
            Set<Integer> lined =
                    Set.copyOf(context.computeOnClient(client -> ColumnarScene.colours(client, core.east())));
            LOGGER.info("[columnar] zone {}: dug rock {}, lining {}", zone, hex(dug), hex(lined));
            if (dug.size() != 1 || !dug.equals(lined)) {
                faults.add("in zone " + zone + " dug rock is tinted " + hex(dug) + " and the lining beside it "
                        + hex(lined));
            }
            int bits = context.computeOnClient(client -> {
                BlockState lining = LayerBlocks.COLUMNAR_BASALT.defaultBlockState();
                BlockTintSource tint = client.getBlockColors().getTintSource(lining, 0);
                return tint == null ? 0 : tint.colorInWorld(lining, ClientLight.clientLevel(client), core.east());
            });
            if (bits != ARGB.opaque(RockTint.columnCast(core.getY()))) {
                faults.add("the bits that fly off zone " + zone + "'s lining are tinted " + Integer.toHexString(bits));
            }
            for (int colour : dug) {
                int red = (colour >> 16) & 0xFF;
                int green = (colour >> 8) & 0xFF;
                int blue = colour & 0xFF;
                boolean right = switch (zone) {
                    case ColumnarScene.GARDEN -> (colour & 0xFFFFFF) == 0xFFFFFF;
                    case ColumnarScene.SPORE_FIELDS -> green >= 0xF0 && red < green * 0.8 && blue < green * 0.8;
                    default -> red >= 0xF0 && green < red && blue < green;
                };
                if (!right) {
                    faults.add("zone " + zone + "'s columns are tinted " + Integer.toHexString(colour));
                }
            }
        }
    }

    private static List<String> hex(Set<Integer> colours) {
        return colours.stream().map(Integer::toHexString).sorted().toList();
    }

    /**
     * A block that leaves part of its cell open leaves out the face it has against the core, a full cube to it, and the
     * core closes it: at each side of the core, the same faces, in the neighbour's own tint and light (#2494). The
     * lining hides nothing, so its neighbour draws its own and the lining none.
     */
    private static void closesItsNeighbours(ClientGameTestContext context, BlockPos at, List<String> faults) {
        int leftOut = context.computeOnClient(client -> {
            int faces = 0;
            int darkest = Integer.MAX_VALUE;
            for (BlockState beside : ColumnarScene.partials()) {
                for (Direction side : Direction.values()) {
                    for (Block rock : List.of(LayerBlocks.BASALT_CORE, LayerBlocks.COLUMNAR_BASALT)) {
                        Pair pair = new Pair(at, rock.defaultBlockState(), beside, side);
                        List<String> missing = pair.leftOut(client);
                        List<String> closed = pair.closed(client);
                        faces += missing.size();
                        darkest = Math.min(darkest, LightCoordsUtil.block(pair.light(client)));
                        if (!missing.equals(closed)) {
                            faults.add(rock + " with " + beside + " at its " + side + " draws " + closed
                                    + " for the faces left out there, " + missing);
                        }
                    }
                }
            }
            if (darkest == 0) {
                faults.add("the cells round the core are dark, so its faces' light was not checked");
            }
            return faces;
        });
        LOGGER.info("[columnar] partial blocks leave out {} faces against a core", leftOut);
        ClientChecks.require(leftOut > 0, "no neighbour of a core leaves out a face, so nothing was checked");
    }

    /** Beside slabs, stairs and other partial blocks a core shows no more of the backdrop than the lining does. */
    private static void nothingShowsThroughPartialBlocks(
            ClientGameTestContext context, TestServerContext server, BlockPos corner, List<String> faults) {
        List<BitSet> lined =
                partialsWall(context, server, corner, LayerBlocks.COLUMNAR_BASALT, "lining", LIT_IN_REFERENCE);
        List<BitSet> core = partialsWall(context, server, corner, LayerBlocks.BASALT_CORE, "core", LIT);
        for (int view = 0; view < VIEWS; view++) {
            BitSet through = (BitSet) core.get(view).clone();
            through.andNot(lined.get(view));
            LOGGER.info(
                    "[columnar] partial blocks, view {}: {} pixels of the backdrop by the lining, {} more by the core",
                    view,
                    lined.get(view).cardinality(),
                    through.cardinality());
            if (!through.isEmpty()) {
                faults.add("partial blocks beside the core show " + through.cardinality()
                        + " pixels of the backdrop in view " + view + " that they do not beside the lining");
            }
        }
    }

    private static List<BitSet> partialsWall(
            ClientGameTestContext context,
            TestServerContext server,
            BlockPos corner,
            Block rock,
            String name,
            int least) {
        server.runOnServer(minecraftServer ->
                ColumnarScene.partialsWall(TestLayers.level(minecraftServer, ColumnarScene.LAYER), corner, rock));
        List<BitSet> seen = new ArrayList<>();
        for (int view = 0; view < VIEWS; view++) {
            stand(context, server, corner, view);
            seen.add(magenta(context.takeScreenshot("columnar-partials-" + name + "-" + view), least)
                    .seen());
        }
        return seen;
    }

    /** A floor and a roof show their columns' flanks down the grooves, not only their flat ends over a dark body. */
    private static void floorsAndRoofsShowColumns(
            ClientGameTestContext context, TestServerContext server, BlockPos corner, List<String> faults) {
        for (Block rock : List.of(LayerBlocks.BASALT_CORE, LayerBlocks.COLUMNAR_BASALT)) {
            List<BlockPos> middles = server.computeOnServer(minecraftServer ->
                    ColumnarScene.floorAndRoof(TestLayers.level(minecraftServer, ColumnarScene.LAYER), corner, rock));
            ColumnarScene.look(context, server, ColumnarScene.eye(corner, 0), ColumnarScene.target(corner, 0));
            for (BlockPos middle : middles) {
                int flanks = context.computeOnClient(
                        client -> ColumnarScene.flanks(client, middle).size());
                String what = (middle == middles.getFirst() ? "floor" : "roof") + " of " + rock;
                LOGGER.info("[columnar] {}: {} flanks of a column", what, flanks);
                if (flanks < SIX_SIDES - 2) {
                    faults.add("a " + what + " shows " + flanks + " slanted flanks of its columns");
                }
            }
        }
    }

    /** A wall with one block out shows the backdrop, so a wall that shows none is closed and not merely dark. */
    private static void control(ClientGameTestContext context, TestServerContext server, BlockPos corner) {
        server.runOnServer(minecraftServer -> {
            var level = TestLayers.level(minecraftServer, ColumnarScene.LAYER);
            ColumnarScene.wall(level, corner, Wall.COLUMNS_ONE_DEEP, false);
            ColumnarScene.fill(level, corner.offset(4, 3, 7), corner.offset(4, 3, 7), Blocks.AIR);
        });
        ColumnarScene.look(context, server, ColumnarScene.eye(corner, 0), ColumnarScene.target(corner, 0));
        int seen =
                magenta(context.takeScreenshot("columnar-control"), LIT).seen().cardinality();
        ClientChecks.require(seen > 200, "a wall with a hole in it shows only " + seen + " pixels of the backdrop");
    }

    /** A still's pixels of the backdrop's colour, row by row. */
    private record Screen(BitSet seen, int width, int height) {}

    /** The pixels of the backdrop's colour: red and blue well over green, which no rock of the layer is. */
    private static Screen magenta(Path screenshot, int least) {
        try (InputStream in = Files.newInputStream(screenshot);
                NativeImage image = NativeImage.read(in)) {
            BitSet seen = new BitSet();
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int argb = image.getPixel(x, y);
                    int red = (argb >> 16) & 0xFF;
                    int green = (argb >> 8) & 0xFF;
                    int blue = argb & 0xFF;
                    if (red > least && red > green * 1.7 && blue > green * 1.7) {
                        seen.set(y * image.getWidth() + x);
                    }
                }
            }
            return new Screen(seen, image.getWidth(), image.getHeight());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
