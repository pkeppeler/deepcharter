package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.SPRINT;

import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.Objects;
import java.util.Optional;
import java.util.function.IntConsumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The drill is fast only straight down in the campaign world's surface band (#2230): a slab under the pod above layer
 * 1 bores in a fraction of the time; a sideways one, and one in layer 1, take their full time.
 */
public class SurfaceDrillTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(SurfaceDrillTest.class);

    private static final ResourceKey<Level> SAMPLE =
            ResourceKey.create(Registries.DIMENSION, Identifier.parse("deepcharter:campaign_sample"));
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 1_000;
    private static final int Z = 53_004;
    private static final int SURFACE_X = 53_004;
    private static final int EDGE_X = 53_036;
    private static final int PLANKS_X = 53_068;
    private static final int CRUST_X = 53_100;
    private static final int SIDEWAYS_X = 53_020;
    private static final float STONE_HARDNESS = 1.5f;

    /** Feet on the surface band's lowest rows: the slab under the pod is above layer 1. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aSlabUnderThePodInTheSurfaceBandBoresFast(GameTestHelper helper) {
        int feetY = CampaignBands.SURFACE.minY() + 2;
        bore(helper, SURFACE_X, feetY, Direction.DOWN, Optional.empty(), ticks -> {
            int layerTicks = layerTicks(helper, feetY - 1);
            expect(
                    helper,
                    ticks <= layerTicks / 3,
                    "a surface slab should bore in under a third of %s ticks, it took %s",
                    layerTicks,
                    ticks);
            helper.succeed();
        });
    }

    /** A sideways slab of the same stone keeps its time. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aSidewaysSlabInTheSurfaceBandKeepsItsTime(GameTestHelper helper) {
        int feetY = CampaignBands.SURFACE.minY() + 2;
        bore(helper, SIDEWAYS_X, feetY, Direction.EAST, Optional.empty(), ticks -> {
            expect(
                    helper,
                    ticks >= layerTicks(helper, feetY) - 1,
                    "a sideways slab should take %s ticks, it took %s",
                    layerTicks(helper, feetY),
                    ticks);
            helper.succeed();
        });
    }

    /** Feet on the band's edge: the slab under the pod is layer 1's first row. */
    @GameTest(maxTicks = MAX_TICKS)
    public void theFirstSlabOfLayerOneTakesTheLayersTime(GameTestHelper helper) {
        int feetY = CampaignBands.LAYER_1.maxY() + 1;
        bore(helper, EDGE_X, feetY, Direction.DOWN, Optional.empty(), ticks -> {
            expect(
                    helper,
                    ticks >= layerTicks(helper, feetY - 1) - 1,
                    "a slab of layer 1 should take %s ticks, it took %s",
                    layerTicks(helper, feetY - 1),
                    ticks);
            helper.succeed();
        });
    }

    /** A block a player built takes its own time, though the rest of the slab is ground. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aSlabWithABuiltBlockBoresAtTheNormalPace(GameTestHelper helper) {
        slowSlab(helper, PLANKS_X, Blocks.OAK_PLANKS.defaultBlockState());
    }

    @GameTest(maxTicks = MAX_TICKS)
    public void aSlabWithCrustBoresAtTheNormalPace(GameTestHelper helper) {
        slowSlab(helper, CRUST_X, LayerBlocks.BREACH_CRUST.defaultBlockState());
    }

    private static void slowSlab(GameTestHelper helper, int x, BlockState odd) {
        int feetY = CampaignBands.SURFACE.minY() + 2;
        bore(helper, x, feetY, Direction.DOWN, Optional.of(odd), ticks -> {
            int full = PodDrill.drillTicks(
                    PodStats.base(),
                    odd.getDestroySpeed(sample(helper), BlockPos.ZERO),
                    Depth.of(sample(helper), feetY - 1));
            expect(helper, ticks >= full - 1, "a slab with %s should take %s ticks, it took %s", odd, full, ticks);
            helper.succeed();
        });
    }

    /** Ticks the unsped drill takes for stone with its lowest cell at {@code lowestY}. */
    private static int layerTicks(GameTestHelper helper, int lowestY) {
        return PodDrill.drillTicks(PodStats.base(), STONE_HARDNESS, Depth.of(sample(helper), lowestY));
    }

    /**
     * Seats a pilot in a pod standing in stone, drills down or east into the wall, and reports the ticks the slab took.
     */
    private static void bore(
            GameTestHelper helper,
            int x,
            int feetY,
            Direction direction,
            Optional<BlockState> odd,
            IntConsumer onBored) {
        ServerLevel level = sample(helper);
        Vec3 start = new Vec3(x, feetY, Z);
        boolean down = direction == Direction.DOWN;
        BlockPos ahead = down ? new BlockPos(x, feetY - 1, Z) : new BlockPos(x + 1, feetY, Z);
        PodEntity[] staged = new PodEntity[1];
        MockPlayer[] pilot = new MockPlayer[1];
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(start), () -> {
            RoomCarver.carve(level, x - 3, x + 5, feetY - 2, feetY + 5, Z - 3, Z + 3, Blocks.STONE);
            RoomCarver.carve(level, x - 2, x, feetY, feetY + 3, Z - 2, Z + 1, Blocks.AIR);
            odd.ifPresent(state -> level.setBlockAndUpdate(ahead, state));
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(start);
            pod.setYRot(-90f);
            level.addFreshEntity(pod);
            pilot[0] = MockPlayers.join(helper, "surface-drill-" + x);
            pilot[0].teleportTo(level, start, -90f, 0f);
            expect(helper, pilot[0].player().startRiding(pod), "the pilot mounts");
            staged[0] = pod;
        });
        int[] started = {-1};
        int[] tick = {0};
        boolean[] done = {false};
        TestTicks.each(helper, () -> {
            PodEntity pod = staged[0];
            if (pod == null || done[0]) {
                return;
            }
            tick[0]++;
            pilot[0].setInput(down ? SPRINT : FORWARD);
            if (started[0] < 0 && pod.drilling()) {
                started[0] = tick[0];
            }
            if (started[0] >= 0 && level.getBlockState(ahead).isAir()) {
                done[0] = true;
                pilot[0].releaseInput();
                int took = tick[0] - started[0];
                LOGGER.info("[surface-drill] feet at y {}: {} ticks", feetY, took);
                pod.discard();
                onBored.accept(took);
            }
        });
    }

    private static ServerLevel sample(GameTestHelper helper) {
        return Objects.requireNonNull(helper.getLevel().getServer().getLevel(SAMPLE), "the sample level");
    }
}
