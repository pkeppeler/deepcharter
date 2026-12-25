package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.ore.SlagBrick;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLining;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.Brickworks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.FittedPods;
import io.github.pkeppeler.deepcharter.test.support.LiningStocks;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartLabel;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * Evidence scenario "larger-slag-rack" (#2311): the upgrade terminal's page of the slag rack; the pod screen of a Mole
 * with the stock rack full, with the larger one full, and with the stock rack again while it holds what the larger one
 * did, each in the wide layout and at 320 x 240; and the ore processor's title row with the larger rack. The scenario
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
            processorRow(context, singleplayer);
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

    private void processorRow(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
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
                    "the larger rack on the title row",
                    client -> screen.bricksLine().contains("48/48")
                            && screen.typewriter().done(),
                    client -> "brick line '" + screen.bricksLine() + "'");
            clearToasts(context);
            shoot(context, window, "larger-slag-rack-processor");
            close(context);
        }
        context.getInput().resizeWindow(WIDE[0], WIDE[1]);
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
