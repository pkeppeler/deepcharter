package io.github.pkeppeler.deepcharter.client.terminal;

import io.github.pkeppeler.deepcharter.client.leave.ClientDisconnect;
import io.github.pkeppeler.deepcharter.terminal.TerminalActionPayload;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/**
 * The presses sent to the server and not yet answered. The server answers each press once, in the order sent, with a
 * view or by closing the page, so the oldest press is the one an answer is for. It outlives the page: a page left and
 * opened again from another still knows what it sent. Client thread only.
 */
final class TerminalPresses {
    private static final List<TerminalActionPayload> UNANSWERED = new ArrayList<>();

    private TerminalPresses() {}

    static void init() {
        ClientDisconnect.onLeave("terminal presses", UNANSWERED::clear);
    }

    static void send(TerminalActionPayload press) {
        UNANSWERED.add(press);
        ClientPlayNetworking.send(press);
    }

    /** Whether the same press, of the same button, is still unanswered. */
    static boolean awaits(TerminalActionPayload press) {
        return UNANSWERED.contains(press);
    }

    static void answered() {
        if (!UNANSWERED.isEmpty()) {
            UNANSWERED.removeFirst();
        }
    }

    /** A page was opened anew: what was sent from one before it holds no button of this one. */
    static void opened() {
        UNANSWERED.clear();
    }
}
