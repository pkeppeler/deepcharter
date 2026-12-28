package io.github.pkeppeler.deepcharter.repair;

import io.github.pkeppeler.deepcharter.layer.CaveIns;
import io.github.pkeppeler.deepcharter.layer.LastFloor;
import io.github.pkeppeler.deepcharter.ore.HazardBlocks;
import io.github.pkeppeler.deepcharter.pod.HardRock;
import io.github.pkeppeler.deepcharter.pod.PodCharge;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodFootprint;
import io.github.pkeppeler.deepcharter.pod.PodFuel;
import io.github.pkeppeler.deepcharter.pod.PodStats;
import io.github.pkeppeler.deepcharter.pod.PodTuning;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitReserve;
import io.github.pkeppeler.deepcharter.suit.SuitTuning;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

/**
 * What each item does (SPEC sections 10 and 11). All of them but the thrown kit work on the pod the player is piloting,
 * and on no other: an item used on foot, or in a wreck, is refused and kept. The explosives are the exception (ADR
 * 0126): on foot they are set by hand on a floor or a wall ({@link LooseCharges}, through the item's use on a block),
 * so one used at nothing is refused with a line saying where to aim; from the seat of a flying pod they drop; and from
 * the operator's seat they are fired ({@link ChargeLauncher}, #923). The
 * thrown kit (#985) is the other way round: it is thrown on foot and refused from a seat, and {@link ThrownKit} does
 * it. The operator's seat is the exception for a flare and a decoy, which the launcher fires (#2469). The air canister
 * (#1194) is neither: it tops up the suit, on foot or in a seat that does not refill it.
 */
final class Consumables {
    private Consumables() {}

    /** Server only: applies the item for {@code player}. Empty when it worked (the caller uses it up), or the reason it did not. */
    static Optional<Component> use(ServerPlayer player, Consumable consumable) {
        return switch (consumable.use()) {
            case THROWN ->
                ChargeLauncher.fires(player, consumable)
                        ? pilot(player, consumable)
                        : ThrownKit.throwFrom(player, consumable, ThrownKitTuning.DEFAULT);
            case SUIT -> SuitReserve.topUp(player, SuitTuning.DEFAULT.canisterSeconds());
            case PILOT_SEAT -> pilot(player, consumable);
            case OWN -> throw new IllegalStateException(consumable + " handles its own use");
        };
    }

    private static Optional<Component> pilot(ServerPlayer player, Consumable consumable) {
        boolean fires = ChargeLauncher.fires(player, consumable);
        if (!(player.getVehicle() instanceof PodEntity pod) || (!fires && pod.getControllingPassenger() != player)) {
            return refusal(
                    !player.isPassenger() && LooseCharges.isLoose(consumable) ? "charge_hand_aim" : "not_piloting");
        }
        // A rider who left or was removed keeps the seat, not the use of the charter's other Moles (#2213).
        if (!PodComponents.mayUse(player, pod)) {
            return refusal("not_your_pod");
        }
        if (pod.hull() <= 0f || Wrecks.isWreck(pod)) {
            return refusal("wreck");
        }
        if (fires) {
            return ChargeLauncher.fire(pod, player, consumable);
        }
        RepairTuning tuning = RepairTuning.DEFAULT;
        return switch (consumable) {
            case RESERVE_FUEL_TANK -> refuel(pod, tuning);
            case HULL_NANOBOTS -> nanobots(pod, tuning.nanobotHp());
            case HULL_NANOBOTS_MK2 -> nanobots(pod, tuning.nanobotMk2Hp());
            case HULL_NANOBOTS_MK3 -> nanobots(pod, tuning.nanobotMk3Share() * pod.maxHull());
            // In flight each explosive drops and goes off where it lands (#1644); at rest it works on the pod's slab.
            case DYNAMITE, PLASTIC_EXPLOSIVES, BLASTING_CHARGE, SHAPED_CHARGE ->
                pod.onGround() ? atRest(pod, tuning, consumable) : LooseCharges.drop(pod, player, consumable);
            case QUANTUM_TELEPORTER -> Teleports.send(pod, tuning.quantumScatter());
            case MATTER_TRANSMITTER -> Teleports.send(pod, 0.0);
            case THROWN_FLARE,
                    THROWN_DECOY,
                    THROWN_CHARGE,
                    TETHER,
                    TOW_CABLE,
                    FUEL_CAN,
                    BOLT_DRIVER,
                    BOLT,
                    AIR_CANISTER,
                    HAND_DRILL,
                    ROCK_DRILL -> throw new IllegalStateException(consumable + " is not used from the pilot's seat");
        };
    }

