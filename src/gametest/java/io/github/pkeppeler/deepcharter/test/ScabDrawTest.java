package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.creature.scab.Scab;
import io.github.pkeppeler.deepcharter.creature.scab.ScabCrust;
import io.github.pkeppeler.deepcharter.creature.scab.ScabTuning;
import io.github.pkeppeler.deepcharter.creature.scab.Scabs;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.test.support.BoreBot;
import io.github.pkeppeler.deepcharter.test.support.EarlyRunModel;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.Inputs;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * How often the Scabs (#931) come on real ground: a Hauler with drill 5 that leaves a cave of the Arteries by boring
 * straight down, flat out, for the rows of one dive or until it breaks into the next cave. In a cave a pilot flies from
 * ore to ore, which draws none. It prints a {@code [scab-draw]} line for each bore.
 *
 * <p>The default run is one bore in one lane, which has to draw a pair. {@value #BORES_ENV}{@code =<n>} asks for n in
 * each lane, {@value #ROWS_ENV}{@code =<n>} for dives of n rows and {@value #RADIATOR_ENV}{@code =<tier>} for a
 * radiator. {@value #RESTS_ENV}{@code =1} flies a crew that lets go of the drill a second after a pair is announced and
 * waits until it has gone. A dive with a lid ends with the way home, with nearly all the pod can lift, through the
 * lid and then through the same rows with it taken away: what it cost. Three lanes, for a level has room for three
 * pairs.
 */
public class ScabDrawTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ScabDrawTest.class);
    private static final String BORES_ENV = "DEEPCHARTER_SCAB_BORES";
    private static final String RADIATOR_ENV = "DEEPCHARTER_SCAB_RADIATOR";
    private static final String ROWS_ENV = "DEEPCHARTER_SCAB_ROWS";
    private static final String RESTS_ENV = "DEEPCHARTER_SCAB_RESTS";
    private static final boolean RESTS = System.getenv(RESTS_ENV) != null;
    /** Ticks in which a pilot reads the warning. */
    private static final int NOTICES = 20;

    private static final int BORES = Math.min(25, asked(BORES_ENV, 1));
    private static final int RADIATOR = asked(RADIATOR_ENV, 0);

    /** What the claims have room for. */
    private static final int MOST_BORES = 25;

    /** Dives over all lanes that say something of the rate. */
    private static final int ENOUGH_DIVES = 20;

    private static final AtomicInteger DIVES = new AtomicInteger();
    private static final AtomicInteger DRAWN = new AtomicInteger();

    private static final int X = 36864;
    private static final int LANE = 96;
    /** The one bore of a default run: from a cave down through enough rock to draw a pair. */
    private static final int SMOKE_LANE = 1;

    private static final int SMOKE_BORE = 2;

    private static final int Z = 36864;
    private static final int STEP = 64;
    /** Chunks a side round each bore, its own in the middle. */
    private static final int REACH = 2;

    private static final int WIDTH = 4;
    /** How many rows a dive bores. */
    private static final int DIVE_ROWS = asked(ROWS_ENV, 29);

    private static final int MOST_TICKS = 3500;
    /** A drop this deep is a cave and not a crack. */
    private static final int CAVE_DROP = 5;

    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 5_000 * MOST_BORES;

    private static int asked(String name, int otherwise) {
        String asked = System.getenv(name);
        return asked == null ? otherwise : Integer.parseInt(asked);
    }

    @GameTest(environment = "deepcharter-test:scabs_draw", maxTicks = MAX_TICKS)
    public void laneOne(GameTestHelper helper) {
        lane(helper, 0);
    }

    @GameTest(environment = "deepcharter-test:scabs_draw", maxTicks = MAX_TICKS)
    public void laneTwo(GameTestHelper helper) {
        lane(helper, 1);
    }

    @GameTest(environment = "deepcharter-test:scabs_draw", maxTicks = MAX_TICKS)
    public void laneThree(GameTestHelper helper) {
        lane(helper, 2);
    }

    private static void lane(GameTestHelper helper, int lane) {
        if (System.getenv(BORES_ENV) == null && lane != SMOKE_LANE) {
            helper.succeed();
            return;
        }
        ServerLevel level = TestLayers.level(helper, 6);
        MockPlayer pilot = MockPlayers.join(helper, "scab-draw-" + lane);
        @Nullable Bore[] bore = {null};
        int[] done = {0};
        TestTicks.each(helper, () -> {
            Bore now = bore[0];
            if (now == null) {
                now = new Bore(helper, level, pilot, lane, System.getenv(BORES_ENV) == null ? SMOKE_BORE : done[0]);
                bore[0] = now;
            }
            if (!now.tick()) {
                return;
            }
            bore[0] = null;
            if (++done[0] >= BORES) {
                theRateIsInRange(helper);
                pilot.leave();
                helper.succeed();
            }
        });
    }

    /**
     * Over enough dives the share that draws a pair lies where mechanics.md has it: a half to one without a
     * radiator, and with the best one still a fifth or more.
     */
    private static void theRateIsInRange(GameTestHelper helper) {
        int dives = DIVES.get();
        double rate = DRAWN.get() / (double) Math.max(1, dives);
        LOGGER.info("[scab-draw] {} of {} dives drew a pair", DRAWN.get(), dives);
        if (System.getenv(BORES_ENV) == null) {
            expect(helper, dives == 1 && DRAWN.get() == 1, "%s of %s dives drew a pair", DRAWN.get(), dives);
        }
        if (dives >= ENOUGH_DIVES) {
            double least = RADIATOR == 0 ? 0.5 : 0.2;
            expect(helper, rate >= least && rate <= 1, "%s of %s dives drew a pair", DRAWN.get(), dives);
        }
    }

    /** One bore, from a cave's floor to the next cave. */
    private static final class Bore {
        private final GameTestHelper helper;
        private final ServerLevel level;
        private final MockPlayer pilot;
        private final int lane;
        private final int number;
        private final BlockPos middle;
        private final FarChunks.Deadline deadline = FarChunks.deadline();
        private final List<BlockPos> rows = new ArrayList<>();
        private @Nullable PodEntity pod;
        private BoreBot.@Nullable Side aside;
        private double asideFrom;
        private int stuck;
        private int asides;
        private int ticks;
        private int drilled;
        private int pairs;
        private int firstPair = -1;
        private boolean out;
        private int most;
        private int outSince;
        private int rested;
        private @Nullable Home home;

        private Bore(GameTestHelper helper, ServerLevel level, MockPlayer pilot, int lane, int number) {
            this.helper = helper;
            this.level = level;
            this.pilot = pilot;
            this.lane = lane;
            this.number = number;
            this.middle = new BlockPos(X + lane * LANE + 8, 0, Z + number * STEP + 8);
            chunks(middle).forEach(chunk -> FarChunks.force(helper, level, chunk.x(), chunk.z()));
            if (number + 1 < BORES) {
                chunks(middle.south(STEP)).forEach(chunk -> FarChunks.force(helper, level, chunk.x(), chunk.z()));
            }
        }

        private static List<ChunkPos> chunks(BlockPos round) {
            ChunkPos at = ChunkPos.containing(round);
            return ChunkPos.rangeClosed(at, REACH).toList();
        }

        /** True once it is over. */
        private boolean tick() {
            if (pod == null) {
                boolean there = chunks(middle).stream()
                        .allMatch(chunk -> level.isPositionEntityTicking(chunk.getWorldPosition())
                                && level.areEntitiesLoaded(chunk.pack()));
                deadline.await(helper, level, there, () -> "the ground of a bore did not load");
                return there && !start();
            }
            return drive(pod);
        }

        /** Sets the pod down on a cave's floor; false where there is none. */
        private boolean start() {
            LayerChain.Band band = TestLayers.band(level, 6);
            Zones.Span zone = Zones.span(band, 1);
            List<BlockPos> floors = new ArrayList<>();
            for (int x = -12; x <= 8; x += 4) {
                for (int z = -12; z <= 8; z += 4) {
                    for (int y = zone.low() + DIVE_ROWS + 6; y < zone.high() - 6; y++) {
                        BlockPos low = middle.offset(x, y, z);
                        if (isCaveFloor(low)) {
                            floors.add(low);
                        }
                    }
                }
            }
            if (floors.isEmpty()) {
                LOGGER.info("[scab-draw] lane {} bore {}: no cave", lane, number);
                release();
                return false;
            }
            // A pilot hears the pockets on a sounder and goes round the Company rock, and this one bores blind.
            for (BlockPos cell : BlockPos.betweenClosed(
                    middle.offset(-24, zone.low() - 20, -24), middle.offset(23, zone.high(), 23))) {
                BlockState state = level.getBlockState(cell);
                if (state.is(HazardBlocks.GAS_POCKET) || state.is(HazardBlocks.COMPANY_ROCK)) {
                    level.setBlock(cell, LayerBlocks.SCORIA.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            BlockPos low = floors.get(new Random(31L * number + lane).nextInt(floors.size()));
            PodEntity hauler = TestEntities.create(PodRegistry.HAULER, level);
            hauler.setPos(low.getX() + WIDTH / 2.0, low.getY(), low.getZ() + WIDTH / 2.0);
            level.addFreshEntity(hauler);
            for (ComponentTrack track : List.of(
                    ComponentTrack.DRILL, ComponentTrack.HULL, ComponentTrack.ENGINE, ComponentTrack.FUEL_TANK)) {
                ScannerPods.fit(level.getServer(), pilot.player(), hauler, track, 5);
            }
            if (RADIATOR > 0) {
                ScannerPods.fit(level.getServer(), pilot.player(), hauler, ComponentTrack.RADIATOR, RADIATOR);
            }
            pilot.teleportTo(level, hauler.position(), 0f, 0f);
            expect(helper, pilot.player().startRiding(hauler), "the pilot could not board");
            pilot.player().setGameMode(GameType.SURVIVAL);
            pod = hauler;
            return true;
        }

        private boolean isCaveFloor(BlockPos low) {
            for (BlockPos cell : BlockPos.betweenClosed(low.offset(0, -1, 0), low.offset(3, 4, 3))) {
                boolean floor = cell.getY() < low.getY();
                if (floor != level.getBlockState(cell).isFaceSturdy(level, cell, Direction.UP)
                        || !level.getFluidState(cell).isEmpty()) {
                    return false;
                }
            }
            // Smaller than this it is a crack, as the survey counts them, and no pilot stops in it.
            int open = 0;
            for (BlockPos cell : BlockPos.betweenClosed(low.offset(-4, 1, -4), low.offset(7, 1, 7))) {
                open += level.getBlockState(cell).isAir() ? 1 : 0;
            }
            return open >= 60;
        }

        private boolean drive(PodEntity pod) {
            if (home != null) {
                return home.tick();
            }
            ticks++;
            // What the rock does to the hull and the tank is another measurement.
            pod.setFuel(100f);
            pod.setHull(pod.maxHull());
            if (pod.cargo().occupied() > 0) {
                pod.cargo().takeAll(pod, HoldReason.DUMPED);
            }
            pilot.player().setHealth(pilot.player().getMaxHealth());
            drilled += pod.drilling() ? 1 : 0;
            int y = Math.round((float) pod.getY());
            if (pod.onGround() && (rows.isEmpty() || y < rows.getLast().getY())) {
                rows.add(BlockPos.containing(pod.getX() - WIDTH / 2.0 + 0.5, y, pod.getZ() - WIDTH / 2.0 + 0.5));
            }
            if (Scabs.outFor(pod) != out) {
                out = !out;
                pairs += out ? 1 : 0;
                firstPair = firstPair < 0 ? ticks : firstPair;
            }
            if (ticks % 20 == 0) {
                most = Math.max(most, standing());
            }
            boolean cave =
                    rows.size() > CAVE_DROP && pod.getY() < rows.getLast().getY() - CAVE_DROP;
            if (cave || rows.size() > DIVE_ROWS || ticks > MOST_TICKS || asides > 12) {
                LOGGER.info(
                        "[scab-draw] lane {} bore {}: {} rows in {} ticks, drilled {}, ended {}, pairs {}, first {},"
                                + " shut {}, rested {}",
                        lane,
                        number,
                        rows.size(),
                        ticks,
                        drilled,
                        cave ? "cave" : asides > 12 ? "stuck" : "full",
                        pairs,
                        firstPair,
                        standing(),
                        rested);
                DIVES.incrementAndGet();
                DRAWN.addAndGet(Math.min(pairs, 1));
                expect(helper, most <= ScabTuning.DEFAULT.place().mostClosed(), "%s rows lay over one pod", most);
                if (System.getenv(BORES_ENV) != null && standing() > 0) {
                    home = new Home(pod);
                    return false;
                }
                release();
                return true;
            }
            outSince = out ? outSince + 1 : 0;
            if (RESTS && outSince > NOTICES) {
                rested++;
                pilot.releaseInput();
                return false;
            }
            pilot.setInput(input(pod));
            return false;
        }

        /** The way up through the lid, and once more with it taken away. */
        private final class Home {
            private final PodEntity pod;
            private final BlockPos low;
            private final int top;
            private final float[][] took = new float[2][];
            private int run;
            private int since;

            private Home(PodEntity pod) {
                this.pod = pod;
                List<BlockPos> shut = rows.stream().filter(Bore.this::isShut).toList();
                low = shut.getLast();
                top = shut.getFirst().getY();
                float room = PodLoad.of(pod).climbLimit() - PodLoad.of(pod).load();
                pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.IRONIUM), 0.95f * room);
                below();
            }

            /** Sets the pod down under the lid. */
            private void below() {
                int height = pod.chassis().boreHeight() + 1;
                for (BlockPos cell : BlockPos.betweenClosed(low.below(height), low.offset(WIDTH - 1, -1, WIDTH - 1))) {
                    level.setBlock(cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                pod.setPos(low.getX() + WIDTH / 2.0, low.getY() - height, low.getZ() + WIDTH / 2.0);
                pod.setDeltaMovement(Vec3.ZERO);
                pod.setFuel(100f);
                pod.setHull(pod.maxHull());
                since = 0;
            }

            private boolean tick() {
                since++;
                pilot.setInput(Inputs.JUMP);
                expect(helper, since < 2000, "the pod does not come up: %s under %s", pod.position(), low);
                if (pod.getY() <= top + 1) {
                    return false;
                }
                float litres = (100f - pod.fuel()) / 100f * PodStats.of(pod).tankLitres();
                took[run++] = new float[] {since, pod.maxHull() - pod.hull(), litres};
                if (run == 1) {
                    rows.stream()
                            .filter(Bore.this::isShut)
                            .forEach(row -> BlockPos.betweenClosed(row, row.offset(WIDTH - 1, 0, WIDTH - 1))
                                    .forEach(cell -> level.setBlock(
                                            cell, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)));
                    below();
                    return false;
                }
                LOGGER.info(
                        "[scab-home] lane {} bore {}: {} ticks, {} of {} hull, {} L more than with no lid",
                        lane,
                        number,
                        took[0][0] - took[1][0],
                        took[0][1] - took[1][1],
                        pod.maxHull(),
                        took[0][2] - took[1][2]);
                release();
                return true;
            }
        }

        private boolean isShut(BlockPos row) {
            for (BlockPos cell : BlockPos.betweenClosed(row, row.offset(WIDTH - 1, 0, WIDTH - 1))) {
                if (level.getBlockState(cell).is(ScabCrust.BLOCK)) {
                    return true;
                }
            }
            return false;
        }

        /** Rows of the bore with crust in them now. */
        private int standing() {
            return (int) rows.stream().filter(this::isShut).count();
        }

        private Input input(PodEntity pod) {
            BoreBot.Side side = aside;
            boolean braking = !pod.onGround() && -pod.getDeltaMovement().y > EarlyRunModel.DRIVE_DOWN_SINK;
            boolean waits = pod.onGround() && !pod.drilling();
            stuck = waits ? stuck + 1 : 0;
            if (side != null) {
                if (Math.abs(side.along(pod) - asideFrom) < BoreBot.SIDE_STEP && stuck <= BoreBot.STUCK_TICKS) {
                    return Inputs.FORWARD;
                }
                aside = null;
                stuck = 0;
            } else if (stuck > BoreBot.STUCK_TICKS) {
                BoreBot.Side next = BoreBot.Side.values()[asides++ % BoreBot.Side.values().length];
                next.face(pod);
                asideFrom = next.along(pod);
                aside = next;
                stuck = 0;
                return Inputs.FORWARD;
            }
            return braking ? BoreBot.withRotor(Inputs.SPRINT) : Inputs.SPRINT;
        }

        private void release() {
            pilot.releaseInput();
            // Left behind in a bore by a river of lava.
            pilot.player().setGameMode(GameType.CREATIVE);
            PodEntity over = pod;
            if (over != null) {
                pilot.player().stopRiding();
                over.discard();
            }
            level.getEntities(Scab.TYPE, new AABB(middle).inflate(40, 4000, 40), scab -> true)
                    .forEach(Scab::discard);
            // One stays held: the pilot stands in it until the next bore's ground is there.
        }
    }
}
