package io.github.pkeppeler.deepcharter.sound;

/**
 * The share of its volume a layer's drone keeps (#2304, ADR 0109). Pure arithmetic on {@link SoundTuning}, so a server
 * GameTest checks it.
 */
public final class DroneShare {
    private DroneShare() {}

    /** How far the duck under voices is in, a tick on: 0 is none of it, 1 all of it. */
    public static float voiceLevel(SoundTuning tuning, float level, boolean voice) {
        return voice
                ? Math.min(1f, level + 1f / tuning.voiceDuckFallTicks())
                : Math.max(0f, level - 1f / tuning.voiceDuckRiseTicks());
    }

    /**
     * The lowest share anything asks for, never their product: {@code dreadGain} is the dread bed's
     * ({@link DreadLevel#droneGain}), {@code voiceLevel} is how far the duck under voices is in.
     */
    public static float lowest(SoundTuning tuning, float dreadGain, float voiceLevel) {
        return Math.min(dreadGain, 1f - (1f - tuning.voiceDuck()) * voiceLevel);
    }
}
