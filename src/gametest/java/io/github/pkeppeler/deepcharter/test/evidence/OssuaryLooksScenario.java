package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.layer.FixedPlace;
import io.github.pkeppeler.deepcharter.layer.FixedSites;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.WatchingEyeBlock;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CarvedPlace;
import io.github.pkeppeler.deepcharter.layer.gen.OldFurnacesFeature;
import io.github.pkeppeler.deepcharter.layer.gen.RibVaultsFeature;
import io.github.pkeppeler.deepcharter.layer.gen.WatchingWallFeature;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.pod.PodCoat;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientPacks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestPacks;
import io.github.pkeppeler.deepcharter.transmission.TransmissionTriggers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.StreamSupport;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "ossuary-looks" (#2813): the looks of layer 7 that the user picks from, in the world as it
 * generates. Each look shows the same three places by the same pod's lamp from the same camera and from the pod's cab:
 * a vault, the great furnace, and the Watching Wall with its eyes shut by the lamp and open in the dark. Look 1 is the
 * mod's own; 2 and 3 are test packs.
 */
public class OssuaryLooksScenario extends EvidenceScenario {
    /** Set to take look 1 alone, while the shots are being set up. */
    private static final String FIRST_ONLY = "DEEPCHARTER_OSSUARY_FIRST_LOOK";

    private static final int LAYER = 7;
    private static final int COLUMN = 1000;
    private static final double EYE = 1.62;
    private static final int RENDER_DISTANCE = 8;
    private static final int LAMP = 4;

    /** As far as the two great places reach, and no further: CI has two minutes to film them. */
    static final int PLACES_DISTANCE = 4;

    private static final int ENTRANCE = 22;

    /** The light of a pod's best lamp, as the pod in the picture has. */
    private static final int LAMP_LIGHT = 15;

    /**
     * Where the camera stands and what it looks at, where the pod stands and what it faces, and where the lamps of
     * other pods of a crew burn: bare lights of a lamp's strength.
     */
    private record Shot(Vec3 eye, Vec3 target, Vec3 pod, Vec3 facing, List<Vec3> others) {}

    @Override
    protected String name() {
        return "ossuary-looks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        inTheLayer(context, RENDER_DISTANCE, world -> {
            CharterId charter = ready(context, world);
            long seed = world.getServer()
                    .computeOnServer(server -> server.overworld().getSeed());
            warmUp(
                    context,
                    world,
                    RENDER_DISTANCE,
                    List.of(wall(seed), hearth(seed), furnace(great(world)), vault(seed)));
            look(context, world, charter, 1);
            for (int i = 0; i < 2 && System.getenv(FIRST_ONLY) == null; i++) {
                String pack = i == 0 ? TestPacks.OSSUARY_B : TestPacks.OSSUARY_C;
                ClientPacks.enable(context, pack);
                look(context, world, charter, i + 2);
                ClientPacks.disable(context, pack);
            }
        });
    }

    /** Runs {@code shots} in a fresh world, with nothing on the screen but the layer. */
    static void inTheLayer(ClientGameTestContext context, int renderDistance, Consumer<TestSingleplayerContext> shots) {
        ClientChecks.withHudHidden(context, () -> {
            try (TestSingleplayerContext world = context.worldBuilder()
                    .setUseConsistentSettings(false)
                    .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                    .create()) {
                ClientWait.until(context, "the world", client -> client.player != null && client.level != null);
                EvidenceWorld.pin(context, world);
                EvidencePins.lightFlickerOff = true;
                EvidencePins.vignetteHidden = true;
                EvidencePins.handsHidden = true;
                ClientChecks.withRenderDistance(context, renderDistance, () -> shots.accept(world));
            } finally {
                EvidencePins.reset();
            }
        });
    }

    /** Makes the ground of every shot first: the first look would else be shot before its far chunks are there. */
    private static void warmUp(
            ClientGameTestContext context, TestSingleplayerContext world, int renderDistance, List<Shot> shots) {
        for (Shot shot : shots) {
            world.getServer().runOnServer(server -> stand(server, shot.eye(), shot.target()));
            ClientWait.arrived(context, world.getServer());
            world.getServer().runOnServer(server -> {
                BlockPos middle = BlockPos.containing(shot.eye());
                for (int dx = -renderDistance; dx <= renderDistance; dx++) {
                    for (int dz = -renderDistance; dz <= renderDistance; dz++) {
                        TestLayers.level(server, LAYER).getChunk((middle.getX() >> 4) + dx, (middle.getZ() >> 4) + dz);
                    }
                }
            });
            // tick-wait: the chunks made just now are lit and sent over the next ticks
            context.waitTicks(100);
        }
    }

    private void look(ClientGameTestContext context, TestSingleplayerContext world, CharterId charter, int look) {
        long seed =
                world.getServer().computeOnServer(server -> server.overworld().getSeed());
        shoot(this, context, world, charter, vault(seed), "a-rib-vaults-look-" + look, true, true);
        shoot(this, context, world, charter, rib(seed), "a-rib-vaults-near-look-" + look, true, true);
        shoot(this, context, world, charter, furnace(great(world)), "b-old-furnaces-look-" + look, true, true);
        shoot(this, context, world, charter, hearth(seed), "b-old-furnaces-hearth-look-" + look, true, false);
        shoot(this, context, world, charter, wall(seed), "c-watching-wall-look-" + look + "-shut", true, true);
        shoot(this, context, world, charter, wall(seed), "c-watching-wall-look-" + look + "-open", false, true);
        // The client waits at the wall already, so its chunks are there to be searched.
        Shot lids = world.getServer().computeOnServer(server -> lids(TestLayers.level(server, LAYER)));
        shoot(this, context, world, charter, lids, "c-watching-wall-lids-look-" + look, true, false);
    }

    private static CharterId ready(ClientGameTestContext context, TestSingleplayerContext world) {
        CharterId charter = world.getServer().computeOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.CREATIVE);
            player.getInventory().clearContent();
            player.setPermanentlyInvulnerable(true);
            Charters.found(server, player.getUUID(), "Ossuary Looks Co.");
            CharterId founded = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            // The messages of the layers above are past for a crew this deep.
            TransmissionTriggers.passTo(server, founded, LAYER, Zones.count(LAYER) - 1, true, List.of());
            return founded;
        });
        context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
        return charter;
    }

    /**
     * The two great places by the pod's own lamp, from outside and from the cab, and the great figure from the cab as a
     * pod comes into its hall ({@link OssuaryPlacesScenario}).
     */
    // seats-pod: no rock is carved for these shots, and each waits for the world drawn again after boarding
    static void places(EvidenceScenario by, ClientGameTestContext context, TestSingleplayerContext world) {
        CharterId charter = ready(context, world);
        long seed =
                world.getServer().computeOnServer(server -> server.overworld().getSeed());
        warmUp(context, world, PLACES_DISTANCE, List.of(furnace(great(world)), vault(seed)));
        shoot(by, context, world, charter, vault(seed), "rib-vaults", true, true);
        shoot(by, context, world, charter, furnace(great(world)), "great-furnace", true, true);
        shoot(by, context, world, charter, entrance(great(world)), "great-furnace-entrance", true, true);
    }

    /** The pod at the hall's far side, {@value #ENTRANCE} blocks before the middle, where it looks at the figure. */
    private static Shot entrance(BlockPos great) {
        CarvedPlace place = new CarvedPlace(great, Direction.EAST);
        return new Shot(
                at(place, ENTRANCE + 2, 13, 5),
                at(place, -14, 11, 0),
                at(place, ENTRANCE - 3, 8, 0),
                at(place, -16, 13, 0),
                List.of());
    }

    /** Down the length of a vault, by the pod's own lamp alone. */
    private static Shot vault(long seed) {
        CarvedPlace place = RibVaultsFeature.at(seed, COLUMN, COLUMN);
        return new Shot(
                at(place, -27, 8, 2), at(place, 4, 17, -1), at(place, -11, 7, -13), at(place, 20, 8, -14), List.of());
    }

    /** One rib from near by. */
    private static Shot rib(long seed) {
        CarvedPlace place = RibVaultsFeature.at(seed, COLUMN, COLUMN);
        return new Shot(
                at(place, -14, 8, 11), at(place, -5, 11, 20), at(place, 2, 7, 13), at(place, 20, 9, 16), List.of());
    }

    private static BlockPos great(TestSingleplayerContext world) {
        return world.getServer()
                .computeOnServer(server -> FixedSites.middle(TestLayers.level(server, LAYER), FixedPlace.GREAT_FURNACE)
                        .orElseThrow());
    }

    /** The great figure from before it, between its hands. */
    private static Shot furnace(BlockPos great) {
        CarvedPlace place = new CarvedPlace(great, Direction.EAST);
        return new Shot(
                at(place, 19, 11, 0), at(place, -12, 8, 0), at(place, 5, 2, -7), at(place, -16, 7, -2), List.of());
    }

    /** A small hearth as a pod sees it from its flue, another by the hands' heels. */
    private static Shot hearth(long seed) {
        CarvedPlace place = OldFurnacesFeature.hearth(seed, COLUMN, COLUMN);
        return new Shot(at(place, 2, 15, 0), at(place, 0, 1, 0), at(place, -7, 3, 0), at(place, 9, 1, 0), List.of());
    }

    /** The flat wall of the cleft aslant, the pod before it. */
    private static Shot wall(long seed) {
        CarvedPlace place = WatchingWallFeature.at(seed, COLUMN, COLUMN);
        return new Shot(
                at(place, -13, 22, 3), at(place, 6, 20, -8), at(place, -2, 17, -1), at(place, 6, 20, -9), List.of());
    }

    /** The great eye nearest the middle of the wall, from close by and with a lamp on it. */
    private static Shot lids(ServerLevel level) {
        CarvedPlace place = WatchingWallFeature.at(level.getSeed(), COLUMN, COLUMN);
        BlockPos middle = place.middle().above(20).relative(across(place), -8);
        BlockPos eye = StreamSupport.stream(BlockPos.withinManhattan(middle, 20).spliterator(), false)
                .filter(pos -> level.getBlockState(pos).is(LayerBlocks.WATCHING_EYE)
                        && level.getBlockState(pos).getValue(WatchingEyeBlock.PART) == 5)
                .map(BlockPos::immutable)
                .findFirst()
                .orElseThrow();
        CarvedPlace at = new CarvedPlace(eye, place.along());
        return new Shot(
                at(at, -3, 0, 7), at(at, 1, 0, 0), at(at, 10, -2, 6), at(at, 14, 0, 0), List.of(at(at, -1, 3, 5)));
    }

    /** The way across a place: to the Watching Wall's rough side, away from the eyes. */
    private static Direction across(CarvedPlace place) {
        return place.along() == Direction.EAST ? Direction.SOUTH : Direction.EAST;
    }

    private static Vec3 at(CarvedPlace place, int along, int up, int across) {
        return Vec3.atCenterOf(place.middle()
                .relative(place.along(), along)
                .relative(across(place), across)
                .above(up));
    }

    private static void shoot(
            EvidenceScenario by,
            ClientGameTestContext context,
            TestSingleplayerContext world,
            CharterId charter,
            Shot shot,
            String name,
            boolean lit,
            boolean cab) {
        world.getServer().runOnServer(server -> stand(server, shot.eye(), shot.target()));
        ClientWait.arrived(context, world.getServer());
        PodEntity pod = park(world, charter, shot, lit);
        // tick-wait: the lights part sets its light block and the beam reaches full length over the pod's next ticks
        context.waitTicks(40);
        settled(by, context, name);
        if (cab) {
            fromTheCab(by, context, world, pod, shot, name);
        }
        world.getServer().runOnServer(server -> {
            player(server).stopRiding();
            pod.discard();
            floor(TestLayers.level(server, LAYER), shot, Blocks.AIR);
            shot.others()
                    .forEach(at -> TestLayers.level(server, LAYER)
                            .setBlock(BlockPos.containing(at), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL));
        });
        ClientWait.until(
                context,
                "the pilot out of the pod",
                client -> ClientSession.player(client).getVehicle() == null);
        by.frame(context);
    }

    private static void fromTheCab(
            EvidenceScenario by,
            ClientGameTestContext context,
            TestSingleplayerContext world,
            PodEntity pod,
            Shot shot,
            String name) {
        world.getServer().runOnServer(server -> {
            if (!player(server).startRiding(pod)) {
                throw new AssertionError("the player could not mount the Hauler");
            }
        });
        ClientWait.until(
                context,
                "the pilot in the pod",
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
        context.waitTicks(20); // tick-wait: the view that the seat gives has settled
        context.runOnClient(client -> {
            client.options.setCameraType(CameraType.FIRST_PERSON);
            Aim aim = Aim.from(shot.pod().add(0, 2, 0), shot.facing());
            // Past the cab's pillar, through the open side of its window.
            ClientSession.player(client).setYRot(aim.yaw() - 18);
            ClientSession.player(client).setXRot(aim.pitch());
        });
        settled(by, context, name + "-cab");
        if (name.equals("great-furnace")) {
            // The heap of masks fills the window here: once more, large enough to see each face.
            context.getInput().resizeWindow(1280, 720);
            ClientWait.until(context, "the large window drawn", ClientWait::isWorldDrawn);
            context.waitTicks(10); // tick-wait: the new size is drawn over a few frames
            by.resizedStill(context, name + "-cab-1280");
            context.getInput().resizeWindow(854, 480);
        }
    }

    private static void settled(EvidenceScenario by, ClientGameTestContext context, String name) {
        ClientWait.until(context, "the world drawn for " + name, ClientWait::isWorldDrawn);
        // tick-wait: a light resend redraws sections that already count as drawn
        context.waitTicks(20);
        ClientWait.until(context, "the world drawn again for " + name, ClientWait::isWorldDrawn);
        by.screenshot(context, name);
    }

    private static void stand(MinecraftServer server, Vec3 eye, Vec3 target) {
        ServerPlayer player = player(server);
        player.setNoGravity(true);
        player.getAbilities().mayfly = true;
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        Aim aim = Aim.from(eye, target);
        player.teleportTo(
                TestLayers.level(server, LAYER), eye.x, eye.y - EYE, eye.z, Set.of(), aim.yaw(), aim.pitch(), true);
    }

    private static PodEntity park(TestSingleplayerContext world, CharterId charter, Shot shot, boolean lit) {
        return world.getServer().computeOnServer(server -> {
            ServerLevel level = TestLayers.level(server, LAYER);
            PodEntity pod = TestEntities.create(PodRegistry.HAULER, level);
            Vec3 ahead = shot.facing().subtract(shot.pod());
            pod.setPos(shot.pod().x, Math.floor(shot.pod().y), shot.pod().z);
            pod.setYRot((float) (Mth.atan2(-ahead.x, ahead.z) * Mth.RAD_TO_DEG));
            floor(level, shot, Blocks.BARRIER);
            shot.others()
                    .forEach(at -> level.setBlock(
                            BlockPos.containing(at),
                            Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, LAMP_LIGHT),
                            Block.UPDATE_ALL));
            level.addFreshEntity(pod); // arrived-ok: the client waited for this place in shoot
            PodComponents.register(pod, charter);
            PodCoat.paint(pod, HullPaint.COBALT);
            if (lit) {
                PodComponents.install(pod, ComponentItems.mint(server, ComponentTrack.LIGHTS, LAMP, charter));
            }
            return pod;
        });
    }

    /** Something for the pod to stand on that no picture shows. */
    private static void floor(ServerLevel level, Shot shot, Block block) {
        BlockPos under = BlockPos.containing(shot.pod()).below();
        for (BlockPos pos : BlockPos.betweenClosed(under.offset(-2, 0, -2), under.offset(2, 0, 2))) {
            if (level.getBlockState(pos).isAir() || level.getBlockState(pos).is(Blocks.BARRIER)) {
                level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
