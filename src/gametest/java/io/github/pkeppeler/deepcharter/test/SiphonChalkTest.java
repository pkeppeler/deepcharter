package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.github.pkeppeler.deepcharter.attachment.Versioned;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.creature.undertow.UndertowSigns;
import io.github.pkeppeler.deepcharter.handbook.HandbookChapters;
import io.github.pkeppeler.deepcharter.handbook.HandbookProgressData;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveLine;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveMemory;
import io.github.pkeppeler.deepcharter.handbook.ObjectiveState;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.test.support.UnreadableChecks;
import io.github.pkeppeler.deepcharter.test.support.WorldData;
import io.github.pkeppeler.deepcharter.wreck.ChalkTuning;
import io.github.pkeppeler.deepcharter.wreck.CrawlerData;
import io.github.pkeppeler.deepcharter.wreck.CrawlerWreck;
import io.github.pkeppeler.deepcharter.wreck.ProspectorTrail;
import io.github.pkeppeler.deepcharter.wreck.SiphonChalk;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Server GameTests for Roz's chalk on the siphon pipes (#713, ADR 0315), beside pipes that stand as the world's do. */
public class SiphonChalkTest {
    private static final String CHALK = "message.deepcharter.chalk.";
    private static final int X = 34_000;
    private static final int Z = 36_000;
    /** Blocks cleared round each pipe: past what a player reads from, so that no pipe of the world's is near. */
    private static final int ROOM = 18;

    /** Ticks in which each player is looked round three times ({@link ChalkTuning#lookTicks}). */
    private static final int LOOKS = 60;

    /** Past the ticks after which the last pipe speaks again ({@link ChalkTuning#again}). */
    private static final int AGAIN = 1_260;

    /** The phase between the sixth and the seventh. */
    private static final int SOON_BACK = 100;

