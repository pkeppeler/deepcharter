package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.colony.Building;
import io.github.pkeppeler.deepcharter.colony.Buildings;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "pay-office-wakes" for #2205: the shut Pay Office in a lit town, its door's line, the fuse on the
 * upgrade terminal's screen, the breaker taking it and the building waking, then the Company Store's screen.
 */
public class PayOfficeWakesScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 2;
    private static final int SETTLE_TICKS = 100;
    private static final double EYE = 1.62;

    @Override
    protected String name() {
        return "pay-office-wakes";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            ClientWait.until(
                    context,
                    "the colony",
                    () -> singleplayer
                            .getServer()
                            .computeOnServer(server -> Colony.placed(server).isPresent()),
                    () -> "no colony");
            ClientChecks.withRenderDistance(context, 8, () -> record(context, singleplayer));
        }
    }

    private void record(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos centre = singleplayer
                .getServer()
                .computeOnServer(server -> Colony.placed(server).orElseThrow().center());
        BlockPos breaker = singleplayer
                .getServer()
                .computeOnServer(server ->
                        TownLights.breaker(server, Building.PAY_OFFICE).orElseThrow());
        BlockPos upgrade = singleplayer
                .getServer()
                .computeOnServer(server ->
                        Colony.anchor(server, ColonyAnchor.UPGRADE_TERMINAL).orElseThrow());
        singleplayer.getServer().runOnServer(server -> {
            var player = server.getPlayerList().getPlayers().getFirst();
            player.setGameMode(GameType.SURVIVAL);
            Charters.found(server, player.getUUID(), "Gate Crew");
            var charter = Charters.readableCharterOf(server, player.getUUID()).orElseThrow();
            TestMoney.deposit(server, charter.id(), 600);
            Terminals.powerOn(player);
        });
        // The door seen from the street, the breaker to its right, and the door close up.
        Vec3 street = Vec3.atBottomCenterOf(centre.offset(-13, 1, 7));
        Vec3 front = Vec3.atCenterOf(centre.offset(-11, 2, 14));
        Vec3 atDoor = Vec3.atBottomCenterOf(breaker.west(2).north(2));
        Vec3 doorAim = Vec3.atCenterOf(breaker.west(2).south()).add(0, 0.6, 0);

        look(context, singleplayer, street, front);
        putAway(context);
        screenshot(context, "pay-office-shut-in-a-lit-town");

        look(context, singleplayer, atDoor, doorAim);
        putAway(context);
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(5); // tick-wait: the door's line reaches the action bar
        screenshot(context, "the-shut-door-says-what-it-needs");

        // The pod on the apron is in reach of the upgrade terminal, the pump and the repair station.
        singleplayer.getServer().runOnServer(server -> {
            var charter = Charters.readableCharterOf(
                            server,
                            server.getPlayerList().getPlayers().getFirst().getUUID())
                    .orElseThrow();
            PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
            pod.setPos(TestColony.apronPark(Colony.placed(server).orElseThrow()));
            server.overworld().addFreshEntity(pod);
            PodComponents.register(pod, charter.id());
        });
        look(context, singleplayer, Vec3.atBottomCenterOf(upgrade.south(2)), Vec3.atCenterOf(upgrade));
        open(context, upgrade);
        typeOut(context);
        still(context, "upgrade-terminal-parts-with-a-pod");
        context.clickScreenButton("FUSES");
        context.waitTicks(2); // tick-wait: the rebuilt column is drawn
        screenshot(context, "upgrade-terminal-fuses-with-a-pod");
        context.runOnClient(
                client -> ClientSession.screen(client, UpgradeScreen.class).resize(320, 240));
        context.waitTicks(2); // tick-wait: the narrow layout is drawn
        screenshot(context, "upgrade-terminal-fuses-at-320");
        context.clickScreenButton("PARTS");
        context.waitTicks(2); // tick-wait: the narrow layout is drawn
        screenshot(context, "upgrade-terminal-parts-at-320");
        context.setScreen(() -> null);

        BlockPos pump = singleplayer
                .getServer()
                .computeOnServer(
                        server -> Colony.anchor(server, ColonyAnchor.FUEL_PUMP).orElseThrow());
        look(context, singleplayer, Vec3.atBottomCenterOf(pump.east(2)), Vec3.atCenterOf(pump));
        open(context, pump);
        typeOut(context);
        still(context, "pump-sells-the-tank");
        context.setScreen(() -> null);

        BlockPos station = singleplayer
                .getServer()
                .computeOnServer(server ->
                        Colony.anchor(server, ColonyAnchor.REPAIR_STATION).orElseThrow());
        look(context, singleplayer, Vec3.atBottomCenterOf(station.west(2)), Vec3.atCenterOf(station));
        open(context, station);
        context.runOnClient(client ->
                ClientSession.screen(client, RepairStationScreen.class).showTab(RepairStationScreen.Tab.SUPPLIES));
        typeOut(context);
        still(context, "repair-station-supplies");
        context.setScreen(() -> null);

        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .getInventory()
                        .setItem(0, new ItemStack(Building.PAY_OFFICE.fuse())));
        Vec3 atBreaker = Vec3.atBottomCenterOf(breaker.north(2).west());
        look(context, singleplayer, atBreaker, Vec3.atCenterOf(breaker).add(-0.5, 0.4, 0));
        putAway(context);
        screenshot(context, "the-breaker-and-the-fuse");

        // Filmed from the street: the slam, the shutter a cell at a time, then the lamps.
        look(context, singleplayer, street, front);
        putAway(context);
        tickFrames(context, 10);
        singleplayer
                .getServer()
                .runOnServer(server -> ClientChecks.require(
                        Buildings.wake(server.getPlayerList().getPlayers().getFirst(), Building.PAY_OFFICE),
                        "the Pay Office wakes"));
        for (int tick = 0; tick < 80; tick += TICKS_PER_FRAME) {
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the recording's frame rate
            frame(context);
        }
        context.waitTicks(SETTLE_TICKS); // tick-wait: the light engine settles before the still
        putAway(context);
        screenshot(context, "pay-office-awake");

        BlockPos store = singleplayer.getServer().computeOnServer(server -> centre.offset(-10, 1, 16));
        look(context, singleplayer, Vec3.atBottomCenterOf(store.north()), Vec3.atCenterOf(store.above()));
        putAway(context);
        screenshot(context, "the-store-terminal");
        open(context, store);
        typeOut(context);
        still(context, "company-store-screen");
        context.setScreen(() -> null);
    }

    private static void open(ClientGameTestContext context, BlockPos terminal) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(terminal)));
        ClientWait.until(context, "the terminal's screen", client -> client.gui.screen() != null);
    }

    /** Every transmission, chat line and step popup, put away so none covers the view. */
    private static void putAway(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(false);
            client.gui.toastManager().clear();
        });
        context.waitTicks(1); // tick-wait: the next frame is drawn without them
    }

    private static void look(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 feet, Vec3 target) {
        teleportLooking(singleplayer, feet, feet.add(0, EYE, 0), target);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the chunks are sent, lit and meshed before a still
    }
}
