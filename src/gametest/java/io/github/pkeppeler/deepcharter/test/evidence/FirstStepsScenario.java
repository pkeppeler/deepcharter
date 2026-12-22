package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ClientReadMarks;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.handbook.Directives;
import io.github.pkeppeler.deepcharter.handbook.ShiftStartLine;
import io.github.pkeppeler.deepcharter.terminal.Terminals;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "first-steps" for #2218: what a new player sees while they read the first two directives. From the
 * office door in the dark town, to the right, at the contract terminal and turned left, on foot to the west gate (the
 * walk is real: the forward key, so nothing stands in the way), and the welcome and the first two chapters.
 */
public class FirstStepsScenario extends EvidenceScenario {
    private static final float WEST = 90f;
    private static final float NORTH = 180f;
    private static final float EAST = -90f;
    private static final float SOUTH = 0f;
    private static final int SETTLE_TICKS = 40;
    /** Longer than the walk from the terminal to the gate. */
    private static final int WALK_TICKS = 400;

    @Override
    protected String name() {
        return "first-steps";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            BlockPos office = anchor(singleplayer, ColonyAnchor.CONTINUITY_OFFICE);
            BlockPos terminal = anchor(singleplayer, ColonyAnchor.CONTRACT_TERMINAL);
            singleplayer
                    .getServer()
                    .runOnServer(server ->
                            server.getPlayerList().getPlayers().getFirst().setGameMode(GameType.SURVIVAL));

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                player.teleportTo(
                        server.overworld(),
                        office.getX() + 0.5,
                        office.getY(),
                        office.getZ() + 0.5,
                        Set.of(),
                        WEST,
                        0f,
                        true);
                ShiftStartLine.greet(server, player);
            });
            context.waitTicks(SETTLE_TICKS); // tick-wait: the chunks settle and the chat line arrives
            frame(context);
            screenshot(context, "00-join-line-in-the-office");
            Vec3 door = Vec3.atBottomCenterOf(office.west(5));
            still(context, singleplayer, door, WEST, "01-office-door");
            still(context, singleplayer, door, NORTH - 35f, "02-office-door-turned-right");
            Vec3 atScreen = Vec3.atBottomCenterOf(terminal.south(2));
            still(context, singleplayer, atScreen, NORTH, "03-at-the-screen");
            still(context, singleplayer, atScreen, WEST, "04-at-the-screen-turned-left");

            double before = atScreen.x;
            context.getInput().holdKey(options -> options.keyUp);
            for (int tick = 0; tick < WALK_TICKS && x(context) > before - 42; tick++) {
                context.waitTicks(1); // tick-wait: the walk, one frame each few ticks
                if (tick % 4 == 0) {
                    frame(context);
                }
            }
            context.getInput().releaseKey(options -> options.keyUp);
            if (x(context) > before - 42) {
                throw new AssertionError("walking straight ahead did not reach the gate, x is " + x(context));
            }
            context.waitTicks(SETTLE_TICKS); // tick-wait: the walk's momentum runs out
            screenshot(context, "05-at-the-gate");

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (Charters.found(server, player.getUUID(), "First Dig Charter")
                        .isPresent()) {
                    throw new AssertionError("founding the charter should succeed");
                }
            });
            context.waitTicks(SETTLE_TICKS * 3); // tick-wait: the welcome types on a fixed animation
            screenshot(context, "06-welcome");
            // As someone walking up the road from town sees the breaker and the box, before the posts.
            BlockPos breaker = breaker(singleplayer);
            Vec3 onTheRoad = new Vec3(breaker.getX() + 7.5, breaker.getY(), breaker.getZ() - 2 + 0.5);
            still(context, singleplayer, onTheRoad, WEST, "10-breaker-from-the-road-dark");
            // The test pack's sample chapter stands before chapter 1: done, so the popup names a step of the game.
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                Directives.fire(player, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "handbook/sample/custom"));
                CriteriaTriggers.SLEPT_IN_BED.trigger(player);
            });
            context.waitTicks(SETTLE_TICKS); // tick-wait: the poll records the sample steps and their popups arrive
            context.runOnClient(client -> client.gui.toastManager().clear());
            singleplayer.getServer().runOnServer(server -> {
                if (!Terminals.powerOn(server.getPlayerList().getPlayers().getFirst())) {
                    throw new AssertionError("the power should go on");
                }
            });
            // Before the light has crossed the town and the power-on arrives, which would cover the popup.
            context.waitTicks(SETTLE_TICKS / 2); // tick-wait: the popup slides in on a fixed animation
            screenshot(context, "15-popup-names-the-next-step");
            context.waitTicks(singleplayer.getServer().computeOnServer(TownLights::lightingTicks)
                    + SETTLE_TICKS); // tick-wait: the light runs out from the breaker over a fixed time
            still(context, singleplayer, onTheRoad, WEST, "11-breaker-from-the-road-lit");
            Vec3 atTheBreaker = Vec3.atBottomCenterOf(breaker.north(2));
            still(context, singleplayer, atTheBreaker, EAST, "12-from-the-breaker-up-the-street");
            // The west street crosses the road; the hangar's bay opens on it, south of the road.
            Vec3 atTheStreet = Vec3.atBottomCenterOf(terminal.offset(-21, 0, 2));
            still(context, singleplayer, atTheStreet, SOUTH, "13-turned-into-the-street");
            Vec3 bay = Vec3.atBottomCenterOf(
                    anchor(singleplayer, ColonyAnchor.HANGAR).east(10));
            still(context, singleplayer, bay, WEST, "14-the-hangar-bay");

            context.setScreen(() -> null);
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                client.gui.toastManager().clear();
            });
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (Charters.leave(server, player.getUUID()).isPresent()
                        || Charters.found(server, player.getUUID(), "Lit Town Charter")
                                .isPresent()) {
                    throw new AssertionError("leaving and founding again should succeed");
                }
            });
            context.waitTicks(SETTLE_TICKS * 3); // tick-wait: the welcome types on a fixed animation
            screenshot(context, "16-lit-town-welcome");
            context.runOnClient(client -> TransmissionOverlay.reset());
            open(context, page -> page instanceof HandbookPage.Chapter map && map.number() == 1);
            screenshot(context, "07-chapter-1");
            open(context, page -> page instanceof HandbookPage.ChapterText text && text.number() == 1);
            screenshot(context, "08-chapter-1-page");
            open(context, page -> page instanceof HandbookPage.Chapter map && map.number() == 2);
            screenshot(context, "09-chapter-2");
        }
    }

    private static BlockPos anchor(TestSingleplayerContext singleplayer, ColonyAnchor anchor) {
        return singleplayer.getServer().computeOnServer(server -> {
            return Colony.anchor(server, anchor).orElseThrow();
        });
    }

    private static BlockPos breaker(TestSingleplayerContext singleplayer) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> TownLights.breaker(server).orElseThrow());
    }

    private static double x(ClientGameTestContext context) {
        return context.computeOnClient(client -> ClientSession.player(client).getX());
    }

    private void still(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 feet, float yaw, String name) {
        singleplayer
                .getServer()
                .runOnServer(server -> server.getPlayerList()
                        .getPlayers()
                        .getFirst()
                        .teleportTo(server.overworld(), feet.x, feet.y, feet.z, Set.of(), yaw, 0f, true));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the chunks and the light settle
        // A message queued behind another would cover the view the still is of.
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
        context.waitTicks(2); // tick-wait: the next frames draw without it
        frame(context);
        screenshot(context, name);
    }

    private static void open(ClientGameTestContext context, Predicate<HandbookPage> wanted) {
        context.runOnClient(client -> client.gui.toastManager().clear());
        context.setScreen(() -> new HandbookScreen(
                ShippedHandbook.pages(Minecraft.getInstance()),
                ClientReadMarks::isRead,
                id -> {},
                List.of(),
                new HandbookMemory()));
        ClientWait.screen(context, HandbookScreen.class);
        context.runOnClient(client -> {
            HandbookScreen screen = ClientSession.screen(client, HandbookScreen.class);
            List<HandbookPage> pages = ShippedHandbook.pages(client);
            screen.goTo(pages.indexOf(pages.stream().filter(wanted).findFirst().orElseThrow()));
        });
        context.waitTicks(HandbookScreenTuning.current().flipTicks() + 2); // tick-wait: the page flip animation
        context.waitTicks(SETTLE_TICKS); // tick-wait: the page settles
    }
}
