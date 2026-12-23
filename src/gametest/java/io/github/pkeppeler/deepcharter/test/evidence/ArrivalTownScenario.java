package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.colony.TownFuse;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TownPower;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The arrival (#2201), part three: at the gate, the town's contract terminal dark, the fuse into the breaker, the
 * lights, the Mole driven onto the pad and filled up, and the terminal lit. It starts from a signed-on player at the
 * gate with their pool Mole and the fuse. The walks between the gate's places are cut, each a teleport.
 */
public class ArrivalTownScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "arrival-town";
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
            BlockPos breaker = breaker(singleplayer);
            int moleId = atTheGateWithAPoolMole(context, singleplayer, shots, breaker);
            long began = shots.gameTime();
            BlockPos terminal = singleplayer
                    .getServer()
                    .computeOnServer(server -> Colony.anchor(server, ColonyAnchor.CONTRACT_TERMINAL)
                            .orElseThrow());
            lookAtTheTerminal(context, singleplayer, shots, terminal, "terminal-dark");
            context.getInput().pressKey(options -> options.keyUse);
            shots.watch(6);
            screenshot(context, "terminal-dark-line");
            putTheFuseIn(context, singleplayer, shots, breaker);
            ontoThePad(context, singleplayer, shots, moleId, breaker);
            lookAtTheTerminal(context, singleplayer, shots, terminal, "terminal-lit");
            if (!singleplayer
                    .getServer()
                    .computeOnServer(server -> TownPower.get(server).powered())) {
                throw new AssertionError("the town is still dark at the end of the recording");
            }
            shots.logPlay(name(), began);
        } finally {
            HaulRoadPins.built = false;
        }
    }

    static BlockPos breaker(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> TownLights.breaker(server).orElseThrow());
    }

    /**
     * A charter, the pool Mole issued where it is parked and then driven to the gate, the player in it with the fuse.
     */
    private int atTheGateWithAPoolMole(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, ArrivalShots shots, BlockPos breaker) {
        HaulRoad road = shots.road();
        Vec3 before = Vec3.atBottomCenterOf(road.stalls().getFirst().pos().south(4));
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            player.teleportTo(server.overworld(), before.x, before.y, before.z, Set.of(), 180f, 0f, true);
            Charters.found(server, player.getUUID(), "Night Shift");
        });
        ClientWait.arrived(context, singleplayer.getServer());
        int id = shots.moleId();
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = podOnServer(server, id);
            pod.setFuel(pod.fuel() + 40f);
            player.startRiding(pod);
            pod.snapTo(breaker.getX() - 6, breaker.getY(), road.roadHead().pos().getZ() + 0.5, ArrivalShots.EAST, 0f);
            player.getInventory().add(new ItemStack(TownFuse.ITEM));
        });
        context.waitTicks(100); // tick-wait: the chunks round the gate draw
        return id;
    }

    /** Stands the player before the town's contract terminal, out of the Mole, and records what it shows. */
    private void lookAtTheTerminal(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ArrivalShots shots,
            BlockPos terminal,
            String still) {
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().stopRiding());
        Vec3 face = Vec3.atCenterOf(terminal);
        Vec3 feet = Vec3.atBottomCenterOf(terminal).add(0, 0, 2);
        teleportLooking(singleplayer, feet, feet.add(0, 1.62, 0), face.add(0, 0.5, 0));
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(40); // tick-wait: the chunks round the terminal draw
        shots.watch(8);
        screenshot(context, still);
    }

    private void putTheFuseIn(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, ArrivalShots shots, BlockPos breaker) {
        Vec3 feet = new Vec3(breaker.getX() - 1.2, breaker.getY(), breaker.getZ() + 0.5);
        teleportLooking(singleplayer, feet, feet.add(0, 1.62, 0), Vec3.atCenterOf(breaker));
        ClientWait.arrived(context, singleplayer.getServer());
        shots.hold(TownFuse.ITEM);
        ClientWait.until(
                context,
                "the crosshair on the breaker",
                client -> client.hitResult instanceof BlockHitResult hit
                        && hit.getBlockPos().equals(breaker));
        shots.watch(8);
        context.getInput().pressKey(options -> options.keyUse);
        shots.watch(10);
        context.getInput().lookAt(breaker.offset(30, 4, 0));
        shots.watch(60);
        screenshot(context, "town-lit");
    }

    private void ontoThePad(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            ArrivalShots shots,
            int moleId,
            BlockPos breaker) {
        PodEntity mole = clientEntity(context, moleId, PodEntity.class);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.startRiding(podOnServer(server, moleId));
        });
        ClientWait.until(
                context,
                "the player aboard",
                client -> ClientSession.player(client).getVehicle() == mole);
        shots.walkUntil(options -> options.keyUp, ArrivalShots.EAST, () -> mole.getX() >= breaker.getX() + 4);
        shots.watch(12);
        screenshot(context, "filled-on-the-pad");
    }
}
