package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyBuilder;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonyRoad;
import io.github.pkeppeler.deepcharter.colony.ColonyRoadCut;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.colony.HaulRoadPlan;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.test.support.Arrival;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.SharedEnvironments;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.IntBinaryOperator;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTests for #1908 on the colony the world built: the road out of town lies on the ground past the pad and
 * thins out by its length, a Mole drives from the apron's mouth along it out of town, the dig yard is bare diggable
 * regolith, and a world whose colony was built under the layout before the road keeps its town.
 */
public class ColonyRoadTest {
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 600;
    /** Columns past the road's length that the first test checks hold no plate. */
    private static final int PAST = 8;

    private static final float WEST = 90f;
    /** The laying test's site on the surface, under the open sky (TestSiteTable): its north-west corner, X and Z. */
    private static final int SITE = 130_000;

    private static final int SITE_SIZE = 16;
    /** Ticks the drive out of town may take: about 35 blocks from rest, with room to spare. */
    private static final int DRIVE_TICKS = 2_000;

    @GameTest(environment = SharedEnvironments.COLONY_ROAD, maxTicks = MAX_TICKS)
    public void theRoadLiesOnTheGroundPastThePadAndThinsOutByItsLength(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        BlockPos centre = placed(helper).center();
        // The Haul Road (#2200) paves over the layout's road and carries it on, so the built road is the Haul Road's.
        HaulRoadPlan haul = ColonyLayout.read(server)
                .haulRoad()
                .orElseThrow(() -> failure(helper, "the layout names no Haul Road"));
        ColonyRoad road = haul.road();
        // Every area but the first, which is the road itself.
        List<BoundingBox> stops = haul.areas().stream()
                .skip(1)
                .map(box -> BoundingBox.fromCorners(centre.offset(box.from()), centre.offset(box.to())))
                .toList();
        int pad = ColonyTuning.DEFAULT.padSize();
        int nearX = centre.getX() + road.x(pad, 0, road.low() - 1);
        int nearZ = centre.getZ() + road.z(pad, 0, road.low() - 1);
        int farX = centre.getX() + road.x(pad, road.length() + PAST, road.high() + 1);
        int farZ = centre.getZ() + road.z(pad, road.length() + PAST, road.high() + 1);
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(
                        level,
                        Math.min(nearX, farX),
                        Math.min(nearZ, farZ),
                        Math.max(nearX, farX),
                        Math.max(nearZ, farZ)),
                () -> {
                    checkRoad(helper, level, centre, road, stops, pad);
                    helper.succeed();
                });
    }

    /**
     * Every plate past the pad's edge is where the road holds one and lies on the ground, every column the road holds a
     * plate on has one unless it is not the surface's ground, and the plates thin out band by band to none past it.
     */
    private static void checkRoad(
            GameTestHelper helper,
            ServerLevel level,
            BlockPos centre,
            ColonyRoad road,
            List<BoundingBox> stops,
            int pad) {
        long seed = level.getSeed();
        // The pad's own last column is the west road's paving: the road joins it with no gap.
        for (int at = road.low(); at <= road.high(); at++) {
            BlockPos edge = centre.offset(road.x(pad, 0, at), 0, road.z(pad, 0, at));
            expect(
                    helper,
                    level.getBlockState(edge).is(ColonyKit.CONCRETE_FOOTING),
                    "the pad's edge at %s should be the west road's paving, is %s",
                    edge,
                    level.getBlockState(edge));
        }
        // The plates the road holds over its middle, band by band (full, cracked, scattered, stray, past), from its
        // pattern: the test world is flat sandstone past the graded margin, which the road leaves as it is, so the far
        // bands are judged on the pattern and the world on every column of surface ground.
        int[] plates = new int[5];
        int[] columns = new int[5];
        for (int beyond = 1; beyond <= road.length() + PAST; beyond++) {
            int band = beyond <= road.full()
                    ? 0
                    : beyond <= road.cracked() ? 1 : beyond <= road.scattered() ? 2 : beyond <= road.length() ? 3 : 4;
            for (int at = road.low() - 1; at <= road.high() + 1; at++) {
                int x = centre.getX() + road.x(pad, beyond, at);
                int z = centre.getZ() + road.z(pad, beyond, at);
                // A stop's own floor covers the road's verges where it stands on them.
                if (stops.stream().anyMatch(stop -> stop.isInside(x, stop.minY(), z))) {
                    continue;
                }
                BlockPos top = new BlockPos(x, level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1, z);
                BlockState ground = level.getBlockState(top);
                boolean plate = ground.is(ColonyKit.CONCRETE_FOOTING);
                ColonyRoad.Kind kind = road.kind(seed, x, z, beyond, at);
                if (plate) {
                    expect(
                            helper,
                            kind == ColonyRoad.Kind.PLATE,
                            "a plate at %s, %s past the pad, is where the road holds %s",
                            top,
                            beyond,
                            kind);
                    expect(helper, !level.getBlockState(top.below()).isAir(), "the plate at %s floats over air", top);
                } else if (kind == ColonyRoad.Kind.PLATE && surface(ground)) {
                    throw failure(
                            helper,
                            "the road should hold a plate at %s, %s past the pad, and the ground there is %s",
                            top,
                            beyond,
                            ground);
                }
                if (at >= road.low() && at <= road.high()) {
                    columns[band]++;
                    plates[band] += kind == ColonyRoad.Kind.PLATE ? 1 : 0;
                    expect(helper, band > 0 || plate, "the full paving is missing at %s, which is %s", top, ground);
                }
            }
        }
        double[] share = new double[5];
        for (int band = 0; band < 5; band++) {
            share[band] = plates[band] / (double) columns[band];
        }
        expect(helper, share[0] == 1.0, "the first %s blocks should be full paving, are %s", road.full(), share[0]);
        expect(
                helper,
                share[0] > share[1] && share[1] > share[2] && share[2] > share[3],
                "the road should thin out band by band, its plates are %s of each",
                Arrays.toString(share));
        expect(helper, plates[4] == 0, "%s plates lie past the road's %s blocks", plates[4], road.length());
    }

    /**
     * A Mole starts on the road in front of the apron's mouth, faces west and drives out of town along it, to the end
     * of the full paving, without touching a block or flying. The test world is flat past the graded margin, so the
     * road needs no cut here: {@link #aMoleDrivesThroughTheRoadCutOnGradedGround} drives one (#1915).
     */
    @GameTest(environment = SharedEnvironments.COLONY_ROAD, maxTicks = MAX_TICKS)
    public void aMoleDrivesFromTheApronAlongTheRoadOutOfTown(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        ColonySite.Placed colony = placed(helper);
        BlockPos centre = colony.center();
        ColonyRoad road = road(helper);
        int pad = ColonyTuning.DEFAULT.padSize();
        Vec3 start = TestColony.roadMouth(colony, road);
        double end = centre.getX() + road.x(pad, road.full(), 0) + 0.5;

        MockPlayer pilot = MockPlayers.join(helper, "road-pilot");
        pilot.player().setGameMode(GameType.SURVIVAL);
        Arrival<PodEntity> arrival = new Arrival<>("the Mole", "the road's chunk ticks");
        // The test world ticks only the chunks round its spawn: start once every chunk the drive crosses ticks.
        List<BlockPos> route = new ArrayList<>();
        for (int x = (int) Math.floor(start.x); x >= (int) Math.floor(end) - 16; x -= 16) {
            route.add(BlockPos.containing(x, start.y, start.z));
        }
        FarChunks.awaitAllEntityTicking(helper, level, route, () -> {
            pilot.teleportTo(level, start, WEST, 0f);
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(start);
            pod.setYRot(WEST);
            level.addFreshEntity(pod);
            if (!pilot.player().startRiding(pod, true, false)) {
                throw failure(helper, "the pilot could not board the Mole");
            }
            pilot.setInput(FORWARD);
            arrival.set(pod);
        });
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            if (!arrival.isPresent()) {
                return;
            }
            PodEntity pod = arrival.get();
            expect(
                    helper,
                    pod.chassis() == Chassis.MOLE,
                    "the pod should be a Mole, is %s",
                    pod.chassis().id());
            Vec3 now = pod.position();
            if (pod.horizontalCollision) {
                throw failure(helper, "the Mole bumped a block at %s on its way out of town", now);
            }
            expect(helper, !pod.flying(), "the Mole should drive, not fly, at %s", now);
            ticks[0]++;
            if (ticks[0] > DRIVE_TICKS) {
                throw failure(helper, "the Mole stopped at %s, %s ticks on, short of %s", now, ticks[0], end);
            }
            if (now.x <= end) {
                BlockState under = level.getBlockState(BlockPos.containing(now).below());
                expect(
                        helper,
                        under.is(ColonyKit.CONCRETE_FOOTING),
                        "the Mole left the road at %s, over %s",
                        now,
                        under);
                pilot.releaseInput();
                pod.ejectPassengers();
                pod.discard();
                helper.succeed();
            }
        });
    }

    /**
     * The dig yard holds nothing but bare regolith a hand or a drill digs, with air over it, and a hazard band edges
     * it. The box is the layout file's {@code dig_yard}, which nothing in the game reads: the town marks it in its
     * streets.
     */
    @GameTest(environment = SharedEnvironments.COLONY_ROAD, maxTicks = MAX_TICKS)
    public void theDigYardIsBareRegolithACrewCanDig(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        BlockPos centre = placed(helper).center();
        JsonObject yard = layoutFile(helper).getAsJsonObject("dig_yard");
        int x0 = yard.getAsJsonArray("from").get(0).getAsInt();
        int z0 = yard.getAsJsonArray("from").get(1).getAsInt();
        int x1 = yard.getAsJsonArray("to").get(0).getAsInt();
        int z1 = yard.getAsJsonArray("to").get(1).getAsInt();
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(
                        level,
                        centre.getX() + x0,
                        centre.getZ() + z0 - 1,
                        centre.getX() + x1 + 1,
                        centre.getZ() + z1 + 1),
                () -> {
                    for (int x = x0; x <= x1; x++) {
                        for (int z = z0; z <= z1; z++) {
                            BlockPos ground = centre.offset(x, 0, z);
                            BlockState state = level.getBlockState(ground);
                            expect(
                                    helper,
                                    state.is(SurfaceBlocks.REGOLITH)
                                            || state.is(SurfaceBlocks.REGOLITH_PACKED)
                                            || state.is(SurfaceBlocks.REGOLITH_ROCK),
                                    "the dig yard's ground at %s is %s, not the pad's regolith",
                                    ground,
                                    state);
                            expect(
                                    helper,
                                    state.getDestroySpeed(level, ground) >= 0,
                                    "the dig yard's ground at %s cannot be dug",
                                    ground);
                            expect(
                                    helper,
                                    level.getBlockState(ground.above()).isAir(),
                                    "%s stands in the dig yard at %s",
                                    level.getBlockState(ground.above()),
                                    ground.above());
                        }
                    }
                    // The hazard band round its north and east sides and along the road.
                    for (int x = x0; x <= x1 + 1; x++) {
                        for (int z = z0 - 1; z <= z1 + 1; z++) {
                            if (x == x1 + 1 || z == z0 - 1 || z == z1 + 1) {
                                BlockPos band = centre.offset(x, 0, z);
                                expect(
                                        helper,
                                        level.getBlockState(band).is(ColonyKit.HAZARD_BAND),
                                        "the dig yard's edge at %s is %s, not a hazard band",
                                        band,
                                        level.getBlockState(band));
                            }
                        }
                    }
                    helper.succeed();
                });
    }

    /**
     * The road laid past the margin, on ground this test makes: a step of the surface's regolith up and down, a column
     * of water, a salvage crate on the regolith and a sandstone column, under a short road whose bands all fall on it.
     * Every column the road holds a plate or a bed on gets it on its own top block, nothing more above, and the water,
     * the crate and the sandstone are left as they were and counted as skipped: what the built colony's road does past
     * the graded margin, which the test world's flat sandstone does not show (#1908).
     */
    @GameTest(environment = SharedEnvironments.COLONY_ROAD, maxTicks = MAX_TICKS)
    public void aRoadLiesOnTheGroundAsItIsAndSkipsFluidAndForeignGround(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        int pad = ColonyTuning.DEFAULT.padSize();
        // On the test's own site under the open sky (TestSiteTable): columns 1 to 8 past the edge run west from x 7 to
        // x 0 of the site, the road across z 2 to 4 with its fringe on 1 and 5, so the pad's centre is 48 east of the
        // site's corner and 3 south.
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(level, SITE, SITE, SITE + SITE_SIZE - 1, SITE + SITE_SIZE - 1),
                () -> layOnPreparedGround(helper, level, pad));
    }

    private static void layOnPreparedGround(GameTestHelper helper, ServerLevel level, int pad) {
        int base = level.getHeight(Heightmap.Types.WORLD_SURFACE, SITE, SITE);
        BlockPos corner = new BlockPos(SITE, base, SITE);
        ColonyRoad road = new ColonyRoad(Direction.WEST, -1, 1, 2, 4, 6, 8);
        BlockPos centre = corner.offset(pad / 2 + 8, 0, 3);
        BlockState regolith = SurfaceBlocks.REGOLITH.defaultBlockState();
        for (int beyond = 1; beyond <= road.length(); beyond++) {
            for (int at = road.low() - 1; at <= road.high() + 1; at++) {
                BlockPos column = column(centre, road, pad, beyond, at);
                // On the site's own ground, the regolith steps 1 to 3 high, with air over it.
                int height = 1 + Math.floorMod(beyond + at, 3);
                for (int y = 0; y < 6; y++) {
                    BlockState state = y < height ? regolith : Blocks.AIR.defaultBlockState();
                    level.setBlock(column.atY(base + y), state, 2);
                }
            }
        }
        BlockPos waterColumn = column(centre, road, pad, 5, 0);
        BlockPos water =
                waterColumn.atY(level.getHeight(Heightmap.Types.WORLD_SURFACE, waterColumn.getX(), waterColumn.getZ()));
        level.setBlock(water, Blocks.WATER.defaultBlockState(), 2);
        BlockPos crateGround = column(centre, road, pad, 6, 0);
        int crateTop = level.getHeight(Heightmap.Types.WORLD_SURFACE, crateGround.getX(), crateGround.getZ());
        BlockPos crate = crateGround.atY(crateTop);
        level.setBlock(crate, SurfaceBlocks.SALVAGE_CRATE.defaultBlockState(), 2);
        BlockPos sandstone = column(centre, road, pad, 7, 0);
        sandstone =
                sandstone.atY(level.getHeight(Heightmap.Types.WORLD_SURFACE, sandstone.getX(), sandstone.getZ()) - 1);
        level.setBlock(sandstone, Blocks.SANDSTONE.defaultBlockState(), 2);

        ColonyBuilder.RoadLaid laid = ColonyBuilder.layRoad(level, centre, road);

        long seed = level.getSeed();
        int plates = 0;
        int beds = 0;
        int skipped = 0;
        for (int beyond = 1; beyond <= road.length(); beyond++) {
            for (int at = road.low() - 1; at <= road.high() + 1; at++) {
                BlockPos column = column(centre, road, pad, beyond, at);
                BlockPos top =
                        column.atY(level.getHeight(Heightmap.Types.WORLD_SURFACE, column.getX(), column.getZ()) - 1);
                BlockState now = level.getBlockState(top);
                ColonyRoad.Kind kind = road.kind(seed, column.getX(), column.getZ(), beyond, at);
                boolean foreign = top.equals(water) || top.equals(crate) || top.equals(sandstone);
                if (foreign) {
                    expect(
                            helper,
                            !now.is(ColonyKit.CONCRETE_FOOTING) && !now.is(SurfaceBlocks.REGOLITH_PACKED),
                            "the road laid %s on %s at %s",
                            now,
                            top.equals(water) ? "water" : "foreign ground",
                            top);
                    skipped += kind == ColonyRoad.Kind.NONE ? 0 : 1;
                    continue;
                }
                BlockState wanted = switch (kind) {
                    case PLATE -> ColonyKit.CONCRETE_FOOTING.defaultBlockState();
                    case BED -> SurfaceBlocks.REGOLITH_PACKED.defaultBlockState();
                    case NONE -> regolith;
                };
                expect(
                        helper,
                        now.equals(wanted),
                        "the road's %s at %s, %s past the edge, is %s",
                        kind,
                        top,
                        beyond,
                        now);
                expect(
                        helper,
                        level.getBlockState(top.above()).isAir(),
                        "something lies on the road at %s",
                        top.above());
                plates += kind == ColonyRoad.Kind.PLATE ? 1 : 0;
                beds += kind == ColonyRoad.Kind.BED ? 1 : 0;
            }
        }
        expect(
                helper,
                plates > 0 && beds > 0,
                "the test road should hold plates and beds, holds %s and %s",
                plates,
                beds);
        expect(
                helper,
                laid.laid() == plates + beds,
                "the build counted %s laid, the ground shows %s",
                laid.laid(),
                plates + beds);
        expect(
                helper,
                laid.skipped() == skipped,
                "the build counted %s skipped, the ground shows %s",
                laid.skipped(),
                skipped);
        helper.succeed();
    }

    /** The cut test's site on the surface (TestSiteTable): the columns past its pad's edge run west from here. */
    private static final int CUT_SITE_X = 130_120;
    /** The cut test's road runs along this Z. */
    private static final int CUT_SITE_Z = 130_016;
    /** The graded margin the cut test's road crosses, in blocks: its hill rises inside it and goes on past it. */
    private static final int CUT_MARGIN = 10;
    /** Half the width of the cut test's ground, either side of the road's middle. */
    private static final int CUT_HALF = 14;
    /** The columns past the edge the cut test's ground is shaped over. */
    private static final int CUT_SHAPED = 60;
    /** The column past the edge the Mole drives to: on the open ground past the cut. */
    private static final int CUT_DRIVE_TO = 52;
    /** Ticks the drive through the cut may take: about 50 blocks from rest, with room to spare. */
    private static final int CUT_DRIVE_TICKS = 1_200;
    /** The cut test's budget: its chunks' wait, then the drive, then a margin to fail with the drive's own message. */
    private static final int CUT_MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + CUT_DRIVE_TICKS + 200;

    /**
     * The road cut (#1915) on graded ground this test makes, west of a pad that is not there: a dip right by the edge,
     * a one-block rise of the ring (the rise that stopped a Mole on the design tour's road), the ground back at the
     * pad's level, then a hill that climbs a block every two columns to 6 high inside the margin and on past it, and
     * comes down to the pad's level 45 blocks out. The cut holds the pad's level all the way to there, filling the
     * dip, with banks no steeper than a block a column, and a Mole drives through it from the edge onto the open
     * ground without touching a block or flying.
     */
    @GameTest(environment = SharedEnvironments.COLONY_ROAD, maxTicks = CUT_MAX_TICKS)
    public void aMoleDrivesThroughTheRoadCutOnGradedGround(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        int pad = ColonyTuning.DEFAULT.padSize();
        ColonyRoad road = new ColonyRoad(Direction.WEST, -2, 2, 4, 8, 12, 16);
        // The pad's centre: the first column off its west edge is CUT_SITE_X.
        BlockPos flat = new BlockPos(CUT_SITE_X + pad / 2 + 1, 0, CUT_SITE_Z);
        List<BlockPos> route = new ArrayList<>();
        // Every chunk the shaped ground touches, its north and south edges included, ticks before it is shaped.
        for (int beyond = 0; beyond <= CUT_SHAPED + 16; beyond += 16) {
            for (int at : new int[] {-CUT_HALF, 0, CUT_HALF}) {
                route.add(column(flat, road, pad, beyond, at));
            }
        }
        for (int at : new int[] {-CUT_HALF, 0, CUT_HALF}) {
            route.add(column(flat, road, pad, CUT_SHAPED + 16, at));
        }
        Arrival<PodEntity> arrival = new Arrival<>("the Mole", "the cut's chunks tick");
        MockPlayer pilot = MockPlayers.join(helper, "cut-pilot");
        pilot.player().setGameMode(GameType.SURVIVAL);
        BlockPos[] centre = new BlockPos[1];
        FarChunks.awaitAllEntityTicking(helper, level, route, () -> {
            // The pad's own centre is not loaded: the ground is read off the edge, where the drive starts.
            centre[0] = flat.atY(top(level, column(flat, road, pad, 1, 0)));
            shapeCutGround(level, centre[0], road, pad);
            ColonyRoadCut cut = ColonyBuilder.cutRoad(level, centre[0], road, CUT_MARGIN)
                    .orElseThrow(() -> failure(helper, "the road through the hill got no cut"));
            expect(
                    helper,
                    cut.length() == 45,
                    "the cut should run 45 columns to where the ground meets it, runs %s",
                    cut.length());
            expect(helper, cut.depth() == 6, "the cut should be 6 deep through the hill, is %s", cut.depth());
            checkCut(helper, level, centre[0], road, pad, cut);
            Vec3 start =
                    Vec3.atBottomCenterOf(column(centre[0], road, pad, 1, 0).above());
            pilot.teleportTo(level, start, WEST, 0f);
            PodEntity pod = TestEntities.create(PodRegistry.POD, level);
            pod.setPos(start);
            pod.setYRot(WEST);
            level.addFreshEntity(pod);
            if (!pilot.player().startRiding(pod, true, false)) {
                throw failure(helper, "the pilot could not board the Mole");
            }
            pilot.setInput(FORWARD);
            arrival.set(pod);
        });
        int[] ticks = {0};
        TestTicks.each(helper, () -> {
            if (!arrival.isPresent()) {
                return;
            }
            PodEntity pod = arrival.get();
            Vec3 now = pod.position();
            if (pod.horizontalCollision) {
                throw failure(helper, "the Mole bumped a block at %s in the road cut", now);
            }
            expect(helper, !pod.flying(), "the Mole should drive, not fly, at %s", now);
            if (++ticks[0] > CUT_DRIVE_TICKS) {
                throw failure(helper, "the Mole stopped at %s, %s ticks on, in the road cut", now, ticks[0]);
            }
            if (now.x <= column(centre[0], road, pad, CUT_DRIVE_TO, 0).getX() + 0.5) {
                expect(
                        helper,
                        Math.abs(now.y - (centre[0].getY() + 1)) < 0.01,
                        "the Mole should be on the pad's level past the cut, is at %s",
                        now);
                pilot.releaseInput();
                pod.ejectPassengers();
                pod.discard();
                helper.succeed();
            }
        });
    }

    /** The cut test's ground relative to the pad's, {@code beyond} blocks past the edge. */
    private static int cutGround(int beyond) {
        if (beyond == 3) {
            return -1;
        }
        if (beyond >= 5 && beyond <= 8) {
            return 1;
        }
        if (beyond >= 13 && beyond <= 24) {
            return (beyond - 11) / 2;
        }
        if (beyond >= 25 && beyond <= 40) {
            return 6;
        }
        return beyond >= 41 && beyond <= 46 ? 46 - beyond : 0;
    }

    private static void shapeCutGround(ServerLevel level, BlockPos centre, ColonyRoad road, int pad) {
        BlockState regolith = SurfaceBlocks.REGOLITH.defaultBlockState();
        for (int beyond = 1; beyond <= CUT_SHAPED; beyond++) {
            for (int at = -CUT_HALF; at <= CUT_HALF; at++) {
                BlockPos column = column(centre, road, pad, beyond, at);
                int top = centre.getY() + cutGround(beyond);
                for (int y = centre.getY() - 1; y <= centre.getY() + 8; y++) {
                    level.setBlock(column.atY(y), y <= top ? regolith : Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
    }

    /**
     * The road's columns hold the pad's level all the way to the cut's end, and no two neighbouring columns the cut
     * may change, or the ones just round them, differ by more than a block.
     */
    private static void checkCut(
            GameTestHelper helper, ServerLevel level, BlockPos centre, ColonyRoad road, int pad, ColonyRoadCut cut) {
        for (int beyond = 1; beyond <= cut.length(); beyond++) {
            for (int at = road.low(); at <= road.high(); at++) {
                BlockPos column = column(centre, road, pad, beyond, at);
                int top = top(level, column);
                expect(
                        helper,
                        top == centre.getY(),
                        "the road %s past the edge at %s should hold the pad's level %s, its ground is at %s",
                        beyond,
                        at,
                        centre.getY(),
                        top);
                // The road's bed runs the cut's length, a stray plate on it now and then past the road's own length.
                BlockState ground = level.getBlockState(column.atY(top));
                boolean stray =
                        beyond > road.length() && ColonyRoad.strayPlate(level.getSeed(), column.getX(), column.getZ());
                expect(
                        helper,
                        ground.is(stray ? ColonyKit.CONCRETE_FOOTING : SurfaceBlocks.REGOLITH_PACKED),
                        "the cut's road %s past the edge at %s should be %s, is %s",
                        beyond,
                        at,
                        stray ? "a stray plate" : "the road's bed",
                        ground);
            }
        }
        for (int beyond = 1; beyond <= cut.reach(); beyond++) {
            for (int at = cut.lowAt() - 1; at <= cut.highAt(); at++) {
                int here = top(level, column(centre, road, pad, beyond, at));
                int along = top(level, column(centre, road, pad, beyond + 1, at));
                int across = top(level, column(centre, road, pad, beyond, at + 1));
                expect(
                        helper,
                        Math.abs(here - along) <= 1 && Math.abs(here - across) <= 1,
                        "the ground %s past the edge at %s steps more than a block: %s, %s on, %s across",
                        beyond,
                        at,
                        here,
                        along,
                        across);
            }
        }
    }

    private static int top(ServerLevel level, BlockPos column) {
        return level.getHeight(Heightmap.Types.WORLD_SURFACE, column.getX(), column.getZ()) - 1;
    }

    /**
     * The plan makes no cut where the road needs none or cannot have one: ground that holds the pad's level, ground
     * that falls away from a pad above the land (the road follows the grade down), ground that never comes back to
     * the pad's level within the cap, and a hill deeper than the cut may go.
     */
    @GameTest(environment = SharedEnvironments.COLONY_ROAD)
    public void theCutPlansNothingWhereTheRoadNeedsNoneOrTheGroundNeverMeetsIt(GameTestHelper helper) {
        ColonyRoad road = new ColonyRoad(Direction.WEST, -2, 2, 4, 8, 12, 16);
        int deep = ColonyTuning.DEFAULT.roadCutDepth() + 1;
        record Ground(String name, IntBinaryOperator height) {}
        List<Ground> grounds = List.of(
                new Ground("level ground", (beyond, at) -> 0),
                new Ground("ground falling away", (beyond, at) -> -Math.min(beyond, 20)),
                new Ground("ground a block up for good", (beyond, at) -> 1),
                new Ground("a hill too deep to cut", (beyond, at) -> beyond >= 5 && beyond <= 40 ? deep : 0));
        for (Ground ground : grounds) {
            Optional<ColonyRoadCut> cut = ColonyRoadCut.plan(road, 0, CUT_MARGIN, ground.height());
            expect(
                    helper,
                    cut.isEmpty(),
                    "%s got a cut %s long and %s deep",
                    ground.name(),
                    cut.map(ColonyRoadCut::length),
                    cut.map(ColonyRoadCut::depth));
        }
        helper.succeed();
    }

    /**
     * The road's level never rises going out, and where the ground ahead stays lower it comes down with it in steps,
     * each a step up for a pod heading home: a one-block rise of the ring, then ground that falls a block, then five
     * for good, out to the road's 16 blocks. Where the level drops four blocks at once, the bank beside the drop
     * cannot be within a block of both sides, and the cut wins: the lower height, so nothing is raised.
     */
    @GameTest(environment = SharedEnvironments.COLONY_ROAD)
    public void theCutsLevelComesDownWithGroundThatStaysLower(GameTestHelper helper) {
        ColonyRoad road = new ColonyRoad(Direction.WEST, -2, 2, 4, 8, 12, 16);
        IntBinaryOperator stepped = (beyond, at) -> steppedGround(beyond);
        ColonyRoadCut cut = ColonyRoadCut.plan(road, 0, CUT_MARGIN, stepped)
                .orElseThrow(() -> failure(helper, "the ring's rise got no cut"));
        expect(helper, cut.length() == 16, "the cut should end at the road's last plate, 16, ends at %s", cut.length());
        for (int beyond = 1; beyond <= cut.length(); beyond++) {
            int wanted = Math.min(0, steppedGround(beyond));
            int level = cut.height(beyond, 0, Integer.MIN_VALUE);
            expect(
                    helper,
                    level == wanted,
                    "the road's level %s past the edge should be %s, is %s",
                    beyond,
                    wanted,
                    level);
        }
        // Beside the drop from -1 to -5 between columns 12 and 13, a column the fill alone would raise to -3 stays at
        // -4.
        int bank = cut.height(13, road.high() + 1, -10);
        expect(helper, bank == -4, "the bank beside the drop should be cut to -4, the lower bound, is %s", bank);
        helper.succeed();
    }

    /** The stepped ground: level, a one-block rise from 5 to 8, a block down from 9 to 12, then five down for good. */
    private static int steppedGround(int beyond) {
        if (beyond >= 5 && beyond <= 8) {
            return 1;
        }
        return beyond <= 8 ? 0 : beyond <= 12 ? -1 : -5;
    }

    /**
     * A pit across the road short of a rise is filled to the pad's level as a causeway, with sides graded at a block
     * a column: the level is the highest ground ahead, so a road never drops into a pit it must climb out of.
     */
    @GameTest(environment = SharedEnvironments.COLONY_ROAD)
    public void theCutFillsAPitShortOfARiseAsACauseway(GameTestHelper helper) {
        ColonyRoad road = new ColonyRoad(Direction.WEST, -2, 2, 4, 8, 12, 16);
        IntBinaryOperator pit =
                (beyond, at) -> beyond >= 5 && beyond <= 10 ? -10 : beyond >= 12 && beyond <= 14 ? 1 : 0;
        ColonyRoadCut cut = ColonyRoadCut.plan(road, 0, CUT_MARGIN, pit)
                .orElseThrow(() -> failure(helper, "the pit and rise got no cut"));
        expect(helper, cut.depth() == 10, "the causeway should fill the pit 10 deep, is %s", cut.depth());
        for (int beyond = 5; beyond <= 10; beyond++) {
            int causeway = cut.height(beyond, 0, -10);
            expect(helper, causeway == 0, "the causeway %s past the edge is at %s", beyond, causeway);
            int side = cut.height(beyond, road.high() + 3, -10);
            expect(helper, side == -3, "the causeway's side three columns off the road should be at -3, is %s", side);
        }
        helper.succeed();
    }

    private static BlockPos column(BlockPos centre, ColonyRoad road, int pad, int beyond, int at) {
        return centre.offset(road.x(pad, beyond, at), 0, road.z(pad, beyond, at));
    }

    /** The layout file as the server's data holds it, for the fields the game itself does not read. */
    static JsonObject layoutFile(GameTestHelper helper) {
        try (Reader reader = helper.getLevel()
                .getServer()
                .getResourceManager()
                .getResourceOrThrow(ColonyLayout.ID)
                .openAsReader()) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException e) {
            throw failure(helper, "the colony's layout file does not read: %s", e);
        }
    }

    /**
     * The colony is built once per world: a world whose colony was finished under the layout before the road (its
     * chapel candle where the chapel stood then) is not built again, so it keeps its town and gets no road.
     */
    @GameTest(environment = SharedEnvironments.COLONY_ROAD)
    public void aWorldBuiltBeforeTheRoadKeepsItsTown(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ColonySite.Placed now = placed(helper);
        BlockPos oldCandle = now.center().offset(-22, 2, -17);
        CompoundTag tag = ((CompoundTag) ColonySite.CODEC
                        .encodeStart(NbtOps.INSTANCE, ColonySite.get(server))
                        .getOrThrow())
                .copy();
        tag.getCompound("colony")
                .orElseThrow()
                .getCompound("anchors")
                .orElseThrow()
                .put("chapel_candle", new IntArrayTag(new int[] {oldCandle.getX(), oldCandle.getY(), oldCandle.getZ()
                }));
        ColonySite old = ColonySite.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow();
        ColonySite.Placed before = old.placed().orElseThrow(() -> failure(helper, "the old record has no colony"));
        expect(helper, before.finished(), "the old record should be a finished colony");
        WorldData.with(server, ColonySite.TYPE, old, () -> {
            if (ColonyBuilder.buildIfNeeded(server)) {
                throw failure(helper, "a world built under the old layout had its colony built again");
            }
            expect(
                    helper,
                    ColonySite.get(server).placed().equals(Optional.of(before)),
                    "the old world's colony record changed: %s",
                    ColonySite.get(server).placed());
        });
        helper.succeed();
    }

    /**
     * Ground the road lays on: the surface's own blocks. Anything else on top (a salvage crate in the ring the road's
     * far end reaches, a stalk) keeps its column, so the road skips it.
     */
    private static boolean surface(BlockState ground) {
        return ground.is(SurfaceBlocks.REGOLITH)
                || ground.is(SurfaceBlocks.REGOLITH_PACKED)
                || ground.is(SurfaceBlocks.REGOLITH_ROCK)
                || ground.is(SurfaceBlocks.OCHRE_REGOLITH)
                || ground.is(SurfaceBlocks.BASALT_OUTCROP);
    }

    private static ColonySite.Placed placed(GameTestHelper helper) {
        return Colony.placed(helper.getLevel().getServer())
                .orElseThrow(() -> failure(helper, "the colony was not built when the server started"));
    }

    private static ColonyRoad road(GameTestHelper helper) {
        List<ColonyRoad> roads =
                ColonyLayout.read(helper.getLevel().getServer()).roads();
        if (roads.size() != 1) {
            throw failure(helper, "the layout should name one road, names %s", roads);
        }
        return roads.getFirst();
    }
}
