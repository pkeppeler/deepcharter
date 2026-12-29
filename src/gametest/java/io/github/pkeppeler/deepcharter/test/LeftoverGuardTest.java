package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import com.mojang.authlib.GameProfile;
import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.LeftoverGuard;
import io.github.pkeppeler.deepcharter.test.support.MockPlayer;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ServerDistances;
import io.github.pkeppeler.deepcharter.test.support.Subjects;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import org.jspecify.annotations.Nullable;

/**
 * Server GameTests for {@code LeftoverGuard} and {@code ServerDistances} (#2669). A {@code required = false} subject
 * leaves behind what every later test would meet, and the test beside it in the batch reads how the guard failed it.
 */
public class LeftoverGuardTest {
    private static final String ENVIRONMENT = "deepcharter-test:leftover_guard";

    private static final int HELD = 5;

    private static final AtomicReference<@Nullable GameTestInfo> LEFT = new AtomicReference<>();
    private static final AtomicReference<@Nullable GameTestInfo> FAILED = new AtomicReference<>();
    private static final AtomicReference<@Nullable GameTestInfo> SET = new AtomicReference<>();
    private static final AtomicReference<@Nullable GameTestInfo> FIRST_HOLDER = new AtomicReference<>();
    private static final AtomicReference<@Nullable GameTestInfo> LAST_HOLDER = new AtomicReference<>();

    /** The server's own simulation distance, before the first of the two holders takes it. */
    private static int own;

    private static PlayerList players(GameTestHelper helper) {
        return helper.getLevel().getServer().getPlayerList();
    }

    private static MockPlayer joinWithNoOwner(GameTestHelper helper, String name) {
        return MockPlayers.join(
                helper.getLevel().getServer(),
                name,
                helper.getLevel(),
                helper.absoluteVec(MockPlayers.STRUCTURE_SPAWN));
    }

    private static void expectOffline(GameTestHelper helper, String name) {
        expect(helper, players(helper).getPlayerByName(name) == null, "%s should have been taken away", name);
    }

    /** Fails by design. {@link #aMockLeftOnlineFailsItsTestAndLeaves} reads it. */
    @GameTest(environment = ENVIRONMENT, required = false)
    public void subjectLeavesAMock(GameTestHelper helper) {
        LEFT.set(MockPlayers.testInfo(helper));
        joinWithNoOwner(helper, "left-online");
        helper.succeed();
    }

    @GameTest(environment = ENVIRONMENT, maxTicks = Subjects.MAX_TICKS)
    public void aMockLeftOnlineFailsItsTestAndLeaves(GameTestHelper helper) {
        Subjects.whenDone(helper, LEFT, message -> {
            expect(
                    helper,
                    message.contains("subject_leaves_amock has finished and left its mock player left-online online"),
                    "the subject's failure should name it and the player: %s",
                    message);
            expectOffline(helper, "left-online");
        });
    }

    /** Fails by design, by itself. {@link #aFailedTestKeepsItsOwnFailureAndItsMockLeaves} reads it. */
    @GameTest(environment = ENVIRONMENT, required = false)
    public void subjectFailsWithAMockOnline(GameTestHelper helper) {
        FAILED.set(MockPlayers.testInfo(helper));
        joinWithNoOwner(helper, "failed-online");
        throw failure(helper, "a failure of its own");
    }

    @GameTest(environment = ENVIRONMENT, maxTicks = Subjects.MAX_TICKS)
    public void aFailedTestKeepsItsOwnFailureAndItsMockLeaves(GameTestHelper helper) {
        Subjects.whenDone(helper, FAILED, message -> {
            expect(helper, message.contains("a failure of its own"), "the subject failed with: %s", message);
            expectOffline(helper, "failed-online");
        });
    }

    /** Fails by design. {@link #aDistanceLeftChangedFailsItsTestAndIsPutBack} reads it. */
    @GameTest(environment = ENVIRONMENT, required = false)
    public void subjectLeavesTheViewDistance(GameTestHelper helper) {
        SET.set(MockPlayers.testInfo(helper));
        players(helper).setViewDistance(players(helper).getViewDistance() + 1);
        helper.succeed();
    }

    @GameTest(environment = ENVIRONMENT, maxTicks = Subjects.MAX_TICKS)
    public void aDistanceLeftChangedFailsItsTestAndIsPutBack(GameTestHelper helper) {
        Subjects.whenDone(helper, SET, message -> {
            int now = players(helper).getViewDistance();
            expect(
                    helper,
                    message.contains("subject_leaves_the_view_distance left the server's view distance at " + (now + 1)
                            + ", which was " + now),
                    "the subject's failure should say what it left, and the distance be back, now %s: %s",
                    now,
                    message);
        });
    }

    /** What {@code LeftoverGuard} throws now, or nothing when it finds the server as it should be. */
    private static String refusal(MinecraftServer server) {
        try {
            LeftoverGuard.check(server);
            return "";
        } catch (IllegalStateException refused) {
            return String.valueOf(refused.getMessage());
        }
    }

