package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.colony.ColonyBuilder;
import io.github.pkeppeler.deepcharter.colony.ColonyLayout;
import io.github.pkeppeler.deepcharter.colony.ColonyTuning;
import io.github.pkeppeler.deepcharter.colony.CrashSite;
import io.github.pkeppeler.deepcharter.colony.CrashSitePlan;
import io.github.pkeppeler.deepcharter.surface.LanderBlocks;
import io.github.pkeppeler.deepcharter.surface.SurfaceBlocks;
import io.github.pkeppeler.deepcharter.surface.SurfaceTuning;
import io.github.pkeppeler.deepcharter.test.support.CampaignEnvironments;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntBinaryOperator;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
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

    /** The most the ground under it may rise and fall: past this its banks would read as a quarry. */
    private static final int MOST_RELIEF = 14;

    /** Where the test builds them, in the sample world: the foot of each, with room for either way round. */
    private static final int SITE_X = 171_056;

    private static final int SOUTHERN_Z = 171_032;
    private static final int NORTHERN_Z = 171_096;
    private static final int GROUND = 70;
    private static final int ROLLS = 400;

    /** A walker sees it from this far: the night's haze closes at 150 blocks. */
    private static final double SIGHT = 110;

    /** In sight for this many blocks of the road, about ten seconds' walk, counts as seen. */
    private static final int SEEN_FOR = 40;

    /** What a salvage crate holds, and so all a wreck may give. */
    private static final Set<String> SALVAGE = Set.of(
            "minecraft:oak_planks",
            "minecraft:stick",
            "minecraft:redstone",
            "deepcharter:salvage_cloth",
            "deepcharter:scrap_iron",
            "deepcharter:scrap_copper",
            "deepcharter:company_ration",
            "deepcharter:wax_cylinder");

    private static CrashSitePlan plan(GameTestHelper helper) {
        return ColonyLayout.read(helper.getLevel().getServer()).crashSite().orElseThrow();
    }

    /** Every block of the wreck where {@code site} puts it, its cut ground and air too, worked out from the files. */
    private static Map<BlockPos, BlockState> blocks(GameTestHelper helper, CrashSitePlan plan, CrashSite site) {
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

    private static boolean ofTheWreck(BlockState state) {
        return LanderBlocks.is(state) || state.is(SurfaceBlocks.SALVAGE_CRATE);
    }

    // ------------------------------------------------------------------------------------------------ where it stands

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE)
    public void everySeedHasAPlaceInTheYardClearOfTheRoadThePadAndTheTown(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        CrashSitePlan plan = plan(helper);
        NoiseBasedChunkGenerator generator =
                (NoiseBasedChunkGenerator) level.getChunkSource().getGenerator();
        int half = ColonyTuning.DEFAULT.padSize() / 2;
        int margin = ColonyTuning.DEFAULT.edgeMargin();
        int inSight = 0;
        for (int seed = 0; seed < SEEDS; seed++) {
            RandomState random = RandomState.create(
                    level.registryAccess().lookupOrThrow(Registries.NOISE),
                    seed * 7919L,
                    generator.generatorSettings().value());
            // The pad is a few chunks off the origin when the spawn is.
            BlockPos flat = new BlockPos(seed % 3 * 16 - 16, 0, seed % 4 * 16 - 24);
            BlockPos centre = flat.atY(ground(generator, level, random, flat.getX(), flat.getZ()));
            BoundingBox graded = new BoundingBox(
                    centre.getX() - half - margin,
                    0,
                    centre.getZ() - half - margin,
                    centre.getX() + half + margin,
                    0,
                    centre.getZ() + half + margin);
            Map<Long, Integer> read = new HashMap<>();
            Optional<CrashSite> chosen = CrashSite.choose(
                    plan,
                    centre,
                    graded,
                    centre.getZ() + ROAD,
                    (x, z) -> read.computeIfAbsent(
                            BlockPos.asLong(x, 0, z), key -> ground(generator, level, random, x, z)));
            expect(helper, chosen.isPresent(), "seed %s has no place for the lander", seed);
            CrashSite site = chosen.orElseThrow();
            int stretch = seenFrom(
                    site,
                    centre,
                    (x, z) -> read.computeIfAbsent(
                            BlockPos.asLong(x, 0, z), key -> ground(generator, level, random, x, z)));
            LOGGER.info(
                    "[crashed-lander] seed {}: {} from the pad, {} blocks of road have it in sight",
                    seed,
                    site.foot().subtract(centre),
                    stretch);
            if (stretch >= SEEN_FOR) {
                inSight++;
            }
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
                expect(helper, !inColumns(graded, pos), "seed %s: %s is on the pad's margin", seed, pos);
                expect(helper, site.covers(pos), "seed %s: %s is outside the ground the site covers", seed, pos);
            }
            int low = Integer.MAX_VALUE;
            int high = Integer.MIN_VALUE;
            for (BoundingBox area : site.areas()) {
                for (int x = area.minX(); x <= area.maxX(); x += 5) {
                    for (int z = area.minZ(); z <= area.maxZ(); z += 5) {
                        int y = ground(generator, level, random, x, z);
                        low = Math.min(low, y);
                        high = Math.max(high, y);
                    }
                }
            }
            expect(helper, high - low <= MOST_RELIEF, "seed %s: its ground spans %s to %s", seed, low, high);
        }
        expect(helper, inSight >= SEEDS * 3 / 4, "only %s of %s seeds show it to a walker", inSight, SEEDS);
        helper.succeed();
    }

    private static boolean inColumns(BoundingBox box, BlockPos pos) {
        return pos.getX() >= box.minX()
                && pos.getX() <= box.maxX()
                && pos.getZ() >= box.minZ()
                && pos.getZ() <= box.maxZ();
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

    private static int ground(NoiseBasedChunkGenerator generator, ServerLevel level, RandomState random, int x, int z) {
        return generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, random) - 1;
    }

    // ------------------------------------------------------------------------------------------------ what it gives

    @GameTest
    public void aWholeWreckGivesMoreThanAPatchOfCratesAndLessThanALotAndOnlySalvage(GameTestHelper helper) {
        CrashSitePlan plan = plan(helper);
        Map<String, Double> whole = new TreeMap<>();
        Map<BlockState, Integer> counts = new HashMap<>();
        blocks(helper, plan, CrashSite.at(plan, BlockPos.ZERO, 1)).values().stream()
                .filter(CrashedLanderTest::ofTheWreck)
                .forEach(state -> counts.merge(state, 1, Integer::sum));
        counts.forEach((state, count) ->
                mean(helper, state).forEach((item, mean) -> whole.merge(item, mean * count, Double::sum)));
        Map<String, Double> crate = mean(helper, SurfaceBlocks.SALVAGE_CRATE.defaultBlockState());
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

    /** The mean of each item {@code state} drops, by id, from its real loot table. */
    private static Map<String, Double> mean(GameTestHelper helper, BlockState state) {
        Map<String, Double> mean = new TreeMap<>();
        BlockPos at = helper.absolutePos(BlockPos.ZERO);
        for (int roll = 0; roll < ROLLS; roll++) {
            for (ItemStack drop : Block.getDrops(state, helper.getLevel(), at, null)) {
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

    // ------------------------------------------------------------------------------------------------ how it comes
    // apart

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void southOfTheRoadItStandsWholeAndNothingIsLeftHangingWhenItsFootingGoes(GameTestHelper helper) {
        standsAndFalls(helper, SOUTHERN_Z, 1);
    }

    @GameTest(environment = CampaignEnvironments.D, dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void northOfTheRoadItStandsWholeAndNothingIsLeftHangingWhenItsFootingGoes(GameTestHelper helper) {
        standsAndFalls(helper, NORTHERN_Z, -1);
    }

    private static void standsAndFalls(GameTestHelper helper, int z, int side) {
        ServerLevel level = helper.getLevel();
        CrashSitePlan plan = plan(helper);
        CrashSite site = CrashSite.at(plan, new BlockPos(SITE_X, GROUND, z), side);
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
            mock.player().setGameMode(GameType.SURVIVAL);
            mock.teleportTo(level, Vec3.atBottomCenterOf(site.foot().above(30)), 0, 0);
            // Everything that stands on the ground goes, by hand, the panels round it with it.
            for (BlockPos pos : wreck) {
                if (standing(level, pos)) {
                    mock.player().gameMode.destroyBlock(pos);
                }
            }
            helper.runAfterDelay(2, () -> {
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
                drops.forEach(ItemEntity::discard);
                expect(helper, hanging.isEmpty(), "%s blocks were left hanging, such as %s", hanging.size(), hanging);
                expect(helper, dropped > 0, "the wreck dropped nothing");
                expect(helper, odd.isEmpty(), "the wreck dropped %s", odd);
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
