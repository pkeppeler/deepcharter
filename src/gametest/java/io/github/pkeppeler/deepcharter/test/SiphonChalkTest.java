package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.colony.ColonyKit;
import io.github.pkeppeler.deepcharter.layer.Checkpoint;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodRegistry;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.RoomCarver;
import io.github.pkeppeler.deepcharter.test.support.TestCharters;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestEntities;
import io.github.pkeppeler.deepcharter.test.support.TestLayers;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.github.pkeppeler.deepcharter.wreck.ChalkTuning;
import io.github.pkeppeler.deepcharter.wreck.CrawlerWreck;
import io.github.pkeppeler.deepcharter.wreck.SiphonChalk;
import java.util.List;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Server GameTests for Roz's chalk on the siphon pipes (#713, ADR 0315), beside pipes stood as worldgen stands them. */
public class SiphonChalkTest {
    private static final String CHALK = "message.deepcharter.chalk.";
    private static final int X = 34_000;
    private static final int Z = 36_000;
    /** How far each room is cleared round its pipe: past what a player reads from, so that no pipe of the world's is near. */
    private static final int ROOM = 18;

    /** Ticks in which each player is looked round three times ({@link ChalkTuning#lookTicks}). */
    private static final int LOOKS = 60;

    /**
     * Rider and walker read a pipe they see, once. One that stands behind rock says nothing until the rock is gone, nor
     * does one too near the last. A crew that has had its Crawler reads none.
     */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 12 * LOOKS)
    public void aPipeInSightSaysOnceWhichWayTheCrawlerLies(GameTestHelper helper) {
        ServerLevel level = TestLayers.level(helper, Checkpoint.LAYER);
        BlockPos wreck = CrawlerWreck.place(level).orElseThrow();
        int foot = SiphonChalk.rivers(level).getFirst().surface() + 1;
        BlockPos first = new BlockPos(X, foot, Z);
        BlockPos soon = first.east(ChalkTuning.DEFAULT.apart() / 2);
        BlockPos next = first.east(ChalkTuning.DEFAULT.apart() + ROOM);
        MockPlayer pilot = player(helper, "ChalkPilot");
        MockPlayer rider = player(helper, "ChalkRider");
        MockPlayer had = player(helper, "ChalkHad");
        TestCharters.found(helper, level.getServer(), pilot.player());
        PodEntity own = TestEntities.create(PodRegistry.CRAWLER, level);
        PodComponents.register(own, TestCharters.found(helper, level.getServer(), had.player()));
        for (BlockPos pipe : List.of(first, soon, next)) {
            FarChunks.overBlocks(level, pipe.getX() - ROOM, pipe.getZ() - ROOM, pipe.getX() + ROOM, pipe.getZ() + ROOM)
                    .forEach(at -> FarChunks.force(helper, level, at.chunkX(), at.chunkZ()));
        }
        PodEntity pod = TestEntities.create(PodRegistry.PROSPECTOR, level);
        pod.setNoGravity(true);
        TestCleanups.onFinish(helper, pod::discard);
        FarChunks.Deadline deadline = FarChunks.deadline();
        int[] phase = {0};
        long[] since = {0};
        TestTicks.each(helper, () -> {
            if (phase[0] > 0 && helper.getTick() - since[0] <= LOOKS) {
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
                    expect(helper, chalk(pilot).isEmpty(), "chalk behind rock is read: %s", chalk(pilot));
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
                    expect(helper, chalk(had).isEmpty(), "a crew that has had its Crawler reads %s", chalk(had));
                    pilot.player().stopRiding();
                    pilot.teleportTo(level, Vec3.atBottomCenterOf(soon.west(8)), 0f, 0f);
                }
                case 3 -> {
                    expect(helper, chalk(pilot).size() == 1, "a pipe near the last speaks too: %s", chalk(pilot));
                    pilot.teleportTo(level, Vec3.atBottomCenterOf(next.west(8)), 0f, 0f);
                }
                case 4 -> {
                    expect(
                            helper,
                            chalk(pilot).size() == 2 && chalk(pilot).getLast().equals(SiphonChalk.line(next, wreck)),
                            "on foot the next one is read: %s",
                            chalk(pilot));
                    pilot.teleportTo(level, Vec3.atBottomCenterOf(first.west(8)), 0f, 0f);
                }
                case 5 -> {
                    expect(helper, chalk(pilot).size() == 2, "a pipe is read twice: %s", chalk(pilot));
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

    /** Rough steps, a word in place of a figure when close, and the Hauler past what a tug should tow. */
    @GameTest
    public void theLineGivesTheRoughWayAndAsksForAHaulerWhenItIsFar(GameTestHelper helper) {
        BlockPos wreck = new BlockPos(0, -1500, 0);
        expectLine(helper, new BlockPos(60, -1400, 60), wreck, "close");
        expectLine(helper, new BlockPos(0, -1400, 100), wreck, "way", 100L, "N");
        expectLine(helper, new BlockPos(-250, -1400, -240), wreck, "way", 350L, "SE");
        expectLine(helper, new BlockPos(500, -1400, 0), wreck, "way", 500L, "W");
        expectLine(helper, new BlockPos(530, -1400, 0), wreck, "far", 550L, "W");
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

    /** A room with a rock floor in the river's row and a pipe in its middle, as {@code StillRiversFeature} stands one. */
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
