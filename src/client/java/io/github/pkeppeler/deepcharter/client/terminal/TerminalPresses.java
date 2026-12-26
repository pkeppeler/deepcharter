package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;

/**
 * The presses sent to the server and not yet answered. The server answers each press once, in the order sent, with a
 * view or by closing the page, so the oldest press is the one an answer is for. It outlives the page: a page left and
 * opened again from another still knows what it sent. Client thread only.
 */
final class TerminalPresses {
    /** A press, and the page it was made on. */
    private record Sent(TerminalActionPayload press, Optional<Screen> page) {}

    private static final List<Sent> UNANSWERED = new ArrayList<>();

    private TerminalPresses() {}

    static void init() {
        ClientDisconnect.onLeave("terminal presses", UNANSWERED::clear);
    }

    static void sent(TerminalActionPayload press, @Nullable Screen page) {
        UNANSWERED.add(new Sent(press, Optional.ofNullable(page)));
    }

    /** Whether the same press, of the same button, is still unanswered. */
    static boolean awaits(TerminalActionPayload press) {
        return UNANSWERED.stream().anyMatch(sent -> sent.press().equals(press));
    }

    /** Takes the press an answer is for, and gives the page it was made on; empty when that is not known. */
    static Optional<Screen> answered() {
        return UNANSWERED.isEmpty()
                ? Optional.empty()
                : UNANSWERED.removeFirst().page();
    }

    /**
     * A page was opened anew: what was sent from one before it holds no button of this one. No press can overtake this:
     * no page asks for a terminal, which is opened from the world with no page up.
     */
    static void opened() {
        UNANSWERED.clear();
    }
}
