package io.github.pkeppeler.deepcharter.pod;

/**
 * Tunables for the rescue tug (#1627, ADR 0129), read as {@code TugTuning.DEFAULT.thing()}. The tug burns fuel as any
 * pod does; its tank is a share of a Mole's at every fuel tank tier, so the tank part's tiers give a tug its range
 * ({@code RescueTugTest} measures what each tier reaches).
 *
 * @param towLoad   the load a towed pod puts on the tug, wreck or working, whatever it holds: in the unit of engine
 *                  power, under the climb limit of a stock rotor with room to spare, so no hold pins the tug to the
 *                  floor
 * @param tankShare the tug's tank against a Mole's with the same fuel tank part: a base tug reaches layer 1's floor
 *                  and back, a tier 2 tank layer 2's, a tier 3 tank the last layer's
 */
public record TugTuning(float towLoad, float tankShare) {
    public static final TugTuning DEFAULT = new TugTuning(30f, 0.75f);

    public TugTuning {
        if (!(towLoad >= 0f)) {
            throw new IllegalArgumentException("the tug's tow load must not be negative, got " + towLoad);
        }
        if (!(tankShare > 0f)) {
            throw new IllegalArgumentException("the tug needs a tank, got a share of " + tankShare);
        }
    }
}
