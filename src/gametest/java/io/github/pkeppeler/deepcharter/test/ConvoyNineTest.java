package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.charter.Charters;
import io.github.pkeppeler.deepcharter.handbook.NoteBlock;
import io.github.pkeppeler.deepcharter.layer.ConvoyNine;
import io.github.pkeppeler.deepcharter.layer.DrownedPodBlock;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.layer.LayerChain;
import io.github.pkeppeler.deepcharter.layer.LayerItems;
import io.github.pkeppeler.deepcharter.layer.LymphiumNodeBlock;
import io.github.pkeppeler.deepcharter.layer.Zones;
import io.github.pkeppeler.deepcharter.layer.gen.ConvoyNineFeature;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.Serials;
import io.github.pkeppeler.deepcharter.pod.SonarEvents;
import io.github.pkeppeler.deepcharter.pod.SonarPing;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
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
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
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
     * water; the head's clearing with room for a Hauler and the two Notes; and one Lymphium node on the Basin's floor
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

    private static final AtomicInteger CHARTERS = new AtomicInteger();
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
        finder.setPos(Vec3.atCenterOf(head).add(200, 0, 0));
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
                                !WreckLocator.locate(level, finder).found(),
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
            helper.succeed();
        } finally {
            hauler.discard();
        }
    }

    /** The drill stops on what it may not take, and says why each time the pilot holds it there (#2550). */
    @GameTest(maxTicks = 300)
    public void theDrillSaysWhyItTakesNeitherADrownedPodNorTheNode(GameTestHelper helper) {
        BlockPos under = new BlockPos(3, 1, 3);
        PodEntity pod = helper.spawn(PodRegistry.POD, new Vec3(3, 2, 3));
        MockPlayer pilot = MockPlayers.join(helper, "ConvoyDriller");
        pod.setFuel(5f);
        expect(helper, pilot.player().startRiding(pod), "the pilot boards");
        Map<Block, String> lines = Map.of(
                LayerBlocks.DROWNED_POD, "message.deepcharter.convoy.drill",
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
     * place.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 2 * LOOKS)
    public void aBasinWithNoNodeGetsOne(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, ConvoyNine.LAYER);
        Zones.Span basin = Zones.span(TestLayers.band(level, ConvoyNine.LAYER), ConvoyNine.BASIN_ZONE);
        ConvoyNine.Stop head = ConvoyNine.line(level).head();
        ChunkPos chunk = head.chunk();
        Crew crew = crew(helper, "NodeMender");
        boolean[] taken = {false};
        long[] since = {0};
        FarChunks.whenBlocksLoaded(helper, List.of(new FarChunks.At(level, chunk.x(), chunk.z())), () -> {
            int y = nodes(level, basin, head).getFirst().getY();
            level.setBlockAndUpdate(new BlockPos(head.x(), y, head.z()), Blocks.WATER.defaultBlockState());
            move(crew, level, new Vec3(head.x() + 3.5, y + 1, head.z() + 0.5));
            taken[0] = true;
            since[0] = helper.getTick();
        });
        TestTicks.each(helper, () -> {
            if (!taken[0]) {
                return;
            }
            List<BlockPos> nodes = nodes(level, basin, head);
            if (nodes.size() == 1) {
                helper.succeed();
            } else if (helper.getTick() - since[0] > LOOKS) {
                throw failure(helper, "the node did not come back, there are %s", nodes);
            }
        });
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

    private static void expectAwaited(GameTestHelper helper, WreckLocator.Reading reading) {
        expect(
                helper,
                reading.found()
                        && reading.dx() == -200
                        && reading.dz() == 0
                        && reading.whose() == WreckLocator.Whose.NOBODY
                        && reading.chassis().equals(Optional.of(Chassis.HAULER.id())),
                "a locator finds the head's Hauler 200 blocks west before anyone has been there, it reads %s",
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
        if (Charters.found(server, mock.player().getUUID(), "Convoy " + CHARTERS.incrementAndGet())
                .isPresent()) {
            throw failure(helper, "founding a charter should succeed");
        }
        return new Crew(
                mock,
                Charters.charterOfOrThrow(server, mock.player().getUUID())
                        .orElseThrow()
                        .id());
    }
}
