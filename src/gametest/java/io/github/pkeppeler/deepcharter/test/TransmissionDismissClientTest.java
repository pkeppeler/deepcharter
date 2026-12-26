package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookPage;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreenTuning;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.ClientChecks;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.DrawnText;
import io.github.pkeppeler.deepcharter.test.support.HeardSounds;
import io.github.pkeppeler.deepcharter.test.support.HeldMoleTransmission;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.ShippedHandbook;
import io.github.pkeppeler.deepcharter.test.support.StoppedSounds;
import io.github.pkeppeler.deepcharter.transmission.RadioLine;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import io.github.pkeppeler.deepcharter.transmission.Transmissions;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.FormattedCharSequence;

/**
 * Client GameTest for #1949 and the panel side of #1954.
 *
 * <ul>
 *   <li>The dismiss key drops the transmission on screen while it is still typing, asks its arrival sound to stop,
 *       and the next one waiting takes its place within a second. Without the key the dropped one would type on for
 *       seconds and hold for {@code holdTicks}, so the bound tells the key from the transmission ending by itself.
 *       The dropped one is still in the comms log.
 *   <li>The same key clears a Directive complete popup within a second of its showing; without the key it stays
 *       for {@code toastMillis}.
 *   <li>A joiner's transmission (#1954) says on its panel how many came before it, and with both keys bound to long
 *       names on the narrowest GUI (320 x 240), every line the panel draws stays inside it, and the panel on the
 *       screen.
 *   <li>A header or a radio line that a resource pack leaves empty is drawn as a blank row (#1128).
 * </ul>
 */
public class TransmissionDismissClientTest implements FabricClientGameTest {
    private static final String CREW_NAME = "Dismiss Crew";
    /** The longest the key may take to act: far less than a transmission's typing and hold, or a popup's life. */
    private static final int ACTS_WITHIN_SECONDS = 1;
    /** How soon after it is added the popup must be pressed away, so its own five seconds cannot be what clears it. */
    private static final long POPUP_PRESSED_WITHIN_MILLIS = 2_000;
    /** A window and GUI scale that make the narrowest GUI the game draws: 320 x 240. */
    private static final int NARROW_WINDOW_WIDTH = 640;

