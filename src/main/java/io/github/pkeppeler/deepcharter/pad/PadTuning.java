package io.github.pkeppeler.deepcharter.pad;

/**
 * Tunables for the pads, read as {@code PadTuning.DEFAULT.thing()}.
 *
 * @param platePrice      what the Hoist House asks for a pad plate, in dollars
 * @param pricePerUnit    dollars of power for each unit of mass and each started {@code depthStep} of depth
 * @param depthStep       blocks of depth that make one step of the power price
 * @param personMass      the mass of one person, on foot or aboard
 * @param podMassPerSeat  the mass of an empty pod, for each of its seats: a bigger chassis costs more to send
 * @param countTicks      how long a traveller stands still before they go
 * @param stillBlocks     how far the traveller may drift in that time before the count is off
 * @param podOnPlate      how far from the plate's middle a pod may stand and count as on it, across the ground
 * @param personOnPlate   the same for a person
 * @param plateFromPump   how far from the hall's pump, across the ground, a plate may lie: its terminal is in reach of
 *                        whoever stands on it
 */
public record PadTuning(
        long platePrice,
        long pricePerUnit,
        int depthStep,
        int personMass,
        int podMassPerSeat,
        int countTicks,
        double stillBlocks,
        double podOnPlate,
        double personOnPlate,
        double plateFromPump) {
    public static final PadTuning DEFAULT = new PadTuning(5000, 10, 100, 1, 4, 60, 0.5, 1.5, 1.0, 5.0);

    public PadTuning {
        if (platePrice < 0 || pricePerUnit < 1 || depthStep < 1 || personMass < 1 || podMassPerSeat < 1) {
            throw new IllegalArgumentException("a pad's prices and masses must be above 0");
        }
    }
}
