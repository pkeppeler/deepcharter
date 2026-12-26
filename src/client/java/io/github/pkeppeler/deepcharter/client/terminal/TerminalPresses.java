package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.gui.navigation.ScreenRectangle;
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

    /** A button whose click showed another page or sheet, and when. */
    private record Turn(ScreenRectangle button, long millis) {}

    /** As long as vanilla's {@code MouseHandler} counts a second click as the other half of a double click. */
    private static final long DOUBLE_CLICK_MILLIS = 250;

    private static final List<Sent> UNANSWERED = new ArrayList<>();
    /** It outlives the page: the click it holds off lands on the next one, where vanilla flags no double click. */
    private static Optional<Turn> turn = Optional.empty();

    private TerminalPresses() {}

    static void init() {
        ClientDisconnect.onLeave("terminal presses", () -> {
            UNANSWERED.clear();
            turn = Optional.empty();
        });
    }

    /** A click on {@code button} at {@code millis} showed another page or sheet. */
    static void turned(ScreenRectangle button, long millis) {
        turn = Optional.of(new Turn(button, millis));
    }

    /**
     * Whether a click at {@code x}, {@code y} at {@code millis} is the second of a double click on the button that
     * showed what is on screen now.
     */
    static boolean secondOfTurn(double x, double y, long millis) {
        return turn.filter(last -> millis - last.millis() < DOUBLE_CLICK_MILLIS
                        && last.button().containsPoint((int) x, (int) y))
                .isPresent();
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
