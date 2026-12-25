package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.colony.ColonyBuilder;
import io.github.pkeppeler.deepcharter.colony.ColonyEdge;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.colony.CrashSite;
import io.github.pkeppeler.deepcharter.colony.CrashSiteData;
import io.github.pkeppeler.deepcharter.colony.CrashSitePlan;
import io.github.pkeppeler.deepcharter.surface.LanderBlocks;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.surface.SurfaceTuning;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntBinaryOperator;
import java.util.function.IntConsumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for the crashed supply lander and the derrick mast (#471): a new world has a place for them on every
 * seed read, clear of the road, the pad and the view of the town; they stand whole on level ground, either way round;
 * they break into salvage only, more of it than a patch of crates and less than a player's lot; and nothing of them is
 * left hanging. {@code HaulRoadSalvageTest} keeps a lot's crates out of them.
 */
public class CrashedLanderTest {
    private static final Logger LOGGER = LoggerFactory.getLogger("deepcharter-crashed-lander");
    private static final String SAMPLE = "deepcharter:campaign_sample";
    private static final int SEEDS = 12;

    /** The Haul Road's middle row, from the pad's centre (tools/colony/road.py). */
    private static final int ROAD = -6;

    /** The least of the road that has it in sight in any world: a few seconds' walk. */
    private static final int LEAST_SEEN = 15;

    /** Where the test builds them, in the sample world: the foot of each, with room for either way round. */
    private static final int SITE_X = 172_080;

    private static final int SOUTHERN_Z = 171_032;
    private static final int NORTHERN_Z = 171_096;
    private static final int GROUND = 70;

    /** The stair's post, between the two, a chunk's edge under the stair's middle. */
    private static final int STAIR_X = 172_068;

    private static final int STAIR_Z = 171_070;

    /** Enough that a mean over the whole hull, of chances under one in a hundred, is within an item or so. */
    private static final int ROLLS = 20_000;

    /** Within this many ticks of its last support going, all of it is down. */
    private static final int FALL_TICKS = 40;

    /** The mast lies farther west of the lander's foot than this, and its salvage where it was. */
    private static final int LANDER_WEST = 14;

    /** A walker sees it from this far: the night's haze closes at 150 blocks. */
    private static final double SIGHT = 110;

    /** The most the ground under it may lie off its level: a bank covers 12, a step or two more is a ledge. */
    private static final int MOST_OFF = 14;

    /** In sight for this many blocks of the road, about ten seconds' walk, counts as seen. */
    private static final int SEEN_FOR = 40;

    /** What a salvage crate holds, and so all a wreck may give. */
    private static final Set<String> SALVAGE = Set.of(
            "deepcharter:salvage_timber",
            "minecraft:stick",
            "minecraft:redstone",
            "deepcharter:salvage_cloth",
            "deepcharter:scrap_iron",
            "deepcharter:scrap_copper",
            "deepcharter:company_ration",
            "deepcharter:wax_cylinder");

    static CrashSitePlan plan(GameTestHelper helper) {
        return ColonyLayout.read(helper.getLevel().getServer()).crashSite().orElseThrow();
    }

    /** Every block of the wreck where {@code site} puts it, its cut ground and air too, worked out from the files. */
    static Map<BlockPos, BlockState> blocks(GameTestHelper helper, CrashSitePlan plan, CrashSite site) {
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        int side = site.mirrored() ? -1 : 1;
        for (ColonyLayout.Piece piece : plan.pieces()) {
            StructureTemplate template = helper.getLevel()
                    .getServer()
                    .getStructureTemplateManager()
                    .get(piece.structure())
                    .orElseThrow();
            for (Block block : BuiltInRegistries.BLOCK) {
                for (StructureBlockInfo info :
                        template.filterBlocks(BlockPos.ZERO, new StructurePlaceSettings(), block, false)) {
                    BlockPos at = info.pos().offset(piece.offset());
                    blocks.put(
                            site.foot().offset(at.getX(), at.getY(), at.getZ() * side),
                            site.mirrored() ? info.state().mirror(Mirror.LEFT_RIGHT) : info.state());
                }
            }
        }
        return blocks;
    }

    static boolean ofTheWreck(BlockState state) {
        return LanderBlocks.is(state) || state.is(SurfaceBlocks.SALVAGE_CRATE);
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = SEEDS + 10)
    public void everySeedHasAPlaceInTheYardClearOfTheRoadThePadAndTheTown(GameTestHelper helper) {
        int[] seenWell = {0};
        forEachSeed(helper, SEEDS, seed -> {
            Land land = Land.of(helper.getLevel(), seed, Optional.empty());
            CrashSite site = placedClear(helper, land, seed);
            int stretch = seenFrom(site, land.centre(), land.ground());
            LOGGER.info(
                    "[crashed-lander] seed {}: {} from the pad, {} blocks of road have it in sight, its ground up to {} off its level",
                    seed,
                    site.foot().subtract(land.centre()),
                    stretch,
                    mostOff(land, site));
            expect(helper, stretch >= LEAST_SEEN, "seed %s: only %s blocks of road have it in sight", seed, stretch);
            seenWell[0] += stretch >= SEEN_FOR ? 1 : 0;
        });
        helper.runAfterDelay(SEEDS + 1, () -> {
            expect(helper, seenWell[0] >= SEEDS / 2, "only %s of %s seeds show it for long", seenWell[0], SEEDS);
            helper.succeed();
        });
    }

    /** A seed a tick: each takes about a second, which every test of the batch would wait for at once. */
    private static void forEachSeed(GameTestHelper helper, int seeds, IntConsumer body) {
        for (int i = 0; i < seeds; i++) {
            int seed = i;
            helper.runAfterDelay(1 + seed, () -> body.accept(seed));
        }
    }

    /** The widest margin a pad is graded, on every side at once, still leaves it a place, in sight or not. */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = SEEDS + 10)
    public void theWidestMarginStillLeavesItAPlaceClearOfTheMargin(GameTestHelper helper) {
        ColonyEdge.Side side =
                new ColonyEdge.Side(ColonyTuning.DEFAULT.edgeMarginCap(), ColonyTuning.DEFAULT.edgeWobble());
        Optional<ColonyEdge.Margins> widest = Optional.of(new ColonyEdge.Margins(side, side, side, side));
        forEachSeed(helper, SEEDS / 2, seed -> placedClear(helper, Land.of(helper.getLevel(), seed, widest), seed));
        helper.runAfterDelay(SEEDS / 2 + 1, helper::succeed);
    }

    /**
     * A seed's land with its pad's margins graded, as the builder leaves it.
     *
     * @param graded the pad and its margins
     * @param ground the height of the ground at a column
     */
    private record Land(BlockPos centre, BoundingBox graded, IntBinaryOperator ground) {
        /** The generator is read this many blocks apart where it is graded, which takes a height for every column. */
        private static final int COARSE = 6;

        /** @param wanted the margins, or empty for those the pad would get there */
        static Land of(ServerLevel level, int seed, Optional<ColonyEdge.Margins> wanted) {
            NoiseBasedChunkGenerator generator =
                    (NoiseBasedChunkGenerator) level.getChunkSource().getGenerator();
            RandomState random = RandomState.create(
                    level.registryAccess().lookupOrThrow(Registries.NOISE),
                    seed * 7919L,
                    generator.generatorSettings().value());
            Map<Long, Integer> read = new HashMap<>();
            IntBinaryOperator natural = (x, z) -> read.computeIfAbsent(
                    BlockPos.asLong(x, 0, z),
                    key -> generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random) - 1);
            // The pad is a few chunks off the origin when the spawn is.
            BlockPos flat = new BlockPos(seed % 3 * 16 - 16, 0, seed % 4 * 16 - 24);
            BlockPos centre = flat.atY(natural.applyAsInt(flat.getX(), flat.getZ()));
            int pad = ColonyTuning.DEFAULT.padSize();
            int minX = centre.getX() - pad / 2;
            int minZ = centre.getZ() - pad / 2;
            IntBinaryOperator coarse = (x, z) -> between(natural, x, z);
            ColonyEdge.Margins margins = wanted.orElseGet(
                    () -> ColonyEdge.margins(centre.getY(), minX, minZ, minX + pad - 1, minZ + pad - 1, coarse));
            int west = minX - margins.west().width();
            int north = minZ - margins.north().width();
            int[][] before = new int[margins.sizeX()][margins.sizeZ()];
            for (int i = 0; i < margins.sizeX(); i++) {
                for (int j = 0; j < margins.sizeZ(); j++) {
                    before[i][j] = coarse.applyAsInt(west + i, north + j);
                }
            }
            int[][] slope = ColonyEdge.heights(before, margins, west, north, centre.getY());
            BoundingBox graded =
                    new BoundingBox(west, 0, north, west + margins.sizeX() - 1, 0, north + margins.sizeZ() - 1);
            return new Land(
                    centre,
                    graded,
                    (x, z) -> graded.intersects(x, z, x, z) ? slope[x - west][z - north] : natural.applyAsInt(x, z));
        }

        /** The height at a column, evenly between the four round it that are read. */
        private static int between(IntBinaryOperator natural, int x, int z) {
            int west = Math.floorDiv(x, COARSE) * COARSE;
            int north = Math.floorDiv(z, COARSE) * COARSE;
            double east = (x - west) / (double) COARSE;
            double south = (z - north) / (double) COARSE;
            double near =
                    natural.applyAsInt(west, north) * (1 - east) + natural.applyAsInt(west + COARSE, north) * east;
            double far = natural.applyAsInt(west, north + COARSE) * (1 - east)
                    + natural.applyAsInt(west + COARSE, north + COARSE) * east;
            return (int) Math.round(near * (1 - south) + far * south);
        }
    }

    /** The place chosen on {@code land}, which has to be in the yard, clear of the town's view, and off the margin. */
    private static CrashSite placedClear(GameTestHelper helper, Land land, int seed) {
        CrashSitePlan plan = plan(helper);
        BlockPos centre = land.centre();
        Optional<CrashSite> chosen =
                CrashSite.choose(plan, Level.OVERWORLD, centre, land.graded(), centre.getZ() + ROAD, land.ground());
        expect(helper, chosen.isPresent(), "seed %s has no place for the lander", seed);
        CrashSite site = chosen.orElseThrow();
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        for (BlockPos pos : blocks(helper, plan, site).keySet()) {
            double fromOrigin = Math.hypot(pos.getX(), pos.getZ());
            int fromTown = Math.abs(pos.getZ() - centre.getZ());
            expect(
                    helper,
                    fromOrigin >= SurfaceTuning.DEFAULT.yardInner() - 1
                            && fromOrigin <= SurfaceTuning.DEFAULT.yardOuter() + 1,
                    "seed %s: %s is %.1f blocks out, off the yard's ring",
                    seed,
                    pos,
                    fromOrigin);
            // Every sight line from the road, inside the pad's rows, to the town, inside them too, stays in them.
            expect(helper, fromTown > half, "seed %s: %s stands between the road and the town", seed, pos);
            expect(helper, site.covers(pos), "seed %s: %s is outside the ground the site covers", seed, pos);
        }
        int y = site.foot().getY();
        int bank = ColonyTuning.DEFAULT.haulRoadBank();
        for (BoundingBox area : site.areas()) {
            for (int x = area.minX() - bank; x <= area.maxX() + bank; x++) {
                for (int z = area.minZ() - bank; z <= area.maxZ() + bank; z++) {
                    if (land.graded().intersects(x, z, x, z)) {
                        int apart = apart(site.areas(), x, z);
                        int off = Math.abs(land.ground().applyAsInt(x, z) - y);
                        expect(helper, apart > 0, "seed %s: it levels the margin at %s, %s", seed, x, z);
                        expect(helper, off <= apart, "seed %s: its bank cuts the margin at %s, %s", seed, x, z);
                    }
                }
            }
        }
        int off = mostOff(land, site);
        expect(helper, off <= MOST_OFF, "seed %s: its ground is up to %s off its level", seed, off);
        return site;
    }

    /** How far the ground the site levels lies above or below its level, at most. */
    private static int mostOff(Land land, CrashSite site) {
        int most = 0;
        for (BoundingBox area : site.areas()) {
            for (int x = area.minX(); x <= area.maxX(); x += 5) {
                for (int z = area.minZ(); z <= area.maxZ(); z += 5) {
                    most = Math.max(
                            most,
                            Math.abs(
                                    land.ground().applyAsInt(x, z) - site.foot().getY()));
                }
            }
        }
        return most;
    }

    /** How many columns off the nearest of {@code areas} a column is, along the longer side: 0 in one. */
    private static int apart(List<BoundingBox> areas, int x, int z) {
        return areas.stream()
                .mapToInt(area -> Math.max(
                        Math.max(area.minX() - x, x - area.maxX()), Math.max(area.minZ() - z, z - area.maxZ())))
                .map(apart -> Math.max(apart, 0))
                .min()
                .orElseThrow();
    }

    /**
     * How many blocks of the road, from its walker's eyes, have the lander's windows in sight within {@link #SIGHT}
     * blocks, read block by block along each line. The road's cut and banks are as the builder makes them.
     */
    private static int seenFrom(CrashSite site, BlockPos centre, IntBinaryOperator ground) {
        Vec3 windows = Vec3.atBottomCenterOf(site.foot().offset(6, 13, 0));
        int bank = ColonyTuning.DEFAULT.haulRoadBank();
        int seen = 0;
        for (int west = 45; west <= 300; west += 5) {
            Vec3 eye = new Vec3(centre.getX() - west + 0.5, centre.getY() + 2.62, centre.getZ() + ROAD + 0.5);
            double far = eye.distanceTo(windows);
            boolean clear = far <= SIGHT;
            for (double at = 1; clear && at < far - 8; at++) {
                Vec3 point = eye.lerp(windows, at / far);
                int apart = (int) Math.abs(point.z - eye.z) - 5;
                int land = ground.applyAsInt((int) Math.floor(point.x), (int) Math.floor(point.z));
                int cut = apart <= bank ? Math.min(land, centre.getY() + Math.max(apart, 0)) : land;
                clear = point.y > cut + 1;
            }
            seen += clear ? 5 : 0;
        }
        return seen;
    }

    @GameTest
    public void aWholeWreckGivesMoreThanAPatchOfCratesAndLessThanALotAndOnlySalvage(GameTestHelper helper) {
        CrashSitePlan plan = plan(helper);
        Map<String, Double> whole = new TreeMap<>();
        Map<Block, Integer> counts = new HashMap<>();
        blocks(helper, plan, CrashSite.at(plan, Level.OVERWORLD, BlockPos.ZERO, 1)).values().stream()
                .filter(CrashedLanderTest::ofTheWreck)
                .forEach(state -> counts.merge(state.getBlock(), 1, Integer::sum));
        counts.forEach((block, count) ->
                mean(helper, block).forEach((item, mean) -> whole.merge(item, mean * count, Double::sum)));
        Map<String, Double> crate = mean(helper, SurfaceBlocks.SALVAGE_CRATE);
        LOGGER.info("[crashed-lander] a whole wreck gives {}; a crate gives {}", whole, crate);
        expect(helper, SALVAGE.containsAll(whole.keySet()), "it gives %s, more than salvage", whole.keySet());
        for (String metal : List.of("deepcharter:scrap_iron", "deepcharter:scrap_copper")) {
            double inCrates = whole.getOrDefault(metal, 0.0) / crate.getOrDefault(metal, 0.0);
            expect(
                    helper,
                    inCrates > SurfaceTuning.DEFAULT.lotPatchCrates() && inCrates < SurfaceTuning.DEFAULT.lotCrates(),
                    "a whole wreck gives %s crates' worth of %s",
                    inCrates,
                    metal);
        }
        helper.succeed();
    }

    /** The mean of each item {@code block} drops, by id, from its real loot table; its state changes nothing here. */
    private static Map<String, Double> mean(GameTestHelper helper, Block block) {
        Map<String, Double> mean = new TreeMap<>();
        BlockPos at = helper.absolutePos(BlockPos.ZERO);
        for (int roll = 0; roll < ROLLS; roll++) {
            for (ItemStack drop : Block.getDrops(block.defaultBlockState(), helper.getLevel(), at, null)) {
                // A count of 0 rolls an empty stack.
                if (drop.isEmpty()) {
                    continue;
                }
                mean.merge(id(drop), drop.getCount() / (double) ROLLS, Double::sum);
            }
        }
        return mean;
    }

    private static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 250)
    public void southOfTheRoadItStandsWholeAndNothingIsLeftHangingWhenItsFootingGoes(GameTestHelper helper) {
        standsAndFalls(helper, SOUTHERN_Z, 1);
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 250)
    public void northOfTheRoadItStandsWholeAndNothingIsLeftHangingWhenItsFootingGoes(GameTestHelper helper) {
        standsAndFalls(helper, NORTHERN_Z, -1);
    }

    private static void standsAndFalls(GameTestHelper helper, int z, int side) {
        ServerLevel level = helper.getLevel();
        CrashSitePlan plan = plan(helper);
        CrashSite site = CrashSite.at(plan, level.dimension(), new BlockPos(SITE_X, GROUND, z), side);
        BoundingBox box = BoundingBox.encapsulatingBoxes(site.areas()).orElseThrow();
        List<BlockPos> chunks = new ArrayList<>();
        int bank = ColonyTuning.DEFAULT.haulRoadBank() + 1;
        for (int x = (box.minX() - bank) >> 4; x <= (box.maxX() + bank) >> 4; x++) {
            for (int chunkZ = (box.minZ() - bank) >> 4; chunkZ <= (box.maxZ() + bank) >> 4; chunkZ++) {
                chunks.add(new BlockPos(x << 4, GROUND, chunkZ << 4));
            }
        }
        MockPlayer mock = MockPlayers.join(helper, "wrecker");
        FarChunks.awaitAllEntityTicking(helper, level, chunks, () -> {
            ColonyBuilder.crash(level, site.foot().east(1000), plan, site);
            Map<BlockPos, BlockState> blocks = blocks(helper, plan, site);
            List<BlockPos> wrong = blocks.entrySet().stream()
                    .filter(entry -> !level.getBlockState(entry.getKey()).equals(entry.getValue()))
                    .map(Map.Entry::getKey)
                    .toList();
            expect(helper, wrong.isEmpty(), "%s blocks are not as the files say, such as %s", wrong.size(), wrong);
            List<BlockPos> wreck = blocks.entrySet().stream()
                    .filter(entry -> ofTheWreck(entry.getValue()))
                    .map(Map.Entry::getKey)
                    .toList();
            AABB around = AABB.encapsulatingFullBlocks(
                            new BlockPos(box.minX(), GROUND - 8, box.minZ()),
                            new BlockPos(box.maxX(), GROUND + 40, box.maxZ()))
                    .inflate(4);
            Set<ItemEntity> byHand = new HashSet<>();
            mock.player().setGameMode(GameType.SURVIVAL);
            mock.teleportTo(level, Vec3.atBottomCenterOf(site.foot().above(30)), 0, 0);
            CrashSiteData chosen = CrashSiteData.TYPE.constructor().get();
            chosen.choose(site);
            // The site is the world's for this tick only, so what the cuts let go of is settled in it.
            WorldData.with(level.getServer(), CrashSiteData.TYPE, chosen, () -> {
                // Everything that stands on the ground goes, by hand, the panels round it with it.
                for (BlockPos pos : wreck) {
                    if (standing(level, pos)) {
                        mock.player().gameMode.destroyBlock(pos);
                    }
                }
                // What the hand took lies where it was: only what falls from here on is asked where it landed.
                byHand.addAll(level.getEntitiesOfClass(ItemEntity.class, around));
                LanderBlocks.settle(level.getServer());
            });
            int[] staged = {0};
            helper.runAfterDelay(FALL_TICKS / 4, () -> {
                List<BlockPos> left = wreck.stream()
                        .filter(pos -> ofTheWreck(level.getBlockState(pos)))
                        .toList();
                int highest = left.stream().mapToInt(BlockPos::getY).max().orElse(0);
                staged[0] = left.size();
                expect(helper, highest > GROUND + 10, "a third of the way down, its top is at %s", highest);
                expect(helper, highest < GROUND + 24, "a third of the way down, its top still stands at %s", highest);
            });
            helper.runAfterDelay(FALL_TICKS, () -> {
                expect(helper, staged[0] > 0, "it was gone at once");
                List<BlockPos> hanging = wreck.stream()
                        .filter(pos -> ofTheWreck(level.getBlockState(pos)))
                        .toList();
                List<ItemEntity> drops = level.getEntitiesOfClass(ItemEntity.class, around);
                Set<String> odd = new TreeSet<>();
                drops.stream()
                        .map(drop -> id(drop.getItem()))
                        .filter(id -> !SALVAGE.contains(id))
                        .forEach(odd::add);
                int dropped = drops.size();
                List<BlockPos> astray = drops.stream()
                        .filter(drop -> !byHand.contains(drop))
                        .map(ItemEntity::blockPosition)
                        .filter(at -> at.getX() > site.foot().getX() - LANDER_WEST)
                        .filter(at -> site.heaps().stream()
                                .noneMatch(heap -> Math.abs(heap.getX() - at.getX()) <= 1
                                        && Math.abs(heap.getZ() - at.getZ()) <= 1))
                        .toList();
                BlockState light = level.getBlockState(site.light());
                level.setBlockAndUpdate(site.light(), Blocks.AIR.defaultBlockState());
                drops.forEach(ItemEntity::discard);
                expect(helper, hanging.isEmpty(), "%s blocks were left hanging, such as %s", hanging.size(), hanging);
                expect(helper, dropped > 0, "the wreck dropped nothing");
                expect(helper, odd.isEmpty(), "the wreck dropped %s", odd);
                // A plate or a leg that came off by itself leaves its share where it was, now and then.
                expect(
                        helper,
                        astray.size() * 8 < dropped - byHand.size(),
                        "of %s pieces, the hull's salvage lies off its heaps at %s",
                        dropped - byHand.size(),
                        astray);
                expect(helper, light.getLightEmission() > 10, "no lamp burns by the heaps, but %s", light);
                helper.succeed();
            });
        });
    }

    private static boolean standing(ServerLevel level, BlockPos pos) {
        BlockState under = level.getBlockState(pos.below());
        return ofTheWreck(level.getBlockState(pos))
                && !ofTheWreck(under)
                && under.isFaceSturdy(level, pos.below(), Direction.UP);
    }

    /**
     * What is coming down is saved with its chunk, so a stop or an unload half way leaves nothing hanging: a stair of
     * struts down from a post, its far end in another chunk, which nothing but the fall has touched.
     */
    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void aFallHalfWayIsSavedWithItsChunk(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos post = new BlockPos(STAIR_X, GROUND + 30, STAIR_Z);
        List<BlockPos> stair = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            stair.add(post.offset(i, 1 - i, 0));
        }
        BlockPos end = stair.getLast();
        MockPlayer mock = MockPlayers.join(helper, "stopper");
        FarChunks.awaitAllEntityTicking(helper, level, List.of(post, end), () -> {
            level.setBlockAndUpdate(post, SurfaceBlocks.REGOLITH_ROCK.defaultBlockState());
            stair.forEach(pos -> level.setBlockAndUpdate(pos, LanderBlocks.HULL.defaultBlockState()));
            LevelChunk far = level.getChunkAt(end); // sync-load: awaited above
            expect(
                    helper,
                    !far.getPos().equals(level.getChunkAt(post).getPos()),
                    "the stair is in one chunk"); // sync-load: awaited above
            // All in this tick: the game saves a changed chunk on its own after a while, however long a tick takes.
            LanderBlocks.settle(level.getServer());
            far.tryMarkSaved();
            mock.player().setGameMode(GameType.SURVIVAL);
            mock.player().gameMode.destroyBlock(stair.getFirst());
            LanderBlocks.settle(level.getServer());
            expect(helper, far.isUnsaved(), "a stop now would not save that the far end is falling");
            List<BlockPos> left = stair.stream()
                    .filter(pos -> far.getPos().equals(ChunkPos.containing(pos)))
                    .toList();
            CompoundTag saved = SerializableChunkData.copyOf(level, far).write();
            Set<BlockPos> falling = new HashSet<>();
            Objects.requireNonNull(SerializableChunkData.parse(level, level.palettedContainerFactory(), saved))
                    .packedTicks()
                    .blocks()
                    .forEach(tick -> falling.add(tick.pos()));
            expect(helper, falling.containsAll(left), "of %s only %s would go on falling", left, falling);
            helper.runAfterDelay(FALL_TICKS, () -> {
                List<BlockPos> hanging = stair.stream()
                        .filter(pos -> LanderBlocks.is(level.getBlockState(pos)))
                        .toList();
                expect(helper, hanging.isEmpty(), "left hanging: %s", hanging);
                level.getEntitiesOfClass(ItemEntity.class, new AABB(post).inflate(30))
                        .forEach(ItemEntity::discard);
                level.setBlockAndUpdate(post, Blocks.AIR.defaultBlockState());
                helper.succeed();
            });
        });
    }

    /**
     * A second cut into what is coming down drops nothing twice and holds nothing up: 32 crates round a post, which
     * give one to three salvage timber each.
     */
    @GameTest(maxTicks = 60)
    public void aSecondCutHalfWayDownDropsNothingTwice(GameTestHelper helper) {
        int crates = 0;
        helper.setBlock(new BlockPos(3, 0, 3), SurfaceBlocks.REGOLITH_ROCK);
        for (int y = 1; y < 8; y++) {
            helper.setBlock(new BlockPos(3, y, 3), LanderBlocks.STRUT);
            for (BlockPos pos : BlockPos.betweenClosed(2, y, 2, 4, y, 4)) {
                if (y > 3 && (pos.getX() != 3 || pos.getZ() != 3)) {
                    helper.setBlock(pos, SurfaceBlocks.SALVAGE_CRATE);
                    crates++;
                }
            }
        }
        int round = crates;
        MockPlayer mock = MockPlayers.join(helper, "second-cut");
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.player().gameMode.destroyBlock(helper.absolutePos(new BlockPos(3, 1, 3)));
        helper.runAfterDelay(2, () -> {
            expect(helper, helper.getBlockState(new BlockPos(2, 4, 2)).is(SurfaceBlocks.SALVAGE_CRATE), "all down");
            expect(helper, helper.getBlockState(new BlockPos(2, 7, 2)).isAir(), "none down");
            // A standing crate gives one salvage timber at least.
            BlockPos falling = helper.absolutePos(new BlockPos(2, 4, 2));
            List<ItemStack> again =
                    Block.getDrops(helper.getLevel().getBlockState(falling), helper.getLevel(), falling, null);
            expect(helper, again.isEmpty(), "a falling crate would give %s again", again);
            mock.player().gameMode.destroyBlock(helper.absolutePos(new BlockPos(3, 4, 3)));
            mock.player().gameMode.destroyBlock(helper.absolutePos(new BlockPos(2, 4, 2)));
        });
        helper.runAfterDelay(FALL_TICKS, () -> {
            for (int y = 1; y < 8; y++) {
                for (BlockPos pos : BlockPos.betweenClosed(2, y, 2, 4, y, 4)) {
                    expect(helper, helper.getBlockState(pos).isAir(), "%s hangs", pos);
                }
            }
            int timber = helper
                    .getLevel()
                    .getEntitiesOfClass(ItemEntity.class, helper.getBounds().inflate(3))
                    .stream()
                    .filter(drop -> id(drop.getItem()).equals("deepcharter:salvage_timber"))
                    .mapToInt(drop -> drop.getItem().getCount())
                    .sum();
            expect(
                    helper,
                    mock.soundsInTheWorld().stream()
                            .anyMatch(sound -> sound.getPath().endsWith(".break")),
                    "it came down without a sound: %s",
                    mock.soundsInTheWorld());
            expect(helper, timber >= round && timber <= 3 * round, "%s crates gave %s salvage timber", round, timber);
            helper.succeed();
        });
    }

    /** A crate can be the last thing a part of the hull stands on, and the hull does not hang when it goes. */
    @GameTest
    public void theHullComesDownWhenTheCrateUnderItGoes(GameTestHelper helper) {
        helper.setBlock(new BlockPos(3, 0, 3), SurfaceBlocks.REGOLITH_ROCK);
        helper.setBlock(new BlockPos(3, 1, 3), SurfaceBlocks.SALVAGE_CRATE);
        for (int x = 3; x < 6; x++) {
            helper.setBlock(new BlockPos(x, 2, 3), LanderBlocks.HULL);
        }
        breakByHand(helper, new BlockPos(3, 1, 3));
        helper.runAfterDelay(10, () -> {
            for (int x = 3; x < 6; x++) {
                expect(helper, helper.getBlockState(new BlockPos(x, 2, 3)).isAir(), "the hull hangs at %s", x);
            }
            helper.succeed();
        });
    }

    /** Crates by themselves come down where the wreck lies. */
    @GameTest
    public void aCrateAloneFallsAtTheCrashSite(GameTestHelper helper) {
        aStackOfCrates(helper, site(helper, helper.getLevel().dimension(), 0), true);
    }

    /** Anywhere else they stay as a player stacked them: beside the site, under it, or in another level. */
    @GameTest
    public void aCrateAloneStaysBesideTheCrashSite(GameTestHelper helper) {
        CrashSite away = site(helper, helper.getLevel().dimension(), 0);
        aStackOfCrates(
                helper,
                new CrashSite(
                        away.level(),
                        away.foot().east(9),
                        false,
                        List.of(new BoundingBox(away.foot().east(9)))),
                false);
    }

    @GameTest
    public void aCrateAloneStaysInACaveUnderTheCrashSite(GameTestHelper helper) {
        aStackOfCrates(helper, site(helper, helper.getLevel().dimension(), 8), false);
    }

    @GameTest
    public void aCrateAloneStaysInAnotherLevel(GameTestHelper helper) {
        aStackOfCrates(helper, site(helper, Level.NETHER, 0), false);
    }

    /** A site of one column, its foot {@code up} over the bottom of the test's. */
    private static CrashSite site(GameTestHelper helper, ResourceKey<Level> level, int up) {
        BlockPos foot = helper.absolutePos(new BlockPos(3, up, 3));
        return new CrashSite(level, foot, false, List.of(new BoundingBox(foot)));
    }

    /** Breaks the lower of two crates with the world's crash site at {@code site}, and sees whether the upper falls. */
    private static void aStackOfCrates(GameTestHelper helper, CrashSite site, boolean falls) {
        BlockPos lower = new BlockPos(3, 1, 3);
        helper.setBlock(lower.below(), SurfaceBlocks.REGOLITH_ROCK);
        helper.setBlock(lower, SurfaceBlocks.SALVAGE_CRATE);
        helper.setBlock(lower.above(), SurfaceBlocks.SALVAGE_CRATE);
        MinecraftServer server = helper.getLevel().getServer();
        CrashSiteData data = CrashSiteData.TYPE.constructor().get();
        data.choose(site);
        WorldData.with(server, CrashSiteData.TYPE, data, () -> {
            breakByHand(helper, lower);
            LanderBlocks.settle(server);
        });
        helper.runAfterDelay(10, () -> {
            boolean fell = helper.getBlockState(lower.above()).isAir();
            expect(helper, fell == falls, "with the crash site at %s the upper crate fell: %s", site.foot(), fell);
            helper.succeed();
        });
    }

    /** What comes down has given its salvage already: many rolls of each kind of it give nothing, by any hand. */
    @GameTest
    public void aBlockThatIsComingDownGivesNothingMore(GameTestHelper helper) {
        List<Block> kinds = List.of(LanderBlocks.HULL, LanderBlocks.STRUT, LanderBlocks.CANOPY);
        BlockPos post = new BlockPos(1, 1, 3);
        helper.setBlock(post.below(), SurfaceBlocks.REGOLITH_ROCK);
        helper.setBlock(post, SurfaceBlocks.SALVAGE_CRATE);
        for (int i = 0; i < kinds.size(); i++) {
            helper.setBlock(post.offset(i, 1, 0), kinds.get(i));
        }
        breakByHand(helper, post);
        LanderBlocks.settle(helper.getLevel().getServer());
        for (int i = 0; i < kinds.size(); i++) {
            BlockPos at = helper.absolutePos(post.offset(i, 1, 0));
            BlockState state = helper.getLevel().getBlockState(at);
            expect(helper, state.is(kinds.get(i)), "%s is gone already", kinds.get(i));
            // The rarest of them gives something once in about a hundred rolls.
            for (int roll = 0; roll < 3000; roll++) {
                List<ItemStack> again = Block.getDrops(state, helper.getLevel(), at, null).stream()
                        .filter(drop -> !drop.isEmpty())
                        .toList();
                expect(helper, again.isEmpty(), "a falling %s gives %s again", kinds.get(i), again);
            }
        }
        helper.succeed();
    }

    /** A crate a player sets down where one was still due to come down is theirs: it stands, and gives its salvage. */
    @GameTest
    public void aCrateSetDownWhereOneWasDueStands(GameTestHelper helper) {
        BlockPos post = new BlockPos(3, 1, 3);
        BlockPos due = post.offset(0, 1, 0);
        helper.setBlock(post.below(), SurfaceBlocks.REGOLITH_ROCK);
        helper.setBlock(post, SurfaceBlocks.SALVAGE_CRATE);
        helper.setBlock(due, SurfaceBlocks.SALVAGE_CRATE);
        helper.setBlock(due.above(), LanderBlocks.HULL);
        breakByHand(helper, post);
        LanderBlocks.settle(helper.getLevel().getServer());
        breakByHand(helper, due);
        helper.setBlock(due, SurfaceBlocks.SALVAGE_CRATE);
        // A prop of the player's own, so that nothing but the old tick could take it.
        helper.setBlock(post, SurfaceBlocks.REGOLITH_ROCK);
        BlockPos at = helper.absolutePos(due);
        List<ItemStack> drops = Block.getDrops(helper.getLevel().getBlockState(at), helper.getLevel(), at, null);
        expect(helper, !drops.isEmpty(), "the new crate would give nothing");
        helper.runAfterDelay(10, () -> {
            expect(helper, helper.getBlockState(due).is(SurfaceBlocks.SALVAGE_CRATE), "the new crate is gone");
            helper.succeed();
        });
    }

    private static void breakByHand(GameTestHelper helper, BlockPos pos) {
        MockPlayer mock = MockPlayers.join(helper, "hand-" + pos.getY());
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.player().gameMode.destroyBlock(helper.absolutePos(pos));
    }

    /** One break takes the panel round it and no more, and the rest, which still stands, stays. */
    @GameTest
    public void aBreakTakesThePanelRoundItAndTheRestStands(GameTestHelper helper) {
        BlockState hull = LanderBlocks.HULL.defaultBlockState();
        for (int x = 0; x < 8; x++) {
            for (int y = 1; y < 4; y++) {
                helper.setBlock(new BlockPos(x, y, 3), hull);
            }
            helper.setBlock(new BlockPos(x, 0, 3), SurfaceBlocks.REGOLITH_ROCK);
        }
        MockPlayer mock = MockPlayers.join(helper, "panel");
        mock.player().setGameMode(GameType.SURVIVAL);
        mock.player().gameMode.destroyBlock(helper.absolutePos(new BlockPos(1, 1, 3)));
        helper.runAfterDelay(2, () -> {
            for (int x = 0; x < 8; x++) {
                for (int y = 1; y < 4; y++) {
                    boolean gone = helper.getBlockState(new BlockPos(x, y, 3)).isAir();
                    expect(helper, gone == (x <= 3), "the hull at %s, %s is gone: %s", x, y, gone);
                }
            }
            helper.succeed();
        });
    }

    /** A piston would leave a lamp or a window hanging. */
    @GameTest
    public void aPistonMovesNoneOfIt(GameTestHelper helper) {
        for (Block block : List.of(LanderBlocks.HULL, LanderBlocks.STRUT, LanderBlocks.CANOPY)) {
            PushReaction reaction = block.defaultBlockState().getPistonPushReaction();
            expect(helper, reaction == PushReaction.IMMOVEABLE, "%s is %s to a piston", block, reaction);
        }
        helper.succeed();
    }

    /** A strut turned over in the mirror runs the other way, so the northern wreck's legs and braces join up. */
    @GameTest
    public void aStrutKeepsItsLineInTheMirror(GameTestHelper helper) {
        for (BlockState state : LanderBlocks.STRUT.getStateDefinition().getPossibleStates()) {
            BlockState once = state.mirror(Mirror.LEFT_RIGHT);
            expect(helper, once.mirror(Mirror.LEFT_RIGHT).equals(state), "%s does not come back", state);
            boolean across = List.of("up_north", "up_south", "south_east", "north_east").stream()
                    .anyMatch(state.toString()::contains);
            expect(helper, across != once.equals(state), "%s became %s", state, once);
        }
        helper.succeed();
    }
}
