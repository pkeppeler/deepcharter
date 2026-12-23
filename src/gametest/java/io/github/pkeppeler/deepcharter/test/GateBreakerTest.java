package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.FoundingMoleHangarTest.server;
import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.colony.TownLights;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * Server GameTests for #2253: a player on the road out of town sees the gate's breaker and fuse box before they pass
 * under the gate, on foot or from a pod's seat, a battery lamp lights them in a dark town, and the widest pod still
 * drives between the posts.
 */
public class GateBreakerTest {
    /** The road's columns over its width, from the breaker's row: the road runs from six rows to two rows north. */
    private static final int ROAD_FAR = 6;

    private static final int ROAD_NEAR = 2;
    /**
     * Blocks west of the gate's posts a player looks from, the approach: from just outside the gate's own lamp post, which
     * stands 2 west, to where the road is far off.
     */
    private static final int[] WEST = {4, 8, 16, 24};
    /** Eye height on foot and in a Mole's seat, blocks over the road. */
    private static final double[] EYES = {1.62, 2.4};

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theBreakerAndItsBoxShowFromTheRoadBeforeTheGate(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        BlockPos breaker = TownLights.breaker(server(helper))
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        BlockPos rack = TownLights.fuseRack(server(helper)).orElseThrow();
        int gate = breaker.getX() + 2;
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(level, gate - 30, breaker.getZ() - 12, gate + 4, breaker.getZ() + 4),
                () -> {
                    List<String> problems = new ArrayList<>();
                    for (BlockPos part : List.of(breaker, rack)) {
                        Vec3 face = new Vec3(part.getX() + 0.45, part.getY() + 0.3, part.getZ() + 0.5);
                        for (int west : WEST) {
                            for (int row = ROAD_NEAR; row <= ROAD_FAR; row++) {
                                for (double eye : EYES) {
                                    Vec3 from = new Vec3(gate - west, breaker.getY() + eye, breaker.getZ() - row + 0.5);
                                    BlockHitResult hit = level.clip(new ClipContext(
                                            from,
                                            face,
                                            ClipContext.Block.OUTLINE,
                                            ClipContext.Fluid.NONE,
                                            CollisionContext.empty()));
                                    if (hit.getType() != HitResult.Type.BLOCK
                                            || !hit.getBlockPos().equals(part)) {
                                        problems.add(part.toShortString() + " is hidden from " + from + " by "
                                                + level.getBlockState(hit.getBlockPos()) + " at "
                                                + hit.getBlockPos().toShortString());
                                    }
                                }
                            }
                        }
                    }
                    BlockPos lamp = breaker.above(2);
                    expect(
                            helper,
                            level.getBlockState(lamp).getLightEmission() > 0,
                            "no lit lamp over the breaker in a dark town at %s: %s",
                            lamp.toShortString(),
                            level.getBlockState(lamp));
                    expect(helper, problems.isEmpty(), "%s", String.join("\n", problems));
                    helper.succeed();
                });
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)
    public void theWidestPodStillDrivesThroughTheGate(GameTestHelper helper) {
        ServerLevel level = server(helper).overworld();
        BlockPos breaker = TownLights.breaker(server(helper))
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
        int gate = breaker.getX() + 2;
        double middle = breaker.getZ() - (ROAD_NEAR + ROAD_FAR) / 2.0 + 0.5;
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(level, gate - 8, breaker.getZ() - 12, gate + 8, breaker.getZ() + 4),
                () -> {
                    var size = PodRegistry.typeOf(Chassis.BADGER).getDimensions();
                    for (double x = gate - 8; x <= gate + 8; x += 0.5) {
                        AABB box = size.makeBoundingBox(new Vec3(x, breaker.getY(), middle));
                        expect(helper, level.noCollision(box), "a Badger is stopped at %s by the gate", x);
                    }
                    helper.succeed();
                });
    }
}
