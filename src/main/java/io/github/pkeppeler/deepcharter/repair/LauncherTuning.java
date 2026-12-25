package io.github.pkeppeler.deepcharter.repair;

/**
 * Tunables of the operator's charge launcher (#923), read as {@code LauncherTuning.DEFAULT.thing()}. What a charge
 * costs is {@link Consumable}'s and what its blast does is {@link RepairTuning}'s: the launcher changes neither.
 *
 * @param speed        blocks a tick a charge leaves the launcher at: 2, against a throw's 1.2, so a level shot carries
 *                     about twice a throw's 11 blocks. Water slows it as it slows a throw
 * @param reachBlocks  blocks from the pod, at most, that a charge may land: a room's far wall, and well inside the
 *                     chunks round a pod that tick, where a charge still flies
 * @param reloadTicks  ticks between two shots, whatever is fired: 1.5 s, so a pack of charges is not a machine gun
 * @param strikeDamage health a charge takes from a creature it strikes in flight: a bolt's 5 and a little over, so a
 *                     drifter pops and the Retained, at 12, take two
 */
public record LauncherTuning(double speed, double reachBlocks, int reloadTicks, float strikeDamage) {
    public static final LauncherTuning DEFAULT = new LauncherTuning(2.0, 48, 30, 6f);

    public LauncherTuning {
        if (speed <= 0 || reachBlocks <= 0 || reloadTicks < 1 || strikeDamage <= 0) {
            throw new IllegalArgumentException("launcher tuning out of range: " + this);
        }
    }
}
