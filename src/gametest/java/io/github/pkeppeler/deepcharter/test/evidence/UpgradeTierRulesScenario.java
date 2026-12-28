package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.client.pod.PodScreen;
import io.github.pkeppeler.deepcharter.client.ui.CrtButton;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientCursor;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.SlotClicks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.UpgradeShown;
import io.github.pkeppeler.deepcharter.test.support.UseEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentItems;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.TierRefusal;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;

/**
 * Evidence scenario "upgrade-tier-rules" for #1672, #1610 and #1661: a Mole's bare engine track (tier 2 locked until
 * its unit is fitted, tier 3 needing a Prospector, the rest no chassis yet); a Prospector holding tier 2 of each
 * track, whose engine row for tier 3 is the longest the screen draws (net price, the part traded in, the credit, the
 * lift), hovered for its tooltip, and its scanner track (#1507: SCAN WIDTH, the tier 4 row's price before its refusal
 * of the chassis, the note); each at the default 427 wide GUI and the smallest, 320; and a Mole's pod screen with a
 * tier 3 engine swapped back to it, its tooltip naming the tier fitted, the tier it works at and what it lifts there.
 */
public class UpgradeTierRulesScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int HOLD_FRAMES = 8;
    /** Where the cursor waits: off the window, so nothing shows a tooltip. */
    private static final double OFF_SCREEN = -10_000;

    private static final int[] WIDTHS = {427, 320};
    private static final int HEIGHT = 240;

    @Override
    protected String name() {
        return "upgrade-tier-rules";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UpgradeTerminalClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);
            CharterId charter = singleplayer
                    .getServer()
                    .computeOnServer(server -> PodComponents.registration(
                                    TestEntities.require(server.overworld(), scene.pod(), PodEntity.class))
                            .orElseThrow()
                            .owner());

            // A Mole with nothing on its engine track.
            for (int width : WIDTHS) {
                UpgradeScreen screen = open(context, scene, width);
                context.clickScreenButton("ENGINE  T0");
                ClientWait.until(
                        context,
                        "the engine track chosen",
                        client -> UpgradeShown.isChosen(screen, ComponentTrack.ENGINE));
                context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
                hold(context);
                screenshot(context, "mole-engine-" + width);
            }

            // The Mole swapped for a Prospector holding tier 2 of every track.
            singleplayer.getServer().runOnServer(server -> swapForProspector(server, scene, charter));
            for (int width : WIDTHS) {
                UpgradeScreen screen = open(context, scene, width);
                context.clickScreenButton("ENGINE  T2");
                ClientWait.until(
                        context,
                        "the engine track chosen",
                        client -> UpgradeShown.isChosen(screen, ComponentTrack.ENGINE));
                CrtButton tierThree = context.computeOnClient(client -> screen.children().stream()
                        .filter(CrtButton.class::isInstance)
                        .map(CrtButton.class::cast)
                        .filter(button -> button.getMessage()
                                .getString()
                                .replaceFirst("^> ", "")
                                .startsWith("BUY TIER 3"))
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("no tier 3 row for sale")));
                ClientCursor.moveTo(
                        context,
                        tierThree.getX() + tierThree.getWidth() / 2.0,
                        tierThree.getY() + tierThree.getHeight() / 2.0);
                hold(context);
                screenshot(context, "prospector-engine-" + width);
            }
            // #1507: the scanner's tier 4 row names its price before the refusal, and the gain names its reach.
            // The note says which tiers wait for a chassis.
            for (int width : WIDTHS) {
                UpgradeScreen screen = open(context, scene, width);
                context.clickScreenButton("SCANNER  T2");
                ClientWait.until(
                        context,
                        "the scanner track chosen",
                        client -> UpgradeShown.isChosen(screen, ComponentTrack.SCANNER));
                context.runOnClient(client -> {
                    String start = Component.translatable("screen.deepcharter.upgrade.over_cap", 4, "", "")
                            .getString()
                            .stripTrailing();
                    String chassis = TierRefusal.chassisName(Chassis.smallestTaking(ComponentTrack.SCANNER, 4)
                                    .orElseThrow())
                            .getString()
                            .toUpperCase(Locale.ROOT);
                    String refusals = Stream.of("needs", "needs_short")
                            .map(form -> Pattern.quote(
                                    Component.translatable("screen.deepcharter.upgrade.over_cap." + form, chassis)
                                            .getString()))
                            .collect(Collectors.joining("|"));
                    Pattern priced = Pattern.compile(Pattern.quote(start) + "[0-9,]+  (" + refusals + ")");
                    List<String> rows = ClientChecks.buttons(screen).stream()
                            .map(button -> button.getMessage().getString())
                            .toList();
                    if (rows.stream().noneMatch(priced.asMatchPredicate())) {
                        throw new AssertionError(
                                "the scanner's tier 4 row should give its price before the refusal: " + rows);
                    }
                });
                context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
                hold(context);
                screenshot(context, "prospector-scanner-" + width);
            }
            context.setScreen(() -> null);

            // A Mole beside it with a tier 3 engine, as Move Parts swaps one back: its pod screen.
            UUID mole = singleplayer.getServer().computeOnServer(server -> cappedMole(server, charter));
            ClientWait.screen(context, PodScreen.class);
            PodScreen pod = context.computeOnClient(client -> ClientSession.screen(client, PodScreen.class));
            ClientWait.until(
                    context,
                    "the pod screen shows the capped engine",
                    client ->
                            !pod.getMenu().conditionLines(ComponentTrack.ENGINE).isEmpty());
            SlotClicks.hover(context, pod, pod.getMenu().partSlot(ComponentTrack.ENGINE));
            hold(context);
            screenshot(context, "pod-capped-engine");
            context.setScreen(() -> null);
            singleplayer
                    .getServer()
                    .runOnServer(server -> TestEntities.require(server.overworld(), mole, PodEntity.class)
                            .discard());
        }
    }

    /** Opens the terminal at a GUI of {@code width} by 240 and waits until its intro is typed. */
    private UpgradeScreen open(ClientGameTestContext context, UpgradeTerminalClientTest.Scene scene, int width) {
        context.setScreen(() -> null);
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
        ClientWait.screen(context, UpgradeScreen.class);
        UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
        context.runOnClient(client -> screen.resize(width, HEIGHT));
        ClientWait.until(
                context,
                "the upgrade screen finished typing",
                client -> screen.typewriter().done(),
                client -> "typewriter text '" + screen.typewriter().text() + "'");
        return screen;
    }

    private static void swapForProspector(
            MinecraftServer server, UpgradeTerminalClientTest.Scene scene, CharterId charter) {
        PodEntity mole = TestEntities.require(server.overworld(), scene.pod(), PodEntity.class);
        PodEntity prospector = TestEntities.create(PodRegistry.PROSPECTOR, server.overworld());
        prospector.setPos(mole.position());
        mole.discard();
        server.overworld().addFreshEntity(prospector);
        PodComponents.register(prospector, charter);
        for (ComponentTrack track : ComponentTrack.values()) {
            PodComponents.install(
                    prospector, ComponentItems.mint(server, track, Math.min(2, track.maxTier()), charter));
        }
    }

    /** A Mole of the charter beside the player with a tier 3 engine, and its pod screen opened. Returns its id. */
    private static UUID cappedMole(MinecraftServer server, CharterId charter) {
        ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
        PodEntity mole = TestEntities.create(PodRegistry.POD, server.overworld());
        mole.setPos(player.position().add(0, 0, 3));
        server.overworld().addFreshEntity(mole);
        PodComponents.register(mole, charter);
        PodComponents.install(mole, ComponentItems.mint(server, ComponentTrack.ENGINE, 3, charter));
        player.setShiftKeyDown(true);
        UseEntity.on(player, player.level(), InteractionHand.MAIN_HAND, mole);
        player.setShiftKeyDown(false);
        return mole.getUUID();
    }

    private void hold(ClientGameTestContext context) {
        for (int i = 0; i < HOLD_FRAMES; i++) {
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the clip is cut at fixed frames
            frame(context);
        }
    }
}
