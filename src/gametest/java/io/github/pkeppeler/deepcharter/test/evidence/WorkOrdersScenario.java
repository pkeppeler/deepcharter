package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.market.WorkOrder;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "m2-work-orders" for #80: the Founder statue stands in the colony square without its hands. A charter opens
 * the colony's ore processor, sees the work order "Restore the Founder's hands", hands in four Bronzium and then the six still
 * owed, and the statue's hands appear.
 */
public class WorkOrdersScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 8;
    private static final int SETTLE_TICKS = 60;
    private static final int FIRST_HAND_IN = 4;

    @Override
    protected String name() {
        return "m2-work-orders";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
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
                TownPowers.switchOn(server);
                return Colony.placed(server)
                        .orElseThrow(() -> new AssertionError("the colony was not built when the world started"));
            });
            BlockPos processor = TestColony.anchor(colony, ColonyAnchor.ORE_PROCESSOR);
            // The Host's raised hand is near the top of him: his plinth is 5 blocks high and he stands 10. Seen from
            // the south street.
            Vec3 hands = Vec3.atCenterOf(colony.center()).add(0, 12, 0);
            Vec3 statueViewpoint = Vec3.atBottomCenterOf(colony.center()).add(0, 1, 12);
            Direction front = singleplayer
                    .getServer()
                    .computeOnServer(server -> server.overworld()
                            .getBlockState(processor)
                            .getValue(BlockStateProperties.HORIZONTAL_FACING));
            Vec3 terminalViewpoint = Vec3.atBottomCenterOf(processor.relative(front, 2));

            stand(singleplayer, statueViewpoint, hands);
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, "statue-without-hands");
            hold(context);

            stand(singleplayer, terminalViewpoint, Vec3.atCenterOf(processor));
            context.waitTicks(SETTLE_TICKS);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
            ClientWait.screen(context, OreProcessorScreen.class);
            OreProcessorScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            typeOut(context, () -> screen.typewriter().done());
            still(context, "work-order-on-the-terminal");

            give(singleplayer, FIRST_HAND_IN);
            String firstDelivery = context.computeOnClient(client -> firstDelivery());
            context.clickScreenButton("DELIVER BRONZIUM");
            ClientWait.until(
                    context,
                    "the last order line " + firstDelivery,
                    client -> screen.orderLines().getLast().equals(firstDelivery),
                    client -> "the order lines " + screen.orderLines());
            still(context, "partial-delivery");

            give(singleplayer, WorkOrder.FOUNDERS_HANDS.quantity() - FIRST_HAND_IN);
            context.clickScreenButton("DELIVER BRONZIUM");
            ClientWait.until(
                    context,
                    "the last order line ending DONE",
                    client -> screen.orderLines().getLast().endsWith("DONE"),
                    client -> "the order lines " + screen.orderLines());
            still(context, "order-done");
            context.setScreen(() -> null);

            stand(singleplayer, statueViewpoint, hands);
            context.waitTicks(SETTLE_TICKS);
            screenshot(context, "statue-with-hands-restored");
            hold(context);
        }
    }

    /** The order's line on the terminal after the first hand-in. */
    private static String firstDelivery() {
        WorkOrder order = WorkOrder.FOUNDERS_HANDS;
        return Component.translatable(
                        "screen.deepcharter.processor.order",
                        FIRST_HAND_IN,
                        order.quantity(),
                        order.oreName().getString().toUpperCase(Locale.ROOT),
                        Money.format(order.reward()))
                .getString();
    }

    private static void give(TestSingleplayerContext singleplayer, int count) {
        singleplayer.getServer().runOnServer(server -> {
            for (int i = 0; i < count; i++) {
                server.getPlayerList().getPlayers().getFirst().getInventory().add(OreRegistry.stack(OreType.BRONZIUM));
            }
        });
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }

    /** Puts the player on the ground at {@code at} in the overworld, looking at {@code target}. */
    private static void stand(TestSingleplayerContext singleplayer, Vec3 at, Vec3 target) {
        Vec3 eye = at.add(0, 1.62, 0);
        Aim aim = Aim.from(eye, target);
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(server.overworld(), at.x, at.y, at.z, Set.of(), aim.yaw(), aim.pitch(), true));
    }
}
