package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.creature.recovery.RecoveryUnits.Refusal;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.ore.OreRegistry;
import io.github.pkeppeler.deepcharter.ore.OreType;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodHolds;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** A pod, clamped where it stands (#930). */
final class PodMark implements RecoveryMark {
    private static final Logger LOGGER = LoggerFactory.getLogger(PodMark.class);
    private static final int SECOND_TICKS = 20;

    private final PodEntity pod;
    private HullSpot spot = HullSpot.TOP;
    /** The ores in the hold as it was clamped. */
    private int had;

    PodMark(PodEntity pod) {
        this.pod = pod;
    }

    @Override
    public Entity body() {
        return pod;
    }

    @Override
    public RecoveryTuning.Siphon siphon() {
        return RecoveryTuning.DEFAULT.clamp().siphon();
    }

    @Override
    public boolean isGone(ServerLevel level) {
        return pod.isRemoved() || pod.level() != level || Wrecks.isWreck(pod);
    }

    @Override
    public Optional<Refusal> refusal(ServerLevel level) {
        // A wreck has thrown its crew out, so it is asked for first.
        return RecoveryUnits.isMinded(pod) || Wrecks.isWreck(pod)
                ? RecoveryUnits.barred(level, pod).or(this::noOre)
                : Optional.of(Refusal.NOBODY);
    }

    private Optional<Refusal> noOre() {
        return pod.cargo().isReadable() && ores() > 0 ? Optional.empty() : Optional.of(Refusal.NO_ORE);
    }

    @Override
    public boolean isStanding() {
        return pod.onGround() && !pod.flying();
    }

    @Override
    public Optional<Ends> ends(ServerLevel level, Vec3 heldAt, int since) {
        if (isGone(level) || !pod.cargo().isReadable()) {
            return Optional.of(Ends.WITH_NOTHING);
        }
        if (PodTowing.isTowed(pod) || PodTowing.isTowing(pod)) {
            return Optional.of(Ends.WITH_THE_HOSE);
        }
        Optional<String> other = RecoveryUnits.otherHolder(pod);
        other.ifPresent(holder -> LOGGER.info("[recovery] a unit gives its pod up to {}", holder));
        return other.isPresent()
                        || RecoveryUnits.isTakenOff(pod, heldAt)
                        || (since % SECOND_TICKS == 0 && isBarred(level))
                ? Optional.of(Ends.WITH_NOTHING)
                : Optional.empty();
    }

    /**
     * Whether a unit has no more business with the pod it holds. One left empty is still its business: to get out is
     * no way out.
     */
    private boolean isBarred(ServerLevel level) {
        return (RecoveryUnits.hasCrew(pod) && !RecoveryUnits.isMinded(pod))
                || RecoveryUnits.barred(level, pod).isPresent();
    }

    @Override
    public void takeHold(Vec3 from) {
        spot = HullSpot.nearestOpen(pod, from);
        had = ores();
    }

    @Override
    public Vec3 seat() {
        return RecoveryUnits.seatOn(pod, spot);
    }

    @Override
    public Vec3 front(Vec3 seat) {
        return spot == HullSpot.TOP
                ? Vec3.directionFromRotation(0, pod.getYRot())
                : spot.outward(pod.getYRot()).reverse();
    }

    @Override
    public boolean isMinded() {
        return RecoveryUnits.hasCrew(pod);
    }

    @Override
    public boolean cuts() {
        return PodHolds.isCut(pod);
    }

    /** The locked slots of a strongbox are not among them. */
    @Override
    public int ores() {
        return pod.cargo().entries().stream()
                .mapToInt(entry -> entry.stack().getCount())
                .sum();
    }

    @Override
    public Optional<ItemStack> takeCheapest() {
        PodCargo cargo = pod.cargo();
        int cheapest = cheapest(cargo);
        return cheapest < 0 ? Optional.empty() : Optional.of(cargo.removeAt(pod, HoldReason.RECOVERED, cheapest, 1));
    }

    /** The hold's slot with its cheapest ore, the first of equals; -1 with none. */
    private static int cheapest(PodCargo cargo) {
        int found = -1;
        int least = Integer.MAX_VALUE;
        for (int slot = 0; slot < cargo.reach(); slot++) {
            Optional<OreType> ore = OreRegistry.typeOf(cargo.stackAt(slot));
            if (ore.isPresent() && ore.get().value() < least) {
                least = ore.get().value();
                found = slot;
            }
        }
        return found;
    }

    @Override
    public boolean giveBack(ServerLevel level, ItemStack ore) {
        if (isGone(level) || !pod.cargo().isReadable()) {
            return false;
        }
        int before = pod.cargo().occupied();
        pod.cargo().tryAdd(pod, HoldReason.WON_BACK, ore, OreEncumbrance.podMassOf(ore));
        return pod.cargo().occupied() > before;
    }

    @Override
    public Optional<CharterId> charter() {
        return PodComponents.ownerCharter(pod).map(Charter::id);
    }

    @Override
    public List<ServerPlayer> people() {
        return RecoveryUnits.riders(pod);
    }

    @Override
    public void tellHeld() {
        RecoveryUnits.tellClamped(pod);
    }

    @Override
    public Component off() {
        boolean whole = pod.cargo().isReadable() && had > 0 && ores() >= had;
        return Component.translatable(
                whole ? "creature.deepcharter.recovery_off" : "creature.deepcharter.recovery_let_go");
    }

    @Override
    public Component blow(int left) {
        return Component.translatable("creature.deepcharter.recovery_blow", left);
    }

    @Override
    public void show(int hose, int siphoned, int cut) {
        RecoveryTuning.Clamp tuning = RecoveryTuning.DEFAULT.clamp();
        RecoveryGrip.write(
                pod,
                Optional.of(new RecoveryGrip(
                        spot,
                        hose,
                        isMinded() ? RecoveryUnits.seconds(siphon().untilNext(siphoned)) : 0,
                        RecoveryUnits.seconds(tuning.cutTicks() - cut))));
    }

    @Override
    public Component leaves(int ores) {
        return Component.translatable(
                "creature.deepcharter.recovery_takes",
                ores,
                RecoveryUnits.seconds(RecoveryTuning.DEFAULT.way().leaveTicks()));
    }

    /** The readout counts them. */
    @Override
    public void tellTaken(int hose, int blows) {}

    @Override
    public void release() {
        RecoveryGrip.write(pod, Optional.empty());
    }
}
