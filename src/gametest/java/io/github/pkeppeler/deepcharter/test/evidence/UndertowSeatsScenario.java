package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.pod.SonarKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LymphiumNodeBlock;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TwoPlayerServer;
import io.github.pkeppeler.deepcharter.test.support.UndertowScene;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "undertow-seats" (#922): what the fight's taker and the seats of a Badger in the real Basin that do
 * not fly it see, and at the smallest window. The node's refusal; the lesson; the operator's panel while it lies still
 * and in its coils; the navigator's line and scope. The pilot and a swimmer are "undertow-pilot" ({@link
 * UndertowPilotScenario}), so that each fits a job of the weekly run. Set up by hand: the pod and its parts, the seats.
 */
public class UndertowSeatsScenario extends EvidenceScenario {
    private static final int TICKS_PER_FRAME = 4;
    private static final int LONGEST_TICKS = 1500;
    private static final int LIGHT_RADIUS = 16;
    private static final int SMALLEST_WIDTH = 320;
    private static final int SMALLEST_HEIGHT = 240;

    @Override
    protected String name() {
        return "undertow-seats";
    }

    @Override
    protected void run(ClientGameTestContext context) {
        try (TwoPlayerServer two = TwoPlayerServer.start(context)) {
            Vec3 place = stage(context, two);
            PodChase.setAutomatic(true);
            try {
                asTaker(context, two, place);
                isTaught(context, two, place);
                asOperator(context, two, place);
                asNavigator(context, two, place);
            } finally {
                PodChase.setAutomatic(false);
            }
        }
    }

    /** Both players in the Basin where the fight is, on the books of one charter, and no objective line. */
    static Vec3 stage(ClientGameTestContext context, TwoPlayerServer two) {
        Vec3 place = two.server().computeOnServer(server -> UndertowScene.place(level(server)));
        two.server().runOnServer(server -> {
            for (ServerPlayer player :
                    new ServerPlayer[] {real(server, two), two.mock().player()}) {
                player.setPermanentlyInvulnerable(true);
            }
            real(server, two).teleportTo(level(server), place.x, place.y, place.z + 4, Set.of(), 180f, 0f, true);
            two.mock().teleportTo(level(server), place.add(0, 0, 4), 180f, 0f);
        });
        ClientWait.arrived(context, two.server());
        ClientWait.lightSettled(context, two.server(), Undertow.LAYER, (int) place.x, (int) place.z, LIGHT_RADIUS);
        two.server().runOnServer(server -> {
            UndertowScene.found(server, real(server, two));
            UndertowScene.signOn(server, real(server, two), two.mock().player());
            for (ServerPlayer player :
                    new ServerPlayer[] {real(server, two), two.mock().player()}) {
                player.setGameMode(GameType.SURVIVAL);
            }
            real(server, two).getInventory().setItem(0, new ItemStack(RepairRegistry.item(Consumable.DYNAMITE), 8));
        });
        context.runOnClient(
                client -> ClientSession.player(client).getInventory().setSelectedSlot(0));
        // The test mod's sample chapter gives the line: hidden once it is there, as its key hides it.
        ClientWait.until(
                context,
                "the objective line",
                client -> ObjectiveHud.shown(client).isPresent());
        context.runOnClient(client -> ObjectiveHud.toggle());
        ClientWait.until(
                context,
                "no objective line",
                client -> ObjectiveHud.shown(client).isEmpty());
        return place;
    }

    /** On foot at the Lymphium's node, a first press: why it is refused and the lesson are both in the chat. */
    private void asTaker(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        BlockPos node = BlockPos.containing(place);
        two.server().runOnServer(server -> {
            // SHORTCUT: the node is set down here, not found under the convoy's head.
            level(server).setBlockAndUpdate(node, LymphiumNodeBlock.underWater());
            real(server, two).teleportTo(level(server), place.x, place.y, place.z + 2, Set.of(), 180f, 30f, true);
        });
        ClientWait.until(
                context,
                "the node on the client",
                client ->
                        ClientSession.player(client).level().getBlockState(node).is(LayerBlocks.LYMPHIUM_NODE));
        context.waitTicks(100); // tick-wait: the lines of the join have come
        context.runOnClient(client -> {
            client.options.setCameraType(CameraType.FIRST_PERSON);
            LocalPlayer player = ClientSession.player(client);
            Aim aim = Aim.from(player.getEyePosition(), Vec3.atCenterOf(node));
            player.setYRot(aim.yaw());
            player.setXRot(aim.pitch());
            player.getInventory().setSelectedSlot(8);
            client.gui.hud.getChat().clearMessages(true);
        });
        context.waitTicks(4); // tick-wait: the crosshair is on it
        context.getInput().pressKey(options -> options.keyUse);
        context.waitTicks(20); // tick-wait: both lines reach the chat
        small(this, context, "undertow-seats-10-the-node-refuses-at-320");
        screenshot(context, "undertow-seats-11-the-node-refuses");
        two.server().runOnServer(server -> {
            clear(server, two);
            level(server).setBlockAndUpdate(node, Blocks.WATER.defaultBlockState());
            // The next part shows the lesson again.
            ReadMarks.unmark(real(server, two), Identifier.fromNamespaceAndPath("deepcharter", "hint/first_undertow"));
        });
        context.runOnClient(
                client -> ClientSession.player(client).getInventory().setSelectedSlot(0));
    }

