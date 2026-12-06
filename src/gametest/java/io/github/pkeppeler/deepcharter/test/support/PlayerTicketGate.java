package io.github.pkeppeler.deepcharter.test.support;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.Ticket;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.TicketStorage;

/**
 * Chunks of a level whose {@code PLAYER_LOADING} tickets a test holds back, so "vanilla has not yet given the player's
 * chunk its ticket" is a state the test sets: vanilla gives them out a few at a time, and how soon depends on the
 * server's load. Fed to {@code PlayerTicketGateMixin}. Empty unless a test {@link #close}s a chunk, and it must {@link
 * #release} it.
 */
public final class PlayerTicketGate {
    private record Key(TicketStorage storage, long chunk) {}

    private static final Map<Key, List<Ticket>> HELD = new ConcurrentHashMap<>();

    private PlayerTicketGate() {}

    /** Holds back every player loading ticket of the chunk added from now on. */
    public static void close(ServerLevel level, ChunkPos chunk) {
        HELD.put(new Key(storage(level), chunk.pack()), new ArrayList<>());
    }

    /** Adds the tickets held back, as vanilla would have, and holds back no more. */
    public static void release(ServerLevel level, ChunkPos chunk) {
        TicketStorage storage = storage(level);
        List<Ticket> held = HELD.remove(new Key(storage, chunk.pack()));
        if (held != null) {
            held.forEach(ticket -> storage.addTicket(chunk.pack(), ticket));
        }
    }

    /** Called by the mixin: whether the ticket is held back instead of added. */
    public static boolean holdBack(TicketStorage storage, long chunk, Ticket ticket) {
        if (HELD.isEmpty() || ticket.getType() != TicketType.PLAYER_LOADING) {
            return false;
        }
        List<Ticket> held = HELD.get(new Key(storage, chunk));
        if (held == null) {
            return false;
        }
        held.add(ticket);
        return true;
    }

    private static TicketStorage storage(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(TicketStorage.TYPE);
    }
}
