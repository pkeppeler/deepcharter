package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.CreatureRegistry;
import io.github.pkeppeler.deepcharter.creature.Limpet;
import io.github.pkeppeler.deepcharter.creature.LimpetTuning;
import io.github.pkeppeler.deepcharter.creature.Limpets;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.handbook.placed.NotePlacer;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNote;
import io.github.pkeppeler.deepcharter.handbook.placed.PlacedNotesData;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.DrownedPodBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerItems;
import io.github.pkeppeler.deepcharter.layer.LymphiumNodeBlock;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.ConvoyNineFeature;
import io.github.pkeppeler.deepcharter.layer.gen.LymphiumNodeFeature;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadEntities;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.ConvoyData;
import io.github.pkeppeler.deepcharter.wreck.ConvoyWreck;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Server GameTests for where Convoy Nine and the Lymphium lie (#2550): the line of drowned pods along the Drowned Road,
 * the clearing at its head and the node in the Basin under it; and for what never runs out there (ADR 0279), the Hauler
 * at the head, one for each charter that has had none, and the node's Lymphium.
 */
public class ConvoyNineTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(ConvoyNineTest.class);
    private static final int SEEDS = 200;
    /** A batch of its own: its tests change the ground that the others read. */
    private static final String GROUND = "deepcharter-test:convoy_ground";

    /** The line of many worlds: twelve pods, each a pod's room from the last and none on another, the head in reach. */
    @GameTest(maxTicks = 100)
    public void everyWorldsLineIsWholeAndFollowsItsRoad(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        NoiseBasedChunkGenerator generator =
                (NoiseBasedChunkGenerator) level.getChunkSource().getGenerator();
        int straight = 0;
        double longest = 0;
        for (long seed = 1; seed <= SEEDS; seed++) {
            RandomState random = RandomState.create(
                    level.registryAccess().lookupOrThrow(Registries.NOISE),
                    seed,
                    generator.generatorSettings().value());
            ConvoyNine.Line line = ConvoyNine.trace(seed, random.getOrCreateNoise(ConvoyNine.ROAD));
            List<ConvoyNine.Stop> stops = line.stops();
            expect(helper, stops.size() == ConvoyNine.PODS, "seed %s: %s pods", seed, stops.size());
            for (int one = 0; one < stops.size(); one++) {
                for (int other = 0; other < one; other++) {
                    double apart = apart(stops.get(one), stops.get(other));
                    expect(
                            helper,
                            apart >= ConvoyNine.SPACING,
                            "seed %s: pods %s and %s are %s blocks apart",
                            seed,
                            other,
                            one,
                            apart);
                }
                if (one > 0) {
                    longest = Math.max(longest, apart(stops.get(one), stops.get(one - 1)));
                }
            }
            double out = Math.hypot(line.head().x(), line.head().z());
            expect(helper, out >= 80 && out <= 210, "seed %s: the head lies %s blocks out", seed, out);
            straight += stops.stream().allMatch(stop -> stop.z() == line.head().z()) ? 1 : 0;
        }
        LOGGER.info("[convoy] {} of {} lines are straight, the widest gap is {}", straight, SEEDS, longest);
        expect(helper, straight == 0, "every seed has a road to follow, %s of %s had none", straight, SEEDS);
        helper.succeed();
    }

    private static double apart(ConvoyNine.Stop one, ConvoyNine.Stop other) {
        return Math.hypot(one.x() - other.x(), one.z() - other.z());
    }

    /**
     * The sample world's convoy as it generates: eleven drowned pods in the Drowned Road, each whole, on rock and in
     * water; the head's clearing with room for a Hauler and its Note; and one Lymphium node on the Basin's floor
     * straight under it, with water round it.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 200)
    public void theConvoyLiesOnTheRoadAndTheNodeUnderItsHead(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        LayerChain.Band band = TestLayers.band(level, ConvoyNine.LAYER);
        ConvoyNine.Line line = ConvoyNine.line(level);
        Set<ChunkPos> chunks =
                line.stops().stream().map(ConvoyNine.Stop::chunk).collect(Collectors.toCollection(HashSet::new));
        FarChunks.whenBlocksLoaded(
                helper,
                chunks.stream()
                        .map(chunk -> new FarChunks.At(level, chunk.x(), chunk.z()))
                        .toList(),
                () -> {
                    Zones.Span road = Zones.span(band, ConvoyNine.ROAD_ZONE);
                    List<Integer> floors = new ArrayList<>();
                    for (ConvoyNine.Stop stop : line.stops().subList(1, ConvoyNine.PODS)) {
                        floors.add(checkPod(helper, level, road, stop));
                    }
                    int floor = checkHead(helper, level, road, line.head());
                    int node = checkNode(helper, level, Zones.span(band, ConvoyNine.BASIN_ZONE), line.head());
                    LOGGER.info(
                            "[convoy] pods stand at {} over the zone's lowest, the head at {}, the node at {} over the"
                                    + " Basin's; line {}",
                            floors,
                            floor - road.low(),
                            node - band.minY(),
                            line.stops());
                    helper.succeed();
                });
    }

    /** Checks one pod whole, and returns its floor in rows over the zone's lowest. */
    private static int checkPod(GameTestHelper helper, ServerLevel level, Zones.Span road, ConvoyNine.Stop stop) {
        List<Integer> hulls = new ArrayList<>();
        for (int y = road.low(); y <= road.high(); y++) {
            BlockState state = level.getBlockState(new BlockPos(stop.x(), y, stop.z()));
            if (state.is(LayerBlocks.DROWNED_POD)
                    && state.getValue(DrownedPodBlock.PART) == DrownedPodBlock.Part.HULL) {
                hulls.add(y);
            }
        }
        expect(helper, hulls.size() == 1, "one hull stands at %s, there are %s", stop, hulls);
        BlockPos middle = new BlockPos(stop.x(), hulls.getFirst(), stop.z());
        int beside = 0;
        for (BlockPos at : BlockPos.betweenClosed(middle.offset(-2, -1, -2), middle.offset(2, 1, 2))) {
            BlockState state = level.getBlockState(at);
            boolean own = Math.abs(at.getX() - middle.getX()) <= 1 && Math.abs(at.getZ() - middle.getZ()) <= 1;
            expect(
                    helper,
                    own == state.is(LayerBlocks.DROWNED_POD),
                    "the pod at %s is three cells a side: %s holds %s",
                    middle,
                    at,
                    state);
            beside += !own && state.getFluidState().isSource() ? 1 : 0;
        }
        expect(helper, beside >= 16, "water stands round the pod at %s, in %s of 48 cells", middle, beside);
        for (BlockPos at : BlockPos.betweenClosed(middle.offset(-1, -2, -1), middle.offset(1, -2, 1))) {
            expect(
                    helper,
                    level.getBlockState(at).is(LayerBlocks.GROUND)
                            || !level.getBlockState(at)
                                    .getCollisionShape(level, at)
                                    .isEmpty(),
                    "the pod at %s stands on rock, not %s",
                    middle,
                    at);
        }
        return middle.getY() - 1 - road.low();
    }

    /** Checks the clearing at the head and its Note, and returns the row over its floor. */
    private static int checkHead(GameTestHelper helper, ServerLevel level, Zones.Span road, ConvoyNine.Stop head) {
        List<BlockPos> logs = new ArrayList<>();
        for (int y = road.low(); y <= road.high(); y++) {
            BlockPos at = ConvoyNineFeature.before(head, y);
            BlockState state = level.getBlockState(at);
            if (state.getBlock() instanceof NoteBlock
                    && state.getValue(NoteBlock.NOTE) == ConvoyNineFeature.LOG
                    && state.getValue(NoteBlock.WATERLOGGED)) {
                logs.add(at);
            }
        }
        expect(helper, logs.size() == 1, "Okoro's log lies before the head once, at %s", logs);
        int y = logs.getFirst().getY();
        BlockState lamp = level.getBlockState(new BlockPos(head.x(), y + 2, head.z()));
        expect(
                helper,
                lamp.getLightEmission() == ConvoyNineFeature.LAMP_LIGHT
                        && lamp.getFluidState().isSource(),
                "the water at the head is lit, and it is water: %s",
                lamp);
        for (BlockPos at : BlockPos.betweenClosed(head.x() - 2, y, head.z() - 2, head.x() + 1, y + 6, head.z() + 1)) {
            expect(
                    helper,
                    level.getBlockState(at).getCollisionShape(level, at).isEmpty(),
                    "a Hauler and its cable have room at the head, %s holds %s",
                    at,
                    level.getBlockState(at));
        }
        return y;
    }

    private static int checkNode(GameTestHelper helper, ServerLevel level, Zones.Span basin, ConvoyNine.Stop head) {
        List<BlockPos> nodes = nodes(level, basin, head);
        expect(helper, nodes.size() == 1, "one node lies under the head, there are %s", nodes);
        BlockPos node = nodes.getFirst();
        expect(helper, level.getBlockState(node.below()).is(LayerBlocks.GROUND), "the node stands on rock");
        for (BlockPos at : List.of(node.north(), node.south(), node.east(), node.west(), node.above(4))) {
            expect(
                    helper,
                    level.getBlockState(at).getFluidState().isSource(),
                    "water is all round the node, %s holds %s",
                    at,
                    level.getBlockState(at));
        }
        if (node.getY() < basin.low() + 4) {
            throw failure(helper, "the node at %s stands clear of the crust", node);
        }
        return node.getY();
    }

    /** Ticks in which the head is looked at four times ({@link WreckTuning#convoyTicks}), so one that is due is set. */
    private static final int LOOKS = 80;

    private static final int MAX_TICKS = 2 * FarChunks.AWAIT_BUDGET_TICKS + 20 * LOOKS;

    /**
     * The whole life of the head, by its real tick. A locator finds it before anyone has been there. The first crew
     * near gets HAULER-0009, and one only while it lies there. Once it is theirs they get no other. The next crew
     * gets one with no number kept for it, gets it again when it is lost before it was restored, and never while they
     * look at the place.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aHaulerLiesAtTheHeadForEachCharterThatHasHadNone(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        Zones.Span road = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.ROAD_ZONE);
        BlockPos head = ConvoyNine.head(level, road.low() + WreckTuning.DEFAULT.convoyFloor());
        ChunkPos chunk = ChunkPos.containing(head);
        Crew first = crew(helper, "ConvoyFirst");
        Crew second = crew(helper, "ConvoySecond");
        Vec3 near = Vec3.atCenterOf(head).add(WreckTuning.DEFAULT.convoyUnseen() + 12, 0, 0);
        // In the clearing, so that no rock hides the head.
        Vec3 beside = Vec3.atCenterOf(head).add(7, 2, 0);
        PodEntity finder = TestEntities.create(PodRegistry.PROSPECTOR, level);
        finder.setPos(Vec3.atCenterOf(head).add(100, 0, 0));
        ScannerPods.fit(level.getServer(), first.player(), finder, ComponentTrack.LOCATOR, 2);
        expectAwaited(helper, WreckLocator.locate(level, finder));
        FarChunks.overBlocks(
                        level,
                        chunk.getMinBlockX() - 16,
                        chunk.getMinBlockZ() - 16,
                        chunk.getMaxBlockX() + 16,
                        chunk.getMaxBlockZ() + 16)
                .forEach(at -> FarChunks.force(helper, level, at.chunkX(), at.chunkZ()));
        TestCleanups.onFinish(helper, () -> haulers(level, head).forEach(PodEntity::discard));
        FarChunks.Deadline deadline = FarChunks.deadline();
        int[] phase = {0};
        long[] since = {0};
        UUID[] last = {null};
        TestTicks.each(helper, () -> {
            List<PodEntity> there = haulers(level, head);
            long waited = helper.getTick() - since[0];
            switch (phase[0]) {
                case 0 -> {
                    boolean ready = level.isPositionEntityTicking(head) && level.areEntitiesLoaded(chunk.pack());
                    deadline.await(helper, level, ready, () -> "the head's chunk " + chunk + " does not tick");
                    if (ready) {
                        expect(helper, there.isEmpty(), "with nobody near none is set, %s are", there.size());
                        move(first, level, near);
                        next(helper, phase, since);
                    }
                }
                case 1 -> {
                    if (arrived(helper, there, waited, "the first crew")) {
                        PodEntity found = only(helper, there);
                        expectFound(helper, found, head);
                        expect(
                                helper,
                                PodComponents.loreSerial(found).equals(Optional.of(Serials.FAMOUS_HAULER)),
                                "the first is HAULER-0009, it is %s",
                                PodComponents.loreSerial(found));
                        next(helper, phase, since);
                    }
                }
                case 2 -> {
                    if (waited > LOOKS) {
                        expect(helper, there.size() == 1, "one lies there and no more, %s do", there.size());
                        PodEntity found = only(helper, there);
                        PodComponents.registerLoreWreck(found, first.charter());
                        found.discard();
                        next(helper, phase, since);
                    }
                }
                case 3 -> {
                    if (waited > LOOKS) {
                        expect(helper, there.isEmpty(), "a crew that has had its Hauler finds no other");
                        expect(
                                helper,
                                !atTheHead(WreckLocator.locate(level, finder)),
                                "nor does its locator, it reads %s",
                                WreckLocator.locate(level, finder));
                        move(second, level, near);
                        next(helper, phase, since);
                    }
                }
                case 4 -> {
                    if (arrived(helper, there, waited, "the second crew")) {
                        PodEntity found = only(helper, there);
                        expectFound(helper, found, head);
                        expect(
                                helper,
                                PodComponents.loreSerial(found).isEmpty(),
                                "HAULER-0009 is taken, so the second is not it: %s",
                                PodComponents.loreSerial(found));
                        last[0] = found.getUUID();
                        // Lost before it was ever restored, with its crew standing there.
                        found.discard();
                        second.mock().teleportTo(level, beside, 90f, 0f);
                        next(helper, phase, since);
                    }
                }
                case 5 -> {
                    if (waited > LOOKS) {
                        expect(helper, there.isEmpty(), "none comes while somebody looks at the place");
                        // As near as before, and looking the other way: no crew has to back off for its Hauler.
                        second.mock().teleportTo(level, beside, -90f, 0f);
                        next(helper, phase, since);
                    }
                }
                case 6 -> {
                    if (arrived(helper, there, waited, "the crew that lost its find")) {
                        expect(
                                helper,
                                !only(helper, there).getUUID().equals(last[0]),
                                "it is another one than was lost");
                        next(helper, phase, since);
                        helper.succeed();
                    }
                }
                default -> {}
            }
        });
    }

    /** The node gives one to a pack that holds none, again when it is lost, and nothing once the Hauler has come. */
    @GameTest
    public void theNodeGivesLymphiumUntilTheCharterHasHadItsHauler(GameTestHelper helper) {
        BlockPos at = new BlockPos(3, 2, 3);
        helper.setBlock(at, LymphiumNodeBlock.underWater());
        Crew crew = crew(helper, "NodeFirst");
        Crew other = crew(helper, "NodeSecond");
        PodEntity hauler = helper.spawn(PodRegistry.HAULER, new Vec3(6, 2, 6));
        try {
            use(helper, at, crew);
            expectHeld(helper, crew, 1, "the node gives one");
            use(helper, at, crew);
            expectHeld(helper, crew, 1, "it gives no second to one who carries it");
            crew.player().getInventory().clearContent();
            use(helper, at, crew);
            expectHeld(helper, crew, 1, "it gives another for one that was lost");
            crew.player().getInventory().clearContent();
            for (int slot = 0; slot < 36; slot++) {
                crew.player().getInventory().setItem(slot, new ItemStack(Items.STONE, 64));
            }
            use(helper, at, crew);
            expectHeld(helper, crew, 0, "a full pack gets none");
            crew.player().getInventory().clearContent();
            PodComponents.register(hauler, crew.charter());
            use(helper, at, crew);
            expectHeld(helper, crew, 0, "a charter that has had its Hauler gets none");
            use(helper, at, other);
            expectHeld(helper, other, 1, "the next charter is not locked out");
            helper.assertBlockPresent(LayerBlocks.LYMPHIUM_NODE, at);
            for (BlockState wet : List.of(
                    LymphiumNodeBlock.underWater(),
                    DrownedPodBlock.cell(Direction.NORTH, 0, 0, 0),
                    NoteBlock.stateOf(ConvoyNineFeature.LOG).setValue(NoteBlock.WATERLOGGED, true))) {
                helper.setBlock(at, wet);
                BlockPos there = helper.absolutePos(at);
                ItemStack scooped =
                        ((BucketPickup) wet.getBlock()).pickupBlock(crew.player(), helper.getLevel(), there, wet);
                expect(
                        helper,
                        scooped.isEmpty()
                                && helper.getLevel().getBlockState(there).equals(wet),
                        "a bucket takes no water out of %s",
                        wet);
            }
            helper.succeed();
        } finally {
            hauler.discard();
        }
    }

    /**
     * The hymn sheet (#2760) comes in the water beside a drowned pod, in its lamps, once a crew is by the line; not
     * while the entities by the first pod it may lie beside are not loaded, for it would stay with a later one.
     */
    @GameTest(environment = GROUND, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 2_000)
    public void theHymnSheetLiesBesideAPodOfTheLine(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        Zones.Span road = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.ROAD_ZONE);
        List<ConvoyNine.Stop> stops = ConvoyNine.line(level).stops();
        Set<FarChunks.At> chunks = stops.stream()
                .flatMap(stop ->
                        FarChunks.overBlocks(level, stop.x() - 8, stop.z() - 8, stop.x() + 8, stop.z() + 8).stream())
                .collect(Collectors.toSet());
        MockPlayer crew = MockPlayers.join(helper, "ConvoySinger");
        CharterId charter = TestCharters.found(helper, level.getServer(), crew.player());
        NotePlacer placer = new NotePlacer(level);
        boolean[] there = {false};
        waitAway(helper, crew, List.copyOf(chunks), there);
        ConvoyNine.Stop first = stops.get(1);
        ConvoyNine.Stop over = stops.get(6);
        Vec3 overThem = new Vec3(over.x() + 0.5, road.high() - 1, over.z() + 0.5);
        TestTicks.each(helper, () -> {
            if (!there[0]
                    || !placer.isReady()
                    || !chunks.stream()
                            .allMatch(at -> level.areEntitiesLoaded(ChunkPos.pack(at.chunkX(), at.chunkZ())))) {
                return;
            }
            if (placer.searches() == 0) {
                UnreadEntities.during(
                        level,
                        ChunkPos.containing(new BlockPos(first.x(), 0, first.z())),
                        () -> lookFrom(helper, crew, overThem, () -> {
                            for (int look = 0; look < 20; look++) {
                                placer.look(List.of(crew.player()), level.getGameTime());
                            }
                        }));
                expect(helper, placer.searches() > 0, "it is looked for");
                Optional<PlacedNotesData.Place> early =
                        PlacedNotesData.placeOf(level.getServer(), charter, PlacedNote.HYMN);
                expect(helper, early.isEmpty(), "nobody knows yet who is by the first pod, and it is set: %s", early);
            }
            lookFrom(helper, crew, overThem, () -> placer.look(List.of(crew.player()), level.getGameTime()));
            PlacedNotesData.placeOf(level.getServer(), charter, PlacedNote.HYMN).ifPresent(place -> {
                BlockPos at = place.sheet().at().pos();
                TestCleanups.onFinish(
                        helper, () -> level.setBlock(at, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS));
                expect(
                        helper,
                        level.getBlockState(at).equals(NoteBlock.stateOf(17).setValue(NoteBlock.WATERLOGGED, true)),
                        "the sheet lies in the water at %s: %s",
                        at,
                        level.getBlockState(at));
                BlockPos lamp = place.sheet().lamp().orElseThrow();
                TestCleanups.onFinish(
                        helper, () -> level.setBlock(lamp, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS));
                expect(helper, level.getBlockState(lamp).is(LayerBlocks.MINERS_LAMP), "a lamp burns at %s", lamp);
                expect(
                        helper,
                        BlockPos.betweenClosedStream(at.offset(-1, -2, -1), at.offset(1, 2, 1))
                                .anyMatch(by -> level.getBlockState(by).is(LayerBlocks.DROWNED_POD)),
                        "a pod stands beside %s",
                        at);
                helper.succeed();
            });
        });
    }

    /** Sets {@code there} once {@code chunks} are loaded, with {@code crew} in survival at the test's own place. */
    private static void waitAway(GameTestHelper helper, MockPlayer crew, List<FarChunks.At> chunks, boolean[] there) {
        FarChunks.whenBlocksLoaded(helper, chunks, () -> {
            crew.player().setGameMode(GameType.SURVIVAL);
            crew.player().setPermanentlyInvulnerable(true);
            crew.player().snapTo(helper.absoluteVec(Vec3.ZERO));
            there[0] = true;
        });
    }

    /** There for the look alone: a Hauler comes to the head for whoever is near it at a tick's end. */
    private static void lookFrom(GameTestHelper helper, MockPlayer crew, Vec3 place, Runnable look) {
        crew.player().snapTo(place);
        look.run();
        crew.player().snapTo(helper.absoluteVec(Vec3.ZERO));
    }

    /**
     * Roz's page in the Basin keeps clear of the Lymphium, which the Undertow is woken at: a crew near it gets none.
     */
    @GameTest(environment = GROUND, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 2_000)
    public void noNoteComesByTheLymphium(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        Zones.Span basin = PlacedNote.BASIN.rows(TestLayers.band(level, ConvoyNine.LAYER));
        BlockPos over = ConvoyNine.head(level, basin.high());
        MockPlayer crew = MockPlayers.join(helper, "BasinReader");
        CharterId charter = TestCharters.found(helper, level.getServer(), crew.player());
        NotePlacer placer = new NotePlacer(level);
        boolean[] there = {false};
        int[] looks = {0};
        waitAway(
                helper,
                crew,
                FarChunks.overBlocks(level, over.getX() - 80, over.getZ() - 80, over.getX() + 80, over.getZ() + 80),
                there);
        TestTicks.each(helper, () -> {
            if (!there[0] || !placer.isReady()) {
                return;
            }
            // Some ways down, each long enough that the crew is not taken for one that goes sideways.
            BlockPos way = over.relative(Direction.from2DDataValue(looks[0] / 250), looks[0] < 1_000 ? 30 : 0);
            // Each look past the longest pause, so that every one is made.
            lookFrom(
                    helper,
                    crew,
                    Vec3.atBottomCenterOf(way),
                    () -> placer.look(List.of(crew.player()), 1_000L * looks[0]));
            expect(
                    helper,
                    PlacedNotesData.placeOf(level.getServer(), charter, PlacedNote.BASIN)
                            .isEmpty(),
                    "set at %s",
                    PlacedNotesData.placeOf(level.getServer(), charter, PlacedNote.BASIN));
            if (++looks[0] > 1_250) {
                expect(helper, placer.searches() > 1_000, "it was looked for %s times", placer.searches());
                helper.succeed();
            }
        });
    }

    /** The drill stops on what it may not take, and says why each time the pilot holds it there (#2550). */
    @GameTest(maxTicks = 400)
    public void theDrillSaysWhyItTakesNoDrownedPodNoMoleAndNoNode(GameTestHelper helper) {
        BlockPos under = new BlockPos(3, 1, 3);
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(3, 2, 3));
        MockPlayer pilot = MockPlayers.join(helper, "ConvoyDriller");
        pod.setFuel(5f);
        expect(helper, pilot.player().startRiding(pod), "the pilot boards");
        Map<Block, String> lines = Map.of(
                LayerBlocks.DROWNED_POD, "message.deepcharter.convoy.drill",
                LayerBlocks.MOLE_0117, "message.deepcharter.mole_0117.drill",
                LayerBlocks.LYMPHIUM_NODE, "message.deepcharter.lymphium.drill");
        List<Block> blocks = List.copyOf(lines.keySet());
        for (int turn = 0; turn < blocks.size(); turn++) {
            Block block = blocks.get(turn);
            helper.runAfterDelay(1 + turn * 100L, () -> {
                BlockPos.betweenClosed(under.offset(-1, 0, -1), under)
                        .forEach(at -> helper.setBlock(at, block.defaultBlockState()));
                // The node is lower than a block, so the pod stands lower on it than on what comes next.
                pod.setPos(helper.absoluteVec(new Vec3(3, 2, 3)));
                pilot.setInput(new Input(false, false, false, false, false, false, true));
            });
            helper.runAfterDelay(95 + turn * 100L, () -> {
                expect(
                        helper,
                        pilot.actionBarMessages().stream()
                                .anyMatch(line -> line.getContents() instanceof TranslatableContents said
                                        && said.getKey().equals(lines.get(block))),
                        "the drill on %s says %s, the pilot read %s",
                        block,
                        lines.get(block),
                        pilot.actionBarMessages());
                helper.assertBlockPresent(block, under);
            });
        }
        helper.runAfterDelay(100L * blocks.size(), () -> {
            pod.ejectPassengers();
            pod.discard();
            helper.succeed();
        });
    }

    /**
     * A Basin that holds no node, as in a world from before there was one, gets it when somebody comes near its
     * place: on the floor there is, in a column of solid rock, and in one that is open water down to the crust.
     */
    @GameTest(environment = GROUND, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 5 * LOOKS)
    public void aBasinWithNoNodeGetsOneWhateverItsGround(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        Zones.Span basin = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.BASIN_ZONE);
        ConvoyNine.Stop head = ConvoyNine.line(level).head();
        Crew crew = crew(helper, "NodeMender");
        BlockPos low = new BlockPos(head.x() - 2, basin.low() + LymphiumNodeFeature.OVER_FLOOR, head.z() - 2);
        BlockPos high = new BlockPos(head.x() + 2, basin.high(), head.z() + 2);
        List<String> grounds = List.of("its own floor", "solid rock", "open water");
        int[] turn = {-1};
        long[] since = {0};
        // Entities too: the node waits for whoever stands in its place, and can tell only where they are loaded.
        FarChunks.awaitEntityTicking(helper, level, new BlockPos(head.x(), basin.low(), head.z()), () -> {
            keepGround(helper, level, low, high);
            int y = nodes(level, basin, head).getFirst().getY();
            level.setBlockAndUpdate(new BlockPos(head.x(), y, head.z()), Blocks.WATER.defaultBlockState());
            move(crew, level, new Vec3(head.x() + 3.5, y + 1, head.z() + 0.5));
            turn[0] = 0;
            since[0] = helper.getTick();
        });
        TestTicks.each(helper, () -> {
            if (turn[0] < 0 || turn[0] >= grounds.size()) {
                return;
            }
            String ground = grounds.get(turn[0]);
            List<BlockPos> nodes = nodes(level, basin, head);
            if (nodes.isEmpty()) {
                if (helper.getTick() - since[0] > LOOKS) {
                    // This runs once more after the clean-up, which puts the node back: it must not take that for news.
                    turn[0] = grounds.size();
                    throw failure(helper, "no node came back to a column of %s", ground);
                }
                return;
            }
            BlockPos node = nodes.getFirst();
            expect(helper, nodes.size() == 1, "one node on %s, there are %s", ground, nodes);
            expect(
                    helper,
                    level.getBlockState(node.below()).isCollisionShapeFullBlock(level, node.below())
                            && level.getFluidState(node).isSource()
                            && level.getFluidState(node.above()).isSource(),
                    "on %s the node stands on rock in water, it has %s under it and %s over it",
                    ground,
                    level.getBlockState(node.below()),
                    level.getBlockState(node.above()));
            turn[0]++;
            since[0] = helper.getTick();
            if (turn[0] == grounds.size()) {
                helper.succeed();
                return;
            }
            if (turn[0] == 1) {
                fillAsWorldgen(level, low, high);
            } else {
                fill(level, low, high, y -> Blocks.WATER);
            }
        });
    }

    /**
     * A head in rock of the road's own fill, as in a world from before the convoy, is opened for the Hauler, once
     * nothing stands in the way. What a player built there stays, and whoever stands there reads what is wrong. One
     * that is towed off and left holds the place for a while and then no longer, and the next beside it does not have
     * its number.
     */
    @GameTest(environment = GROUND, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 10 * LOOKS)
    public void aHeadInRockIsOpenedAndAFindLeftElsewhereHoldsNobodyUp(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        MinecraftServer server = level.getServer();
        Zones.Span road = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.ROAD_ZONE);
        BlockPos head = ConvoyNine.head(level, road.low() + WreckTuning.DEFAULT.convoyFloor());
        BlockPos low = new BlockPos(head.getX() - 3, road.low() + 1, head.getZ() - 3);
        BlockPos high = new BlockPos(head.getX() + 2, road.high(), head.getZ() + 2);
        Vec3 left = Vec3.atCenterOf(head).add(WreckTuning.DEFAULT.convoyNear() + 40, 0, 0);
        Vec3 away = Vec3.atCenterOf(head).add(WreckTuning.DEFAULT.convoyUnseen() + 12, 0, 0);
        List<BlockState> natural = new ArrayList<>();
        Crew crew = crew(helper, "RockHead");
        Entity[] inTheWay = {null};
        PodEntity[] towed = {null};
        int[] phase = {-1};
        long[] since = {0};
        List<FarChunks.At> columns = new ArrayList<>(
                FarChunks.overBlocks(level, head.getX() - 16, head.getZ() - 16, head.getX() + 16, head.getZ() + 16));
        ChunkPos far = ChunkPos.containing(BlockPos.containing(left));
        columns.add(new FarChunks.At(level, far.x(), far.z()));
        columns.forEach(at -> FarChunks.force(helper, level, at.chunkX(), at.chunkZ()));
        TestCleanups.onFinish(helper, () -> {
            haulers(level, head).forEach(PodEntity::discard);
            for (Entity made : new Entity[] {inTheWay[0], towed[0]}) {
                if (made != null) {
                    made.discard();
                }
            }
        });
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            List<PodEntity> there = haulers(level, head);
            long waited = helper.getTick() - since[0];
            switch (phase[0]) {
                case -1 -> {
                    boolean ready = level.isPositionEntityTicking(head)
                            && level.isPositionEntityTicking(BlockPos.containing(left));
                    deadline.await(helper, level, ready, () -> "the head at " + head + " does not tick");
                    if (ready) {
                        keepGround(helper, level, low, high);
                        // A crew of another test, or of one before it, may have had a wreck set here already. None
                        // comes after this tick: the head is built on by its end.
                        haulers(level, head).forEach(PodEntity::discard);
                        natural.addAll(naturalRock(helper, level, road, head));
                        fillWith(level, low, high, natural);
                        for (int y = low.getY(); y <= high.getY(); y++) {
                            level.setBlock(head.atY(y), Blocks.BRICKS.defaultBlockState(), QUIETLY);
                        }
                        move(crew, level, away);
                        next(helper, phase, since);
                    }
                }
                case 0 -> {
                    if (waited > LOOKS) {
                        expect(helper, there.isEmpty(), "no Hauler comes where a player built");
                        for (int y = low.getY(); y <= high.getY(); y++) {
                            expect(
                                    helper,
                                    level.getBlockState(head.atY(y)).is(Blocks.BRICKS),
                                    "row %s was built on",
                                    y);
                        }
                        crew.mock().teleportTo(level, Vec3.atCenterOf(head).add(7, 2, 0), 0f, 0f);
                        next(helper, phase, since);
                    }
                }
                case 1 -> {
                    if (waited > LOOKS) {
                        crew.mock().readSent();
                        expect(
                                helper,
                                said(crew, "message.deepcharter.convoy.built_on"),
                                "whoever stands at a head that is built on reads why, they read %s",
                                crew.mock().actionBarMessages());
                        fillWith(level, low, high, natural);
                        inTheWay[0] = TestEntities.create(EntityTypes.ARMOR_STAND, level);
                        inTheWay[0].setNoGravity(true);
                        inTheWay[0].setPos(Vec3.atBottomCenterOf(head));
                        level.addFreshEntity(inTheWay[0]);
                        move(crew, level, away);
                        next(helper, phase, since);
                    }
                }
                case 2 -> {
                    if (waited > LOOKS) {
                        expect(helper, there.isEmpty(), "no Hauler comes where somebody stands");
                        inTheWay[0].discard();
                        next(helper, phase, since);
                    }
                }
                case 3 -> {
                    if (arrived(helper, there, waited, "a head in rock")) {
                        towed[0] = only(helper, there);
                        expectFound(helper, towed[0], head);
                        towed[0].setNoGravity(true);
                        towed[0].setPos(left);
                        next(helper, phase, since);
                    }
                }
                case 4 -> {
                    // The head is looked at in the tick the record is swapped for, so that no other sees it.
                    if (waited > LOOKS && server.getTickCount() % WreckTuning.DEFAULT.convoyTicks() == 0) {
                        expect(helper, there.isEmpty(), "a find on its way home holds the place");
                        WorldData.with(
                                server,
                                ConvoyData.TYPE,
                                takenLongAgo(server),
                                () -> ServerTickEvents.END_LEVEL_TICK.invoker().onEndTick(level));
                        List<PodEntity> next = haulers(level, head);
                        expect(helper, next.size() == 1, "a find that was left holds nobody up, %s lie", next.size());
                        expect(helper, !towed[0].isRemoved(), "the one that was left still lies there");
                        expect(
                                helper,
                                PodComponents.loreSerial(only(helper, next)).isEmpty()
                                        || PodComponents.loreSerial(towed[0]).isEmpty(),
                                "two wrecks never share the number HAULER-0009");
                        next(helper, phase, since);
                        helper.succeed();
                    }
                }
                default -> {}
            }
        });
    }

    /** The world's record as it is once the find on its way has been gone for as long as one holds the place. */
    private static ConvoyData takenLongAgo(MinecraftServer server) {
        JsonObject saved = ConvoyData.CODEC
                .encodeStart(JsonOps.INSTANCE, server.getDataStorage().computeIfAbsent(ConvoyData.TYPE))
                .getOrThrow()
                .getAsJsonObject();
        List<JsonObject> finds = findsIn(saved);
        if (finds.size() != 1) {
            throw new IllegalStateException("one find is on its way, the data has " + saved);
        }
        JsonObject find = finds.getFirst();
        find.addProperty("taken", find.get("taken").getAsLong() - WreckTuning.DEFAULT.convoyHeld());
        return ConvoyData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
    }

    private static List<JsonObject> findsIn(JsonObject in) {
        List<JsonObject> finds = new ArrayList<>();
        if (in.has("taken")) {
            finds.add(in);
        }
        in.asMap().values().stream()
                .filter(JsonElement::isJsonObject)
                .forEach(inner -> finds.addAll(findsIn(inner.getAsJsonObject())));
        return finds;
    }

    /** Puts the blocks from {@code low} to {@code high} back when the test ends: other tests read the convoy. */
    private static void keepGround(GameTestHelper helper, ServerLevel level, BlockPos low, BlockPos high) {
        Map<BlockPos, BlockState> was = new HashMap<>();
        BlockPos.betweenClosed(low.offset(-1, -1, -1), high.offset(1, 1, 1))
                .forEach(at -> was.put(at.immutable(), level.getBlockState(at)));
        TestCleanups.onFinish(helper, () -> was.forEach((at, state) -> level.setBlock(at, state, QUIETLY)));
    }

    /** Edge of the cube of the road's rock that {@link #naturalRock} finds: the Hauler's box and what is round it. */
    private static final int CUBE = 6;

    private static final int QUIETLY = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /**
     * A cube of the Drowned Road's rock near the head as the zone's own fill left it, with no open water in it and with
     * company rock or an ore, x first, then z, then y.
     */
    private static List<BlockState> naturalRock(
            GameTestHelper helper, ServerLevel level, Zones.Span road, BlockPos head) {
        for (BlockPos at : BlockPos.betweenClosed(
                head.getX() - 16,
                road.low() + 2,
                head.getZ() - 16,
                head.getX() + 10,
                road.high() - CUBE,
                head.getZ() + 10)) {
            List<BlockState> cube = new ArrayList<>();
            boolean mixed = false;
            for (int cell = 0; cell < CUBE * CUBE * CUBE; cell++) {
                BlockState state =
                        level.getBlockState(at.offset(cell % CUBE, cell / (CUBE * CUBE), cell / CUBE % CUBE));
                if (!state.is(HazardBlocks.NATURAL_ROCK)
                        && !state.is(HazardBlocks.COMPANY_ROCK)
                        && !state.is(Blocks.LAVA)) {
                    break;
                }
                // In the Hauler's own box, not only in the shell round it.
                boolean inner = cell % CUBE % (CUBE - 1) != 0 && cell / CUBE % CUBE % (CUBE - 1) != 0;
                mixed |= inner && !state.is(LayerBlocks.GROUND) && !state.is(Blocks.LAVA);
                cube.add(state);
            }
            if (mixed && cube.size() == CUBE * CUBE * CUBE) {
                return cube;
            }
        }
        throw failure(helper, "there is no solid rock of the road's own fill near %s", head);
    }

    /** Fills a box {@link #CUBE} blocks across with {@code cube}, again and again upward. */
    private static void fillWith(ServerLevel level, BlockPos low, BlockPos high, List<BlockState> cube) {
        for (BlockPos at : BlockPos.betweenClosed(low, high)) {
            int x = at.getX() - low.getX();
            int y = (at.getY() - low.getY()) % CUBE;
            int z = at.getZ() - low.getZ();
            level.setBlock(at, cube.get(x + CUBE * z + CUBE * CUBE * y), QUIETLY);
        }
    }

    /** Rock with what the zones' fill sets in it: company rock, an ore, gas and lava, in turn through the box. */
    private static void fillAsWorldgen(ServerLevel level, BlockPos low, BlockPos high) {
        List<Block> set = List.of(
                HazardBlocks.COMPANY_ROCK, OreRegistry.block(OreType.PLATINIUM), HazardBlocks.GAS_POCKET, Blocks.LAVA);
        int cell = 0;
        for (BlockPos at : BlockPos.betweenClosed(low, high)) {
            Block block = cell % 3 == 0 ? set.get(cell / 3 % set.size()) : LayerBlocks.groundOf(level, at.getY());
            level.setBlock(at, block.defaultBlockState(), QUIETLY);
            cell++;
        }
    }

    /**
     * With the convoy's record unreadable no Hauler is set, the locator says nothing of the head and the record is
     * written back as it was. A crew is let through all the same: the node gives, and so the hangar restores.
     */
    @GameTest(environment = "deepcharter-test:convoy_record", maxTicks = FarChunks.AWAIT_BUDGET_TICKS + LOOKS)
    public void anUnreadableRecordSetsNoHaulerIsNotWrittenOverAndLetsTheCrewThrough(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        MinecraftServer server = level.getServer();
        Zones.Span road = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.ROAD_ZONE);
        BlockPos head = ConvoyNine.head(level, road.low() + WreckTuning.DEFAULT.convoyFloor());
        Crew crew = crew(helper, "NoRecord");
        PodEntity finder = TestEntities.create(PodRegistry.PROSPECTOR, level);
        finder.setPos(Vec3.atCenterOf(head).add(100, 0, 0));
        ScannerPods.fit(server, crew.player(), finder, ComponentTrack.LOCATOR, 2);
        JsonObject newer = ConvoyData.CODEC
                .encodeStart(JsonOps.INSTANCE, new ConvoyData())
                .getOrThrow()
                .getAsJsonObject();
        newer.addProperty("version", 99);
        BlockPos node = new BlockPos(3, 2, 3);
        helper.setBlock(node, LymphiumNodeBlock.underWater());
        boolean[] ready = {false};
        FarChunks.awaitEntityTicking(helper, level, head, () -> {
            move(crew, level, Vec3.atCenterOf(head).add(WreckTuning.DEFAULT.convoyUnseen() + 12, 0, 0));
            ready[0] = true;
        });
        TestTicks.each(helper, () -> {
            if (!ready[0] || server.getTickCount() % WreckTuning.DEFAULT.convoyTicks() != 0) {
                return;
            }
            ready[0] = false;
            ConvoyData unreadable =
                    ConvoyData.CODEC.parse(JsonOps.INSTANCE, newer).getOrThrow();
            haulers(level, head).forEach(PodEntity::discard);
            WorldData.with(server, ConvoyData.TYPE, unreadable, () -> {
                ServerTickEvents.END_LEVEL_TICK.invoker().onEndTick(level);
                expect(helper, haulers(level, head).isEmpty(), "no Hauler is set by a record that cannot be read");
                expect(
                        helper,
                        !atTheHead(WreckLocator.locate(level, finder)),
                        "the locator says nothing of the head, it reads %s",
                        WreckLocator.locate(level, finder));
                expect(helper, !ConvoyWreck.hasHadItsHauler(server, crew.charter()), "the hangar restores for a crew");
                use(helper, node, crew);
                expectHeld(helper, crew, 1, "the node gives to a crew");
            });
            JsonElement written =
                    ConvoyData.CODEC.encodeStart(JsonOps.INSTANCE, unreadable).getOrThrow();
            expect(helper, written.equals(newer), "the record is written back as it was, not as %s", written);
            helper.succeed();
        });
    }

    /** How far past {@link LimpetTuning#convoyBlocks} a test stands where limpets come as they always do. */
    private static final int CLEAR = 24;

    /**
     * None is set out within reach of a wreck (#2785): not beside a drill among the wrecks, and not on the rock within
     * reach of them that a drill just outside could draw one from. Far from them the same room sends one.
     */
    @GameTest(environment = GROUND, maxTicks = MAX_TICKS)
    public void noLimpetIsSetOutByTheConvoy(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        double kept = LimpetTuning.DEFAULT.convoyBlocks();
        Water water = Water.beside(level, (int) Math.ceil(kept) + CLEAR, 12);
        FarChunks.awaitAllEntityTicking(helper, level, water.chunks(), () -> {
            water.fill(helper);
            PodEntity among = water.pod(level, 0);
            PodEntity outside = water.pod(level, kept + 4);
            PodEntity far = water.pod(level, kept + CLEAR);
            // Within reach, with rock out of reach in its range: it still draws none, and hears none stir.
            PodEntity edgeOf = water.pod(level, kept - 4);
            Crew rider = crew(helper, "LimpetEdge");
            move(rider, level, edgeOf.position());
            expect(helper, rider.player().startRiding(edgeOf), "the rider boards");
            rider.mock().readSent();
            int heard = rider.mock().actionBarMessages().size();
            List<Limpet> within = sent(level, edgeOf, 40);
            rider.mock().readSent();
            List<Component> lines = rider.mock().actionBarMessages();
            rider.player().stopRiding();
            edgeOf.discard();
            expect(helper, within.isEmpty(), "%s were set out for a drill within reach of a wreck", within.size());
            expect(
                    helper,
                    lines.stream().skip(heard).noneMatch(ConvoyNineTest::isLimpetLine),
                    "a drill within reach of a wreck was told a limpet comes: %s",
                    lines);
            List<Limpet> among0 = sent(level, among, 40);
            List<Limpet> edge = sent(level, outside, 40);
            List<Limpet> beyond = sent(level, far, 1);
            Stream.of(among, outside, far).forEach(PodEntity::discard);
            expect(helper, !beyond.isEmpty(), "none comes far from the wrecks: the room sends nothing at all");
            expect(helper, among0.isEmpty(), "one was set out among the wrecks: %s", among0);
            expect(helper, !edge.isEmpty(), "none comes outside the wrecks' reach");
            List<Limpet> near = edge.stream()
                    .filter(limpet -> water.fromWrecks(limpet.position()) <= kept)
                    .toList();
            expect(
                    helper,
                    near.isEmpty(),
                    "%s of %s were set out within %s of a wreck",
                    near.size(),
                    edge.size(),
                    kept);
            helper.succeed();
        });
    }

    private static boolean isLimpetLine(Component line) {
        return line.getContents() instanceof TranslatableContents said
                && said.getKey().equals("creature.deepcharter.limpet_comes");
    }

    /** What {@code times} sends to {@code pod} set out, each taken away again. */
    private static List<Limpet> sent(ServerLevel level, PodEntity pod, int times) {
        List<Limpet> all = new ArrayList<>();
        RandomSource random = RandomSource.create(2785);
        AABB about = pod.getBoundingBox().inflate(LimpetTuning.DEFAULT.areaBlocks());
        for (int n = 0; n < times; n++) {
            Limpets.send(level, pod, random);
            // entity-query: in the chunks this test forced and waited for
            level.getEntities(CreatureRegistry.LIMPET, about, limpet -> true).forEach(limpet -> {
                all.add(limpet);
                limpet.discard();
            });
        }
        return all;
    }

    /**
     * One on its way takes hold of nobody within reach of a wreck (#2785), and one already on a hull keeps its hold
     * when the pod drives up to them.
     */
    @GameTest(environment = GROUND, maxTicks = MAX_TICKS)
    public void noLimpetSealsOnByTheConvoy(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        double kept = LimpetTuning.DEFAULT.convoyBlocks();
        Water water = Water.beside(level, (int) Math.ceil(kept) + CLEAR, 30);
        Crew among = crew(helper, "LimpetAmong");
        Crew far = crew(helper, "LimpetFar");
        Crew diver = crew(helper, "LimpetDiver");
        List<PodEntity> pods = new ArrayList<>();
        int[] ticks = {-1};
        FarChunks.awaitAllEntityTicking(helper, level, water.chunks(), () -> {
            water.fill(helper);
            swimFor(level, among, water.at(4));
            swimFor(level, far, water.at(kept + CLEAR));
            // One bound for a drill just outside does not turn to a diver just inside, who would shield the drill.
            move(diver, level, water.at(kept - 1));
            diver.player().setGameMode(GameType.SURVIVAL);
            PodEntity pod = water.pod(level, kept + CLEAR - 8);
            pods.add(pod);
            PodLimpets.settle(pod, HullSpot.LEFT);
            ticks[0] = 0;
        });
        TestTicks.each(helper, () -> {
            if (ticks[0] < 0) {
                return;
            }
            int tick = ticks[0]++;
            if (tick == 2) {
                Vec3 up = water.at(8);
                pods.getFirst().setPos(up.x, up.y, up.z);
            }
            if (tick < 60) {
                return;
            }
            ticks[0] = -1;
            PodEntity pod = pods.getFirst();
            Limpet passing = Objects.requireNonNull(CreatureRegistry.LIMPET.create(level, EntitySpawnReason.EVENT));
            passing.setPos(water.at(kept + 2));
            Optional<ServerPlayer> turnsTo = Limpets.swimmerNear(level, passing, LimpetTuning.DEFAULT.personBlocks());
            boolean held = SuitLimpet.on(far.player());
            boolean taken = SuitLimpet.on(among.player());
            int grips = PodLimpets.of(pod).grips().size();
            pod.discard();
            expect(helper, turnsTo.isEmpty(), "one outside turns to a diver among the wrecks: %s", turnsTo);
            expect(helper, held, "one far from the wrecks should seal on");
            expect(helper, !taken, "one sealed on among the wrecks");
            expect(helper, grips == 1, "the hull that drove up to the wrecks should keep its one, has %s", grips);
            helper.succeed();
        });
    }

    /** Puts {@code crew} in the water at {@code at}, with a limpet beside them that has seen them. */
    private static void swimFor(ServerLevel level, Crew crew, Vec3 at) {
        move(crew, level, at);
        crew.player().setGameMode(GameType.SURVIVAL);
        Limpet limpet = Objects.requireNonNull(CreatureRegistry.LIMPET.create(level, EntitySpawnReason.EVENT));
        limpet.setPos(at.add(0, 2.5, 0));
        limpet.stir(Direction.UP, crew.player());
        limpet.swim();
        level.addFreshEntity(limpet);
    }

    /**
     * A gallery of still water in the Drowned Road, over the pods, from over the last wreck of the line out along
     * the way that leaves the others behind.
     */
    private record Water(ConvoyNine.Line line, BlockPos over, Direction out, int length) {
        static Water beside(ServerLevel level, int length, int belowTheRoof) {
            ConvoyNine.Line line = ConvoyNine.line(level);
            Zones.Span road = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.ROAD_ZONE);
            ConvoyNine.Stop last = line.stops().getLast();
            BlockPos over = new BlockPos(last.x(), road.high() - belowTheRoof, last.z());
            Direction out = Direction.Plane.HORIZONTAL.stream()
                    .max(Comparator.comparingDouble(way -> nearest(line, Vec3.atCenterOf(over.relative(way, length)))))
                    .orElseThrow();
            return new Water(line, over, out, length);
        }

        private static double nearest(ConvoyNine.Line line, Vec3 at) {
            return line.stops().stream()
                    .mapToDouble(stop -> Math.hypot(stop.x() - at.x, stop.z() - at.z))
                    .min()
                    .orElseThrow();
        }

        double fromWrecks(Vec3 at) {
            return nearest(line, at);
        }

        /** The point {@code along} blocks out from the wreck, a block over the gallery's floor. */
        Vec3 at(double along) {
            return Vec3.atBottomCenterOf(over).add(out.getStepX() * along, 0, out.getStepZ() * along);
        }

        private BlockPos corner(int along, int across, int up) {
            Direction side = out.getClockWise();
            return over.relative(out, along).relative(side, across).above(up);
        }

        List<BlockPos> chunks() {
            return IntStream.rangeClosed(-20, length + 20)
                    .boxed()
                    .flatMap(along -> Stream.of(corner(along, -6, 0), corner(along, 6, 0)))
                    .map(at -> new BlockPos(at.getX() >> 4 << 4, at.getY(), at.getZ() >> 4 << 4))
                    .distinct()
                    .toList();
        }

        void fill(GameTestHelper helper) {
            ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
            BlockPos one = corner(-18, -4, -2);
            BlockPos other = corner(length + 18, 4, 5);
            keepGround(helper, level, BlockPos.min(one, other), BlockPos.max(one, other));
            RoomCarver.carve(level, one, other, Blocks.STONE.defaultBlockState(), QUIETLY);
            RoomCarver.carve(
                    level, corner(-17, -3, -1), corner(length + 17, 3, 4), Blocks.WATER.defaultBlockState(), QUIETLY);
        }

        PodEntity pod(ServerLevel level, double along) {
            PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
            pod.setPos(at(along));
            pod.setNoGravity(true);
            level.addFreshEntity(pod);
            return pod;
        }
    }

    private static boolean said(Crew crew, String key) {
        return crew.mock().actionBarMessages().stream()
                .anyMatch(line -> line.getContents() instanceof TranslatableContents said
                        && said.getKey().equals(key));
    }

    private static void fill(ServerLevel level, BlockPos low, BlockPos high, IntFunction<Block> with) {
        BlockPos.betweenClosed(low, high)
                .forEach(at -> level.setBlock(at, with.apply(at.getY()).defaultBlockState(), QUIETLY));
    }

    private static List<BlockPos> nodes(ServerLevel level, Zones.Span basin, ConvoyNine.Stop head) {
        List<BlockPos> nodes = new ArrayList<>();
        for (int y = basin.low(); y <= basin.high(); y++) {
            BlockPos at = new BlockPos(head.x(), y, head.z());
            if (level.getBlockState(at).is(LayerBlocks.LYMPHIUM_NODE)) {
                nodes.add(at);
            }
        }
        return nodes;
    }

    /** A ping within reach of the head is answered with the hymn and the way there; one out of reach is not. */
    @GameTest
    public void aPingNearTheConvoyIsAnsweredWithTheHymnAndTheWay(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        Zones.Span road = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.ROAD_ZONE);
        BlockPos head = ConvoyNine.head(level, road.high());
        Crew crew = crew(helper, "HymnNavigator");
        PodEntity pod = helper.spawn(PodRegistry.PROSPECTOR, new Vec3(3, 2, 3));
        expect(helper, crew.player().startRiding(pod), "the crew boards");
        ping(level, pod, Vec3.atCenterOf(head).add(WreckTuning.DEFAULT.convoyAnswers() + 10, 0, 0));
        ping(level, pod, Vec3.atCenterOf(head).add(100, 0, 0));
        // The mock reads its messages on its own tick, so they lag by one.
        helper.runAfterDelay(5, () -> {
            expect(
                    helper,
                    answers(crew).size() == 1,
                    "one answer to a ping near the head and none to one too far off: %s",
                    answers(crew));
            Object[] said = ((TranslatableContents) answers(crew).getFirst().getContents()).getArgs();
            expect(
                    helper,
                    said[0].equals(100) && said[1].equals("W"),
                    "the head lies 100 m to the west, the line says %s m %s",
                    said[0],
                    said[1]);
            pod.ejectPassengers();
            pod.discard();
            helper.succeed();
        });
    }

    /** A pod that pings on the move does not lay one round of the hymn over another. */
    @GameTest
    public void aCrewThatPingsOnTheMoveHearsOneHymn(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        Zones.Span road = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.ROAD_ZONE);
        Vec3 from = Vec3.atCenterOf(ConvoyNine.head(level, road.high())).add(100, 0, 0);
        Crew crew = crew(helper, "HymnMover");
        PodEntity pod = helper.spawn(PodRegistry.PROSPECTOR, new Vec3(3, 2, 3));
        crew.mock().teleportTo(level, from, 0f, 0f);
        for (int ping = 0; ping < 3; ping++) {
            ping(level, pod, from.add(-12 * ping, 0, 0));
        }
        // Nothing loads the chunk the crew is in, and a mock in one that is not loaded does not read by itself.
        crew.mock().readSent();
        long heard = crew.mock().soundsInTheWorld().stream()
                .filter(DeepSound.HYMN_CONVOY.event().location()::equals)
                .count();
        expect(helper, heard == 1, "three pings on the move bring one hymn, %s were heard", heard);
        pod.discard();
        helper.succeed();
    }

    private static void ping(ServerLevel level, PodEntity pod, Vec3 from) {
        SonarEvents.PINGED.invoker().onPinged(new SonarPing(pod, level, from, 32, 48));
    }

    private static List<Component> answers(Crew crew) {
        return crew.mock().actionBarMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents said
                        && said.getKey().equals("message.deepcharter.convoy.answer"))
                .toList();
    }

    private static void next(GameTestHelper helper, int[] phase, long[] since) {
        phase[0]++;
        since[0] = helper.getTick();
    }

    /** The one Hauler at the head: with two of them there no test could say which it means. */
    private static PodEntity only(GameTestHelper helper, List<PodEntity> there) {
        expect(helper, there.size() == 1, "one Hauler lies at the head, %s do", there.size());
        return there.getFirst();
    }

    private static boolean arrived(GameTestHelper helper, List<PodEntity> there, long waited, String who) {
        expect(helper, there.size() <= 1, "one Hauler lies at the head, %s do", there.size());
        if (there.isEmpty() && waited > LOOKS) {
            throw failure(helper, "no Hauler was set at the head for %s in %s ticks", who, waited);
        }
        return !there.isEmpty();
    }

    private static void expectFound(GameTestHelper helper, PodEntity found, BlockPos head) {
        expect(
                helper,
                Wrecks.isWreck(found)
                        && PodComponents.registration(found).isEmpty()
                        && Math.abs(found.getX() - head.getX()) < 0.01
                        && Math.abs(found.getZ() - head.getZ()) < 0.01
                        && Math.abs(found.getY() - head.getY()) < 6
                        && found.level().getFluidState(found.blockPosition()).isSource(),
                "an unowned wreck lies in the water at the head %s, it is at %s, owned %s",
                head,
                found.position(),
                PodComponents.registration(found).isPresent());
    }

    /** Whether a finder 100 blocks east of the head reads it: another wreck in range is not what these tests ask. */
    private static boolean atTheHead(WreckLocator.Reading reading) {
        return reading.found() && reading.dx() == -100 && reading.dz() == 0;
    }

    private static void expectAwaited(GameTestHelper helper, WreckLocator.Reading reading) {
        expect(
                helper,
                reading.found()
                        && reading.dx() == -100
                        && reading.dz() == 0
                        && reading.whose() == WreckLocator.Whose.NOBODY
                        && reading.chassis().equals(Optional.of(Chassis.HAULER.id())),
                "a locator finds the head's Hauler 100 blocks west before anyone has been there, it reads %s",
                reading);
    }

    private static List<PodEntity> haulers(ServerLevel level, BlockPos head) {
        return level.getEntitiesOfClass(
                PodEntity.class,
                new AABB(head).inflate(12, 30, 12),
                pod -> pod.chassis().equals(Chassis.HAULER));
    }

    private static void move(Crew crew, ServerLevel level, Vec3 to) {
        crew.player().teleportTo(level, to.x, to.y, to.z, Set.of(), 0f, 0f, false);
    }

    private static void use(GameTestHelper helper, BlockPos at, Crew crew) {
        BlockPos pos = helper.absolutePos(at);
        BlockState state = helper.getLevel().getBlockState(pos);
        state.useWithoutItem(
                helper.getLevel(), crew.player(), new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
    }

    private static void expectHeld(GameTestHelper helper, Crew crew, int count, String why) {
        int held = crew.player().getInventory().countItem(LayerItems.LYMPHIUM);
        expect(helper, held == count, "%s: the pack holds %s, not %s", why, held, count);
    }

    /** A player on a charter of their own, in creative so that the drowned road does them no harm. */
    private record Crew(MockPlayer mock, CharterId charter) {
        ServerPlayer player() {
            return mock.player();
        }
    }

    private static Crew crew(GameTestHelper helper, String name) {
        MinecraftServer server = helper.getLevel().getServer();
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.CREATIVE);
        return new Crew(mock, TestCharters.found(helper, server, mock.player()));
    }
}
