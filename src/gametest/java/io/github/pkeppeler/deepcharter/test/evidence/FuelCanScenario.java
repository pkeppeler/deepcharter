package io.github.pkeppeler.deepcharter.test.evidence;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.fuel.FuelPumpScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.fuel.FuelCan;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.pod.PodTug;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ContainerScreenFields;
import io.github.pkeppeler.deepcharter.test.support.EvidenceWorld;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "fuel-can" for #2275: the objective line of a dry Mole in the hangar's bay, and the line its
 * owner gets when one is towed there; a can bought and filled at the town's pump; the can in the inventory with its
 * tooltip; then a pod run dry in layer 1, what its readout and its charter's chat line say, and a can poured into it
 * from outside.
 */
public class FuelCanScenario extends EvidenceScenario {
    private static final int X = 400;
    private static final int Z = 400;
    private static final int FLOOR_Y = LAYER_ROOM_Y;
    private static final int SETTLE_TICKS = 30;
    /** Blocks over the bay's floor the tug is carried to, from where it sinks onto the floor and docks. */
    private static final int OVER_THE_BAY = 3;
    /** A window the narrowest GUI, 320 x 240, comes out of at scale 2. */
    private static final int NARROW_WINDOW_WIDTH = 640;

    private static final int NARROW_WINDOW_HEIGHT = 480;
    private static final float NORTH = 180f;

