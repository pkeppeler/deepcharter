package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.scanner.ExploredViewScreen;
import io.github.pkeppeler.deepcharter.client.scanner.ScannerViewKeys;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.ore.FindKind;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FindBlocks;
import io.github.pkeppeler.deepcharter.test.support.MineTour;
import io.github.pkeppeler.deepcharter.test.support.MineTour.Leg;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Evidence scenario "explored-map" for #2264: a pod is led along a route on a real seed (three shafts, side tunnels, a
 * natural cave and the crossing into layer 2), the map records it in play, and each view of it is shot. The pod is
 * placed a step at a time and its bore cleared round it, as digging the route would take an hour.
 */
public class ExploredMapScenario extends EvidenceScenario {
    private static final Logger LOGGER = LoggerFactory.getLogger(ExploredMapScenario.class);
    private static final String SEED = "deepcharter-design-tour";
    /** The first shaft, away from the colony. */
    private static final int X = 400;

    private static final int Z = 400;
    /** The second shaft: to the east, and this far north of the first. */
    private static final int EAST = 30;

    private static final int NORTH = 24;
    /** The third, to the west farther off, in the first one's plane. */
    private static final int WEST = 90;

    /** The lowest row lava is looked for on, in layer 2 under the crossing, and how many rows over it. */
    private static final int LAVA_LOWEST = -330;

    private static final int LAVA_ROWS = 160;
    private static final int SHORT_OF_LAVA = 6;
    private static final int WALK_SEARCH = 20_000;
    private static final int LAMP_EVERY = 6;
    private static final int WALK_REACH = 30;
    private static final int PAN_FRAMES = 90;
    /** Half the side of the cube a cave is looked for in, round a place on the route. */
    private static final int CAVE_SEARCH = 40;

