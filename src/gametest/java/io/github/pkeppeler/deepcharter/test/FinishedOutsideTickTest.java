package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.test.support.FarChunks;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ProbeInfos;
import io.github.pkeppeler.deepcharter.test.support.ProgressLines;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestListener;
import net.minecraft.gametest.framework.GameTestRunner;
import net.minecraft.gametest.framework.GameTestTicker;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * A test that finishes outside its own tick is reported to its listeners, once (#2623). The cases end probes, which no
 * batch waits for: without the report they fail, and do not hang the run.
 */
public class FinishedOutsideTickTest {
    /** Ticks in which a second report would show. */
    private static final int WATCHED_TICKS = 5;

    /** Holds the subject and its reader in one batch. */
    private static final String ENVIRONMENT = "deepcharter-test:finished_outside_tick";

    private static final AtomicReference<@Nullable Heard> IN_ITS_TICK = new AtomicReference<>();
    private static final AtomicReference<@Nullable Runnable> AFTER_TICK = new AtomicReference<>();

    static {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            @Nullable Runnable pending = AFTER_TICK.getAndSet(null);
            if (pending != null) {
                pending.run();
            }
        });
    }

    private record Heard(List<String> verdicts) implements GameTestListener {
        static Heard by(GameTestInfo info) {
            Heard heard = new Heard(new ArrayList<>());
            info.addListener(heard);
            return heard;
        }

        @Override
        public void testStructureLoaded(GameTestInfo info) {}

        @Override
        public void testPassed(GameTestInfo info, GameTestRunner runner) {
            verdicts.add("passed");
        }

        @Override
        public void testFailed(GameTestInfo info, GameTestRunner runner) {
            verdicts.add("failed");
        }

        @Override
        public void testAddedForRerun(GameTestInfo original, GameTestInfo copy, GameTestRunner runner) {}
    }

    /** From an end-of-tick event, as the server's task queue does. */
    @GameTest
    public void aTestFinishedBetweenTicksIsReportedOnce(GameTestHelper helper) {
        expectReported(helper, "passed", probe -> AFTER_TICK.set(() -> finish(probe)));
    }

    /** From another test's tick, after its own turn: the ticker drops it at the end of this tick. */
    @GameTest
    public void aTestFinishedByAnotherTestIsReportedOnce(GameTestHelper helper) {
        expectReported(helper, "passed", FinishedOutsideTickTest::finish);
    }

    @GameTest
    public void aFailureOutsideTheTickIsReportedAsOne(GameTestHelper helper) {
        expectReported(helper, "failed", probe -> {
            probe.fail(new GameTestAssertException(Component.literal("fails by design"), 0));
            finish(probe);
        });
    }

    /** Passes in its own tick, as most tests do. {@link #aTestFinishedInItsOwnTickIsReportedOnce} reads it. */
    @GameTest(environment = ENVIRONMENT)
    public void subjectAPassInItsOwnTick(GameTestHelper helper) {
        IN_ITS_TICK.set(Heard.by(MockPlayers.testInfo(helper)));
        helper.succeed();
    }

    /** The report for a test finished outside its tick leaves alone one that its own tick has reported. */
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + WATCHED_TICKS, environment = ENVIRONMENT)
    public void aTestFinishedInItsOwnTickIsReportedOnce(GameTestHelper helper) {
        FarChunks.Deadline deadline = FarChunks.deadline();
        int[] watched = {0};
        TestTicks.each(helper, () -> {
            @Nullable Heard heard = IN_ITS_TICK.get();
            boolean reported = heard != null && !heard.verdicts().isEmpty();
            deadline.await(helper, helper.getLevel(), reported, () -> "the subject was not reported");
            if (heard == null || !reported || ++watched[0] <= WATCHED_TICKS) {
                return;
            }
            expectVerdict(helper, heard, "passed");
            helper.succeed();
        });
    }

    @GameTest
    public void anUnchangedProgressBarIsNotLoggedAgain(GameTestHelper helper) {
        ProgressLines lines = new ProgressLines();
        long start = -5;
        expect(helper, lines.due("[+_]", start), "the first bar was not logged");
        expect(helper, !lines.due("[+_]", start + 1), "an equal bar was logged at once");
        expect(helper, lines.due("[++]", start + 2), "a changed bar was not logged");
        expect(
                helper,
                !lines.due("[++]", start + 1 + ProgressLines.REPEAT_NANOS),
                "an equal bar was logged before the repeat was due");
        expect(
                helper,
                lines.due("[++]", start + 2 + ProgressLines.REPEAT_NANOS),
                "an equal bar was not logged when the repeat was due");
        helper.succeed();
    }

    private static void finish(GameTestInfo probe) {
        ProbeInfos.finish(probe);
        GameTestTicker.SINGLETON.add(probe);
    }

    /** Ends a new probe with {@code end}, then expects its listeners to hear {@code verdict} and no more. */
    private static void expectReported(GameTestHelper helper, String verdict, Consumer<GameTestInfo> end) {
        GameTestInfo probe = ProbeInfos.of(MockPlayers.testInfo(helper), helper.getLevel());
        Heard heard = Heard.by(probe);
        end.accept(probe);
        helper.startSequence()
                .thenIdle(WATCHED_TICKS)
                .thenExecute(() -> expectVerdict(helper, heard, verdict))
                .thenSucceed();
    }

    private static void expectVerdict(GameTestHelper helper, Heard heard, String verdict) {
        expect(
                helper,
                heard.verdicts().equals(List.of(verdict)),
                "the listeners should hear [%s] and heard %s",
                verdict,
                heard.verdicts());
    }
}
