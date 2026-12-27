package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.ProbeInfos;
import io.github.pkeppeler.deepcharter.test.support.ProgressLines;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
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
 * A test that finishes outside its own tick is reported to its listeners, once (#2623). The runner's batch is one of
 * them and starts the next batch from the report, so a run hung when the last test of a batch finished so. The cases
 * end probes, which no batch waits for: without the report they fail, and do not hang the run.
 */
public class FinishedOutsideTickTest {
    /** Ticks in which a second report would show. */
    private static final int WATCHED_TICKS = 5;

    private static final AtomicReference<@Nullable Runnable> AFTER_TICK = new AtomicReference<>();

    static {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            @Nullable Runnable pending = AFTER_TICK.getAndSet(null);
            if (pending != null) {
                pending.run();
            }
        });
    }

    /** The verdicts one test's listeners were told. */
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
        GameTestInfo probe = ProbeInfos.of(MockPlayers.testInfo(helper), helper.getLevel());
        Heard heard = Heard.by(probe);
        AFTER_TICK.set(() -> finish(probe));
        expectAfterwards(helper, heard, "passed");
    }

    /** From another test's tick, after its own turn: the ticker drops it at the end of this tick. */
    @GameTest
    public void aTestFinishedByAnotherTestIsReportedOnce(GameTestHelper helper) {
        GameTestInfo probe = ProbeInfos.of(MockPlayers.testInfo(helper), helper.getLevel());
        Heard heard = Heard.by(probe);
        finish(probe);
        expectAfterwards(helper, heard, "passed");
    }

    @GameTest
    public void aFailureOutsideTheTickIsReportedAsOne(GameTestHelper helper) {
        GameTestInfo probe = ProbeInfos.of(MockPlayers.testInfo(helper), helper.getLevel());
        Heard heard = Heard.by(probe);
        probe.fail(new GameTestAssertException(Component.literal("fails by design"), 0));
        finish(probe);
        expectAfterwards(helper, heard, "failed");
    }

    /** A bar is logged when it changes, and again only after {@link ProgressLines#REPEAT_NANOS}. */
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

    private static void expectAfterwards(GameTestHelper helper, Heard heard, String verdict) {
        helper.startSequence()
                .thenIdle(WATCHED_TICKS)
                .thenExecute(() -> expect(
                        helper,
                        heard.verdicts().equals(List.of(verdict)),
                        "the listeners should hear [%s] and heard %s",
                        verdict,
                        heard.verdicts()))
                .thenSucceed();
    }
}
