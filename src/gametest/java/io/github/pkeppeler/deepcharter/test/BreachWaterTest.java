package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.boss.BossData;
import io.github.pkeppeler.deepcharter.creature.undertow.Undertow;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowData;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowTuning;
import io.github.pkeppeler.deepcharter.layer.BreachWater;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.ChargeSite;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.repair.RepairTuning;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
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

        /** A block in every chunk the pool reaches: one between two that tick does not tick itself. */
        List<BlockPos> chunks() {
            List<BlockPos> chunks = new ArrayList<>();
            for (int dx = -REACH - 2; dx <= REACH + 2; dx += REACH + 2) {
                for (int dz = -REACH - 2; dz <= REACH + 2; dz += REACH + 2) {
                    chunks.add(new BlockPos(x + dx, POOL, Z + dz));
                }
            }
            return chunks;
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
     * one before; once every pod is through, the first flies back up into the pool. The shaft is dry on every tick of
     * it.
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
        FarChunks.awaitAllEntityTicking(helper, pool.level(), pool.chunks(), () -> {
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
                Diver diver = diver(helper, pool.level(), pilots.get(next), new Vec3(x + across[next], POOL + 2, Z));
                divers.add(diver);
            }
            pool.check(helper);
            boolean all = divers.size() == across.length;
            for (int i = 0; i < divers.size(); i++) {
                // The ones ahead go deeper, so that one that follows has room over them.
                int goal = CRUST - THROUGH - 5 * (across.length - 1 - i);
                boolean there = divers.get(i).pod().getY() < goal + 1;
                // The crust costs hull and the depth fuel: this is a test of the water, not of the trip.
                divers.get(i).pod().setHull(divers.get(i).pod().maxHull());
                divers.get(i).pod().setFuel(10f);
                if (there) {
                    divers.get(i).pilot().releaseInput();
                } else if (divers.get(i).pod().onGround()) {
                    divers.get(i).pilot().setInput(Inputs.SPRINT);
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

    /**
     * The first drill on the crust wakes the Undertow (#922), and the crew that has not driven it down gets through all
     * the same. It speaks before the crossing and not after it: what a player reads last is why the water stays.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aCrewThatWakesTheUndertowStillGetsThrough(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Pool pool = new Pool(level, 34000, LayerBlocks.BREACH_CRUST);
        MockPlayer pilot = MockPlayers.join(helper, "breach-undertow");
        CharterId charter = TestCharters.found(helper, level.getServer(), pilot.player());
        // It leaves those in creative alone.
        pilot.player().setGameMode(GameType.SURVIVAL);
        pilot.player().setPermanentlyInvulnerable(true);
        Vec3 over = new Vec3(pool.x(), POOL + 2, Z);
        pilot.teleportTo(level, over, 0f, 0f);
        Diver[] diver = {null};
        FarChunks.awaitAllEntityTicking(helper, level, pool.chunks(), () -> {
            pool.build();
            diver[0] = diver(helper, level, pilot, over);
        });
        int[] below = {0};
        TestTicks.each(helper, () -> {
            if (diver[0] == null) {
                return;
            }
            PodEntity pod = diver[0].pod();
            pool.check(helper);
            pod.setHull(pod.maxHull());
            pod.setFuel(10f);
            if (pod.getY() >= CRUST - THROUGH + 1) {
                if (pod.onGround()) {
                    pilot.setInput(Inputs.SPRINT);
                }
                return;
            }
            pilot.releaseInput();
            // It would warn within this many ticks if it came after them.
            if (below[0]++ < UndertowTuning.DEFAULT.stirTicks()) {
                return;
            }
            List<String> said = pilot.chatMessages().stream()
                    .map(Component::getContents)
                    .filter(TranslatableContents.class::isInstance)
                    .map(line -> ((TranslatableContents) line).getKey())
                    .filter(key -> key.contains("undertow") || key.equals("deepcharter.layer.dry_breach"))
                    .toList();
            expect(
                    helper,
                    said.equals(List.of("creature.deepcharter.undertow_wakes", "deepcharter.layer.dry_breach")),
                    "on the way down the pilot read %s",
                    said);
            BossData.Record record = UndertowData.of(level.getServer(), charter);
            expect(helper, record.heard() && !record.isBeaten(), "it was woken and not driven down: %s", record);
            expect(
                    helper,
                    UndertowSigns.of(pod).equals(UndertowSigns.Signs.NONE),
                    "a pod in the Lattice still carries a sign of it");
            pod.discard();
            Undertow.sleep(level, over);
            helper.succeed();
        });
    }

    /** Two pods side by side, and a third that follows the first down its bore. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aConvoyGoesThroughAndTheShaftsStayDry(GameTestHelper helper) {
        dive(helper, 33080, LayerBlocks.BREACH_CRUST, new int[] {-4, 4, -4}, 80);
    }

    /** A hole a person can go down, opened with no pod in it, is as dry as a pod's, and so is whoever stands in it. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aHoleAPersonGoesDownStaysDry(GameTestHelper helper) {
        int x = 33120;
        Pool pool = new Pool(helper.getLevel(), x, LayerBlocks.BREACH_CRUST);
        MockPlayer swimmer = MockPlayers.join(helper, "breach-swimmer");
        swimmer.player().setPermanentlyInvulnerable(true);
        swimmer.teleportTo(pool.level(), new Vec3(x, POOL + 1, Z), 0f, 0f);
        FarChunks.awaitAllEntityTicking(helper, pool.level(), pool.chunks(), () -> {
            pool.build();
            // A hole a person can go down, broken a block at a time with every neighbour told.
            for (BlockPos pos :
                    BlockPos.betweenClosed(new BlockPos(x - 1, CRUST - THROUGH, Z - 1), new BlockPos(x, POOL - 1, Z))) {
                pool.level().destroyBlock(pos, false);
            }
            helper.startSequence()
                    .thenExecuteFor(WATCH, () -> pool.check(helper))
                    // A mock player has no client to move it, so it is put where the fall would take it.
                    .thenExecute(() -> swimmer.teleportTo(pool.level(), new Vec3(x, CRUST - 1, Z), 0f, 0f))
                    .thenIdle(5)
                    .thenExecute(() -> {
                        pool.check(helper);
                        if (swimmer.player().isInWater()) {
                            throw failure(helper, "a person in the open breach is in water");
                        }
                    })
                    .thenSucceed();
        });
    }

    /**
     * Charges at an open breach leave it dry: one that blows the pool's bed off the crust round the hole, one in the
     * hole and one against the side that left. No charge opens the crust itself (#1110).
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void chargesAtTheBreachLeaveItDry(GameTestHelper helper) {
        int x = 33160;
        Pool pool = new Pool(helper.getLevel(), x, LayerBlocks.BREACH_CRUST);
        FarChunks.awaitAllEntityTicking(helper, pool.level(), pool.chunks(), () -> {
            pool.build();
            for (BlockPos pos : BlockPos.betweenClosed(
                    new BlockPos(x - 1, CRUST - THROUGH, Z - 1), new BlockPos(x + 1, POOL - 1, Z + 1))) {
                pool.level().destroyBlock(pos, false);
            }
            helper.startSequence()
                    .thenExecute(() -> blast(helper, pool, new BlockPos(x, POOL - 1, Z), 2))
                    .thenExecuteFor(WATCH, () -> pool.check(helper))
                    .thenExecute(() -> blast(helper, pool, new BlockPos(x, CRUST - CHARGE, Z), 2))
                    .thenExecuteFor(WATCH, () -> pool.check(helper))
                    .thenExecute(() -> blast(helper, pool, new BlockPos(x + 2, CRUST - CHARGE, Z), 1))
                    .thenExecuteFor(WATCH, () -> pool.check(helper))
                    .thenSucceed();
        });
    }

    /**
     * What a crew may do at an open hole leaves the shaft dry: a block set in the plane and one set on it, taken out
     * again; a bucketful taken out of the pool over the hole; and lava right under the water, which the water turns to
     * stone as it does anywhere.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void whatACrewDoesAtTheHoleLeavesItDry(GameTestHelper helper) {
        int x = 33200;
        Pool pool = new Pool(helper.getLevel(), x, LayerBlocks.BREACH_CRUST);
        ServerLevel level = pool.level();
        BlockPos under = new BlockPos(x, BreachWater.LOWEST_WET - 1, Z);
        FarChunks.awaitAllEntityTicking(helper, level, pool.chunks(), () -> {
            pool.build();
            for (BlockPos pos : BlockPos.betweenClosed(
                    new BlockPos(x - 1, CRUST - THROUGH, Z - 1), new BlockPos(x + 1, POOL - 1, Z + 1))) {
                level.destroyBlock(pos, false);
            }
            helper.startSequence()
                    .thenExecuteFor(WATCH, () -> pool.check(helper))
                    .thenExecute(() -> {
                        level.setBlockAndUpdate(under, LayerBlocks.HORNFELS.defaultBlockState());
                        level.setBlockAndUpdate(under.above(), LayerBlocks.HORNFELS.defaultBlockState());
                    })
                    .thenExecuteFor(40, () -> pool.check(helper))
                    .thenExecute(() -> {
                        level.destroyBlock(under, false);
                        level.destroyBlock(under.above(), false);
                    })
                    .thenExecuteFor(WATCH, () -> pool.check(helper))
                    .thenExecute(
                            () -> level.setBlockAndUpdate(new BlockPos(x + 4, POOL, Z), Blocks.AIR.defaultBlockState()))
                    // The bed under it is whole, so the pool closes over the bucketful before it is looked at.
                    .thenIdle(40)
                    .thenExecuteFor(40, () -> pool.check(helper))
                    .thenExecute(() -> level.setBlockAndUpdate(under, Blocks.LAVA.defaultBlockState()))
                    .thenIdle(20)
                    .thenExecute(() -> {
                        expect(
                                helper,
                                level.getBlockState(under).getFluidState().isEmpty(),
                                "lava under the water is still %s",
                                level.getBlockState(under));
                        pool.check(helper);
                    })
                    .thenSucceed();
        });
    }

    /** Blocks each way a charge of the test clears. */
    private static final int CHARGE = 3;

    /**
     * Sets a charge off in the hole at {@code middle} and expects the wall of it, {@code wall} blocks off, to be gone,
     * and the crust not. Of hornfels it opens that one slab (ADR 0289).
     */
    private static void blast(GameTestHelper helper, Pool pool, BlockPos middle, int wall) {
        PodCharge.Fuse fuse = PodCharge.fuse(
                PodCharge.Kind.CUBE, ChargeSite.cube(middle, CHARGE), 0, RepairTuning.DEFAULT, Optional.empty());
        PodCharge.burn(pool.level(), fuse, (pod, damage) -> 0f);
        for (int dy = -CHARGE; dy <= CHARGE; dy++) {
            BlockPos pos = middle.offset(wall, dy, 0);
            boolean crust = pos.getY() >= CRUST && pos.getY() < BreachWater.LOWEST_WET;
            expect(
                    helper,
                    pool.level().getBlockState(pos).isSolidRender() == crust,
                    "after the charge %s holds %s",
                    pos.toShortString(),
                    pool.level().getBlockState(pos));
        }
    }

    /**
     * The Basin as it generates, opened under its water from the bed to well under the crust: it keeps every source it
     * had, and nothing is wet under the plane.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theBasinAsItGeneratesKeepsItsWater(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        List<BlockPos> chunks = new ArrayList<>();
        for (int dx = 8; dx < BASIN_SIDE; dx += 16) {
            for (int dz = 8; dz < BASIN_SIDE; dz += 16) {
                chunks.add(new BlockPos(BASIN_X + dx, POOL, Z + dz));
            }
        }
        FarChunks.awaitAllEntityTicking(helper, level, chunks, () -> {
            BlockPos bed = lowestWater(helper, level);
            for (BlockPos pos :
                    BlockPos.betweenClosed(bed.offset(-1, 0, -1).atY(CRUST - THROUGH), bed.offset(1, -1, 1))) {
                level.destroyBlock(pos, false);
            }
            List<BlockPos> before = basin(level);
            helper.startSequence()
                    .thenIdle(WATCH)
                    .thenExecute(() -> {
                        for (BlockPos pos : before) {
                            expect(
                                    helper,
                                    level.getBlockState(pos).getFluidState().isSource(),
                                    "the Basin lost its water at %s",
                                    pos.toShortString());
                        }
                        for (BlockPos pos : BlockPos.betweenClosed(
                                bed.offset(-4, 0, -4).atY(CRUST - THROUGH),
                                bed.offset(4, 0, 4).atY(BreachWater.LOWEST_WET - 1))) {
                            expect(
                                    helper,
                                    !level.getBlockState(pos).getFluidState().is(FluidTags.WATER),
                                    "water came down through the breach to %s",
                                    pos.toShortString());
                        }
                    })
                    .thenSucceed();
        });
    }

    private static final int BASIN_X = 33232;
    private static final int BASIN_SIDE = 48;

    /** The lowest water of the sampled Basin with room round it for a hole. */
    private static BlockPos lowestWater(GameTestHelper helper, ServerLevel level) {
        for (int y = BreachWater.LOWEST_WET; y <= POOL + 32; y++) {
            for (int dx = 8; dx < BASIN_SIDE - 8; dx++) {
                for (int dz = 8; dz < BASIN_SIDE - 8; dz++) {
                    BlockPos pos = new BlockPos(BASIN_X + dx, y, Z + dz);
                    if (level.getBlockState(pos).getFluidState().is(FluidTags.WATER)) {
                        return pos;
                    }
                }
            }
        }
        throw failure(helper, "the Basin holds no water near its floor");
    }

    private static List<BlockPos> basin(ServerLevel level) {
        List<BlockPos> sources = new ArrayList<>();
        for (BlockPos pos : BlockPos.betweenClosed(
                new BlockPos(BASIN_X, BreachWater.LOWEST_WET, Z),
                new BlockPos(BASIN_X + BASIN_SIDE - 1, POOL + 40, Z + BASIN_SIDE - 1))) {
            if (level.getBlockState(pos).getFluidState().isSource()
                    && level.getBlockState(pos).getFluidState().is(FluidTags.WATER)) {
                sources.add(pos.immutable());
            }
        }
        return sources;
    }
}
