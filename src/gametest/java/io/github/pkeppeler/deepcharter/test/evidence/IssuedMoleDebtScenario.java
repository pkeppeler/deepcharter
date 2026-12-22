package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "issued-mole-debt" for #2196: a new hire founds a charter and MOLE-0001 is issued to them
 * in the hangar bay, with its chat line. With $0 and the Mole a wreck, the console still sells a rescue tug, on Company
 * credit: the console's account line and the sidebar show the debt. Then ore is sold at the processor and half of it
 * pays the debt.
 *
 * <p>SHORTCUT: the account is emptied, the Mole's hull is zeroed where it stands, and the ore processor's repair parts
 * are put straight into the repair state.
 */
public class IssuedMoleDebtScenario extends EvidenceScenario {
    private static final int WAIT_TICKS = 400;
    private static final int SETTLE_TICKS = 40;

    @Override
    protected String name() {
        return "issued-mole-debt";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos console = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = player(server);
                player.setPermanentlyInvulnerable(true);
                player.getInventory().clearContent();
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
                return HangarConsole.find(server).orElseThrow(() -> new AssertionError("no hangar console"));
            });
            stand(singleplayer, console, Vec3.atCenterOf(console));
            await(context, singleplayer, server -> HangarPods.derelict(server).isPresent());
            Vec3 bay = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> HangarPods.derelict(server).orElseThrow().position());
            stand(singleplayer, console, bay.add(0, 1, 0));
            context.waitTicks(SETTLE_TICKS); // tick-wait: the chunks and the pod's model settle for the still
            singleplayer.getServer().runOnServer(server -> {
                if (Charters.found(server, player(server).getUUID(), "First Hires")
                        .isPresent()) {
                    throw new AssertionError("founding should succeed");
                }
            });
            await(
                    context,
                    singleplayer,
                    server -> HangarData.get(server)
                            .slotOf(player(server).getUUID())
                            .isPresent());
            context.waitTicks(SETTLE_TICKS); // tick-wait: the Mole and its chat line reach the client
            dismissTransmission(context);
            still(context, "the-issued-mole-in-the-bay");

            singleplayer.getServer().runOnServer(server -> {
                Charter charter = Charters.charterOfOrThrow(
                                server, player(server).getUUID())
                        .orElseThrow();
                if (charter.account() > 0) {
                    Charters.spend(server, charter.id(), charter.account());
                }
                PodEntity mole = HangarPods.derelict(server).orElseThrow();
                mole.damageHull(mole.maxHull());
            });
            openHangar(context, console);
            still(context, "a-wreck-and-no-money");

            context.clickScreenButton("TUG: $" + Money.format(HangarTuning.DEFAULT.tugPrice()));
            await(context, singleplayer, server -> debt(server) > 0);
            context.waitTicks(SETTLE_TICKS); // tick-wait: the new view and the account reach the screen
            still(context, "a-tug-on-debt");
            context.setScreen(() -> null);
            stand(singleplayer, console, bay.add(0, 1, 0));
            context.waitTicks(SETTLE_TICKS); // tick-wait: the chat line and the sidebar draw over the world
            dismissTransmission(context);
            still(context, "the-sidebar-shows-the-debt");

            BlockPos processor = singleplayer.getServer().computeOnServer(server -> {
                for (TerminalType type : List.of(TerminalTypes.FUEL_PUMP, TerminalTypes.ORE_PROCESSOR)) {
                    type.parts().forEach(part -> RepairState.get(server).insert(type, part));
                }
                player(server).getInventory().add(new ItemStack(OreRegistry.item(OreType.IRONIUM), 4));
                return Colony.anchor(server, ColonyAnchor.ORE_PROCESSOR).orElseThrow();
            });
            stand(singleplayer, processor, Vec3.atCenterOf(processor));
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(processor)));
            ClientWait.screen(context, OreProcessorScreen.class);
            long owed = singleplayer.getServer().computeOnServer(IssuedMoleDebtScenario::debt);
            context.runOnClient(client -> ClientPlayNetworking.send(
                    new TerminalActionPayload(processor, OreProcessor.SELL_INVENTORY, new CompoundTag())));
            await(context, singleplayer, server -> debt(server) < owed);
            context.waitTicks(SETTLE_TICKS); // tick-wait: the new account line and the chat reach the client
            still(context, "half-of-the-sale-paid-the-debt");
            context.setScreen(() -> null);
            context.waitTicks(SETTLE_TICKS); // tick-wait: the chat line draws over the world
            dismissTransmission(context);
            still(context, "what-the-sale-paid");
        }
    }

    /** Takes the incoming panel off the screen, so the still shows the world, the chat and the sidebar. */
    private static void dismissTransmission(ClientGameTestContext context) {
        context.runOnClient(client -> TransmissionOverlay.reset());
        context.waitTicks(2);
    }

    private void openHangar(ClientGameTestContext context, BlockPos console) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        typeOut(context, () -> screen.typewriter().done());
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayers().getFirst();
    }

    private static long debt(MinecraftServer server) {
        return Charters.charterOfOrThrow(server, player(server).getUUID())
                .orElseThrow()
                .debt();
    }

    /** Stands the player two blocks west of {@code terminal}, looking at {@code target}. */
    private static void stand(TestSingleplayerContext singleplayer, BlockPos terminal, Vec3 target) {
        Vec3 at = Vec3.atBottomCenterOf(terminal.west(2));
        teleportLooking(singleplayer, at, at.add(0, 1.62, 0), target);
    }

    private static void await(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Predicate<MinecraftServer> condition) {
        for (int tick = 0; tick < WAIT_TICKS; tick++) {
            if (singleplayer.getServer().computeOnServer(condition::test)) {
                return;
            }
            context.waitTicks(1);
        }
        throw new AssertionError("the server did not reach the awaited state in " + WAIT_TICKS + " ticks");
    }
}
