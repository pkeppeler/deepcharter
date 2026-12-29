package io.github.pkeppeler.deepcharter.creature.recovery;

import io.github.pkeppeler.deepcharter.charter.CharterId;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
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

/**
 * A Recovery unit (#930, CREATURES section 5): a Company machine that comes to a pod or a person on foot through open
 * space, takes hold, siphons their ore and leaves with it ({@link RecoveryMark}). It takes and never damages: a pod is
 * held where it stands, burns nothing and cannot fall. What is in its hose stays in the hold or the pack until it lets
 * go, so nothing is ever between the two. {@link RecoveryUnits} sends it. It is not saved: one whose chunk unloads is
 * gone, and whom it held is free with all their ore.
 *
 * <p>It is in nobody's way: no pod and no person collides with it.
 */
public final class RecoveryUnit extends PathfinderMob {
    private enum Phase {
        /** On its way, or waiting for the pod to come down. */
        COMES,
        /** On the hull. */
        HOLDS,
        /** On its way back, with what it took. */
        LEAVES
    }

    /** What it does, as it is seen. The order is on the wire: add at the end only. */
    public enum Act {
        COMES,
        /** On a hull, its siphon still: it has just come down, or nobody is aboard. */
        GRIPS,
        /** On a hull, its siphon running. */
        DRINKS,
        /** Before a person on foot, who cannot move. */
        SHACKLES,
        /** On its way back with what it took. */
        CARRIES,
        /** On its way back with nothing. */
        LEAVES
    }

    /** Ticks between two searches for the way to a pod that has moved; each that finds none doubles them. */
    private static final int LOOK_TICKS = 20;

    private static final int MOST_LOOK_TICKS = 160;
    /** Ticks a unit that has hold may miss: the two sides of one tick, and one more. */
    private static final int MOST_STALL_TICKS = 2;
    /** Cells from its pod within which it is by it: a pod that bobs in the air there gives it nothing to gain. */
    private static final int BY_IT = 3;
    /** Blocks from the hull at which it takes hold. */
    private static final double REACH = 1.2;
    /** Degrees it turns in a tick, toward where it walks or whom it holds. */
    private static final float TURN = 20;
    /** Blocks to the side, squared, under which a step says nothing of where it faces: it climbs. */
    private static final double SIDEWAYS = 1.0e-4;

    /** Ticks after the chime at which a player's first is explained: the chat would cover the line of the chime. */
    private static final int EXPLAINS = 70;
    /** Ticks for which it settles on a hull before its hose is seen to run. */
    private static final int SETTLES = 20;

    private static final EntityDataAccessor<Integer> ACT =
            SynchedEntityData.defineId(RecoveryUnit.class, EntityDataSerializers.INT);
    /** The id of the pod or the person it holds; any for one that holds none. */
    private static final EntityDataAccessor<Integer> HELD =
            SynchedEntityData.defineId(RecoveryUnit.class, EntityDataSerializers.INT);

    private static final int SPARKS = 24;
    private static final DustParticleOptions BODY = new DustParticleOptions(0x6A6058, 1.6f);

    private Phase phase = Phase.COMES;
    /** Whom it comes for or holds, or took from. */
    private @Nullable RecoveryMark mark;
    /** Every cell it has been through, the first where it started: its way back. */
    private final List<BlockPos> trail = new ArrayList<>();
    /** The cells still before it. */
    private List<BlockPos> way = List.of();

    private int step;
    /** Ticks in this phase. */
    private int since;
    /** Ticks it waits before it sets out, so that the notice is never shorter for a short way. */
    private int waits;
    /** Ticks of its leaving that it stays where it let go. */
    private int stows;
    /** Ticks without coming nearer to its pod. */
    private int lost;

    private int nearest = Integer.MAX_VALUE;
    /** Where its pod was as it last looked for the way. */
    private BlockPos seenAt = BlockPos.ZERO;
    /** Ticks it waits after its last search, and the tick of this phase from which it may search again. */
    private int pause = LOOK_TICKS;

