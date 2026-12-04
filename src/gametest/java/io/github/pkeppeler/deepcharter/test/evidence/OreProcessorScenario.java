package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence scenario "m2-ore-processor" for #68: a charter with an empty account opens its repaired ore processor, sells the ore in
 * a parked pod's bay, then the ore it carries, and the account in the corner of the HUD and on the screen climbs with each sale.
 * Before the sales it shows the price list at GUI scale 4 and in a 320 x 240 window (#1685).
 */
public class OreProcessorScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 45;
    private static final int HOLD_FRAMES = 8;

    @Override
    protected String name() {
        return "m2-ore-processor";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            BlockPos processor = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (Charters.found(server, player.getUUID(), "Riggs and Sons").isPresent()) {
                    throw new AssertionError("founding should succeed");
                }
                BlockPos at = player.blockPosition().relative(Direction.EAST, 2);
                server.overworld()
                        .setBlock(at, TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(), 3);
                RepairState state = RepairState.get(server);
                for (TerminalType type : List.of(TerminalTypes.FUEL_PUMP, TerminalTypes.ORE_PROCESSOR)) {
                    type.parts().forEach(part -> state.insert(type, part));
                }
                player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
                player.getInventory().add(OreRegistry.stack(OreType.SILVERIUM));
                PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
                pod.setPos(player.position().add(0, 0, 4));
                server.overworld().addFreshEntity(pod);
                pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.GOLDIUM));
                pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.PLATINIUM));
                return at;
            });

            ClientWait.until(
                    context, "the account line", client -> AccountHud.text().isPresent());
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
            ClientWait.screen(context, OreProcessorScreen.class);
            OreProcessorScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !screen.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            hold(context);
            screenshot(context, "processor-before-sale");
            // #1685: the ten-line price list at GUI scale 4 and in the smallest window, where the order heading may
            // turn into a button; then back to the default window.
            for (int[] size : new int[][] {{1708, 960, 4}, {320, 240, 1}}) {
                context.getInput().resizeWindow(size[0], size[1]);
                context.runOnClient(client -> client.options.guiScale().set(size[2]));
                hold(context);
                screenshot(context, "processor-%dx%d-gui%d".formatted(size[0], size[1], size[2]));
            }
            context.getInput().resizeWindow(854, 480);
            context.runOnClient(client -> client.options.guiScale().set(2));
            hold(context);

            long cargo = (long) OreType.GOLDIUM.value() + OreType.PLATINIUM.value();
            context.clickScreenButton("SELL ALL POD CARGO");
            ClientWait.until(
                    context,
                    "an account line ending $" + cargo,
                    client -> AccountHud.text()
                            .map(text -> text.getString().replace(",", "").endsWith("$" + cargo))
                            .orElse(false),
                    client -> "the account line "
                            + AccountHud.text().map(Component::getString).orElse("(none)"));
            hold(context);
            screenshot(context, "processor-after-cargo-sale");

            long total = cargo + OreType.IRONIUM.value() + OreType.SILVERIUM.value();
            context.clickScreenButton("SELL ALL CARRIED ORE");
            ClientWait.until(
                    context,
                    "an account line ending $" + total,
                    client -> AccountHud.text()
                            .map(text -> text.getString().replace(",", "").endsWith("$" + total))
                            .orElse(false),
                    client -> "the account line "
                            + AccountHud.text().map(Component::getString).orElse("(none)"));
            hold(context);
            screenshot(context, "processor-after-inventory-sale");

            // #1445: the withdraw list runs from the dearest ore down, as the price column does. The ore goes into the
            // pod after the screen's last view, so the processor is opened again to refresh it.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                PodEntity pod = server.overworld()
                        .getEntitiesOfClass(
                                PodEntity.class, player.getBoundingBox().inflate(8))
                        .getFirst();
                for (OreType ore : List.of(OreType.IRONIUM, OreType.CICATRIUM, OreType.GOLDIUM, OreType.IRONIUM)) {
                    pod.cargo().tryAdd(pod, OreRegistry.stack(ore));
                }
            });
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
            ClientWait.until(
                    context,
                    "the screen listing the pod's three ores",
                    client -> screen.cargo().size() == 3,
                    client -> "cargo " + screen.cargo());
            context.clickScreenButton("WITHDRAW ORE");
            hold(context);
            screenshot(context, "processor-withdraw-by-price");
            context.setScreen(() -> null);
            hold(context);
            screenshot(context, "account-hud");
        }
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
