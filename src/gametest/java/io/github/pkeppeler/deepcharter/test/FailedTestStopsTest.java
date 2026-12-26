package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;
import static io.github.pkeppeler.deepcharter.test.support.Failures.failure;

import io.github.pkeppeler.deepcharter.test.support.MockPlayers;
import io.github.pkeppeler.deepcharter.test.support.TestCleanups;
import io.github.pkeppeler.deepcharter.test.support.TestTicks;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import org.jspecify.annotations.Nullable;

/** A test that has failed does not run again, so the failure reported is its first, and is cleaned up once (#2610). */
public class FailedTestStopsTest {
    private static final String ENVIRONMENT = "deepcharter-test:failed_test_stops";
    private static final AtomicReference<@Nullable GameTestInfo> SUBJECT = new AtomicReference<>();
    private static final AtomicInteger RUNS = new AtomicInteger();
    private static final AtomicInteger CLEANUPS = new AtomicInteger();

    /** Fails by design, on every run of its body. {@link #aFailedTestsBodyDoesNotRunAgain} reads it. */
    @GameTest(environment = ENVIRONMENT, required = false)
    public void subjectABodyThatFailsEachTick(GameTestHelper helper) {
        SUBJECT.set(MockPlayers.testInfo(helper));
        TestCleanups.onFinish(helper, CLEANUPS::incrementAndGet);
        TestTicks.each(helper, () -> {
            throw failure(helper, "failure %s", RUNS.incrementAndGet());
        });
    }

    @GameTest(environment = ENVIRONMENT)
    public void aFailedTestsBodyDoesNotRunAgain(GameTestHelper helper) {
        helper.succeedWhen(() -> {
            @Nullable GameTestInfo info = SUBJECT.get();
            if (info == null || !info.isDone()) {
                throw helper.assertionException("the subject has not finished");
            }
            @Nullable GameTestException failed = info.getError();
            String message =
                    failed == null ? "nothing" : failed.getDescription().getString();
            expect(
                    helper,
                    RUNS.get() == 1 && CLEANUPS.get() == 1 && message.contains("failure 1"),
                    "the subject's body ran %s times, its cleanup %s times, and it was reported with: %s",
                    RUNS.get(),
                    CLEANUPS.get(),
                    message);
        });
    }
}