    /**
     * Rider and walker read a pipe they see, once, and hear it, and their objective line keeps the way. One that stands
     * behind rock says nothing until the rock is gone, nor does one too near the last. The last speaks again to whoever
     * comes back to it after a while. It is silent while a creature holds the reader, while a crew has the wreck away,
     * while the record cannot be read, and for a crew that has had its Crawler.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 30 * LOOKS + AGAIN)
    public void aPipeInSightSaysWhichWayTheCrawlerLies(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, Checkpoint.LAYER);
        MinecraftServer server = level.getServer();
        BlockPos wreck = CrawlerWreck.place(level).orElseThrow();
        int foot = SiphonChalk.rivers(level).getFirst().surface() + 1;
        BlockPos first = new BlockPos(X, foot, Z);
        BlockPos soon = first.east(ChalkTuning.DEFAULT.apart() / 2);
        BlockPos next = first.east(ChalkTuning.DEFAULT.apart() + ROOM);
        Vec3 gone = Vec3.atBottomCenterOf(first.west(ChalkTuning.DEFAULT.near() + 1));
        MockPlayer pilot = player(helper, "ChalkPilot");
        MockPlayer rider = player(helper, "ChalkRider");
        MockPlayer had = player(helper, "ChalkHad");
        CharterId charter = TestCharters.found(helper, server, pilot.player());
        TestCharters.join(helper, server, charter, pilot.player(), rider.player());
        PodEntity own = TestEntities.create(PodRegistry.CRAWLER, level);
        PodComponents.register(own, TestCharters.found(helper, server, had.player()));
        for (BlockPos pipe : List.of(first, soon, next)) {
            FarChunks.overBlocks(level, pipe.getX() - ROOM, pipe.getZ() - ROOM, pipe.getX() + ROOM, pipe.getZ() + ROOM)
                    .forEach(at -> FarChunks.force(helper, level, at.chunkX(), at.chunkZ()));
        }
        PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
        pod.setNoGravity(true);
        PodComponents.register(pod, charter);
        PodFuel.fillTank(pod);
        ObjectiveMemory.change(pilot.player(), memory -> memory.withFlown().withDrilled());
        TestCleanups.onFinish(helper, pod::discard);
        FarChunks.Deadline deadline = FarChunks.deadline();
        int[] phase = {0};
        long[] since = {0};
        TestTicks.each(helper, () -> {
            if (phase[0] > 0 && helper.getTick() - since[0] <= (phase[0] == 7 ? AGAIN : LOOKS)) {
                return;
            }
            switch (phase[0]) {
                case 0 -> {
                    boolean ready = List.of(first, soon, next).stream().allMatch(level::isPositionEntityTicking);
                    deadline.await(helper, level, ready, () -> "the rooms do not tick");
                    if (!ready) {
                        return;
                    }
                    List.of(first, soon, next).forEach(pipe -> stand(level, pipe));
                    wall(level, first, Blocks.STONE);
                    pod.setPos(Vec3.atBottomCenterOf(first.west(12)));
                    level.addFreshEntity(pod);
                    for (MockPlayer aboard : List.of(pilot, rider)) {
                        aboard.teleportTo(level, pod.position(), 0f, 0f);
                        expect(helper, aboard.player().startRiding(pod), "a player could not board");
                    }
                    had.teleportTo(level, Vec3.atBottomCenterOf(first.west(10)), 0f, 0f);
                }
                case 1 -> {
                    expectRead(helper, pilot, 0, "behind rock");
                    expect(helper, objective(pilot).isEmpty(), "nobody has read it and the objective line knows");
                    wall(level, first, Blocks.AIR);
                }
                case 2 -> {
                    for (MockPlayer aboard : List.of(pilot, rider)) {
                        expect(
                                helper,
                                chalk(aboard).equals(List.of(SiphonChalk.line(first, wreck))),
                                "aboard, %s was read and not %s once",
                                chalk(aboard),
                                SiphonChalk.line(first, wreck));
                    }
                    expectRead(helper, had, 0, "by a crew that has had its Crawler");
                    expect(helper, objective(had).isEmpty(), "a crew that has had its Crawler is sent to one");
                    expectObjective(helper, pilot, ObjectiveState.CRAWLER_BELOW, wreck);
                    // Out of the layer, to fetch a pod that tows, with nothing else to do.
                    HandbookChapters.all(server).stream()
                            .flatMap(chapter -> chapter.value().directives().stream())
                            .forEach(entry -> HandbookProgressData.get(server).complete(charter, entry.id()));
                    Vec3 here = pilot.player().position();
                    pilot.player().setPos(here.x, TestLayers.worldY(Checkpoint.LAYER - 1, 60), here.z);
                    expectObjective(helper, pilot, ObjectiveState.NEXT_CRAWLER, wreck);
                    pilot.player().stopRiding();
                    pilot.teleportTo(level, Vec3.atBottomCenterOf(soon.west(8)), 0f, 0f);
                }
                case 3 -> {
                    expectRead(helper, pilot, 1, "at a pipe near the last");
                    expectObjective(helper, pilot, ObjectiveState.CRAWLER_BELOW, wreck);
                    pilot.teleportTo(level, Vec3.atBottomCenterOf(next.west(8)), 0f, 0f);
                }
                case 4 -> {
                    expectRead(helper, pilot, 2, "on foot at the next");
                    expect(
                            helper,
                            chalk(pilot).getLast().equals(SiphonChalk.line(next, wreck)),
                            "the next says %s",
                            chalk(pilot).getLast());
                    pilot.teleportTo(level, Vec3.atBottomCenterOf(first.west(8)), 0f, 0f);
                }
                case 5 -> {
                    expectRead(helper, pilot, 3, "back at the first from the next");
                    pilot.teleportTo(level, gone, 0f, 0f);
                }
                case 6 -> {
                    pilot.teleportTo(level, Vec3.atBottomCenterOf(first.west(8)), 0f, 0f);
                    phase[0] = SOON_BACK;
                    since[0] = helper.getTick();
                    return;
                }
                case SOON_BACK -> {
                    expectRead(helper, pilot, 3, "by somebody who only stepped aside");
                    pilot.teleportTo(level, gone, 0f, 0f);
                    phase[0] = 7;
                    since[0] = helper.getTick();
                    return;
                }
                case 7 -> pilot.teleportTo(level, Vec3.atBottomCenterOf(first.west(8)), 0f, 0f);
                case 8 -> {
                    expectRead(helper, pilot, 4, "by somebody who comes back after a while");
                    rider.player().stopRiding();
                    pod.setPos(Vec3.atBottomCenterOf(next.west(8)));
                    pod.setAttached(
                            UndertowSigns.SIGNS,
                            Versioned.of(new UndertowSigns.Signs(UndertowSigns.Does.COILS, Vec3.ZERO, 1, 0)));
                    pilot.teleportTo(level, pod.position(), 0f, 0f);
                    expect(helper, pilot.player().startRiding(pod), "the pilot could not board again");
                }
                case 9 -> {
                    expectRead(helper, pilot, 4, "by somebody whom a creature holds");
                    pod.setAttached(UndertowSigns.SIGNS, Versioned.of(UndertowSigns.Signs.NONE));
                }
                case 10 -> {
                    expectRead(helper, pilot, 5, "once it let go");
                    if (server.getTickCount() % ChalkTuning.DEFAULT.lookTicks() != 0) {
                        return;
                    }
                    pilot.player().stopRiding();
                    pilot.teleportTo(level, Vec3.atBottomCenterOf(first.west(8)), 0f, 0f);
                    PodEntity taken = TestEntities.create(PodRegistry.CRAWLER, level);
                    TestCleanups.onFinish(helper, taken::discard);
                    taken.setHull(0f);
                    taken.setPos(Vec3.atBottomCenterOf(soon.west(8)));
                    level.addFreshEntity(taken);
                    Runnable look =
                            () -> ServerTickEvents.END_LEVEL_TICK.invoker().onEndTick(level);
                    WorldData.with(server, CrawlerData.TYPE, takenBy(level, taken), () -> {
                        look.run();
                        expectRead(helper, pilot, 5, "while a crew has the wreck away");
                        expect(helper, objective(pilot).isEmpty(), "the line leads to a wreck that is away");
                    });
                    UnreadableChecks.assertSavedDataNoThrow(
                            helper,
                            "the chalk",
                            server,
                            CrawlerData.TYPE,
                            Map.of("look", look, "objective line", () -> objective(pilot)));
                    expectRead(helper, pilot, 5, "with a record that cannot be read");
                }
                case 11 -> {
                    expectRead(helper, pilot, 6, "once the wreck is there again");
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

    /** The world's record with {@code wreck} set at Checkpoint and away from it since now. */
    private static CrawlerData takenBy(ServerLevel level, PodEntity wreck) {
        JsonObject find = new JsonObject();
        find.addProperty("wreck", wreck.getStringUUID());
        find.addProperty("taken", level.getGameTime());
        JsonObject set = new JsonObject();
        set.add(level.dimension().identifier().toString(), find);
        JsonObject saved = CrawlerData.CODEC
                .encodeStart(JsonOps.INSTANCE, new CrawlerData())
                .getOrThrow()
                .getAsJsonObject();
        saved.add("set", set);
        return CrawlerData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
    }

