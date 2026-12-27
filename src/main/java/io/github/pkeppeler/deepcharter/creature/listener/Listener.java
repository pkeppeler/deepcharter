package io.github.pkeppeler.deepcharter.creature.listener;

import io.github.pkeppeler.deepcharter.DeepCharter;
import io.github.pkeppeler.deepcharter.creature.DrifterAlarm;
import io.github.pkeppeler.deepcharter.layer.LayerBlocks;
import io.github.pkeppeler.deepcharter.pod.HullCause;
import io.github.pkeppeler.deepcharter.pod.HullLosses;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.repair.ThrownKitEntity;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.OnFoot;
import io.github.pkeppeler.deepcharter.wreck.Wrecks;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A Listener (#928, CREATURES.md section 5): a blind crystal thing of the Sleeper's that stands among the Lattice's
 * crystal as one more cluster of it. {@link Rings} is all it knows. One that hears a ring wakes, walks to the place
 * that rang and cuts what it touches there: a hull or a person, or the air. When nothing rings it freezes where it
 * is, in mid-step, and after ten seconds of silence it goes back to where it stood, or falls to dust where it cannot.
 *
 * <p>It walks on floors, steps up one block and climbs nothing, but drops any height without harm. It is in nobody's
 * way: a pod passes it as if it were not there. Only a blast breaks one. {@link Listeners} places and wakes them, and
 * it is not saved.
 */
public final class Listener extends PathfinderMob {
    /** What it is doing. The order is on the wire. */
    public enum Phase {
        /** Standing where it always stood, one more cluster of crystal. */
        STAND,
        /** It has heard, and lifts itself: no harm yet, and nothing hurries it. */
        WAKE,
        /** Walking to what rings. */
        WALK,
        /** At what rings, its arms going up and coming down. */
        CUT,
        /** Silence: still, wherever it was. */
        FREEZE,
        /** Given up, on its way back, and deaf. */
        HOME,
        /** Shaken by a sonar burst. */
        STUNNED,
        /** Falling to dust. */
        DUST;

        /** After what rings, or listening for more of it. */
        public boolean awake() {
            return this == WAKE || this == WALK || this == CUT || this == FREEZE;
        }
    }

    private static final EntityDataAccessor<Integer> PHASE =
            SynchedEntityData.defineId(Listener.class, EntityDataSerializers.INT);

    /** Ticks between two looks for the way, and between two looks at what rings. */
    private static final int PATH_TICKS = 20;

    private static final int HEAR_TICKS = 5;
    /** What its cuts do to a person: as much on every difficulty. */
    static final ResourceKey<DamageType> CUTS =
            ResourceKey.create(Registries.DAMAGE_TYPE, Identifier.fromNamespaceAndPath(DeepCharter.MOD_ID, "listener"));

    /** Ticks from one full tick of one that stands to the next. */
    private static final int IDLE_TICKS = 10;
    /** Ticks between two rings of its steps, which say where it is. */
    private static final int WALK_SOUND_TICKS = 20;
    /** Heard 64 blocks off: as far as anything can wake one from. */
    private static final float WAKE_VOLUME = 4f;
    /** Heard 56 blocks off: whoever drills hears it come the whole way, over the drill from 20 blocks. */
    private static final float WALK_VOLUME = 3.5f;

    private static final float CUT_VOLUME = 2f;
    private static final float BREAK_VOLUME = 2f;
    /** Blocks from the end of its way at which what rings counts as reached, as the path finder counts them. */
    private static final int REACH = 2;

    private static final double GRAVITY = 0.08;
    private static final double AIR_KEEPS = 0.98;
    /** What holds it to a floor, so that it knows that it stands on one. */
    private static final double PRESS = -0.08;
    /** How far under a hull's roof its feet may be and still stand on it: a pod that climbs leaves it behind. */
    private static final double ROOF_SLACK = 0.02;
    /** Blocks a tick it is moved out of a hull that has come over it. */
    private static final double SHOVE = 0.5;

    private static final int DUST_PARTICLES = 24;

    /** Where it stands when it stands. Server only, as all below. */
    private Vec3 stand = Vec3.ZERO;
    /** Ticks in this phase. */
    private int since;
    /** The place that rang last. */
    private Vec3 goal = Vec3.ZERO;
    /** What rang last, for who is told that it gives up. */
    private Rings.@Nullable Ring heard;

    private @Nullable Path way;
    /** Ticks it still stands deaf after it came home. */
    private int rest;

    private double fall;
    /** Ticks a burst still holds it, and what it was doing when it did. */
    private int stunned;

    private Phase before = Phase.STAND;

    public Listener(EntityType<? extends Listener> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder attributes() {
        ListenerTuning tuning = ListenerTuning.DEFAULT;
        // The follow range bounds how far a way is looked for.
        return createMobAttributes()
                .add(Attributes.MAX_HEALTH, tuning.body().health())
                .add(Attributes.MOVEMENT_SPEED, tuning.body().speed())
                .add(Attributes.FOLLOW_RANGE, tuning.ringing().most())
                .add(Attributes.STEP_HEIGHT, 1.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    /** Loads the class so that the data ids are assigned at startup, the same way on both sides. */
    public static void init() {}

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PHASE, Phase.STAND.ordinal());
    }

    public Phase phase() {
        return Phase.values()[entityData.get(PHASE)];
    }

    private void turn(Phase phase) {
        entityData.set(PHASE, phase.ordinal());
        since = 0;
    }

    /** Puts it at {@code at}, where it stands and comes back to. */
    void standAt(Vec3 at, float facing) {
        stand = at;
        setPos(at);
        setYRot(facing);
        setYBodyRot(facing);
        setYHeadRot(facing);
        turn(Phase.STAND);
    }

    /** Whether it can be woken: standing, and rested since the last time. One on its way home hears nothing. */
    boolean sleeps() {
        return isAlive() && phase() == Phase.STAND && rest <= 0;
    }

    /** Whether there is a way for it to {@code at}, over floors and down drops: what it can reach it can hear. */
    boolean reaches(Vec3 at) {
        Path path = pathTo(at);
        return path != null && path.canReach();
    }

    private @Nullable Path pathTo(Vec3 at) {
        return getNavigation().createPath(BlockPos.containing(at), REACH);
    }

    /** Whether it counts as awake: one that a burst holds counts as what it was. */
    boolean isAwake() {
        return phase() == Phase.STUNNED ? before.awake() : phase().awake();
    }

    /** It has heard {@code ring}: it takes its time to wake, and goes there. */
    void wake(Rings.Ring ring) {
        heard = ring;
        goal = ring.at();
        way = null;
        turn(Phase.WAKE);
        level().playSound(
                        null,
                        getX(),
                        getY() + 1,
                        getZ(),
                        DeepSound.CREATURE_LISTENER_WAKE.event(),
                        SoundSource.HOSTILE,
                        WAKE_VOLUME,
                        1f);
    }

    /** A sonar burst: it does nothing at all for {@code ticks}, whatever rings. False for one that is dust already. */
    boolean stun(int ticks) {
        Phase phase = phase();
        if (phase == Phase.DUST) {
            return false;
        }
        if (phase != Phase.STUNNED) {
            before = phase;
            turn(Phase.STUNNED);
        }
        stunned = ticks;
        cry(DeepSound.CREATURE_LISTENER_FREEZE, 0.7f);
        return true;
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        since++;
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            discard();
            return;
        }
        ListenerTuning.Body tuning = ListenerTuning.DEFAULT.body();
        still();
        switch (phase()) {
            case STAND -> rest--;
            case WAKE -> {
                face(goal);
                if (since >= tuning.wakeTicks()) {
                    turn(Phase.WALK);
                }
            }
            case WALK -> walk(level);
            case CUT -> cut(level);
            case FREEZE -> {
                if (since % HEAR_TICKS == 0 && hears(level)) {
                    turn(Phase.WALK);
                } else if (since >= tuning.giveUpTicks() && onGround()) {
                    // No way is found from the air: one that froze as it fell lands first.
                    goHome(level);
                }
            }
            case HOME -> home(level);
            case STUNNED -> {
                if (--stunned <= 0) {
                    // One on its way home goes on, as deaf as before.
                    turn(before.awake() ? Phase.FREEZE : before);
                }
            }
            case DUST -> {
                if (since >= tuning.dustTicks()) {
                    discard();
                }
            }
        }
    }

    private void still() {
        setDeltaMovement(0, getDeltaMovement().y, 0);
    }

    /**
     * One that stands does nothing, so it takes one full tick in {@link #IDLE_TICKS}, to fall where the floor was dug
     * away: a crew has a dozen of them round it, and each costs the server more than a Drifter otherwise. What wakes
     * it does not wait for that tick ({@code Listeners}).
     */
    @Override
    public void tick() {
        if (!level().isClientSide()
                && phase() == Phase.STAND
                && onGround()
                && (tickCount + getId()) % IDLE_TICKS != 0) {
            since++;
            rest--;
            return;
        }
        super.tick();
    }

    /** Whether something rings that it can hear and has a way to, which is then its goal. */
    private boolean hears(ServerLevel level) {
        Optional<Rings.Ring> ring = Rings.heard(level, position(), Listeners.hearing(level, getBlockY()));
        if (ring.isEmpty()) {
            return false;
        }
        Vec3 at = ring.get().at();
        if (!onGround()) {
            // No way is found from the air: it falls on, and looks again where it lands.
            goal = at;
            heard = ring.get();
            return true;
        }
        if (way == null || since % PATH_TICKS == 0 || at.distanceToSqr(goal) > REACH * REACH) {
            Path path = pathTo(at);
            if (path == null || !path.canReach()) {
                way = null;
                return false;
            }
            way = path;
        }
        goal = at;
        heard = ring.get();
        return true;
    }

    private void walk(ServerLevel level) {
        if (since % HEAR_TICKS == 0 && !hears(level)) {
            freeze();
            return;
        }
        if (touched(level).isPresent()) {
            turn(Phase.CUT);
            return;
        }
        if (since % WALK_SOUND_TICKS == 0) {
            level().playSound(
                            null,
                            getX(),
                            getY() + 1,
                            getZ(),
                            DeepSound.CREATURE_LISTENER_WALK.event(),
                            SoundSource.HOSTILE,
                            WALK_VOLUME,
                            1f);
        }
        goOn(goal);
    }

    /** Silence: it stops where it is. */
    private void freeze() {
        way = null;
        turn(Phase.FREEZE);
        cry(DeepSound.CREATURE_LISTENER_FREEZE, 1f);
    }

    private void cut(ServerLevel level) {
        ListenerTuning.Body tuning = ListenerTuning.DEFAULT.body();
        face(goal);
        if (since % HEAR_TICKS == 0 && !hears(level)) {
            freeze();
            return;
        }
        if (since == tuning.raiseTicks()) {
            touched(level).ifPresent(body -> strike(level, body));
        } else if (since >= tuning.cutTicks()) {
            // The next cut follows the last with no step between.
            turn(touched(level).isPresent() ? Phase.CUT : Phase.WALK);
        }
    }

    private void strike(ServerLevel level, Entity body) {
        ListenerTuning.Body tuning = ListenerTuning.DEFAULT.body();
        level().playSound(
                        null,
                        getX(),
                        getY() + 1,
                        getZ(),
                        DeepSound.CREATURE_LISTENER_CUT.event(),
                        SoundSource.HOSTILE,
                        CUT_VOLUME,
                        1f);
        if (body instanceof PodEntity pod) {
            HullLosses.take(pod, HullCause.LISTENERS, tuning.hull());
            // It is the second line of each crew's: the first said how to stop it.
            for (Entity rider : pod.getPassengers()) {
                if (rider instanceof ServerPlayer player) {
                    player.sendOverlayMessage(Component.translatable("creature.deepcharter.listener_cuts"));
                }
            }
        } else if (body instanceof ServerPlayer person) {
            DamageSource cut = new DamageSource(
                    level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(CUTS), this);
            person.hurtServer(level, cut, tuning.personDamage());
            person.sendOverlayMessage(Component.translatable("creature.deepcharter.listener_cuts_foot"));
        }
    }

    /**
     * What it touches where it rings, the nearest first: a pod with somebody aboard, or a person on foot. Being blind,
     * it leaves alone what it touches anywhere else.
     */
    private Optional<Entity> touched(ServerLevel level) {
        ListenerTuning.Body tuning = ListenerTuning.DEFAULT.body();
        AABB reach = getBoundingBox().inflate(tuning.reachBlocks());
        double near = tuning.ringBlocks() * tuning.ringBlocks();
        List<Entity> bodies = new ArrayList<>();
        // entity-query: beside a Listener that ticks; a body it does not see is not there to be cut
        bodies.addAll(level.getEntitiesOfClass(PodEntity.class, reach, pod -> !Wrecks.isWreck(pod) && isCrewed(pod)));
        // entity-query: as above
        bodies.addAll(level.getEntitiesOfClass(ServerPlayer.class, reach, OnFoot::is));
        return bodies.stream()
                .filter(body -> body.getBoundingBox().distanceToSqr(goal) <= near)
                .min(Comparator.comparingDouble(body -> body.getBoundingBox().distanceToSqr(position())));
    }

    /** It gives up: back to where it stood, or to dust where there is no way back. */
    private void goHome(ServerLevel level) {
        if (heard != null) {
            Listeners.tellGone(level, heard);
        }
        way = pathTo(stand);
        if (way == null || !way.canReach()) {
            crumble(level);
            return;
        }
        goal = stand;
        turn(Phase.HOME);
        // As far as its steps: who has waited it out hears that it is over.
        level().playSound(
                        null,
                        getX(),
                        getY() + 1,
                        getZ(),
                        DeepSound.CREATURE_LISTENER_LEAVE.event(),
                        SoundSource.HOSTILE,
                        WALK_VOLUME,
                        1f);
    }

    private void home(ServerLevel level) {
        if (position().distanceToSqr(stand) < 1) {
            standAt(stand, getYRot());
            rest = ListenerTuning.DEFAULT.body().restTicks();
            return;
        }
        // Off its feet, down a step or a ledge, it has no way to ask for and keeps the one it has.
        if (since % PATH_TICKS == 0 && onGround()) {
            way = pathTo(stand);
        }
        if (way == null
                || !way.canReach()
                || since >= ListenerTuning.DEFAULT.body().homeTicks()) {
            crumble(level);
            return;
        }
        goOn(stand);
    }

    /** One tick along its way to {@code end}: a way ends within a block or two of the place, and the rest is a step. */
    private void goOn(Vec3 end) {
        if (way != null && way.isDone()) {
            toward(end);
        } else {
            follow();
        }
    }

    /** One tick along its way. It changes course only on its feet, and off a ledge it goes on over the edge. */
    private void follow() {
        if (way == null || way.isDone()) {
            return;
        }
        Vec3 next = Vec3.atBottomCenterOf(way.getNextNodePos());
        if (Math.hypot(next.x - getX(), next.z - getZ()) < 0.3 && Math.abs(next.y - getY()) < 1.1) {
            way.advance();
            if (way.isDone()) {
                return;
            }
            next = Vec3.atBottomCenterOf(way.getNextNodePos());
        }
        toward(next);
    }

    private void toward(Vec3 at) {
        double speed = ListenerTuning.DEFAULT.body().speed();
        Vec3 to = new Vec3(at.x - getX(), 0, at.z - getZ());
        double away = to.length();
        if (away < 1e-3) {
            return;
        }
        Vec3 step = to.scale(Math.min(speed, away) / away);
        // It stops at a hull and does not walk into it.
        AABB after = getBoundingBox().move(step);
        // entity-query: beside a Listener that ticks
        if (level().getEntitiesOfClass(PodEntity.class, after).stream()
                .noneMatch(pod -> pod.getBoundingBox().distanceToSqr(at) < away * away)) {
            setDeltaMovement(step.x, getDeltaMovement().y, step.z);
        }
        face(at);
    }

    private void face(Vec3 at) {
        double dx = at.x - getX();
        double dz = at.z - getZ();
        if (dx * dx + dz * dz > 0.01) {
            float to = (float) Math.toDegrees(Math.atan2(-dx, dz));
            float turned = Mth.approachDegrees(getYRot(), to, 12f);
            setYRot(turned);
            setYBodyRot(turned);
            setYHeadRot(turned);
        }
    }

    /**
     * It goes where its step says and falls. A hull holds it up only from above, so one that has dropped down a shaft
     * onto a pod stands on the roof, and the pod climbs away through it.
     */
    @Override
    public void travel(Vec3 input) {
        if (!(level() instanceof ServerLevel server)) {
            return;
        }
        fall = onGround() ? PRESS : (fall - GRAVITY) * AIR_KEEPS;
        double down = fall;
        boolean held = false;
        // entity-query: round a Listener that ticks
        for (PodEntity pod :
                server.getEntitiesOfClass(PodEntity.class, getBoundingBox().expandTowards(0, down, 0))) {
            double roof = pod.getBoundingBox().maxY;
            if (getY() >= roof - ROOF_SLACK && getY() + down <= roof) {
                down = roof - getY();
                held = true;
            } else if (pod.getY() <= pod.yo) {
                shove(server, pod);
            }
        }
        move(MoverType.SELF, new Vec3(getDeltaMovement().x, down, getDeltaMovement().z));
        if (held) {
            setOnGround(true);
            fall = PRESS;
        }
        setDeltaMovement(getDeltaMovement().x, onGround() ? 0 : fall, getDeltaMovement().z);
    }

    /**
     * A pod stands over it, or has driven into it: it gives way to the nearest free side, and where there is none, as
     * at the bottom of a shaft, it goes to dust under the hull.
     */
    private void shove(ServerLevel level, PodEntity pod) {
        AABB hull = pod.getBoundingBox();
        AABB body = getBoundingBox();
        if (phase() == Phase.DUST || !hull.intersects(body.deflate(0.1))) {
            return;
        }
        Vec3 best = null;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            double out = switch (side) {
                case EAST -> hull.maxX - body.minX;
                case WEST -> body.maxX - hull.minX;
                case SOUTH -> hull.maxZ - body.minZ;
                case NORTH -> body.maxZ - hull.minZ;
                case UP, DOWN -> throw new IllegalStateException("not a side: " + side);
            };
            Vec3 by = new Vec3(side.getStepX() * out, 0, side.getStepZ() * out);
            if ((best == null || out * out < best.lengthSqr()) && level.noBlockCollision(this, body.move(by))) {
                best = by;
            }
        }
        if (best != null) {
            setPos(position().add(best.scale(Math.min(1, SHOVE / Math.max(1e-6, best.length())))));
        } else if (pod.onGround()) {
            crumble(level);
        }
    }

    /** It goes to dust, and nothing of it is left. */
    private void crumble(ServerLevel level) {
        if (phase() == Phase.DUST) {
            return;
        }
        way = null;
        turn(Phase.DUST);
        level().playSound(
                        null,
                        getX(),
                        getY() + 1,
                        getZ(),
                        DeepSound.CREATURE_LISTENER_BREAK.event(),
                        SoundSource.HOSTILE,
                        BREAK_VOLUME,
                        1f);
        level.sendParticles(
                new BlockParticleOption(ParticleTypes.BLOCK, LayerBlocks.LATTICE_CRYSTAL.defaultBlockState()),
                getX(),
                getY() + getBbHeight() / 2,
                getZ(),
                DUST_PARTICLES,
                0.3,
                0.6,
                0.3,
                0.05);
        Listeners.gone(level, this);
    }

    /** A sound that only who is beside it needs. */
    private void cry(DeepSound sound, float pitch) {
        level().playSound(null, getX(), getY() + 1, getZ(), sound.event(), SoundSource.HOSTILE, 1f, pitch);
    }

    /**
     * Only a blast, or a charge that strikes it, takes anything from it; a blow glances off, and who struck it is told
     * what would not. One that breaks raises the alarm of its zone.
     */
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            discard();
            return true;
        }
        if (phase() == Phase.DUST) {
            return false;
        }
        boolean charge = source.is(DamageTypeTags.IS_EXPLOSION) || source.getDirectEntity() instanceof ThrownKitEntity;
        if (!charge) {
            if (source.getEntity() instanceof ServerPlayer hand) {
                cry(DeepSound.CREATURE_LISTENER_FREEZE, 1.5f);
                hand.sendOverlayMessage(Component.translatable("creature.deepcharter.listener_glances"));
            }
            return false;
        }
        setHealth(getHealth() - damage);
        if (getHealth() <= 0) {
            setHealth(1);
            crumble(level);
            DrifterAlarm.raise(level, getBlockY());
        } else {
            cry(DeepSound.CREATURE_LISTENER_CUT, 1.4f);
        }
        return true;
    }

    /** It drops any height, so a way down a shaft or off a ledge is a way. */
    @Override
    public int getMaxFallDistance() {
        return (int) ListenerTuning.DEFAULT.ringing().most();
    }

    @Override
    public boolean causeFallDamage(double distance, float multiplier, DamageSource source) {
        return false;
    }

    @Override
    protected boolean shouldDropLoot(ServerLevel level) {
        return false;
    }

    @Override
    public boolean shouldDropExperience() {
        return false;
    }

    @Override
    public boolean canBeLeashed() {
        return false;
    }

    /** Its own ringing step ({@link #walk}) is all that is heard of it. */
    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {}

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

    /** A rider's click and shot pass one that stands against the hull. */
    @Override
    public boolean isPickable() {
        return phase() != Phase.DUST && super.isPickable();
    }

    /** {@link Listeners} takes it away again, by the cell it stands in. */
    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    /** What it looks at is nothing: it has no eyes, and no one is watched. */
    @Override
    public boolean hasLineOfSight(Entity other) {
        return false;
    }

    static boolean isCrewed(PodEntity pod) {
        return pod.getPassengers().stream().anyMatch(Player.class::isInstance);
    }
}
