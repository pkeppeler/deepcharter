package io.github.pkeppeler.deepcharter.test.support;

import io.github.pkeppeler.deepcharter.colony.ColonyAnchor;
import io.github.pkeppeler.deepcharter.colony.ColonyRoad;
import io.github.pkeppeler.deepcharter.colony.ColonySite;
import java.util.Objects;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/** Reads of a placed colony that a test makes. */
public final class TestColony {
    private TestColony() {}

    /** Where {@code anchor} is: a placed colony holds every anchor, so a missing one is a broken colony. */
    public static BlockPos anchor(ColonySite.Placed colony, ColonyAnchor anchor) {
        return Objects.requireNonNull(colony.anchors().get(anchor), () -> "the colony has no " + anchor + " anchor");
    }

    /**
     * Where a Mole's middle stands parked on the service apron (#1435, #1908), on the ground: midway between the pump
     * and the repair station, which face each other across the bay, within half a block of the layout's parking spot.
     */
    public static Vec3 apronPark(ColonySite.Placed colony) {
        return middle(anchor(colony, ColonyAnchor.FUEL_PUMP))
                .add(middle(anchor(colony, ColonyAnchor.REPAIR_STATION)))
                .scale(0.5);
    }

    /**
     * Where a Mole starts and ends a drive on the west road (#1908): in the middle of the road's width, in front of the
     * apron's mouth, one block over the ground.
     */
    public static Vec3 roadMouth(ColonySite.Placed colony, ColonyRoad road) {
        BlockPos centre = colony.center();
        return new Vec3(apronPark(colony).x, centre.getY() + 1, centre.getZ() + (road.low() + road.high() + 1) / 2.0);
    }

    /**
     * A spot on the apron in front of the ore processor's face, at its back, beside the parked Mole's nose on the
     * pump's side: where a player on foot uses the processor with the Mole parked.
     */
    public static Vec3 beforeProcessor(ColonySite.Placed colony) {
        return beforeBackWall(colony, ColonyAnchor.ORE_PROCESSOR, 1);
    }

    /**
     * As {@link #beforeProcessor}, on the repair station's side of the Mole's nose: where a player on foot uses the
     * upgrade terminal, which stands beside the processor, with the Mole parked.
     */
    public static Vec3 beforeUpgradeTerminal(ColonySite.Placed colony) {
        return beforeBackWall(colony, ColonyAnchor.UPGRADE_TERMINAL, -1);
    }

    /** A spot in front of {@code terminal} on the apron's back wall, {@code toPump} 1 to the pump's side of it, -1 away. */
    private static Vec3 beforeBackWall(ColonySite.Placed colony, ColonyAnchor terminal, int toPump) {
        Vec3 park = apronPark(colony);
        Vec3 in = axis(park.subtract(middle(anchor(colony, ColonyAnchor.ORE_PROCESSOR))));
        Vec3 side = axis(middle(anchor(colony, ColonyAnchor.FUEL_PUMP)).subtract(park));
        return middle(anchor(colony, terminal)).add(in.scale(1.4)).add(side.scale(1.3 * toPump));
    }

    /**
     * A spot in the apron's mouth, past the parked Mole's tail, from where {@code terminal}'s face is in view: a player
     * on foot uses the pump or the repair station from here with the Mole parked.
     */
    public static Vec3 apronMouthBeside(ColonySite.Placed colony, ColonyAnchor terminal) {
        Vec3 park = apronPark(colony);
        Vec3 out = axis(park.subtract(middle(anchor(colony, ColonyAnchor.ORE_PROCESSOR))));
        return park.add(out.scale(3.5))
                .add(middle(anchor(colony, terminal)).subtract(park).scale(0.5));
    }

    /** The middle of a block's column at the bottom of the block: where a body standing in it has its feet. */
    private static Vec3 middle(BlockPos pos) {
        return Vec3.atBottomCenterOf(pos);
    }

    /** The unit step along the larger of the two horizontal axes of {@code v}. */
    private static Vec3 axis(Vec3 v) {
        return Math.abs(v.x) >= Math.abs(v.z) ? new Vec3(Math.signum(v.x), 0, 0) : new Vec3(0, 0, Math.signum(v.z));
    }
}
