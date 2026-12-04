package io.github.pkeppeler.deepcharter.sound;

import net.minecraft.util.Mth;

/**
 * The Retained's dread bed's level and the drone's duck, tick by tick (#1450, ADR 0109). Pure arithmetic on
 * {@link SoundTuning}, so a server GameTest checks it; the client's {@code DreadBed} plays it.
 */
public final class DreadLevel {
    private DreadLevel() {}

    /**
     * The bed's level a tick on, 0 to 1. Held, it rises to full, then after {@link SoundTuning#dreadSettleTicks} of one
     * grip settles to {@link SoundTuning#dreadSettleLevel}, so a long grip does not wear the loop thin; let go, it
     * falls to silence.
     *
     * @param heldTicks ticks the current grip has lasted, 0 when nothing holds
     */
    public static float next(SoundTuning tuning, float level, int heldTicks) {
        if (heldTicks == 0) {
            return Math.max(0f, level - 1f / tuning.dreadFadeOutTicks());
        }
        if (heldTicks <= tuning.dreadSettleTicks()) {
            return Math.min(1f, level + 1f / tuning.dreadFadeInTicks());
        }
        float settle = tuning.dreadSettleLevel();
        return level > settle
                ? Math.max(settle, level - 1f / tuning.dreadFadeOutTicks())
                : Math.min(settle, level + 1f / tuning.dreadFadeInTicks());
    }

    /**
     * The share of its volume the layer's drone keeps: 1 with no bed, down to {@link SoundTuning#droneDuck} under a
     * full bed heard at full. {@code audible} is the share of the bed the player hears (the Hostile Creatures and
     * master sliders), so a player who muted hostiles hears no drone dip with no cause.
     */
    public static float droneGain(SoundTuning tuning, float bedLevel, float audible) {
        return 1f - (1f - tuning.droneDuck()) * bedLevel * Mth.clamp(audible, 0f, 1f);
    }
}
