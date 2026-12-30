package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
import io.github.pkeppeler.deepcharter.client.handbook.ObjectiveHud;
import io.github.pkeppeler.deepcharter.client.handbook.StepToast;
import io.github.pkeppeler.deepcharter.client.transmission.TransmissionOverlay;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.layer.Mole0117Block;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.Aim;
import io.github.pkeppeler.deepcharter.test.support.ClientSession;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.PlacedNoteScene;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The placed Notes (#2760) where the game sets them, as a crew comes upon them: each by its lamp from afar, from some
 * steps off, and open to read; MOLE-0117 from a Prospector's seat too. The zones are split over two scenarios, each
 * short enough to be recorded in CI.
 */
final class PlacedNotesScenes {
    private static final int X = 420;
    private static final int Z = -380;
    private static final double EYE = 1.62;
    private static final double SEAT_EYE = 2.2;
    private static final int SETTLE_TICKS = 30;
    private static final int POPUP_TICKS = 60;
    /** A second and a half at the recording's 15 frames a second. */
    private static final int HOLD_FRAMES = 22;

    private final EvidenceScenario scenario;

    PlacedNotesScenes(EvidenceScenario scenario) {
        this.scenario = scenario;
    }

    void show(ClientGameTestContext context, List<PlacedNote> notes) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            EvidenceScenario.awaitWorld(context);
            PlacedNoteScene.prepare(singleplayer);
            // The line of the test mod's sample chapter.
            context.runOnClient(client -> ObjectiveHud.toggle());
            for (PlacedNote note : notes) {
                BlockPos column =
                        note == PlacedNote.HYMN ? PlacedNoteScene.overTheConvoy(singleplayer) : new BlockPos(X, 0, Z);
                show(
                        context,
                        singleplayer,
                        note,
                        PlacedNoteScene.comeDown(context, singleplayer, note, column.getX(), column.getZ()));
            }
        }
    }

    private void show(
            ClientGameTestContext context, TestSingleplayerContext singleplayer, PlacedNote note, BlockPos at) {
        String name = "n" + note.number() + "-" + note.name().toLowerCase(Locale.ROOT);
        Vec3 seen = Vec3.atBottomCenterOf(at).add(0, 0.2, 0);
        if (note == PlacedNote.MOLE) {
            // The light of its lamp is drawn before the hull: it is seen from behind too.
            seen = Vec3.atLowerCornerWithOffset(at, 1, Mole0117Block.HEIGHT + 0.1, 1);
            // Its lamp, with no light but its own: past the fog, which ends at 24 blocks.
            standBy(singleplayer, note, seen, 25, 30);
            still(context, singleplayer, seen, name + "-lamp-from-afar");
            fromTheSeat(context, singleplayer, note, seen, name);
            // On foot, by the light of its lamp alone.
            Direction front = front(singleplayer, at);
            Vec3 middle = Vec3.atLowerCornerWithOffset(at, 1, 1.8, 1);
            standBy(singleplayer, note, middle, front.getOpposite(), 9, 11);
            still(context, singleplayer, middle, name + "-from-behind");
            standBy(singleplayer, note, middle, front, 4.5, 6);
            still(context, singleplayer, middle, name + "-cab");
            standBy(singleplayer, note, middle, front, 3, 3.9);
            still(context, singleplayer, middle, name + "-readout");
        } else {
            standBy(singleplayer, note, seen, 9, 14);
            still(context, singleplayer, seen, name + "-from-afar");
            standBy(singleplayer, note, seen, 2, 3.6);
            still(context, singleplayer, Vec3.atCenterOf(at).add(0, -0.45, 0), name + "-close");
        }
        BlockHitResult hit = new BlockHitResult(seen, Direction.UP, at, false);
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel level = TestLayers.level(server, note.layer());
            level.getBlockState(at).useWithoutItem(level, player, hit);
        });
        ClientWait.screen(context, HandbookScreen.class);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the page is laid out and the toast is gone
        scenario.screenshot(context, name + "-open");
        hold(context);
        context.setScreen(() -> null);
    }

    private static Direction front(TestSingleplayerContext singleplayer, BlockPos corner) {
        return singleplayer
                .getServer()
                .computeOnServer(server -> TestLayers.level(server, PlacedNote.MOLE.layer())
                        .getBlockState(corner)
                        .getValue(Mole0117Block.FACING));
    }

    /** From a Prospector with a wreck locator, which names the Mole. */
    private void fromTheSeat(
            ClientGameTestContext context,
            TestSingleplayerContext singleplayer,
            PlacedNote note,
            Vec3 seen,
            String name) {
        int pod = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel level = TestLayers.level(server, note.layer());
            Vec3 feet = PlacedNoteScene.standBy(level, seen, 2.9, 2.9, SEAT_EYE, 14, 20);
            PodEntity made = TestEntities.create(PodRegistry.PROSPECTOR, level);
            made.setPos(feet);
            made.setYRot(Aim.from(feet, seen).yaw());
            // arrived-ok: across the hall the player is in, whose chunks they hold
            player.teleportTo(feet.x, feet.y, feet.z);
            level.addFreshEntity(made);
            ScannerPods.fit(server, player, made, ComponentTrack.LIGHTS, 2);
            ScannerPods.fit(server, player, made, ComponentTrack.LOCATOR, 1);
            made.setFuel(10f);
            if (!player.startRiding(made)) {
                throw new AssertionError("the player should board");
            }
            return made.getId();
        });
        look(context, singleplayer, seen);
        ClientWait.until(
                context,
                "the player aboard",
                client -> ClientSession.player(client).getVehicle() != null);
        still(context, singleplayer, seen, name + "-from-the-seat");
        singleplayer.getServer().runOnServer(server -> {
            server.getPlayerList().getPlayers().getFirst().stopRiding();
            EvidenceScenario.podOnServer(server, pod).discard();
        });
    }

    private static void standBy(
            TestSingleplayerContext singleplayer, PlacedNote note, Vec3 seen, double least, double most) {
        singleplayer.getServer().runOnServer(server -> {
            Vec3 feet =
                    PlacedNoteScene.standBy(TestLayers.level(server, note.layer()), seen, 0.6, 1.8, EYE, least, most);
            // arrived-ok: across the hall the player is in, whose chunks they hold
            server.getPlayerList().getPlayers().getFirst().teleportTo(feet.x, feet.y, feet.z);
        });
    }

    /** On the side {@code side} of {@code middle}, which is in the Mole: nothing but the Mole is between. */
    private static void standBy(
            TestSingleplayerContext singleplayer,
            PlacedNote note,
            Vec3 middle,
            Direction side,
            double least,
            double most) {
        // Just out of the hull.
        standBy(singleplayer, note, middle.add(side.getUnitVec3().scale(1.6)), least - 1.6, most - 1.6);
    }

    /** The picture stands in the recording for as long as it takes to read. */
    private void hold(ClientGameTestContext context) {
        for (int frame = 0; frame < HOLD_FRAMES; frame++) {
            scenario.frame(context);
        }
    }

    private static void look(ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 at) {
        ClientWait.arrived(context, singleplayer.getServer());
        context.runOnClient(client -> {
            var player = ClientSession.player(client);
            Aim aim = Aim.from(player.getEyePosition(), at);
            player.setYRot(aim.yaw());
            player.setXRot(aim.pitch());
        });
    }

    private void still(ClientGameTestContext context, TestSingleplayerContext singleplayer, Vec3 at, String name) {
        look(context, singleplayer, at);
        ClientWait.worldDrawn(context);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the eyes, the lamps and the light settle
        look(context, singleplayer, at);
        // The messages and steps of a whole descent come at once here.
        context.runOnClient(client -> {
            client.gui.hud.getChat().clearMessages(false);
            TransmissionOverlay.reset();
        });
        // A popup slides out in its own time, and another may wait behind it.
        for (int tick = 0; tick < POPUP_TICKS; tick++) {
            context.runOnClient(client -> StepToast.dismissShown());
            context.waitTick();
        }
        scenario.screenshot(context, name);
        hold(context);
    }
}