    /** Each line comes with a sound of its own. */
    private static void expectRead(GameTestHelper helper, MockPlayer player, int times, String when) {
        List<Component> read = chalk(player);
        expect(helper, read.size() == times, "%s: chalk was read %s times, not %s: %s", when, read.size(), times, read);
        long heard = player.soundsHeard().stream()
                .filter(DeepSound.UI_CONFIRM.event().location()::equals)
                .count();
        expect(helper, heard >= times, "%s: %s lines came with %s sounds", when, times, heard);
    }

    /** The objective line of {@code player} while it leads to the Crawler. */
    private static Optional<ObjectiveLine.Verdict> objective(MockPlayer player) {
        return ObjectiveLine.decide(player.player().level().getServer(), player.player())
                .filter(verdict -> verdict.state() == ObjectiveState.CRAWLER_BELOW
                        || verdict.state() == ObjectiveState.NEXT_CRAWLER);
    }

    private static void expectObjective(
            GameTestHelper helper, MockPlayer player, ObjectiveState state, BlockPos wreck) {
        ObjectiveLine.Verdict verdict = ObjectiveLine.decide(
                        player.player().level().getServer(), player.player())
                .orElseThrow();
        ProspectorTrail.Way way = ProspectorTrail.way(
                player.player().level(),
                player.player().blockPosition(),
                new ProspectorTrail.Place(player.player().level().dimension(), wreck, Checkpoint.HEIGHT));
        Component due = Component.translatable(
                "deepcharter.objective.crawler.below",
                way.metres(),
                Component.translatable("deepcharter.compass." + way.point()));
        expect(
                helper,
                verdict.state() == state
                        && verdict.line()
                                .filter(line -> line.text().equals(due)
                                        && line.target().isEmpty()
                                        && line.eighth().equals(Optional.of(way.eighth())))
                                .isPresent(),
                "the objective line is %s, not %s in %s",
                verdict,
                due,
                state);
    }

