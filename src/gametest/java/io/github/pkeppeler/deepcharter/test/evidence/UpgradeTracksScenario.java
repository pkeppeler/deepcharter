package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.UpgradeTerminal;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/**
 * Evidence scenario "upgrade-tracks" (#1440): the upgrade terminal with some tracks fitted and some not. The Mole has a
 * drill unit fitted (tier 1) and a bought tier 2 hull; its engine is stock, and it has no scanner and no spoil
 * hopper, nor any map part, so the two map parts over the first are refused. The pilot opens the terminal and picks
 * each of those tracks in turn; one still of each ({@code track-<id>}), then stills with the pointer on a row
 * ({@code tip-*}). It clicks only the track buttons, whose labels did not change, so the same scenario records the
 * screen before and after the change.
 */
public class UpgradeTracksScenario extends EvidenceScenario {
    private static final List<ComponentTrack> SHOWN = List.of(
            ComponentTrack.DRILL,
            ComponentTrack.HULL,
            ComponentTrack.ENGINE,
            ComponentTrack.SCANNER,
            ComponentTrack.SPOIL_HOPPER,
            ComponentTrack.MAP_MEMORY,
            ComponentTrack.MAP_ABOVE,
            ComponentTrack.MAP_OUTLINES,
            ComponentTrack.MAP_CREW);
    private static final int SETTLE_TICKS = 10;

    @Override
    protected String name() {
        return "upgrade-tracks";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        ClientChecks.withHudHidden(context, () -> runHidden(context));
    }

