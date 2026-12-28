package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client GameTest for #2752: what the overlay makes of the script's fields, empty message and echoing headers, and that
 * a transmission waits, undrawn and untyped, while the pod the player is in has a warning up that costs hull, then goes
 * on from where it was.
 */
public class TransmissionStoryClientTest implements FabricClientGameTest {
    private static final List<String> CREW = List.of("Ann", "Bo");
    /** Ticks a waiting message is watched, far longer than a letter takes to type. */
    private static final int WATCHED_TICKS = 40;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        try (var _ = QuietTransmissions.shown();
                TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            ClientWait.until(
                    context, "the client in the world", client -> client.player != null && client.level != null);
            context.runOnClient(client -> theFieldsAndHeadersAreAsTheScriptSays());
            aMessageWaitsForAWarningToPass(context, singleplayer);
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
        TransmissionOverlay.enqueue(new TransmissionPayload(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, name), "Story Crew", "Ann", 0, deaths, crew));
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
        context.runOnClient(client -> show("t33", CREW, 0));
        ClientWait.until(
                context,
                "the message typing",
                client -> !TransmissionOverlay.bodyShown().isEmpty());
        require(context.computeOnClient(client -> TransmissionOverlay.drawn()), "a healthy pod shows the message");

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

        setHull(singleplayer, pod, 1f);
        ClientWait.until(context, "the message back", client -> TransmissionOverlay.drawn());
        ClientWait.until(
                context,
                "the message going on",
                client -> TransmissionOverlay.bodyShown().length() > typed);
        context.runOnClient(client -> TransmissionOverlay.reset());

        // One that arrives while the warning is up does not start.
        setHull(singleplayer, pod, 0.05f);
        context.waitTicks(WATCHED_TICKS);
        context.runOnClient(client -> TransmissionOverlay.enqueue(new TransmissionPayload(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t24"), "Story Crew", "Ann")));
        context.waitTicks(WATCHED_TICKS);
        require(!context.computeOnClient(client -> TransmissionOverlay.active()), "it waits in the queue");
        setHull(singleplayer, pod, 1f);
        ClientWait.until(context, "the queued message", client -> TransmissionOverlay.drawn());
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    private static void setHull(TestSingleplayerContext singleplayer, int pod, float share) {
        singleplayer.getServer().runOnServer(server -> {
            PodEntity found = TestEntities.require(server.overworld(), pod, PodEntity.class);
            found.setHull(found.maxHull() * share);
        });
    }
}
