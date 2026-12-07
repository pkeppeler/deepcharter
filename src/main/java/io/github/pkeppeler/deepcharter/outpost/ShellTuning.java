package io.github.pkeppeler.deepcharter.outpost;

/**
 * Tunables of the shell's exposure rule, read as {@code ShellTuning.DEFAULT.thing()} (ADR 0135), and of what a creature
 * outside hears through it and breaks when it bursts there (ADR 0179). A pocket of open air is a room only while it is
 * small enough to be one: past either limit it is the outside a creature walks in from. How often the rule is surveyed
 * is {@link SettlingTuning#sweepIntervalTicks}, not repeated here.
 *
 * @param openSpan        the most blocks a closed pocket spans along one axis: a pocket of this span is a room, one
 *                        block more is outside
 * @param pocketCap       the most cells a closed pocket holds: a pocket of this many cells is a room, one cell more is
 *                        outside
 * @param machineLoudness how loud a machine (a terminal, a furnace) is when a creature outside hears it
 * @param engineLoudness  how loud a parked pod's engine is when heard
 * @param padLoudness     how loud a pad is when heard
 * @param burstBreaks     the most blocks one Drifter's burst breaks
 */
public record ShellTuning(
        int openSpan, int pocketCap, int machineLoudness, int engineLoudness, int padLoudness, int burstBreaks) {
    /**
     * (A) 32 blocks is a hall of any size the kit builds (9 across, 5 high) and a shaft twice the Company's tallest
     * room; 4,096 is a 16 cube. A machine is the quietest source, an idling engine twice it and a pad, where pods land,
     * the loudest. Two blocks a burst: a burst at a hall's open hatch eats a hole a hand can patch, not the hall.
     */
    public static final ShellTuning DEFAULT = new ShellTuning(32, 4096, 1, 2, 3, 2);

    public ShellTuning {
        if (openSpan < 1
                || pocketCap < 1
                || machineLoudness < 1
                || engineLoudness < machineLoudness
                || padLoudness < engineLoudness
                || burstBreaks < 0) {
            throw new IllegalArgumentException("shell tuning out of range: " + this);
        }
    }
}
