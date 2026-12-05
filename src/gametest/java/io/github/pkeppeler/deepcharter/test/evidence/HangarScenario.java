package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.repair.RepairStationScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarParts;
import io.github.pkeppeler.deepcharter.hangar.HangarTerminal;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.RepairState;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.terminal.TerminalType;
import io.github.pkeppeler.deepcharter.terminal.TerminalTypes;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import io.github.pkeppeler.deepcharter.test.support.RepairRows;
import io.github.pkeppeler.deepcharter.test.support.TerminalParts;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "m2-hangar" for #77 and #1595: the derelict Mole stands dark in the colony hangar. A charter puts
 * the four parts into the hangar console, which repairs the Mole and gives it to the charter as MOLE-0001, the
 * founder's one Mole. A second Mole is refused, and still refused when the first is a wreck. The wreck is written off,
 * its place is free, and a new Mole is assembled from four parts. Last, a Prospector wreck is restored for $2,500 and
 * one Einsteinium, the one its bay's locker holds (#1679), and the Mole's parts move to it (#1681).
 */
public class HangarScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 8;
    private static final int WAIT_TICKS = 400;
    private static final long ACCOUNT = 5_000;
    /** Far off the window, so no slot is hovered and no tooltip covers the still. */
    private static final double OFF_SCREEN = -10_000;
    /** Ticks a chat line stays up, with a margin: vanilla fades a chat line out after 200 ticks. */
    private static final int HINT_TICKS = 220;

    @Override
    protected String name() {
        return "m2-hangar";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos console = singleplayer.getServer().computeOnServer(HangarScenario::setUp);
            // The derelict is an entity of the hangar's chunk, which loads a tick or more after the player arrives.
            await(context, singleplayer, server -> HangarPods.derelict(server).isPresent());
            Vec3 derelict = singleplayer
                    .getServer()
                    .computeOnServer(
                            server -> HangarPods.derelict(server).orElseThrow().position());
            lookAt(singleplayer, console, derelict);
            context.waitTicks(60);
            hold(context);
            screenshot(context, "derelict-in-the-hangar");

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                for (Item part : HangarParts.ALL) {
                    player.getInventory().add(new ItemStack(part));
                    TerminalParts.insert(player, console, part).ifPresent(refusal -> {
                        throw new AssertionError("inserting " + part + ": " + refusal);
                    });
                }
            });
            await(
                    context,
                    singleplayer,
                    server -> HangarPods.derelict(server)
                            .flatMap(PodComponents::registration)
                            .isPresent());
            String serial = singleplayer
                    .getServer()
                    .computeOnServer(server -> PodComponents.registration(
                                    HangarPods.derelict(server).orElseThrow())
                            .orElseThrow()
                            .serial());
            if (!serial.equals("MOLE-0001")) {
                throw new AssertionError("the founding Mole should be MOLE-0001, it is " + serial);
            }
            hold(context);
            screenshot(context, "founding-mole-repaired");

            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !screen.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            hold(context);
            screenshot(context, "hangar-console");

            HangarTuning tuning = HangarTuning.DEFAULT;
            // The founder has their one Mole: a second is refused, with the reason on the screen.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                for (Item part : HangarParts.ALL) {
                    player.getInventory().add(new ItemStack(part));
                }
            });
            context.clickScreenButton("ASSEMBLE MOLE");
            context.waitTicks(10);
            hold(context);
            screenshot(context, "a-second-mole-is-refused");

            // The Mole is wrecked: the wreck keeps the place, so a second is still refused. Reopen to show it.
            singleplayer.getServer().runOnServer(server -> {
                PodEntity mole = HangarPods.derelict(server).orElseThrow();
                mole.damageHull(mole.maxHull());
            });
            context.setScreen(() -> null);
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            HangarScreen wrecked = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !wrecked.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            context.clickScreenButton("ASSEMBLE MOLE");
            context.waitTicks(10);
            hold(context);
            screenshot(context, "a-wreck-keeps-the-place");

            // The wreck cannot be reached: write it off. The place is free a day later, and the wreck is destroyed.
            long beforeWriteOff = singleplayer.getServer().computeOnServer(HangarScenario::balance);
            // The first press only arms it: the screen then shows the terms and the button asks to confirm.
            context.clickScreenButton("WRITE OFF: $" + tuning.writeOffCost());
            context.waitTicks(20);
            hold(context);
            screenshot(context, "write-off-asks-to-confirm");
            context.clickScreenButton("CONFIRM: $" + tuning.writeOffCost());
            await(context, singleplayer, server -> balance(server) == beforeWriteOff - tuning.writeOffCost());
            // The server's answer is a new view, which the screen takes in place.
            context.waitTicks(20);
            hold(context);
            screenshot(context, "write-off-filed");
            // The day passes (the evidence cannot wait a day), and the wreck is destroyed with its parts and cargo.
            singleplayer.getServer().runOnServer(server -> Hangar.settleWriteOffs(server, Long.MAX_VALUE));
            await(context, singleplayer, server -> HangarPods.derelict(server).isEmpty());
            context.clickScreenButton("ASSEMBLE MOLE");
            await(
                    context,
                    singleplayer,
                    server -> HangarData.get(server)
                            .slotOf(server.getPlayerList()
                                    .getPlayers()
                                    .getFirst()
                                    .getUUID())
                            .isPresent());
            context.waitTicks(20);
            hold(context);
            screenshot(context, "a-new-mole-after-the-write-off");
            context.setScreen(() -> null);

            lookAt(singleplayer, console, derelict.add(0, 0, 3));
            context.waitTicks(40);
            hold(context);
            screenshot(context, "the-new-mole-in-the-bay");

            // #1679: a Prospector wreck beside the console. The pack holds no Einsteinium yet, so the first press is
            // refused; the Einsteinium is bought at the repair station, and the second press restores it.
            Vec3 wreckAt = Vec3.atBottomCenterOf(console.west(6));
            UUID prospectorId = singleplayer.getServer().computeOnServer(server -> {
                PodEntity wreck = TestEntities.create(PodRegistry.PROSPECTOR, server.overworld());
                wreck.setPos(wreckAt);
                wreck.setHull(0f);
                server.overworld().addFreshEntity(wreck);
                return wreck.getUUID();
            });
            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            context.waitTicks(40);
            hold(context);
            screenshot(context, "a-prospector-wreck-by-the-console");
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            HangarScreen prices = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !prices.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            hold(context);
            screenshot(context, "the-restore-prices-on-the-console");
            // With no Einsteinium in the pack the restore is refused, and the action bar says where to get one.
            long refusedAt = singleplayer.getServer().computeOnServer(HangarScenario::balance);
            context.clickScreenButton("RESTORE WRECK");
            context.waitTicks(10);
            context.setScreen(() -> null);
            // The founding's welcome transmission would stand over the action bar.
            context.runOnClient(client -> TransmissionOverlay.reset());
            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            hold(context);
            screenshot(context, "restore-refused-without-einsteinium");
            if (singleplayer.getServer().computeOnServer(HangarScenario::balance) != refusedAt) {
                throw new AssertionError("the refused restore took money");
            }

            buyEinsteinium(context, singleplayer, tuning);

            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            HangarScreen again = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !again.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            long restorePrice = tuning.restoreCost(Chassis.PROSPECTOR).money();
            long before = singleplayer.getServer().computeOnServer(HangarScenario::balance);
            context.clickScreenButton("RESTORE WRECK");
            // Restoring the Prospector fires T17, which pays B3.
            await(
                    context,
                    singleplayer,
                    server -> balance(server) == before - restorePrice + Transmission.Bonus.B3.amount());
            // The server's answer is a new view, which the screen takes in place: close it after that. T17's
            // transmission would stand over the confirmation on the action bar, so it is put away.
            context.waitTicks(5);
            context.setScreen(() -> null);
            context.runOnClient(client -> TransmissionOverlay.reset());
            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            context.waitTicks(5);
            frame(context);
            screenshot(context, "prospector-restored-with-einsteinium");

            // #1681. Before the Mole has anything better, a press is refused, with the longest of the move's lines.
            pressMoveParts(context, console);
            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            hold(context);
            screenshot(context, "move-parts-refused");

            // The new Mole carries a tier 2 drill, a tier 5 engine and a tier 4 hull; the restored Prospector a tier
            // 1 drill and a tier 4 engine. Move Parts takes the Mole's three up and the Prospector's two back: the
            // tier 5 engine and the tier 4 hull are held to the Prospector's cap of 3, and the tier 4 engine that goes
            // back to the Mole to its cap of 2.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                        .orElseThrow()
                        .id();
                UUID moleId = HangarData.get(server)
                        .slotOf(player.getUUID())
                        .orElseThrow()
                        .pod();
                PodEntity mole = pod(server, moleId);
                PodEntity prospector = pod(server, prospectorId);
                PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.DRILL, 2, charter));
                PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.ENGINE, 5, charter));
                PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.HULL, 4, charter));
                PodComponents.install(prospector, ComponentItems.mint(server, ComponentTrack.DRILL, 1, charter));
                PodComponents.install(prospector, ComponentItems.mint(server, ComponentTrack.ENGINE, 4, charter));
            });
            pressMoveParts(context, console);
            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            hold(context);
            screenshot(context, "parts-moved-to-the-prospector");

            // The Prospector's pod screen marks the parts held to its cap.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.setShiftKeyDown(true);
                UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, pod(server, prospectorId));
                player.setShiftKeyDown(false);
            });
            ClientWait.screen(context, PodScreen.class);
            PodScreen podScreen = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
            context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
            for (int i = 0; i < TYPING_FRAMES && !podScreen.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            hold(context);
            screenshot(context, "prospector-parts-capped");
            context.setScreen(() -> null);
        }
    }

    /**
     * The repair station sells the Einsteinium (#1679). SHORTCUT: the colony's terminals are repaired from the server,
     * and the account is granted the station's price, as if earned. The row is scrolled into view, shown, and bought.
     */
    private void buyEinsteinium(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, HangarTuning tuning) {
        HangarTuning.Catalyst catalyst = tuning.prospectorCatalyst();
        BlockPos station = singleplayer.getServer().computeOnServer(server -> {
            RepairState repairs = RepairState.get(server);
            for (TerminalType type : List.of(
                    TerminalTypes.FUEL_PUMP,
                    TerminalTypes.ORE_PROCESSOR,
                    TerminalTypes.UPGRADE_TERMINAL,
                    TerminalTypes.REPAIR_STATION)) {
                if (!repairs.repaired(type)) {
                    type.parts()
                            .forEach(part -> repairs.insert(type, part).ifPresent(refusal -> {
                                throw new AssertionError("repairing " + type.id() + ": " + refusal);
                            }));
                }
            }
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            Charters.deposit(
                    server,
                    Charters.charterOfOrThrow(server, player.getUUID())
                            .orElseThrow()
                            .id(),
                    catalyst.price());
            return Colony.anchor(server, ColonyAnchor.REPAIR_STATION)
                    .orElseThrow(() -> new AssertionError("the colony has no repair station"));
        });
        Vec3 at = Vec3.atBottomCenterOf(station.north(2));
        teleportLooking(singleplayer, at, at.add(0, 1.62, 0), Vec3.atCenterOf(station.above()));
        context.waitTicks(20);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(station)));
        ClientWait.screen(context, RepairStationScreen.class);
        RepairStationScreen screen =
                context.computeOnClient(client -> ClientSession.screen(client, RepairStationScreen.class));
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        for (int i = 0; i < TYPING_FRAMES && !screen.typewriter().done(); i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        // The catalysts are the last rows of the SUPPLIES tab: show it and scroll to its end.
        context.runOnClient(client -> {
            screen.showTab(RepairStationScreen.Tab.SUPPLIES);
            for (int i = 0; i < RepairRows.rowCount(screen); i++) {
                screen.mouseScrolled(0, 0, 0, -1);
            }
        });
        hold(context);
        screenshot(context, "einsteinium-for-sale-at-the-repair-station");
        String name =
                OreRegistry.stack(catalyst.ore()).getHoverName().getString().toUpperCase(Locale.ROOT);
        long before = singleplayer.getServer().computeOnServer(HangarScenario::balance);
        context.clickScreenButton("BUY " + name + " $" + HangarTerminal.money(catalyst.price()));
        await(context, singleplayer, server -> balance(server) == before - catalyst.price());
        context.setScreen(() -> null);
        // The first ore in the pack brings the "Ore is heavy" line to chat, over where the restore's confirmation
        // shows: let it fade first.
        context.waitTicks(HINT_TICKS); // tick-wait: a chat line's display time
    }

    /** Opens the console, presses Move Parts and closes it, so the action bar's line shows over the world. */
    private void pressMoveParts(ClientGameTestContext context, BlockPos console) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
        ClientWait.screen(context, HangarScreen.class);
        HangarScreen screen = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
        for (int i = 0; i < TYPING_FRAMES && !screen.typewriter().done(); i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
        context.clickScreenButton("MOVE PARTS");
        context.waitTicks(10);
        context.setScreen(() -> null);
        // The restore's transmission would stand over the pods and the line.
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    private static PodEntity pod(MinecraftServer server, UUID id) {
        return (PodEntity) Objects.requireNonNull(server.overworld().getEntity(id), () -> "no pod " + id);
    }

    /** Waits for {@code condition} on the server. A client {@code waitFor} predicate cannot ask the server. */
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

    /** The player founds a charter with money and stands in front of the hangar console. Returns the console. */
    private static BlockPos setUp(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        if (Charters.found(server, player.getUUID(), "Founding Charter").isPresent()) {
            throw new AssertionError("founding should succeed");
        }
        if (Charters.deposit(
                        server,
                        Charters.charterOfOrThrow(server, player.getUUID())
                                .orElseThrow()
                                .id(),
                        ACCOUNT)
                .isPresent()) {
            throw new AssertionError("funding should succeed");
        }
        player.setPermanentlyInvulnerable(true);
        // The Handbook in the hand would cover the view.
        player.getInventory().clearContent();
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set noon");
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "weather clear");
        return HangarConsole.find(server).orElseThrow(() -> new AssertionError("the colony has no hangar"));
    }

    private static long balance(MinecraftServer server) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        return Charters.charterOfOrThrow(server, player.getUUID()).orElseThrow().account();
    }

    /** Stands the player two blocks in front of the console (west of it), looking at {@code target}. */
    private static void lookAt(TestSingleplayerContext singleplayer, BlockPos console, Vec3 target) {
        Vec3 at = Vec3.atBottomCenterOf(console.west(2));
        teleportLooking(singleplayer, at, at.add(0, 1.62, 0), target);
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME);
            frame(context);
        }
    }
}
