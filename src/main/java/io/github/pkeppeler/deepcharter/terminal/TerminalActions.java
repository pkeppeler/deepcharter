package io.github.pkeppeler.deepcharter.terminal;

import io.github.pkeppeler.deepcharter.pod.PodEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.resources.Identifier;

/**
 * The actions of each terminal type. They run only on an online terminal.
 */
public final class TerminalActions {
    /**
     * An action as registered.
     *
     * @param target for an action on a pod, the pod it would act on now
     */
    record Registered(TerminalAction handler, Optional<Function<TerminalAction.Context, Optional<PodEntity>>> target) {}

    private static final Map<TerminalType, Map<Identifier, Registered>> ACTIONS = new HashMap<>();

    private TerminalActions() {}

    /**
     * Adds {@code action} to {@code type}. An id may be registered once per type. A line {@code handler} refuses with
     * is shown on the page the press came from ({@link TerminalView#refusal}). An action on a parked pod registers
     * with {@link #registerOnPod} instead.
     */
    public static void register(TerminalType type, Identifier action, TerminalAction handler) {
        add(type, action, new Registered(handler, Optional.empty()));
    }

    /**
     * Adds an action on the pod {@code type}'s page shows ({@link PodPick#served}). A press names that pod, and one
     * that no longer matches is refused before {@code handler} runs ({@link TerminalRefusal#POD_CHANGED}). The handler
     * works on {@link TerminalAction.Context#pod()}, and no other action can reach it.
     */
    public static void registerOnPod(TerminalType type, Identifier action, TerminalAction handler) {
        registerOnPod(
                type, action, context -> PodPick.served(context.player(), context.pos(), context.charter()), handler);
    }

    /**
     * As {@link #registerOnPod(TerminalType, Identifier, TerminalAction)}, for a page that shows the pod {@code target}
     * finds.
     */
    public static void registerOnPod(
            TerminalType type,
            Identifier action,
            Function<TerminalAction.Context, Optional<PodEntity>> target,
            TerminalAction handler) {
        add(type, action, new Registered(handler, Optional.of(target)));
    }

    private static void add(TerminalType type, Identifier action, Registered registered) {
        if (ACTIONS.computeIfAbsent(type, key -> new HashMap<>()).putIfAbsent(action, registered) != null) {
            throw new IllegalArgumentException("terminal " + type.id() + " already has the action " + action);
        }
    }

    /** The id of every action registered on {@code type}. */
    // test-seam: TerminalWaresTest walks every action of every terminal: each is a ware or named as no sale
    public static Set<Identifier> registered(TerminalType type) {
        return Set.copyOf(ACTIONS.getOrDefault(type, Map.of()).keySet());
    }

    static Optional<Registered> find(TerminalType type, Identifier action) {
        return Optional.ofNullable(ACTIONS.getOrDefault(type, Map.of()).get(action));
    }
}
