package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTether;
import io.github.pkeppeler.deepcharter.test.support.ClientWait;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;

/**
 * Client GameTest for #1317 ({@link OnFootForceSendCases}): a real client on foot, walking laps of our blocks, dropped
 * down a carved bore on the tether, hauled up by its winch and held by the taut line over a pit, makes vanilla's server
 * log no force-send line.
 */
public class OnFootTetherForceSendClientTest extends OnFootForceSendCases implements FabricClientGameTest {
    private static final int LAPS = 4;
    private static final int LAP_TICKS = 15;
    private static final int TETHER_TRIPS = 3;
    private static final int SETTLE_TICKS = 40;

    /** How far the pod stands from the bore's centre. */
    private static final double POD_OFFSET = 5.5;

    /**
     * A pit as deep as the bore, across the room from the pod: a person at its foot is past the tether's length, so the
     * taut line holds them. It stays in the bore's chunk, so the player's view never moves.
     */
    private static final int PIT_DX = -7;

    /** Long enough to fall the pit and hang on the line. */
    private static final int HANG_TICKS = 60;

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientTestLog.start(this);
        runCheck(context);
    }

    @Override
    void measure(ClientGameTestContext context, TestServerContext server, int floor, Steps steps) {
        for (int lap = 0; lap < LAPS; lap++) {
            context.getInput().holdKeyFor(options -> options.keyUp, LAP_TICKS);
            context.getInput().holdKeyFor(options -> options.keyLeft, LAP_TICKS);
            context.getInput().holdKeyFor(options -> options.keyDown, LAP_TICKS);
            context.getInput().holdKeyFor(options -> options.keyRight, LAP_TICKS);
        }
        steps.end("laps");
        server.runOnServer(s -> carveTheLedge(s.overworld(), floor));
        ClientWait.lightSettled(context, server, 1, X, X, ROOM_RADIUS);
        UUID podId = server.computeOnServer(s -> addPodOnTheLedge(s.overworld(), floor));
        ClientWait.until(context, "the pod on the client", client -> holdsEntity(client, podId));
        for (int trip = 0; trip < TETHER_TRIPS; trip++) {
            clipAtTheMouth(server, floor, podId);
            ClientWait.until(
                    context,
                    "the person on the bore floor",
                    client -> client.player != null && client.player.onGround() && client.player.getY() < floor + 2,
                    client -> "client player at " + (client.player == null ? "none" : client.player.position()));
            steps.end("tether drop " + (trip + 1));
            server.runOnServer(s -> PodTether.setWinching(player(s), true));
            ClientWait.until(
                    context,
                    "the winch to haul the person up the bore",
                    () -> server.computeOnServer(s -> !PodTether.isWinching(player(s))),
                    () -> "winching, at "
                            + server.computeOnServer(s -> player(s).position()));
            server.runOnServer(s -> PodTether.unclip(player(s), PodTether.Unclipped.UNHOOKED));
            steps.end("haul " + (trip + 1));
        }

        clipAtTheMouth(server, floor, podId);
        server.runOnServer(s ->
                player(s).teleportTo(s.overworld(), X + PIT_DX + 0.5, floor + DROP + 1, X + 0.5, Set.of(), 0, 0, true));
        context.waitTicks(HANG_TICKS); // tick-wait: the fall down the pit, and hanging on the taut line
        double feet = server.computeOnServer(
                s -> PodTether.isClipped(player(s)) ? player(s).getY() : Double.NEGATIVE_INFINITY);
        require(
                feet > floor + 0.5,
                "the taut line did not hold the person over the pit's floor: feet at " + feet + ", floor at " + floor);
        steps.end("taut hold");
        server.runOnServer(s -> PodTether.unclip(player(s), PodTether.Unclipped.UNHOOKED));
        ClientWait.until(
                context,
                "the person on the pit's floor",
                client -> client.player != null && client.player.onGround() && client.player.getY() < floor + 2,
                client -> "client player at " + (client.player == null ? "none" : client.player.position()));
        steps.end("pit floor");
        context.waitTicks(SETTLE_TICKS); // tick-wait: any last packet
        steps.end("settle");
    }

    /** Clips the player to the pod from the bore's mouth, at full health, so they drop down the bore. */
    private static void clipAtTheMouth(TestServerContext server, int floor, UUID podId) {
        server.runOnServer(s -> {
            ServerPlayer player = player(s);
            player.setHealth(player.getMaxHealth());
            player.teleportTo(s.overworld(), X + 0.5, floor + DROP + 2, X + 0.5, Set.of(), 0, 0, true);
            PodTether.clip(player, TestEntities.require(s.overworld(), podId, PodEntity.class));
        });
    }

    /**
     * The ledge of a room over the bore, which the tether's route follows up and across, and the pit of
     * {@link #PIT_DX}.
     */
    private static void carveTheLedge(ServerLevel level, int floor) {
        int ledge = floor + DROP;
        RoomCarver.carve(
                level, X - ROOM_RADIUS, X + ROOM_RADIUS, ledge, ledge, X - ROOM_RADIUS, X + ROOM_RADIUS, Blocks.STONE);
        RoomCarver.carve(level, X - 1, X + 1, ledge, ledge, X - 1, X + 1, Blocks.AIR);
        RoomCarver.carve(
                level,
                X - ROOM_RADIUS,
                X + ROOM_RADIUS,
                ledge + 1,
                ledge + 8,
                X - ROOM_RADIUS,
                X + ROOM_RADIUS,
                Blocks.AIR);
        RoomCarver.carve(level, X + PIT_DX, X + PIT_DX, floor - 1, floor - 1, X, X, Blocks.STONE);
        RoomCarver.carve(level, X + PIT_DX, X + PIT_DX, floor, ledge, X, X, Blocks.AIR);
    }

    /** A pod on the ledge {@link #carveTheLedge} cut. */
    private static UUID addPodOnTheLedge(ServerLevel level, int floor) {
        int ledge = floor + DROP;
        PodEntity pod = TestEntities.create(PodRegistry.POD, level);
        pod.setPos(X + POD_OFFSET, ledge + 1, X + 0.5);
        level.addFreshEntity(pod);
        return pod.getUUID();
    }

    private static boolean holdsEntity(Minecraft client, UUID id) {
        if (client.level == null) {
            return false;
        }
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity.getUUID().equals(id)) {
                return true;
            }
        }
        return false;
    }
}
