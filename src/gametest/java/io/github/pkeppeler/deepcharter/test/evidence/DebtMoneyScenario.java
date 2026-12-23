package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.CharterSidebarHud;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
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
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 *  Evidence for #2272, #2266 and #2277 at the default window: the money line of a charter in debt (on foot, with chat
 * open, with an off-hand item and in the seat), two charters with the sidebar on and hidden, and the ore processor
 * before a sale, after it and once the debt is cleared. The stills at 320 x 240 are DebtMoneyClientTest's.
 */
public class DebtMoneyScenario extends EvidenceScenario {
    private static final String CHARTER = "Riggs and Sons";
    /** Frames a state is held for, so that the GIF can be read. */
    private static final int HOLD = 36;

    @Override
    protected String name() {
        return "debt-money";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            try {
                record(context, singleplayer);
            } finally {
                CharterSidebarHud.setHidden(false);
                context.setScreen(() -> null);
            }
        }
    }

    private void record(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        BlockPos processor = singleplayer.getServer().computeOnServer(DebtMoneyScenario::setUp);
        ClientWait.until(context, "the charter", client -> ClientCharter.view().isPresent());
        show(context, "line");

        context.setScreen(() -> new ChatScreen("", false));
        show(context, "line-chat-open");
        context.setScreen(() -> null);

        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TORCH, 16)));
        show(context, "line-off-hand");

        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = server.overworld()
                    .getEntitiesOfClass(PodEntity.class, player.getBoundingBox().inflate(8))
                    .getFirst();
            if (!player.startRiding(pod)) {
                throw new AssertionError("the player should mount the pod");
            }
        });
        show(context, "line-seated");
        singleplayer
                .getServer()
                .runOnServer(
                        server -> server.getPlayerList().getPlayers().getFirst().stopRiding());

        singleplayer.getServer().runOnServer(server -> {
            if (Charters.found(server, UUID.randomUUID(), "Night Shift").isPresent()) {
                throw new AssertionError("founding should succeed");
            }
        });
        show(context, "two-charters-sidebar-on");
        CharterSidebarHud.setHidden(true);
        show(context, "two-charters-sidebar-hidden");

        OreProcessorScreen screen = open(context, processor);
        show(context, "processor-before-sale-in-debt");
        context.clickScreenButton("SELL ALL POD CARGO");
        ClientWait.until(
                context,
                "the screen saying how the sale divided",
                client -> screen.typewriter().text().endsWith("OWED.")
                        && screen.typewriter().done(),
                client -> screen.typewriter().text());
        show(context, "processor-after-sale-in-debt");

        // All but the last $10 is paid off, so the next sale clears it.
        singleplayer.getServer().runOnServer(server -> {
            Charter charter = Charters.findByName(server, CHARTER).orElseThrow();
            if (Charters.sell(server, charter.id(), 2 * (charter.debt() - 10)).isPresent()) {
                throw new AssertionError("selling should succeed");
            }
        });
        OreProcessorScreen again = open(context, processor);
        context.clickScreenButton("SELL ALL CARRIED CARGO");
        ClientWait.until(
                context,
                "the debt cleared",
                client -> again.typewriter().text().endsWith("DEBT CLEARED.")
                        && again.typewriter().done(),
                client -> again.typewriter().text());
        show(context, "processor-debt-cleared");
    }

    /** Holds what is on screen for the recording, without popups over it, and takes a still of it. */
    private void show(ClientGameTestContext context, String name) {
        context.waitTicks(20); // tick-wait: the server's change reaches the client's HUD and screen
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        tickFrames(context, HOLD);
        still(context, name);
    }

    private static OreProcessorScreen open(ClientGameTestContext context, BlockPos processor) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
        ClientWait.screen(context, OreProcessorScreen.class);
        OreProcessorScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, OreProcessorScreen.class));
        ClientWait.until(
                context,
                "the processor typed out",
                client -> screen.typewriter().done(),
                client -> screen.typewriter().text());
        return screen;
    }

    private static BlockPos setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        if (Charters.found(server, player.getUUID(), CHARTER).isPresent()
                || Charters.borrow(
                                server,
                                Charters.findByName(server, CHARTER)
                                        .orElseThrow()
                                        .id(),
                                2_000)
                        .isPresent()) {
            throw new AssertionError("founding and borrowing should succeed");
        }
        BlockPos at = player.blockPosition().relative(Direction.EAST, 2);
        server.overworld().setBlock(at, TerminalTypes.ORE_PROCESSOR.block().defaultBlockState(), 3);
        TownPowers.switchOn(server);
        player.getInventory().add(OreRegistry.stack(OreType.IRONIUM));
        player.getInventory().add(OreRegistry.stack(OreType.SILVERIUM));
        PodEntity pod = TestEntities.create(PodRegistry.POD, server.overworld());
        pod.setPos(player.position().add(0, 0, 4));
        server.overworld().addFreshEntity(pod);
        pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.GOLDIUM));
        pod.cargo().tryAdd(pod, OreRegistry.stack(OreType.PLATINIUM));
        return at;
    }
}
