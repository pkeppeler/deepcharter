package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.Inputs.FORWARD;

import io.github.pkeppeler.deepcharter.colony.Colony;
import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyBuilder;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonyRoad;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.test.support.Arrival;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestColony;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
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
    /** Ticks the drive out of town may take: about 35 blocks from rest, with room to spare. */
    private static final int DRIVE_TICKS = 2_000;

    @GameTest(environment = "deepcharter-test:colony_road", maxTicks = MAX_TICKS)
    public void theRoadLiesOnTheGroundPastThePadAndThinsOutByItsLength(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        BlockPos centre = placed(helper).center();
        ColonyRoad road = road(helper);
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
                    checkRoad(helper, level, centre, road, pad);
                    helper.succeed();
                });
    }

    /**
     * Every plate past the pad's edge is where the road holds one and lies on the ground, every column the road holds a
     * plate on has one unless it is not the surface's ground, and the plates thin out band by band to none past it.
     */
    private static void checkRoad(GameTestHelper helper, ServerLevel level, BlockPos centre, ColonyRoad road, int pad) {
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
        // pattern:
        // the test world is flat sandstone past the graded margin, which the road leaves as it is, so the far bands are
        // judged on the pattern and the world on every column of surface ground.
        int[] plates = new int[5];
        int[] columns = new int[5];
        for (int beyond = 1; beyond <= road.length() + PAST; beyond++) {
            int band = beyond <= road.full()
                    ? 0
                    : beyond <= road.cracked() ? 1 : beyond <= road.scattered() ? 2 : beyond <= road.length() ? 3 : 4;
            for (int at = road.low() - 1; at <= road.high() + 1; at++) {
                int x = centre.getX() + road.x(pad, beyond, at);
                int z = centre.getZ() + road.z(pad, beyond, at);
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
     * of the full paving, without touching a block or flying. Past that the road follows the ground as it lies, and a
     * rise there needs the rotor, as anywhere on the plain.
     */
    @GameTest(environment = "deepcharter-test:colony_road", maxTicks = MAX_TICKS)
    public void aMoleDrivesFromTheApronAlongTheRoadOutOfTown(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = server.overworld();
        ColonySite.Placed colony = placed(helper);
        BlockPos centre = colony.center();
        ColonyRoad road = road(helper);
        int pad = ColonyTuning.DEFAULT.padSize();
        BlockPos pump = TestColony.anchor(colony, ColonyAnchor.FUEL_PUMP);
        BlockPos station = TestColony.anchor(colony, ColonyAnchor.REPAIR_STATION);
        double middle = (road.low() + road.high() + 1) / 2.0;
        Vec3 start = new Vec3((pump.getX() + station.getX() + 1) / 2.0, centre.getY() + 1, centre.getZ() + middle);
        double end = centre.getX() + road.x(pad, road.full(), 0) + 0.5;

        MockPlayer pilot = MockPlayers.join(helper, "road-pilot");
        pilot.player().setGameMode(GameType.SURVIVAL);
        Arrival<PodEntity> arrival = new Arrival<>("the Mole", "the road's chunk ticks");
        // The test world ticks only the chunks round its spawn: hold every chunk the drive crosses, and start once its
        // end ticks.
        for (int chunkX = (int) Math.floor(end - 2) >> 4; chunkX <= ((int) Math.floor(start.x)) >> 4; chunkX++) {
            FarChunks.force(helper, level, chunkX, ((int) Math.floor(start.z)) >> 4);
        }
        FarChunks.awaitEntityTicking(helper, level, BlockPos.containing(end - 1, start.y, start.z), () -> {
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
     * The dig yard holds nothing but bare regolith a hand or a drill digs, with air over it, and lamps on its corners.
     */
    @GameTest(environment = "deepcharter-test:colony_road", maxTicks = MAX_TICKS)
    public void theDigYardIsBareRegolithACrewCanDig(GameTestHelper helper) {
        ServerLevel level = helper.getLevel().getServer().overworld();
        BlockPos centre = placed(helper).center();
        ColonyLayout.DigYard yard = ColonyLayout.read(helper.getLevel().getServer())
                .digYard()
                .orElseThrow(() -> failure(helper, "the layout names no dig yard"));
        int x0 = yard.from().get(0);
        int z0 = yard.from().get(1);
        int x1 = yard.to().get(0);
        int z1 = yard.to().get(1);
        FarChunks.whenBlocksLoaded(
                helper,
                FarChunks.overBlocks(
                        level, centre.getX() + x0, centre.getZ() + z0, centre.getX() + x1, centre.getZ() + z1),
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
                            boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
                            expect(
                                    helper,
                                    corner
                                            || level.getBlockState(ground.above())
                                                    .isAir(),
                                    "%s stands in the dig yard at %s",
                                    level.getBlockState(ground.above()),
                                    ground.above());
                        }
                    }
                    helper.succeed();
                });
    }

    /**
     * The colony is built once per world: a world whose colony was finished under the layout before the road (its chapel
     * candle where the chapel stood then) is not built again, so it keeps its town and gets no road.
     */
    @GameTest(environment = "deepcharter-test:colony_road")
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
     * Ground the road lays on: the surface's own blocks. Anything else on top (a salvage crate in the ring the road's far end
     * reaches, a stalk) keeps its column, so the road skips it.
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