    private static final int NARROW_WINDOW_HEIGHT = 480;
    private static final int NARROW_GUI_SCALE = 2;
    private static final int NARROW_GUI_WIDTH = 320;
    /** Long enough for every popup the press cleared to finish sliding out, for the still. */
    private static final int SLIDE_OUT_TICKS = 20;
    /** Where the cursor waits while the handbook is open: off the window, so nothing shows a tooltip. */
    private static final double OFF_SCREEN = -10_000;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        Identifier incoming = DeepSound.TRANSMISSION_INCOMING.event().location();
        try (HeardSounds arrivals = HeardSounds.listen(
                        context, sound -> sound.getIdentifier().equals(incoming));
                var _ = QuietTransmissions.shown();
                TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            singleplayer.getServer().runOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                require(Charters.found(server, player.getUUID(), CREW_NAME).isEmpty(), "founding should succeed");
                CharterId charter = Charters.charterOfOrThrow(server, player.getUUID())
                        .orElseThrow()
                        .id();
                for (String fired : List.of("t07", "t08")) {
                    Transmissions.fire(server, charter, id(fired));
                }
                HeldMoleTransmission.moleTransmission(server, player);
            });

            try (StoppedSounds stops = StoppedSounds.listen()) {
                aPressDropsTheTransmissionTypingAndItsSound(context, arrivals, stops);
            }
            aPressClearsADirectivePopup(context);
            aJoinersPanelCountsWhatCameBeforeAndLongBindingsStayInside(context);
            theHandbooksCommsSheetNamesTheKey(context);
            anEmptyTextIsDrawnAsABlankRow(context);
        }
    }

    private static void aPressDropsTheTransmissionTypingAndItsSound(
            ClientGameTestContext context, HeardSounds arrivals, StoppedSounds stops) {
        // The founding's welcome plays first, with the two fired behind it.
        ClientWait.until(context, "a transmission on screen", client -> TransmissionOverlay.active());
        Identifier dismissed = context.computeOnClient(
                client -> TransmissionOverlay.transmission().orElseThrow().id());
        require(
                !context.computeOnClient(client -> TransmissionOverlay.typed()),
                dismissed + " should still be typing at the press, so only the key can end it this soon");
        List<SoundInstance> played = arrivals.started();
        require(!played.isEmpty(), "the arrival sound of " + dismissed + " should have been played");
        SoundInstance arrival = played.getLast();
        require(!stops.stopped(arrival), "nothing should have stopped the arrival sound of " + dismissed + " yet");
        context.takeScreenshot("transmission-before-dismiss");

        context.getInput().pressKey(TransmissionDismissKeys.DISMISS);
        ClientWait.until(
                context,
                "the next transmission on screen in place of " + dismissed,
                ACTS_WITHIN_SECONDS,
                () -> context.computeOnClient(client -> TransmissionOverlay.transmission()
                        .map(Transmission::id)
                        .filter(shown -> !shown.equals(dismissed))
                        .isPresent()),
                () -> context.computeOnClient(client -> "on screen " + TransmissionOverlay.transmission()));
        // The arrival sound is a short note that may end by itself about now, so the stop is checked where it is
        // asked for, not by whether the sound still plays.
        require(stops.stopped(arrival), "the arrival sound of " + dismissed + " should be stopped with it");
        require(
                !context.computeOnClient(client -> TransmissionOverlay.typed()),
                "the next transmission starts typing from the beginning");
        context.takeScreenshot("transmission-after-dismiss");

        context.getInput().pressKey(TransmissionLogKeys.OPEN);
        ClientWait.until(
                context,
                "the comms log open",
                client -> client.gui.screen() instanceof TransmissionLogScreen screen
                        && screen.entries().size() >= 3);
        List<Identifier> listed =
                context.computeOnClient(client -> client.gui.screen() instanceof TransmissionLogScreen log
                        ? log.entries().stream().map(Transmission::id).toList()
                        : List.of());
        require(listed.contains(dismissed), "the log should still hold the dismissed " + dismissed + ": " + listed);
        context.runOnClient(client -> client.gui.setScreen(null));
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    private static void aPressClearsADirectivePopup(ClientGameTestContext context) {
        // The founding's own popups, the sign-on and the issued Mole, would hold the screen ahead of this one.
        context.runOnClient(client -> client.gui.toastManager().clear());
        long[] addedAt = new long[1];
        StepToast popup = context.computeOnClient(client -> {
            StepToast added = StepToast.of(Component.literal("Sign on: found a charter at the contract terminal."));
            client.gui.toastManager().addToast(added);
            addedAt[0] = System.currentTimeMillis();
            return added;
        });
        ClientWait.until(
                context,
                "the popup on screen",
                client -> popup.placement().isPresent() && popup.getWantedVisibility() == Toast.Visibility.SHOW);
        context.takeScreenshot("popup-before-dismiss");
        long pressedAfter = System.currentTimeMillis() - addedAt[0];
        require(
                pressedAfter < POPUP_PRESSED_WITHIN_MILLIS,
                "the popup should be pressed away within " + POPUP_PRESSED_WITHIN_MILLIS
                        + " ms of being added, so its own life cannot be what clears it; it was " + pressedAfter
                        + " ms");
        context.getInput().pressKey(TransmissionDismissKeys.DISMISS);
        ClientWait.until(
                context,
                "the popup told to go",
                ACTS_WITHIN_SECONDS,
                () -> context.computeOnClient(client -> popup.getWantedVisibility() == Toast.Visibility.HIDE),
                () -> "visibility " + context.computeOnClient(client -> popup.getWantedVisibility()));
        ClientWait.until(context, "the popup gone", client -> popup.placement().isEmpty());
        // Every popup on screen slides out, the founding's own Directive too: the still waits for the last of them.
        context.waitTicks(SLIDE_OUT_TICKS);
        context.takeScreenshot("popup-after-dismiss");
    }

    private static void aJoinersPanelCountsWhatCameBeforeAndLongBindingsStayInside(ClientGameTestContext context) {
        int scale = context.computeOnClient(client -> client.getWindow().getGuiScale());
        int windowWidth = context.computeOnClient(client -> client.getWindow().getWidth());
        int windowHeight = context.computeOnClient(client -> client.getWindow().getHeight());
        try {
            context.getInput().resizeWindow(NARROW_WINDOW_WIDTH, NARROW_WINDOW_HEIGHT);
            context.runOnClient(client -> {
                bind(TransmissionDismissKeys.DISMISS, InputConstants.KEY_RCONTROL);
                bind(TransmissionLogKeys.OPEN, InputConstants.KEY_SCROLLLOCK);
                client.getWindow().setGuiScale(NARROW_GUI_SCALE);
                TransmissionOverlay.reset();
                TransmissionOverlay.enqueue(new TransmissionPayload(id("t08"), CREW_NAME, "the Director", 4));
            });
            ClientWait.until(context, "the joiner's transmission typed", client -> TransmissionOverlay.typed());
            context.takeScreenshot("joiner-panel-long-bindings-narrow-gui");
            List<String> problems = context.computeOnClient(TransmissionDismissClientTest::panelProblems);
            require(problems.isEmpty(), "the panel's lines should stay inside it: " + problems);
        } finally {
            context.runOnClient(client -> {
                for (KeyMapping mapping : List.of(TransmissionDismissKeys.DISMISS, TransmissionLogKeys.OPEN)) {
                    mapping.setKey(mapping.getDefaultKey());
                }
                KeyMapping.resetMapping();
                client.getWindow().setGuiScale(scale);
                TransmissionOverlay.reset();
            });
            context.getInput().resizeWindow(windowWidth, windowHeight);
        }
    }

    /** The comms sheet of the handbook's controls pages names the key with its row (#1949's "names the key once"). */
    private static void theHandbooksCommsSheetNamesTheKey(ClientGameTestContext context) {
        String title =
                context.computeOnClient(client -> Component.translatable("deepcharter.handbook.controls.comms.title")
                        .getString());
        String row = context.computeOnClient(client -> Component.translatable(
                        "deepcharter.handbook.controls.comms.dismiss",
                        // The sheet draws a key in brackets.
                        "["
                                + TransmissionDismissKeys.DISMISS
                                        .getTranslatedKeyMessage()
                                        .getString() + "]")
                .getString());
        List<HandbookPage> pages = context.computeOnClient(ShippedHandbook::everyChapterFull);
        context.setScreen(() -> new HandbookScreen(pages, id -> true, id -> {}, List.of()));
        ClientWait.screen(context, HandbookScreen.class);
        context.getInput().setCursorPos(OFF_SCREEN, OFF_SCREEN);
        String drawn = context.computeOnClient(client -> {
            HandbookScreen screen = ClientSession.screen(client, HandbookScreen.class);
            for (int turned = 0; turned <= pages.size(); turned++) {
                for (int tick = 0; tick < HandbookScreenTuning.current().flipTicks(); tick++) {
                    screen.tick();
                }
                List<String> texts =
                        DrawnText.of(screen).stream().map(DrawnText.Drawn::text).toList();
                if (texts.contains(title)) {
                    return String.join(" ", texts);
                }
                screen.keyPressed(new KeyEvent(InputConstants.KEY_RIGHT, 0, 0));
            }
            throw new AssertionError("the book has no sheet titled '" + title + "'");
        });
        require(
                drawn.replaceAll("\\s+", " ").contains(row),
                "the comms sheet should carry the dismiss row '" + row + "': " + drawn);
        context.waitTicks(2);
        context.takeScreenshot("handbook-comms-sheet");
        context.setScreen(() -> null);
    }

    /** What is wrong with the panel on screen: a drawn line outside it, or a missing count or key name. */
    private static List<String> panelProblems(Minecraft client) {
        int guiWidth = client.getWindow().getGuiScaledWidth();
        int guiHeight = client.getWindow().getGuiScaledHeight();
        List<String> problems = new ArrayList<>();
        if (guiWidth != NARROW_GUI_WIDTH) {
            problems.add("the GUI is " + guiWidth + " wide, not the narrowest, " + NARROW_GUI_WIDTH);
        }
        HudKeepClear.Rect panel = HudKeepClear.rects(client, guiWidth, guiHeight).stream()
                .filter(rect -> rect.what().equals("transmission"))
                .findFirst()
                .orElseThrow(() -> new AssertionError("the transmission panel is on screen"));
        if (panel.x() < 0 || panel.y() < 0 || panel.right() > guiWidth || panel.bottom() > guiHeight) {
            problems.add("the panel " + panel + " leaves the " + guiWidth + " by " + guiHeight + " screen");
        }
        List<DrawnText.Drawn> drawn = DrawnText.of(graphics -> TransmissionHud.extract(graphics, DeltaTracker.ZERO));
        for (DrawnText.Drawn line : drawn) {
            ClientChecks.Box box = line.box();
            if (box.x() < panel.x()
                    || box.y() < panel.y()
                    || box.x() + box.width() > panel.right()
                    || box.y() + box.height() > panel.bottom()) {
                problems.add("'" + line.shortText() + "' at " + box + " leaves the panel " + panel);
            }
        }
        String all = String.join(" ", drawn.stream().map(DrawnText.Drawn::text).toList());
        for (String expected : List.of("Latest of 5", "Right Control", "Scroll Lock")) {
            if (!all.contains(expected)) {
                problems.add("the panel should say '" + expected + "': " + all);
            }
        }
        return problems;
    }

    private static void bind(KeyMapping mapping, int key) {
        mapping.setKey(InputConstants.Type.KEYBOARD.getOrCreate(key));
        KeyMapping.resetMapping();
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name);
    }

    private static void anEmptyTextIsDrawnAsABlankRow(ClientGameTestContext context) {
        context.runOnClient(client -> client.gui.setScreen(null));
        drawsWithEmpty(
                context,
                "deepcharter.transmission.framing.live",
                client -> TransmissionOverlay.enqueue(new TransmissionPayload(id("t01"), CREW_NAME, "Director", 0)));
        drawsWithEmpty(context, RadioLine.BOARD.bodyKey(), client -> TransmissionOverlay.radio(RadioLine.BOARD));
    }

    /** Draws the panel of what {@code send} puts up while {@code key} is empty text: a throw would end the client. */
    private static void drawsWithEmpty(ClientGameTestContext context, String key, Consumer<Minecraft> send) {
        Language shipped = context.computeOnClient(client -> Language.getInstance());
        try {
            context.runOnClient(client -> {
                Language.inject(emptied(shipped, key));
                TransmissionOverlay.reset();
                send.accept(client);
            });
            ClientWait.until(context, "a panel with " + key + " empty", client -> TransmissionOverlay.active());
            context.waitTicks(2); // tick-wait: frames that draw it
            context.runOnClient(client -> require(
                    TransmissionHud.lineBoxes(
                                    client,
                                    client.getWindow().getGuiScaledWidth(),
                                    client.getWindow().getGuiScaledHeight())
                            .stream()
                            .anyMatch(box -> box.what().startsWith("header line")),
                    "the panel keeps its header row with " + key + " empty"));
        } finally {
            context.runOnClient(client -> {
                TransmissionOverlay.reset();
                Language.inject(shipped);
            });
        }
    }

    /** {@code shipped} with the text of {@code key} empty. */
    private static Language emptied(Language shipped, String key) {
        return new Language() {
            @Override
            public String getOrDefault(String id, String fallback) {
                return id.equals(key) ? "" : shipped.getOrDefault(id, fallback);
            }

            @Override
            public boolean has(String id) {
                return shipped.has(id);
            }

            @Override
            public boolean isDefaultRightToLeft() {
                return shipped.isDefaultRightToLeft();
            }

            @Override
            public FormattedCharSequence getVisualOrder(FormattedText text) {
                return shipped.getVisualOrder(text);
            }
        };
    }
}