    private void runHidden(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UpgradeTerminalClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                Entity pod = TestEntities.require(server.overworld(), scene.pod());
                player.setItemInHand(
                        InteractionHand.MAIN_HAND,
                        new ItemStack(BuiltInRegistries.ITEM.getValue(
                                Identifier.fromNamespaceAndPath("deepcharter", "drill_unit"))));
                if (!UseEntity.on(player, pod.level(), InteractionHand.MAIN_HAND, pod)
                        .consumesAction()) {
                    throw new AssertionError("the drill unit should fit the Mole");
                }
                for (int tier = 1; tier <= 2; tier++) {
                    UpgradeTerminal.buy(server, player, scene.terminal(), ComponentTrack.HULL, tier)
                            .ifPresent(refusal -> {
                                throw new AssertionError("buying a hull tier: " + refusal.getString());
                            });
                }
            });
            context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
            ClientWait.screen(context, UpgradeScreen.class);
            UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            ClientWait.until(
                    context,
                    "the upgrade screen finished typing with the pod",
                    client -> screen.typewriter().done()
                            && screen.upgrade().flatMap(view -> view.pod()).isPresent(),
                    client -> "typewriter text '" + screen.typewriter().text() + "'");
            for (ComponentTrack track : SHOWN) {
                context.runOnClient(client -> UpgradeShown.reveal(screen, track));
                String label = context.computeOnClient(client -> trackLabel(screen, track));
                context.clickScreenButton(label);
                context.waitTicks(SETTLE_TICKS); // tick-wait: the screen rebuilds its widgets on the click itself
                frame(context);
                screenshot(context, "track-" + track.id().replace('_', '-'));
            }
            tips(context, screen);
            context.setScreen(() -> null);
            aloneOnTheCharter(context, singleplayer, scene);
            shortOfMoney(context, singleplayer, scene);
        }
    }

    /**
     * The pointer on a track's row and on a tier row, where the line saying what the track does shows (#1693), and on
     * the crew map, whose column carries the longest note; at the default window and on a 320 x 240 GUI.
     */
    private void tips(ClientGameTestContext context, UpgradeScreen screen) {
        for (int[] window : new int[][] {{854, 480}, {640, 480}}) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.waitTicks(SETTLE_TICKS); // tick-wait: the window's new size reaches the screen
            String size = window[0] == 640 ? "-small-window" : "";
            pointedStill(context, screen, window, ComponentTrack.DRILL, false, "tip-track" + size);
            pointedStill(context, screen, window, ComponentTrack.DRILL, true, "tip-tier" + size);
            pointedStill(context, screen, window, ComponentTrack.MAP_MEMORY, false, "tip-map-memory" + size);
            pointedStill(context, screen, window, ComponentTrack.MAP_CREW, false, "tip-map-crew" + size);
        }
        context.getInput().resizeWindow(854, 480);
        context.waitTicks(SETTLE_TICKS); // tick-wait: as above
    }

    /** Chooses {@code track}, then takes a still with the pointer on its row or on its column's first tier row. */
    private void pointedStill(
            ClientGameTestContext context,
            UpgradeScreen screen,
            int[] window,
            ComponentTrack track,
            boolean onTier,
            String name) {
        context.runOnClient(client -> UpgradeShown.reveal(screen, track));
        String label = context.computeOnClient(client -> trackLabel(screen, track));
        context.clickScreenButton(label);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the screen rebuilds its widgets on the click itself
        context.runOnClient(client -> UpgradeShown.reveal(screen, track));
        ClientChecks.Box row = context.computeOnClient(client -> {
            String start = onTier
                    ? Component.translatable("screen.deepcharter.upgrade.buy", "", "", "")
                            .getString()
                            .substring(0, 3)
                    : label;
            return ClientChecks.Box.of(ClientChecks.buttons(screen).stream()
                    .filter(button -> button.getMessage().getString().startsWith(start))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no row starting '" + start + "'")));
        });
        ClientCursor.moveTo(context, row.x() + 3, row.y() + 3);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the pointer's new place reaches the frame
        context.takeScreenshot(TestScreenshotOptions.of("upgrade-tracks-" + name)
                .disableCounterPrefix()
                .withSize(window[0], window[1])
                .withDestinationDir(screenshotsDir()));
        ClientCursor.moveTo(context, 1, 1);
    }

    /** A tier row the account is short for, whose vanilla tooltip stands clear of the tip (#1693). */
    private void shortOfMoney(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            UpgradeTerminalClientTest.Scene scene) {
        singleplayer.getServer().runOnServer(server -> {
            UUID player = server.getPlayerList().getPlayers().getFirst().getUUID();
            Charter charter = Charters.charterOfOrThrow(server, player).orElseThrow();
            TestMoney.spend(server, charter.id(), charter.account()).ifPresent(refusal -> {
                throw new AssertionError("emptying the account: " + refusal);
            });
        });
        ClientWait.until(
                context,
                "the empty account",
                client -> ClientCharter.view().map(view -> view.balance() == 0).orElse(false),
                client -> "charter " + ClientCharter.view());
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
        ClientWait.screen(context, UpgradeScreen.class);
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        ClientWait.until(
                context,
                "the upgrade screen finished typing",
                client -> screen.typewriter().done(),
                client -> "typewriter text '" + screen.typewriter().text() + "'");
        for (int[] window : new int[][] {{854, 480}, {640, 480}}) {
            context.getInput().resizeWindow(window[0], window[1]);
            context.waitTicks(SETTLE_TICKS); // tick-wait: the window's new size reaches the screen
            String size = window[0] == 640 ? "-small-window" : "";
            pointedStill(context, screen, window, ComponentTrack.SPOIL_HOPPER, true, "tip-short" + size);
        }
        context.getInput().resizeWindow(854, 480);
        context.setScreen(() -> null);
    }

    /** What the crew map asks a pilot who has no crewmates (#2290), at the default window and on a 320 x 240 GUI. */
    private void aloneOnTheCharter(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            UpgradeTerminalClientTest.Scene scene) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity pod = TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
            ScannerPods.mapParts(false).forEach(part -> ScannerPods.fit(server, player, pod, part, 1));
        });
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
        ClientWait.screen(context, UpgradeScreen.class);
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        ClientWait.until(
                context,
                "the upgrade screen finished typing with the map's parts",
                client -> screen.typewriter().done(),
                client -> "typewriter text '" + screen.typewriter().text() + "'");
        context.runOnClient(client -> UpgradeShown.reveal(screen, ComponentTrack.MAP_CREW));
        context.clickScreenButton(context.computeOnClient(client -> trackLabel(screen, ComponentTrack.MAP_CREW)));
        context.waitTicks(SETTLE_TICKS); // tick-wait: the screen rebuilds its widgets on the click itself
        context.clickScreenButton("BUY TIER 1  $2,500");
        context.waitTicks(SETTLE_TICKS); // tick-wait: as above
        frame(context);
        screenshot(context, "alone");
        context.getInput().resizeWindow(640, 480);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the window's new size reaches the screen
        context.takeScreenshot(TestScreenshotOptions.of("upgrade-tracks-alone-small-window")
                .disableCounterPrefix()
                .withSize(640, 480)
                .withDestinationDir(screenshotsDir()));
        context.setScreen(() -> null);
    }

    /** The label of the track's button, with the tier the pod has on it. Client thread. */
    private static String trackLabel(UpgradeScreen screen, ComponentTrack track) {
        int installed = screen.upgrade()
                .flatMap(view -> view.pod())
                .orElseThrow()
                .slots()
                .get(track.ordinal())
                .installed();
        return Component.translatable(
                        "screen.deepcharter.upgrade.track",
                        Component.translatable("deepcharter.upgrade.track." + track.id())
                                .getString(),
                        installed)
                .getString();
    }
}
