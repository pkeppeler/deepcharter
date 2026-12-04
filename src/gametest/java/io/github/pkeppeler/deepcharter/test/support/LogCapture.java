package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.DeepCharter;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/** Attached once and never detached: same-named appenders on one logger collide. */
public final class LogCapture {
    private static final Appender APPENDER = Appender.attach();

    private final int from;
    private final String key;

    private LogCapture(int from, String key) {
        this.from = from;
        this.key = key;
    }

    /**
     * Marks now. {@link #errors} then returns the ERROR messages logged after this call that contain {@code key};
     * {@link #infos} and {@link #warnings} the INFO and WARN ones.
     */
    public static LogCapture start(String key) {
        if (key.isEmpty()) {
            throw new IllegalArgumentException("a log capture needs a key that is unique to its test");
        }
        // The logger's config is its own once the capture is attached, and it copied the root's additivity, false
        // here: without this the mod's messages would reach only the capture, not the console or the log files (#1779).
        // Set on every start, so that LogCaptureTest checks it whichever capture attached first.
        logger().setAdditive(true);
        return new LogCapture(APPENDER.events.size(), key);
    }

    public List<String> errors() {
        return messages(Level.ERROR);
    }

    /** The INFO messages logged after {@link #start} that contain the key. */
    public List<String> infos() {
        return messages(Level.INFO);
    }

    /** The WARN messages logged after {@link #start} that contain the key. */
    public List<String> warnings() {
        return messages(Level.WARN);
    }

    private List<String> messages(Level level) {
        // A snapshot: a sublist of the live list would throw once another test logs meanwhile.
        List<Event> events = List.copyOf(APPENDER.events);
        return events.subList(from, events.size()).stream()
                .filter(event -> event.level() == level && event.message().contains(key))
                .map(Event::message)
                .toList();
    }

    private static org.apache.logging.log4j.core.Logger logger() {
        return (org.apache.logging.log4j.core.Logger) LogManager.getLogger(DeepCharter.MOD_ID);
    }

    private record Event(Level level, String message) {}

    private static final class Appender extends AbstractAppender {
        private final List<Event> events = new CopyOnWriteArrayList<>();

        private Appender() {
            super("deepcharter-log-capture", null, null, true, Property.EMPTY_ARRAY);
        }

        static Appender attach() {
            Appender appender = new Appender();
            appender.start();
            logger().addAppender(appender);
            return appender;
        }

        @Override
        public void append(LogEvent event) {
            events.add(new Event(event.getLevel(), event.getMessage().getFormattedMessage()));
        }
    }
}
