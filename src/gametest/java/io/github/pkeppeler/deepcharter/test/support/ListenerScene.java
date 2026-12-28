package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Where Listeners are met on a client (#928): a geode opened in the Geode Fields' own rock, lined as the world lines
 * one, by the light of its crystal alone. Its floor is level in the middle, so that a pod stands there. Shared by the
 * client test and the evidence scenarios.
 */
public final class ListenerScene {
    public static final int LAYER = 5;
    public static final int X = 3400;
    public static final int Z = 3400;
    /** A row in the middle of the Geode Fields. */
    public static final int FLOOR_Y = TestLayers.worldY(LAYER, 205);

    /** Blocks from the middle to the lining, across. */
    public static final int HALF = 13;

    private static final int RISE = 11;
    private static final int SHELL = 5;
    private static final double LINING = 1.4;

    private ListenerScene() {}

    public static ServerLevel level(MinecraftServer server) {
        return TestLayers.level(server, LAYER);
    }

    public static Vec3 at(double dx, double dy, double dz) {
        return new Vec3(X + 0.5 + dx, FLOOR_Y + dy, Z + 0.5 + dz);
    }

    /** A pod of {@code type} at rest in the middle, facing +z, with {@code parts} on it and {@code riders} aboard. */
    // seats-pod: adds the pod and seats its riders
    public static PodEntity pod(
            ServerLevel level, EntityType<PodEntity> type, Map<ComponentTrack, Integer> parts, ServerPlayer... riders) {
        PodEntity pod = TestEntities.create(type, level);
        double middle = pod.chassis().boreWidth() % 2 == 0 ? 0 : 0.5;
        pod.setPos(X + middle, FLOOR_Y, Z + middle);
        pod.setYRot(0f);
        level.addFreshEntity(pod);
        parts.forEach((track, tier) -> ScannerPods.fit(level.getServer(), riders[0], pod, track, tier));
        pod.setFuel(100f);
        pod.setHull(pod.maxHull());
        for (ServerPlayer rider : riders) {
            if (!rider.startRiding(pod)) {
                throw new AssertionError(rider.getName().getString() + " could not board the pod");
            }
        }
        return pod;
    }

    public static void build(ServerLevel level) {
        int reach = HALF + SHELL;
        RoomCarver.carve(
                level,
                X - reach,
                X + reach,
                FLOOR_Y - SHELL,
                FLOOR_Y + RISE + SHELL,
                Z - reach,
                Z + reach,
                LayerBlocks.HORNFELS);
        RandomSource random = RandomSource.create(928);
        for (BlockPos cell : BlockPos.betweenClosed(
                X - reach, FLOOR_Y - SHELL + 1, Z - reach, X + reach, FLOOR_Y + RISE + SHELL - 1, Z + reach)) {
            double out = out(cell);
            Block block = null;
            if (out < 0 && cell.getY() >= FLOOR_Y) {
                block = Blocks.AIR;
            } else if (out < LINING) {
                block = random.nextFloat() < 0.55f ? LayerBlocks.LATTICE_CRYSTAL : LayerBlocks.CHALCEDONY;
            } else if (out < LINING + 2) {
                block = LayerBlocks.CHALCEDONY;
            }
            if (block != null) {
                level.setBlock(cell, block.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        for (BlockPos cell : BlockPos.betweenClosed(X - HALF, FLOOR_Y, Z - HALF, X + HALF, FLOOR_Y + RISE, Z + HALF)) {
            boolean middle = Math.abs(cell.getX() - X) < 6 && Math.abs(cell.getZ() - Z) < 6 && cell.getY() == FLOOR_Y;
            if (middle || !level.getBlockState(cell).isAir() || random.nextFloat() > 0.4f) {
                continue;
            }
            for (Direction side : Direction.values()) {
                BlockPos on = cell.relative(side);
                if (level.getBlockState(on).isFaceSturdy(level, on, side.getOpposite())
                        && !level.getBlockState(on).isAir()) {
                    level.setBlock(
                            cell,
                            LayerBlocks.CRYSTAL_CLUSTER
                                    .defaultBlockState()
                                    .setValue(AmethystClusterBlock.FACING, side.getOpposite()),
                            Block.UPDATE_CLIENTS);
                    break;
                }
            }
        }
    }

    /** Blocks outside the open space, about: under 0 in it. */
    private static double out(BlockPos cell) {
        double dx = (cell.getX() - X) / (double) HALF;
        double dz = (cell.getZ() - Z) / (double) HALF;
        double dy = (cell.getY() - (FLOOR_Y + RISE * 0.35)) / (RISE * 0.65);
        double round = (Math.sqrt(dx * dx + dy * dy + dz * dz) - 1) * HALF;
        // The floor is cut level: under it there is lining and shell, as far down as it goes.
        return cell.getY() < FLOOR_Y ? Math.max(Math.min(round, 3), FLOOR_Y - cell.getY() - 1) : round;
    }
}
