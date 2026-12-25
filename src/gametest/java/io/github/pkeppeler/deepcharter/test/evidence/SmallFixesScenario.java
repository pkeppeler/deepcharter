package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarPaintScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.market.ProcessorView;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.market.WorkOrdersView;
import io.github.pkeppeler.deepcharter.pod.HullPaint;
import io.github.pkeppeler.deepcharter.terminal.PodChoice;
import io.github.pkeppeler.deepcharter.terminal.TerminalFeature;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.terminal.TerminalView;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarViews;
import io.github.pkeppeler.deepcharter.test.support.OpenGround;
import io.github.pkeppeler.deepcharter.test.support.TerminalPanelScene;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;

/**
 * Evidence scenario "small-fixes" for #2217: the ore processor's order pager at 320 wide, and a paint's tip in the
 * paint shop of a charter in debt.
 * A still of each.
 */
public class SmallFixesScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "small-fixes";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            OpenGround.prepare(context, singleplayer.getServer());
            singleplayer.getServer().runOnServer(TerminalPanelScene::setUp);
            singleplayer.getServer().runOnServer(server -> {
                UUID player = server.getPlayerList().getPlayers().getFirst().getUUID();
                Charter charter = Charters.charterOfOrThrow(server, player).orElseThrow();
                TestMoney.borrow(server, charter.id(), 5_000).ifPresent(refusal -> {
                    throw new IllegalStateException("borrowing: " + refusal);
                });
            });
            context.waitTicks(10);
            // The narrowest GUI, with a long order and a second one, so the orders take two pages.
            TerminalView orders = new TerminalView(
                    BlockPos.ZERO,
                    TerminalTypes.ORE_PROCESSOR.id(),
                    Optional.<TerminalFeature>of(new ProcessorView(
                            new WorkOrdersView(
                                    true,
                                    List.of(
                                            new WorkOrdersView.Entry(WorkOrder.FOUNDERS_HANDS, 0, 0),
                                            new WorkOrdersView.Entry(WorkOrder.MORALE_INITIATIVE, 0, 0)),
                                    false),
                            List.of(),
                            Optional.of(new ProcessorView.Bricks(48, 48, Optional.empty(), 36 * 64)),
                            ProcessorView.Sales.NONE)),
                    List.of(),
                    PodChoice.NONE);
            context.setScreen(() -> new OreProcessorScreen(orders));
            OreProcessorScreen processor =
                    context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            context.runOnClient(client -> processor.resize(320, 240));
            typeOut(context, () -> processor.typewriter().done());
            frame(context);
            screenshot(context, "ore-processor-320");
            context.setScreen(() -> null);

            PodChoice.Option pod = new PodChoice.Option(UUID.randomUUID(), "MOLE-0002", Optional.of(HullPaint.PLUM));
            TerminalView shop = new TerminalView(
                    BlockPos.ZERO,
                    HangarTerminal.TYPE.id(),
                    Optional.<TerminalFeature>of(HangarViews.of(
                            HangarView.MoleState.WORKING, HangarView.PaintOffer.FREE, HangarView.Job.NONE)),
                    List.of(),
                    new PodChoice(List.of(pod), Optional.of(pod.id())));
            context.setScreen(() -> new HangarPaintScreen(shop));
            ClientWait.screen(context, HangarPaintScreen.class);
            HangarPaintScreen paintShop =
                    context.computeOnClient(client -> ClientSession.screen(client, HangarPaintScreen.class));
            typeOut(context, () -> paintShop.typewriter().done());
            double[] row = context.computeOnClient(client -> {
                HangarPaintScreen paint = ClientSession.screen(client, HangarPaintScreen.class);
                CrtButton button = paint.children().stream()
                        .filter(child -> child instanceof CrtButton found
                                && found.getMessage().getString().equals("MOSS"))
                        .map(CrtButton.class::cast)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("no paint row"));
                return new double[] {button.getX() + button.getWidth() / 2.0, button.getY() + button.getHeight() / 2.0};
            });
            ClientCursor.moveTo(context, row[0], row[1]);
            context.waitTicks(5);
            frame(context);
            screenshot(context, "paint-shop-tip");
            context.setScreen(() -> null);
        }
    }
}
