package io.github.pkeppeler.deepcharter.terminal;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * The actions of each terminal type. They run only on an online terminal.
 */
public final class TerminalActions {
    private static final Map<TerminalType, Map<Identifier, TerminalAction>> ACTIONS = new HashMap<>();

    private static final Map<Identifier, BiFunction<ServerPlayer, Component, Component>> PAGE_LINES = new HashMap<>();

    private static final Set<Identifier> UNANSWERED = new HashSet<>();

    private TerminalActions() {}

    /**
     * As {@link #register}, for an action whose screen covers the bar and stays open on a refusal: it is sent the view
     * afresh, with a line among its notices that says why. {@code pageLine} makes that line from the refusal, for a
     * page that has room to say more than the bar.
     */
    public static void registerRefreshing(
            TerminalType type,
            Identifier action,
            TerminalAction handler,
            BiFunction<ServerPlayer, Component, Component> pageLine) {
        register(type, action, handler);
        PAGE_LINES.put(action, pageLine);
    }

    /**
     * As {@link #register}, for an action its sender waits for no answer to: one sent as a screen is left, where a view
     * sent back would open the screen again (#2499). It changes nothing anyone's screen shows.
     */
    public static void registerUnanswered(TerminalType type, Identifier action, TerminalAction handler) {
        register(type, action, handler);
        UNANSWERED.add(action);
    }

    static boolean answers(Identifier action) {
        return !UNANSWERED.contains(action);
    }

    static boolean refreshes(Identifier action) {
        return PAGE_LINES.containsKey(action);
    }

    /** The notice a refreshing action's page shows for {@code refusal}. */
    static Component pageLine(Identifier action, ServerPlayer player, Component refusal) {
        return Objects.requireNonNull(PAGE_LINES.get(action), () -> action + " refreshes no page")
                .apply(player, refusal);
    }

    /** Adds {@code action} to {@code type}. An id may be registered once per type. */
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
