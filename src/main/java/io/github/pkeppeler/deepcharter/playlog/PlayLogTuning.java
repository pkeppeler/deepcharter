package io.github.pkeppeler.deepcharter.playlog;

/**
 * Tunables of the play log.
 *
 * @param pollTicks ticks between two looks at the open dives and at who is piloting; a dive's seconds are this exact
 * @param maxBytes  the size at which the log is put aside as the one older file and a new one begins, so a world holds
 *                  at most twice this
 */
public record PlayLogTuning(int pollTicks, long maxBytes) {
    public static final PlayLogTuning DEFAULT = new PlayLogTuning(20, 8L * 1024 * 1024);

    public PlayLogTuning {
        if (pollTicks < 1 || maxBytes < 1) {
            throw new IllegalArgumentException("play log tunables must be at least 1");
        }
    }
}
