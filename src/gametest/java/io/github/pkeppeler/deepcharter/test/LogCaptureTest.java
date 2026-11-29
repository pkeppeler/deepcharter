package io.github.pkeppeler.deepcharter.test;

import static io.github.pkeppeler.deepcharter.test.support.Failures.expect;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.test.support.LogCapture;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;

/**
 * A {@link LogCapture} does not cut the mod's logger off from the root's appenders (#1779): a message logged after a
 * capture still reaches the console and the log files, which hang on the root.
 */
public class LogCaptureTest {
    private static final String KEY = "log-capture-test: reaches the root";

    @GameTest
    public void aMessageLoggedAfterACaptureStillReachesTheRootAppenders(GameTestHelper helper) {
        LoggerContext context = ((Logger) LogManager.getLogger(DeepCharter.MOD_ID)).getContext();
        LoggerConfig root = context.getConfiguration().getRootLogger();
        Probe probe = new Probe();
        probe.start();
        root.addAppender(probe, null, null);
        context.updateLoggers();
        try {
            // As the attach left it before #1779, so the check holds whichever capture came first in this run.
            ((Logger) LogManager.getLogger(DeepCharter.MOD_ID)).setAdditive(false);
            LogCapture capture = LogCapture.start(KEY);
            DeepCharter.LOGGER.warn("{} after a capture", KEY);
            expect(helper, capture.warnings().size() == 1, "the capture saw %s", capture.warnings());
            expect(
                    helper,
                    probe.messages.stream().anyMatch(message -> message.contains(KEY)),
                    "a message logged after a capture did not reach the root's appenders, so not the console or the"
                            + " log files either");
        } finally {
            root.removeAppender(probe.getName());
            context.updateLoggers();
            probe.stop();
        }
        helper.succeed();
    }

    /** An appender on the root, where the console and the log files hang. */
    private static final class Probe extends AbstractAppender {
        private final List<String> messages = new CopyOnWriteArrayList<>();

        private Probe() {
            super("deepcharter-log-capture-test-probe", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            messages.add(event.getMessage().getFormattedMessage());
        }
    }
}
