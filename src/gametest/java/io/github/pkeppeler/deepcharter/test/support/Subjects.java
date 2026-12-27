package io.github.pkeppeler.deepcharter.test.support;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import net.minecraft.gametest.framework.GameTestException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestInfo;
import org.jspecify.annotations.Nullable;

/**
 * Reads how the runner finished a subject: a {@code required = false} test that fails by design, in the batch of the
 * test that reads it.
 */
public final class Subjects {
    /** The {@code maxTicks} of a test that calls {@link #whenDone}. */
    public static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS;

    private Subjects() {}

    /**
     * Waits for {@code subject} to finish, gives {@code verdict} the message the runner failed it with ("nothing" if
     * it passed) and succeeds. Call it from the test method. The wait is a {@link FarChunks.Deadline}, not a count of
     * ticks: a test ticks only once its own chunks do, and an idle server runs 20 ticks in a few milliseconds, so a
     * subject can start long after its reader (#2623). It reads one tick after it finds the subject done, because a
     * guard can fail a test at the end of the tick it finished in ({@link TownBayGuard}).
     *
     * @throws IllegalStateException if the test's {@code maxTicks} is below {@link #MAX_TICKS}: it would end the wait
     */
    public static void whenDone(
            GameTestHelper helper, AtomicReference<@Nullable GameTestInfo> subject, Consumer<String> verdict) {
        int maxTicks = MockPlayers.testInfo(helper).getTimeoutTicks();
        if (maxTicks < MAX_TICKS) {
            throw new IllegalStateException("A test that waits for a subject needs maxTicks = Subjects.MAX_TICKS ("
                    + MAX_TICKS + ") or more; this one has " + maxTicks);
        }
        FarChunks.Deadline deadline = FarChunks.deadline();
        boolean[] seen = {false};
        TestTicks.each(helper, () -> {
            @Nullable GameTestInfo info = subject.get();
            boolean done = info != null && info.isDone();
            deadline.await(helper, helper.getLevel(), done, () -> "the subject has not finished (is it in this run?)");
            if (info == null || !done) {
                return;
            }
            if (!seen[0]) {
                seen[0] = true;
                return;
            }
            @Nullable GameTestException failed = info.getError();
            verdict.accept(failed == null ? "nothing" : failed.getDescription().getString());
            helper.succeed();
        });
    }
}
