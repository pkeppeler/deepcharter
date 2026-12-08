package io.github.pkeppeler.deepcharter.test.support;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * Makes the client's network irregular on purpose: on every third client tick the client handles no entity move or teleport, and
 * on the next tick it handles those it held and that tick's own, so one tick shows nothing and the one after a double step. A real
 * connection does this whenever the client's tick and the server's packets drift against each other; the GameTest harness ticks the
 * server and the client in lockstep, so it never does by itself. Inert until {@link #start} and ended by {@link #stop}, which a test
 * calls in a {@code finally}. Read by {@code ClientPacketListenerMixin}. Client thread only.
 *
 * <p>It also counts the client ticks in a row that handled no entity move ({@link #resetMoveless}, {@link #movelessTicks}): the test
 * server is a real one, and on a loaded machine it delivers late on its own, on top of the stall a test injects.
 */
public final class PacketJitter {
    /** Every third client tick holds the moves. */
    private static final int PERIOD = 3;

    private static int period;
    /** The {@link #clientTick} from which a move is no longer held; -1 when no stall is on. */
    private static long stallUntil = -1;

    /**
     * Client ticks since the jitter was first registered, counted at the start of each: the clock the moveless count and every delay
     * run on. Never the level's game time, which the server's time sync moves, and a late server is exactly when it does (#1112).
     * A packet is handled between two ticks, so the next tick is the first one a delay holds it for.
     */
    private static long clientTick;

    /** The client tick the latest entity move was handled on. */
    private static long lastMoveTick;

    /**
     * The client tick that draws the latest entity move handled: the tick it was handled in, or the next one for a move
     * handled between ticks, as the network's are. {@link #lastMoveTick} numbers a replayed move and a network move
     * that the same tick draws a tick apart (#1408).
     */
    private static long lastDrawnMoveTick;

    /** As {@link #movelessTicks}, counted by {@link #lastDrawnMoveTick}. */
    private static int movelessDrawnTicks;

    /**
     * Whether the client is inside a tick, between its start and its end. The jitter registers from a test's client
     * task, between ticks, and a drive resets its counts ({@link #resetMoveless}) ticks later, so no count starts
     * mid-tick with this unset.
     */
    private static boolean inTick;

    /** The most client ticks in a row without a handled move since {@link #resetMoveless}. */
    private static int movelessTicks;

    /** Client ticks every move is held for, from {@link #lag}; 0 when the connection is as fast as before. */
    private static int lagTicks;

    /** The {@link #clientTick} each move held by the lag is handed over at, in the order the moves came. */
    private static final List<Long> LAGGED_DUE = new ArrayList<>();

    private static boolean replaying;
    private static boolean registered;
    private static final List<Runnable> HELD = new ArrayList<>();

    private PacketJitter() {}

    /** From now on holds the moves of every third client tick until the tick after. */
    public static void start() {
        HELD.clear();
        period = PERIOD;
        registerOnce();
    }

    private static void registerOnce() {
        if (!registered) {
            registered = true;
            // An event cannot be unregistered; with no period and no stall it does nothing.
            ClientTickEvents.START_CLIENT_TICK.register(PacketJitter::replayIfDue);
            ClientTickEvents.END_CLIENT_TICK.register(client -> inTick = false);
        }
    }

    /**
     * Holds every entity move for the next {@code ticks} client ticks, then hands them all over in one tick: what a client sees when
     * the server falls behind and catches up, or the network stalls and delivers. Call it with the jitter off or on.
     */
    public static void stall(int ticks) {
        if (Minecraft.getInstance().level == null) {
            throw new IllegalStateException("no client level to stall");
        }
        registerOnce();
        stallUntil = clientTick + 1 + ticks;
    }

    /**
     * As {@link #stall}, but counted from the tick that draws the latest move rather than from now, so exactly {@code
     * ticks} client ticks draw no move wherever the jitter's skipped tick falls (#1408). A {@link #stall} of the same
     * length leaves that many or a tick fewer, by where it falls against the skipped tick. A server late on its own
     * that has drawn no move for more than {@code ticks} already is held only to the next tick: the run is longer than
     * {@code ticks}, {@link #movelessDrawnTicks} says so, and the drive runs again, as for any other late server.
     */
    public static void stallMoveless(int ticks) {
        stall(ticks);
        stallUntil = Math.max(lastDrawnMoveTick + 1 + ticks, clientTick + 1);
    }

    /**
     * From now on holds every entity move for {@code ticks} client ticks, one by one and in order, so the connection gets slower by
     * that much and stays so: the pod sees no move for {@code ticks} ticks, then a move a tick, each as stale as the stall was long
     * (#1112). A stall hands what it held over in one burst; this is a delay that does not catch up. {@link #endLag} ends it.
     */
    public static void lag(int ticks) {
        registerOnce();
        // A move the jitter holds now is one the server sent: hand it over, never drop it, or the client's position is
        // a move short for the rest of the drive (a lag that starts right after the skipped tick).
        replayHeld();
        LAGGED_DUE.clear();
        lagTicks = ticks;
    }

    /** Ends {@link #lag} and hands over every move it still holds. */
    public static void endLag() {
        lagTicks = 0;
        LAGGED_DUE.clear();
        replayHeld();
    }

    /** Starts counting the longest stretch of client ticks with no move of any entity handled from now. */
    public static void resetMoveless() {
        movelessTicks = 0;
        lastMoveTick = clientTick;
        movelessDrawnTicks = 0;
        lastDrawnMoveTick = clientTick;
    }

    /**
     * The most client ticks in a row, since {@link #resetMoveless}, in which no entity move was handled; the stretch
     * still open now counts. The jitter's skipped tick is one of them, a stall adds its length, and a late server adds
     * its own. The count every drive but a {@link #stallMoveless} one is judged by, whose limits were set against it:
     * it can be a tick off the ticks that drew no move ({@link #movelessDrawnTicks}).
     */
    public static int movelessTicks() {
        return Math.max(movelessTicks, (int) (clientTick - lastMoveTick) - 1);
    }

    /**
     * As {@link #movelessTicks}, in client ticks that drew no move: what a {@link #stallMoveless} stall holds to its
     * length. Read between ticks: the stretch still open counts every tick since the last that drew a move.
     */
    public static int movelessDrawnTicks() {
        return Math.max(movelessDrawnTicks, (int) (clientTick - lastDrawnMoveTick));
    }

    /** Ends the jitter and drops any move still held: a held move is one the client never sees, which is what a test that ended wants. */
    public static void stop() {
        period = 0;
        stallUntil = -1;
        lagTicks = 0;
        LAGGED_DUE.clear();
        HELD.clear();
    }

    /**
     * Replays the held packets at the start of a tick that is not a skipped one, so a move held on the last skipped tick of a stretch
     * with no later packet is delivered one tick late, as a real connection would, and not whenever the next packet comes.
     */
    private static void replayIfDue(Minecraft client) {
        clientTick++;
        inTick = true;
        ClientLevel level = client.level;
        if (level == null) {
            return;
        }
        if (lagTicks > 0) {
            replayLagged();
        } else if (stallUntil >= 0) {
            if (clientTick < stallUntil) {
                return;
            }
            stallUntil = -1;
            replayHeld();
        } else if (period != 0 && level.getGameTime() % period != 1) {
            replayHeld();
        }
    }

    /** Hands over the moves the lag holds that are due by this tick, in order. */
    private static void replayLagged() {
        int due = 0;
        while (due < LAGGED_DUE.size() && LAGGED_DUE.get(due) <= clientTick) {
            due++;
        }
        if (due == 0) {
            return;
        }
        List<Runnable> replay = List.copyOf(HELD.subList(0, due));
        HELD.subList(0, due).clear();
        LAGGED_DUE.subList(0, due).clear();
        replaying = true;
        try {
            replay.forEach(Runnable::run);
        } finally {
            replaying = false;
        }
    }

    /** Holds {@code handle} for the lag; false when there is none to hold it for. */
    private static boolean lags(Runnable handle) {
        Minecraft client = Minecraft.getInstance();
        if (lagTicks == 0 || replaying || client.level == null || !client.isSameThread()) {
            return false;
        }
        HELD.add(handle);
        LAGGED_DUE.add(clientTick + 1 + lagTicks);
        return true;
    }

    /** Notes that the client handles an entity move now. */
    private static void noteMove() {
        movelessTicks = movelessTicks();
        lastMoveTick = clientTick;
        long drawnBy = inTick ? clientTick : clientTick + 1;
        movelessDrawnTicks = Math.max(movelessDrawnTicks, (int) (drawnBy - lastDrawnMoveTick) - 1);
        lastDrawnMoveTick = drawnBy;
    }

    private static void replayHeld() {
        if (!HELD.isEmpty()) {
            List<Runnable> replay = List.copyOf(HELD);
            HELD.clear();
            replaying = true;
            try {
                replay.forEach(Runnable::run);
            } finally {
                replaying = false;
            }
        }
    }

    /**
     * Whether a stall or a lag holds a packet now, to be handled by {@code handle} when it is due, as a late server's packets arrive
     * together. The jitter's skipped tick never holds it.
     */
    public static boolean stalls(Runnable handle) {
        Minecraft client = Minecraft.getInstance();
        if (lags(handle)) {
            return true;
        }
        if (stallUntil < 0 || replaying || client.level == null || !client.isSameThread()) {
            return false;
        }
        HELD.add(handle);
        return true;
    }

    /**
     * Whether the client is to skip a position packet now, and handle it later by running {@code handle}. A tick that is not skipped
     * replays the held packets first, in order, so entities see their moves and teleports in the order the server sent them: a
     * relative move replayed after a teleport that came later would land the entity off its mark for good.
     */
    public static boolean skips(Runnable handle) {
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        // A packet arrives on the network thread first, and vanilla hands it to the client thread by calling the
        // handler again.
        if (lags(handle)) {
            return true;
        }
        if ((period == 0 && stallUntil < 0) || replaying || level == null || !client.isSameThread()) {
            // A move handled on the client thread, whether it came straight in or was replayed; the network thread's
            // first call is not one.
            if (level != null && client.isSameThread()) {
                noteMove();
            }
            return false;
        }
        if (stallUntil >= 0) {
            HELD.add(handle);
            return true;
        }
        if (level.getGameTime() % period == 1) {
            HELD.add(handle);
            return true;
        }
        replayHeld();
        noteMove();
        return false;
    }
}
