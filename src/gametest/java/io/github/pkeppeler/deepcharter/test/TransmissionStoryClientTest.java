package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.sound.VoiceDuck;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionLogScreen;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.client.ui.HudKeepClear;
import io.github.pkeppeler.deepcharter.creature.BossFightFlag;
import io.github.pkeppeler.deepcharter.creature.HeldFlag;
import io.github.pkeppeler.deepcharter.creature.boss.BossFights;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HeardSounds;
import io.github.pkeppeler.deepcharter.test.support.Payloads;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.transmission.Transmission;
import io.github.pkeppeler.deepcharter.transmission.TransmissionCatalog;
import io.github.pkeppeler.deepcharter.transmission.TransmissionLogPayload;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import io.github.pkeppeler.deepcharter.wreck.WreckRegistry;
import io.github.pkeppeler.deepcharter.wreck.WreckState;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for #2752: what the overlay makes of the script's fields, empty message and echoing headers, and that
 * a transmission waits, undrawn and untyped, while the pod the player is in has a warning up that costs hull, then goes
 * on from where it was.
 */
public class TransmissionStoryClientTest implements FabricClientGameTest {
    private static final List<String> CREW = List.of("Ann", "Bo");
    /** Ticks over the look's {@code calmTicks}. */
    private static final int CALM_TICKS = 80;
    /** Ticks a waiting message is watched, far longer than a letter takes to type. */
    private static final int WATCHED_TICKS = 40;
    /** Ticks of calm well under the look's {@code calmTicks}. */
    private static final int CALM_NOT_YET_TICKS = 10;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (var _ = QuietTransmissions.shown();
                TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            context.runOnClient(client -> theFieldsAndHeadersAreAsTheScriptSays());
            context.runOnClient(TransmissionStoryClientTest::theSuitHoldsOnFoot);
            aMessageWaitsForAWarningToPass(context, singleplayer);
            aWreckHoldsAndAnEmptyTankDoesNot(context, singleplayer);
            aWaitingMessageCountsAsNotThere(context, singleplayer);
            aMessageHasItsWholeTimeAfterAHoldOrAReplay(context, singleplayer);
            context.runOnClient(TransmissionStoryClientTest::thePayIsSaidUnderTheMessage);
            context.runOnClient(TransmissionStoryClientTest::theLogKeepsRoomForTheText);
            aReplayDoesNotPlayTwice(context, singleplayer);
            aReplayIsNotHeldByTheOneBeforeIt(context, singleplayer);
            aHoldOnThePlayerHoldsAMessage(context, singleplayer);
            aBossFightHoldsAMessage(context);
        }
    }

    private static void theFieldsAndHeadersAreAsTheScriptSays() {
        String t19 = bodyOf("t19", CREW, 0);
        require(t19.startsWith("Congratulations, [CREW_NAME], on reaching [DEPTH_MILESTONE]!"), "T19 misfires: " + t19);
        require(bodyOf("t22", CREW, 0).equals("\n\n▌END OF MESSAGE"), "T22 is empty: " + bodyOf("t22", CREW, 0));
        require(header().equals("▌INCOMING —"), "T22 has no sender: " + header());
        require(bodyOf("t28", CREW, 3).contains("to date: 3."), "T28 counts: " + bodyOf("t28", CREW, 3));
        require(bodyOf("t32", CREW, 0).startsWith("Ann? Bo? That you lot?"), "T32 names: " + bodyOf("t32", CREW, 0));
        require(
                bodyOf("t32", List.of("Ann"), 0).startsWith("Ann? Ann? "),
                "a crew of one: " + bodyOf("t32", List.of("Ann"), 0));
        require(bodyOf("t29", CREW, 0).endsWith("\n\n▌TEMPLATE ENDS"), "T29 ends: " + bodyOf("t29", CREW, 0));
        require(
                header().equals("▌INCOMING — PERSONNEL, H. COLOM & CO.\n▌ECHO — .OC & MOLOC .H ,LENNOSREP"),
                "T29 echoes: " + header());
        String t33 = bodyOf("t33", CREW, 0);
        require(t33.endsWith("\n\n▌END OF TEMPLATE"), "T33 ends: " + t33);
        require(
                header().equals("▌INCOMING — PERSONNEL, TEMPLATE 0\n▌ECHO — 0 ETALPMET ,LENNOSREP"),
                "T33 echoes: " + header());
        // How long the longest of the script stays: typed out, then held.
        double seconds =
                (header().length() + t33.length()) / CrtTuning.current().lettersPerSecond()
                        + TransmissionLook.current().holdTicks() / 20.0;
        DeepCharter.LOGGER.info("[transmission-t33] on screen for {} s", seconds);
        TransmissionOverlay.reset();
    }

    private static void show(String name, List<String> crew, int deaths) {
        TransmissionOverlay.reset();
        TransmissionOverlay.enqueue(new TransmissionPayload(id(name), "Story Crew", "Ann", 0, deaths, crew, 0));
        TransmissionOverlay.tick();
    }

    private static String bodyOf(String name, List<String> crew, int deaths) {
        show(name, crew, deaths);
        return TransmissionOverlay.bodyFull();
    }

    /** The whole header of what is on screen, read once it has typed. */
    private static String header() {
        for (int tick = 0; tick < 2000 && TransmissionOverlay.bodyShown().isEmpty(); tick++) {
            TransmissionOverlay.tick();
        }
        return TransmissionOverlay.headerShown();
    }

    private static void aMessageWaitsForAWarningToPass(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int pod = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            PodEntity created = TestEntities.create(PodRegistry.POD, player.level());
            created.setPos(player.getX(), player.getY(), player.getZ());
            player.level().addFreshEntity(created);
            if (!player.startRiding(created)) {
                throw new AssertionError("the player could not mount the pod");
            }
            return created.getId();
        });
        ClientWait.until(
                context,
                "the player in the pod",
                client -> client.player != null && client.player.getVehicle() != null);
        HeardSounds arrivals = arrivals(context);
        context.runOnClient(client -> show("t33", CREW, 0));
        ClientWait.until(
                context,
                "the message typing",
                client -> !TransmissionOverlay.bodyShown().isEmpty());
        require(context.computeOnClient(client -> TransmissionOverlay.drawn()), "a healthy pod shows the message");
        ClientWait.until(context, "the drone turned down", client -> VoiceDuck.level() > 0.5f);

        setHull(singleplayer, pod, 0.05f);
        ClientWait.until(
                context,
                "the message held for the low hull",
                client -> TransmissionOverlay.active() && !TransmissionOverlay.drawn());
        int typed = context.computeOnClient(
                client -> TransmissionOverlay.bodyShown().length());
        context.runOnClient(client -> TransmissionOverlay.dismiss());
        context.waitTicks(WATCHED_TICKS);
        context.runOnClient(client -> {
            require(TransmissionOverlay.active(), "a message that waits cannot be dismissed");
            require(TransmissionOverlay.bodyShown().length() == typed, "a message that waits types no further");
            require(TransmissionHud.panel(client, 320, 240).isEmpty(), "a message that waits takes no room on the HUD");
        });
        context.takeScreenshot("transmission-waiting");

        // A reason that comes and goes must not make it flash: it waits until things have been calm for a while.
        for (int turn = 0; turn < 3; turn++) {
            setHull(singleplayer, pod, 1f);
            context.waitTicks(CALM_NOT_YET_TICKS);
            require(
                    context.computeOnClient(client -> !TransmissionOverlay.drawn()),
                    "a moment's calm does not bring it back");
            setHull(singleplayer, pod, 0.05f);
            context.waitTicks(CALM_NOT_YET_TICKS);
        }

        setHull(singleplayer, pod, 1f);
        ClientWait.until(context, "the message back", client -> TransmissionOverlay.drawn());
        ClientWait.until(
                context,
                "the message going on",
                client -> TransmissionOverlay.bodyShown().length() > typed);
        ClientWait.until(context, "the drone turned down again", client -> VoiceDuck.level() > 0.5f);
        require(arrivals.started().size() == 1, "coming and going plays no second sound: " + arrivals.started());
        arrivals.close();
        context.runOnClient(client -> TransmissionOverlay.reset());

        // One that arrives while the warning is up does not start.
        setHull(singleplayer, pod, 0.05f);
        context.waitTicks(WATCHED_TICKS);
        context.runOnClient(client -> TransmissionOverlay.enqueue(t24()));
        context.waitTicks(WATCHED_TICKS);
        require(!context.computeOnClient(client -> TransmissionOverlay.active()), "it waits in the queue");
        setHull(singleplayer, pod, 1f);
        ClientWait.until(context, "the queued message", client -> TransmissionOverlay.drawn());
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    /** Every arrival sound of a transmission from here on. */
    private static HeardSounds arrivals(ClientGameTestContext context) {
        Identifier incoming = DeepSound.TRANSMISSION_INCOMING.event().location();
        return HeardSounds.listen(context, sound -> sound.getIdentifier().equals(incoming));
    }

    private static boolean onScreen(String name) {
        return TransmissionOverlay.drawn()
                && TransmissionOverlay.transmission()
                        .filter(shown -> shown.id().equals(id(name)))
                        .isPresent();
    }

    /** Replaying the very message that waits, on screen or still queued, shows it once, with one sound. */
    private static void aReplayDoesNotPlayTwice(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int pod = riddenPod(context);
        for (boolean started : new boolean[] {true, false}) {
            setHull(singleplayer, pod, started ? 1f : 0.05f);
            context.waitTicks(started ? CALM_TICKS : WATCHED_TICKS);
            try (HeardSounds arrivals = arrivals(context)) {
                context.runOnClient(client -> {
                    TransmissionOverlay.reset();
                    TransmissionOverlay.enqueue(Payloads.transmission(id("t24"), "Story Crew", "Ann", 3));
                });
                if (started) {
                    ClientWait.until(context, "t24 on screen", client -> onScreen("t24"));
                    setHull(singleplayer, pod, 0.05f);
                    ClientWait.until(context, "t24 held", client -> !TransmissionOverlay.drawn());
                } else {
                    context.waitTicks(WATCHED_TICKS);
                }
                context.runOnClient(client -> TransmissionOverlay.replay(t24()));
                ClientWait.until(context, "the replay of what waits", client -> onScreen("t24"));
                require(
                        context.computeOnClient(client -> TransmissionOverlay.filed() == 3),
                        "it keeps its count of filed messages");
                context.runOnClient(client -> TransmissionOverlay.dismiss());
                setHull(singleplayer, pod, 1f);
                context.waitTicks(CALM_TICKS);
                require(
                        context.computeOnClient(client -> !TransmissionOverlay.active()),
                        "it does not come a second time");
                require(arrivals.started().size() == 1, "one sound for it: " + arrivals.started());
            }
        }
    }

    /** A replay asked for while a message plays is not caught behind it when a warning starts. */
    private static void aReplayIsNotHeldByTheOneBeforeIt(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int pod = riddenPod(context);
        context.runOnClient(client -> show("t33", CREW, 0));
        ClientWait.until(context, "t33 on screen", client -> onScreen("t33"));
        context.runOnClient(client -> TransmissionOverlay.replay(t24()));
        setHull(singleplayer, pod, 0.05f);
        ClientWait.until(context, "the replay over the warning", client -> onScreen("t24"));
        context.runOnClient(client -> TransmissionOverlay.dismiss());
        setHull(singleplayer, pod, 1f);
        ClientWait.until(context, "the one before it, after", client -> onScreen("t33"));
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    /** Held or replayed near the end of its time, a message still has all of it (#2752). */
    private static void aMessageHasItsWholeTimeAfterAHoldOrAReplay(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int pod = riddenPod(context);
        int most = TransmissionLook.current().holdTicks();
        context.runOnClient(client -> show("t24", CREW, 0));
        ClientWait.until(context, "t24 typed", client -> TransmissionOverlay.typed());
        context.waitTicks(most - 20);
        setHull(singleplayer, pod, 0.05f);
        ClientWait.until(context, "t24 held", client -> !TransmissionOverlay.drawn());
        setHull(singleplayer, pod, 1f);
        ClientWait.until(context, "t24 back", client -> onScreen("t24"));
        context.waitTicks(most - 20);
        require(context.computeOnClient(client -> onScreen("t24")), "after a hold it has its whole time again");

        context.runOnClient(client -> show("t24", CREW, 0));
        ClientWait.until(context, "t24 typed again", client -> TransmissionOverlay.typed());
        context.waitTicks(most - 20);
        context.runOnClient(client -> TransmissionOverlay.replay(t24()));
        context.waitTicks(most - 20);
        require(context.computeOnClient(client -> onScreen("t24")), "replaying it gives it its whole time again");
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    /** A message that pays says how much under itself; after a catch-up, what all of them paid. */
    private static void thePayIsSaidUnderTheMessage(Minecraft client) {
        show("t29", CREW, 0);
        require(footer(client).contains("Personnel bonus: $10,000"), "T29 says its pay: " + footer(client));
        HudKeepClear.Rect pay = footerPart(client, "bright", "Personnel bonus");
        HudKeepClear.Rect keys = footerPart(client, "dim", "comms log");
        require(pay.y() == keys.y(), "the pay, bright, and the dim keys share a row: " + pay + " " + keys);
        show("t24", CREW, 0);
        require(!footer(client).contains("Personnel bonus"), "T24 pays nothing: " + footer(client));
        TransmissionOverlay.reset();
        TransmissionOverlay.enqueue(new TransmissionPayload(id("t33"), "Story Crew", "Ann", 14, 0, CREW, 21_000));
        TransmissionOverlay.tick();
        require(
                footer(client).contains("Personnel bonuses: $21,000 in all"),
                "a catch-up says what all of them paid: " + footer(client));
        footerPart(client, "bright", "Latest of 15 messages");
        footerPart(client, "bright", "Personnel bonuses");
        footerPart(client, "dim", "dismiss");
        require(!footer(client).contains("comms log"), "a catch-up names the log's key once: " + footer(client));
        TransmissionOverlay.reset();
    }

    /** The footer's {@code colour} part, bright or dim, that reads {@code words}, on the narrowest GUI. */
    private static HudKeepClear.Rect footerPart(Minecraft client, String colour, String words) {
        return TransmissionHud.lineBoxes(client, 320, 240).stream()
                .filter(box -> box.what().startsWith("footer " + colour + " ")
                        && box.what().contains(words))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no " + colour + " footer part reads " + words));
    }

    /** Every footer part of the panel on the narrowest GUI, joined as they are read. */
    private static String footer(Minecraft client) {
        return TransmissionHud.lineBoxes(client, 320, 240).stream()
                .map(HudKeepClear.Rect::what)
                .filter(what -> what.startsWith("footer "))
                .map(what -> what.substring(what.indexOf('"') + 1, what.length() - 1))
                .collect(Collectors.joining(" "));
    }

    /** The comms log keeps five rows of text on a low screen, and five rows of its list on a tall one. */
    private static void theLogKeepsRoomForTheText(Minecraft client) {
        List<Identifier> received = TransmissionCatalog.all().stream()
                .map(Transmission::id)
                .takeWhile(each -> !each.equals(id("t30")))
                .toList();
        require(received.getLast().equals(id("t29")), "the chosen row is the newest: " + received.getLast());
        TransmissionLogScreen log =
                new TransmissionLogScreen(new TransmissionLogPayload(received, "Story Crew", "Ann", 0, CREW));
        log.init(320, 240);
        require(log.textRows() >= 5, "at 320 x 240 the text keeps five rows, has " + log.textRows());
        require(
                log.chosenLines().stream().anyMatch(line -> line.startsWith("Personnel bonus: $10,000")),
                "the log's entry says the pay: " + log.chosenLines());
        log.init(854, 480);
        long rows = log.children().stream()
                .filter(child -> child instanceof Button button
                        && button.getMessage().getString().contains(" · "))
                .count();
        require(rows == 5, "with room the list shows five rows, shows " + rows);
    }

    /** Queues a message and ticks once: whether it stays off the screen. */
    private static boolean waits() {
        TransmissionOverlay.reset();
        TransmissionOverlay.enqueue(t24());
        TransmissionOverlay.tick();
        boolean held = !TransmissionOverlay.active();
        TransmissionOverlay.reset();
        return held;
    }

    /**
     * On foot: a suit whose air runs out holds, and one that cannot be read does not. The client's copy of each is set
     * in the task that reads it, so the server cannot put its own back first.
     */
    private static void theSuitHoldsOnFoot(Minecraft client) {
        LocalPlayer player = ClientSession.player(client);
        player.setAttached(SuitRegistry.SUIT, Versioned.of(new SuitState(2f, true, SuitState.Mode.EXPOSED, 1f, 1)));
        require(waits(), "a suit nearly out of air holds a message");
        player.setAttached(SuitRegistry.SUIT, new Versioned.Unreadable<>(new CompoundTag()));
        require(!waits(), "a suit that cannot be read warns of nothing");
        player.removeAttached(SuitRegistry.SUIT);
        require(!waits(), "nothing holds a message with no warning up");
    }

    /**
     * While the server says something holds the player (a limpet on the suit here), a message waits; it plays once the
     * hold is over and things have been calm.
     */
    private static void aHoldOnThePlayerHoldsAMessage(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        context.runOnClient(client -> TransmissionOverlay.reset());
        setLimpet(singleplayer, true);
        ClientWait.until(context, "the hold told", client -> client.player != null && HeldFlag.on(client.player));
        context.runOnClient(client -> TransmissionOverlay.enqueue(t24()));
        context.waitTicks(WATCHED_TICKS);
        require(context.computeOnClient(client -> !TransmissionOverlay.active()), "a message waits while held");
        setLimpet(singleplayer, false);
        ClientWait.until(context, "the hold over", client -> client.player != null && !HeldFlag.on(client.player));
        require(context.computeOnClient(client -> !TransmissionOverlay.drawn()), "not at once");
        ClientWait.until(context, "the message after the calm", client -> onScreen("t24"));
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    /** The fight of a boss that the test adds, as the next boss adds its own: no other code knows of it (#2804). */
    private static final AtomicBoolean IN_A_FIGHT = new AtomicBoolean();

    static {
        BossFights.register(player -> IN_A_FIGHT.get());
    }

    /**
     * A message that comes due as a boss wakes is off the screen for the whole fight and plays after it, once.
     */
    private static void aBossFightHoldsAMessage(ClientGameTestContext context) {
        context.runOnClient(client -> TransmissionOverlay.reset());
        IN_A_FIGHT.set(true);
        ClientWait.until(context, "the fight told", client -> client.player != null && BossFightFlag.on(client.player));
        try (HeardSounds arrivals = arrivals(context)) {
            context.runOnClient(client -> TransmissionOverlay.enqueue(t24()));
            context.waitTicks(WATCHED_TICKS);
            require(context.computeOnClient(client -> !TransmissionOverlay.active()), "a message waits out the fight");
            IN_A_FIGHT.set(false);
            ClientWait.until(
                    context, "the fight over", client -> client.player != null && !BossFightFlag.on(client.player));
            ClientWait.until(context, "the message after the calm", client -> onScreen("t24"));
            context.waitTicks(WATCHED_TICKS);
            require(arrivals.started().size() == 1, "it plays once: " + arrivals.started());
        }
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    private static void setLimpet(TestSingleplayerContext singleplayer, boolean on) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            if (on) {
                player.setAttached(SuitLimpet.STATE, Versioned.of(new SuitLimpet.State(true, 0, 0, 0)));
            } else {
                player.removeAttached(SuitLimpet.STATE);
            }
        });
    }

    private static void aWreckHoldsAndAnEmptyTankDoesNot(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int pod = riddenPod(context);
        onPod(singleplayer, pod, found -> found.setFuel(0f));
        awaitRidden(
                context,
                "the stranded warning",
                (player, ridden) -> PodStatusHud.readout(player, ridden).stream()
                        .anyMatch(line -> line.kind() == PodStatusHud.Kind.ALERT));
        require(!context.computeOnClient(client -> waits()), "a dry tank may stand for long: it holds nothing back");
        setLava(singleplayer, pod, true);
        awaitRidden(context, "lava on the hull", (player, ridden) -> ridden.hullBurning());
        require(context.computeOnClient(client -> waits()), "a warning that costs hull holds a message");
        setLava(singleplayer, pod, false);
        ClientWait.until(context, "the lava gone", client -> !waits());
        onPod(singleplayer, pod, found -> found.setAttached(WreckRegistry.STATE, Versioned.of(WreckState.WRECKED)));
        awaitRidden(context, "the wreck", (player, ridden) -> Wrecks.isWreck(ridden));
        require(context.computeOnClient(client -> waits()), "a wreck holds a message");
        onPod(singleplayer, pod, found -> {
            found.removeAttached(WreckRegistry.STATE);
            found.setFuel(100f);
        });
        ClientWait.until(context, "the pod whole again", client -> !waits());
    }

    /**
     * A message that waits is not there for the rest of the game either: the dismiss key goes to the objective line, a
     * step popup is not held back, the drone is not turned down for it, and a replay the player asks for shows.
     */
    private static void aWaitingMessageCountsAsNotThere(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int pod = riddenPod(context);
        setHull(singleplayer, pod, 1f);
        context.runOnClient(client -> show("t33", CREW, 0));
        ClientWait.until(context, "the drone turned down", client -> VoiceDuck.level() > 0.5f);
        setHull(singleplayer, pod, 0.05f);
        ClientWait.until(
                context, "the message held", client -> TransmissionOverlay.active() && !TransmissionOverlay.drawn());
        ClientWait.until(context, "the drone back up", client -> VoiceDuck.level() == 0f);

        StepToast popup = context.computeOnClient(client -> {
            StepToast added = StepToast.of(Component.literal("A step."));
            client.gui.toastManager().addToast(added);
            return added;
        });
        ClientWait.until(
                context,
                "the popup over the waiting message",
                client -> popup.placement().isPresent());
        context.getInput().pressKey(TransmissionDismissKeys.DISMISS);
        // Within a second: the popup's own life is far longer, so only the key can end it this soon.
        ClientWait.until(
                context,
                "the key clears the popup",
                1,
                () -> context.computeOnClient(client -> popup.getWantedVisibility() == Toast.Visibility.HIDE),
                () -> "visibility " + context.computeOnClient(client -> popup.getWantedVisibility()));
        require(context.computeOnClient(client -> TransmissionOverlay.active()), "and leaves the waiting message");

        context.runOnClient(client -> TransmissionOverlay.replay(t24()));
        ClientWait.until(context, "the replay, over the warning", client -> onScreen("t24"));
        context.runOnClient(client -> TransmissionOverlay.dismiss());
        context.waitTicks(WATCHED_TICKS);
        require(
                context.computeOnClient(client -> !TransmissionOverlay.active()),
                "the one that waited is back in the queue, and still waits");
        setHull(singleplayer, pod, 1f);
        ClientWait.until(context, "it back", client -> onScreen("t33"));
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    private static int riddenPod(ClientGameTestContext context) {
        return context.computeOnClient(
                client -> Objects.requireNonNull(ClientSession.player(client).getVehicle(), "the player is in the pod")
                        .getId());
    }

    private static TransmissionPayload t24() {
        return Payloads.transmission(id("t24"), "Story Crew", "Ann");
    }

    private static Identifier id(String name) {
        return Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name);
    }

    private static void setLava(TestSingleplayerContext singleplayer, int pod, boolean lava) {
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.setPermanentlyInvulnerable(true);
            PodEntity found = TestEntities.require(server.overworld(), pod, PodEntity.class);
            server.overworld()
                    .setBlockAndUpdate(
                            found.blockPosition(),
                            lava ? Blocks.LAVA.defaultBlockState() : Blocks.AIR.defaultBlockState());
            if (!lava) {
                found.setHull(found.maxHull());
            }
        });
    }

    private static void setHull(TestSingleplayerContext singleplayer, int pod, float share) {
        onPod(singleplayer, pod, found -> found.setHull(found.maxHull() * share));
    }

    private static void onPod(TestSingleplayerContext singleplayer, int pod, Consumer<PodEntity> change) {
        singleplayer
                .getServer()
                .runOnServer(server -> change.accept(TestEntities.require(server.overworld(), pod, PodEntity.class)));
    }

    /** Waits until the client's copy of the pod the player is in reads as {@code until} says. */
    private static void awaitRidden(
            ClientGameTestContext context, String what, BiPredicate<LocalPlayer, PodEntity> until) {
        ClientWait.until(
                context,
                what,
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity ridden
                        && until.test(client.player, ridden));
    }
}
