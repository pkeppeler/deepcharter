package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.fuel.FuelRegistry;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ContractShown;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.GameType;

/**
 * The arrival (#2201), part one, as a new player plays it: the first second at the road head, sign on, the hauler, the
 * walk to the motor pool, fuelling and boarding the Mole. Every step and click is the player's own.
 */
public class ArrivalRoadScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "arrival-road";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        HaulRoadPins.built = true;
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            awaitWorld(context);
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL));
            context.waitTicks(100); // tick-wait: the chunks round the new player draw
            ArrivalShots shots = new ArrivalShots(context, singleplayer, () -> frame(context));
            HaulRoad road = shots.road();
            long began = shots.gameTime();
            shots.watch(10);
            screenshot(context, "first-second");
            signOn(context, shots, road);
            searchTheHauler(context, shots, road);
            fuelAndBoard(context, shots, road);
            shots.logPlay(name(), began);
        } finally {
            HaulRoadPins.built = false;
        }
    }

    private void signOn(ClientGameTestContext context, ArrivalShots shots, HaulRoad road) {
        BlockPos terminal = road.terminal().pos();
        shots.walkUntil(options -> options.keyUp, ArrivalShots.EAST, () -> shots.playerAt().x >= terminal.getX() + 0.3);
        context.getInput().lookAt(terminal.above());
        context.getInput().pressKey(options -> options.keyUse);
        ClientWait.screen(context, ContractScreen.class);
        typeOut(context);
        context.runOnClient(client -> ContractShown.nameField(ClientSession.screen(client, ContractScreen.class))
                .setValue("Night Shift"));
        context.clickScreenButton("FOUND CHARTER");
        shots.watch(8);
        shots.finishTheTestChapter();
        screenshot(context, "signed-on");
        context.runOnClient(client -> client.gui.setScreen(null));
        shots.watch(4);
        screenshot(context, "welcome-and-mole-lines");
    }

    private void searchTheHauler(ClientGameTestContext context, ArrivalShots shots, HaulRoad road) {
        BlockPos box = road.hauler().pos();
        shots.walkUntil(options -> options.keyUp, ArrivalShots.EAST, () -> shots.playerAt().x >= box.getX() - 119);
        screenshot(context, "road-to-town"); // the README's picture of the road
        shots.walkUntil(options -> options.keyUp, ArrivalShots.EAST, () -> shots.playerAt().x >= box.getX() + 0.4);
        context.getInput().lookAt(box);
        shots.watch(4);
        screenshot(context, "hauler-hint");
        context.getInput().pressKey(options -> options.keyUse);
        shots.watch(6);
        screenshot(context, "hauler-line");
    }

    private void fuelAndBoard(ClientGameTestContext context, ArrivalShots shots, HaulRoad road) {
        BlockPos bay = road.stalls().getFirst().pos();
        shots.walkUntil(options -> options.keyUp, ArrivalShots.EAST, () -> shots.playerAt().x >= bay.getX() - 17);
        screenshot(context, "motor-pool-ahead"); // the README's picture of the first Mole
        shots.walkUntil(options -> options.keyUp, ArrivalShots.EAST, () -> shots.playerAt().x >= bay.getX() + 0.5);
        shots.walkUntil(options -> options.keyUp, 180f, () -> shots.playerAt().z <= bay.getZ() + 3.5);
        PodEntity mole = clientEntity(context, shots.moleId(), PodEntity.class);
        context.getInput().lookAt(bay.above());
        shots.watch(6);
        screenshot(context, "mole-line");
        // What a pilot sees who climbs in before fuelling: out of the front of the dented, dry Mole.
        shots.hold(null);
        rightClick(context, mole);
        ClientWait.until(
                context,
                "the player aboard the dry Mole",
                client -> ClientSession.player(client).getVehicle() == mole);
        shots.watch(8);
        screenshot(context, "aboard-dry");
        context.getInput().holdKey(options -> options.keyShift);
        ClientWait.until(
                context,
                "the player out again",
                client -> ClientSession.player(client).getVehicle() == null);
        context.getInput().releaseKey(options -> options.keyShift);
        shots.walkUntil(options -> options.keyUp, 180f, () -> shots.playerAt().z <= bay.getZ() + 3.5);
        context.getInput().lookAt(bay.above());
        shots.hold(FuelRegistry.FUEL_CAN);
        rightClick(context, mole);
        shots.watch(4);
        screenshot(context, "fuelled");
        shots.hold(null);
        rightClick(context, mole);
        ClientWait.until(
                context,
                "the player aboard",
                client -> ClientSession.player(client).getVehicle() == mole);
        shots.watch(8);
        screenshot(context, "aboard");
    }
}