    @Override
    protected String name() {
        return "fuel-can";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder()
                .setUseConsistentSettings(false)
                .adjustSettings(state -> state.setSeed("deepcharter-design-tour"))
                .create()) {
            awaitWorld(context);
            EvidenceWorld.pin(context, singleplayer);
            dryInTheBay(context, singleplayer);
            towedHome(context, singleplayer);
            atThePump(context, singleplayer);
            inThePack(context);
            strandedDeep(context, singleplayer);
        }
    }

    private void dryInTheBay(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        Vec3 bay = singleplayer
                .getServer()
                .computeOnServer(server -> Vec3.atBottomCenterOf(
                        Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow()));
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = player(server);
            player.setGameMode(GameType.SURVIVAL);
            TownPowers.switchOn(server);
            Charters.found(server, player.getUUID(), "Night Shift").ifPresent(refusal -> {
                throw new AssertionError("founding the charter was refused: " + refusal);
            });
            CharterId charter = charter(server);
            markBonusesFired(server, charter);
            ArrivalShots.finishTheTestChapter(server);
            TestMoney.deposit(server, charter, 100);
        });
        ClientWait.until(
                context,
                "the issued Mole",
                () -> singleplayer
                        .getServer()
                        .computeOnServer(server -> HangarData.readable(server)
                                .flatMap(data -> data.slotOf(player(server).getUUID()))
                                .filter(slot -> server.overworld().getEntity(slot.pod()) instanceof PodEntity)
                                .isPresent()),
                () -> "no Mole in the player's hangar slot");
        Vec3 mole = singleplayer.getServer().computeOnServer(server -> {
            PodEntity pod = (PodEntity) server.overworld()
                    .getEntity(HangarData.get(server)
                            .slotOf(player(server).getUUID())
                            .orElseThrow()
                            .pod());
            if (pod == null) {
                throw new AssertionError("the issued Mole is gone");
            }
            pod.setFuel(0f);
            pod.setStranded(true);
            player(server).getInventory().clearContent();
            return pod.position();
        });
        Vec3 away = mole.subtract(bay).horizontalDistance() < 1 ? new Vec3(4, 0, 4) : new Vec3(3.5, 0, 3.5);
        Vec3 feet = mole.add(away);
        teleportLooking(singleplayer, feet, feet.add(0, 1.62, 0), mole.add(0, 1, 0));
        ClientWait.arrived(context, singleplayer.getServer());
        quiet(context);
        screenshot(context, "dry-mole-in-the-bay-objective-line");
    }

    /** The dry Mole on a tug's cable, carried over the bay: the tug docks, and its owner gets the hangar's line. */
    private void towedHome(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        UUID tugId = singleplayer.getServer().computeOnServer(server -> {
            ServerLevel level = server.overworld();
            ServerPlayer player = player(server);
            Vec3 bay = Vec3.atBottomCenterOf(
                    Colony.anchor(server, ColonyAnchor.HANGAR).orElseThrow());
            PodEntity mole = RescueTugScenario.pod(
                    server,
                    HangarData.get(server)
                            .slotOf(player.getUUID())
                            .orElseThrow()
                            .pod());
            PodEntity tug = TestEntities.create(PodRegistry.TUG, level);
            tug.setPos(mole.position().add(0, OVER_THE_BAY, 0));
            level.addFreshEntity(tug);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PodRegistry.TOW_CABLE));
            UseEntity.on(player, level, InteractionHand.MAIN_HAND, tug);
            UseEntity.on(player, level, InteractionHand.MAIN_HAND, mole);
            if (!PodTowing.towerId(mole).equals(Optional.of(tug.getUUID()))) {
                throw new AssertionError("the tug did not hook the dry Mole");
            }
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            if (!player.startRiding(tug, true, false)) {
                throw new AssertionError("the player could not board the tug");
            }
            PodTug.markLaunched(tug);
            tug.setPos(bay.add(0, OVER_THE_BAY, 0));
            mole.setPos(bay.add(0, 2 * OVER_THE_BAY, 0));
            return tug.getUUID();
        });
        RescueTugScenario.await(
                context, singleplayer, server -> server.overworld().getEntity(tugId) == null);
        context.waitTicks(80); // tick-wait: the dock's own line over the hotbar has faded from the chat
        context.runOnClient(client -> TransmissionOverlay.reset());
        screenshot(context, "towed-home-dry-the-hangars-line");
        singleplayer
                .getServer()
                .runOnServer(server -> player(server).getInventory().clearContent());
    }

    private void atThePump(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos pump = singleplayer
                .getServer()
                .computeOnServer(
                        server -> Colony.anchor(server, ColonyAnchor.FUEL_PUMP).orElseThrow());
        Vec3 feet = Vec3.atBottomCenterOf(pump).add(0, 0, 2);
        teleportLooking(singleplayer, feet, feet.add(0, 1.62, 0), Vec3.atCenterOf(pump));
        ClientWait.arrived(context, singleplayer.getServer());
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(pump)));
        ClientWait.screen(context, FuelPumpScreen.class);
        FuelPumpScreen screen = context.computeOnClient(client -> ClientSession.screen(client, FuelPumpScreen.class));
        typeOut(context, () -> screen.typewriter().done());
        still(context, "pump-sells-a-can");
        context.getInput().resizeWindow(NARROW_WINDOW_WIDTH, NARROW_WINDOW_HEIGHT);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the window resizes
        resizedStill(context, "pump-at-320-by-240");
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(SETTLE_TICKS); // tick-wait: and back
        context.clickScreenButton("CAN $50");
        ClientWait.until(context, "a can in the pack", client -> FuelCan.carriesOne(ClientSession.player(client)));
        still(context, "pump-offers-to-fill-it");
        context.clickScreenButton("FILL CAN");
        ClientWait.until(context, "fuel in the can", client -> FuelCan.carriesFuel(ClientSession.player(client)));
        still(context, "pump-can-filled");
        context.setScreen(() -> null);
        singleplayer.getServer().runOnServer(server -> {
            ItemStack can = player(server).getInventory().getNonEquipmentItems().stream()
                    .filter(stack -> FuelCan.litres(stack) > 0f)
                    .findFirst()
                    .orElseThrow();
            player(server).setItemInHand(InteractionHand.MAIN_HAND, can.copy());
            can.setCount(0);
        });
        quiet(context);
        screenshot(context, "can-in-the-hand");
    }

    private void inThePack(ClientGameTestContext context) {
        context.getInput().pressKey(options -> options.keyInventory);
        ClientWait.screen(context, InventoryScreen.class);
        double[] at = context.computeOnClient(client -> {
            InventoryScreen screen = ClientSession.screen(client, InventoryScreen.class);
            return screen.getMenu().slots.stream()
                    .filter(slot -> FuelCan.litres(slot.getItem()) > 0f)
                    .map(slot -> new double[] {
                        ContainerScreenFields.intField(screen, "leftPos") + slot.x + 8,
                        ContainerScreenFields.intField(screen, "topPos") + slot.y + 8
                    })
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no filled can in the pack"));
        });
        ClientCursor.moveTo(context, at[0], at[1]);
        context.waitTicks(4); // tick-wait: the tooltip shows on the next frames
        screenshot(context, "can-tooltip");
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        context.waitTicks(4); // tick-wait: the screen closes
    }

    private void strandedDeep(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            stoneChamber(
                    one,
                    X,
                    Z,
                    FLOOR_Y,
                    new BlockPos(X - 3, FLOOR_Y + 4, Z - 5),
                    new BlockPos(X + 3, FLOOR_Y + 4, Z - 5),
                    new BlockPos(X - 5, FLOOR_Y + 4, Z),
                    new BlockPos(X + 5, FLOOR_Y + 4, Z));
            player(server).teleportTo(one, X + 0.5, FLOOR_Y, Z + 3.5, Set.of(), NORTH, 0f, true);
        });
        ClientWait.arrived(context, singleplayer.getServer());
        int id = singleplayer.getServer().computeOnServer(server -> {
            ServerLevel one = TestLayers.level(server, 1);
            PodEntity pod = TestEntities.create(PodRegistry.POD, one);
            pod.setPos(X + 0.5, FLOOR_Y, Z + 0.5);
            pod.setYRot(NORTH);
            one.addFreshEntity(pod);
            PodComponents.register(pod, charter(server));
            return pod.getId();
        });
        PodEntity pod = clientEntity(context, id, PodEntity.class);
        singleplayer.getServer().runOnServer(server -> {
            player(server).getInventory().clearContent();
            if (!player(server).startRiding(podOnServer(server, id), true, false)) {
                throw new AssertionError("the player could not board the pod");
            }
        });
        ClientWait.until(
                context,
                "the player aboard",
                client -> ClientSession.player(client).getVehicle() == pod);
        quiet(context);
        // Run dry by its own tick, as a pilot runs one dry, so the crew's line is the real one.
        singleplayer.getServer().runOnServer(server -> podOnServer(server, id).setFuel(0f));
        ClientWait.until(context, "the pod stranded", client -> pod.stranded());
        context.waitTicks(SETTLE_TICKS); // tick-wait: the chat line and the readout are drawn
        screenshot(context, "dry-pod-warning-and-the-crews-line");
        singleplayer
                .getServer()
                .runOnServer(server -> player(server).getInventory().setItem(0, FuelCan.full()));
        ClientWait.until(context, "the can aboard", client -> FuelCan.carriesFuel(ClientSession.player(client)));
        quiet(context);
        screenshot(context, "dry-pod-with-a-can-aboard");

        singleplayer.getServer().runOnServer(server -> {
            player(server).stopRiding();
            player(server)
                    .teleportTo(TestLayers.level(server, 1), X + 0.5, FLOOR_Y, Z + 3.5, Set.of(), NORTH, 0f, true);
            player(server).getInventory().setSelectedSlot(0);
        });
        ClientWait.until(
                context,
                "the player out",
                client -> ClientSession.player(client).getVehicle() == null);
        quiet(context);
        screenshot(context, "can-before-the-stranded-pod");
        rightClick(context, pod);
        ClientWait.until(context, "the pod awake", client -> !pod.stranded());
        context.waitTicks(4); // tick-wait: the line over the hotbar is drawn
        screenshot(context, "can-poured-into-the-stranded-pod");
    }

    /** Clears the story boxes and the chat, which would cover what the shot is about. */
    private static void quiet(ClientGameTestContext context) {
        context.waitTicks(SETTLE_TICKS); // tick-wait: the lines of the last step have come
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.hud.getChat().clearMessages(false);
        });
        context.waitTicks(4); // tick-wait: the next frames are drawn without them
    }

    private static CharterId charter(MinecraftServer server) {
        return Charters.charterOfOrThrow(server, player(server).getUUID())
                .orElseThrow()
                .id();
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }
}
