package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Evidence scenario "small-lines" for #2630, on the 320 x 240 GUI: boarding a pod with loose ore in the pack, which
 * shows vanilla's dismount line and the pod's loose-ore line, and the upgrade terminal on a part that needs the
 * brickworks, with the pointer on its tier row.
 */
public class SmallLinesScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "small-lines";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            context.getInput().resizeWindow(640, 480);
            context.waitTicks(20);
            UUID[] spawned = new UUID[1];
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                ServerLevel level = player.level();
                PodEntity pod = TestEntities.create(PodRegistry.POD, level);
                pod.setPos(player.position().add(3, 0, 0));
                level.addFreshEntity(pod);
                spawned[0] = pod.getUUID();
            });
            context.waitTicks(10);
            // Ore in the pack at boarding: its warnings make the plate wide enough to stand under the line.
            singleplayer
                    .getServer()
                    .runOnServer(server -> server.getPlayerList()
                            .getPlayers()
                            .getFirst()
                            .getInventory()
                            .add(new ItemStack(OreRegistry.item(OreType.GOLDIUM), 8)));
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = TestEntities.require(player.level(), spawned[0], PodEntity.class);
                ClientChecks.require(player.startRiding(pod), "boarding the pod");
            });
            ClientWait.until(
                    context,
                    "the pilot aboard",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity);
            context.waitTicks(10); // tick-wait: the dismount line is up for three seconds
            // The hints in chat are not what the still is of.
            context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
            context.waitTicks(1);
            resizedStill(context, "boarding-320x240");

            ClientWait.until(
                    context,
                    "the loose-ore line in the pod's readout",
                    client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                            && PodStatusHud.looseLine(pod).isPresent());
            context.waitTicks(80); // tick-wait: vanilla's dismount line fades
            resizedStill(context, "loose-ore-320x240");

            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().stopRiding());
            context.waitTicks(5);
            // A charter only now: founding one puts a transmission over the boarding stills.
            singleplayer
                    .getServer()
                    .runOnServer(server -> ClientChecks.require(
                            Charters.found(
                                            server,
                                            server.getPlayerList()
                                                    .getPlayers()
                                                    .getFirst()
                                                    .getUUID(),
                                            "Small Lines")
                                    .isEmpty(),
                            "founding should succeed"));
            ClientWait.until(
                    context,
                    "the charter on the client",
                    client -> ClientCharter.view().isPresent());
            List<UpgradeView.Slot> slots = Stream.of(ComponentTrack.values())
                    .map(track -> new UpgradeView.Slot(track, 0, 0))
                    .toList();
            TerminalView terminal = new TerminalView(
                    BlockPos.ZERO,
                    TerminalTypes.UPGRADE_TERMINAL.id(),
                    Optional.<TerminalFeature>of(new UpgradeView(
                            Optional.of(new UpgradeView.Pod("MOLE-0001", 3, false, false, slots)),
                            false,
                            List.of(new UpgradeView.Fuse(Building.BRICKWORKS.id(), true)))),
                    List.of(),
                    PodChoice.NONE);
            context.setScreen(() -> new UpgradeScreen(terminal));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            ClientWait.until(
                    context, "the greeting", client -> screen.typewriter().done());
            String track = context.computeOnClient(client -> Component.translatable(
                            "screen.deepcharter.upgrade.track",
                            Component.translatable("deepcharter.upgrade.track." + ComponentTrack.BRICK_RACK.id()),
                            0)
                    .getString());
            context.runOnClient(client -> UpgradeShown.reveal(screen, ComponentTrack.BRICK_RACK));
            context.clickScreenButton(track);
            ClientWait.until(
                    context, "the greeting", client -> screen.typewriter().done());
            double[] row = context.computeOnClient(client -> {
                CrtButton button = ClientChecks.buttons(ClientSession.screen(client, UpgradeScreen.class)).stream()
                        .filter(found -> found.getMessage().getString().contains("$"))
                        .map(CrtButton.class::cast)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("no tier row"));
                return new double[] {button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0};
            });
            ClientCursor.moveTo(context, row[0], row[1]);
            context.runOnClient(client -> client.gui.toastManager().clear());
            context.waitTicks(10);
            resizedStill(context, "upgrade-needs-power-320x240");
            context.setScreen(() -> null);
            context.getInput().resizeWindow(854, 480);
            context.waitTicks(10);
            frame(context);
        }
    }
}
