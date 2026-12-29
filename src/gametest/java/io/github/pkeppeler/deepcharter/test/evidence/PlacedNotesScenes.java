package io.github.pkeppeler.deepcharter.test.evidence;

import io.github.pkeppeler.deepcharter.client.handbook.HandbookScreen;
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
 * The placed Notes (#2760) where the game sets them, as a crew comes upon them: each from a Prospector's seat by its
 * lamps, on foot from some steps off, and open to read. The zones are split over two scenarios, each short enough to
 * be recorded in CI.
 */
final class PlacedNotesScenes {
    private static final int X = 420;
    private static final int Z = -380;
    private static final double EYE = 1.62;
    private static final double SEAT_EYE = 2.2;
    private static final int SETTLE_TICKS = 30;

    private final EvidenceScenario scenario;

    PlacedNotesScenes(EvidenceScenario scenario) {
        this.scenario = scenario;
    }

    void show(ClientGameTestContext context, List<PlacedNote> notes) {
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            EvidenceScenario.awaitWorld(context);
            PlacedNoteScene.prepare(singleplayer);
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
        Vec3 seen = note == PlacedNote.MOLE
                ? Vec3.atLowerCornerWithOffset(at, 1, Mole0117Block.HEIGHT + 0.1, 1)
                : Vec3.atBottomCenterOf(at).add(0, 0.2, 0);
        int pod = singleplayer.getServer().computeOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel level = TestLayers.level(server, note.layer());
            Vec3 feet = PlacedNoteScene.standBy(level, seen, 2.9, 2.9, SEAT_EYE, 8, 13);
            PodEntity made = TestEntities.create(PodRegistry.PROSPECTOR, level);
            made.setPos(feet);
            made.setYRot(Aim.from(feet, seen).yaw());
            // arrived-ok: across the hall the player is in, whose chunks they hold
            player.teleportTo(feet.x, feet.y, feet.z);
            level.addFreshEntity(made);
            ScannerPods.fit(server, player, made, ComponentTrack.LIGHTS, 2);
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
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            player.stopRiding();
            EvidenceScenario.podOnServer(server, pod).discard();
            Vec3 feet = PlacedNoteScene.standBy(
                    TestLayers.level(server, note.layer()), seen, 0.6, 1.8, EYE, note == PlacedNote.MOLE ? 4 : 3, 6);
            // arrived-ok: as above
            player.teleportTo(feet.x, feet.y, feet.z);
        });
        still(context, singleplayer, seen, name + "-on-foot");
        singleplayer.getServer().runOnServer(server -> {
            ServerPlayer player = server.getPlayerList().getPlayers().getFirst();
            ServerLevel level = TestLayers.level(server, note.layer());
            level.getBlockState(at).useWithoutItem(level, player, new BlockHitResult(seen, Direction.UP, at, false));
        });
        ClientWait.screen(context, HandbookScreen.class);
        context.waitTicks(SETTLE_TICKS); // tick-wait: the page is laid out and the toast is gone
        scenario.screenshot(context, name + "-open");
        scenario.frame(context);
        context.setScreen(() -> null);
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
        context.runOnClient(client -> client.gui.hud.getChat().clearMessages(false));
        context.waitTicks(2); // tick-wait: the look is drawn
        scenario.screenshot(context, name);
        scenario.frame(context);
    }
}
