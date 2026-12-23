package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.terminal.ContractScreen;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

/** The arrival (#2201), the way past the road: GO TO TOWN at the road head, and where it lands. */
public class ArrivalStraightScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "arrival-straight";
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
            BlockPos terminal = road.terminal().pos();
            shots.walkUntil(
                    options -> options.keyUp, ArrivalShots.EAST, () -> shots.playerAt().x >= terminal.getX() + 0.3);
            context.getInput().lookAt(terminal.above());
            context.getInput().pressKey(options -> options.keyUse);
            ClientWait.screen(context, ContractScreen.class);
            typeOut(context);
            context.runOnClient(client -> client.gui.setScreen(null));
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                Charters.found(server, player.getUUID(), "Night Shift");
            });
            shots.finishTheTestChapter();
            context.getInput().pressKey(options -> options.keyUse);
            ClientWait.screen(context, ContractScreen.class);
            typeOut(context);
            screenshot(context, "go-to-town");
            context.clickScreenButton("GO TO TOWN");
            ClientWait.until(
                    context,
                    "the player in town",
                    client -> client.player != null
                            && client.player.getX() > road.shaft().getX() + 100);
            context.runOnClient(client -> client.gui.setScreen(null));
            context.waitTicks(100); // tick-wait: the chunks round the hangar draw
            shots.watch(20);
            screenshot(context, "landed");
            shots.logPlay(name(), began);
        } finally {
            HaulRoadPins.built = false;
        }
    }
}
