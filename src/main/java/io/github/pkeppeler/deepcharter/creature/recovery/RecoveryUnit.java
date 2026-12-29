package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.charter.Charter;
import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.ore.OreEncumbrance;
import io.github.pkeppeler.deepcharter.pod.HoldReason;
import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodCargo;
import io.github.pkeppeler.deepcharter.pod.PodComponents;
import io.github.pkeppeler.deepcharter.pod.PodDrill;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodTowing;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A Recovery unit (#930, CREATURES section 5): a Company machine that comes to a pod through open space, clamps it,
 * siphons its ore and leaves with it. It takes and never damages: the pod is held where it stands, burns nothing and
 * cannot fall. What is in its hose stays in the hold until it lets go, so nothing is ever between the two. {@link
 * RecoveryUnits} sends it. It is not saved: one whose chunk unloads is gone, and its pod is free with all its ore.
 *
 * <p>It is in nobody's way: no pod and no person collides with it.
 */
public final class RecoveryUnit extends PathfinderMob {
    private static final Logger LOGGER = LoggerFactory.getLogger(RecoveryUnit.class);

    private enum Phase {
        /** On its way, or waiting for the pod to come down. */
        COMES,
        /** On the hull. */
        HOLDS,
        /** On its way back, with what it took. */
        LEAVES
    }

    private static final int SECOND_TICKS = 20;
    /** Ticks between two searches for the way to a pod that has moved; each that finds none doubles them. */
    private static final int LOOK_TICKS = 20;

    private static final int MOST_LOOK_TICKS = 160;
    /** Cells from its pod within which it is by it: a pod that bobs in the air there gives it nothing to gain. */
    private static final int BY_IT = 3;
    /** Blocks a held pod may be from where it was clamped: one farther off was taken there, by a teleporter say. */
    private static final double SLACK_BLOCKS = 2;
    /** Blocks from the hull at which it takes hold. */
    private static final double REACH = 1.2;
    /** Ticks between two puffs of the dust that shows it until it has a body. */
    private static final int DUST_TICKS = 3;

    private static final DustParticleOptions LAMP = new DustParticleOptions(0xFFA030, 1.2f);
    private static final DustParticleOptions BODY = new DustParticleOptions(0x6A6058, 1.6f);

    private Phase phase = Phase.COMES;
    /** The pod it comes for or holds, or took from. */
    private @Nullable PodEntity pod;
    /** Every cell it has been through, the first where it started: its way back. */
    private final List<BlockPos> trail = new ArrayList<>();
    /** The cells still before it. */
    private List<BlockPos> way = List.of();

    private int step;
    /** Ticks in this phase. */
    private int since;
    /** Ticks it waits before it sets out, so that the notice is never shorter for a short way. */
    private int waits;
    /** Ticks without coming nearer to its pod. */
    private int lost;

    private int nearest = Integer.MAX_VALUE;
    /** Where its pod was as it last looked for the way. */
    private BlockPos seenAt = BlockPos.ZERO;
    /** Ticks it waits after its last search, and the tick of this phase from which it may search again. */
    private int pause = LOOK_TICKS;

    private int searchFrom;

    private Vec3 heldAt = Vec3.ZERO;
    private HullSpot spot = HullSpot.TOP;
    /** Ticks its siphon has run. */
    private int siphoned;

    private int hose;
    private int cut;
    private int blows;
    /** What it took, once it has let go. */
    private final List<ItemStack> carried = new ArrayList<>();
    /** The charter of the pod it took that from. */
    private Optional<CharterId> payer = Optional.empty();

    public RecoveryUnit(EntityType<? extends RecoveryUnit> type, Level level) {
        super(type, level);
        setNoGravity(true);
        noPhysics = true;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 1).add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    /** Sends it along {@code way} to {@code target}, its first cell where it stands. */
    void come(PodEntity target, List<BlockPos> way) {
        RecoveryTuning.Way tuning = RecoveryTuning.DEFAULT.way();
        pod = target;
        this.way = way;
        seenAt = target.blockPosition();
        waits = Math.max(0, tuning.noticeTicks() - Mth.floor(way.size() / tuning.speed()));
        setPos(Vec3.atBottomCenterOf(way.getFirst()));
    }

    /** The pod it holds; null for one that holds none. */
    @Nullable
    PodEntity holds() {
        return phase == Phase.HOLDS && isAlive() ? pod : null;
    }

    /** Where the pod it holds is kept. */
    Vec3 heldAt() {
        return heldAt;
    }

    boolean comesFor(PodEntity target) {
        return isAlive() && phase == Phase.COMES && pod == target;
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            discard();
            return;
        }
        since++;
        switch (phase) {
            case COMES -> come(level);
            case HOLDS -> hold(level);
            case LEAVES -> leave();
        }
        if (tickCount % DUST_TICKS == 0 && !isRemoved()) {
            level.sendParticles(BODY, getX(), getY() + 0.3, getZ(), 6, 0.25, 0.15, 0.25, 0);
            level.sendParticles(LAMP, getX(), getY() + 0.6, getZ(), 2, 0.05, 0.05, 0.05, 0);
        }
    }

    private void turn(Phase next) {
        phase = next;
        since = 0;
        blows = 0;
    }

    private void come(ServerLevel level) {
        RecoveryTuning.Way tuning = RecoveryTuning.DEFAULT.way();
        PodEntity target = pod;
        if (target == null || target.isRemoved() || target.level() != level || Wrecks.isWreck(target)) {
            goHome();
            return;
        }
        if (since <= waits) {
            return;
        }
        if (since >= searchFrom && (isShut(level) || !target.blockPosition().equals(seenAt))) {
            search(level, target);
        }
        walk(way);
        int left = way.size() - step;
        // One that comes nearer goes on; one that is shut out, or kept waiting by a pod in the air, does not for long.
        boolean gains = !way.isEmpty() && left < nearest && left > BY_IT;
        nearest = gains ? left : nearest;
        lost = gains ? 0 : lost + 1;
        if (isBeside(target) && since >= tuning.noticeTicks() && mayClamp(level, target)) {
            clamp(level, target);
        } else if (lost > tuning.patience() || since >= tuning.mostTicks()) {
            RecoveryUnits.tellCrew(target, Component.translatable("creature.deepcharter.recovery_gives_up"));
            goHome();
        }
    }

    private void search(ServerLevel level, PodEntity target) {
        seenAt = target.blockPosition();
        way = RecoveryWay.between(level, target, blockPosition()).orElse(List.of());
        step = 0;
        nearest = way.isEmpty() ? Integer.MAX_VALUE : way.size();
        pause = way.isEmpty() ? Math.min(2 * pause, MOST_LOOK_TICKS) : LOOK_TICKS;
        searchFrom = since + pause;
    }

    /** Whether it has no way, or something has come to lie in the next cell of it. */
    private boolean isShut(ServerLevel level) {
        return way.isEmpty() || (step < way.size() && !RecoveryWay.isOpen(level, way.get(step)));
    }

    private boolean isBeside(PodEntity target) {
        return getBoundingBox().inflate(REACH).intersects(target.getBoundingBox())
                && step >= way.size()
                && !way.isEmpty();
    }

    /** It takes hold of a pod that stands on something, and trails one in the air: a held pod is never hung there. */
    private static boolean mayClamp(ServerLevel level, PodEntity target) {
        return target.onGround()
                && !target.flying()
                && RecoveryUnits.unitOn(target).isEmpty()
                && RecoveryUnits.isMinded(target)
                && RecoveryUnits.barred(level, target).isEmpty();
    }

    /**
     * Lets go of a pod that is not its to hold any more, and says whether it did. Asked by its own tick and by the
     * pod's, each before it puts anything in its place, so it makes no difference which comes first.
     */
    boolean letsGo() {
        PodEntity target = pod;
        if (!(level() instanceof ServerLevel level) || target == null) {
            return false;
        }
        if (target.isRemoved() || target.level() != level) {
            drop(level);
            return true;
        }
        if (PodTowing.isTowed(target) || PodTowing.isTowing(target)) {
            letGo(level);
            return true;
        }
        Optional<String> other = RecoveryUnits.otherHolder(target);
        if (other.isPresent() || target.position().distanceToSqr(heldAt) > SLACK_BLOCKS * SLACK_BLOCKS) {
            other.ifPresent(holder -> LOGGER.info("[recovery] a unit gives its pod up to {}", holder));
            drop(level);
            return true;
        }
        return false;
    }

    /**
     * Whether it has no more business with the pod it holds. One left empty is still its business: to get out is
     * no way out.
     */
    private static boolean isBarred(ServerLevel level, PodEntity target) {
        return (RecoveryUnits.hasCrew(target) && !RecoveryUnits.isMinded(target))
                || RecoveryUnits.barred(level, target).isPresent();
    }

    /** Goes on along {@code cells} from {@link #step}. */
    private void walk(List<BlockPos> cells) {
        double left = RecoveryTuning.DEFAULT.way().speed();
        // Brick, crust or a fall of rock may have come into the way meanwhile, and it goes through none.
        while (left > 0
                && step < cells.size()
                && level() instanceof ServerLevel level
                && RecoveryWay.isOpen(level, cells.get(step))) {
            Vec3 to = Vec3.atBottomCenterOf(cells.get(step));
            Vec3 gap = to.subtract(position());
            double far = gap.length();
            if (far <= left) {
                setPos(to);
                if (phase == Phase.COMES) {
                    trail.add(cells.get(step));
                }
                step++;
                left -= far;
            } else {
                setPos(position().add(gap.scale(left / far)));
                left = 0;
            }
        }
    }

    private void clamp(ServerLevel level, PodEntity target) {
        turn(Phase.HOLDS);
        heldAt = target.position();
        spot = HullSpot.nearestOpen(target, position());
        setPos(spot.hold(target));
        RecoveryUnits.hold(target, this);
        cry(level, DeepSound.CREATURE_TALLY_CLAMP);
        RecoveryUnits.tellClamped(target);
        show(target);
    }

    private void hold(ServerLevel level) {
        RecoveryTuning.Clamp tuning = RecoveryTuning.DEFAULT.clamp();
        PodEntity target = pod;
        if (target == null || letsGo()) {
            return;
        }
        if (Wrecks.isWreck(target)
                || !target.cargo().isReadable()
                || (since % SECOND_TICKS == 0 && isBarred(level, target))) {
            drop(level);
            return;
        }
        setPos(spot.hold(target));
        // With nobody aboard the siphon stands still and its time runs on: to hop out and in again gains nothing.
        siphoned += RecoveryUnits.hasCrew(target) ? 1 : 0;
        int ores = RecoveryUnits.ores(target.cargo());
        int due = tuning.hoseAfter(siphoned);
        int now = Math.min(due, ores);
        if (now > hose) {
            cry(level, DeepSound.CREATURE_TALLY_CLICK);
        } else if (now < hose && now > 0) {
            // Thrown out, sold or stowed meanwhile: it takes what is left and no more.
            RecoveryUnits.tellCrew(target, Component.translatable("creature.deepcharter.recovery_less", now));
        }
        hose = now;
        cut += PodDrill.holdsKey(target) ? 1 : 0;
        if (cut >= tuning.cutTicks()) {
            breakApart(level, Optional.empty());
            return;
        }
        if (since >= tuning.holdTicks() || due == tuning.mostOres() || (due > 0 && now == ores)) {
            letGo(level);
            return;
        }
        show(target);
    }

    private void show(PodEntity target) {
        RecoveryTuning.Clamp tuning = RecoveryTuning.DEFAULT.clamp();
        RecoveryGrip.write(
                target,
                Optional.of(new RecoveryGrip(
                        spot,
                        hose,
                        RecoveryUnits.hasCrew(target) ? seconds(tuning.untilNext(siphoned)) : 0,
                        seconds(tuning.cutTicks() - cut))));
    }

    private static int seconds(int ticks) {
        return Mth.positiveCeilDiv(ticks, SECOND_TICKS);
    }

    /** Lets go of the hull and leaves with what is in its hose: only now does that leave the hold. */
    void letGo(ServerLevel level) {
        PodEntity target = pod;
        if (target != null && hose > 0) {
            take(target);
        }
        if (target != null && !carried.isEmpty()) {
            payer = PodComponents.ownerCharter(target).map(Charter::id);
            cry(level, DeepSound.CREATURE_TALLY_TAKE);
            RecoveryUnits.tellCrew(
                    target,
                    Component.translatable(
                            "creature.deepcharter.recovery_takes",
                            carried.size(),
                            seconds(RecoveryTuning.DEFAULT.way().leaveTicks())));
        } else if (target != null) {
            RecoveryUnits.tellCrew(target, Component.translatable("creature.deepcharter.recovery_off"));
        }
        goHome();
    }

    /** Lets go and takes nothing, whatever is in the hose. */
    private void drop(ServerLevel level) {
        hose = 0;
        letGo(level);
    }

    private void goHome() {
        free();
        turn(Phase.LEAVES);
        hose = 0;
        way = new ArrayList<>(trail);
        Collections.reverse(way);
        step = 0;
    }

    private void free() {
        if (pod != null) {
            RecoveryUnits.free(pod, this);
        }
    }

    /** Moves the cheapest ores of the hold, as many as are in the hose, onto the unit. */
    private void take(PodEntity target) {
        PodCargo cargo = target.cargo();
        for (; hose > 0; hose--) {
            int cheapest = RecoveryUnits.cheapest(cargo);
            if (cheapest < 0) {
                hose = 0;
                return;
            }
            carried.add(cargo.removeAt(target, HoldReason.RECOVERED, cheapest, 1));
        }
    }

    /** Until it has got away it can be broken and the ore won back, so only then is the visit billed. */
    private void leave() {
        walk(way);
        if (since >= RecoveryTuning.DEFAULT.way().leaveTicks()) {
            if (pod != null && !carried.isEmpty()) {
                RecoveryUnits.bill(pod, payer, carried);
            }
            discard();
        }
    }

    /**
     * It comes apart and drops nothing of its own. On a hull that costs it all: what was in the hose is in the hold
     * still. One that had left gives back what it carried.
     */
    void breakApart(ServerLevel level, Optional<ServerPlayer> by) {
        PodEntity target = pod;
        cry(level, DeepSound.CREATURE_TALLY_BREAK);
        level.sendParticles(BODY, getX(), getY() + 0.4, getZ(), 24, 0.35, 0.3, 0.35, 0);
        if (!carried.isEmpty()) {
            giveBack(level, target, by);
        } else {
            Component line = Component.translatable("creature.deepcharter.recovery_broken");
            if (target != null) {
                RecoveryUnits.tellCrew(target, line);
            }
            // action-bar: creature.deepcharter.recovery_broken
            by.filter(hand -> hand.getVehicle() != target).ifPresent(hand -> hand.sendOverlayMessage(line));
        }
        discard();
    }

    private void giveBack(ServerLevel level, @Nullable PodEntity target, Optional<ServerPlayer> by) {
        double reach = RecoveryTuning.DEFAULT.clamp().wonBackBlocks();
        boolean near = target != null
                && !target.isRemoved()
                && target.level() == level
                && !Wrecks.isWreck(target)
                && target.cargo().isReadable()
                && target.distanceToSqr(this) <= reach * reach;
        int back = 0;
        for (ItemStack ore : carried) {
            if (near && target != null) {
                int before = target.cargo().occupied();
                target.cargo().tryAdd(target, HoldReason.WON_BACK, ore, OreEncumbrance.podMassOf(ore));
                if (target.cargo().occupied() > before) {
                    back++;
                    continue;
                }
            }
            level.addFreshEntity(new ItemEntity(level, getX(), getY() + 0.3, getZ(), ore));
        }
        int fallen = carried.size() - back;
        carried.clear();
        Component line = fallen == 0
                ? Component.translatable("creature.deepcharter.recovery_won_back", back)
                : Component.translatable("creature.deepcharter.recovery_spilled", back, fallen);
        if (target != null) {
            RecoveryUnits.tellCrew(target, line);
        }
        // action-bar: creature.deepcharter.recovery_won_back creature.deepcharter.recovery_spilled
        by.filter(hand -> hand.getVehicle() != target).ifPresent(hand -> hand.sendOverlayMessage(line));
    }

    /** A person on foot strikes it: a few blows free the pod it holds, or break it where it holds none. */
    private void strike(ServerLevel level, ServerPlayer hand) {
        int left = RecoveryTuning.DEFAULT.clamp().blows() - ++blows;
        if (left > 0) {
            cry(level, DeepSound.CREATURE_TALLY_CLICK);
            hand.sendOverlayMessage(Component.translatable("creature.deepcharter.recovery_blow", left));
            return;
        }
        if (phase == Phase.HOLDS) {
            hand.sendOverlayMessage(Component.translatable("creature.deepcharter.recovery_freed"));
            letGo(level);
        } else {
            breakApart(level, Optional.of(hand));
        }
    }

    /**
     * Only a person on foot hurts it, by hand or with what they shoot, and in their own count of blows: from a seat it
     * is out of reach, and a blast breaks it by {@link RecoveryUnits}.
     */
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            discard();
            return true;
        }
        if (isRemoved()
                || source.is(DamageTypeTags.IS_EXPLOSION)
                || !(source.getEntity() instanceof ServerPlayer hand)
                || hand.isPassenger()
                || hand.isSpectator()) {
            return false;
        }
        strike(level, hand);
        return true;
    }

    private void cry(ServerLevel level, DeepSound sound) {
        level.playSound(null, getX(), getY(), getZ(), sound.event(), SoundSource.HOSTILE, 1f, 1f);
    }

    /** However it goes, the pod it held is free. */
    @Override
    public void remove(RemovalReason reason) {
        free();
        super.remove(reason);
    }

    @Override
    protected boolean shouldDropLoot(ServerLevel level) {
        return false;
    }

    @Override
    public boolean shouldDropExperience() {
        return false;
    }

    /** The operator's own shot passes one on the hull, which the blast would break with a share of the hull. */
    @Override
    public boolean canBeHitByProjectile() {
        return phase != Phase.HOLDS && super.canBeHitByProjectile();
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    @Override
    public boolean isPushedByFluid() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity other) {}

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }
}
