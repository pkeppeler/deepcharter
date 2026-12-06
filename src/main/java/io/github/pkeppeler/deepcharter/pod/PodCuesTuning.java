package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for the pod hazard cues (#854).
 *
 * @param overloadRepeatTicks ticks between repeats of the overloaded-lift cue while jump stays held
 * @param strainPitch         the pitch the rotor loop plays at while the rotor strains under a load it cannot climb with (#1963), above 0:
 *                            lower than flight, so the engine sounds as if it labours
 */
public record PodCuesTuning(int overloadRepeatTicks, float strainPitch) {
    /**
     * (A) 40 ticks, 2 s: a held key repeats about as often as the action bar line fades, a tap on a new press cues at once. (A) A strain
     * pitch of 0.7, about six semitones under flight: heard as the same rotor working harder, not a new sound.
     */
    public static final PodCuesTuning DEFAULT = new PodCuesTuning(40, 0.7f);

    public PodCuesTuning {
        if (overloadRepeatTicks <= 0) {
            throw new IllegalArgumentException(
                    "the overload cue repeats after 1 or more ticks, got " + overloadRepeatTicks);
        }
        if (!(strainPitch > 0f)) {
            throw new IllegalArgumentException("the strain pitch must be above 0, got " + strainPitch);
        }
    }
}