    /** Rough steps, a word in place of a figure when close, and the Hauler past what a tug should tow. */
    @GameTest
    public void theLineGivesTheRoughWayAndAsksForAHaulerWhenItIsFar(GameTestHelper helper) {
        BlockPos wreck = BlockPos.ZERO;
        expectLine(helper, wreck.offset(60, 100, 60), wreck, "close");
        expectLine(helper, wreck.offset(0, 100, 100), wreck, "way", 100L, "N");
        expectLine(helper, wreck.offset(-250, 100, -240), wreck, "way", 350L, "SE");
        expectLine(helper, wreck.offset(500, 100, 0), wreck, "way", 500L, "W");
        expectLine(helper, wreck.offset(524, 100, 0), wreck, "way", 500L, "W");
        expectLine(helper, wreck.offset(530, 100, 0), wreck, "far", 550L, "W");
        helper.succeed();
    }

    private static void expectLine(GameTestHelper helper, BlockPos pipe, BlockPos wreck, String kind, Object... said) {
        Component line = SiphonChalk.line(pipe, wreck);
        Component due = said.length == 0
                ? Component.translatable(CHALK + kind)
                : Component.translatable(
                        CHALK + kind, said[0], Component.translatable("deepcharter.compass." + said[1]));
        expect(helper, line.equals(due), "from %s the chalk says %s, not %s", pipe, line, due);
    }

    private static MockPlayer player(GameTestHelper helper, String name) {
        MockPlayer mock = MockPlayers.join(helper, name);
        mock.player().setGameMode(GameType.CREATIVE);
        return mock;
    }

    /** A room, its floor in the river's row, and a pipe in its middle as {@code StillRiversFeature} stands one. */
    private static void stand(ServerLevel level, BlockPos pipe) {
        int x = pipe.getX();
        int z = pipe.getZ();
        RoomCarver.carve(level, x - ROOM, x + ROOM, pipe.getY() - 1, pipe.getY() - 1, z - ROOM, z + ROOM, Blocks.STONE);
        RoomCarver.carve(level, x - ROOM, x + ROOM, pipe.getY(), pipe.getY() + 7, z - ROOM, z + ROOM, Blocks.AIR);
        for (int up = 0; up <= 7; up++) {
            Block length = up == 0 || up == 7 ? ColonyKit.PIPE_BRASS : ColonyKit.PIPE;
            level.setBlock(pipe.above(up), length.defaultBlockState(), Block.UPDATE_ALL);
        }
    }

    private static void wall(ServerLevel level, BlockPos pipe, Block block) {
        BlockPos.betweenClosed(pipe.offset(-5, 0, -ROOM), pipe.offset(-5, 7, ROOM))
                .forEach(at -> level.setBlock(at, block.defaultBlockState(), Block.UPDATE_ALL));
    }

    private static List<Component> chalk(MockPlayer player) {
        player.readSent();
        return player.actionBarMessages().stream()
                .filter(line -> line.getContents() instanceof TranslatableContents said
                        && said.getKey().startsWith(CHALK))
                .toList();
    }
}
