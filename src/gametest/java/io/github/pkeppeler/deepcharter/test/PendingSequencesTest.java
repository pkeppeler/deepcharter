package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.test.mixin.GameTestInfoErrorAccess;
import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.PendingSequences;
import io.github.pkeppeler.deepcharter.test.support.SequenceProgress;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import net.minecraft.gametest.framework.GameTestSequence;
import org.jspecify.annotations.Nullable;

/** The verdict of {@link PendingSequences} on a test that succeeds with a sequence unfinished (#1107). */
public class PendingSequencesTest {
    private static final String ENVIRONMENT = "deepcharter-test:pending_sequences";
    private static final AtomicReference<@Nullable GameTestInfo> SUBJECT = new AtomicReference<>();
    private static final AtomicReference<@Nullable GameTestInfo> OUTSIDE_SUBJECT = new AtomicReference<>();
    /** Succeeded at the end of the server tick, outside its own test tick, then forgotten. */
    private static final AtomicReference<@Nullable GameTestHelper> TO_SUCCEED = new AtomicReference<>();

    static {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            @Nullable GameTestHelper helper = TO_SUCCEED.getAndSet(null);
            if (helper != null) {
                helper.succeed();
            }
        });
    }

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
     * Fails by design: it succeeds with its sequence unfinished.
     * {@link #theRunnerFailsASuccessWithAnUnfinishedSequence} reads it.
     */
    @GameTest(environment = ENVIRONMENT, required = false)
    public void subjectAnUnfinishedSequence(GameTestHelper helper) {
        SUBJECT.set(MockPlayers.testInfo(helper));
        helper.startSequence().thenIdle(20).thenExecute(() -> {});
        helper.succeed();
    }

    /** The runner's own hook, end to end: nothing here calls the verdict, so only the hook can fail the subject. */
    @GameTest(environment = ENVIRONMENT)
    public void theRunnerFailsASuccessWithAnUnfinishedSequence(GameTestHelper helper) {
        expectRunnerFailure(helper, SUBJECT);
    }

    /**
     * Fails by design: it is succeeded from outside its own tick, with its sequence unfinished.
     * {@link #theRunnerFailsASuccessFromOutsideTheTestsTick} reads it.
     */
    @GameTest(environment = ENVIRONMENT, required = false)
    public void subjectASuccessFromOutsideTheTestsTick(GameTestHelper helper) {
        OUTSIDE_SUBJECT.set(MockPlayers.testInfo(helper));
        helper.startSequence().thenIdle(20).thenExecute(() -> {});
        helper.runAfterDelay(1, () -> TO_SUCCEED.set(helper));
    }

    /**
     * No listener hears of a success from outside the test's tick, so the runner's batch moves on only when a later
     * test of it finishes: this one.
     */
    @GameTest(environment = ENVIRONMENT)
    public void theRunnerFailsASuccessFromOutsideTheTestsTick(GameTestHelper helper) {
        expectRunnerFailure(helper, OUTSIDE_SUBJECT);
    }

    /** Waits for {@code subject} to finish, then expects the runner to have failed it for its unfinished sequence. */
    private static void expectRunnerFailure(GameTestHelper helper, AtomicReference<@Nullable GameTestInfo> subject) {
        helper.succeedWhen(() -> {
            @Nullable GameTestInfo info = subject.get();
            if (info == null || !info.isDone()) {
                throw helper.assertionException("the subject has not finished");
            }
            @Nullable GameTestException failed = info.getError();
            String message =
                    failed == null ? "nothing" : failed.getDescription().getString();
            expect(
                    helper,
                    message.contains("succeeded before its sequences finished (sequence 1 of 1 ran 0 of its 2 steps)"),
                    "the runner's verdict on the subject was: %s",
                    message);
        });
    }
}
