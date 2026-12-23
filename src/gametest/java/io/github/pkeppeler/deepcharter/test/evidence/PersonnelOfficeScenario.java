package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.records.RecordsScreen;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.records.Records;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "personnel-office" for #2207: the office shut and dark, then awake, the records board inside it,
 * and the board's screen with one charter and with twelve.
 */
public class PersonnelOfficeScenario extends EvidenceScenario {
    private static final int LIGHTING_TICKS = 200;
    private static final int SETTLE_TICKS = 40;
    private static final int CHARTERS = 12;
    /** Offsets from the colony's centre: the doorway and the board, as tools/colony/town.py places them. */
    private static final Vec3 DOOR = new Vec3(16.5, 1, 14.5);

    private static final BlockPos BOARD = new BlockPos(18, 1, 17);

    @Override
    protected String name() {
        return "personnel-office";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            EvidencePins.handsHidden = true;
            ColonySite.Placed colony = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setPermanentlyInvulnerable(true);
                // The Handbook in the hand would cover the view.
                player.getInventory().clearContent();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
                if (Charters.found(server, player.getUUID(), "Riggs and Sons").isPresent()) {
                    throw new AssertionError("founding should succeed");
                }
                if (!Terminals.powerOn(player)) {
                    throw new AssertionError("the town should take power");
                }
                return Colony.placed(server)
                        .orElseThrow(() -> new AssertionError("the colony was not built when the world started"));
            });
            Vec3 centre = Vec3.atLowerCornerOf(colony.center());
            Vec3 door = centre.add(DOOR);
            BlockPos board = colony.center().offset(BOARD);

            look(context, singleplayer, door.add(-1, 0, -5), door.add(0, 1.2, 0));
            context.waitTicks(LIGHTING_TICKS); // tick-wait: the town lights lamp by lamp
            clearOverlays(context);
            still(context, "office-shut");

            singleplayer.getServer().runOnServer(server -> {
                if (!Buildings.wake(server.getPlayerList().getPlayers().getFirst(), Building.PERSONNEL_OFFICE)) {
                    throw new AssertionError("the office should wake");
                }
            });
            context.waitTicks(LIGHTING_TICKS); // tick-wait: its lamps come on
            clearOverlays(context);
            still(context, "office-awake");

            look(context, singleplayer, door.add(0, 0, 0.8), Vec3.atCenterOf(board.above()));
            clearOverlays(context);
            still(context, "board-in-the-office");

            open(context, board);
            still(context, "board-one-charter");
            context.setScreen(() -> null);

            singleplayer.getServer().runOnServer(server -> {
                for (int i = 2; i <= CHARTERS; i++) {
                    String name = i == CHARTERS ? "The Longest Name A Charter Takes" : "Crew number " + i;
                    if (Charters.found(server, UUID.randomUUID(), name).isPresent()) {
                        throw new AssertionError("founding " + name + " should succeed");
                    }
                }
                Charters.allOrThrow(server).forEach(charter -> {
                    int n = charter.name().length();
                    Charters.recordDeepestPoint(server, charter.id(), 40 * n);
                    Records.hauled(server, charter.id(), 1_234L * n);
                    Records.salvaged(server, charter.id());
                });
            });
            open(context, board);
            still(context, "board-twelve-charters");
            context.setScreen(() -> null);
        } finally {
            EvidencePins.reset();
        }
    }

    /** The radio and the popups off the view. */
    private static void clearOverlays(ClientGameTestContext context) {
        context.runOnClient(client -> {
            client.gui.toastManager().clear();
            TransmissionOverlay.reset();
        });
        context.waitTicks(2); // tick-wait: the next frames are drawn without them
    }

    private void open(ClientGameTestContext context, BlockPos board) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(board)));
        ClientWait.screen(context, RecordsScreen.class);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the screen lays out and the toasts pass
    }

    private void look(ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 feet, Vec3 target) {
        teleportLooking(singleplayer, feet, feet.add(0, 1.62, 0), target);
        ClientWait.arrived(context, singleplayer.getServer());
        context.waitTicks(SETTLE_TICKS); // tick-wait: the view renders and the light settles
    }
}
