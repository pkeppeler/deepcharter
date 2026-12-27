package io.github.pkeppeler.deepcharter.test.support;

import static io.github.pkeppeler.deepcharter.test.support.ClientChecks.require;

import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Where the operator's launcher is tried on a client (#923): a stone hall in the sky with a lamp in each bay, a Badger
 * at rest near its south end facing down it, and a stretch of Densestone in the wall at the far end. Shared by the
 * client test and the evidence scenarios.
 */
public final class LauncherScene {
    public static final int X = 2600;
    public static final int Z = 2600;
    public static final int FLOOR_Y = 200; // fixed-pos: a slab of our own in the open sky, over any terrain
    /** Half the hall's width, and its length down the way the pod faces; the pod stands at {@code (X, Z)}. */
    public static final int HALF = 9;

    public static final int BACK = 8;
    public static final int AHEAD = 30;
    private static final int HEIGHT = 9;
    private static final int SHELL = 6;
    private static final int LAMP_EVERY = 6;

    private LauncherScene() {}

    public static void build(ServerLevel level) {
        RoomCarver.carve(
                level,
                X - HALF - SHELL,
                X + HALF + SHELL,
                FLOOR_Y - SHELL,
                FLOOR_Y + HEIGHT + SHELL,
                Z - BACK - SHELL,
                Z + AHEAD + SHELL,
                Blocks.STONE);
        RoomCarver.carve(level, X - HALF, X + HALF, FLOOR_Y, FLOOR_Y + HEIGHT, Z - BACK, Z + AHEAD, Blocks.AIR);
        for (int z = Z - BACK + 2; z < Z + AHEAD; z += LAMP_EVERY) {
            for (int side : List.of(-1, 1)) {
                level.setBlock(
                        new BlockPos(X + side * (HALF + 1), FLOOR_Y + 6, z), Blocks.SEA_LANTERN.defaultBlockState(), 3);
            }
        }
        for (int dx = -4; dx <= 4; dx++) {
            for (int dy = 0; dy <= 6; dy++) {
                for (int dz = 1; dz <= 3; dz++) {
                    level.setBlock(
                            new BlockPos(X + dx, FLOOR_Y + dy, Z + AHEAD + dz),
                            HazardBlocks.COMPANY_ROCK.defaultBlockState(),
                            3);
                }
            }
        }
    }

    /**
     * Brings the hall's roof down to {@code rows} over the floor, or with 0 makes the hall a bore of a Badger's own
     * size, 4 wide and 3 tall, from the pod on.
     */
    public static void lowerRoof(ServerLevel level, int rows) {
        boolean bore = rows == 0;
        for (BlockPos cell :
                BlockPos.betweenClosed(X - HALF, FLOOR_Y, Z - BACK, X + HALF, FLOOR_Y + HEIGHT, Z + AHEAD)) {
            int up = cell.getY() - FLOOR_Y;
            boolean open = bore ? up < 3 && cell.getX() >= X - 2 && cell.getX() < X + 2 : up < rows;
            level.setBlock(cell, (open ? Blocks.AIR : Blocks.STONE).defaultBlockState(), 2);
        }
    }

    /** Rows past the far wall that {@link #flood} opens, so that a shot under water can outrun its reach. */
    private static final int PAST_THE_WALL = 16;

    /** Fills the hall with water over a floor's length and more, its far wall opened into a longer tank. */
    public static void flood(ServerLevel level) {
        RoomCarver.carve(
                level,
                X - HALF - 1,
                X + HALF + 1,
                FLOOR_Y - 1,
                FLOOR_Y + HEIGHT + 1,
                Z + AHEAD + 1,
                Z + AHEAD + PAST_THE_WALL + 1,
                Blocks.STONE);
        fillHall(level, Blocks.WATER);
    }

    /** Sinks a pit of water ahead of the pod, deeper than the launcher reaches: a dry muzzle's shot into water. */
    public static void sinkPit(ServerLevel level) {
        RoomCarver.carve(level, pitFrom(), pitTo(), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    /** Takes the pit of {@link #sinkPit} out again, its top closed with {@code floor}. */
    public static void fillPit(ServerLevel level, BlockState floor) {
        RoomCarver.carve(level, pitFrom(), pitTo(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        RoomCarver.carve(level, pitFrom().atY(pitTo().getY()), pitTo(), floor, Block.UPDATE_CLIENTS);
    }

    /** A block of the floor the pit of {@link #sinkPit} goes through. */
    public static BlockPos pitMouth() {
        return pitTo();
    }

    private static BlockPos pitFrom() {
        return new BlockPos(X - 2, FLOOR_Y - 60, Z + 4);
    }

    private static BlockPos pitTo() {
        return new BlockPos(X + 2, FLOOR_Y - 1, Z + 10);
    }

    /** Lets the water of {@link #flood} out. */
    public static void drain(ServerLevel level) {
        fillHall(level, Blocks.AIR);
    }

    private static void fillHall(ServerLevel level, Block block) {
        RoomCarver.carve(
                level, X - HALF, X + HALF, FLOOR_Y, FLOOR_Y + HEIGHT - 1, Z - BACK, Z + AHEAD + PAST_THE_WALL, block);
    }

    /** A place for a player to stand before they board, beside the pod. */
    public static Vec3 beside() {
        return new Vec3(X + 5.5, FLOOR_Y, Z + 0.5);
    }

    /** Where to look from the pod to hit the middle of the Densestone at the far end: over it, by the charge's fall. */
    public static Vec3 overDensestone() {
        return new Vec3(X + 0.5, FLOOR_Y + 7, Z + AHEAD + 1);
    }

    /**
     * A place on the floor {@code ahead} blocks down the hall and {@code side} to the left of the way the pod faces.
     */
    public static Vec3 floor(double side, double ahead) {
        return new Vec3(X + side, FLOOR_Y, Z + ahead);
    }

    /** A Badger at rest, {@code riders} aboard in that order: the first pilots, the third operates. */
    // seats-pod: adds the Badger and seats its riders
    public static PodEntity badger(ServerLevel level, ServerPlayer... riders) {
        PodEntity pod = TestEntities.create(PodRegistry.BADGER, level);
        pod.setPos(X, FLOOR_Y, Z);
        pod.setYRot(0f);
        pod.setFuel(100f);
        level.addFreshEntity(pod);
        for (ServerPlayer rider : riders) {
            require(rider.startRiding(pod), rider.getName().getString() + " could not board the Badger");
        }
        return pod;
    }

    /** {@code player} sees in the dark, takes no harm and holds nothing. */
    public static void prepare(ServerPlayer player) {
        player.setPermanentlyInvulnerable(true);
        player.getInventory().clearContent();
        player.addEffect(
                new MobEffectInstance(MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, false, false));
    }

    /** The yaw and pitch that look from {@code eye} to {@code target}. */
    public static float[] look(Vec3 eye, Vec3 target) {
        Vec3 to = target.subtract(eye);
        return new float[] {
            (float) Math.toDegrees(Math.atan2(-to.x, to.z)),
            (float) -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance()))
        };
    }
}
