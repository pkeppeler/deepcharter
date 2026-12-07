package io.github.pkeppeler.deepcharter.outpost;

import io.github.pkeppeler.deepcharter.creature.DrifterTuning;
import io.github.pkeppeler.deepcharter.creature.SporeClouds;
import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.outpost.OutpostShell.Terrain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * What a Drifter's burst breaks (ADR 0072, 0179): the gas eats the blocks it reaches ({@link OutpostShell#reachFrom})
 * that the depth does not hold, nearest first, at most {@link ShellTuning#burstBreaks}. The same blocks a Sleeper's
 * visit may break ({@link OutpostSettling#breakable}): never a terminal, a pad, a heap or the world's own rock. It
 * applies wherever a drifter bursts, at an outpost's machine or beside a lined bore. A storage block spills into a heap.
 * Each break shows the block's own crumble, so the loss is seen as it happens.
 */
public final class BurstBreaks {
    private BurstBreaks() {}

    static void init() {
        SporeClouds.RELEASED.register((level, centre) ->
                apply(level, centre, DrifterTuning.DEFAULT.cloud().radius(), ShellTuning.DEFAULT.burstBreaks()));
    }

    /**
     * Breaks up to {@code most} of the blocks a burst at {@code centre} reaches within {@code radius} that the depth
     * at each does not hold. Returns where it broke, nearest first.
     */
    public static List<BlockPos> apply(ServerLevel level, Vec3 centre, double radius, int most) {
        List<BlockPos> broken = new ArrayList<>();
        if (most <= 0) {
            return broken;
        }
        for (BlockPos pos : OutpostShell.reachFrom(Terrain.of(level), centre, radius)) {
            BlockState state = level.getBlockState(pos);
            if (!OutpostSettling.breakable(DepthRatings.requiredAt(level, pos.getY()))
                    .test(state)) {
                continue;
            }
            level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, pos, Block.getId(state));
            VisitBreaks.breakOne(level, pos, new HashMap<>());
            broken.add(pos);
            if (broken.size() == most) {
                break;
            }
        }
        if (!broken.isEmpty()) {
            BoundingBox box =
                    BoundingBox.encapsulatingPositions(broken).orElseThrow().inflatedBy(1);
            LightSync.holdSendUntilLit(
                    level,
                    new BlockPos(box.minX(), box.minY(), box.minZ()),
                    new BlockPos(box.maxX(), box.maxY(), box.maxZ()));
        }
        return broken;
    }
}
