package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A block on each side of a pod in the open, so that no side is a way out for it and the lining key rings the slab: a
 * side open over the pod's whole face stays open (#2792). It is in the top row, or the pod could rise over it, and is
 * no slag brick, which counts as open.
 */
public final class RingPosts {
    /** How many blocks {@link #stand} sets. */
    public static final int COUNT = 4;

    private RingPosts() {}

    /** Sets them, and returns what stood there before. */
    public static Map<BlockPos, BlockState> stand(PodEntity pod, BlockState post) {
        Map<BlockPos, BlockState> before = new HashMap<>();
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos top = PodFootprint.of(pod).faceAhead(side)[1];
            before.put(top, pod.level().getBlockState(top));
            pod.level().setBlockAndUpdate(top, post);
        }
        return before;
    }
}
