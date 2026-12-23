package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.market.AccountHud;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TownPowers;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;

/**
 * Evidence for #2272 and #2277: a charter in debt. The money line says what is owed, the ore processor says on its sell
 * buttons how a sale divides, and after the press how it did.
 */
public class DebtMoneyScenario extends EvidenceScenario {
    @Override
    protected String name() {
        return "debt-money";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos processor = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (Charters.found(server, player.getUUID(), "Riggs and Sons").isPresent()
                        || Charters.borrow(
                                        server,
                                        Charters.findByName(server, "Riggs and Sons")
                                                .orElseThrow()
                                                .id(),
                                        2_000)
                                .isPresent()) {
                    throw new AssertionError("founding and borrowing should succeed");
                }
                BlockPos at = player.blockPosition().relative(Direction.EAST, 2);
                server.overworld()
                        .setBlock(at, TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(), 3);
                TownPowers.switchOn(server);
                PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
                pod.setPos(player.position().add(0, 0, 4));
                server.overworld().addFreshEntity(pod);
                pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.GOLDIUM));
                pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.PLATINIUM));
                return at;
            });
            ClientWait.until(
                    context, "the money line", client -> AccountHud.text().isPresent());
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
            });
            still(context, "money-line-in-debt");

            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
            ClientWait.screen(context, OreProcessorScreen.class);
            OreProcessorScreen screen =
                    context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
            typeOut(context, () -> screen.typewriter().done());
            context.runOnClient(client -> client.gui.toastManager().clear());
            still(context, "processor-before-sale-in-debt");
            context.clickScreenButton("SELL ALL POD CARGO");
            ClientWait.until(
                    context,
                    "the screen saying how the sale divided",
                    client -> screen.typewriter().text().endsWith("OWED.")
                            && screen.typewriter().done(),
                    client -> screen.typewriter().text());
            context.runOnClient(client -> client.gui.toastManager().clear());
            still(context, "processor-after-sale-in-debt");
            context.setScreen(() -> null);
        }
    }
}