    @Override
    protected String name() {
        return "explored-map";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (MineTour tour = new MineTour();
                TestSingleplayerContext singleplayer = context.worldBuilder()
                        .setUseConsistentSettings(false)
                        .adjustSettings(state -> state.setSeed(SEED))
                        .create()) {
            awaitWorld(context);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.CREATIVE);
                player.teleportTo(server.overworld(), X + 0.5, SKY_SLAB_Y, Z + 0.5, Set.of(), 0f, 0f, true);
            });
            ClientWait.arrived(context, singleplayer.getServer());
            int ground = singleplayer
                    .getServer()
                    .computeOnServer(server -> MineTour.board(
                            server.overworld(),
                            server.getPlayerList().getPlayers().getFirst(),
                            X,
                            Z,
                            ScannerPods.mapParts(false)));
            // The first shaft, with a side tunnel each way, into layer 2.
            tour.go(
                    context,
                    singleplayer,
                    List.of(
                            new Leg(X, ground, Z, 1),
                            new Leg(X, -30, Z, 1),
                            new Leg(X + 30, -30, Z, 1),
                            new Leg(X, -30, Z, 1),
                            new Leg(X, -83, Z, 1),
                            new Leg(X, -110, Z, 1),
                            new Leg(X - 35, -110, Z, 1),
                            new Leg(X, -110, Z, 1),
                            new Leg(X, -180, Z, 2)));
            BlockPos cave = singleplayer.getServer().computeOnServer(server -> cave(server.overworld()));
            LOGGER.info("explored-map: the cave is at {}", cave);
            tour.go(
                    context,
                    singleplayer,
                    List.of(
                            new Leg(X, cave.getY(), Z, 2),
                            new Leg(cave.getX(), cave.getY(), Z, 2),
                            new Leg(cave.getX(), cave.getY(), cave.getZ(), 2)));
            context.waitTicks(20);
            walkTheCave(context, singleplayer, cave);
            tour.go(
                    context,
                    singleplayer,
                    List.of(
                            new Leg(cave.getX(), cave.getY(), Z, 2),
                            new Leg(X, cave.getY(), Z, 2),
                            new Leg(X, -278, Z, 2),
                            new Leg(X, -330, Z, 2),
                            new Leg(X, -330, Z + 28, 2),
                            Leg.head(X, -330, Z)));
            BlockPos lava = singleplayer.getServer().computeOnServer(server -> lava(server.overworld()));
            LOGGER.info("explored-map: the lava is at {}", lava);
            if (lava.equals(BlockPos.ZERO)) {
                throw new AssertionError("no lava near the first shaft");
            }
            int beside = lava.getX() + (lava.getX() > X ? -SHORT_OF_LAVA : SHORT_OF_LAVA);
            tour.go(
                    context,
                    singleplayer,
                    List.of(
                            Leg.head(X, lava.getY(), Z),
                            new Leg(X, lava.getY(), lava.getZ(), 2),
                            new Leg(beside, lava.getY(), lava.getZ(), 2),
                            // The second, to the side and further back.
                            Leg.head(X + EAST, ground, Z - NORTH),
                            new Leg(X + EAST, -83, Z - NORTH, 2),
                            new Leg(X + EAST, -190, Z - NORTH, 2),
                            new Leg(X + EAST + 30, -190, Z - NORTH, 2),
                            new Leg(X + EAST, -190, Z - NORTH, 2),
                            // The third, to the west.
                            Leg.head(X - WEST, ground, Z),
                            new Leg(X - WEST, -83, Z, 2),
                            new Leg(X - WEST, -140, Z, 2),
                            // One beside the first, its near wall 3 blocks north of the first one's middle.
                            Leg.head(X + 7, -100, Z - 4),
                            new Leg(X + 7, -128, Z - 4, 2),
                            Leg.head(X, -110, Z)));
            context.waitTicks(20);
            pictures(context, cave, lava);
            oneSideViewAndAFind(context, singleplayer.getServer());
        }
    }

    /** The middle of the roomiest natural hollow near the first shaft's foot in layer 1. */
    private static BlockPos cave(ServerLevel level) {
        BlockPos best = BlockPos.ZERO;
        int most = 0;
        for (int x = X - CAVE_SEARCH; x <= X + CAVE_SEARCH; x += 4) {
            for (int z = Z - CAVE_SEARCH; z <= Z + CAVE_SEARCH; z += 4) {
                for (int y = -235; y <= -150; y += 4) {
                    int open = 0;
                    for (BlockPos pos : BlockPos.betweenClosed(x - 4, y - 3, z - 4, x + 4, y + 3, z + 4)) {
                        open += level.getBlockState(pos).isAir() ? 1 : 0;
                    }
                    boolean byShaft = Math.abs(x - X) < 10 && Math.abs(z - Z) < 10;
                    if (open > most && !byShaft) {
                        most = open;
                        best = new BlockPos(x, y, z);
                    }
                }
            }
        }
        if (most == 0) {
            throw new AssertionError("no cave near the first shaft");
        }
        return best;
    }

    /** The lava nearest the first shaft's foot, on its level or a little above, that the pod can stop short of. */
    private static BlockPos lava(ServerLevel level) {
        BlockPos foot = new BlockPos(X, LAVA_LOWEST, Z);
        return BlockPos.betweenClosedStream(
                        foot.offset(-CAVE_SEARCH, 0, -CAVE_SEARCH), foot.offset(CAVE_SEARCH, LAVA_ROWS, CAVE_SEARCH))
                .filter(pos -> Math.abs(pos.getX() - X) > SHORT_OF_LAVA + 2
                        && level.getFluidState(pos).is(FluidTags.LAVA))
                .map(BlockPos::immutable)
                .min(Comparator.comparingInt(pos -> Math.abs(pos.getX() - X) + Math.abs(pos.getZ() - Z)))
                .orElse(BlockPos.ZERO);
    }

    /** The way on foot from {@code from} to the farthest place its open space leads to, block by block. */
    private static List<BlockPos> walk(ServerLevel level, BlockPos from) {
        Map<BlockPos, BlockPos> cameFrom = new HashMap<>();
        ArrayDeque<BlockPos> open = new ArrayDeque<>(List.of(from));
        cameFrom.put(from, from);
        BlockPos farthest = from;
        while (!open.isEmpty() && cameFrom.size() < WALK_SEARCH) {
            BlockPos at = open.poll();
            farthest = at.distSqr(from) > farthest.distSqr(from) ? at : farthest;
            for (Direction way : Direction.values()) {
                BlockPos next = at.relative(way);
                // Into the cave, not back up the tunnel the pod came by.
                if (next.getZ() >= from.getZ() - 2
                        && next.closerThan(from, WALK_REACH)
                        && level.getBlockState(next).isAir()
                        && level.getBlockState(next.above()).isAir()
                        && !cameFrom.containsKey(next)) {
                    cameFrom.put(next, at);
                    open.add(next);
                }
            }
        }
        List<BlockPos> path = new ArrayList<>();
        for (BlockPos at = farthest; !at.equals(from); at = Objects.requireNonNull(cameFrom.get(at), "a step back")) {
            path.add(at);
        }
        return path.reversed();
    }

    /** Gets the player out of the pod, along the cave on foot, and back in. */
    private static void walkTheCave(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, BlockPos cave) {
        List<BlockPos> path = singleplayer.getServer().computeOnServer(server -> walk(server.overworld(), cave));
        LOGGER.info("explored-map: {} blocks on foot, to {}", path.size(), path.isEmpty() ? cave : path.getLast());
        PodEntity pod = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity ridden = TestEntities.vehicle(player, PodEntity.class);
            player.stopRiding();
            return ridden;
        });
        for (BlockPos at : path) {
            boolean light = path.indexOf(at) % LAMP_EVERY == 0;
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                if (light) {
                    // The light of a lamp put down: what is dark stays off the map.
                    player.level().setBlock(at, Blocks.LIGHT.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            });
            context.waitTicks(2);
        }
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            // arrived-ok: the pod waits where the player set out, in chunks they have held all along
            player.teleportTo(pod.getX(), pod.getY(), pod.getZ());
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player could not get back in");
            }
        });
        context.waitTicks(5);
    }

    private void pictures(ClientGameTestContext context, BlockPos cave, BlockPos lava) {
        context.getInput().resizeWindow(1280, 720);
        context.waitTicks(5);
        openMap(context);
        shot(context, "00-loading", 0, screen -> {});
        shot(context, "01-as-it-opens", 60, screen -> {});
        BlockPos middle = new BlockPos(X, -110, Z);
        shot(context, "02-west-east", 5, screen -> {
            screen.moveTo(middle);
            screen.zoomTo(4);
        });
        shot(context, "03-west-east-close", 5, screen -> screen.zoomTo(8));
        shot(context, "04-crosshair-on-the-second-shaft", 5, screen -> {
            screen.zoomTo(4);
            screen.moveTo(new BlockPos(X + EAST, -110, Z - NORTH));
        });
        shot(context, "05-north-south", 5, screen -> {
            screen.moveTo(middle);
            screen.enlarge(2);
        });
        shot(context, "06-above-all-depths", 5, screen -> {
            screen.enlarge(3);
            screen.zoomTo(6);
        });
        shot(context, "07-above-this-level", 5, screen -> {
            screen.showAllDepths(false);
            screen.moveTo(cave);
        });
        shot(context, "08-cave-walked-on-foot", 5, screen -> {
            screen.showAllDepths(true);
            screen.enlarge(2);
            screen.moveTo(cave);
            screen.zoomTo(8);
        });
        shot(context, "09-layer-crossing", 5, screen -> {
            screen.enlarge(1);
            screen.moveTo(new BlockPos(X, -256, Z));
            screen.zoomTo(6);
        });
        shot(context, "10-lava", 5, screen -> {
            screen.moveTo(lava);
            screen.zoomTo(8);
        });
        shot(context, "11-farthest-zoom", 5, screen -> {
            screen.moveTo(middle);
            screen.zoomTo(0);
        });
        shot(context, "15-a-shaft-beside-the-scan", 5, screen -> screen.zoomTo(8));
        context.getInput().resizeWindow(640, 480);
        shot(context, "12-small-window", 5, screen -> screen.zoomTo(4));
        shot(context, "16-small-window-from-above", 5, screen -> screen.enlarge(3));
        context.runOnClient(client -> screen(client.gui.screen()).enlarge(1));
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(5);
        context.runOnClient(client -> screen(client.gui.screen()).moveTo(middle));
        // The recording: the first shaft from the surface down to its foot in layer 2.
        for (int i = 0; i <= PAN_FRAMES; i++) {
            double y = 60 - (60 + 330) * (double) i / PAN_FRAMES;
            context.runOnClient(client -> screen(client.gui.screen()).look(X + 0.5, y, Z + 0.5));
            context.waitTick();
            frame(context);
        }
        closeMap(context);
    }

    /** In a Prospector with a tier 3 scanner: the view with Map memory alone, then a named find under the pointer. */
    private void oneSideViewAndAFind(ClientGameTestContext context, TestServerContext server) {
        BlockPos find = server.computeOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            PodEntity mole = TestEntities.vehicle(player, PodEntity.class);
            PodEntity prospector = TestEntities.create(PodRegistry.PROSPECTOR, player.level());
            prospector.setPos(mole.position());
            prospector.setYRot(Direction.EAST.toYRot());
            prospector.setNoGravity(true);
            prospector.setFuel(100f);
            player.stopRiding();
            mole.discard();
            player.level().addFreshEntity(prospector); // arrived-ok: it takes the place of the pod the player rode
            ScannerPods.fit(minecraftServer, player, prospector, 3);
            ScannerPods.fit(minecraftServer, player, prospector, ComponentTrack.MAP_MEMORY, 1);
            if (!player.startRiding(prospector)) {
                throw new AssertionError("the player could not mount the Prospector");
            }
            BlockPos at = prospector.blockPosition().offset(6, -2, 0);
            player.level()
                    .setBlockAndUpdate(
                            at, FindBlocks.of(FindKind.FOSSILS).in(LayerBlocks.GREEN_SHALE.defaultBlockState()));
            return at;
        });
        context.getInput().resizeWindow(1280, 720);
        context.waitTicks(40);
        openMap(context);
        shot(context, "13-map-memory-alone", 20, screen -> screen.zoomTo(6));
        closeMap(context);
        server.runOnServer(minecraftServer -> {
            ServerPlayer player = minecraftServer.getPlayerList().getPlayers().getFirst();
            if (player.getVehicle() instanceof PodEntity pod) {
                ScannerPods.fit(minecraftServer, player, pod, ComponentTrack.MAP_ABOVE, 1);
            }
        });
        context.waitTicks(20);
        openMap(context);
        context.runOnClient(client -> {
            ExploredViewScreen screen = screen(client.gui.screen());
            screen.zoomTo(9);
            screen.look(find.getX() + 0.5, find.getY() + 0.5, find.getZ() + 0.5);
        });
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        int[] middle =
                context.computeOnClient(client -> screen(client.gui.screen()).middle());
        context.getInput().setCursorPos((middle[0] + 0.5) * scale, (middle[1] + 0.5) * scale);
        shot(context, "14-a-find-under-the-pointer", 10, screen -> {});
        closeMap(context);
    }

    private static void openMap(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the explored map open", client -> client.gui.screen() instanceof ExploredViewScreen);
    }

    private static void closeMap(ClientGameTestContext context) {
        context.getInput().pressKey(ScannerViewKeys.OPEN);
        ClientWait.until(context, "the explored map closed", client -> client.gui.screen() == null);
    }

    private void shot(ClientGameTestContext context, String name, int ticks, Consumer<ExploredViewScreen> change) {
        context.runOnClient(client -> change.accept(screen(client.gui.screen())));
        context.waitTicks(ticks);
        LOGGER.info(
                "explored-map: {}: {}",
                name,
                context.computeOnClient(client -> screen(client.gui.screen()).state()));
        // Larger than an evidence frame: the user judges the map at the size it is played at.
        int[] window = context.computeOnClient(client ->
                new int[] {client.getWindow().getWidth(), client.getWindow().getHeight()});
        context.takeScreenshot(
                TestScreenshotOptions.of(name)
                .disableCounterPrefix() // tools/readme-tour.sh finds a still by its name
                .withSize(window[0], window[1])
                .withDestinationDir(screenshotsDir()));
    }

    private static ExploredViewScreen screen(@Nullable Screen screen) {
        if (screen instanceof ExploredViewScreen explored) {
            return explored;
        }
        throw new AssertionError("the explored map is not open: " + screen);
    }
}
