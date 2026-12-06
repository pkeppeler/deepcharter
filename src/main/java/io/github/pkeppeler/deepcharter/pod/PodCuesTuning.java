package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for the pod hazard cues (#854).
 *
 * @param overloadRepeatTicks ticks between repeats of the overloaded-lift cue while jump stays held
 * @param strainPitch the pitch the rotor loop plays at while the rotor strains under a load it cannot climb with
 *                    (#1963), above 0: lower than flight, so the engine sounds as if it labours
 * @param noBrakeDelayTicks ticks a pilot sits with the load past the brake limit before they are told (#1971), 1 or
 *                          more: a pilot who boards such a pod would otherwise lose the line under vanilla's dismount
 *                          hint, sent on the same tick
 * @param noBrakeHoldTicks ticks after the no-brake line in which the overload line does not repeat, 1 or more, so its
 *                         figures stay on the action bar as long as vanilla shows a line
 * @param noBrakePitch the pitch the overload chime plays at for the no-brake line, above 0: the same load cue, lower
 */
public record PodCuesTuning(
        int overloadRepeatTicks, float strainPitch, int noBrakeDelayTicks, int noBrakeHoldTicks, float noBrakePitch) {
    /**
     * (A) 40 ticks, 2 s: a held key repeats about as often as the action bar line fades, a tap on a new press cues at
     * once. (A) A strain pitch of 0.7, about six semitones under flight: heard as the same rotor working harder, not a
     * new sound. (A) The no-brake line waits 20 ticks, a second: long enough to land after the dismount hint, short
     * enough to come before a pilot can reach a drop. (A) It holds the bar 60 ticks, the time vanilla shows a line,
     * and its chime is the overload's at 0.6, so it reads as a load cue rather than the hull alarm.
     */
    public static final PodCuesTuning DEFAULT = new PodCuesTuning(40, 0.7f, 20, 60, 0.6f);

    public PodCuesTuning {
        if (overloadRepeatTicks <= 0) {
            throw new IllegalArgumentException(
                    "the overload cue repeats after 1 or more ticks, got " + overloadRepeatTicks);
        }
        if (!(strainPitch > 0f)) {
            throw new IllegalArgumentException("the strain pitch must be above 0, got " + strainPitch);
        }
        if (noBrakeHoldTicks <= 0) {
            throw new IllegalArgumentException(
                    "the no-brake line holds the bar 1 or more ticks, got " + noBrakeHoldTicks);
        }
        if (!(noBrakePitch > 0f)) {
            throw new IllegalArgumentException("the no-brake pitch must be above 0, got " + noBrakePitch);
        }
        if (noBrakeDelayTicks <= 0) {
            throw new IllegalArgumentException("the no-brake line waits 1 or more ticks, got " + noBrakeDelayTicks);
        }
    }
}
