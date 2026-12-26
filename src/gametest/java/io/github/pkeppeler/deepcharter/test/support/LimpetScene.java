package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Where limpets are met on a client (#921): a flooded cavern cut in the siltstone of layer 4's Drowned Road, in that
 * zone's own fog and with no lamp but the pod's. Shared by the client test and the evidence scenarios. The pod stands
 * in the middle and faces along +z.
 */
public final class LimpetScene {
    public static final int LAYER = 4;
    public static final int X = 3400;
    public static final int Z = 3400;
    public static final int FLOOR_Y = TestLayers.worldY(LAYER, 150);
    public static final int HALF = 9;
    public static final int AHEAD = 26;
    public static final int BACK = 12;
    public static final int HEIGHT = 12;
    private static final int SHELL = 6;

    private LimpetScene() {}

    public static ServerLevel level(MinecraftServer server) {
        return TestLayers.level(server, LAYER);
    }

    public static void build(ServerLevel level) {
        RoomCarver.carve(
                level,
                X - HALF - SHELL,
                X + HALF + SHELL,
                FLOOR_Y - SHELL,
                FLOOR_Y + HEIGHT + SHELL,
                Z - BACK - SHELL,
                Z + AHEAD + SHELL,
                LayerBlocks.SILTSTONE);
        RoomCarver.carve(level, X - HALF, X + HALF, FLOOR_Y, FLOOR_Y + HEIGHT, Z - BACK, Z + AHEAD, Blocks.WATER);
        // Broken ground, so the rock reads as a cavern's and not a box.
        for (int[] at : new int[][] {
            {-9, 0, 3, 3}, {-8, 0, 9, 2}, {7, 0, 6, 4}, {8, 0, -5, 3}, {-7, 0, -8, 2}, {4, 0, 17, 3}, {5, 0, 0, 4}
        }) {
            for (BlockPos cell : BlockPos.betweenClosed(
                    X + at[0], FLOOR_Y, Z + at[2], X + at[0] + 1, FLOOR_Y + at[3] - 1, Z + at[2] + 2)) {
                level.setBlock(cell, LayerBlocks.SILTSTONE.defaultBlockState(), 2);
            }
        }
    }

    /** Rows of the bore that {@link #bore} makes, from the pod's feet up to the flooded cavern over it. */
    public static final int BORE_ROWS = 7;

    /** Closes the cavern round the pod's place but for a flooded bore 3 wide, a Prospector's own. */
    public static void bore(ServerLevel level) {
        for (BlockPos cell :
                BlockPos.betweenClosed(X - HALF, FLOOR_Y, Z - BACK, X + HALF, FLOOR_Y + BORE_ROWS - 1, Z + AHEAD)) {
            if (Math.abs(cell.getX() - X) > 1 || Math.abs(cell.getZ() - Z) > 1) {
                level.setBlock(cell, LayerBlocks.SILTSTONE.defaultBlockState(), 2);
            }
        }
    }

    /** A pod of {@code type} at rest in the middle, with {@code parts} on it, {@code riders} aboard in that order. */
    // seats-pod: adds the pod and seats its riders
    public static PodEntity pod(
            ServerLevel level, EntityType<PodEntity> type, Map<ComponentTrack, Integer> parts, ServerPlayer... riders) {
        PodEntity pod = TestEntities.create(type, level);
        // The middle of three columns, as the bore's, or of four.
        double middle = pod.chassis().boreWidth() % 2 == 0 ? 0 : 0.5;
        pod.setPos(X + middle, FLOOR_Y, Z + middle);
        pod.setYRot(0f);
        level.addFreshEntity(pod);
        parts.forEach((track, tier) -> ScannerPods.fit(level.getServer(), riders[0], pod, track, tier));
        pod.setFuel(100f);
        pod.setHull(pod.maxHull());
        for (ServerPlayer rider : riders) {
            require(rider.startRiding(pod), rider.getName().getString() + " could not board the pod");
        }
        return pod;
    }

    /** Signs {@code hand} on to the charter of {@code owner}, so that they may board its pod. */
    public static void signOn(MinecraftServer server, ServerPlayer owner, ServerPlayer hand) {
        CharterId charter =
                Charters.charterOfOrThrow(server, owner.getUUID()).orElseThrow().id();
        require(Charters.setOpen(server, owner.getUUID(), true).isEmpty(), "the charter could not be opened");
        require(Charters.signOn(server, hand.getUUID(), charter).isEmpty(), "the crewmate could not sign on");
    }

    /** A limpet that does nothing of itself, on the rock's {@code face} with its middle in {@code cell}. */
    public static Limpet still(ServerLevel level, Vec3 at, Direction face, PodEntity pod) {
        Limpet limpet = TestEntities.mob(CreatureRegistry.LIMPET, level);
        limpet.setPos(at);
        limpet.setNoAi(true);
        limpet.stir(face, pod);
        level.addFreshEntity(limpet);
        return limpet;
    }
}
