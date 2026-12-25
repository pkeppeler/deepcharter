package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetScreen;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.Brickworks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "larger-slag-rack" (#2311): the upgrade terminal's page of the slag rack; the pod screen of a Mole
 * with the stock rack full, with the larger one full, and with the stock rack again while it holds what the larger one
 * did, each in the wide layout and at 320 x 240; the ore processor's title row with the larger rack, alone and beside a
 * stock one; the part's spec sheet; and what Move Parts says when the rack moves from under its bricks. The scenario
 * "pod-liner" shows a liner that burns bricks out of the larger rack.
 */
public class LargerSlagRackScenario extends EvidenceScenario {
    /** The default window, and one whose GUI is 320 x 240. */
    private static final int[] WIDE = {854, 480};

    private static final int[] NARROW = {640, 480};
    /** More than any text takes to type out. */
    private static final double TYPING_SECONDS = 3600;

    private static final int SPOIL = 30;

    @Override
    protected String name() {
        return "larger-slag-rack";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UpgradeTerminalClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);
            terminalPage(context, scene);

            int stock = PodLining.rackSize(0);
            int larger = PodLining.rackSize(1);
            withPod(singleplayer, scene, (pod, charter) -> {
                fit(pod, charter, ComponentTrack.FUEL_TANK);
                fit(pod, charter, ComponentTrack.SPOIL_HOPPER);
                fit(pod, charter, ComponentTrack.LINER);
                PodLining.modify(pod, state -> LiningStocks.state(SPOIL, stock, 0, false, false));
            });
            podScreen(context, singleplayer, scene, "stock", false);
            withPod(singleplayer, scene, (pod, charter) -> {
                fit(pod, charter, ComponentTrack.BRICK_RACK);
                PodLining.modify(pod, state -> LiningStocks.state(SPOIL, larger, 0, false, false));
            });
            podScreen(context, singleplayer, scene, "larger", false);
            processorRow(context, singleplayer, "larger-slag-rack-processor", "48/48");
            // A Mole with a stock rack beside it.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity pod = TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
                PodEntity beside = TestEntities.create(PodRegistry.POD, server.overworld());
                beside.setPos(pod.position().add(0, 0, 3));
                server.overworld().addFreshEntity(beside);
                PodComponents.register(
                        beside, PodComponents.registration(pod).orElseThrow().owner());
                PodLining.modify(beside, state -> LiningStocks.state(0, stock, 0, false, false));
            });
            processorRow(context, singleplayer, "larger-slag-rack-processor-two-pods", "72/72");
            singleplayer
                    .getServer()
                    .runOnServer(server -> server
                            .overworld()
                            .getEntitiesOfClass(
                                    PodEntity.class,
                                    TestEntities.require(server.overworld(), scene.pod(), PodEntity.class)
                                            .getBoundingBox()
                                            .inflate(8))
                            .stream()
                            .filter(pod -> !pod.getUUID().equals(scene.pod()))
                            .forEach(pod ->
                                    PodLining.modify(pod, state -> LiningStocks.state(0, larger, 0, false, false))));
            processorRow(context, singleplayer, "larger-slag-rack-processor-over", "48/24");
            // As Move Parts leaves the smaller pod: without the part, and with the bricks.
            withPod(
                    singleplayer,
                    scene,
                    (pod, charter) -> Versioned.modifyOrThrow(pod, PodComponents.STATE, state -> {
                        Map<ComponentTrack, PartLabel> parts = new EnumMap<>(state.parts());
                        parts.remove(ComponentTrack.BRICK_RACK);
                        return new PodComponents.State(state.registration(), parts);
                    }));
            podScreen(context, singleplayer, scene, "over", true);
            specSheet(context);
            movesFromUnderItsBricks(context, singleplayer);
        }
    }

    private void terminalPage(ClientGameTestContext context, UpgradeTerminalClientTest.Scene scene) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
        ClientWait.screen(context, UpgradeScreen.class);
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        context.runOnClient(client -> UpgradeShown.reveal(screen, ComponentTrack.BRICK_RACK));
        context.clickScreenButton("SLAG RACK  T0");
        ClientWait.until(
                context,
                "the slag rack's page",
                client -> UpgradeShown.isChosen(screen, ComponentTrack.BRICK_RACK)
                        && screen.typewriter().done());
        clearToasts(context);
        still(context, "larger-slag-rack-terminal");
        context.runOnClient(client -> screen.resize(320, 240));
        still(context, "larger-slag-rack-terminal-320");
        close(context);
    }

    /** Stills of the pod screen in both layouts. With {@code refused} a brick is put on the rack first. */
    private void podScreen(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            UpgradeTerminalClientTest.Scene scene,
            String what,
            boolean refused) {
        int id = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.getInventory().clearContent();
            player.getInventory().add(new ItemStack(SlagBrick.item(), 5));
            return TestEntities.require(server.overworld(), scene.pod(), PodEntity.class)
                    .getId();
        });
        PodScreen screen = FittedPods.openScreen(context, singleplayer, id);
        ClientWait.until(
                context, "the bricks in the rack", client -> screen.getMenu().bricks() > 0);
        if (refused) {
            SlotClicks.click(context, screen, SlotClicks.inventorySlot(context, screen, SlagBrick.item()));
            SlotClicks.click(
                    context,
                    screen,
                    context.computeOnClient(client -> screen.getMenu().rackSlot(1)));
        }
        context.runOnClient(client -> screen.typewriter().advance(TYPING_SECONDS));
        for (int[] window : new int[][] {WIDE, NARROW}) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.waitTicks(3);
            clearToasts(context);
            shoot(context, window, "larger-slag-rack-" + what);
        }
        context.getInput().resizeWindow(WIDE[0], WIDE[1]);
        close(context);
    }

    private void processorRow(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, String name, String racks) {
        BlockPos processor = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Brickworks.wake(server);
            BlockPos at = player.blockPosition().relative(Direction.NORTH, 2);
            server.overworld().setBlock(at, TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(), 3);
            return at;
        });
        for (int[] window : new int[][] {WIDE, NARROW}) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.waitTicks(3);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
            ClientWait.screen(context, OreProcessorScreen.class);
            OreProcessorScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            ClientWait.until(
                    context,
                    "the racks on the title row",
                    client -> screen.bricksLine().contains(racks)
                            && screen.typewriter().done(),
                    client -> "brick line '" + screen.bricksLine() + "'");
            clearToasts(context);
            shoot(context, window, name);
            close(context);
        }
        context.getInput().resizeWindow(WIDE[0], WIDE[1]);
    }

    private void specSheet(ClientGameTestContext context) {
        context.setScreen(() -> new SpecSheetScreen(ComponentItems.item(ComponentTrack.BRICK_RACK)));
        context.waitTicks(3);
        clearToasts(context);
        still(context, "larger-slag-rack-spec-sheet");
        context.setScreen(() -> null);
    }

    /** At the colony's hangar, a Mole's full larger rack moves to a Prospector: chat says what became of the bricks. */
    private void movesFromUnderItsBricks(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runCommand("time set noon");
        BlockPos console = singleplayer
                .getServer()
                .computeOnServer(server -> HangarConsole.find(server).orElseThrow());
        Vec3 at = Vec3.atBottomCenterOf(console.west(2));
        teleportLooking(singleplayer, at, at.add(0, 1.62, 0), Vec3.atCenterOf(console));
        ClientWait.arrived(context, singleplayer.getServer());
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                    .orElseThrow()
                    .id();
            // Move Parts takes exactly two pods in its reach.
            server.overworld()
                    .getEntitiesOfClass(PodEntity.class, player.getBoundingBox().inflate(64))
                    .forEach(PodEntity::discard);
            for (EntityType<PodEntity> type : List.of(PodRegistry.POD, PodRegistry.PROSPECTOR)) {
                PodEntity pod = TestEntities.create(type, server.overworld());
                pod.setPos(at.add(-3, 0, type == PodRegistry.POD ? -3 : 3));
                server.overworld().addFreshEntity(pod);
                PodComponents.register(pod, charter);
                if (type == PodRegistry.POD) {
                    fit(pod, charter, ComponentTrack.BRICK_RACK);
                    PodLining.modify(pod, state -> LiningStocks.state(0, PodLining.rackSize(1), 0, false, false));
                }
            }
        });
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        typeOut(context, () -> screen.typewriter().done());
        context.clickScreenButton("MOVE PARTS");
        context.waitTicks(10);
        context.setScreen(() -> null);
        // The welcome would stand over the chat.
        context.runOnClient(client -> TransmissionOverlay.reset());
        clearToasts(context);
        still(context, "larger-slag-rack-moved");
        boolean moved = singleplayer
                .getServer()
                .computeOnServer(server -> server
                        .overworld()
                        .getEntitiesOfClass(
                                PodEntity.class,
                                server.getPlayerList()
                                        .getPlayers()
                                        .getFirst()
                                        .getBoundingBox()
                                        .inflate(64))
                        .stream()
                        .anyMatch(pod -> pod.getType() == PodRegistry.PROSPECTOR
                                && PodLining.rackSize(pod) == PodLining.rackSize(1)));
        if (!moved) {
            throw new AssertionError("the larger rack should be on the Prospector");
        }
    }

    private static void fit(PodEntity pod, CharterId charter, ComponentTrack track) {
        PodComponents.install(
                pod,
                ComponentItems.mint(
                        Objects.requireNonNull(pod.level().getServer(), "the pod is the server's"), track, 1, charter));
    }

    private static void withPod(
            TestSingleplayerContext singleplayer,
            UpgradeTerminalClientTest.Scene scene,
            BiConsumer<PodEntity, CharterId> change) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity pod = TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
            change.accept(pod, PodComponents.registration(pod).orElseThrow().owner());
        });
    }

    private void shoot(ClientGameTestContext context, int[] window, String name) {
        if (window == WIDE) {
            still(context, name);
        } else {
            resizedStill(context, name + "-320");
        }
    }

    private static void clearToasts(ClientGameTestContext context) {
        context.runOnClient(client -> client.gui.toastManager().clear());
    }

    private static void close(ClientGameTestContext context) {
        context.runOnClient(client -> ClientSession.player(client).closeContainer());
        ClientWait.until(context, "the screen closed", client -> client.gui.screen() == null);
    }
}
