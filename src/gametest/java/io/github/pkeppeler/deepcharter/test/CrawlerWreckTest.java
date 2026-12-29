package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ScannerPods;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.CrawlerData;
import io.github.pkeppeler.deepcharter.wreck.CrawlerWreck;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Server GameTest for Roz's Crawler at Checkpoint (#713, ADR 0315), by the real tick and in the hall as the world makes
 * it. What every lasting wreck does is {@code ConvoyNineTest}'s and {@code BadgerShrineTest}'s to hold.
 */
public class CrawlerWreckTest {
    /** Ticks in which the place is looked at four times, so one that is due is set. */
    private static final int LOOKS = 80;

    private static final String BUILT_ON = "message.deepcharter.checkpoint.built_on";

    /** Blocks north of the wreck: past the bay's side, with rock between. */
    private static final int OUTSIDE = 40;

    /**
     * A locator reads it before anyone has been there. None comes while somebody looks at the bay; then one stands on
     * the road, an unowned wreck with its drill to the east and room round it. A crew that has had its own finds no
     * other. The next crew gets one, on a floor laid for it where the road was dug out, and none while a block stands
     * in its place, which whoever is there is told.
     */
    @GameTest(maxTicks = 2 * FarChunks.AWAIT_BUDGET_TICKS + 10 * LOOKS)
    public void aCrawlerStandsInTheBayForEachCharterThatHasHadNone(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, Checkpoint.LAYER);
        BlockPos place = CrawlerWreck.place(level)
                .orElseThrow(() -> new IllegalStateException("no site for Checkpoint was settled"));
        ChunkPos chunk = ChunkPos.containing(place);
        Vec3 middle = Vec3.atLowerCornerOf(place);
        Vec3 outside = middle.add(0, 0, -OUTSIDE);
        Vec3 gate = middle.add(-7, 0, 0.5);
        MockPlayer first = crew(helper, "CrawlerFirst");
        MockPlayer second = crew(helper, "CrawlerSecond");
        CharterId firstCharter = TestCharters.found(helper, level.getServer(), first.player());
        TestCharters.found(helper, level.getServer(), second.player());
        PodEntity finder = TestEntities.create(PodRegistry.PROSPECTOR, level);
        finder.setPos(middle.add(100, 0, 0));
        ScannerPods.fit(level.getServer(), first.player(), finder, ComponentTrack.LOCATOR, 2);
        expect(helper, isRead(level, finder), "a locator reads %s", WreckLocator.locate(level, finder));
        FarChunks.overBlocks(
                        level,
                        chunk.getMinBlockX() - 16,
                        chunk.getMinBlockZ() - 16,
                        chunk.getMaxBlockX() + 16,
                        chunk.getMaxBlockZ() + 16)
                .forEach(at -> FarChunks.force(helper, level, at.chunkX(), at.chunkZ()));
        TestCleanups.onFinish(helper, () -> crawlers(level, place).forEach(PodEntity::discard));
        FarChunks.Deadline deadline = FarChunks.deadline();
        int[] phase = {0};
        long[] since = {0};
        UUID[] found = {null};
        TestTicks.each(helper, () -> {
            if (phase[0] > 0 && helper.getTick() - since[0] <= LOOKS) {
                return;
            }
            List<PodEntity> there = crawlers(level, place);
            switch (phase[0]) {
                case 0 -> {
                    boolean ready = level.isPositionEntityTicking(place) && level.areEntitiesLoaded(chunk.pack());
                    deadline.await(helper, level, ready, () -> "the bay's chunk " + chunk + " does not tick");
                    if (!ready) {
                        return;
                    }
                    expect(helper, there.isEmpty(), "with nobody near none is set, %s are", there.size());
                    first.teleportTo(level, gate, -90f, 0f);
                }
                case 1 -> {
                    if (level.getServer().getTickCount() % WreckTuning.DEFAULT.convoyTicks() != 0) {
                        return;
                    }
                    expect(helper, there.isEmpty(), "none comes while somebody looks at the bay from the gate");
                    first.teleportTo(level, outside, 180f, 0f);
                    UnreadableChecks.assertSavedDataNoThrow(
                            helper,
                            "the Crawler's wreck",
                            level.getServer(),
                            CrawlerData.TYPE,
                            Map.of(
                                    "tick",
                                            () -> ServerTickEvents.END_LEVEL_TICK
                                                    .invoker()
                                                    .onEndTick(level),
                                    "registration",
                                            () -> PodComponents.register(
                                                    TestEntities.create(PodRegistry.CRAWLER, level), firstCharter),
                                    "locator",
                                            () -> expect(
                                                    helper,
                                                    !isRead(level, finder),
                                                    "a locator reads an unreadable record")));
                    expect(helper, crawlers(level, place).isEmpty(), "a wreck is set by a record that cannot be read");
                }
                case 2 -> {
                    PodEntity wreck = only(helper, there);
                    expect(
                            helper,
                            Wrecks.isWreck(wreck)
                                    && PodComponents.registration(wreck).isEmpty()
                                    && wreck.position().distanceTo(middle) < 0.01
                                    && wreck.getDirection() == Direction.EAST,
                            "an unowned wreck stands at %s facing east, it is at %s, %s",
                            middle,
                            wreck.position(),
                            wreck.getYRot());
                    expect(
                            helper,
                            level.noBlockCollision(
                                    null, new AABB(place).inflate(3, 0, 3).setMaxY(place.getY() + 5)),
                            "there is no room round it");
                    PodComponents.register(wreck, firstCharter);
                    wreck.discard();
                }
                case 3 -> {
                    expect(
                            helper,
                            there.isEmpty() && !isRead(level, finder),
                            "a crew that has had its Crawler finds no other, nor does its locator");
                    // The road dug out, as a crew's drill or charge leaves it.
                    BlockPos low = place.offset(-3, -4, -3);
                    BlockPos high = place.offset(2, -1, 2);
                    Map<BlockPos, BlockState> road = new HashMap<>();
                    BlockPos.betweenClosed(low, high).forEach(at -> road.put(at.immutable(), level.getBlockState(at)));
                    TestCleanups.onFinish(
                            helper, () -> road.forEach((at, was) -> level.setBlock(at, was, Block.UPDATE_ALL)));
                    fill(level, low, high, Blocks.AIR);
                    second.teleportTo(level, outside, 180f, 0f);
                }
                case 4 -> {
                    PodEntity wreck = only(helper, there);
                    found[0] = wreck.getUUID();
                    expect(
                            helper,
                            wreck.position().distanceTo(middle) < 0.01 && wreck.onGround(),
                            "the next crew's stands on a floor laid for it, at %s",
                            wreck.position());
                    wreck.discard();
                    level.setBlock(place, Blocks.BRICKS.defaultBlockState(), Block.UPDATE_ALL);
                    second.teleportTo(level, gate, 90f, 0f);
                }
                case 5 -> {
                    second.readSent();
                    expect(
                            helper,
                            there.isEmpty() && isTold(second),
                            "where a block stands in its place none comes and who is there reads why: %s",
                            second.actionBarMessages());
                    level.setBlock(place, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
                case 6 -> {
                    expect(
                            helper,
                            !only(helper, there).getUUID().equals(found[0]),
                            "with the block gone another comes behind their back");
                    helper.succeed();
                }
                default -> {
                    return;
                }
            }
            phase[0]++;
            since[0] = helper.getTick();
        });
    }

    private static MockPlayer crew(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.CREATIVE);
        return mock;
    }

