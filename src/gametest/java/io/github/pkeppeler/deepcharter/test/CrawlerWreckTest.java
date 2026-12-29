package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.pod.Chassis;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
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
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.upgrade.ComponentTrack;
import io.github.pkeppeler.deepcharter.wreck.ChalkProbe;
import io.github.pkeppeler.deepcharter.wreck.CrawlerData;
import io.github.pkeppeler.deepcharter.wreck.CrawlerWreck;
import io.github.pkeppeler.deepcharter.wreck.SiphonChalk;
import io.github.pkeppeler.deepcharter.wreck.WreckEvents;
import io.github.pkeppeler.deepcharter.wreck.WreckLocator;
import io.github.pkeppeler.deepcharter.wreck.WreckTuning;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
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

    /** The wrecks that stand at the hangar for this test, which keeps its own out of the town's bay. */
    private static final Set<UUID> HOME = ConcurrentHashMap.newKeySet();

    static {
        WreckEvents.AT_HOME.register((server, pod, level, pos) -> HOME.contains(pod));
    }

    private static final String BUILT_ON = "message.deepcharter.checkpoint.built_on";

    /** Blocks north of the wreck: past the bay's side, with rock between. */
    private static final int OUTSIDE = 40;

    /**
     * A locator reads it before anyone has been there. None comes while somebody looks at the bay; then one stands on
     * the road, an unowned wreck with its drill to the east and room round it. A crew that has had its own finds no
     * other. The next crew gets one, on a floor laid for it where the road was dug out, and none while a block stands
     * in its place, which whoever is there is told. Whoever sees it has found it, and their line ends. It comes out
     * through the gate and up a shaft on a Hauler's cable and on a rescue tug's. While it stands at the hangar for the
     * crew that brought it, that crew gets no other.
     */
    @GameTest(maxTicks = 2 * FarChunks.AWAIT_BUDGET_TICKS + 20 * LOOKS + 1_200)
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
        CharterId secondCharter = TestCharters.found(helper, level.getServer(), second.player());
        PodEntity finder = TestEntities.create(PodRegistry.PROSPECTOR, level);
        finder.setPos(middle.add(100, 0, 0));
        ScannerPods.fit(level.getServer(), first.player(), finder, ComponentTrack.LOCATOR, 2);
        expect(helper, isRead(level, finder), "a locator reads %s", WreckLocator.locate(level, finder));
        FarChunks.overBlocks(
                        level,
                        chunk.getMinBlockX() - 48,
                        chunk.getMinBlockZ() - 16,
                        chunk.getMaxBlockX() + 16,
                        chunk.getMaxBlockZ() + 16)
                .forEach(at -> FarChunks.force(helper, level, at.chunkX(), at.chunkZ()));
        TestCleanups.onFinish(helper, () -> crawlers(level, place).forEach(PodEntity::discard));
        FarChunks.Deadline deadline = FarChunks.deadline();
        int[] phase = {0};
        long[] since = {0};
        UUID[] found = {null};
        Tow[] tow = {null};
        TestTicks.each(helper, () -> {
            if (tow[0] != null && !tow[0].isOut(helper)) {
                return;
            }
            if (phase[0] > 0 && helper.getTick() - since[0] <= LOOKS) {
                return;
            }
            List<PodEntity> there = crawlers(level, place);
            switch (phase[0]) {
                case 0 -> {
                    boolean ready = level.isPositionEntityTicking(place)
                            && level.isPositionEntityTicking(place.west(Tow.OUT + 3))
                            && level.areEntitiesLoaded(chunk.pack());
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
                    dig(helper, level, low, high);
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
                    ChalkProbe.read(second.player(), place.north(100));
                    expect(helper, SiphonChalk.way(second.player()).isPresent(), "nobody has seen her yet");
                    second.teleportTo(level, gate, -90f, 0f);
                }
                case 7 -> {
                    expect(helper, SiphonChalk.way(second.player()).isEmpty(), "their line leads to what they see");
                    second.teleportTo(level, outside, 180f, 0f);
                    tow[0] = new Tow(helper, level, only(helper, there), PodRegistry.HAULER, secondCharter, middle);
                }
                case 8 -> {
                    PodEntity wreck = tow[0].bringBack(middle);
                    tow[0] = new Tow(helper, level, wreck, PodRegistry.TUG, secondCharter, middle);
                }
                case 9 -> {
                    if (level.getServer().getTickCount() % WreckTuning.DEFAULT.convoyTicks() != 0) {
                        return;
                    }
                    PodEntity wreck = tow[0].bringBack(middle.add(0, WreckTuning.DEFAULT.convoyNear() + 10, 0));
                    long longAgo = level.getGameTime() - WreckTuning.DEFAULT.convoyHeld();
                    CrawlerData brought = brought(level, wreck, longAgo, secondCharter);
                    WorldData.with(level.getServer(), CrawlerData.TYPE, brought, () -> {
                        PodComponents.register(TestEntities.create(PodRegistry.CRAWLER, level), firstCharter);
                        HOME.add(wreck.getUUID());
                        ServerTickEvents.END_LEVEL_TICK.invoker().onEndTick(level);
                        expect(helper, crawlers(level, place).isEmpty(), "a crew with one at the hangar gets another");
                        HOME.remove(wreck.getUUID());
                        ServerTickEvents.END_LEVEL_TICK.invoker().onEndTick(level);
                        only(helper, crawlers(level, place));
                    });
                    wreck.discard();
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

    /** The world's record with {@code wreck} away from Checkpoint since {@code taken}, brought by {@code charter}. */
    private static CrawlerData brought(ServerLevel level, PodEntity wreck, long taken, CharterId charter) {
        JsonObject find = new JsonObject();
        find.addProperty("wreck", wreck.getStringUUID());
        find.addProperty("taken", taken);
        JsonObject set = new JsonObject();
        set.add(level.dimension().identifier().toString(), find);
        JsonObject by = new JsonObject();
        by.addProperty(charter.value().toString(), wreck.getStringUUID());
        JsonObject saved = CrawlerData.CODEC
                .encodeStart(JsonOps.INSTANCE, new CrawlerData())
                .getOrThrow()
                .getAsJsonObject();
        saved.add("set", set);
        saved.add("brought", by);
        return CrawlerData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
    }

    /**
     * A pod that tows the wreck from the bay, driven tick by tick along the road, through the gate, and up a shaft of
     * its own bore in the hall's west part.
     */
    private static final class Tow {
        private static final double STEP = 0.15;

        /** Blocks from the wreck to the pod that tows it, to the shaft, and from the road to the shaft's top. */
        private static final int AHEAD = 6;

        private static final int OUT = 29;
        private static final int UP = Checkpoint.HEIGHT + 14;

        private final PodEntity tower;
        private final PodEntity wreck;
        private final Vec3 start;
        private final double gate;
        private int age;

        Tow(
                GameTestHelper helper,
                ServerLevel level,
                PodEntity wreck,
                EntityType<PodEntity> type,
                CharterId charter,
                Vec3 middle) {
            this.wreck = wreck;
            this.gate = middle.x - 11;
            this.tower = TestEntities.create(type, level);
            // The middle of a shaft an odd number of blocks wide.
            double odd = tower.chassis().boreWidth() % 2 / 2.0;
            this.start = middle.add(odd - AHEAD, 0, odd);
            TestCleanups.onFinish(helper, tower::discard);
            int bore = tower.chassis().boreWidth();
            BlockPos corner = BlockPos.containing(middle).west(OUT).offset(-bore / 2, 0, -bore / 2);
            dig(helper, level, corner.above(Checkpoint.HEIGHT), corner.offset(bore - 1, UP + 5, bore - 1));
            tower.setPos(start);
            level.addFreshEntity(tower);
            PodComponents.register(tower, charter);
            PodTowing.attach(tower, wreck);
        }

        /** Drives a tick on. Whether the wreck is out: past the gate, on its cable and in its reach, at the end. */
        boolean isOut(GameTestHelper helper) {
            age++;
            int shaft = OUT - AHEAD;
            double along = Math.min(age * STEP, shaft);
            double up = Math.clamp(age * STEP - shaft, 0, UP);
            tower.setPos(start.add(-along, up, 0));
            tower.setDeltaMovement(Vec3.ZERO);
            if (age * STEP < shaft + UP + 60 * STEP) {
                return false;
            }
            expect(
                    helper,
                    PodTowing.isTowed(wreck) && PodTowing.withinReach(tower, wreck) && wreck.getX() < gate - 2,
                    "the %s at %s has not brought her out, she is at %s",
                    tower.chassis().id(),
                    tower.position(),
                    wreck.position());
            return true;
        }

        PodEntity bringBack(Vec3 to) {
            PodTowing.detach(wreck);
            tower.discard();
            wreck.setPos(to);
            wreck.setDeltaMovement(Vec3.ZERO);
            return wreck;
        }
    }

    /** Clears {@code low} to {@code high} for as long as the test runs. */
    private static void dig(GameTestHelper helper, ServerLevel level, BlockPos low, BlockPos high) {
        Map<BlockPos, BlockState> was = new HashMap<>();
        BlockPos.betweenClosed(low, high).forEach(at -> was.put(at.immutable(), level.getBlockState(at)));
        TestCleanups.onFinish(helper, () -> was.forEach((at, state) -> level.setBlock(at, state, Block.UPDATE_ALL)));
        fill(level, low, high, Blocks.AIR);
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
