package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.DrawSources;
import io.github.pkeppeler.deepcharter.creature.FootGrips;
import io.github.pkeppeler.deepcharter.fuel.ReturnGauge;
import io.github.pkeppeler.deepcharter.layer.CampaignBands;
import io.github.pkeppeler.deepcharter.layer.Depth;
import io.github.pkeppeler.deepcharter.layer.LatticeCrystalBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.CrystalSpireFeature;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreBlock;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pad.PadFare;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLoad;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.scanner.ScanSlice;
import io.github.pkeppeler.deepcharter.scanner.explored.ExploredProbe;
import io.github.pkeppeler.deepcharter.scanner.explored.Reading;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.GridBlocks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.OreBlocks;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for layer 5, the Lattice (#2563), a band of the campaign world: each zone has the open space and the
 * crystal that belong to it, a hall is roomy enough for the arena #929 needs, a pod can cross the band and is trapped
 * nowhere in it, no hazard stands on a face of its open space, and its zones are the biomes of the {@code
 * deepcharter:lattice} tag. The band's edges, crust and zone biomes are {@link CampaignTerrainTest}'s, its fill's ore
 * {@code OrePlacementTest}'s, and the order its chunks come in {@link DrownedDeepOrderTest}'s.
 */
public class LatticeTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(LatticeTest.class);
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + 6000;
    private static final int LAYER = 5;
    /** The low corner chunk of the sample, the one {@link DrownedDeepTest} reads layer 4 of. */
    private static final int SAMPLE_CHUNK = 60;

    private static final int SIDE = 48;
    private static final int LOW = SAMPLE_CHUNK << 4;

    /** Blocks a side of the box a Prospector needs, and of the arena #929 asks for: its floor and its height. */
    private static final int POD = 3;

    private static final int ARENA = 24;
    private static final int ARENA_ROWS = 32;

    private static final TagKey<Biome> LATTICE =
            TagKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "lattice"));

    /** The least share of each zone's cells that is open, top zone first. */
    private static final double[] MIN_OPEN = {0.03, 0.5, 0.15};

    /** The band's blocks in the sample: what a pod can stand in, what it can drill, and what it can do neither with. */
    private static final class Cells {
        final int low;
        final int rows;
        /**
         * Cells with nothing in them to stop a pod, and cells no stock drill opens. Lava is neither: a bore crosses
         * it.
         */
        final BitSet open = new BitSet();

        final BitSet shut = new BitSet();

        Cells(ServerLevel level) {
            LayerChain.Band band = TestLayers.band(level, LAYER);
            low = band.minY();
            rows = band.height();
            for (int y = 0; y < rows; y++) {
                for (int x = 0; x < SIDE; x++) {
                    for (int z = 0; z < SIDE; z++) {
                        BlockPos pos = new BlockPos(LOW + x, low + y, LOW + z);
                        BlockState state = state(level, pos);
                        int at = index(x, y, z);
                        if (state.is(HazardBlocks.UNDIGGABLE)
                                || state.is(LayerBlocks.BREACH_CRUST)
                                || state.is(LayerBlocks.GRAINED_CRUST)) {
                            shut.set(at);
                        } else if (state.getFluidState().isEmpty()
                                && state.getCollisionShape(level, pos).isEmpty()) {
                            open.set(at);
                        }
                    }
                }
            }
        }

        static int index(int x, int y, int z) {
            return (y * SIDE + x) * SIDE + z;
        }

        /** Whether a box of {@code side} by {@code side} by {@code tall} cells from this corner lies in open cells. */
        boolean fits(int x, int y, int z, int side, int tall) {
            if (x < 0 || y < 0 || z < 0 || x + side > SIDE || z + side > SIDE || y + tall > rows) {
                return false;
            }
            for (int dy = 0; dy < tall; dy++) {
                for (int dx = 0; dx < side; dx++) {
                    int from = index(x + dx, y + dy, z);
                    if (open.nextClearBit(from) < from + side) {
                        return false;
                    }
                }
            }
            return true;
        }

        /** Whether a pod can be here at all, by drilling what is in the way. */
        boolean drillable(int x, int y, int z) {
            if (x < 0 || y < 0 || z < 0 || x + POD > SIDE || z + POD > SIDE || y + POD > rows) {
                return false;
            }
            for (int dy = 0; dy < POD; dy++) {
                for (int dx = 0; dx < POD; dx++) {
                    int from = index(x + dx, y + dy, z);
                    int next = shut.nextSetBit(from);
                    if (next >= 0 && next < from + POD) {
                        return false;
                    }
                }
            }
            return true;
        }

        /**
         * Every place a pod can come from to one of {@code goals}: it flies up through open cells, and drives, falls or
         * drills down and sideways through whatever a drill opens.
         */
        BitSet reaching(BitSet goals) {
            BitSet seen = (BitSet) goals.clone();
            ArrayDeque<Integer> queue = new ArrayDeque<>();
            goals.stream().forEach(queue::add);
            while (!queue.isEmpty()) {
                int at = queue.remove();
                int z = at % SIDE;
                int x = at / SIDE % SIDE;
                int y = at / SIDE / SIDE;
                for (Direction side : Direction.values()) {
                    int px = x + side.getStepX();
                    int py = y + side.getStepY();
                    int pz = z + side.getStepZ();
                    // From the place under a goal the pod climbs into it, so the goal has to be open.
                    boolean moves = drillable(px, py, pz) && (side != Direction.DOWN || fits(x, y, z, POD, POD));
                    if (moves && !seen.get(index(px, py, pz))) {
                        seen.set(index(px, py, pz));
                        queue.add(index(px, py, pz));
                    }
                }
            }
            return seen;
        }
    }

    /** Each zone is as open as it is meant to be and holds its own crystal: geodes, spires, threads. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void everyZoneHasItsOpenSpaceAndItsCrystal(GameTestHelper helper) {
        whenLoaded(helper, () -> {
            ServerLevel level = helper.getLevel();
            LayerChain.Band band = TestLayers.band(level, LAYER);
            int[] open = new int[3];
            int[] cells = new int[3];
            int[] shell = new int[3];
            int[] crystal = new int[3];
            int[] thread = new int[3];
            for (BlockPos pos : sample(band)) {
                int zone = Zones.index(band, pos.getY());
                BlockState state = state(level, pos);
                cells[zone]++;
                open[zone] += state.isAir() || state.is(LayerBlocks.CRYSTAL_THREAD) ? 1 : 0;
                shell[zone] += state.is(LayerBlocks.CHALCEDONY) ? 1 : 0;
                crystal[zone] += state.is(LayerBlocks.LATTICE_CRYSTAL) ? 1 : 0;
                thread[zone] += state.is(LayerBlocks.CRYSTAL_THREAD) ? 1 : 0;
            }
            for (int zone = 0; zone < 3; zone++) {
                double share = (double) open[zone] / cells[zone];
                LOGGER.info(
                        "[lattice] zone {}: {} open, {} chalcedony, {} crystal, {} thread",
                        zone,
                        share,
                        shell[zone],
                        crystal[zone],
                        thread[zone]);
                expect(
                        helper,
                        share >= MIN_OPEN[zone],
                        "zone %s of layer 5 is %.3f open, under %.3f",
                        zone,
                        share,
                        MIN_OPEN[zone]);
            }
            expect(helper, shell[0] > 0 && crystal[0] > 0, "the Geode Fields hold no geode in the sample");
            expect(helper, crystal[1] > 0, "the Singing Halls hold no spire in the sample");
            expect(helper, thread[2] > 0, "the Switchboard holds no thread in the sample");
            expect(helper, thread[1] > 0, "no thread of the Switchboard shows from the Singing Halls");
            helper.succeed();
        });
    }

    /** {@code isGrown} compares with one state, so a second property on the crystal would make it miss the others. */
    @GameTest
    public void isGrownKnowsEveryStateOfTheCrystal(GameTestHelper helper) {
        for (BlockState state : LayerBlocks.LATTICE_CRYSTAL.getStateDefinition().getPossibleStates()) {
            boolean grown = state.getValue(LatticeCrystalBlock.GROWN);
            expect(helper, LatticeCrystalBlock.isGrown(state) == grown, "%s: isGrown says %s", state, !grown);
        }
        helper.succeed();
    }

    /**
     * The Singing Halls have room for #929's arena: in the clearing of a cell of chunks, where no spire grows, a box
     * with nothing solid in it.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aClearingHasRoomForAnArena(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkPos corner = ChunkPos.rangeClosed(new ChunkPos(CELL, CELL), new ChunkPos(CELL + 5, CELL + 5))
                .filter(chunk -> CrystalSpireFeature.clearing(level.getSeed(), chunk))
                .min(Comparator.comparingInt(chunk -> chunk.x() + chunk.z()))
                .orElseThrow();
        FarChunks.whenBlocksLoaded(
                helper, FarChunks.rect(level, corner.x(), corner.z(), corner.x() + 1, corner.z() + 1), () -> {
                    Zones.Span halls = Zones.span(TestLayers.band(level, LAYER), 1);
                    // For each row of each column, how many open rows end there.
                    int side = 32;
                    int[][] run = new int[side][side];
                    int widest = 0;
                    for (int y = halls.low(); y <= halls.high(); y++) {
                        int[][] square = new int[side][side];
                        for (int x = 0; x < side; x++) {
                            for (int z = 0; z < side; z++) {
                                BlockPos pos = new BlockPos(corner.getMinBlockX() + x, y, corner.getMinBlockZ() + z);
                                boolean open = state(level, pos)
                                        .getCollisionShape(level, pos)
                                        .isEmpty();
                                run[x][z] = open ? run[x][z] + 1 : 0;
                                if (run[x][z] >= ARENA_ROWS) {
                                    int around = x == 0 || z == 0
                                            ? 0
                                            : Math.min(
                                                    square[x - 1][z - 1], Math.min(square[x - 1][z], square[x][z - 1]));
                                    square[x][z] = around + 1;
                                    widest = Math.max(widest, square[x][z]);
                                }
                            }
                        }
                    }
                    LOGGER.info("[lattice] the clearing at {} is {} blocks wide, {} high", corner, widest, ARENA_ROWS);
                    expect(helper, widest >= ARENA, "the clearing at %s is only %s blocks wide", corner, widest);
                    helper.succeed();
                });
    }

    /** The low corner chunk of the cell of chunks whose clearing is read. */
    private static final int CELL = 66;

    /**
     * A pod can go down through the whole band, and wherever it can stand, a geode and a well's foot included, it can
     * get to the Singing Halls with a stock drill: it only climbs where the way is open already, and never needs to
     * break Company Rock. A pod that drilled its way in has its own bore to climb besides.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void aPodCrossesTheBandAndNothingTrapsIt(GameTestHelper helper) {
        whenLoaded(helper, () -> {
            ServerLevel level = helper.getLevel();
            LayerChain.Band band = TestLayers.band(level, LAYER);
            Cells cells = new Cells(level);
            Zones.Span hall = Zones.span(band, 1);
            BitSet goals = new BitSet();
            int middle = (hall.low() + hall.high()) / 2 - cells.low;
            for (int x = 0; x < SIDE; x++) {
                for (int z = 0; z < SIDE; z++) {
                    if (cells.fits(x, middle, z, POD, POD)) {
                        goals.set(Cells.index(x, middle, z));
                    }
                }
            }
            BitSet reaching = cells.reaching(goals);
            int stands = 0;
            List<String> trapped = new ArrayList<>();
            int[] trappedIn = new int[3];
            boolean fromTheBreach = false;
            // The cells at the sample's sides may have their way out through a chunk that is not in it.
            for (int x = 8; x < SIDE - 8 - POD; x++) {
                for (int z = 8; z < SIDE - 8 - POD; z++) {
                    fromTheBreach |= reaching.get(Cells.index(x, cells.rows - POD, z));
                    for (int y = 0; y < cells.rows - POD; y++) {
                        if (!cells.fits(x, y, z, POD, POD)) {
                            continue;
                        }
                        stands++;
                        if (!reaching.get(Cells.index(x, y, z))) {
                            trappedIn[Zones.index(band, cells.low + y)]++;
                            trapped.add(new BlockPos(LOW + x, cells.low + y, LOW + z).toShortString());
                        }
                    }
                }
            }
            LOGGER.info("[lattice] {} places for a pod, {} with no way to the halls", stands, trappedIn);
            expect(helper, fromTheBreach, "no way down from the breach to the halls in the sample");
            expect(
                    helper,
                    trapped.isEmpty(),
                    "a pod is trapped in %s of %s places, the first: %s",
                    trapped.size(),
                    stands,
                    trapped.subList(0, Math.min(5, trapped.size())));
            helper.succeed();
        });
    }

    /**
     * No lava, gas or Company Rock stands on a face of the open space, so none runs down a well or hides the crystal.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void noHazardStandsOnAFace(GameTestHelper helper) {
        whenLoaded(helper, () -> {
            ServerLevel level = helper.getLevel();
            LayerChain.Band band = TestLayers.band(level, LAYER);
            int hazards = 0;
            for (BlockPos pos : sample(band)) {
                BlockState state = state(level, pos);
                if (state.getFluidState().isEmpty()
                        && !state.is(HazardBlocks.UNDIGGABLE)
                        && !state.is(HazardBlocks.GAS_POCKET)) {
                    continue;
                }
                hazards++;
                for (Direction side : Direction.values()) {
                    BlockPos next = pos.relative(side);
                    boolean inside = next.getX() >= LOW
                            && next.getX() < LOW + SIDE
                            && next.getZ() >= LOW
                            && next.getZ() < LOW + SIDE
                            && next.getY() >= band.minY()
                            && next.getY() <= band.maxY();
                    // A crate cave is cut later and seals only what flows.
                    expect(
                            helper,
                            !inside
                                    || !state(level, next).isAir()
                                    || (state.is(HazardBlocks.UNDIGGABLE) && crateBy(level, next)),
                            "%s at %s is on a face of the open space",
                            state,
                            pos.toShortString());
                }
            }
            expect(helper, hazards > 0, "the sample of layer 5 holds no hazard: the check saw nothing");
            helper.succeed();
        });
    }

    /** Whether a deep crate stands within a crate cave's reach of {@code pos}. */
    private static boolean crateBy(ServerLevel level, BlockPos pos) {
        for (BlockPos near : BlockPos.betweenClosed(pos.offset(-5, -3, -5), pos.offset(5, 3, 5))) {
            if (state(level, near).is(LayerBlocks.CAVE_CRATE)) {
                return true;
            }
        }
        return false;
    }

    /** The biome tag the layer's creatures will key on (#928, #929) holds its three zones and nothing else shipped. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theZonesAreTheLatticeBiomes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        LayerChain.Band band = TestLayers.band(level, LAYER);
        Set<String> zones = new TreeSet<>();
        for (int zone = 0; zone < Zones.count(LAYER); zone++) {
            zones.add(Zones.of(
                            LAYER,
                            band.minY(),
                            band.height(),
                            Zones.span(band, zone).low())
                    .orElseThrow()
                    .id()
                    .toString());
        }
        Set<String> tagged = new TreeSet<>();
        for (var biome : level.registryAccess().lookupOrThrow(Registries.BIOME).getTagOrEmpty(LATTICE)) {
            Identifier id = biome.unwrapKey().orElseThrow().identifier();
            if (id.getNamespace().equals(DeepCharter.MOD_ID)) {
                tagged.add(id.toString());
            }
        }
        expect(helper, zones.size() == 3, "layer 5 has %s zones, not three", zones);
        expect(helper, tagged.equals(zones), "the lattice tag holds %s, the zones are %s", tagged, zones);
        helper.succeed();
    }

    /**
     * The crystal's light shows a crew the hall and protects nobody: a person on foot in it draws what comes to the
     * dark, though the light there would keep it off in any layer above, and so does one who carries the crystal. What
     * a crew brings does protect them: a torch in the hand, a light tower, and light brighter than the crystal's.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theCrystalsLightProtectsNobody(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        FarChunks.Deadline deadline = FarChunks.deadline();
        @Nullable BlockPos[] lit = {null};
        @Nullable MockPlayer[] crew = {null};
        whenLoaded(helper, () -> {
            BlockPos pos = crystalLitPlace(helper);
            MockPlayer person = MockPlayers.join(helper, "lattice-lit");
            person.player().setGameMode(GameType.SURVIVAL);
            person.teleportTo(level, Vec3.atBottomCenterOf(pos), 0f, 0f);
            String where = pos.toShortString();
            expect(helper, FootGrips.draws(person.player()), "a person in crystal light at %s draws nothing", where);
            for (Block crystal :
                    List.of(LayerBlocks.LATTICE_CRYSTAL, LayerBlocks.CRYSTAL_CLUSTER, LayerBlocks.CRYSTAL_THREAD)) {
                hold(person, crystal);
                expect(helper, FootGrips.draws(person.player()), "a person who carries %s draws nothing", crystal);
            }
            hold(person, Blocks.TORCH);
            expect(helper, !FootGrips.draws(person.player()), "a person who carries a torch draws");
            hold(person, Blocks.AIR);
            DrawSources.lightTower(
                    level, pos.below(), level.getBlockState(pos.below()).getBlock(), Vec3.atCenterOf(pos), 24);
            expect(helper, !FootGrips.draws(person.player()), "a person in a light tower's light draws");
            DrawSources.darkTower(level, pos.below());
            expect(helper, FootGrips.draws(person.player()), "a person draws nothing with the tower dark");
            level.setBlock(pos.above(2), Blocks.LIGHT.defaultBlockState(), Block.UPDATE_ALL);
            lit[0] = pos;
            crew[0] = person;
        });
        TestTicks.each(helper, () -> {
            BlockPos pos = lit[0];
            MockPlayer person = crew[0];
            if (pos == null || person == null) {
                return;
            }
            int light = level.getBrightness(LightLayer.BLOCK, pos);
            boolean bright = light > LayerTuning.DEFAULT.crystalLight();
            deadline.await(
                    helper,
                    level,
                    bright,
                    () -> "the lamp's light did not reach " + pos.toShortString() + ": " + light);
            if (bright) {
                expect(helper, !FootGrips.draws(person.player()), "a person in light %s draws", light);
                level.setBlock(pos.above(2), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                helper.succeed();
            }
        });
    }

    /** An open place of the halls, three high, that crystal lights enough to count as lit in a layer above. */
    private static BlockPos crystalLitPlace(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Zones.Span halls = Zones.span(TestLayers.band(level, LAYER), 1);
        for (BlockPos pos : BlockPos.betweenClosed(
                new BlockPos(LOW + 8, halls.low(), LOW + 8),
                new BlockPos(LOW + SIDE - 9, halls.high() - 2, LOW + SIDE - 9))) {
            // light-wait-ok: the light of a generated chunk is whole when the chunk is
            if (level.getBrightness(LightLayer.BLOCK, pos) >= CRYSTAL_LIT
                    && state(level, pos).isAir()
                    && state(level, pos.above()).isAir()
                    && state(level, pos.above(2)).isAir()) {
                return pos.immutable();
            }
        }
        throw failure(helper, "no open place of the halls in the sample is lit by crystal");
    }

    private static void hold(MockPlayer person, Block block) {
        person.player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(block));
    }

    /**
     * A pod's instruments read every built layer, the last one included: the altimeter gives its depth, the scanner
     * tells its rock from its ore, the map keeps both, and a trip by pad costs more the deeper the plate is. The light
     * tower is in {@link #theCrystalsLightProtectsNobody}, and a hall on the last floor in {@code BadgerOutpostTest}.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = MAX_TICKS)
    public void theInstrumentsReadEveryBuiltLayer(GameTestHelper helper) {
        // The map keeps nothing of ground that is not loaded.
        whenLoaded(helper, () -> readEveryBuiltLayer(helper));
    }

    private static void readEveryBuiltLayer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ExploredProbe map = ExploredProbe.empty(level);
        long fare = 0;
        for (int layer = 1; layer <= CampaignBands.lastLayer(); layer++) {
            CampaignBands.Band band = CampaignBands.layer(layer);
            BlockPos pod = new BlockPos(LOW, band.minY() + band.height() / 2, LOW);
            int depth = Depth.of(level, pod.getY());
            expect(
                    helper,
                    depth == LayerTuning.DEFAULT.seaLevel() - pod.getY(),
                    "the altimeter reads %s in the middle of layer %s",
                    depth,
                    layer);
            BlockState rock = LayerBlocks.layerGround(layer).defaultBlockState();
            BlockState ore = ((OreBlock) OreBlocks.of(layer == LAYER ? OreType.RUBY : OreType.IRONIUM)).in(rock);
            BlockPos inWall = pod.offset(2, -1, 0);
            GridBlocks blocks = new GridBlocks().set(inWall, ore).set(inWall.above(), rock);
            map.remember(
                    ScanSlice.scan(blocks, pod, Direction.EAST, 3, Chassis.MOLE, Set.of(), ScanSlice.FindReach.NONE),
                    Set.of(),
                    layer);
            expect(
                    helper,
                    map.at(inWall).equals(Optional.of(new Reading(Reading.Kind.ORE, ore))),
                    "the map has %s for %s in layer %s",
                    map.at(inWall),
                    ore,
                    layer);
            expect(
                    helper,
                    map.at(inWall.above()).equals(Optional.of(new Reading(Reading.Kind.ROCK, rock))),
                    "the map has %s for %s in layer %s",
                    map.at(inWall.above()),
                    rock,
                    layer);
            long next = PadFare.of(depth, PadFare.pod(3, 1)).dollars();
            expect(helper, next > fare, "a pad trip from layer %s costs $%s, from above it $%s", layer, next, fare);
            fare = next;
        }
        helper.succeed();
    }

    /** Block light that only a place beside crystal has, and more than counts as lit in the layers above. */
    private static final int CRYSTAL_LIT = 7;

    /**
     * The way home from the layer's floor is on the gauge before a crew needs it: a stock Badger with as much
     * Lawrencium as it can lift climbs all of it on less than one tank, and an overloaded one has no mark at all.
     */
    @GameTest
    public void aStockBadgerHasAMarkForTheClimbFromTheFloor(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        double floor = 63 - CampaignBands.LAYER_5.minY();
        PodEntity pod = TestEntities.create(PodRegistry.BADGER, level);
        double tank = PodStats.of(pod).tankLitres();
        while (PodLoad.of(pod).load() <= PodLoad.of(pod).climbLimit()) {
            double litres = ReturnGauge.litresToClimb(pod, floor).orElse(Double.MAX_VALUE);
            expect(
                    helper,
                    litres < tank,
                    "a stock Badger with load %s needs %s L of %s for the climb from layer 5's floor",
                    PodLoad.of(pod).load(),
                    litres,
                    tank);
            pod.cargo().tryAdd(pod, HoldReason.MINED, OreRegistry.stack(OreType.LAWRENCIUM));
        }
        expect(
                helper,
                ReturnGauge.litresToClimb(pod, floor).isEmpty(),
                "a Badger too heavy to climb has a mark for the climb");
        helper.succeed();
    }

    private static Iterable<BlockPos> sample(LayerChain.Band band) {
        return BlockPos.betweenClosed(
                new BlockPos(LOW, band.minY(), LOW), new BlockPos(LOW + SIDE - 1, band.maxY(), LOW + SIDE - 1));
    }

    private static void whenLoaded(GameTestHelper helper, Runnable body) {
        int last = SAMPLE_CHUNK + SIDE / 16;
        FarChunks.whenBlocksLoaded(
                helper, FarChunks.rect(helper.getLevel(), SAMPLE_CHUNK - 1, SAMPLE_CHUNK - 1, last, last), body);
    }

    private static BlockState state(ServerLevel level, BlockPos pos) {
        // sync-load: every caller waited with whenLoaded
        return level.getChunk(pos).getBlockState(pos);
    }
}
