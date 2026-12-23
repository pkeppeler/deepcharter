package io.github.pkeppeler.deepcharter.colony;

/**
 * Tunables for the Haul Road (#2200), read as {@code HaulRoadTuning.DEFAULT.thing()}.
 *
 * @param lampTicks   one lamp at most lights ahead of a player every this many ticks, so they come on one by one
 * @param lampsAhead  a player's lamps light this many blocks ahead of them, toward town
 * @param lampsBehind and this many behind, so the lamp they stand under is never dark
 * @param lampsAside  a player this many blocks or less to either side of the road is walking it
 * @param veinReach   the vein is filled for a new player who comes within this many blocks of the shaft
 * @param belowReach  and not while a player or a pod is under the road's level within this many blocks of it
 */
public record HaulRoadTuning(
        int lampTicks, int lampsAhead, int lampsBehind, int lampsAside, int veinReach, int belowReach) {
    public static final HaulRoadTuning DEFAULT = new HaulRoadTuning(8, 48, 8, 24, 24, 64);
}
