package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.charter.ClientCharter;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.handbook.catalogue.SpecSheetScreen;
import io.github.pkeppeler.deepcharter.client.upgrade.UpgradeScreen;
import io.github.pkeppeler.deepcharter.economy.TestMoney;
import io.github.pkeppeler.deepcharter.terminal.TerminalOpenPayload;
import io.github.pkeppeler.deepcharter.test.UpgradeTerminalClientTest;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.upgrade.PartUnits;
import java.util.List;
import java.util.stream.IntStream;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;

/**
 * Evidence scenario "m2-upgrade-terminal" for #73 and #2195: a charter holding the money of one first haul, with a
 * Mole parked at the upgrade terminal, reads the scanner and hull tracks bare (tier 1 for sale, tier 2 locked behind
 * it) and buys the scanner; first with $20 too little for it, and with the hull's locked row on the 320 x 240 GUI. Then
 * the handbook page that names the first buy, and a retired unit's spec sheet. Stills of each.
 */
public class UpgradeTerminalScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 3;
    private static final int TYPING_FRAMES = 30;
    private static final int HOLD_FRAMES = 8;
    /** What a stock Mole's first layer 1 run earns, about (EconomyAffordabilityTest). */
    private static final long FIRST_HAUL = 123;
    /** $20 less than the scanner costs. */
    private static final long SHORT_HAUL = 80;
    /** Chapter 5, Every Sale Counts, whose text names the first buy. */
    private static final int FIRST_BUY_CHAPTER = 5;

    @Override
    protected String name() {
        return "m2-upgrade-terminal";
    }

    @Override
    protected Pacing pacing() {
        return new Pacing(TICKS_PER_FRAME, TYPING_FRAMES, HOLD_FRAMES);
    }

    private static void open(ClientGameTestContext context, UpgradeTerminalClientTest.Scene scene) {
        context.runOnClient(client -> ClientPlayNetworking.send(new TerminalOpenPayload(scene.terminal())));
        ClientWait.screen(context, UpgradeScreen.class);
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            UpgradeTerminalClientTest.Scene scene =
                    singleplayer.getServer().computeOnServer(UpgradeTerminalClientTest::setUp);
            singleplayer.getServer().runOnServer(server -> {
                Charter charter = Charters.charterOfOrThrow(
                                server,
                                server.getPlayerList().getPlayers().getFirst().getUUID())
                        .orElseThrow();
                TestMoney.spend(server, charter.id(), charter.account() - SHORT_HAUL)
                        .ifPresent(refusal -> {
                            throw new IllegalStateException("spending down to the first haul: " + refusal);
                        });
            });
            ClientWait.until(
                    context,
                    "the account short of the scanner",
                    client -> ClientCharter.view()
                            .map(charter -> charter.balance() == SHORT_HAUL)
                            .orElse(false),
                    client -> "charter " + ClientCharter.view());

            open(context, scene);
            UpgradeScreen broke = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            typeOut(context, () -> broke.typewriter().done());
            still(context, "scanner-not-affordable");
            context.setScreen(() -> null);

            singleplayer
                    .getServer()
                    .runOnServer(server -> TestMoney.deposit(
                                    server,
                                    Charters.charterOfOrThrow(
                                                    server,
                                                    server.getPlayerList()
                                                            .getPlayers()
                                                            .getFirst()
                                                            .getUUID())
                                            .orElseThrow()
                                            .id(),
                                    FIRST_HAUL - SHORT_HAUL)
                            .ifPresent(refusal -> {
                                throw new IllegalStateException("paying in the rest of the first haul: " + refusal);
                            }));
            ClientWait.until(
                    context,
                    "the account at one first haul",
                    client -> ClientCharter.view()
                            .map(charter -> charter.balance() == FIRST_HAUL)
                            .orElse(false),
                    client -> "charter " + ClientCharter.view());
            open(context, scene);
            UpgradeScreen screen = context.computeOnClient(client -> ClientSession.screen(client, UpgradeScreen.class));
            typeOut(context, () -> screen.typewriter().done());
            still(context, "upgrade-terminal");

            context.clickScreenButton("HULL  T0");
            still(context, "hull-tier-1-for-sale");

            context.clickScreenButton("SCANNER  T0");
            still(context, "scanner-tier-1-for-sale");

            context.clickScreenButton("BUY TIER 1  $100");
            ClientWait.until(
                    context,
                    "a scanner installed at tier 1",
                    client -> screen.upgrade().orElseThrow().pod().orElseThrow().slots().stream()
                            .anyMatch(slot -> slot.track() == ComponentTrack.SCANNER && slot.installed() == 1));
            still(context, "scanner-bought");
            context.runOnClient(client -> screen.resize(320, 240));
            context.clickScreenButton("HULL  T0");
            still(context, "locked-row-320x240");
            context.setScreen(() -> null);

            context.setScreen(() -> new HandbookScreen(
                    ShippedHandbook.everyChapterFull(Minecraft.getInstance()),
                    id -> false,
                    id -> {},
                    List.of(),
                    new HandbookMemory()));
            ClientWait.screen(context, HandbookScreen.class);
            context.runOnClient(client -> {
                HandbookScreen handbook = ClientSession.screen(client, HandbookScreen.class);
                List<HandbookPage> pages = ShippedHandbook.everyChapterFull(client);
                handbook.goTo(IntStream.range(0, pages.size())
                        .filter(index -> pages.get(index) instanceof HandbookPage.ChapterText text
                                && text.number() == FIRST_BUY_CHAPTER)
                        .findFirst()
                        .orElseThrow(() -> new AssertionError("no chapter " + FIRST_BUY_CHAPTER + " text page")));
            });
            context.waitTicks(
                    HandbookScreenTuning.current().flipTicks() + 2); // tick-wait: the page flip is a fixed animation
            still(context, "handbook-first-buy");

            context.setScreen(() -> new SpecSheetScreen(PartUnits.unit(ComponentTrack.LIGHTS)));
            ClientWait.screen(context, SpecSheetScreen.class);
            still(context, "retired-unit-spec-sheet");
            context.setScreen(() -> null);
        }
    }
}
