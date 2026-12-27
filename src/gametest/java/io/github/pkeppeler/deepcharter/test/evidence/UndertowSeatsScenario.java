package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.pod.PodChase;
import io.github.pkeppeler.deepcharter.client.pod.SonarKeys;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowData;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns.Does;
import io.github.pkeppeler.deepcharter.handbook.ReadMarks;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LymphiumNodeBlock;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodSeat;
import io.github.pkeppeler.deepcharter.pod.PodSeats;
import io.github.pkeppeler.deepcharter.repair.Consumable;
import io.github.pkeppeler.deepcharter.repair.RepairRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Evidence scenario "undertow-seats" (#922): what each seat of a Badger in the real Basin sees of the fight, and at the
 * smallest window. The operator's panel while it lies still and in its coils; the navigator's line; the pilot's gauges
 * and the navigator's scope at 320 x 240; a swimmer in first person, first across the silt's way and then facing where
 * it goes; the pilot behind rock, with the silt still going by; and the end. Set up by hand: the pod and its parts, the
 * seats, the rock, the last blow.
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
            PodChase.setAutomatic(true);
            try {
                asTaker(context, two, place);
                isTaught(context, two, place);
                asOperator(context, two, place);
                asNavigator(context, two, place);
                asSwimmer(context, two, place);
                asPilot(context, two, place);
            } finally {
                PodChase.setAutomatic(false);
            }
        }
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
        small(context, "undertow-seats-10-the-node-refuses-at-320");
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
        small(context, "undertow-seats-0-the-lesson-at-320");
    }

    private void asOperator(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        board(context, two, place, PodSeat.OPERATOR);
        until(context, Does.DRIFTS);
        context.waitTicks(20); // tick-wait: the silt is out
        screenshot(context, "undertow-seats-1-operator-it-lies-still");
        until(context, Does.COILS);
        context.waitTicks(20); // tick-wait: the rings are out
        screenshot(context, "undertow-seats-2-operator-in-a-coil");
    }

    private void asNavigator(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        board(context, two, place, PodSeat.NAVIGATOR);
        until(context, Does.DRIFTS);
        context.waitTicks(4); // tick-wait: the line reaches the action bar
        screenshot(context, "undertow-seats-3-navigator-is-told");
        context.getInput().pressKey(SonarKeys.PING);
        context.waitTicks(8); // tick-wait: the ping comes back
        small(context, "undertow-seats-4-scope-at-320");
    }

    private void asPilot(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        board(context, two, place, PodSeat.PILOT);
        context.waitTicks(20); // tick-wait: its first line is up
        small(context, "undertow-seats-7-gauges-at-320-it-stirs");
        until(context, Does.DRIFTS);
        film(context, 24);
        two.server().runOnServer(server -> rock(server, two));
        until(context, Does.SHELTERED);
        film(context, 32);
        screenshot(context, "undertow-seats-8-behind-rock");
        two.server().runOnServer(server -> {
            ServerPlayer pilot = real(server, two);
            UndertowData.update(
                    server,
                    Charters.charterOfOrThrow(server, pilot.getUUID())
                            .orElseThrow()
                            .id(),
                    was -> new UndertowData.Record(0.95f, was.heard()));
            Vec3 mouth = Undertow.mouth(level(server), pilot.position()).orElseThrow();
            PodCharge.BLASTED.invoker().onBlasted(level(server), AABB.ofSize(mouth, 1, 1, 1));
        });
        film(context, 24);
        screenshot(context, "undertow-seats-9-it-goes-down");
        film(context, 40);
    }

    private void asSwimmer(ClientGameTestContext context, TwoPlayerServer two, Vec3 place) {
        two.server().runOnServer(server -> {
            clear(server, two);
            real(server, two).teleportTo(level(server), place.x, place.y, place.z + 3, Set.of(), 180f, 0f, true);
            PodEntity pod = pod(server, place, two.mock().player());
            pod.setFuel(100f);
            Undertow.wake(level(server), BlockPos.containing(place));
        });
        ClientWait.until(
                context,
                "out in the water",
                client -> !ClientSession.player(client).isPassenger());
        awaitSwept(context);
        look(context, two, 90);
        film(context, 60);
        screenshot(context, "undertow-seats-5-a-swimmer-sees-the-silt-cross");
        look(context, two, 0);
        film(context, 40);
        screenshot(context, "undertow-seats-6-a-swimmer-faces-its-mouth");
    }

    /** A pod of their own at {@code place} with the client in {@code seat}, a crewmate in it too, and it wakes. */
    private void board(ClientGameTestContext context, TwoPlayerServer two, Vec3 place, PodSeat seat) {
        two.server().runOnServer(server -> {
            clear(server, two);
            ServerPlayer real = real(server, two);
            ServerPlayer mate = two.mock().player();
            PodEntity pod = seat == PodSeat.PILOT ? pod(server, place, real, mate) : pod(server, place, mate, real);
            if (seat == PodSeat.OPERATOR) {
                PodSeats.swap(pod, real);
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

    private static PodEntity pod(MinecraftServer server, Vec3 place, ServerPlayer... riders) {
        return UndertowScene.pod(
                level(server),
                PodRegistry.BADGER,
                place,
                Map.of(ComponentTrack.HULL, 4, ComponentTrack.CONSOLE, 3, ComponentTrack.LIGHTS, 1),
                riders);
    }

    /** The pod before is gone and it sleeps, so that each part begins with its waking. */
    private static void clear(MinecraftServer server, TwoPlayerServer two) {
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

    /** A wall of rock between the pod and its mouth, near the pod. */
    private static void rock(MinecraftServer server, TwoPlayerServer two) {
        ServerPlayer pilot = real(server, two);
        PodEntity pod = TestEntities.vehicle(pilot, PodEntity.class);
        Vec3 way = Undertow.mouth(level(server), pod.position()).orElseThrow().subtract(pod.position());
        Vec3 to = new Vec3(way.x, 0, way.z).normalize();
        Vec3 side = new Vec3(-to.z, 0, to.x);
        for (double across = -3; across <= 3; across += 0.5) {
            for (int up = 0; up < 5; up++) {
                level(server)
                        .setBlockAndUpdate(
                                BlockPos.containing(pod.position()
                                        .add(to.scale(4))
                                        .add(side.scale(across))
                                        .add(0, up, 0)),
                                LayerBlocks.SILTSTONE.defaultBlockState());
            }
        }
    }

    /** First person, turned {@code off} degrees from where it lies. */
    private static void look(ClientGameTestContext context, TwoPlayerServer two, float off) {
        Vec3 mouth = two.server()
                .computeOnServer(server -> Undertow.mouth(
                                level(server), real(server, two).position())
                        .orElseThrow());
        context.runOnClient(client -> {
            client.options.setCameraType(CameraType.FIRST_PERSON);
            LocalPlayer player = ClientSession.player(client);
            player.setYRot(Aim.from(player.getEyePosition(), mouth).yaw() + off);
            player.setXRot(0);
        });
    }

    /** A still at the smallest GUI. */
    private void small(ClientGameTestContext context, String name) {
        int[] size = context.computeOnClient(client -> new int[] {
            client.getWindow().getScreenWidth(), client.getWindow().getScreenHeight()
        });
        context.getInput().resizeWindow(2 * SMALLEST_WIDTH, 2 * SMALLEST_HEIGHT);
        quiet(context);
        context.waitTicks(4); // tick-wait: the GUI is laid out anew
        resizedStill(context, name);
        context.getInput().resizeWindow(size[0], size[1]);
        context.waitTicks(4); // tick-wait: and back
    }

    private static ServerLevel level(MinecraftServer server) {
        return TestLayers.level(server, Undertow.LAYER);
    }

    private static ServerPlayer real(MinecraftServer server, TwoPlayerServer two) {
        return server.getPlayerList().getPlayers().stream()
                .filter(player -> player != two.mock().player())
                .findFirst()
                .orElseThrow();
    }

    private static void quiet(ClientGameTestContext context) {
        context.runOnClient(client -> {
            TransmissionOverlay.reset();
            client.gui.toastManager().clear();
        });
    }

    private void film(ClientGameTestContext context, int ticks) {
        for (int tick = 0; tick < ticks; tick += TICKS_PER_FRAME) {
            quiet(context);
            context.waitTicks(TICKS_PER_FRAME); // tick-wait: the recording's pace
            frame(context);
        }
    }

    private void until(ClientGameTestContext context, Does does) {
        await(context, true, does);
    }

    private void awaitSwept(ClientGameTestContext context) {
        await(context, false, Does.DRIFTS);
    }

    private void await(ClientGameTestContext context, boolean aboard, Does does) {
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
