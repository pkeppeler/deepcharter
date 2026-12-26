package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.layer.BreachWater;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for the breach under the Basin (#2563, ADR 0286): whoever goes through its floor and however it was
 * opened, no water comes down and none is lost. Each stages a pool over a patch of crust in the campaign sample, but
 * for the one that bores the Basin as it generates.
 */
public class BreachWaterTest {
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 4000;
    private static final int Z = 33000;
    /** The pool's reach from its middle, and its rows. */
    private static final int REACH = 9;

    private static final int DEEP = 7;
    /** Rows of rock between the crust and the pool. */
    private static final int BED = 2;
    /** Rows of rock laid under the crust, over whatever the Lattice has there. */
    private static final int UNDER = 40;
    /** Rows under the crust a pod has to get to. */
    private static final int THROUGH = 12;
    /** Ticks the water is watched after the last pod is through: water falls a row in five. */
    private static final int WATCH = 160;

    private static final int CRUST = CampaignBands.LAYER_4.minY();
    private static final int POOL = BreachWater.LOWEST_WET + BED;
    private static final Input UP = new Input(false, false, false, false, true, false, false);

    /** A pool over {@code crust}, with rock all round, over and under it. */
    private record Pool(ServerLevel level, int x, Block crust) {
        void build() {
            RoomCarver.carve(
                    level,
                    x - REACH - 2,
                    x + REACH + 2,
                    CRUST - UNDER,
                    CRUST - 1,
                    Z - REACH - 2,
                    Z + REACH + 2,
                    LayerBlocks.HORNFELS);
            RoomCarver.carve(
                    level,
                    x - REACH - 2,
                    x + REACH + 2,
                    BreachWater.LOWEST_WET,
                    POOL + DEEP + 2,
                    Z - REACH - 2,
                    Z + REACH + 2,
                    LayerBlocks.SILTSTONE);
            for (BlockPos pos : BlockPos.betweenClosed(
                    new BlockPos(x - REACH - 2, CRUST, Z - REACH - 2),
                    new BlockPos(x + REACH + 2, BreachWater.LOWEST_WET - 1, Z + REACH + 2))) {
                level.setBlock(pos, crust.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            for (BlockPos pos : water()) {
                level.setBlock(pos, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }

        Iterable<BlockPos> water() {
            return BlockPos.betweenClosed(
                    new BlockPos(x - REACH, POOL, Z - REACH), new BlockPos(x + REACH, POOL + DEEP - 1, Z + REACH));
        }

        /** The first cell under the plane that holds a fluid, or the first cell of the pool that lost its source. */
        void check(GameTestHelper helper) {
            for (BlockPos pos : BlockPos.betweenClosed(
                    new BlockPos(x - REACH - 2, CRUST - UNDER, Z - REACH - 2),
                    new BlockPos(x + REACH + 2, BreachWater.LOWEST_WET - 1, Z + REACH + 2))) {
                if (!level.getBlockState(pos).getFluidState().isEmpty()) {
                    throw failure(helper, "water came down through the breach to %s", pos.toShortString());
                }
            }
            for (BlockPos pos : water()) {
                if (!level.getBlockState(pos).getFluidState().isSource()) {
                    throw failure(
                            helper,
                            "the Basin lost its water at %s: %s",
                            pos.toShortString(),
                            level.getBlockState(pos));
                }
            }
        }

        List<BlockPos> corners() {
            return List.of(
                    new BlockPos(x - REACH - 2, POOL, Z - REACH - 2),
                    new BlockPos(x + REACH + 2, POOL, Z - REACH - 2),
                    new BlockPos(x - REACH - 2, POOL, Z + REACH + 2),
                    new BlockPos(x + REACH + 2, POOL, Z + REACH + 2));
        }
    }

    private record Diver(MockPlayer pilot, PodEntity pod) {}

    private static Diver diver(GameTestHelper helper, ServerLevel level, MockPlayer pilot, Vec3 at) {
        PodEntity pod = TestEntities.create(PodRegistry.BADGER, level);
        pod.setPos(at);
        level.addFreshEntity(pod);
        if (!pilot.player().startRiding(pod)) {
            throw failure(helper, "the pilot could not mount the pod");
        }
        return new Diver(pilot, pod);
    }

    /**
     * Pods drill the crust of one pool, a column each by {@code across}, all but the first {@code wait} ticks after the
     * one before; once every pod is through, the first flies back up into the pool. The shaft is dry on every tick of it.
     */
    private static void dive(GameTestHelper helper, int x, Block crust, int[] across, int wait) {
        Pool pool = new Pool(helper.getLevel(), x, crust);
        List<MockPlayer> pilots = new ArrayList<>();
        for (int i = 0; i < across.length; i++) {
            MockPlayer pilot = MockPlayers.join(helper, "breach-" + (x % 1000) + "-" + i);
            pilot.player().setPermanentlyInvulnerable(true);
            pilot.teleportTo(pool.level(), new Vec3(x, POOL + 1, Z), 0f, 0f);
            pilots.add(pilot);
        }
        List<Diver> divers = new ArrayList<>();
        boolean[] built = {false};
        FarChunks.awaitAllEntityTicking(helper, pool.level(), pool.corners(), () -> {
            pool.build();
            built[0] = true;
        });
        int[] ticks = {0};
        int[] through = {0};
        TestTicks.each(helper, () -> {
            if (!built[0]) {
                return;
            }
            if (divers.size() < across.length && ticks[0]++ % wait == 0) {
                int next = divers.size();
                Diver diver = diver(helper, pool.level(), pilots.get(next), new Vec3(x + across[next], POOL, Z));
                diver.pod().setHull(diver.pod().maxHull());
                diver.pilot().setInput(Inputs.SPRINT);
                divers.add(diver);
            }
            pool.check(helper);
            boolean all = divers.size() == across.length;
            for (int i = 0; i < divers.size(); i++) {
                // The ones ahead go deeper, so that one that follows has room over them.
                int goal = CRUST - THROUGH - 5 * (across.length - 1 - i);
                boolean there = divers.get(i).pod().getY() < goal + 1;
                if (there) {
                    divers.get(i).pilot().releaseInput();
                }
                all &= there;
            }
            if (through[0] == 0 && !all) {
                return;
            }
            through[0]++;
            Diver first = divers.getFirst();
            if (through[0] > WATCH) {
                first.pilot().setInput(UP);
            }
            if (first.pod().getY() > POOL + 1) {
                divers.forEach(diver -> diver.pod().discard());
                helper.succeed();
            }
        });
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aPodDrillsThroughAndBackAndTheShaftStaysDry(GameTestHelper helper) {
        dive(helper, 33000, LayerBlocks.BREACH_CRUST, new int[] {0}, 1);
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aPodDrillsThroughTheGrainedCrustAndTheShaftStaysDry(GameTestHelper helper) {
        dive(helper, 33040, LayerBlocks.GRAINED_CRUST, new int[] {0}, 1);
    }

    /** Two pods side by side, and a third that follows the first down its bore. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aConvoyGoesThroughAndTheShaftsStayDry(GameTestHelper helper) {
        dive(helper, 33080, LayerBlocks.BREACH_CRUST, new int[] {-4, 4, -4}, 80);
    }

    /** A person swims down an open breach, drops out of the water, and the hole they leave is as dry as a pod's. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aSwimmerDropsOutOfTheWater(GameTestHelper helper) {
        int x = 33120;
        Pool pool = new Pool(helper.getLevel(), x, LayerBlocks.BREACH_CRUST);
        MockPlayer swimmer = MockPlayers.join(helper, "breach-swimmer");
        swimmer.player().setPermanentlyInvulnerable(true);
        swimmer.teleportTo(pool.level(), new Vec3(x, POOL + 1, Z), 0f, 0f);
        FarChunks.awaitAllEntityTicking(helper, pool.level(), pool.corners(), () -> {
            pool.build();
            // A hole a person can go down, broken a block at a time with every neighbour told.
            for (BlockPos pos :
                    BlockPos.betweenClosed(new BlockPos(x - 1, CRUST - THROUGH, Z - 1), new BlockPos(x, POOL - 1, Z))) {
                pool.level().destroyBlock(pos, false);
            }
            helper.startSequence()
                    .thenExecuteFor(WATCH, () -> pool.check(helper))
                    .thenExecute(() ->
                            swimmer.teleportTo(pool.level(), new Vec3(x, BreachWater.LOWEST_WET - 0.2, Z), 0f, 0f))
                    .thenExecute(() -> {
                        if (swimmer.player().isUnderWater()) {
                            throw failure(helper, "a person in the open breach is under water");
                        }
                    })
                    .thenSucceed();
        });
    }
}
