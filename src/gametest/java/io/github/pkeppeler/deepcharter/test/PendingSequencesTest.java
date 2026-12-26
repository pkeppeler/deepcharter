package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.test.mixin.GameTestInfoErrorAccess;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PendingSequences;
import io.github.pkeppeler.deepcharter.test.support.SequenceProgress;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestSequence;
import org.jspecify.annotations.Nullable;

/** The verdict of {@link PendingSequences} on a test that succeeds with a sequence unfinished (#1107). */
public class PendingSequencesTest {
    private static final String FIXTURE_ENV = "DEEPCHARTER_PENDING_SEQUENCE_FIXTURE";

    /**
     * The verdict on a real succeeded test: it names the test and counts only the unfinished sequence. The case takes
     * the failure back and marks the sequence, so the runner's own hook passes it.
     */
    @GameTest
    public void successWithAnUnfinishedSequenceFails(GameTestHelper helper) {
        GameTestInfo info = MockPlayers.testInfo(helper);
        helper.startSequence().thenExecute(() -> {});
        GameTestSequence stuck = helper.startSequence();
        stuck.thenExecute(() -> {}).thenIdle(20).thenExecute(() -> {});
        helper.runAfterDelay(2, () -> {
            helper.succeed();
            PendingSequences.judge(info);
            @Nullable GameTestException failed = info.getError();
            ((GameTestInfoErrorAccess) info).deepcharter$setError(null);
            ((SequenceProgress) stuck).deepcharter$watch();
            String message =
                    failed == null ? "nothing" : failed.getDescription().getString();
            expect(
                    helper,
                    message.contains(info.id().toString())
                            && message.contains("(sequence 2 of 2 ran 1 of its 3 steps)"),
                    "the verdict was: %s",
                    message);
        });
    }

    /** A sequence that calls {@code thenSucceed} itself is finished, so the runner passes the test. */
    @GameTest
    public void aSequenceThatSucceedsItselfPasses(GameTestHelper helper) {
        AtomicBoolean ran = new AtomicBoolean();
        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> ran.set(true))
                .thenExecute(() -> expect(helper, ran.get(), "the step before did not run"))
                .thenSucceed();
    }

    /** Vanilla's {@code failIf} and {@link TestTicks#each} leave a sequence unfinished on purpose: they pass. */
    @GameTest
    public void watchingSequencesStayUnfinished(GameTestHelper helper) {
        helper.failIf(() -> expect(helper, false, "never passes"));
        TestTicks.each(helper, () -> {});
        helper.runAfterDelay(2, helper::succeed);
    }

    /**
     * The runner's own hook, end to end: a failing test can't be part of a green suite, so this one leaves its
     * sequence unfinished only when {@value #FIXTURE_ENV} is set. Run it with
     * {@code DEEPCHARTER_PENDING_SEQUENCE_FIXTURE=1 tools/gametest.sh 'pending_sequences_test_planted*'}: it must fail.
     */
    @GameTest
    public void plantedUnfinishedSequence(GameTestHelper helper) {
        if (System.getenv(FIXTURE_ENV) != null) {
            helper.startSequence().thenIdle(20).thenExecute(() -> {});
        }
        helper.succeed();
    }
}
