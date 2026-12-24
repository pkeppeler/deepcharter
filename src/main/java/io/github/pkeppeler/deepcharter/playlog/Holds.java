package io.github.pkeppeler.deepcharter.playlog;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;

/**
 * What goes into and out of each pod's hold, counted by reason and ware. A dive's line takes what its pod's hold has
 * counted; what no dive line takes is written as a {@code moved} line when the pod next dives or leaves the world, and
 * as the server stops.
 */
final class Holds {
    /** What a line gives: the counts gained and those lost, each above 0. */
    record Moves(Map<String, Integer> in, Map<String, Integer> out) {}

    private Holds() {}

    /** {@code change} is how many of each ware the hold has gained, or lost when below 0, for {@code why}. */
    static void count(
            MinecraftServer server, PlayLogData.State state, UUID pod, String why, Map<String, Integer> change) {
        Map<String, Integer> counts = state.holds.computeIfAbsent(pod, id -> new HashMap<>());
        change.forEach((ware, count) -> counts.merge(why + "/" + ware, count, Integer::sum));
        // A stack moved out and back is nothing.
        counts.values().removeIf(count -> count == 0);
        if (counts.isEmpty()) {
            state.holds.remove(pod);
        }
        PlayLogData.get(server).changed();
    }

    /** What the hold of {@code pod} has counted, which is then forgotten. */
    static Moves take(MinecraftServer server, PlayLogData.State state, UUID pod) {
        Map<String, Integer> counts = state.holds.remove(pod);
        Moves moves = new Moves(new TreeMap<>(), new TreeMap<>());
        if (counts != null) {
            counts.forEach((key, count) -> (count > 0 ? moves.in() : moves.out()).put(key, Math.abs(count)));
            PlayLogData.get(server).changed();
        }
        return moves;
    }

    /**
     * Writes what every hold has counted that no dive will: the counts of a pod on a dive are saved with it, and go on
     * that dive's line when it ends.
     */
    static void writeOutsideDives(MinecraftServer server, PlayLogData.State state) {
        for (UUID pod : List.copyOf(state.holds.keySet())) {
            if (state.dives.values().stream().noneMatch(dive -> dive.pod().equals(pod))) {
                write(server, state, pod);
            }
        }
    }

    /** Writes what the hold of {@code pod} has counted, when it has anything. */
    static void write(MinecraftServer server, PlayLogData.State state, UUID pod) {
        Moves moves = take(server, state, pod);
        if (!moves.in().isEmpty() || !moves.out().isEmpty()) {
            PlayLog.write(new Line.Moved(moves.in(), moves.out()));
        }
    }
}
