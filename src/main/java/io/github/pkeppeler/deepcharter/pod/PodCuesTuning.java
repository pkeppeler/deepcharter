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
 * @param noBrakePitch the pitch the overload thud plays at for the no-brake line, above 0: the same load cue, lower
 * @param crashFullShare the share of the whole hull a hit takes, over 0 and up to 1, from which the crash sounds its
 *                       heaviest (#1700)
 * @param crashLightVolume the crash's volume for the lightest hit, over 0 and up to 1; the heaviest plays at 1
 * @param crashLightPitch the crash's pitch for the lightest hit
 * @param crashHeavyPitch its pitch for the heaviest, above 0 and under the lightest's: a bigger hit sounds deeper
 * @param orePitchSpread how far over or under 1 the pitch of an ore dropping into the hold may fall, 0 up to 1
 *                       (#1700): a full hold is dozens of drops, and no two sound alike
 * @param oreGapTicks ticks at least between two drops of a pod's ore, 1 or more
 */
public record PodCuesTuning(
        int overloadRepeatTicks,
        float strainPitch,
        int noBrakeDelayTicks,
        int noBrakeHoldTicks,
        float noBrakePitch,
        float crashFullShare,
        float crashLightVolume,
        float crashLightPitch,
        float crashHeavyPitch,
        float orePitchSpread,
        int oreGapTicks) {
    /**
     * (A) 40 ticks, 2 s: a held key repeats about as often as the action bar line fades, a tap on a new press cues at
     * once. (A) A strain pitch of 0.7, about six semitones under flight: heard as the same rotor working harder, not a
     * new sound. (A) The no-brake line waits 20 ticks, a second: long enough to land after the dismount hint, short
     * enough to come before a pilot can reach a drop. (A) It holds the bar 60 ticks, the time vanilla shows a line,
     * and its thud is the overload's at 0.6, so it reads as a load cue rather than the hull alarm. (A) A crash is at
     * its heaviest from 40 percent of the hull, so three of them wreck the pod; a scrape plays at 0.65 and a
     * tone and a bit up, about 5 LU under it. (A) An ore's drop falls within 0.08, over a semitone either way: enough
     * that a run does not tick like a clock, little enough that it stays the same bin. (A) Its drops are 5 ticks apart or more, four a second: the best
     * drill bores soft rock faster, and would rattle.
     */
    public static final PodCuesTuning DEFAULT =
            new PodCuesTuning(40, 0.7f, 20, 60, 0.6f, 0.4f, 0.65f, 1.15f, 0.75f, 0.08f, 5);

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
        if (!(crashFullShare > 0f && crashFullShare <= 1f)) {
            throw new IllegalArgumentException("the full crash is a share of the hull, got " + crashFullShare);
        }
        if (!(crashLightVolume > 0f && crashLightVolume <= 1f)) {
            throw new IllegalArgumentException("the light crash plays at 0 to 1, got " + crashLightVolume);
        }
        if (oreGapTicks <= 0) {
            throw new IllegalArgumentException("two ore drops are 1 or more ticks apart, got " + oreGapTicks);
        }
        if (!(orePitchSpread >= 0f && orePitchSpread < 1f)) {
            throw new IllegalArgumentException("the ore's pitch spread is 0 up to 1, got " + orePitchSpread);
        }
        if (!(crashHeavyPitch > 0f && crashHeavyPitch < crashLightPitch)) {
            throw new IllegalArgumentException("a heavy crash is pitched above 0 and under a light one's "
                    + crashLightPitch + ", got " + crashHeavyPitch);
        }
    }

    /** How heavy a hit that took {@code hullShare} of the whole hull sounds, 0 to 1. */
    float crashWeight(float hullShare) {
        return Math.min(1f, hullShare / crashFullShare);
    }
}
