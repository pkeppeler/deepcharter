package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.client.creature.hush.ClientHush;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.pod.PodStatusHud;
import io.github.pkeppeler.deepcharter.client.sound.VoiceDuck;
import io.github.pkeppeler.deepcharter.client.theme.TransmissionLook;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionDismissKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionHud;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.client.ui.CrtTuning;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.hush.HushShape;
import io.github.pkeppeler.deepcharter.creature.hush.HushStatePayload;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.suit.SuitRegistry;
import io.github.pkeppeler.deepcharter.suit.SuitState;
import io.github.pkeppeler.deepcharter.test.mixin.LamplessFigureDataAccess;
import io.github.pkeppeler.deepcharter.test.mixin.TallyDataAccess;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.HeardSounds;
import io.github.pkeppeler.deepcharter.test.support.Payloads;
import io.github.pkeppeler.deepcharter.test.support.QuietTransmissions;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.transmission.TransmissionPayload;
import io.github.pkeppeler.deepcharter.wreck.WreckRegistry;
import io.github.pkeppeler.deepcharter.wreck.WreckState;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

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
            context.runOnClient(TransmissionStoryClientTest::theSuitAndACreatureHoldOnFoot);
            aMessageWaitsForAWarningToPass(context, singleplayer);
            aWreckHoldsAndAnEmptyTankDoesNot(context, singleplayer);
            aWaitingMessageCountsAsNotThere(context, singleplayer);
            aReplayDoesNotPlayTwice(context, singleplayer);
            aReplayIsNotHeldByTheOneBeforeIt(context, singleplayer);
            aTallyAndAFigureHold(context, singleplayer);
            theHushHoldsBesideATendon(context, singleplayer);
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
        context.runOnClient(client -> TransmissionOverlay.enqueue(Payloads.transmission(
                Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "t24"), "Story Crew", "Ann")));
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
                context.runOnClient(
                        client -> TransmissionOverlay.replay(Payloads.transmission(id("t24"), "Story Crew", "Ann")));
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
        context.runOnClient(
                client -> TransmissionOverlay.replay(Payloads.transmission(id("t24"), "Story Crew", "Ann")));
        setHull(singleplayer, pod, 0.05f);
        ClientWait.until(context, "the replay over the warning", client -> onScreen("t24"));
        context.runOnClient(client -> TransmissionOverlay.dismiss());
        setHull(singleplayer, pod, 1f);
        ClientWait.until(context, "the one before it, after", client -> onScreen("t33"));
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    /** A Tally clamped beside the player and a figure that holds their pod each hold a message. */
    private static void aTallyAndAFigureHold(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int pod = riddenPod(context);
        ClientWait.until(context, "nothing to wait for", client -> !waits());
        for (boolean tally : new boolean[] {true, false}) {
            int creature = singleplayer.getServer().computeOnServer(server -> {
                ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
                Mob mob = tally
                        ? TestEntities.create(CreatureRegistry.TALLY, player.level())
                        : TestEntities.create(CreatureRegistry.LAMPLESS_FIGURE, player.level());
                mob.setNoAi(true);
                mob.setNoGravity(true);
                mob.setPos(player.getX(), player.getY(), player.getZ());
                player.level().addFreshEntity(mob);
                if (tally) {
                    mob.getEntityData().set(TallyDataAccess.clamped(), true);
                } else {
                    mob.getEntityData().set(LamplessFigureDataAccess.holding(), pod);
                }
                return mob.getId();
            });
            ClientWait.until(context, tally ? "a clamped Tally holds" : "a figure holds", client -> waits());
            singleplayer
                    .getServer()
                    .runOnServer(server -> TestEntities.require(server.overworld(), creature, Mob.class)
                            .discard());
            ClientWait.until(context, "nothing to wait for again", client -> !waits());
        }
    }

    /**
     * The Hush's lobe is measured from the skin's resting height, as the server measures a grip, also beside a tendon
     * where the skin itself rides high.
     */
    private static void theHushHoldsBesideATendon(ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int[] column = context.computeOnClient(client -> {
            for (int x = 0; x < 200; x++) {
                for (int z = 0; z < 200; z++) {
                    if (HushShape.sag(x, z) > 9) {
                        return new int[] {x, z};
                    }
                }
            }
            throw new AssertionError("no tendon in 200 blocks");
        });
        double x = column[0];
        double z = column[1];
        double rest = context.computeOnClient(client -> {
            ClientLevel level = Objects.requireNonNull(client.level, "a world is loaded");
            CampaignBands.Band band = CampaignBands.layer(HushShape.LAYER);
            return HushShape.restHeight(
                    LayerChain.layerAt(level, band.maxY() - band.height() + 4).orElseThrow());
        });
        double depth = 30;
        singleplayer
                .getServer()
                .runOnServer(server -> ServerPlayNetworking.send(
                        server.getPlayerList().getPlayers().getFirst(),
                        new HushStatePayload(UUID.randomUUID(), x, z, (float) depth)));
        ClientWait.until(context, "a lobe down to the body", client -> reaches(client, x, rest - depth - 1, z));
        context.runOnClient(client -> {
            require(!reaches(client, x, rest - depth - 20, z), "a body far under the tip is free");
            require(!reaches(client, x, rest + 20, z), "a body far over the skin is free");
        });
    }

    /** Whether the client's Hush is on a body a block high whose feet are at (x, y, z). */
    private static boolean reaches(Minecraft client, double x, double y, double z) {
        ClientLevel level = Objects.requireNonNull(client.level, "a world is loaded");
        return ClientHush.reachesNear(level, new AABB(x - 0.3, y, z - 0.3, x + 0.3, y + 1, z + 0.3));
    }

    /** Queues a message and ticks once: whether it stays off the screen. */
    private static boolean waits() {
        TransmissionOverlay.reset();
        TransmissionOverlay.enqueue(Payloads.transmission(id("t24"), "Story Crew", "Ann"));
        TransmissionOverlay.tick();
        boolean held = !TransmissionOverlay.active();
        TransmissionOverlay.reset();
        return held;
    }

    /**
     * On foot: a suit whose air runs out holds, one that cannot be read does not, and a limpet on the suit does. The
     * client's copy of each is set in the task that reads it, so the server cannot put its own back first.
     */
    private static void theSuitAndACreatureHoldOnFoot(Minecraft client) {
        LocalPlayer player = ClientSession.player(client);
        player.setAttached(SuitRegistry.SUIT, Versioned.of(new SuitState(2f, true, SuitState.Mode.EXPOSED, 1f, 1)));
        require(waits(), "a suit nearly out of air holds a message");
        player.setAttached(SuitRegistry.SUIT, new Versioned.Unreadable<>(new CompoundTag()));
        require(!waits(), "a suit that cannot be read warns of nothing");
        player.removeAttached(SuitRegistry.SUIT);
        require(!waits(), "nothing holds a message with no warning up");
        player.setAttached(SuitLimpet.STATE, Versioned.of(new SuitLimpet.State(true, 0, 0, 0)));
        require(waits(), "a limpet on the suit holds a message");
        player.removeAttached(SuitLimpet.STATE);
    }

    private static void aWreckHoldsAndAnEmptyTankDoesNot(
            ClientGameTestContext context, TestSingleplayerContext singleplayer) {
        int pod = riddenPod(context);
        singleplayer
                .getServer()
                .runOnServer(server -> TestEntities.require(server.overworld(), pod, PodEntity.class)
                        .setFuel(0f));
        ClientWait.until(
                context,
                "the stranded warning",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity ridden
                        && PodStatusHud.readout(client.player, ridden).stream()
                                .anyMatch(line -> line.kind() == PodStatusHud.Kind.ALERT));
        require(!context.computeOnClient(client -> waits()), "a dry tank may stand for long: it holds nothing back");
        setLava(singleplayer, pod, true);
        ClientWait.until(
                context,
                "lava on the hull",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity ridden
                        && ridden.hullBurning());
        require(context.computeOnClient(client -> waits()), "a warning that costs hull holds a message");
        setLava(singleplayer, pod, false);
        ClientWait.until(context, "the lava gone", client -> !waits());
        singleplayer
                .getServer()
                .runOnServer(server -> TestEntities.require(server.overworld(), pod, PodEntity.class)
                        .setAttached(WreckRegistry.STATE, Versioned.of(WreckState.WRECKED)));
        ClientWait.until(
                context,
                "the wreck",
                client -> client.player != null
                        && client.player.getVehicle() instanceof PodEntity ridden
                        && Wrecks.isWreck(ridden));
        require(context.computeOnClient(client -> waits()), "a wreck holds a message");
        singleplayer.getServer().runOnServer(server -> {
            PodEntity found = TestEntities.require(server.overworld(), pod, PodEntity.class);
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

        context.runOnClient(
                client -> TransmissionOverlay.replay(Payloads.transmission(id("t24"), "Story Crew", "Ann")));
        ClientWait.until(
                context,
                "the replay, over the warning",
                client -> TransmissionOverlay.drawn()
                        && TransmissionOverlay.transmission()
                                .filter(shown -> shown.id().equals(id("t24")))
                                .isPresent());
        context.runOnClient(client -> TransmissionOverlay.dismiss());
        context.waitTicks(WATCHED_TICKS);
        require(
                context.computeOnClient(client -> !TransmissionOverlay.active()),
                "the one that waited is back in the queue, and still waits");
        setHull(singleplayer, pod, 1f);
        ClientWait.until(
                context,
                "it back",
                client -> TransmissionOverlay.drawn()
                        && TransmissionOverlay.transmission()
                                .filter(shown -> shown.id().equals(id("t33")))
                                .isPresent());
        context.runOnClient(client -> TransmissionOverlay.reset());
    }

    private static int riddenPod(ClientGameTestContext context) {
        return context.computeOnClient(
                client -> Objects.requireNonNull(ClientSession.player(client).getVehicle(), "the player is in the pod")
                        .getId());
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
        singleplayer.getServer().runOnServer(server -> {
            PodEntity found = TestEntities.require(server.overworld(), pod, PodEntity.class);
            found.setHull(found.maxHull() * share);
        });
    }
}
