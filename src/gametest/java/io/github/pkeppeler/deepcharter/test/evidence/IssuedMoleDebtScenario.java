package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.market.OreProcessorScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.hangar.HangarView;
import io.github.pkeppeler.deepcharter.market.Money;
import io.github.pkeppeler.deepcharter.market.OreProcessor;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "issued-mole-debt" for #2196: a new hire founds a charter and MOLE-0001 is issued to them
 * in the hangar bay, with its chat line, and is named among other pods. The Mole is wrecked with $0: the console's
 * screen, its armed write-off and the move to another charter follow. The console still sells a rescue tug, on debt:
 * the console and the sidebar show it. Then ore is sold at the processor, half of it pays the debt, and the upgrade
 * terminal shows the rest.
 *
 * <p>SHORTCUT: the account is emptied, the Mole's hull is zeroed where it stands, and the ore processor's repair parts
 * are put straight into the repair state.
 */
public class IssuedMoleDebtScenario extends EvidenceScenario {
    private static final int WAIT_TICKS = 400;
    private static final int SETTLE_TICKS = 40;
    /** The smallest GUI the game allows. */
    private static final int SMALL_WIDTH = 320;

    private static final int SMALL_HEIGHT = 240;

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

            // Other charters' pods stand in the bay too: looking at one's own Mole says which it is.
            List<PodEntity> others = singleplayer.getServer().computeOnServer(IssuedMoleDebtScenario::parkOthers);
            Vec3 beside = bay.add(-3.6, 0, 0);
            teleportLooking(singleplayer, beside, beside.add(0, 1.62, 0), bay.add(0, 1.9, 0));
            context.waitTicks(SETTLE_TICKS); // tick-wait: the pods and the label reach the screen
            dismissTransmission(context);
            still(context, "three-pods-and-mine-named");
            singleplayer.getServer().runOnServer(server -> others.forEach(PodEntity::discard));
            stand(singleplayer, console, bay.add(0, 1, 0));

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
            HangarScreen wrecked = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            context.runOnClient(client -> wrecked.resize(SMALL_WIDTH, SMALL_HEIGHT));
            context.waitTicks(2);
            still(context, "the-wreck-console-at-320-wide");
            context.runOnClient(client -> wrecked.resize(
                    client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()));
            context.clickScreenButton("WRITE OFF: $" + Money.format(HangarTuning.DEFAULT.writeOffCost()) + " DEBT");
            // tick-wait: the confirm button stays off this long, so a double click writes nothing off
            context.waitTicks(HangarView.CONFIRM_DELAY_TICKS + 10);
            still(context, "the-write-off-asks-to-confirm");
            context.setScreen(() -> null);

            // The pilot moves to another charter: the wreck goes with them, and its console serves it there.
            singleplayer.getServer().runOnServer(server -> {
                UUID id = player(server).getUUID();
                if (Charters.leave(server, id).isPresent()
                        || Charters.found(server, id, "Second Hires").isPresent()) {
                    throw new AssertionError("moving to another charter should succeed");
                }
            });
            context.waitTicks(SETTLE_TICKS); // tick-wait: the new charter and its T06 reach the client
            dismissTransmission(context);
            openHangar(context, console);
            context.runOnClient(client -> client.gui.toastManager().clear());
            context.waitTicks(2);
            still(context, "the-wreck-after-switching-charter");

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

            BlockPos upgrade = singleplayer.getServer().computeOnServer(server -> {
                TerminalTypes.UPGRADE_TERMINAL
                        .parts()
                        .forEach(part -> RepairState.get(server).insert(TerminalTypes.UPGRADE_TERMINAL, part));
                BlockPos anchor =
                        Colony.anchor(server, ColonyAnchor.UPGRADE_TERMINAL).orElseThrow();
                // A pod of the charter beside it, so the parts are listed.
                PodEntity served = TestEntities.create(PodRegistry.POD, server.overworld());
                served.setPos(Vec3.atBottomCenterOf(anchor.south(4)));
                server.overworld().addFreshEntity(served);
                PodComponents.register(
                        served,
                        Charters.charterOfOrThrow(server, player(server).getUUID())
                                .orElseThrow()
                                .id());
                return anchor;
            });
            stand(singleplayer, upgrade, Vec3.atCenterOf(upgrade));
            ClientWait.arrived(context, singleplayer.getServer());
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(upgrade)));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen parts = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            typeOut(context, () -> parts.typewriter().done());
            context.runOnClient(client -> client.gui.toastManager().clear());
            context.waitTicks(2);
            still(context, "the-upgrade-terminal-in-debt");
        }
    }

    /** Parks two Prospectors nobody owns behind the player's Mole, one to each side. */
    private static List<PodEntity> parkOthers(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        Vec3 mine = HangarPods.derelict(server).orElseThrow().position();
        List<PodEntity> parked = new ArrayList<>();
        for (Vec3 slot : List.of(mine.add(3, 0, -3.5), mine.add(3, 0, 3.5))) {
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, overworld);
            pod.setPos(slot);
            overworld.addFreshEntity(pod);
            parked.add(pod);
        }
        return parked;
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
