package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for the Badger chassis (#2164), read as {@code BadgerTuning.DEFAULT.thing()}. The SPEC's table leans it
 * toward the drill; {@link PodBadger} applies the lean in the stat pipeline (ADR 0010).
 *
 * @param drillTimeShare the share of a slab's drill time a Badger takes against any other chassis with the same drill
 *                       part, so 0.8 bores a slab in four fifths of the time. Its 4 x 4 slab meets ore, which is harder
 *                       than rock, more often than a Prospector's 3 x 3, so without the lean it would bore slower; with
 *                       it a Badger keeps pace and brings 16 cells a slab against 9
 */
public record BadgerTuning(float drillTimeShare) {
    public static final BadgerTuning DEFAULT = new BadgerTuning(0.8f);

    public BadgerTuning {
        if (!(drillTimeShare > 0f && drillTimeShare < 1f)) {
            throw new IllegalArgumentException(
                    "the Badger leans toward the drill: its share of a slab's time is under 1, got " + drillTimeShare);
        }
    }
}
