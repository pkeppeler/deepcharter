package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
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
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "ossuary-looks" (#2813): the looks of layer 7 that the user picks from, in the world as it
 * generates. Each look shows the same three places by the same pod's lamp from the same camera and from the pod's cab:
 * a vault, the great furnace, and the Watching Wall with its eyes shut by the lamp and open in the dark. Look 1 is the
 * mod's own; 2 and 3 are test packs.
 */
public class OssuaryLooksScenario extends EvidenceScenario {
    private static final int LAYER = 7;
    private static final int COLUMN = 1000;
    private static final double EYE = 1.62;
    private static final int RENDER_DISTANCE = 8;
    private static final int LAMP = 4;

    /** Where the camera stands and what it looks at, where the pod stands and what it faces. */
    private record Shot(Vec3 eye, Vec3 target, Vec3 pod, Vec3 facing) {}

    @Override
    protected String name() {
        return "ossuary-looks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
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
                ClientChecks.withRenderDistance(context, RENDER_DISTANCE, () -> {
                    CharterId charter = ready(context, world);
                    look(context, world, charter, 1);
                    for (int i = 0; i < 2; i++) {
                        String pack = i == 0 ? TestPacks.OSSUARY_B : TestPacks.OSSUARY_C;
                        ClientPacks.enable(context, pack);
                        look(context, world, charter, i + 2);
                        ClientPacks.disable(context, pack);
                    }
                });
            } finally {
                EvidencePins.reset();
            }
        });
    }

    private void look(ClientGameTestContext context, TestSingleplayerContext world, CharterId charter, int look) {
        long seed =
                world.getServer().computeOnServer(server -> server.overworld().getSeed());
        shoot(context, world, charter, vault(seed), "a-rib-vaults-look-" + look, true);
        shoot(context, world, charter, furnace(seed), "b-old-furnaces-look-" + look, true);
        shoot(context, world, charter, wall(seed), "c-watching-wall-look-" + look + "-shut", true);
        shoot(context, world, charter, wall(seed), "c-watching-wall-look-" + look + "-open", false);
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

    /** Down the length of a vault, the pod a third of the way along on the floor's one side. */
    private static Shot vault(long seed) {
        CarvedPlace place = RibVaultsFeature.at(seed, COLUMN, COLUMN);
        return new Shot(at(place, -30, 9, 6), at(place, 10, 15, -4), at(place, -14, 6, -5), at(place, 30, 9, 0));
    }

    /** The great figure from before its hands, the pod to one side. */
    private static Shot furnace(long seed) {
        CarvedPlace place = new CarvedPlace(OldFurnacesFeature.great(seed), Direction.EAST);
        return new Shot(at(place, 21, 9, 9), at(place, -14, 9, -1), at(place, 11, 3, -3), at(place, -16, 8, 0));
    }

    /** The flat wall of the cleft aslant, the pod before it. */
    private static Shot wall(long seed) {
        CarvedPlace place = WatchingWallFeature.at(seed, COLUMN, COLUMN);
        return new Shot(at(place, -16, 22, 6), at(place, 2, 21, -8), at(place, -3, 18, 2), at(place, 5, 21, -8));
    }

    private static Vec3 at(CarvedPlace place, int along, int up, int across) {
        return Vec3.atCenterOf(place.middle()
                .relative(place.along(), along)
                .relative(place.across(), across)
                .above(up));
    }

    private void shoot(
            ClientGameTestContext context,
            TestSingleplayerContext world,
            CharterId charter,
            Shot shot,
            String name,
            boolean lit) {
        world.getServer().runOnServer(server -> stand(server, shot.eye(), shot.target()));
        ClientWait.arrived(context, world.getServer());
        PodEntity pod = park(world, charter, shot, lit);
        // tick-wait: the lights part sets its light block and the beam reaches full length over the pod's next ticks
        context.waitTicks(40);
        settled(context, name);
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
            ClientSession.player(client).setYRot(aim.yaw());
            ClientSession.player(client).setXRot(aim.pitch());
        });
        settled(context, name + "-cab");
        world.getServer().runOnServer(server -> {
            player(server).stopRiding();
            pod.discard();
            floor(TestLayers.level(server, LAYER), shot, Blocks.AIR);
        });
        ClientWait.until(
                context,
                "the pilot out of the pod",
                client -> ClientSession.player(client).getVehicle() == null);
        frame(context);
    }

    private void settled(ClientGameTestContext context, String name) {
        ClientWait.until(context, "the world drawn for " + name, ClientWait::isWorldDrawn);
        // tick-wait: a light resend redraws sections that already count as drawn
        context.waitTicks(20);
        ClientWait.until(context, "the world drawn again for " + name, ClientWait::isWorldDrawn);
        screenshot(context, name);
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