    private static boolean isTold(MockPlayer player) {
        return player.actionBarMessages().stream()
                .anyMatch(line -> line.getContents() instanceof TranslatableContents said
                        && said.getKey().equals(BUILT_ON));
    }

    /** Whether {@code finder}, 100 blocks east of the place, reads a Crawler there that is nobody's. */
    private static boolean isRead(ServerLevel level, PodEntity finder) {
        WreckLocator.Reading reading = WreckLocator.locate(level, finder);
        return reading.found()
                && reading.dx() == -100
                && reading.dz() == 0
                && reading.whose() == WreckLocator.Whose.NOBODY
                && reading.chassis().equals(Optional.of(Chassis.CRAWLER.id()));
    }

    private static void fill(ServerLevel level, BlockPos low, BlockPos high, Block block) {
        BlockPos.betweenClosed(low, high)
                .forEach(at -> level.setBlock(at, block.defaultBlockState(), Block.UPDATE_ALL));
    }

    private static PodEntity only(GameTestHelper helper, List<PodEntity> there) {
        expect(helper, there.size() == 1, "one Crawler stands in the bay, %s do", there.size());
        return there.getFirst();
    }

    private static List<PodEntity> crawlers(ServerLevel level, BlockPos place) {
        return level.getEntitiesOfClass(
                PodEntity.class,
                new AABB(place).inflate(12),
                pod -> pod.chassis().equals(Chassis.CRAWLER));
    }
}
