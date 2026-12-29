package io.github.pkeppeler.deepcharter.creature;

import io.github.pkeppeler.deepcharter.pod.HullSpot;
import io.github.pkeppeler.deepcharter.pod.PodEntity;
import io.github.pkeppeler.deepcharter.pod.PodLimpets;
import io.github.pkeppeler.deepcharter.sound.DeepSound;
import io.github.pkeppeler.deepcharter.suit.SuitLimpet;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.navigation.WaterBoundPathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A limpet (#921, CREATURES.md section 5): a stone-shelled thing of the Sleeper's in layer 4's water. It sits on the
 * rock as a lump of it, stirs when a drill's heat reaches it, swims to the hull with its pale foot ahead of it, and
 * seals on. {@link Limpets} sends it. On a hull it is only the body of a {@link PodLimpets.Grip}, on a suit that of a
 * {@link SuitLimpet}: those are saved and decide when it is off, and a body that has lost its grip shuts, sinks and is
 * gone.
 *
 * <p>Nothing kills one: any hit on its way makes it shut and sink, so it raises no alarm and pays nothing. On a hull or
 * a suit only a hand on foot moves it, or the operator's arm. It is not saved.
 */
public final class Limpet extends PathfinderMob {
    /** What it is doing. The order is on the wire. */
    public enum Phase {
        /** On the rock, stirring. */
        ROCK,
        /** Swimming to what drew it. */
        SWIM,
        /** Sealed on a hull. */
        HULL,
        /** Sealed on a suit. */
        SUIT,
        /** Shut, sinking out of sight. */
        SHUT;

        /** Off every hull and suit and still coming, its shell open. */
        public boolean loose() {
            return this == ROCK || this == SWIM;
        }

        /** On a hull or a suit. */
        public boolean sealed() {
            return this == HULL || this == SUIT;
        }
    }

    private static final EntityDataAccessor<Integer> PHASE =
            SynchedEntityData.defineId(Limpet.class, EntityDataSerializers.INT);
    /** The rock's face it sits on, as the way out of it. */
    private static final EntityDataAccessor<Direction> FACE =
            SynchedEntityData.defineId(Limpet.class, EntityDataSerializers.DIRECTION);
    /** The network id of the pod or person it is sealed on, for the client to draw it there; -1 for none. */
    private static final EntityDataAccessor<Integer> HOLDER =
            SynchedEntityData.defineId(Limpet.class, EntityDataSerializers.INT);
    /** The {@link HullSpot} it is on, by its ordinal. */
    private static final EntityDataAccessor<Integer> SPOT =
            SynchedEntityData.defineId(Limpet.class, EntityDataSerializers.INT);

    private static final int NO_HOLDER = -1;
    /** Ticks between two looks for the way. */
    private static final int PATH_TICKS = 10;
    /** How far ahead of a person, and how high, one sits on the front of their suit: in their own reach. */
    private static final double CHEST_AHEAD = 0.55;

    public static final double CHEST_HEIGHT = 0.95;
    /** Blocks from a person's middle to the front of their suit, where its foot is drawn. */
    public static final double SUIT_DEPTH = 0.16;
    /** How much of the gap to its new way it closes each tick, as it is drawn. */
    private static final double WAY_EASE = 0.25;

    /** Blocks a tick a shut one sinks. */
    private static final double SINK = 0.06;

    private static final int CHIPS = 8;

    /** The pod or person it swims to or sits on. Server only. */
    private @Nullable Entity mark;
    /** Ticks in this phase. */
    private int since;
    /** The way it swims, eased, now and a tick ago. Client only. */
    private Vec3 way = new Vec3(0, -1, 0);

    private Vec3 lastWay = way;

    public Limpet(EntityType<? extends Limpet> type, Level level) {
        super(type, level);
        setNoGravity(true);
    }

    public static AttributeSupplier.Builder attributes() {
        // The follow range bounds how far a path is looked for.
        return createMobAttributes()
                .add(Attributes.MAX_HEALTH, 1)
                .add(Attributes.MOVEMENT_SPEED, LimpetTuning.DEFAULT.speed())
                .add(Attributes.FOLLOW_RANGE, LimpetTuning.DEFAULT.maxBlocks() + 8)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0);
    }

    /** Loads the class so that the data ids are assigned at startup, the same way on both sides. */
    static void init() {}

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(PHASE, Phase.ROCK.ordinal());
        builder.define(FACE, Direction.UP);
        builder.define(HOLDER, NO_HOLDER);
        builder.define(SPOT, 0);
    }

    @Override
    protected PathNavigation createNavigation(Level level) {
        return new WaterBoundPathNavigation(this, level);
    }

    public Phase phase() {
        return Phase.values()[entityData.get(PHASE)];
    }

    public Direction face() {
        return entityData.get(FACE);
    }

    public HullSpot spot() {
        return HullSpot.values()[entityData.get(SPOT)];
    }

    /** The pod or person it is sealed on, as this side has it loaded; null for none. */
    public @Nullable Entity holder() {
        int id = entityData.get(HOLDER);
        // entity-query: for the drawing alone: a holder not loaded here leaves the limpet drawn at its own place
        return id == NO_HOLDER ? null : level().getEntity(id);
    }

    /** Whether it is off every hull and suit and still coming, so that it counts against what may come. */
    boolean atLarge() {
        return isAlive() && phase().loose();
    }

    boolean comesFor(Entity target) {
        return atLarge() && mark == target;
    }

    /** Whether it is the body of what is sealed on {@code holder}. */
    boolean sitsOn(Entity holder) {
        return isAlive() && mark == holder && phase().sealed();
    }

    /** The pod or person it is sealed on or comes for; null for one that is shut. Server only. */
    @Nullable
    Entity mark() {
        return mark;
    }

    /** The way it swims as this frame draws it, its foot first. Client only. */
    public Vec3 way(float partialTick) {
        Vec3 now = lastWay.lerp(way, partialTick);
        return now.lengthSqr() < 1e-4 ? way : now.normalize();
    }

    /** Half its size along {@code face}: how far its middle stands off a rock it sits on. */
    public double halfAlong(Direction face) {
        return (face.getAxis().isVertical() ? getBbHeight() : getBbWidth()) / 2;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) {
            lastWay = way;
            Vec3 moved = position().subtract(xo, yo, zo);
            if (moved.lengthSqr() > 1e-5) {
                Vec3 eased = way.lerp(moved.normalize(), WAY_EASE);
                way = eased.lengthSqr() < 1e-4 ? moved.normalize() : eased.normalize();
            }
        }
    }

    private void turn(Phase phase) {
        entityData.set(PHASE, phase.ordinal());
        since = 0;
    }

    /** Sits it on the rock whose way out is {@code face}, drawn by {@code target}. */
    public void stir(Direction face, Entity target) {
        entityData.set(FACE, face);
        mark = target;
        turn(Phase.ROCK);
    }

    /** Lets go of the rock. */
    public void swim() {
        turn(Phase.SWIM);
    }

    /** Makes it the body of the grip on {@code spot} of {@code pod}. */
    void sealOn(PodEntity pod, HullSpot spot) {
        entityData.set(SPOT, spot.ordinal());
        seal(pod, Phase.HULL);
        setPos(spot.hold(pod));
    }

    /** Makes it the body of the limpet on {@code person}'s suit. */
    void sealOn(ServerPlayer person) {
        seal(person, Phase.SUIT);
        setPos(chest(person));
    }

    private void seal(Entity holder, Phase phase) {
        mark = holder;
        entityData.set(HOLDER, holder.getId());
        getNavigation().stop();
        setDeltaMovement(Vec3.ZERO);
        noPhysics = true;
        turn(phase);
    }

    /** The front of a person's suit, where they can look down at it and get a hand on it. */
    public static Vec3 chest(Entity person) {
        Vec3 ahead = Vec3.directionFromRotation(0, person.getYRot());
        return person.position().add(ahead.x * CHEST_AHEAD, CHEST_HEIGHT, ahead.z * CHEST_AHEAD);
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        since++;
        if (level.getDifficulty() == Difficulty.PEACEFUL) {
            discard();
            return;
        }
        switch (phase()) {
            case ROCK -> rock(level);
            case SWIM -> swim(level);
            case HULL -> hull(level);
            case SUIT -> suit(level);
            case SHUT -> {
                setDeltaMovement(0, -SINK, 0);
                if (since >= LimpetTuning.DEFAULT.shutTicks()) {
                    discard();
                }
            }
        }
    }

    /** Whether what drew it still does: there, under water, and drilling not long ago. */
    private boolean drawn(@Nullable Entity target) {
        return target != null && target.isAlive() && target.level() == level() && Limpets.draws(target);
    }

    private void rock(ServerLevel level) {
        if (!drawn(mark)) {
            shut(level);
        } else if (since >= LimpetTuning.DEFAULT.stirTicks()) {
            swim();
        }
    }

    private void swim(ServerLevel level) {
        LimpetTuning tuning = LimpetTuning.DEFAULT;
        if (!(mark instanceof ServerPlayer)) {
            Optional<ServerPlayer> nearer = Limpets.swimmerNear(level, this, tuning.personBlocks());
            if (nearer.isPresent()) {
                mark = nearer.get();
            }
        }
        Entity target = mark;
        // One that has turned to a person near it needs no drilling to go on.
        boolean goes = target instanceof ServerPlayer person
                ? person.level() == level() && Limpets.takes(person) && distanceTo(person) <= tuning.maxBlocks()
                : drawn(target);
        if (target == null
                || !goes
                || Limpets.keptOff(level).test(target.blockPosition())
                || since >= tuning.swimTicks()
                || !isInWater()) {
            shut(level);
            return;
        }
        if (getBoundingBox().inflate(tuning.reachBlocks()).intersects(target.getBoundingBox())) {
            take(level, target);
            return;
        }
        if (!(target instanceof ServerPlayer) && !Limpets.leads(target)) {
            // The drill has stopped: it hangs where it is and listens.
            setDeltaMovement(Vec3.ZERO);
            return;
        }
        if (since % PATH_TICKS == 1) {
            getNavigation().moveTo(target, 1.0);
        }
        setDeltaMovement(ahead(target).scale(tuning.speed()));
    }

    /** The way it swims now: along its path, or straight on where it has none, as within a block of the hull. */
    private Vec3 ahead(Entity target) {
        Vec3 to = getNavigation().isInProgress() && getNavigation().getPath() != null
                ? getNavigation().getPath().getNextEntityPos(this)
                : target.getBoundingBox().getCenter();
        Vec3 way = to.subtract(position());
        return way.lengthSqr() < 1e-4 ? Vec3.ZERO : way.normalize();
    }

    private void take(ServerLevel level, Entity target) {
        if (target instanceof PodEntity pod) {
            List<HullSpot> free = PodLimpets.free(pod);
            Optional<HullSpot> nearest = free.stream()
                    .min(Comparator.comparingDouble(spot -> spot.hold(pod).distanceToSqr(position())));
            if (nearest.isEmpty()) {
                shut(level);
                return;
            }
            sealOn(pod, nearest.get());
            PodLimpets.settle(pod, nearest.get());
        } else if (target instanceof ServerPlayer person) {
            sealOn(person);
            SuitLimpet.settle(person);
        }
    }

    private void hull(ServerLevel level) {
        if (!(mark instanceof PodEntity pod) || pod.isRemoved() || pod.level() != level()) {
            discard();
            return;
        }
        if (PodLimpets.of(pod).grips().stream().noneMatch(grip -> grip.spot() == spot())) {
            // Its grip is gone: it comes away from the plate and sinks.
            shut(level);
            return;
        }
        setPos(spot().hold(pod));
        setDeltaMovement(Vec3.ZERO);
    }

    private void suit(ServerLevel level) {
        if (!(mark instanceof ServerPlayer person) || person.isRemoved() || person.level() != level()) {
            discard();
            return;
        }
        if (!SuitLimpet.on(person)) {
            shut(level);
            return;
        }
        setPos(chest(person));
        setDeltaMovement(Vec3.ZERO);
    }

    /** Plays {@code sound} where {@code limpet} is. Server only. */
    static void cry(Limpet limpet, DeepSound sound, float pitch) {
        limpet.level()
                .playSound(
                        null,
                        limpet.getX(),
                        limpet.getY(),
                        limpet.getZ(),
                        sound.event(),
                        SoundSource.HOSTILE,
                        1f,
                        pitch);
    }

    private void shut(ServerLevel level) {
        entityData.set(HOLDER, NO_HOLDER);
        mark = null;
        noPhysics = false;
        getNavigation().stop();
        turn(Phase.SHUT);
        level.sendParticles(ParticleTypes.BUBBLE, getX(), getY() + 0.2, getZ(), CHIPS, 0.2, 0.2, 0.2, 0.02);
    }

    /** It goes where its drift says: no friction, no gravity and no current. */
    @Override
    public void travel(Vec3 input) {
        if (level() instanceof ServerLevel) {
            move(MoverType.SELF, getDeltaMovement());
        }
    }

    /**
     * On a hull or a suit, a hand on foot pulls at it ({@link Limpets#pull}); from a seat it is out of reach, and its
     * shell shrugs off all else. Off them any hit shuts it.
     */
    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            discard();
            return true;
        }
        Phase phase = phase();
        if (phase == Phase.SHUT) {
            return false;
        }
        if (phase.sealed()) {
            return source.getDirectEntity() instanceof ServerPlayer hand && Limpets.pull(this, hand);
        }
        if (source.is(DamageTypeTags.IS_FIRE) || source.is(DamageTypeTags.IS_FALL)) {
            return false;
        }
        cry(this, DeepSound.CREATURE_LIMPET_PRY, 1.2f);
        shut(level);
        return true;
    }

    /** A client's click on it: the use button pulls as the attack button does. */
    @Override
    protected InteractionResult mobInteract(Player hand, InteractionHand with) {
        // A rider's click passes one on the hull, or the operator's shot would never leave the launcher.
        if (hand.isPassenger() || !phase().sealed()) {
            return InteractionResult.PASS;
        }
        if (hand instanceof ServerPlayer person) {
            Limpets.pull(this, person);
        }
        return InteractionResult.SUCCESS;
    }

    /** One that has let go is in nobody's way: in a bore it sinks onto the roof, where the pilot gets back in. */
    @Override
    public boolean isPickable() {
        return phase() != Phase.SHUT && super.isPickable();
    }

    /** The operator's own shot passes one on the hull, which its blast would not hurt. */
    @Override
    public boolean canBeHitByProjectile() {
        return atLarge() && super.canBeHitByProjectile();
    }

    @Override
    protected boolean shouldDropLoot(ServerLevel level) {
        return false;
    }

    @Override
    public boolean shouldDropExperience() {
        return false;
    }

    /** It breathes water, and none of its days out of it are long. */
    @Override
    public boolean canBreatheUnderwater() {
        return true;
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
        return atLarge();
    }
}
