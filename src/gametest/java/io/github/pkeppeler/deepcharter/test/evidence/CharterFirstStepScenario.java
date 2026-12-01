package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ClientHandbook;
import io.github.pkeppeler.deepcharter.client.handbook.ClientReadMarks;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookMemory;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgress;
import io.github.pkeppeler.deepcharter.handbook.HandbookTuning;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.advancements.triggers.CriteriaTriggers;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Evidence scenario "charter-first-step" for #1585: the quest book before and after founding a charter. A new player on
 * no charter picks up a log: the action bar says once that Directives wait on a charter, and chapter 1's map still has
 * the charter step current and the wood step not done, at 427 x 240 and at the narrowest GUI, 320 x 240. Founding the
 * charter (what the contract terminal's FOUND CHARTER button does) completes the first step while the Company's welcome
 * transmission opens; the step's popup waits for the transmission to close. The next log completes the wood step.
 */
public class CharterFirstStepScenario extends EvidenceScenario {
    private static final int HOLD_FRAMES = 4;
    private static final int TOAST_SETTLE_TICKS = 40;
    /** The window that makes GUI scale 2 the narrowest GUI the mod lays out for, 320 x 240. */
    private static final int NARROW_WINDOW_WIDTH = 640;

    private static final int NARROW_WINDOW_HEIGHT = 480;
    private static final int WINDOW_SETTLE_TICKS = 20;
    /** Long enough for the welcome transmission to type and hold on the software renderer. */
    private static final int TRANSMISSION_SECONDS = 180;

    private static final Identifier GATHER_WOOD =
            Identifier.fromNamespaceAndPath("deepcharter", "handbook/welcome/gather_wood");

    @Override
    protected String name() {
        return "charter-first-step";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            awaitWorld(context);
            pickUpALog(singleplayer);
            // The poll that sees the log runs within progressPollTicks, and its line holds for about 3 s.
            int poll = HandbookTuning.DEFAULT.progressPollTicks() + 10;
            context.waitTicks(poll); // tick-wait: the step must not complete, so there is nothing to await
            frame(context);
            screenshot(context, "no-charter-line");
            if (ClientHandbook.completed().contains(GATHER_WOOD)) {
                throw new AssertionError("a player on no charter completed the wood step");
            }
            openChapterOne(context);
            hold(context);
            screenshot(context, "before-founding");
            context.setScreen(() -> null);

            context.runOnClient(client -> client.getWindow().setWindowed(NARROW_WINDOW_WIDTH, NARROW_WINDOW_HEIGHT));
            context.waitTicks(WINDOW_SETTLE_TICKS); // tick-wait: the window resizes over a few frames
            try {
                context.runOnClient(client -> client.getWindow().setGuiScale(2));
                openChapterOne(context);
                // No GIF frames here: the frames are all 854 x 480.
                context.waitTicks(HOLD_FRAMES); // tick-wait: the page settles over a few frames
                context.takeScreenshot("charter-first-step-before-founding-320");
                context.setScreen(() -> null);
            } finally {
                context.runOnClient(client -> client.getWindow().setWindowed(854, 480));
                context.waitTicks(WINDOW_SETTLE_TICKS); // tick-wait: the window resizes back
                context.runOnClient(client -> client.getWindow().setGuiScale(2));
            }

            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                if (Charters.found(server, player.getUUID(), "First Step Charter")
                        .isPresent()) {
                    throw new AssertionError("founding the charter should succeed");
                }
            });
            ClientWait.until(
                    context,
                    "the client to know the charter step",
                    client -> ClientHandbook.completed().contains(HandbookProgress.JOIN_CHARTER));
            context.waitTicks(TOAST_SETTLE_TICKS); // tick-wait: the welcome transmission opens on a fixed animation
            frame(context);
            screenshot(context, "on-founding");
            ClientWait.until(
                    context,
                    "the welcome transmission to close",
                    TRANSMISSION_SECONDS,
                    () -> context.computeOnClient(client -> !TransmissionOverlay.active()),
                    () -> "a transmission still on screen");
            context.waitTicks(TOAST_SETTLE_TICKS); // tick-wait: the popup slides in on a fixed animation
            frame(context);
            screenshot(context, "step-popup-after-welcome");
            context.runOnClient(client -> client.gui.toastManager().clear());

            openChapterOne(context);
            hold(context);
            screenshot(context, "after-founding");
            context.setScreen(() -> null);

            pickUpALog(singleplayer);
            ClientWait.until(
                    context,
                    "the client to know the wood step",
                    client -> ClientHandbook.completed().contains(GATHER_WOOD));
            context.runOnClient(client -> client.gui.toastManager().clear());
            openChapterOne(context);
            hold(context);
            screenshot(context, "after-founding-wood");
            context.setScreen(() -> null);
        }
    }

    private static void pickUpALog(TestSingleplayerContext singleplayer) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ItemStack log = new ItemStack(Items.OAK_LOG);
            player.getInventory().add(log.copy());
            CriteriaTriggers.INVENTORY_CHANGED.trigger(player, player.getInventory(), log);
        });
    }

    /** Opens the handbook, as the shipped chapters and the synced progress make it, on chapter 1's map. */
    private static void openChapterOne(ClientGameTestContext context) {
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
            for (int index = 0; index < pages.size(); index++) {
                if (pages.get(index) instanceof HandbookPage.Chapter map && map.number() == 1) {
                    screen.goTo(index);
                    return;
                }
            }
            throw new AssertionError("no chapter 1 map in the handbook");
        });
        context.waitTicks(
                HandbookScreenTuning.current().flipTicks() + 2); // tick-wait: the page flip is a fixed animation
    }

    private void hold(ClientGameTestContext context) {
        for (int frame = 0; frame < HOLD_FRAMES; frame++) {
            frame(context);
        }
    }
}