    /** Joined past {@code MockPlayers}, all in one tick: at the end of the tick the guard would stop the run. */
    @GameTest(environment = ENVIRONMENT)
    public void aPlayerMockPlayersDoesNotKnowIsRefused(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        CommonListenerCookie cookie =
                CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "stranger"), false);
        ServerPlayer stranger =
                new ServerPlayer(server, server.overworld(), cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, stranger, cookie);
        String refused;
        try {
            refused = refusal(server);
        } finally {
            server.getPlayerList().remove(stranger);
        }
        expect(
                helper,
                refused.contains("MockPlayers does not know the online player stranger"),
                "the guard should name the stranger: %s",
                refused);
        expect(helper, refusal(server).isEmpty(), "with them gone it should find nothing");
        helper.succeed();
    }

    /** The server runs the task between its ticks, so no test is there to own the mock. */
    @GameTest(environment = ENVIRONMENT)
    public void aMockJoinedOutsideEveryTestsTickIsRefused(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        AtomicReference<@Nullable String> refused = new AtomicReference<>();
        server.schedule(new TickTask(server.getTickCount(), () -> {
            MockPlayer mock = joinWithNoOwner(helper, "nobodys-mock");
            try {
                refused.set(refusal(server));
            } finally {
                mock.leave();
            }
        }));
        helper.succeedWhen(() -> {
            String message = refused.get();
            expect(
                    helper,
                    message != null
                            && message.contains("The mock player nobodys-mock was joined with no owner while no test"),
                    "the guard should name the mock: %s",
                    message);
        });
    }

    /** Set and put back in one tick: the guard is asked in between, as it asks before a test ticks. */
    @GameTest(environment = ENVIRONMENT)
    public void aDistanceChangedWhileNoTestTickedNamesNone(GameTestHelper helper) {
        PlayerList players = players(helper);
        int before = players.getViewDistance();
        players.setViewDistance(before + 1);
        String refused;
        try {
            refused = refusal(helper.getLevel().getServer());
        } finally {
            players.setViewDistance(before);
        }
        expect(
                helper,
                refused.contains(
                        "view distance was changed from " + before + " to " + (before + 1) + " while no test ticked"),
                "the guard should say what changed: %s",
                refused);
        helper.succeed();
    }

    /** The guard's own look before a test ticks, with a distance changed since the last one. */
    @GameTest(environment = ENVIRONMENT)
    public void aDistanceChangedBeforeATestTicksStopsIt(GameTestHelper helper) {
        PlayerList players = players(helper);
        GameTestInfo test = MockPlayers.testInfo(helper);
        int before = players.getViewDistance();
        players.setViewDistance(before + 1);
        String refused = "";
        try {
            LeftoverGuard.enter(test);
        } catch (IllegalStateException e) {
            refused = String.valueOf(e.getMessage());
        } finally {
            players.setViewDistance(before);
        }
        expect(
                helper,
                refused.contains("view distance was changed from " + before + " to " + (before + 1)),
                "the look before a tick should refuse the change: %s",
                refused);
        helper.succeed();
    }

    /** Without the look at the end of each tick, what no test can be named for stays for the rest of the run. */
    @GameTest(environment = ENVIRONMENT)
    public void theEndOfATickIsChecked(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    int checked = LeftoverGuard.checkedAtEndOfTick();
                    expect(
                            helper,
                            checked == server.getTickCount() - 1,
                            "the end of tick %s should be checked, the last one that was is %s",
                            server.getTickCount() - 1,
                            checked);
                })
                .thenSucceed();
    }

    /** Takes the distance first and lets it go first: each test restoring what it had seen left it changed then. */
    @GameTest(environment = ENVIRONMENT, maxTicks = Subjects.MAX_TICKS)
    public void theFirstHolderOfADistanceEndsFirst(GameTestHelper helper) {
        own = players(helper).getSimulationDistance();
        ServerDistances.holdSimulation(helper, HELD);
        FIRST_HOLDER.set(MockPlayers.testInfo(helper));
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            boolean both = LAST_HOLDER.get() != null;
            deadline.await(helper, helper.getLevel(), both, () -> "the other holder did not start");
            if (both) {
                helper.succeed();
            }
        });
    }

    /** Still has the distance it holds once the first holder has ended, and refuses a second value meanwhile. */
    @GameTest(environment = ENVIRONMENT, maxTicks = Subjects.MAX_TICKS)
    public void theLastHolderOfADistanceKeepsIt(GameTestHelper helper) {
        boolean[] holds = {false};
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            @Nullable GameTestInfo first = FIRST_HOLDER.get();
            deadline.await(
                    helper,
                    helper.getLevel(),
                    first != null && first.isDone(),
                    () -> "the first holder did not start and end");
            if (first == null) {
                return;
            }
            if (!holds[0]) {
                holds[0] = true;
                expectRefused(helper, HELD + 1);
                ServerDistances.holdSimulation(helper, HELD);
                LAST_HOLDER.set(MockPlayers.testInfo(helper));
                return;
            }
            if (first.isDone()) {
                int now = players(helper).getSimulationDistance();
                expect(helper, now == HELD, "the distance should still be held at %s, it is %s", HELD, now);
                helper.succeed();
            }
        });
    }

    private static void expectRefused(GameTestHelper helper, int chunks) {
        try {
            ServerDistances.holdSimulation(helper, chunks);
        } catch (IllegalStateException refused) {
            return;
        }
        throw failure(helper, "a second value was taken while another test holds the distance");
    }

    @GameTest(environment = ENVIRONMENT, maxTicks = Subjects.MAX_TICKS)
    public void theServersOwnDistanceIsBackAfterTheLastHolder(GameTestHelper helper) {
        Subjects.whenDone(helper, LAST_HOLDER, message -> {
            int now = players(helper).getSimulationDistance();
            expect(helper, now == own, "the server's own distance is %s, it is %s", own, now);
        });
    }
}
