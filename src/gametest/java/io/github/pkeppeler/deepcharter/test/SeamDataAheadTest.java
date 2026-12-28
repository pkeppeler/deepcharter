package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;
import static io.github.pkeppeler.deepcharter.test.support.SeamSite.HOLD_HEIGHT;
import static io.github.pkeppeler.deepcharter.test.support.SeamSite.MAX_TICKS;

import io.github.pkeppeler.deepcharter.layer.LayerTuning;
import io.github.pkeppeler.deepcharter.layer.LightSync;
import io.github.pkeppeler.deepcharter.layer.SeamChunkPayload;
import io.github.pkeppeler.deepcharter.layer.SeamDiscardPayload;
import io.github.pkeppeler.deepcharter.layer.SeamMissedPayload;
import io.github.pkeppeler.deepcharter.layer.SeamPreparePayload;
import io.github.pkeppeler.deepcharter.layer.SeamSender;
import io.github.pkeppeler.deepcharter.test.mixin.ChunkMapAccess;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LightEngineGate;
import io.github.pkeppeler.deepcharter.test.support.MockClientLight;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PlayerTicketGate;
import io.github.pkeppeler.deepcharter.test.support.SeamSite;
import io.github.pkeppeler.deepcharter.test.support.SeamSite.Run;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests of the data sent ahead of a crossing (#1185, ADR 0089) on the shipped layer_1 to layer_2 crossing: a rider whose
 * client has the seam channels is sent a prepare and then the arrival area's chunks, nearest the vehicle first and within a byte budget
 * a tick; a retreat discards, a recentre keeps what is still in the area, and a rider without the channels gets nothing. Each test has
 * its own site, a thousand blocks from the next, and none shares one with {@link SeamStreamingTest}.
 */
public class SeamDataAheadTest {
    /** The first site index of this class: {@link SeamStreamingTest} uses the ones below it. */
    private static final int FIRST_INDEX = 20;
    /** Ticks a negative case watches for a payload that must not come. */
    private static final int WATCH_TICKS = 40;

    /** A mock whose client announced the three seam channels the server sends. */
    private static MockPlayer joinWithChannels(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.announceChannel(SeamPreparePayload.TYPE);
        mock.announceChannel(SeamChunkPayload.TYPE);
        mock.announceChannel(SeamDiscardPayload.TYPE);
        return mock;
    }

    private static Map<ChunkPos, Integer> chunkCounts(MockPlayer mock) {
        Map<ChunkPos, Integer> counts = new HashMap<>();
        for (SeamChunkPayload payload : mock.payloadsOf(SeamChunkPayload.class)) {
            counts.merge(new ChunkPos(payload.chunk().x(), payload.chunk().z()), 1, Integer::sum);
        }
        return counts;
    }

    /** Chunks the server sends ahead: the square of {@link SeamSender#SEND_RADIUS}, since the ticket's outermost ring is not sendable. */
    private static final int SENT_CHUNKS = (2 * SeamSender.SEND_RADIUS + 1) * (2 * SeamSender.SEND_RADIUS + 1);

    /** The positions sent ahead for the arrival area of {@code centre}. */
    private static Set<ChunkPos> area(ChunkPos centre) {
        int radius = SeamSender.SEND_RADIUS;
        Set<ChunkPos> positions = new HashSet<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                positions.add(new ChunkPos(centre.x() + dx, centre.z() + dz));
            }
        }
        return positions;
    }

    private static int distanceSquared(ChunkPos centre, ChunkPos pos) {
        int dx = pos.x() - centre.x();
        int dz = pos.z() - centre.z();
        return dx * dx + dz * dz;
    }

    /**
     * A rider held inside the floor margin is sent one prepare naming layer 2, then each chunk of the arrival area once, in layer 2's
     * dimension, and the prepare comes before every chunk.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void preparePrecedesEveryArrivalChunkSentOnce(GameTestHelper helper) {
        Run run = Run.of(helper, FIRST_INDEX);
        MockPlayer mock = joinWithChannels(helper, "seam-data-prepare");
        run.stage(
                () -> {
                    run.site().carveShaft(run.site().x(), HOLD_HEIGHT + 2);
                    mock.teleportTo(run.site().one(), run.site().at(HOLD_HEIGHT), 0, 0);
                },
                ticks -> {
                    if (mock.payloadsOf(SeamChunkPayload.class).size() < SENT_CHUNKS) {
                        return;
                    }
                    List<SeamPreparePayload> prepares = mock.payloadsOf(SeamPreparePayload.class);
                    expect(helper, prepares.size() == 1, "expected one prepare, got %s", prepares);
                    SeamPreparePayload prepare = prepares.get(0);
                    expect(
                            helper,
                            prepare.dimension().equals(run.site().two().dimension())
                                    && prepare.centre().equals(run.site().centre())
                                    && prepare.seedHash()
                                            == BiomeManager.obfuscateSeed(
                                                    run.site().two().getSeed())
                                    && prepare.seaLevel() == run.site().two().getSeaLevel(),
                            "the prepare does not describe layer 2 under the vehicle: %s",
                            prepare);
                    List<CustomPacketPayload> seam = mock.payloadsOf(CustomPacketPayload.class).stream()
                            .filter(payload ->
                                    payload instanceof SeamPreparePayload || payload instanceof SeamChunkPayload)
                            .toList();
                    expect(
                            helper,
                            seam.get(0) instanceof SeamPreparePayload,
                            "the first seam payload is %s, not the prepare",
                            seam.get(0));
                    Map<ChunkPos, Integer> counts = chunkCounts(mock);
                    expect(
                            helper,
                            counts.keySet().equals(area(run.site().centre()))
                                    && counts.values().stream().allMatch(count -> count == 1),
                            "the chunks sent are not the arrival area once each: %s",
                            counts);
                    expect(
                            helper,
                            mock.payloadsOf(SeamChunkPayload.class).stream()
                                    .allMatch(payload -> payload.dimension()
                                            .equals(run.site().two().dimension())),
                            "a chunk payload names another dimension than layer 2");
                    expect(
                            helper,
                            mock.player().level() == run.site().one(),
                            "the mock left layer 1 while it was sent the area");
                    helper.succeed();
                });
    }

    /**
     * Each tick sends the nearest unsent chunks, and stops once the estimated bytes reach the tick's budget: the chunks of one tick but its
     * last add up to less than the budget. The chunks come in the order of their distance from the centre. The whole area takes more than a
     * tick.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void chunksGoNearestFirstWithinTheByteBudget(GameTestHelper helper) {
        Run run = Run.of(helper, FIRST_INDEX + 1);
        MockPlayer mock = joinWithChannels(helper, "seam-data-budget");
        List<Integer> perTick = new ArrayList<>();
        int[] seen = {0};
        run.stage(
                () -> {
                    run.site().carveShaft(run.site().x(), HOLD_HEIGHT + 2);
                    mock.teleportTo(run.site().one(), run.site().at(HOLD_HEIGHT), 0, 0);
                },
                ticks -> {
                    List<SeamChunkPayload> sent = mock.payloadsOf(SeamChunkPayload.class);
                    if (sent.size() > seen[0]) {
                        perTick.add(sent.size() - seen[0]);
                        seen[0] = sent.size();
                    }
                    if (sent.size() < SENT_CHUNKS) {
                        return;
                    }
                    int budget = LayerTuning.DEFAULT.seamBytesPerTick();
                    int index = 0;
                    for (int count : perTick) {
                        int bytes = 0;
                        for (int i = 0; i < count - 1; i++) {
                            bytes += SeamSender.estimatedBytes(
                                    sent.get(index + i).chunk());
                        }
                        expect(
                                helper,
                                bytes < budget,
                                "a tick sent %d chunks, %d estimated bytes before its last, over the budget %d",
                                count,
                                bytes,
                                budget);
                        index += count;
                    }
                    expect(
                            helper,
                            perTick.size() >= 2,
                            "the whole area went in one tick, so the budget bounded nothing: %s",
                            perTick);
                    List<ChunkPos> order = sent.stream()
                            .map(payload -> new ChunkPos(
                                    payload.chunk().x(), payload.chunk().z()))
                            .toList();
                    for (int i = 1; i < order.size(); i++) {
                        expect(
                                helper,
                                distanceSquared(run.site().centre(), order.get(i - 1))
                                        <= distanceSquared(run.site().centre(), order.get(i)),
                                "chunk %s was sent before the nearer %s",
                                order.get(i - 1),
                                order.get(i));
                    }
                    helper.succeed();
                });
    }

    /** A rider that climbs out of the zone before the area is whole is sent a discard for layer 2, and no chunk after it. */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRetreatSendsDiscardAndStops(GameTestHelper helper) {
        Run run = Run.of(helper, FIRST_INDEX + 2);
        int outside = LayerTuning.DEFAULT.seamFloorMargin() + 16;
        MockPlayer mock = joinWithChannels(helper, "seam-data-retreat");
        int[] retreatedAt = {-1};
        int[] chunksAtDiscard = {-1};
        run.stage(
                List.of(
                        BlockPos.containing(run.site().at(HOLD_HEIGHT)),
                        BlockPos.containing(run.site().at(outside))),
                () -> {
                    run.site().carveShaft(run.site().x(), outside + 2);
                    mock.teleportTo(run.site().one(), run.site().at(HOLD_HEIGHT), 0, 0);
                },
                ticks -> {
                    if (retreatedAt[0] < 0) {
                        if (!mock.payloadsOf(SeamChunkPayload.class).isEmpty()) {
                            expect(
                                    helper,
                                    mock.payloadsOf(SeamChunkPayload.class).size() < SENT_CHUNKS,
                                    "the area was whole before the retreat");
                            mock.player().setPos(run.site().at(outside));
                            retreatedAt[0] = ticks;
                        }
                        return;
                    }
                    List<SeamDiscardPayload> discards = mock.payloadsOf(SeamDiscardPayload.class);
                    if (discards.isEmpty()) {
                        return;
                    }
                    if (chunksAtDiscard[0] < 0) {
                        expect(
                                helper,
                                discards.size() == 1
                                        && discards.get(0)
                                                .dimension()
                                                .equals(run.site().two().dimension()),
                                "expected one discard of layer 2, got %s",
                                discards);
                        chunksAtDiscard[0] =
                                mock.payloadsOf(SeamChunkPayload.class).size();
                        return;
                    }
                    expect(
                            helper,
                            mock.payloadsOf(SeamChunkPayload.class).size() == chunksAtDiscard[0],
                            "a chunk was sent after the discard");
                    if (ticks - retreatedAt[0] >= WATCH_TICKS) {
                        helper.succeed();
                    }
                });
    }

    /**
     * A vehicle that moves two chunks sideways recentres the area: the rider is sent a second prepare with the new centre, no discard, and
     * only the chunks of the new area it does not hold, so what lies in both areas is sent once.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aRecentreKeepsSentChunksStillInTheArea(GameTestHelper helper) {
        Run run = Run.of(helper, FIRST_INDEX + 3);
        double movedX = run.site().x() + 32;
        ChunkPos moved =
                ChunkPos.containing(BlockPos.containing(movedX, 0, run.site().z()));
        MockPlayer mock = joinWithChannels(helper, "seam-data-recentre");
        int[] movedAt = {-1};
        run.stage(
                List.of(
                        BlockPos.containing(run.site().at(HOLD_HEIGHT)),
                        BlockPos.containing(
                                movedX,
                                run.site().floorY() + HOLD_HEIGHT,
                                run.site().z())),
                () -> {
                    run.site().carveShaft(run.site().x(), HOLD_HEIGHT + 2);
                    run.site().carveShaft(movedX, HOLD_HEIGHT + 2);
                    mock.teleportTo(run.site().one(), run.site().at(HOLD_HEIGHT), 0, 0);
                },
                ticks -> {
                    if (movedAt[0] < 0) {
                        if (mock.payloadsOf(SeamChunkPayload.class).size() >= SENT_CHUNKS) {
                            mock.player()
                                    .setPos(
                                            movedX,
                                            run.site().floorY() + HOLD_HEIGHT,
                                            run.site().z());
                            movedAt[0] = ticks;
                        }
                        return;
                    }
                    Set<ChunkPos> wanted = new HashSet<>(area(run.site().centre()));
                    wanted.addAll(area(moved));
                    if (chunkCounts(mock).size() < wanted.size()) {
                        return;
                    }
                    List<SeamPreparePayload> prepares = mock.payloadsOf(SeamPreparePayload.class);
                    expect(
                            helper,
                            prepares.size() == 2 && prepares.get(1).centre().equals(moved),
                            "expected a second prepare centred on %s, got %s",
                            moved,
                            prepares);
                    expect(helper, mock.payloadsOf(SeamDiscardPayload.class).isEmpty(), "a recentre sent a discard");
                    Map<ChunkPos, Integer> counts = chunkCounts(mock);
                    expect(
                            helper,
                            counts.keySet().equals(wanted)
                                    && counts.values().stream().allMatch(count -> count == 1),
                            "a chunk in both areas was sent twice, or one is missing: %s",
                            counts);
                    helper.succeed();
                });
    }

    /**
     * A client that announced none of the seam channels is sent no payload, however long it hangs over the floor, and the crossing then
     * sends it the whole arrival area the vanilla way, each chunk once.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void aClientWithoutTheChannelGetsNothingAndAFullResend(GameTestHelper helper) {
        Run run = Run.of(helper, FIRST_INDEX + 4);
        MockPlayer mock = MockPlayers.join(helper, "seam-data-plain");
        mock.setViewDistance(LayerTuning.DEFAULT.seamRadius() + 1);
        int[] watchedFrom = {-1};
        run.stage(
                () -> {
                    run.site().carveShaft(run.site().x(), HOLD_HEIGHT + 2);
                    mock.teleportTo(run.site().one(), run.site().at(HOLD_HEIGHT), 0, 0);
                },
                ticks -> {
                    if (watchedFrom[0] < 0) {
                        if (run.arrivalReady()) {
                            watchedFrom[0] = ticks;
                        }
                        return;
                    }
                    List<CustomPacketPayload> all = mock.payloadsOf(CustomPacketPayload.class);
                    expect(
                            helper,
                            all.stream()
                                    .noneMatch(payload -> payload instanceof SeamPreparePayload
                                            || payload instanceof SeamChunkPayload
                                            || payload instanceof SeamDiscardPayload),
                            "a client without the channels was sent seam payloads: %s",
                            all);
                    if (!TestLayers.isInDimensionOf(mock.player(), 2)) {
                        if (ticks - watchedFrom[0] >= WATCH_TICKS) {
                            mock.player()
                                    .setPos(
                                            run.site().x(),
                                            run.site().floorY() - 1,
                                            run.site().z());
                        }
                        return;
                    }
                    Set<ChunkPos> sent = mock.chunksSentIn(run.site().two().dimension());
                    if (!sent.containsAll(area(run.site().centre()))) {
                        return;
                    }
                    for (ChunkPos pos : area(run.site().centre())) {
                        expect(
                                helper,
                                mock.timesSentIn(run.site().two().dimension(), pos) == 1,
                                "the crossing sent %s %d times",
                                pos,
                                mock.timesSentIn(run.site().two().dimension(), pos));
                    }
                    helper.succeed();
                });
    }

    /**
     * Two riders of the same site stream independently: the one whose client has the channels gets the prepare and the area, the other
     * gets nothing, and neither's state touches the other's.
     */
    @GameTest(maxTicks = MAX_TICKS)
    public void twoRidersStreamIndependently(GameTestHelper helper) {
        Run run = Run.of(helper, FIRST_INDEX + 5);
        MockPlayer with = joinWithChannels(helper, "seam-data-with");
        MockPlayer without = MockPlayers.join(helper, "seam-data-without");
        run.stage(
                () -> {
                    run.site().carveShaft(run.site().x(), HOLD_HEIGHT + 2);
                    with.teleportTo(run.site().one(), run.site().at(HOLD_HEIGHT), 0, 0);
                    without.teleportTo(run.site().one(), run.site().at(HOLD_HEIGHT), 0, 0);
                },
                ticks -> {
                    if (with.payloadsOf(SeamChunkPayload.class).size() < SENT_CHUNKS) {
                        expect(
                                helper,
                                without.payloadsOf(CustomPacketPayload.class).stream()
                                        .noneMatch(payload -> payload instanceof SeamPreparePayload
                                                || payload instanceof SeamChunkPayload),
                                "the rider without the channels was sent seam payloads");
                        return;
                    }
                    expect(
                            helper,
                            chunkCounts(with).keySet().equals(area(run.site().centre()))
                                    && with.payloadsOf(SeamPreparePayload.class).size() == 1,
                            "the rider with the channels did not get the area once");
                    expect(
                            helper,
                            without.payloadsOf(SeamChunkPayload.class).isEmpty()
                                    && without.payloadsOf(SeamPreparePayload.class)
                                            .isEmpty(),
                            "the rider without the channels was sent seam payloads");
                    helper.succeed();
                });
    }

    /** A crossing test's limit: the arrival area's wait and the wait for the area's light to settle, each its own. */
    private static final int CROSSING_MAX_TICKS = MAX_TICKS + FarChunks.AWAIT_BUDGET_TICKS;

    /** Chunks out from the arrival that a crossing test's mock asks the server for: the area sent ahead and a ring beyond it. */
    private static final int CROSSING_VIEW = SeamSender.SEND_RADIUS + 2;

    /**
     * A mock held over the floor with the seam channels, sent the whole area ahead, then dropped through the floor:
     * {@code beforeDrop} runs once the area is sent and {@code LightSync} settles the light of none of its chunks, on
     * the tick before the drop, and {@code afterArrival} on each tick from the first one in layer 2, with the ticks
     * since, and ends the test.
     *
     * <p>The light wait keeps a crossing test's sends to the carve's (#1985): a chunk whose light {@code LightSync}
     * settles at the crossing is skipped only by handing its watch the rider's copy (#1997), which the watched
     * crossing test covers. The wait ends in wall time under its own deadline.
     */
    private static void crossingScenario(
            GameTestHelper helper, int index, String name, Consumer<Run> beforeDrop, AfterArrival afterArrival) {
        crossings(
                helper,
                index,
                List.of(name),
                1,
                null,
                (run, mocks) -> {
                    beforeDrop.accept(run);
                    return run;
                },
                (run, mocks, state, ticks) -> {
                    afterArrival.on(run, mocks.get(0), ticks);
                    return false;
                });
    }

    /**
     * Crossings as {@link #crossingScenario}, of every mock of {@code names} together, for {@code rounds} rounds. The
     * mocks are held over the floor until each has been sent the area, then dropped on one tick. {@code beforeDrop}
     * runs on the tick before each drop and returns the round's state, which {@code afterArrival} gets on each tick
     * once every mock is in layer 2. When {@code afterArrival} ends a round and rounds are left, the mocks are
     * teleported back over the floor for the next; after the last, the test succeeds. With {@code watchedUntilArrival}
     * non-null, the drop does not wait for the light to settle: the set is cleared before each {@code beforeDrop}, and
     * from then until the arrival each chunk of the area {@code LightSync} watches is added to it.
     */
    private static <T> void crossings(
            GameTestHelper helper,
            int index,
            List<String> names,
            int rounds,
            @Nullable Set<ChunkPos> watchedUntilArrival,
            BeforeDrop<T> beforeDrop,
            AfterArrivalOfAll<T> afterArrival) {
        Run run = Run.of(helper, index);
        List<MockPlayer> mocks =
                names.stream().map(name -> joinWithChannels(helper, name)).toList();
        mocks.forEach(mock -> mock.setViewDistance(CROSSING_VIEW));
        Crossing<T> crossing = new Crossing<>(run, mocks, rounds, watchedUntilArrival, beforeDrop, afterArrival);
        run.stage(
                () -> {
                    run.site().carveShaft(run.site().x(), HOLD_HEIGHT + 2);
                    crossing.holdOverTheFloor();
                },
                crossing::step);
    }

    /** What a run of {@link #crossings} does on the tick before a drop: returns the round's state. */
    @FunctionalInterface
    private interface BeforeDrop<T> {
        T before(Run run, List<MockPlayer> mocks);
    }

    /** What a run of {@link #crossings} checks on each tick from the arrival; true ends the round. */
    @FunctionalInterface
    private interface AfterArrivalOfAll<T> {
        boolean on(Run run, List<MockPlayer> mocks, T round, int ticksSinceArrival);
    }

    /** A run of {@link #crossings}: its round, where the round is, and how many seam chunks each mock had before it. */
    private static final class Crossing<T> {
        private enum Phase {
            /** Held over the floor until each mock has the area. */
            HELD,
            /** Dropped through the floor on this tick. */
            DROP,
            /** Falling, then in layer 2. */
            FALLING
        }

        private final Run run;
        private final List<MockPlayer> mocks;
        private final int rounds;
        private final @Nullable Set<ChunkPos> watched;
        private final BeforeDrop<T> beforeDrop;
        private final AfterArrivalOfAll<T> afterArrival;
        private final int[] sentBefore;

        private int round;
        private Phase phase = Phase.HELD;
        private int arrivedAt = -1;
        private FarChunks.Deadline settled = FarChunks.deadline();
        private @Nullable T state;

        Crossing(
                Run run,
                List<MockPlayer> mocks,
                int rounds,
                @Nullable Set<ChunkPos> watched,
                BeforeDrop<T> beforeDrop,
                AfterArrivalOfAll<T> afterArrival) {
            this.run = run;
            this.mocks = mocks;
            this.rounds = rounds;
            this.watched = watched;
            this.beforeDrop = beforeDrop;
            this.afterArrival = afterArrival;
            this.sentBefore = new int[mocks.size()];
        }

        void holdOverTheFloor() {
            for (int i = 0; i < mocks.size(); i++) {
                sentBefore[i] = mocks.get(i).payloadsOf(SeamChunkPayload.class).size();
                mocks.get(i).teleportTo(run.site().one(), run.site().at(HOLD_HEIGHT), 0, 0);
            }
        }

        void step(int ticks) {
            switch (phase) {
                case HELD -> waitToDrop();
                case DROP -> {
                    recordWatched();
                    mocks.forEach(mock -> mock.player()
                            .setPos(
                                    run.site().x(),
                                    run.site().floorY() - 1,
                                    run.site().z()));
                    phase = Phase.FALLING;
                }
                case FALLING -> {
                    recordWatched();
                    if (mocks.stream().allMatch(mock -> TestLayers.isInDimensionOf(mock.player(), 2))) {
                        arrived(ticks);
                    }
                }
            }
        }

        private void waitToDrop() {
            for (int i = 0; i < mocks.size(); i++) {
                if (mocks.get(i).payloadsOf(SeamChunkPayload.class).size() - sentBefore[i] < SENT_CHUNKS) {
                    return;
                }
            }
            List<ChunkPos> settling = watchedIn(run);
            boolean drop = watched != null || settling.isEmpty();
            settled.await(
                    run.helper(),
                    run.site().two(),
                    drop,
                    () -> "the light of the area sent ahead is still being settled in " + settling);
            if (!drop) {
                return;
            }
            if (watched != null) {
                watched.clear();
            }
            state = beforeDrop.before(run, mocks);
            phase = Phase.DROP;
            recordWatched();
        }

        private void arrived(int ticks) {
            if (arrivedAt < 0) {
                arrivedAt = ticks;
            }
            mocks.forEach(MockPlayer::confirmDimensionChange);
            T current = Objects.requireNonNull(state, "set before the drop");
            if (!afterArrival.on(run, mocks, current, ticks - arrivedAt)) {
                return;
            }
            if (round + 1 == rounds) {
                run.helper().succeed();
            } else {
                round++;
                phase = Phase.HELD;
                arrivedAt = -1;
                settled = FarChunks.deadline();
                state = null;
                holdOverTheFloor();
            }
        }

        /** Adds the area's watched chunks to the set, if the run keeps one, until every mock is in layer 2. */
        private void recordWatched() {
            if (watched != null && !mocks.stream().allMatch(mock -> TestLayers.isInDimensionOf(mock.player(), 2))) {
                watched.addAll(watchedIn(run));
            }
        }
    }

    /** The chunks of the area sent ahead whose light {@code LightSync} is settling now. */
    private static List<ChunkPos> watchedIn(Run run) {
        return area(run.site().centre()).stream()
                .filter(pos -> LightSync.watching(run.site().two(), pos))
                .toList();
    }

    /** What a crossing scenario checks on each tick from the arrival. */
    @FunctionalInterface
    private interface AfterArrival {
        void on(Run run, MockPlayer mock, int ticksSinceArrival);
    }

    /** Ticks after the arrival at which a crossing test reads what the server sent: the vanilla sends of the new view are done. */
    private static final int SETTLE_TICKS = 40;

    /**
     * A crossing of a rider that was sent the area ahead is followed by no forget of layer 1's chunks: a forget names a position, and
     * layers share x and z, so one after the respawn would drop a chunk of the background level the client adopts. Vanilla sends none on
     * a change of dimension (the player is removed from its old level when {@code dropChunk} runs, and a removed player is not alive);
     * this guards that against a change of vanilla.
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS)
    public void aCrossingSendsNoForgetAfterTheRespawn(GameTestHelper helper) {
        crossingScenario(helper, FIRST_INDEX + 6, "seam-data-forget", run -> {}, (run, mock, ticks) -> {
            if (ticks < SETTLE_TICKS) {
                return;
            }
            expect(
                    helper,
                    mock.forgetsAfterRespawn().isEmpty(),
                    "the crossing told the client to forget %d chunks after the respawn: %s",
                    mock.forgetsAfterRespawn().size(),
                    mock.forgetsAfterRespawn());
            helper.succeed();
        });
    }

    /**
     * A crossing made when {@code LightSync} settles no light in the area ({@link #crossingScenario}) sends again only
     * the chunks near the pocket, which the carve changed and the light of which is still settling: at least 40 of the
     * 49 chunks sent ahead are not sent a second time, and each that is, once, within a chunk of the pocket column.
     * (The test server's view distance is the area's radius, so no chunk outside the area is in view to check.)
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS)
    public void aCrossingDoesNotResendPreSentChunks(GameTestHelper helper) {
        crossingScenario(helper, FIRST_INDEX + 8, "seam-data-skip", run -> {}, (run, mock, ticks) -> {
            ChunkPos pocket = mock.player().chunkPosition();
            ResourceKey<Level> two = run.site().two().dimension();
            Set<ChunkPos> ahead = area(run.site().centre());
            if (ticks < SETTLE_TICKS) {
                return;
            }
            List<ChunkPos> resent =
                    ahead.stream().filter(pos -> mock.timesSentIn(two, pos) > 0).toList();
            expect(
                    helper,
                    ahead.size() - resent.size() >= 40,
                    "the crossing sent %d of the %d chunks sent ahead again: %s",
                    resent.size(),
                    ahead.size(),
                    resent);
            for (ChunkPos pos : resent) {
                expect(
                        helper,
                        Math.max(Math.abs(pos.x() - pocket.x()), Math.abs(pos.z() - pocket.z())) <= 1
                                && mock.timesSentIn(two, pos) == 1,
                        "the chunk %s, %d from the pocket column's %s, was sent %d times at the crossing",
                        pos,
                        Math.max(Math.abs(pos.x() - pocket.x()), Math.abs(pos.z() - pocket.z())),
                        pocket,
                        mock.timesSentIn(two, pos));
            }
            helper.succeed();
        });
    }

    /**
     * A crossing made while {@code LightSync} settles the light of part of the area keeps the rider's copies of those
     * chunks (#1997): none is sent again, and each chunk's watch sends the rider a light packet where the published
     * light is not the light its copy carried. {@link WatchedRound} holds the corner's 3x3 past the arrival, arms a
     * ring offer on the corner and changes the corner's light with no block change.
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS + FarChunks.AWAIT_BUDGET_TICKS)
    public void aCrossingWhileLightIsSettlingKeepsTheWatchedCopiesAndSendsTheirLight(GameTestHelper helper) {
        watchedCrossings(helper, FIRST_INDEX + 15, List.of("seam-data-watched"), 1);
    }

    /**
     * Two riders crossing together while light is settling each keep their copies and end with the published light:
     * they were sent the same payloads, built once a tick, and each has its own record of the light those carried.
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS + FarChunks.AWAIT_BUDGET_TICKS)
    public void twoRidersCrossingWhileLightIsSettlingEachKeepTheirCopies(GameTestHelper helper) {
        watchedCrossings(helper, FIRST_INDEX + 18, List.of("seam-data-watched-a", "seam-data-watched-b"), 1);
    }

    /**
     * A rider that crosses while light is settling, climbs back over the floor and crosses again keeps its second
     * copies and ends with the published light: the second crossing hands the watches the light of the copies sent
     * for it, not of those of the first.
     */
    @GameTest(maxTicks = 2 * (CROSSING_MAX_TICKS + FarChunks.AWAIT_BUDGET_TICKS))
    public void aRiderThatCrossesAgainWhileLightIsSettlingKeepsItsNewCopies(GameTestHelper helper) {
        watchedCrossings(helper, FIRST_INDEX + 19, List.of("seam-data-watched-again"), 2);
    }

    private static void watchedCrossings(GameTestHelper helper, int index, List<String> names, int rounds) {
        Set<ChunkPos> watched = new HashSet<>();
        crossings(
                helper,
                index,
                names,
                rounds,
                watched,
                WatchedRound::before,
                (run, mocks, round, ticks) -> round.after(run, mocks, watched, ticks));
    }

    /**
     * One crossing made while light is settling. On the tick before the drop it draws a hold on the area's corner
     * with its light tasks held back ({@link LightEngineGate}), so the corner's 3x3 stays held past the arrival, and a
     * second on the chunk beside it, which arms a ring offer on the corner, which cannot be sent. It changes the
     * corner's block light with no block change, so the copy sent ahead holds old light, as one sent before its light
     * was published does. After the arrival it releases the gate, and once the holds end it checks that no chunk
     * watched before the arrival and unchanged by the carve ({@link #carvedAround}) was sent again, that a carved one
     * was sent at most once, and that each rider holds the published light of every watched chunk.
     */
    private static final class WatchedRound {
        private final ChunkPos corner;
        private final SectionPos changed;
        private final byte[] carried;
        /** How many times each mock had been sent each chunk of the area in layer 2 at the drop. */
        private final Map<MockPlayer, Map<ChunkPos, Integer>> sentAtDrop;

        private final FarChunks.Deadline released = FarChunks.deadline();
        private FarChunks.@Nullable Deadline lit;
        private int releasedAt = -1;

        private WatchedRound(
                ChunkPos corner,
                SectionPos changed,
                byte[] carried,
                Map<MockPlayer, Map<ChunkPos, Integer>> sentAtDrop) {
            this.corner = corner;
            this.changed = changed;
            this.carried = carried;
            this.sentAtDrop = sentAtDrop;
        }

        static WatchedRound before(Run run, List<MockPlayer> mocks) {
            int radius = SeamSender.SEND_RADIUS;
            ChunkPos corner = new ChunkPos(
                    run.site().centre().x() + radius, run.site().centre().z() + radius);
            ServerLevel two = run.site().two();
            Map<MockPlayer, Map<ChunkPos, Integer>> sentAtDrop = new HashMap<>();
            for (MockPlayer mock : mocks) {
                Map<ChunkPos, Integer> sent = new HashMap<>();
                area(run.site().centre()).forEach(pos -> sent.put(pos, mock.timesSentIn(two.dimension(), pos)));
                sentAtDrop.put(mock, sent);
            }
            LightEngineGate.close(corner);
            LightSync.holdSendUntilLit(two, corner);
            LightSync.holdSendUntilLit(two, new ChunkPos(corner.x() - 1, corner.z()));
            SectionPos section = litSection(run.helper(), two, corner);
            byte[] carried = blockLight(two, section).clone();
            // light-wait-ok: a write: it queues other light data for the section and reads nothing
            two.getLightEngine().queueSectionData(LightLayer.BLOCK, section, otherLight(carried));
            return new WatchedRound(corner, section, carried, sentAtDrop);
        }

        /** Returns true once this round's checks have passed. */
        boolean after(Run run, List<MockPlayer> mocks, Set<ChunkPos> watched, int ticks) {
            try {
                return check(run, mocks, watched, ticks);
            } catch (RuntimeException e) {
                LightEngineGate.release(corner);
                throw e;
            }
        }

        private boolean check(Run run, List<MockPlayer> mocks, Set<ChunkPos> watched, int ticks) {
            GameTestHelper helper = run.helper();
            ServerLevel two = run.site().two();
            if (releasedAt < 0) {
                // The gate holds the corner past the arrival, so the crossing meets it held.
                expect(
                        helper,
                        two.getChunkSource().chunkMap.getChunkToSend(corner.pack()) == null,
                        "the corner %s was sendable at the arrival: the hold did not outlast it",
                        corner);
                if (ticks < SETTLE_TICKS) {
                    return false;
                }
                LightEngineGate.release(corner);
                releasedAt = ticks;
                lit = FarChunks.deadline();
            }
            boolean sendable = two.getChunkSource().chunkMap.getChunkToSend(corner.pack()) != null;
            released.await(helper, two, sendable, () -> "the corner " + corner + " stayed held");
            if (!sendable || ticks - releasedAt < SETTLE_TICKS) {
                return false;
            }
            expect(
                    helper,
                    !Arrays.equals(blockLight(two, changed), carried),
                    "the block light of %s did not change, so no copy held old light",
                    changed);
            expect(
                    helper,
                    watched.contains(corner),
                    "the holds on %s left %s watched before the arrival, without the corner",
                    corner,
                    watched);
            Set<ChunkPos> carved = carvedAround(mocks.get(0).player().blockPosition());
            for (MockPlayer mock : mocks) {
                Map<ChunkPos, Integer> before = Objects.requireNonNull(sentAtDrop.get(mock), "recorded at the drop");
                for (Map.Entry<ChunkPos, Integer> entry : before.entrySet()) {
                    ChunkPos pos = entry.getKey();
                    int sent = mock.timesSentIn(two.dimension(), pos) - entry.getValue();
                    expect(
                            helper,
                            sent == 0 || (sent == 1 && carved.contains(pos)),
                            "the chunk %s was sent %d times to %s at the crossing; watched before the arrival: %s,"
                                    + " changed by the carve: %s",
                            pos,
                            sent,
                            mock.player().getGameProfile().name(),
                            watched.contains(pos),
                            carved.contains(pos));
                }
            }
            List<String> stale = new ArrayList<>();
            for (MockPlayer mock : mocks) {
                stale.addAll(staleLight(mock, two, watched));
            }
            Objects.requireNonNull(lit, "set at the release")
                    .await(helper, two, stale.isEmpty(), () -> "the riders hold old light: " + stale);
            return stale.isEmpty();
        }
    }

    /**
     * A ring offer still sends a rider the chunk its crossing kept when the chunk's watch holds no record of the
     * light the rider's copy carried (#1997). The crossing keeps the area's corner while no light is settled, so no
     * watch takes its copy's light. Soon after the arrival, inside the crossing's missed window, vanilla's own light
     * hold makes the corner unsendable with its light tasks held back, its block light changes with no block change,
     * and a hold drawn on the chunk beside it arms a ring offer on it and opens a watch that records no player, since
     * the corner cannot be sent. Once the gate is released, the rider must have been sent the corner once, and hold
     * its published light.
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS + 2 * FarChunks.AWAIT_BUDGET_TICKS)
    public void aRingOfferSendsAKeptChunkItsWatchHasNoRecordFor(GameTestHelper helper) {
        crossingScenario(helper, FIRST_INDEX + 17, "seam-data-offer", run -> {}, new UnrecordedOffer()::step);
    }

    /** The steps of {@link #aRingOfferSendsAKeptChunkItsWatchHasNoRecordFor} after the arrival. */
    private static final class UnrecordedOffer {
        /** Ticks after the arrival at which the corner is held, the chunk beside it is held, and the gate opens. */
        private static final int HOLD_AT = 2;

        private static final int OFFER_AT = 4;
        private static final int RELEASE_AT = 6;

        private @Nullable ChunkPos kept;
        private @Nullable SectionPos changed;
        private byte @Nullable [] carried;
        private boolean offered;
        private int releasedAt = -1;
        private final FarChunks.Deadline released = FarChunks.deadline();
        private final FarChunks.Deadline lit = FarChunks.deadline();

        void step(Run run, MockPlayer mock, int ticks) {
            ChunkPos corner = new ChunkPos(
                    run.site().centre().x() + SeamSender.SEND_RADIUS,
                    run.site().centre().z() - SeamSender.SEND_RADIUS);
            try {
                act(run, mock, corner, ticks);
            } catch (RuntimeException e) {
                LightEngineGate.release(corner);
                throw e;
            }
        }

        private void act(Run run, MockPlayer mock, ChunkPos corner, int ticks) {
            GameTestHelper helper = run.helper();
            ServerLevel two = run.site().two();
            ResourceKey<Level> dimension = two.dimension();
            if (ticks < HOLD_AT) {
                return;
            }
            if (kept == null) {
                expect(
                        helper,
                        mock.timesSentIn(dimension, corner) == 0 && SeamSender.holds(mock.player(), corner),
                        "the crossing did not keep %s",
                        corner);
                expect(
                        helper,
                        !LightSync.watching(two, corner),
                        "%s is watched: the case is a copy kept with no watch",
                        corner);
                LightEngineGate.close(corner);
                two.getChunkSource().chunkMap.waitForLightBeforeSending(corner, 0);
                SectionPos section = litSection(helper, two, corner);
                carried = blockLight(two, section).clone();
                changed = section;
                // light-wait-ok: a write: it queues other light data for the section and reads nothing
                two.getLightEngine().queueSectionData(LightLayer.BLOCK, section, otherLight(carried));
                kept = corner;
                return;
            }
            if (ticks < OFFER_AT) {
                return;
            }
            if (!offered) {
                expect(
                        helper,
                        two.getChunkSource().chunkMap.getChunkToSend(corner.pack()) == null,
                        "%s became sendable before the ring offer was armed",
                        corner);
                LightSync.holdSendUntilLit(two, new ChunkPos(corner.x() - 1, corner.z()));
                offered = true;
                return;
            }
            if (releasedAt < 0) {
                if (ticks < RELEASE_AT) {
                    return;
                }
                LightEngineGate.release(corner);
                releasedAt = ticks;
            }
            boolean sendable = two.getChunkSource().chunkMap.getChunkToSend(corner.pack()) != null;
            released.await(helper, two, sendable, () -> "the corner " + corner + " stayed held");
            if (!sendable || ticks - releasedAt < SETTLE_TICKS) {
                return;
            }
            SectionPos section = Objects.requireNonNull(changed, "set with kept");
            expect(
                    helper,
                    !Arrays.equals(blockLight(two, section), carried),
                    "the block light of %s did not change, so the copy held no old light",
                    section);
            List<String> stale = staleLight(mock, two, List.of(corner));
            lit.await(helper, two, stale.isEmpty(), () -> "the rider holds old light: " + stale);
            if (!stale.isEmpty()) {
                return;
            }
            expect(
                    helper,
                    mock.timesSentIn(dimension, corner) == 1,
                    "the corner %s was sent %d times after the ring offer",
                    corner,
                    mock.timesSentIn(dimension, corner));
            helper.succeed();
        }
    }

    /**
     * Each light layer of each chunk in which {@code mock}'s client light in {@code level} is not the published light,
     * with the packets it was sent for that chunk.
     */
    private static List<String> staleLight(MockPlayer mock, ServerLevel level, Collection<ChunkPos> chunks) {
        MockClientLight light = mock.clientLightIn(level.dimension());
        List<String> stale = new ArrayList<>();
        for (ChunkPos pos : chunks) {
            for (LightLayer layer : LightLayer.values()) {
                BitSet sections = light.staleSections(level.getLightEngine(), layer, pos);
                if (!sections.isEmpty()) {
                    stale.add(mock.player().getGameProfile().name() + " " + pos + " " + layer + " " + sections
                            + ", sent: "
                            + light.events().stream()
                                    .filter(event -> event.contains(" " + pos + " "))
                                    .toList());
                }
            }
        }
        return stale;
    }

    /** The lowest light section of {@code chunk} that holds block light data: one whose change a client can miss. */
    private static SectionPos litSection(GameTestHelper helper, ServerLevel level, ChunkPos chunk) {
        // light-wait-ok: takes the engine for its section range and listener; the read below has its own reason
        LevelLightEngine engine = level.getLightEngine();
        for (int y = engine.getMinLightSection(); y < engine.getMaxLightSection(); y++) {
            SectionPos section = SectionPos.of(chunk, y);
            // light-wait-ok: picks a section to overwrite from what is published now; the case compares later light
            // with what it queues, not with what is read here
            DataLayer data = engine.getLayerListener(LightLayer.BLOCK).getDataLayerData(section);
            if (data != null) {
                return section;
            }
        }
        throw failure(helper, "the chunk %s holds no block light data to change", chunk);
    }

    private static byte[] blockLight(ServerLevel level, SectionPos section) {
        // light-wait-ok: copies the section picked to be overwritten; no value
        // here is awaited, only put back or changed
        DataLayer data = Objects.requireNonNull(
                level.getLightEngine().getLayerListener(LightLayer.BLOCK).getDataLayerData(section),
                "picked by litSection");
        return data.getData();
    }

    /** A section of block light 9 everywhere, or 10 if {@code carried} already starts with 9. */
    private static DataLayer otherLight(byte[] carried) {
        return new DataLayer(new DataLayer(carried).get(0, 0, 0) == 9 ? 10 : 9);
    }

    /**
     * The chunks a crossing's carve at {@code pocket} leaves stale for a rider: the carve clears {@link
     * LayerTuning#pocketRadius()} round the column and seals a shell one block beyond it, and each changed block makes
     * its chunk and the eight round it stale ({@link SeamSender#blockChanged}).
     */
    private static Set<ChunkPos> carvedAround(BlockPos pocket) {
        int reach = LayerTuning.DEFAULT.pocketRadius() + 1;
        Set<ChunkPos> stale = new HashSet<>();
        ChunkPos.rangeClosed(
                        ChunkPos.containing(pocket.offset(-reach, 0, -reach)),
                        ChunkPos.containing(pocket.offset(reach, 0, reach)))
                .forEach(touched -> ChunkPos.rangeClosed(touched, 1).forEach(stale::add));
        return stale;
    }

    /**
     * A chunk that changes after it was sent ahead is not skipped at the crossing, nor are its eight neighbours; a chunk three away from
     * it is.
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS)
    public void aChunkChangedAfterSendingIsSentAtTheCrossing(GameTestHelper helper) {
        crossingScenario(
                helper,
                FIRST_INDEX + 9,
                "seam-data-stale",
                run -> {
                    ChunkPos changed = changedChunk(run);
                    BlockPos pos = new BlockPos(
                            changed.getMinBlockX() + 8,
                            TestLayers.dimensionBand(run.site().two()).minY() + 100,
                            changed.getMinBlockZ() + 8);
                    run.site().two().setBlock(pos, Blocks.GLOWSTONE.defaultBlockState(), Block.UPDATE_ALL);
                },
                (run, mock, ticks) -> {
                    ResourceKey<Level> two = run.site().two().dimension();
                    ChunkPos changed = changedChunk(run);
                    if (ticks < SETTLE_TICKS || mock.timesSentIn(two, changed) == 0) {
                        return;
                    }
                    ChunkPos beside = new ChunkPos(changed.x(), changed.z() + 1);
                    ChunkPos far = new ChunkPos(
                            run.site().centre().x() - 3, run.site().centre().z());
                    expect(
                            helper,
                            mock.timesSentIn(two, changed) == 1 && mock.timesSentIn(two, beside) == 1,
                            "the changed chunk %s was sent %d times and its neighbour %s %d",
                            changed,
                            mock.timesSentIn(two, changed),
                            beside,
                            mock.timesSentIn(two, beside));
                    expect(
                            helper,
                            mock.timesSentIn(two, far) == 0,
                            "the chunk %s, far from the change, was sent at the crossing",
                            far);
                    helper.succeed();
                });
    }

    /** The chunk the stale test changes: three chunks east of the area's centre, far from the pocket. */
    private static ChunkPos changedChunk(Run run) {
        return new ChunkPos(run.site().centre().x() + 3, run.site().centre().z());
    }

    /**
     * A client that reports the area missing is sent the chunks the crossing skipped, each once: the report names layer 2, and answers
     * with the chunks of the area it was not sent the vanilla way.
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS)
    public void aMissedReportResendsTheSkipped(GameTestHelper helper) {
        Set<ChunkPos> skipped = new HashSet<>();
        crossingScenario(helper, FIRST_INDEX + 10, "seam-data-missed", run -> {}, (run, mock, ticks) -> {
            ResourceKey<Level> two = run.site().two().dimension();
            Set<ChunkPos> ahead = area(run.site().centre());
            if (ticks < SETTLE_TICKS) {
                return;
            }
            if (skipped.isEmpty()) {
                ahead.stream().filter(pos -> mock.timesSentIn(two, pos) == 0).forEach(skipped::add);
                expect(
                        helper,
                        skipped.size() >= 40,
                        "the crossing skipped only %d chunks, so a missed report has nothing to resend",
                        skipped.size());
                mock.send(new SeamMissedPayload(two));
                return;
            }
            if (!skipped.stream().allMatch(pos -> mock.timesSentIn(two, pos) > 0)) {
                return;
            }
            for (ChunkPos pos : skipped) {
                expect(
                        helper,
                        mock.timesSentIn(two, pos) == 1,
                        "the skipped chunk %s was sent %d times after the report",
                        pos,
                        mock.timesSentIn(two, pos));
            }
            helper.succeed();
        });
    }

    /**
     * A report that comes after the window the server keeps the skipped chunks for sends nothing. The count is of the
     * seam's own resends only: a chunk packet over the report may also come from {@code LightSync}, which marks a
     * chunk pending again when a hold ends for a player who came into view during it (the swapped-in rider, once the
     * window has dropped its skipped chunks), and a hold ends in wall time, not in ticks (#1242). So the count starts
     * when {@code LightSync} has nothing left to settle for the area and the mock has nothing pending, on two ticks
     * running (the mock reads a tick late). The wait is a second one, under its own {@link FarChunks.Deadline} from
     * when it starts, and fails naming what is still busy: how long a hold or a watch lasts is how long the light
     * engine takes, which no tick count bounds (#1985: a 2,000-tick cap failed on a loaded server).
     *
     * <p>Only chunks sendable at the report are counted, the ones a report inside the window resends: a chunk that
     * comes to tick after it is sent by vanilla's offer, the first copy a client that reported the seam missing keeps
     * (#1770, #1994).
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS + FarChunks.AWAIT_BUDGET_TICKS)
    public void aMissedReportAfterTheWindowResendsNothing(GameTestHelper helper) {
        int[] reportedAt = {-1};
        int[] quietTicks = {0};
        FarChunks.Deadline[] quiet = {null};
        Map<ChunkPos, Integer> before = new HashMap<>();
        crossingScenario(helper, FIRST_INDEX + 11, "seam-data-late", run -> {}, (run, mock, ticks) -> {
            ResourceKey<Level> two = run.site().two().dimension();
            if (reportedAt[0] < 0) {
                if (ticks < LayerTuning.DEFAULT.seamMissedWindowTicks() + SETTLE_TICKS) {
                    return;
                }
                quietTicks[0] =
                        lightIsQuiet(run.site().two(), mock, area(run.site().centre())) ? quietTicks[0] + 1 : 0;
                if (quiet[0] == null) {
                    quiet[0] = FarChunks.deadline();
                }
                quiet[0].await(
                        helper,
                        run.site().two(),
                        quietTicks[0] >= 2,
                        () -> busy(run.site().two(), mock, area(run.site().centre())));
                if (quietTicks[0] >= 2) {
                    ChunkMap chunkMap = run.site().two().getChunkSource().chunkMap;
                    area(run.site().centre()).stream()
                            .filter(pos -> chunkMap.getChunkToSend(pos.pack()) != null)
                            .forEach(pos -> before.put(pos, mock.timesSentIn(two, pos)));
                    expect(
                            helper,
                            before.containsValue(0),
                            "no chunk the crossing skipped can be sent at the report, so a resend could not show: %s",
                            before);
                    mock.send(new SeamMissedPayload(two));
                    reportedAt[0] = ticks;
                }
                return;
            }
            if (ticks - reportedAt[0] < SETTLE_TICKS) {
                return;
            }
            for (ChunkPos pos : before.keySet()) {
                expect(
                        helper,
                        mock.timesSentIn(two, pos) == before.get(pos),
                        "a report after the window sent %s again",
                        pos);
            }
            helper.succeed();
        });
    }

    /**
     * A chunk the crossing skipped is not sent again when vanilla offers it as it comes to tick (#1694), which under
     * load can be long after the crossing and past the missed window: the area's ticket can lapse before the player's
     * own take over. A chunk that changed since it was sent is sent. The offers are made on demand, as vanilla makes
     * them.
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS)
    public void aSkippedChunkOfferedAsItComesToTickIsNotSentAgain(GameTestHelper helper) {
        ChunkPos[] chosen = new ChunkPos[2];
        int[] offeredAt = {-1};
        crossingScenario(helper, FIRST_INDEX + 12, "seam-data-ready", run -> {}, (run, mock, ticks) -> {
            ServerLevel two = run.site().two();
            ResourceKey<Level> dimension = two.dimension();
            if (ticks < SETTLE_TICKS) {
                return;
            }
            if (offeredAt[0] < 0) {
                List<ChunkPos> held = area(run.site().centre()).stream()
                        .filter(pos -> mock.timesSentIn(dimension, pos) == 0 && SeamSender.holds(mock.player(), pos))
                        .sorted(Comparator.comparingLong(ChunkPos::pack))
                        .toList();
                expect(helper, !held.isEmpty(), "the rider holds none of the chunks the crossing skipped");
                chosen[0] = held.getFirst();
                chosen[1] = held.stream()
                        .filter(pos -> pos.getChessboardDistance(chosen[0]) >= 2)
                        .findFirst()
                        .orElseThrow(() -> failure(helper, "no two held chunks are two apart: %s", held));
                BlockPos changed = new BlockPos(
                        chosen[1].getMiddleBlockX(), mock.player().getBlockY() - 6, chosen[1].getMiddleBlockZ());
                two.setBlock(
                        changed,
                        two.getBlockState(changed).is(Blocks.COBBLESTONE)
                                ? Blocks.STONE.defaultBlockState()
                                : Blocks.COBBLESTONE.defaultBlockState(),
                        Block.UPDATE_ALL);
                expect(
                        helper,
                        !SeamSender.holds(mock.player(), chosen[1]),
                        "a block changed in %s left the rider holding it",
                        chosen[1]);
                ChunkMapAccess chunkMap = (ChunkMapAccess) two.getChunkSource().chunkMap;
                for (ChunkPos pos : chosen) {
                    chunkMap.deepcharter$onChunkReadyToSend(
                            Objects.requireNonNull(chunkMap.deepcharter$visibleHolder(pos.pack())),
                            Objects.requireNonNull(two.getChunkSource().getChunkNow(pos.x(), pos.z())));
                }
                offeredAt[0] = ticks;
                return;
            }
            expect(
                    helper,
                    mock.timesSentIn(dimension, chosen[0]) == 0 && !isPending(mock, chosen[0]),
                    "the held chunk %s was sent again when it was offered",
                    chosen[0]);
            if (mock.timesSentIn(dimension, chosen[1]) == 0) {
                expect(
                        helper,
                        ticks - offeredAt[0] <= SETTLE_TICKS,
                        "the changed chunk %s was not sent when it was offered",
                        chosen[1]);
                return;
            }
            expect(
                    helper,
                    !SeamSender.holds(mock.player(), chosen[0]),
                    "the held chunk %s is still held after its offer: a later offer would be skipped too",
                    chosen[0]);
            helper.succeed();
        });
    }

    /**
     * A rider that reports the seam missing holds none of the chunks its crossing skipped (#1770): a chunk that did
     * not tick at the report reaches it when vanilla offers it as it comes to tick, so no chunk is left out.
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS)
    public void aMissedReportLetsTheLaterOfferThrough(GameTestHelper helper) {
        ChunkPos[] chosen = new ChunkPos[1];
        int[] phase = {0};
        int[] since = {0};
        crossingScenario(helper, FIRST_INDEX + 13, "seam-data-missed-held", run -> {}, (run, mock, ticks) -> {
            ServerLevel two = run.site().two();
            ResourceKey<Level> dimension = two.dimension();
            if (ticks < SETTLE_TICKS) {
                return;
            }
            if (phase[0] == 0) {
                chosen[0] = area(run.site().centre()).stream()
                        .filter(pos -> mock.timesSentIn(dimension, pos) == 0 && SeamSender.holds(mock.player(), pos))
                        .min(Comparator.comparingLong(ChunkPos::pack))
                        .orElseThrow(() -> failure(helper, "the rider holds none of the chunks the crossing skipped"));
                mock.send(new SeamMissedPayload(dimension));
                phase[0] = 1;
                return;
            }
            int sent = mock.timesSentIn(dimension, chosen[0]);
            if (phase[0] == 1) {
                if (sent == 0 || isPending(mock, chosen[0])) {
                    expect(helper, ++since[0] <= SETTLE_TICKS, "the report did not resend %s", chosen[0]);
                    return;
                }
                expect(helper, !SeamSender.holds(mock.player(), chosen[0]), "the report left %s held", chosen[0]);
                ChunkMapAccess chunkMap = (ChunkMapAccess) two.getChunkSource().chunkMap;
                chunkMap.deepcharter$onChunkReadyToSend(
                        Objects.requireNonNull(chunkMap.deepcharter$visibleHolder(chosen[0].pack())),
                        Objects.requireNonNull(two.getChunkSource().getChunkNow(chosen[0].x(), chosen[0].z())));
                since[0] = 0;
                phase[0] = 2;
                return;
            }
            if (sent < 2) {
                expect(
                        helper,
                        ++since[0] <= SETTLE_TICKS,
                        "after the report, %s was not sent when vanilla offered it",
                        chosen[0]);
                return;
            }
            helper.succeed();
        });
    }

    /**
     * A held chunk the rider's client is told to forget is no longer held (#1770): a later offer of it must reach the
     * client. The drop is made on demand, as vanilla makes it when the chunk leaves the view.
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS)
    public void aHeldChunkThatLeavesTheViewIsNoLongerHeld(GameTestHelper helper) {
        crossingScenario(helper, FIRST_INDEX + 14, "seam-data-dropped", run -> {}, (run, mock, ticks) -> {
            if (ticks < SETTLE_TICKS) {
                return;
            }
            List<ChunkPos> held = area(run.site().centre()).stream()
                    .filter(pos -> SeamSender.holds(mock.player(), pos))
                    .sorted(Comparator.comparingLong(ChunkPos::pack))
                    .toList();
            expect(helper, held.size() >= 2, "the rider holds %d of the chunks the crossing skipped", held.size());
            ChunkMapAccess.deepcharter$dropChunk(mock.player(), held.getFirst());
            expect(
                    helper,
                    !SeamSender.holds(mock.player(), held.getFirst()),
                    "%s was dropped from the view and is still held: a later offer would be skipped",
                    held.getFirst());
            expect(
                    helper,
                    SeamSender.holds(mock.player(), held.get(1)),
                    "a drop of one chunk let go of %s",
                    held.get(1));
            helper.succeed();
        });
    }

    /** Ticks the hold test watches the arrival ticket outlast its old lapse: its timeout and two refreshes past it. */
    private static final int HOLD_WATCH_TICKS =
            LayerTuning.DEFAULT.seamTicketTimeout() + 2 * LayerTuning.DEFAULT.seamRefreshTicks();

    /**
     * A crossing keeps the arrival ticket until the rider's own tickets hold the area (#1994, ADR 0178). Vanilla's
     * {@code PLAYER_LOADING} ticket on a chunk of the area is held back from before the crossing, as a loaded
     * server leaves it for long: the arrival ticket must then outlast its old lapse, 100 ticks after the crossing, and
     * the chunk stay sendable all along, since a chunk that stops ticking is sent again in full to every player
     * tracking it when it ticks again. Once the ticket is let through, the arrival ticket lapses; that wait is in wall
     * time, under its own deadline.
     */
    @GameTest(maxTicks = CROSSING_MAX_TICKS + FarChunks.AWAIT_BUDGET_TICKS)
    public void theArrivalTicketLastsUntilTheRidersOwnTicketsHoldTheArea(GameTestHelper helper) {
        FarChunks.Deadline[] lapse = {null};
        crossingScenario(
                helper,
                FIRST_INDEX + 16,
                "seam-data-hold",
                run -> PlayerTicketGate.close(helper, run.site().two(), gatedOf(run)),
                (run, mock, ticks) -> {
                    ServerLevel two = run.site().two();
                    ChunkPos gated = gatedOf(run);
                    boolean arrivalHeld =
                            !SeamSite.arrivalTickets(two, run.site().centre()).isEmpty();
                    if (ticks <= HOLD_WATCH_TICKS) {
                        if (!arrivalHeld || two.getChunkSource().chunkMap.getChunkToSend(gated.pack()) == null) {
                            PlayerTicketGate.release(two, gated);
                        }
                        expect(
                                helper,
                                arrivalHeld,
                                "the arrival ticket lapsed %d ticks after the crossing, while the rider's own ticket"
                                        + " on %s was still to come",
                                ticks,
                                gated);
                        expect(
                                helper,
                                two.getChunkSource().chunkMap.getChunkToSend(gated.pack()) != null,
                                "%s stopped ticking %d ticks after the crossing, while the arrival ticket held it",
                                gated,
                                ticks);
                        return;
                    }
                    if (lapse[0] == null) {
                        PlayerTicketGate.release(two, gated);
                        lapse[0] = FarChunks.deadline();
                    }
                    lapse[0].await(
                            helper,
                            two,
                            !arrivalHeld,
                            () -> "the arrival ticket still holds the area " + ticks
                                    + " ticks after the crossing, with the rider's own ticket on " + gated
                                    + " let through");
                    if (!arrivalHeld) {
                        helper.succeed();
                    }
                });
    }

    /**
     * The chunk of the area two east of its centre, whose player ticket the hold test holds back: within the view
     * distance of a rider at the centre on any server (vanilla's least is 2), and among the last to get its ticket.
     */
    private static ChunkPos gatedOf(Run run) {
        return new ChunkPos(run.site().centre().x() + 2, run.site().centre().z());
    }

    /** What keeps the light of {@code chunks} from being quiet, for the late-report test's timeout. */
    private static String busy(ServerLevel level, MockPlayer mock, Set<ChunkPos> chunks) {
        List<ChunkPos> watching =
                chunks.stream().filter(pos -> LightSync.watching(level, pos)).toList();
        List<ChunkPos> pending =
                chunks.stream().filter(pos -> isPending(mock, pos)).toList();
        return "the light is still busy: watching " + watching + ", pending on the sender " + pending;
    }

    /** Whether {@code LightSync} settles none of the chunks and the player has none of them waiting to be sent. */
    private static boolean lightIsQuiet(ServerLevel level, MockPlayer mock, Set<ChunkPos> chunks) {
        return chunks.stream().noneMatch(pos -> LightSync.watching(level, pos) || isPending(mock, pos));
    }

    private static boolean isPending(MockPlayer mock, ChunkPos pos) {
        return mock.player().connection.chunkSender.isPending(pos.pack());
    }

    /**
     * A chunk packet over what a payload may take is never sent, as vanilla's codec would refuse it and drop the client. The estimate
     * leaves out heightmaps and block entities, so the limit is a margin under the codec's megabyte.
     */
    @GameTest
    public void aChunkOverThePayloadLimitIsNotSent(GameTestHelper helper) {
        int codecLimit = 1_048_576;
        expect(helper, SeamSender.fitsPayload(1), "a tiny chunk does not fit");
        expect(helper, SeamSender.fitsPayload(codecLimit - 64 * 1024), "a chunk at the limit does not fit");
        expect(helper, !SeamSender.fitsPayload(codecLimit - 64 * 1024 + 1), "a chunk a byte over the limit fits");
        expect(helper, !SeamSender.fitsPayload(codecLimit), "a chunk at the codec's limit fits, with no margin");
        helper.succeed();
    }

    /** The order the area is sent in is pure: nearest the centre first, each offset once, the same on every call. */
    @GameTest
    public void theOrderIsNearestFirst(GameTestHelper helper) {
        int radius = LayerTuning.DEFAULT.seamRadius();
        List<ChunkPos> offsets = SeamSender.offsets(radius);
        int side = 2 * radius + 1;
        expect(helper, offsets.size() == side * side, "expected %d offsets, got %d", side * side, offsets.size());
        expect(helper, new HashSet<>(offsets).size() == offsets.size(), "an offset comes twice: %s", offsets);
        expect(
                helper,
                offsets.get(0).equals(new ChunkPos(0, 0)),
                "the first offset is %s, not the centre",
                offsets.get(0));
        for (int i = 1; i < offsets.size(); i++) {
            expect(
                    helper,
                    distanceSquared(new ChunkPos(0, 0), offsets.get(i - 1))
                            <= distanceSquared(new ChunkPos(0, 0), offsets.get(i)),
                    "offset %s comes before the nearer %s",
                    offsets.get(i - 1),
                    offsets.get(i));
        }
        expect(helper, offsets.equals(SeamSender.offsets(radius)), "two calls gave two orders");
        helper.succeed();
    }
}
