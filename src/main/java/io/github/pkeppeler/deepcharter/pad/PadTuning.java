package io.github.pkeppeler.deepcharter.pad;

/**
 * Tunables for the pads, read as {@code PadTuning.DEFAULT.thing()}.
 *
 * @param platePrice      what the Hoist House asks for a pad plate, in dollars
 * @param pricePerUnit    dollars of power for each unit of mass and each started {@code depthStep} of depth
 * @param depthStep       blocks of depth that make one step of the power price
 * @param personMass      the mass of one person, on foot or aboard
 * @param podMassPerSeat  the mass of an empty pod, for each of its seats: a bigger chassis costs more to send
 */
public record PadTuning(long platePrice, long pricePerUnit, int depthStep, int personMass, int podMassPerSeat) {
    public static final PadTuning DEFAULT = new PadTuning(5000, 10, 100, 1, 4);

    public PadTuning {
        if (platePrice < 0 || pricePerUnit < 1 || depthStep < 1 || personMass < 1 || podMassPerSeat < 1) {
            throw new IllegalArgumentException("a pad's prices and masses must be above 0");
        }
    }
}
