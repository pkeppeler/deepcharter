package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.HaulRoad;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HaulRoadPins;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "fuel-can-hauler" for #2275: the Haul Road's hauler hands over a full can, with the line that says
 * why it slows its carrier.
 */
public class FuelCanHaulerScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "fuel-can-hauler";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        HaulRoadPins.built = true;
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            awaitWorld(context);
            HaulRoad.Spot hauler = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setGameMode(GameType.SURVIVAL);
                // The handbook in the hand would open instead.
                player.getInventory().setSelectedSlot(4);
                Charters.found(server, player.getUUID(), "Night Shift").ifPresent(refusal -> {
                    throw new AssertionError("founding the charter was refused: " + refusal);
                });
                ArrivalShots.finishTheTestChapter(server);
                return HaulRoad.of(server).orElseThrow().hauler();
            });
            BlockPos box = hauler.pos();
            Vec3 feet = Vec3.atBottomCenterOf(box.relative(hauler.facing(), 2));
            teleportLooking(singleplayer, feet, feet.add(0, 1.62, 0), Vec3.atCenterOf(box));
            ClientWait.arrived(context, singleplayer.getServer());
            context.waitTicks(60); // tick-wait: the lines of the sign-on have come
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.hud.getChat().clearMessages(false);
            });
            context.getInput().lookAt(box);
            context.getInput().pressKey(options -> options.keyUse);
            ClientWait.until(context, "the hauler's can", client -> FuelCan.carriesFuel(ClientSession.player(client)));
            context.waitTicks(8); // tick-wait: the line is drawn
            still(context, "hauler-hands-over-the-can");
        } finally {
            HaulRoadPins.built = false;
        }
    }
}
