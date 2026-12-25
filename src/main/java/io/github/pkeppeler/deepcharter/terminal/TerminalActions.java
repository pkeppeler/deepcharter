package io.github.pkeppeler.deepcharter.terminal;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;

/**
 * The actions of each terminal type. They run only on an online terminal.
 */
public final class TerminalActions {
    private static final Map<TerminalType, Map<Identifier, TerminalAction>> ACTIONS = new HashMap<>();

    private TerminalActions() {}

    /**
     * Adds {@code action} to {@code type}. An id may be registered once per type. A line {@code handler} refuses with
     * is shown on the page the press came from ({@link TerminalView#refusal}), whatever the action: there is nothing
     * to ask for.
     */
    public static void register(TerminalType type, Identifier action, TerminalAction handler) {
        if (ACTIONS.computeIfAbsent(type, key -> new HashMap<>()).putIfAbsent(action, handler) != null) {
            throw new IllegalArgumentException("terminal " + type.id() + " already has the action " + action);
        }
    }

    /** The id of every action registered on {@code type}. */
    // test-seam: TerminalWaresTest walks every action of every terminal: each is a ware or named as no sale
    public static Set<Identifier> registered(TerminalType type) {
        return Set.copyOf(ACTIONS.getOrDefault(type, Map.of()).keySet());
    }

    static Optional<TerminalAction> find(TerminalType type, Identifier action) {
        return Optional.ofNullable(ACTIONS.getOrDefault(type, Map.of()).get(action));
    }
}
