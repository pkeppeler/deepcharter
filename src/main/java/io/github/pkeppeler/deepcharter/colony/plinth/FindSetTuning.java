package io.github.pkeppeler.deepcharter.colony.plinth;

/**
 * Tunables for the find sets (#1878), read as {@code FindSetTuning.DEFAULT.thing()}.
 *
 * @param momentTicks         how long a completed set's moment plays on its plinth: the rig turns, the bell swings, the
 *                            jaw settles
 * @param perkRangeFactor     how many times the tier's own reach the layer 1 set's perk looks for finds: from the
 *                            plane of the scanner's slice, as far to either side as the slice reaches ahead, times this
 * @param vaultMinDistance    the least distance, in blocks across, from the colony to the first colony's vault
 * @param vaultMaxDistance    the most
 * @param vaultPayroll        the dollars the vault pays the charter that opens it: the first colony's payroll, never
 *                            paid
 */
public record FindSetTuning(
        int momentTicks, int perkRangeFactor, int vaultMinDistance, int vaultMaxDistance, long vaultPayroll) {
    /**
     * (A) The moment lasts 4 s. The perk doubles the reach, as the issue asks. The vault lies 96 to 192 blocks across
     * from the colony, a sideways bore of a few minutes in layer 2, and pays $2,250: five layer 2 runs of a Mole with
     * tier 2 parts from the outpost (FindSetsTest holds it to EarlyRunModel).
     */
    public static final FindSetTuning DEFAULT = new FindSetTuning(80, 2, 96, 192, 2250L);

    public FindSetTuning {
        if (momentTicks < 1 || perkRangeFactor < 1) {
            throw new IllegalArgumentException(
                    "a moment lasts a tick or more and the perk reaches the tier's range or more");
        }
        if (vaultMinDistance < 16 || vaultMaxDistance < vaultMinDistance || vaultPayroll < 0) {
            throw new IllegalArgumentException(
                    "the vault lies at least a chunk from the colony, within its range, and pays");
        }
    }
}