    private static Optional<Component> atRest(PodEntity pod, RepairTuning tuning, Consumable explosive) {
        return switch (explosive) {
            case DYNAMITE -> blast(pod, tuning.dynamiteRadius(), DeepSound.DRILL_DYNAMITE);
            case PLASTIC_EXPLOSIVES -> blast(pod, tuning.plasticRadius(), DeepSound.DRILL_PLASTIC);
            case BLASTING_CHARGE -> PodCharge.set(pod, tuning, PodCharge.Kind.BLASTING);
            case SHAPED_CHARGE -> PodCharge.set(pod, tuning, PodCharge.Kind.SHAPED);
            // enum-default: only the four explosives reach here, from pilot's switch; any other is a bug
            default -> throw new IllegalStateException(explosive + " is not an explosive");
        };
    }

    static Optional<Component> refusal(String reason) {
        return Optional.of(Component.translatable("message.deepcharter.repair." + reason));
    }

    private static Optional<Component> refuel(PodEntity pod, RepairTuning tuning) {
        float full = PodTuning.DEFAULT.shell().fullFuel();
        if (pod.fuel() >= full) {
            return refusal("tank_full");
        }
        float percent = tuning.reserveLitres() / PodStats.of(pod).tankLitres() * full;
        PodFuel.fillTo(pod, pod.fuel() + percent);
        play(pod, DeepSound.FUEL_REFUEL);
        return Optional.empty();
    }

    /** Adds {@code hull} points, up to the max: every tier of nanobots works this way and only the amount differs. */
    private static Optional<Component> nanobots(PodEntity pod, float hull) {
        if (pod.hull() >= pod.maxHull()) {
            return refusal("hull_full");
        }
        pod.setHull(pod.hull() + hull);
        play(pod, DeepSound.REPAIR_NANOBOTS);
        return Optional.empty();
    }

    /**
     * Clears the natural rock within {@code radius} of the pod's feet on each axis, as a gas blast does. Company rock, lava and anything built
     * stay. The cube sits on the row the pod's feet are in, not on the middle of its box (#1478): a pod is 2.9 blocks tall, so a cube round its
     * middle reached no row under it, and the slab under the pod is what a pilot spends a stick on (a gas pocket the sounder marks, a slab the
     * drill refuses). So it clears {@code radius} slabs under the pod and {@code radius} rows up from its feet row, short of the roof over a
     * 3-row cab, which stands. Across, the cube is centred on the footprint's middle cell; a 2-wide Mole has no middle cell, so its extra
     * column is always on the +x and +z side, whichever way the pod sits within the drill's alignment slack.
     * The cube is never narrower than the footprint: a Badger's 4 x 4 is wider than dynamite's 3 x 3 (#2164),
     * and a strip left under it would keep the gas the stick was spent on.
     */
    private static Optional<Component> blast(PodEntity pod, int radius, DeepSound sound) {
        ServerLevel level = (ServerLevel) pod.level();
        PodFootprint foot = PodFootprint.of(pod);
        BlockPos middle = foot.feetMiddle();
        int highX = foot.lowX() + foot.width() - 1;
        int highZ = foot.lowZ() + foot.width() - 1;
        BlockPos low = new BlockPos(
                Math.min(middle.getX() - radius, foot.lowX()),
                middle.getY() - radius,
                Math.min(middle.getZ() - radius, foot.lowZ()));
        BlockPos high = new BlockPos(
                Math.max(middle.getX() + radius, highX),
                middle.getY() + radius,
                Math.max(middle.getZ() + radius, highZ));
        BoundingBox hull = new BoundingBox(
                foot.lowX(),
                middle.getY(),
                foot.lowZ(),
                highX,
                middle.getY() + pod.chassis().boreHeight() - 1,
                highZ);
        List<BlockPos> cleared = new ArrayList<>();
        for (BlockPos cell : BlockPos.betweenClosed(low, high)) {
            BlockState state = level.getBlockState(cell);
            // Of hard rock a stick opens one slab, whatever its size.
            if (state.is(HazardBlocks.NATURAL_ROCK)
                    && !LastFloor.holds(level, cell)
                    && (!HardRock.is(state)
                            || HardRock.opensFrom(hull, cell, at -> HardRock.is(level.getBlockState(at))))) {
                cleared.add(cell.immutable());
            }
        }
        cleared.forEach(cell -> level.destroyBlock(cell, false));
        play(pod, sound);
        PodCharge.hurtCreatures(level, AABB.encapsulatingFullBlocks(low, high), RepairTuning.DEFAULT.chargeReach());
        // The blast shakes the roof over anyone on foot near the cube it cleared, from its edge (#987, #1458).
        CaveIns.blasted(level, AABB.encapsulatingFullBlocks(low, high), PodCharge.blasterOf(pod));
        PodCharge.BLASTED.invoker().onBlasted(level, AABB.encapsulatingFullBlocks(low, high), false);
        return Optional.empty();
    }

    static void play(PodEntity pod, DeepSound sound) {
        pod.level().playSound(null, pod.getX(), pod.getY(), pod.getZ(), sound.event(), SoundSource.PLAYERS);
    }
}
