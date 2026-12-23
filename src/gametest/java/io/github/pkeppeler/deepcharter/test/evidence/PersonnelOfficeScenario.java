package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.records.RecordsScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.FuseFinds;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.records.Records;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.EvidencePins;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.UUID;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "personnel-office" for #2207: the office shut and what its door says, the fuse turning up, the
 * terminal that sells another, the processor before and after the wake, the wake itself, and the records board with one
 * charter, with twelve (a long name and a dormant one among them) and on the smallest screen.
 */
public class PersonnelOfficeScenario extends EvidenceScenario {
    private static final int LIGHTING_TICKS = 200;
    private static final int SETTLE_TICKS = 40;
    private static final int CHARTERS = 12;
    private static final int WAKE_FRAMES = 20;
    private static final int LINE_TICKS = 5;
    private static final int TYPING_TICKS = 120;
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
            BlockPos processor = TestColony.anchor(colony, ColonyAnchor.ORE_PROCESSOR);
            BlockPos upgrades = TestColony.anchor(colony, ColonyAnchor.UPGRADE_TERMINAL);
            Vec3 outside = door.add(-1, 0, -5);

            look(context, singleplayer, outside, door.add(0, 1.2, 0));
            context.waitTicks(LIGHTING_TICKS); // tick-wait: the town lights lamp by lamp
            clearOverlays(context);
            still(context, "office-shut");
            tell(
                    singleplayer,
                    player -> player.sendOverlayMessage(Buildings.doorLine(player, Building.PERSONNEL_OFFICE)));
            context.waitTicks(LINE_TICKS); // tick-wait: the line is on the action bar, which it leaves after 60
            still(context, "shut-line");

            tell(singleplayer, player -> {
                ServerLevel layer = TestLayers.level(player.level().getServer(), 2);
                LayerChain.Band band = TestLayers.band(layer, 2);
                FuseFinds.dug(player, layer, band.minY() + band.height() - 1, FuseFinds::where);
            });
            context.waitTicks(SETTLE_TICKS); // tick-wait: the line reaches the chat
            still(context, "found-line");

            // The fuse is lost, so the terminal offers another.
            tell(singleplayer, player -> player.getInventory().clearContent());
            look(context, singleplayer, Vec3.atBottomCenterOf(upgrades).add(0, 0, 2), Vec3.atCenterOf(upgrades));
            openTerminal(context, upgrades, UpgradeScreen.class);
            // With no pod parked the fuses are what the screen shows.
            still(context, "fuse-rows");
            context.setScreen(() -> null);

            tell(singleplayer, player -> {
                MinecraftServer server = player.level().getServer();
                Charters.recordDeepestPoint(
                        server,
                        Charters.charterOfOrThrow(server, player.getUUID())
                                .orElseThrow()
                                .id(),
                        LayerChain.topDepth(server.registryAccess(), 2));
            });
            look(context, singleplayer, Vec3.atBottomCenterOf(processor).add(0, 0, 2), Vec3.atCenterOf(processor));
            openTerminal(context, processor, OreProcessorScreen.class);
            still(context, "processor-before-wake");
            context.setScreen(() -> null);
            atSize(context, 1920, 1080, 4, () -> {
                openTerminal(context, processor, OreProcessorScreen.class);
                context.takeScreenshot("processor-before-wake-1920x1080");
                context.setScreen(() -> null);
            });
            atSmallest(context, () -> {
                openTerminal(context, processor, OreProcessorScreen.class);
                context.takeScreenshot("processor-before-wake-320-wide");
                context.setScreen(() -> null);
            });

            look(context, singleplayer, outside, door.add(0, 1.2, 0));
            clearOverlays(context);
            tell(singleplayer, player -> {
                if (!Buildings.wake(player, Building.PERSONNEL_OFFICE)) {
                    throw new AssertionError("the office should wake");
                }
            });
            for (int i = 0; i < WAKE_FRAMES; i++) {
                context.waitTicks(2);
                frame(context);
            }
            screenshot(context, "office-waking");
            context.waitTicks(LIGHTING_TICKS); // tick-wait: its lamps come on
            clearOverlays(context);
            still(context, "office-awake");

            look(context, singleplayer, Vec3.atBottomCenterOf(processor).add(0, 0, 2), Vec3.atCenterOf(processor));
            openTerminal(context, processor, OreProcessorScreen.class);
            still(context, "processor-after-wake");
            context.setScreen(() -> null);

            look(context, singleplayer, door.add(0, 0, 0.8), Vec3.atCenterOf(board.above()));
            clearOverlays(context);
            still(context, "board-in-the-office");

            open(context, board);
            still(context, "board-one-charter");
            context.setScreen(() -> null);

            singleplayer.getServer().runOnServer(server -> {
                for (int i = 2; i <= CHARTERS; i++) {
                    String name = i == 2 ? "The Longest Name A Charter Takes" : "Crew number " + i;
                    UUID director = UUID.randomUUID();
                    if (Charters.found(server, director, name).isPresent()) {
                        throw new AssertionError("founding " + name + " should succeed");
                    }
                    // The third is left by its Director, so the board shows a dormant charter.
                    if (i == 3 && Charters.leave(server, director).isPresent()) {
                        throw new AssertionError(name + " should be left");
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

            atSmallest(context, () -> {
                open(context, board);
                context.takeScreenshot("board-320-wide");
                context.setScreen(() -> null);
            });
        } finally {
            EvidencePins.reset();
        }
    }

    /** Runs {@code shots} in the smallest window the game supports, 320 x 240 at GUI scale 2. */
    private static void atSmallest(ClientGameTestContext context, Runnable shots) {
        atSize(context, 640, 480, 2, shots);
    }

    /** Runs {@code shots} in a window of the given size and GUI scale, and restores the default one. */
    private static void atSize(ClientGameTestContext context, int width, int height, int guiScale, Runnable shots) {
        int scale = context.computeOnClient(client -> client.options.guiScale().get());
        try {
            context.getInput().resizeWindow(width, height);
            context.runOnClient(client -> client.options.guiScale().set(guiScale));
            shots.run();
        } finally {
            context.getInput().resizeWindow(854, 480);
            context.runOnClient(client -> client.options.guiScale().set(scale));
            context.waitTicks(SETTLE_TICKS); // tick-wait: the window resizes back
        }
    }

    private static void tell(TestSingleplayerContext singleplayer, Consumer<ServerPlayer> action) {
        singleplayer
                .getServer()
                .runOnServer(server ->
                        action.accept(server.getPlayerList().getPlayers().getFirst()));
    }

    private void openTerminal(ClientGameTestContext context, BlockPos terminal, Class<? extends Screen> screen) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(terminal)));
        ClientWait.screen(context, screen);
        context.waitTicks(TYPING_TICKS); // tick-wait: the intro types out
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