    private int searchFrom;

    private Vec3 heldAt = Vec3.ZERO;
    /** Ticks its siphon has run. */
    private int siphoned;

    private int hose;
    private int cut;
    private int blows;
    /** What it took, once it has let go. */
    private final List<ItemStack> carried = new ArrayList<>();
    /** The charter of the pod it took that from. */
    private Optional<CharterId> payer = Optional.empty();
    /** The charter it set out for, which has a pause once it is gone. */
    private Optional<CharterId> visited = Optional.empty();
    /** Everybody who was held, or aboard what was: they are told what it cost, wherever they have gone since. */
    private final Set<UUID> robbed = new HashSet<>();
    /** The game time of its last tick. */
    private long ticked;

    public RecoveryUnit(EntityType<? extends RecoveryUnit> type, Level level) {
        super(type, level);
        setNoGravity(true);
        noPhysics = true;
    }

    public static AttributeSupplier.Builder attributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 1).add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    /** How far a client has seen it settle on what it holds, or come off it again, from 0 to 1; and a tick before. */
    private float settled;

    private float settledBefore;

    /** How far it has settled on what it holds, 0 to 1: over a second, and half of one to come off. A client's. */
    public float settled(float partialTick) {
        return Mth.lerp(partialTick, settledBefore, settled);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) {
            settledBefore = settled;
            settled = Mth.clamp(settled + (held() == null ? -2f : 1f) / SETTLES, 0, 1);
        }
    }

    /** Loads the class so that the data id is assigned at startup, the same way on both sides. */
    public static void init() {}

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ACT, Act.COMES.ordinal());
        builder.define(HELD, 0);
    }

    /** What it does. Both sides. */
    public Act act() {
        return Act.values()[Mth.clamp(entityData.get(ACT), 0, Act.values().length - 1)];
    }

    /** The pod or the person it holds, as a client knows it; null for none, or one that is not there. */
    public @Nullable Entity held() {
        return switch (act()) {
            // entity-query: what it is seen to sit on; one that is not there draws no hose
            case GRIPS, DRINKS, SHACKLES -> level().getEntity(entityData.get(HELD));
            case COMES, CARRIES, LEAVES -> null;
        };
    }

    private void show() {
        Act now = switch (phase) {
            case COMES -> Act.COMES;
            case HOLDS ->
                !(mark instanceof PodMark)
                        ? Act.SHACKLES
                        : since < SETTLES || !mark.isMinded() ? Act.GRIPS : Act.DRINKS;
            case LEAVES -> carried.isEmpty() ? Act.LEAVES : Act.CARRIES;
        };
        entityData.set(HELD, phase == Phase.HOLDS && mark != null ? mark.body().getId() : 0);
        entityData.set(ACT, now.ordinal());
    }

    /** Sends it along {@code way} to {@code target}, its first cell where it stands. */
    void come(RecoveryMark target, List<BlockPos> way) {
        RecoveryTuning.Way tuning = RecoveryTuning.DEFAULT.way();
        mark = target;
        visited = target.charter();
        this.way = level() instanceof ServerLevel level ? target.approach(level, way) : way;
        seenAt = target.body().blockPosition();
        waits = Math.max(0, tuning.noticeTicks() - Mth.floor(way.size() / tuning.speed()));
        setPos(Vec3.atBottomCenterOf(way.getFirst()));
    }

    /** The pod or the person it holds; null for one that holds none. */
    @Nullable
    Entity holds() {
        return phase == Phase.HOLDS && isAlive() && mark != null && !isStalled() ? mark.body() : null;
    }

    /** Whether it stands in a chunk that does not tick, and so holds nobody. */
    private boolean isStalled() {
        return level().getGameTime() - ticked > MOST_STALL_TICKS;
    }

    /** Where the pod it holds is kept. */
    Vec3 heldAt() {
        return heldAt;
    }

    boolean comesFor(Entity body) {
        return isAlive() && phase == Phase.COMES && mark != null && mark.body() == body;
    }

    /** Blows of a person on foot until it lets go, or breaks. */
    int blowsLeft() {
        return RecoveryTuning.DEFAULT.clamp().blows() - blows;
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            discard();
            return;
        }
        boolean stalled = isStalled();
        ticked = level.getGameTime();
        if (phase == Phase.HOLDS && stalled) {
            // Whom it held has been free since, so it does not take them again.
            drop();
        }
        since++;
        switch (phase) {
            case COMES -> come(level);
            case HOLDS -> hold(level);
            case LEAVES -> leave(level);
        }
        show();
    }

    private void turn(Phase next) {
        phase = next;
        show();
        since = 0;
        blows = 0;
    }

    private void come(ServerLevel level) {
        RecoveryTuning.Way tuning = RecoveryTuning.DEFAULT.way();
        RecoveryMark target = mark;
        if (target == null || target.isGone(level)) {
            goHome();
            return;
        }
        if (since == EXPLAINS) {
            RecoveryUnits.tellFirst(target);
        }
        if (since <= waits) {
            return;
        }
        if (since >= searchFrom
                && (isShut(level) || !target.body().blockPosition().equals(seenAt))) {
            search(level, target);
        }
        walk(way);
        int left = way.size() - step;
        // One that comes nearer goes on; one that is shut out, or kept waiting by a pod in the air, does not for long.
        boolean gains = !way.isEmpty() && left < nearest && left > BY_IT;
        nearest = gains ? left : nearest;
        lost = gains ? 0 : lost + 1;
        if (isBeside(target.body()) && since >= tuning.noticeTicks() && mayClamp(level, target)) {
            clamp(level, target);
        } else if (lost > tuning.patience() || since >= tuning.mostTicks()) {
            RecoveryUnits.tell(target, Component.translatable("creature.deepcharter.recovery_gives_up"));
            goHome();
        }
    }

    private void search(ServerLevel level, RecoveryMark target) {
        seenAt = target.body().blockPosition();
        way = RecoveryWay.between(level, target.body(), blockPosition())
                .map(found -> target.approach(level, found))
                .orElse(List.of());
        step = 0;
        nearest = way.isEmpty() ? Integer.MAX_VALUE : way.size();
        pause = way.isEmpty() ? Math.min(2 * pause, MOST_LOOK_TICKS) : LOOK_TICKS;
        searchFrom = since + pause;
    }

    /** Whether it has no way, or something has come to lie in the next cell of it. */
    private boolean isShut(ServerLevel level) {
        return way.isEmpty() || (step < way.size() && !RecoveryWay.isOpen(level, way.get(step)));
    }

    private boolean isBeside(Entity target) {
        return getBoundingBox().inflate(REACH).intersects(target.getBoundingBox())
                && step >= way.size()
                && !way.isEmpty();
    }

    /** It takes hold of what stands on something, and trails it in the air: a held pod is never hung there. */
    private static boolean mayClamp(ServerLevel level, RecoveryMark target) {
        return target.isStanding()
                && RecoveryUnits.unitOn(target.body()).isEmpty()
                && target.refusal(level).isEmpty();
    }

    /**
     * Lets go of what is not its to hold any more, and says whether it did. Asked by its own tick and by the pod's,
     * each before it puts anything in its place, so it makes no difference which comes first.
     */
    boolean check() {
        if (!(level() instanceof ServerLevel level) || mark == null) {
            return false;
        }
        Optional<RecoveryMark.Ends> ends = mark.ends(level, heldAt, since);
        ends.ifPresent(how -> {
            if (how == RecoveryMark.Ends.WITH_NOTHING) {
                hose = 0;
            }
            letGo(level);
        });
        return ends.isPresent();
    }

    /** Turns it toward {@code way}, unless that is straight up or down. */
    private void face(Vec3 way) {
        if (way.horizontalDistanceSqr() > SIDEWAYS) {
            float yaw = (float) (Mth.atan2(-way.x, way.z) * Mth.RAD_TO_DEG);
            setYRot(Mth.approachDegrees(getYRot(), yaw, TURN));
            setYBodyRot(getYRot());
            setYHeadRot(getYRot());
        }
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
            face(gap);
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

    private void clamp(ServerLevel level, RecoveryMark target) {
        turn(Phase.HOLDS);
        heldAt = target.body().position();
        target.takeHold(position());
        setPos(target.seat());
        RecoveryUnits.hold(target, this);
        cry(level, DeepSound.CREATURE_RECOVERY_CLAMP);
        target.tellHeld();
        target.show(hose, siphoned, cut);
    }

    private void hold(ServerLevel level) {
        RecoveryMark target = mark;
        if (target == null || check()) {
            return;
        }
        RecoveryTuning.Siphon tuning = target.siphon();
        target.people().forEach(person -> robbed.add(person.getUUID()));
        target.tick();
        setPos(target.seat());
        face(target.front(position()));
        // With nobody aboard the siphon stands still and its time runs on: to hop out and in again gains nothing.
        siphoned += target.isMinded() ? 1 : 0;
        int ores = target.ores();
        int due = tuning.hoseAfter(siphoned);
        int now = Math.min(due, ores);
        if (now > hose) {
            cry(level, DeepSound.CREATURE_RECOVERY_SIPHON);
            target.tellTaken(now, blowsLeft());
        } else if (now < hose && now > 0) {
            // Thrown out, sold or stowed meanwhile: it takes what is left and no more.
            RecoveryUnits.tell(target, Component.translatable("creature.deepcharter.recovery_less", now));
        }
        hose = now;
        cut += target.cuts() ? 1 : 0;
        if (cut >= RecoveryTuning.DEFAULT.clamp().cutTicks()) {
            breakApart(level, Optional.empty());
        } else if (since >= tuning.holdTicks() || due == tuning.mostOres() || (due > 0 && now == ores)) {
            letGo(level);
        } else {
            target.show(hose, siphoned, cut);
        }
    }

    /** Whom it holds leaves the game: it lets go and takes nothing. */
    void drop() {
        hose = 0;
        if (level() instanceof ServerLevel level) {
            letGo(level);
        }
    }

    /** Lets go and leaves with what is in its hose: only now does that leave the hold or the pack. */
    void letGo(ServerLevel level) {
        cry(level, DeepSound.CREATURE_RECOVERY_LET_GO);
        RecoveryMark target = mark;
        for (; target != null && hose > 0; hose--) {
            target.takeCheapest().ifPresent(carried::add);
        }
        if (target != null && !carried.isEmpty()) {
            payer = target.charter();
            RecoveryUnits.tell(target, target.leaves(carried.size()));
        } else if (target != null) {
            RecoveryUnits.tell(target, target.off());
        }
        goHome();
    }

    private void goHome() {
        free();
        turn(Phase.LEAVES);
        hose = 0;
        stows = mark == null || carried.isEmpty() ? 0 : mark.stowTicks();
        way = List.of();
    }

    private void setOut(ServerLevel level) {
        way = trail.reversed();
        if (mark != null && mark.body() instanceof ServerPlayer person) {
            // Not through their eyes.
            way = RecoveryWay.roundABody(level, person, blockPosition(), way);
        }
        step = 0;
    }

    private void free() {
        if (mark != null) {
            RecoveryUnits.free(mark, this);
        }
    }

    /** Until it has got away it can be broken and the ore won back, so only then is the visit billed. */
    private void leave(ServerLevel level) {
        if (since <= stows && mark != null) {
            face(position().subtract(mark.body().position()));
            return;
        }
        if (since == stows + 1) {
            setOut(level);
        }
        walk(way);
        if (since >= RecoveryTuning.DEFAULT.way().leaveTicks()) {
            if (mark != null && !carried.isEmpty()) {
                RecoveryUnits.bill(mark.body(), payer, carried, robbed);
                carried.clear();
            }
            discard();
        }
    }

    /**
     * It comes apart and drops nothing of its own. On a hull that costs it all: what was in the hose is in the hold
     * still. One that had left gives back what it carried.
     */
    void breakApart(ServerLevel level, Optional<ServerPlayer> by) {
        cry(level, DeepSound.CREATURE_RECOVERY_BREAK);
        level.sendParticles(BODY, getX(), getY() + 0.4, getZ(), 24, 0.35, 0.3, 0.35, 0);
        // The plates alone are not seen in the dark.
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.4, getZ(), SPARKS, 0.3, 0.3, 0.3, 0.1);
        Component line =
                carried.isEmpty() ? Component.translatable("creature.deepcharter.recovery_broken") : giveBack(level);
        Set<ServerPlayer> told = new LinkedHashSet<>(mark == null ? List.of() : mark.people());
        by.ifPresent(told::add);
        for (ServerPlayer person : told) {
            // action-bar: creature.deepcharter.recovery_broken
            // action-bar: creature.deepcharter.recovery_won_back creature.deepcharter.recovery_spilled
            person.sendOverlayMessage(line);
        }
        discard();
    }

    private void spill(ServerLevel level, ItemStack ore) {
        level.addFreshEntity(new ItemEntity(level, getX(), getY() + 0.3, getZ(), ore));
    }

    /** Puts what it carried back where it is from, or on the ground here, and says which. */
    private Component giveBack(ServerLevel level) {
        double reach = RecoveryTuning.DEFAULT.clamp().wonBackBlocks();
        RecoveryMark target = mark;
        boolean near = target != null && target.body().distanceToSqr(this) <= reach * reach;
        int back = 0;
        for (ItemStack ore : carried) {
            if (near && target != null && target.giveBack(level, ore)) {
                back++;
            } else {
                spill(level, ore);
            }
        }
        int fallen = carried.size() - back;
        carried.clear();
        return fallen == 0
                ? Component.translatable("creature.deepcharter.recovery_won_back", back)
                : Component.translatable("creature.deepcharter.recovery_spilled", back, fallen);
    }

    /** A person on foot strikes it: a few blows free the pod it holds, or break it where it holds none. */
    private void strike(ServerLevel level, ServerPlayer hand, DamageSource source) {
        blows++;
        int left = blowsLeft();
        // A client sees it reel.
        level.broadcastDamageEvent(this, source);
        if (left > 0) {
            cry(level, DeepSound.CREATURE_RECOVERY_BLOW);
            // action-bar: creature.deepcharter.recovery_blow creature.deepcharter.recovery_blow_shackle
            // action-bar: creature.deepcharter.recovery_blow_free
            hand.sendOverlayMessage(
                    phase == Phase.HOLDS && mark != null
                            ? mark.blow(left)
                            : Component.translatable("creature.deepcharter.recovery_blow_free", left));
            return;
        }
        if (phase == Phase.HOLDS) {
            if (mark == null || mark.body() != hand) {
                hand.sendOverlayMessage(Component.translatable("creature.deepcharter.recovery_freed"));
            }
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
        strike(level, hand, source);
        return true;
    }

    private void cry(ServerLevel level, DeepSound sound) {
        level.playSound(null, getX(), getY(), getZ(), sound.event(), SoundSource.HOSTILE, 1f, 1f);
    }

    /** Its blows have a sound of their own. */
    @Override
    protected @Nullable SoundEvent getHurtSound(DamageSource source) {
        return null;
    }

    /** However it goes, whom it held is free, and what it carried stays in the world unless its chunk unloads. */
    @Override
    public void remove(RemovalReason reason) {
        free();
        if (reason.shouldDestroy() && level() instanceof ServerLevel level) {
            carried.forEach(ore -> spill(level, ore));
            carried.clear();
            if (mark != null) {
                RecoveryDraw.pause(level, mark, visited);
            }
        }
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
        return !(holds() instanceof PodEntity) && super.canBeHitByProjectile();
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