    /** Whoever flies when it first wakes has the whole lesson in the chat. */
    private void isTaught(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        board(context, two, place, PodSeat.PILOT);
        two.server().runOnServer(server -> Undertow.sleep(level(server), place));
        context.waitTicks(100); // tick-wait: the town's and the seat's own lines have come
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(true));
        two.server().runOnServer(server -> Undertow.wake(level(server), BlockPos.containing(place)));
        context.waitTicks(20); // tick-wait: the lesson reaches the chat
        small(this, context, "undertow-seats-0-the-lesson-at-320");
    }

    private void asOperator(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        board(context, two, place, PodSeat.OPERATOR);
        until(context, Does.DRIFTS);
        context.waitTicks(20); // tick-wait: the silt is out
        screenshot(context, "undertow-seats-1-operator-it-lies-still");
        film(this, context, 16);
        until(context, Does.COILS);
        context.waitTicks(20); // tick-wait: the rings are out
        screenshot(context, "undertow-seats-2-operator-in-a-coil");
        film(this, context, 16);
    }

    private void asNavigator(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        board(context, two, place, PodSeat.NAVIGATOR);
        until(context, Does.DRIFTS);
        context.waitTicks(4); // tick-wait: the line reaches the action bar
        screenshot(context, "undertow-seats-3-navigator-is-told");
        context.getInput().pressKey(SonarKeys.PING);
        context.waitTicks(8); // tick-wait: the ping comes back
        film(this, context, 16);
        small(this, context, "undertow-seats-4-scope-at-320");
    }

    /** A pod of their own at {@code place} with the client in {@code seat}, a crewmate in it too, and it wakes. */
    // seats-pod: stage() waits for the light of the place before any part boards
    static void board(ClientGameTestContext context, TwoPlayerServer two, Vec3 place, PodSeat seat) {
        two.server().runOnServer(server -> {
            clear(server, two);
            ServerPlayer real = real(server, two);
            ServerPlayer mate = two.mock().player();
            PodEntity pod = seat == PodSeat.PILOT ? pod(server, place, real, mate) : pod(server, place, mate, real);
            if (seat == PodSeat.OPERATOR) {
                PodSeats.swap(pod, real, PodSeat.OPERATOR);
            }
        });
        context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        ClientWait.until(
                context,
                "the client in the seat " + seat,
                client -> ClientSession.player(client).getVehicle() instanceof PodEntity pod
                        && PodSeat.find(pod, ClientSession.player(client)).equals(Optional.of(seat)));
        two.server().runOnServer(server -> Undertow.wake(level(server), BlockPos.containing(place)));
    }

    // seats-pod: stage() waits for the light of the place before any part boards
    static PodEntity pod(MinecraftServer server, Vec3 place, ServerPlayer... riders) {
        return UndertowScene.pod(
                level(server),
                PodRegistry.BADGER,
                place,
                Map.of(ComponentTrack.HULL, 4, ComponentTrack.CONSOLE, 3, ComponentTrack.LIGHTS, 1),
                riders);
    }

    /** The pod before is gone and it sleeps, so that each part begins with its waking. */
    static void clear(MinecraftServer server, TwoPlayerServer two) {
        ServerPlayer real = real(server, two);
        Undertow.sleep(level(server), real.position());
        Entity before = real.getVehicle();
        for (ServerPlayer player : new ServerPlayer[] {real, two.mock().player()}) {
            player.stopRiding();
        }
        if (before != null) {
            before.discard();
        }
    }

    /** A still at the smallest GUI. */
    static void small(EvidenceScenario scenario, ClientGameTestContext context, String name) {
        int[] size = context.computeOnClient(client -> new int[] {
            client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight()
        });
        context.getInput().resizeWindow(2 * SMALLEST_WIDTH, 2 * SMALLEST_HEIGHT);
        quiet(context);
        context.waitTicks(4); // tick-wait: the GUI is laid out anew
        scenario.resizedStill(context, name);
        context.getInput().resizeWindow(size[0], size[1]);
        context.waitTicks(4); // tick-wait: and back
    }

    static ServerLevel level(MinecraftServer server) {
        return TestLayers.level(server, Undertow.LAYER);
    }

    static ServerPlayer real(MinecraftServer server, TwoPlayerServer two) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }

    static void quiet(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
    }

    /** Records {@code ticks} ticks of the fight, with nothing of the story's over it. */
    static void film(EvidenceScenario scenario, ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick += TICKS_PER_FRAME) {
            quiet(context);
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the recording's pace
            scenario.frame(context);
        }
    }

    static void until(ClientGameTestContext context, Does does) {
        await(context, true, does);
    }

    static void await(ClientGameTestContext context, boolean aboard, Does does) {
        for (int tick = 0; tick < LONGEST_TICKS; tick += 2) {
            boolean there = context.computeOnClient(client -> {
                LocalPlayer player = ClientSession.player(client);
                Entity body = aboard ? player.getVehicle() : player;
                return body != null && UndertowSigns.of(body).does() == does;
            });
            if (there) {
                return;
            }
            quiet(context);
            context.waitTicks(2); // tick-wait: nothing to film yet
        }
        throw new AssertionError("waited " + LONGEST_TICKS + " ticks in vain for " + does);
    }
}
