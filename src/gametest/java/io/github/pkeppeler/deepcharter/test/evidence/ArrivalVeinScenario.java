package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * The arrival (#2201), part two: a fuelled Mole leaves its bay, drills the vein, flies out and drives until the dark
 * town fills the view. It starts from a signed-on player whose Mole is parked and fuelled. Two legs are cut, each a
 * teleport: from the bay to the lip of the shaft, and from the pit back onto the road.
 */
public class ArrivalVeinScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "arrival-vein";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        HaulRoadPins.built = true;
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            awaitWorld(context);
            ArrivalShots shots = new ArrivalShots(context, singleplayer, () -> frame(context));
            HaulRoad road = shots.road();
            PodEntity mole = boardedInTheBay(context, singleplayer, shots, road);
            long began = shots.gameTime();
            shots.watch(8);
            screenshot(context, "in-the-bay");
            drill(context, singleplayer, shots, road, mole);
            driveToTown(context, singleplayer, shots, road, mole);
            shots.logPlay(name(), began);
        } finally {
            HaulRoadPins.built = false;
        }
    }

    private PodEntity boardedInTheBay(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, ArrivalShots shots, HaulRoad road) {
        Vec3 before = Vec3.atBottomCenterOf(road.stalls().getFirst().pos().south(4));
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.teleportTo(server.overworld(), before.x, before.y, before.z, Set.of(), 180f, 0f, true);
            Charters.found(server, player.getUUID(), "Night Shift");
        });
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(100); // tick-wait: the chunks round the bays draw
        int id = shots.moleId();
        PodEntity mole = clientEntity(context, id, PodEntity.class);
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = podOnServer(server, id);
            pod.setFuel(PodTuning.DEFAULT.shell().fullFuel());
            server.getPlayerList().getPlayers().getFirst().startRiding(pod);
        });
        ClientWait.until(
                context,
                "the player aboard",
                client -> ClientSession.player(client).getVehicle() == mole);
        return mole;
    }

    private void drill(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ArrivalShots shots,
            HaulRoad road,
            PodEntity mole) {
        BlockPos shaft = road.shaft();
        shots.cutPod(mole, shaft.getX() + 1.0, shaft.getY(), shaft.getZ() + 1.0, ArrivalShots.EAST);
        context.waitTicks(40); // tick-wait: the fall to the pit floor
        context.getInput().holdKey(options -> options.keySprint);
        for (int tick = 0;
                tick < ArrivalShots.LEG_LIMIT && worth(singleplayer, mole) < 100;
                tick += ArrivalShots.TRAVEL) {
            context.waitTicks(ArrivalShots.TRAVEL); // tick-wait: the recording's frame rate
            frame(context);
        }
        context.getInput().releaseKey(options -> options.keySprint);
        screenshot(context, "vein");
        context.getInput().holdKey(options -> options.keyJump);
        for (int tick = 0;
                tick < ArrivalShots.LEG_LIMIT && mole.getY() < shaft.getY() + 2;
                tick += ArrivalShots.TRAVEL) {
            context.waitTicks(ArrivalShots.TRAVEL); // tick-wait: the recording's frame rate
            frame(context);
        }
        context.getInput().releaseKey(options -> options.keyJump);
        screenshot(context, "out-of-the-shaft");
    }

    private void driveToTown(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ArrivalShots shots,
            HaulRoad road,
            PodEntity mole) {
        BlockPos breaker = ArrivalTownScenario.breaker(singleplayer);
        shots.cutPod(
                mole,
                road.shaft().getX() + 10.0,
                road.shaft().getY(),
                road.roadHead().pos().getZ() + 0.5,
                ArrivalShots.EAST);
        context.getInput().lookAt(breaker.above(2));
        shots.walkUntil(options -> options.keyUp, ArrivalShots.EAST, () -> mole.getX() >= breaker.getX() - 6);
        shots.watch(8);
        screenshot(context, "dark-town");
    }

    private static long worth(TestSingleplayerContext singleplayer, PodEntity mole) {
        int id = mole.getId();
        return singleplayer
                .getServer()
                .computeOnServer(server -> podOnServer(server, id).cargo().entries().stream()
                        .flatMap(entry -> OreRegistry.typeOf(entry.stack()).stream())
                        .mapToLong(OreType::value)
                        .sum());
    }
}
