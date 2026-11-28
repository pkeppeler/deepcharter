package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.hangar.HangarScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.hangar.Hangar;
import io.github.pkeppeler.deepcharter.hangar.HangarData;
import io.github.pkeppeler.deepcharter.hangar.HangarParts;
import io.github.pkeppeler.deepcharter.hangar.HangarTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HangarConsole;
import io.github.pkeppeler.deepcharter.test.support.HangarPods;
import io.github.pkeppeler.deepcharter.test.support.TerminalParts;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "m2-hangar" for #77 and #1595: the derelict Mole stands dark in the colony hangar. A charter puts
 * the four parts into the hangar console, which repairs the Mole and gives it to the charter as MOLE-0001, the
 * founder's one Mole. A second Mole is refused, and still refused when the first is a wreck. The wreck is written off,
 * its place is free, and a new Mole is assembled from four parts. Last, a Prospector wreck is restored with no
 * Cicatrium in the pack, on the Company's advance (issue 209), and the Mole's parts move to it (#1681).
 */
public class HangarScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 8;
    private static final int WAIT_TICKS = 400;
    private static final long ACCOUNT = 5_000;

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

            // Issue 209: a Prospector wreck beside the console, restored on the Company's advance with no Cicatrium in
            // the pack.
            Vec3 wreckAt = Vec3.atBottomCenterOf(console.west(6));
            singleplayer.getServer().runOnServer(server -> {
                PodEntity wreck = TestEntities.create(PodRegistry.PROSPECTOR, server.overworld());
                wreck.setPos(wreckAt);
                wreck.setHull(0f);
                server.overworld().addFreshEntity(wreck);
            });
            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            context.waitTicks(40);
            hold(context);
            screenshot(context, "a-prospector-wreck-by-the-console");
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            HangarScreen advance = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !advance.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            hold(context);
            screenshot(context, "the-company-advance-on-the-console");
            long restorePrice = tuning.restoreCost(Chassis.PROSPECTOR).money();
            long before = singleplayer.getServer().computeOnServer(HangarScenario::balance);
            context.clickScreenButton("RESTORE WRECK");
            // Restoring the Prospector fires T17, which pays B3.
            await(
                    context,
                    singleplayer,
                    server -> balance(server) == before - restorePrice + Transmission.Bonus.B3.amount());
            // The server's answer is a new view, which the screen takes in place: close it after that.
            context.waitTicks(20);
            context.setScreen(() -> null);
            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            hold(context);
            screenshot(context, "prospector-restored-on-the-advance");

            // #1681: the new Mole carries a tier 2 drill, an over-cap tier 3 engine and a tier 4 hull. Move Parts
            // takes them to the restored Prospector, where the engine works at tier 3 and the hull is held to 3.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                        .orElseThrow()
                        .id();
                UUID moleId = HangarData.get(server)
                        .slotOf(player.getUUID())
                        .orElseThrow()
                        .pod();
                PodEntity mole =
                        (PodEntity) Objects.requireNonNull(server.overworld().getEntity(moleId));
                PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.DRILL, 2, charter));
                PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.ENGINE, 3, charter));
                PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.HULL, 4, charter));
            });
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(console)));
            ClientWait.screen(context, HangarScreen.class);
            HangarScreen move = context.computeOnClient(client -> ClientSession.screen(client, HangarScreen.class));
            for (int i = 0; i < TYPING_FRAMES && !move.typewriter().done(); i++) {
                context.waitTicks(TICKS_PER_FRAME);
                frame(context);
            }
            context.clickScreenButton("MOVE PARTS");
            context.waitTicks(10);
            context.setScreen(() -> null);
            // The restore's transmission would stand over the pods and the line the move sends.
            context.runOnClient(client -> TransmissionOverlay.reset());
            lookAt(singleplayer, console, wreckAt.add(0, 1, 0));
            hold(context);
            screenshot(context, "parts-moved-to-the-prospector");
        }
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
