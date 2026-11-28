package io.github.pkeppeler.deepcharter.repair;

import io.github.pkeppeler.deepcharter.pod.ChargeSite;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Explosives that no resting pod sets (ADR 0126): dropped from the seat of a flying pod (#1644), or set by hand on a
 * floor or a wall by a person on foot (#1656). Either is a {@link ThrownKitEntity} that sticks to the face it reaches,
 * builds a {@link ChargeSite} from that face and burns a {@link PodCharge.Fuse}, so its blast and refusals are the
 * pod's own. A dropped charge's fuse ({@code RepairTuning.dropFuseTicks}) starts when it lands; a charge set by hand
 * burns {@code chargeFuseTicks} from the moment it is set.
 *
 * <p>Where a charge sticks to the {@code face} side of the struck block, what it blasts ({@link #siteFor}):
 *
 * <ul>
 *   <li>a blasting or shaped charge, a face {@code looseWidth} cells across each way, from the struck block toward the
 *       positive ends of the two axes in the face (on a floor a Mole's bore square; on a wall a hole that opens upward
 *       from the struck block, one a person walks through), as deep as from a pod: down {@code chargeDepth} or {@code
 *       shapedDepth}, into a wall {@code chargeSideDepth} or {@code shapedSideDepth};
 *   <li>dynamite or plastic explosives, the cube round the cell in front of the face, as round a pod's feet;
 *   <li>a thrown charge, the 3 x 3 face round the struck block, {@code depth} deep along the throw.
 * </ul>
 */
public final class LooseCharges {
    private LooseCharges() {}

    /** Whether {@code item} is an explosive that drops from a flying pod and is set by hand on foot. */
    public static boolean isLoose(Consumable item) {
        return switch (item) {
            case DYNAMITE, PLASTIC_EXPLOSIVES, BLASTING_CHARGE, SHAPED_CHARGE -> true;
            case RESERVE_FUEL_TANK,
                    HULL_NANOBOTS,
                    QUANTUM_TELEPORTER,
                    MATTER_TRANSMITTER,
                    THROWN_FLARE,
                    THROWN_DECOY,
                    THROWN_CHARGE,
                    TETHER,
                    BOLT_DRIVER,
                    BOLT,
                    AIR_CANISTER -> false;
        };
    }

    /** The blast {@code item} makes: a cube for the sticks, the charge's own for the rest. */
    static PodCharge.Kind kindOf(Consumable item) {
        return switch (item) {
            case SHAPED_CHARGE -> PodCharge.Kind.SHAPED;
            case DYNAMITE, PLASTIC_EXPLOSIVES -> PodCharge.Kind.CUBE;
            case BLASTING_CHARGE, THROWN_CHARGE -> PodCharge.Kind.BLASTING;
            // enum-default: only the explosives blast; any other item reaching here is a bug, refused loudly
            default -> throw new IllegalStateException(item + " is not a charge");
        };
    }

    /**
     * The site of {@code item} stuck to the {@code face} side of {@code struck}; {@code face} is never {@link
     * Direction#DOWN}.
     */
    static ChargeSite siteFor(Consumable item, BlockPos struck, Direction face, ThrownKitTuning thrown) {
        RepairTuning tuning = RepairTuning.DEFAULT;
        boolean floor = face == Direction.UP;
        int width = tuning.looseWidth() - 1;
        return switch (item) {
            case BLASTING_CHARGE ->
                ChargeSite.onFace(struck, face, 0, width, floor ? tuning.chargeDepth() : tuning.chargeSideDepth());
            case SHAPED_CHARGE ->
                ChargeSite.onFace(struck, face, 0, width, floor ? tuning.shapedDepth() : tuning.shapedSideDepth());
            case DYNAMITE, PLASTIC_EXPLOSIVES -> ChargeSite.cube(struck.relative(face), cubeRadius(item, tuning));
            case THROWN_CHARGE -> {
                int radius = thrown.charge().blastRadius();
                yield ChargeSite.onFace(
                        struck, face, -radius, radius, thrown.charge().depth());
            }
            // enum-default: only the explosives stick to a face; any other item reaching here is a bug, refused loudly
            default -> throw new IllegalStateException(item + " is not a charge");
        };
    }

    private static int cubeRadius(Consumable stick, RepairTuning tuning) {
        return stick == Consumable.DYNAMITE ? tuning.dynamiteRadius() : tuning.plasticRadius();
    }

    /**
     * Blocks over where a dropped {@code item} lands that a hovering pod climbs to be out of its blast: the reach, over
     * the top of a cube, which stands {@code radius + 1} over the floor it lands on.
     */
    static double clearHeight(Consumable item, RepairTuning tuning) {
        int above = kindOf(item) == PodCharge.Kind.CUBE ? cubeRadius(item, tuning) + 1 : 0;
        return above + tuning.chargeReach();
    }

    /**
     * Server only: drops {@code item} from under {@code pod}, which is in flight, for its {@code pilot}. It falls and
     * sticks where it lands ({@link ThrownKitEntity}). Never refused here: a charge that lands on nothing it can clear
     * fizzles there and is given back.
     */
    static Optional<Component> drop(PodEntity pod, ServerPlayer pilot, Consumable item) {
        ServerLevel level = pilot.level();
        Vec3 under = new Vec3(pod.getX(), pod.getY() + ThrownKitEntity.DROP_START_ABOVE_FEET, pod.getZ());
        Vec3 fall = new Vec3(0, Math.min(0, pod.getDeltaMovement().y) - ThrownKitEntity.DROP_SPEED, 0);
        level.addFreshEntity(ThrownKitEntity.dropped(level, pilot, item, under, fall));
        level.playSound(
                null, pod.getX(), pod.getY(), pod.getZ(), DeepSound.DRILL_DYNAMITE.event(), SoundSource.PLAYERS);
        RepairTuning tuning = RepairTuning.DEFAULT;
        pilot.sendOverlayMessage(Component.translatable(
                "message.deepcharter.repair.charge_dropped",
                PodCharge.blocksText(clearHeight(item, tuning)),
                PodCharge.seconds(tuning.dropFuseTicks())));
        return Optional.empty();
    }

    /**
     * Server only: sets {@code item} by hand where {@code person} aims, on the face of {@code hit}. Empty when it is
     * set (the caller uses the item up), or the reason it was not: the underside of a block, or the refusals of the
     * pod's charge at that site.
     */
    static Optional<Component> setByHand(ServerPlayer person, Consumable item, BlockHitResult hit) {
        if (hit.getDirection() == Direction.DOWN) {
            return Consumables.refusal("charge_hand_ceiling");
        }
        ServerLevel level = person.level();
        ChargeSite site = siteFor(item, hit.getBlockPos(), hit.getDirection(), ThrownKitTuning.DEFAULT);
        Optional<String> refused = PodCharge.whyNot(level, kindOf(item), site);
        if (refused.isPresent()) {
            return Consumables.refusal(refused.get() + "_hand");
        }
        RepairTuning tuning = RepairTuning.DEFAULT;
        level.addFreshEntity(ThrownKitEntity.setByHand(level, person, item, hit, site, tuning.chargeFuseTicks()));
        Vec3 at = hit.getLocation();
        level.playSound(null, at.x, at.y, at.z, DeepSound.DRILL_DYNAMITE.event(), SoundSource.PLAYERS);
        person.sendOverlayMessage(Component.translatable(
                hit.getDirection() == Direction.UP
                        ? "message.deepcharter.repair.charge_set_hand_floor"
                        : "message.deepcharter.repair.charge_set_hand_wall",
                PodCharge.blocksText(tuning.chargeReach()),
                PodCharge.seconds(tuning.chargeFuseTicks())));
        return Optional.empty();
    }
}
